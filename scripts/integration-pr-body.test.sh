#!/usr/bin/env bash
# Checks scripts/integration-pr-body.sh on a scratch state directory and a scratch repository: the
# body it writes from a merge log and notes (a `review` line is a review-fixes line that closes
# nothing), and, against a stub gh, that it edits the branch's PR when there is one and only writes
# the file when there isn't.
# shellcheck disable=SC2016,SC2034 # check() evals its single-quoted conditions (which read $expected) later
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/integration-pr-body.sh"
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
dir=$(cd "$dir" && pwd -P)

git init -q "$dir/repo"
git -C "$dir/repo" -c user.name=t -c user.email=t@t commit -q --allow-empty -m tip
git -C "$dir/repo" branch integration/batch
tip=$(git -C "$dir/repo" rev-parse --short integration/batch)

mkdir -p "$dir/bin" "$dir/state/pr-notes"
# The stub logs each call on one line. GH_STUB_PR='<n> <state>' makes `pr list` answer with that PR.
cat > "$dir/bin/gh" <<'STUB'
#!/usr/bin/env bash
echo "$*" >> "$GH_STUB_LOG"
[[ "$1 $2" == "pr list" ]] && echo "${GH_STUB_PR:-}"
exit 0
STUB
chmod +x "$dir/bin/gh"

cat > "$dir/state/merge-log.md" <<'LOG'
12|ticket/12-fix|Fixed the thing.|Check it in production.
14|ticket/14-docs|Wrote the docs.|-
12 14|ticket/review-fixes|Review fixes.|-
LOG
printf 'Notes for twelve.\n' > "$dir/state/pr-notes/12.md"
printf 'Notes for thirteen.\n' > "$dir/state/pr-notes/13.md"

fail=0
# run <args...>: sets out, err, status and log for one call of the script, from the scratch repository
# (HOME is elsewhere, so the state directory is shown whole).
run() {
  : > "$dir/log"
  status=0
  out=$(cd "$dir/repo" && HOME=/nonexistent PATH="$dir/bin:$PATH" GH_STUB_LOG="$dir/log" "$script" "$@" 2> "$dir/err") || status=$?
  err=$(cat "$dir/err"); log=$(cat "$dir/log")
}
check() { if ! eval "$2"; then echo "FAIL: $1"; echo "  status=$status err=$err"; echo "  out=$out"; echo "  log=$log"; fail=1; fi; }

expected="Three tickets (#12 #13 #14) with no spec, landed on one integration branch.

State directory: \`$dir/state/\` (brief: \`BRIEF.md\`, merge log: \`merge-log.md\`). Integration tip: \`$tip\`.

## Merged

- #12 (\`ticket/12-fix\`): Fixed the thing. **Owed:** Check it in production.
- #14 (\`ticket/14-docs\`): Wrote the docs.
- #12 #14 (\`ticket/review-fixes\`): Review fixes.

## Not merged yet

#13

## #12

Notes for twelve.

Closes #12
Closes #14

🤖 Generated with [Claude Code](https://claude.com/claude-code)"

run --print integration/batch "$dir/state" 12 '#13' 14
check "the body lists the merges with what is owed, the unmerged tickets, merged notes and Closes" \
  '[[ $status == 0 && $out == "$expected" ]]'
check "--print calls no gh and writes no file" '[[ -z $log && ! -e $dir/state/pr-body.md ]]'

run integration/batch "$dir/state" 12 13 14
check "with no PR it writes the body file" '[[ $status == 0 && $(cat "$dir/state/pr-body.md") == "$expected" ]]'
check "with no PR it says where the body is" '[[ $out == "no PR yet; body written to $dir/state/pr-body.md" ]]'
check "with no PR it edits nothing, after looking for one in any state" \
  '[[ $log == "pr list --head integration/batch --state all --json number,state,createdAt --jq "* ]]'

rm "$dir/state/pr-body.md"
GH_STUB_PR='77 OPEN' run integration/batch "$dir/state" 12 13 14
check "with a PR it edits that PR's body from the file" \
  '[[ $status == 0 && $(tail -1 <<<"$log") == "pr edit 77 --body-file $dir/state/pr-body.md" ]]'
check "with a PR the file holds the body" '[[ $(cat "$dir/state/pr-body.md") == "$expected" ]]'
check "with a PR it names it and the tip" '[[ $out == "PR #77 body updated (tip $tip)" ]]'

GH_STUB_PR='78 MERGED' run integration/batch "$dir/state" 12 13 14
check "a merged or closed PR is still found, and its state named" \
  '[[ $status == 0 && $(tail -1 <<<"$log") == "pr edit 78 --body-file $dir/state/pr-body.md" && $out == "PR #78 (MERGED) body updated (tip $tip)" ]]'

run --print integration/batch "$dir/state" 12 '#12' 13 14 14
check "a ticket given twice is listed and closed once" '[[ $status == 0 && $out == "$expected" ]]'

mkdir "$dir/crlf"
perl -pe 's/\n/\r\n/' "$dir/state/merge-log.md" > "$dir/crlf/merge-log.md"
cp -R "$dir/state/pr-notes" "$dir/crlf/"
run --print integration/batch "$dir/crlf" 12 13 14
check "a CRLF merge log gives the LF log's body" '[[ $status == 0 && $out == "${expected//$dir\/state/$dir/crlf}" ]]'

mkdir "$dir/hashes"
printf '#12 #14|ticket/review-fixes|Review fixes.|-\n' > "$dir/hashes/merge-log.md"
run --print integration/batch "$dir/hashes" 12 14
check "ticket numbers in the log may carry #" \
  '[[ $status == 0 && $out == *"- #12 #14 (\`ticket/review-fixes\`): Review fixes."* && $out == *"Closes #12"*"Closes #14"* ]]'

# The code-review fix merge that ends a batch belongs to no ticket: `review` in the first field.
mkdir -p "$dir/review/pr-notes"
printf '7|ticket/7-a|Seven.|-\n review |ticket/review-fixes|Fixed what review found.|Recheck the page.\n' > "$dir/review/merge-log.md"
printf 'Notes for eight.\n' > "$dir/review/pr-notes/8.md"
run --print integration/batch "$dir/review" 7 8
check "a review line is a review-fixes line under Merged" \
  '[[ $status == 0 && $out == *"- #7 (\`ticket/7-a\`): Seven."$'"'"'\n'"'"'"- Review fixes (\`ticket/review-fixes\`): Fixed what review found. **Owed:** Recheck the page."$'"'"'\n\n'"'"'"## Not merged yet"* ]]'
check "a review line closes no ticket and marks none merged" \
  '[[ $(grep -c "^Closes #" <<<"$out") == 1 ]] && grep -qx "Closes #7" <<<"$out" && grep -qx "#8" <<<"$out" && [[ $out != *"Notes for eight."* ]]'
printf ' review |ticket/review-fixes|Fixed.|-\n' > "$dir/review/merge-log.md"
run --print integration/batch "$dir/review" 8
check "a log of only a review line still lists the ticket as not merged" \
  '[[ $status == 0 && $out == *"- Review fixes (\`ticket/review-fixes\`): Fixed."* && $out == *"## Not merged yet"*"#8"* && $out != *Closes* ]]'

mkdir "$dir/empty"
run --print integration/batch "$dir/empty" 5
check "with no merge log yet nothing is merged and nothing closes" \
  '[[ $status == 0 && $out == *"One ticket (#5) "* && $out == *"Nothing yet."* && $out == *"## Not merged yet"*"#5"* && $out != *Closes* ]]'

mkdir "$dir/unterminated"
printf '\n7|ticket/7|Seven.|-\n8|ticket/8|No newline at the end.|-' > "$dir/unterminated/merge-log.md"
run --print integration/batch "$dir/unterminated" 7 8
check "a last line with no newline is read like the others" \
  '[[ $status == 0 && $out == *"- #8 (\`ticket/8\`): No newline at the end."* && $out == *"Closes #8"* && $out != *"Not merged"* ]]'

mkdir "$dir/substring"
printf '112|ticket/112|One twelve.|-\n' > "$dir/substring/merge-log.md"
run --print integration/batch "$dir/substring" 12 112
check "a ticket is merged only when the log names that number" \
  '[[ $status == 0 ]] && grep -qx "#12" <<<"$out" && ! grep -qx "Closes #12" <<<"$out" && grep -qx "Closes #112" <<<"$out"'

mkdir "$dir/malformed"
for fields in 'Three|fields|only' '9|ticket/9|A | in the text|-'; do
  printf '9|ticket/9|Fine.|-\n%s\n' "$fields" > "$dir/malformed/merge-log.md"
  run integration/batch "$dir/malformed" 9
  check "refuses a line that is not four fields: $fields" \
    '[[ $status == 2 && $err == *"line 2 "* && $err == *"cannot contain |"* && -z $log && ! -e $dir/malformed/pr-body.md ]]'
done

mkdir "$dir/notnumbers"
touch "$dir/repo/5zz"
for numbers in a '' '5*' '12,14' '12 x' reviews Review 'review 12'; do
  printf '9|ticket/9|Fine.|-\n%s|ticket/b|What.|-\n' "$numbers" > "$dir/notnumbers/merge-log.md"
  run integration/batch "$dir/notnumbers" 9 5
  check "refuses a line whose first field is not ticket numbers: '$numbers'" \
    '[[ $status == 2 && $err == *"line 2 "* && $err == *"ticket numbers"* && $err == *"$numbers|ticket/b|What.|-"* && -z $out && -z $log && ! -e $dir/notnumbers/pr-body.md ]]'
done
rm "$dir/repo/5zz"

for bad in \
  "integration/batch $dir/state" \
  "integration/batch $dir/missing 12" \
  "integration/batch $dir/state 12 x" \
  "integration/none $dir/state 12"; do
  # shellcheck disable=SC2086
  run $bad
  check "rejects without calling gh: $bad" '[[ $status == 2 && -z $log ]]'
done

(( fail )) && exit 1
echo "PASS: integration-pr-body.sh writes the body and edits the PR only when there is one"
