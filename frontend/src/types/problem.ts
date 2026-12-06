export type Difficulty = "EASY" | "MEDIUM" | "HARD";

export interface ProblemListItem {
  id: number;
  problemNumber: number | null;
  title: string;
  slug: string;
  difficulty: Difficulty;
  tags: string[];
  status: "SOLVED" | "ATTEMPTED" | null;
  acceptanceRate: number | null;
  /** The Tutorial Problem, labelled "Tutorial". */
  tutorial: boolean;
}

export interface TagDto {
  name: string;
  slug: string;
}

export interface TestCase {
  id: number;
  input: string;
  expectedOutput: string;
  sample: boolean;
  orderIndex: number;
}

export interface ProblemStats {
  totalEasy: number;
  totalMedium: number;
  totalHard: number;
  solvedEasy: number;
  solvedMedium: number;
  solvedHard: number;
}

export interface ProblemDetail {
  id: number;
  problemNumber: number | null;
  title: string;
  slug: string;
  description: string;
  difficulty: Difficulty;
  starterCode: Record<string, string>;
  constraints: string;
  published: boolean;
  sampleTestCases: TestCase[];
  createdAt: string;
  updatedAt: string;
  /** The Tutorial Problem, labelled "Tutorial". */
  tutorial: boolean;
  /** The problem's topics, as the list shows them. */
  tags: TagDto[];
  /** The problem has a Walkthrough, so the page shows its tab. */
  hasWalkthrough: boolean;
  /** The problem has a Recall Set, so a user who Solved it can start a Recall. */
  hasRecallSet: boolean;
}
