import type { Confidence } from "./review";

/** Text by locale: `en` always, `ko` too. */
export type Localized = Record<string, string>;

/** A complete `Solution` class, and the 1-based inclusive line range of it the page shows. */
export interface RecallSnippet {
  source: string;
  lines: [number, number];
}

/** A choice is `text` or `code` (a snippet per Language code: python, java, javascript, cpp). */
export interface RecallChoice {
  id: string;
  text: Localized | null;
  code: Record<string, RecallSnippet> | null;
}

export interface RecallQuestion {
  id: string;
  kind: "approach" | "boundary" | "edge-case" | "complexity";
  prompt: Localized;
  choices: RecallChoice[];
}

/** GET /problems/{slug}/recalls/available: a Recall Set, and the problem Solved or the user an ADMIN (a preview). */
export interface RecallAvailability {
  canRecall: boolean;
}

/** POST /problems/{slug}/recalls */
export interface RecallStart {
  /** Null in a preview. */
  recallId: number | null;
  /** The Language code of the user's latest Accepted submission to the problem. */
  language: string;
  questions: RecallQuestion[];
  /** An ADMIN's Recall: the same questions and feedback, nothing stored, no Review. */
  preview: boolean;
  /** The user's latest Accepted submission, linked only after the last answer; null when none. */
  acceptedSubmissionId: number | null;
}

/** POST /problems/{slug}/recalls/preview/answers: the preview's questions and every answer so far, the new one last. */
export interface RecallPreviewAnswer {
  questionIds: string[];
  answers: { questionId: string; choiceId: string }[];
}

export interface RecallResult {
  score: number;
  total: number;
  /** Never EASY. */
  suggested: Confidence;
  /** Days each Confidence would schedule if confirmed now. */
  intervals: Record<Confidence, number>;
}

/** POST /problems/{slug}/recalls/{id}/answers */
export interface RecallAnswerFeedback {
  right: boolean;
  rightChoiceId: string;
  /** Why the picked choice is right or wrong. */
  explanation: Localized;
  /** Present once the last question is answered. */
  result: RecallResult | null;
}
