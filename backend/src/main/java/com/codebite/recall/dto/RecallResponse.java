package com.codebite.recall.dto;

import java.util.List;

/**
 * A started Recall: its id, the questions to ask in order (choices already shuffled, nothing saying
 * which is right), and {@code language}, the Language code of the user's latest Accepted submission
 * to the problem, in which the page shows code choices. {@code preview}: an ADMIN's Recall, which
 * stores nothing and makes no Review; its {@code recallId} is null and its answers go to the
 * preview endpoint. {@code acceptedSubmissionId}: that latest Accepted submission, which the page
 * links to only after the last answer; null when there is none (a preview).
 */
public record RecallResponse(Long recallId, String language, List<RecallQuestionView> questions, boolean preview,
                             Long acceptedSubmissionId) {
}
