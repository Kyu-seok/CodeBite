"""Proves a Recall Set: judges every code choice of every Recall Question, in every Language it is
written in, against the problem's Test Cases, through scripts/judge-local.sh --cases --solution.

  python3 -I scripts/check-recall-set.py <slug>                    # Test Cases from the local database
  CODEBITE_DB=<database> python3 -I scripts/check-recall-set.py <slug>   # a branch's database
  python3 -I scripts/check-recall-set.py <slug> --cases cases.json # Test Cases not in a migration yet

The set is common/src/main/resources/recall-sets/<slug>.json. The right choice must be Accepted on
every case; each wrong choice must fail on a Test Case (a wrong answer, runtime error or time limit:
one that doesn't compile proves nothing). Text choices aren't judged. Prints one line per code choice
and Language, then one line per broken rule naming the question, choice and Language. A failure on a
sample case shows its expected and actual output; one on a hidden case (any case whose "sample" isn't
true) only its index, so the output can go into a PR body as it is.

The Test Cases come from scripts/problem-text.sh --json, which refuses a database missing this
checkout's migrations (CODEBITE_ALLOW_STALE=1 reads it anyway) or one that doesn't answer.
Exits 0 when every choice behaves as the set claims, 1 when one doesn't, 2 when something couldn't be
judged (a missing compiler or interpreter, no Recall Set, or that database refusal), as judge-local.sh
would; a broken rule outranks a choice not judged.
"""
import argparse, json, re, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
EXTENSIONS = {"python": "py", "java": "java", "javascript": "js", "cpp": "cpp"}


def test_cases(slug, cases_file, work):
    """The path of a cases.json for the slug; exits 2 when the database can't give one."""
    if cases_file:
        return cases_file
    done = subprocess.run([str(ROOT / "scripts/problem-text.sh"), slug, "--json"], capture_output=True, text=True)
    if done.returncode != 0:
        sys.stderr.write(done.stderr)
        print(f"check-recall-set: no Test Cases for {slug}, nothing judged", file=sys.stderr)
        sys.exit(2)
    path = work / "cases.json"
    path.write_text(done.stdout)
    return path


def judge(slug, cases, work, question, choice, language, source):
    """(judge-local.sh's exit code, its one-line outcome) for one snippet."""
    solution = work / f"{question}.{choice}.{EXTENSIONS[language]}"
    solution.write_text(source)
    done = subprocess.run([str(ROOT / "scripts/judge-local.sh"), slug, "--cases", str(cases),
                           "--languages", language, "--solution", str(solution)],
                          capture_output=True, text=True)
    outcome = re.search(rf"^\s+{language}\s+(.*)$", done.stdout, re.M)
    outcome = outcome.group(1) if outcome else (done.stderr.strip().splitlines() or ["no output"])[-1]
    return done.returncode, outcome


def hiding_hidden(outcome, cases):
    """outcome with a hidden case's expected and actual output cut, leaving its index."""
    failed = re.match(r"(.* on test case (\d+)):", outcome)
    if failed and not cases[int(failed.group(2)) - 1].get("sample"):
        return failed.group(1)
    return outcome


def broken_rule(right, code, outcome):
    """Why the choice breaks the set's claim, or None."""
    if code == 2:
        return None
    if right:
        return None if code == 0 else f"the right choice failed: {outcome}"
    if code == 0:
        return "a wrong choice passed every case"
    if " on test case " not in outcome:
        return f"a wrong choice must fail on a Test Case, not {outcome}"
    return None


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("slug")
    ap.add_argument("--cases", type=Path, help="a list of {input, expected_output, sample} instead of the database's; a case without sample: true counts as hidden")
    args = ap.parse_args()

    set_file = ROOT / "common/src/main/resources/recall-sets" / f"{args.slug}.json"
    if not set_file.exists():
        print(f"check-recall-set: no Recall Set at {set_file.relative_to(ROOT)}", file=sys.stderr)
        sys.exit(2)
    recall = json.loads(set_file.read_text())

    with tempfile.TemporaryDirectory(prefix="check-recall-set-") as tmp:
        work = Path(tmp)
        cases = test_cases(args.slug, args.cases, work)
        listed = json.loads(Path(cases).read_text())
        runs = [(q["id"], c["id"], c["right"], language, snippet["source"])
                for q in recall["questions"] for c in q["choices"]
                for language, snippet in c.get("code", {}).items()]
        print(f"== {args.slug}: {len(runs)} code choices and Languages to judge", flush=True)
        with ThreadPoolExecutor(max_workers=4) as pool:
            results = pool.map(lambda r: judge(args.slug, cases, work, r[0], r[1], r[3], r[4]), runs)
            broken, missing = [], False
            for (question, choice, right, language, _), (code, outcome) in zip(runs, results):
                outcome = hiding_hidden(outcome, listed)
                why = broken_rule(right, code, outcome)
                missing |= code == 2
                verdict = "NOT JUDGED" if code == 2 else "BROKEN" if why else "ok"
                print(f"  {question + '/' + choice:<48} {language:<11} {verdict:<10} "
                      f"({'right' if right else 'wrong'}) {outcome}", flush=True)
                if why:
                    broken.append(f"question {question}, choice {choice}, {language}: {why}")

    for line in broken:
        print(f"BROKEN: {line}")
    if broken:
        sys.exit(1)
    if missing:
        print("check-recall-set: some choices were NOT JUDGED; install the toolchain and rerun")
        sys.exit(2)
    print(f"check-recall-set: {args.slug} passes")


if __name__ == "__main__":
    main()
