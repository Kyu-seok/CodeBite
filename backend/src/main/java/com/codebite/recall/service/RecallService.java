package com.codebite.recall.service;

import com.codebite.common.exception.InvalidStateException;
import com.codebite.common.exception.ResourceNotFoundException;
import com.codebite.common.exception.UnsupportedValueException;
import com.codebite.problem.entity.Problem;
import com.codebite.problem.repository.ProblemRepository;
import com.codebite.problem.service.RecallSet;
import com.codebite.problem.service.RecallSets;
import com.codebite.progress.UserProgress;
import com.codebite.recall.dto.RecallAnswerRequest;
import com.codebite.recall.dto.RecallAnswerResponse;
import com.codebite.recall.dto.RecallPreviewAnswerRequest;
import com.codebite.recall.dto.RecallQuestionView;
import com.codebite.recall.dto.RecallResponse;
import com.codebite.recall.dto.RecallResult;
import com.codebite.recall.entity.Recall;
import com.codebite.recall.entity.RecallAnswer;
import com.codebite.recall.repository.RecallAnswerRepository;
import com.codebite.recall.repository.RecallRepository;
import com.codebite.review.dto.ReviewStateResponse;
import com.codebite.review.entity.Confidence;
import com.codebite.review.service.ReviewService;
import com.codebite.submission.entity.Submission;
import com.codebite.submission.entity.SubmissionStatus;
import com.codebite.submission.repository.SubmissionRepository;
import com.codebite.user.entity.Role;
import com.codebite.user.entity.User;
import com.codebite.user.repository.UserRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/**
 * Recalls (GLOSSARY.md, ADR 0016): {@link #start} one on a Solved problem with a Recall Set,
 * {@link #answer} its questions one at a time, each answer stored as it is given, and
 * {@link #finish} it with a confirmed Confidence, which makes its one Review through
 * {@link ReviewService#rateRecall}. A Recall never finished makes no Review. An ADMIN's Recall is a
 * preview ({@link #previewAnswer}): the same questions and feedback, nothing stored, no Review.
 */
@Service
public class RecallService {

    /** The Language code code choices are shown in when the user has no Accepted submission to read it from. */
    static final String DEFAULT_LANGUAGE = "python";

    /** Counts each stored answer by problem Slug, question id and right or wrong; never by user. */
    static final String ANSWERS_METRIC = "codebite.recall.answers";

    private final ProblemRepository problemRepository;
    private final RecallSets recallSets;
    private final UserProgress userProgress;
    private final SubmissionRepository submissionRepository;
    private final UserRepository userRepository;
    private final RecallRepository recallRepository;
    private final RecallAnswerRepository answerRepository;
    private final ReviewService reviewService;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final QuestionPicker picker;
    private final ChoiceTokens tokens;

    @Autowired
    public RecallService(ProblemRepository problemRepository, RecallSets recallSets, UserProgress userProgress,
                         SubmissionRepository submissionRepository, UserRepository userRepository,
                         RecallRepository recallRepository, RecallAnswerRepository answerRepository,
                         ReviewService reviewService, Clock clock, MeterRegistry meterRegistry,
                         ChoiceTokens tokens) {
        this(problemRepository, recallSets, userProgress, submissionRepository, userRepository,
                recallRepository, answerRepository, reviewService, clock, meterRegistry, tokens, new SecureRandom());
    }

    /** With the random source the picking draws from: a seeded one makes a Recall repeatable. */
    public RecallService(ProblemRepository problemRepository, RecallSets recallSets, UserProgress userProgress,
                         SubmissionRepository submissionRepository, UserRepository userRepository,
                         RecallRepository recallRepository, RecallAnswerRepository answerRepository,
                         ReviewService reviewService, Clock clock, MeterRegistry meterRegistry,
                         ChoiceTokens tokens, Random random) {
        this.problemRepository = problemRepository;
        this.recallSets = recallSets;
        this.userProgress = userProgress;
        this.submissionRepository = submissionRepository;
        this.userRepository = userRepository;
        this.recallRepository = recallRepository;
        this.answerRepository = answerRepository;
        this.reviewService = reviewService;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        this.picker = new QuestionPicker(random);
        this.tokens = tokens;
    }

    /**
     * Starts a Recall: picks its questions and shuffles each one's choices. Refuses a problem the
     * user hasn't Solved or one without a Recall Set. An unfinished earlier Recall is left as it is.
     */
    @Transactional
    public RecallResponse start(String slug, Long userId) {
        Problem problem = problem(slug);
        RecallSet set = recallSet(problem);
        boolean preview = isAdmin(userId);
        if (!preview && !solved(userId, problem)) {
            throw new InvalidStateException("error.recall.notSolved", problem.getSlug());
        }

        List<String> picked = picker.pick(set.questionIds(),
                answerRepository.findByUserIdAndProblemIdLatestFirst(userId, problem.getId()));
        Long recallId = preview ? null
                : recallRepository.save(Recall.start(userId, problem.getId(), picked, clock.instant())).getId();
        ChoiceTokens.Scope scope = preview ? tokens.forPreview(userId) : tokens.forRecall(recallId);
        List<RecallQuestionView> questions = picked.stream()
                .map(id -> set.question(id).orElseThrow())
                .map(q -> RecallQuestionView.of(q, picker.shuffled(q.choices()), c -> scope.token(q.id(), c.id())))
                .toList();
        Optional<Submission> accepted = latestAccepted(userId, problem.getId());
        return new RecallResponse(recallId, accepted.map(Submission::getLanguage).orElse(DEFAULT_LANGUAGE),
                questions, preview, accepted.map(Submission::getId).orElse(null));
    }

    /**
     * Whether {@link #start} would start a Recall for the user: the problem has a Recall Set, and
     * the user has Solved it ({@code UserProgress}'s rule) or is an ADMIN, whose Recall is a preview.
     */
    @Transactional(readOnly = true)
    public boolean canRecall(String slug, Long userId) {
        Problem problem = problem(slug);
        return recallSets.has(problem.getSlug()) && (isAdmin(userId) || solved(userId, problem));
    }

    private boolean solved(Long userId, Problem problem) {
        return userProgress.solvedProblemIds(userId).contains(problem.getId());
    }

    /**
     * An answer in an ADMIN's preview: the same feedback, and the result after the last question,
     * as {@link #answer} gives, with nothing stored and nothing counted. The request carries the
     * preview's questions and every answer so far, the last one being answered now.
     */
    @Transactional(readOnly = true)
    public RecallAnswerResponse previewAnswer(String slug, Long userId, RecallPreviewAnswerRequest request) {
        if (!isAdmin(userId)) {
            throw new InvalidStateException("error.recall.previewOnly", slug);
        }
        if (request.answers().size() > request.questionIds().size()) {
            throw new UnsupportedValueException("error.recall.tooManyAnswers", request.answers().size());
        }
        Problem problem = problem(slug);
        RecallSet set = recallSet(problem);
        ChoiceTokens.Scope scope = tokens.forPreview(userId);
        List<Boolean> rights = new ArrayList<>();
        Picked picked = null;
        for (RecallAnswerRequest given : request.answers()) {
            if (!request.questionIds().contains(given.questionId())) {
                throw new UnsupportedValueException("error.recall.unknownQuestion", given.questionId());
            }
            picked = picked(set, scope, given.questionId(), given.choiceId());
            rights.add(picked.choice().right());
        }
        return feedback(userId, problem, scope, picked, rights, request.questionIds().size());
    }

    /**
     * Stores the answer to one of the Recall's questions and says whether it was right. Once the
     * last question is answered, the response also carries the Recall's result.
     */
    @Transactional
    public RecallAnswerResponse answer(String slug, Long userId, Long recallId, String questionId, String choiceToken) {
        Problem problem = problem(slug);
        Recall recall = unfinishedRecall(recallId, userId, problem);
        if (!recall.getQuestionIds().contains(questionId)) {
            throw new UnsupportedValueException("error.recall.unknownQuestion", questionId);
        }
        List<RecallAnswer> answers = answerRepository.findByRecallIdOrderByIdAsc(recallId);
        if (answers.stream().anyMatch(a -> a.getQuestionId().equals(questionId))) {
            throw new InvalidStateException("error.recall.alreadyAnswered", questionId);
        }

        ChoiceTokens.Scope scope = tokens.forRecall(recallId);
        Picked picked = picked(recallSet(problem), scope, questionId, choiceToken);
        boolean right = picked.choice().right();
        answerRepository.save(RecallAnswer.of(recallId, questionId, picked.choice().id(), right, clock.instant()));
        Counter.builder(ANSWERS_METRIC)
                .description("Recall answers by problem, Recall Question and whether the answer was right")
                .tag("problem", problem.getSlug())
                .tag("question", questionId)
                .tag("outcome", right ? "right" : "wrong")
                .register(meterRegistry)
                .increment();

        List<Boolean> rights = new ArrayList<>(answers.stream().map(RecallAnswer::isCorrect).toList());
        rights.add(right);
        return feedback(userId, problem, scope, picked, rights, recall.getQuestionIds().size());
    }

    /** A question and the choice of it picked, the Recall Set's own, from the token the page answered with. */
    private record Picked(RecallSet.Question question, RecallSet.Choice choice) {
    }

    private static Picked picked(RecallSet set, ChoiceTokens.Scope scope, String questionId, String choiceToken) {
        RecallSet.Question question = set.question(questionId)
                .orElseThrow(() -> new UnsupportedValueException("error.recall.unknownQuestion", questionId));
        RecallSet.Choice choice = scope.choice(question, choiceToken)
                .orElseThrow(() -> new UnsupportedValueException("error.recall.unknownChoice", choiceToken));
        return new Picked(question, choice);
    }

    /**
     * The feedback on {@code picked}, the latest of the answers whose rightness is {@code rights};
     * with the result once all {@code total} questions are answered.
     */
    private RecallAnswerResponse feedback(Long userId, Problem problem, ChoiceTokens.Scope scope, Picked picked,
                                          List<Boolean> rights, int total) {
        RecallResult result = null;
        if (rights.size() == total) {
            int wrong = (int) rights.stream().filter(right -> !right).count();
            result = new RecallResult(total - wrong, total, SuggestedConfidence.forWrongAnswers(wrong),
                    reviewService.previewIntervals(userId, problem.getId()));
        }
        RecallSet.Question question = picked.question();
        return new RecallAnswerResponse(picked.choice().right(), scope.token(question.id(), question.rightChoice().id()),
                picked.choice().explanation(), result);
    }

    private boolean isAdmin(Long userId) {
        return userRepository.findById(userId).map(u -> u.getRole() == Role.ADMIN).orElse(false);
    }

    /**
     * Ends the Recall with the Confidence the user confirmed, making its one Review: it moves the
     * problem's Due date and Mastered state as any Review does. Refused before every question is
     * answered and for a Recall already finished.
     */
    @Transactional
    public ReviewStateResponse finish(String slug, Long userId, Long recallId, Confidence confidence) {
        Problem problem = problem(slug);
        Recall recall = unfinishedRecall(recallId, userId, problem);
        if (answerRepository.findByRecallIdOrderByIdAsc(recallId).size() < recall.getQuestionIds().size()) {
            throw new InvalidStateException("error.recall.unanswered", recallId);
        }
        recall.finish(clock.instant());
        recallRepository.save(recall);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("error.user.notFound", userId));
        return reviewService.rateRecall(user, problem, recall.getId(), confidence);
    }

    private Problem problem(String slug) {
        return problemRepository.findBySlugOrFormerSlug(slug)
                .orElseThrow(() -> new ResourceNotFoundException("error.problem.notFound", slug));
    }

    private RecallSet recallSet(Problem problem) {
        return recallSets.set(problem.getSlug())
                .orElseThrow(() -> new ResourceNotFoundException("error.recall.noSet", problem.getSlug()));
    }

    /** The user's Recall on this problem; another user's, or one on another problem, is not found. */
    private Recall ownedRecall(Long recallId, Long userId, Problem problem) {
        return recallRepository.findById(recallId)
                .filter(r -> r.getUserId().equals(userId) && r.getProblemId().equals(problem.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("error.recall.notFound", recallId));
    }

    /** {@link #ownedRecall}, refused once it is finished. */
    private Recall unfinishedRecall(Long recallId, Long userId, Problem problem) {
        Recall recall = ownedRecall(recallId, userId, problem);
        if (recall.isFinished()) {
            throw new InvalidStateException("error.recall.finished", recallId);
        }
        return recall;
    }

    /** The user's latest Accepted submission to the problem; an admin previewing may have none. */
    private Optional<Submission> latestAccepted(Long userId, Long problemId) {
        return submissionRepository.findByUserIdAndProblemIdOrderByCreatedAtDesc(userId, problemId).stream()
                .filter(s -> s.getStatus() == SubmissionStatus.ACCEPTED)
                .findFirst();
    }
}
