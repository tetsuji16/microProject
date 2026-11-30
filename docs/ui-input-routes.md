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
| Spreadsheet column header | `view/spreadsheet/selection/event/HeaderMouseListener.java` | `mouseClicked` / `mousePressed` / `mouseReleased` | `handleHeaderClick` (sort), `selectColumnAndAllRows`, `SpreadSheetColumnMenu` |
| Column width gesture | `view/spreadsheet/SpreadSheet.java` (`columnResizeTracker`) | `mousePressed` / `mouseReleased` on the header | `SpreadSheetColumnModel.markWidthManuallyAdjusted` |
| Spreadsheet corner (select-all) | `view/spreadsheet/common/SpreadSheetCorner.java` | one `MouseAdapter` | `selectEntireSpreadsheet`, `SpreadSheetColumnsPopupMenu` / `TimeSpreadSheetColumnsPopupMenu` |
| Chart corner | `view/chart/ChartCorner.java` | one `MouseAdapter` | `TimeChartPanel.getPopupMenu` |
| Gantt / graph | `view/graph/GraphInteractor.java` | `GraphInteractor` registers once; `dispose()` removes | `view/gantt/GanttInteractor.java` overrides only, it registers no listener of its own |

Popup dispatch for all of the above goes through the shared
`input/PopupTriggerController.java`, which returns `SHOW` at most once for a
press/release pair so a platform that triggers on both cannot open two menus.

## Keyboard

| Scope | Owner | Mechanism |
|---|---|---|
| Document window shortcuts | `frame/GraphicManager.java` (`applyMicrosoftShortcuts`, reached through `installDocumentShortcuts`) | document root pane `WHEN_IN_FOCUSED_WINDOW` |
| Ribbon Alt access keys | `ribbon/ModernRibbonPanel.java` (`installTabAccessKeys` / `uninstallTabAccessKeys`) | same root pane, paired install/uninstall, Alt chords only |
| Spreadsheet local editing | `view/spreadsheet/SpreadSheet.java` (`installClipboardPasteBindings`) | `WHEN_FOCUSED`, only the chords the root pane does not own |
| Spreadsheet duplicate removal | `view/spreadsheet/common/CommonSpreadSheet.java` (`removeRootPaneShortcutDuplicates`, `removeAncestorShortcut`) | deletes ETable's own F2/Ctrl+C/V/Escape/outline copies so the root pane stays the only owner |
| Spreadsheet key binding yield | `view/spreadsheet/SpreadSheet.java` (`processKeyBinding`) | hands Ctrl+keypad-`*` back to the root pane when the root action is enabled |
| Dialogs | `dialog/AbstractDialog.java` + `util/PopupDialogSupport.java` | one shared `bindRootPaneAction` binder for Escape, Enter, F1 |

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
- **`view/gantt/GanttInteractor.java`** still tests
  `isRightMouseButton() || isPopupTrigger()` in `mousePressed` before
  delegating to `GraphInteractor`. The shared `PopupTriggerController` still
  performs the actual popup dispatch, so this is a redundant pre-check rather
  than a second owner; removing it is tracked as follow-up work.

## Enforcement

| Invariant | Test (`view/UiInputArchitectureTest`) |
|---|---|
| No production `KeyListener` dispatches commands | `productionUiHasNoKeyListenerInputPath` |
| One wheel owner, symmetric registration | `mouseWheelListenersAreOwnedOnlyByTheScrollPaneSynchronizer` |
| `GlobalPreferences` registrations are undone | `everyGlobalPreferencesListenerRegistrationHasAMatchingRemoval` |
| Enter has one owner per dialog | `everyFlatLafDialogBoxDeclaresItsEnterDefaultButton` |
| Each data surface registers its mouse gesture once | `everyDataSurfaceRegistersItsMouseGestureOnce` |
| Corner popups use the shared press/release route | `cornerPopupsUseTheSharedPopupTriggerController` |
| This document names only classes that exist | `documentedInputRouteOwnersExist` |

GUI acceptance evidence for the physical routes lives in the Robot fixtures
described by [gui-quality-gate.md](gui-quality-gate.md); this document records
ownership, not behavior.
