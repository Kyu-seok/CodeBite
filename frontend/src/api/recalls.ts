import client from "./client";
import { REVIEW_CHANGED_EVENT } from "./reviews";
import type { RecallAnswerFeedback, RecallStart } from "../types/recall";
import type { Confidence, ReviewState } from "../types/review";

/** Starts a Recall: 409 when the problem isn't Solved, 404 when it has no Recall Set. */
export function startRecall(slug: string) {
  return client.post<RecallStart>(`/problems/${slug}/recalls`);
}

export function answerRecall(slug: string, recallId: number, questionId: string, choiceId: string) {
  return client.post<RecallAnswerFeedback>(`/problems/${slug}/recalls/${recallId}/answers`, {
    questionId,
    choiceId,
  });
}

/** Confirms the Confidence, making the Recall's one Review. */
export async function finishRecall(slug: string, recallId: number, confidence: Confidence) {
  const res = await client.post<ReviewState>(`/problems/${slug}/recalls/${recallId}/finish`, { confidence });
  window.dispatchEvent(new Event(REVIEW_CHANGED_EVENT));
  return res;
}
