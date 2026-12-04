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
# in; its `## Batch lines` section holds the shared-file and shared-test owner slots for the orchestrator
# to fill, beside its own lines (branch servers, Flyway versions).
#
# It refuses (exit 2, nothing changed or fetched) a bad name or ticket number, a ticket given twice, and
# a name whose state directory or integration branch (here or on origin) already exists; it stops
# (exit 1) when origin's branches can't be listed, since a failed listing would read as "no such
# branch". Every ticket is fetched before anything is created: when one can't be (exit 1), or its
# ticket branch already exists here or on origin (exit 2), nothing is left behind, and a failed push
# deletes the branch it had just created. A step that fails after the push (the state directory, a
# worktree, BRIEF.md) leaves what it made so far: the run lists it on stderr with the commands that
# remove it (worktrees, branches, the pushed origin/integration/<name>, the state directory), to run
# from this checkout before starting the batch again.
set -euo pipefail

usage() {
  echo "usage: $0 <name> <ticket>..." >&2
  exit 2
}
usage_error() { echo "start-batch: $*" >&2; usage; }
die() { echo "start-batch: $*" >&2; exit "${2:-2}"; }

(( $# >= 2 )) || usage
name=$1
shift
[[ $name =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]] || usage_error "not a batch name: $name"
tickets=()
for t in "$@"; do
  [[ $t =~ ^[0-9]+$ ]] || usage_error "not a ticket number: $t"
  [[ " ${tickets[*]-} " != *" $t "* ]] || usage_error "ticket $t given twice"
  tickets+=("$t")
done

root=$(python3 -I -c 'import os,sys; print(os.path.abspath(sys.argv[1]))' "${CODEBITE_BATCH_ROOT:-$HOME/.cache/implement-spec}")
state=$root/$name
branch=integration/$name
template=$(cd "$(dirname "$0")" && pwd)/start-batch-brief.md
[[ ! -e $state ]] || die "$state already exists"
git rev-parse --verify --quiet "refs/heads/$branch" >/dev/null && die "$branch already exists here"
# Fails closed: a listing that failed must not read as "no such branch on origin".
remote_heads=$(git ls-remote --heads origin) || die "can't list origin's branches; nothing created" 1
on_origin() { [[ $'\n'$remote_heads$'\n' == *$'\trefs/heads/'"$1"$'\n'* ]]; }
on_origin "$branch" && die "$branch already exists on origin"

# Fetch every ticket into a temporary directory before creating anything.
fetched=$(mktemp -d)
trap 'rm -rf "$fetched"' EXIT
for t in "${tickets[@]}"; do
  gh issue view "$t" --json number,title,body,comments > "$fetched/$t.json" ||
    die "can't fetch ticket #$t; nothing created" 1
done
ticket_branches=() ticket_titles=()
for t in "${tickets[@]}"; do
  # One line each: the title (whitespace folded) and the slug, its first five lowercase words.
  { read -r title; read -r slug; } < <(python3 -I -c 'import json,re,sys
title = json.load(open(sys.argv[1]))["title"]
print(" ".join(title.split()))
print("-".join(re.findall(r"[a-z0-9]+", title.lower())[:5]))' "$fetched/$t.json")
  b=ticket/$t-$slug
  git rev-parse --verify --quiet "refs/heads/$b" >/dev/null && die "$b already exists; nothing created"
  on_origin "$b" && die "$b already exists on origin; nothing created"
  ticket_branches+=("$b") ticket_titles+=("$title")
done

git fetch -q origin master
git branch -q --no-track "$branch" origin/master
if ! git push -q -u origin "$branch"; then
  git branch -q -D "$branch"
  die "can't push $branch; nothing created" 1
fi

# From here a failure leaves what was made so far: name it, and the commands that remove it.
left_behind() {
  local worktrees=() branches=() path b
  for path in "$state/integration" "${tickets[@]/#/$state/wt-}"; do
    [[ -e $path ]] && worktrees+=("$path")
  done
  for b in "${ticket_branches[@]}" "$branch"; do
    git rev-parse --verify --quiet "refs/heads/$b" >/dev/null && branches+=("$b")
  done
  {
    echo "start-batch: failed after pushing $branch; left behind:"
    for path in "${worktrees[@]}"; do echo "    worktree $path"; done
    for b in "${branches[@]}"; do echo "    branch $b"; done
    echo "    origin/$branch"
    if [[ -e $state ]]; then echo "    state directory $state"; fi
    echo "Remove them from this checkout with:"
    for path in "${worktrees[@]}"; do echo "  git worktree remove --force $(printf %q "$path")"; done
    if (( ${#branches[@]} )); then echo "  git branch -D ${branches[*]}"; fi
    echo "  git push origin --delete $branch"
    if [[ -e $state ]]; then echo "  rm -rf $(printf %q "$state")"; fi
  } >&2
}
trap 'status=$?; rm -rf "$fetched"; (( status == 0 )) || left_behind' EXIT

mkdir -p "$state/pr-notes"
mv "$fetched" "$state/tickets"
: > "$state/merge-log.md"
git worktree add -q "$state/integration" "$branch"
ticket_lines=
for i in "${!tickets[@]}"; do
  t=${tickets[i]} b=${ticket_branches[i]}
  mkdir "$state/scratch-$t"
  git worktree add -q --no-track -b "$b" "$state/wt-$t" "$branch"
  ticket_lines+="- #$t \`$b\`, worktree \`\$S/wt-$t\`: ${ticket_titles[i]}"$'\n'
done

state_shown=$state
[[ $state == "$HOME"/* ]] && state_shown="~${state#"$HOME"}"
main_checkout=$(git worktree list --porcelain | sed -n '1s/^worktree //p')
numbers=$(printf ' #%s' "${tickets[@]}")
# Python fills the template: bash's ${text//…/…} would read a & in a title as the matched text.
python3 -I - "$template" "$state/BRIEF.md" \
  NAME "$name" STATE "$state_shown" BRANCH "$branch" TICKETS "${numbers# }" \
  TICKET_LINES "${ticket_lines%$'\n'}" MAIN_CHECKOUT "$main_checkout" <<'PY'
import sys
template, out, *pairs = sys.argv[1:]
text = open(template).read()
for key, value in zip(pairs[::2], pairs[1::2]):
    text = text.replace("{{" + key + "}}", value)
open(out, "w").write(text)
PY
trap - EXIT

echo "batch $name: state directory $state_shown/, branch $branch (upstream origin/$branch)"
worktree_list=$state/integration
for t in "${tickets[@]}"; do worktree_list+=" $state/wt-$t"; done
echo "worktrees: $worktree_list"
echo "next: add the batch's own lines under '## Batch lines' in $state/BRIEF.md"
