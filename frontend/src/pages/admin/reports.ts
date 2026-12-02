import type { ReportListItem, ReportStatus, ReportTargetType } from '@/types/solution';

/** The Reports page's target type filter: one type, or both. */
export type ReportTypeFilter = ReportTargetType | 'ALL';

export const REPORT_STATUSES: ReportStatus[] = ['OPEN', 'RESOLVED', 'DISMISSED'];
export const REPORT_TYPE_FILTERS: ReportTypeFilter[] = ['ALL', 'SOLUTION', 'COMMENT'];
export const REPORTS_PAGE_SIZE = 50;

/** The query `GET /api/admin/reports` takes for a status, a type filter and a page. */
export function reportsQuery(status: ReportStatus, type: ReportTypeFilter, page: number) {
  return {
    status,
    ...(type === 'ALL' ? {} : { type }),
    page,
    size: REPORTS_PAGE_SIZE,
  };
}

/**
 * Where the reported content can be read: a solution's page, or for a comment the page of the
 * solution it sits on. Null when the content is gone.
 */
export function reportContentLink(report: ReportListItem): string | null {
  if (report.problemSlug == null || report.solutionId == null) return null;
  return `/problems/${report.problemSlug}/solutions/${report.solutionId}`;
}

export interface ReportActions {
  /** Resolve closes an open report and leaves the content as it is. */
  resolve: boolean;
  /** Hide or Unhide the reported solution; never offered on a comment, which has no hidden state. */
  visibility: 'HIDE' | 'UNHIDE' | null;
}

/** Which buttons a report's row carries. */
export function reportActions(report: ReportListItem): ReportActions {
  const resolve = report.status === 'OPEN';
  if (report.targetType !== 'SOLUTION' || report.solutionPublished == null) {
    return { resolve, visibility: null };
  }
  return { resolve, visibility: report.solutionPublished ? 'HIDE' : 'UNHIDE' };
}
