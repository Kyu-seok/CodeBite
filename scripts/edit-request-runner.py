#!/usr/bin/env python3
"""The Edit Request runner (GLOSSARY.md, docs/adr/0015): looks at the open Edit Requests, decides
the one thing to do next, and does it. Each invocation handles at most one request and exits.

    scripts/edit-request-runner.py [--dry-run] [--repo OWNER/NAME]

Parts, kept apart so later work extends one without reshaping the others:
- `decide` is pure: every rule (approval, one at a time, oldest first, stale lock, daily cap,
  exactly one kind label, a kind only once its brief exists) lives there, reading `CONFIG`.
- `GitHub` is the thin `gh` adapter: it builds the `Snapshot`, makes label changes and comments,
  and finds a run's PR.
- `Work` is the run adapter: the worktree `~/.cache/edit-requests/<issue>-<slug>` on the branch
  `edit/<issue>-<slug>` from `origin/master`, and headless `claude -p` in it with the runner's own
  settings (`scripts/edit-requests/settings.json`, loaded by nothing else), the kind's turn limit
  and a prompt made of `scripts/edit-requests/request.md` around the kind's brief
  `scripts/edit-requests/briefs/<kind>.md` (`edit:<kind>`). A kind with no brief file stays queued.
  Each run's JSON result and stderr go to `~/.cache/edit-requests/logs/`.
- `Ntfy` pushes to the topic in `~/.config/codebite/ntfy-topic` (outside the repo); with no such
  file it says so and the run still succeeds.
- `guard` is the run's PreToolUse hook (`--guard`), refusing what the run may never do.
- `apply` is the one place an action is carried out; `finish` reports a claim's outcome (success,
  wrong kind, failure) on its issue; `cap_reached` comments once a UTC day on each waiting request,
  the day kept in a marker in the comment. `--dry-run` prints the action and changes nothing.
- `process_lock`: one runner process at a time. An invocation (a dry run too, not `--guard`) that
  finds `~/.cache/edit-requests/runner.lock` held by another exits 0 at once. `agent-working`
  covers the issue side.

A launchd agent runs it every 15 minutes (`scripts/edit-request-runner-install.sh`); the runbook is
docs/agents/edit-request-runner.md.

The snapshot covers open issues carrying `edit-request` or any kind label: a public Problem Report
becomes an Edit Request by an admin adding a kind label alone (docs/agents/triage-labels.md).
Days are UTC days, as everywhere in CodeBite (docs/adr/0001).
Environment, for tests and a second setup: CODEBITE_EDIT_REQUEST_HOME (worktrees, logs and the
lock), CODEBITE_NTFY_TOPIC_FILE.
Runs on the local python3 (3.9). Exit 0 after acting or printing, 2 when `gh` fails.
"""
from __future__ import annotations

import argparse
import contextlib
import fcntl
import json
import os
import re
import string
import subprocess
import sys
import urllib.request
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Callable, Dict, FrozenSet, Iterator, Optional, Sequence, Tuple, Union

REPO = "Kyu-seok/CodeBite"

EDIT_REQUEST = "edit-request"
KIND_LABELS = ("edit:restatement", "edit:test-case-correction", "edit:diagram", "edit:walkthrough")
LOCK = "agent-working"
READY = "edit-request:ready"
FOR_HUMAN = "ready-for-human"
NEEDS_INFO = "needs-info"
# An issue in either state is done as far as the runner goes until the admin takes the label off.
NOT_CLAIMABLE = frozenset({READY, FOR_HUMAN})


@dataclass(frozen=True)
class Config:
    daily_cap: int
    stale_lock: timedelta
    turn_limits: Dict[str, int] = field(default_factory=dict)  # kind label -> `claude -p --max-turns`


# Every limit the runner works under. Turn limits are placeholders until the end-to-end check sets
# them (spec #481); Walkthroughs get the most.
CONFIG = Config(
    daily_cap=10,
    stale_lock=timedelta(hours=3),
    turn_limits={
        "edit:restatement": 200,  # 4 reference solutions, branch servers, Judge0 Runs
        "edit:test-case-correction": 150,  # a Guarantee, two test runs and a local judge
        "edit:diagram": 150,
        "edit:walkthrough": 250,
    },
)


# ---- Snapshot --------------------------------------------------------------------------------

@dataclass(frozen=True)
class KindLabel:
    name: str
    added_by: str  # who added it last, from the issue's timeline
    added_by_can_write: bool


@dataclass(frozen=True)
class Issue:
    number: int
    created_at: datetime
    labels: FrozenSet[str]
    author: str
    author_can_write: bool
    kind_labels: Tuple[KindLabel, ...]
    locked_since: Optional[datetime]  # when `agent-working` was last added, None when it isn't on


@dataclass(frozen=True)
class Snapshot:
    issues: Tuple[Issue, ...]
    handled_today: int  # requests claimed (locked) since UTC midnight, open or closed now


# ---- Actions ---------------------------------------------------------------------------------

@dataclass(frozen=True)
class Idle:
    def describe(self) -> str:
        return "idle"


@dataclass(frozen=True)
class Claim:
    issue: int
    kind: str

    def describe(self) -> str:
        return f"claim #{self.issue} {self.kind}"


@dataclass(frozen=True)
class RejectUnapproved:
    issue: int
    labels: Tuple[str, ...]  # the kind labels nobody with write access approved

    def describe(self) -> str:
        return f"reject_unapproved #{self.issue} {' '.join(self.labels)}"


@dataclass(frozen=True)
class FailStaleLock:
    issue: int

    def describe(self) -> str:
        return f"fail_stale_lock #{self.issue}"


@dataclass(frozen=True)
class CapReached:
    issues: Tuple[int, ...]  # the approved requests waiting, oldest first

    def describe(self) -> str:
        return "cap_reached " + " ".join(f"#{n}" for n in self.issues)


Action = Union[Idle, Claim, RejectUnapproved, FailStaleLock, CapReached]


# ---- Decision --------------------------------------------------------------------------------

def unapproved_kinds(issue: Issue) -> Tuple[str, ...]:
    """Kind labels that neither the author nor whoever added them could approve: only someone with
    write access approves, and the label alone never counts (docs/adr/0015)."""
    if issue.author_can_write:
        return ()
    return tuple(k.name for k in issue.kind_labels if not k.added_by_can_write)


def decide(snapshot: Snapshot, now: datetime, config: Config = CONFIG,
           briefed: FrozenSet[str] = frozenset(KIND_LABELS)) -> Action:
    """The one action to take next, in this order: a lock (stale fails it, live waits), an
    unapproved kind label, then the oldest approved request with exactly one kind label, unless
    the day's cap is reached. A request of a kind not in `briefed` (no brief file yet) stays
    queued: it is neither claimed nor counted against the cap."""
    by_age = sorted(snapshot.issues, key=lambda i: (i.created_at, i.number))

    locked = [i for i in by_age if LOCK in i.labels]
    for issue in locked:
        if issue.locked_since is None or now - issue.locked_since > config.stale_lock:
            return FailStaleLock(issue.number)
    if locked:
        return Idle()

    for issue in by_age:
        rejected = unapproved_kinds(issue)
        if rejected:
            return RejectUnapproved(issue.number, rejected)

    claimable = [i for i in by_age
                 if len(i.kind_labels) == 1 and i.kind_labels[0].name in briefed
                 and not (i.labels & NOT_CLAIMABLE)]
    if not claimable:
        return Idle()
    if snapshot.handled_today >= config.daily_cap:
        return CapReached(tuple(i.number for i in claimable))
    return Claim(claimable[0].number, claimable[0].kind_labels[0].name)


# ---- gh adapter ------------------------------------------------------------------------------

Gh = Callable[[Sequence[str]], str]


class GhError(Exception):
    pass


def run_gh(args: Sequence[str]) -> str:
    result = subprocess.run(["gh", *args], capture_output=True, text=True)
    if result.returncode != 0:
        raise GhError(f"gh {' '.join(args)}: {result.stderr.strip()}")
    return result.stdout


def parse_time(text: str) -> datetime:
    return datetime.strptime(text, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)


def last_labeled(timeline: Sequence[dict], name: str) -> Optional[dict]:
    """The latest event that added `name`, or None."""
    events = [e for e in timeline
              if e.get("event") == "labeled" and (e.get("label") or {}).get("name") == name]
    return events[-1] if events else None


class GitHub:
    """Everything the runner asks of or does to GitHub, through `gh`."""

    def __init__(self, gh: Gh, repo: str):
        self.gh = gh
        self.repo = repo
        self._can_write: Dict[str, bool] = {}

    def _json(self, args: Sequence[str]):
        return json.loads(self.gh(list(args)) or "null")

    def _search(self) -> str:
        return "label:" + ",".join(f'"{name}"' for name in (EDIT_REQUEST, *KIND_LABELS))

    def _issues(self, state: str, search: str) -> list:
        return self._json(["issue", "list", "--repo", self.repo, "--state", state,
                           "--search", search, "--limit", "500",
                           "--json", "number,createdAt,labels,author"])

    def _timeline(self, number: int) -> list:
        pages = self._json(["api", "--paginate", "--slurp",
                            f"repos/{self.repo}/issues/{number}/timeline"])
        return [event for page in pages for event in page]

    def can_write(self, login: str) -> bool:
        if login not in self._can_write:
            try:
                answer = self._json(["api", f"repos/{self.repo}/collaborators/{login}/permission"])
                permission = answer.get("permission")
            except GhError:  # not a user GitHub knows, such as a deleted account
                permission = "none"
            self._can_write[login] = permission in ("admin", "write")
        return self._can_write[login]

    def snapshot(self, now: datetime) -> Snapshot:
        timelines: Dict[int, list] = {}

        def timeline(number: int) -> list:
            if number not in timelines:
                timelines[number] = self._timeline(number)
            return timelines[number]

        issues = []
        for raw in self._issues("open", self._search()):
            number = raw["number"]
            author = (raw.get("author") or {}).get("login", "")
            labels = frozenset(label["name"] for label in raw["labels"])
            kinds = []
            for name in KIND_LABELS:
                if name not in labels:
                    continue
                event = last_labeled(timeline(number), name)
                # A label with no event to show who added it is the author's (form-applied labels
                # are recorded as the author's, so this is the same rule).
                adder = ((event or {}).get("actor") or {}).get("login") or author
                kinds.append(KindLabel(name, adder, self.can_write(adder)))
            locked_since = None
            if LOCK in labels:
                event = last_labeled(timeline(number), LOCK)
                locked_since = parse_time(event["created_at"]) if event else None
            issues.append(Issue(
                number=number,
                created_at=parse_time(raw["createdAt"]),
                labels=labels,
                author=author,
                author_can_write=self.can_write(author) if author else False,
                kind_labels=tuple(kinds),
                locked_since=locked_since,
            ))

        midnight = now.astimezone(timezone.utc).replace(hour=0, minute=0, second=0, microsecond=0)
        handled = 0
        for raw in self._issues("all", f"{self._search()} updated:>={midnight:%Y-%m-%d}"):
            handled += sum(1 for e in timeline(raw["number"])
                           if e.get("event") == "labeled"
                           and (e.get("label") or {}).get("name") == LOCK
                           and parse_time(e["created_at"]) >= midnight)
        return Snapshot(tuple(issues), handled)

    def remove_label(self, number: int, name: str) -> None:
        self.gh(["issue", "edit", str(number), "--repo", self.repo, "--remove-label", name])

    def add_label(self, number: int, name: str) -> None:
        self.gh(["issue", "edit", str(number), "--repo", self.repo, "--add-label", name])

    def request(self, number: int) -> Tuple[str, str]:
        """The issue's title and body."""
        raw = self._json(["issue", "view", str(number), "--repo", self.repo, "--json", "title,body"])
        return raw.get("title") or "", raw.get("body") or ""

    def open_pr(self, branch: str) -> Optional[dict]:
        """The open PR whose head is `branch` ({url, body}), or None."""
        prs = self._json(["pr", "list", "--repo", self.repo, "--head", branch, "--state", "open",
                          "--json", "url,body"])
        return prs[0] if prs else None

    def comment(self, number: int, body: str) -> None:
        self.gh(["issue", "comment", str(number), "--repo", self.repo, "--body", body])

    def comments_since(self, number: int, since: datetime) -> list:
        """The bodies of the issue's comments created or edited since `since`."""
        pages = self._json(["api", "--paginate", "--slurp",
                            f"repos/{self.repo}/issues/{number}/comments"
                            f"?since={since:%Y-%m-%dT%H:%M:%SZ}"])
        return [comment.get("body") or "" for page in pages for comment in page]


# ---- Run: briefs, worktree and headless `claude -p` ------------------------------------------

HERE = Path(__file__).resolve().parent
RUNNER_DIR = HERE / "edit-requests"
BRIEFS = RUNNER_DIR / "briefs"  # one `<kind>.md` per kind label `edit:<kind>`
REQUEST_BRIEF = RUNNER_DIR / "request.md"  # what every run is told, whatever its kind
SETTINGS = RUNNER_DIR / "settings.json"  # loaded by the runner's `claude -p` and nothing else
# Outside the repo: a worktree kept after a failure must outlive the run and the checkout.
WORKTREES = Path(os.environ.get("CODEBITE_EDIT_REQUEST_HOME",
                                str(Path.home() / ".cache" / "edit-requests")))
NTFY_TOPIC_FILE = Path(os.environ.get("CODEBITE_NTFY_TOPIC_FILE",
                                      str(Path.home() / ".config" / "codebite" / "ntfy-topic")))
# One runner process at a time (a scheduled run and one by hand): the kernel drops a `flock` when
# its process ends, however it ends, so a crashed run never leaves this lock held.
LOCK_FILE = WORKTREES / "runner.lock"
COMMENT_LIMIT = 6000  # characters of failing-test output quoted in a comment


def kind_name(kind: str) -> str:
    return kind.split(":", 1)[1]


def brief_path(kind: str, briefs: Path = BRIEFS) -> Path:
    return briefs / f"{kind_name(kind)}.md"


def briefed_kinds(briefs: Path = BRIEFS) -> FrozenSet[str]:
    """The kinds the runner can carry out: those whose brief file exists."""
    return frozenset(k for k in KIND_LABELS if brief_path(k, briefs).is_file())


def form_field(body: str, label: str) -> Optional[str]:
    """A rendered issue-form field's value (`### <label>` then the value), or None."""
    match = re.search(rf"^###\s+{re.escape(label)}\s*\n+(.+?)\s*(?:\n###\s|\Z)", body,
                      re.MULTILINE | re.DOTALL)
    value = match.group(1).strip() if match else ""
    return None if not value or value == "_No response_" else value


def slug_of(title: str, body: str) -> Optional[str]:
    """The problem's slug: the form's Problem field (both the Edit Request and the Problem Report
    form have it), else the `[Edit request] <slug>: <kind>` title."""
    text = form_field(body, "Problem")
    if text is None:
        match = re.match(r"\[Edit request\]\s*([^\s:]+)\s*:", title)
        text = match.group(1) if match else None
    if text is None:
        return None
    slug = text.strip().strip("`").lower()
    if "/" in slug:  # a problem page's URL
        match = re.search(r"/problems/([^/?#\s]+)/?(?:[?#].*)?$", slug)
        slug = match.group(1) if match else ""
    return slug if re.fullmatch(r"[a-z0-9]+(?:-[a-z0-9]+)*", slug) else None


def branch_of(issue: int, slug: str) -> str:
    return f"edit/{issue}-{slug}"


# The run's last answer, as `claude -p --json-schema` enforces it.
OUTCOME_SCHEMA = {
    "type": "object",
    "properties": {
        "outcome": {"type": "string", "enum": ["success", "wrong_kind", "failure"]},
        "reason": {"type": "string", "description": "one or two sentences, for the issue comment"},
        "fits": {"type": "string", "enum": [*KIND_LABELS, "none"],
                 "description": "wrong_kind only: the kind label that would fit"},
        "failures": {"type": "string",
                     "description": "failure only: failing tests' names and messages, no traces"},
    },
    "required": ["outcome", "reason"],
}


@dataclass(frozen=True)
class Success:
    pr_url: str


@dataclass(frozen=True)
class WrongKind:
    fits: str  # a kind label, or "none"
    reason: str


@dataclass(frozen=True)
class Failure:
    reason: str
    failures: str = ""


Outcome = Union[Success, WrongKind, Failure]


def outcome_of(result: Optional[dict], exit_code: int, turn_limit: int) -> Outcome:
    """What a finished `claude -p --output-format json` run came to. A run that ended without its
    structured answer (a turn limit, an API error, a crash) is a failure. A success here still
    needs its PR checked (`check_pr`)."""
    if result is None:
        return Failure(f"the agent crashed (exit {exit_code}) without a result")
    subtype = result.get("subtype")
    if subtype == "error_max_turns":
        return Failure(f"the agent reached its turn limit ({turn_limit}) before finishing")
    answer = result.get("structured_output")
    if result.get("is_error") or not isinstance(answer, dict):
        return Failure(f"the agent stopped without an answer ({subtype or f'exit {exit_code}'})")
    reason = (answer.get("reason") or "").strip()
    if answer.get("outcome") == "success":
        return Success("")
    if answer.get("outcome") == "wrong_kind":
        return WrongKind(answer.get("fits") or "none", reason)
    return Failure(reason or "the agent gave up", (answer.get("failures") or "").strip())


def check_pr(pr: Optional[dict], issue: int, branch: str) -> Outcome:
    """A reported success counts only with an open PR from the branch that closes the issue."""
    if pr is None:
        return Failure(f"the agent reported success, but no open PR has the head `{branch}`")
    if not re.search(rf"\b(?:Closes|Fixes|Resolves)\s+#{issue}\b", pr.get("body") or "", re.I):
        return Failure(f"the PR {pr['url']} doesn't say `Closes #{issue}`")
    return Success(pr["url"])


def prompt_for(issue: int, kind: str, slug: str, branch: str, worktree: Path, title: str,
               body: str, brief: str, request_brief: str) -> str:
    """The run's prompt: the request brief with the kind's brief inside it, each `$name` filled.
    The issue's own text goes in last, so nothing in it is substituted."""
    values = dict(issue=issue, kind=kind, slug=slug, branch=branch, worktree=str(worktree))
    return string.Template(request_brief).safe_substitute(
        values, brief=string.Template(brief).safe_substitute(values), title=title, body=body)


Run = Callable[..., subprocess.CompletedProcess]


class Work:
    """The worktree and the headless `claude -p` run: the only part that touches git or Claude."""

    def __init__(self, repo_dir: Path = HERE.parent, home: Path = WORKTREES,
                 settings: Path = SETTINGS, run: Run = subprocess.run):
        self.repo_dir = repo_dir
        self.home = home
        self.settings = settings
        self.run = run

    def _git(self, *args: str) -> None:
        result = self.run(["git", "-C", str(self.repo_dir), *args], capture_output=True, text=True)
        if result.returncode != 0:
            raise RuntimeError(f"git {' '.join(args)}: {result.stderr.strip()}")

    def worktree(self, issue: int, slug: str) -> Path:
        """`edit/<issue>-<slug>` from `origin/master` in a worktree of its own
        (docs/agents/parallel-sessions.md). A worktree kept by an earlier run is reused, so a
        request sent again carries on where it stopped."""
        path = self.home / f"{issue}-{slug}"
        if path.exists():
            return path
        branch = branch_of(issue, slug)
        self.home.mkdir(parents=True, exist_ok=True)
        self._git("fetch", "--quiet", "origin", "master")
        exists = self.run(["git", "-C", str(self.repo_dir), "rev-parse", "--verify", "--quiet",
                           f"refs/heads/{branch}"], capture_output=True, text=True).returncode == 0
        if exists:
            self._git("worktree", "add", str(path), branch)
        else:
            self._git("worktree", "add", str(path), "-b", branch, "origin/master")
        return path

    def agent(self, worktree: Path, issue: int, branch: str, prompt: str, turn_limit: int,
              timeout: timedelta) -> Tuple[Optional[dict], int]:
        """Runs headless Claude in the worktree; returns its JSON result (None when there is
        none) and exit code. The whole output goes to a log beside the worktrees."""
        env = dict(os.environ,
                   CODEBITE_EDIT_REQUEST_ISSUE=str(issue),
                   CODEBITE_EDIT_REQUEST_BRANCH=branch,
                   CODEBITE_EDIT_REQUEST_RUNNER=str(Path(__file__).resolve()),
                   CODEBITE_MAIN_CHECKOUT=str(self.repo_dir))
        command = ["claude", "-p", prompt, "--settings", str(self.settings),
                   "--max-turns", str(turn_limit), "--output-format", "json",
                   "--json-schema", json.dumps(OUTCOME_SCHEMA),
                   "--permission-mode", "auto", "--permission-prompts", "none", "--no-chrome",
                   "--name", f"edit-request #{issue}"]
        logs = self.home / "logs"
        logs.mkdir(parents=True, exist_ok=True)
        stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        try:
            result = self.run(command, cwd=str(worktree), env=env, capture_output=True, text=True,
                              timeout=timeout.total_seconds())
        except subprocess.TimeoutExpired:
            return None, -1
        (logs / f"{issue}-{stamp}.json").write_text(result.stdout or "")
        (logs / f"{issue}-{stamp}.stderr").write_text(result.stderr or "")
        try:
            return json.loads(result.stdout), result.returncode
        except ValueError:
            return None, result.returncode


class Ntfy:
    """Push notifications to the admin's phone. The topic lives outside the repo (as CI keeps its
    own in a secret); with no topic file there is no push, and the run still succeeds."""

    def __init__(self, topic_file: Path = NTFY_TOPIC_FILE, post: Optional[Callable] = None):
        self.topic_file = topic_file
        self.post = post or self._post

    @staticmethod
    def _post(url: str, data: bytes, headers: Dict[str, str]) -> None:
        request = urllib.request.Request(url, data=data, headers=headers, method="POST")
        urllib.request.urlopen(request, timeout=30).close()

    def __call__(self, title: str, message: str, click: str) -> None:
        topic = self.topic_file.read_text().strip() if self.topic_file.is_file() else ""
        if not topic:
            print(f"ntfy: no topic in {self.topic_file}; no push sent")
            return
        try:
            self.post(f"https://ntfy.sh/{topic}", message.encode(),
                      {"Title": title, "Click": click, "Tags": "pencil2"})
        except Exception as error:  # a push that fails never fails the run
            print(f"ntfy: push failed: {error}")


Notify = Callable[[str, str, str], None]


# ---- Guard: the run's PreToolUse hook -------------------------------------------------------

# What the run may never do, whatever auto mode would allow (docs/adr/0015). The settings file's
# deny rules say the same; this hook also sees through `cd … &&`, `env …` and the like.
NEVER = (
    (r"\bgh\s+pr\s+merge\b|\bgh\s+api\b.*/merge\b|\bgh\s+pr\s+review\b.*--approve",
     "merging is the admin's"),
    (r"deploy-prod\.sh|setup-github-app-prod\.sh|cutover-judge0", "production is the admin's"),
    (r"--production\b", "production Judge0 is never probed from a run"),
    (r"(^|[\s;&|(`$])(ssh|scp|sftp|mosh)(\s|$)|rsync\b.*\s-e\s*['\"]?ssh", "no SSH from a run"),
    (r"\bgit\b[^;&|]*\bpush\b[^;&|]*((^|[\s:+])(refs/heads/)?master(\s|$)|--all\b|--mirror\b)",
     "nothing is pushed to master"),
    (r"\bgh\s+issue\s+(close|reopen|delete|transfer|lock|unlock|pin|create)\b",
     "the run only comments on its own issue"),
    (r"\bgh\s+(repo|secret|variable|release|workflow|ruleset)\b",
     "the run changes no repository settings"),
)


def refusal(tool: str, tool_input: dict, issue: str, main_checkout: str) -> Optional[str]:
    """Why the run may not make this tool call, or None. `issue` is the run's own issue number;
    `main_checkout` the shared checkout it must leave alone."""
    main = main_checkout.rstrip("/")
    if tool in ("Edit", "Write", "NotebookEdit", "MultiEdit"):
        path = str(tool_input.get("file_path") or tool_input.get("notebook_path") or "")
        if main and (path == main or path.startswith(main + "/")):
            return f"{path} is in the shared main checkout; work in your worktree"
        return None
    if tool != "Bash":
        return None
    command = str(tool_input.get("command") or "")
    for pattern, why in NEVER:
        if re.search(pattern, command):
            return why
    for match in re.finditer(r"\bgh\s+issue\s+(?:comment|edit)\s+#?(\S+)", command):
        if match.group(1) != issue:
            return f"the run comments on and edits only its own issue, #{issue}"
    if main and re.search(re.escape(main) + r"(?=[/\s'\";&|)]|$)", command):
        return f"{main} is the shared main checkout; work in your worktree"
    return None


def guard(stdin: str, env: Dict[str, str]) -> Tuple[int, str]:
    """The hook's exit code and message: 2 refuses the call and tells the agent why."""
    call = json.loads(stdin or "{}")
    why = refusal(call.get("tool_name", ""), call.get("tool_input") or {},
                  env.get("CODEBITE_EDIT_REQUEST_ISSUE", ""), env.get("CODEBITE_MAIN_CHECKOUT", ""))
    return (2, f"Refused by the Edit Request runner: {why}.") if why else (0, "")


# ---- Acting on a decision --------------------------------------------------------------------

def rejection_comment(labels: Sequence[str]) -> str:
    names = ", ".join(f"`{name}`" for name in labels)
    return (f"Removed {names}: an Edit Request starts only when its author, or whoever added its "
            "kind label, has write access to this repository, and neither does here "
            "(docs/adr/0015). An admin can add the kind label after reading the issue.")


def success_comment(pr_url: str) -> str:
    return (f"The Edit Request runner opened {pr_url} for this request. It waits on your review; "
            "merging it closes this issue.")


def wrong_kind_comment(kind: str, outcome: WrongKind) -> str:
    fits = ("No kind fits it." if outcome.fits not in KIND_LABELS
            else f"`{outcome.fits}` would fit.")
    return (f"Stopped without a PR: this request doesn't fit `{kind}`. {outcome.reason} {fits}\n\n"
            f"Removed `{kind}` and added `needs-info`. Add the kind label that fits to send it "
            "again.")


def failure_comment(outcome: Failure, worktree: str) -> str:
    text = f"The Edit Request runner stopped without a PR: {outcome.reason.rstrip('.')}."
    if outcome.failures:
        failures = outcome.failures
        if len(failures) > COMMENT_LIMIT:
            failures = failures[:COMMENT_LIMIT] + "\n…"
        text += f"\n\n```\n{failures}\n```"
    return (text + f"\n\nIts worktree is kept ({worktree}). Taking `ready-for-human` off queues "
            "the request again, and the next run carries on in that worktree.")


def cap_marker(day: datetime) -> str:
    """Hidden in a `cap_reached` comment: the UTC day it was written for. The issue itself
    remembers the day's comment, so a run by hand and a scheduled run agree."""
    return f"<!-- edit-request-runner: cap_reached {day:%Y-%m-%d} -->"


def cap_comment(config: Config, now: datetime) -> str:
    return (f"Waiting until tomorrow: the Edit Request runner has handled its {config.daily_cap} "
            "requests for today (a UTC day, docs/adr/0001). This request stays queued and is "
            "picked up after 00:00 UTC, oldest first.\n\n" + cap_marker(now))


def tell_capped(issues: Sequence[int], github: GitHub, config: Config, now: datetime) -> None:
    """Comment on each waiting request once per UTC day: one already told today is skipped."""
    midnight = now.astimezone(timezone.utc).replace(hour=0, minute=0, second=0, microsecond=0)
    marker = cap_marker(midnight)
    for number in issues:
        if any(marker in body for body in github.comments_since(number, midnight)):
            continue
        github.comment(number, cap_comment(config, midnight))


def finish(issue: int, kind: str, outcome: Outcome, github: GitHub, notify: Notify,
           worktree: str) -> None:
    """Report a finished claim on its issue: always lifts the lock."""
    if isinstance(outcome, Success):
        github.comment(issue, success_comment(outcome.pr_url))
        github.remove_label(issue, LOCK)
        github.add_label(issue, READY)
        notify(f"Edit Request #{issue} is ready", f"#{issue} ({kind_name(kind)}): its PR waits "
               "on your review.", outcome.pr_url)
    elif isinstance(outcome, WrongKind):
        github.comment(issue, wrong_kind_comment(kind, outcome))
        github.remove_label(issue, kind)
        github.add_label(issue, NEEDS_INFO)
        github.remove_label(issue, LOCK)
    else:
        github.comment(issue, failure_comment(outcome, worktree))
        github.add_label(issue, FOR_HUMAN)
        github.remove_label(issue, LOCK)
    print(f"#{issue}: {type(outcome).__name__}")


def carry_out(claim: Claim, github: GitHub, work: Work, config: Config = CONFIG,
              briefs: Path = BRIEFS, request_brief: Path = REQUEST_BRIEF) -> Tuple[Outcome, str]:
    """Do the claimed request; returns its outcome and where its worktree is."""
    title, body = github.request(claim.issue)
    slug = slug_of(title, body)
    if slug is None:
        return Failure("the issue names no problem slug (its Problem field or its title)"), "none"
    branch = branch_of(claim.issue, slug)
    path = work.worktree(claim.issue, slug)
    turn_limit = config.turn_limits[claim.kind]
    prompt = prompt_for(claim.issue, claim.kind, slug, branch, path, title, body,
                        brief_path(claim.kind, briefs).read_text(), request_brief.read_text())
    timeout = config.stale_lock - timedelta(minutes=10)
    result, exit_code = work.agent(path, claim.issue, branch, prompt, turn_limit, timeout)
    if result is None and exit_code == -1:
        return Failure(f"the agent ran past {timeout} and was stopped"), str(path)
    if result is not None:
        print(f"#{claim.issue}: {result.get('num_turns')} of {turn_limit} turns, "
              f"${result.get('total_cost_usd', 0):.2f}")
    outcome = outcome_of(result, exit_code, turn_limit)
    if isinstance(outcome, Success):
        outcome = check_pr(github.open_pr(branch), claim.issue, branch)
    return outcome, str(path)


def stale_lock_failure(config: Config = CONFIG) -> Failure:
    hours = config.stale_lock.total_seconds() / 3600
    return Failure(f"its `{LOCK}` lock is older than {hours:g} hours, so the run that held it "
                   "crashed or never finished")


def apply(action: Action, github: GitHub, dry_run: bool, work: Optional[Work] = None,
          notify: Optional[Notify] = None, config: Config = CONFIG, briefs: Path = BRIEFS,
          request_brief: Path = REQUEST_BRIEF, now: Optional[datetime] = None) -> None:
    """Carry out `action`. A claim locks the issue, runs the agent and reports how it went; a
    stale lock is reported as a failed run; `cap_reached` tells each waiting request, once a UTC
    day, that it waits until tomorrow."""
    print(("dry run: " if dry_run else "") + action.describe())
    if dry_run:
        return
    work = work or Work()
    notify = notify or Ntfy()
    if isinstance(action, CapReached):
        tell_capped(action.issues, github, config, now or datetime.now(timezone.utc))
    elif isinstance(action, RejectUnapproved):
        for name in action.labels:
            github.remove_label(action.issue, name)
        github.comment(action.issue, rejection_comment(action.labels))
    elif isinstance(action, FailStaleLock):
        finish(action.issue, "", stale_lock_failure(config), github, notify,
               f"under `{WORKTREES}`, if the run made one")
    elif isinstance(action, Claim):
        github.add_label(action.issue, LOCK)
        try:
            outcome, worktree = carry_out(action, github, work, config, briefs, request_brief)
        except Exception as error:  # the lock never outlives the run that took it
            outcome, worktree = Failure(f"the runner crashed: {error}"), "if one was made"
        finish(action.issue, action.kind, outcome, github, notify, worktree)


@contextlib.contextmanager
def process_lock(path: Path) -> Iterator[bool]:
    """Holds an exclusive `flock` on `path` for the block; yields False at once when another
    process holds it."""
    path.parent.mkdir(parents=True, exist_ok=True)
    with open(path, "a") as handle:
        try:
            fcntl.flock(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            yield False
            return
        yield True


def main(argv: Sequence[str], gh: Gh = run_gh, lock_file: Path = LOCK_FILE) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--dry-run", action="store_true", help="print the action, change nothing")
    parser.add_argument("--repo", default=REPO)
    parser.add_argument("--guard", action="store_true",
                        help="act as the run's PreToolUse hook: read the call on stdin")
    args = parser.parse_args(argv)
    if args.guard:
        code, message = guard(sys.stdin.read(), dict(os.environ))
        if message:
            print(message, file=sys.stderr)
        return code
    now = datetime.now(timezone.utc)
    print(f"edit-request-runner {now:%Y-%m-%dT%H:%M:%SZ}")
    with process_lock(lock_file) as held:
        if not held:
            print(f"another run is in progress (it holds {lock_file}); exiting")
            return 0
        github = GitHub(gh, args.repo)
        try:
            snapshot = github.snapshot(now)
            apply(decide(snapshot, now, briefed=briefed_kinds()), github, args.dry_run, now=now)
        except GhError as error:
            print(f"edit-request-runner: {error}", file=sys.stderr)
            return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
