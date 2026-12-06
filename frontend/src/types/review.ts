import type { Difficulty } from "./problem";
import type { SubmissionStatus } from "./submission";

export type Confidence = "AGAIN" | "HARD" | "GOOD" | "EASY";

export interface ReviewState {
  problemId: number;
  reviewCount: number;
  easeFactor: number;
  intervalDays: number;
  lastReviewedAt: string;
  lastConfidence: Confidence;
  nextDueAt: string;
  mastered: boolean;
  /** Whole days past nextDueAt, as the due list counts them; 0 before it. */
  daysOverdue: number;
}

export interface SetReviewRequest {
  confidence: Confidence;
  notes?: string | null;
}

/** A Review rated a submission or was confirmed at the end of a Recall. */
export type ReviewSource = "SUBMISSION" | "RECALL";

export interface ReviewHistoryItem {
  /** Null, like language, status and solveTimeSeconds, for a Review from a Recall. */
  submissionId: number | null;
  problemSlug: string;
  problemTitle: string;
  problemNumber: number | null;
  difficulty: Difficulty;
  tags: string[];
  language: string | null;
  status: SubmissionStatus | null;
  confidence: Confidence;
  reviewedAt: string;
  solveTimeSeconds: number | null;
  source: ReviewSource;
}

export interface ReviewHistoryFilters {
  confidence?: Confidence;
  difficulty?: Difficulty;
  tag?: string;
  page?: number;
  size?: number;
}

export interface ReviewHistoryPage {
  content: ReviewHistoryItem[];
  totalPages: number;
  totalElements: number;
  number: number;
  size: number;
}

export interface TagConfidenceItem {
  tagSlug: string;
  tagName: string;
  again: number;
  hard: number;
  good: number;
  easy: number;
}

export interface ReviewStats {
  totalReviews: number;
  totalSolveTimeSeconds: number;
  currentStreak: number;
  longestStreak: number;
}

export interface RatingHistoryItem {
  submissionId: number;
  confidence: Confidence;
  reviewedAt: string;
  language: string;
  status: SubmissionStatus;
}

export interface DueReviewItem {
  problemId: number;
  slug: string;
  title: string;
  problemNumber: number | null;
  difficulty: Difficulty;
  tags: string[];
  lastConfidence: Confidence;
  lastReviewedAt: string;
  nextDueAt: string;
  daysOverdue: number;
  /** The problem has a Recall Set, so the Due list offers a Recall on it. */
  hasRecallSet: boolean;
}

export interface DueReviewsPage {
  content: DueReviewItem[];
  totalPages: number;
  totalElements: number;
  number: number;
  size: number;
}
