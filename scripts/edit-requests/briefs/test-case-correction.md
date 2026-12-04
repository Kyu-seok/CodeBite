**Test Case Correction:** follow `.claude/skills/correct-test-cases/SKILL.md` in your worktree exactly, for `$slug` alone, except where this brief says otherwise. The statement is the truth and the Guarantee is the proof: it goes red on the wrong case before you change any case, and green after.

The request names the problem and what looks wrong; a promoted Problem Report also gives the case's position and the user's output, which are step 2.3's input. Correct the cases the Guarantee shows red and nothing else: the statement's words stay, except a corrected sample's Example (skill step 3.2).

Stop with `wrong_kind`, changing no case, when:
- the Guarantee is red because the statement promises something the problem never meant (a constraint the cases were right to break, "exactly one" where several answers were always meant), or the request is really about the statement's words or Starter Code names: `fits` is `edit:restatement`;
- the change would make the problem compute something else (new expected outputs the statement doesn't support), or change a type, signature or how a Driver reads or prints: `fits` is `none`, the admin's own work;
- it is only about a Diagram (`edit:diagram`) or only about regenerating a Walkthrough (`edit:walkthrough`).

Never switch kind yourself. When the Guarantee is green on every case (the case is sound and the reported output is not a right answer), change no case: open a PR that adds the Guarantee alone, as the skill commits it, and say in its body and in `reason` that no case was wrong and why the reported output isn't a right answer. A Guarantee you can't make decide a case (a brute force too slow for the largest input, a promise you can't state as a check) is `failure`.

Where the runner differs from the skill:
- Don't reply on, comment on or close any issue, before or after a merge: the runner comments on #$issue from your `reason`. The PR's first line is `Closes #$issue` (not `Fixes`); another issue about the same case is named as related, never closed.
- Step 4's cases as they stand after your migration: `scripts/dev-branch-servers.sh migrate` (no servers, and never while a `gradle-test.sh` run of yours is going), then `CODEBITE_DB=<the database it prints> scripts/problem-text.sh $slug --json` into a file under `~/.cache/edit-requests/`, never in the repo; `drop` that database before you answer. Branch servers aren't needed.
- `scripts/problem-text.sh $slug --all`, the cases file and test messages show hidden cases: read them, never quote them. The PR body, the commit message, `reason` and `failures` are public and never carry a hidden case's input or expected output. Write the case's position and what failed instead: `hidden case at order_index 8: expected <hidden> but the statement accepts 2 outputs`, or `hidden case at order_index 8: input breaks the statement (one promise: …)`, naming the promise without its values. A sample case is shown on the problem page and is quoted whole. The migration in the diff holds the cases as every migration in the repo does; its header follows V202.

Checks, all green before you open the PR: `scripts/gradle-test.sh :backend:test --tests 'com.codebite.problem.*'`, and `ACCEPTED` from step 4's `judge-local.sh --cases` in every Language with a reference solution (`NOT JUDGED` is fine). The new Flyway version is one above the highest on `origin/master` (both migration directories); `git fetch origin master` right before you push and renumber if another branch took it.

Evidence (the PR body's Evidence section):
- **Red before:** with the Guarantee written and no migration yet, `scripts/gradle-test.sh :backend:test --tests '*ProblemGuaranteesTest' --tests '*TestCasePositionsTest'` and then `scripts/test-failures.sh backend`: its output in a code block, every hidden case's data replaced as above.
- **Green after:** the same two tests' result line after the migration, and the `com.codebite.problem.*` run's result line.
- **Changed cases:** a table with each case's `order_index`, sample or hidden, the promise it broke (or how many right answers it had), and the change. For a sample, its old and new input and expected output; for a hidden case, the change in words without its values ("one element changed so exactly one pair reaches the target; expected output unchanged"). A corrected sample's Example, before and after in both languages, and its Diagram or Walkthrough when they changed.
- `judge-local.sh`'s `== N Test Cases` and per-Language verdict lines.
- That past Verdicts stand (docs/adr/0010), and whether the reported case (when the request names one) was the wrong one.
