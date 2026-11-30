import { useTranslation } from "react-i18next"
import { Badge, type BadgeProps } from "@/components/ui/Badge"
import type { SubmissionStatus } from "@/types/submission"
import { STATUS_KEYS } from "@/pages/problem/submissionDisplay"

const variantMap: Record<SubmissionStatus, BadgeProps["variant"]> = {
  ACCEPTED: "success",
  WRONG_ANSWER: "destructive",
  TIME_LIMIT_EXCEEDED: "warning",
  RUNTIME_ERROR: "destructive",
  COMPILATION_ERROR: "warning",
  PENDING: "secondary",
  INTERNAL_ERROR: "outline",
}

export default function StatusBadge({ status }: { status: SubmissionStatus }) {
  const { t } = useTranslation("common")
  return <Badge variant={variantMap[status]}>{t(STATUS_KEYS[status])}</Badge>
}
