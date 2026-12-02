#!/usr/bin/env bash
# Whether this checkout's frontend/ has its dependencies (node_modules), which a new worktree lacks
# and without which the lint dies with a stack trace that never says why:
#
#   scripts/frontend-deps.sh            exit 0 when present; else one line naming npm ci, exit 1
#   scripts/frontend-deps.sh --install  run npm ci in frontend/ when they are missing
#
# The pre-commit hook refuses (it never installs unasked); scripts/merge-ticket.sh's frontend_checks
# and --refresh install.
set -euo pipefail

frontend=$(cd "$(dirname "$0")/../frontend" && pwd)
[[ -d "$frontend/node_modules" ]] && exit 0
if [[ "${1:-}" == --install ]]; then
  echo "frontend-deps: $frontend has no node_modules; running npm ci"
  (cd "$frontend" && npm ci)
else
  echo "frontend-deps: $frontend has no node_modules; run: (cd $frontend && npm ci)" >&2
  exit 1
fi
