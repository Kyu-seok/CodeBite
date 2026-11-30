#!/usr/bin/env bash
# Answers "do these branches merge together, and do the checks pass on the result":
#
#   scripts/check-branches-together.sh <branch> <branch> [<branch> ...]
#
# It fetches origin, makes a temporary detached worktree at origin/master, merges each
# origin/<branch> into it in the order given, and runs the checks the merged diff (against
# origin/master) calls for: scripts/merge-ticket.sh's repo_checks always, its backend_checks when a
# path the pre-commit hook gives the Gradle tests is touched (Gradle through scripts/gradle-test.sh),
# its frontend_checks when frontend/ is. The check functions come from the merged tree's own
# scripts/merge-ticket.sh, so a branch that changes a check is tested by its changed check. It prints
# the merge commit it tested and one line per check, and removes the worktree on every exit path.
#
# It proves only that the branches as fetched, merged in that order onto origin/master as fetched,
# pass those checks: not a later tip of any of them, not another order's conflicts, and not CI (it
# reads no CI run). It never runs a check in the checkout it is called from, never changes that
# checkout's HEAD, index or files (the fetch updates origin's refs only), and never pushes.
#
# Exit 0: they merge and every check passed. Exit 1: a merge conflict (it names the branch being
# merged, the one it conflicts with and the files) or a failed check (named). Exit 2: usage, a
# branch missing on origin (before any worktree is made), or a failed fetch or worktree setup.
set -euo pipefail

name='check-branches-together'

# The checks the merged diff's paths $1 (one per line) call for, one name per line, in the order they
# run: repo always (seconds), backend for what the pre-commit hook gives the Gradle tests (a module's
# sources or build file, the root build files), frontend for frontend/. The names are
# scripts/merge-ticket.sh's <name>_checks functions.
checks_for_paths() {
  echo repo
  if grep -qE '^(common|backend|worker)/(src/|build\.gradle)|^(build|settings)\.gradle' <<<"$1"; then
    echo backend
  fi
  if grep -q '^frontend/' <<<"$1"; then
    echo frontend
  fi
}

# Runs check $2 in the merged worktree $1 with that tree's own merge-ticket.sh, in a subshell so its
# functions and its `set` stay out of this script.
run_check() {
  (
    cd "$1"
    # shellcheck source=SCRIPTDIR/merge-ticket.sh
    source scripts/merge-ticket.sh
    "${2}_checks"
  )
}

# The earlier branches among $2... (origin/ refs already merged) whose own changes touch one of the
# conflicting files $1, space-separated, or origin/master when none does.
conflict_partners() {
  local files=$1 partners='' earlier
  shift
  for earlier in "$@"; do
    if git diff --name-only "origin/master...$earlier" | grep -qxF -f <(printf '%s\n' "$files"); then
      partners+="${partners:+ and }$earlier"
    fi
  done
  echo "${partners:-origin/master}"
}

main() {
  if (( $# < 2 )); then
    echo "usage: scripts/$name.sh <branch> <branch> [<branch> ...]" >&2
    return 2
  fi
  local branch missing=()
  if ! git rev-parse --git-dir >/dev/null 2>&1; then
    echo "$name: not in a git repository" >&2
    return 2
  fi
  if ! git fetch -q origin; then
    echo "$name: git fetch origin failed; nothing checked" >&2
    return 2
  fi
  for branch in master "$@"; do
    git rev-parse -q --verify "refs/remotes/origin/$branch^{commit}" >/dev/null || missing+=("$branch")
  done
  if (( ${#missing[@]} )); then
    echo "$name: not on origin: ${missing[*]}; nothing checked" >&2
    return 2
  fi

  temp=$(mktemp -d) || { echo "$name: could not make a temporary directory" >&2; return 2; }
  wt=$temp/merged
  trap cleanup EXIT
  trap 'exit 130' INT
  trap 'exit 143' TERM
  if ! git worktree add -q --detach "$wt" origin/master; then
    echo "$name: could not add a temporary worktree at $wt" >&2
    return 2
  fi
  # Guard against running anything in the calling checkout should the add have gone wrong.
  if [[ "$(cd "$wt" && git rev-parse --show-toplevel)" != "$(cd "$wt" && pwd -P)" ]]; then
    echo "$name: $wt is not a worktree of its own; nothing checked" >&2
    return 2
  fi

  local merged=() conflicts summary
  summary="origin/master $(git rev-parse --short origin/master)"
  for branch in "$@"; do
    echo "$name: merging origin/$branch"
    # A throwaway commit: a fixed identity, and no hooks (the checks below are the point).
    if ! git -C "$wt" -c user.name="$name" -c user.email=noreply@localhost \
      merge -q --no-ff --no-verify -m "Merge origin/$branch" "origin/$branch"; then
      conflicts=$(git -C "$wt" diff --name-only --diff-filter=U)
      if [[ -z "$conflicts" ]]; then
        echo "$name: git could not merge origin/$branch (no conflict; its message is above)" >&2
        return 2
      fi
      echo "$name: origin/$branch conflicts with $(conflict_partners "$conflicts" ${merged[@]+"${merged[@]}"}). Conflicting files:" >&2
      sed 's/^/  /' <<<"$conflicts" >&2
      return 1
    fi
    merged+=("origin/$branch")
    summary+=" + origin/$branch $(git rev-parse --short "origin/$branch")"
  done

  local tested paths checks check failed='' results=''
  tested=$(git -C "$wt" rev-parse HEAD)
  paths=$(git -C "$wt" diff --name-only origin/master HEAD)
  checks=$(checks_for_paths "$paths")
  echo "$name: testing merge commit $tested ($summary)"
  if [[ ! -f "$wt/scripts/merge-ticket.sh" ]]; then
    echo "$name: the merged tree has no scripts/merge-ticket.sh to take the checks from" >&2
    return 2
  fi
  while IFS= read -r check; do
    if [[ -n "$failed" ]]; then
      results+="  $check: skipped (after $failed failed)"$'\n'
    else
      echo "$name: running the $check checks"
      if run_check "$wt" "$check"; then
        results+="  $check: passed"$'\n'
      else
        results+="  $check: FAILED"$'\n'
        failed=$check
      fi
    fi
  done <<<"$checks"

  echo "$name: tested $tested"
  printf '%s' "$results"
  if [[ -n "$failed" ]]; then
    echo "$name: the $failed checks failed" >&2
    return 1
  fi
  echo "$name: all passed"
}

# Removes the temporary worktree (and its directory), whatever the exit path.
cleanup() {
  local status=$?
  if [[ -n "${wt:-}" && -e "$wt" ]]; then
    git worktree remove --force "$wt" >/dev/null 2>&1 \
      || echo "$name: could not remove the temporary worktree $wt; remove it with git worktree remove --force" >&2
  fi
  [[ -z "${temp:-}" ]] || rm -rf "$temp"
  git worktree prune 2>/dev/null || true
  exit "$status"
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  main "$@"
fi
