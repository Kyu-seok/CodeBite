#!/usr/bin/env bash
# Tests scripts/edit-request-runner-install.sh and -uninstall.sh in a scratch clone with HOME in a
# temporary directory, stand-in tools on PATH and a stand-in launchctl that only records its
# arguments, so nothing reaches this machine's launchd. The plist each install writes is linted:
# by plutil on macOS, by Python's plistlib where there is none (CI's Linux runner).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
tmp=$(cd "$(mktemp -d)" && pwd -P)  # resolved: the install script resolves its own path
trap 'rm -rf "$tmp"' EXIT

fail() { echo "FAIL: $1" >&2; exit 1; }
LABEL=com.codebite.edit-request-runner

# A main checkout holding only what the scripts read, and a linked worktree of it.
repo="$tmp/CodeBite"
mkdir -p "$repo/scripts/edit-requests"
for f in edit-request-runner-install.sh edit-request-runner-uninstall.sh edit-request-runner.py \
         python312.sh edit-requests/$LABEL.plist; do
  cp "$here/$f" "$repo/scripts/$f"
done
git -C "$repo" init -q
git -C "$repo" -c user.name=t -c user.email=t@t add -A
git -C "$repo" -c user.name=t -c user.email=t@t commit -qm init
git -C "$repo" worktree add -q "$tmp/linked" -b linked

# Stand-in tools, each in a directory of its own, as Homebrew, the system and nvm spread them.
tool() {
  mkdir -p "$tmp/$1"
  printf '#!/bin/sh\n%s\n' "${3:-exit 0}" > "$tmp/$1/$2"
  chmod +x "$tmp/$1/$2"
}
tool brew gh; tool brew python3.12 'echo 3.12'; tool anthropic claude; tool nvm node
# shellcheck disable=SC2016 # expanded by the stand-in, not here
tool launchd launchctl 'echo "$@" >> "$LAUNCHCTL_LOG"'
tools="$tmp/brew:$tmp/anthropic:$tmp/nvm:$tmp/launchd:/usr/bin:/bin:/usr/sbin:/sbin"
# Reads a plist with Python's plistlib: `plist_py <file> lint` or `plist_py <file> <Key:Key:0>`.
plist_py() {
  python3 -c '
import plistlib, sys
with open(sys.argv[1], "rb") as f:
    value = plistlib.load(f)
if sys.argv[2] != "lint":
    for key in sys.argv[2].split(":"):
        value = value[int(key)] if isinstance(value, list) else value[key]
    print(value if not isinstance(value, list) else "\n".join(map(str, value)))
' "$@"
}
if ! command -v plutil >/dev/null; then
  # shellcheck disable=SC2016 # expanded by the stand-in, not here
  tool plutil plutil 'exec python3 -c "import plistlib, sys; plistlib.load(open(sys.argv[1], \"rb\"))" "$2"'
  tools="$tmp/plutil:$tools"
fi
export LAUNCHCTL_LOG="$tmp/launchctl.log"
: > "$LAUNCHCTL_LOG"

# run <script> [args]: in a fresh HOME; sets out, err and code.
home="$tmp/home"
run() {
  local script=$1; shift
  code=0
  out=$(HOME="$home" PATH="${RUN_PATH:-$tools}" /bin/bash "$script" "$@" 2>"$tmp/err") || code=$?
  err=$(cat "$tmp/err")
}

plist="$home/Library/LaunchAgents/$LABEL.plist"
value() { plist_py "$plist" "$1"; }

run "$repo/scripts/edit-request-runner-install.sh"
[[ "$code" == 0 ]] || fail "install should succeed, exit $code: $err"
[[ -f "$plist" ]] || fail "install should write $plist"
if command -v plutil >/dev/null; then
  plutil -lint "$plist" >/dev/null || fail "the installed plist should lint"
else
  plist_py "$plist" lint || fail "the installed plist should load"
fi
[[ "$(value Label)" == "$LABEL" ]] || fail "the label should be $LABEL"
[[ "$(value ProgramArguments:0)" == "$tmp/brew/python3.12" ]] \
  || fail "the runner should run on the 3.12 found at install, got $(value ProgramArguments:0)"
[[ "$(value ProgramArguments:1)" == "$repo/scripts/edit-request-runner.py" ]] \
  || fail "the runner should be the checkout's, got $(value ProgramArguments:1)"
[[ "$(value WorkingDirectory)" == "$repo" ]] || fail "it should run in the checkout"
path=$(value EnvironmentVariables:PATH)
for dir in "$tmp/brew" "$tmp/anthropic" "$tmp/nvm" /usr/bin /bin; do
  [[ ":$path:" == *":$dir:"* ]] || fail "PATH should hold $dir, got $path"
done
[[ ":$path:" != *":$tmp/launchd:"* ]] || fail "PATH should hold only the tools' directories, got $path"
for minute in 0 15 30 45; do
  plist_py "$plist" StartCalendarInterval | /usr/bin/grep -q "'Minute': $minute}" \
    || fail "it should start at minute $minute of every hour (a calendar interval, caught up on wake)"
done
log="$home/.cache/edit-requests/logs/runner.log"
[[ "$(value StandardOutPath)" == "$log" && "$(value StandardErrorPath)" == "$log" ]] \
  || fail "it should log to $log"
[[ -d "$(dirname "$log")" ]] || fail "install should make the log's directory"
uid=$(id -u)
/usr/bin/grep -qx "bootstrap gui/$uid $plist" "$LAUNCHCTL_LOG" \
  || fail "install should bootstrap the agent, launchctl got: $(cat "$LAUNCHCTL_LOG")"
[[ "$out" == *"$log"* ]] || fail "install should say where the log is: $out"

# Installing again replaces the loaded agent.
: > "$LAUNCHCTL_LOG"
run "$repo/scripts/edit-request-runner-install.sh"
[[ "$code" == 0 && "$(head -1 "$LAUNCHCTL_LOG")" == "bootout gui/$uid/$LABEL" ]] \
  || fail "a second install should boot the first out, launchctl got: $(cat "$LAUNCHCTL_LOG")"

# --print writes and loads nothing.
rm -f "$plist"; : > "$LAUNCHCTL_LOG"
run "$repo/scripts/edit-request-runner-install.sh" --print
[[ "$code" == 0 && ! -e "$plist" && ! -s "$LAUNCHCTL_LOG" ]] || fail "--print should write and load nothing"
[[ "$out" == *"<string>$LABEL</string>"* ]] || fail "--print should print the plist"

# A missing tool stops it before anything is written.
RUN_PATH="$tmp/brew:$tmp/nvm:$tmp/launchd:/usr/bin:/bin" run "$repo/scripts/edit-request-runner-install.sh"
[[ "$code" == 2 && ! -e "$plist" && "$err" == *claude* ]] \
  || fail "with no claude on PATH it should exit 2 naming it, got exit $code: $err"

# A linked worktree goes away with its branch: the agent runs from the main checkout only.
run "$tmp/linked/scripts/edit-request-runner-install.sh"
[[ "$code" == 2 && ! -e "$plist" && "$err" == *"main checkout"* ]] \
  || fail "install from a linked worktree should exit 2, got exit $code: $err"

# Uninstall boots it out and removes the plist; a second uninstall has nothing to do.
run "$repo/scripts/edit-request-runner-install.sh"
: > "$LAUNCHCTL_LOG"
run "$repo/scripts/edit-request-runner-uninstall.sh"
[[ "$code" == 0 && ! -e "$plist" ]] || fail "uninstall should remove the plist, exit $code: $err"
/usr/bin/grep -qx "bootout gui/$uid/$LABEL" "$LAUNCHCTL_LOG" || fail "uninstall should boot the agent out"
run "$repo/scripts/edit-request-runner-uninstall.sh"
[[ "$code" == 0 ]] || fail "uninstalling twice should succeed, exit $code: $err"

echo "edit-request-runner-install.test.sh: all passed"
