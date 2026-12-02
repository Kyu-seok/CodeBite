#!/usr/bin/env bash
# Runs every script test: each scripts/*.test.sh, and each scripts/*.test.py under python3 -I.
# CI's scripts-check job and the pre-commit hook both call this, so a new test is picked up by its
# file name alone, with nothing to register. Runs them all, then exits 1 if any failed.
# Each test runs with CODEBITE_HOOK_*, CODEBITE_SKIP_TESTS and every GIT_* variable unset: run from a
# hook (merge-ticket.sh --refresh runs one), a test that runs the real hook in a scratch repository
# would otherwise check the outer hook's paths, or reach its repository, in place of its own (#470).
set -uo pipefail

cd "$(dirname "$0")/.." || exit 2
while IFS= read -r var; do
  [[ "$var" == CODEBITE_HOOK_* || "$var" == CODEBITE_SKIP_TESTS || "$var" == GIT_* ]] && unset "$var"
done < <(compgen -e)
failed=()
for t in scripts/*.test.sh scripts/*.test.py; do
  [[ -e "$t" ]] || continue
  echo "== $t"
  if [[ "$t" == *.py ]]; then python3 -I "$t"; else "$t"; fi || failed+=("$t")
done

if (( ${#failed[@]} )); then
  printf 'run-script-tests: failed: %s\n' "${failed[@]}" >&2
  exit 1
fi
echo "run-script-tests: all passed"
