# Copyright (c) 2026 microProject
# SPDX-License-Identifier: MIT
"""Trace each declared ribbon entry to a behavioral test case, not a test result."""

import argparse
import collections
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
MENU = ROOT / "modules/microproject_ui/src/main/resources/com/microproject/ui/menu/menuInternal.properties"
CASES = ROOT / "docs/RIBBON_COMMAND_GUI_TEST_CASES_JA.md"

# Mirrors RibbonControlKind and RibbonActivation. Unknown declarations fail rather than
# silently classifying a new control as a button.
POPUPS = {"menu", "gallery", "dropDown", "comboBox"}
CONTROLS = POPUPS | {"button", "toggleButton", "splitButton", "checkBox", "editBox", "dialogBoxLauncher"}
EXPECT = {
    "COMMAND": ("dispatch once; assert output/model effect", "one more dispatch; assert only its intended effect"),
    "DIALOG": ("open one owned dialog; assert focused input", "after dismissal reopen once with current values"),
    "DOCKED_PANE": ("show the pane in the active document without a new window", "hide the pane without changing the document"),
    "POPUP": ("open one popup; assert entries and pressed state", "check whether same-trigger click dismisses without redispatch and clears pressed state"),
    "TOGGLE_STATE": ("assert the actual feature is on and control checked", "assert feature off and control unchecked"),
    "EXCLUSIVE_VIEW": ("activate named view; assert exactly one view selected", "keep the current view and selection"),
    "MODE": ("enter named mode; assert model and highlight", "assert the documented exit or repeat behavior"),
    "BACKSTAGE": ("open target page and focus its control", "assert the defined navigation or verified immediate action"),
}


def read_properties(path):
    """Accept unescaped key=value properties with backslash newline continuation."""
    result = {}
    lines = iter(enumerate(path.read_text(encoding="utf-8").splitlines(), 1))
    for number, line in lines:
        if not line.strip() or line.lstrip().startswith(("#", "!")):
            continue
        while line.endswith(chr(92)) and not line.endswith(chr(92) * 2):
            next_line = next(lines, None)
            if next_line is None:
                raise ValueError(f"Unsupported properties syntax: {path}:{number}: unfinished continuation")
            line = line[:-1] + next_line[1].lstrip(" \t")
        match = re.fullmatch(r"[ \t]*([A-Za-z0-9_.-]+)[ \t]*=[ \t]*([^\\]*?)[ \t]*", line)
        if match is None:
            raise ValueError(f"Unsupported properties syntax: {path}:{number}")
        key, value = match.groups()
        if key in result and result[key] != value:
            raise ValueError(f"Conflicting declaration: {key}")
        result[key] = value
    return result


def matrix(props, cases):
    placements = collections.defaultdict(list)
    for tab in props["StandardRibbon"].split():
        for band in props[tab].split():
            for position, entry in enumerate(props[band].split(), 1):
                command = entry.split(".", 1)[0]
                placements[command].append({"route": "ribbon", "tab": tab, "band": band,
                    "placement": entry, "position": position, "contextual_tab": props.get(tab + ".contextual") == "true",
                    "precondition": "matching contextual view" if props.get(tab + ".contextual") == "true" else "tab available"})
    for command in props["StandardRibbon.TaskBar"].split():
        placements[command].append({"route": "quick-access", "precondition": "top bar visible"})
    direct = set(placements)
    popup_parents = collections.defaultdict(list)
    visited = set()
    pending = list(direct)
    while pending:
        parent = pending.pop()
        if parent in visited:
            continue
        visited.add(parent)
        for child in props.get(parent + ".items", "").split():
            if child != "-":
                popup_parents[child].append(parent)
                pending.append(child)
    for child, parents in popup_parents.items():
        for parent in sorted(parents):
            placements[child].append({"route": "popup-static-entry", "parent": parent,
                "precondition": "parent popup open, row available"})
    result = []
    for command, routes in sorted(placements.items()):
        def prop(suffix, default=None):
            return props.get(f"{command}.{suffix}", default)
        toggle = prop("type") == "TOGGLE"
        control = prop("control", "toggleButton" if toggle else "button")
        page = prop("backstagePage")
        if page:
            routes.append({"route": "backstage", "page": page, "precondition": "File open"})
        if control not in CONTROLS:
            raise ValueError(f"Unknown control {control}: {command}")
        if not prop("action"):
            raise ValueError(f"Unmapped command: {command}")
        activation = prop("activation") or (
            "POPUP" if control in POPUPS else
            "BACKSTAGE" if page and prop("backstageImmediate") != "true" else
            "TOGGLE_STATE" if toggle else "COMMAND")
        first, repeat = EXPECT[activation]
        result.append({"command": command, "action": prop("action"), "control_kind": control,
            "activation": activation, "routes": routes,
            "popup_entries": prop("items", "").split(),
            "popup_source": "runtime/content-specific" if control in POPUPS | {"splitButton"} and not prop("items") else None,
            "keytip": prop("keytip"), "domain_case": cases.get(command),
            "expected": {"first": first, "repeat": repeat,
                "arrow": "popup opens without invoking primary action" if control == "splitButton" else None,
                "negative": "without required context, no enabled action or model mutation",
                "cancel": "when applicable, Esc/Cancel closes owned surface without committing"},
            "verification": dict.fromkeys(("mouse", "keyboard", "overflow", "second_click", "escape",
                "disabled_context", "document_switch", "semantic_state"), "not attested by this inventory")})
    return {"commands": result, "counts": {"direct": len(direct), "popup_only": len(set(popup_parents) - direct),
        "quick_access": len(props["StandardRibbon.TaskBar"].split()),
        "backstage_pages": len(props["FileBackstagePages"].split())},
        "backstage_pages": props["FileBackstagePages"].split(),
        "limitations": ["Runtime/custom surfaces are not expanded into fixture-specific rows.",
            "A declared route or linked use case is not executed-test evidence."]}


def read_cases(path):
    docs = path.read_text(encoding="utf-8")
    return {m[1]: {"scenario": m[2].strip(), "oracle": m[3].strip()} for m in re.finditer(
        r"^\| (Ribbon\w+) \| ([^|]+)\| ([^|]+)\|", docs, re.M)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    result = matrix(read_properties(MENU), read_cases(CASES))
    payload = json.dumps(result, ensure_ascii=False, sort_keys=True, indent=2) + "\n"
    if args.output:
        args.output.write_text(payload, encoding="utf-8")
    else:
        print(payload, end="")


if __name__ == "__main__":
    main()
