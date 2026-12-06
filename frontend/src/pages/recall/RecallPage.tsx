import { useEffect, useRef, useState } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router-dom";
import { useTranslation } from "react-i18next";
import { isAxiosError } from "axios";
import { Check, X } from "lucide-react";
import { answerRecall, answerRecallPreview, finishRecall, startRecall } from "@/api/recalls";
import { languageLabel } from "@/pages/problem/submissionDisplay";
import { useProblem } from "@/hooks/useProblem";
import { useDocumentTitle } from "@/hooks/useDocumentTitle";
import { MarkdownRenderer } from "@/components/markdown/MarkdownRenderer";
import { Button } from "@/components/ui/Button";
import Spinner from "@/components/ui/Spinner";
import { CONFIDENCE_ORDER, useConfidenceLabel } from "@/lib/confidenceColors";
import { cn, focusRing } from "@/lib/utils";
import type { RecallChoice } from "@/types/recall";
import type { ProblemLocationState } from "@/pages/problem/ProblemDetailPage";
import {
  answered,
  chooseConfidence,
  current,
  localized,
  next,
  previewAnswer,
  progress,
  shownSnippet,
  snippetLanguages,
  startSession,
  switchLanguage,
  type ProgressMark,
  type RecallSession,
} from "./recallSession";

type StartError = "notSolved" | "noSet" | "failed";

/**
 * A Recall (ADR 0016): the questions one at a time, feedback after each, then the score and the
 * suggested Confidence to confirm. What is shown when is `recallSession`'s; this only draws it.
 */
/** What a link into a Recall carries: the page it was opened from, which the Recall goes back to. `RecallLink` writes it. */
export interface RecallLocationState {
  from?: string;
}

export default function RecallPage() {
  const { slug } = useParams<{ slug: string }>();
  const { t, i18n } = useTranslation("problem");
  const navigate = useNavigate();
  const location = useLocation();
  const { problem } = useProblem(slug!);
  useDocumentTitle(`${t("recall.title", { title: problem?.title ?? "" })} | CodeBite`);

  const [session, setSession] = useState<RecallSession | null>(null);
  const [startError, setStartError] = useState<StartError | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);

  // One Recall per visit: StrictMode runs effects twice in development, and each start is a new Recall.
  const started = useRef<string | null>(null);
  useEffect(() => {
    const key = `${slug}#${attempt}`;
    if (started.current === key) return;
    started.current = key;
    startRecall(slug!)
      .then((res) => setSession(startSession(res.data)))
      .catch((err) => {
        const status = isAxiosError(err) ? err.response?.status : undefined;
        setStartError(status === 409 ? "notSolved" : status === 404 ? "noSet" : "failed");
      });
  }, [slug, attempt]);

  // Started from the Due list, a Recall goes back there; from the problem page, back to the problem.
  const returnTo = (location.state as RecallLocationState | null)?.from ?? `/problems/${slug}`;
  const backLabel = returnTo.startsWith("/problems/") ? t("recall.back") : t("recall.backToDue");
  const text = (localizedText: Record<string, string>) => localized(localizedText, i18n.language);

  if (startError) {
    return (
      <div className="mx-auto max-w-2xl px-4 py-10">
        <p role="alert" className="text-sm text-foreground">{t(`recall.${startError}`)}</p>
        <div className="mt-4 flex gap-2">
          {startError === "failed" && (
            <Button
              variant="outline"
              size="sm"
              onClick={() => {
                setStartError(null);
                setAttempt((n) => n + 1);
              }}
            >
              {t("recall.retry")}
            </Button>
          )}
          <Link
            to={`/problems/${slug}`}
            className={cn("inline-flex h-8 items-center rounded-md px-3 text-xs hover:bg-foreground/10", focusRing)}
          >
            {t("recall.back")}
          </Link>
        </div>
      </div>
    );
  }

  if (!session) {
    return (
      <div className="mx-auto max-w-2xl px-4 py-10">
        <Spinner />
      </div>
    );
  }

  const view = current(session);

  const handleAnswer = async (choiceId: string) => {
    if (busy || view.phase !== "asking") return;
    setBusy(true);
    setActionError(null);
    try {
      const res =
        session.recallId === null
          ? await answerRecallPreview(slug!, previewAnswer(session, choiceId))
          : await answerRecall(slug!, session.recallId, view.question.id, choiceId);
      setSession(answered(session, choiceId, res.data));
    } catch {
      setActionError(t("recall.answerFailed"));
    } finally {
      setBusy(false);
    }
  };

  const handleConfirm = async () => {
    if (busy || view.phase !== "end" || session.recallId === null) return;
    setBusy(true);
    setActionError(null);
    try {
      await finishRecall(slug!, session.recallId, view.confidence);
      navigate(returnTo);
    } catch {
      setActionError(t("recall.confirmFailed"));
      setBusy(false);
    }
  };

  return (
    <div className="mx-auto max-w-2xl px-4 py-6">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h1 className="text-xl font-bold text-foreground">
          {t("recall.heading")}
          {problem && <span className="font-normal text-muted-foreground"> · {problem.title}</span>}
        </h1>
        <Link to={returnTo} className={cn("text-xs text-muted-foreground hover:text-foreground", focusRing)}>
          {backLabel}
        </Link>
      </div>

      {session.preview && (
        <p role="note" className="mt-2 rounded-md border border-border bg-muted/40 px-3 py-2 text-xs text-muted-foreground">
          {t("recall.preview")}
        </p>
      )}

      {problem && (
        <details className="mt-3 rounded-md border border-border bg-muted/30 px-3 py-2">
          <summary className={cn("cursor-pointer text-sm font-medium text-muted-foreground", focusRing)}>
            {t("recall.statement")}
          </summary>
          <MarkdownRenderer source={problem.description} className="mt-2" />
        </details>
      )}

      <LanguageSwitcher
        languages={snippetLanguages(session)}
        value={session.language}
        onChange={(language) => setSession(switchLanguage(session, language))}
      />

      <ProgressStrip marks={progress(session)} />

      {view.phase === "end" ? (
        <EndCard
          score={view.result.score}
          total={view.result.total}
          intervals={view.result.intervals}
          confidence={view.confidence}
          suggested={view.result.suggested}
          ownCode={
            view.ownSubmissionId === null ? null : { to: `/problems/${slug}`, state: { openSubmission: view.ownSubmissionId } }
          }
          preview={view.preview}
          returnTo={returnTo}
          backLabel={backLabel}
          busy={busy}
          onChoose={(c) => setSession(chooseConfidence(session, c))}
          onConfirm={handleConfirm}
        />
      ) : (
        <section aria-live="polite" className="mt-4 rounded-lg border border-border bg-card p-4">
          <p className="text-xs text-muted-foreground">
            {t("recall.progress", { current: view.index + 1, total: session.questions.length })}
          </p>
          <h2 className="mt-1 text-base font-semibold text-foreground break-keep">{text(view.question.prompt)}</h2>
          <ul className="mt-3 space-y-2">
            {view.question.choices.map((choice) => (
              <li key={choice.id}>
                <ChoiceButton
                  choice={choice}
                  language={session.language}
                  text={text}
                  disabled={busy || view.phase === "feedback"}
                  mark={
                    view.phase === "feedback"
                      ? choice.id === view.feedback.rightChoiceId
                        ? "right"
                        : choice.id === view.picked
                          ? "wrong"
                          : null
                      : null
                  }
                  onPick={() => handleAnswer(choice.id)}
                />
                {view.phase === "feedback" && choice.id === view.picked && (
                  <p className="mt-1 px-1 text-sm text-foreground">
                    <span
                      className={cn(
                        "font-semibold",
                        view.feedback.right
                          ? "text-success-700 dark:text-success-400"
                          : "text-error-700 dark:text-error-400",
                      )}
                    >
                      {view.feedback.right ? t("recall.right") : t("recall.wrong")}.
                    </span>{" "}
                    {text(view.feedback.explanation)}
                  </p>
                )}
              </li>
            ))}
          </ul>
          {view.phase === "feedback" && (
            <div className="mt-4 flex justify-end">
              <Button onClick={() => setSession(next(session))} autoFocus>
                {view.index < session.questions.length - 1 ? t("recall.next") : t("recall.seeResult")}
              </Button>
            </div>
          )}
        </section>
      )}

      {busy && view.phase === "asking" && (
        <p role="status" className="mt-2 text-xs text-muted-foreground">{t("recall.answering")}</p>
      )}
      {actionError && (
        <p role="alert" className="mt-2 text-xs text-error-700 dark:text-error-400">{actionError}</p>
      )}
    </div>
  );
}

/** The language code choices are shown in; hidden when the Recall has no code choice. */
function LanguageSwitcher({
  languages,
  value,
  onChange,
}: {
  languages: string[];
  value: string;
  onChange: (language: string) => void;
}) {
  const { t } = useTranslation("problem");
  if (languages.length < 2) return null;
  return (
    <div role="radiogroup" aria-label={t("recall.language")} className="mt-3 flex flex-wrap items-center gap-1.5">
      <span aria-hidden className="mr-1 text-xs text-muted-foreground">{t("recall.language")}</span>
      {languages.map((language) => {
        const selected = language === value;
        return (
          <button
            key={language}
            type="button"
            role="radio"
            aria-checked={selected}
            onClick={() => onChange(language)}
            className={cn(
              "h-7 rounded-md border px-2.5 text-xs transition-colors",
              focusRing,
              selected
                ? "border-foreground bg-muted font-medium text-foreground"
                : "border-border text-muted-foreground hover:border-foreground/40 hover:text-foreground",
            )}
          >
            {languageLabel(language)}
          </button>
        );
      })}
    </div>
  );
}

function ProgressStrip({ marks }: { marks: ProgressMark[] }) {
  return (
    <ol aria-hidden className="mt-4 flex gap-1.5">
      {marks.map((mark, i) => (
        <li
          key={i}
          className={cn(
            "h-1.5 flex-1 rounded-full",
            mark === "right" && "bg-success-500",
            mark === "wrong" && "bg-error-500",
            mark === "current" && "bg-foreground/60",
            mark === "upcoming" && "bg-muted",
          )}
        />
      ))}
    </ol>
  );
}

function ChoiceButton({
  choice,
  language,
  text,
  disabled,
  mark,
  onPick,
}: {
  choice: RecallChoice;
  language: string;
  text: (t: Record<string, string>) => string;
  disabled: boolean;
  mark: "right" | "wrong" | null;
  onPick: () => void;
}) {
  const snippet = choice.code ? shownSnippet(choice.code, language) : null;
  return (
    <button
      type="button"
      onClick={onPick}
      disabled={disabled}
      className={cn(
        "relative w-full min-w-0 rounded-md border bg-background text-left text-sm text-foreground transition-colors",
        snippet ? "px-1.5 py-1.5" : "px-3 py-2",
        focusRing,
        !disabled && "hover:border-foreground/40 hover:bg-muted/60",
        mark === null && "border-border",
        mark === "right" && "border-success-600 bg-success-500/10",
        mark === "wrong" && "border-error-600 bg-error-500/10",
      )}
    >
      {mark && (
        <span className="absolute right-2 top-2">
          {mark === "right" ? (
            <Check aria-hidden className="h-4 w-4 text-success-700 dark:text-success-400" />
          ) : (
            <X aria-hidden className="h-4 w-4 text-error-700 dark:text-error-400" />
          )}
        </span>
      )}
      {snippet ? (
        <MarkdownRenderer source={"```" + snippet.language + "\n" + snippet.text + "\n```"} className="-my-2 pr-6 [&_pre]:text-xs" />
      ) : (
        <span className="block pr-5 break-keep">{choice.text ? text(choice.text) : choice.id}</span>
      )}
    </button>
  );
}

function EndCard({
  score,
  total,
  intervals,
  confidence,
  suggested,
  ownCode,
  preview,
  returnTo,
  backLabel,
  busy,
  onChoose,
  onConfirm,
}: {
  score: number;
  total: number;
  intervals: Record<string, number>;
  confidence: string;
  suggested: string;
  /** Where the learner's own Accepted code opens; null when there is none. */
  ownCode: { to: string; state: ProblemLocationState } | null;
  /** A preview makes no Review: no confirm, only the way back. */
  preview: boolean;
  returnTo: string;
  backLabel: string;
  busy: boolean;
  onChoose: (c: (typeof CONFIDENCE_ORDER)[number]) => void;
  onConfirm: () => void;
}) {
  const { t } = useTranslation("problem");
  const { t: tc } = useTranslation("common");
  const confidenceLabel = useConfidenceLabel();
  return (
    <section className="mt-4 rounded-lg border border-border bg-card p-4">
      <p className="text-2xl font-bold text-foreground tabular-nums">{t("recall.score", { score, total })}</p>
      <p className="mt-1 text-xs text-muted-foreground">{t("recall.suggestion")}</p>
      <div
        role="radiogroup"
        aria-label={t("recall.confidenceLabel")}
        className="mt-3 grid grid-cols-2 gap-2 sm:grid-cols-4"
      >
        {CONFIDENCE_ORDER.map((c) => {
          const selected = c === confidence;
          return (
            <button
              key={c}
              type="button"
              role="radio"
              aria-checked={selected}
              disabled={busy}
              onClick={() => onChoose(c)}
              className={cn(
                "relative flex min-w-0 flex-col items-center gap-0.5 rounded-md border bg-background px-2 pb-2 pt-2.5 text-center",
                focusRing,
                selected
                  ? "border-foreground bg-muted inset-ring inset-ring-foreground"
                  : "border-border hover:border-foreground/40 hover:bg-muted/60",
              )}
            >
              {selected && <Check aria-hidden className="absolute right-1.5 top-1.5 h-3.5 w-3.5" strokeWidth={2.5} />}
              <span className="text-sm font-semibold text-foreground">{confidenceLabel(c)}</span>
              <span className="font-mono text-xs tabular-nums text-muted-foreground">
                {tc("review.prompt.intervalShort", { count: intervals[c] })}
              </span>
              {c === suggested && (
                <span className="text-[0.6875rem] font-medium uppercase tracking-wide text-muted-foreground">
                  {t("recall.suggested")}
                </span>
              )}
            </button>
          );
        })}
      </div>
      <div className="mt-4 flex flex-wrap items-center justify-between gap-3">
        {ownCode ? (
          <Link
            to={ownCode.to}
            state={ownCode.state}
            className={cn("text-sm text-accent-700 underline-offset-2 hover:underline dark:text-accent-400", focusRing)}
          >
            {t("recall.ownCode")}
          </Link>
        ) : (
          <span />
        )}
        {preview ? (
          <Link
            to={returnTo}
            className={cn("inline-flex h-9 items-center rounded-md border border-border px-4 text-sm hover:bg-muted", focusRing)}
          >
            {backLabel}
          </Link>
        ) : (
          <Button variant="accent" onClick={onConfirm} disabled={busy}>
            {busy ? t("recall.confirming") : t("recall.confirm")}
          </Button>
        )}
      </div>
      {preview && <p className="mt-2 text-xs text-muted-foreground">{t("recall.previewEnd")}</p>}
    </section>
  );
}
