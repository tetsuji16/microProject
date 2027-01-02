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
| TimelineSetDateRange | Selected Timeline bar | Fixed or automatic local axis range | View | Yes, one step |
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
| TimelineCopyForEmail | Image | Clipboard picture, e-mail width | None | n/a |
| TimelineCopyForPresentation | Image | Clipboard picture, presentation width | None | n/a |
| TimelineCopyFullSize | Image | Clipboard picture, full width | None | n/a |

Rules: a command changes only its target; other tasks, task schedule values, other views and
read-only or foreign-project tasks are left unchanged and create no history entry. A repeated
identical setting creates no history entry. These rules are exercised by
`TimelineTeamPlannerRibbonGuiAcceptanceTest` (select, command, Undo/Redo, read-only and foreign task).

## Selecting a displayed Timeline object (#4224)

Microsoft's Timeline workflow selects the task directly before applying Format. Click a rendered
bar/diamond, label or callout box to replace the selection; Ctrl-click toggles that item's membership.
An ordinary click on empty space clears the selection. The chooser and canvas share one selection,
including the contextual ribbon. In intersecting hit shapes the last-painted visible object wins.
The input geometry is the last completed on-screen paint, invalidated on layout/contents refresh;
a detached/hidden or foreign task cannot be selected by a stale hit. Clipboard pictures never
publish hit geometry. This is selection only, not a task edit, and posts no history step or saved data.
Dragging items, independent timelines' date axes, and individual background colours are separate
features; this does not claim those MSP capabilities.

## Per-item Timeline Font group (#4226)

The existing ribbon font family, size, bold, italic, underline, Font Color and Background Color
commands target the selected **displayed** Timeline items when Timeline owns the ribbon context.
They edit a Timeline appearance override, not Task typography or Gantt labels. Background Color
fills the selected bar/diamond (or callout box); Automatic returns to the normal fill. With no
override, old workspaces retain the pre-existing task font and label background fallback.
Selections composed of hidden, detached, read-only or foreign tasks are not eligible for this Font group.
Task > Add to Timeline remains available for hidden chooser rows independently.

The view-specific style is keyed by the owning project's task identity, with a document-owned
in-memory store shared when the Timeline UI is rebuilt. A command posts one history step;
stale/conflicting replay is rejected before changing any other selected item.
It is saved through the existing per-user workspace route (the same MPO file's collaboration/local
workspace), not the shared MPO project XML. Reopening in that workspace preserves appearance;
a different user's workspace or transferring only the MPO does not transfer this view preference.
No core MPO version or Task properties are introduced.

## Independent bar axes (#4230)

A click on a painted bar section's empty header or body selects that bar, clearing task selection;
a clicked task instead owns item formatting. Date Range is enabled only for an editable selected
bar. Choose shared, local automatic (fit only that bar's tasks), or a fixed range. Confirming an
unchanged mode does not create a history entry. Empty bars remain
selectable and use the project range when automatic. Old workspaces retain their legacy shared axis
until a bar receives an explicit override. Bar arrays, Today marks, actual visible task/callout
geometry, copied image and hit testing use each bar's own projection. Out-of-range tasks do not
appear but retain the persisted source visibility flag and all schedule values. A reversed or
invalid range is rejected. Each edit is Undoable and persists through the existing user workspace.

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
