import i18n from "@/lib/i18n";

export interface FormatDateOptions {
  /** Adds the time, with the hour unpadded ("9:05 AM") or two-digit ("09:05 AM"). Left out, the date only. */
  time?: "numeric" | "2-digit";
}

/**
 * A date in the UI language, in the browser's zone, e.g. "Oct 27, 2026" or "2026년 10월 27일".
 * A missing or unparseable date shows the localized "N/A" rather than "Invalid Date".
 */
export function formatDate(iso: string | null | undefined, locale: string, options: FormatDateOptions = {}): string {
  const date = iso ? new Date(iso) : null;
  if (!date || isNaN(date.getTime())) return i18n.t("common:label.na");
  return date.toLocaleDateString(locale, {
    month: "short",
    day: "numeric",
    year: "numeric",
    ...(options.time ? { hour: options.time, minute: "2-digit" } : {}),
  });
}

export interface TimeAgoOptions {
  /** The moment to count back from; `Date.now()` when left out. */
  now?: number;
  /** Shown under a minute instead of "0 min. ago". */
  justNow?: string;
  /** Counts in months from 30 days on, instead of days without end. */
  months?: boolean;
}

/** How long ago, as the largest whole unit that fits, in the UI language: "3 hr. ago" / "3시간 전". */
export function timeAgo(iso: string, locale: string, options: TimeAgoOptions = {}): string {
  const { now = Date.now(), justNow, months = false } = options;
  const mins = Math.floor((now - new Date(iso).getTime()) / 60000);
  if (justNow !== undefined && mins < 1) return justNow;
  const format = new Intl.RelativeTimeFormat(locale, { numeric: "auto", style: "short" });
  if (mins < 60) return format.format(-mins, "minute");
  const hours = Math.floor(mins / 60);
  if (hours < 24) return format.format(-hours, "hour");
  const days = Math.floor(hours / 24);
  if (!months || days < 30) return format.format(-days, "day");
  return format.format(-Math.floor(days / 30), "month");
}
