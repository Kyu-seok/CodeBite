---
name: add-recall-set
description: Write a CodeBite problem's Recall Set (its multiple-choice Recall Questions on approach, boundaries, edge cases and complexity, in English and Korean, code choices in four Languages) and prove every code choice against the Test Cases. Use when a problem should get a Recall Set, or its Recall Set needs rewriting.
---

# Add a Recall Set

A **Recall Set** (GLOSSARY.md) is `common/src/main/resources/recall-sets/<slug>.json`, filed under the problem's current Slug. Its format is the class comment of `backend/src/test/java/com/codebite/problem/RecallSetsAreWellFormedTest.java`; `common/src/main/resources/recall-sets/snack-drawer-pair.json` is the worked example, and its wording and Korean style are the ones to match. Why the answers are proven by running them: docs/adr/0016.

A user sees 4 of the set's questions in a Recall, one at a time, the choices shuffled, and right after each answer the explanation of the choice they picked. Every question therefore stands alone, and every choice's explanation makes sense read on its own.

## 1. Read the problem

1. `scripts/dev-branch-servers.sh migrate` from your worktree prints a migrated database; read the problem with `CODEBITE_DB=<it> scripts/problem-text.sh <slug>` (English and Korean statement, samples, constraints). `--all` shows every Test Case: read them, quote only the samples.
2. Read the reference solution, `scripts/replay-solutions/<slug>.py` (and `.java`, `.js`, `.cpp` where they exist), and the Starter Code in `common/src/main/resources/starters/<slug>/`: every snippet keeps the Starter Code's class, method names and signature for its Language. The Driver in `common/src/main/resources/drivers/<slug>/` shows what each Language already imports.

Done when you can state the approach the reference solution takes, its time and extra memory, the details a solver gets wrong in it (a loop bound, `<` against `<=`, an initial value, where the answer is updated, the order of two steps), and the inputs that break a naive version.

## 2. Write the questions

Write 6 to 10 questions, covering all four kinds: `approach`, `boundary`, `edge-case`, `complexity`. Why questions ("why does the greedy choice work") are not written yet.

- **Ids.** Each question's `id` is a short hand-written slug of what it asks (`check-before-store`, `loop-bound`); each choice's `id` is neutral, `a`, `b`, `c`, `d` in the order written, never a slug of what it says (`stops-early` gives the answer away wherever an id shows; the page itself gets opaque tokens). The first two sets predate this. Users' answer history is filed under the question's id: rewording a question keeps it, changing what it asks gives it a new one.
- **Approach.** Name the constraint that leaves exactly one choice right: the input size against a time limit, a memory bound, sorted input, original indices kept. Two approaches that would both pass the Test Cases make one of them a right answer marked wrong, so the prompt rules the other out by name ("in a single pass", "with O(1) extra memory"). Never ask for "the best" or "the most efficient" approach.
- **Boundary.** Code choices that differ in exactly one detail of the right approach: one loop bound, one comparison, one initial value, one step moved. The prompt says which version of the solution and which detail it asks about.
- **Edge case.** A naive version described in the prompt in a sentence, and the input that breaks it; text choices, with the wrong ones being inputs that version handles.
- **Complexity.** The right approach's time and extra memory in terms of the statement's own sizes; text choices.
- **Wrong choices** are mistakes a solver plausibly makes: an off-by-one, a missed case, a neighbouring technique that fails here. Each explanation says why that choice is right or wrong for this problem, in one or two sentences.
- **Text** is in English and Korean (`en`, `ko`), the Korean in the 합니다 style of the problem's own Korean statement and the pilot set, with the problem's own Korean terms.

A code choice is a snippet in each of `python`, `java`, `javascript` and `cpp`:
- `source` is a whole `Solution` class that goes into the Driver as it is: the reference solution's approach with the question's one detail changed, every Language the same algorithm with the same mistake.
- `lines` is the 1-based inclusive range the page shows: the lines that differ between the choices plus a line or two of context, under 10 lines where the code allows.
- A wrong snippet must fail on a Test Case (wrong answer, runtime error or time limit). A mistake no Test Case catches can't be proven: pick another mistake, since adding a Test Case is a Test Case Correction, not part of a Recall Set. A snippet that doesn't compile proves nothing.

Done when every question is one of the four kinds, all four kinds appear, every prompt reads as the only thing on the screen, and every choice has its English and Korean text or all four snippets, and its English and Korean explanation.

## 3. Prove it

Run both, fix what they report, and rerun until both pass:

1. `CODEBITE_DB=<database> python3 -I scripts/check-recall-set.py <slug>` judges every code choice in every Language against the problem's Test Cases: the right one Accepted on every case, each wrong one failing a case. `BROKEN` names the question, choice and Language; a wrong choice that passes every case is replaced by a mistake the Test Cases catch.
2. `scripts/gradle-test.sh :backend:test --tests '*RecallSetsAreWellFormedTest'` checks the structure and that every snippet defines the Starter Code's methods.

Done when the script prints `check-recall-set: <slug> passes` (exit 0, no `NOT JUDGED`) and the test is green. Then `scripts/dev-branch-servers.sh drop`.

Commit `feat(recall): Recall Set for <slug>`. The PR body shows the script's whole output in a code block under Evidence, with the test's result line, so the reviewer judges only the questions' wording; the script names a hidden Test Case by its index only, so the output goes in as it is.
