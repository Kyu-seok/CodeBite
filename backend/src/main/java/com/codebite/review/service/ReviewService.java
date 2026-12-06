package com.codebite.review.service;

import com.codebite.common.exception.ResourceNotFoundException;
import com.codebite.common.exception.UnsupportedValueException;
import com.codebite.common.time.DayRuns;
import com.codebite.common.time.UtcDay;
import com.codebite.problem.entity.Difficulty;
import com.codebite.problem.entity.Problem;
import com.codebite.problem.entity.Tag;
import com.codebite.problem.repository.ProblemRepository;
import com.codebite.problem.service.RecallSets;
import com.codebite.profile.dto.ActivityDay;
import com.codebite.review.dto.DueReviewItem;
import com.codebite.review.dto.RatingHistoryItem;
import com.codebite.review.dto.ReviewHistoryItem;
import com.codebite.review.dto.ReviewSource;
import com.codebite.review.dto.ReviewStateResponse;
import com.codebite.review.dto.ReviewStatsResponse;
import com.codebite.review.dto.TagConfidenceItem;
import com.codebite.review.entity.Confidence;
import com.codebite.review.entity.ProblemReviewState;
import com.codebite.review.entity.Review;
import com.codebite.review.repository.ProblemReviewStateRepository;
import com.codebite.review.repository.ReviewRepository;
import com.codebite.review.schedule.ReviewSchedule;
import com.codebite.submission.entity.Submission;
import com.codebite.submission.entity.SubmissionStatus;
import com.codebite.submission.repository.SubmissionRepository;
import com.codebite.user.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class ReviewService {

    private final ProblemReviewStateRepository stateRepository;
    private final ProblemRepository problemRepository;
    private final SubmissionRepository submissionRepository;
    private final ReviewRepository reviewRepository;
    private final RecallSets recallSets;
    private final Clock clock;

    public ReviewService(ProblemReviewStateRepository stateRepository,
                         ProblemRepository problemRepository,
                         SubmissionRepository submissionRepository,
                         ReviewRepository reviewRepository,
                         RecallSets recallSets,
                         Clock clock) {
        this.stateRepository = stateRepository;
        this.problemRepository = problemRepository;
        this.submissionRepository = submissionRepository;
        this.reviewRepository = reviewRepository;
        this.recallSets = recallSets;
        this.clock = clock;
    }

    @Transactional
    public ReviewStateResponse setReview(Long submissionId, Long userId,
                                         Confidence confidence, String notes) {
        Submission submission = submissionRepository.getOwned(submissionId, userId);
        if (submission.getStatus() == SubmissionStatus.PENDING) {
            throw new UnsupportedValueException("error.review.pending");
        }

        Instant now = clock.instant();
        Review review = reviewRepository.findBySubmissionId(submission.getId())
                .map(earlier -> {
                    earlier.rate(confidence, now);
                    return earlier;
                })
                .orElseGet(() -> Review.ofSubmission(submission, confidence, now));
        if (notes != null) {
            review.setNotes(notes);
            submission.setNotes(notes);
            submissionRepository.save(submission);
        }
        reviewRepository.save(review);

        Long problemId = submission.getProblem().getId();
        ReviewSchedule schedule = ReviewSchedule
                .replay(reviewsExcept(userId, problemId, submission.getId()))
                .rate(confidence, now);
        return toStateResponse(store(userId, problemId, schedule), now);
    }

    /**
     * Makes the one Review a Recall ends with, confirmed {@code confidence} now, and stores the
     * snapshot as {@link #setReview} does: the new Review is replayed last, after every other
     * Review of the problem, whatever its source.
     */
    @Transactional
    public ReviewStateResponse rateRecall(User user, Problem problem, Long recallId, Confidence confidence) {
        Instant now = clock.instant();
        ReviewSchedule schedule = ReviewSchedule
                .replay(reviewsOf(user.getId(), problem.getId()))
                .rate(confidence, now);
        reviewRepository.save(Review.ofRecall(user, problem, recallId, confidence, now));
        return toStateResponse(store(user.getId(), problem.getId(), schedule), now);
    }

    @Transactional
    public void clearReview(Long submissionId, Long userId) {
        Submission submission = submissionRepository.getOwned(submissionId, userId);
        // No-op if already cleared.
        Optional<Review> review = reviewRepository.findBySubmissionId(submission.getId());
        if (review.isEmpty()) return;

        reviewRepository.delete(review.get());

        Long problemId = submission.getProblem().getId();
        store(userId, problemId,
                ReviewSchedule.replay(reviewsExcept(userId, problemId, submission.getId())));
    }

    @Transactional(readOnly = true)
    public Optional<ReviewStateResponse> getReviewState(String slug, Long userId) {
        Problem problem = problemRepository.findBySlugOrFormerSlug(slug)
                .orElseThrow(() -> new ResourceNotFoundException("error.problem.notFound", slug));
        return stateRepository.findByUserIdAndProblemId(userId, problem.getId())
                .map(s -> toStateResponse(s, clock.instant()));
    }

    @Transactional(readOnly = true)
    public Page<ReviewHistoryItem> getFilteredHistory(
            Long userId,
            Confidence confidence,
            Difficulty difficulty,
            String tagSlug,
            int page,
            int size) {
        Page<Review> reviews = reviewRepository.findRatedFiltered(
                userId, confidence, difficulty, tagSlug, PageRequest.of(page, size));
        return reviews.map(this::toHistoryItem);
    }

    /** A Review from a Recall has no submission: its submission fields are null. */
    private ReviewHistoryItem toHistoryItem(Review r) {
        Submission s = r.getSubmission();
        Problem p = r.getProblem();
        List<String> tagSlugs = p.getTags().stream().map(Tag::getSlug).sorted().toList();
        return new ReviewHistoryItem(
                s == null ? null : s.getId(),
                p.getSlug(),
                p.getTitle(),
                p.getProblemNumber(),
                p.getDifficulty(),
                tagSlugs,
                s == null ? null : s.getLanguage(),
                s == null ? null : s.getStatus(),
                r.getConfidence(),
                r.getReviewedAt(),
                s == null ? null : s.getSolveTimeSeconds(),
                s == null ? ReviewSource.RECALL : ReviewSource.SUBMISSION
        );
    }

    @Transactional(readOnly = true)
    public List<RatingHistoryItem> getReviewHistory(String slug, Long userId) {
        Problem problem = problemRepository.findBySlugOrFormerSlug(slug)
                .orElseThrow(() -> new ResourceNotFoundException("error.problem.notFound", slug));
        return reviewRepository
                .findByUserIdAndProblemIdOrderByReviewedAtAsc(userId, problem.getId())
                .stream()
                .map(r -> {
                    Submission s = r.getSubmission(); // null for a Review from a Recall
                    return new RatingHistoryItem(
                            s == null ? null : s.getId(),
                            r.getConfidence(),
                            r.getReviewedAt(),
                            s == null ? null : s.getLanguage(),
                            s == null ? null : s.getStatus());
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<DueReviewItem> getDueReviews(Long userId, int page, int size) {
        Instant now = clock.instant();
        Page<ProblemReviewState> states = stateRepository.findDue(
                userId, now, PageRequest.of(page, size));
        return states.map(s -> toDueItem(s, now));
    }

    @Transactional(readOnly = true)
    public long getDueCount(Long userId) {
        return stateRepository.countDue(userId, clock.instant());
    }

    @Transactional(readOnly = true)
    public List<ActivityDay> getReviewActivity(Long userId, int months) {
        Instant since = clock.instant().minus(months * 30L, ChronoUnit.DAYS);
        return reviewRepository.countDailyReviews(userId, since).stream()
                .map(day -> new ActivityDay(day.day(), (int) day.count()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TagConfidenceItem> getTagConfidenceDistribution(Long userId) {
        return TagConfidences.byTag(reviewRepository.countConfidenceByTag(userId)).stream()
                .sorted((a, b) -> Long.compare(b.total(), a.total()))
                .toList();
    }

    @Transactional(readOnly = true)
    public ReviewStatsResponse getStats(Long userId) {
        long totalReviews = reviewRepository.countRated(userId);
        long totalSolveTimeSeconds = reviewRepository.sumSolveTimeSecondsForRated(userId);
        List<LocalDate> reviewDates = reviewRepository.findDistinctReviewDates(userId);
        int currentStreak = DayRuns.current(reviewDates, UtcDay.today(clock));
        int longestStreak = DayRuns.longest(reviewDates);
        return new ReviewStatsResponse(
                totalReviews, totalSolveTimeSeconds, currentStreak, longestStreak);
    }

    /**
     * Keep problem_review_state for (userId, problemId) as the snapshot of this schedule. The
     * Reviews are the source of truth; the row is deleted when none is left and null is returned.
     */
    private ProblemReviewState store(Long userId, Long problemId, ReviewSchedule schedule) {
        if (schedule.isEmpty()) {
            stateRepository.deleteByUserIdAndProblemId(userId, problemId);
            return null;
        }
        return stateRepository.save(ProblemReviewState.of(userId, problemId, schedule));
    }

    /**
     * The Reviews of the user's other submissions of the problem: a re-rated submission drops
     * its earlier Review, so its new one goes in through {@link ReviewSchedule#rate} last, and
     * a cleared one is simply gone. Neither depends on the submission's own change having been
     * flushed yet.
     */
    private List<com.codebite.review.schedule.Review> reviewsExcept(
            Long userId, Long problemId, Long submissionId) {
        return reviewRepository
                .findByUserIdAndProblemIdOrderByReviewedAtAsc(userId, problemId)
                .stream()
                .filter(r -> !r.isOf(submissionId))
                .map(Review::scheduled)
                .toList();
    }

    /** Every Review of the problem by the user, as the replay reads them. */
    private List<com.codebite.review.schedule.Review> reviewsOf(Long userId, Long problemId) {
        return reviewsExcept(userId, problemId, null);
    }

    /** The Confidence the submission was rated, or null when it has no Review. */
    @Transactional(readOnly = true)
    public Confidence confidenceOf(Long submissionId) {
        return reviewRepository.findBySubmissionId(submissionId).map(Review::getConfidence).orElse(null);
    }

    /** The Confidence of each of these submissions that has a Review; the others are absent. */
    @Transactional(readOnly = true)
    public Map<Long, Confidence> confidencesOf(Collection<Long> submissionIds) {
        if (submissionIds.isEmpty()) return Map.of();
        return reviewRepository.findBySubmissionIdIn(submissionIds).stream()
                .collect(Collectors.toMap(r -> r.getSubmission().getId(), Review::getConfidence));
    }

    /**
     * The interval, in days, each confidence would schedule if the learner rated this
     * submission now. Mirrors {@link #setReview}: the submission's own earlier rating (if any)
     * drops out and the new one is replayed last, after every other rated submission.
     */
    @Transactional(readOnly = true)
    public Map<Confidence, Integer> previewIntervals(Submission submission) {
        List<com.codebite.review.schedule.Review> others = reviewsExcept(
                submission.getUser().getId(), submission.getProblem().getId(), submission.getId());
        return ReviewSchedule.replay(others).preview(clock.instant());
    }

    /**
     * The interval, in days, each Confidence would schedule if the user rated the problem now,
     * after every Review of it: what a Recall offers at its end.
     */
    @Transactional(readOnly = true)
    public Map<Confidence, Integer> previewIntervals(Long userId, Long problemId) {
        return ReviewSchedule.replay(reviewsOf(userId, problemId)).preview(clock.instant());
    }

    private ReviewStateResponse toStateResponse(ProblemReviewState s, Instant now) {
        return new ReviewStateResponse(
                s.getProblemId(),
                s.getReviewCount(),
                s.getEaseFactor(),
                s.getIntervalDays(),
                s.getLastReviewedAt(),
                s.getLastConfidence(),
                s.getNextDueAt(),
                s.isMastered(),
                daysOverdue(s, now)
        );
    }

    private DueReviewItem toDueItem(ProblemReviewState s, Instant now) {
        Problem problem = problemRepository.findById(s.getProblemId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "error.problem.notFound", s.getProblemId()));
        List<String> tagSlugs = problem.getTags().stream().map(Tag::getSlug).sorted().toList();
        return new DueReviewItem(
                problem.getId(),
                problem.getSlug(),
                problem.getTitle(),
                problem.getProblemNumber(),
                problem.getDifficulty(),
                tagSlugs,
                s.getLastConfidence(),
                s.getLastReviewedAt(),
                s.getNextDueAt(),
                daysOverdue(s, now),
                recallSets.has(problem.getSlug())
        );
    }

    /** Whole days past the due moment, 0 before it; the due list and ReviewStateResponse both use it. */
    private static long daysOverdue(ProblemReviewState s, Instant now) {
        return Math.max(0, ChronoUnit.DAYS.between(s.getNextDueAt(), now));
    }
}
