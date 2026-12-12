# Issue #724 — Dialog minimum-size and resize contracts

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/724
Contract frozen at: issue body plus owner comments through 2026-11-10 (ordering: #724 signs the dialog contract first, #863 extends it to non-dialog windows, and each dialog's evidence is recorded once here)
Baseline HEAD: `16102ae94`
Baseline working tree: clean for this issue; other sessions' in-progress files are not included

## Goal and scope

Define, enforce, and evidence one dialog size contract: a single bounded form
keeps its packed size, while a table, list, or tabbed data view stays resizable
and keeps its text controls at font-preferred heights and its window inside the
usable screen.

Out of scope for this slice: main-window and other non-dialog surfaces (#863);
the remaining dialog matrix (`RenameProjectDialog`, which has no user route; see A8, plus the already-documented Baseline, Project Information,
Resource Information, Resource Mapping, and Find rows); and the full
ja/en × 100/125/150% matrix with the Task Information Resources-tab conclusion,
which stay tracked in this issue but are not claimed complete.

Blockers: none for the covered slice. The full matrix needs a hosted 1920×1080
desktop so the 125% and 150% runs have enough usable height.

## Acceptance

The issue body defines five prose criteria. This packet tracks them as IDs so
each one has an explicit evidence state.

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | Each covered dialog declares its size contract once, not with per-dialog pixel sizes | pass | `AbstractDialog.initComponents` calls `setResizable(!isFixedSizeForm())`; `isFixedSizeForm()` defaults to `false` |
| A2 | `AutoFilterDialog` is a fixed-size form, route-displayed, screenshotted, and asserted | pass | `TaskTableGanttGridGuiAcceptanceTest.physicalColumnAutoFilterUsesDisplayedValuesAndUpdatesTheVisibleRows`; `issue-724-autofilter-ja-1.0.png` |
| A3 | `FieldAliasDialog` is a fixed-size form, route-displayed, screenshotted, and asserted | pass | `TaskTableGanttGridGuiAcceptanceTest.physicalCustomColumnRenameUsesTheHeaderPopupDialog`; `issue-724-field-alias-ja-1.0.png` |
| A4 | `StatusDateDialog` is a fixed-size form in both its visual-matrix and mutation routes | pass | `TaskInformationRibbonGuiAcceptanceTest.robotIssue592StatusDateAndUpdateProjectDialogsFitVisualMatrix` and `.statusDateRibbonRouteUsesSharedMutationFixture`; `issue-724-status-date-ja-1.0.png` |
| A5 | `MoveProjectDialog` is a fixed-size form through Project Information &gt; Move Project | pass | `ProjectInformationDialogGuiAcceptanceTest.projectInformationShowsAllTabsAndButtonsAfterResize`; `issue-724-move-project-ja-1.0.png` |
| A6 | `UpdateProjectDialogBox` is a fixed-size form through the Project ribbon route | pass | `TaskInformationRibbonGuiAcceptanceTest.robotIssue592StatusDateAndUpdateProjectDialogsFitVisualMatrix`; `issue-724-update-project-ja-1.0.png` |
| A7 | The audit document records the covered rows and removes unreachable candidates | pass | `docs/dialog-layout-audit.md`, "Dialog size and viewport contract (#724)" |
| A8 | Remaining reachable dialogs each get route → screenshot → assertion evidence | pass | A14–A16 cover the reachable dialogs; `RenameProjectDialog` has no user route (A17) |
| A9 | ja/en × 100/125/150%, including constrained usable height | open | needs hosted 1920×1080 desktop |
| A10 | Task Information Resources-tab blank-area conclusion is recorded | open | unclassified since the 2026-10-02 capture |
| A11 | Existing intentional spacing is recorded, and height is never shrunk uniformly across tabs | pass | The audit table and `docs/dialog-layout-audit.md` "Contract" section keep per-surface rules; this slice changes no uniform height |
| A12 | `RenameDialog` is a fixed-size form through the column-list popup's current-column item | pass | `TaskTableGanttGridGuiAcceptanceTest.physicalCornerCurrentColumnItemOpensTheFixedSizeRenameDialog`; `issue-724-rename-ja-1.0.png`, `issue-724-rename-en-1.0.png` |
| A13 | `XbsDependencyDialog` is a fixed-size form through a click on a hierarchical link in the WBS view | pass | `WbsInteractionGuiAcceptanceTest.robotLinkClickOpensTheFixedSizeXbsDependencyDialog`; `issue-724-xbs-dependency-ja-1.0.png`, `issue-724-xbs-dependency-en-1.0.png` |
| A14 | `PageSetupDialog` is a fixed-size form through File > Print > Page Setup | pass | `PageSetupDialogGuiAcceptanceTest.pageSetupControlsRemainVisibleAtPreferredWidth`; `issue-724-page-setup-ja-1.0.png`, `issue-724-page-setup-en-1.0.png` |
| A15 | `TransformParameterDialog` is a fixed-size form through View > Filter > More Filters > Date range | pass | `TaskInformationRibbonGuiAcceptanceTest.physicalDateRangeFilterOpensTheFixedSizeParameterDialog`; `issue-724-transform-parameter-ja-1.0.png`, `issue-724-transform-parameter-en-1.0.png` |
| A16 | `LicenseDialog` is a resizable tabbed text view through Help > License; the tab pane absorbs growth | pass | `RibbonExternalCommandGuiAcceptanceTest.robotInvokesRealFileRibbonCommandsAndOpensTheirDialogs` (`assertWindowSizeContract`); `issue-724-license-ja-1.0.png`, `issue-724-license-en-1.0.png` |
| A17 | `RenameProjectDialog` already declares a fixed-size form but has no user route | pass (unreachable) | `git grep -nE "renameProject\b" -- modules/*/src/main`: only `Job.renameProject` (no caller), `Alert.renameProject` (called only by `Job.renameProject`), `AlertPresenter.renameProject`, and `SwingAlertPresenter.renameProject` -> `GraphicManager.doRenameProjectDialog` -> the dialog. Its fixed-size contract is asserted by `WindowSizeContractSweepGuiAcceptanceTest` (#863 A3), which constructs it directly; no route test is claimed. |

A2–A6 and A12–A17 cover one dialog each, so no route evidence is recorded twice. A9 and
A10 are the reasons this issue stays open with `Refs #724`.

## Current slice

**Done in this slice:** route evidence for the four remaining dialogs (A14–A17).
**Next:** run the ja/en × 100/125/150% matrix and close A9 and A10.

## Remaining blockers

- A9: the 125% and 150% runs need a hosted desktop taller than the local usable
  area.
- A10: the Resources-tab blank area is still unclassified.

## Latest evidence

- Compile: `.\gradlew.bat :microproject_ui:compileGuiTestJava --console=plain` -> BUILD SUCCESSFUL (as part of the guiTest runs below).
- Route tests for A12-A16, ja / scale 1.0 and en / scale 1.0:
  `.\gradlew.bat :microproject_ui:guiTest --tests "...TaskTableGanttGridGuiAcceptanceTest.physicalCornerCurrentColumnItemOpensTheFixedSizeRenameDialog" --tests "...WbsInteractionGuiAcceptanceTest.robotLinkClickOpensTheFixedSizeXbsDependencyDialog" --tests "...PageSetupDialogGuiAcceptanceTest.pageSetupControlsRemainVisibleAtPreferredWidth" --tests "...TaskInformationRibbonGuiAcceptanceTest.physicalDateRangeFilterOpensTheFixedSizeParameterDialog" --tests "...RibbonExternalCommandGuiAcceptanceTest.robotInvokesRealFileRibbonCommandsAndOpensTheirDialogs" "-PguiTestLocale=ja" "-PguiTestUiScale=1.0" --console=plain`
  and the same command with `"-PguiTestLocale=en"` -> 5 tests, 0 failures, 0 skipped in each locale.
  `GuiDesktopSessionCoordinator` did not refuse any of these runs, including the Help > License route.
- Setup notes: the Rename route applies the shared dictionary column list to the task sheet before the physical
  right-click, because the popup marks the current item only when the sheet holds that list itself (what
  restoring a saved workspace does). The Date range route loads `StartupFactory` first, because its static
  initializer installs the parameter-dialog provider the production startup always has.
- Changes found by the new assertions: `LicenseDialog` used fixed 700px/600px form cells, so growth was
  wasted outside the tab pane; they are now `:grow`. `TransformParameterDialog` had no window title; it is now
  titled with its filter name.
- Unit tests: `.\gradlew.bat :microproject_ui:test --console=plain` -> BUILD SUCCESSFUL.
- Inventory: `py -3 scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json`
  -> exit 0. `git diff --check` -> empty.
- Screenshots: `modules/microproject_ui/build/reports/guiTest-artifacts/issue-724-{rename,xbs-dependency,page-setup,transform-parameter,license}-{ja,en}-1.0.png`.
- CI: pending candidate SHA.
