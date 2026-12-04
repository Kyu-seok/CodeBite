import { useEffect, useId, useState, type RefObject } from 'react';
import { useTranslation } from 'react-i18next';
import { ExternalLink } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
  DialogFooter,
} from '@/components/ui/Dialog';
import { languageLabel } from './submissionDisplay';
import {
  EDIT_REQUEST_KINDS,
  MAX_DESCRIPTION,
  MAX_EXAMPLE,
  canSendEditRequest,
  editRequestUrl,
  takesExample,
  type EditRequestKind,
} from './editRequest';

/**
 * An admin's Edit Request (GLOSSARY.md): it becomes a prefilled issue on the edit-request form,
 * carrying the kind label, which the admin posts on GitHub. The editor's code is never part of it.
 */
export function EditRequestDialog({
  open,
  onClose,
  problemSlug,
  problemTitle,
  language,
  returnFocusRef,
}: {
  open: boolean;
  onClose: () => void;
  problemSlug: string;
  problemTitle: string;
  language: string;
  /** Set when opened from a menu item that is gone by close time: focus goes to the menu's trigger. */
  returnFocusRef?: RefObject<HTMLButtonElement | null>;
}) {
  const { t } = useTranslation('problem');
  const { t: tc } = useTranslation('common');
  const [kind, setKind] = useState<EditRequestKind>(EDIT_REQUEST_KINDS[0]);
  const [description, setDescription] = useState('');
  const [example, setExample] = useState('');
  // The issue URL once opened; kept so a blocked popup still has a way through.
  const [issueUrl, setIssueUrl] = useState<string | null>(null);
  const fieldId = useId();

  useEffect(() => {
    if (open) {
      // eslint-disable-next-line react-hooks/set-state-in-effect -- The dialog stays mounted while closed; each opening starts a blank request.
      setKind(EDIT_REQUEST_KINDS[0]);
      setDescription('');
      setExample('');
      setIssueUrl(null);
    }
  }, [open]);

  const handleSubmit = () => {
    const url = editRequestUrl({
      kind,
      description,
      example,
      problemSlug,
      problemTitle,
      pageUrl: window.location.href,
      language: languageLabel(language),
    });
    // With noopener, window.open returns null even on success, so the link is offered as well.
    window.open(url, '_blank', 'noopener,noreferrer');
    setIssueUrl(url);
  };

  const inputClass =
    'w-full rounded-md border border-border bg-background px-3 py-2 text-sm text-foreground placeholder:text-muted-foreground focus:outline-none focus:ring-2 focus:ring-ring';

  return (
    <Dialog open={open} onOpenChange={(isOpen) => { if (!isOpen) onClose(); }}>
      <DialogContent
        className="max-w-md"
        onCloseAutoFocus={
          returnFocusRef
            ? (e) => {
                e.preventDefault();
                returnFocusRef.current?.focus();
              }
            : undefined
        }>
        <DialogHeader>
          <DialogTitle>{t('editRequest.title')}</DialogTitle>
          <DialogDescription>{t('editRequest.description')}</DialogDescription>
        </DialogHeader>
        {issueUrl ? (
          <div className="py-6 text-center" role="status">
            <p className="text-sm font-medium text-foreground">{t('editRequest.opened')}</p>
            <p className="mt-1 text-xs text-muted-foreground">{t('editRequest.openedHint')}</p>
            <a
              href={issueUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="mt-3 inline-flex items-center gap-1 text-xs text-accent-700 underline-offset-4 hover:underline dark:text-accent-400">
              {t('editRequest.openManually')}
              <ExternalLink className="h-3 w-3" />
            </a>
            <div>
              <Button variant="outline" size="sm" className="mt-4" onClick={onClose}>
                {tc('button.close')}
              </Button>
            </div>
          </div>
        ) : (
          <>
            <div className="mt-2 space-y-4">
              <div>
                <label htmlFor={`${fieldId}-kind`} className="mb-1.5 block text-sm font-medium text-foreground">
                  {t('editRequest.kind')}
                </label>
                <select
                  id={`${fieldId}-kind`}
                  value={kind}
                  onChange={(e) => setKind(e.target.value as EditRequestKind)}
                  aria-describedby={`${fieldId}-kind-hint`}
                  className={inputClass}>
                  {EDIT_REQUEST_KINDS.map((k) => (
                    <option key={k} value={k}>{t(`editRequest.kinds.${k}`)}</option>
                  ))}
                </select>
                <p id={`${fieldId}-kind-hint`} className="mt-1.5 text-xs text-muted-foreground">
                  {t(`editRequest.hints.${kind}`)}
                </p>
              </div>
              <div>
                <label htmlFor={`${fieldId}-description`} className="mb-1.5 block text-sm font-medium text-foreground">
                  {t('editRequest.descriptionLabel')}
                </label>
                <textarea
                  id={`${fieldId}-description`}
                  value={description}
                  onChange={(e) => setDescription(e.target.value)}
                  maxLength={MAX_DESCRIPTION}
                  rows={4}
                  placeholder={t('editRequest.placeholder')}
                  className={`${inputClass} resize-none`}
                />
              </div>
              {takesExample(kind) && (
                <div>
                  <label htmlFor={`${fieldId}-example`} className="mb-1.5 block text-sm font-medium text-foreground">
                    {t('editRequest.exampleLabel')}
                  </label>
                  <input
                    id={`${fieldId}-example`}
                    value={example}
                    onChange={(e) => setExample(e.target.value)}
                    maxLength={MAX_EXAMPLE}
                    inputMode="numeric"
                    placeholder={t('editRequest.examplePlaceholder')}
                    className={inputClass}
                  />
                </div>
              )}
              <p className="text-xs text-muted-foreground">{t('editRequest.githubNote')}</p>
            </div>
            <DialogFooter className="mt-4">
              <Button variant="outline" size="sm" onClick={onClose}>
                {tc('button.cancel')}
              </Button>
              <Button size="sm" onClick={handleSubmit} disabled={!canSendEditRequest(description)}>
                {t('editRequest.submit')}
                <ExternalLink className="h-3.5 w-3.5" />
              </Button>
            </DialogFooter>
          </>
        )}
      </DialogContent>
    </Dialog>
  );
}
