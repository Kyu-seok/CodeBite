#!/usr/bin/env python3
"""The Edit Request runner (GLOSSARY.md, docs/adr/0015): looks at the open Edit Requests, decides
the one thing to do next, and does it.

    scripts/edit-request-runner.py [--dry-run] [--repo OWNER/NAME]

Three parts, kept apart so later work extends one without reshaping the others:
- `decide` is pure: every rule (approval, one at a time, oldest first, stale lock, daily cap,
  exactly one kind label) lives there, reading the limits from `CONFIG`.
- `GitHub` is the thin `gh` adapter: it builds the `Snapshot` and makes label changes and comments.
- `apply` is the one place an action is carried out. Today only `reject_unapproved` acts; every
  other action is printed. `--dry-run` prints the action and changes nothing.

The snapshot covers open issues carrying `edit-request` or any kind label: a public Problem Report
becomes an Edit Request by an admin adding a kind label alone (docs/agents/triage-labels.md).
Days are UTC days, as everywhere in CodeBite (docs/adr/0001).
Runs on the local python3 (3.9). Exit 0 after acting or printing, 2 when `gh` fails.
"""
from __future__ import annotations

import argparse
import json
import subprocess
import sys
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from typing import Callable, Dict, FrozenSet, Optional, Sequence, Tuple, Union

REPO = "Kyu-seok/CodeBite"

EDIT_REQUEST = "edit-request"
KIND_LABELS = ("edit:restatement", "edit:test-case-correction", "edit:diagram", "edit:walkthrough")
LOCK = "agent-working"
READY = "edit-request:ready"
FOR_HUMAN = "ready-for-human"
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
        "edit:restatement": 150,
        "edit:test-case-correction": 150,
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


def decide(snapshot: Snapshot, now: datetime, config: Config = CONFIG) -> Action:
    """The one action to take next, in this order: a lock (stale fails it, live waits), an
    unapproved kind label, then the oldest approved request with exactly one kind label, unless
    the day's cap is reached."""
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
                 if len(i.kind_labels) == 1 and not (i.labels & NOT_CLAIMABLE)]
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

    def comment(self, number: int, body: str) -> None:
        self.gh(["issue", "comment", str(number), "--repo", self.repo, "--body", body])


# ---- Acting on a decision --------------------------------------------------------------------

def rejection_comment(labels: Sequence[str]) -> str:
    names = ", ".join(f"`{name}`" for name in labels)
    return (f"Removed {names}: an Edit Request starts only when its author, or whoever added its "
            "kind label, has write access to this repository, and neither does here "
            "(docs/adr/0015). An admin can add the kind label after reading the issue.")


def apply(action: Action, github: GitHub, dry_run: bool) -> None:
    """Carry out `action`. Only a rejection acts; the rest are printed until their tickets land."""
    print(("dry run: " if dry_run else "") + action.describe())
    if dry_run:
        return
    if isinstance(action, RejectUnapproved):
        for name in action.labels:
            github.remove_label(action.issue, name)
        github.comment(action.issue, rejection_comment(action.labels))


def main(argv: Sequence[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--dry-run", action="store_true", help="print the action, change nothing")
    parser.add_argument("--repo", default=REPO)
    args = parser.parse_args(argv)
    github = GitHub(run_gh, args.repo)
    now = datetime.now(timezone.utc)
    try:
        snapshot = github.snapshot(now)
        apply(decide(snapshot, now), github, args.dry_run)
    except GhError as error:
        print(f"edit-request-runner: {error}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
