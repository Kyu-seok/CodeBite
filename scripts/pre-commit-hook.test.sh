#!/usr/bin/env bash
# Tests for .githooks/pre-commit's frontend block: a worktree without frontend/node_modules gets one
# line naming npm ci and no npm run, unless CODEBITE_HOOK_NPM_CI=1 asks for npm ci first; with
# node_modules, lint and tests run as before. The hook runs in a scratch repo whose other checks are
# no-op stubs, with the real scripts/frontend-deps.sh and a stub npm that logs its arguments.
set -uo pipefail
# Run by a hook (merge-ticket.sh --refresh runs one), this test inherits its CODEBITE_HOOK_PATHS, which
# the scratch hook would check in place of its staged file, and maybe GIT_* pointing at that repository.
unset CODEBITE_HOOK_PATHS CODEBITE_SKIP_TESTS CODEBITE_HOOK_NPM_CI
while IFS= read -r var; do unset "$var"; done < <(compgen -e | grep '^GIT_')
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

(( fails == 0 ))
