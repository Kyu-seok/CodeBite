// What the Recall page shows, free of React: which question is current, its feedback once
// answered, and the end with its Confidence choice. The page only draws `current(session)`.
import type { Confidence } from "@/types/review";
import type {
  Localized,
  RecallAnswerFeedback,
  RecallPreviewAnswer,
  RecallQuestion,
  RecallResult,
  RecallSnippet,
  RecallStart,
} from "@/types/recall";

export interface RecallSession {
  /** Null in a preview, whose answers go to the preview endpoint and which ends without a Review. */
  recallId: number | null;
  preview: boolean;
  /** The Language code code choices are shown in: the latest Accepted one until the learner switches. */
  language: string;
  /** The learner's latest Accepted submission, linked at the end. */
  acceptedSubmissionId: number | null;
  questions: RecallQuestion[];
  /** The question shown. */
  index: number;
  /** Per question, the choice picked and its feedback; absent until answered. */
  answers: ({ picked: string; feedback: RecallAnswerFeedback } | undefined)[];
  /** Set once every question is answered and the learner has moved on to the end. */
  ended: boolean;
  /** At the end: the Confidence to confirm, the suggested one until the learner picks another. */
  confidence: Confidence | null;
}

export type RecallView =
  | { phase: "asking"; index: number; question: RecallQuestion }
  | { phase: "feedback"; index: number; question: RecallQuestion; picked: string; feedback: RecallAnswerFeedback }
  | {
      phase: "end";
      result: RecallResult;
      confidence: Confidence;
      /** The learner's own Accepted code, linked only here, after the last answer. */
      ownSubmissionId: number | null;
      preview: boolean;
    };

export function startSession(start: RecallStart): RecallSession {
  return {
    recallId: start.recallId,
    preview: start.preview,
    language: start.language,
    acceptedSubmissionId: start.acceptedSubmissionId,
    questions: start.questions,
    index: 0,
    answers: start.questions.map(() => undefined),
    ended: false,
    confidence: null,
  };
}

function lastResult(s: RecallSession): RecallResult | null {
  return s.answers[s.questions.length - 1]?.feedback.result ?? null;
}

export function current(s: RecallSession): RecallView {
  const result = lastResult(s);
  if (s.ended && result) {
    return {
      phase: "end",
      result,
      confidence: s.confidence ?? result.suggested,
      ownSubmissionId: s.acceptedSubmissionId,
      preview: s.preview,
    };
  }
  const question = s.questions[s.index];
  const answer = s.answers[s.index];
  return answer
    ? { phase: "feedback", index: s.index, question, picked: answer.picked, feedback: answer.feedback }
    : { phase: "asking", index: s.index, question };
}

/** The current question answered with `picked`, as the backend judged it. */
export function answered(s: RecallSession, picked: string, feedback: RecallAnswerFeedback): RecallSession {
  if (s.ended || s.answers[s.index]) return s;
  const answers = s.answers.slice();
  answers[s.index] = { picked, feedback };
  return { ...s, answers };
}

/** On from an answered question: to the next one, or after the last to the end. */
export function next(s: RecallSession): RecallSession {
  if (s.ended || !s.answers[s.index]) return s;
  if (s.index < s.questions.length - 1) return { ...s, index: s.index + 1 };
  return lastResult(s) ? { ...s, ended: true } : s;
}

export function chooseConfidence(s: RecallSession, confidence: Confidence): RecallSession {
  return s.ended ? { ...s, confidence } : s;
}

/** The code choices shown in `language` from now on, for the rest of the Recall. */
export function switchLanguage(s: RecallSession, language: string): RecallSession {
  return { ...s, language };
}

/** In the editor's order; a language outside it goes last. */
const LANGUAGE_ORDER = ["python", "java", "javascript", "cpp"];

/** The languages the Recall's code choices come in, for the switcher; none when no choice is code. */
export function snippetLanguages(s: RecallSession): string[] {
  const found = new Set(s.questions.flatMap((q) => q.choices.flatMap((c) => Object.keys(c.code ?? {}))));
  const rank = (l: string) => (LANGUAGE_ORDER.includes(l) ? LANGUAGE_ORDER.indexOf(l) : LANGUAGE_ORDER.length);
  return [...found].sort((a, b) => rank(a) - rank(b) || a.localeCompare(b));
}

/**
 * A preview's answer to the current question: a preview stores nothing, so it sends the questions
 * and every earlier answer with it, for the backend to judge this one and, after the last, the result.
 */
export function previewAnswer(s: RecallSession, choiceId: string): RecallPreviewAnswer {
  const earlier = s.questions.flatMap((q, i) => {
    const a = s.answers[i];
    return a && i !== s.index ? [{ questionId: q.id, choiceId: a.picked }] : [];
  });
  return {
    questionIds: s.questions.map((q) => q.id),
    answers: [...earlier, { questionId: s.questions[s.index].id, choiceId }],
  };
}

export type ProgressMark = "right" | "wrong" | "current" | "upcoming";

/** One mark per question: answered ones right or wrong, the first unanswered one current. */
export function progress(s: RecallSession): ProgressMark[] {
  const firstOpen = s.answers.findIndex((a) => !a);
  return s.answers.map((a, i) => (a ? (a.feedback.right ? "right" : "wrong") : i === firstOpen ? "current" : "upcoming"));
}

/** The text for the UI language (`ko`, `ko-KR`, `en` …), English when there is none in it. */
export function localized(text: Localized, uiLanguage: string): string {
  const lang = uiLanguage.toLowerCase().startsWith("ko") ? "ko" : "en";
  return text[lang] ?? text.en ?? "";
}

/** The fallback when a snippet has no version in the session's language. */
const FALLBACK_LANGUAGE = "python";

/**
 * The lines of a code choice the page shows, in `language` (Python when it has none in it), less
 * the indentation they all share, so a phone fits more of each line.
 */
export function shownSnippet(
  code: Record<string, RecallSnippet>,
  language: string,
): { language: string; text: string } {
  const shown = code[language] ? language : FALLBACK_LANGUAGE;
  const snippet = code[shown];
  const [from, to] = snippet.lines;
  const lines = snippet.source.split("\n").slice(from - 1, to);
  const indents = lines.filter((l) => l.trim() !== "").map((l) => l.length - l.trimStart().length);
  const shared = indents.length ? Math.min(...indents) : 0;
  return { language: shown, text: lines.map((l) => l.slice(shared)).join("\n") };
}
