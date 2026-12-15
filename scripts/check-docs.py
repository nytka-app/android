#!/usr/bin/env python3
"""Docs checks for the shop window: links, a sourced comparison, no personal lead, store text limits.

Run from anywhere: python3 scripts/check-docs.py. Exits 1 and prints one line per problem.
"""

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LINK = re.compile(r"(?<!!)\[[^\]]*\]\(([^)\s]+)\)")
DATE = re.compile(r"\b\d{4}-\d{2}-\d{2}\b")
URL = re.compile(r"\]\((https?://|\.{1,2}/|[\w./-]+\.md)")
FIRST_PERSON = re.compile(r"\b(I|I'm|I've|my|me|mine)\b")
problems: list[str] = []


def fail(path: Path, message: str) -> None:
    problems.append(f"{path.relative_to(ROOT)}: {message}")


def slug(heading: str) -> str:
    text = re.sub(r"[`*_]", "", heading.strip().lower())
    text = re.sub(r"[^\w\- ]", "", text)
    return text.replace(" ", "-")


def anchors(path: Path) -> set[str]:
    found = set()
    in_code = False
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("```"):
            in_code = not in_code
        elif not in_code and line.startswith("#"):
            found.add(slug(line.lstrip("#")))
    return found


def markdown_files() -> list[Path]:
    skip = {".git", ".claude", "build", "node_modules"}
    return [p for p in ROOT.rglob("*.md") if not skip & set(p.relative_to(ROOT).parts) and "plans" not in p.parts]


def check_links() -> None:
    for path in markdown_files():
        in_code = False
        for line in path.read_text(encoding="utf-8").splitlines():
            if line.startswith("```"):
                in_code = not in_code
            if in_code:
                continue
            for target in LINK.findall(line):
                if re.match(r"[a-z][a-z0-9+.-]*:", target):
                    continue
                name, _, fragment = target.partition("#")
                dest = (path.parent / name).resolve() if name else path
                if not dest.exists():
                    fail(path, f"link to a missing file: {target}")
                elif fragment and dest.suffix == ".md" and fragment not in anchors(dest):
                    fail(path, f"link to a missing heading: {target}")


def check_comparison() -> None:
    path = ROOT / "docs/explanation/comparison.md"
    rows = [line for line in path.read_text(encoding="utf-8").splitlines() if line.startswith("|")]
    if len(rows) < 4:
        fail(path, "no comparison table")
    for row in rows[2:]:
        cells = [c.strip() for c in row.strip().strip("|").split("|")]
        for cell in cells[1:]:
            if not URL.search(cell) or not DATE.search(cell):
                fail(path, f"cell without a source link and a date: {cell[:60]}")


def check_no_personal_lead() -> None:
    path = ROOT / "README.md"
    text = path.read_text(encoding="utf-8")
    lead = text.split("## What it does", 1)[0]
    lead = re.sub(r"```.*?```", "", lead, flags=re.S)
    for line in lead.splitlines():
        if FIRST_PERSON.search(line):
            fail(path, f"personal voice before 'What it does': {line.strip()[:70]}")
    if re.search(r"\|\s*Users\s*\|", text):
        fail(path, "a 'Users' row in Numbers is a personal count, not a measured claim")


def check_store_text() -> None:
    base = ROOT / "fastlane/metadata/android"
    for locale in base.iterdir():
        short = locale / "short_description.txt"
        full = locale / "full_description.txt"
        if short.exists() and len(short.read_text(encoding="utf-8").strip()) > 80:
            fail(short, "over 80 characters")
        if full.exists() and len(full.read_text(encoding="utf-8")) > 4000:
            fail(full, "over 4000 characters")
        for log in (locale / "changelogs").glob("*.txt"):
            if len(log.read_bytes()) > 500:
                fail(log, "over 500 bytes")


def main() -> int:
    check_links()
    check_comparison()
    check_no_personal_lead()
    check_store_text()
    for line in problems:
        print(line)
    print(f"docs checks: {len(problems)} problem(s)")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
