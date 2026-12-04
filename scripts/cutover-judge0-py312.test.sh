#!/usr/bin/env bash
# Checks stage 2 of scripts/cutover-judge0-py312.sh (land_swap) against a stub gh and a throwaway
# origin whose hook refuses every push to master but the stub's merge, as ruleset 28737330 does:
# the swap lands as one squash commit whose subject is "<title with [skip ci]> (#<n>)", through a
# new PR or the branch's open one; it refuses master and an uncommitted swap, does nothing once
# origin/master has the swap, stops at a "no" or a failed merge, and hints a force push when the
# branch was amended after an earlier push. No server is reached and no cutover runs.
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/cutover-judge0-py312.sh"
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
mkdir "$dir/bin"
fails=0
pass() { echo "ok: $1"; }
fail() { echo "FAIL: $1" >&2; fails=$((fails + 1)); }

# The stub logs each call on one line. `pr list` answers GH_STUB_PR (a number, or nothing); `pr
# create` answers a URL ending in 9; `pr merge <n> ... --subject <s> ...` fails when
# GH_STUB_MERGE_FAIL is set, else squashes the PR's branch onto origin's master under <s> from a
# clone of its own, as GitHub's server-side squash does.
cat > "$dir/bin/gh" <<'STUB'
#!/usr/bin/env bash
printf '%s\n' "$*" >> "$GH_STUB_LOG"
case "$1 $2" in
  "pr list") [[ -n "${GH_STUB_PR:-}" ]] && echo "$GH_STUB_PR"; exit 0 ;;
  "pr create") echo "https://github.com/Kyu-seok/CodeBite/pull/9"; exit 0 ;;
  "pr merge")
    [[ -n "${GH_STUB_MERGE_FAIL:-}" ]] && exit 1
    while (( $# )) && [[ $1 != --subject ]]; do shift; done
    subject=$2
    branch=$(cat "$GH_STUB_BRANCH")
    rm -rf "$GH_STUB_UPSTREAM"
    git clone -q "$GH_STUB_ORIGIN" "$GH_STUB_UPSTREAM" 2>/dev/null
    cd "$GH_STUB_UPSTREAM" || exit 1
    git fetch -q origin "$branch" && git merge -q --squash FETCH_HEAD >/dev/null
    git -c user.name=t -c user.email=t@t commit -q -m "$subject"
    GH_STUB_MERGING=1 git push -q origin HEAD:master 2>/dev/null
    exit ;;
  *) exit 0 ;;
esac
STUB
chmod +x "$dir/bin/gh"
export PATH="$dir/bin:$PATH" GH_STUB_LOG="$dir/gh.log" GH_STUB_ORIGIN="$dir/origin.git" \
  GH_STUB_UPSTREAM="$dir/upstream" GH_STUB_BRANCH="$dir/branch"

compose() {
  mkdir -p infra
  printf 'services:\n  judge0:\n    image: %s\n  judge0-workers:\n    image: %s\n' "$1" "$1" \
    > infra/docker-compose.prod.yml
}

# A fresh origin with master on the stock image, a clone, and branch swap with the new image.
setup() {
  rm -rf "$dir/origin.git" "$dir/repo" "$dir/upstream" "$GH_STUB_LOG"
  : > "$GH_STUB_LOG"
  git init -q --bare "$dir/origin.git"
  git -C "$dir/origin.git" symbolic-ref HEAD refs/heads/master
  git clone -q "$dir/origin.git" "$dir/repo" 2>/dev/null
  (cd "$dir/repo" && git symbolic-ref HEAD refs/heads/master && compose judge0/judge0:1.13.1 && git add infra \
    && git -c user.name=t -c user.email=t@t commit -q -m init && git push -q origin master 2>/dev/null)
  cat > "$dir/origin.git/hooks/pre-receive" <<'HOOK'
#!/usr/bin/env bash
while read -r _ _ ref; do
  if [[ $ref == refs/heads/master && -z "${GH_STUB_MERGING:-}" ]]; then
    echo "master: changes only through a PR" >&2; exit 1
  fi
done
HOOK
  chmod +x "$dir/origin.git/hooks/pre-receive"
  (cd "$dir/repo" && git checkout -q -b swap && compose localhost/codebite-judge0:1.13.1-py312 \
    && git -c user.name=t -c user.email=t@t commit -q -am "Swap Judge0 image")
  echo swap > "$GH_STUB_BRANCH"
}

# land ANSWER: runs land_swap in the clone with ANSWER on stdin; prints its output, keeps its status.
land() {
  # shellcheck source=scripts/cutover-judge0-py312.sh
  (cd "$dir/repo" && source "$script" && land_swap) <<< "$1" > "$dir/out" 2>&1
}
master_msg() { git -C "$dir/origin.git" log -1 --format=%B master; }

# 1. A new PR, squash-merged with [skip ci] in its subject; no direct push to master.
setup
if land y; then pass "lands the swap"; else fail "lands the swap: $(cat "$dir/out")"; fi
want="Deploy A: Judge0 onto the py312 image [skip ci] (#9)"
[[ "$(master_msg)" == "$want"* ]] && pass "master's commit is \"$want\"" \
  || fail "master's commit is \"$(master_msg)\""
git -C "$dir/origin.git" show master:infra/docker-compose.prod.yml | grep -qF codebite-judge0:1.13.1-py312 \
  && pass "master names the new image" || fail "master doesn't name the new image"
grep -qF -- '--title Deploy A: Judge0 onto the py312 image [skip ci]' "$GH_STUB_LOG" \
  && pass "the PR's title carries [skip ci]" || fail "pr create: $(cat "$GH_STUB_LOG")"
grep -qF -- "pr merge 9 --squash --subject $want" "$GH_STUB_LOG" \
  && pass "squash-merges under the subject" || fail "pr merge: $(cat "$GH_STUB_LOG")"
git -C "$dir/origin.git" rev-parse -q --verify refs/heads/swap >/dev/null \
  && fail "the remote branch is left behind" || pass "deletes the remote branch"

# 2. The branch's open PR is reused.
setup
if GH_STUB_PR=7 land y && ! grep -q '^pr create' "$GH_STUB_LOG" \
    && [[ "$(master_msg)" == "Deploy A: Judge0 onto the py312 image [skip ci] (#7)"* ]]; then
  pass "reuses the open PR"
else fail "reuses the open PR: $(cat "$dir/out") / $(cat "$GH_STUB_LOG")"; fi

# 3. origin/master already has the swap: nothing to do.
setup
if ! land y; then fail "lands the swap before the re-run: $(cat "$dir/out")"; fi
: > "$GH_STUB_LOG"
if land "" && [[ ! -s "$GH_STUB_LOG" ]] && grep -qF "already names" "$dir/out"; then
  pass "does nothing once master has the swap"
else fail "master has the swap: $(cat "$dir/out") / $(cat "$GH_STUB_LOG")"; fi

# 4. On master, the swap committed there: refused before gh.
setup
(cd "$dir/repo" && git checkout -q master && git merge -q --ff-only swap)
if ! land y && [[ ! -s "$GH_STUB_LOG" ]] && grep -qF "branch of your own" "$dir/out"; then
  pass "refuses master"
else fail "refuses master: $(cat "$dir/out")"; fi

# 5. The swap not committed: refused.
setup
(cd "$dir/repo" && git reset -q --soft HEAD~1)
if ! land y && [[ ! -s "$GH_STUB_LOG" ]]; then pass "refuses an uncommitted swap"
else fail "refuses an uncommitted swap: $(cat "$dir/out")"; fi

# 6. A "no" stops before anything is pushed.
setup
if ! land n && [[ ! -s "$GH_STUB_LOG" ]] \
    && ! git -C "$dir/origin.git" rev-parse -q --verify refs/heads/swap >/dev/null; then
  pass "stops at a no"
else fail "stops at a no: $(cat "$dir/out")"; fi

# 7. A failed merge: refused, master untouched.
setup
if ! GH_STUB_MERGE_FAIL=1 land y && [[ "$(master_msg)" == init* ]] && grep -qF "couldn't merge PR #9" "$dir/out"; then
  pass "stops at a failed merge"
else fail "stops at a failed merge: $(cat "$dir/out")"; fi

# 8. The branch amended after an earlier run pushed it: refused with the force-push hint.
setup
(cd "$dir/repo" && git push -q origin swap 2>/dev/null \
  && git -c user.name=t -c user.email=t@t commit -q --amend -m "Swap Judge0 image, amended")
if ! land y && [[ ! -s "$GH_STUB_LOG" ]] && grep -qF "git push --force-with-lease origin swap" "$dir/out"; then
  pass "hints a force push for an amended branch"
else fail "amended branch: $(cat "$dir/out")"; fi

(( fails == 0 )) || { echo "$fails failed" >&2; exit 1; }
echo "cutover-judge0-py312: all passed"
