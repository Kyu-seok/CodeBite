#!/usr/bin/env bash
# Unloads the Edit Request runner's launchd agent and removes its plist from ~/Library/LaunchAgents
# (scripts/edit-request-runner-install.sh loads it; runbook: docs/agents/edit-request-runner.md).
# A run in progress is stopped with it. Safe to run when nothing is installed. The log stays.
set -euo pipefail

label=com.codebite.edit-request-runner
plist="$HOME/Library/LaunchAgents/$label.plist"
launchctl bootout "gui/$(id -u)/$label" 2>/dev/null || true
rm -f "$plist"
echo "Unloaded $label and removed $plist."
