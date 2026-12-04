#!/usr/bin/env bash
# Fails when a script test calls a macOS-only tool that CI's ubuntu-latest scripts-check doesn't have
# (#491: plutil and PlistBuddy passed on the Mac and turned an integration tip red):
#
#   scripts/check-script-portability.sh            every scripts/*.test.* file
#   scripts/check-script-portability.sh <file>...  those files
#
# The tools: plutil, PlistBuddy, launchctl, defaults, pbcopy, osascript, sw_vers. A call is the tool
# in command position in a shell test (line start, after ; & | ( ` ! { or $(, or after if, then, do,
# exec, command, env, sudo ...), with or without a path; in a .py test, the first item of an argv list
# or the string a subprocess or os.system call runs. Comment lines are skipped, so is the tool's name
# in prose. A file is left alone for a tool when it puts a stand-in for it on PATH (writes, copies or
# links a file whose path ends in /<tool>, or defines a <tool>() function), or guards it (command -v
# <tool>, type -P, hash, shutil.which); a uname or platform.system / sys.platform check anywhere in
# the file leaves the whole file alone. Each call prints one `<file>:<line>: <tool> ...` line.
# The pre-commit hook (for scripts/ changes) and CI's scripts-check run it.
# Exits 1 on any call, 0 on none, 2 on a file that can't be read.
set -euo pipefail

files=("$@")
if (( ${#files[@]} == 0 )); then
  cd "$(dirname "$0")/.." || exit 2
  for f in scripts/*.test.*; do [[ -e "$f" ]] && files+=("$f"); done
fi
(( ${#files[@]} )) || exit 0
for f in "${files[@]}"; do
  [[ -r "$f" ]] || { echo "check-script-portability: cannot read $f" >&2; exit 2; }
done

exec perl -e '
use strict; use warnings;
my @tools = qw(plutil PlistBuddy launchctl defaults pbcopy osascript sw_vers);
my $hits = 0;
for my $file (@ARGV) {
  open(my $fh, "<", $file) or die "check-script-portability: cannot read $file\n";
  my @lines = <$fh>;
  close $fh;
  my $py = $file =~ /\.py$/;
  my @code = map { /^\s*#/ ? "" : $_ } @lines;
  next if grep { /\buname\b|platform\.system\s*\(|\bsys\.platform\b/ } @code;
  for my $t (@tools) {
    my $q = quotemeta $t;
    my $end = qr/(?![\w.-])/;
    next if grep { /\bcommand\s+-v\s+$q$end|\btype\s+-P\s+$q$end|\bhash\s+$q$end|which\(\s*["\x27]$q["\x27]/ } @code;
    next if grep {
      /(?:>|\bcp\b[^;|&]*|\bln\b[^;|&]*)\s*["\x27]?[^\s"\x27]*\/$q$end/
      || /(?:^|[\s;{(])(?:function\s+)?$q\s*\(\)/
      || /\/\s*["\x27]$q["\x27]/
      || /join\([^)]*["\x27]$q["\x27]/
    } @code;
    my $call = $py
      ? qr/\[\s*f?["\x27](?:\S*\/)?$q["\x27]|\b(?:run|call|check_call|check_output|Popen|system|getoutput|getstatusoutput)\(\s*f?["\x27](?:\S*\/)?$q(?=["\x27\s])/
      : qr/(?:^|[;&|(`!{]|\$\(|\b(?:if|elif|then|do|else|while|until|exec|command|env|sudo|xargs|time)\s)\s*(?:[^\s;&|()`]*\/)?$q$end/;
    for my $i (0 .. $#code) {
      next unless $code[$i] =~ $call;
      printf "%s:%d: %s is macOS only, and CI runs script tests on ubuntu-latest: put a stand-in on PATH or guard it with uname or command -v\n",
        $file, $i + 1, $t;
      $hits++;
    }
  }
}
exit($hits ? 1 : 0);
' "${files[@]}"
