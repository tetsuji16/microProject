#!/usr/bin/env python3
"""Find, and optionally delete, commented-out Java code in main sources.

A line counts as commented-out code when it is a whole-line ``//`` comment
whose text reads as a Java statement, declaration, or brace rather than prose.
Runs of such lines are treated together, so a commented-out ``if`` block goes
as one unit.  Lines that stay are listed with the reason they were kept.

The check is conservative: prose that happens to end with a semicolon is not
reported, and comments inside ``/* ... */`` blocks are left alone.
"""

from __future__ import annotations

import argparse
import re
import sys
from dataclasses import dataclass
from pathlib import Path


# Paths that hold the POD/MPO readers, compatibility adapters, or third-party
# derived code.  Issue #953 keeps these out of the clean-up.
EXCLUDED_PARTS = (
    "/microproject_contrib/",
    "/exchange/serialize/",
    "/pod/",
    "/mpo/",
)

KEYWORD_START = re.compile(
    r"^(?:(?:if|for|while|switch|catch|synchronized)\s*\("
    r"|(?:\}\s*)?(?:else|try|finally|do)\b(?!\s+[a-z]{3,}\s+[a-z])"
    r"|(?:return|throw)\b(?!\s+[a-z]{2,}\s+[a-z]{2,}\s+[a-z])"
    r"|(?:break|continue)\s*;"
    r"|(?:case\s+[\w.]+|default)\s*:"
    r"|(?:this|super)\s*[.(]"
    r"|new\s+[A-Z])"
)
MODIFIER_START = re.compile(
    r"^(?:public|protected|private|static|final|abstract|synchronized|transient|volatile)\b"
)
DECLARATION = re.compile(
    r"^(?:(?:final|static|private|protected|public|transient|volatile)\s+)*"
    r"[A-Za-z_][\w.]*(?:<[\w.<>?, \[\]]*>)?(?:\[\])*\s+[A-Za-z_]\w*\s*(?:=.*)?;$"
)
CALL_OR_ASSIGNMENT = re.compile(r"^[A-Za-z_][\w.\[\]<>]*\s*(?:\(.*\)|[-+*/]?=.*|\+\+|--)\s*;$")
CHAINED_CALL = re.compile(r"^[A-Za-z_][\w.\[\]]*(?:\(.*\))?(?:\.[A-Za-z_]\w*\(.*\))+\s*;$")
BRACES = re.compile(r"^[{}\s;)]*(?:else\b.*)?$")
ANNOTATION = re.compile(r"^@[A-Za-z_]\w*(?:\(.*\))?$")
SENTENCE = re.compile(r"[a-z]{2,}[.,:!?]\s+[A-Za-z]|\b(?:TODO|FIXME|XXX|NOTE|HACK)\b")
WORD = re.compile(r"[A-Za-z]{2,}")


def comment_text(line: str) -> str | None:
    stripped = line.strip()
    if not stripped.startswith("//"):
        return None
    return stripped.lstrip("/").strip()


def strip_trailing_comment(text: str) -> str:
    """Drop a trailing ``// note`` that sits outside string literals."""
    quote = None
    index = 0
    while index < len(text) - 1:
        ch = text[index]
        if quote:
            if ch == "\\":
                index += 2
                continue
            if ch == quote:
                quote = None
        elif ch in "\"'":
            quote = ch
        elif text.startswith("//", index):
            return text[:index].rstrip()
        index += 1
    return text


def is_code(text: str) -> bool:
    """Return True when the comment text reads as Java code."""
    text = strip_trailing_comment(text)
    if not text:
        return False
    if re.match(r"^\}\s*(?:else|catch|finally)\b", text):
        return True
    if SENTENCE.search(text) and not text.endswith((";", "{", "}")):
        return False
    if text.startswith(("$NON-NLS", "$FALL-THROUGH", "CHECKSTYLE", "NOPMD", "@formatter", "region", "endregion")):
        return False
    if BRACES.match(text) and any(ch in text for ch in "{}") and len(WORD.findall(text)) <= 2:
        return True
    if ANNOTATION.match(text):
        return True
    if text in ("else", "try", "finally", "do"):
        return True
    ends_like_code = text.endswith((";", "{", "}", ")"))
    if not ends_like_code:
        return False
    if text.endswith(";"):
        if DECLARATION.match(text) or CALL_OR_ASSIGNMENT.match(text) or CHAINED_CALL.match(text):
            return True
        if KEYWORD_START.match(text) or MODIFIER_START.match(text):
            return not _reads_as_prose(text)
        if "(" in text and ")" in text and not _reads_as_prose(text):
            return True
        if text.endswith(");") and text.count(")") > text.count("(") and not _reads_as_prose(text):
            return True
        return False
    if KEYWORD_START.match(text):
        return not _reads_as_prose(text)
    if MODIFIER_START.match(text):
        return ("(" in text or text.endswith(("{", "}"))) and not _reads_as_prose(text)
    if text.endswith("{") and "(" in text and ")" in text:
        return not _reads_as_prose(text)
    return False


STRING_LITERAL = re.compile(r'"(?:[^"\\]|\\.)*"')
PROSE_RUN = re.compile(r"\b[a-z]+ [a-z]+ [a-z]+ [a-z]+\b")


def _reads_as_prose(text: str) -> bool:
    bare = STRING_LITERAL.sub('""', text)
    if PROSE_RUN.search(bare) and "=" not in bare and not re.search(r"\w\.\w+\(", bare):
        return True
    code_marks = sum(text.count(ch) for ch in "(){};=[]<>\"")
    words = len(WORD.findall(text))
    return bool(SENTENCE.search(text)) and code_marks <= 2 or (words >= 8 and code_marks <= 1)


@dataclass(frozen=True)
class Finding:
    path: Path
    line: int
    text: str


def scan_lines(lines: list[str]) -> list[int]:
    """Return zero-based indexes of commented-out code lines."""
    result: list[int] = []
    in_block = False
    for index, line in enumerate(lines):
        stripped = line.strip()
        if in_block:
            if "*/" in stripped:
                in_block = False
            continue
        if stripped.startswith("/*") and "*/" not in stripped[2:]:
            in_block = True
            continue
        text = comment_text(line)
        if text is not None and is_code(text):
            result.append(index)
    return _extend_runs(lines, result)


def _extend_runs(lines: list[str], hits: list[int]) -> list[int]:
    """Add continuation lines and empty ``//`` lines around commented-out code."""
    chosen = set(hits)
    for index in hits:
        for step in (-1, 1):
            neighbour = index + step
            while 0 <= neighbour < len(lines) and comment_text(lines[neighbour]) == "":
                chosen.add(neighbour)
                neighbour += step
    for first, second in zip(hits, hits[1:]):
        gap = range(first + 1, second)
        if not gap or len(gap) > 3:
            continue
        texts = [comment_text(lines[i]) for i in gap]
        if all(t is not None and (t == "" or not _reads_as_prose(t)) and not SENTENCE.search(t) for t in texts):
            chosen.update(gap)
    grown = True
    while grown:
        grown = False
        for index in sorted(chosen):
            for neighbour in (index - 1, index + 1):
                if neighbour in chosen or not 0 <= neighbour < len(lines):
                    continue
                text = comment_text(lines[neighbour])
                if text is not None and (text == "" or _is_fragment(text)):
                    chosen.add(neighbour)
                    grown = True
    return sorted(chosen)


FRAGMENT_END = (",", "(", "{", ")", ";", "+", "||", "&&", "?", ":")
FRAGMENT_START = ('"', ".", "+", ")", "||", "&&", "?", ":")


def _is_fragment(text: str) -> bool:
    """Text that belongs to a neighbouring run of commented-out code.

    Commented-out comments (``// // note``) and Javadoc (``// /**``) count, as
    do pieces of a statement split over several lines.
    """
    if text.startswith(("//", "/*", "*/", "*")):
        return True
    if SENTENCE.search(text) or _reads_as_prose(text):
        return False
    return text.endswith(FRAGMENT_END) or text.startswith(FRAGMENT_START)


def excluded(path: Path) -> bool:
    normalized = "/" + path.as_posix()
    return any(part in normalized for part in EXCLUDED_PARTS)


def main_sources(repo: Path, modules: list[str]) -> list[Path]:
    paths: list[Path] = []
    for module in modules:
        root = repo / "modules" / module / "src" / "main" / "java"
        paths.extend(p for p in sorted(root.rglob("*.java")) if not excluded(p.relative_to(repo)))
    return paths


def find(repo: Path, modules: list[str]) -> list[Finding]:
    findings: list[Finding] = []
    for path in main_sources(repo, modules):
        lines = path.read_text(encoding="utf-8").splitlines()
        for index in scan_lines(lines):
            findings.append(Finding(path.relative_to(repo), index + 1, lines[index].strip()))
    return findings


def _doubled_blank_lines(lines: list[str], drop: set[int]) -> set[int]:
    """Blank lines that would follow another blank line once ``drop`` is removed.

    Only blank lines that meet across a removed run are reported, so blank
    lines that were already doubled in the source stay as they are.
    """
    extra: set[int] = set()
    last_kept_blank = False
    removed_since_last_kept = False
    for index, line in enumerate(lines):
        if index in drop:
            removed_since_last_kept = True
            continue
        blank = not line.strip()
        if blank and last_kept_blank and removed_since_last_kept:
            extra.add(index)
            continue
        last_kept_blank = blank
        removed_since_last_kept = False
    return extra


def delete(repo: Path, modules: list[str]) -> int:
    removed = 0
    for path in main_sources(repo, modules):
        raw = path.read_bytes().decode("utf-8")
        newline = "\r\n" if "\r\n" in raw else "\n"
        lines = raw.split(newline)
        drop = set(scan_lines(lines))
        if not drop:
            continue
        drop |= _doubled_blank_lines(lines, drop)
        kept = [line for i, line in enumerate(lines) if i not in drop]
        path.write_bytes(newline.join(kept).encode("utf-8"))
        removed += len(drop)
    return removed


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--module", action="append", required=True,
            help="module directory name under modules/, for example microproject_core")
    parser.add_argument("--delete", action="store_true", help="delete the lines found")
    parser.add_argument("--count", action="store_true", help="print only the count per module")
    args = parser.parse_args(argv)
    if args.delete:
        print(f"deleted {delete(args.repo, args.module)} lines")
        return 0
    findings = find(args.repo, args.module)
    if args.count:
        for module in args.module:
            total = sum(1 for f in findings if f"/{module}/" in "/" + f.path.as_posix())
            print(f"{module}\t{total}")
        return 0
    for finding in findings:
        print(f"{finding.path.as_posix()}:{finding.line}: {finding.text}")
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
