import type { TimerDeps } from "./timers";
import { readItem, removeItem, writeItem, type KeyValueStorage } from "./guardedStorage";

export { browserStorage } from "./guardedStorage";

/** The part of Storage a draft needs; tests pass a Map-backed fake. */
export type DraftStorage = Pick<KeyValueStorage, "getItem" | "setItem">;

/** What forgetting a draft needs. */
export type DraftRemover = Pick<KeyValueStorage, "removeItem">;

/** Long enough to skip synchronous storage I/O on every keystroke, short enough to survive a quick nav-away. */
export const DRAFT_DEBOUNCE_MS = 300;

/** The draft stored under `key`, or `initial` when there is none or it cannot be read. */
export function readDraft<T>(storage: DraftStorage, key: string, initial: T): T {
  const stored = readItem(storage, key);
  if (!stored) return initial;
  try {
    return JSON.parse(stored) as T;
  } catch {
    return initial;
  }
}

/** Writes `value` under `key` now; false when storage refuses it (full or disabled). */
export function writeDraft<T>(storage: DraftStorage, key: string, value: T): boolean {
  return writeItem(storage, key, JSON.stringify(value));
}

/** Forgets the draft under `key`. Storage that can't be reached is left as it is. */
export function removeDraft(storage: DraftRemover, key: string): void {
  removeItem(storage, key);
}

export interface DraftWriter<T> {
  /** Writes `value` after the debounce, replacing any write still pending. */
  schedule(value: T): void;
  /** Writes the latest scheduled value now and drops the pending write; nothing scheduled, nothing written. */
  flush(): void;
}

/**
 * Writes drafts under `key`, debounced. A write that fails (storage full or disabled) is dropped
 * without a word: the draft is a convenience, not a record.
 */
export function createDraftWriter<T>(
  storage: DraftStorage,
  key: string,
  timers: Pick<TimerDeps, "setTimeout" | "clearTimeout">,
  debounceMs: number = DRAFT_DEBOUNCE_MS,
): DraftWriter<T> {
  let latest: { value: T } | null = null;
  let pending: unknown = null;

  const write = () => {
    if (latest) writeDraft(storage, key, latest.value);
  };

  const cancel = () => {
    if (pending != null) timers.clearTimeout(pending);
    pending = null;
  };

  return {
    schedule(value) {
      latest = { value };
      cancel();
      pending = timers.setTimeout(() => {
        pending = null;
        write();
      }, debounceMs);
    },
    flush() {
      cancel();
      write();
    },
  };
}
