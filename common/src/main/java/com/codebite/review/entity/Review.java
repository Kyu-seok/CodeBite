package com.codebite.review.entity;

import com.codebite.problem.entity.Problem;
import com.codebite.submission.entity.Submission;
import com.codebite.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * A Review (GLOSSARY.md) as stored: a Confidence given at a moment, from exactly one source, a
 * submission (one Review per submission, so re-rating replaces it) or a Recall (ADR 0016). The
 * Review Schedule replays these through {@link #scheduled()}, whatever their source.
 */
@Entity
@Table(name = "reviews")
public class Review {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "problem_id", nullable = false)
    private Problem problem;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "submission_id")
    private Submission submission;

    /** The Recall this Review confirmed; null for a Review of a submission. */
    @Column(name = "recall_id")
    private Long recallId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Confidence confidence;

    @Column(length = 500)
    private String notes;

    @Column(name = "reviewed_at", nullable = false)
    private Instant reviewedAt;

    protected Review() {
    }

    /** The Review of {@code submission}, rated {@code confidence} at {@code at}. */
    public static Review ofSubmission(Submission submission, Confidence confidence, Instant at) {
        Review review = new Review();
        review.user = submission.getUser();
        review.problem = submission.getProblem();
        review.submission = submission;
        review.rate(confidence, at);
        return review;
    }

    /** The Review confirmed at the end of the Recall {@code recallId}, rated {@code confidence} at {@code at}. */
    public static Review ofRecall(User user, Problem problem, Long recallId, Confidence confidence, Instant at) {
        Review review = new Review();
        review.user = user;
        review.problem = problem;
        review.recallId = recallId;
        review.rate(confidence, at);
        return review;
    }

    /** Re-rating: the new Confidence and moment replace the old ones. */
    public void rate(Confidence confidence, Instant at) {
        this.confidence = confidence;
        this.reviewedAt = at;
    }

    /** This Review as the Review Schedule replays it. */
    public com.codebite.review.schedule.Review scheduled() {
        return new com.codebite.review.schedule.Review(confidence, reviewedAt);
    }

    /** Whether this is the Review of the submission with {@code submissionId}. */
    public boolean isOf(Long submissionId) {
        return submission != null && submission.getId().equals(submissionId);
    }

    public Long getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public Problem getProblem() {
        return problem;
    }

    /** Null for a Review from a Recall. */
    public Submission getSubmission() {
        return submission;
    }

    public Long getRecallId() {
        return recallId;
    }

    public Confidence getConfidence() {
        return confidence;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }
}
