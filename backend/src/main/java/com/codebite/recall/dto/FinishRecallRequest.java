package com.codebite.recall.dto;

import com.codebite.review.entity.Confidence;
import jakarta.validation.constraints.NotNull;

/** The Confidence the user confirms at the end of a Recall, the suggested one or another. */
public record FinishRecallRequest(@NotNull Confidence confidence) {
}
