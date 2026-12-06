package com.codebite.recall.service;

import com.codebite.common.exception.InvalidStateException;
import com.codebite.common.exception.ResourceNotFoundException;
import com.codebite.common.exception.UnsupportedValueException;
import com.codebite.problem.entity.Problem;
import com.codebite.problem.repository.ProblemRepository;
import com.codebite.problem.service.RecallSets;
import com.codebite.progress.UserProgress;
import com.codebite.recall.dto.RecallAnswerResponse;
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
import com.codebite.user.entity.User;
import com.codebite.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Random;

/**
 * Recalls (GLOSSARY.md, ADR 0016): {@link #start} one on a Solved problem with a Recall Set,
 * {@link #answer} its questions one at a time, each answer stored as it is given, and
 * {@link #finish} it with a confirmed Confidence, which makes its one Review through
 * {@link ReviewService#rateRecall}. A Recall never finished makes no Review.
 */
@Service
public class RecallService {

    /** The Language code code choices are shown in when the user has no Accepted submission to read it from. */
    static final String DEFAULT_LANGUAGE = "python";

    private final ProblemRepository problemRepository;
    private final RecallSets recallSets;
    private final UserProgress userProgress;
    private final SubmissionRepository submissionRepository;
    private final UserRepository userRepository;
    private final RecallRepository recallRepository;
    private final RecallAnswerRepository answerRepository;
    private final ReviewService reviewService;
    private final Clock clock;
    private final QuestionPicker picker;

    @Autowired
    public RecallService(ProblemRepository problemRepository, RecallSets recallSets, UserProgress userProgress,
                         SubmissionRepository submissionRepository, UserRepository userRepository,
                         RecallRepository recallRepository, RecallAnswerRepository answerRepository,
                         ReviewService reviewService, Clock clock) {
        this(problemRepository, recallSets, userProgress, submissionRepository, userRepository,
                recallRepository, answerRepository, reviewService, clock, new SecureRandom());
    }

    /** With the random source the picking draws from: a seeded one makes a Recall repeatable. */
    public RecallService(ProblemRepository problemRepository, RecallSets recallSets, UserProgress userProgress,
                         SubmissionRepository submissionRepository, UserRepository userRepository,
                         RecallRepository recallRepository, RecallAnswerRepository answerRepository,
                         ReviewService reviewService, Clock clock, Random random) {
        this.problemRepository = problemRepository;
        this.recallSets = recallSets;
        this.userProgress = userProgress;
        this.submissionRepository = submissionRepository;
        this.userRepository = userRepository;
        this.recallRepository = recallRepository;
        this.answerRepository = answerRepository;
        this.reviewService = reviewService;
        this.clock = clock;
        this.picker = new QuestionPicker(random);
    }

    /**
     * Starts a Recall: picks its questions and shuffles each one's choices. Refuses a problem the
     * user hasn't Solved or one without a Recall Set. An unfinished earlier Recall is left as it is.
     */
    @Transactional
    public RecallResponse start(String slug, Long userId) {
        Problem problem = problem(slug);
        RecallSet set = recallSet(problem);
        if (!userProgress.solvedProblemIds(userId).contains(problem.getId())) {
            throw new InvalidStateException("error.recall.notSolved", problem.getSlug());
        }

        List<String> picked = picker.pick(set.questionIds(),
                answerRepository.findByUserIdAndProblemIdLatestFirst(userId, problem.getId()));
        Recall recall = recallRepository.save(Recall.start(userId, problem.getId(), picked, clock.instant()));
        List<RecallQuestionView> questions = picked.stream()
                .map(id -> set.question(id).orElseThrow())
                .map(q -> RecallQuestionView.of(q, picker.shuffled(q.choices())))
                .toList();
        return new RecallResponse(recall.getId(), latestAcceptedLanguage(userId, problem.getId()), questions);
    }

    /**
     * Stores the answer to one of the Recall's questions and says whether it was right. Once the
     * last question is answered, the response also carries the Recall's result.
     */
    @Transactional
    public RecallAnswerResponse answer(String slug, Long userId, Long recallId, String questionId, String choiceId) {
        Problem problem = problem(slug);
        Recall recall = ownedRecall(recallId, userId, problem);
        if (recall.isFinished()) {
            throw new InvalidStateException("error.recall.finished", recallId);
        }
        if (!recall.getQuestionIds().contains(questionId)) {
            throw new UnsupportedValueException("error.recall.unknownQuestion", questionId);
        }
        List<RecallAnswer> answers = answerRepository.findByRecallIdOrderByIdAsc(recallId);
        if (answers.stream().anyMatch(a -> a.getQuestionId().equals(questionId))) {
            throw new InvalidStateException("error.recall.alreadyAnswered", questionId);
        }

        RecallSet.Question question = recallSet(problem).question(questionId)
                .orElseThrow(() -> new UnsupportedValueException("error.recall.unknownQuestion", questionId));
        RecallSet.Choice picked = question.choice(choiceId)
                .orElseThrow(() -> new UnsupportedValueException("error.recall.unknownChoice", choiceId));
        RecallAnswer answer = answerRepository.save(
                RecallAnswer.of(recallId, questionId, choiceId, picked.right(), clock.instant()));

        RecallResult result = null;
        if (answers.size() + 1 == recall.getQuestionIds().size()) {
            int wrong = (int) answers.stream().filter(a -> !a.isCorrect()).count() + (answer.isCorrect() ? 0 : 1);
            int total = recall.getQuestionIds().size();
            result = new RecallResult(total - wrong, total, SuggestedConfidence.forWrongAnswers(wrong),
                    reviewService.previewIntervals(userId, problem.getId()));
        }
        return new RecallAnswerResponse(picked.right(), question.rightChoice().id(), picked.explanation(), result);
    }

    /**
     * Ends the Recall with the Confidence the user confirmed, making its one Review: it moves the
     * problem's Due date and Mastered state as any Review does. Refused before every question is
     * answered and for a Recall already finished.
     */
    @Transactional
    public ReviewStateResponse finish(String slug, Long userId, Long recallId, Confidence confidence) {
        Problem problem = problem(slug);
        Recall recall = ownedRecall(recallId, userId, problem);
        if (recall.isFinished()) {
            throw new InvalidStateException("error.recall.finished", recallId);
        }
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
        return recallSets.of(problem.getSlug()).map(RecallSet::from)
                .orElseThrow(() -> new ResourceNotFoundException("error.recall.noSet", problem.getSlug()));
    }

    /** The user's Recall on this problem; another user's, or one on another problem, is not found. */
    private Recall ownedRecall(Long recallId, Long userId, Problem problem) {
        return recallRepository.findById(recallId)
                .filter(r -> r.getUserId().equals(userId) && r.getProblemId().equals(problem.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("error.recall.notFound", recallId));
    }

    private String latestAcceptedLanguage(Long userId, Long problemId) {
        return submissionRepository.findByUserIdAndProblemIdOrderByCreatedAtDesc(userId, problemId).stream()
                .filter(s -> s.getStatus() == SubmissionStatus.ACCEPTED)
                .map(Submission::getLanguage)
                .findFirst()
                .orElse(DEFAULT_LANGUAGE);
    }
}
