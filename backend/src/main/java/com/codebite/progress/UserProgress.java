package com.codebite.progress;

import com.codebite.problem.entity.Curation;
import com.codebite.problem.entity.Difficulty;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * A user's Progress: the problems they have Solved or Attempted. The one place that says what
 * those words mean, in queries over {@code submissions} bounded to one user, and in
 * {@link #signUpsSince}, the one read across users (each sign-up's first Accepted submission).
 *
 * <p>Invariants, held by every method here:
 * <ul>
 *   <li><strong>Solved</strong>: at least one Accepted submission to the problem. Two Accepted
 *       submissions to one problem are one Solved problem.</li>
 *   <li><strong>Attempted</strong>: a graded submission to the problem but never an Accepted one.
 *       PENDING is neither Solved nor Attempted.</li>
 *   <li>The user's own reads ({@link #statusByProblem}, {@link #solvedProblemIds},
 *       {@link #solvedByDifficulty}, {@link #solvedByTag}) count every submission they made, an
 *       admin's included: an admin who solves a problem sees it Solved.</li>
 *   <li>The reads behind site figures ({@link #aggregate} for {@code user_stats} and the
 *       leaderboard, {@link #signUpsSince} for the onboarding figure) leave out admin submissions,
 *       which are mostly validation runs and would skew what other users see.</li>
 *   <li>{@link #statusByProblem} has no published filter: the caller passes the ids it shows.
 *       {@link #solvedByDifficulty} and {@link #solvedByTag} count published problems only,
 *       because they are shown against the published totals.</li>
 *   <li><strong>Activity</strong> is every submission the user made, whatever its status and
 *       whoever made it: the "did you show up" heatmap, not the Streak. Days are UTC calendar days
 *       (ADR 0001), bucketed in Java from the submission's instant, never by casting in SQL, whose
 *       day would depend on the database session's timezone.</li>
 *   <li>{@link #aggregate} is over graded, non-admin submissions: what {@code StatsService}
 *       writes to {@code user_stats}, so the consumer and the readers share one definition.</li>
 * </ul>
 *
 * <p>The projection records are instantiated by Hibernate from the select list, so their
 * components are the boxed types the columns come back as.
 */
@Service
public class UserProgress {

    public enum Status { SOLVED, ATTEMPTED }

    /** One problem the user has a graded submission to, and how many of them were Accepted. */
    public record ProblemStatus(Long problemId, Long accepted) {
        public Status status() {
            return accepted > 0 ? Status.SOLVED : Status.ATTEMPTED;
        }
    }

    /** Solved published problems of one difficulty. */
    public record DifficultySolved(Difficulty difficulty, Long solved) {
    }

    /** Solved published problems carrying one tag. */
    public record TagProgress(String slug, String name, Long solved) {
    }

    /** How many submissions the user made on one UTC day. */
    public record ActivityDay(LocalDate day, int submissions) {
    }

    /**
     * The user's graded, non-admin submissions in one row: problems Solved, problems Attempted or
     * Solved, submissions made, submissions Accepted, and when the latest Accepted one was made
     * (null when none). Every count is 0 for a user with no such submission.
     */
    public record Aggregate(Long solved, Long attempted, Long total, Long accepted, Instant lastSolvedAt) {
    }

    private static final String GRADED = "s.status <> com.codebite.submission.entity.SubmissionStatus.PENDING";
    private static final String ACCEPTED = "s.status = com.codebite.submission.entity.SubmissionStatus.ACCEPTED";
    /** ANDed onto {@link #GRADED} or {@link #ACCEPTED} in the reads behind site figures only. */
    private static final String SITE_FIGURE = "s.adminSubmission = false";

    /**
     * A non-admin user's sign-up and their first Accepted, non-admin submission, or null when they
     * have none: the row behind the admin dashboard's onboarding success figure.
     */
    public record SignUp(Instant signedUpAt, Instant firstAcceptedAt) {
    }

    @PersistenceContext
    private EntityManager entityManager;

    /** Status of each of the given problems; a problem absent from the result was never graded. */
    @Transactional(readOnly = true)
    public Map<Long, Status> statusByProblem(Long userId, Collection<Long> problemIds) {
        Map<Long, Status> statuses = new HashMap<>();
        if (problemIds.isEmpty()) {
            return statuses;
        }
        var rows = entityManager.createQuery(
                        "SELECT s.problem.id, "
                                + "SUM(CASE WHEN s.status = com.codebite.submission.entity.SubmissionStatus.ACCEPTED THEN 1 ELSE 0 END) "
                                + "FROM Submission s WHERE s.user.id = :userId AND s.problem.id IN :problemIds "
                                + "AND " + GRADED + " GROUP BY s.problem.id",
                        ProblemStatus.class)
                .setParameter("userId", userId)
                .setParameter("problemIds", problemIds)
                .getResultList();
        for (ProblemStatus row : rows) {
            statuses.put(row.problemId(), row.status());
        }
        return statuses;
    }

    /**
     * Solved published problems per difficulty, with a difficulty absent when none is Solved.
     * {@code curation} limits the count to that curation's problems, which leaves out the Tutorial
     * Problem; with none, it counts like any other.
     */
    @Transactional(readOnly = true)
    public Map<Difficulty, Integer> solvedByDifficulty(Long userId, Optional<Curation> curation) {
        String jpql = "SELECT p.difficulty, COUNT(DISTINCT p.id) FROM Submission s JOIN s.problem p "
                + "WHERE s.user.id = :userId AND " + ACCEPTED + " AND p.published = true "
                + (curation.isPresent() ? "AND p.problemNumber BETWEEN :firstNumber AND :lastNumber " : "")
                + "GROUP BY p.difficulty";
        var query = entityManager.createQuery(jpql, DifficultySolved.class).setParameter("userId", userId);
        curation.ifPresent(c -> query
                .setParameter("firstNumber", c.firstNumber())
                .setParameter("lastNumber", c.lastNumber()));
        Map<Difficulty, Integer> solved = new EnumMap<>(Difficulty.class);
        for (DifficultySolved row : query.getResultList()) {
            solved.put(row.difficulty(), row.solved().intValue());
        }
        return solved;
    }

    /** Solved published problems per tag, in no particular order; a tag with none Solved is absent. */
    @Transactional(readOnly = true)
    public List<TagProgress> solvedByTag(Long userId) {
        return entityManager.createQuery(
                        "SELECT t.slug, t.name, COUNT(DISTINCT p.id) "
                                + "FROM Submission s JOIN s.problem p JOIN p.tags t "
                                + "WHERE s.user.id = :userId AND " + ACCEPTED + " AND p.published = true "
                                + "GROUP BY t.slug, t.name",
                        TagProgress.class)
                .setParameter("userId", userId)
                .getResultList();
    }

    /** Activity per UTC day from {@code since} (inclusive) on, oldest first; days without any are absent. */
    @Transactional(readOnly = true)
    public List<ActivityDay> activity(Long userId, Instant since) {
        List<Instant> submittedAt = entityManager.createQuery(
                        "SELECT s.createdAt FROM Submission s WHERE s.user.id = :userId AND s.createdAt >= :since",
                        Instant.class)
                .setParameter("userId", userId)
                .setParameter("since", since)
                .getResultList();
        Map<LocalDate, Integer> perDay = new TreeMap<>();
        for (Instant at : submittedAt) {
            perDay.merge(at.atZone(ZoneOffset.UTC).toLocalDate(), 1, Integer::sum);
        }
        List<ActivityDay> days = new ArrayList<>(perDay.size());
        perDay.forEach((day, count) -> days.add(new ActivityDay(day, count)));
        return days;
    }

    /** One row, always: see {@link Aggregate}. */
    @Transactional(readOnly = true)
    public Aggregate aggregate(Long userId) {
        return entityManager.createQuery(
                        "SELECT COUNT(DISTINCT CASE WHEN s.status = com.codebite.submission.entity.SubmissionStatus.ACCEPTED THEN s.problem.id END), "
                                + "COUNT(DISTINCT s.problem.id), "
                                + "COUNT(s), "
                                + "COALESCE(SUM(CASE WHEN s.status = com.codebite.submission.entity.SubmissionStatus.ACCEPTED THEN 1 ELSE 0 END), 0L), "
                                + "MAX(CASE WHEN s.status = com.codebite.submission.entity.SubmissionStatus.ACCEPTED THEN s.createdAt END) "
                                + "FROM Submission s WHERE s.user.id = :userId AND " + GRADED + " AND " + SITE_FIGURE,
                        Aggregate.class)
                .setParameter("userId", userId)
                .getSingleResult();
    }

    /** Every non-admin user who signed up from {@code since} (inclusive) on, with their first Accepted submission. */
    @Transactional(readOnly = true)
    public List<SignUp> signUpsSince(Instant since) {
        return entityManager.createQuery(
                        "SELECT new com.codebite.progress.UserProgress$SignUp(u.createdAt, MIN(s.createdAt)) "
                                + "FROM User u LEFT JOIN Submission s ON s.user.id = u.id AND " + ACCEPTED + " AND " + SITE_FIGURE + " "
                                + "WHERE u.createdAt >= :since AND u.role <> com.codebite.user.entity.Role.ADMIN "
                                + "GROUP BY u.id, u.createdAt",
                        SignUp.class)
                .setParameter("since", since)
                .getResultList();
    }

    /** Every problem the user has Solved, published or not. */
    @Transactional(readOnly = true)
    public Set<Long> solvedProblemIds(Long userId) {
        return new HashSet<>(entityManager.createQuery(
                        "SELECT DISTINCT s.problem.id FROM Submission s WHERE s.user.id = :userId "
                                + "AND " + ACCEPTED,
                        Long.class)
                .setParameter("userId", userId)
                .getResultList());
    }
}
