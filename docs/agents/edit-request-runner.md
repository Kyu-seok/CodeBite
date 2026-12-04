# Edit Request runner: runbook

The runner, `scripts/edit-request-runner.py`, handles at most one Edit Request (GLOSSARY.md) per invocation and exits (labels and rules: `docs/agents/triage-labels.md`, Edit Requests; why: docs/adr/0015). A launchd agent on the admin's Mac starts it at minutes 0, 15, 30 and 45 of every hour while the admin is logged in. launchd runs a start missed while the Mac slept once on wake; nothing runs while it sleeps, and nothing runs anywhere else.

## What keeps master safe

A run's agent works under the admin's own `gh` and git logins, so GitHub is what stops it:

- The repository ruleset "master: changes only through a PR" (id 28737330) blocks a deletion, a force push and any push that isn't a merged PR on master, with no bypass actors. A direct push to master fails on GitHub's side for every client, the agent included.
- What the ruleset allows the admin's login, and only the runner's guard stops: merging a PR (`gh pr merge`, `gh api …/merge`, GraphQL `mergePullRequest`) and dispatching the deploy workflow (`gh workflow run`, `gh api …/dispatches`). The guard is `scripts/edit-request-runner.py --guard`, the run's PreToolUse hook, with the deny rules in `scripts/edit-requests/settings.json`.

The guard is a pattern match over each command, not a sandbox. It sees through quotes, `cd … &&`, `env …` and `bash -c '…'`; refuses any `gh api` that writes (a method other than GET, a field or `--input` without `-X GET`, a GraphQL mutation), a `-c` or `eval` built at run time, a shell reading stdin, and a shell script `origin/master` doesn't have byte for byte; and runs a Python or node file the run wrote only when it starts no git, gh, shell or SSH itself. What a program it lets through does next is out of its sight. Never loosen the ruleset on the guard's account.

## Install

From the main checkout (never a linked worktree: the agent runs the checkout's runner, and a worktree goes away with its branch):

```bash
scripts/edit-request-runner-install.sh            # writes ~/Library/LaunchAgents/com.codebite.edit-request-runner.plist and loads it
scripts/edit-request-runner-install.sh --print    # prints that plist, changes nothing
launchctl print gui/$(id -u)/com.codebite.edit-request-runner   # loaded? last exit code?
```

The template is `scripts/edit-requests/com.codebite.edit-request-runner.plist`. launchd starts a job with a bare PATH, so the install script builds the plist's PATH from where your shell finds `gh`, `claude`, `git`, `node` and the Python 3.12 `scripts/python312.sh` finds (which also runs the runner), then the system directories and docker's; it exits 2 when one is missing. After moving one of those tools (a Homebrew prefix, a new node manager), install again: it replaces the loaded agent. `gh` and `claude` sign in through the login keychain, so the agent works only in your logged-in session.

## Uninstall

```bash
scripts/edit-request-runner-uninstall.sh
```

It unloads the agent and removes its plist; the log stays. A run in progress is stopped with it, leaving its issue's `agent-working` label on (see Clearing a stuck lock).

## Running by hand

```bash
scripts/edit-request-runner.py --dry-run   # prints the one action it would take, changes nothing
scripts/edit-request-runner.py             # takes it
```

Same command as the agent's: one action, then exit. A run by hand while the agent's run is going (or the other way round) prints `another run is in progress` and exits at once.

## Logs

- `~/.cache/edit-requests/logs/runner.log`: what every scheduled run printed, each run starting with an `edit-request-runner <UTC time>` line. It is appended to and never rotated; delete it when it grows.
- `~/.cache/edit-requests/logs/<issue>-<time>.json` and `.stderr`: each headless `claude -p` run's JSON result and stderr.
- `~/.cache/edit-requests/<issue>-<slug>/`: a run's worktree, kept after a failure.

## ntfy topic

The topic is the one line in `~/.config/codebite/ntfy-topic` (outside the repo, as CI keeps its own in the `NTFY_TOPIC` secret). With no such file the runner says `no push sent` in the log and the run still succeeds. Subscribe to the same topic in the ntfy app on the phone.

## Raising the cap

The cap is `daily_cap` in `CONFIG` at the top of `scripts/edit-request-runner.py` (10 a day, counted per UTC day as claims since 00:00 UTC). Change it there and merge; the agent runs the main checkout's file, so pull master into it. While the cap is reached, each waiting approved request gets one comment a UTC day saying it waits until tomorrow; the day is a hidden marker in that comment, so a run by hand and the agent agree. The stale-lock age and the per-kind turn limits are in the same `CONFIG`.

## Clearing a stuck lock

Two locks, neither of which normally needs clearing:

- The process lock, `~/.cache/edit-requests/runner.lock`, is an `flock` the kernel drops when the process that holds it ends, however it ends. If runs keep saying `another run is in progress`, a runner really is running: `lsof ~/.cache/edit-requests/runner.lock` names it, and it ends by itself within the claim timeout (2 hours 50 minutes) or when you kill it. Deleting the file does nothing useful.
- The issue lock, the `agent-working` label: the runner fails a lock older than 3 hours by itself (a comment and `ready-for-human`). To clear one sooner, first make sure no runner holds the process lock (above), then `gh issue edit <n> --remove-label agent-working`; the issue is queued again unless it carries `ready-for-human`.
