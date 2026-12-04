**Restatement:** follow `.claude/skills/restate-problem/SKILL.md` in your worktree exactly, for `$slug` alone, except where this brief says otherwise. Its Test Cases are the invariant: every input and expected output stays byte for byte.

Change what the request asks and nothing more. A narrow request ("rename the parameter `nums` to `prices`") changes that name everywhere the skill says a name lives (all 4 Starter Code files, all 4 Drivers, the reference solutions, the description's examples and prose in both languages, a Walkthrough's input lines through its tracer, and the tests and docs `git grep` finds) and nothing else: no other sentence reworded, no new title, no new Slug unless the request asks for one. What step 1 lists as disagreeing with the cases, and an open issue step 1.5 finds, go into the PR body under "Noticed, not changed"; change one only when the request asks for that rewording or a check the skill names stays red without it. A field step 1.3 finds edited through the admin page is always carried in, whatever the request's scope.

Stop with `wrong_kind`, changing nothing, when:
- the request needs any Test Case's input or expected output changed (a sample that should be another case, a case that breaks the statement and should not): `fits` is `edit:test-case-correction` when the statement is right and a case is wrong, `none` when the problem itself would change;
- it changes the problem's shape: a parameter's type, the parameters' number or order, the return type, or how a Driver reads or prints. Names change, shapes don't: `fits` is `none`, the admin's own work;
- it is only about a Diagram (`edit:diagram`) or only about regenerating a Walkthrough (`edit:walkthrough`).

Never switch kind yourself. A Driver that step 1.6 shows failing a correct solution on the unchanged problem is `failure` with the `judge-local.sh` verdict lines, not a fix of yours.

Where the runner differs from the skill:
- Never `scripts/ship-branch.sh` or any merge: step 6 ends when the PR is open. "Several problems in one PR" doesn't apply.
- An open issue step 1.5 finds is named in the PR body as related, never `Closes`: the only `Closes` is #$issue.
- `docs/PROBLEMS_MAPPING.md` lives only in the main checkout, which you never touch. When the Slug or title changes, the PR body's "After merge" line names the row and its new CodeBite Name and Slug for the admin to update.
- Make step 1.3's and step 6's database at `origin/master` in a worktree under `~/.cache/edit-requests/` (`git worktree add --detach ~/.cache/edit-requests/master-$issue origin/master`, `scripts/dev-branch-servers.sh migrate` there); `drop` its database and remove it before you answer. `scripts/prod-text.sh` reads production's public API, which is allowed; nothing else of production is.
- Step 5.5's page is opened in headless Chrome over CDP, per the browser rule above.
- `scripts/problem-text.sh $slug --all` shows hidden cases: read it, never quote it. The PR body, the commit message, `reason` and `failures` are public and never carry a hidden case's input or expected output, nor a `judge-local.sh` failure line that quotes one: write the hidden case's position and what failed instead.

Checks, all green before you open the PR: every check skill step 5 names for this Restatement (step 5.1 alone for a text-only one), and `ACCEPTED` from `judge-local.sh` in every Language with a reference solution. The new Flyway version is one above the highest on `origin/master` (both migration directories); `git fetch origin master` right before you push and renumber if another branch took it.

Evidence (the PR body's Evidence section):
- **Statement, before and after, English and Korean:** `diff -u` of `scripts/problem-text.sh $slug` (no `--all`: the statement and the sample cases, which the problem page already shows) on the `origin/master` database against the branch database (`CODEBITE_DB=<database>` for each; for a new Slug, the new one on the branch side), in a `diff` block.
- **Slug:** `unchanged`, or old → new with the Former Slug row from step 5.2's query output and the `scripts/judge-run.sh <new-slug> --former $slug` lines showing the Former Slug resolves.
- **Starter Code:** `git diff -M origin/master...HEAD -- common/src/main/resources/starters/` verbatim in a `diff` block, or `unchanged`; then the Driver and reference-solution files the commit changed, by path.
- The result lines of each step 5 check you ran, `judge-local.sh`'s `== N Test Cases` and per-Language verdict lines, and step 6's `scripts/prod-text.sh --matches-db` command with its whole output verbatim.
- What users will notice (skill step 6), "Noticed, not changed" and, when the Slug or title changed, "After merge".
