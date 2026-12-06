package com.codebite.review.dto;

import com.codebite.problem.entity.Difficulty;
import com.codebite.review.entity.Confidence;
import com.codebite.review.entity.ReviewSource;
import com.codebite.submission.entity.SubmissionStatus;

import java.time.Instant;
import java.util.List;

/**
 * One Review in the history list. {@code source} says whether it rated a submission or ended a
 * Recall; a Review from a Recall has no submission, so the submission fields are null.
 */
public record ReviewHistoryItem(
        Long submissionId,
        String problemSlug,
        String problemTitle,
        Integer problemNumber,
        Difficulty difficulty,
        List<String> tags,
        String language,
        SubmissionStatus status,
        Confidence confidence,
        Instant reviewedAt,
        Integer solveTimeSeconds,
        ReviewSource source
) {
}
