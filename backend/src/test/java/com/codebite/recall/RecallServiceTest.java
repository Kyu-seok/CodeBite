package com.codebite.recall;

import com.codebite.common.exception.InvalidStateException;
import com.codebite.common.exception.ResourceNotFoundException;
import com.codebite.judge.grader.CaseVerdict;
import com.codebite.profile.dto.ActivityDay;
import com.codebite.review.dto.ReviewStatsResponse;
import com.codebite.judge.grader.Verdict;
import com.codebite.problem.entity.Problem;
import com.codebite.problem.entity.TestCase;
import com.codebite.problem.repository.ProblemRepository;
import com.codebite.problem.repository.TestCaseRepository;
import com.codebite.problem.service.RecallSet;
import com.codebite.problem.service.RecallSets;
import com.codebite.progress.UserProgress;
import com.codebite.recall.dto.RecallAnswerRequest;
import com.codebite.recall.dto.RecallAnswerResponse;
import com.codebite.recall.dto.RecallPreviewAnswerRequest;
import com.codebite.recall.dto.RecallResponse;
import com.codebite.recall.dto.RecallResult;
import com.codebite.recall.entity.Recall;
import com.codebite.recall.entity.RecallAnswer;
import com.codebite.recall.repository.RecallAnswerRepository;
import com.codebite.recall.repository.RecallRepository;
import com.codebite.recall.service.ChoiceTokens;
import com.codebite.recall.service.RecallService;
import com.codebite.review.dto.DueReviewItem;
import com.codebite.review.dto.ReviewHistoryItem;
import com.codebite.review.entity.ReviewSource;
import com.codebite.review.dto.ReviewStateResponse;
import com.codebite.review.entity.Confidence;
import com.codebite.review.repository.ProblemReviewStateRepository;
import com.codebite.review.repository.ReviewRepository;
import com.codebite.review.service.ReviewService;
import com.codebite.submission.entity.Submission;
import com.codebite.submission.entity.SubmissionStatus;
import com.codebite.submission.repository.SubmissionRepository;
import com.codebite.user.entity.Role;
import com.codebite.user.entity.User;
import com.codebite.user.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RecallService} on the migrated H2 database and the committed pilot Recall Set
 * ({@code snack-drawer-pair}; {@code rotting-donuts} has none), asserted through what
 * {@link ReviewService} reads back: the Due date, Mastered, the Review Streak and stats.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RecallServiceTest {

    static final String PILOT = "snack-drawer-pair";
    static final String WITHOUT_SET = "rotting-donuts";

    @Autowired ProblemRepository problemRepository;
    @Autowired TestCaseRepository testCaseRepository;
    @Autowired SubmissionRepository submissionRepository;
    @Autowired UserRepository userRepository;
    @Autowired RecallSets recallSets;
    @Autowired UserProgress userProgress;
    @Autowired RecallRepository recallRepository;
    @Autowired RecallAnswerRepository recallAnswerRepository;
    @Autowired ReviewRepository reviewRepository;
    @Autowired ProblemReviewStateRepository stateRepository;
    @Autowired ChoiceTokens tokens;

    final MovableClock clock = new MovableClock(Instant.parse("2026-03-02T12:00:00Z"));
    final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    ReviewService reviews;
    RecallService recalls;
    User user;

    @BeforeEach
    void setUp() {
        reviews = new ReviewService(stateRepository, problemRepository, submissionRepository, reviewRepository,
                recallSets, clock);
        recalls = new RecallService(problemRepository, recallSets, userProgress, submissionRepository, userRepository,
                recallRepository, recallAnswerRepository, reviews, clock, meters, tokens, new Random(7));
        user = new User();
        user.setUsername("recaller");
        user.setEmail("recaller@test.com");
        user.setRole(Role.USER);
        user = userRepository.save(user);
    }

    @Test
    void aConfirmedRecallMovesTheDueDate() {
        solve(PILOT, "python");
        Answered answered = recall(0);

        recalls.finish(PILOT, user.getId(), answered.recallId(), Confidence.GOOD);

        ReviewStateResponse state = reviews.getReviewState(PILOT, user.getId()).orElseThrow();
        assertEquals(1, state.reviewCount());
        assertEquals(Confidence.GOOD, state.lastConfidence());
        assertEquals(clock.instant().plus(Duration.ofDays(2)), state.nextDueAt()); // a first Good: 2 days
    }

    @Test
    void confirmedRecallsCanMakeTheProblemMastered() {
        solve(PILOT, "python");
        for (int i = 0; i < 3; i++) {
            recalls.finish(PILOT, user.getId(), recall(0).recallId(), Confidence.EASY);
            clock.advance(Duration.ofDays(5));
        }

        // Easy 4 days, Easy 10, Easy 35: three Reviews, the last two Easy, 30 days or more.
        assertTrue(reviews.getReviewState(PILOT, user.getId()).orElseThrow().mastered());
    }

    @Test
    void aConfirmedRecallCountsAsAReviewDayForTheStreakAndInStats() {
        solve(PILOT, "python");
        recalls.finish(PILOT, user.getId(), recall(1).recallId(), Confidence.HARD);
        clock.advance(Duration.ofDays(1));
        recalls.finish(PILOT, user.getId(), recall(0).recallId(), Confidence.GOOD);

        ReviewStatsResponse stats = reviews.getStats(user.getId());
        assertEquals(2, stats.totalReviews());
        assertEquals(2, stats.currentStreak());
        assertEquals(List.of(new ActivityDay(LocalDate.parse("2026-03-02"), 1), new ActivityDay(LocalDate.parse("2026-03-03"), 1)),
                reviews.getReviewActivity(user.getId(), 12));
        assertEquals(2, reviews.getReviewHistory(PILOT, user.getId()).size());
        assertEquals(2, reviews.getFilteredHistory(user.getId(), null, null, null, 0, 20).getTotalElements());
    }

    @Test
    void theSuggestionIsGoodWhenAllRight_HardForOneWrong_AgainForTwoOrMore_neverEasy() {
        solve(PILOT, "python");
        assertEquals(new RecallResult(4, 4, Confidence.GOOD, Map.of(
                        Confidence.AGAIN, 1, Confidence.HARD, 1, Confidence.GOOD, 2, Confidence.EASY, 4)),
                recall(0).result());
        assertEquals(Confidence.HARD, recall(1).result().suggested());
        assertEquals(3, recall(1).result().score());
        assertEquals(Confidence.AGAIN, recall(2).result().suggested());
        assertEquals(Confidence.AGAIN, recall(4).result().suggested());
        assertEquals(0, recall(4).result().score());
    }

    @Test
    void eachAnswerSaysWhetherItWasRight_theRightChoice_andWhyThePickedOneIs() {
        solve(PILOT, "python");
        RecallResponse started = recalls.start(PILOT, user.getId());
        String questionId = started.questions().get(0).id();
        String wrong = choice(questionId, false);

        RecallAnswerResponse feedback = recalls.answer(PILOT, user.getId(), started.recallId(), questionId,
                token(started.recallId(), questionId, wrong));

        assertFalse(feedback.right());
        assertEquals(token(started.recallId(), questionId, choice(questionId, true)), feedback.rightChoiceId());
        assertEquals(explanation(questionId, wrong), feedback.explanation());
        assertNull(feedback.result()); // not the last question
    }

    @Test
    void codeChoicesComeInTheLanguageOfTheLatestAcceptedSubmission() {
        solve(PILOT, "java");
        solve(PILOT, "cpp");
        submit(PILOT, "python", SubmissionStatus.WRONG_ANSWER);

        assertEquals("cpp", recalls.start(PILOT, user.getId()).language());
    }

    @Test
    void aRecallLeftBeforeConfirmingMakesNoReview() {
        solve(PILOT, "python");
        recall(0); // every question answered, never confirmed
        RecallResponse halfway = recalls.start(PILOT, user.getId());
        String questionId = halfway.questions().get(0).id();
        recalls.answer(PILOT, user.getId(), halfway.recallId(), questionId,
                token(halfway.recallId(), questionId, choice(questionId, true)));

        assertTrue(reviews.getReviewState(PILOT, user.getId()).isEmpty());
        assertEquals(0, reviews.getStats(user.getId()).totalReviews());
    }

    @Test
    void aRecallCannotBeConfirmedBeforeEveryQuestionIsAnswered() {
        solve(PILOT, "python");
        RecallResponse started = recalls.start(PILOT, user.getId());

        assertThrows(InvalidStateException.class,
                () -> recalls.finish(PILOT, user.getId(), started.recallId(), Confidence.GOOD));
        assertTrue(reviews.getReviewState(PILOT, user.getId()).isEmpty());
    }

    @Test
    void aRecallMakesAtMostOneReview() {
        solve(PILOT, "python");
        Long recallId = recall(0).recallId();
        recalls.finish(PILOT, user.getId(), recallId, Confidence.GOOD);

        assertThrows(InvalidStateException.class,
                () -> recalls.finish(PILOT, user.getId(), recallId, Confidence.EASY));
        assertEquals(1, reviews.getStats(user.getId()).totalReviews());
    }

    @Test
    void anUnsolvedProblemIsRefused() {
        submit(PILOT, "python", SubmissionStatus.WRONG_ANSWER);

        assertThrows(InvalidStateException.class, () -> recalls.start(PILOT, user.getId()));
    }

    @Test
    void aProblemWithoutARecallSetIsRefused() {
        solve(WITHOUT_SET, "python");

        assertThrows(ResourceNotFoundException.class, () -> recalls.start(WITHOUT_SET, user.getId()));
    }

    @Test
    void anotherUsersRecallIsNotFound() {
        solve(PILOT, "python");
        Long recallId = recall(0).recallId();
        User other = new User();
        other.setUsername("other");
        other.setEmail("other@test.com");
        other.setRole(Role.USER);
        Long otherId = userRepository.save(other).getId();

        assertThrows(ResourceNotFoundException.class,
                () -> recalls.finish(PILOT, otherId, recallId, Confidence.GOOD));
    }

    @Test
    void anAdminStartingARecallGetsAPreview_sameQuestionsAndFeedback_storingNothing() {
        User admin = new User();
        admin.setUsername("admin");
        admin.setEmail("admin@test.com");
        admin.setRole(Role.ADMIN);
        Long adminId = userRepository.save(admin).getId(); // never Solved it

        RecallResponse started = recalls.start(PILOT, adminId);
        assertTrue(started.preview());
        assertNull(started.recallId());
        List<String> questionIds = started.questions().stream().map(q -> q.id()).toList();
        List<RecallAnswerRequest> given = new ArrayList<>();
        RecallAnswerResponse feedback = null;
        for (int i = 0; i < questionIds.size(); i++) {
            String questionId = questionIds.get(i);
            String picked = choice(questionId, i != 0); // the first one wrong
            given.add(new RecallAnswerRequest(questionId, tokens.forPreview(adminId).token(questionId, picked)));
            feedback = recalls.previewAnswer(PILOT, adminId, new RecallPreviewAnswerRequest(questionIds, given));
            assertEquals(i != 0, feedback.right());
            assertEquals(tokens.forPreview(adminId).token(questionId, choice(questionId, true)), feedback.rightChoiceId());
            assertEquals(explanation(questionId, picked), feedback.explanation());
            assertEquals(i == questionIds.size() - 1, feedback.result() != null);
        }
        assertEquals(Confidence.HARD, feedback.result().suggested());
        assertEquals(questionIds.size() - 1, feedback.result().score());

        assertEquals(0, recallRepository.countByUserId(adminId)); // no Recall, so no answers either
        assertTrue(reviews.getReviewState(PILOT, adminId).isEmpty());
        assertEquals(0, reviews.getStats(adminId).totalReviews());
        assertTrue(meters.find("codebite.recall.answers").counters().isEmpty());
    }

    @Test
    void aPreviewAnswerIsRefusedToAUser() {
        solve(PILOT, "python");
        RecallResponse started = recalls.start(PILOT, user.getId());
        assertFalse(started.preview());
        String questionId = started.questions().get(0).id();

        assertThrows(InvalidStateException.class, () -> recalls.previewAnswer(PILOT, user.getId(),
                new RecallPreviewAnswerRequest(List.of(questionId),
                        List.of(new RecallAnswerRequest(questionId, choice(questionId, true))))));
    }

    @Test
    void historyItemsFromARecallCarryThatSource() {
        solve(PILOT, "python");
        Long submissionId = submissionRepository.findByUserIdAndProblemIdOrderByCreatedAtDesc(
                user.getId(), problem(PILOT).getId()).get(0).getId();
        reviews.setReview(submissionId, user.getId(), Confidence.HARD, null);
        clock.advance(Duration.ofHours(1));
        recalls.finish(PILOT, user.getId(), recall(0).recallId(), Confidence.GOOD);

        List<ReviewHistoryItem> history = reviews.getFilteredHistory(user.getId(), null, null, null, 0, 20).getContent();
        assertEquals(Set.of(ReviewSource.SUBMISSION, ReviewSource.RECALL),
                history.stream().map(ReviewHistoryItem::source).collect(Collectors.toSet()));
        ReviewHistoryItem fromRecall = history.stream().filter(h -> h.source() == ReviewSource.RECALL).findFirst().orElseThrow();
        assertEquals(Confidence.GOOD, fromRecall.confidence());
        assertNull(fromRecall.submissionId());
    }

    @Test
    void dueItemsSayWhetherTheirProblemHasARecallSet() {
        solve(PILOT, "python");
        recalls.finish(PILOT, user.getId(), recall(0).recallId(), Confidence.AGAIN);
        solve(WITHOUT_SET, "python");
        Long submissionId = submissionRepository.findByUserIdAndProblemIdOrderByCreatedAtDesc(
                user.getId(), problem(WITHOUT_SET).getId()).get(0).getId();
        reviews.setReview(submissionId, user.getId(), Confidence.AGAIN, null);
        clock.advance(Duration.ofDays(2));

        Map<String, Boolean> hasSet = reviews.getDueReviews(user.getId(), 0, 20).getContent().stream()
                .collect(Collectors.toMap(DueReviewItem::slug, DueReviewItem::hasRecallSet));
        assertEquals(Map.of(PILOT, true, WITHOUT_SET, false), hasSet);
    }

    @Test
    void eachAnswerIsCountedWithItsProblemQuestionAndWhetherItWasRight() {
        solve(PILOT, "python");
        RecallResponse started = recalls.start(PILOT, user.getId());
        String first = started.questions().get(0).id();
        String second = started.questions().get(1).id();

        recalls.answer(PILOT, user.getId(), started.recallId(), first, token(started.recallId(), first, choice(first, true)));
        recalls.answer(PILOT, user.getId(), started.recallId(), second, token(started.recallId(), second, choice(second, false)));

        assertEquals(1.0, answers(first, "right"));
        assertEquals(0.0, answers(first, "wrong"));
        assertEquals(1.0, answers(second, "wrong"));
        assertEquals(2, meters.find("codebite.recall.answers").counters().size());
        assertTrue(meters.find("codebite.recall.answers").counters().stream()
                .allMatch(c -> c.getId().getTags().stream().noneMatch(t -> t.getKey().equals("user"))));
    }

    @Test
    void aStartedRecallNamesTheLatestAcceptedSubmission_forTheLinkAtTheEnd() {
        solve(PILOT, "java");
        clock.advance(Duration.ofMinutes(1));
        solve(PILOT, "cpp");
        Long latest = submissionRepository.findByUserIdAndProblemIdOrderByCreatedAtDesc(
                user.getId(), problem(PILOT).getId()).stream()
                .filter(s -> s.getLanguage().equals("cpp")).findFirst().orElseThrow().getId();

        assertEquals(latest, recalls.start(PILOT, user.getId()).acceptedSubmissionId());
    }

    double answers(String questionId, String outcome) {
        var counter = meters.find("codebite.recall.answers")
                .tags("problem", PILOT, "question", questionId, "outcome", outcome).counter();
        return counter == null ? 0.0 : counter.count();
    }

    @Test
    void aQuestionAnsweredWrongLastTimeIsAskedFirstNextTime() {
        solve(PILOT, "python");
        String missed = recall(1).started().questions().get(0).id();

        for (long seed = 1; seed <= 5; seed++) {
            assertEquals(missed, questionIds(startWithSeed(seed)).get(0), "seed " + seed);
        }
    }

    @Test
    void questionsJustAnsweredRightAreAskedAfterUnseenOnes() {
        solve(PILOT, "python"); // the pilot has 8 questions: 4 answered right, 4 never asked
        List<String> answeredRight = questionIds(recall(0).started());

        for (long seed = 1; seed <= 5; seed++) {
            List<String> next = questionIds(startWithSeed(seed));
            assertTrue(next.stream().noneMatch(answeredRight::contains), "seed " + seed + ": " + next);
        }
    }

    @Test
    void aWrongAnswerInARecallLeftHalfwayIsAskedFirstNextTime() {
        solve(PILOT, "python");
        recall(0);
        RecallResponse halfway = recalls.start(PILOT, user.getId());
        String missed = halfway.questions().get(0).id();
        recalls.answer(PILOT, user.getId(), halfway.recallId(), missed,
                token(halfway.recallId(), missed, choice(missed, false)));

        for (long seed = 1; seed <= 5; seed++) {
            assertEquals(missed, questionIds(startWithSeed(seed)).get(0), "seed " + seed);
        }
    }

    @Test
    void anAnswerToAQuestionNoLongerInTheSetChangesNothing() {
        solve(PILOT, "python");
        String missed = recall(1).started().questions().get(0).id();
        List<String> before = questionIds(startWithSeed(11));

        Recall gone = recallRepository.save(Recall.start(user.getId(), problem(PILOT).getId(),
                List.of("removed-question"), clock.instant()));
        recallAnswerRepository.save(RecallAnswer.of(gone.getId(), "removed-question", "a", false, clock.instant()));

        List<String> after = questionIds(startWithSeed(11));
        assertEquals(before, after);
        assertEquals(missed, after.get(0));
    }

    @Test
    void choicesAreShuffledPerRecall_andTheRightOneIsStillJudgedRight() {
        solve(PILOT, "python");
        RecallResponse first = startWithSeed(1);
        RecallResponse second = startWithSeed(2);

        Map<String, List<String>> firstOrders = choiceOrders(first);
        Map<String, List<String>> secondOrders = choiceOrders(second);
        assertTrue(secondOrders.entrySet().stream()
                        .anyMatch(e -> firstOrders.containsKey(e.getKey()) && !firstOrders.get(e.getKey()).equals(e.getValue())),
                "no shared question shows its choices in another order: " + firstOrders + " / " + secondOrders);
        for (String questionId : questionIds(second)) {
            assertTrue(recalls.answer(PILOT, user.getId(), second.recallId(), questionId,
                    token(second.recallId(), questionId, choice(questionId, true))).right());
        }
    }

    @Test
    void aUserCanRecallOnlyASolvedProblemWithARecallSet() {
        assertFalse(recalls.canRecall(PILOT, user.getId()));
        submit(PILOT, "python", SubmissionStatus.WRONG_ANSWER);
        assertFalse(recalls.canRecall(PILOT, user.getId()));
        solve(WITHOUT_SET, "python");
        assertFalse(recalls.canRecall(WITHOUT_SET, user.getId()));

        solve(PILOT, "python");
        assertTrue(recalls.canRecall(PILOT, user.getId()));
    }

    @Test
    void anAdminCanRecallAnyProblemWithARecallSet_asAPreview() {
        User admin = new User();
        admin.setUsername("admin");
        admin.setEmail("admin@test.com");
        admin.setRole(Role.ADMIN);
        Long adminId = userRepository.save(admin).getId(); // never Solved anything

        assertTrue(recalls.canRecall(PILOT, adminId));
        assertFalse(recalls.canRecall(WITHOUT_SET, adminId));
    }

    // --- helpers ---

    Map<String, List<String>> choiceOrders(RecallResponse started) {
        return started.questions().stream().collect(java.util.stream.Collectors.toMap(
                q -> q.id(), q -> q.choices().stream().map(c -> setChoiceId(started.recallId(), q.id(), c.id())).toList()));
    }

    /** The token a Recall's page knows a choice of the pilot set by. */
    String token(Long recallId, String questionId, String choiceId) {
        return tokens.forRecall(recallId).token(questionId, choiceId);
    }

    /** The pilot set's own id of the choice a Recall's page knows by {@code token}. */
    String setChoiceId(Long recallId, String questionId, String token) {
        RecallSet.Question question = recallSets.set(PILOT).orElseThrow().question(questionId).orElseThrow();
        return tokens.forRecall(recallId).choice(question, token).orElseThrow().id();
    }

    /** Starts a Recall on the pilot with a service whose picking draws from {@code new Random(seed)}. */
    RecallResponse startWithSeed(long seed) {
        return new RecallService(problemRepository, recallSets, userProgress, submissionRepository, userRepository,
                recallRepository, recallAnswerRepository, reviews, clock, meters, tokens, new Random(seed)).start(PILOT, user.getId());
    }

    List<String> questionIds(RecallResponse started) {
        return started.questions().stream().map(q -> q.id()).toList();
    }

    Map<String, String> explanation(String questionId, String choiceId) {
        for (JsonNode question : recallSets.of(PILOT).orElseThrow().get("questions")) {
            if (!question.get("id").asText().equals(questionId)) continue;
            for (JsonNode choice : question.get("choices")) {
                if (choice.get("id").asText().equals(choiceId)) {
                    return Map.of("en", choice.get("explanation").get("en").asText(),
                            "ko", choice.get("explanation").get("ko").asText());
                }
            }
        }
        throw new AssertionError("no such choice: " + questionId + "/" + choiceId);
    }

    Problem problem(String slug) {
        return problemRepository.findBySlugOrFormerSlug(slug).orElseThrow();
    }

    void solve(String slug, String language) {
        submit(slug, language, SubmissionStatus.ACCEPTED);
    }

    void submit(String slug, String language, SubmissionStatus status) {
        Problem problem = problem(slug);
        TestCase testCase = testCaseRepository.findByProblemIdOrderByOrderIndexAsc(problem.getId()).get(0);
        Submission submission = Submission.pending(user, problem, language, "code");
        submission.grade(Verdict.of(List.of(new CaseVerdict(status, true, "", null, null, 1, 1))), List.of(testCase));
        submissionRepository.save(submission);
    }

    /** The choice of {@code questionId} in the pilot set that is right ({@code right}) or a wrong one. */
    String choice(String questionId, boolean right) {
        for (JsonNode question : recallSets.of(PILOT).orElseThrow().get("questions")) {
            if (!question.get("id").asText().equals(questionId)) continue;
            for (JsonNode choice : question.get("choices")) {
                if (choice.get("right").asBoolean() == right) return choice.get("id").asText();
            }
        }
        throw new AssertionError("no such question: " + questionId);
    }

    /** Starts a Recall on the pilot and answers its questions, the first {@code wrong} of them wrongly. */
    Answered recall(int wrong) {
        RecallResponse started = recalls.start(PILOT, user.getId());
        RecallAnswerResponse last = null;
        for (int i = 0; i < started.questions().size(); i++) {
            String questionId = started.questions().get(i).id();
            last = recalls.answer(PILOT, user.getId(), started.recallId(), questionId,
                    token(started.recallId(), questionId, choice(questionId, i >= wrong)));
        }
        return new Answered(started, last.result());
    }

    record Answered(RecallResponse started, RecallResult result) {
        Long recallId() {
            return started.recallId();
        }
    }

    /** A Clock the test moves forward. */
    static final class MovableClock extends Clock {
        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
