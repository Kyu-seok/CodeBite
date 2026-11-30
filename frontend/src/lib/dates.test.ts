import { describe, expect, it } from "vitest";
import i18n from "@/lib/i18n";
import { formatDate, timeAgo } from "./dates";

// Vitest runs in Asia/Seoul (UTC+9). 03:00Z is noon in Seoul: the same day in both zones.
const NOON_IN_SEOUL = "2026-10-27T03:00:00Z";
// 00:05Z is 09:05 in Seoul, which shows whether the hour is padded.
const MORNING_IN_SEOUL = "2026-10-27T00:05:00Z";

describe("formatDate", () => {
  it("is the date in the UI language", () => {
    expect(formatDate(NOON_IN_SEOUL, "en")).toBe("Oct 27, 2026");
    expect(formatDate(NOON_IN_SEOUL, "ko")).toBe("2026년 10월 27일");
  });

  it("keeps a timestamp early in the UTC day on that day", () => {
    expect(formatDate("2026-10-27T00:00:00Z", "en")).toBe("Oct 27, 2026");
  });

  it("adds the time with an unpadded hour", () => {
    const shown = formatDate(MORNING_IN_SEOUL, "en", { time: "numeric" });
    expect(shown).toMatch(/^Oct 27, 2026, 9:05\sAM$/);
  });

  it("adds the time with a two-digit hour", () => {
    const shown = formatDate(MORNING_IN_SEOUL, "en", { time: "2-digit" });
    expect(shown).toMatch(/^Oct 27, 2026, 09:05\sAM$/);
  });

  it("shows the localized N/A for a missing or unparseable date", () => {
    const na = i18n.t("common:label.na");
    expect(formatDate(null, "en")).toBe(na);
    expect(formatDate(undefined, "en")).toBe(na);
    expect(formatDate("not a date", "en")).toBe(na);
  });
});

describe("timeAgo", () => {
  const now = Date.parse("2026-10-27T12:00:00Z");
  const before = (ms: number) => new Date(now - ms).toISOString();
  const MINUTE = 60_000;
  const HOUR = 60 * MINUTE;
  const DAY = 24 * HOUR;
  const relative = new Intl.RelativeTimeFormat("en", { numeric: "auto", style: "short" });

  it("is the given just-now text under a minute", () => {
    expect(timeAgo(before(30_000), "en", { now, justNow: "just now" })).toBe("just now");
  });

  it("counts minutes under a minute when there is no just-now text", () => {
    expect(timeAgo(before(30_000), "en", { now })).toBe(relative.format(-0, "minute"));
  });

  it("is the largest whole unit up to days", () => {
    expect(timeAgo(before(5 * MINUTE), "en", { now })).toBe(relative.format(-5, "minute"));
    expect(timeAgo(before(3 * HOUR + 10 * MINUTE), "en", { now })).toBe(relative.format(-3, "hour"));
    expect(timeAgo(before(2 * DAY + HOUR), "en", { now })).toBe(relative.format(-2, "day"));
  });

  it("keeps counting days without months", () => {
    expect(timeAgo(before(45 * DAY), "en", { now })).toBe(relative.format(-45, "day"));
  });

  it("switches to months from 30 days when asked", () => {
    expect(timeAgo(before(29 * DAY), "en", { now, months: true })).toBe(relative.format(-29, "day"));
    expect(timeAgo(before(65 * DAY), "en", { now, months: true })).toBe(relative.format(-2, "month"));
  });

  it("is in the UI language", () => {
    expect(timeAgo(before(3 * HOUR), "ko", { now })).toBe("3시간 전");
  });
});
