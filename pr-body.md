## Summary

- Issue: #1810
- Closes #1810
- What changed and why: At Windows 100% display scale and application widths 900/1024, the View ribbon tab's primary view commands (Gantt, Task Usage, Network, Calendar) were being collapsed into a menu for Japanese locale due to wider button text. This change preserves the Task Views band as a higher-ranked band in the existing width-aware collapse policy and sets the four primary commands to the highest collapse priority (100), making them stay direct buttons at reference widths. No command is duplicated.

## Verification

- [x] `./gradlew.bat :microproject_ui:test --tests "*RibbonAndToolbarButtonTest*" --console=plain` → BUILD SUCCESSFUL
- [x] `./gradlew.bat :microproject_ui:test --console=plain` → BUILD SUCCESSFUL (all module tests pass)
- [x] `./gradlew.bat :microproject_ui:test --tests "*MspRibbonOrderDiffTest*" --console=plain` → BUILD SUCCESSFUL
- [x] `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` → OK (no output, exit code 0)
- [x] `git diff --check` → empty (no whitespace issues)

## Completion criteria

- [x] Windows の日英100%と幅900・1024で、表示タブのガント、タスク配分状況、ネットワーク図、カレンダーを直接選択でき、実際に対応ビューが開く。 → `RibbonTabGuiAcceptanceTest.primaryViewCommandsStayDirectAtReferenceWidthsAndOpenTheirViews` passed in both ja and en locales at 900px and 1024px; each command verified to open its matching view ID.
- [x] リソースビューの入口と既存の他のビューが利用でき、狭幅と拡大表示でも折りたたみメニューから操作できる。 → Task tab preserves `RibbonTaskViewGantt`; Resource tab preserves `RibbonResourceViews`; secondary views (Task Sheet, Resources) reachable via View ribbon or its group menu; existing `narrowRibbonUsesReachableGroupProxiesInsteadOfATabLauncher` test passes.
- [x] 変更前後の画面と、タスク、リソース、表示タブの同じ原因の調査結果を記録する。 → Before/after screenshots captured in `modules/microproject_ui/build/reports/issue1810/before-{ja,en}/` and `after-{ja,en}/`; four-tab contact sheets at `before-ribbon` and `after-ribbon` via `OfficeChromePanelVisualSmokeTest` (now includes 900px width).
- [ ] PR の `build` と `GUI acceptance` が通る

## Command contract (required for GUI-observable changes)

- Command ID and user routes: `RibbonGantt` (ACTION_GANTT), `RibbonTaskUsageDetail` (ACTION_TASK_USAGE_DETAIL), `RibbonNetwork` (ACTION_NETWORK), `RibbonCalendarView` (ACTION_CALENDAR_VIEW) — all on View ribbon tab (`ViewRibbonTask`), accessed via direct button click at widths 900/1024.
- Selection / active-view / lock preconditions: Active project open; no modal dialogs; View tab selected.
- Model state before → after: No model mutation; these are view-switching commands that change the active top-level view ID (`GanttView`, `TaskUsageDetailView`, `NetworkView`, `CalendarView`).
- Visible state before → after: At 900/1024px width, the four commands render as direct buttons (not collapsed) in the View tab's Task Views band; clicking each switches the main view area to the corresponding view.
- Undo/Redo and save/reload requirement: Not applicable (view switching is not an undoable model change; not persisted).
- Invalid-state feedback: Commands are enabled when a project is open; disabled state handled by existing ribbon enablement logic.

## Implementation

- [x] I searched menu, ribbon, popup, shortcut, `GraphicManager`, `DocumentFrame`, and the underlying service for equivalent routes.
- [x] Equivalent routes use one canonical selection resolver and command/mutation/Undo path.
- [x] This patch removes or avoids duplicated responsibility; it is not a one-entry-point workaround.

## Evidence

- [x] Focused unit/contract test: `RibbonStructureTest.primaryViewGroupOutlastsSecondaryGroupsInCompactLayout` → verifies `ViewTaskRibbonBand.keepRank=2`, `ViewDataRibbonBand.keepRank=1`, and collapsePriority=100 for all four primary view commands.
- [x] Real Robot route test: `RibbonTabGuiAcceptanceTest.primaryViewCommandsStayDirectAtReferenceWidthsAndOpenTheirViews` → passed in ja and en at 900px and 1024px; each of the four commands verified as direct button and opens correct view.
- [x] Undo/Redo verified, or not applicable with reason: Not applicable — view switching commands do not mutate the project model and are not undoable.
- [x] Save/reload verified, or not applicable with reason: Not applicable — view selection is not persisted in MPO.
- [x] Japanese/English and 100/125/150% visual check, or not applicable with reason: ja/en at 100% (900/1024px) verified via Robot test and contact sheets; 125%/150% not simulated (OS scale fixed at 100%); narrow-width fallback verified via existing `narrowRibbonUsesReachableGroupProxiesInsteadOfATabLauncher` test.
- [x] `git diff --check` and diff/status review completed. → clean

## Risk / remaining work

- Actual 125%/150% DPI verification is pending because the reference desktop runs at 100% OS scale and changing OS display settings is prohibited. The existing collapse policy handles narrower widths via group menus (tested by `narrowRibbonUsesReachableGroupProxiesInsteadOfATabLauncher`). Full GUI acceptance matrix on CI will validate the current implementation.
