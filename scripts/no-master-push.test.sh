#!/usr/bin/env bash
# Fails when a tracked script pushes to master: master takes changes only through a PR (ruleset
# 28737330), so such a push fails at run time, which for the Judge0 cutover wizard (#490) would have
# been mid-cutover. A script that must keep a deploy from running lands a PR whose squash subject
# says [skip ci], as scripts/cutover-judge0-py312.sh does.
#
# Scans every tracked shell file (scripts/check-shell.sh --list) and every tracked .py, .js and .mjs
# file, test files (*.test.*) aside: their stubs push to a throwaway origin's master. A hit is a
# `git push` whose refspec names master (master, HEAD:master, refs/heads/master, :master) on a line
# that isn't a comment; each prints `<file>:<line>: <text>`. The rows below pin the pattern first,
# so a pattern that silently matches nothing fails here too.
set -euo pipefail

cd "$(dirname "$0")/.." || exit 2

# hits: reads lines on stdin, prints the 1-based numbers of those that push to master.
hits() {
  perl -ne '
    next if /^\s*(#|\/\/)/;
    # Words split on spaces, quotes and commas, so a shell line and a Python argv list both read.
    print "$.\n" if /\bgit\b(?:[\s"\x27,]+-[^\s"\x27,]+(?:[\s"\x27,]+[^\s"\x27,-][^\s"\x27,]*)?)*[\s"\x27,]+push\b[^#\n]*?(?:[\s:"\x27]|refs\/heads\/)master(?![\w.\/-])/;
  '
}

fail=0
# row <expected: 1 for a hit, empty for none> <line>
row() {
  local got
  got=$(printf '%s\n' "$2" | hits)
  if [[ "$got" != "$1" ]]; then
    printf 'FAIL: pattern row: %s\n  expected hit: %s, got: %s\n' "$2" "${1:-no}" "${got:-no}"
    fail=1
  fi
}
row 1 'git push origin HEAD:master'
row 1 '  git push -q origin master'
row 1 'git -C "$dir" push origin HEAD:refs/heads/master'
row 1 'git push origin :master'
row 1 'run(["git", "push", "origin", "HEAD:master"])'
row 1 'x && git push --force origin master || true'
row "" 'git push origin "HEAD:refs/heads/$branch"'
row "" 'git push origin master-backup'
row "" '# git push origin HEAD:master'
row "" 'warn "don'"'"'t push or merge anything else to master"'
row "" 'git fetch origin master'

files=$( { scripts/check-shell.sh --list; git ls-files -- '*.py' '*.js' '*.mjs'; } \
  | LC_ALL=C sort -u | /usr/bin/grep -v -E '\.test\.' || true)
while IFS= read -r f; do
  [[ -n "$f" && -f "$f" ]] || continue
  while IFS= read -r n; do
    printf '%s:%s: %s\n' "$f" "$n" "$(sed -n "${n}p" "$f")"
    fail=1
  done < <(hits < "$f")
done <<< "$files"

if (( fail )); then
  echo "no-master-push: master takes changes only through a PR; land the change through one" >&2
  exit 1
fi
echo "no-master-push: no script pushes to master"
