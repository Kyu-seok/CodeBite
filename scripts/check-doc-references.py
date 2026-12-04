#!/usr/bin/env python3
"""Fails when an agent-facing document points at something that isn't there.

Two kinds of pointer are checked:

* a repo path in inline backticks (`scripts/judge-local.sh`, `.claude/skills/x/SKILL.md`) in
  CLAUDE.md, GLOSSARY.md, CODING_STANDARDS.md, .claude/skills, .claude/agents, docs/agents and the
  design docs agents are sent to (docs/DRIVER_CODE.md, SUBMISSION_FLOW.md, SYSTEM_DESIGN.md), and
  the implementer brief template scripts/start-batch-brief.md, must
  exist, at the repo root or, for a package like `common/time/`, under a Java source root.
  Skipped: paths with a placeholder (<slug>, {slug}, *, ..., …), gitignored ones (`infra/.env`),
  fenced code blocks, and ADRs, which record what was true when they were written.
* a term cited as "Term (GLOSSARY.md)" in those documents, ADRs or source comments must be a
  **Term**: entry or a ### section of GLOSSARY.md (a leading article and a plural -s are allowed).

Agents trust pointers, so a dangling one costs a search, or worse, a wrong guess: a branch that
cites a glossary entry or skill another branch adds would merge with a dangling pointer.
A third check keeps the same documents' tables whole: a line that is neither blank nor a row
between two rows of a table (a paragraph pasted into the middle) cuts the rows after it off.
A fourth keeps CLAUDE.md under CLAUDE_MD_CEILING bytes: it loads on every turn of every session,
so layout and reference belong in docs/agents/ behind a pointer (#151).
A fifth keeps the add-walkthrough skill's views.md to one section per category (CODING_STANDARDS.md,
"views.md states each rule once"): a `## ` heading there carries no ticket number ("Greedy (#375)") and never
repeats another. A fenced `## ` line counts too: skipping fences would let one left open hide every
heading after it. Whether two bullets state one rule is left to the reviewer.
A sixth and a seventh keep two docs/agents/ tables matched to the code they describe, both ways:
every route in frontend/src/App.tsx is a row of frontend.md's Routes table and every row a route,
and every "codebite.<name>" metric in the backend, worker and common main sources is a row of
monitoring.md's Custom Metrics table and every row such a metric. A route nested in a pathless
layout route (all of App.tsx's today) is its path with a leading slash; an index route is `/`.

    scripts/check-doc-references.py [repo-root]

Exits 1 and lists each problem as file:line.
"""
import re
import subprocess
import sys
from pathlib import Path

DOCS = ["CLAUDE.md", "GLOSSARY.md", "CODING_STANDARDS.md",
        ".claude/skills/**/*.md", ".claude/agents/*.md", "docs/agents/*.md",
        "docs/DRIVER_CODE.md", "docs/SUBMISSION_FLOW.md", "docs/SYSTEM_DESIGN.md",
        "scripts/start-batch-brief.md"]
RECORDS = ["docs/adr/*.md"]
PACKAGE_ROOTS = ["common/src/main/java/com/codebite", "backend/src/main/java/com/codebite",
                 "worker/src/main/java/com/codebite/worker"]
SOURCES = ["frontend/src/**/*.ts", "frontend/src/**/*.tsx",
           "backend/src/**/*.java", "common/src/**/*.java", "worker/src/**/*.java"]
TOP_DIRS = (".claude", ".github", ".githooks", "backend", "common", "frontend", "worker", "infra", "scripts", "docs")

INLINE_CODE = re.compile(r"`([^`\n]+)`")
FENCE = re.compile(r"^\s*(```|~~~)")
PLACEHOLDER = re.compile(r"[<>{}*$]|\.\.\.|…")
PATH = re.compile(r"^(?:%s)/[^\s]*$" % "|".join(re.escape(d) for d in TOP_DIRS))
GLOSSARY_CITE = re.compile(r"(?:\*\*)?([A-Z][a-z]+(?: [A-Z][a-z]+)*)(?:\*\*)? \(GLOSSARY\.md\)")
GLOSSARY_ENTRY = re.compile(r"^(?:\*\*(.+?)\*\*:|#{2,} (.+?)\s*)$", re.M)
ARTICLE = re.compile(r"^(?:A|An|The|Each|Every) ")
TABLE_ROW = re.compile(r"^\s*\|")
# CLAUDE.md's size after #151 (22.3KB) plus about ten percent headroom, to a whole KB. Raising it is
# a decision to make on purpose, in its own commit, not a fix for a check that went red.
CLAUDE_MD_CEILING = 25_000
VIEWS = ".claude/skills/add-walkthrough/views.md"
SECTION_HEADING = re.compile(r"^##\s+(.*?)\s*$")
TICKET = re.compile(r"#\d+")
VIEWS_ADVICE = ("a new pattern edits the bullet it refines or adds one beside it in its category's section "
                "(CODING_STANDARDS.md, \"views.md states each rule once\")")
APP = "frontend/src/App.tsx"
ROUTES_DOC, ROUTES_HEADING = "docs/agents/frontend.md", "## Routes"
ROUTE_PATH = re.compile(r'\bpath="([^"]+)"')
ROUTE_INDEX = re.compile(r"<Route\s+index\b")
METRICS_DOC, METRICS_HEADING = "docs/agents/monitoring.md", "## Custom Metrics"
METRIC_SOURCES = ["backend/src/main/**/*.java", "worker/src/main/**/*.java", "common/src/main/**/*.java"]
METRIC = re.compile(r'"(codebite\.[A-Za-z0-9_.]+)"')
ROW_KEY = re.compile(r"^\|\s*`([^`]+)`\s*\|")


def files(root, patterns):
    seen = set()
    for pattern in patterns:
        for path in sorted(root.glob(pattern)):
            if path.is_file() and "node_modules" not in path.parts and path not in seen:
                seen.add(path)
                yield path


def known_terms(root):
    glossary = root / "GLOSSARY.md"
    if not glossary.exists():
        return set()
    return {entry or heading for entry, heading in GLOSSARY_ENTRY.findall(glossary.read_text())}


def is_term(cited, terms):
    for candidate in (cited, ARTICLE.sub("", cited)):
        if candidate in terms or (candidate.endswith("s") and candidate[:-1] in terms):
            return True
    return False


def path_problems(root, path, text):
    in_fence = False
    for number, line in enumerate(text.splitlines(), 1):
        if FENCE.match(line):
            in_fence = not in_fence
            continue
        if in_fence:
            continue
        for span in INLINE_CODE.findall(line):
            span = span.strip()
            if not PATH.match(span) or PLACEHOLDER.search(span):
                continue
            target = re.sub(r":\d+$", "", span).rstrip("/")
            if not exists(root, target):
                yield f"{path.relative_to(root)}:{number}: `{span}` does not exist"


def exists(root, target):
    if (root / target).exists() or any((root / base / target).exists() for base in PACKAGE_ROOTS):
        return True
    # A folder-only rule (`build/`) matches a path that isn't on disk only when it ends in a slash,
    # so a clean checkout (CI) would miss what this machine's build output lets through.
    return any(subprocess.run(["git", "-C", str(root), "check-ignore", "-q", path], check=False).returncode == 0
               for path in (target, target + "/"))


def glossary_problems(root, path, text, terms):
    for number, line in enumerate(text.splitlines(), 1):
        for cited in GLOSSARY_CITE.findall(line):
            if not is_term(cited, terms):
                yield f"{path.relative_to(root)}:{number}: \"{cited}\" is not a GLOSSARY.md entry"


def table_problems(root, path, text):
    lines = text.splitlines()
    in_fence = False
    for number, line in enumerate(lines, 1):
        if FENCE.match(line):
            in_fence = not in_fence
            continue
        if in_fence or not line.strip() or TABLE_ROW.match(line):
            continue
        before = lines[number - 2] if number >= 2 else ""
        after = lines[number] if number < len(lines) else ""
        if TABLE_ROW.match(before) and TABLE_ROW.match(after):
            yield f"{path.relative_to(root)}:{number}: splits a table (the rows after it are cut off)"


def size_problems(root):
    claude_md = root / "CLAUDE.md"
    if not claude_md.exists():
        return
    size = claude_md.stat().st_size
    if size > CLAUDE_MD_CEILING:
        yield (f"CLAUDE.md: {size} bytes is over the {CLAUDE_MD_CEILING}-byte ceiling; it loads on every "
               "turn, so move layout or reference to docs/agents/ behind a pointer (raising "
               "CLAUDE_MD_CEILING is a decision to make on purpose)")


def heading_problems(root):
    views = root / VIEWS
    if not views.exists():
        return
    first_line = {}
    for number, line in enumerate(views.read_text().splitlines(), 1):
        heading = SECTION_HEADING.match(line)
        if not heading:
            continue
        title = heading.group(1)
        if TICKET.search(title):
            yield f"{VIEWS}:{number}: heading \"{title}\" carries a ticket number: {VIEWS_ADVICE}"
        folded = " ".join(title.casefold().split())
        if folded in first_line:
            yield f"{VIEWS}:{number}: heading \"{title}\" repeats line {first_line[folded]}: {VIEWS_ADVICE}"
        first_line.setdefault(folded, number)


def section_rows(path, heading):
    """(first cell, line) of each table row under `heading`, up to the next `## ` heading."""
    if not path.exists():
        return {}
    rows, inside = {}, False
    for number, line in enumerate(path.read_text().splitlines(), 1):
        if line.startswith("## "):
            inside = line.strip() == heading
        elif inside and (key := ROW_KEY.match(line)):
            rows.setdefault(key.group(1), number)
    return rows


def route_problems(root):
    app = root / APP
    if not app.exists():
        return
    routes = {}
    for number, line in enumerate(app.read_text().splitlines(), 1):
        for path in ROUTE_PATH.findall(line):
            routes.setdefault(path if path.startswith("/") or path == "*" else "/" + path, number)
        if ROUTE_INDEX.search(line):
            routes.setdefault("/", number)
    rows = section_rows(root / ROUTES_DOC, ROUTES_HEADING)
    for path, number in routes.items():
        if path not in rows:
            yield f"{APP}:{number}: route `{path}` has no row in {ROUTES_DOC}'s Routes table (a new route is a row there)"
    for path, number in rows.items():
        if path not in routes:
            yield f"{ROUTES_DOC}:{number}: route `{path}` is not declared in {APP}"


def metric_problems(root):
    metrics = {}
    for path in files(root, METRIC_SOURCES):
        for number, line in enumerate(path.read_text().splitlines(), 1):
            for name in METRIC.findall(line):
                metrics.setdefault(name, f"{path.relative_to(root)}:{number}")
    rows = {key: number for key, number in section_rows(root / METRICS_DOC, METRICS_HEADING).items()
            if key.startswith("codebite.")}
    for name, where in metrics.items():
        if name not in rows:
            yield (f"{where}: metric `{name}` has no row in {METRICS_DOC}'s Custom Metrics table "
                   "(a new or changed metric is a row there)")
    for name, number in rows.items():
        if name not in metrics:
            yield f"{METRICS_DOC}:{number}: metric `{name}` is not registered in backend, worker or common main sources"


def problems(root):
    terms = known_terms(root)
    yield from size_problems(root)
    yield from heading_problems(root)
    yield from route_problems(root)
    yield from metric_problems(root)
    for path in files(root, DOCS):
        text = path.read_text()
        yield from path_problems(root, path, text)
        yield from glossary_problems(root, path, text, terms)
        yield from table_problems(root, path, text)
    for path in files(root, RECORDS + SOURCES):
        yield from glossary_problems(root, path, path.read_text(), terms)


def main(argv):
    root = Path(argv[1] if len(argv) > 1 else Path(__file__).resolve().parent.parent).resolve()
    found = list(problems(root))
    for problem in found:
        print(problem)
    if found:
        print(f"check-doc-references: {len(found)} problem(s)", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
