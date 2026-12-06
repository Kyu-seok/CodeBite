import { useTranslation } from "react-i18next"
import { Brain } from "lucide-react"
import { MarkdownRenderer } from "@/components/markdown/MarkdownRenderer"
import DifficultyBadge from "@/components/ui/DifficultyBadge"
import TutorialBadge from "@/components/ui/TutorialBadge"
import { Stack } from "@/components/layout/Stack"
import { ReviewBadge } from "@/components/review/ReviewBadge"
import { ProgressionStrip } from "@/components/review/ProgressionStrip"
import { useReviewHistory } from "@/hooks/useReviewHistory"
import { RecallLink } from "@/pages/recall/RecallLink"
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
  /** The backend says the user can start a Recall here (Solved, or an ADMIN's preview): offer one. */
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
              <RecallLink
                slug={slug}
                title={t("recall.openHint")}
                className="h-8 shrink-0 gap-1.5 px-3 hover:bg-secondary"
              >
                <Brain aria-hidden className="h-3.5 w-3.5" />
                {t("recall.open")}
              </RecallLink>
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
