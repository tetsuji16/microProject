# Issue #1777 — Dark theme leaves lower Resource Graph white

State: Implemented and verified locally; CI required checks pending.
Issue: #1777
Specification: Updated issue body read on 2026-12-03; no comments.
Base: `a7b25fe498d9a4823bd845c9686ed5f6b12a4253` (`origin/master` at start).

## Scope

Apply the current microProject theme to JFreeChart backgrounds, gridlines, and axis paints in `TimeChartPanel` at chart creation/replacement, UI refresh, and component reattachment. Preserve dataset renderers and their series paints. No allocation, aggregation, format, or unrelated view changes.

## Evidence

- Pre-fix focused `ChartHeaderThemeTest`: 1 failure / 2 tests; chart default gray and XYPlot white under dark theme, with black axis labels. Log: `C:/tmp/microproject-dark-gantt-bottom/chart-theme-regression-before-fix.log`.
- Focused test after fix: passed; final log `C:/tmp/microproject-dark-gantt-bottom/chart-theme-focused-final.log`.
- Full `:microproject_ui:test`: passed, 2,111 tests, 0 failures, 4 skipped; log `C:/tmp/microproject-dark-gantt-bottom/ui-test-full.log`.
- Exact Robot route: passed 1/1. It selects an assigned resource, changes light/dark while open and verifies background paints, actual screen pixels, selection, and series paint; then closes, switches to the opposite theme and reopens. Log: `C:/tmp/microproject-dark-gantt-bottom/robot-pixel-proof-final2.log`.
- Robot screenshots: `modules/microproject_ui/build/issue-1777-evidence/issue-1777-resource-graph-dark-open.png`, `...dark-reopened.png`, `...light-reopened.png` (each 778×112; chart region pixels sampled against the active theme).
- The named route's baseline reproduction under dark theme showed a white Histogram chart region; artifact `evidence-dark-bottom/dark-gantt-bottom-repro-en-default.png`, log `robot-dark-bottom.log`.
- The named GUI test records selection/style preservation across live theme changes and verifies that closing/reopening after a theme change does not change the selection result compared with same-theme close/reopen. Series paint is compared across live switching; a newly reopened empty renderer is not used as a style oracle.

## Verification commands

1. ` .\gradlew.bat :microproject_ui:test --tests "com.microproject.ui.view.chart.ChartHeaderThemeTest" --console=plain` — BUILD SUCCESSFUL.
2. ` .\gradlew.bat :microproject_ui:test --console=plain` — BUILD SUCCESSFUL; 2,111 tests, 0 failures, 4 skipped.
3. ` .\gradlew.bat :microproject_ui:guiTest --tests "com.microproject.ui.frame.TaskInformationRibbonGuiAcceptanceTest.robotBottomViewSelectionRemainsVisibleUntilExplicitNoSubWindow" --max-workers=1 --console=plain` — BUILD SUCCESSFUL; 1 test, 0 failures.
4. `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` — exit 0.
5. `git diff --check` — clean after local PR body was moved outside the worktree.

CI `build` and `GUI acceptance` remain pending.
