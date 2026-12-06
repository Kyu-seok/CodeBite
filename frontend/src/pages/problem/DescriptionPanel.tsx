import { useTranslation } from "react-i18next"
import { Link, useLocation } from "react-router-dom"
import { Brain } from "lucide-react"
import { cn, focusRing } from "@/lib/utils"
import { MarkdownRenderer } from "@/components/markdown/MarkdownRenderer"
import DifficultyBadge from "@/components/ui/DifficultyBadge"
import TutorialBadge from "@/components/ui/TutorialBadge"
import { Stack } from "@/components/layout/Stack"
import { ReviewBadge } from "@/components/review/ReviewBadge"
import { ProgressionStrip } from "@/components/review/ProgressionStrip"
import { useReviewHistory } from "@/hooks/useReviewHistory"
import type { Difficulty } from "@/types/problem"

interface DescriptionPanelProps {
  slug: string
  title: string
  difficulty: Difficulty
  /** The Tutorial Problem, labelled "Tutorial". */
  tutorial: boolean
  description: string
  constraints: string | null
  isAuthenticated: boolean
  /** Solved, with a Recall Set: offer a Recall. */
  canRecall?: boolean
  onOpenSubmission?: (submissionId: number) => void
}

export function DescriptionPanel({
  slug,
  title,
  difficulty,
  tutorial,
  description,
  constraints,
  isAuthenticated,
  canRecall = false,
  onOpenSubmission,
}: DescriptionPanelProps) {
  const { t } = useTranslation("problem")
  const location = useLocation()
  const { history } = useReviewHistory(slug, isAuthenticated)
  return (
    <div className="p-6">
      <Stack direction="horizontal" gap="sm" align="center">
        <h1 className="text-xl font-bold text-foreground">{title}</h1>
        <DifficultyBadge difficulty={difficulty} />
        {tutorial && <TutorialBadge />}
      </Stack>

      {isAuthenticated && (
        <div className="mt-3 space-y-2">
          <div className="flex flex-wrap items-start gap-2">
            <div className="min-w-0 flex-1">
              <ReviewBadge slug={slug} enabled={isAuthenticated} />
            </div>
            {canRecall && (
              <Link
                to={`/problems/${slug}/recall`}
                state={{ from: location.pathname }}
                title={t("recall.openHint")}
                className={cn(
                  "inline-flex h-8 shrink-0 items-center gap-1.5 rounded-md border border-border px-3 text-xs font-medium text-foreground hover:bg-secondary",
                  focusRing,
                )}
              >
                <Brain aria-hidden className="h-3.5 w-3.5" />
                {t("recall.open")}
              </Link>
            )}
          </div>
          {history.length > 0 && onOpenSubmission && (
            <ProgressionStrip history={history} onPillClick={onOpenSubmission} />
          )}
        </div>
      )}

      <MarkdownRenderer source={description} className="mt-4" />

      {constraints && (
        <div className="mt-6">
          <h2 className="text-sm font-semibold text-muted-foreground mb-2">
            {t("description.constraints")}
          </h2>
          <MarkdownRenderer source={constraints} />
        </div>
      )}
    </div>
  )
}
