# Implementer brief: {{NAME}}

State directory: `{{STATE}}/` (called `$S` below).
Integration branch: `{{BRANCH}}`, worktree `$S/integration` (the orchestrator's; never commit or run anything there).
Tickets: {{TICKETS}}. Each ticket as fetched is `$S/tickets/<n>.json`; its "Agent Brief" is your contract.

{{TICKET_LINES}}

## Your worktree

- Yours is `$S/wt-<n>`, already created from the integration branch. First check `git merge-base --is-ancestor {{BRANCH}} HEAD`; if not, `git reset --hard {{BRANCH}}`.
- Read and edit only under your worktree; the main checkout `{{MAIN_CHECKOUT}}` is shared: never switch, commit or edit there. Read your worktree's `CLAUDE.md` and `docs/agents/parallel-sessions.md` ("Implementer subagents" holds the limits you work under: test scope, `CODEBITE_SKIP_TESTS=1 git commit`, never `--no-verify`, scratch files in `$S/scratch-<n>/`, BSD sed, zsh, `/usr/bin/grep`).

## Batch lines

- Shared files: which ticket owns each file several tickets change.
- Shared tests: which ticket writes each test that spans several tickets' files.

## How to build

- Call the Skill tool with `tdd`. Choose test seams yourself and name them in your report.
- Stay inside the ticket's Key interfaces; name any file outside them in your report.

## Before you report

1. `git merge {{BRANCH}}` into your branch (it may have moved), resolve, rerun the checks your change needs: `scripts/run-script-tests.sh` and `scripts/check-shell.sh` for `scripts/`, `scripts/check-doc-references.py` for docs.
2. Leave the branch committed and clean. Don't push and don't open a PR; the orchestrator merges.
3. Don't close or edit the issue. Anything the ticket asks to be recorded on the PR goes in `$S/pr-notes/<n>.md`.

## Report (under 300 words)

Branch and tip SHA; test seams; what you ran and its result; each acceptance criterion as met / not met with one line of evidence; files touched outside Key interfaces. End with the merge-log line verbatim, `<n>|<branch>|<what changed>|<owed after merge, or ->`, with no `|` inside a field.
