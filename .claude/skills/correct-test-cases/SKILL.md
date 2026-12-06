---
name: correct-test-cases
description: Correct a CodeBite problem's Test Cases where a case breaks what the statement promises (two right answers where it says exactly one, an input outside the constraints) or expects a wrong output. Use for a Problem Report of a wrong test case, a correct answer judged Wrong Answer, or a bad case found while working on a problem.
---

# Correct a problem's Test Cases

A **Test Case Correction** (GLOSSARY.md) makes a problem's Test Cases agree with its statement. The statement is the truth: when it is the statement that promises the wrong thing, stop and use `.claude/skills/restate-problem/SKILL.md` instead. Cases are edited in place and past Verdicts stand (docs/adr/0010).

The proof is the problem's **Guarantee** (GLOSSARY.md): a `ProblemGuarantee` in `backend/src/test/java/com/codebite/problem/guarantee/`, written from the statement alone, which `ProblemGuaranteesTest` runs over every case. It must go **red** on the wrong case before you change anything, and green after. A reference solution is no proof: two pointers print one of two right answers and pass the case that has both, which is how two-menu-sum's bad case got in.

Input is a Problem Report (`gh issue view <n>`: the problem, the case's position, the user's output) or a bare slug. Work in your own worktree, per CLAUDE.md. One problem's correction is one commit.

## 1. Read the problem and its cases

1. `scripts/problem-text.sh <slug> --all`: the statement in English and Korean, then every case, hidden ones too, by `order_index`.
2. The Python Driver, `common/src/main/resources/drivers/<slug>/python.py`: how it reads each input line and prints the result.

Done when you can list every promise the statement makes about an input (each constraint, "sorted", "exactly one ...") and say exactly how the Driver prints an answer. Where the statement accepts several answers ("in any order"), that is the one fixed form the Driver prints them in.

## 2. Write the Guarantee and watch it go red

1. Write `<PascalSlug>Guarantee implements ProblemGuarantee` (`TwoMenuSumGuarantee` is the model) and add it to `ProblemGuaranteesTest.GUARANTEES`.
   - `inputViolations`: one check per promise from step 1.
   - `correctOutputs`: every output the statement accepts, printed as the Driver prints it, by brute force. The Grader compares output exactly, so a case is sound only when this set is its expected output alone.
2. `scripts/gradle-test.sh :backend:test --tests '*ProblemGuaranteesTest' --tests '*TestCasePositionsTest'`.
3. For a Problem Report, find the reported case (`order_index` = its position) and look for the user's output among its right answers: a red case's failure lists them, and a green case has one, its expected output.

Done when you know, for the reported case and every other case, whether the Guarantee is red or green on it and whether the user's output is a right answer. Then branch:

- **The user's output is a right answer and the Guarantee is red**: the report is right. Go on to step 3.
- **The user's output is not a right answer**: the case is sound for this report and the user's program is wrong. Reply on the issue with why, and close it. If the Guarantee is red on other cases, correct those (step 3); otherwise commit the Guarantee on its own, as it guards the problem from now on, and stop.
- **Red because the statement promises something the problem never meant** (e.g. a constraint the cases were right to break): stop and Restate.

`TestCasePositionsTest` red on this problem (two cases at one `order_index`) is a defect to correct in the same migration, wherever it came from.

## 3. Write the migration

Create `common/src/main/resources/db/migration/V<next>__correct_<slug_with_underscores>_cases.sql`, `<next>` one above the highest version on `origin/master` in either migration directory.

1. For each red case, the smallest change to its input that restores the promise, keeping its expected output where you can. `UPDATE` it in place, matched by problem, `is_sample`, `order_index` and its old input, so the migration matches nothing if the case already changed:
   ```sql
   UPDATE test_cases SET input = E'[1,3,5,6,9]\n10', expected_output = '[1,5]'
   WHERE problem_id = (SELECT id FROM problems WHERE slug = '<slug>')
     AND is_sample = FALSE AND order_index = 8 AND input = E'[1,3,5,7,9]\n10';
   ```
2. A corrected sample is also an example: update that **Example N** in `problems.description` and the Korean `problem_translations` row, and its Diagram if it has one (`.claude/skills/add-diagram/SKILL.md`). It is also a Walkthrough run when `common/src/main/resources/walkthroughs/<slug>.json` exists: `WalkthroughsMatchSamplesTest` goes red until you rerun the tracer per `.claude/skills/add-walkthrough/SKILL.md` ("When a problem changes") and commit the new JSON in the same commit.
3. Two cases at one `order_index`: move the hidden ones up, as V201 did, before any `UPDATE` that names a case by its position.
4. Head the migration with what was wrong, the change, and the Guarantee that checks it (V202 is the model).

Done when `scripts/gradle-test.sh :backend:test --tests 'com.codebite.problem.*'` is green. `StatementsMatchTestCasesTest` in that run compares every Example with its sample and writes each mismatch, a listed problem's too, to `backend/build/reports/statements/examples.txt`: a corrected sample whose Example you missed shows there.

## 4. Judge it with every reference solution

Write the problem's cases as they stand after your migration to a JSON list of `{input, expected_output}` and run `scripts/judge-local.sh <slug> --cases <that file>`.

Done when every Language with a reference solution is ACCEPTED; `NOT JUDGED` (most problems have only a Python one) is fine. A reference solution that fails now got the old case wrong in the same way: fix `scripts/replay-solutions/<slug>.*` in the same commit.

## 5. Prove the Recall Set again

When the problem has a Recall Set (`common/src/main/resources/recall-sets/<slug>.json`), its code choices were proven against the old cases: judge them against the corrected ones with `python3 -I scripts/check-recall-set.py <slug> --cases <step 4's file>`. Pre-commit runs it only for a changed set, so a correction that leaves the set alone is checked here or nowhere.

Each code choice that flips was leaning on a corrected case:
- **A right choice now fails**: it got the old case wrong as the case did. Fix its snippet in all 4 Languages so it is right, and its `lines` and `explanation` with it.
- **A wrong choice now passes every case**: the corrected case was the only one that caught its mistake. Give it a mistake a remaining case catches, the same kind of slip the question asks about, and rewrite its `explanation` to match; when the question's slip is caught by no case any more, replace the choice.

Any `explanation` or `prompt` that quotes a corrected sample's values follows the new values, English and Korean.

Done when `check-recall-set.py` exits 0, or the problem has no Recall Set.

## 6. Commit and PR

Commit `fix(problem): correct <slug> test cases` with the Guarantee, the migration, any reference solution and any Recall Set change. The PR body states which cases changed and why, says `Fixes #<n>` for a Problem Report, and notes that past Verdicts stand (docs/adr/0010). After the merge, comment on the report that the case is corrected and a resubmission will be judged against it.
