import { describe, expect, it } from 'vitest';
import form from '../../../../.github/ISSUE_TEMPLATE/edit-request.yml?raw';
import {
  EDIT_REQUEST_KINDS,
  MAX_DESCRIPTION,
  MAX_EXAMPLE,
  MAX_URL_LENGTH,
  editRequestFields,
  editRequestUrl,
  type EditRequest,
} from './editRequest';

function request(overrides: Partial<EditRequest> = {}): EditRequest {
  return {
    kind: 'diagram',
    description: '  Draw the grid under example 1. ',
    example: '1',
    problemSlug: 'island-count',
    problemTitle: 'Island Count',
    pageUrl: 'https://code-bite.com/problems/island-count',
    language: 'Python',
    ...overrides,
  };
}

/** The form's field ids, in order, read from the form itself. */
function formFieldIds(): string[] {
  return [...form.matchAll(/^\s+id:\s*(\S+)\s*$/gm)].map((m) => m[1]);
}

function formOptions(): string[] {
  const block = form.slice(form.indexOf('options:'), form.indexOf('validations:', form.indexOf('options:')));
  return [...block.matchAll(/^\s+-\s+(.+?)\s*$/gm)].map((m) => m[1]);
}

function formLabels(): string[] {
  const line = form.match(/^labels:\s*\[(.*)\]\s*$/m);
  return line ? line[1].split(',').map((l) => l.trim().replace(/^"|"$/g, '')) : [];
}

describe('editRequestFields', () => {
  it('fills exactly the fields the edit-request form defines, by its ids and in its order', () => {
    expect(Object.keys(editRequestFields(request()))).toEqual(formFieldIds());
  });

  it("names each kind by the form's own dropdown option text", () => {
    expect(EDIT_REQUEST_KINDS.map((kind) => editRequestFields(request({ kind })).kind)).toEqual(formOptions());
  });

  it('carries the request as the form asks for it', () => {
    expect(editRequestFields(request())).toEqual({
      kind: 'Diagram',
      description: 'Draw the grid under example 1.',
      example: '1',
      problem: 'island-count',
      'problem-title': 'Island Count',
      page: 'https://code-bite.com/problems/island-count',
      language: 'Python',
    });
  });

  it('keeps an example only for a Diagram or a Walkthrough', () => {
    expect(editRequestFields(request({ kind: 'walkthrough', example: ' 2 ' })).example).toBe('2');
    expect(editRequestFields(request({ kind: 'restatement', example: '2' })).example).toBe('');
    expect(editRequestFields(request({ kind: 'testCaseCorrection', example: '2' })).example).toBe('');
    expect(editRequestFields(request({ kind: 'recallSet', example: '2' })).example).toBe('');
  });

  it("never carries the editor's code, even when handed it", () => {
    const code = 'class Solution:\n    def count(self, grid): return 42';
    const withCode = { ...request(), code } as EditRequest;
    const url = editRequestUrl(withCode);
    expect(url).not.toContain(encodeURIComponent('return 42'));
    expect(decodeURIComponent(url.replace(/\+/g, ' '))).not.toContain('return 42');
  });
});

describe('editRequestUrl', () => {
  it('opens the edit-request form with a title naming the problem and the kind', () => {
    const url = new URL(editRequestUrl(request({ kind: 'testCaseCorrection' })));
    expect(url.origin + url.pathname).toBe('https://github.com/Kyu-seok/CodeBite/issues/new');
    expect(url.searchParams.get('template')).toBe('edit-request.yml');
    expect(form).toMatch(/^title: "\[Edit request\] "$/m);
    expect(url.searchParams.get('title')).toBe('[Edit request] island-count: Test Case Correction');
  });

  it("adds the kind's label and keeps the form's own labels", () => {
    expect(formLabels()).toEqual(['edit-request', 'needs-triage']);
    const labels = (kind: EditRequest['kind']) =>
      new URL(editRequestUrl(request({ kind }))).searchParams.get('labels')?.split(',');
    expect(labels('restatement')).toEqual(['edit-request', 'needs-triage', 'edit:restatement']);
    expect(labels('testCaseCorrection')).toEqual(['edit-request', 'needs-triage', 'edit:test-case-correction']);
    expect(labels('diagram')).toEqual(['edit-request', 'needs-triage', 'edit:diagram']);
    expect(labels('walkthrough')).toEqual(['edit-request', 'needs-triage', 'edit:walkthrough']);
    expect(labels('recallSet')).toEqual(['edit-request', 'needs-triage', 'edit:recall-set']);
  });

  it('stays short enough to open at the longest description and example the dialog allows', () => {
    // Hangul is the costliest text a description holds: nine URL characters each.
    const url = editRequestUrl(
      request({
        description: '가'.repeat(MAX_DESCRIPTION),
        example: '나'.repeat(MAX_EXAMPLE),
        problemTitle: '다'.repeat(100),
        pageUrl: `https://code-bite.com/problems/${'a'.repeat(80)}`,
        problemSlug: 'a'.repeat(80),
      }),
    );
    expect(url.length).toBeLessThanOrEqual(MAX_URL_LENGTH);
  });

  it('cuts a description past the longest the dialog allows', () => {
    const fields = editRequestFields(request({ description: 'x'.repeat(MAX_DESCRIPTION + 10) }));
    expect(fields.description).toHaveLength(MAX_DESCRIPTION);
  });
});
