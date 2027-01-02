#!/usr/bin/env python3
"""Inventory Java test sources and catch stale file paths in TEST_PLAN.md.

This is a conservative audit aid: it classifies source files by visible JUnit
and jqwik annotations and validates repository-relative file paths documented inline.
It does not infer that an assertion is meaningful or that a GUI route passed.
"""

from __future__ import annotations

import argparse
import json
import re
from collections import Counter, defaultdict
from pathlib import Path


TEST_ANNOTATION = re.compile(
    r"@\s*(?:(?:org\.junit\.jupiter\.api\.)?(?:Test|RepeatedTest|TestFactory|TestTemplate)"
    r"|(?:org\.junit\.jupiter\.params\.)?ParameterizedTest)\b"
)
# jqwik's test annotations. TEST_ANNOTATION stays Jupiter only: focused_ribbon_gui_tests.py counts with it.
JQWIK_ANNOTATION = re.compile(
    r"@\s*(?P<package>net\s*\.\s*jqwik\s*\.\s*api\s*\.\s*)?(?P<name>Property|Example)\b(?!\s*\.)"
)
CLASS_DECLARATION = re.compile(r"\b(?:class|record|enum)\s+(\w+)")
JUNIT_DYNAMIC_TYPE = r"org\s*\.\s*junit\s*\.\s*jupiter\s*\.\s*api\s*\.\s*DynamicTest"
STATIC_FACTORY_IMPORT = re.compile(
    rf"\bimport\s+static\s+{JUNIT_DYNAMIC_TYPE}\s*\.\s*(?:dynamicTest|\*)\s*;"
)
JUNIT_DYNAMIC_CALL = re.compile(
    rf"\b(?:(?P<receiver>{JUNIT_DYNAMIC_TYPE}|DynamicTest)\s*\.\s*)?dynamicTest\s*\("
)
LITERAL_ID = re.compile(r'^\s*"([^\"]+)"\s*$')
NUMBERED_ID = re.compile(r'^\s*id\(\s*"([^\"]+)"\s*,\s*(\d+)\s*\)\s*$')
ID_PREFIX = re.compile(r'return\s+"([^\"]+)"\s*\+\s*group\b')
INLINE_CODE = re.compile(r"`([^`]+)`")
FILE_SUFFIX = re.compile(r"\.[A-Za-z0-9]{1,8}$")


# Dedicated tasks and report entry points in microproject_ui/build.gradle.kts.
GUI_GATES = {
    "GuiMonkeyAcceptanceTest": "guiMonkey",
    "ScreenReviewGuiAcceptanceTest": "guiScreenReview",
    "RibbonUnselectedVisualGuiAcceptanceTest": "focused-ribbon",
    "FreshProcessMpoRestartGuiAcceptanceTest": "fresh-process",
}
DIAGNOSTICS = {"GuiRunReport", "ScreenReviewSheets"}
METHOD = re.compile(r"\b(?:void|[\w.]+(?:<[^;{}()]+>)?(?:\[\])?)\s+(\w+)\s*\(")


def jqwik_names(searchable: str, package_annotations: set[str] | frozenset[str] = frozenset()) -> set[str]:
    """Return the simple annotation names that mean jqwik's own in this file."""
    return {
        name for name in ("Property", "Example")
        if (re.search(rf"\bimport\s+net\s*\.\s*jqwik\s*\.\s*api\s*\.\s*{name}\s*;", searchable)
             or name not in package_annotations
             and re.search(r"\bimport\s+net\s*\.\s*jqwik\s*\.\s*api\s*\.\s*\*\s*;", searchable)
             and not re.search(rf"\bimport\s+[\w.\s]+\.\s*{name}\s*;", searchable))
    }


def local_annotation_scopes(searchable: str) -> dict[str, list[tuple[int, int]]]:
    """An annotation member shadows imports throughout its containing type body, including nested bodies."""
    scopes: dict[str, list[tuple[int, int]]] = defaultdict(list)
    tokens = re.compile(r"[{}]|@\s*interface\s+(Property|Example)\b")
    stack: list[tuple[int, set[str]]] = []
    for token in tokens.finditer(searchable):
        if token[0] == "{":
            stack.append((token.start(), set()))
        elif token[0] == "}":
            if stack:
                start, names = stack.pop()
                for name in names:
                    scopes[name].append((start, token.end()))
        elif stack:
            stack[-1][1].add(token[1])
        else:
            scopes[token[1]].append((0, len(searchable)))
    return scopes

def inherited_type_scopes(searchable: str) -> list[tuple[int, int]]:
    """Conservatively identify type bodies whose unqualified names may resolve to inherited members.

    This audit is not a compiler. A simple jqwik name in these bodies needs explicit
    qualification unless a local declaration already resolves it away from jqwik.
    """
    headers = re.compile(r"\b(?:class|interface|enum|record)\s+\w+[^;{}]*\b(?:extends|implements)\b[^;{}]*\{|"
                         r"\bnew\s+[\w.]+(?:\s*<[^{};]*>)?\s*\([^{};]*\)\s*\{")
    openings = {match.end() - 1 for match in headers.finditer(searchable)}
    ranges = []
    stack = []
    for brace in re.finditer(r"[{}]", searchable):
        if brace[0] == "{":
            stack.append(brace.start())
        elif stack:
            start = stack.pop()
            if start in openings:
                ranges.append((start, brace.end()))
    return ranges


def jqwik_annotation_matches(searchable: str, package_annotations: set[str] | frozenset[str] = frozenset()
                             ) -> tuple[list[re.Match[str]], list[re.Match[str]]]:
    names = jqwik_names(searchable, package_annotations)
    local_scopes = local_annotation_scopes(searchable) if names else {}
    inherited_scopes = inherited_type_scopes(searchable) if names else []
    matches, ambiguous = [], []
    for match in JQWIK_ANNOTATION.finditer(searchable):
        if match["package"]:
            matches.append(match)
        elif match["name"] in names and not any(
            start <= match.start() < end for start, end in local_scopes.get(match["name"], ())
        ):
            if any(start <= match.start() < end for start, end in inherited_scopes):
                ambiguous.append(match)
            else:
                matches.append(match)
    return matches, ambiguous


def test_annotations(searchable: str, package_annotations: set[str] | frozenset[str] = frozenset()) -> list[re.Match[str]]:
    """Return the Jupiter and unambiguous jqwik test annotations in source order."""
    matches, _ = jqwik_annotation_matches(searchable, package_annotations)
    return sorted([*TEST_ANNOTATION.finditer(searchable), *matches], key=re.Match.start)


def contracts(source: str, searchable: str, source_set: str, stem: str,
              package_annotations: set[str] | frozenset[str] = frozenset()) -> list[dict[str, object]]:
    # java_views masks comments and strings without moving source offsets.
    cases = []
    previous = 0
    for annotation in test_annotations(searchable, package_annotations):
        method = METHOD.search(searchable, annotation.end())
        if not method:
            continue
        gates = ["test"] if source_set == "test" else [GUI_GATES.get(stem, "full")]
        start = searchable.rfind("}", previous, annotation.start()) + 1
        if source_set == "guiTest" and "@GuiJourney(" in searchable[max(previous, start):method.start()]:
            gates.append("smoke")
        cases.append({
            "method": method.group(1),
            "line": source.count("\n", 0, method.start(1)) + 1,
            "gates": gates,
        })
        previous = method.end()
    return cases


def java_package(searchable: str) -> str:
    match = re.search(r"\bpackage\s+([\w.\s]+)\s*;", searchable)
    return re.sub(r"\s+", "", match[1]) if match else ""


def package_annotation_index(modules: Path) -> dict[tuple[str, str, str], set[str]]:
    """Index visible top-level, same-package source annotations; nested types are not package members."""
    index: dict[tuple[str, str, str], set[str]] = defaultdict(set)
    tokens = re.compile(r"[{}]|@\s*interface\s+(Property|Example)\b")
    for source_set in ("main", "test", "guiTest"):
        for path in modules.glob(f"*/src/{source_set}/java/**/*.java"):
            text = path.read_text(encoding="utf-8")
            if "interface" not in text or not ("Property" in text or "Example" in text):
                continue
            searchable, _ = java_views(text)
            depth = 0
            for token in tokens.finditer(searchable):
                if token[0] == "{":
                    depth += 1
                elif token[0] == "}":
                    depth -= 1
                elif depth == 0:
                    index[path.relative_to(modules).parts[0], source_set, java_package(searchable)].add(token[1])
    return index

def test_sources(repo: Path) -> list[dict[str, object]]:
    rows: list[dict[str, object]] = []
    modules = repo / "modules"
    package_index = package_annotation_index(modules)
    for source_set in ("test", "guiTest"):
        for path in sorted(modules.glob(f"*/src/{source_set}/java/**/*.java")):
            text = path.read_text(encoding="utf-8")
            searchable, comment_free = java_views(text)
            module = path.relative_to(modules).parts[0]
            package = java_package(searchable)
            visible_sets = ("main", "test", "guiTest") if source_set == "guiTest" else ("main", "test")
            package_annotations = set().union(*(package_index.get((module, visible, package), set())
                                                 for visible in visible_sets))
            jqwik, ambiguous = jqwik_annotation_matches(searchable, package_annotations)
            annotations = sorted([*TEST_ANNOTATION.finditer(searchable), *jqwik], key=re.Match.start)
            classes = CLASS_DECLARATION.findall(searchable)
            rows.append(
                {
                    "path": path.relative_to(repo).as_posix(),
                    "module": module,
                    "source_set": source_set,
                    "classification": "test" if annotations else (
                        "diagnostic" if path.stem in DIAGNOSTICS else "support"
                    ),
                    "contracts": contracts(text, searchable, source_set, path.stem, package_annotations),
                    "class_names": classes,
                    "junit_annotations": len(annotations),
                    **({"jqwik_ambiguities": [{"line": text.count("\n", 0, match.start()) + 1,
                                              "annotation": match["name"]} for match in ambiguous]}
                       if ambiguous else {}),
                }
            )
    return rows


def documented_file_paths(markdown: str) -> list[str]:
    paths: set[str] = set()
    for token in INLINE_CODE.findall(markdown):
        candidate = token.strip().strip('"')
        if candidate.startswith(".") or candidate.startswith(("python ", "java ")):
            continue
        if "/" not in candidate or not FILE_SUFFIX.search(candidate):
            continue
        if any(marker in candidate for marker in ("<", ">", "$", "*")):
            continue
        paths.add(candidate)
    return sorted(paths)


def first_call_argument(text: str, opening_paren: int) -> str | None:
    depth = 1
    quoted = False
    escaped = False
    argument_start = opening_paren + 1
    for index in range(argument_start, len(text)):
        char = text[index]
        if quoted:
            if escaped:
                escaped = False
            elif char == "\\":
                escaped = True
            elif char == '"':
                quoted = False
            continue
        if char == '"':
            quoted = True
        elif char == "(":
            depth += 1
        elif char == ")":
            depth -= 1
            if depth == 0:
                return text[argument_start:index].strip()
        elif char == "," and depth == 1:
            return text[argument_start:index].strip()
    return None


def java_views(text: str) -> tuple[str, str]:
    """Return (code-only, code-with-strings) views with comments blanked out."""
    searchable = list(text)
    comment_free = list(text)
    state = "code"
    index = 0
    while index < len(text):
        char = text[index]
        next_char = text[index + 1] if index + 1 < len(text) else ""
        if state == "code":
            if char == "/" and next_char == "/":
                state = "line-comment"
                searchable[index:index + 2] = [" ", " "]
                comment_free[index:index + 2] = [" ", " "]
                index += 2
                continue
            if char == "/" and next_char == "*":
                state = "block-comment"
                searchable[index:index + 2] = [" ", " "]
                comment_free[index:index + 2] = [" ", " "]
                index += 2
                continue
            if text.startswith('"""', index):
                state = "textblock"
                searchable[index:index + 3] = [" ", " ", " "]
                index += 3
                continue
            if char == '"':
                state = "string"
                searchable[index] = " "
                index += 1
                continue
            if char == "'":
                state = "char"
                searchable[index] = " "
                index += 1
                continue
        elif state == "textblock":
            searchable[index] = " "
            if text.startswith('"""', index):
                backslashes = 0
                cursor = index - 1
                while cursor >= 0 and text[cursor] == "\\":
                    backslashes += 1
                    cursor -= 1
                if backslashes % 2 == 0:
                    searchable[index:index + 3] = [" ", " ", " "]
                    state = "code"
                    index += 3
                    continue
            index += 1
            continue
        elif state in ("string", "char"):
            searchable[index] = " "
            if char == "\\":
                if index + 1 < len(text):
                    searchable[index + 1] = " "
                    index += 2
                    continue
            elif (state == "string" and char == '"') or (state == "char" and char == "'"):
                state = "code"
            index += 1
            continue
        elif state == "line-comment":
            searchable[index] = " "
            comment_free[index] = " "
            if char == "\n":
                state = "code"
            index += 1
            continue
        elif state == "block-comment":
            searchable[index] = " "
            comment_free[index] = " "
            if char == "*" and next_char == "/":
                searchable[index + 1] = " "
                comment_free[index + 1] = " "
                state = "code"
                index += 2
                continue
            index += 1
            continue
        index += 1
    return "".join(searchable), "".join(comment_free)


def missing_documented_paths(repo: Path) -> list[str]:
    plan = repo / "TEST_PLAN.md"
    if not plan.exists():
        return ["TEST_PLAN.md"]
    return [
        value
        for value in documented_file_paths(plan.read_text(encoding="utf-8"))
        if not (repo / value).exists()
    ]


def dynamic_id_audit(repo: Path, rows: list[dict[str, object]] | None = None) -> tuple[dict[str, list[str]], list[str]]:
    locations: dict[str, list[str]] = defaultdict(list)
    unresolved: list[str] = []
    for row in rows if rows is not None else test_sources(repo):
        path = repo / str(row["path"])
        text = path.read_text(encoding="utf-8")
        searchable, comment_free = java_views(text)
        helper = ID_PREFIX.search(comment_free)
        prefix = helper.group(1) if helper else ""
        imported_factory = STATIC_FACTORY_IMPORT.search(searchable)
        for match in JUNIT_DYNAMIC_CALL.finditer(searchable):
            # A bare call needs JUnit's static import. Reject suffix matches on
            # other receivers (including a dot separated by comments/newlines).
            if not match["receiver"] and not imported_factory:
                continue
            if searchable[:match.start()].rstrip().endswith("."):
                continue
            expression = first_call_argument(comment_free, match.end() - 1)
            if expression is None:
                unresolved.append(f"{row['path']}: <unparsed call>")
                continue
            literal = LITERAL_ID.fullmatch(expression)
            numbered = NUMBERED_ID.fullmatch(expression)
            if literal:
                name = literal.group(1)
            elif numbered and prefix:
                name = f"{prefix}{numbered.group(1)}-{int(numbered.group(2)):02d}"
            else:
                unresolved.append(f"{row['path']}: {expression}")
                continue
            locations[name].append(str(row["path"]))
    duplicates = {name: paths for name, paths in sorted(locations.items()) if len(paths) > 1}
    return duplicates, unresolved


def build_inventory(repo: Path) -> dict[str, object]:
    rows = test_sources(repo)
    counts = Counter((str(row["source_set"]), str(row["classification"])) for row in rows)
    duplicate_ids, unresolved_ids = dynamic_id_audit(repo, rows)
    incomplete = []
    for row in rows:
        names = [case["method"] for case in row["contracts"]]
        if len(set(names)) != row["junit_annotations"] or row.get("jqwik_ambiguities"):
            incomplete.append(row["path"])
    resources = [
        {"path": path.relative_to(repo).as_posix(), "module": path.relative_to(repo).parts[1],
         "source_set": source_set, "classification": "fixture"}
        for source_set in ("test", "guiTest")
        for path in sorted((repo / "modules").glob(f"*/src/{source_set}/resources/**/*"))
        if path.is_file()
    ]
    return {
        "source_counts": {
            f"{source_set}:{classification}": count
            for (source_set, classification), count in sorted(counts.items())
        },
        "sources": rows,
        "resources": resources,
        "missing_or_ambiguous_contracts": incomplete,
        "missing_documented_test_plan_paths": missing_documented_paths(repo),
        "duplicate_static_dynamic_test_names": duplicate_ids,
        "unresolved_dynamic_test_name_expressions": unresolved_ids,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--output", type=Path, help="Write JSON to this path instead of stdout")
    parser.add_argument("--check", action="store_true", help="Fail on incomplete contracts, missing paths or duplicate literal IDs")
    args = parser.parse_args()
    inventory = build_inventory(args.repo.resolve())
    rendered = json.dumps(inventory, ensure_ascii=False, indent=2) + "\n"
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(rendered, encoding="utf-8")
    else:
        print(rendered, end="")
    if args.check and (
        inventory["missing_or_ambiguous_contracts"]
        or inventory["missing_documented_test_plan_paths"]
        or inventory["duplicate_static_dynamic_test_names"]
    ):
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
