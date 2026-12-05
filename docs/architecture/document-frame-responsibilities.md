# DocumentFrame responsibilities

`com.microproject.ui.frame.DocumentFrame` hosts one open project document. This
inventory fixes what the class owns so that splitting it (#1870) moves each
responsibility to one named owner instead of spreading it further. GraphicManager
splitting is tracked separately in #738.

Line numbers are from branch `issue/1870-documentframe-inventory` (based on
master `a549d2b`), after the first split unit; the file has 3,363 lines
(3,529 before it).

| # | Responsibility | Main symbols | Lines | Notes |
|---|---|---|---|---|
| 1 | Frame construction | constructor, `setMainView`, `updateStatusBarZoom` | 270–346 | Builds `MainView`, status bar, Task Inspector split pane; registers project, preference, schedule and undo listeners. |
| 2 | Dialog launchers | `doBaselineDialog`, `applyBaseline`, `doChangeWorkingTimeDialog`, `doLevelResourcesDialog`, `doUpdateTasksDialog`, `doCustomReportDialog`, ... | 347–595 | Opens model dialogs for the selection. Also holds `getSelectedNodes` / `getSelectedImpl`. |
| 3 | Task command routing | `routeTaskCommand` and the `apply*`, `insertTask*`, resource-leveling, status-date and mutation helpers; `EditableTaskTargets`, `publishTaskCommandResult` | 596–1450 | The largest block (about 850 lines). Typed ribbon command → model mutation → `RibbonCommandResult`. |
| 4 | Link, Undo/Redo, selection snapshot | `doLinkTasks`, `doUnlinkTasks`, `doUndoRedo`, `SelectionSnapshot` | 1452–1744 | Restores the spreadsheet selection after Undo/Redo. |
| 5 | Zoom, outline and clipboard commands | `doZoomIn/Out`, `doIndent/Outdent`, `doHierarchyIndent`, `moveProject`, `doCut/Copy/Paste*` | 1745–1986 | Thin routes to the active view and spreadsheet. |
| 6 | View host | lazy getters `getGanttView` … `getResourceUsageView`; `activateView`, `activateTopView`, `activateBottomView`, `deactivateBottomView`, bottom-pane focus tracking | 1987–2505 | Seventeen view fields (`protected`; tests assign some directly). Report view is created with `new ReportView(this)` (the reflective creation listed in `application-use-case-boundaries.md` is no longer used here; unifying report integration stays with #740). |
| 7 | Selection and Task Inspector | `selectionChanged`, `showTaskInspector`, `setIgnoreWarnings`, `refreshTaskDiagnostics`, `findTaskNode` | 2506–2659 | Forwards selection to the bottom pane and the Format Painter. |
| 8 | Task text formatting and Format Painter | delegates to `TaskTextFormatController` | 2660–2738 | **Split out (first unit).** State and logic live in `TaskTextFormatController`; DocumentFrame keeps the package-private entry points that GraphicManager calls. |
| 9 | Task selection resolver | `getSelectedTaskNodes`, `resolveTaskSelection`, `activeTaskSelectionOwner`, `hasTaskSelection` | 2739–2828 | The one resolver shared by command enablement and execution. |
| 10 | Undo integration | `editPosted`, `historySettled`, `getUndoController`, `refreshUndoButtons` | 2829–2937 | |
| 11 | Model events and misc | `addNodeForImpl`, `objectChanged`, `nameChanged`, `groupDirtyChanged`, `setTabNameAndTitle` | 2938–3053 | Renames the tab when the project changes. |
| 12 | Close coordination | `cleanUp`, `resetViews`, `forAllViews`, `onClose` | 3054–3148 | Removes listeners, closes caches and MPOF artifacts, cancels the job queue. The view list is written twice (`resetViews`, `forAllViews`) and `resetViews` runs twice. |
| 13 | Workspace save/restore | `restoreWorkspace`, `createWorkspace`, nested `Workspace` | 3149–3295 | `DocumentFrame.Workspace` is a persisted class name in workspace data: move logic only, never the nested class. |
| 14 | Find, active state, menu item | `doFind`, `setActive`, `getActiveTopView/BottomView`, `objectSelected` | 3296–3363 | |

## Split order

Each unit is one behavior-preserving pull request that keeps the public and
package-private entry points of DocumentFrame (callers such as GraphicManager
are not edited in the same PR). Every PR runs `:microproject_ui:test` and the
required `GUI acceptance` check.

1. Task text formatting and Format Painter (row 8) → `TaskTextFormatController`. Done in #1870's first PR.
2. Close coordination (row 12): one view list used by both `cleanUp` and `resetViews`; move the close sequence to a `DocumentFrameCloser`-style helper. #1928.
3. View host (row 6): move the view fields, lazy getters and top/bottom activation to a `DocumentViewHost`. #1929; may need two PRs (getters, then activation).
4. Task command routing (row 3): move `routeTaskCommand` and its helpers to a `TaskCommandRouter`. #1930; resource leveling moves first, in its own PR.

Frame construction (row 1) stays in DocumentFrame: it is the frame's own job
and becomes small once rows 3, 6 and 12 move out. Dialog launchers (row 2) and
workspace (row 13) are left until the above are done.
