# Edit Requests run on the admin's machine, trusted by who approved them

An Edit Request (GLOSSARY.md) is a GitHub issue that a runner on the admin's Mac picks up: a launchd job runs headless `claude -p` every ~15 minutes, takes the oldest approved request, and handles it with the matching repo skill (restate-problem, correct-test-cases, add-diagram, add-walkthrough, add-recall-set). It handles one request at a time, in its own worktree, and the result is always a PR that the admin merges. The agent never merges or deploys. It runs on that Mac because the skills need what only that machine has: the local Postgres and branch servers, Python 3.12 and the Judge0-matching compilers, and a browser for `/dev/diagrams`.

A request is approved only when the issue's author, or whoever added its kind label, has write access to the repo, as the GitHub API reports. The label alone never counts. Issue forms apply their labels automatically, so anyone who opens the form URL could file an issue that already carries a kind label. A public Problem Report therefore becomes an Edit Request only when the admin adds a kind label after reading it. The approval covers the text as it stood: when someone without write access edits the title or body after the approving label went on, the runner takes the label off and asks for it again.

## Considered Options

- **GitHub Actions (claude-code-action on a label).** No machine has to be awake, but CI would need the whole local stack rebuilt (database with every migration, branch servers, compilers, headless browser) just to repeat what the Mac already has.
- **The production server.** It has the data and is always on, but it holds production secrets and data, and an agent there would compete with the judge for resources.
- **Requests stored in CodeBite's database.** This would keep requests private, but adds an endpoint and a queue to build, and loses the issue thread where the agent reports back.

## Consequences

Requests wait while the Mac sleeps. The runner loads its own settings: it may push `edit/<issue>-<slug>` branches, open PRs, and comment on and relabel its issue, and it is denied `gh pr merge`, `scripts/deploy-prod.sh`, `--production` probes, SSH and pushes to `master`. The denials are a pattern match on each command, not a sandbox, so a push to `master` is stopped on GitHub's side: repository ruleset 28737330 lets `master` change only through a PR, for every client. Merging a PR and dispatching the deploy workflow stay the admin login's to do, and only the runner's guard keeps them from the agent. Because the runner acts as the admin's GitHub account, GitHub sends the admin no notifications about its PRs, so it adds `edit-request:ready` and sends an ntfy push instead. It caps itself at 10 requests a day, with a turn limit for each kind.
