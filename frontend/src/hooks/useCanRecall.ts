import { useEffect, useState } from "react";
import { getRecallAvailability } from "@/api/recalls";

/**
 * Whether the backend would start a Recall on the problem for the signed-in user: it owns the rule
 * (a Recall Set, and Solved or an ADMIN's preview). Asked only when `enabled`, and again whenever
 * `refreshKey` changes, e.g. when the submissions list does, since an Accepted one can make it true.
 * While a refresh is in flight the last answer for the same problem stays, so the button doesn't flicker.
 */
export function useCanRecall(slug: string | undefined, enabled: boolean, refreshKey: string): boolean {
  const [answer, setAnswer] = useState<{ slug: string; canRecall: boolean } | null>(null);

  useEffect(() => {
    if (!slug || !enabled) return;
    let current = true;
    getRecallAvailability(slug)
      .then((res) => {
        if (current) setAnswer({ slug, canRecall: res.data.canRecall });
      })
      // eslint-disable-next-line no-restricted-syntax -- no Recall button rather than an error: the problem page works without it
      .catch(() => {});
    return () => {
      current = false;
    };
  }, [slug, enabled, refreshKey]);

  return enabled && answer !== null && answer.slug === slug && answer.canRecall;
}
