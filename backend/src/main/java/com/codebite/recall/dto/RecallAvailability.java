package com.codebite.recall.dto;

/** {@code canRecall}: starting a Recall on the problem would succeed for the signed-in user. */
public record RecallAvailability(boolean canRecall) {
}
