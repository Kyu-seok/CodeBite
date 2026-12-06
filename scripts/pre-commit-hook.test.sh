#!/usr/bin/env bash
# Tests for .githooks/pre-commit's frontend block: a worktree without frontend/node_modules gets one
# line naming npm ci and no npm run, unless CODEBITE_HOOK_NPM_CI=1 asks for npm ci first; with
# node_modules, lint and tests run as before. The hook runs in a scratch repo whose other checks are
# no-op stubs, with the real scripts/frontend-deps.sh and a stub npm that logs its arguments.
set -uo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
fails=0
check() { local desc=$1; shift; if "$@"; then echo "ok: $desc"; else echo "FAIL: $desc"; fails=$((fails+1)); fi; }

repo=$tmp/repo
mkdir -p "$repo/.githooks" "$repo/scripts" "$repo/frontend/src" "$tmp/bin"
cp "$root/.githooks/pre-commit" "$repo/.githooks/pre-commit"
printf '' > "$repo/scripts/check-doc-references.py"
printf '' > "$repo/scripts/copy-walkthrough-kit.py"
printf '#!/usr/bin/env bash\n' > "$repo/scripts/check-shell.sh"; chmod +x "$repo/scripts/check-shell.sh"
cp "$root/scripts/frontend-deps.sh" "$repo/scripts/"
printf '#!/usr/bin/env bash\necho "npm $*" >> "%s"\n' "$tmp/npm.log" > "$tmp/bin/npm"; chmod +x "$tmp/bin/npm"
echo 'export {}' > "$repo/frontend/src/x.ts"
git -C "$repo" init -q -b ticket/x
git -C "$repo" add frontend/src/x.ts

run_hook() { # prints the hook's stderr to $tmp/err, returns its exit; $1 is CODEBITE_HOOK_NPM_CI
  rm -f "$tmp/npm.log"
  (cd "$repo" && PATH="$tmp/bin:$PATH" CODEBITE_HOOK_NPM_CI=${1:-} .githooks/pre-commit >"$tmp/out" 2>"$tmp/err")
}

run_hook; got=$?
check "without node_modules: exits non-zero" test "$got" -ne 0
check "without node_modules: one line on stderr" test "$(wc -l < "$tmp/err" | tr -d ' ')" = 1
check "without node_modules: names npm ci" grep -q 'npm ci' "$tmp/err"
check "without node_modules: names the worktree's frontend/" grep -qF "$repo/frontend" "$tmp/err"
check "without node_modules: never calls npm" test ! -e "$tmp/npm.log"

run_hook 1; got=$?
check "without node_modules, CODEBITE_HOOK_NPM_CI=1: exits 0" test "$got" -eq 0
check "without node_modules, CODEBITE_HOOK_NPM_CI=1: npm ci, then lint and tests" \
  test "$(cat "$tmp/npm.log" 2>/dev/null)" = "$(printf 'npm ci\nnpm run -s lint -- --max-warnings 0\nnpm test -s')"

mkdir "$repo/frontend/node_modules"
run_hook; got=$?
check "with node_modules: exits 0" test "$got" -eq 0
check "with node_modules: lint then tests" test "$(cat "$tmp/npm.log" 2>/dev/null)" = "$(printf 'npm run -s lint -- --max-warnings 0\nnpm test -s')"

# A changed Recall Set file runs scripts/check-recall-set.py on its slug: a broken set (exit 1) fails
# the commit, one it can't judge (exit 2: a toolchain or database missing) is a note, not a failure.
cat > "$repo/scripts/check-recall-set.py" <<PY
import os, sys
open("$tmp/recall.log", "a").write(" ".join(sys.argv[1:]) + "\n")
sys.exit(int(os.environ.get("FAKE_RECALL_EXIT", "0")))
PY
run_recall_hook() { # $1 the fake check's exit, then the paths the hook is run over
  local code=$1; shift
  rm -f "$tmp/recall.log"
  (cd "$repo" && CODEBITE_SKIP_TESTS=1 FAKE_RECALL_EXIT=$code CODEBITE_HOOK_PATHS="$(printf '%s\n' "$@")" \
    .githooks/pre-commit >"$tmp/out" 2>"$tmp/err")
}

run_recall_hook 0 common/src/main/resources/recall-sets/two-sum.json docs/x.md common/src/main/resources/recall-sets/valid-anagram.json; got=$?
check "recall sets: a passing check exits 0" test "$got" -eq 0
check "recall sets: checks each changed set by slug" test "$(cat "$tmp/recall.log" 2>/dev/null)" = "$(printf 'two-sum\nvalid-anagram')"

run_recall_hook 1 common/src/main/resources/recall-sets/two-sum.json; got=$?
check "recall sets: a broken set fails the commit" test "$got" -ne 0

run_recall_hook 2 common/src/main/resources/recall-sets/two-sum.json; got=$?
check "recall sets: a set not judged exits 0" test "$got" -eq 0
check "recall sets: a set not judged leaves a note" grep -q 'two-sum.*NOT JUDGED' "$tmp/out" "$tmp/err"

run_recall_hook 0 docs/x.md; got=$?
check "recall sets: no set changed, no check" test ! -e "$tmp/recall.log"

(( fails == 0 ))
