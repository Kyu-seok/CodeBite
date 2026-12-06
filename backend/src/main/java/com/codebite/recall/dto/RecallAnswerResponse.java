package com.codebite.recall.dto;

import java.util.Map;

/**
 * The feedback on one answer: whether it was right, the right choice's id (the token the question's
 * view gave it, never the Recall Set's own id), and the explanation of
 * the choice picked, by locale. {@code result} is the Recall's end, present only once the last
 * question is answered.
 */
public record RecallAnswerResponse(boolean right, String rightChoiceId, Map<String, String> explanation,
                                   RecallResult result) {
}
