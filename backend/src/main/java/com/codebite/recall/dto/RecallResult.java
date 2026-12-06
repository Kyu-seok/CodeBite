package com.codebite.recall.dto;

import com.codebite.review.entity.Confidence;

import java.util.Map;

/**
 * A Recall with every question answered: {@code score} right of {@code total}, the Confidence it
 * suggests (never Easy), and {@code intervals}, the days each Confidence would schedule if confirmed
 * now (as after a submission).
 */
public record RecallResult(int score, int total, Confidence suggested, Map<Confidence, Integer> intervals) {
}
