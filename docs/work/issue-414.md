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
| C8 | Ribbon tab / Alt key tip / button / menu / toolbar run the action once | **open** | per-route "once" proven separately (`RibbonKeyTipTest`, `RibbonButtonBehaviorTest`, QAT toolbar, menu single Undo); no single test drives all five |
| C9 | Spreadsheet first-char/IME, F2, F3, Tab, Esc, clipboard, insert, find, indent | **open** | first-char, IME, F2, Tab, Esc, insert, Ctrl+Delete, indent covered; F3 behavior, paste end-to-end and find route are not |
| C10 | Row/cell/header selection, double-click info, popup, header sort incl. press/release | pass | `SpreadSheetMouseInteractionTest` (body and row-header popup on press-only, release-only and both), `everyPopupSurfaceUsesTheSharedPopupTriggerController` (5 surfaces), `ResourceHeaderSortingGuiAcceptanceTest` |
| C11 | Gantt plain/Shift/Ctrl wheel, drag, autoscroll, dependency, zoom boundary | pass | `GanttWheelZoomTest` (incl. both scale ends), `physicalGanttWheelModifiersHaveOneScrollOwnerAndOneStep`, `GanttBarDateDragGuiAcceptanceTest`, `PertInteractionGuiAcceptanceTest` |
| C12 | F1 help, title search focus, dialog Enter/Esc/default button | **open** | F1 proven to dispatch the canonical help action only; title search and Escape evidence is full-GUI only |
| C13 | Two documents do not cross shortcuts/selection/focus/listeners | pass | `TwoDocumentShortcutIsolationGuiAcceptanceTest` (smoke) |
| C14 | Selection/Gantt survive redraw and save/reload | **open** | Gantt zoom/scroll survive MPO close/reopen (`WorkspaceConflictSaveGuiAcceptanceTest`); selection survives redraw (U26) and a workspace round trip, not an MPO reopen |
| C15 | `:microproject_ui:test` passes | pass | 324 classes / 2087 tests / 0 failures at `8384a1e76` |
| C16 | `clean build installDist --console=plain` passes | pass | local BUILD SUCCESSFUL (5m54s) at `8384a1e76`; CI runs it on three OS |
| C17 | Launch the built `installDist` on Windows and run the TEST_PLAN spreadsheet/Gantt/input scenarios | **open** | not done; CI `GUI acceptance` drives the app with Robot but not the packaged layout |
| C18 | At least three adversarial review rounds recorded in the issue | pass | issue comments; rounds at design, after the main deletion, and on the final diff |
| C19 | `git diff`/`git status` exclude generated output and sample rewrites | pass | PR #1677 and PR #1741 touched only source, tests and docs |
| C20 | Close only the issues whose reproduction steps pass after the fix | pass | no issue closed |

## Current slice

**Next slice:** one headless convergence test that drives a single command
through the ribbon button, the menu item, the toolbar button and the Alt key
tip, asserts the same `Action` instance on every route and counts exactly one
execution per route (C8).
**Done when:** the test fails if any route gains its own listener or runs the
command twice, and it runs in `:microproject_ui:test`.
**Then:** C14 (selection after an MPO reopen) and C9 (F3, paste, find).

## Remaining blockers

- C5 needs a deletion-heavy slice (Gantt/ribbon/dialog duplicates), not another
  guard.
- C8 needs a fixture that owns a ribbon panel, a menu bar and a toolbar over one
  counting action map. `RibbonKeyTipTest.ribbonHost()` already builds a real
  panel; the menu and toolbar halves still need a shared fixture.
- C9 needs three behaviors that have no test yet: F3 (show all tasks), paste
  end-to-end, and the find route.
- C12 needs an F1 assertion that the Help destination opens, and title-search /
  Escape evidence inside the PR gate.
- C14 needs one MPO close/reopen that asserts the restored selection, not only
  the restored Gantt viewport.
- C17 needs a manual Windows run of the packaged layout; record the scenario and
  the sample file used.

## Latest evidence

- Tests/build: `:microproject_ui:test` 2087/0 at `8384a1e76`;
  `clean build installDist` BUILD SUCCESSFUL (5m54s).
- Physical GUI/manual: none added by this packet. GUI acceptance (Robot) is
  green on `8384a1e76`; the packaged-layout run (C17) is pending.
- CI: `build`, `verify` (windows, ubuntu, macos), `GUI acceptance` and
  `checklist` all pass on `8384a1e76`.
