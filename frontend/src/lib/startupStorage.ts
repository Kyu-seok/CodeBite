import type { Theme } from "@/types/theme";
import { readItem, removeItem, writeItem, type KeyValueStorage } from "./guardedStorage";

export { browserStorage } from "./guardedStorage";

/** The part of Storage the root providers need; the app passes `browserStorage`, tests a fake. */
export type StartupStorage = KeyValueStorage;

const THEME_KEY = "theme";
const TOKEN_KEY = "token";

/** The stored theme, or `systemTheme` when none is stored or storage can't be read. */
export function readTheme(storage: StartupStorage, systemTheme: Theme): Theme {
  const stored = readItem(storage, THEME_KEY);
  return stored === "light" || stored === "dark" ? stored : systemTheme;
}

/** Keeps the theme for the next start-up. A write that fails (storage blocked or full) is dropped. */
export function writeTheme(storage: StartupStorage, theme: Theme): void {
  writeItem(storage, THEME_KEY, theme);
}

/** The stored JWT, or null when none is stored or storage can't be read (the visitor starts signed out). */
export function readToken(storage: StartupStorage): string | null {
  return readItem(storage, TOKEN_KEY);
}

/** Keeps the JWT. A write that fails is dropped: the session then lasts only until reload. */
export function writeToken(storage: StartupStorage, token: string): void {
  writeItem(storage, TOKEN_KEY, token);
}

/** Forgets the JWT; storage that can't be reached holds none to forget. */
export function clearToken(storage: StartupStorage): void {
  removeItem(storage, TOKEN_KEY);
}
