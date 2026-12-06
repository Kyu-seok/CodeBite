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

/** POST /problems/{slug}/recalls */
export interface RecallStart {
  recallId: number;
  /** The Language code of the user's latest Accepted submission to the problem. */
  language: string;
  questions: RecallQuestion[];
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
