#!/usr/bin/env bash
# Sets up an implementer batch, run from the main checkout:
#
#   scripts/start-batch.sh <name> <ticket>...
#
# It creates the state directory $CODEBITE_BATCH_ROOT/<name>/ (the root defaults to
# ~/.cache/implement-spec; a test points it at a scratch directory) holding tickets/<n>.json (`gh issue
# view <n> --json number,title,body,comments`), pr-notes/, scratch-<n>/ per ticket and an empty
# merge-log.md. It creates integration/<name> from a freshly fetched origin/master with no tracking of
# origin/master, pushes it and sets its upstream to origin/integration/<name>, then adds the worktrees
# <state>/integration on that branch and <state>/wt-<n> on a new ticket/<n>-<slug> from it, the slug
# being the first five words of the issue title. Last it writes <state>/BRIEF.md from
# scripts/start-batch-brief.md with the name, state directory, branch, tickets and main checkout filled
# in; its `## Batch lines` heading is left empty for the orchestrator (branch servers, shared-file
# owners, Flyway versions).
#
# It refuses (exit 2, nothing changed or fetched) a bad name or ticket number, a ticket given twice, and
# a name whose state directory or integration branch (here or on origin) already exists. Every ticket
# is fetched before anything is created: when one can't be, or a ticket branch already exists, it exits
# (1 or 2) with nothing left behind, and a failed push deletes the branch it had just created.
set -euo pipefail

usage() {
  echo "usage: $0 <name> <ticket>..." >&2
  exit 2
}
die() { echo "start-batch: $*" >&2; exit "${2:-2}"; }

(( $# >= 2 )) || usage
name=$1
shift
[[ $name =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || { echo "start-batch: not a batch name: $name" >&2; usage; }
tickets=()
for t in "$@"; do
  [[ $t =~ ^[0-9]+$ ]] || { echo "start-batch: not a ticket number: $t" >&2; usage; }
  [[ " ${tickets[*]-} " != *" $t "* ]] || { echo "start-batch: ticket $t given twice" >&2; usage; }
  tickets+=("$t")
done

root=$(python3 -I -c 'import os,sys; print(os.path.abspath(sys.argv[1]))' "${CODEBITE_BATCH_ROOT:-$HOME/.cache/implement-spec}")
state=$root/$name
branch=integration/$name
template=$(cd "$(dirname "$0")" && pwd)/start-batch-brief.md
[[ ! -e $state ]] || die "$state already exists"
git rev-parse --verify --quiet "refs/heads/$branch" >/dev/null && die "$branch already exists here"
[[ -z $(git ls-remote origin "refs/heads/$branch") ]] || die "$branch already exists on origin"

# Fetch every ticket into a temporary directory before creating anything.
fetched=$(mktemp -d)
trap 'rm -rf "$fetched"' EXIT
for t in "${tickets[@]}"; do
  gh issue view "$t" --json number,title,body,comments > "$fetched/$t.json" ||
    die "can't fetch ticket #$t; nothing created" 1
done
title() { python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["title"])' "$1"; }
slug() {
  python3 -I -c 'import json,re,sys
words = re.findall(r"[a-z0-9]+", json.load(open(sys.argv[1]))["title"].lower())
print("-".join(words[:5]))' "$1"
}
ticket_branches=()
for t in "${tickets[@]}"; do
  b=ticket/$t-$(slug "$fetched/$t.json")
  git rev-parse --verify --quiet "refs/heads/$b" >/dev/null && die "$b already exists; nothing created"
  ticket_branches+=("$b")
done

git fetch -q origin master
git branch -q --no-track "$branch" origin/master
if ! git push -q -u origin "$branch"; then
  git branch -q -D "$branch"
  die "can't push $branch; nothing created" 1
fi

mkdir -p "$state/pr-notes"
mv "$fetched" "$state/tickets"
trap - EXIT
: > "$state/merge-log.md"
git worktree add -q "$state/integration" "$branch"
ticket_lines=
for i in "${!tickets[@]}"; do
  t=${tickets[i]} b=${ticket_branches[i]}
  mkdir "$state/scratch-$t"
  git worktree add -q --no-track -b "$b" "$state/wt-$t" "$branch"
  ticket_lines+="- #$t \`$b\`, worktree \`\$S/wt-$t\`: $(title "$state/tickets/$t.json")"$'\n'
done

shown=$state
[[ $state == "$HOME"/* ]] && shown="~${state#"$HOME"}"
main_checkout=$(git worktree list --porcelain | sed -n '1s/^worktree //p')
numbers=$(printf ' #%s' "${tickets[@]}")
# Python fills the template: bash's ${text//…/…} would read a & in a title as the matched text.
python3 -I - "$template" "$state/BRIEF.md" \
  NAME "$name" STATE "$shown" BRANCH "$branch" TICKETS "${numbers# }" \
  TICKET_LINES "${ticket_lines%$'\n'}" MAIN_CHECKOUT "$main_checkout" <<'PY'
import sys
template, out, *pairs = sys.argv[1:]
text = open(template).read()
for key, value in zip(pairs[::2], pairs[1::2]):
    text = text.replace("{{" + key + "}}", value)
open(out, "w").write(text)
PY

echo "batch $name: state directory $shown/, branch $branch (upstream origin/$branch)"
wts=$state/integration
for t in "${tickets[@]}"; do wts+=" $state/wt-$t"; done
echo "worktrees: $wts"
echo "next: add the batch's own lines under '## Batch lines' in $state/BRIEF.md"
