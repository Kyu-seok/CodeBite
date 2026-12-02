#!/usr/bin/env bash
# Checks scripts/run-script-tests.sh in a scratch directory holding a copy of it and two stub tests:
# each test runs with CODEBITE_HOOK_*, CODEBITE_SKIP_TESTS and every GIT_* variable unset (a hook that
# runs the script tests, as merge-ticket.sh --refresh does, set them for its own repository), other
# variables kept, near misses of those names (CODEBITE_SKIP_TESTS_X, CODEBITE_HOOKX, MY_GIT_DIR, GITHUB_X)
# among them; a failing test is named and fails the run after the others have run.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
mkdir -p "$dir/scripts"
cp "$here/run-script-tests.sh" "$dir/scripts/"
cat > "$dir/scripts/env.test.sh" <<'TEST'
#!/usr/bin/env bash
env | LC_ALL=C sort > "$ENV_LOG"
TEST
cat > "$dir/scripts/red.test.sh" <<'TEST'
#!/usr/bin/env bash
[[ -z "${RED:-}" ]]
TEST
chmod +x "$dir/scripts/"*.sh

fail=0
status=0
out=$(ENV_LOG="$dir/env" CODEBITE_HOOK_PATHS=scripts/x.sh CODEBITE_HOOK_NPM_CI=1 CODEBITE_SKIP_TESTS=1 \
  GIT_DIR=/nowhere GIT_INDEX_FILE=/nowhere/index CODEBITE_KEEP=kept \
  CODEBITE_SKIP_TESTS_X=kept CODEBITE_HOOKX=kept MY_GIT_DIR=kept GITHUB_X=kept "$dir/scripts/run-script-tests.sh" 2>&1) || status=$?
[[ $status == 0 ]] || { echo "FAIL: the run failed with the hook's variables set: $out"; fail=1; }
for var in CODEBITE_HOOK_PATHS CODEBITE_HOOK_NPM_CI CODEBITE_SKIP_TESTS GIT_DIR GIT_INDEX_FILE; do
  if /usr/bin/grep -q "^$var=" "$dir/env"; then echo "FAIL: a test saw $var"; fail=1; fi
done
# Near misses of the unset patterns stay.
for var in CODEBITE_KEEP CODEBITE_SKIP_TESTS_X CODEBITE_HOOKX MY_GIT_DIR GITHUB_X; do
  /usr/bin/grep -qx "$var=kept" "$dir/env" || { echo "FAIL: a test lost $var"; fail=1; }
done
/usr/bin/grep -q '^PATH=' "$dir/env" || { echo "FAIL: a test lost PATH"; fail=1; }

status=0
out=$(ENV_LOG="$dir/env" RED=1 "$dir/scripts/run-script-tests.sh" 2>&1) || status=$?
[[ $status == 1 ]] || { echo "FAIL: a failing test must fail the run (exit $status)"; fail=1; }
[[ $out == *"== scripts/env.test.sh"*"== scripts/red.test.sh"*"run-script-tests: failed: scripts/red.test.sh"* ]] \
  || { echo "FAIL: the failing test must be named after every test ran: $out"; fail=1; }

(( fail )) && exit 1
echo "PASS: run-script-tests.sh runs each test without the hook's variables and names a failure"
