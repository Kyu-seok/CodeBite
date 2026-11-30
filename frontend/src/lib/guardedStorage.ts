/**
 * The part of Storage the app keeps its conveniences in (theme, sign-in token, drafts, onboarding);
 * the app passes `browserStorage`, tests a Map-backed fake.
 */
export interface KeyValueStorage {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

/**
 * localStorage, reached only inside each call: where merely touching `localStorage` throws
 * (blocked site data), the throw lands in the guarded functions below, never in a render.
 */
export const browserStorage: KeyValueStorage = {
  getItem: (key) => localStorage.getItem(key),
  setItem: (key, value) => localStorage.setItem(key, value),
  removeItem: (key) => localStorage.removeItem(key),
};

/** The value under `key`, or null when there is none or storage can't be read. */
export function readItem(storage: Pick<KeyValueStorage, "getItem">, key: string): string | null {
  try {
    return storage.getItem(key);
  } catch {
    return null;
  }
}

/**
 * Keeps `value` under `key`; false when storage refuses it (blocked or full). What is kept here is a
 * convenience, so callers drop a failed write rather than report it.
 */
export function writeItem(storage: Pick<KeyValueStorage, "setItem">, key: string, value: string): boolean {
  try {
    storage.setItem(key, value);
    return true;
  } catch {
    return false;
  }
}

/** Forgets `key`; storage that can't be reached holds nothing to forget. */
export function removeItem(storage: Pick<KeyValueStorage, "removeItem">, key: string): void {
  try {
    storage.removeItem(key);
  } catch {
    // storage blocked
  }
}
