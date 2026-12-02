# Issue tracker: GitHub

Issues and specs for this repo live as GitHub issues in `Kyu-seok/CodeBite`. Use the `gh` CLI for all operations.

## Conventions

- **Create an issue**: `scripts/gh-ticket.sh --title "..." --body-file body.md [--label <name>]...` prints `#<n>`. Write the body to a file first (a heredoc into the scratchpad).
- **File a finding that names a way past a guard** (auth, a rate limit, validation): `scripts/gh-ticket.sh --private --title "..." --body-file body.md [--severity low|medium|high|critical]` prints the URL of a draft security advisory, which only maintainers can read. The repository is public, so an issue would publish the way in; when unsure whether a finding is one, file it private (#459 was a public issue for forty minutes before it was deleted).
- **Read an issue**: `gh issue view <number> --json number,title,body,labels,comments`.
- **Agent Brief**: the contract for `/implement` and `/code-review`. It is the body when triage filed the issue, and the latest comment headed "Agent Brief" when triage ran on an issue filed earlier, so always fetch `comments` too. Its **Key interfaces** name every command, script and class the change edits, never only the behaviour: `/implement-spec` reads which tickets collide (two editing `scripts/dev-branch-servers.sh`) from them, and #348's tickets mostly lacked them, so the overlaps were rebuilt by reading every ticket. A doc note the brief asks for goes to the skill or `docs/agents/` file for that area; a brief names `CLAUDE.md` only for a pointer to one, since `scripts/check-doc-references.py` holds that file under a byte ceiling. A brief that says what existing code, a script or a command does traces that claim before the issue is filed, by reading the code or running it, and records it under a "**Verified during triage** (date, master `<sha>`):" line saying what holds, as #458's brief does; a claim that turns out false goes into its **Current behavior** instead (#453's brief said `scripts/merge-ticket.sh` already picked checks by path, and it didn't).
- **List issues**: `gh issue list --state open --json number,title,body,labels,comments --jq '[.[] | {number, title, body, labels: [.labels[].name], comments: [.comments[].body]}]'` with appropriate `--label` and `--state` filters.
- **Make an issue a sub-issue of a parent**: `scripts/gh-ticket.sh ... --parent <parent>` for a new one, `gh issue edit <child> --parent <parent>` (or `gh issue edit <parent> --add-sub-issue <child>,<child>`) for an existing one; numbers, not database ids (gh 2.103). If that fails, put `Part of #<parent>` at the top of the child body.
- **Publish several tickets**: one `scripts/gh-ticket.sh --title "..." --body-file <its body> [--parent <n>] [--blocked-by <n>,<n>]` call per ticket, written out one by one in blocker-first order, so a later ticket's `--blocked-by` uses the `#<n>` an earlier call printed. Don't loop over a titles array: the shell is zsh, where arrays start at 1, so a loop over titles and numbered body files pairs each title with the wrong body. A call that exits 1 after printing `#<n>` created the issue but says on stderr which attach or link failed and the `gh issue edit` that retries it.
- **Comment on an issue**: `gh issue comment <number> --body "..."`
- **Open or update a PR**: check `gh pr list --head <branch> --json number` first; if the branch already has a PR, update that one instead of creating another.
- **Edit a PR's or an issue's title or body**: `gh pr edit <n>` / `gh issue edit <n>` with `--title` and `--body-file` (the `gh api --method PATCH` workaround was for gh 2.58).
- **Apply / remove labels**: `gh issue edit <number> --add-label "..."` / `--remove-label "..."`
- **Close**: `gh issue close <number> --comment "..."`

Infer the repo from `git remote -v`; `gh` does this automatically when run inside a clone.

## Pull requests as a triage surface

**PRs as a request surface: no.** _(Set to `yes` if this repo treats external PRs as feature requests; `/triage` reads this flag.)_

When set to `yes`, PRs run through the same labels and states as issues, using the `gh pr` equivalents:

- **Read a PR**: `gh pr view <number> --comments` and `gh pr diff <number>` for the diff.
- **List external PRs for triage**: `gh api --paginate 'repos/{owner}/{repo}/pulls?state=open' --jq '.[] | select(.author_association | IN("OWNER","MEMBER","COLLABORATOR") | not) | {number, title, author: .user.login, author_association, labels: [.labels[].name]}'`.
- **Comment / label / close**: `gh pr comment`, `gh pr edit --add-label`/`--remove-label`, `gh pr close`.

GitHub shares one number space across issues and PRs, so a bare `#42` may be either: resolve with `gh pr view 42` and fall back to `gh issue view 42`.

## When a skill says "publish to the issue tracker"

Create a GitHub issue.

## When a skill says "fetch the relevant ticket"

Read it as in **Read an issue** above.

## Wayfinding operations

Used by `/wayfinder`. The **map** is a single issue with **child** issues as tickets.

- **Map**: a single issue labelled `wayfinder:map`, holding the Notes / Decisions-so-far / Fog body. `gh issue create --label wayfinder:map`.
- **Child ticket**: an issue linked to the map as a GitHub sub-issue (see **Make an issue a sub-issue of a parent**). Where sub-issues aren't enabled, add the child to a task list in the map body and put `Part of #<map>` at the top of the child body. Labels: `wayfinder:<type>` (`research`/`prototype`/`grilling`/`task`). Once claimed, the ticket is assigned to the driving dev.
- **Blocking**: GitHub's **native issue dependencies**, the canonical, UI-visible representation. Add an edge with `scripts/gh-ticket.sh ... --blocked-by <n>,<n>` for a new ticket or `gh issue edit <child> --add-blocked-by <n>` (issue numbers) for an existing one. GitHub reports `issue_dependencies_summary.blocked_by` (open blockers only, the live gate). Where dependencies aren't available, fall back to a `Blocked by: #<n>, #<n>` line at the top of the child body. A ticket is unblocked when every blocker is closed.
- **Frontier query**: list the map's open children (`gh issue list --state open`, scoped to the map's sub-issues / task list), drop any with an open blocker (`issue_dependencies_summary.blocked_by > 0`, or an open issue in the `Blocked by` line) or an assignee; first in map order wins.
- **Claim**: `gh issue edit <n> --add-assignee @me`, the session's first write.
- **Resolve**: `gh issue comment <n> --body "<answer>"`, then `gh issue close <n>`, then append a context pointer (gist + link) to the map's Decisions-so-far.
