# Triage Labels

The skills speak in terms of five canonical triage roles. This file maps those roles to the actual label strings used in this repo's issue tracker.

| Label in mattpocock/skills | Label in our tracker | Meaning                                  |
| -------------------------- | -------------------- | ---------------------------------------- |
| `needs-triage`             | `needs-triage`       | Maintainer needs to evaluate this issue  |
| `needs-info`               | `needs-info`         | Waiting on reporter for more information |
| `ready-for-agent`          | `ready-for-agent`    | Fully specified, ready for an AFK agent  |
| `ready-for-human`          | `ready-for-human`    | Requires human implementation            |
| `wontfix`                  | `wontfix`            | Will not be actioned                     |

When a skill mentions a role (e.g. "apply the AFK-ready triage label"), use the corresponding label string from this table.

Edit the "Label in our tracker" column to match whatever vocabulary you actually use.

## Problem Reports

Problem Reports (GLOSSARY.md) come in through the `problem-bug` issue form, labelled `problem-bug` and `needs-triage`: `gh issue list -l problem-bug`. Each names its category in the title and the Category field, by its English label: `problemReport.<category>` in `frontend/src/locales/en/problem.json`. Route by the category:

| Category | Handled by |
| --- | --- |
| `wrongTestCase` | `.claude/skills/correct-test-cases/SKILL.md`, given the issue number |
| `descriptionUnclear` | `.claude/skills/restate-problem/SKILL.md` |
| `starterCodeIssue` | a name in it: `.claude/skills/restate-problem/SKILL.md`; a type, signature or Driver bug: by hand in `common/src/main/resources/{starters,drivers}/<slug>/` |
| `other` | read it and pick a role above |

The admin promotes a report into an Edit Request (GLOSSARY.md) by adding a kind label after reading it: `edit:restatement`, `edit:test-case-correction`, `edit:diagram`, `edit:walkthrough` or `edit:recall-set`. The Edit Request runner then carries out the skill above (docs/adr/0015). Only a label added by someone with write access counts. A report no admin has labelled is never picked up, and nobody besides an admin adds a kind label.

### Verifying a statement claim

A Problem Report's claim about a statement or a Test Case is checked against the database, never against a migration (why, and the `scripts/db-sql.sh` query for a fact across problems: CLAUDE.md, Reading a problem). Read the problem with `scripts/problem-text.sh <slug> --all`; when it refuses a database BEHIND this checkout, run `scripts/dev-branch-servers.sh migrate` (a migrated branch database in seconds, no servers) and rerun with the `CODEBITE_DB` it prints. The exemption sets in `StatementsMatchTestCasesTest` (backend) are the list of known statement defects: a claim they already name is a known defect, not news. When a ticket proposes a new check, triage runs the check against master in a scratch worktree before sizing the batch: #192 was sized at seven problems, and the check found 55.

### Verifying a Judge0 claim

A claim that Judge0 accepts, rejects or treats some code differently is confirmed on a real Judge0 before the issue leaves `needs-triage`: `JUDGE0_URL=<url> scripts/judge-probe.sh <language> <file>` sends one whole program the way CodeBite does and prints Judge0's status and compile output (its header has the exit codes). `scripts/judge-local.sh` and local compilers are evidence about the local judge only. `JUDGE0_URL` is the dev Judge0, the address the dev profile and the branch servers use; where it doesn't answer, `--production` reaches the judge through the server and needs the maintainer's go-ahead each time. #337 reproduced the local half of such a claim, and a branch was built before one production Run showed Judge0 accepts the code with a warning.

## Edit Requests

An Edit Request filed directly comes in through the `edit-request` issue form (`.github/ISSUE_TEMPLATE/edit-request.yml`), whose own labels are only `edit-request` and `needs-triage`, never a kind label: `gh issue list -l edit-request`. The admin's button on the problem page adds the kind label through the form's URL, and the runner acts on it only when the issue's author, or whoever added the label, has write access. Its labels:

| Label | Meaning |
| --- | --- |
| `edit-request` | An Edit Request |
| `edit:restatement`, `edit:test-case-correction`, `edit:diagram`, `edit:walkthrough`, `edit:recall-set` | Its kind, exactly one: the skill the runner follows |
| `agent-working` | The runner has claimed it; one at a time |
| `edit-request:ready` | Its PR is up and waits on the admin's review |

A request that doesn't fit its kind loses the kind label and gets `needs-info`; a run that fails gets `ready-for-human`.

The runner, `scripts/edit-request-runner.py` (`--dry-run` prints what it would do), looks at every open issue carrying `edit-request` or any kind label, so a promoted Problem Report counts without `edit-request`. Running it on a schedule (install, logs, the cap, a stuck lock): `docs/agents/edit-request-runner.md`.
