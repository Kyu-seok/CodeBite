import type { Theme } from "@/context/ThemeContext";

/** The part of Storage the root providers need; the app passes `browserStorage`, tests a fake. */
export interface StartupStorage {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

/**
 * localStorage, reached only inside each call: where merely touching `localStorage` throws
 * (blocked site data), the throw lands in the guarded functions below, never in a provider's render.
 */
export const browserStorage: StartupStorage = {
  getItem: (key) => localStorage.getItem(key),
  setItem: (key, value) => localStorage.setItem(key, value),
  removeItem: (key) => localStorage.removeItem(key),
};

const THEME_KEY = "theme";
const TOKEN_KEY = "token";

/** The stored theme, or `systemTheme` when none is stored or storage can't be read. */
export function readTheme(storage: StartupStorage, systemTheme: Theme): Theme {
  try {
    const stored = storage.getItem(THEME_KEY);
    return stored === "light" || stored === "dark" ? stored : systemTheme;
  } catch {
    return systemTheme;
  }
}

/** Keeps the theme for the next start-up. A write that fails (storage blocked or full) is dropped. */
export function writeTheme(storage: StartupStorage, theme: Theme): void {
  try {
    storage.setItem(THEME_KEY, theme);
  } catch {
    // storage blocked / full
  }
}

/** The stored JWT, or null when none is stored or storage can't be read (the visitor starts signed out). */
export function readToken(storage: StartupStorage): string | null {
  try {
    return storage.getItem(TOKEN_KEY);
  } catch {
    return null;
  }
}

/** Keeps the JWT. A write that fails is dropped: the session then lasts only until reload. */
export function writeToken(storage: StartupStorage, token: string): void {
  try {
    storage.setItem(TOKEN_KEY, token);
  } catch {
    // storage blocked / full
  }
}

/** Forgets the JWT; storage that can't be reached holds none to forget. */
export function clearToken(storage: StartupStorage): void {
  try {
    storage.removeItem(TOKEN_KEY);
  } catch {
    // storage blocked
  }
}
