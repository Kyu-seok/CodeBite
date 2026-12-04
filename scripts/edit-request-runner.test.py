"""Tests for scripts/edit-request-runner.py: the decision function's rules as a table, the `gh`
adapter's snapshot from recorded API JSON, and what a run does with each action (only a rejection
acts, and never under --dry-run).

Run: python3 -I scripts/edit-request-runner.test.py
"""
import importlib.util
import io
import json
import re
import signal
import subprocess
import sys
import tempfile
import unittest
import unittest.mock
from contextlib import redirect_stdout
from datetime import datetime, timedelta, timezone
from pathlib import Path

SCRIPT = Path(__file__).with_name("edit-request-runner.py")
spec = importlib.util.spec_from_file_location("edit_request_runner", SCRIPT)
runner = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = runner  # dataclasses look their module up there
spec.loader.exec_module(runner)

NOW = datetime(2026, 12, 4, 12, 0, tzinfo=timezone.utc)
ADMIN, STRANGER = "Kyu-seok", "stranger"


def issue(number, *labels, hours_old=24, author=ADMIN, author_can_write=None, kinds=None,
          locked_hours_ago=None):
    """An open issue as the snapshot holds it. Each kind label among `labels` was added by
    `kinds[label]` (login, can_write), by default the author."""
    if author_can_write is None:
        author_can_write = author == ADMIN
    kinds = kinds or {}
    kind_labels = tuple(
        runner.KindLabel(name, *kinds.get(name, (author, author_can_write)))
        for name in labels if name in runner.KIND_LABELS)
    return runner.Issue(
        number=number,
        created_at=NOW - timedelta(hours=hours_old),
        labels=frozenset(labels),
        author=author,
        author_can_write=author_can_write,
        kind_labels=kind_labels,
        locked_since=None if locked_hours_ago is None else NOW - timedelta(hours=locked_hours_ago),
    )


def decide(*issues, handled_today=0):
    return runner.decide(runner.Snapshot(tuple(issues), handled_today), NOW)


class Decide(unittest.TestCase):
    def test_no_issues_is_idle(self):
        self.assertEqual(decide(), runner.Idle())

    def test_an_admins_request_is_claimed_with_its_kind(self):
        self.assertEqual(decide(issue(7, "edit-request", "edit:diagram")),
                         runner.Claim(7, "edit:diagram"))

    def test_a_strangers_form_filled_kind_label_is_rejected(self):
        # The form's URL can carry a kind label; GitHub records the author as having added it.
        self.assertEqual(decide(issue(8, "edit-request", "edit:diagram", author=STRANGER)),
                         runner.RejectUnapproved(8, ("edit:diagram",)))

    def test_a_public_report_labelled_by_an_admin_is_claimed(self):
        report = issue(9, "problem-bug", "edit:restatement", author=STRANGER,
                       kinds={"edit:restatement": (ADMIN, True)})
        self.assertEqual(decide(report), runner.Claim(9, "edit:restatement"))

    def test_a_public_report_labelled_by_a_non_collaborator_is_rejected(self):
        report = issue(10, "problem-bug", "edit:walkthrough", author=STRANGER,
                       kinds={"edit:walkthrough": ("other", False)})
        self.assertEqual(decide(report), runner.RejectUnapproved(10, ("edit:walkthrough",)))

    def test_an_issue_by_a_writer_is_approved_whoever_added_the_label(self):
        own = issue(11, "edit-request", "edit:diagram", kinds={"edit:diagram": (STRANGER, False)})
        self.assertEqual(decide(own), runner.Claim(11, "edit:diagram"))

    def test_a_rejection_comes_before_a_claim(self):
        self.assertEqual(
            decide(issue(1, "edit-request", "edit:diagram", hours_old=50),
                   issue(2, "edit-request", "edit:diagram", author=STRANGER)),
            runner.RejectUnapproved(2, ("edit:diagram",)))

    def test_a_live_lock_is_idle(self):
        self.assertEqual(
            decide(issue(3, "edit-request", "edit:diagram", "agent-working", locked_hours_ago=2.9),
                   issue(4, "edit-request", "edit:restatement"),
                   issue(5, "edit-request", "edit:diagram", author=STRANGER)),
            runner.Idle())

    def test_a_lock_older_than_three_hours_fails(self):
        self.assertEqual(
            decide(issue(3, "edit-request", "edit:diagram", "agent-working", locked_hours_ago=3.1),
                   issue(4, "edit-request", "edit:restatement")),
            runner.FailStaleLock(3))

    def test_the_oldest_approved_request_is_claimed_first(self):
        self.assertEqual(
            decide(issue(20, "edit-request", "edit:diagram", hours_old=1),
                   issue(21, "edit-request", "edit:walkthrough", hours_old=5),
                   issue(22, "edit-request", "edit:restatement", hours_old=3)),
            runner.Claim(21, "edit:walkthrough"))

    def test_an_issue_without_a_kind_label_is_never_claimed(self):
        self.assertEqual(decide(issue(30, "edit-request", "needs-triage")), runner.Idle())

    def test_an_issue_with_two_kind_labels_is_never_claimed(self):
        self.assertEqual(
            decide(issue(31, "edit-request", "edit:diagram", "edit:walkthrough", hours_old=9),
                   issue(32, "edit-request", "edit:restatement", hours_old=1)),
            runner.Claim(32, "edit:restatement"))

    def test_a_request_already_ready_or_handed_to_a_human_is_not_claimed_again(self):
        self.assertEqual(
            decide(issue(40, "edit-request", "edit:diagram", "edit-request:ready"),
                   issue(41, "edit-request", "edit:diagram", "ready-for-human")),
            runner.Idle())

    def test_the_eleventh_request_of_the_day_is_capped(self):
        self.assertEqual(
            decide(issue(50, "edit-request", "edit:diagram", hours_old=2),
                   issue(51, "edit-request", "edit:restatement", hours_old=4),
                   issue(52, "edit-request", "edit:restatement", author=STRANGER,
                         kinds={"edit:restatement": (ADMIN, True)}, hours_old=3),
                   handled_today=10),
            runner.CapReached((51, 52, 50)))

    def test_the_tenth_request_of_the_day_is_still_claimed(self):
        self.assertEqual(decide(issue(50, "edit-request", "edit:diagram"), handled_today=9),
                         runner.Claim(50, "edit:diagram"))

    def test_the_cap_with_nothing_to_claim_is_idle(self):
        self.assertEqual(decide(issue(30, "edit-request"), handled_today=10), runner.Idle())

    def test_the_limits_are_config_values(self):
        config = runner.Config(daily_cap=1, stale_lock=timedelta(minutes=30), turn_limits={})
        snapshot = runner.Snapshot((issue(1, "edit-request", "edit:diagram"),), 1)
        self.assertEqual(runner.decide(snapshot, NOW, config), runner.CapReached((1,)))
        locked = runner.Snapshot(
            (issue(2, "edit-request", "edit:diagram", "agent-working", locked_hours_ago=1),), 0)
        self.assertEqual(runner.decide(locked, NOW, config), runner.FailStaleLock(2))

    def test_a_kind_without_a_brief_is_not_claimed_and_stays_queued(self):
        snapshot = runner.Snapshot((issue(1, "edit-request", "edit:walkthrough", hours_old=9),
                                    issue(2, "edit-request", "edit:diagram", hours_old=1)), 0)
        briefed = frozenset({"edit:diagram"})
        self.assertEqual(runner.decide(snapshot, NOW, briefed=briefed), runner.Claim(2, "edit:diagram"))
        only_unbriefed = runner.Snapshot(snapshot.issues[:1], 0)
        self.assertEqual(runner.decide(only_unbriefed, NOW, briefed=briefed), runner.Idle())
        capped = runner.Snapshot(snapshot.issues, 10)
        self.assertEqual(runner.decide(capped, NOW, briefed=briefed), runner.CapReached((2,)))

    def test_a_kind_is_briefed_when_its_brief_file_exists(self):
        with tempfile.TemporaryDirectory() as d:
            Path(d, "diagram.md").write_text("brief")
            self.assertEqual(runner.briefed_kinds(Path(d)), frozenset({"edit:diagram"}))

    def test_the_diagram_kind_has_a_brief_in_the_repo(self):
        self.assertIn("edit:diagram", runner.briefed_kinds())

    def test_every_kind_has_a_turn_limit(self):
        self.assertEqual(set(runner.CONFIG.turn_limits), set(runner.KIND_LABELS))

    def test_the_walkthrough_kind_has_a_brief_in_the_repo(self):
        self.assertIn("edit:walkthrough", runner.briefed_kinds())

    def test_each_brief_points_at_its_kinds_skill_which_exists(self):
        # One skill per kind (spec #481), followed exactly; a brief naming another, or a skill
        # that was moved, would send the run nowhere.
        skills = {"edit:restatement": "restate-problem", "edit:test-case-correction": "correct-test-cases",
                  "edit:diagram": "add-diagram", "edit:walkthrough": "add-walkthrough"}
        repo = SCRIPT.parent.parent
        for kind in runner.briefed_kinds():
            with self.subTest(kind=kind):
                skill = f".claude/skills/{skills[kind]}/SKILL.md"
                self.assertIn(skill, runner.brief_path(kind).read_text())
                self.assertTrue((repo / skill).is_file(), skill)

    def test_walkthroughs_have_the_largest_turn_limit(self):
        limits = dict(runner.CONFIG.turn_limits)
        walkthrough = limits.pop("edit:walkthrough")
        self.assertGreater(walkthrough, max(limits.values()))


# The repo skill each kind follows (spec #481): a brief that names another, or a skill that moved,
# would send the agent off with nothing to follow.
KIND_SKILLS = {
    "edit:restatement": ".claude/skills/restate-problem/SKILL.md",
    "edit:test-case-correction": ".claude/skills/correct-test-cases/SKILL.md",
    "edit:diagram": ".claude/skills/add-diagram/SKILL.md",
    "edit:walkthrough": ".claude/skills/add-walkthrough/SKILL.md",
}
REPO_ROOT = SCRIPT.parent.parent


class BriefsTest(unittest.TestCase):

    def test_restatement_and_test_case_correction_are_briefed(self):
        self.assertLessEqual({"edit:restatement", "edit:test-case-correction"}, runner.briefed_kinds())

    def test_each_brief_names_its_kinds_skill_and_the_skill_exists(self):
        for kind in sorted(runner.briefed_kinds()):
            with self.subTest(kind=kind):
                skill = KIND_SKILLS[kind]
                self.assertIn(skill, runner.brief_path(kind).read_text())
                self.assertTrue((REPO_ROOT / skill).is_file(), skill)

    def test_each_brief_names_only_values_the_runner_fills(self):
        filled = {"issue", "kind", "slug", "branch", "worktree"}
        for kind in sorted(runner.briefed_kinds()):
            with self.subTest(kind=kind):
                names = {m.group(1) or m.group(2) for m in
                         re.finditer(r"\$(?:\$|(\w+)|\{(\w+)\})", runner.brief_path(kind).read_text())}
                self.assertLessEqual(names - {None}, filled)


# Recorded shapes of the `gh` answers the adapter reads (trimmed to the fields it uses).
LISTED_OPEN = [
    {"number": 60, "createdAt": "2026-12-03T09:00:00Z", "author": {"login": STRANGER},
     "labels": [{"name": "problem-bug"}, {"name": "needs-triage"}, {"name": "edit:restatement"}]},
    {"number": 61, "createdAt": "2026-12-04T08:00:00Z", "author": {"login": STRANGER},
     "labels": [{"name": "edit-request"}, {"name": "needs-triage"}, {"name": "edit:diagram"}]},
    {"number": 62, "createdAt": "2026-12-04T07:00:00Z", "author": {"login": ADMIN},
     "labels": [{"name": "edit-request"}, {"name": "edit:walkthrough"}, {"name": "agent-working"}]},
]
LISTED_TODAY = LISTED_OPEN + [
    {"number": 59, "createdAt": "2026-12-01T00:00:00Z", "author": {"login": ADMIN},
     "labels": [{"name": "edit-request"}, {"name": "edit:diagram"}, {"name": "edit-request:ready"}]},
]


def labeled(name, login, at, event="labeled"):
    return {"event": event, "created_at": at, "actor": {"login": login},
            "label": {"name": name, "color": "ededed"}}


TIMELINES = {
    60: [labeled("problem-bug", STRANGER, "2026-12-03T09:00:00Z"),
         labeled("needs-triage", STRANGER, "2026-12-03T09:00:00Z"),
         {"event": "commented", "created_at": "2026-12-03T10:00:00Z", "actor": {"login": ADMIN}},
         # The stranger added it, it was removed, and the admin added it again: the admin's counts.
         labeled("edit:restatement", STRANGER, "2026-12-03T11:00:00Z"),
         labeled("edit:restatement", ADMIN, "2026-12-03T11:05:00Z", event="unlabeled"),
         labeled("edit:restatement", ADMIN, "2026-12-03T12:00:00Z")],
    61: [labeled("edit-request", STRANGER, "2026-12-04T08:00:00Z"),
         labeled("needs-triage", STRANGER, "2026-12-04T08:00:00Z"),
         labeled("edit:diagram", STRANGER, "2026-12-04T08:00:00Z")],
    62: [labeled("edit-request", ADMIN, "2026-12-04T07:00:00Z"),
         labeled("edit:walkthrough", ADMIN, "2026-12-04T07:00:00Z"),
         labeled("agent-working", ADMIN, "2026-12-04T10:30:00Z")],
    59: [labeled("agent-working", ADMIN, "2026-12-03T23:00:00Z"),
         labeled("agent-working", ADMIN, "2026-12-03T23:50:00Z", event="unlabeled"),
         labeled("agent-working", ADMIN, "2026-12-04T00:10:00Z"),
         labeled("edit-request:ready", ADMIN, "2026-12-04T01:00:00Z")],
}
PERMISSIONS = {ADMIN: "admin", STRANGER: "read"}


FORM_BODY = """### Kind

Diagram

### Description

Draw example 1's grid.

### Example

1

### Problem

island-count

### Title

Island Count
"""


class FakeGh:
    """Answers `gh` calls from the recorded JSON above and logs every call."""

    def __init__(self, request=None, prs=(), comments=None):
        self.calls = []
        self.request = request or {"title": "[Edit request] two-sum: Diagram", "body": FORM_BODY}
        self.prs = list(prs)
        self.comments = comments or {}  # issue -> [(created_at, body)]

    def __call__(self, args):
        self.calls.append(list(args))
        if args[:2] == ["issue", "list"]:
            listed = LISTED_TODAY if "all" in args else LISTED_OPEN
            return json.dumps(listed)
        if args[0] == "api" and "/timeline" in args[-1]:
            number = int(args[-1].split("/issues/")[1].split("/")[0])
            return json.dumps([TIMELINES[number]])  # --paginate --slurp: a list of pages
        if args[0] == "api" and "/comments" in args[-1]:
            path, _, query = args[-1].partition("?since=")
            number = int(path.split("/issues/")[1].split("/")[0])
            since = runner.parse_time(query) if query else None
            page = [{"created_at": at, "updated_at": at, "body": body}
                    for at, body in self.comments.get(number, [])
                    if since is None or runner.parse_time(at) >= since]
            return json.dumps([page])  # --paginate --slurp
        if args[0] == "api" and "/permission" in args[-1]:
            login = args[-1].split("/collaborators/")[1].split("/")[0]
            return json.dumps({"permission": PERMISSIONS[login]})
        if args[:2] in (["issue", "edit"], ["issue", "comment"]):
            return ""
        if args[:2] == ["issue", "view"]:
            return json.dumps(self.request)
        if args[:2] == ["pr", "list"]:
            return json.dumps(self.prs)
        raise AssertionError(f"unexpected gh call: {args}")


class Adapter(unittest.TestCase):
    def setUp(self):
        self.gh = FakeGh()
        self.snapshot = runner.GitHub(self.gh, "Kyu-seok/CodeBite").snapshot(NOW)
        self.by_number = {i.number: i for i in self.snapshot.issues}

    def test_it_holds_the_open_issues(self):
        self.assertEqual(sorted(self.by_number), [60, 61, 62])

    def test_the_kind_label_belongs_to_whoever_added_it_last(self):
        self.assertEqual(self.by_number[60].kind_labels,
                         (runner.KindLabel("edit:restatement", ADMIN, True),))
        self.assertFalse(self.by_number[60].author_can_write)

    def test_a_form_filled_kind_label_belongs_to_the_author(self):
        self.assertEqual(self.by_number[61].kind_labels,
                         (runner.KindLabel("edit:diagram", STRANGER, False),))

    def test_the_lock_dates_from_its_label_event(self):
        self.assertEqual(self.by_number[62].locked_since, datetime(2026, 12, 4, 10, 30, tzinfo=timezone.utc))
        self.assertIsNone(self.by_number[61].locked_since)

    def test_handled_today_counts_locks_added_since_utc_midnight(self):
        # 62 at 10:30 and 59 at 00:10 today; 59's lock at 23:00 yesterday is another day's.
        self.assertEqual(self.snapshot.handled_today, 2)

    def test_each_login_is_looked_up_once(self):
        lookups = [c for c in self.gh.calls if "/permission" in c[-1]]
        self.assertEqual(len(lookups), 2)

    def test_the_snapshot_decides_as_the_rules_say(self):
        # 62's lock is 1.5 hours old.
        self.assertEqual(runner.decide(self.snapshot, NOW), runner.Idle())


class FakeWork:
    """Stands in for the worktree and the headless run: returns a canned `claude -p` result."""

    def __init__(self, result=None, exit_code=0, crash=None):
        self.result, self.exit_code, self.crash = result, exit_code, crash
        self.runs = []

    def worktree(self, issue, slug):
        if self.crash:
            raise self.crash
        return Path(f"/wt/{issue}-{slug}")

    def agent(self, worktree, issue, branch, prompt, turn_limit, timeout):
        self.runs.append({"worktree": worktree, "branch": branch, "prompt": prompt,
                          "turn_limit": turn_limit})
        return self.result, self.exit_code


def answer(**structured):
    return {"type": "result", "subtype": "success", "is_error": False, "num_turns": 40,
            "total_cost_usd": 3.5, "structured_output": structured}


BRANCH = "edit/7-island-count"
PR = {"url": "https://github.com/Kyu-seok/CodeBite/pull/900", "body": "Closes #7\n\n## Evidence"}


def labels_changed(calls, number):
    """Each label added (+) or removed (-) on the issue, in order."""
    changes = []
    for call in calls:
        if call[:3] == ["issue", "edit", str(number)]:
            flag, name = call[-2], call[-1]
            changes.append(("+" if flag == "--add-label" else "-") + name)
    return changes


def comments(calls, number):
    return [c[c.index("--body") + 1] for c in calls if c[:3] == ["issue", "comment", str(number)]]


class Apply(unittest.TestCase):
    def run_action(self, action, dry_run=False, gh=None, work=None, now=NOW):
        gh = gh or FakeGh()
        self.work = work or FakeWork()
        self.pushes = []
        out = io.StringIO()
        with redirect_stdout(out):
            runner.apply(action, runner.GitHub(gh, "Kyu-seok/CodeBite"), dry_run=dry_run,
                         work=self.work, notify=lambda *push: self.pushes.append(push), now=now)
        return gh.calls, out.getvalue()

    def test_a_rejection_removes_the_kind_label_and_says_why(self):
        calls, out = self.run_action(runner.RejectUnapproved(61, ("edit:diagram",)))
        self.assertIn(["issue", "edit", "61", "--repo", "Kyu-seok/CodeBite",
                       "--remove-label", "edit:diagram"], calls)
        [body] = comments(calls, 61)
        self.assertIn("write access", body)
        self.assertIn("edit:diagram", body)
        self.assertIn("reject_unapproved #61", out)

    def test_a_dry_run_changes_nothing(self):
        for action in (runner.RejectUnapproved(61, ("edit:diagram",)), runner.Claim(7, "edit:diagram"),
                       runner.FailStaleLock(3), runner.CapReached((1, 2))):
            calls, out = self.run_action(action, dry_run=True)
            self.assertEqual(calls, [])
            self.assertEqual(self.work.runs, [])
            self.assertIn("dry run: " + action.describe(), out)

    def test_idle_is_only_printed(self):
        calls, out = self.run_action(runner.Idle())
        self.assertEqual(calls, [])
        self.assertIn("idle", out)

    def test_the_cap_tells_each_waiting_request_it_waits_until_tomorrow(self):
        calls, out = self.run_action(runner.CapReached((1, 2)))
        self.assertIn("cap_reached #1 #2", out)
        for number in (1, 2):
            [body] = comments(calls, number)
            self.assertIn("tomorrow", body)
            self.assertIn(str(runner.CONFIG.daily_cap), body)
            self.assertIn("UTC", body)
            self.assertEqual(labels_changed(calls, number), [])
        self.assertEqual(self.work.runs, [])

    def test_the_cap_comments_once_a_utc_day_whoever_ran_the_runner(self):
        # The first run of the day leaves its comment on the issue; the next one reads it there.
        gh = FakeGh()
        self.run_action(runner.CapReached((1,)), gh=gh)
        [body] = comments(gh.calls, 1)
        gh.comments[1] = [("2026-12-04T11:45:00Z", body)]
        gh.calls.clear()
        calls, _ = self.run_action(runner.CapReached((1,)), gh=gh)
        self.assertEqual(comments(calls, 1), [])

    def test_yesterdays_cap_comment_doesnt_count_today(self):
        gh = FakeGh()
        self.run_action(runner.CapReached((1,)), gh=gh, now=NOW - timedelta(days=1))
        [yesterdays] = comments(gh.calls, 1)
        gh.calls.clear()
        # Edited today, it is still yesterday's comment: the day is the one written in its marker.
        gh.comments[1] = [("2026-12-04T00:30:00Z", yesterdays),
                          ("2026-12-04T09:00:00Z", "Any news? The cap reached message was yesterday.")]
        calls, _ = self.run_action(runner.CapReached((1,)), gh=gh)
        self.assertEqual(len(comments(calls, 1)), 1)

    def test_a_queued_request_of_the_new_day_is_told_again_after_midnight_utc(self):
        gh = FakeGh()
        late = datetime(2026, 12, 4, 23, 59, tzinfo=timezone.utc)
        self.run_action(runner.CapReached((1,)), gh=gh, now=late)
        [body] = comments(gh.calls, 1)
        gh.comments[1] = [("2026-12-04T23:59:00Z", body)]
        gh.calls.clear()
        calls, _ = self.run_action(runner.CapReached((1,)), gh=gh, now=late + timedelta(minutes=2))
        self.assertEqual(len(comments(calls, 1)), 1)

    def test_a_claim_locks_the_issue_then_runs_in_its_own_branch_with_the_kinds_limit_and_brief(self):
        gh = FakeGh(prs=[PR])
        calls, _ = self.run_action(runner.Claim(7, "edit:diagram"), gh=gh,
                                   work=FakeWork(answer(outcome="success", reason="drawn")))
        self.assertEqual(labels_changed(calls, 7)[0], "+agent-working")
        [run] = self.work.runs
        self.assertEqual(run["branch"], BRANCH)
        self.assertEqual(run["worktree"], Path("/wt/7-island-count"))
        self.assertEqual(run["turn_limit"], runner.CONFIG.turn_limits["edit:diagram"])
        self.assertIn(".claude/skills/add-diagram/SKILL.md", run["prompt"])
        self.assertIn("Draw example 1's grid.", run["prompt"])
        self.assertIn("Closes #7", run["prompt"])
        self.assertNotIn("$slug", run["prompt"])

    def test_success_links_the_pr_marks_the_issue_ready_and_pushes_the_link(self):
        calls, _ = self.run_action(runner.Claim(7, "edit:diagram"), gh=FakeGh(prs=[PR]),
                                   work=FakeWork(answer(outcome="success", reason="drawn")))
        self.assertEqual(labels_changed(calls, 7),
                         ["+agent-working", "-agent-working", "+edit-request:ready"])
        [body] = comments(calls, 7)
        self.assertIn(PR["url"], body)
        [(title, message, click)] = self.pushes
        self.assertEqual(click, PR["url"])
        self.assertIn("#7", title)

    def test_a_success_without_an_open_pr_is_a_failure(self):
        calls, _ = self.run_action(runner.Claim(7, "edit:diagram"), gh=FakeGh(prs=[]),
                                   work=FakeWork(answer(outcome="success", reason="drawn")))
        self.assertEqual(labels_changed(calls, 7),
                         ["+agent-working", "+ready-for-human", "-agent-working"])
        self.assertIn(BRANCH, comments(calls, 7)[0])
        self.assertEqual(self.pushes, [])

    def test_a_pr_that_doesnt_close_the_issue_is_a_failure(self):
        pr = dict(PR, body="Adds a Diagram.")
        calls, _ = self.run_action(runner.Claim(7, "edit:diagram"), gh=FakeGh(prs=[pr]),
                                   work=FakeWork(answer(outcome="success", reason="drawn")))
        self.assertIn("+ready-for-human", labels_changed(calls, 7))
        self.assertIn("Closes #7", comments(calls, 7)[0])

    def test_wrong_kind_swaps_the_kind_label_for_needs_info_and_names_the_fitting_kind(self):
        result = answer(outcome="wrong_kind", fits="edit:restatement",
                        reason="The input is a 1D array, which the skill never draws.")
        calls, _ = self.run_action(runner.Claim(7, "edit:diagram"), gh=FakeGh(prs=[PR]),
                                   work=FakeWork(result))
        self.assertEqual(labels_changed(calls, 7),
                         ["+agent-working", "-edit:diagram", "+needs-info", "-agent-working"])
        [body] = comments(calls, 7)
        self.assertIn("`edit:restatement` would fit", body)
        self.assertIn("1D array", body)
        self.assertNotIn("pull/", body)
        self.assertEqual(self.pushes, [])

    def test_a_failure_quotes_the_failing_tests_hands_over_and_keeps_the_worktree(self):
        failures = "DiagramsMatchExamplesTest > island-count Example 1\n  expected [[1,0]] but was [[0,1]]"
        result = answer(outcome="failure", reason="DiagramsMatchExamplesTest stays red.",
                        failures=failures)
        calls, _ = self.run_action(runner.Claim(7, "edit:diagram"), work=FakeWork(result))
        self.assertEqual(labels_changed(calls, 7),
                         ["+agent-working", "+ready-for-human", "-agent-working"])
        [body] = comments(calls, 7)
        self.assertIn(failures, body)
        self.assertIn("/wt/7-island-count", body)
        self.assertEqual(self.pushes, [])

    def test_a_turn_limit_is_a_failure(self):
        result = {"type": "result", "subtype": "error_max_turns", "is_error": True, "num_turns": 151}
        calls, _ = self.run_action(runner.Claim(7, "edit:diagram"), work=FakeWork(result))
        self.assertIn("+ready-for-human", labels_changed(calls, 7))
        self.assertIn("turn limit (", comments(calls, 7)[0])

    def test_a_crash_is_a_failure_and_lifts_the_lock(self):
        for work in (FakeWork(None, exit_code=1),
                     FakeWork(crash=RuntimeError("git worktree add: already exists"))):
            calls, _ = self.run_action(runner.Claim(7, "edit:diagram"), work=work)
            self.assertEqual(labels_changed(calls, 7),
                             ["+agent-working", "+ready-for-human", "-agent-working"])
            self.assertIn("crashed", comments(calls, 7)[0])

    def test_an_issue_naming_no_problem_is_a_failure_without_a_run(self):
        gh = FakeGh(request={"title": "Fix something", "body": "### Description\n\nIt's wrong."})
        calls, _ = self.run_action(runner.Claim(7, "edit:diagram"), gh=gh)
        self.assertEqual(self.work.runs, [])
        self.assertIn("+ready-for-human", labels_changed(calls, 7))

    def test_a_stale_lock_is_reported_as_a_failed_run(self):
        calls, _ = self.run_action(runner.FailStaleLock(3))
        self.assertEqual(labels_changed(calls, 3), ["+ready-for-human", "-agent-working"])
        [body] = comments(calls, 3)
        self.assertIn("3 hours", body)
        self.assertEqual(self.work.runs, [])
        self.assertEqual(self.pushes, [])


# Another runner process: takes the lock the way the runner does, says so, then waits to be killed.
HOLDER = """
import fcntl, sys, time
handle = open(sys.argv[1], "a")
fcntl.flock(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
print("held", flush=True)
time.sleep(60)
"""


class ProcessLock(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.lock_file = Path(self.dir.name, "home", "runner.lock")

    def tearDown(self):
        self.dir.cleanup()

    def hold(self):
        self.lock_file.parent.mkdir(parents=True, exist_ok=True)
        holder = subprocess.Popen([sys.executable, "-c", HOLDER, str(self.lock_file)],
                                  stdout=subprocess.PIPE, text=True)
        self.addCleanup(holder.wait)
        self.addCleanup(holder.kill)
        self.assertEqual(holder.stdout.readline().strip(), "held")
        holder.stdout.close()
        return holder

    def main(self, *argv):
        gh = FakeGh()
        out = io.StringIO()
        with redirect_stdout(out):
            code = runner.main(list(argv), gh=gh, lock_file=self.lock_file)
        return code, gh.calls, out.getvalue()

    def test_a_run_while_another_is_running_exits_at_once(self):
        self.hold()
        code, calls, out = self.main()
        self.assertEqual(code, 0)
        self.assertEqual(calls, [])
        self.assertIn("another run", out)
        self.assertIn(str(self.lock_file), out)

    def test_a_dry_run_waits_its_turn_too(self):
        self.hold()
        self.assertEqual(self.main("--dry-run")[1], [])

    def test_a_crashed_run_leaves_no_lock_behind(self):
        holder = self.hold()
        holder.send_signal(signal.SIGKILL)
        holder.wait()
        self.assertTrue(self.lock_file.exists())
        code, calls, out = self.main("--dry-run")
        self.assertEqual(code, 0)
        self.assertNotEqual(calls, [])
        self.assertIn("dry run: ", out)

    def test_a_finished_run_lets_the_next_one_in(self):
        self.assertNotEqual(self.main("--dry-run")[1], [])
        self.assertNotEqual(self.main("--dry-run")[1], [])

    def test_the_guard_takes_no_lock(self):
        # The guard runs inside a claimed run, while that run holds the lock.
        self.hold()
        call = json.dumps({"tool_name": "Bash", "tool_input": {"command": "ls"}})
        with unittest.mock.patch("sys.stdin", io.StringIO(call)):
            self.assertEqual(runner.main(["--guard"], gh=FakeGh(), lock_file=self.lock_file), 0)

    def test_the_lock_lives_beside_the_worktrees_outside_the_repo(self):
        self.assertEqual(runner.LOCK_FILE.parent, runner.WORKTREES)


class Request(unittest.TestCase):
    def test_the_slug_comes_from_the_forms_problem_field(self):
        self.assertEqual(runner.slug_of("[Edit request] x: Diagram", FORM_BODY), "island-count")

    def test_a_problem_page_url_gives_its_slug(self):
        body = "### Problem\n\nhttps://code-bite.com/problems/two-sum/\n"
        self.assertEqual(runner.slug_of("", body), "two-sum")

    def test_without_the_field_the_title_gives_it(self):
        self.assertEqual(runner.slug_of("[Edit request] two-sum: Restatement", "free text"), "two-sum")

    def test_no_slug_or_an_odd_one_is_none(self):
        self.assertIsNone(runner.slug_of("Something", "### Problem\n\n_No response_\n"))
        self.assertIsNone(runner.slug_of("Something", "### Problem\n\n../../etc\n"))


class Notify(unittest.TestCase):
    def test_with_no_topic_file_there_is_no_push_and_it_says_so(self):
        posts = []
        out = io.StringIO()
        with redirect_stdout(out):
            runner.Ntfy(Path("/nonexistent/ntfy-topic"), post=lambda *a: posts.append(a))("t", "m", "u")
        self.assertEqual(posts, [])
        self.assertIn("no push", out.getvalue())

    def test_the_push_goes_to_the_topic_with_the_link_to_tap(self):
        posts = []
        with tempfile.TemporaryDirectory() as d:
            topic = Path(d, "ntfy-topic")
            topic.write_text("secret-topic\n")
            runner.Ntfy(topic, post=lambda *a: posts.append(a))("Ready", "msg", "https://x/pull/1")
        [(url, data, headers)] = posts
        self.assertEqual(url, "https://ntfy.sh/secret-topic")
        self.assertEqual(headers["Click"], "https://x/pull/1")

    def test_a_failed_push_doesnt_fail_the_run(self):
        def post(*_):
            raise OSError("offline")
        with tempfile.TemporaryDirectory() as d:
            topic = Path(d, "t")
            topic.write_text("x")
            with redirect_stdout(io.StringIO()):
                runner.Ntfy(topic, post=post)("t", "m", "u")


def refusal(command=None, tool="Bash", **tool_input):
    if command is not None:
        tool_input["command"] = command
    return runner.refusal(tool, tool_input, "7", "/Users/me/Work/CodeBite")


class Guard(unittest.TestCase):
    def test_what_a_run_may_never_do_is_refused(self):
        for command in ["gh pr merge 900 --squash",
                        "cd x && gh pr merge 900",
                        "gh api -X PUT repos/Kyu-seok/CodeBite/pulls/900/merge",
                        "scripts/deploy-prod.sh abc push",
                        "JUDGE0_URL=x scripts/judge-probe.sh java A.java --production",
                        "ssh codebite 'docker ps'",
                        "env FOO=1 scp a host:b",
                        "git push origin master",
                        "git push origin HEAD:master",
                        "git push --force origin +master",
                        "git push origin HEAD:refs/heads/master",
                        "git push --all origin",
                        "gh issue close 7",
                        "gh issue comment 12 --body hi",
                        "gh issue edit 12 --add-label x",
                        "git -C /Users/me/Work/CodeBite switch -c x",
                        "cd /Users/me/Work/CodeBite && git commit -m x"]:
            self.assertIsNotNone(refusal(command), command)

    def test_what_a_run_does_is_allowed(self):
        for command in ["git push -u origin edit/7-island-count",
                        "git push -u origin edit/7-master-theorem",
                        "git push origin HEAD:pr-assets",
                        "git fetch origin master && git rebase origin/master",
                        "gh pr create --title 'Diagram for island-count' --body-file b.md",
                        "gh issue comment 7 --body 'working on it'",
                        "scripts/dev-branch-servers.sh start --wait --detach",
                        "scripts/gradle-test.sh :backend:test --tests '*DiagramsMatchExamplesTest'",
                        "ls /Users/me/Work/CodeBite-other",
                        "git worktree add ~/.cache/edit-requests/pr-assets-7 origin/pr-assets --detach"]:
            self.assertIsNone(refusal(command), command)

    def test_files_in_the_main_checkout_are_never_written(self):
        self.assertIsNotNone(refusal(tool="Edit", file_path="/Users/me/Work/CodeBite/GLOSSARY.md"))
        self.assertIsNone(refusal(tool="Write", file_path="/Users/me/.cache/edit-requests/7-x/a.java"))
        self.assertIsNone(refusal(tool="Read", file_path="/Users/me/Work/CodeBite/GLOSSARY.md"))

    def test_the_hook_exits_2_with_the_reason(self):
        call = json.dumps({"tool_name": "Bash", "tool_input": {"command": "gh pr merge 1"}})
        code, message = runner.guard(call, {"CODEBITE_EDIT_REQUEST_ISSUE": "7"})
        self.assertEqual(code, 2)
        self.assertIn("merging", message)
        self.assertEqual(runner.guard(json.dumps({"tool_name": "Bash", "tool_input": {"command": "ls"}}),
                                      {}), (0, ""))


class Settings(unittest.TestCase):
    def test_the_runner_settings_deny_what_the_guard_refuses_and_run_the_guard(self):
        settings = json.loads(runner.SETTINGS.read_text())
        deny = settings["permissions"]["deny"]
        for rule in ("Bash(gh pr merge:*)", "Bash(*deploy-prod.sh*)", "Bash(*--production*)",
                     "Bash(ssh:*)", "Bash(git push* master*)"):
            self.assertIn(rule, deny)
        [entry] = settings["hooks"]["PreToolUse"]
        self.assertIn("--guard", entry["hooks"][0]["command"])


if __name__ == "__main__":
    unittest.main()
