package com.codebite.recall.dto;

import java.util.List;

/**
 * A started Recall: its id, the questions to ask in order (choices already shuffled, nothing saying
 * which is right), and {@code language}, the Language code of the user's latest Accepted submission
 * to the problem, in which the page shows code choices.
 */
public record RecallResponse(Long recallId, String language, List<RecallQuestionView> questions) {
}
