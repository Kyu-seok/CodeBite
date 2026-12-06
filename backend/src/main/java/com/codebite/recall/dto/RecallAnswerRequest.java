package com.codebite.recall.dto;

import jakarta.validation.constraints.NotBlank;

public record RecallAnswerRequest(@NotBlank String questionId, @NotBlank String choiceId) {
}
