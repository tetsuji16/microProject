# UI input routes

This is the input-path inventory for #414. Every keyboard shortcut, mouse
gesture, and listener registration that reaches a command has exactly one
owner, and that owner is listed here. When a change adds a second path to the
same command, the change must update this table and the tests named under
[Enforcement](#enforcement) — otherwise `UiInputArchitectureTest` fails.

Paths are relative to
`modules/microproject_ui/src/main/java/com/microproject/ui`.

## Rules

1. One command is one `Action`. Menu, toolbar, ribbon, shortcut, and popup
   delegate to it; they never re-implement the operation.
2. Application-wide shortcuts are registered only on the document root pane
   with `WHEN_IN_FOCUSED_WINDOW`. Editor- and table-local bindings live in
   focused or ancestor scope. The same `KeyStroke` is never registered twice.
3. Command dispatch never uses a `KeyListener`. Use `InputMap`/`ActionMap`,
   the default button, focus traversal, and `DocumentListener`. Low-level text
   and IME handling stays in its own boundary.
4. The ribbon renderer is the single Swing `ModernRibbonPanel` (ADR-0002).
5. One mouse gesture controller per surface. Popups are detected with
   `isPopupTrigger()` on press *and* release, select the target first, then run
   the same `Action`.
6. One wheel owner per synchronized view. No recursive child registration and
   no manual event de-duplication.
7. Listener registration and removal are symmetric. A re-created view must not
   keep a listener on the old one. Respect the EDT boundary.

## Mouse surfaces

| Surface | Single owner | Entry point | Destination |
|---|---|---|---|
| Task/resource spreadsheet body | `view/spreadsheet/SpreadSheet.java` | `processMouseEvent` / `processMouseMotionEvent` overrides | `handleTableMousePressed`, `beginCellRangeSelection`, `extendCellRangeSelection`, `handleTablePopupTrigger` |
| Spreadsheet row header | `view/spreadsheet/common/SpreadSheetRowHeader.java` | one `MouseInputAdapter`, installed once behind `mouseHandlersInstalled` for the life of the sheet | row selection, `TaskHierarchyEditIntent` row move, task popup |
| Spreadsheet column header | `view/spreadsheet/selection/event/HeaderMouseListener.java` | `mouseClicked` / `mousePressed` / `mouseReleased` | `handleHeaderClick` (sort — only the resource sheet installs a handler, via `ResourceView.sortByViewColumn`; the task sheet falls through), `selectColumnAndAllRows`, `SpreadSheetColumnMenu` |
| Column width gesture | `view/spreadsheet/SpreadSheet.java` (`columnResizeTracker`) | `mousePressed` / `mouseReleased` on the header | `SpreadSheetColumnModel.markWidthManuallyAdjusted` |
| Spreadsheet corner (select-all) | `view/spreadsheet/common/SpreadSheetCorner.java` | one `MouseAdapter` installed by `view/spreadsheet/common/GradientCorner.java` | `selectEntireSpreadsheet`, `SpreadSheetColumnsPopupMenu` / `TimeSpreadSheetColumnsPopupMenu` |
| Chart corner | `view/chart/ChartCorner.java` | one `MouseAdapter` installed by `view/spreadsheet/common/GradientCorner.java` | `TimeChartPanel.getPopupMenu` |
| Gantt / graph | `view/graph/GraphInteractor.java` | `GraphInteractor` registers once; `dispose()` removes | `view/gantt/GanttInteractor.java` overrides only, it registers no listener of its own |

Popup dispatch for all of the above goes through the shared
`input/PopupTriggerController.java`. It reports a popup at most once per
press/release pair: a press that triggers returns `true` and remembers it, and
the matching release then returns `SUPPRESSED` instead of `SHOW`, so a platform
that triggers on both edges cannot open two menus.

## Keyboard

| Scope | Owner | Mechanism |
|---|---|---|
| Document window shortcuts | `frame/DocumentShortcuts.java` (`install`, reached through `GraphicManager.installDocumentShortcuts`) | document root pane `WHEN_IN_FOCUSED_WINDOW` |
| Ribbon Alt access keys | `ribbon/ModernRibbonPanel.java` (`installTabAccessKeys` / `uninstallTabAccessKeys`) | same root pane, paired install/uninstall, Alt chords only |
| Spreadsheet local editing | `view/spreadsheet/SpreadSheet.java` (`installClipboardPasteBindings`) | `WHEN_FOCUSED`, only the chords the root pane does not own |
| Spreadsheet duplicate removal | `view/spreadsheet/common/CommonSpreadSheet.java` (`removeRootPaneShortcutDuplicates`, `removeAncestorShortcut`) | deletes ETable's own F2/Ctrl+C/V/Escape/outline copies so the root pane stays the only owner |
| Spreadsheet key binding yield | `view/spreadsheet/SpreadSheet.java` (`processKeyBinding`) | hands Ctrl+keypad-`*` back to the root pane when the root action is enabled |
| Dialogs | `dialog/AbstractDialog.java` + `util/PopupDialogSupport.java` | one shared `bindRootPaneAction` binder for Escape, Enter, F1 |
| CCPM leveling comparison | `dialog/CcpmLevelingPanel.java` + `util/PopupDialogSupport.java` (`bindEscapeWithin`) | Escape cancels the comparison only while the focus is inside the panel |

## Wheel

`view/views/synchro/ScrollPaneSynchronizer.java` is the only class in the UI
tree that calls `addMouseWheelListener`, and it removes both listeners on
detach. Ctrl = zoom, Shift = horizontal, plain = vertical.

## Allowed exceptions

Each exception is a second listener on the *same component* with a
non-overlapping gesture family, not a second path to the same command.

- **Column header** carries `HeaderMouseListener` (selection, sort, popup) and
  `SpreadSheet.columnResizeTracker` (persisted width). The resize gesture
  returns early in `HeaderMouseListener.mouseClicked` when the press is on a
  column boundary, so the two never both act on one click.
- **`view/spreadsheet/editor/DateEditor.java`** attaches a mouse listener to
  its text field to keep the caret on click. It is editor-local caret
  handling, not a command route.
- **`view/spreadsheet/common/SpreadSheetRowHeader.java`** installs its adapter
  once and never removes it. The header is a child component of the sheet, so
  it is collected together with the sheet and cannot outlive it; a re-created
  sheet gets a new header and a new adapter.
- **`view/gantt/GanttInteractor.java`** tests
  `isRightMouseButton() || isPopupTrigger()` in `mousePressed` before
  delegating to `GraphInteractor`. This is **not** a duplicate popup path and
  must not be "simplified" away. `GraphInteractor.mousePressed` returns early
  for a right-button press, and on platforms that trigger the popup on release
  the press is not a popup trigger, so without this test nothing would select
  the bar and the release-triggered menu would act on the previously selected
  one. The test means "this press starts a context-menu gesture on this
  platform"; the single dispatch still happens in `PopupTriggerController`.
- **F1 has two tiers by design.** `help/HelpUtil.java` registers a
  `KeyEventDispatcher` that resolves help for the focused component from its
  context map and consumes the key only when it finds a target; otherwise the
  key falls through to the root-pane `F1` binding that runs
  `ACTION_MICROPROJECT_DOCUMENTATION`. Context help and the documentation
  command are different destinations, and the dispatcher never runs the
  documentation action.

## Enforcement

| Invariant | Test (`view/UiInputArchitectureTest`) |
|---|---|
| No production `KeyListener` dispatches commands | `productionUiHasNoKeyListenerInputPath` |
| One wheel owner, symmetric registration | `mouseWheelListenersAreOwnedOnlyByTheScrollPaneSynchronizer` |
| `GlobalPreferences` registrations are undone | `everyGlobalPreferencesListenerRegistrationHasAMatchingRemoval` |
| Enter has one owner per dialog | `everyFlatLafDialogBoxDeclaresItsEnterDefaultButton` |
| Each data surface keeps its reviewed mouse-listener count | `everyDataSurfaceKeepsItsReviewedMouseListenerCount` |
| Corner popups use the shared press/release route | `everyPopupSurfaceUsesTheSharedPopupTriggerController` |
| Gantt keeps its gesture-start test and one dispatch | `ganttPopupGestureSelectsOnPressAndLeavesDispatchToTheSharedController` |
| Escape and F1 are declared only in `AbstractDialog`, through the shared binder | `dialogEscapeAndHelpAreDeclaredOnlyInAbstractDialog` |
| Menu, toolbar, ribbon button and Alt KeyTip run one canonical `Action` once | `RibbonCommandConvergenceTest` |
| This document names only classes that exist, and names every owner | `documentedInputRouteOwnersExist` |

GUI acceptance evidence for the physical routes lives in the Robot fixtures
described by [gui-quality-gate.md](gui-quality-gate.md); this document records
ownership, not behavior.

## Completion-criteria coverage (#414)

"gate" means the test runs in `:microproject_ui:test`, which runs on every pull
request. "smoke" means it also runs in the GUI acceptance job, whose functional
leg is currently `functional-smoke-ja-100` (20 tests). "exists" means the test
is real but is not executed by either gate on every pull request.

| #414 criterion | Test | gate | smoke |
|---|---|---:|---:|
| One active input path per scope, one execution per action | `UiInputArchitectureTest`, `CommandRouteMatrixTest`, `MicrosoftShortcutsRootPaneTest` | yes | — |
| Single Swing `ModernRibbonPanel` renderer (ADR-0002) | policy, no test | — | — |
| One Graph wheel owner, no recursive registration | `UiInputArchitectureTest.mouseWheelListenersAreOwnedOnlyByTheScrollPaneSynchronizer`, `GanttWheelZoomTest` | yes | yes |
| Zero production `KeyListener` for command dispatch | `UiInputArchitectureTest.productionUiHasNoKeyListenerInputPath` | yes | — |
| Listener registration/removal symmetry | `UiInputArchitectureTest.everyGlobalPreferencesListenerRegistrationHasAMatchingRemoval`, `ProjectCloseReleaseTest`, `SpreadSheetCornerLifecycleTest`, `GraphInteractorLifecycleTest`, `SplittedViewLifecycleTest`, `ViewNodeModelCacheLifecycleTest` | yes | exists |
| Ribbon tab / Alt key tip / button / menu / toolbar run the action once | `RibbonCommandConvergenceTest` (five routes, one canonical `Action`, one execution each), `RibbonTabGuiAcceptanceTest`, `ClassicMenuRootPaneShortcutGuiAcceptanceTest`, `RibbonDialogCommandGuiAcceptanceTest` | convergence | exists |
| Spreadsheet first-character/IME, F2, F3, Tab, Esc, clipboard, insert, find, indent | `TaskTextInputGuiAcceptanceTest`, `U26SpreadsheetInputTransactionGuiAcceptanceTest`, `SpreadSheetEditingBindingsTest`, `MicrosoftShortcutsRootPaneTest.f3ClearsTheActiveViewFilterThroughTheDocumentShortcutAction`, `MicrosoftShortcutsRootPaneTest.shiftF5DispatchesTheFindRouteOnce`, `MicrosoftShortcutsRootPaneTest.microsoftShortcutKeyPressInvokesRoutedAction`, `NodeListTransferablePasteFailureTest.copiedTaskRowsPasteAboveSelectionAndCanBePastedRepeatedly` | F3, find, clipboard dispatch | U26 |
| Row/cell/header selection, double-click info, right-click popup, header sort | `SpreadSheetMouseInteractionTest` (selection, double-click, body and row-header popup press *and* release), `UiInputArchitectureTest.everyPopupSurfaceUsesTheSharedPopupTriggerController`, `TaskTableGanttGridGuiAcceptanceTest`, `TaskInformationRibbonGuiAcceptanceTest`, `ResourceHeaderSortingGuiAcceptanceTest`, `ResourceSheetRowPopupGuiAcceptanceTest` | unit press/release | header sort, row popup |
| Gantt plain/Shift/Ctrl wheel, drag, autoscroll, dependency, zoom boundary | `GanttWheelZoomTest` (Ctrl wheel in/out, plain wheel no zoom, anchor, **both scale ends**), `TaskTableGanttGridGuiAcceptanceTest.physicalGanttWheelModifiers...`, `GanttBarDateDragGuiAcceptanceTest`, `PertInteractionGuiAcceptanceTest` | wheel zoom and both scale ends | wheel/drag/dependency |
| F1 help, title search focus, dialog Enter/Esc/default button | `RibbonCtrlF1GuiAcceptanceTest`, `OfficeChromeSearchGuiAcceptanceTest`, `FlatUiSupportDialogBindingsGuiAcceptanceTest` | — | exists |
| Two documents do not cross shortcuts/selection/focus/listeners | `TwoDocumentShortcutIsolationGuiAcceptanceTest` | — | yes |
| Selection/Gantt survive redraw and save/reload | `WorkspaceConflictSaveGuiAcceptanceTest.physicalGanttZoomAndScrollSurviveMpoWorkspaceReload` (physical row selection survives the MPO close/File-Open round trip), `CommonSpreadSheetWorkspaceV2Test`, `FreshProcessMpoRestartGuiAcceptanceTest`, `RevisionedProjectionIndexGuiAcceptanceTest` | selection serialization | full GUI |

Deliberately still open, so it is not mistaken for finished:

- The zoom-boundary assertion pins the observable contract, not one guard:
  `GanttWheelZoomTest.ctrlWheelStopsAtBothScaleEndsWithoutChangingTheTimescale`
  drives the real wheel route at both ends, but *both*
  `ScrollPaneSynchronizer.performZoomStep` and `TimeScaleManager` clamp, so no
  single-point edit can reach it. The redundancy is the property under test.
- The column-header popup has no behavioral press/release test: unlike the sheet
  body and the row header it builds and shows `SpreadSheetColumnMenu` itself, so
  a headless test cannot observe the dispatch without a window. It is covered by
  the static route guard only.
- The GUI acceptance job runs a 20-test smoke leg, so the `exists` rows are not
  exercised on every pull request. #414's own exit condition requires the
  complete physical-route and locale/DPI gates on one final head.
- Three adversarial review rounds are a process requirement, not a test.


## Production count record

Count only #414 production Java changes. For each merge, compare its first
parent to the merge with `git diff --numstat` under `modules/microproject_ui/src/main`.
The test and documentation merges #1741, #1744 and #1778 contribute zero.

| Change | Added | Removed | Net |
|---|---:|---:|---:|
| Corner popup handling (#1677, `e634b961d`) | 39 | 23 | +16 |
| Dialog button lifecycle (#3438, `9bd8485d6`) | 20 | 23 | −3 |
| Shared corner gesture handling against `44239fc78` | 31 | 79 | −48 |
| Total | 90 | 125 | −35 |

| Metric | Before #414 changes | At `44239fc78` | After |
|---|---:|---:|---:|
| Lines in the four files | 507 | 520 | 472 |
| Named classes | 4 | 4 | 4 |
| Anonymous corner mouse adapters | 2 | 2 | 1 |
| Listener registration sites | 7 | 7 | 6 |
| Runtime mouse listeners per interactive corner | 1 | 1 | 1 |

The four files are `ChartCorner`, `SpreadSheetCorner`, `GradientCorner` and
`PopupDialogSupport`. The first column subtracts the earlier #414 deltas from
the base, excluding unrelated history. Count source lines including headers,
named class declarations and calls matching `\badd\w*Listener\(`.
Each interactive corner installs the shared handler once and owns its own
press state. The passive corner in `ScaledScrollPane` installs nothing.
