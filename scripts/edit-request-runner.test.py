"""Tests for scripts/edit-request-runner.py: the decision function's rules as a table, the `gh`
adapter's snapshot from recorded API JSON, and what a run does with each action (only a rejection
acts, and never under --dry-run).

Run: python3 -I scripts/edit-request-runner.test.py
"""
import importlib.util
import io
import json
import sys
import unittest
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

    def test_every_kind_has_a_turn_limit(self):
        self.assertEqual(set(runner.CONFIG.turn_limits), set(runner.KIND_LABELS))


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


class FakeGh:
    """Answers `gh` calls from the recorded JSON above and logs every call."""

    def __init__(self):
        self.calls = []

    def __call__(self, args):
        self.calls.append(list(args))
        if args[:2] == ["issue", "list"]:
            listed = LISTED_TODAY if "all" in args else LISTED_OPEN
            return json.dumps(listed)
        if args[0] == "api" and "/timeline" in args[-1]:
            number = int(args[-1].split("/issues/")[1].split("/")[0])
            return json.dumps([TIMELINES[number]])  # --paginate --slurp: a list of pages
        if args[0] == "api" and "/permission" in args[-1]:
            login = args[-1].split("/collaborators/")[1].split("/")[0]
            return json.dumps({"permission": PERMISSIONS[login]})
        if args[:2] in (["issue", "edit"], ["issue", "comment"]):
            return ""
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


class Apply(unittest.TestCase):
    def run_action(self, action, dry_run):
        gh = FakeGh()
        out = io.StringIO()
        with redirect_stdout(out):
            runner.apply(action, runner.GitHub(gh, "Kyu-seok/CodeBite"), dry_run=dry_run)
        return gh.calls, out.getvalue()

    def test_a_rejection_removes_the_kind_label_and_says_why(self):
        calls, out = self.run_action(runner.RejectUnapproved(61, ("edit:diagram",)), dry_run=False)
        self.assertIn(["issue", "edit", "61", "--repo", "Kyu-seok/CodeBite",
                       "--remove-label", "edit:diagram"], calls)
        comment = next(c for c in calls if c[:2] == ["issue", "comment"])
        body = comment[comment.index("--body") + 1]
        self.assertIn("write access", body)
        self.assertIn("edit:diagram", body)
        self.assertIn("reject_unapproved #61", out)

    def test_a_dry_run_changes_nothing(self):
        calls, out = self.run_action(runner.RejectUnapproved(61, ("edit:diagram",)), dry_run=True)
        self.assertEqual(calls, [])
        self.assertIn("reject_unapproved #61", out)

    def test_every_other_action_is_only_printed(self):
        for action, text in [(runner.Idle(), "idle"),
                             (runner.Claim(7, "edit:diagram"), "claim #7 edit:diagram"),
                             (runner.FailStaleLock(3), "fail_stale_lock #3"),
                             (runner.CapReached((1, 2)), "cap_reached #1 #2")]:
            calls, out = self.run_action(action, dry_run=False)
            self.assertEqual(calls, [], action)
            self.assertIn(text, out)


if __name__ == "__main__":
    unittest.main()
