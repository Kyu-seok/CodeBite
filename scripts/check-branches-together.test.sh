#!/usr/bin/env bash
# Checks scripts/check-branches-together.sh without Gradle or npm: the usage line, which checks a
# merged diff's paths call for (by this checkout's pre-commit hook), and, in scratch repositories
# whose origin/master carries that hook and a fake scripts/merge-ticket.sh (each check logs where it
# ran; repo_checks fails when the tree has a file fail-repo), that two branches that merge cleanly
# exit 0 with the tested merge commit printed and the checks run in the temporary worktree; that a
# conflict exits 1 naming both branches and the files; that a failing check exits 1 naming it; that
# a merged hook with no --plan exits 2; that a branch missing on origin exits 2 before any worktree
# is made; and, every time, that the temporary worktree is gone and the calling checkout's HEAD and
# status are as they were.
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/check-branches-together.sh"
# shellcheck source=SCRIPTDIR/check-branches-together.sh
source "$script"

fail=0
check() { [[ "$2" == "$3" ]] || { echo "FAIL: $1: expected '$3', got '$2'"; fail=1; }; }
has() { [[ "$2" == *"$3"* ]] || { echo "FAIL: $1: expected to contain '$3', got '$2'"; fail=1; }; }

# --- the usage line ---------------------------------------------------------------------------

usage_out=$(bash "$script" only-one 2>&1) && { echo "FAIL: one branch must exit non-zero"; fail=1; }
check "usage" "$usage_out" "usage: scripts/check-branches-together.sh <branch> <branch> [<branch> ...]"

# --- which checks the merged diff's paths call for, by this checkout's pre-commit hook ----------

root=$(cd "$(dirname "$script")/.." && pwd)
check "docs only" "$(checks_for_paths "$root" 'docs/a.md')" "repo"
check "scripts" "$(checks_for_paths "$root" 'scripts/x.sh')" "repo"
check "backend source" "$(checks_for_paths "$root" 'backend/src/main/java/A.java')" "repo
backend"
check "common build file" "$(checks_for_paths "$root" 'common/build.gradle')" "repo
backend"
check "root settings" "$(checks_for_paths "$root" 'settings.gradle')" "repo
backend"
check "a Dockerfile runs no Gradle" "$(checks_for_paths "$root" 'worker/Dockerfile')" "repo"
check "frontend" "$(checks_for_paths "$root" 'frontend/src/a.ts')" "repo
frontend"
check "both" "$(checks_for_paths "$root" 'worker/src/A.java
frontend/package.json')" "repo
backend
frontend"

# --- the whole run, in scratch repositories ----------------------------------------------------

scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
export GIT_CONFIG_COUNT=3 GIT_CONFIG_KEY_0=user.name GIT_CONFIG_VALUE_0=t \
  GIT_CONFIG_KEY_1=user.email GIT_CONFIG_VALUE_1=t@t GIT_CONFIG_KEY_2=core.hooksPath GIT_CONFIG_VALUE_2=/dev/null
git init -q --bare --initial-branch=master "$scratch/origin.git"
git clone -q "$scratch/origin.git" "$scratch/seed" 2>/dev/null
(
  cd "$scratch/seed"
  git switch -qc master
  mkdir scripts .githooks
  cp "$root/.githooks/pre-commit" .githooks/
  cp "$root/scripts/check-shell.sh" scripts/
  cat > scripts/merge-ticket.sh <<'FAKE'
#!/usr/bin/env bash
repo_checks() { echo "repo $PWD" >> "$CBT_LOG"; [[ ! -e fail-repo ]]; }
backend_checks() { echo "backend $PWD" >> "$CBT_LOG"; }
frontend_checks() { echo "frontend $PWD" >> "$CBT_LOG"; }
FAKE
  echo base > shared.txt
  git add . && git commit -qm base && git push -q origin master
  branch() { git switch -q --detach origin/master 2>/dev/null || git switch -q --detach master; git switch -qc "$1"; }
  branch a && echo a > a.txt && git add . && git commit -qm a && git push -q origin a
  branch b && mkdir frontend && echo b > frontend/b.ts && git add . && git commit -qm b && git push -q origin b
  branch one && echo one > shared.txt && git commit -qam one && git push -q origin one
  branch two && echo two > shared.txt && git commit -qam two && git push -q origin two
  branch broken && echo x > fail-repo && git add . && git commit -qm broken && git push -q origin broken
  branch oldhook && printf '#!/usr/bin/env bash\necho ran >> "$CBT_LOG"\n' > .githooks/pre-commit \
    && git commit -qam oldhook && git push -q origin oldhook
) >/dev/null 2>&1
git clone -q "$scratch/origin.git" "$scratch/work"
echo dirty >> "$scratch/work/shared.txt"   # the caller's own uncommitted change, which must stay
mkdir "$scratch/tmp"

caller_state() { (cd "$scratch/work" && git rev-parse HEAD && git status --porcelain && git branch --show-current); }
before=$(caller_state)
log=$scratch/log
run() {
  : > "$log"
  (cd "$scratch/work" && TMPDIR="$scratch/tmp" CBT_LOG="$log" bash "$script" "$@") 2>&1
}
# Nothing left behind: one worktree (the caller's) and an empty temporary directory.
left_behind() {
  local what=$1
  check "$what: worktrees" "$(git -C "$scratch/work" worktree list --porcelain | grep -c '^worktree ')" 1
  check "$what: temporary directory" "$(ls -A "$scratch/tmp")" ""
  check "$what: calling checkout" "$(caller_state)" "$before"
}

# Two branches that merge cleanly: exit 0, the merge commit printed, the checks in the temporary
# worktree (repo always, frontend for b's frontend/ file, no Gradle).
status=0; out=$(run a b) || status=$?
check "clean: exit" "$status" 0
has "clean: tested commit" "$out" "check-branches-together: tested "
tested=$(sed -n 's/^check-branches-together: tested \([0-9a-f]*\)$/\1/p' <<<"$out")
check "clean: tested commit is a full sha" "${#tested}" 40
check "clean: it merges both" "$(git -C "$scratch/work" rev-list --count --merges "$tested" 2>/dev/null || echo missing)" 2
has "clean: one line per check" "$out" "  repo: passed
  frontend: passed"
check "clean: checks run" "$(cut -d' ' -f1 "$log" | tr '\n' ' ')" "repo frontend "
grep -q " $scratch/work\$" "$log" && { echo "FAIL: clean: a check ran in the calling checkout"; fail=1; }
grep -q "/merged\$" "$log" || { echo "FAIL: clean: the checks did not run in the temporary worktree: $(cat "$log")"; fail=1; }
left_behind clean

# Two branches that conflict: exit 1, both named with the file, no check run.
status=0; out=$(run a one two) || status=$?
check "conflict: exit" "$status" 1
has "conflict: names both branches" "$out" "origin/two conflicts with origin/one. Conflicting files:
  shared.txt"
check "conflict: no checks" "$(cat "$log")" ""
left_behind conflict

# A failing check: exit 1 naming it.
status=0; out=$(run a broken) || status=$?
check "failing check: exit" "$status" 1
has "failing check: line" "$out" "  repo: FAILED"
has "failing check: named" "$out" "check-branches-together: the repo checks failed"
left_behind "failing check"

# A merged hook from before --plan: exit 2 without running it or any check.
status=0; out=$(run a oldhook) || status=$?
check "old hook: exit" "$status" 2
has "old hook: message" "$out" "has no --plan to choose the checks by"
check "old hook: nothing ran" "$(cat "$log")" ""
left_behind "old hook"

# A branch missing on origin: exit 2, no worktree ever made.
status=0; out=$(run a nope) || status=$?
check "missing: exit" "$status" 2
check "missing: message" "$out" "check-branches-together: not on origin: nope; nothing checked"
left_behind missing

exit "$fail"
