import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { hideSolution, listReports, resolveReport, unhideSolution } from '@/api/admin';
import type { ReportListItem, ReportStatus } from '@/types/solution';
import Spinner from '@/components/ui/Spinner';
import LoadError from '@/components/ui/LoadError';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/Select';
import { formatDate } from './adminFormat';
import {
  REPORT_STATUSES,
  REPORT_TYPE_FILTERS,
  reportActions,
  reportContentLink,
  reportsQuery,
  type ReportTypeFilter,
} from './reports';

export default function ReportListPage() {
  const { t, i18n } = useTranslation('admin');
  const { t: tc } = useTranslation('common');
  const [statusFilter, setStatusFilter] = useState<ReportStatus>('OPEN');
  const [typeFilter, setTypeFilter] = useState<ReportTypeFilter>('ALL');
  const [page, setPage] = useState(0);
  const [reports, setReports] = useState<ReportListItem[]>([]);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  const [status, setStatus] = useState<'loading' | 'ready' | 'failed'>('loading');
  const [busyId, setBusyId] = useState<number | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);

  const fetchReports = useCallback(() => {
    listReports(reportsQuery(statusFilter, typeFilter, page))
      .then((res) => {
        setReports(res.data.content);
        setTotalPages(res.data.totalPages);
        setTotalElements(res.data.totalElements);
        setStatus('ready');
      })
      .catch(() => setStatus('failed'));
  }, [statusFilter, typeFilter, page]);

  useEffect(fetchReports, [fetchReports]);

  const retry = () => {
    setStatus('loading');
    fetchReports();
  };

  // Every action reloads the page of reports: a resolved report leaves the Open list, and hiding a
  // solution changes every row that reports it.
  const act = async (report: ReportListItem, run: () => Promise<unknown>) => {
    setBusyId(report.id);
    setActionError(null);
    try {
      await run();
      fetchReports();
    } catch {
      setActionError(t('reports.actionFailed'));
    } finally {
      setBusyId(null);
    }
  };

  const changeStatus = (value: string) => {
    setStatusFilter(value as ReportStatus);
    setPage(0);
  };

  const changeType = (value: string) => {
    setTypeFilter(value as ReportTypeFilter);
    setPage(0);
  };

  if (status === 'loading' && reports.length === 0) {
    return (
      <div className="flex h-full items-center justify-center">
        <Spinner />
      </div>
    );
  }

  if (status === 'failed') {
    return (
      <div className="space-y-4 p-6">
        <h1 className="text-2xl font-bold text-foreground">{t('reports.heading')}</h1>
        <LoadError onRetry={retry} />
      </div>
    );
  }

  return (
    <div className="space-y-4 p-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-2xl font-bold text-foreground">{t('reports.heading')}</h1>
        <div className="flex flex-wrap items-center gap-2">
          <Select value={statusFilter} onValueChange={changeStatus}>
            <SelectTrigger className="w-[130px]" aria-label={t('reports.statusFilter')}>
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              {REPORT_STATUSES.map((s) => (
                <SelectItem key={s} value={s}>
                  {t(`reports.status.${s}`)}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
          <Select value={typeFilter} onValueChange={changeType}>
            <SelectTrigger className="w-[130px]" aria-label={t('reports.typeFilter')}>
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              {REPORT_TYPE_FILTERS.map((type) => (
                <SelectItem key={type} value={type}>
                  {t(`reports.type.${type}`)}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
          <span className="text-sm text-muted-foreground">{t('reports.total', { count: totalElements })}</span>
        </div>
      </div>

      {actionError && (
        <p role="alert" className="text-sm text-error-700 dark:text-error-400">
          {actionError}
        </p>
      )}

      <div className="overflow-auto rounded-xl border border-border bg-card">
        <table className="w-full text-sm">
          <thead>
            <tr className="border-b border-border text-left text-xs text-muted-foreground">
              <th className="px-4 py-3">{t('reports.content')}</th>
              <th className="px-4 py-3">{t('reports.reason')}</th>
              <th className="px-4 py-3">{t('reports.reporter')}</th>
              <th className="px-4 py-3">{t('reports.filed')}</th>
              <th className="px-4 py-3"></th>
            </tr>
          </thead>
          <tbody>
            {reports.length === 0 && (
              <tr>
                <td colSpan={5} className="px-4 py-8 text-center text-muted-foreground">
                  {t('reports.empty')}
                </td>
              </tr>
            )}
            {reports.map((r) => {
              const link = reportContentLink(r);
              const actions = reportActions(r);
              const busy = busyId === r.id;
              return (
                <tr key={r.id} className="border-b border-border/50 align-top last:border-0">
                  <td className="min-w-64 max-w-md px-4 py-3">
                    <div className="mb-1 flex flex-wrap items-center gap-2">
                      <Badge variant="secondary">{t(`reports.type.${r.targetType}`)}</Badge>
                      {r.solutionPublished === false && <Badge variant="warning">{t('reports.hidden')}</Badge>}
                      {link && r.solutionTitle && (
                        <Link to={link} className="font-medium text-foreground hover:underline">
                          {r.targetType === 'COMMENT'
                            ? t('reports.commentOn', { title: r.solutionTitle })
                            : r.solutionTitle}
                        </Link>
                      )}
                    </div>
                    <p className="line-clamp-3 whitespace-pre-line break-words text-muted-foreground">
                      {link ? r.preview : t('reports.deleted')}
                    </p>
                  </td>
                  <td className="min-w-40 max-w-xs whitespace-pre-line break-words px-4 py-3 text-foreground">{r.reason}</td>
                  <td className="whitespace-nowrap px-4 py-3 text-foreground">{r.reporterUsername}</td>
                  <td className="whitespace-nowrap px-4 py-3 text-muted-foreground">
                    {formatDate(r.createdAt, i18n.language)}
                  </td>
                  <td className="px-4 py-3">
                    <div className="flex justify-end gap-2">
                      {actions.visibility && r.solutionId != null && (
                        <Button
                          variant="outline"
                          size="sm"
                          disabled={busy}
                          onClick={() => {
                            const id = r.solutionId as number;
                            void act(r, () => (actions.visibility === 'HIDE' ? hideSolution(id) : unhideSolution(id)));
                          }}
                        >
                          {actions.visibility === 'HIDE' ? t('reports.hide') : t('reports.unhide')}
                        </Button>
                      )}
                      {actions.resolve && (
                        <Button
                          size="sm"
                          disabled={busy}
                          onClick={() => void act(r, () => resolveReport(r.id, 'RESOLVE'))}
                        >
                          {t('reports.resolve')}
                        </Button>
                      )}
                    </div>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>

      {totalPages > 1 && (
        <div className="flex items-center justify-center gap-2">
          <button
            onClick={() => setPage((p) => Math.max(0, p - 1))}
            disabled={page === 0}
            className="rounded-md border border-border px-3 py-1.5 text-sm text-foreground transition-colors hover:bg-muted disabled:opacity-40"
          >
            {tc('button.previous')}
          </button>
          <span className="text-sm text-muted-foreground">
            {tc('pagination.pageOf', { current: page + 1, total: totalPages })}
          </span>
          <button
            onClick={() => setPage((p) => Math.min(totalPages - 1, p + 1))}
            disabled={page >= totalPages - 1}
            className="rounded-md border border-border px-3 py-1.5 text-sm text-foreground transition-colors hover:bg-muted disabled:opacity-40"
          >
            {tc('button.next')}
          </button>
        </div>
      )}
    </div>
  );
}
