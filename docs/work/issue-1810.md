# Issue #1810 — 既定の画面幅で表示タブの主要ビューを直接選べるようにする

State: IMPLEMENTATION READY (integration and required CI pending)
Issue: https://github.com/tetsuji16/microProject/issues/1810
Contract frozen at: 2026-12-03, revised open issue body; 0 comments; completion criteria unchanged
Baseline HEAD: `1d9f4cad8375dc7ab67d7635b3be06308f039b8d`
Baseline working tree: clean in `C:\tmp\microproject-1810-view-density`

## Goal and scope

At Windows 100% and application widths 900/1024, make Gantt, Task Usage, Network, and Calendar directly selectable from View while retaining the existing resource gallery and its fallback. Compare Task, Resource, Project, and View ribbon layout so changes do not disturb unrelated primary routes. Do not duplicate view commands.

Out of scope: new views, default project view, app icon, copying MSP appearance.
Blockers: no current blocker; physical before-state captured; after-state and exact candidate CI pending.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | Japanese/English at 100%, widths 900/1024: Gantt, Task Usage, Network, Calendar are direct View controls and each opens its matching view. | done | focused Robot test passed in ja and en at both widths; tests inspect attached direct buttons and active view IDs. Captures under `modules/microproject_ui/build/reports/issue1810/after-{ja,en}/`; screenshots show full ribbon with all four controls. |
| A2 | Resource entry and other views remain usable; narrow/125/150% use identifiable collapsed group menus. | partial | At 900/1024, Task Gantt and Resource Sheet entry remain available; Task Sheet and Resources still dispatch from existing View group route. Existing narrow proxy and resize GUI checks passed. The actual 125/150% cases are skipped/unavailable at this machine's 100% OS scale and were not simulated by changing OS settings. |
| A3 | Before/after screenshots and same-cause audit for Task, Resource, Project, View. | done | Before/after Task, Resource and View physical screenshots for ja/en 900/1024; Project included in OfficeChrome contact sheets. Task and Resource tabs retain their primary entry; Project uses its own project commands and has no duplicate task view entry; only View's Task Views band was reordered/raised. |
| A4 | PR `build` and `GUI acceptance` pass. | open | no PR yet |

## Current slice

**Implementation:** preserve the Task Views band as a higher-ranked band in the existing width-aware collapse policy and keep its four primary commands at the highest collapse priority; no command is duplicated. Added 900px to the all-tab visual matrix.
**Done when:** focused physical regression passes at both widths in ja/en; narrow fallback stays reachable; before/after images and tab audit are recorded. These are complete. Actual 125/150% verification and integration against current `origin/master` remain pending.

## Remaining blockers

- Actual 125/150% verification is pending because the reference desktop is at 100% and changing OS scale is prohibited.
- Merge current `origin/master` (which includes #1813), then rerun full View ribbon GUI suite and required CI.

## Latest evidence

- Tests/build: `:microproject_ui:test --tests '*RibbonAndToolbarButtonTest' --console=plain` passed; full `:microproject_ui:test --console=plain` passed; `OfficeChromePanelVisualSmokeTest` passed and generated before/after contact sheets at 900/1024. `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` and `git diff --check` passed.
- Physical GUI: baseline focused `:microproject_ui:guiTest --tests com.microproject.ui.ribbon.RibbonTabGuiAcceptanceTest.primaryViewCommandsStayDirectAtReferenceWidthsAndOpenTheirViews -PguiTestSuite=full -PguiTestLocale={ja,en} -PguiTestArtifactsDir=build/reports/issue1810/before-{ja,en} --max-workers=1 --no-daemon --console=plain`; both correctly fail at 900 (`RibbonTaskUsageDetail` not direct). Six app-root screenshots per locale cover Task/Resource/View at 900/1024. Auto full-desktop failure captures were removed; the kept images contain only the application root pane.
- Physical GUI: same focused test passed for both `-PguiTestLocale=ja` and `en` after the change, 1 test each, widths 900/1024, and verified Gantt, Task Usage, Network, Calendar view IDs. Existing narrow proxy and resize checks passed as part of `RibbonTabGuiAcceptanceTest`; high-DPI test correctly skipped because actual OS scale is 100%. Full suite has one pre-existing failure in `robotClicksEveryStandardRibbonCommandOnce`: Recent Projects does not focus backstage Open list, fixed upstream by #1813; rerun after updating base. The generated full-desktop failure capture was removed.
- Visual audit: app screenshots saved in `before-{ja,en}` and `after-{ja,en}`; four-tab contact sheets at `before-ribbon` and `after-ribbon`. The View tab alone had the Japanese compact-collapsing issue; Task Gantt and Resource Sheet remained direct; Project's existing project-specific controls remained unchanged.
- CI: pending PR.
