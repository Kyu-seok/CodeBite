import type { ReactNode } from "react"
import { Link, useLocation } from "react-router-dom"
import { cn, focusRing } from "@/lib/utils"
import type { RecallLocationState } from "./RecallPage"

interface RecallLinkProps {
  slug: string
  title: string
  "aria-label"?: string
  /** Size and hover; the outline, text and focus ring are shared. */
  className?: string
  children: ReactNode
}

/** A link that starts a Recall on the problem; once confirmed, the Recall comes back to the page it was opened from. */
export function RecallLink({ slug, title, className, children, ...rest }: RecallLinkProps) {
  const location = useLocation()
  const state: RecallLocationState = { from: location.pathname }
  return (
    <Link
      to={`/problems/${slug}/recall`}
      state={state}
      title={title}
      aria-label={rest["aria-label"]}
      className={cn(
        "inline-flex items-center rounded-md border border-border text-xs font-medium text-foreground",
        focusRing,
        className,
      )}
    >
      {children}
    </Link>
  )
}
