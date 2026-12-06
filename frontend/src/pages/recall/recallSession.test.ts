import { describe, expect, it } from "vitest";
import type { RecallAnswerFeedback, RecallChoice, RecallStart } from "@/types/recall";
import {
  answered,
  chooseConfidence,
  current,
  localized,
  next,
  progress,
  shownSnippet,
  startSession,
} from "./recallSession";

const textChoice = (id: string): RecallChoice => ({ id, text: { en: id.toUpperCase(), ko: id }, code: null });

const start: RecallStart = {
  recallId: 9,
  language: "java",
  questions: [
    { id: "q1", kind: "approach", prompt: { en: "One?", ko: "하나?" }, choices: [textChoice("a"), textChoice("b")] },
    { id: "q2", kind: "complexity", prompt: { en: "Two?", ko: "둘?" }, choices: [textChoice("c"), textChoice("d")] },
  ],
};

const feedback = (right: boolean, result: RecallAnswerFeedback["result"] = null): RecallAnswerFeedback => ({
  right,
  rightChoiceId: right ? "picked" : "other",
  explanation: { en: "because", ko: "왜냐하면" },
  result,
});

const result = {
  score: 1,
  total: 2,
  suggested: "HARD" as const,
  intervals: { AGAIN: 1, HARD: 1, GOOD: 2, EASY: 4 },
};

describe("recallSession", () => {
  it("starts on the first question, unanswered", () => {
    const s = startSession(start);
    expect(current(s)).toEqual({ phase: "asking", index: 0, question: start.questions[0] });
  });

  it("shows the feedback of an answered question until the learner moves on", () => {
    const s = answered(startSession(start), "a", feedback(true));
    expect(current(s)).toMatchObject({ phase: "feedback", index: 0, picked: "a", feedback: feedback(true) });

    expect(current(next(s))).toMatchObject({ phase: "asking", index: 1 });
  });

  it("does not move on from an unanswered question", () => {
    const s = startSession(start);
    expect(next(s)).toBe(s);
  });

  it("ends after the last answer with the suggested Confidence preselected", () => {
    let s = answered(startSession(start), "a", feedback(true));
    s = answered(next(s), "c", feedback(false, result));
    expect(current(s)).toMatchObject({ phase: "feedback", index: 1 });

    const end = current(next(s));
    expect(end).toEqual({ phase: "end", result, confidence: "HARD" });
    expect(current(chooseConfidence(next(s), "EASY"))).toEqual({ phase: "end", result, confidence: "EASY" });
  });

  it("marks each question right, wrong or not yet answered", () => {
    const s = answered(startSession(start), "a", feedback(false));
    expect(progress(s)).toEqual(["wrong", "current"]);
    expect(progress(next(s))).toEqual(["wrong", "current"]);
    expect(progress(answered(next(s), "c", feedback(true, result)))).toEqual(["wrong", "right"]);
  });

  it("picks the locale's text, falling back to English", () => {
    expect(localized({ en: "Hi", ko: "안녕" }, "ko-KR")).toBe("안녕");
    expect(localized({ en: "Hi", ko: "안녕" }, "en")).toBe("Hi");
    expect(localized({ en: "Hi" }, "ko")).toBe("Hi");
  });

  it("shows a snippet's chosen lines in the session's language, Python when it has none", () => {
    const code = {
      java: { source: "class Solution {\n  int a;\n  int b;\n  int c;\n}\n", lines: [2, 3] as [number, number] },
      python: { source: "class Solution:\n    x = 1\n", lines: [2, 2] as [number, number] },
    };
    expect(shownSnippet(code, "java")).toEqual({ language: "java", text: "int a;\nint b;" });
    expect(shownSnippet(code, "cpp")).toEqual({ language: "python", text: "x = 1" });
  });

  it("drops the indentation every shown line shares, keeping the nesting", () => {
    const code = {
      python: { source: "class Solution:\n    def f(self):\n        for i in x:\n            if i:\n\n                y()\n", lines: [3, 6] as [number, number] },
    };
    expect(shownSnippet(code, "python").text).toBe("for i in x:\n    if i:\n\n        y()");
  });
});
