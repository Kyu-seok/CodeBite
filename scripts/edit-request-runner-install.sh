#!/usr/bin/env bash
# Installs and loads the Edit Request runner's launchd agent, which runs
# scripts/edit-request-runner.py at minutes 0, 15, 30 and 45 of every hour while you are logged in
# (once on wake for runs missed in sleep). Runbook: docs/agents/edit-request-runner.md.
#
#   scripts/edit-request-runner-install.sh           write ~/Library/LaunchAgents/<label>.plist and load it
#   scripts/edit-request-runner-install.sh --print   print that plist and change nothing
#
# Run it from the main checkout, never a linked worktree, which goes away with its branch. Running it
# again replaces the loaded agent. launchd starts a job with a bare PATH, so the plist's PATH is built
# here: the directory of each tool a run needs (gh, claude, git, node, and the Python 3.12 that
# scripts/python312.sh finds, which also runs the runner), as this shell finds them, then the
# system directories, then docker's when it is installed. Exits 2, writing nothing, when one of
# those tools is missing. The log is ~/.cache/edit-requests/logs/runner.log, outside the repo.
set -euo pipefail

label=com.codebite.edit-request-runner
repo=$(cd "$(dirname "$0")/.." && pwd -P)
template="$repo/scripts/edit-requests/$label.plist"
print_only=false
case "${1:-}" in
  "") ;;
  --print) print_only=true ;;
  *) echo "usage: $0 [--print]" >&2; exit 2 ;;
esac

if [[ "$(git -C "$repo" rev-parse --path-format=absolute --git-dir)" \
      != "$(git -C "$repo" rev-parse --path-format=absolute --git-common-dir)" ]]; then
  echo "edit-request-runner-install: $repo is a linked worktree; run it from the main checkout" >&2
  exit 2
fi

python=$("$repo/scripts/python312.sh" 2>/dev/null) || {
  echo "edit-request-runner-install: no Python 3.12 or newer found (scripts/python312.sh)" >&2
  exit 2
}
dirs=("$(dirname "$python")")
for tool in gh claude git node; do
  found=$(command -v "$tool") || {
    echo "edit-request-runner-install: $tool isn't on PATH; install it or put it there first" >&2
    exit 2
  }
  dirs+=("$(dirname "$found")")
done
dirs+=(/usr/bin /bin /usr/sbin /sbin)
if found=$(command -v docker); then dirs+=("$(dirname "$found")"); fi
path=""
for dir in "${dirs[@]}"; do
  [[ ":$path:" == *":$dir:"* ]] || path="${path:+$path:}$dir"
done

log="$HOME/.cache/edit-requests/logs/runner.log"
rendered=$(PYTHON="$python" RUNNER="$repo/scripts/edit-request-runner.py" REPO="$repo" \
  RUN_PATH="$path" LOG="$log" perl -pe '
    sub xml { my $v = shift; $v =~ s/&/&amp;/g; $v =~ s/</&lt;/g; $v =~ s/>/&gt;/g; $v }
    s/\@(PYTHON|RUNNER|REPO|LOG)\@/xml($ENV{$1})/ge;
    s/\@PATH\@/xml($ENV{RUN_PATH})/ge;
  ' "$template")

if $print_only; then
  printf '%s\n' "$rendered"
  exit 0
fi

agents="$HOME/Library/LaunchAgents"
plist="$agents/$label.plist"
mkdir -p "$agents" "$(dirname "$log")"
printf '%s\n' "$rendered" > "$plist"
plutil -lint "$plist" >/dev/null
domain="gui/$(id -u)"
launchctl bootout "$domain/$label" 2>/dev/null || true
launchctl bootstrap "$domain" "$plist"
echo "Loaded $label from $plist: the runner starts at minutes 0, 15, 30 and 45."
echo "PATH: $path"
echo "Log: $log"
echo "Check it with: launchctl print $domain/$label"
