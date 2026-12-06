import client from "./client";
import { REVIEW_CHANGED_EVENT } from "./reviews";
import type { RecallAnswerFeedback, RecallAvailability, RecallPreviewAnswer, RecallStart } from "../types/recall";
import type { Confidence, ReviewState } from "../types/review";

/** Whether starting a Recall would succeed for the signed-in user; the backend owns the rule. */
export function getRecallAvailability(slug: string) {
  return client.get<RecallAvailability>(`/problems/${slug}/recalls/available`);
}

/** Starts a Recall (a preview for an ADMIN): 409 when the problem isn't Solved, 404 when it has no Recall Set. */
export function startRecall(slug: string) {
  return client.post<RecallStart>(`/problems/${slug}/recalls`);
}

export function answerRecall(slug: string, recallId: number, questionId: string, choiceId: string) {
  return client.post<RecallAnswerFeedback>(`/problems/${slug}/recalls/${recallId}/answers`, {
    questionId,
    choiceId,
  });
}

/** An answer in an ADMIN's preview: the same feedback, nothing stored. */
export function answerRecallPreview(slug: string, answer: RecallPreviewAnswer) {
  return client.post<RecallAnswerFeedback>(`/problems/${slug}/recalls/preview/answers`, answer);
}

/** Confirms the Confidence, making the Recall's one Review. */
export async function finishRecall(slug: string, recallId: number, confidence: Confidence) {
  const res = await client.post<ReviewState>(`/problems/${slug}/recalls/${recallId}/finish`, { confidence });
  window.dispatchEvent(new Event(REVIEW_CHANGED_EVENT));
  return res;
}
