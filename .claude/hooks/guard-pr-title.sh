#!/usr/bin/env bash
# PreToolUse hook (Bash): refuses `gh pr create` / `gh pr edit` with a --title
# whose squash subject scripts/squash-subject.sh refuses ("<title> (#<n>)" over
# 72 characters), the subject scripts/ship-branch.sh merges under and CI's
# pr-title workflow checks. An edit names its PR, so its limit is exact; a new
# PR's number is unknown, so #0000 stands in for it, leaving room for four digits.
# A title the hook cannot read (built from a variable or a command) passes.
# The perl prints the PR number and, on the next line, the title, or nothing.
read_title=$(jq -r '.tool_input.command // ""' | perl -CSDA -0ne '
  exit 0 unless /(?:^|[^\w-])gh\s+pr\s+(create|edit)\b(.*)/s;
  my ($verb, $rest) = ($1, $2);
  exit 0 unless $rest =~ /\s(?:--title|-t)(?:=|\s+)(?:"((?:[^"\\]|\\.)*)"|\x27([^\x27]*)\x27)/;
  my $title = defined $1 ? $1 : $2;
  exit 0 if defined $1 && $title =~ /[\$`]/;
  my $n = ($verb eq "edit" && $rest =~ /^\s+[\x27"]?#?(\d+)\b/) ? $1 : "0000";
  print "$n\n$title";
')
[[ -n $read_title ]] || exit 0
n=${read_title%%$'\n'*}
title=${read_title#*$'\n'}
# Only its "too long" (1) blocks: a missing or broken script lets the command through.
err=$("$(dirname "$0")/../../scripts/squash-subject.sh" "$title" "$n" 2>&1 >/dev/null)
if (( $? == 1 )); then
  echo "Blocked: $err. Shorten the title and run the command again." >&2
  exit 2
fi
