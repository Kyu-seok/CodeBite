#!/usr/bin/env bash
# Tests for scripts/squash-subject.sh, the one place that decides a squash subject: "<title> (#<n>)"
# of at most 72 characters, counted in characters, not bytes. Also checks that CI's pr-title
# workflow hands the title to it through env:, never by interpolating it into the run: script.
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
script="$here/squash-subject.sh"
fail=0
check() { [[ "$2" == "$3" ]] || { echo "FAIL: $1: expected '$3', got '$2'"; fail=1; }; }
x() { printf 'x%.0s' $(seq "$1"); }

# " (#451)" is 7 characters, so a 65-character title makes 72 and a 66-character one 73.
out=$("$script" "$(x 65)" 451 2>/dev/null); status=$?
check "a 72-character subject passes" $status 0
check "it prints the subject" "$out" "$(x 65) (#451)"

out=$("$script" "$(x 66)" 451 2>&1 >/dev/null); status=$?
check "a 73-character subject fails" $status 1
[[ $out == *"73 characters"* && $out == *"72"* && $out == *"$(x 66) (#451)"* ]] \
  || { echo "FAIL: must name the subject, its length and the limit: $out"; fail=1; }

# 30 Korean characters are 90 bytes: characters are what count.
"$script" "fix(i18n): 한국어 오류 메시지를 스트릭과 리뷰와 풀이 API에 추가합니다" 451 >/dev/null 2>&1
check "characters, not bytes" $? 0

"$script" "feat: thing" >/dev/null 2>&1
check "a missing number is a usage error" $? 2
"$script" "feat: thing" '#451' >/dev/null 2>&1
check "a number that isn't digits is a usage error" $? 2

# The title is untrusted text: no ${{ }} may appear in a run: line of the workflow.
wf="$here/../.github/workflows/pr-title.yml"
if [[ ! -f $wf ]]; then
  echo "FAIL: $wf is missing"; fail=1
elif /usr/bin/grep -Eq '^[[:space:]]*(- )?run:.*\$\{\{' "$wf"; then
  echo "FAIL: $wf interpolates an expression into a run: line"; fail=1
elif ! /usr/bin/grep -q 'scripts/squash-subject.sh' "$wf"; then
  echo "FAIL: $wf doesn't call scripts/squash-subject.sh"; fail=1
fi

(( fail )) && exit 1
echo "PASS: squash-subject.sh"
