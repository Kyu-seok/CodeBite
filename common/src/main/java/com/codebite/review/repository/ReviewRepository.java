package com.codebite.review.repository;

import com.codebite.common.time.DayCount;
import com.codebite.problem.entity.Difficulty;
import com.codebite.review.entity.Confidence;
import com.codebite.review.entity.Review;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Reviews, from a submission or a Recall alike: every read of them goes through here. */
public interface ReviewRepository extends Repository<Review, Long> {

    Review save(Review review);

    void delete(Review review);

    /** The Review of one submission, if it has been rated. */
    Optional<Review> findBySubmissionId(Long submissionId);

    /** The Reviews of these submissions, for listing their Confidences. */
    List<Review> findBySubmissionIdIn(Collection<Long> submissionIds);

    // SM-2 replay: a (user, problem)'s Reviews in chronological rating order.
    List<Review> findByUserIdAndProblemIdOrderByReviewedAtAsc(Long userId, Long problemId);

    // Reviews stats: total Reviews recorded by this user.
    @Query("SELECT COUNT(r) FROM Review r WHERE r.user.id = :userId")
    long countRated(@Param("userId") Long userId);

    // Reviews stats: total solve time across rated submissions (seconds).
    @Query("SELECT COALESCE(SUM(s.solveTimeSeconds), 0) FROM Review r JOIN r.submission s " +
           "WHERE r.user.id = :userId AND s.solveTimeSeconds IS NOT NULL")
    long sumSolveTimeSecondsForRated(@Param("userId") Long userId);

    // Reviews stats: distinct local-dates a user has logged at least one Review on, in no
    // particular order.
    @Query("SELECT DISTINCT CAST(r.reviewedAt AS LocalDate) FROM Review r WHERE r.user.id = :userId")
    List<LocalDate> findDistinctReviewDates(@Param("userId") Long userId);

    // Reviews stats: daily Review counts for the heatmap; a day without any is absent.
    @Query("SELECT new com.codebite.common.time.DayCount(CAST(r.reviewedAt AS LocalDate), COUNT(r)) " +
           "FROM Review r " +
           "WHERE r.user.id = :userId AND r.reviewedAt >= :since " +
           "GROUP BY CAST(r.reviewedAt AS LocalDate) " +
           "ORDER BY CAST(r.reviewedAt AS LocalDate)")
    List<DayCount> countDailyReviews(@Param("userId") Long userId, @Param("since") Instant since);

    // Reviews stats: per-tag confidence distribution, one row per (tag, confidence) that occurs.
    @Query("SELECT new com.codebite.review.repository.TagConfidenceCount(t.slug, t.name, r.confidence, COUNT(r)) " +
           "FROM Review r JOIN r.problem p JOIN p.tags t " +
           "WHERE r.user.id = :userId " +
           "GROUP BY t.slug, t.name, r.confidence")
    List<TagConfidenceCount> countConfidenceByTag(@Param("userId") Long userId);

    // Reviews history feed: Reviews filtered by optional tag/difficulty/confidence.
    // Each filter applies only when its parameter is non-null.
    @Query(value = "SELECT r FROM Review r JOIN FETCH r.problem p LEFT JOIN FETCH r.submission " +
           "WHERE r.user.id = :userId " +
           "AND (:confidence IS NULL OR r.confidence = :confidence) " +
           "AND (:difficulty IS NULL OR p.difficulty = :difficulty) " +
           "AND (:tagSlug IS NULL OR EXISTS (SELECT 1 FROM p.tags t WHERE t.slug = :tagSlug)) " +
           "ORDER BY r.reviewedAt DESC",
           countQuery = "SELECT COUNT(r) FROM Review r JOIN r.problem p " +
           "WHERE r.user.id = :userId " +
           "AND (:confidence IS NULL OR r.confidence = :confidence) " +
           "AND (:difficulty IS NULL OR p.difficulty = :difficulty) " +
           "AND (:tagSlug IS NULL OR EXISTS (SELECT 1 FROM p.tags t WHERE t.slug = :tagSlug))")
    Page<Review> findRatedFiltered(
            @Param("userId") Long userId,
            @Param("confidence") Confidence confidence,
            @Param("difficulty") Difficulty difficulty,
            @Param("tagSlug") String tagSlug,
            Pageable pageable);
}
