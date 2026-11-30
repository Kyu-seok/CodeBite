#!/usr/bin/env bash
# The one place that decides a squash merge's subject: the PR's title followed by " (#<number>)",
# at most 72 characters, the commit-msg hook's limit, which GitHub's server-side squash never runs.
#
#   scripts/squash-subject.sh <title> <pr-number>
#
# Prints the subject and exits 0, or names the subject, its length and the limit on stderr and
# exits 1; a bad call exits 2. Length is in characters, not bytes (the title is read as UTF-8).
# Its callers: scripts/ship-branch.sh before it merges, CI's pr-title workflow whenever a PR is
# opened, pushed to or retitled, and .claude/hooks/guard-pr-title.sh before `gh pr create/edit`.
set -euo pipefail
limit=72
if (( $# != 2 )) || [[ ! $2 =~ ^[0-9]+$ ]]; then
  echo "usage: scripts/squash-subject.sh <title> <pr-number>" >&2
  exit 2
fi
subject="$1 (#$2)"
length=$(perl -CA -e 'print length $ARGV[0]' -- "$subject")
if (( length > limit )); then
  echo "squash-subject: the squash subject \"$subject\" is $length characters, over the limit of $limit" >&2
  exit 1
fi
printf '%s\n' "$subject"
