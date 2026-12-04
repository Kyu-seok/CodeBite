#!/usr/bin/env bash
# Checks scripts/check-script-portability.sh with a table of scratch script tests: each row is a
# tool, a test file's extension, its text (TOOL stands for the tool, so this file never calls one)
# and the hits expected, one `<line>:<tool>` per line or nothing. A call is flagged; a comment, a
# word in prose, a stand-in on PATH or a uname / command -v guard is not. Then the exit codes: 1 on
# a hit, 0 on none, 2 on a missing file.
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/check-script-portability.sh"
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
fail=0
n=0

# row <tool> <ext> <text> <expected hits>: the text goes into a scratch <n>.test.<ext>, TOOL
# replaced by the tool's name.
row() {
  local tool=$1 ext=$2 text=$3 want=$4 file got
  n=$((n + 1))
  file=$dir/$n.test.$ext
  printf '%s\n' "${text//TOOL/$tool}" > "$file"
  got=$("$script" "$file" 2>&1 | sed -E "s|^$file:([0-9]+): ([^ ]+) .*|\1:\2|") || true
  if [[ "$got" != "$want" ]]; then
    printf 'FAIL: row %d (%s, .%s)\n  text:     %s\n  expected: %s\n  got:      %s\n' \
      "$n" "$tool" "$ext" "${text//$'\n'/⏎}" "$want" "$got"
    fail=1
  fi
}

# A plain call, at the start of a line or after a pipe, &&, $(, if or a full path, is a hit.
row plutil     sh 'TOOL -convert json x.plist'                 '1:plutil'
row PlistBuddy sh 'v=$(/usr/libexec/TOOL -c "Print :Label" x)' '1:PlistBuddy'
row launchctl  sh 'set -e
launchctl_ok=1
if TOOL list | grep -q x; then :; fi'                          '3:launchctl'
row defaults   sh 'echo x && TOOL read com.x key'              '1:defaults'
row pbcopy     sh 'echo hi | TOOL'                             '1:pbcopy'
row osascript  sh 'TOOL -e "beep"'                             '1:osascript'
row sw_vers    sh 'ver=$(TOOL -productVersion)'                '1:sw_vers'
row plutil     py 'subprocess.run(["TOOL", "-p", path], check=True)' '1:plutil'
row sw_vers    py 'out = subprocess.check_output("TOOL -productVersion", shell=True)' '1:sw_vers'
row plutil     sh 'TOOL -p a
TOOL -p b'                                                     '1:plutil
2:plutil'

# Not a call: a comment, a word in a message or prose, a longer name.
row plutil     sh '# TOOL is macOS only'                       ''
row defaults   sh 'check "the root TOOL to ~/.cache" x'        ''
row defaults   sh 'echo "FAIL: TOOL must be read"'             ''
row plutil     sh 'my_TOOL_wrapper -p x'                       ''
row plutil     py '# TOOL is macOS only'                       ''
row plutil     py 'print("TOOL missing")'                      ''

# A stand-in on PATH for that tool: a file written or linked under a bin directory, or a function.
row plutil     sh 'printf "#!/bin/sh\n" > "$dir/bin/TOOL"
TOOL -p x'                                                     ''
row launchctl  sh 'TOOL() { echo "$@" >> "$log"; }
TOOL load x'                                                   ''
row plutil     py '(bin_dir / "TOOL").write_text("#!/bin/sh\n")
subprocess.run(["TOOL", "-p", path])'                          ''
# A stand-in for one tool doesn't cover another.
row plutil     sh 'printf "#!/bin/sh\n" > "$dir/bin/pbcopy"
TOOL -p x'                                                     '2:plutil'

# A guard: uname anywhere in the file, or command -v / shutil.which for that tool.
row plutil     sh '[[ $(uname) == Darwin ]] || exit 0
TOOL -p x'                                                     ''
row osascript  sh 'if command -v TOOL >/dev/null; then TOOL -e beep; fi' ''
row plutil     py 'if platform.system() != "Darwin": sys.exit(0)
subprocess.run(["TOOL", "-p", path])'                          ''
row plutil     py 'if shutil.which("TOOL"):
    subprocess.run(["TOOL", "-p", path])'                      ''
# A guard for one tool doesn't cover another.
row plutil     sh 'command -v osascript >/dev/null || exit 0
TOOL -p x'                                                     '2:plutil'

# The message names the file, line and the fix, and the exit codes.
printf 'x\nplutil -p a.plist\n' > "$dir/msg.test.sh"
status=0
out=$("$script" "$dir/msg.test.sh" 2>&1) || status=$?
[[ "$status" == 1 ]] || { echo "FAIL: a hit must exit 1, got $status"; fail=1; }
expected="$dir/msg.test.sh:2: plutil is macOS only, and CI runs script tests on ubuntu-latest: put a stand-in on PATH or guard it with uname or command -v"
[[ "$out" == "$expected"* ]] || { printf 'FAIL: message\n  expected: %s\n  got:      %s\n' "$expected" "$out"; fail=1; }
printf 'echo ok\n' > "$dir/clean.test.sh"
status=0
out=$("$script" "$dir/clean.test.sh" 2>&1) || status=$?
[[ "$status:$out" == "0:" ]] || { echo "FAIL: a clean file must exit 0 silently, got $status: $out"; fail=1; }
status=0
"$script" "$dir/missing.test.sh" >/dev/null 2>&1 || status=$?
[[ "$status" == 2 ]] || { echo "FAIL: a missing file must exit 2, got $status"; fail=1; }

(( fail )) && exit 1
echo "PASS: check-script-portability.sh flags macOS-only calls in script tests ($n rows)"
