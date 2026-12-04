#!/usr/bin/env bash
# Checks scripts/merge-ticket.sh without Gradle or npm: the usage line, when it refuses to merge, the merge commit's
# message, the warning on an integration branch CI doesn't run on, that the frontend checks lint with no warnings before the tests and build (npm faked), and
# (in scratch repositories with the checks faked) that a conflict aborts and lists the
# files, a failing check leaves the merge commit unpushed, green checks push it, a ticket that already
# contains the integration branch's HEAD is pushed with no checks, a ticket with a commit subject over
# 72 characters is refused, an unprefixed integration branch warns and still merges, a merge that changes
# merge-ticket.sh hands the checks and the push to the merged copy, and two tickets in one call get
# one run of the checks and one push, or stop at a conflict on the second with the first unpushed.
# A red tip's refusal names the rerun of its run (the id after /runs/ in its URL, no hint without one);
# --fixes-red merges onto a red tip with the full checks, pushing only when they pass, says so only once
# merge_one's own refusals have passed, and on a tip that isn't red (named by its commit when detached)
# is a usage error that merges nothing.
# With --refresh: a ticket one merge behind gets the tip merged into it (in its worktree or a temporary
# one), its own pre-commit hook run over the paths it touches with the Gradle tests skipped, and the
# no-checks push; a refresh conflict, a failing hook or a dirty ticket worktree stops with nothing
# merged into the integration branch; a failed hook fails again on a rerun with nothing fixed and
# passes once the fix is committed in the ticket's worktree, on origin or not; a failed worktree add
# or remove is named. A push GitHub rejects (the integration branch's, or a refreshed ticket's) is
# retried once and goes on, and one rejected twice stops as before. --log appends the merge-log line
# and rebuilds the PR body (integration-pr-body.sh stubbed) only after the push, a review-fix branch
# as `review`, and writes nothing on a red tip, a refused field or branch, or a failed check. Last, the real hook's tools for
# a given CODEBITE_HOOK_PATHS, and that it and repo_checks shellcheck a tracked shell file outside
# scripts/ through the real scripts/check-shell.sh.
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/merge-ticket.sh"
# shellcheck source=SCRIPTDIR/merge-ticket.sh
source "$script"

fail=0
check() { [[ "$2" == "$3" ]] || { echo "FAIL: $1: expected '$3', got '$2'"; fail=1; }; }

# --- the usage line: both modes, the second also the rerun after a flaky check ----------------

usage_out=$(bash "$script" 2>&1) && { echo "FAIL: no arguments must exit non-zero"; fail=1; }
check "usage names both modes" "$usage_out" \
"usage: scripts/merge-ticket.sh [--refresh] <branch> <title> [<branch> <title> ...]
       scripts/merge-ticket.sh --checks-and-push <integration branch>"
usage_out=$(bash "$script" --checks-and-push 2>&1) && { echo "FAIL: --checks-and-push alone must exit non-zero"; fail=1; }
[[ "$usage_out" == *"--checks-and-push <integration branch>"* ]] \
  || { echo "FAIL: --checks-and-push without a branch must print the usage: $usage_out"; fail=1; }
# --fixes-red takes exactly one branch and its title.
usage_out=$(bash "$script" --fixes-red ticket/a 2>&1) && { echo "FAIL: --fixes-red without a title must exit non-zero"; fail=1; }
check "--fixes-red without a title" "$usage_out" "usage: scripts/merge-ticket.sh --fixes-red <branch> <title>"
usage_out=$(bash "$script" --fixes-red ticket/a A ticket/b B 2>&1) && { echo "FAIL: --fixes-red with two branches must exit non-zero"; fail=1; }
check "--fixes-red with two branches" "$usage_out" "usage: scripts/merge-ticket.sh --fixes-red <branch> <title>"

# --- a red integration tip: CI's runs on HEAD, one "<conclusion> <url>" line each ------------------

check "no runs" "$(red_tip_refusal '')" ""
check "pending and green" "$(red_tip_refusal ' https://ci/1
success https://ci/2')" ""
check "red" "$(red_tip_refusal 'success https://ci/runs/1
failure https://ci/runs/2')" "refusing to merge onto a red integration tip: CI failure https://ci/runs/2; fix it first (scripts/test-failures.sh) or rerun its failed jobs (gh run rerun 2 --failed)"
check "cancelled counts as red" "$(red_tip_refusal 'cancelled https://ci/runs/3')" \
  "refusing to merge onto a red integration tip: CI cancelled https://ci/runs/3; fix it first (scripts/test-failures.sh) or rerun its failed jobs (gh run rerun 3 --failed)"
check "timed_out counts as red" "$(red_tip_refusal 'timed_out https://ci/runs/4')" \
  "refusing to merge onto a red integration tip: CI timed_out https://ci/runs/4; fix it first (scripts/test-failures.sh) or rerun its failed jobs (gh run rerun 4 --failed)"
# The run id is the number after /runs/, whatever follows it; a URL without one gets no rerun hint.
for url in https://github.com/o/r/actions/runs/123 https://github.com/o/r/actions/runs/123/ 'https://github.com/o/r/actions/runs/123?x=1'; do
  check "rerun id from $url" "$(red_tip_refusal "failure $url")" \
    "refusing to merge onto a red integration tip: CI failure $url; fix it first (scripts/test-failures.sh) or rerun its failed jobs (gh run rerun 123 --failed)"
done
check "no run id, no rerun hint" "$(red_tip_refusal 'failure https://ci/2/')" \
  "refusing to merge onto a red integration tip: CI failure https://ci/2/; fix it first (scripts/test-failures.sh)"
# A failure that a rerun clears (a download, a flaky test): the refusal names the rerun of that run.
check "red names the rerun of its run" "$(red_tip_refusal 'failure https://github.com/o/r/actions/runs/45000924487')" \
  "refusing to merge onto a red integration tip: CI failure https://github.com/o/r/actions/runs/45000924487; fix it first (scripts/test-failures.sh) or rerun its failed jobs (gh run rerun 45000924487 --failed)"

# --- which integration branches CI checks on push (ci.yml) -------------------------------------

check "integration/ pushes run CI" "$(ci_checks_pushes integration/x && echo yes || echo no)" yes
check "spec/ pushes run CI" "$(ci_checks_pushes spec/258-walkthroughs && echo yes || echo no)" yes
check "other pushes run no CI" "$(ci_checks_pushes feat/x && echo yes || echo no)" no

# --- an integration branch CI doesn't run on: a loud warning, and the merge goes on ------------

check "no warning on spec/" "$(integration_branch_warning spec/301-statement-audit)" ""
check "no warning on integration/" "$(integration_branch_warning integration/x)" ""
check "warning elsewhere" "$(integration_branch_warning statement-audit-2026-11)" \
"merge-ticket: WARNING: CI doesn't run on pushes to statement-audit-2026-11 (only spec/** and integration/**),
merge-ticket: WARNING: so every merge runs the full local checks (about 1.5-3 min each), even a ticket
merge-ticket: WARNING: that already contains HEAD. Rename it before the next merge:
merge-ticket: WARNING:   git branch -m spec/<issue>-<slug> && git push -u origin spec/<issue>-<slug>"

# --- refusals ----------------------------------------------------------------------------------

check "on master" "$(merge_refusal master '' no)" "refusing to merge on master; check out the integration branch"
check "detached" "$(merge_refusal '' '' no)" "refusing to merge on a detached HEAD; check out the integration branch"
check "dirty tree" "$(merge_refusal integration/x ' M a.txt' no)" "refusing to merge into a dirty tree; commit or stash first"
check "already merged" "$(merge_refusal integration/x '' yes)" "already merged into integration/x"
check "clean and unmerged" "$(merge_refusal integration/x '' no)" ""

# --- the merge commit's message --------------------------------------------------------------

check "message" "$(merge_message ticket/130-merge-ticket 'Merge a ticket branch in one command')" \
  "Merge ticket/130-merge-ticket: Merge a ticket branch in one command

Co-Authored-By: Claude <noreply@anthropic.com>"
check "trailer from MERGE_TICKET_TRAILER" \
  "$(MERGE_TICKET_TRAILER='Co-Authored-By: X <x@x>' merge_message feat/a 'A')" "Merge feat/a: A

Co-Authored-By: X <x@x>"

# --- the frontend checks: lint (no warnings), tests and build, with npm faked ------------------

fe=$(mktemp -d)
mkdir -p "$fe/frontend/node_modules" "$fe/bin" "$fe/scripts"
cp "$(dirname "$script")/frontend-deps.sh" "$fe/scripts/"
cat > "$fe/bin/npm" <<'NPM'
#!/usr/bin/env bash
echo "npm $*" >> "$NPM_LOG"
[[ "$*" != "${NPM_FAIL:-none}" ]]
NPM
chmod +x "$fe/bin/npm"
fe_run() { (cd "$fe" && PATH="$fe/bin:$PATH" NPM_LOG="$fe/log" frontend_checks) >/dev/null 2>&1; }
fe_run || { echo "FAIL: green frontend checks failed"; fail=1; }
check "frontend checks" "$(cat "$fe/log")" "npm run lint -- --max-warnings 0
npm test
npm run build"
rm -f "$fe/log"
if NPM_FAIL='run lint -- --max-warnings 0' fe_run; then echo "FAIL: a lint warning must fail the frontend checks"; fail=1; fi
check "lint fails first" "$(cat "$fe/log")" "npm run lint -- --max-warnings 0"
rm -f "$fe/log"; rmdir "$fe/frontend/node_modules"
fe_run || { echo "FAIL: frontend checks without node_modules failed"; fail=1; }
check "a fresh worktree gets npm ci first" "$(head -1 "$fe/log")" "npm ci"
rm -rf "$fe"

# --- the whole merge, in scratch repositories with the checks faked ---------------------------

scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
g() { git -c user.name=t -c user.email=t@t -c core.hooksPath=/dev/null "$@"; }
git init -q --bare "$scratch/origin.git"
g clone -q "$scratch/origin.git" "$scratch/seed" 2>/dev/null
(
  cd "$scratch/seed"
  echo base > shared.txt && g add . && g commit -qm base && g push -q origin HEAD:refs/heads/integration/x
  g switch -qc ticket/ok && echo ok > ok.txt && g add . && g commit -qm ok && g push -q origin ticket/ok
  g switch -q --detach integration/x 2>/dev/null || g switch -q --detach origin/integration/x
  g switch -qc ticket/clash && echo theirs > shared.txt && g commit -qam clash && g push -q origin ticket/clash
)
g clone -q -b integration/x "$scratch/origin.git" "$scratch/work"
(cd "$scratch/seed" && g switch -q --detach && g fetch -q origin integration/x \
  && g switch -q --detach origin/integration/x && echo ours > shared.txt && g commit -qam ours \
  && g push -q origin HEAD:integration/x)
(cd "$scratch/work" && g pull -q)

remote_head() { git -C "$scratch/origin.git" rev-parse integration/x; }
run_merge() {
  (cd "$scratch/work" && GIT_CONFIG_COUNT=3 GIT_CONFIG_KEY_0=user.name GIT_CONFIG_VALUE_0=t \
    GIT_CONFIG_KEY_1=user.email GIT_CONFIG_VALUE_1=t@t GIT_CONFIG_KEY_2=core.hooksPath GIT_CONFIG_VALUE_2=/dev/null \
    merge_ticket "$@") 2>&1
}
repo_checks() { echo repo-ran; }
backend_checks() { echo backend-ran; }
frontend_checks() { echo frontend-ran; }
ci_runs() { :; }  # no CI runs on HEAD unless a test says so

ci_runs() { echo "failure https://ci/red"; }
before=$(remote_head)
if out=$(run_merge ticket/ok 'Ok ticket'); then echo "FAIL: merging onto a red tip must fail"; fail=1; fi
grep -q 'red integration tip: CI failure https://ci/red' <<<"$out" || { echo "FAIL: must name the red run: $out"; fail=1; }
check "red tip: HEAD unchanged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
ci_runs() { :; }


before=$(remote_head)
if out=$(run_merge ticket/clash 'Clash'); then echo "FAIL: a conflict must fail"; fail=1; fi
grep -q 'shared.txt' <<<"$out" || { echo "FAIL: conflict must list shared.txt: $out"; fail=1; }
check "conflict aborted" "$(git -C "$scratch/work" status --porcelain)" ""
check "conflict leaves HEAD" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
grep -q backend-ran <<<"$out" && { echo "FAIL: checks ran after a conflict"; fail=1; }
grep -q WARNING <<<"$out" && { echo "FAIL: warned on integration/x: $out"; fail=1; }

frontend_checks() { echo frontend-ran; return 1; }
if out=$(run_merge ticket/ok 'Ok ticket'); then echo "FAIL: a failing check must fail"; fail=1; fi
grep -q 'frontend checks failed' <<<"$out" || { echo "FAIL: must name the failing check: $out"; fail=1; }
check "red: not pushed" "$(remote_head)" "$before"
check "red: merge commit kept" "$(git -C "$scratch/work" log -1 --format=%s)" "Merge ticket/ok: Ok ticket"
check "red: two parents" "$(git -C "$scratch/work" rev-list --parents -1 HEAD | wc -w | tr -d ' ')" 3
g -C "$scratch/work" reset -q --hard "$before"

frontend_checks() { echo frontend-ran; }
# The checks the pre-commit hook runs and --no-verify skipped (doc references, kit copy, scripts) go
# first: a red one stops the merge before the minutes of Gradle.
repo_checks() { echo repo-ran; return 1; }
if out=$(run_merge ticket/ok 'Ok ticket'); then echo "FAIL: a failing repo check must fail"; fail=1; fi
grep -q 'repo checks failed' <<<"$out" || { echo "FAIL: must name the repo checks: $out"; fail=1; }
grep -q backend-ran <<<"$out" && { echo "FAIL: Gradle ran after a red repo check: $out"; fail=1; }
check "repo red: not pushed" "$(remote_head)" "$before"
g -C "$scratch/work" reset -q --hard "$before"
repo_checks() { echo repo-ran; }

if ! out=$(run_merge ticket/ok 'Ok ticket'); then echo "FAIL: green merge failed: $out"; fail=1; fi
[[ "$out" == *repo-ran*backend-ran*frontend-ran* ]] || { echo "FAIL: checks not run: $out"; fail=1; }
check "green: pushed" "$(remote_head)" "$(git -C "$scratch/work" rev-parse HEAD)"
check "green: trailer" "$(git -C "$scratch/work" log -1 --format=%B | sed "/^$/d" | tail -1)" \
  "Co-Authored-By: Claude <noreply@anthropic.com>"

if out=$(run_merge ticket/ok 'Ok ticket'); then echo "FAIL: merging twice must fail"; fail=1; fi
grep -q 'already merged' <<<"$out" || { echo "FAIL: must say already merged: $out"; fail=1; }
if out=$(run_merge ticket/none 'None'); then echo "FAIL: an unknown branch must fail"; fail=1; fi
# A ticket that already contains the integration branch's HEAD: the merge's tree is the ticket's own,
# which CI checked, so no check runs and the merge commit is pushed straight away.
(cd "$scratch/seed" && g fetch -q origin && g switch -q --detach origin/integration/x \
  && g switch -qc ticket/ontop && echo top > top.txt && g add . && g commit -qm top \
  && g push -q origin ticket/ontop)
if ! out=$(run_merge ticket/ontop 'On top'); then echo "FAIL: on-top merge failed: $out"; fail=1; fi
grep -q 'ticket/ontop already contains integration/x; skipping the checks' <<<"$out" \
  || { echo "FAIL: must say why the checks are skipped: $out"; fail=1; }
[[ "$out" == *-ran* ]] && { echo "FAIL: checks ran on a ticket that contains HEAD: $out"; fail=1; }
check "on top: pushed" "$(remote_head)" "$(git -C "$scratch/work" rev-parse HEAD)"
check "on top: two parents" "$(git -C "$scratch/work" rev-list --parents -1 HEAD | wc -w | tr -d ' ')" 3

# --fixes-red: the branch that fixes a red tip. ticket/fix contains HEAD, which would skip the checks
# on any other merge.
(cd "$scratch/seed" && g fetch -q origin && g switch -q --detach origin/integration/x \
  && g switch -qc ticket/fix && echo fix > fix.txt && g add . && g commit -qm fix && g push -q origin ticket/fix)
before=$(remote_head)
red_url=https://github.com/o/r/actions/runs/45004083219
# On a tip that isn't red (green, pending or no run) it is a usage error and merges nothing.
for runs in "success https://ci/green" " https://ci/pending" ""; do
  ci_runs() { echo "$runs"; }
  status=0
  out=$(run_merge --fixes-red ticket/fix 'Fix') || status=$?
  check "fixes-red, tip not red ('$runs'): usage error" "$status" 2
  grep -q -- '--fixes-red needs a red integration tip' <<<"$out" || { echo "FAIL: must say the tip isn't red: $out"; fail=1; }
  check "fixes-red, tip not red ('$runs'): nothing merged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
  check "fixes-red, tip not red ('$runs'): nothing pushed" "$(remote_head)" "$before"
done
# On a detached HEAD the not-red message names the commit.
g -C "$scratch/work" switch -q --detach
status=0
out=$(run_merge --fixes-red ticket/fix 'Fix') || status=$?
grep -q "no CI run on $(git -C "$scratch/work" rev-parse --short HEAD) failed" <<<"$out" \
  || { echo "FAIL: detached, not red: must name the commit: $out"; fail=1; }
g -C "$scratch/work" switch -q integration/x
ci_runs() { echo "failure $red_url"; }
# Without the flag the red tip refuses, naming the rerun of the red run.
if out=$(run_merge ticket/fix 'Fix'); then echo "FAIL: merging onto a red tip without --fixes-red must fail"; fail=1; fi
grep -q "or rerun its failed jobs (gh run rerun 45004083219 --failed)$" <<<"$out" \
  || { echo "FAIL: the refusal must name the rerun: $out"; fail=1; }
check "red, no flag: nothing merged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
# A refusal of merge_one's own (a dirty tree) comes alone, before any word of merging onto red.
echo dirt > "$scratch/work/dirt.txt"
status=0
out=$(run_merge --fixes-red ticket/fix 'Fix') || status=$?
check "fixes-red, dirty tree: only the dirty-tree refusal" "$status:$out" \
  "1:merge-ticket: refusing to merge into a dirty tree; commit or stash first"
rm "$scratch/work/dirt.txt"
# With it, a failing check leaves the merge unpushed.
frontend_checks() { echo frontend-ran; return 1; }
if out=$(run_merge --fixes-red ticket/fix 'Fix'); then echo "FAIL: --fixes-red with a failing check must fail"; fail=1; fi
check "fixes-red: says why it merges onto red" "$(grep 'red integration tip' <<<"$out")" \
  "merge-ticket: merging ticket/fix onto a red integration tip (CI failure $red_url): --fixes-red names it the fix, so the full checks run and gate the push"
grep -q 'frontend checks failed' <<<"$out" || { echo "FAIL: must name the failing check: $out"; fail=1; }
check "fixes-red, failing check: not pushed" "$(remote_head)" "$before"
check "fixes-red, failing check: merge kept" "$(git -C "$scratch/work" log -1 --format=%s)" "Merge ticket/fix: Fix"
g -C "$scratch/work" reset -q --hard "$before"
frontend_checks() { echo frontend-ran; }
# Green checks push it: the full checks ran although the ticket contains HEAD.
if ! out=$(run_merge --fixes-red ticket/fix 'Fix'); then echo "FAIL: --fixes-red with green checks failed: $out"; fail=1; fi
[[ "$out" == *repo-ran*backend-ran*frontend-ran* ]] || { echo "FAIL: --fixes-red must run the full checks: $out"; fail=1; }
grep -q 'skipping the checks' <<<"$out" && { echo "FAIL: --fixes-red skipped the checks: $out"; fail=1; }
check "fixes-red: pushed" "$(remote_head)" "$(git -C "$scratch/work" rev-parse HEAD)"
check "fixes-red: the fix merged" "$(git -C "$scratch/work" log -1 --format=%s)" "Merge ticket/fix: Fix"
ci_runs() { :; }

# A ticket that changes merge-ticket.sh itself (based on ticket/ok, so it lacks HEAD and the checks
# are due): this copy was read before the merge, so the checks and the push are handed to the merged
# copy.
(cd "$scratch/seed" && g switch -q --detach ticket/ok \
  && g switch -qc ticket/self && mkdir -p scripts && echo new > scripts/merge-ticket.sh \
  && g add . && g commit -qm self && g push -q origin ticket/self)
run_merged_copy() { echo "merged-copy-ran on $1"; }
if ! out=$(run_merge ticket/self 'Self'); then echo "FAIL: self merge failed: $out"; fail=1; fi
grep -q 'merged-copy-ran on integration/x' <<<"$out" || { echo "FAIL: the merged copy must run the checks: $out"; fail=1; }
grep -q backend-ran <<<"$out" && { echo "FAIL: the old copy ran the checks: $out"; fail=1; }
check "self: push left to the merged copy" "$(remote_head)" "$(git -C "$scratch/work" rev-parse HEAD^1)"
g -C "$scratch/work" reset -q --hard "$(remote_head)"

# Two tickets in one call: both merge in order, then the checks run once and one push carries both.
# ticket/two-a contains HEAD but ticket/two-b doesn't, so the checks are still due.
(cd "$scratch/seed" && g fetch -q origin && g switch -q --detach origin/integration/x \
  && g switch -qc ticket/two-a && echo a > two-a.txt && g add . && g commit -qm two-a && g push -q origin ticket/two-a \
  && g switch -q --detach origin/integration/x~1 \
  && g switch -qc ticket/two-b && echo b > two-b.txt && g add . && g commit -qm two-b && g push -q origin ticket/two-b)
if ! out=$(run_merge ticket/two-a 'Two A' ticket/two-b 'Two B'); then echo "FAIL: two-ticket merge failed: $out"; fail=1; fi
check "two: checks ran once" "$(grep -c backend-ran <<<"$out")" 1
check "two: one push" "$(grep -c 'merge-ticket: pushed' <<<"$out")" 1
check "two: pushed" "$(remote_head)" "$(git -C "$scratch/work" rev-parse HEAD)"
check "two: merged in order" "$(git -C "$scratch/work" log -2 --format=%s)" "Merge ticket/two-b: Two B
Merge ticket/two-a: Two A"

# A conflict on the second ticket aborts that merge and stops: the first stays committed, unpushed.
before=$(remote_head)
(cd "$scratch/seed" && g fetch -q origin && g switch -q --detach origin/integration/x \
  && g switch -qc ticket/two-c && echo c > two-c.txt && g add . && g commit -qm two-c && g push -q origin ticket/two-c)
if out=$(run_merge ticket/two-c 'Two C' ticket/clash 'Clash'); then echo "FAIL: a second-ticket conflict must fail"; fail=1; fi
grep -q 'shared.txt' <<<"$out" || { echo "FAIL: conflict must list shared.txt: $out"; fail=1; }
grep -q backend-ran <<<"$out" && { echo "FAIL: checks ran after a conflict: $out"; fail=1; }
check "two-conflict: clean tree" "$(git -C "$scratch/work" status --porcelain)" ""
check "two-conflict: first merge kept" "$(git -C "$scratch/work" log -1 --format=%s)" "Merge ticket/two-c: Two C"
check "two-conflict: not pushed" "$(remote_head)" "$before"
g -C "$scratch/work" reset -q --hard "$before"

# A ticket with a commit subject over 72 characters (committed with --no-verify, which skips the
# commit-msg hook) is refused before its merge: it names the commit and nothing runs or is pushed.
before=$(remote_head)
(cd "$scratch/seed" && g fetch -q origin && g switch -q --detach origin/integration/x \
  && g switch -qc ticket/long && echo long > long.txt && g add . \
  && g commit -qm "fix: $(printf 'z%.0s' $(seq 70))" && g push -q origin ticket/long)
if out=$(run_merge ticket/long 'Long'); then echo "FAIL: a long subject must refuse the merge"; fail=1; fi
grep -q "$(git -C "$scratch/seed" rev-parse --short ticket/long) has a 75-character subject" <<<"$out" \
  || { echo "FAIL: must name the long commit: $out"; fail=1; }
check "long subject: HEAD unchanged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
check "long subject: not pushed" "$(remote_head)" "$before"
[[ "$out" == *-ran* ]] && { echo "FAIL: checks ran on a refused ticket: $out"; fail=1; }

# An integration branch outside spec/ and integration/: the warning comes first, then the merge,
# checks and push go ahead as usual.
g -C "$scratch/work" switch -qc audit-2026-11
(cd "$scratch/seed" && g fetch -q origin && g switch -q --detach origin/integration/x \
  && g switch -qc ticket/audit && echo audit > audit.txt && g add . && g commit -qm audit && g push -q origin ticket/audit)
if ! out=$(run_merge ticket/audit 'Audit'); then echo "FAIL: merge on an unprefixed branch failed: $out"; fail=1; fi
check "unprefixed: warning first" "$(head -1 <<<"$out")" \
  "merge-ticket: WARNING: CI doesn't run on pushes to audit-2026-11 (only spec/** and integration/**),"
[[ "$out" == *backend-ran*frontend-ran* ]] || { echo "FAIL: unprefixed: checks not run: $out"; fail=1; }
check "unprefixed: pushed" "$(git -C "$scratch/origin.git" rev-parse audit-2026-11)" "$(git -C "$scratch/work" rev-parse HEAD)"
g -C "$scratch/work" switch -q integration/x

# --- --log: the merge log line and the PR body, only once the merge's own push landed -----------

# scripts/integration-pr-body.sh is stubbed: it logs its arguments. The state directory has the batch's tickets.
state=$scratch/state
mkdir -p "$state/tickets"
: > "$state/tickets/70.json"; : > "$state/tickets/71.json"
run_pr_body() { echo "pr-body $*" >> "$scratch/pr-body.log"; }
log_ticket() {  # <branch> [<base>]: <branch> cut from <base> (default the tip), one commit, on origin
  (cd "$scratch/seed" && g fetch -q origin && g switch -q --detach "${2:-origin/integration/x}" \
    && g switch -qc "$1" && echo "$1" > "${1//\//-}.txt" && g add . && g commit -qm "$1" && g push -q origin "$1")
}
# Logged on success: the line in integration-pr-body.sh's format, then the body for the branch.
log_ticket ticket/71-logged
if ! out=$(run_merge --log "$state" 'Did the thing.' - ticket/71-logged 'Logged'); then echo "FAIL: --log merge failed: $out"; fail=1; fi
check "log: pushed" "$(remote_head)" "$(git -C "$scratch/work" rev-parse HEAD)"
check "log: the merge-log line" "$(cat "$state/merge-log.md")" "71|ticket/71-logged|Did the thing.|-"
check "log: the PR body rebuilt for the branch" "$(cat "$scratch/pr-body.log")" "pr-body integration/x $state 70 71"
# A review-fix branch is logged as review, after the earlier line, with --fixes-red too.
log_ticket ticket/review-batch-fixes
ci_runs() { echo "failure https://ci/runs/9"; }
if ! out=$(run_merge --fixes-red --log "$state" 'Review fixes.' 'check it live' ticket/review-batch-fixes 'Review'); then
  echo "FAIL: --fixes-red --log merge failed: $out"; fail=1
fi
ci_runs() { :; }
check "log: review line appended" "$(cat "$state/merge-log.md")" "71|ticket/71-logged|Did the thing.|-
review|ticket/review-batch-fixes|Review fixes.|check it live"
rm -f "$scratch/pr-body.log"
logged=$(cat "$state/merge-log.md")

# Nothing on a refusal: a red tip, a field holding |, a branch with no ticket number, two branches.
log_ticket ticket/70-later
before=$(remote_head)
ci_runs() { echo "failure https://ci/runs/10"; }
if out=$(run_merge --log "$state" 'Later.' - ticket/70-later 'Later'); then echo "FAIL: --log onto a red tip must fail"; fail=1; fi
ci_runs() { :; }
status=0
out=$(run_merge --log "$state" 'a|b' - ticket/70-later 'Later') || status=$?
check "log: a | in a field is refused" "$status:$(grep -c 'cannot contain |' <<<"$out")" "2:1"
status=0
out=$(run_merge --log "$state" 'Audit.' - ticket/audit 'Audit') || status=$?
check "log: a branch with no ticket number is refused" "$status:$(grep -c 'ticket/<n>-' <<<"$out")" "2:1"
status=0
out=$(run_merge --log "$state" 'Two.' - ticket/70-later 'Later' ticket/71-logged 'Logged') || status=$?
check "log: two branches are refused" "$status:$(grep -c 'one branch' <<<"$out")" "2:1"
check "log, refused: nothing merged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
check "log, refused: merge log unchanged" "$(cat "$state/merge-log.md")" "$logged"
[[ -e "$scratch/pr-body.log" ]] && { echo "FAIL: the PR body was rebuilt after a refusal"; fail=1; }

# Nothing on a failed check: ticket/70-later lacks the tip once the tip moves, so the checks run.
log_ticket ticket/70-mover
run_merge ticket/70-mover 'Mover' >/dev/null || { echo "FAIL: setup merge failed"; fail=1; }
before=$(remote_head)
frontend_checks() { echo frontend-ran; return 1; }
if out=$(run_merge --log "$state" 'Later.' - ticket/70-later 'Later'); then echo "FAIL: a failing check must fail with --log"; fail=1; fi
frontend_checks() { echo frontend-ran; }
check "log, failed check: not pushed" "$(remote_head)" "$before"
check "log, failed check: merge log unchanged" "$(cat "$state/merge-log.md")" "$logged"
[[ -e "$scratch/pr-body.log" ]] && { echo "FAIL: the PR body was rebuilt after a failed check"; fail=1; }
g -C "$scratch/work" reset -q --hard "$before"

# --- a push GitHub rejects once is retried once, after a pause ----------------------------------

# fail_pushes <n>: the next <n> `git push`es fail as GitHub's "! [remote rejected] … (failed)" did in
# #469, through a git function that hands every other call on; fail_pushes 0 removes the function, which
# would otherwise be what a later stub's `command -v git` finds. The pause is 0 here.
export MERGE_TICKET_PUSH_PAUSE=0
push_fails="$scratch/push-fails"
fail_pushes() {
  if (( $1 == 0 )); then unset -f git; rm -f "$push_fails"; return; fi
  echo "$1" > "$push_fails"
  git() {
    local left
    left=$(cat "$push_fails" 2>/dev/null || echo 0)
    if [[ "${1:-}" == push ]] && (( left > 0 )); then
      echo $(( left - 1 )) > "$push_fails"
      echo " ! [remote rejected] HEAD -> x (failed)" >&2
      return 1
    fi
    command git "$@"
  }
}
retry_ticket() {  # <name>: ticket/<name> cut from the tip, on origin
  (cd "$scratch/seed" && g fetch -q origin && g switch -q --detach origin/integration/x \
    && g switch -qc "ticket/$1" && echo "$1" > "$1.txt" && g add . && g commit -qm "$1" && g push -q origin "ticket/$1")
}
# push_fails <n> <push> <merge-ticket args>...: runs the merge with the next <n> (1 or 2) pushes
# rejected and checks what every retried push shares: one retry line; failing once, the merge goes
# on and the integration branch is pushed; failing twice, the merge fails. <push> names the push
# in the messages; $out keeps the output for the caller's own checks. The rejections are reset after.
push_fails() {
  local n=$1 push=$2 times=once
  shift 2
  (( n == 2 )) && times=twice
  fail_pushes "$n"
  if out=$(run_merge "$@"); then
    (( n == 1 )) || { echo "FAIL: a $push that fails twice must fail: $out"; fail=1; }
  else
    (( n == 2 )) || { echo "FAIL: a $push that fails once must be retried: $out"; fail=1; }
  fi
  fail_pushes 0
  check "$push fails $times: one retry line" "$(grep -c 'retrying once' <<<"$out")" 1
  if (( n == 1 )); then
    check "$push fails once: integration pushed" "$(remote_head)" "$(git -C "$scratch/work" rev-parse HEAD)"
  fi
}

retry_ticket retry-once
push_fails 1 push ticket/retry-once 'Retry once'

retry_ticket retry-twice
before=$(remote_head)
push_fails 2 push ticket/retry-twice 'Retry twice'
grep -q 'merge-ticket: pushed' <<<"$out" && { echo "FAIL: push fails twice: must not say pushed: $out"; fail=1; }
check "push fails twice: not pushed" "$(remote_head)" "$before"
check "push fails twice: merge commit kept" "$(git -C "$scratch/work" log -1 --format=%s)" "Merge ticket/retry-twice: Retry twice"
g -C "$scratch/work" reset -q --hard "$before"

# --- --refresh: a ticket that reported one merge late is brought up to the tip first -------------

# The ticket branch's own pre-commit hook is what --refresh runs: this stub logs the paths it was
# given, whether the Gradle tests were skipped and whether it may npm ci, and fails when HOOK_FAIL
# is set.
hook_log="$scratch/hook.log"
stub_hook() {
  mkdir -p .githooks
  cat > .githooks/pre-commit <<'HOOK'
#!/usr/bin/env bash
echo "hook skip=${CODEBITE_SKIP_TESTS:-} npm_ci=${CODEBITE_HOOK_NPM_CI:-} paths=$(tr '\n' ' ' <<<"$CODEBITE_HOOK_PATHS")" >> "$HOOK_LOG"
[[ -z "${HOOK_FAIL:-}" ]]
HOOK
  chmod +x .githooks/pre-commit
}
export HOOK_LOG="$hook_log"
# A ticket cut from the tip, then the tip moves on by one merge (ticket/mover).
late_ticket() {  # <name>: ticket/<name> one merge behind integration/x, local in seed and on origin
  (cd "$scratch/seed" && g fetch -q origin && g switch -q --detach origin/integration/x \
    && g switch -qc "ticket/$1" && stub_hook && mkdir -p scripts && echo "$1" > "scripts/$1.sh" && g add . \
    && g commit -qm "$1" && g push -q origin "ticket/$1" \
    && g switch -q --detach origin/integration/x && g switch -qc "ticket/$1-mover" \
    && echo "$1" > "$1-mover.txt" && g add . && g commit -qm mover && g push -q origin "ticket/$1-mover")
  run_merge "ticket/$1-mover" 'Mover' >"$scratch/setup.out" 2>&1 || { echo "FAIL: setup merge for $1 failed: $(cat "$scratch/setup.out")"; fail=1; }
}

# The ticket's branch has no worktree (seed is detached on another commit): a temporary one is used,
# and both origin's branch and the integration branch end up pushed, with no Gradle or full checks.
late_ticket late
(cd "$scratch/seed" && g switch -q --detach)
tip=$(remote_head)
if ! out=$(run_merge --refresh ticket/late 'Late'); then echo "FAIL: --refresh merge failed: $out"; fail=1; fi
[[ "$out" == *-ran* ]] && { echo "FAIL: --refresh ran the full checks: $out"; fail=1; }
grep -q 'ticket/late already contains integration/x; skipping the checks' <<<"$out" \
  || { echo "FAIL: --refresh must reach the skip: $out"; fail=1; }
check "refresh: path-scoped checks, Gradle skipped" "$(cat "$hook_log")" \
  "hook skip=1 npm_ci=1 paths=.githooks/pre-commit scripts/late.sh "
check "refresh: integration pushed" "$(remote_head)" "$(git -C "$scratch/work" rev-parse HEAD)"
check "refresh: merge commit" "$(git -C "$scratch/work" log -1 --format=%s)" "Merge ticket/late: Late"
check "refresh: the ticket's own merge of the tip" "$(git -C "$scratch/work" log -1 --format=%B HEAD^2 | sed "/^$/d")" \
  "Merge integration/x into ticket/late
Co-Authored-By: Claude <noreply@anthropic.com>"
check "refresh: ticket branch on origin contains the old tip" \
  "$(git -C "$scratch/origin.git" merge-base --is-ancestor "$tip" ticket/late && echo yes || echo no)" yes
check "refresh: merged tree is the ticket's own" "$(git -C "$scratch/work" rev-parse 'HEAD^{tree}')" \
  "$(git -C "$scratch/origin.git" rev-parse 'ticket/late^{tree}')"
check "refresh: temporary worktree removed" "$(git -C "$scratch/work" worktree list | wc -l | tr -d ' ')" 1
rm -f "$hook_log"

# The push of the refreshed ticket branch is retried once too: failing twice it stops with today's
# refusal and nothing merged; failing once it goes on to the merge and both pushes.
late_ticket pushy
(cd "$scratch/seed" && g switch -q --detach)
before=$(remote_head); pushy_before=$(git -C "$scratch/origin.git" rev-parse ticket/pushy)
push_fails 2 'ticket push' --refresh ticket/pushy 'Pushy'
grep -q 'could not push the checked ticket/pushy' <<<"$out" || { echo "FAIL: ticket push fails twice: must refuse as before: $out"; fail=1; }
check "ticket push fails twice: nothing merged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
check "ticket push fails twice: ticket branch unmoved" "$(git -C "$scratch/origin.git" rev-parse ticket/pushy)" "$pushy_before"
push_fails 1 'ticket push' --refresh ticket/pushy 'Pushy'
check "ticket push fails once: ticket branch pushed" "$(git -C "$scratch/origin.git" rev-parse ticket/pushy)" \
  "$(git -C "$scratch/work" rev-parse HEAD^2)"
rm -f "$hook_log"

# Without --refresh the same late ticket takes the full checks, and its branch is left alone.
late_ticket plain
plain_before=$(git -C "$scratch/origin.git" rev-parse ticket/plain)
if ! out=$(run_merge ticket/plain 'Plain'); then echo "FAIL: plain late merge failed: $out"; fail=1; fi
[[ "$out" == *repo-ran*backend-ran*frontend-ran* ]] || { echo "FAIL: plain late merge must run the checks: $out"; fail=1; }
check "no refresh: ticket branch untouched" "$(git -C "$scratch/origin.git" rev-parse ticket/plain)" "$plain_before"
[[ -e "$hook_log" ]] && { echo "FAIL: the hook ran without --refresh"; fail=1; }

# The ticket's branch is checked out in a worktree (a local branch, never pushed): the tip is merged
# there, and a failing path-scoped check stops with the integration branch unmerged and unpushed.
late_ticket held
g -C "$scratch/origin.git" update-ref -d refs/heads/ticket/held
g -C "$scratch/work" fetch -q --prune origin
g -C "$scratch/work" worktree add -q "$scratch/held" -b ticket/held "$(git -C "$scratch/seed" rev-parse ticket/held)"
before=$(remote_head)
if out=$(HOOK_FAIL=1 run_merge --refresh ticket/held 'Held'); then echo "FAIL: a failing path-scoped check must fail"; fail=1; fi
grep -q 'path-scoped checks failed' <<<"$out" || { echo "FAIL: must name the path-scoped checks: $out"; fail=1; }
check "refresh red: integration unmerged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
check "refresh red: not pushed" "$(remote_head)" "$before"
check "refresh red: ticket worktree holds the tip" \
  "$(git -C "$scratch/held" merge-base --is-ancestor "$before" HEAD && echo yes || echo no)" yes
# Rerun with nothing fixed: the refresh merge is still on the branch, which now contains the tip, and
# the checks run again all the same, so the failure stays a failure and nothing is pushed.
held_tip=$(git -C "$scratch/held" rev-parse HEAD)
rm -f "$hook_log"
if out=$(HOOK_FAIL=1 run_merge --refresh ticket/held 'Held'); then echo "FAIL: a rerun with nothing fixed must fail again: $out"; fail=1; fi
grep -q 'path-scoped checks failed' <<<"$out" || { echo "FAIL: the rerun must name the path-scoped checks: $out"; fail=1; }
check "refresh red rerun: integration unmerged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
check "refresh red rerun: not pushed" "$(remote_head)" "$before"
check "refresh red rerun: ticket branch not merged into twice" "$(git -C "$scratch/held" rev-parse HEAD)" "$held_tip"
# Rerun once the fix is committed in that worktree: the checks run over the ticket's paths and pass.
(cd "$scratch/held" && echo fixed > scripts/held-fix.sh && g add . && g commit -qm fix)
rm -f "$hook_log"
if ! out=$(run_merge --refresh ticket/held 'Held'); then echo "FAIL: rerun after a fixed check failed: $out"; fail=1; fi
check "refresh rerun: the checks run over the ticket's paths" "$(cat "$hook_log" 2>/dev/null)" \
  "hook skip=1 npm_ci=1 paths=scripts/held-fix.sh scripts/held.sh "
[[ "$out" == *-ran* ]] && { echo "FAIL: the rerun ran the full checks: $out"; fail=1; }
check "refresh rerun: pushed" "$(remote_head)" "$(git -C "$scratch/work" rev-parse HEAD)"
check "refresh rerun: the fix is merged" "$(git -C "$scratch/work" rev-parse HEAD^2)" "$(git -C "$scratch/held" rev-parse HEAD)"

# The same when origin has the ticket branch too: after the failure the worktree's branch is ahead of
# origin's by the refresh merge and the fix, and the rerun the advice asks for takes it and pushes it.
late_ticket both
g -C "$scratch/work" fetch -q origin
g -C "$scratch/work" worktree add -q "$scratch/both" -b ticket/both origin/ticket/both
before=$(remote_head)
if out=$(HOOK_FAIL=1 run_merge --refresh ticket/both 'Both'); then echo "FAIL: a failing path-scoped check must fail (branch on origin)"; fail=1; fi
grep -q "Fix it in .*/both, commit, and run this again" <<<"$out" || { echo "FAIL: must say where to fix it: $out"; fail=1; }
check "refresh red, on origin: origin's ticket branch unmoved" "$(git -C "$scratch/origin.git" rev-parse ticket/both)" \
  "$(git -C "$scratch/seed" rev-parse ticket/both)"
(cd "$scratch/both" && echo fixed > scripts/both-fix.sh && g add . && g commit -qm fix)
if ! out=$(run_merge --refresh ticket/both 'Both'); then echo "FAIL: the advised rerun failed with the branch on origin: $out"; fail=1; fi
check "refresh rerun, on origin: integration pushed" "$(remote_head)" "$(git -C "$scratch/work" rev-parse HEAD)"
check "refresh rerun, on origin: the fix is merged" "$(git -C "$scratch/work" rev-parse HEAD^2)" "$(git -C "$scratch/both" rev-parse HEAD)"
check "refresh rerun, on origin: ticket branch pushed" "$(git -C "$scratch/origin.git" rev-parse ticket/both)" \
  "$(git -C "$scratch/both" rev-parse HEAD)"
rm -f "$hook_log"

# A step of the refresh that fails is named for what it was, never reported as a conflict: a git
# ahead on PATH fails the call whose arguments hold $GIT_FAIL and hands every other one on.
mkdir "$scratch/bin"
cat > "$scratch/bin/git" <<GIT
#!/usr/bin/env bash
if [[ -n "\${GIT_FAIL:-}" && "\$*" == *"\$GIT_FAIL"* ]]; then echo "git: stubbed failure of \$GIT_FAIL" >&2; exit 1; fi
exec "$(command -v git)" "\$@"
GIT
chmod +x "$scratch/bin/git"
late_ticket steps
(cd "$scratch/seed" && g switch -q --detach)
before=$(remote_head); steps_before=$(git -C "$scratch/origin.git" rev-parse ticket/steps)
if out=$(PATH="$scratch/bin:$PATH" GIT_FAIL='worktree add' run_merge --refresh ticket/steps 'Steps'); then echo "FAIL: a failed worktree add must fail"; fail=1; fi
grep -q 'could not add a temporary worktree' <<<"$out" || { echo "FAIL: must name the failed worktree add: $out"; fail=1; }
grep -q 'conflicts with' <<<"$out" && { echo "FAIL: a failed worktree add reported as a conflict: $out"; fail=1; }
check "worktree add failed: integration unmerged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
[[ -e "$hook_log" ]] && { echo "FAIL: checks ran after a failed worktree add"; fail=1; }
if out=$(PATH="$scratch/bin:$PATH" GIT_FAIL='worktree remove' run_merge --refresh ticket/steps 'Steps'); then echo "FAIL: a failed worktree remove must fail"; fail=1; fi
grep -q 'could not remove the temporary worktree' <<<"$out" || { echo "FAIL: must name the failed worktree remove: $out"; fail=1; }
check "worktree remove failed: integration unmerged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
check "worktree remove failed: not pushed" "$(remote_head)" "$before"
check "worktree remove failed: ticket branch unmoved" "$(git -C "$scratch/origin.git" rev-parse ticket/steps)" "$steps_before"
left=$(git -C "$scratch/work" worktree list --porcelain | awk '/^worktree .*\/refresh$/{print substr($0, 10)}')
[[ -n "$left" ]] && { g -C "$scratch/work" worktree remove --force "$left"; rm -rf "$(dirname "$left")"; }
rm -f "$hook_log"

# A dirty ticket worktree is refused before anything moves.
late_ticket dirty
g -C "$scratch/origin.git" update-ref -d refs/heads/ticket/dirty
g -C "$scratch/work" fetch -q --prune origin
g -C "$scratch/work" worktree add -q "$scratch/dirty" -b ticket/dirty "$(git -C "$scratch/seed" rev-parse ticket/dirty)"
echo wip > "$scratch/dirty/wip.txt"
before=$(remote_head); dirty_before=$(git -C "$scratch/dirty" rev-parse HEAD)
if out=$(run_merge --refresh ticket/dirty 'Dirty'); then echo "FAIL: a dirty ticket worktree must fail"; fail=1; fi
grep -q 'refusing to refresh ticket/dirty: uncommitted changes in .*/dirty$' <<<"$out" || { echo "FAIL: must name the dirty worktree: $out"; fail=1; }
check "refresh dirty: ticket unmoved" "$(git -C "$scratch/dirty" rev-parse HEAD)" "$dirty_before"
check "refresh dirty: integration unmerged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"

# A conflict while refreshing (ticket/clash against the tip's shared.txt) stops before anything is
# merged into the integration branch, naming the files, and leaves the ticket branch as it was.
clash_before=$(git -C "$scratch/origin.git" rev-parse ticket/clash)
rm -f "$hook_log"
if out=$(run_merge --refresh ticket/clash 'Clash'); then echo "FAIL: a refresh conflict must fail"; fail=1; fi
grep -q 'integration/x conflicts with ticket/clash' <<<"$out" || { echo "FAIL: must say the refresh conflicted: $out"; fail=1; }
grep -qx '  shared.txt' <<<"$out" || { echo "FAIL: refresh conflict must list shared.txt: $out"; fail=1; }
check "refresh conflict: integration unmerged" "$(git -C "$scratch/work" rev-parse HEAD)" "$before"
check "refresh conflict: not pushed" "$(remote_head)" "$before"
check "refresh conflict: ticket branch unmoved" "$(git -C "$scratch/origin.git" rev-parse ticket/clash)" "$clash_before"
check "refresh conflict: clean tree" "$(git -C "$scratch/work" status --porcelain)" ""
[[ -e "$hook_log" ]] && { echo "FAIL: checks ran after a refresh conflict"; fail=1; }
check "refresh conflict: temporary worktree removed" "$(git -C "$scratch/work" worktree list | wc -l | tr -d ' ')" 4

# --- the pre-commit hook takes its paths from CODEBITE_HOOK_PATHS when set (what --refresh passes) ---

# The real scripts/check-shell.sh lists the scratch repo's shell files: tools/new.sh is one that
# nothing else names, outside scripts/.
hk=$(mktemp -d)
mkdir -p "$hk/bin" "$hk/scripts" "$hk/frontend/node_modules" "$hk/tools"  # node_modules: the hook refuses a frontend without it
git -C "$hk" init -q -b ticket/x
for tool in python3 npm shellcheck; do
  printf '#!/usr/bin/env bash\necho "%s $*" >> "$TOOL_LOG"\n' "$tool" > "$hk/bin/$tool"
done
printf '#!/usr/bin/env bash\necho "script-tests" >> "$TOOL_LOG"\n' > "$hk/scripts/run-script-tests.sh"
printf '#!/usr/bin/env bash\necho "portability" >> "$TOOL_LOG"\n' > "$hk/scripts/check-script-portability.sh"
printf '#!/usr/bin/env bash\necho "gradle $*" >> "$TOOL_LOG"\n' > "$hk/scripts/gradle-test.sh"
cp "$(dirname "$script")/check-shell.sh" "$(dirname "$script")/frontend-deps.sh" "$hk/scripts/"
echo 'echo publish' > "$hk/frontend/publish.sh"
echo 'echo new' > "$hk/tools/new.sh"
chmod +x "$hk"/bin/* "$hk"/scripts/*.sh
git -C "$hk" add scripts frontend tools
shellcheck_args() { awk '$1 == "shellcheck"' "$1" 2>/dev/null; }  # <log>: the fake shellcheck's lines
real_hook="$(dirname "$script")/../.githooks/pre-commit"
hook_tools() {  # <paths>: the tools the real hook calls for them, Gradle tests skipped
  rm -f "$hk/log"
  (cd "$hk" && PATH="$hk/bin:$PATH" TOOL_LOG="$hk/log" CODEBITE_SKIP_TESTS=1 CODEBITE_HOOK_PATHS="$1" \
    bash "$real_hook" >/dev/null 2>&1) || { echo "FAIL: the hook failed for '$1'"; fail=1; }
  cut -d' ' -f1 "$hk/log" | sort -u | tr '\n' ' '
}
check "hook: docs only" "$(hook_tools docs/a.md)" "python3 "
check "hook: scripts" "$(hook_tools 'scripts/a.sh
backend/src/A.java')" "portability python3 script-tests shellcheck "
check "hook: frontend" "$(hook_tools frontend/src/a.ts)" "npm python3 "
# frontend/publish.sh is a script the deploy runs, tested by scripts/frontend-publish.test.sh.
check "hook: frontend/publish.sh" "$(hook_tools frontend/publish.sh)" "npm portability python3 script-tests shellcheck "
grep -q 'frontend/publish\.sh' <<<"$(shellcheck_args "$hk/log")" || { echo "FAIL: the hook's shellcheck must cover frontend/publish.sh"; fail=1; }
# A shell file outside scripts/ that no list names: shellcheck and the script tests run, over it too.
check "hook: tools/new.sh" "$(hook_tools tools/new.sh)" "portability python3 script-tests shellcheck "
grep -q 'tools/new\.sh' <<<"$(shellcheck_args "$hk/log")" || { echo "FAIL: the hook's shellcheck must cover tools/new.sh"; fail=1; }
# The full checks' shellcheck covers them too.
chk=$hk/checks
mkdir -p "$chk/scripts" "$chk/bin" "$chk/frontend" "$chk/tools"
git -C "$chk" init -q
cp "$hk/bin/shellcheck" "$chk/bin/"
printf '#!/usr/bin/env bash\n' > "$chk/bin/python3"
cp "$chk/bin/python3" "$chk/scripts/run-script-tests.sh"
cp "$(dirname "$script")/check-shell.sh" "$chk/scripts/"
cp "$hk/frontend/publish.sh" "$chk/frontend/"
cp "$hk/tools/new.sh" "$chk/tools/"
chmod +x "$chk"/bin/* "$chk"/scripts/*.sh
git -C "$chk" add scripts frontend tools
# shellcheck source=SCRIPTDIR/merge-ticket.sh
(source "$script" && cd "$chk" && PATH="$chk/bin:$PATH" TOOL_LOG="$chk/log" repo_checks) \
  || { echo "FAIL: repo_checks failed under stubs"; fail=1; }
grep -q 'frontend/publish\.sh' <<<"$(shellcheck_args "$chk/log")" || { echo "FAIL: repo_checks' shellcheck must cover frontend/publish.sh"; fail=1; }
grep -q 'tools/new\.sh' <<<"$(shellcheck_args "$chk/log")" || { echo "FAIL: repo_checks' shellcheck must cover tools/new.sh"; fail=1; }
rm -rf "$hk"

echo dirt > "$scratch/work/dirt.txt"
if out=$(run_merge ticket/clash 'Clash'); then echo "FAIL: a dirty tree must fail"; fail=1; fi
grep -q 'dirty tree' <<<"$out" || { echo "FAIL: must say dirty tree: $out"; fail=1; }

(( fail )) && exit 1
echo "PASS: merge-ticket.sh refuses, aborts on conflicts, pushes only when green or CI-checked"
