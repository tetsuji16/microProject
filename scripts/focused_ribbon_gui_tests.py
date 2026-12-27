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
         "altGFormatSlackMatchesMouse", "viewTabKeyTipReachesACommandOfACollapsedGroup"},
    ),
    "task-form": (
        "com.microproject.ui.frame.TaskFormFormatGuiAcceptanceTest",
        {"physicalLowerFormFocusExposesItsFormatContext"},
    ),
}
VISUAL_TAB = "com.microproject.ui.ribbon.RibbonTabGuiAcceptanceTest"
VISUAL_ICON = "com.microproject.ui.ribbon.RibbonIconThemeContrastGuiAcceptanceTest"
VISUAL_UNSELECTED = "com.microproject.ui.ribbon.RibbonUnselectedVisualGuiAcceptanceTest"
VISUAL_SHELL = "com.microproject.ui.shell.OfficeChromeRibbonDisplayGuiAcceptanceTest"
VISUAL_KEYTIP = TARGETS["keytips"][0]
COLLAPSED_KEYTIP_METHOD = "viewTabKeyTipReachesACommandOfACollapsedGroup"
SCALES = ("1.0", "1.25", "1.5")
COMMON_VISUAL_METHODS = (
    "narrowTabStripKeepsFileAndSelectedTabVisibleAndExposesHiddenTabs",
    "narrowRibbonUsesReachableGroupProxiesInsteadOfATabLauncher",
    "narrowRibbonExposesCollapsedCommandsThroughMousePopup",
    "fileTabOpensBackstageAboveTheWorkspaceAndRestoresTheRibbon",
)

METHOD = re.compile(r"@\s*(?:org\.junit\.jupiter\.api\.)?Test\s+void\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*\(")


def selectors(source: str, fqcn: str, required: set[str]) -> list[str]:
    code, _ = java_views(source)
    tests = METHOD.findall(code)
    if (not tests or len(tests) != len(TEST_ANNOTATION.findall(code))
            or len(set(tests)) != len(tests) or not required.issubset(tests)):
        raise ValueError(f"{fqcn}: missing, duplicate or unsupported @Test method shape")
    return [f"{fqcn}.{method}" for method in tests]


def visual_methods(scale: str, *, keytips_already_selected: bool = False) -> dict[str, tuple[str, ...]]:
    if scale not in SCALES:
        raise ValueError("visual ribbon matrix needs an explicit supported scale")
    sweep = ("mouseClickSelectsEveryRibbonTabExactlyOnceAndKeepsTheCommandSurfaceVisible"
             if scale == "1.0" else "highDpiRibbonCommandFamiliesRemainContainedAndNonOverlapping")
    selected = {
        VISUAL_TAB: (sweep, *COMMON_VISUAL_METHODS),
        VISUAL_ICON: ("integratedDependencyAndViewIconsBindAndStayLegible",
                      "fixedInkRibbonIconsStayLegibleInBothThemes"),
        VISUAL_UNSELECTED: ("unselectedProjectRibbonIsLegibleAtNormalMaximizedAndNarrowWidths",),
        VISUAL_SHELL: ("titleBarDisplayOptionsPhysicallySwitchBetweenAllRibbonModes",),
    }
    # The complete keytip target already runs this one method. When the two
    # opt-in targets are combined, retain exactly one execution, not two.
    if not keytips_already_selected:
        selected[VISUAL_KEYTIP] = (COLLAPSED_KEYTIP_METHOD,)
    return selected


def fixed_selectors(source: str, fqcn: str, required: tuple[str, ...]) -> list[str]:
    # Other tests in these large classes have scale-specific assumptions; do
    # not add them by discovery. Every fixed chosen ordinary method must exist
    # exactly once, and renamed/annotated forms fail closed.
    code, _ = java_views(source)
    tests = METHOD.findall(code)
    if len(set(required)) != len(required) or any(tests.count(method) != 1 for method in required):
        raise ValueError(f"{fqcn}: missing, duplicate or unsupported selected @Test method shape")
    return [f"{fqcn}.{method}" for method in required]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--scale", choices=SCALES)
    parser.add_argument("targets", nargs="+", choices=(*TARGETS, "ribbon-visual"))
    args = parser.parse_args()
    if len(set(args.targets)) != len(args.targets):
        parser.error("duplicate focused ribbon target")
    root = Path(__file__).resolve().parents[1] / "modules/microproject_ui/src/guiTest/java"
    result = []
    for target in args.targets:
        try:
            if target == "ribbon-visual":
                for fqcn, required in visual_methods(args.scale, keytips_already_selected="keytips" in args.targets).items():
                    path = root / (fqcn.replace(".", "/") + ".java")
                    result.extend(fixed_selectors(path.read_text(encoding="utf-8"), fqcn, required))
            else:
                fqcn, required = TARGETS[target]
                path = root / (fqcn.replace(".", "/") + ".java")
                result.extend(selectors(path.read_text(encoding="utf-8"), fqcn, required))
        except (OSError, ValueError) as error:
            parser.error(str(error))
    if len(result) != len(set(result)):
        parser.error("duplicate focused ribbon method selector")
    print("\n".join(result))


if __name__ == "__main__":
    main()
