import { describe, expect, it } from 'vitest';
import type { ReportListItem } from '@/types/solution';
import { reportActions, reportContentLink, reportsQuery } from './reports';

const solutionReport: ReportListItem = {
  id: 7,
  targetType: 'SOLUTION',
  targetId: 41,
  reporterUsername: 'reportfiler',
  reason: 'Copied from an editorial',
  status: 'OPEN',
  preview: 'Sort the drawer, then walk two pointers inward.',
  createdAt: '2026-12-01T09:00:00Z',
  problemSlug: 'snack-drawer-pair',
  solutionId: 41,
  solutionTitle: 'Two pointers after sorting',
  solutionPublished: true,
};

const commentReport: ReportListItem = {
  ...solutionReport,
  id: 8,
  targetType: 'COMMENT',
  targetId: 300,
  reason: 'Spam',
  preview: 'buy my course',
  solutionPublished: null,
};

const deletedReport: ReportListItem = {
  ...solutionReport,
  id: 9,
  preview: '(deleted)',
  problemSlug: null,
  solutionId: null,
  solutionTitle: null,
  solutionPublished: null,
};

describe('reportsQuery', () => {
  it('asks for one status and every target type', () => {
    expect(reportsQuery('OPEN', 'ALL', 0)).toEqual({ status: 'OPEN', page: 0, size: 50 });
  });

  it('narrows to one target type', () => {
    expect(reportsQuery('RESOLVED', 'COMMENT', 2)).toEqual({ status: 'RESOLVED', type: 'COMMENT', page: 2, size: 50 });
  });
});

describe('reportContentLink', () => {
  it('opens a reported solution on its page', () => {
    expect(reportContentLink(solutionReport)).toBe('/problems/snack-drawer-pair/solutions/41');
  });

  it('opens a reported comment on the solution it sits on', () => {
    expect(reportContentLink({ ...commentReport, solutionId: 41 })).toBe('/problems/snack-drawer-pair/solutions/41');
  });

  it('has no link when the content is gone', () => {
    expect(reportContentLink(deletedReport)).toBeNull();
  });
});

describe('reportActions', () => {
  it('offers Resolve and Hide on an open report of a visible solution', () => {
    expect(reportActions(solutionReport)).toEqual({ resolve: true, visibility: 'HIDE' });
  });

  it('offers Unhide on a hidden solution', () => {
    expect(reportActions({ ...solutionReport, solutionPublished: false })).toEqual({ resolve: true, visibility: 'UNHIDE' });
  });

  it('offers only Resolve on a comment report', () => {
    expect(reportActions(commentReport)).toEqual({ resolve: true, visibility: null });
  });

  it('offers no Resolve once a report is closed, but still Hide or Unhide', () => {
    expect(reportActions({ ...solutionReport, status: 'RESOLVED', solutionPublished: false }))
      .toEqual({ resolve: false, visibility: 'UNHIDE' });
    expect(reportActions({ ...commentReport, status: 'DISMISSED' })).toEqual({ resolve: false, visibility: null });
  });

  it('offers no Hide or Unhide when the solution is gone', () => {
    expect(reportActions(deletedReport)).toEqual({ resolve: true, visibility: null });
  });
});
