# Issue #414 — GUI・keyboard・mouse 入力経路を単一化し独自実装を削減する

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/414
Contract frozen at: issue body `## 完了条件` (20 criteria, unchanged)
Baseline HEAD: `8384a1e76`
Baseline working tree: clean

## Goal and scope

Give every command one entry point per scope: one `Action`, one mouse gesture
controller per surface, one wheel owner per synchronized view, and symmetric
listener lifecycles. The inventory lives in
[`docs/ui-input-routes.md`](../ui-input-routes.md).

Out of scope: the ribbon renderer (ADR-0002 keeps the single Swing
`ModernRibbonPanel`), scheduling/persistence semantics, and a toolkit or layout
engine replacement.
Blockers: none.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| C1 | One active input path per scope, one execution per action | pass | `UiInputArchitectureTest` (10), `CommandRouteMatrixTest`, `MicrosoftShortcutsRootPaneTest` |
| C2 | Single `ModernRibbonPanel` renderer, no Flamingo path | pass | ADR-0002; renderer untouched |
| C3 | One Graph wheel owner, no recursive registration | pass | `mouseWheelListenersAreOwnedOnlyByTheScrollPaneSynchronizer`, `GanttWheelZoomTest` |
| C4 | Zero production `KeyListener` for command dispatch | pass | `productionUiHasNoKeyListenerInputPath` (no exceptions) |
| C5 | More production lines removed than added, recorded before/after | **open** | measured +39/−23 (net +16); see "Production count record" in the inventory |
| C6 | A new adapter/controller states the responsibility it removes | pass | no controller added; the corner right-button gates were deleted in #1677 |
| C7 | Listener add/remove symmetry, no reference after detach | pass | `SpreadSheetCornerLifecycleTest`, `GraphInteractorLifecycleTest`, `SplittedViewLifecycleTest`, `ViewNodeModelCacheLifecycleTest`, `everyGlobalPreferencesListenerRegistrationHasAMatchingRemoval` |
| C8 | Ribbon tab / Alt key tip / button / menu / toolbar run the action once | pass | `RibbonCommandConvergenceTest` drives all five routes over one counting `Action`; menu and toolbar hold the canonical instance, the ribbon dispatcher delegates to it, and each route runs once |
| C9 | Spreadsheet first-char/IME, F2, F3, Tab, Esc, clipboard, insert, find, indent | pass | first-char, IME, F2, Tab, Esc, insert, Ctrl+Delete, indent plus `f3ClearsTheActiveViewFilterThroughTheDocumentShortcutAction`, `shiftF5DispatchesTheFindRouteOnce`, `microsoftShortcutKeyPressInvokesRoutedAction` (Ctrl+C/V/X) and `copiedTaskRowsPasteAboveSelectionAndCanBePastedRepeatedly` |
| C10 | Row/cell/header selection, double-click info, popup, header sort incl. press/release | pass | `SpreadSheetMouseInteractionTest` (body and row-header popup on press-only, release-only and both), `everyPopupSurfaceUsesTheSharedPopupTriggerController` (5 surfaces), `ResourceHeaderSortingGuiAcceptanceTest` |
| C11 | Gantt plain/Shift/Ctrl wheel, drag, autoscroll, dependency, zoom boundary | pass | `GanttWheelZoomTest` (incl. both scale ends), `physicalGanttWheelModifiersHaveOneScrollOwnerAndOneStep`, `GanttBarDateDragGuiAcceptanceTest`, `PertInteractionGuiAcceptanceTest` |
| C12 | F1 help, title search focus, dialog Enter/Esc/default button | **open** | F1 proven to dispatch the canonical help action only; title search and Escape evidence is full-GUI only |
| C13 | Two documents do not cross shortcuts/selection/focus/listeners | pass | `TwoDocumentShortcutIsolationGuiAcceptanceTest` (smoke) |
| C14 | Selection/Gantt survive redraw and save/reload | pass | `WorkspaceConflictSaveGuiAcceptanceTest.physicalGanttZoomAndScrollSurviveMpoWorkspaceReload` now selects a task with Robot, closes the document, reopens the MPO through File/Open and asserts the restored document selection and the selected spreadsheet row; Gantt zoom/scroll and `CommonSpreadSheetWorkspaceV2Test` remain green |
| C15 | `:microproject_ui:test` passes | pass | 324 classes / 2087 tests / 0 failures at `8384a1e76` |
| C16 | `clean build installDist --console=plain` passes | pass | local BUILD SUCCESSFUL (5m54s) at `8384a1e76`; CI runs it on three OS |
| C17 | Launch the built `installDist` on Windows and run the TEST_PLAN spreadsheet/Gantt/input scenarios | **open** | not done; CI `GUI acceptance` drives the app with Robot but not the packaged layout |
| C18 | At least three adversarial review rounds recorded in the issue | pass | issue comments; rounds at design, after the main deletion, and on the final diff |
| C19 | `git diff`/`git status` exclude generated output and sample rewrites | pass | PR #1677 and PR #1741 touched only source, tests and docs |
| C20 | Close only the issues whose reproduction steps pass after the fix | pass | no issue closed |

## Current slice

**Next slice:** C12 — an F1 assertion that the Help destination opens, plus
title-search focus and dialog Escape evidence that runs in the PR gate.
**Done when:** the F1 route reaches the documentation destination (not only the
canonical action), and the title-search / Escape cases are in a test that
`:microproject_ui:test` or the smoke GUI leg executes.
**Then:** C5 (deletion-heavy production slice) and C17 (manual packaged run).

## Remaining blockers

- C5 needs a deletion-heavy slice (Gantt/ribbon/dialog duplicates), not another
  guard.
- C12 needs an F1 assertion that the Help destination opens, and title-search /
  Escape evidence inside the PR gate.
- C17 needs a manual Windows run of the packaged layout; record the scenario and
  the sample file used.

## Latest evidence

- `RibbonCommandConvergenceTest` 2/2, `MicrosoftShortcutsRootPaneTest` 17/17 and
  `WorkspaceConflictSaveGuiAcceptanceTest.physicalGanttZoomAndScrollSurviveMpoWorkspaceReload`
  pass locally on the slice head (Windows 11, JDK 25).
- The convergence guard fails when `MenuRibbonCommandSource` dispatches the
  canonical action twice; the F3 and find tests fail when their binding or
  action is removed.
- Physical GUI: the MPO close/File-Open test now performs a Robot row selection
  and asserts the restored selection and spreadsheet row after the reopen.
- CI: pending on the slice head.
