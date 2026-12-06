package com.codebite.recall.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * An answer in an admin's preview, which stores nothing, so the page sends what a Recall would
 * have kept: {@code questionIds}, the questions in the order the preview started with, and
 * {@code answers}, every answer given so far in order, the one to give feedback on last.
 */
public record RecallPreviewAnswerRequest(@NotEmpty List<String> questionIds,
                                         @NotEmpty List<@Valid RecallAnswerRequest> answers) {
}
