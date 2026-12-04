#!/usr/bin/env bash
# Checks scripts/start-batch.sh in a scratch clone of a bare origin, with a stub gh and the state root
# (CODEBITE_BATCH_ROOT) in a scratch directory: the state directory and its files, the integration
# branch pushed with its own upstream, a worktree per ticket on the integration branch, BRIEF.md
# filled from the template, and the refusals that leave nothing behind.
# shellcheck disable=SC2016,SC2034 # check() evals its single-quoted conditions (which read these variables) later
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/start-batch.sh"
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
dir=$(cd "$dir" && pwd -P)

git init -q --bare -b master "$dir/origin.git"
git clone -q "$dir/origin.git" "$dir/main" 2>/dev/null
git -C "$dir/main" -c user.name=t -c user.email=t@t commit -q --allow-empty -m first
git -C "$dir/main" push -q origin master
master_sha=$(git -C "$dir/main" rev-parse master)

mkdir -p "$dir/bin" "$dir/home"
# The stub logs each call. `issue view <n>` answers JSON whose title is GH_STUB_TITLE_<n> (or
# "Ticket <n>"); a number listed in GH_STUB_MISSING fails as gh does for an issue it can't find.
cat > "$dir/bin/gh" <<'STUB'
#!/usr/bin/env bash
echo "$*" >> "$GH_STUB_LOG"
[[ "$1 $2" == "issue view" ]] || exit 0
n=$3
if [[ " ${GH_STUB_MISSING:-} " == *" $n "* ]]; then
  echo "GraphQL: Could not resolve to an issue or pull request with the number of $n." >&2
  exit 1
fi
var=GH_STUB_TITLE_$n
printf '{"number":%s,"title":"%s","body":"Body of %s.","comments":[]}\n' "$n" "${!var:-Ticket $n}" "$n"
STUB
chmod +x "$dir/bin/gh"

fail=0
# run <args...>: one call of the script from the scratch main checkout; sets out, err, status, log.
run() {
  : > "$dir/log"
  status=0
  out=$(cd "$dir/main" && HOME="$dir/home" PATH="$dir/bin:$PATH" GH_STUB_LOG="$dir/log" \
    CODEBITE_BATCH_ROOT="$dir/root" "$script" "$@" 2> "$dir/err") || status=$?
  err=$(cat "$dir/err"); log=$(cat "$dir/log")
}
check() { if ! eval "$2"; then echo "FAIL: $1"; echo "  status=$status err=$err"; echo "  out=$out"; fail=1; fi; }
g() { git -C "$dir/main" "$@"; }

S=$dir/root/demo
export GH_STUB_TITLE_2='start-batch.sh: set up an implementer batch & its brief'
run demo 1 2
check "a batch starts and says where" \
  '[[ $status == 0 && $out == "batch demo: state directory $S/, branch integration/demo (upstream origin/integration/demo)"$'"'"'\n'"'"'"worktrees: $S/integration $S/wt-1 $S/wt-2"* ]]'
check "each ticket is fetched with its comments" \
  '[[ $(cat "$S/tickets/1.json") == *'"'"'"number":1'"'"'* && $log == *"issue view 2 --json number,title,body,comments"* ]]'
check "the state directory has pr-notes, scratch dirs and an empty merge log" \
  '[[ -d $S/pr-notes && -d $S/scratch-1 && -d $S/scratch-2 && -f $S/merge-log.md && ! -s $S/merge-log.md ]]'

check "integration/demo starts at origin/master and is on origin" \
  '[[ $(g rev-parse integration/demo) == "$master_sha" && $(g ls-remote origin refs/heads/integration/demo) == "$master_sha"* ]]'
check "integration/demo tracks origin/integration/demo, not origin/master" \
  '[[ $(g rev-parse --abbrev-ref integration/demo@{upstream}) == origin/integration/demo ]]'
check "the integration worktree is on integration/demo" \
  '[[ $(git -C "$S/integration" symbolic-ref --short HEAD) == integration/demo ]]'
check "each ticket has a worktree on ticket/<n>-<slug>, the slug from its title, based on integration/demo" \
  '[[ $(git -C "$S/wt-1" symbolic-ref --short HEAD) == ticket/1-ticket-1 && $(git -C "$S/wt-2" symbolic-ref --short HEAD) == ticket/2-start-batch-sh-set-up && $(git -C "$S/wt-2" rev-parse HEAD) == "$master_sha" ]]'
check "ticket branches track nothing" \
  '! g rev-parse --abbrev-ref ticket/1-ticket-1@{upstream} >/dev/null 2>&1'

brief=$(cat "$S/BRIEF.md" 2>/dev/null || true)
check "BRIEF.md names the batch, its state directory, branch and tickets" \
  '[[ $brief == "# Implementer brief: demo"* && $brief == *"State directory: \`$S/\`"* && $brief == *"Integration branch: \`integration/demo\`"* && $brief == *"Tickets: #1 #2."* ]]'
check "BRIEF.md lists each ticket with its branch, worktree and title" \
  '[[ $brief == *"- #2 \`ticket/2-start-batch-sh-set-up\`, worktree \`\$S/wt-2\`: start-batch.sh: set up an implementer batch & its brief"* ]]'
check "BRIEF.md keeps the stable sections, with the branch filled in" \
  '[[ $brief == *"## Your worktree"*"git merge-base --is-ancestor integration/demo HEAD"*"## Before you report"*"git merge integration/demo"*"## Report (under 300 words)"*"merge-log line verbatim"* ]]'
check "BRIEF.md has Batch lines slots for shared-file and shared-test owners" \
  '[[ $brief == *$'"'"'\n## Batch lines\n\n- Shared files: '"'"'*$'"'"'\n- Shared tests: which ticket writes each test that spans several tickets'"'"'* ]]'
check "BRIEF.md says how to build: tdd, and stay inside the Key interfaces" \
  '[[ $brief == *"## How to build"*"Call the Skill tool with \`tdd\`"*"Key interfaces"*"## Before you report"* ]]'
check "BRIEF.md has no placeholder left" '[[ $brief != *"{{"* ]]'

# nothing_left <name>: no state directory, no integration branch here or on origin, no worktree.
nothing_left() {
  [[ ! -e $dir/root/$1 && -z $(g branch --list "integration/$1") && -z $(g ls-remote origin "refs/heads/integration/$1") ]] &&
    [[ $(g worktree list | wc -l) -eq 4 ]]
}

run demo 3
check "an existing state directory is refused before anything is fetched" \
  '[[ $status == 2 && $err == *"$S already exists"* && -z $log && ! -e $S/wt-3 && $(g worktree list | wc -l) -eq 4 ]]'

g branch -q integration/taken master
run taken 3
check "an existing local integration branch is refused" \
  '[[ $status == 2 && $err == *"integration/taken already exists"* && -z $log && ! -e $dir/root/taken ]]'
g push -q origin master:refs/heads/integration/elsewhere
run elsewhere 3
check "an integration branch only on origin is refused" \
  '[[ $status == 2 && $err == *"integration/elsewhere already exists"* && -z $log && ! -e $dir/root/elsewhere ]]'

GH_STUB_MISSING=5 run broken 4 5
check "an unfetchable ticket is named and leaves nothing behind" \
  '[[ $status == 1 && $err == *"#5"* ]] && nothing_left broken && [[ -z $(g branch --list "ticket/4-*") ]]'

run again 3 1
check "an existing ticket branch is refused and leaves nothing behind" \
  '[[ $status == 2 && $err == *"ticket/1-ticket-1 already exists"* ]] && nothing_left again'

for bad in "" "demo2" "demo2 x" "demo2 1 1" "bad/name 1" "-x 1"; do
  # shellcheck disable=SC2086
  run $bad
  check "usage error with nothing done: '$bad'" '[[ $status == 2 && $err == *usage:* && -z $log && ! -e $dir/root/demo2 ]]'
done

printf '#!/bin/sh\nexit 1\n' > "$dir/origin.git/hooks/pre-receive"
chmod +x "$dir/origin.git/hooks/pre-receive"
run rejected 3
check "a rejected push deletes the new branch and leaves nothing behind" \
  '[[ $status == 1 && $err == *"can'"'"'t push integration/rejected"* ]] && nothing_left rejected'
rm "$dir/origin.git/hooks/pre-receive"

g push -q origin master:refs/heads/ticket/3-ticket-3
run remote 3
check "a ticket branch only on origin is refused before anything is created" \
  '[[ $status == 2 && $err == *"ticket/3-ticket-3 already exists on origin"* ]] && nothing_left remote'
g push -q origin --delete ticket/3-ticket-3

g remote set-url origin "$dir/nowhere.git"
run unreachable 3
check "an origin that can't be read stops the run before anything is fetched or created" \
  '[[ $status == 1 && $err == *"can'"'"'t list origin'"'"'s branches"* && -z $log && ! -e $dir/root/unreachable && -z $(g branch --list integration/unreachable) ]]'
g remote set-url origin "$dir/origin.git"

# A step after the push fails (wt-9's checkout hook): the run names what it left and how to remove it.
printf '#!/bin/sh\ncase "$PWD" in */wt-9) exit 1;; esac\n' > "$dir/main/.git/hooks/post-checkout"
chmod +x "$dir/main/.git/hooks/post-checkout"
run half 3 9
rm "$dir/main/.git/hooks/post-checkout"
check "a failure after the push says what it left behind" \
  '[[ $status != 0 && $err == *"left behind"* && $err == *"origin/integration/half"* && $err == *"$dir/root/half/wt-9"* && $err == *"ticket/9-ticket-9"* ]]'
check "a failure after the push names each undo command" \
  '[[ $err == *"git worktree remove --force $dir/root/half/wt-9"* && $err == *"git worktree remove --force $dir/root/half/wt-3"* && $err == *"git branch -D"*"ticket/9-ticket-9"* && $err == *"git push origin --delete integration/half"* && $err == *"rm -rf $dir/root/half"* ]]'
undo=$(sed -n -e 's/^  \(git .*\)$/\1/p' -e 's/^  \(rm -rf .*\)$/\1/p' <<<"$err")
(cd "$dir/main" && eval "$undo") >/dev/null 2>&1 || true
check "running the undo commands leaves nothing behind" \
  'nothing_left half && [[ -z $(g branch --list "ticket/9-*") && -z $(g branch --list "ticket/3-*") ]]'

# With no CODEBITE_BATCH_ROOT the state directory is under ~/.cache/implement-spec, shown with ~.
: > "$dir/log"
status=0
out=$(cd "$dir/main" && HOME="$dir/home" PATH="$dir/bin:$PATH" GH_STUB_LOG="$dir/log" \
  env -u CODEBITE_BATCH_ROOT "$script" home 3 2> "$dir/err") || status=$?
err=$(cat "$dir/err")
check "the root defaults to ~/.cache/implement-spec and BRIEF.md shows it with ~" \
  '[[ $status == 0 && $(cat "$dir/home/.cache/implement-spec/home/BRIEF.md") == *"State directory: \`~/.cache/implement-spec/home/\`"* ]]'

(( fail )) && exit 1
echo "PASS: start-batch.sh sets up a batch and refuses one that would clash"
