import { useCallback, useEffect, useState } from "react";
import { Link, useLocation } from "react-router-dom";
import { useTranslation } from "react-i18next";
import DifficultyBadge from "@/components/ui/DifficultyBadge";
import Spinner from "@/components/ui/Spinner";
import { getDueReviews, getReviewStats } from "@/api/reviews";
import { useConfidenceLabel, confidenceTextClass } from "@/lib/confidenceColors";
import type { DueReviewItem } from "@/types/review";
import type { Difficulty } from "@/types/problem";
import LoadError from "@/components/ui/LoadError";
import { dueWording } from "@/lib/dueWording";

export function DueReviewsCard() {
  const { t, i18n } = useTranslation("profile");
  const confidenceLabel = useConfidenceLabel();
  // A Recall started here comes back here once confirmed.
  const location = useLocation();
  const [items, setItems] = useState<DueReviewItem[]>([]);
  const [total, setTotal] = useState(0);
  const [reviewStreak, setReviewStreak] = useState(0);
  const [status, setStatus] = useState<"loading" | "ready" | "failed">("loading");
  const [now] = useState(() => Date.now());

  const fetchDue = useCallback(() => {
    getDueReviews(0, 5)
      .then((res) => {
        setItems(res.data.content);
        setTotal(res.data.totalElements);
        setStatus("ready");
      })
      .catch(() => setStatus("failed"));
    getReviewStats()
      .then((res) => setReviewStreak(res.data.currentStreak))
      // eslint-disable-next-line no-restricted-syntax -- The Review Streak is a footnote here; if it fails the card simply doesn't show it, and the Reviews page shows the error.
      .catch(() => {});
  }, []);

  useEffect(fetchDue, [fetchDue]);

  const retry = () => {
    setStatus("loading");
    fetchDue();
  };

  const dueText = (iso: string, daysOverdue: number) => {
    const { key, ...values } = dueWording(iso, daysOverdue, now, i18n.language);
    return t(key, values);
  };

  return (
    <section className="rounded-xl border border-border bg-card p-5">
      <div className="mb-4 flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
        <h2 className="text-sm font-medium text-foreground">{t("dueReviews.title")}</h2>
        <div className="flex items-baseline gap-3 text-xs text-muted-foreground">
          {reviewStreak > 0 && (
            <span className="tabular-nums">{t("dueReviews.reviewStreak", { count: reviewStreak })}</span>
          )}
          {total > 0 && <span className="tabular-nums">{t("dueReviews.count", { count: total })}</span>}
          <Link
            to="/reviews"
            className="rounded-sm transition-colors hover:text-accent-700 dark:hover:text-accent-400"
          >
            {t("dueReviews.viewAll")}
          </Link>
        </div>
      </div>

      {status === "loading" ? (
        <Spinner size="sm" className="h-20 p-0" />
      ) : status === "failed" ? (
        <LoadError onRetry={retry} />
      ) : items.length === 0 ? (
        <div className="flex h-20 items-center justify-center">
          <p className="text-sm text-muted-foreground">{t("dueReviews.empty")}</p>
        </div>
      ) : (
        <ul className="space-y-0 divide-y divide-border/50">
          {items.map((it) => (
            <li
              key={it.problemId}
              className="flex items-center justify-between gap-4 py-2.5 first:pt-0 last:pb-0"
            >
              <div className="flex min-w-0 flex-1 items-center gap-3">
                <span className="shrink-0"><DifficultyBadge difficulty={it.difficulty as Difficulty} /></span>
                <Link
                  to={`/problems/${it.slug}`}
                  className="truncate rounded-sm text-sm text-foreground transition-colors hover:text-accent-700 dark:hover:text-accent-400"
                >
                  {it.title}
                </Link>
              </div>

              <div className="flex shrink-0 items-center gap-3">
                <span
                  className={`hidden text-xs font-medium sm:block ${confidenceTextClass[it.lastConfidence]}`}
                >
                  {confidenceLabel(it.lastConfidence)}
                </span>
                <span className="min-w-24 text-right text-xs tabular-nums text-muted-foreground">
                  {dueText(it.nextDueAt, it.daysOverdue)}
                </span>
                {it.hasRecallSet && (
                  <Link
                    to={`/problems/${it.slug}/recall`}
                    state={{ from: location.pathname }}
                    title={t("dueReviews.recallHint")}
                    aria-label={`${t("dueReviews.recall")}: ${it.title}`}
                    className="inline-flex h-7 items-center rounded-md border border-border px-2.5 text-xs font-medium text-foreground transition-colors hover:border-foreground/40 hover:bg-muted focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                  >
                    {t("dueReviews.recall")}
                  </Link>
                )}
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
