import { readItem, writeItem, type KeyValueStorage } from "@/lib/guardedStorage";

export { browserStorage } from "@/lib/guardedStorage";

/** The part of Storage onboarding needs; the app passes `browserStorage`, tests a Map-backed fake. */
export type OnboardingStorage = Pick<KeyValueStorage, "getItem" | "setItem">;

/**
 * The JSON value under `key`, made safe by `parse` (which drops or rejects what it doesn't
 * recognise). Storage that throws, holds nothing or holds something that isn't JSON gives
 * `fallback`: onboarding forgetting something is better than a broken workspace.
 */
export function readStored<T>(storage: OnboardingStorage, key: string, parse: (stored: unknown) => T, fallback: T): T {
  const stored = readItem(storage, key);
  if (stored == null) return fallback;
  try {
    return parse(JSON.parse(stored));
  } catch {
    return fallback;
  }
}

/** Keeps `value` as JSON under `key`. A write that fails (storage full or disabled) is dropped. */
export function writeStored(storage: OnboardingStorage, key: string, value: unknown): void {
  writeItem(storage, key, JSON.stringify(value));
}
