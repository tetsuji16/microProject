#!/usr/bin/env python3
"""Print exact ordinary @Test method selectors for the optional ribbon matrix.

The target names below are fixed. Reject absent classes, duplicate selectors,
or a changed annotation shape rather than quietly reporting partial coverage.
"""
from __future__ import annotations

import argparse
import re
from pathlib import Path

from test_source_inventory import TEST_ANNOTATION, java_views

TARGETS = {
    "keytips": (
        "com.microproject.ui.ribbon.RibbonKeyTipGuiAcceptanceTest",
        {"altHTaskInsertMatchesMouseAndUndo", "altGFormatCriticalTasksMatchesMouse",
         "altGFormatSlackMatchesMouse"},
    ),
    "task-form": (
        "com.microproject.ui.frame.TaskFormFormatGuiAcceptanceTest",
        {"physicalLowerFormFocusExposesItsFormatContext"},
    ),
}
METHOD = re.compile(r"@\s*(?:org\.junit\.jupiter\.api\.)?Test\s+void\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*\(")


def selectors(source: str, fqcn: str, required: set[str]) -> list[str]:
    code, _ = java_views(source)
    tests = METHOD.findall(code)
    if (not tests or len(tests) != len(TEST_ANNOTATION.findall(code))
            or len(set(tests)) != len(tests) or not required.issubset(tests)):
        raise ValueError(f"{fqcn}: missing, duplicate or unsupported @Test method shape")
    return [f"{fqcn}.{method}" for method in tests]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("targets", nargs="+", choices=TARGETS)
    args = parser.parse_args()
    if len(set(args.targets)) != len(args.targets):
        parser.error("duplicate focused ribbon target")
    root = Path(__file__).resolve().parents[1] / "modules/microproject_ui/src/guiTest/java"
    result = []
    for target in args.targets:
        fqcn, required = TARGETS[target]
        path = root / (fqcn.replace(".", "/") + ".java")
        try:
            result.extend(selectors(path.read_text(encoding="utf-8"), fqcn, required))
        except (OSError, ValueError) as error:
            parser.error(str(error))
    print("\n".join(result))


if __name__ == "__main__":
    main()
