"""Tests for scripts/check-recall-set.py, on a throwaway problem and small fixture Recall Sets in a
temporary repository root (with copies of judge-local.sh and the scripts it runs).

Run: python3 -I scripts/check-recall-set.test.py
"""
import json, os, shutil, subprocess, sys, tempfile, unittest
from pathlib import Path

HERE = Path(__file__).parent
COPIED = ["check-recall-set.py", "judge-local.sh", "judge-local.py", "dev-servers-common.sh", "python312.sh", "problem-text.sh"]

DRIVERS = {
    "python.py": "{USER_CODE}\n\na = int(input())\nb = int(input())\nprint(Solution().add(a, b))\n",
    "java.java": "import java.util.*;\n\n{USER_CODE}\n\npublic class Main {\n    public static void main(String[] args) {\n"
                 "        Scanner sc = new Scanner(System.in);\n        int a = sc.nextInt(), b = sc.nextInt();\n"
                 "        System.out.println(new Solution().add(a, b));\n    }\n}\n",
    "javascript.js": "{USER_CODE}\n\nconst [a, b] = require('fs').readFileSync('/dev/stdin', 'utf8').trim().split('\\n').map(Number);\n"
                     "console.log(new Solution().add(a, b));\n",
    "cpp.cpp": "#include <iostream>\nusing namespace std;\n\n{USER_CODE}\n\nint main() {\n    int a, b;\n    cin >> a >> b;\n"
               "    cout << Solution().add(a, b) << endl;\n    return 0;\n}\n",
}
CASES = [{"input": "1\n2", "expected_output": "3", "sample": True},
         {"input": "5\n0", "expected_output": "5", "sample": False}]


def snippets(expr):
    """A Solution class in all four languages whose add returns expr (written in a and b)."""
    return {
        "python": {"source": f"class Solution:\n    def add(self, a, b):\n        return {expr}\n", "lines": [3, 3]},
        "java": {"source": f"class Solution {{\n    int add(int a, int b) {{ return {expr}; }}\n}}\n", "lines": [2, 2]},
        "javascript": {"source": f"class Solution {{\n    add(a, b) {{ return {expr}; }}\n}}\n", "lines": [2, 2]},
        "cpp": {"source": f"class Solution {{\npublic:\n    int add(int a, int b) {{ return {expr}; }}\n}};\n", "lines": [3, 3]},
    }


def choice(choice_id, right, code, languages):
    return {"id": choice_id, "right": right, "code": {l: s for l, s in code.items() if l in languages},
            "explanation": {"en": "-", "ko": "-"}}


def recall_set(right_expr, wrong_exprs, languages=("python",)):
    """A set with one text question (never judged) and one code question."""
    text = lambda i, right: {"id": i, "right": right, "text": {"en": i, "ko": i}, "explanation": {"en": "-", "ko": "-"}}
    return {"questions": [
        {"id": "which-op", "kind": "approach", "prompt": {"en": "?", "ko": "?"},
         "choices": [text("plus", True), text("minus", False), text("times", False)]},
        {"id": "the-sum", "kind": "boundary", "prompt": {"en": "?", "ko": "?"},
         "choices": [choice("a-plus-b", True, snippets(right_expr), languages)]
                    + [choice(i, False, snippets(e), languages) for i, e in wrong_exprs.items()]},
    ]}


VALID = {"a-minus-b": "a - b", "a-times-b": "a * b"}


class CheckRecallSet(unittest.TestCase):
    def setUp(self):
        if subprocess.run([str(HERE / "python312.sh")], capture_output=True).returncode != 0:
            self.skipTest("no Python 3.12 or newer to run the snippets on")
        self.root = Path(tempfile.mkdtemp(prefix="check-recall-set-test-"))
        self.addCleanup(shutil.rmtree, self.root)
        (self.root / "scripts").mkdir()
        for name in COPIED:
            shutil.copy2(HERE / name, self.root / "scripts" / name)
        drivers = self.root / "common/src/main/resources/drivers/add-two"
        drivers.mkdir(parents=True)
        for name, text in DRIVERS.items():
            (drivers / name).write_text(text)
        (self.root / "common/src/main/resources/recall-sets").mkdir(parents=True)
        self.cases = self.root / "cases.json"
        self.cases.write_text(json.dumps(CASES))

    def check(self, recall, env=None):
        (self.root / "common/src/main/resources/recall-sets/add-two.json").write_text(json.dumps(recall))
        return subprocess.run([sys.executable, "-I", str(self.root / "scripts/check-recall-set.py"), "add-two",
                               "--cases", str(self.cases)],
                              capture_output=True, text=True, env={**os.environ, **(env or {})}, timeout=600)

    def test_a_valid_set_passes_with_one_line_per_code_choice_and_language(self):
        r = self.check(recall_set("a + b", VALID))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        for c in ("a-plus-b", "a-minus-b", "a-times-b"):
            self.assertRegex(r.stdout, rf"the-sum/{c}\s+python\s")
        self.assertNotIn("which-op", r.stdout)

    def test_a_sample_case_failure_shows_expected_and_got(self):
        r = self.check(recall_set("a + b", {"a-times-b": "a * b"}))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertRegex(r.stdout, r"the-sum/a-times-b\s+python\s+ok.*on test case 1: expected '3', got '2'")

    def test_a_hidden_case_failure_shows_its_index_only(self):
        r = self.check(recall_set("a + b", {"seven-on-zero": "a + b if b else 7"}))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        line = next(l for l in r.stdout.splitlines() if "seven-on-zero" in l)
        self.assertTrue(line.endswith("on test case 2"), line)
        self.assertNotIn("7", line.split("on test case")[1])

    def test_a_right_choice_failing_a_hidden_case_shows_its_index_only(self):
        r = self.check(recall_set("a + b if b else 7", {"a-times-b": "a * b"}))
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertRegex(r.stdout, r"choice a-plus-b, python: the right choice failed: WRONG_ANSWER on test case 2$")
        self.assertNotIn("got '7'", r.stdout)

    def test_a_wrong_choice_that_passes_every_case_fails_the_set(self):
        r = self.check(recall_set("a + b", {**VALID, "b-plus-a": "b + a"}))
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertRegex(r.stdout, r"question the-sum, choice b-plus-a, python: .*wrong choice passed every case")
        self.assertNotRegex(r.stdout, r"choice a-minus-b")

    def test_a_right_choice_that_fails_a_case_fails_the_set(self):
        r = self.check(recall_set("a - b", {"a-times-b": "a * b"}))
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertRegex(r.stdout, r"question the-sum, choice a-plus-b, python: .*right choice failed: WRONG_ANSWER on test case 1")

    def test_a_wrong_choice_that_does_not_compile_fails_the_set(self):
        if not (shutil.which("javac") and shutil.which("java")):
            self.skipTest("javac not installed")
        r = self.check(recall_set("a + b", {**VALID, "broken": "a +"}, languages=("java",)))
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertRegex(r.stdout, r"question the-sum, choice broken, java: .*fail on a Test Case, not COMPILATION_ERROR")

    def test_a_missing_toolchain_is_not_judged_never_a_failure(self):
        r = self.check(recall_set("a + b", VALID, languages=("python", "cpp")),
                       env={"CXX": str(self.root / "no-such-g++")})
        self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
        self.assertRegex(r.stdout, r"the-sum/a-plus-b\s+cpp\s+NOT JUDGED")
        self.assertRegex(r.stdout, r"the-sum/a-plus-b\s+python\s+ok")
        self.assertNotIn("question the-sum", r.stdout)

    def test_a_failure_outranks_a_missing_toolchain(self):
        r = self.check(recall_set("a - b", {"a-times-b": "a * b"}, languages=("python", "cpp")),
                       env={"CXX": str(self.root / "no-such-g++")})
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)

    def test_a_valid_set_passes_in_every_language(self):
        for tools in (["javac", "java"], ["node"], ["g++"]):
            if not all(shutil.which(t) for t in tools):
                self.skipTest(f"{tools[0]} not installed")
        r = self.check(recall_set("a + b", VALID, languages=("python", "java", "javascript", "cpp")))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(len([l for l in r.stdout.splitlines() if l.strip().startswith("the-sum/")]), 12, r.stdout)

    def test_a_slug_without_a_recall_set_is_not_judged(self):
        r = subprocess.run([sys.executable, "-I", str(self.root / "scripts/check-recall-set.py"), "no-such-slug",
                            "--cases", str(self.cases)], capture_output=True, text=True, timeout=60)
        self.assertEqual(r.returncode, 2)
        self.assertIn("no Recall Set", r.stderr)
        self.assertNotIn("Traceback", r.stderr)


    def test_a_database_that_does_not_answer_is_not_judged(self):
        (self.root / "common/src/main/resources/recall-sets/add-two.json").write_text(json.dumps(recall_set("a + b", VALID)))
        bin_ = self.root / "bin"
        bin_.mkdir()
        (bin_ / "docker").write_text("#!/usr/bin/env bash\necho 'Cannot connect to the Docker daemon' >&2\nexit 1\n")
        (bin_ / "docker").chmod(0o755)
        r = subprocess.run([sys.executable, "-I", str(self.root / "scripts/check-recall-set.py"), "add-two"],
                           capture_output=True, text=True, timeout=60,
                           env={**os.environ, "PATH": f"{bin_}:{os.environ['PATH']}"})
        self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
        self.assertIn("Docker", r.stderr)
        self.assertNotIn("Traceback", r.stderr)


if __name__ == "__main__":
    unittest.main()
