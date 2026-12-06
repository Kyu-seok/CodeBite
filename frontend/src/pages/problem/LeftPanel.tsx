import { lazy, Suspense, useState, type ReactElement } from 'react';
import { useTranslation } from 'react-i18next';
import { Tabs, TabsList, TabsTrigger, TabsContent } from '@/components/ui/Tabs';
import { Button } from '@/components/ui/Button';
import { Tooltip, TooltipTrigger, TooltipContent } from '@/components/ui/Tooltip';
import { DescriptionPanel } from './DescriptionPanel';
import { SubmissionsPanel } from './SubmissionsPanel';
import { SolutionsListPanel } from './solutions/SolutionsListPanel';
import type { Difficulty } from '@/types/problem';
import type { CustomTestCaseInput, SubmissionListItem } from '@/types/submission';
import type { AddCustomTestOutcome } from './customTests';
import { PanelLeftClose, PanelLeftOpen, Maximize2, Minimize2, Footprints } from 'lucide-react';
import Spinner from '@/components/ui/Spinner';
import { leftTabs, type LeftTab, type WalkthroughPlace } from './walkthrough/walkthroughTab';
import { cn } from '@/lib/utils';
import { useCanRecall } from '@/hooks/useCanRecall';

// The player downloads only when the Walkthrough tab opens.
const WalkthroughPanel = lazy(() => import('./walkthrough/WalkthroughPanel'));

function DescriptionIcon() {
  return (
    <svg
      xmlns="http://www.w3.org/2000/svg"
      width="14"
      height="14"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round">
      <path d="M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z" />
      <path d="M14 2v4a2 2 0 0 0 2 2h4" />
    </svg>
  );
}

function HistoryIcon() {
  return (
    <svg
      xmlns="http://www.w3.org/2000/svg"
      width="14"
      height="14"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round">
      <path d="M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8" />
      <path d="M3 3v5h5" />
      <path d="M12 7v5l4 2" />
    </svg>
  );
}

function LightbulbIcon() {
  return (
    <svg
      xmlns="http://www.w3.org/2000/svg"
      width="14"
      height="14"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round">
      <path d="M15 14c.2-1 .7-1.7 1.5-2.5 1-.9 1.5-2.2 1.5-3.5A6 6 0 0 0 6 8c0 1 .2 2.2 1.5 3.5.7.7 1.3 1.5 1.5 2.5" />
      <path d="M9 18h6" />
      <path d="M10 22h4" />
    </svg>
  );
}

function WalkthroughIcon() {
  return <Footprints className="h-3.5 w-3.5" aria-hidden="true" />;
}

interface LeftPanelProps {
  slug: string;
  title: string;
  difficulty: Difficulty;
  /** The Tutorial Problem, labelled "Tutorial". */
  tutorial: boolean;
  description: string;
  constraints: string | null;
  /** The problem's languages, for the Solutions filter. */
  languages: string[];
  isAuthenticated: boolean;
  submissions: SubmissionListItem[];
  /** The submissions list request failed; the tab shows an error with a retry instead of "no submissions". */
  submissionsFailed: boolean;
  onRetrySubmissions: () => void;
  activeTab: string;
  onTabChange: (tab: string) => void;
  onUpdateNote?: (id: number, notes: string) => void;
  onLoadIntoEditor?: (code: string, language: string) => void;
  onAddCustomTest?: (tc: CustomTestCaseInput) => AddCustomTestOutcome;
  onFold?: () => void;
  onMaximize?: () => void;
  isMaximized?: boolean;
  /** The problem has a Walkthrough: the tab shows after Solutions. */
  hasWalkthrough: boolean;
  /** The submission the Submissions tab opens on, as the end of a Recall asks; null for the list. */
  openSubmissionId?: number | null;
  /** The problem has a Recall Set: the description offers a Recall when the backend says the user can start one. */
  hasRecallSet: boolean;
  /** Where the learner is in the Walkthrough, kept by the page so it survives switching tabs. */
  walkthroughPlace: WalkthroughPlace;
  onRevealWalkthrough: () => void;
  onWalkthroughStep: (run: number, frame: number) => void;
}

export function LeftPanel({
  slug,
  title,
  difficulty,
  tutorial,
  description,
  constraints,
  languages,
  isAuthenticated,
  submissions,
  submissionsFailed,
  onRetrySubmissions,
  activeTab,
  onTabChange,
  onUpdateNote,
  onLoadIntoEditor,
  onAddCustomTest,
  onFold,
  onMaximize,
  isMaximized,
  openSubmissionId = null,
  hasRecallSet,
  hasWalkthrough,
  walkthroughPlace,
  onRevealWalkthrough,
  onWalkthroughStep,
}: LeftPanelProps) {
  const { t } = useTranslation('problem');
  const [selectedSubmissionId, setSelectedSubmissionId] = useState<number | null>(openSubmissionId);
  // Asked again whenever the submissions list changes: an Accepted one can make a Recall possible.
  const canRecall = useCanRecall(slug, isAuthenticated && hasRecallSet, submissions.map((s) => `${s.id}:${s.status}`).join(','));

  const handleOpenSubmission = (id: number) => {
    setSelectedSubmissionId(id);
    onTabChange('submissions');
  };

  return (
    <div className="flex h-full flex-col">
      <Tabs
        value={activeTab}
        onValueChange={(v) => {
          onTabChange(v);
          if (v !== 'submissions') setSelectedSubmissionId(null);
        }}
        className="flex h-full flex-col"
      >
        <div className="group flex items-center justify-between border-b border-border bg-muted">
          {/* Four tabs don't fit a phone as they are: there they drop their icons and some padding, and scroll if still too wide. */}
          <TabsList className="min-w-0 justify-start overflow-x-auto max-sm:[&_svg]:hidden max-sm:[&>button]:px-2 max-sm:[&>button]:text-[13px]">
            <TabsTrigger value="description" className="gap-1.5">
              <DescriptionIcon />
              {t('tabs.description')}
            </TabsTrigger>
            <TabsTrigger value="submissions" className="gap-1.5">
              <HistoryIcon />
              {t('tabs.submissions')}
            </TabsTrigger>
            <TabsTrigger value="solutions" className="gap-1.5">
              <LightbulbIcon />
              {t('tabs.solutions')}
            </TabsTrigger>
            {hasWalkthrough && (
              <TabsTrigger value="walkthrough" className="gap-1.5">
                <WalkthroughIcon />
                {t('tabs.walkthrough')}
              </TabsTrigger>
            )}
          </TabsList>
          {/* Fold and maximize work only in the desktop split, so the stacked layout leaves them out. */}
          <div className="flex shrink-0 items-center pr-1 max-md:hidden opacity-0 transition-opacity group-hover:opacity-100 group-focus-within:opacity-100 [@media(hover:none)]:opacity-100">
            <Tooltip>
              <TooltipTrigger>
                <Button
                  variant="ghost"
                  size="icon"
                  className="h-7 w-7"
                  onClick={onFold}
                  aria-label={t('workspace.foldPanel')}>
                  <PanelLeftClose className="h-3.5 w-3.5" />
                </Button>
              </TooltipTrigger>
              <TooltipContent>{t('workspace.foldPanel')}</TooltipContent>
            </Tooltip>
            <Tooltip>
              <TooltipTrigger>
                <Button
                  variant="ghost"
                  size="icon"
                  className="h-7 w-7"
                  onClick={onMaximize}
                  aria-label={t(isMaximized ? 'workspace.restore' : 'workspace.maximize')}>
                  {isMaximized ? <Minimize2 className="h-3.5 w-3.5" /> : <Maximize2 className="h-3.5 w-3.5" />}
                </Button>
              </TooltipTrigger>
              <TooltipContent>{t(isMaximized ? 'workspace.restore' : 'workspace.maximize')}</TooltipContent>
            </Tooltip>
          </div>
        </div>

        <div className="flex-1 overflow-auto">
          <TabsContent value="description" className="mt-0">
            <DescriptionPanel
              slug={slug}
              title={title}
              difficulty={difficulty}
              tutorial={tutorial}
              description={description}
              constraints={constraints}
              isAuthenticated={isAuthenticated}
              onOpenSubmission={handleOpenSubmission}
              canRecall={canRecall}
            />
          </TabsContent>

          <TabsContent value="submissions" className="mt-0">
            <SubmissionsPanel
              isAuthenticated={isAuthenticated}
              submissions={submissions}
              failed={submissionsFailed}
              onRetry={onRetrySubmissions}
              selectedSubmissionId={selectedSubmissionId}
              onSelectSubmission={setSelectedSubmissionId}
              onUpdateNote={onUpdateNote}
              onLoadIntoEditor={onLoadIntoEditor}
              onAddCustomTest={onAddCustomTest}
            />
          </TabsContent>

          <TabsContent value="solutions" className="mt-0 h-full">
            <SolutionsListPanel slug={slug} languages={languages} isAuthenticated={isAuthenticated} />
          </TabsContent>

          {hasWalkthrough && (
            <TabsContent value="walkthrough" className="mt-0">
              <Suspense fallback={<Spinner size="sm" />}>
                <WalkthroughPanel
                  slug={slug}
                  place={walkthroughPlace}
                  onReveal={onRevealWalkthrough}
                  onStep={onWalkthroughStep}
                />
              </Suspense>
            </TabsContent>
          )}
        </div>
      </Tabs>
    </div>
  );
}

const STRIP_TABS: Record<LeftTab, { Icon: () => ReactElement; labelKey: `tabs.${LeftTab}` }> = {
  description: { Icon: DescriptionIcon, labelKey: 'tabs.description' },
  submissions: { Icon: HistoryIcon, labelKey: 'tabs.submissions' },
  solutions: { Icon: LightbulbIcon, labelKey: 'tabs.solutions' },
  walkthrough: { Icon: WalkthroughIcon, labelKey: 'tabs.walkthrough' },
};

interface CollapsedLeftStripProps {
  activeTab: string;
  onTabSelect: (tab: string) => void;
  onExpand: () => void;
  onMaximize: () => void;
  isMaximized: boolean;
  hasWalkthrough: boolean;
}

export function CollapsedLeftStrip({
  activeTab,
  hasWalkthrough,
  onTabSelect,
  onExpand,
  onMaximize,
  isMaximized,
}: CollapsedLeftStripProps) {
  const { t } = useTranslation('problem');

  return (
    <div className="group/strip flex h-full flex-col items-center py-2">
      {/* Tab buttons — clicking sets the active tab without expanding */}
      <div className="flex flex-1 flex-col items-center gap-1 w-full">
        {leftTabs(hasWalkthrough).map((id) => {
          const { Icon, labelKey } = STRIP_TABS[id];
          return (
          <Tooltip key={id}>
            <TooltipTrigger asChild>
              <button
                type="button"
                aria-pressed={activeTab === id}
                onClick={() => onTabSelect(id)}
                className={cn(
                  'flex w-full flex-col items-center gap-1 rounded py-2 px-1 transition-colors',
                  activeTab === id
                    ? 'text-foreground'
                    : 'text-muted-foreground hover:bg-muted hover:text-foreground',
                )}>
                <Icon />
                <span className="[writing-mode:vertical-rl] text-xs font-medium leading-none">
                  {t(labelKey)}
                </span>
              </button>
            </TooltipTrigger>
            <TooltipContent side="right">{t(labelKey)}</TooltipContent>
          </Tooltip>
          );
        })}
      </div>

      {/* Bottom buttons — visible on hover */}
      <div className="flex flex-col items-center gap-1 pb-1 opacity-0 transition-opacity group-hover/strip:opacity-100 group-focus-within/strip:opacity-100 [@media(hover:none)]:opacity-100">
        <Tooltip>
          <TooltipTrigger>
            <Button
              variant="ghost"
              size="icon"
              className="h-7 w-7"
              onClick={onExpand}
              aria-label={t('workspace.expandPanel')}>
              <PanelLeftOpen className="h-3.5 w-3.5" />
            </Button>
          </TooltipTrigger>
          <TooltipContent side="right">{t('workspace.expandPanel')}</TooltipContent>
        </Tooltip>
        <Tooltip>
          <TooltipTrigger>
            <Button
              variant="ghost"
              size="icon"
              className="h-7 w-7"
              onClick={onMaximize}
              aria-label={t(isMaximized ? 'workspace.restore' : 'workspace.maximize')}>
              {isMaximized ? <Minimize2 className="h-3.5 w-3.5" /> : <Maximize2 className="h-3.5 w-3.5" />}
            </Button>
          </TooltipTrigger>
          <TooltipContent side="right">{t(isMaximized ? 'workspace.restore' : 'workspace.maximize')}</TooltipContent>
        </Tooltip>
      </div>
    </div>
  );
}
