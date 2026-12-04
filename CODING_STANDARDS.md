# Coding Standards

The rules `/code-review` checks a diff against, alongside `GLOSSARY.md` and `docs/adr/`. Each rule is a judgement call that linting can't catch. Anything mechanical belongs in a check instead (lint, a test, the pre-commit hook or CI).

## Configuration fails at startup

A configuration value the code parses (a split, a pattern, a number with a valid range) is checked where it's bound, in its `@ConfigurationProperties` setter or constructor. A bad value then stops the app from starting, rather than throwing on the first request that reads it. The parsed parts are kept on the properties class, and callers read them there.

_Example:_ `GitHubAppProperties.setSolutionRepositoryTemplate` rejects anything other than `owner/name`, and `solutionRepositoryTemplateOwner()` / `…Name()` hold the parts.

## Compound values have accessors

A value with parts (`owner/name`, `yyyy-MM`, a slug path) is taken apart by one accessor on its type, and every caller uses that accessor. Each `substring`/`split` call site is a separate copy of the format, and the copies drift apart.

_Example:_ `GitHubRepo.name()` gives `codebite-solutions` from `octocat/codebite-solutions`.

## A guard test shows what it catches

A test that guards data (every migrated Diagram, every Test Case) has cases showing wrong data failing it, one for each way the data can go wrong. Passing on today's data says nothing about the check, and a loose comparison passes on anything. Each exception the check allows gets a case just outside it that fails, since an exception is where wrong data slips through: an excuse for a value leaving gets a value arriving under the same excuse.

_Example:_ `DiagramsMatchExamplesTest.aWrongDiagramIsCaught` holds a wrong Diagram for each way one could slip through: one row of a grid, a pinned Diagram under the wrong example, `after` copied from the input.

A guard that decides by parsing text (Markdown, SQL, a log) can also pass wrongly by losing its place: one line read as opening or closing a block, and everything after it is skipped. Its tests include input that is nested, unbalanced or malformed in a way that could make the guard skip what it should catch, and show the thing after it still caught.

_Example:_ `scripts/ship-branch.sh`'s unticked-box check first toggled "inside a code block" on any fence line, so a three-backtick line inside a four-backtick fence hid every real `- [ ]` after it and the PR would have merged (#248). `scripts/ship-branch.test.sh` now puts an unticked box after each such fence shape and expects the merge refused.

## A lookup that permits a delete fails closed

When "it isn't there" is what lets code delete, drop or flush something, a lookup that failed or came back empty for another reason is told apart from one that answered "absent", and stops the run. Read as absent, one failed query makes everything that exists look gone. A test feeds the lookup's failure and expects nothing deleted.

_Example:_ `existing_databases` in `scripts/dev-branch-servers.sh` exits when the database list fails or lacks `postgres`. Before, a failed list read as "no database exists", and `drop <name>` would have deleted a live branch database's Kafka topics and flushed its Redis index (#418).

## A test makes the missing asset it needs

A test that needs a problem without some optional asset (a Walkthrough, a Diagram, a Solution, a Driver for a language) makes that state itself: it renames the problem to a Slug no file is named for, deletes the row, or uses a fixture. It doesn't name a real problem that lacks the asset today, since filling the gaps is ongoing work and the next ticket turns such a test red.

_Example:_ `WalkthroughEndpointTest` renames `rotting-donuts` to a Slug with no Walkthrough file instead of naming `snack-drawer-pair`, which #264 gave one.

The same holds for the wrong data a guard test feeds its check: it builds a small fixture, never edits a real file at a fixed frame, row or key, since regenerating that file moves what the position holds and the case then fails for the wrong reason or passes without testing anything. `WalkthroughsMatchSamplesTest`'s breakage cases each break a Walkthrough they build (`walkthrough(...)`, `step(...)`, `varsFixture()`; #296, #332).

## A highlight marks what its example points at

A Diagram's `highlight` or `highlight_path` marks part of its example's answer, or the inputs the example asks about. A count or a time as the answer usually means no highlight. `.claude/skills/add-diagram/SKILL.md` has the rule; tests check only that a highlight exists in the Diagram.

_Example:_ `lca-bst` highlights `p` and `q`; `count-desk-clusters`, whose answer is a count, highlights nothing.

## views.md states each rule once

`.claude/skills/add-walkthrough/views.md` has one section per Roadmap Category, in Roadmap order, after "Every view" and "Recursion and the call stack". Each bullet is one rule: a shape, how it is drawn, and the tracers that draw it. A Walkthrough that finds a new pattern edits the bullet it refines, or adds one bullet beside it in its category's section. It never adds a section named for a ticket or a second section for a category, and never states a rule another bullet already states: a bullet that needs another section's rule names that section. Two bullets stating one rule drift into two rules, and a reader can't tell which one holds. `scripts/check-doc-references.py` fails on the mechanical part, a `## ` heading with a ticket number or the same heading twice; a repeated rule is left to the reviewer.

_Example:_ the Heap section's "A heap that only orders a search" points to Advanced Graphs, where the rule is. When each ticket of #364 appended a section of its own ("Greedy (#375)", "Dynamic Programming, part 2 (#376)"), the file ended with two Dynamic Programming sections and four heap rules that disagreed.

## A test's background writer gets a file of its own

A test that starts a process in the background with its output redirected to a file gives that process a file no earlier case wrote. The redirection, truncation included, happens in the background too, so a reader started right after can still see the earlier case's lines and pass or fail on them.

_Example:_ three `await_detached` cases in `scripts/dev-branch-servers.test.sh` shared one `$log`; the second read the first's `Branch servers for` line before its own writer had emptied the file, and CI run 45004083219 went red on unchanged code (#439).

## A function called under `||` checks its own steps

Bash turns `set -e` off inside a function called under `||`, `&&`, `if` or `!`, for everything the function runs. Such a function tests each step that can fail and names the one that did; a step left bare falls through to the next line as if it had worked. A test fails one step in the middle and expects the later ones not to run.

_Example:_ `restore_front` in `scripts/deploy-prod.sh`, called as `restore_front || …` in the rollback, went on to publish from the stale image after `build frontend` failed. It now returns at the first failed step, and `scripts/deploy-prod.test.sh` fails the build and expects no publish (#439).

## A doc line about a command is run or traced

A line in `CLAUDE.md`, a skill, `docs/agents/` or a script header that says what a command, flag or script does is checked in review by running it or by reading the code that makes it true, and the review names which. A line copied from another document or an earlier brief is checked like a new one: being written down elsewhere is no evidence, and a plausible sentence reads as true. `scripts/check-doc-references.py` checks only that a named path exists (and that the route and metric tables match the code); whether the sentence about it is true is the reviewer's.

_Example:_ #448 added to `docs/agents/parallel-sessions.md` that an implementer's own containers are kept apart by `docker compose -p ticket<n>`, though both compose files fix each `container_name`, so a second project fails on the name. Copied from an earlier brief, it passed the implementer and the first review; reading the compose files would have caught it. The same part called `scripts/dev-branch-servers.sh migrate` free for any implementer, though it runs Gradle outside `scripts/gradle-test.sh`'s wait.

## A rule change updates the document that states the rule

A change that alters a rule an ADR in `docs/adr/` or `GLOSSARY.md` states updates that document in the same change. The ADR then still says what the code does, and the next reader of either trusts the right one. The review names, for each changed rule, the ADR or glossary entry that states it and the line that now says the new rule.

_Example:_ the #481 review fixes made an Edit Request edited after approval rejected, and made the master ruleset, not the runner's guard, the thing that stops a push to `master`. ADR 0015 states both rules, and the fixes landed without it.
