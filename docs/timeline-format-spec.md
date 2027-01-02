# Timeline Format tab: command target, result and save scope

Specification basis: Microsoft, "Create a timeline in Project"
(https://support.microsoft.com/en-us/project/create-a-timeline-in-project), Timeline Tools > Format.
Implementation: `ViewFormatCommands.registerTimelineTeamPlannerFormatActions`, `TimelineDialogBox`,
`TimelineViewSettings`. Issue: #942 (Report object formatting is tracked separately, see the end).

The Timeline is a document-owned upper pane, not an exclusive working view. Showing it does not
switch the editing context. Focusing its contents selects Timeline Format; returning to the working
view leaves the pane visible. Its Close button hides only that pane and restores the working view;
Close in the independent window disposes just that window. Commands require the active Timeline;
the three selection commands are additionally enabled only while at least one task is selected in the
Timeline chooser (`GraphicManager`, `timelineSelection`).

Save scope has three kinds. "Task" means the task's own persisted flag (MPO/MSPDI). "View" means the
Timeline view settings, stored with the workspace (`TimelineViewSettings.saveSettings`). "None" means
the command only produces a clipboard image or opens a dialog.

| Action id | Target | Result | Save scope | Undo |
|---|---|---|---|---|
| TimelineTextStyles | View | Label and date font size/bold | View | No (display option) |
| TimelineSetDateRange | View | Fixed or automatic axis range | View | No |
| TimelineShowTaskDates | View | Dates beside bars | View | No |
| TimelineShowToday | View | Today line | View | No |
| TimelineShowTimescale | View | Timescale ruler | View | No |
| TimelineShowTaskProgress | View | Progress fill | View | No |
| TimelineViewExpand | View | Expanded bar lanes | View | No |
| TimelineBarSetLabel | View | Bar labels | View | No |
| TimelineViewOverlappedTasksShow | View | Overlapping tasks | View | No |
| TimelineViewPanAndZoomShow | View | Pan and zoom bar | View | No |
| TimelineViewTextLineHeight | View | Text line count (1 to 4) | View | No |
| TimelineInsertBar | View, selected tasks | New empty bar; selected live editable tasks move onto it and are displayed. Disabled at the 20-bar limit or in a read-only project; no fallback to the last bar | View and Task | Display flag only |
| TimelineAddExistingTasks | Chosen tasks | Chosen tasks shown | Task | Yes |
| TimelineInsertTask | New task | New task shown on the timeline | Task | Yes |
| TimelineInsertCallout | New task | New task shown as a callout | Task and View | Yes |
| TimelineInsertMilestone | New task | New milestone shown | Task | Yes |
| TimelineDisplayOnTimeline | Selected tasks | Toggle shown/hidden | Task | Yes |
| TimelineDisplayAsCallout | Selected tasks | Toggle callout style, showing them if hidden | Task and View | Yes, one step |
| TimelineRemoveTask | Selected tasks | Hidden from the timeline; tasks stay in the project | Task | Yes |
| Font group (family, size, Bold, Italic, Underline, Font Color, Background Color) | Selected tasks that are shown | Text and bar color of those items only | View | Yes, one step |
| TimelineCopyForEmail | Image | Clipboard picture, e-mail width | None | n/a |
| TimelineCopyForPresentation | Image | Clipboard picture, presentation width | None | n/a |
| TimelineCopyFullSize | Image | Clipboard picture, full width | None | n/a |

Rules: a command changes only its target; other tasks, task schedule values, other views and
read-only or foreign-project tasks are left unchanged and create no history entry. A repeated
identical setting creates no history entry. These rules are exercised by
`TimelineTeamPlannerRibbonGuiAcceptanceTest` (select, command, Undo/Redo, read-only and foreign task).

## Font group on the Timeline (#4226)

While the Timeline is active, the Font group formats the selected items and never the tasks. The Gantt chart,
the tables and the reports keep their look, and so do the other items.

- Background Color fills the bar, the milestone or the text box of a callout. Automatic returns to the normal color.
- An attribute that was never set on the Timeline follows the task. A workspace saved before this rule has no item
  formats, so its Timeline looks as before. There the cell background of a task is drawn behind its name only.
- A color chosen here is used as chosen. It is replaced only where the text would vanish, such as white text beside
  a short bar.
- The group is disabled when no selected task is shown on the Timeline, and in a read-only project.
  Add to Timeline and Move stay available for a selected task that is not shown.
- One command is one history step. Undo and Redo are refused as a whole when a target is read-only, deleted or has
  another format by then. A command that changes nothing leaves no step.
- The formats are stored by task ID in the Timeline settings of the document's workspace (`item.<id>.<attribute>`).
  The project file does not hold them, so they do not travel to another user with the file alone.

## Report object formatting

Selecting the table of a **named custom Table report** shows Table Design. Its Banded Rows
command changes alternating row backgrounds in the preview and exported PDF. The style belongs
to this named report preset in the current project's MPO, not to the task rows or other reports.
One document Undo/Redo reverses/reapplies it. Changing report or leaving the view clears the
object selection. A read-only project cannot change the style.

The built-in table reports and the builder's Chart/Comparison previews are not selectable
formatting objects. Chart, shape and picture editing remain open under #942 and #1180 (Phase 3);
no corresponding placeholder tabs or commands should be offered. Named table evidence:
`NamedTableReportGuiAcceptanceTest.physicalNamedTableSelectionBandedRowsUndoAndMpoRoundTrip`.
