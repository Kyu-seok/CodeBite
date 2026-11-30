import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { getUsers } from '@/api/admin';
import type { AdminUser } from '@/types/admin';
import Spinner from '@/components/ui/Spinner';
import LoadError from '@/components/ui/LoadError';
import { Badge } from '@/components/ui/Badge';
import { formatDate, timeAgo } from '@/lib/dates';

const THIRTY_DAYS_MS = 30 * 24 * 60 * 60 * 1000;

export default function UserListPage() {
  const { t, i18n } = useTranslation('admin');
  const { t: tc } = useTranslation('common');
  const [users, setUsers] = useState<AdminUser[]>([]);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  const [status, setStatus] = useState<'loading' | 'ready' | 'failed'>('loading');
  const [now] = useState(() => Date.now());

  const fetchUsers = useCallback(() => {
    getUsers(page, 50)
      .then((res) => {
        setUsers(res.data.content);
        setTotalPages(res.data.totalPages);
        setTotalElements(res.data.totalElements);
        setStatus('ready');
      })
      .catch(() => setStatus('failed'));
  }, [page]);

  useEffect(fetchUsers, [fetchUsers]);

  const retry = () => {
    setStatus('loading');
    fetchUsers();
  };

  // Recent activity reads as relative time; older than a month, as a date.
  const lastActive = (iso: string | null) => {
    if (!iso) return '—';
    return now - new Date(iso).getTime() < THIRTY_DAYS_MS
      ? timeAgo(iso, i18n.language, { justNow: t('time.justNow') })
      : formatDate(iso, i18n.language);
  };

  if (status === 'loading' && users.length === 0) {
    return (
      <div className="flex h-full items-center justify-center">
        <Spinner />
      </div>
    );
  }

  if (status === 'failed') {
    return (
      <div className="space-y-4 p-6">
        <h1 className="text-2xl font-bold text-foreground">{t('users.heading')}</h1>
        <LoadError onRetry={retry} />
      </div>
    );
  }

  return (
    <div className="space-y-4 p-6">
      <div className="flex items-center justify-between">
        <h1 className="text-2xl font-bold text-foreground">{t('users.heading')}</h1>
        <span className="text-sm text-muted-foreground">{t('users.total', { count: totalElements })}</span>
      </div>

      <div className="overflow-auto rounded-xl border border-border bg-card">
        <table className="w-full text-sm">
          <thead>
            <tr className="border-b border-border text-left text-xs text-muted-foreground">
              <th className="px-4 py-3">{t('users.user')}</th>
              <th className="px-4 py-3">{t('users.role')}</th>
              <th className="px-4 py-3">{t('users.solved')}</th>
              <th className="px-4 py-3">{t('users.lastActive')}</th>
              <th className="px-4 py-3">{t('users.joined')}</th>
              <th className="px-4 py-3"></th>
            </tr>
          </thead>
          <tbody>
            {users.map((u) => (
              <tr key={u.id} className="border-b border-border/50 last:border-0">
                <td className="px-4 py-3">
                  <div className="flex items-center gap-3">
                    {u.avatarUrl ? (
                      <img
                        src={u.avatarUrl}
                        alt=""
                        className="h-8 w-8 rounded-full"
                      />
                    ) : (
                      <div className="flex h-8 w-8 items-center justify-center rounded-full bg-muted text-xs font-medium text-muted-foreground">
                        {u.username.charAt(0).toUpperCase()}
                      </div>
                    )}
                    <div>
                      <p className="font-medium text-foreground">{u.username}</p>
                      <p className="text-xs text-muted-foreground">{u.email}</p>
                    </div>
                  </div>
                </td>
                <td className="px-4 py-3">
                  <Badge variant={u.role === 'ADMIN' ? 'default' : 'secondary'}>
                    {u.role}
                  </Badge>
                </td>
                <td className="px-4 py-3 text-foreground">{u.solvedCount}</td>
                <td className="px-4 py-3 text-muted-foreground">{lastActive(u.lastActiveAt)}</td>
                <td className="px-4 py-3 text-muted-foreground">
                  {u.createdAt ? formatDate(u.createdAt, i18n.language) : '—'}
                </td>
                <td className="px-4 py-3 text-right">
                  <Link
                    to={`/admin/users/${u.id}/submissions`}
                    className="rounded-md border border-border px-2.5 py-1 text-xs text-muted-foreground transition-colors hover:bg-muted hover:text-foreground"
                  >
                    {t('users.viewSubmissions')}
                  </Link>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {/* Pagination */}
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
