import { ISSUE_FORM_URL } from './problemReport';

/**
 * An Edit Request (GLOSSARY.md, docs/adr/0015) as a prefilled GitHub issue: an admin's instruction
 * to change one problem in one named way, posted through the issue form
 * `.github/ISSUE_TEMPLATE/edit-request.yml`. The kind label rides in the URL, since the form's own
 * labels never carry one: only an admin's kind label approves a request.
 */
export const EDIT_REQUEST_TEMPLATE = 'edit-request.yml';

/** In the order the form's dropdown lists them. */
export const EDIT_REQUEST_KINDS = ['restatement', 'testCaseCorrection', 'diagram', 'walkthrough', 'recallSet'] as const;
export type EditRequestKind = (typeof EDIT_REQUEST_KINDS)[number];

/**
 * Each kind's dropdown option text (prefilled by exact text), its label, and whether it names an
 * example: a Diagram or a Walkthrough is drawn under one.
 */
const KINDS: Record<EditRequestKind, { option: string; label: string; takesExample: boolean }> = {
  restatement: { option: 'Restatement', label: 'edit:restatement', takesExample: false },
  testCaseCorrection: { option: 'Test Case Correction', label: 'edit:test-case-correction', takesExample: false },
  diagram: { option: 'Diagram', label: 'edit:diagram', takesExample: true },
  walkthrough: { option: 'Walkthrough', label: 'edit:walkthrough', takesExample: true },
  recallSet: { option: 'Recall Set', label: 'edit:recall-set', takesExample: false },
};

/**
 * The form's own labels, sent again with the kind label: GitHub doesn't document whether URL
 * labels add to a form's labels or replace them, so the URL names all three.
 */
const FORM_LABELS = ['edit-request', 'needs-triage'];

export function takesExample(kind: EditRequestKind): boolean {
  return KINDS[kind].takesExample;
}

/** The longest description and example the dialog allows; longer text is cut. */
export const MAX_DESCRIPTION = 600;
export const MAX_EXAMPLE = 20;
/** The URL at the limits above, all in Hangul (nine URL characters each), stays under this. */
export const MAX_URL_LENGTH = 8000;

export interface EditRequest {
  kind: EditRequestKind;
  description: string;
  /** The example number, kept only for a Diagram or a Walkthrough. */
  example?: string;
  problemSlug: string;
  problemTitle: string;
  pageUrl: string;
  language: string;
}

/** The issue form's fields, by the ids `edit-request.yml` gives them, in its order. */
export function editRequestFields(request: EditRequest): Record<string, string> {
  return {
    kind: KINDS[request.kind].option,
    description: request.description.trim().slice(0, MAX_DESCRIPTION),
    example: takesExample(request.kind) ? (request.example ?? '').trim().slice(0, MAX_EXAMPLE) : '',
    problem: request.problemSlug,
    'problem-title': request.problemTitle,
    page: request.pageUrl,
    language: request.language,
  };
}

export function editRequestUrl(request: EditRequest): string {
  const params = new URLSearchParams({
    template: EDIT_REQUEST_TEMPLATE,
    title: `[Edit request] ${request.problemSlug}: ${KINDS[request.kind].option}`,
    labels: [...FORM_LABELS, KINDS[request.kind].label].join(','),
    ...editRequestFields(request),
  });
  return `${ISSUE_FORM_URL}?${params}`;
}

/** A request needs words saying what to change. */
export function canSendEditRequest(description: string): boolean {
  return description.trim() !== '';
}
