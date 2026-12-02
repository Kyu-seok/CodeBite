#!/usr/bin/env bash
# Writes the body of an integration branch's PR from the batch's state directory, and puts it on the PR:
#
#   scripts/integration-pr-body.sh [--print] <integration branch> <state directory> <ticket>...
#
# <state directory>/merge-log.md has one line per merge, oldest first:
#   <ticket numbers, space separated, or review>|<ticket branch>|<what changed>|<what is owed after merge, or ->
# A field cannot contain `|`: a line without exactly four fields, or whose first field isn't one or
# more ticket numbers (each may carry a `#`) or `review`, is refused (exit 2). Blank lines are
# skipped, and a CRLF log reads like an LF one. `review` marks the code-review fix merge that ends a
# batch and belongs to no ticket: it is listed under Merged as a review-fixes line and closes no
# ticket and marks none as merged.
# <state directory>/pr-notes/<n>.md (optional) is what ticket <n> asks the PR to record; it becomes
# that ticket's section once the merge log names the ticket.
#
# The body names the tickets, the state directory and the branch's tip (`git rev-parse --short
# <branch>` in the current checkout), lists the merges in log order with what each owes, the
# tickets no merge names yet, each merged ticket's notes, and one `Closes #<n>` per merged ticket,
# tickets in the order given (a ticket given twice counts once). Run it again after each merge: it
# writes <state directory>/pr-body.md and, when the branch has a PR (the newest, open, closed or
# merged; a PR that isn't open is named with its state), sets that PR's body to the file. --print
# prints the body to stdout and writes nothing. Bad arguments exit 2.
set -euo pipefail

usage() {
  echo "usage: $0 [--print] <integration branch> <state directory> <ticket>..." >&2
  exit 2
}
die() { echo "integration-pr-body: $*" >&2; usage; }

print=0
if [[ ${1:-} == --print ]]; then print=1; shift; fi
(( $# >= 3 )) || usage
branch=$1
[[ -d $2 ]] || die "no such state directory: $2"
state=$(cd "$2" && pwd)
shift 2
tickets=()
for t in "$@"; do
  [[ ${t#\#} =~ ^[0-9]+$ ]] || die "not a ticket number: $t"
  [[ " ${tickets[*]-} " == *" ${t#\#} "* ]] || tickets+=("${t#\#}")
done
tip=$(git rev-parse --short --verify --quiet "$branch^{commit}") || die "no branch $branch in this checkout"

log=$state/merge-log.md
merged=' '
log_kinds=() log_numbers=() log_branches=() log_whats=() log_oweds=()
if [[ -f $log ]]; then
  lineno=0
  while IFS= read -r line || [[ -n $line ]]; do
    lineno=$((lineno + 1))
    [[ $line =~ [^[:space:]] ]] || continue
    pipes=${line//[^|]/}
    (( ${#pipes} == 3 )) ||
      die "merge-log.md line $lineno has $(( ${#pipes} + 1 )) fields, not 4 (a field cannot contain |): $line"
    IFS='|' read -r numbers tbranch what owed <<<"$line"
    numbers=${numbers%$'\r'} tbranch=${tbranch%$'\r'} what=${what%$'\r'} owed=${owed%$'\r'}
    if [[ $numbers =~ ^[[:space:]]*review[[:space:]]*$ ]]; then
      kind=review numbers=
    else
      kind=tickets
      [[ $numbers =~ ^[[:space:]]*#?[0-9]+([[:space:]]+#?[0-9]+)*[[:space:]]*$ ]] ||
        die "merge-log.md line $lineno does not start with ticket numbers (space separated, each may carry #) or review: ${line%$'\r'}"
      read -ra nums <<<"$numbers"
      numbers=${nums[*]#\#}
      merged+="$numbers "
    fi
    log_kinds+=("$kind") log_numbers+=("$numbers") log_branches+=("$tbranch") log_whats+=("$what") log_oweds+=("$owed")
  done <"$log"
fi
is_merged() { [[ $merged == *" $1 "* ]]; }

body() {
  local words=(Zero One Two Three Four Five Six Seven Eight Nine Ten Eleven Twelve)
  local n=${#tickets[@]} count noun=tickets numbers pending=() t
  count=${words[n]:-$n}
  (( n == 1 )) && noun=ticket
  numbers=$(printf ' #%s' "${tickets[@]}")
  echo "$count $noun (${numbers# }) with no spec, landed on one integration branch."
  echo
  local shown=$state
  [[ $state == "$HOME"/* ]] && shown="~${state#"$HOME"}"
  echo "State directory: \`$shown/\` (brief: \`BRIEF.md\`, merge log: \`merge-log.md\`). Integration tip: \`$tip\`."
  echo
  echo "## Merged"
  echo
  if (( ${#log_kinds[@]} )); then
    local i line owed
    for (( i = 0; i < ${#log_kinds[@]}; i++ )); do
      line="-"
      if [[ ${log_kinds[i]} == review ]]; then
        line+=" Review fixes"
      else
        read -ra nums <<<"${log_numbers[i]}"
        for t in "${nums[@]}"; do line+=" #$t"; done
      fi
      line+=" (\`${log_branches[i]}\`): ${log_whats[i]}"
      owed=${log_oweds[i]}
      [[ -n $owed && $owed != - ]] && line+=" **Owed:** $owed"
      echo "$line"
    done
  else
    echo "Nothing yet."
  fi
  echo
  for t in "${tickets[@]}"; do is_merged "$t" || pending+=("#$t"); done
  if (( ${#pending[@]} )); then
    echo "## Not merged yet"
    echo
    echo "${pending[*]}"
    echo
  fi
  for t in "${tickets[@]}"; do
    if is_merged "$t" && [[ -f $state/pr-notes/$t.md ]]; then
      echo "## #$t"
      echo
      cat "$state/pr-notes/$t.md"
      echo
    fi
  done
  for t in "${tickets[@]}"; do
    if is_merged "$t"; then echo "Closes #$t"; fi
  done
  echo
  echo "🤖 Generated with [Claude Code](https://claude.com/claude-code)"
}

if (( print )); then
  body
  exit 0
fi
body >"$state/pr-body.md"
read -r pr pr_state < <(gh pr list --head "$branch" --state all --json number,state,createdAt \
  --jq 'max_by(.createdAt) // empty | "\(.number) \(.state)"') || true
if [[ -n ${pr:-} ]]; then
  gh pr edit "$pr" --body-file "$state/pr-body.md" >/dev/null
  shown_state=
  [[ ${pr_state:-OPEN} == OPEN ]] || shown_state=" ($pr_state)"
  echo "PR #$pr$shown_state body updated (tip $tip)"
else
  echo "no PR yet; body written to $state/pr-body.md"
fi
