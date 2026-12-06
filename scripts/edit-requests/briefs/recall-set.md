**Recall Set:** follow `.claude/skills/add-recall-set/SKILL.md` in your worktree exactly, for `$slug`. The request may say what the set should drill (a detail, an edge case, a question to reword or drop); with nothing named, the skill decides. When `$slug` already has a Recall Set, change it as the request says and keep the ids of the questions whose meaning stays.

Stop with `wrong_kind`, writing no set, when the request is really about the statement's words or Starter Code names (`edit:restatement`), about a Test Case, including a wrong choice no Test Case catches that the request wants caught (`edit:test-case-correction`), or about a Diagram or a Walkthrough (`edit:diagram`, `edit:walkthrough`).

Checks, all green before you open the PR:
- `CODEBITE_DB=<database> python3 -I scripts/check-recall-set.py $slug` exits 0, every line `ok` (the database from `scripts/dev-branch-servers.sh migrate`; `drop` it before you answer). Branch servers aren't needed.
- `scripts/gradle-test.sh :backend:test --tests '*RecallSetsAreWellFormedTest'`.

Evidence (the PR body's Evidence section):
- The check script's whole output in a code block, each hidden case's `expected …, got …` cut as the skill says.
- The `RecallSetsAreWellFormedTest` run's result line.
- A table of the questions: id, kind, the English prompt, and the right choice's id.
