import type { SubmissionStatus } from "@/types/submission";

/** Keys in the `common` namespace. */
export const STATUS_KEYS: Record<SubmissionStatus, string> = {
  ACCEPTED: "status.accepted",
  WRONG_ANSWER: "status.wrongAnswer",
  TIME_LIMIT_EXCEEDED: "status.timeLimitExceeded",
  RUNTIME_ERROR: "status.runtimeError",
  COMPILATION_ERROR: "status.compilationError",
  PENDING: "status.pending",
  INTERNAL_ERROR: "status.internalError",
};
