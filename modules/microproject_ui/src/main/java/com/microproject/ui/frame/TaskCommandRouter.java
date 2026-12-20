/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.ui.frame;

import java.util.ArrayList;
import java.util.List;

import javax.swing.JOptionPane;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.TeamPlannerService;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskMoveService;
import com.microproject.node.Node;
import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.dialog.StatusDateDialog;
import com.microproject.ui.dialog.TimelineDialogBox;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.collaboration.CollaborationHelper;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.undo.SwingUndoAdapter;

/**
 * Task commands of one document frame: the typed ribbon command to the model change
 * and its {@link RibbonCommandResult}. Moved out of {@link DocumentFrame} unchanged;
 * {@link DocumentFrame#routeTaskCommand} delegates here (#1930). The legacy
 * {@code do*} methods stay on the frame and are still called through it, so a frame
 * subclass that overrides one keeps working as a dispatched legacy adapter.
 */
final class TaskCommandRouter implements MenuActionConstants {
	private final DocumentFrame frame;

	TaskCommandRouter(DocumentFrame frame) {
		this.frame = frame;
	}

	/**
	 * Routes a task command through the same typed pipeline used by all
	 * presentations.  The legacy do* methods remain virtual and callable by
	 * integrations; a subclass which overrides one of them is treated as a
	 * dispatched legacy adapter when it does not publish a semantic result.
	 */
	RibbonCommandResult route(CommandId command) {
		java.util.Objects.requireNonNull(command, "command");
		frame.lastTaskCommandResult = null;
		switch (command) {
		case INSERT -> frame.lastTaskCommandResult = insertTaskRows(command);
		case INSERT_MILESTONE -> frame.lastTaskCommandResult = insertTaskKind(command, false);
		case INSERT_SUMMARY -> frame.lastTaskCommandResult = insertTaskKind(command, true);
		case DELETE -> frame.lastTaskCommandResult = executeTaskTableMutation(command, frame::doDelete, true);
		case CUT -> frame.lastTaskCommandResult = executeSpreadsheetClipboardCommand(command, frame::doCut);
		case COPY -> frame.lastTaskCommandResult = executeSpreadsheetClipboardCommand(command, frame::doCopy);
		case PASTE -> frame.lastTaskCommandResult = executeTaskTableMutation(command, frame::doPaste, true);
		case PASTE_INSERT -> frame.lastTaskCommandResult = executeTaskTableMutation(command, frame::doPasteInsert, true);
		case LINK -> frame.doLinkTasks();
		case UNLINK -> frame.doUnlinkTasks();
		case INDENT -> frame.doIndent();
		case OUTDENT -> frame.doOutdent();
		case EXPAND -> frame.lastTaskCommandResult = executeTaskTableMutation(command, frame::doExpand, true,
			frame.resolveTaskSelection(false, false));
		case COLLAPSE -> frame.lastTaskCommandResult = executeTaskTableMutation(command, frame::doCollapse, true,
			frame.resolveTaskSelection(false, false));
		case HIDE_SELECTED -> frame.lastTaskCommandResult = applyTaskVisibility(command, true);
		case SHOW_ALL -> frame.lastTaskCommandResult = applyTaskVisibility(command, false);
		case TASK_MODE_MANUAL -> frame.lastTaskCommandResult = applyTaskMode(command, com.microproject.model.task.TaskModeService.Mode.MANUAL);
		case TASK_MODE_AUTOMATIC -> frame.lastTaskCommandResult = applyTaskMode(command, com.microproject.model.task.TaskModeService.Mode.AUTOMATIC);
		case INACTIVATE_TASK -> frame.lastTaskCommandResult = applyInactivateTask(command);
		case RESPECT_LINKS -> frame.lastTaskCommandResult = applyRespectLinks(command);
		case TASK_MOVE_FORWARD_DAY -> frame.lastTaskCommandResult = applyTaskMove(command, TaskMoveService.DAY);
		case TASK_MOVE_FORWARD_WEEK -> frame.lastTaskCommandResult = applyTaskMove(command, TaskMoveService.WEEK);
		case TASK_MOVE_FORWARD_FOUR_WEEKS -> frame.lastTaskCommandResult = applyTaskMove(command, TaskMoveService.FOUR_WEEKS);
		case TASK_MOVE_BACK_DAY -> frame.lastTaskCommandResult = applyTaskMove(command, -TaskMoveService.DAY);
		case TASK_MOVE_BACK_WEEK -> frame.lastTaskCommandResult = applyTaskMove(command, -TaskMoveService.WEEK);
		case TASK_MOVE_BACK_FOUR_WEEKS -> frame.lastTaskCommandResult = applyTaskMove(command, -TaskMoveService.FOUR_WEEKS);
		case TASK_MOVE_FORWARD_CUSTOM -> frame.lastTaskCommandResult = applyCustomTaskMove(command, 1);
		case TASK_MOVE_BACK_CUSTOM -> frame.lastTaskCommandResult = applyCustomTaskMove(command, -1);
		case TASK_ADD_TO_TIMELINE -> frame.lastTaskCommandResult = applyAddToTimeline(command);
		case RESOURCE_LEVEL_ALL -> frame.lastTaskCommandResult = frame.resourceLeveling.applyResourceLevelAll(command);
		case RESOURCE_LEVEL_RESOURCE -> frame.lastTaskCommandResult = frame.resourceLeveling.applyResourceLevelResources(command);
		case RESOURCE_LEVEL_SELECTION -> frame.lastTaskCommandResult = frame.resourceLeveling.applyResourceLevelSelection(command);
		case RESOURCE_CLEAR_LEVEL_ALL -> frame.lastTaskCommandResult = frame.resourceLeveling.clearResourceLeveling(command, false);
		case RESOURCE_CLEAR_LEVEL_SELECTION -> frame.lastTaskCommandResult = frame.resourceLeveling.clearResourceLeveling(command, true);
		case NEXT_OVERALLOCATION -> frame.lastTaskCommandResult = selectNextOverallocatedTask(command);
		case STATUS_DATE -> frame.lastTaskCommandResult = applyStatusDate(command);
		case MARK_ON_TRACK -> frame.lastTaskCommandResult = applyMarkOnTrack(command);
		case PERCENT_COMPLETE_0 -> frame.lastTaskCommandResult = applyPercentComplete(command, 0D);
		case PERCENT_COMPLETE_25 -> frame.lastTaskCommandResult = applyPercentComplete(command, 0.25D);
		case PERCENT_COMPLETE_50 -> frame.lastTaskCommandResult = applyPercentComplete(command, 0.5D);
		case PERCENT_COMPLETE_75 -> frame.lastTaskCommandResult = applyPercentComplete(command, 0.75D);
		case PERCENT_COMPLETE_100 -> frame.lastTaskCommandResult = applyPercentComplete(command, 1D);
		case UPDATE_PROJECT -> frame.lastTaskCommandResult = openUpdateProject(command);
		}
		if (frame.lastTaskCommandResult == null)
			frame.lastTaskCommandResult = RibbonCommandResult.dispatched(command.actionId());
		frame.lastTaskCommandResult = frame.lastTaskCommandResult.withActiveView(frame.getTopViewId());
		frame.syncTaskStateToggles();
		return frame.lastTaskCommandResult;
	}

	private RibbonCommandResult applyTaskVisibility(CommandId command, boolean hide) {
		List<Long> selectedTaskIds = frame.getSelectedTaskIds();
		if (frame.project == null)
			return RibbonCommandResult.rejected(command.actionId(), "no-active-document")
				.withSelectedTaskIds(selectedTaskIds).withActiveView(frame.getTopViewId());
		if (frame.project.isReadOnly())
			return RibbonCommandResult.rejected(command.actionId(), "document-read-only")
				.withSelectedTaskIds(selectedTaskIds).withActiveView(frame.getTopViewId());

		List<Node> selectedNodes = hide ? frame.getSelectedVisibilityTaskNodes() : List.of();
		List<Task> affectedTasks = hide
			? TaskVisibilityService.tasksToHide(selectedNodes)
			: TaskVisibilityService.tasksToShow(frame.project);
		List<Long> affectedTaskIds = affectedTasks.stream().map(Task::getUniqueId)
			.filter(id -> id != null).toList();
		if (hide && affectedTasks.isEmpty())
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
				"no-selection", selectedTaskIds, List.of(), frame.getTopViewId());
		if (!CollaborationHelper.tryLockNodes(frame.project, affectedTasks, frame, hide ? "hide" : "show"))
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
				DocumentFrame.LOCK_DENIED_REASON, selectedTaskIds, List.of(), frame.getTopViewId());

		int changed = hide
			? TaskVisibilityService.hideTasks(frame.project, affectedTasks, frame.getUndoController())
			: TaskVisibilityService.showTasks(frame.project, affectedTasks, frame.getUndoController());
		frame.getGraphicManager().setButtonState(frame.getSelectedImpl(), frame.project);
		GraphicManager.traceUi((hide ? "hide-selected" : "show-all")
			+ " result changedTasks=" + changed);
		return new RibbonCommandResult(command.actionId(),
			changed > 0 ? RibbonCommandResult.Status.CHANGED : RibbonCommandResult.Status.NO_CHANGE,
			"", selectedTaskIds, affectedTaskIds, frame.getTopViewId());
	}

	private RibbonCommandResult insertTaskRows(CommandId command) {
		SpreadSheet sheet = frame.getActiveSpreadSheet();
		if (sheet == null)
			return executeLegacyWithoutTable(command, () -> frame.addNodeForImpl(null));
		if (frame.project == null || frame.project.isReadOnly())
			return RibbonCommandResult.rejected(command.actionId(), "document-read-only");
		if (sheet.isHeaderColumnSelectionActive())
			return RibbonCommandResult.rejected(command.actionId(), "task-row-selection-required");
		int[] selectedRows = sheet.getSelectedRows();
		List<Node> selected = new ArrayList<>(sheet.getSelectedNodes());
		// When no rows are selected, or all selected rows are void (blank), use the
		// insertOneTaskRowAtCurrentRowOrBlank path which can fill an existing blank row
		// or append to the end of the sheet.
		boolean allVoid = !selected.isEmpty() && selected.stream().allMatch(Node::isVoid);
		if (selectedRows.length == 0 || allVoid) {
			if (allVoid) {
				// Treat all-void selection as no selection for insertion purposes.
				selected.clear();
			}
			var editSupport = frame.project.getUndoController() == null ? null : frame.project.getUndoController().getEditSupport();
			if (editSupport != null)
				editSupport.beginUpdate();
			Node inserted;
			try {
				inserted = sheet.insertOneTaskRowAtCurrentRowOrBlank();
				if (inserted == null)
					return RibbonCommandResult.rejected(command.actionId(), "insertion-not-allowed");
				// Insert creates a placeholder row; committing the name through the cell-edit
				// route is what turns it into a real task, as when a user types into the row.
				if (inserted.isVoid() && !sheet.commitTaskNameAtRow(inserted, UsabilityStrings.text("insert.task.name")))
					throw new IllegalStateException("inserted row could not be turned into a task");
			} catch (RuntimeException failure) {
				return RibbonCommandResult.failed(command.actionId(), failure);
			} finally {
				if (editSupport != null)
					editSupport.endUpdate();
			}
			sheet.restoreTaskRowSelection(List.of(inserted));
			frame.refreshUndoButtonsSafely();
			Long newId = ((Task) inserted.getImpl()).getUniqueId();
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.CHANGED, "", List.of(), List.of(newId), frame.getTopViewId());
		}
		String siblingRejection = selected.size() != selectedRows.length
			? "invalid-task-row-selection" : siblingTaskRowsRejection(selected, false);
		if (siblingRejection != null)
			return RibbonCommandResult.rejected(command.actionId(), siblingRejection);
		List<Node> inserted = sheet.insertTaskRowsAfter(selected.get(selected.size() - 1), selected.size());
		if (inserted.size() != selected.size())
			return RibbonCommandResult.rejected(command.actionId(), "insertion-not-allowed");
		sheet.restoreTaskRowSelection(inserted);
		frame.refreshUndoButtonsSafely();
		return RibbonCommandResult.changed(command.actionId(), DocumentFrame.taskIds(selected)).withActiveView("task");
	}

	/** Reject reason for a non-empty row selection that is not editable sibling tasks, else null. */
	private static String siblingTaskRowsRejection(List<Node> selected, boolean rejectReadOnly) {
		if (selected.stream().anyMatch(node -> !(node.getImpl() instanceof Task task)
				|| (rejectReadOnly && task.isReadOnly())))
			return "invalid-task-row-selection";
		Node parent = (Node) selected.get(0).getParent();
		if (parent == null || selected.stream().anyMatch(node -> node.getParent() != parent))
			return "selection-spans-task-groups";
		return null;
	}

	/**
	 * Task &gt; Insert &gt; Milestone / Summary Task. Milestone inserts one zero-duration
	 * task directly above the selected row; Summary inserts a task above the selected
	 * contiguous sibling rows and indents those rows under it. Both use the canonical
	 * Insert row path and the canonical Indent path, grouped as one Undo edit.
	 */
	private RibbonCommandResult insertTaskKind(CommandId command, boolean summary) {
		SpreadSheet sheet = frame.getActiveSpreadSheet();
		if (sheet == null || frame.project == null)
			return RibbonCommandResult.rejected(command.actionId(), "no-task-view");
		if (frame.project.isReadOnly())
			return RibbonCommandResult.rejected(command.actionId(), "document-read-only");
		frame.finishAnyOperations();
		if (sheet.isHeaderColumnSelectionActive())
			return RibbonCommandResult.rejected(command.actionId(), "task-row-selection-required");
		List<Node> selected = new ArrayList<>(sheet.getSelectedNodes());
		// A milestone on blank rows fills the current blank row instead of being rejected.
		if (!summary && !selected.isEmpty() && selected.stream().allMatch(Node::isVoid))
			selected.clear();
		if (summary && selected.isEmpty())
			return RibbonCommandResult.rejected(command.actionId(), "no-selection");
		if (!selected.isEmpty()) {
			String siblingRejection = siblingTaskRowsRejection(selected, true);
			if (siblingRejection != null)
				return RibbonCommandResult.rejected(command.actionId(), siblingRejection);
			if (summary) {
				int[] rows = sheet.nodesToRows(selected);
				if (rows.length != selected.size())
					return RibbonCommandResult.rejected(command.actionId(), "selection-not-visible");
				int[] sorted = rows.clone();
				java.util.Arrays.sort(sorted);
				for (int i = 1; i < sorted.length; i++)
					if (sorted[i] != sorted[i - 1] + 1)
						return RibbonCommandResult.rejected(command.actionId(), "selection-not-contiguous");
			}
		}
		List<Long> selectedIds = DocumentFrame.taskIds(selected);
		if (!selected.isEmpty() && !CollaborationHelper.tryLockNodes(frame.project, selected, frame,
				summary ? "insert summary" : "insert milestone"))
			return frame.rejectedWithSelection(command, DocumentFrame.LOCK_DENIED_REASON, selectedIds);
		var editSupport = frame.project.getUndoController() == null ? null : frame.project.getUndoController().getEditSupport();
		if (editSupport != null)
			editSupport.beginUpdate();
		Node inserted;
		try {
			if (selected.isEmpty()) {
				inserted = sheet.insertOneTaskRowAtCurrentRowOrBlank();
				if (inserted == null)
					return RibbonCommandResult.rejected(command.actionId(), "insertion-not-allowed");
			} else {
				inserted = sheet.insertTaskRowBefore(selected.get(0));
				if (inserted == null)
					return RibbonCommandResult.rejected(command.actionId(), "insertion-not-allowed")
						.withSelectedTaskIds(selectedIds);
			}
			// Insert creates a placeholder row; committing the name through the cell-edit
			// route is what turns it into a real task, as when a user types into the row.
			if (inserted.isVoid() && !sheet.commitTaskNameAtRow(inserted, com.microproject.ui.dialog.UsabilityStrings.text(
					summary ? "insert.summary.name" : "insert.milestone.name")))
				throw new IllegalStateException("inserted row could not be turned into a task");
			if (summary) {
				sheet.restoreTaskRowSelection(selected);
				int[] rows = sheet.nodesToRows(selected);
				if (rows.length != selected.size())
					throw new IllegalStateException("selection lost after insertion");
				sheet.executeAction(MenuActionConstants.ACTION_INDENT, rows);
			} else {
				((Task) inserted.getImpl()).setDuration(0L);
			}
		} catch (RuntimeException failure) {
			return RibbonCommandResult.failed(command.actionId(), failure).withSelectedTaskIds(selectedIds);
		} finally {
			if (editSupport != null)
				editSupport.endUpdate();
		}
		sheet.restoreTaskRowSelection(List.of(inserted));
		frame.refreshUndoButtonsSafely();
		Long newId = ((Task) inserted.getImpl()).getUniqueId();
		return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.CHANGED, "", selectedIds,
			List.of(newId), frame.getTopViewId());
	}

	/**
	 * One typed boundary for commands that mutate persisted state of the selected tasks.
	 * Canonical rejection order: no-active-document, document-read-only, the selection
	 * resolver's reason (no-selection, task-read-only, task-row-selection-required,
	 * no-task-selection), then collaboration-lock-denied. Every rejection carries the
	 * selected task ids and the active view.
	 *
	 * <p>Lock rationale (decided per command): Percent, Task Mode, Inactivate, Respect
	 * Links and Mark on Track mutate persisted task fields, so they lock their target
	 * tasks exactly like field edits in TaskCommandGateway ({@code lockLabel} non-null).
	 * Link/Unlink lock inside TaskCommandGateway and must not lock again here; Level and
	 * Clear Leveling lock the plan's affected tasks after preview because the mutated set
	 * differs from the selection. Pass {@code null} to skip locking.
	 */
	private EditableTaskTargets resolveEditableTaskTargets(CommandId command, String lockLabel) {
		ActiveTaskSelectionResolver.Selection selection = frame.resolveTaskSelection(true, true);
		List<Task> tasks = DocumentFrame.taskImpls(selection.nodes());
		RibbonCommandResult rejection = frame.editableTaskRejection(command, selection, 1);
		if (rejection == null && lockLabel != null
				&& !CollaborationHelper.tryLockNodes(frame.project, tasks, frame, lockLabel))
			rejection = frame.rejectedWithSelection(command, DocumentFrame.LOCK_DENIED_REASON, selection.stableTaskIds());
		return new EditableTaskTargets(selection.nodes(), tasks, selection.stableTaskIds(), rejection);
	}

	/** Targets for a command enabled on the Timeline selection: the Timeline's selected tasks, not the sheet rows. */
	private EditableTaskTargets resolveTimelineTaskTargets(CommandId command, String lockLabel) {
		List<Task> tasks = frame.taskTextFormat.selectedFormattableTasks();
		List<Long> ids = tasks.stream().map(Task::getUniqueId).toList();
		RibbonCommandResult rejection = null;
		if (frame.project == null) rejection = frame.rejectedWithSelection(command, "no-active-document", ids);
		else if (frame.project.isReadOnly()) rejection = frame.rejectedWithSelection(command, "document-read-only", ids);
		else if (tasks.isEmpty()) rejection = frame.rejectedWithSelection(command, "selection-too-small", ids);
		else if (!CollaborationHelper.tryLockNodes(frame.project, tasks, frame, lockLabel))
			rejection = frame.rejectedWithSelection(command, DocumentFrame.LOCK_DENIED_REASON, ids);
		return new EditableTaskTargets(List.of(), tasks, ids, rejection);
	}

	/**
	 * Targets of the commands whose enablement follows the Timeline selection (Move, Add to Timeline):
	 * the Timeline's selected tasks while the Timeline is the top view, otherwise the table selection.
	 */
	private EditableTaskTargets resolveViewTaskTargets(CommandId command, String lockLabel) {
		return ACTION_TIMELINE.equals(frame.getRibbonContextViewId())
			? resolveTimelineTaskTargets(command, lockLabel)
			: resolveEditableTaskTargets(command, lockLabel);
	}

	private void restoreTaskRows(List<Node> nodes) {
		SpreadSheet sheet = frame.getActiveSpreadSheet();
		if (sheet != null) sheet.restoreTaskRowSelection(nodes);
	}

	private record EditableTaskTargets(List<Node> nodes, List<Task> tasks, List<Long> selectedIds,
			RibbonCommandResult rejection) {
	}

	/** Task &gt; Schedule 0/25/50/75/100% Complete on the selected editable tasks. */
	private RibbonCommandResult applyPercentComplete(CommandId command, double fraction) {
		EditableTaskTargets targets = resolveEditableTaskTargets(command, null);
		if (targets.rejection() != null) return targets.rejection();
		if (!com.microproject.model.task.TaskProgressService.canApplyFixedPercent(frame.project, targets.tasks(), fraction))
			return fixedPercentUnavailable(command, targets);
		List<Task> changes = com.microproject.model.task.TaskProgressService.fixedPercentChanges(targets.tasks(), fraction);
		if (!changes.isEmpty() && !CollaborationHelper.tryLockNodes(frame.project, changes, frame, "set percent complete"))
			return frame.rejectedWithSelection(command, DocumentFrame.LOCK_DENIED_REASON, targets.selectedIds());
		var result = new com.microproject.model.task.TaskProgressService().setPercentComplete(frame.project, targets.tasks(), fraction);
		if (result.unsupportedSelection()) return fixedPercentUnavailable(command, targets);
		SwingUndoAdapter.post(frame.project.getUndoController().getEditSupport(), result.change());
		restoreTaskRows(targets.nodes());
		return new RibbonCommandResult(command.actionId(), result.changedCount() > 0
			? RibbonCommandResult.Status.CHANGED : RibbonCommandResult.Status.NO_CHANGE,
			"", targets.selectedIds(), result.affectedTaskIds(), "task");
	}

	private RibbonCommandResult fixedPercentUnavailable(CommandId command, EditableTaskTargets targets) {
		if (frame.statusBar != null) frame.showStatusMessage(UsabilityStrings.text("progress.fixedPercentUnavailable"));
		return frame.rejectedWithSelection(command, "protected-or-unsupported-progress", targets.selectedIds());
	}

	private RibbonCommandResult applyTaskMode(CommandId command, com.microproject.model.task.TaskModeService.Mode mode) {
		EditableTaskTargets targets = resolveEditableTaskTargets(command, "change task mode");
		if (targets.rejection() != null) return targets.rejection();
		var result = new com.microproject.model.task.TaskModeService().apply(targets.tasks(), mode);
		SwingUndoAdapter.post(frame.project.getUndoController().getEditSupport(), result.change());
		restoreTaskRows(targets.nodes());
		return taskSelectionOutcome(command, result.change().hasChanged()
			? RibbonCommandResult.Status.CHANGED : RibbonCommandResult.Status.NO_CHANGE, targets.selectedIds());
	}

	private RibbonCommandResult taskSelectionOutcome(CommandId command, RibbonCommandResult.Status status,
			List<Long> selectedTaskIds) {
		return new RibbonCommandResult(command.actionId(), status, "", selectedTaskIds, selectedTaskIds, frame.getTopViewId());
	}

	/** Task &gt; Move: shifts the selected tasks by working days (manual dates, or a Start No Earlier Than constraint). */
	private RibbonCommandResult applyTaskMove(CommandId command, int workingDays) {
		EditableTaskTargets targets = resolveViewTaskTargets(command, "move task");
		if (targets.rejection() != null) return targets.rejection();
		try {
			var result = new TaskMoveService().moveByWorkingDays(frame.project, targets.tasks(), workingDays);
			if (!result.change().hasChanged())
				return taskSelectionOutcome(command, RibbonCommandResult.Status.NO_CHANGE, targets.selectedIds());
			SwingUndoAdapter.post(frame.project.getUndoController().getEditSupport(), result.change());
			restoreTaskRows(targets.nodes());
			return taskSelectionOutcome(command, RibbonCommandResult.Status.CHANGED, targets.selectedIds());
		} catch (RuntimeException failure) {
			return RibbonCommandResult.failed(command.actionId(), failure).withSelectedTaskIds(targets.selectedIds());
		}
	}

	private RibbonCommandResult applyCustomTaskMove(CommandId command, int direction) {
		if (frame.project == null || frame.project.isReadOnly())
			return RibbonCommandResult.rejected(command.actionId(), frame.project == null ? "no-active-document" : "document-read-only");
		Object answer = javax.swing.JOptionPane.showInputDialog(frame, Messages.getString("TaskMove.customPrompt"),
			Messages.getString("TaskMove.customTitle"), javax.swing.JOptionPane.QUESTION_MESSAGE, null, null, "1");
		if (answer == null)
			return RibbonCommandResult.noChange(command.actionId(), frame.getSelectedTaskIds()).withActiveView("task");
		int days;
		try {
			days = Integer.parseInt(answer.toString().trim());
		} catch (NumberFormatException invalid) {
			return RibbonCommandResult.rejected(command.actionId(), "invalid-number");
		}
		if (days <= 0 || days > 36500)
			return RibbonCommandResult.rejected(command.actionId(), "invalid-number");
		return applyTaskMove(command, days * direction);
	}

	/** Task &gt; Properties &gt; Add to Timeline: puts the selected tasks on, or when all already are, takes them off the timeline. */
	private RibbonCommandResult applyAddToTimeline(CommandId command) {
		EditableTaskTargets targets = resolveViewTaskTargets(command, "add to timeline");
		if (targets.rejection() != null) return targets.rejection();
		boolean value = !targets.tasks().stream().allMatch(Task::isDisplayOnTimeline);
		List<Task> changed = targets.tasks().stream().filter(task -> task.isDisplayOnTimeline() != value).toList();
		if (changed.isEmpty())
			return taskSelectionOutcome(command, RibbonCommandResult.Status.NO_CHANGE, targets.selectedIds());
		com.microproject.model.task.ReversibleModelChange change = com.microproject.model.task.ReversibleModelChange.changed(
			() -> { changed.forEach(task -> task.setDisplayOnTimeline(!value)); refreshEmbeddedTimeline(); },
			() -> { changed.forEach(task -> task.setDisplayOnTimeline(value)); refreshEmbeddedTimeline(); });
		changed.forEach(task -> task.setDisplayOnTimeline(value));
		SwingUndoAdapter.post(frame.project.getUndoController().getEditSupport(), change);
		refreshEmbeddedTimeline();
		restoreTaskRows(targets.nodes());
		return taskSelectionOutcome(command, RibbonCommandResult.Status.CHANGED, targets.selectedIds());
	}

	/** Repaints the embedded Timeline pane, when one is shown, after its displayed-task set changed. */
	private void refreshEmbeddedTimeline() {
		TimelineDialogBox timeline = frame.getEmbeddedTimelineDialog();
		if (timeline != null) timeline.reloadTasks();
	}

	private RibbonCommandResult applyInactivateTask(CommandId command) {
		EditableTaskTargets targets = resolveEditableTaskTargets(command, "inactivate");
		if (targets.rejection() != null) return targets.rejection();
		var result = new com.microproject.model.task.TaskInactivationService().toggle(targets.tasks());
		if (!result.change().hasChanged())
			return taskSelectionOutcome(command, RibbonCommandResult.Status.NO_CHANGE, targets.selectedIds());
		SwingUndoAdapter.post(frame.project.getUndoController().getEditSupport(), result.change());
		restoreTaskRows(targets.nodes());
		return taskSelectionOutcome(command, RibbonCommandResult.Status.CHANGED, targets.selectedIds());
	}

	private RibbonCommandResult applyRespectLinks(CommandId command) {
		EditableTaskTargets targets = resolveEditableTaskTargets(command, "respect links");
		if (targets.rejection() != null) return targets.rejection();
		try {
			var result = new com.microproject.model.task.RespectLinksService().apply(frame.project, targets.tasks());
			if (!result.change().hasChanged())
				return taskSelectionOutcome(command, RibbonCommandResult.Status.NO_CHANGE, targets.selectedIds());
			SwingUndoAdapter.post(frame.project.getUndoController().getEditSupport(), result.change());
			restoreTaskRows(targets.nodes());
			return taskSelectionOutcome(command, RibbonCommandResult.Status.CHANGED, targets.selectedIds());
		} catch (RuntimeException failure) {
			return RibbonCommandResult.failed(command.actionId(), failure).withSelectedTaskIds(targets.selectedIds());
		}
	}

	private RibbonCommandResult selectNextOverallocatedTask(CommandId command) {
		List<Long> selectedIds = frame.getSelectedTaskIds();
		if (frame.project == null)
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
				"no-active-document", selectedIds, List.of(), frame.getTopViewId());
		SpreadSheet sheet = frame.getActiveSpreadSheet();
		if (!frame.canNavigateToNextOverallocatedTask() || sheet == null)
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
				"task-view-required", selectedIds, List.of(), frame.getTopViewId());

		java.util.Set<Task> overallocatedTasks = java.util.Collections.newSetFromMap(
			new java.util.IdentityHashMap<>());
		overallocatedTasks.addAll(new TeamPlannerService().overallocatedTasks(frame.project));
		List<OverallocatedTaskRow> visibleCandidates = new ArrayList<>();
		for (int viewRow = 0; viewRow < sheet.getRowCount(); viewRow++) {
			int modelRow = sheet.convertRowIndexToModel(viewRow);
			Node node = sheet.getNodeAtRow(modelRow);
			if (node != null && node.getImpl() instanceof Task task && overallocatedTasks.contains(task))
				visibleCandidates.add(new OverallocatedTaskRow(viewRow, task));
		}
		if (visibleCandidates.isEmpty()) {
			JOptionPane.showMessageDialog(frame.getGraphicManager().getFrame(),
				com.microproject.ui.dialog.UsabilityStrings.text("resource.nextOverallocation.noneVisible"),
				com.microproject.ui.dialog.UsabilityStrings.text("resource.nextOverallocation.title"),
				JOptionPane.INFORMATION_MESSAGE);
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.NO_CHANGE,
				"no-visible-overallocation", selectedIds, List.of(), frame.getTopViewId());
		}

		int[] selectedRows = sheet.getSelectedRows();
		int currentViewRow = selectedRows.length == 0 ? -1
			: java.util.Arrays.stream(selectedRows).max().orElse(-1);
		OverallocatedTaskRow target = visibleCandidates.stream()
			.filter(candidate -> candidate.viewRow() > currentViewRow).findFirst()
			.orElse(visibleCandidates.get(0));
		if (selectedRows.length == 1 && selectedRows[0] == target.viewRow()) {
			sheet.scrollRectToVisible(sheet.getCellRect(target.viewRow(), 0, true));
			return RibbonCommandResult.noChange(command.actionId(), List.of(target.task().getUniqueId()))
				.withActiveView(frame.getTopViewId());
		}
		sheet.selectRowAndAllColumns(target.viewRow());
		sheet.scrollRectToVisible(sheet.getCellRect(target.viewRow(), 0, true));
		frame.doScrollToTask();
		return RibbonCommandResult.changed(command.actionId(), List.of(target.task().getUniqueId()))
			.withActiveView(frame.getTopViewId());
	}

	private record OverallocatedTaskRow(int viewRow, Task task) { }

	private RibbonCommandResult applyStatusDate(CommandId command) {
		if (frame.project == null || frame.project.isReadOnly()) return RibbonCommandResult.rejected(command.actionId(), "document-read-only");
		long before = frame.project.isStatusDateSet() ? frame.project.getStatusDate() : 0L;
		StatusDateDialog dialog = StatusDateDialog.getInstance(frame.getGraphicManager().getFrame(), frame.project);
		dialog.setLocationRelativeTo(frame.getGraphicManager().getFrame());
		if (!dialog.doModal()) return RibbonCommandResult.noChange(command.actionId());
		var service = new com.microproject.model.task.TaskProgressService();
		var result = dialog.isNotSet()
			? service.clearStatusDate(frame.project)
			: service.setStatusDate(frame.project, dialog.getSelectedStatusDate().getTime());
		SwingUndoAdapter.post(frame.project.getUndoController().getEditSupport(), result.change());
		frame.getGraphicManager().refreshStatusDateControl();
		long after = frame.project.isStatusDateSet() ? frame.project.getStatusDate() : 0L;
		return (before == after ? RibbonCommandResult.noChange(command.actionId())
				: RibbonCommandResult.changed(command.actionId())).withActiveView("task");
	}

	private RibbonCommandResult applyMarkOnTrack(CommandId command) {
		EditableTaskTargets targets = resolveEditableTaskTargets(command, "mark on track");
		if (targets.rejection() != null) return targets.rejection();
		var result = new com.microproject.model.task.TaskProgressService().markOnTrack(frame.project, targets.tasks());
		SwingUndoAdapter.post(frame.project.getUndoController().getEditSupport(), result.change());
		restoreTaskRows(targets.nodes());
		List<Long> affectedTaskIds = targets.tasks().stream().map(Task::getUniqueId).toList();
		return (result.changedCount() > 0 ? RibbonCommandResult.changed(command.actionId(), affectedTaskIds)
				: RibbonCommandResult.noChange(command.actionId(), affectedTaskIds)).withActiveView("task");
	}

	private RibbonCommandResult openUpdateProject(CommandId command) {
		if (frame.project == null || frame.project.isReadOnly()) return RibbonCommandResult.rejected(command.actionId(), "document-read-only");
		return frame.doUpdateProjectDialog(command.actionId());
	}

	/**
	 * Executes a task-table command after capturing one stable selection and
	 * compares the table projection before/after. Legacy do* methods remain the
	 * mutation adapters, so menu, popup, ribbon and shortcut routes share frame
	 * result without breaking older integrations that override those methods.
	 */
	private RibbonCommandResult executeTaskTableMutation(CommandId command, Runnable operation,
			boolean requiresSelection) {
		return executeTaskTableMutation(command, operation, requiresSelection, null);
	}

	private RibbonCommandResult executeTaskTableMutation(CommandId command, Runnable operation,
			boolean requiresSelection, ActiveTaskSelectionResolver.Selection commandSelection) {
		SpreadSheet sheet = frame.getActiveSpreadSheet();
		if (commandSelection != null && requiresSelection && !commandSelection.isEligible(1))
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
				commandSelection.rejectionReason(), commandSelection.stableTaskIds(), List.of(), frame.getTopViewId());
		if (sheet == null)
			return executeLegacyWithoutTable(command, operation);
		List<Node> selection = new ArrayList<>(commandSelection == null
			? frame.getSelectedTaskNodes(false, true) : commandSelection.nodes());
		if (requiresSelection && selection.isEmpty())
			return RibbonCommandResult.rejected(command.actionId(), "no-selection");
		if (frame.project == null || frame.project.isReadOnly()) {
			List<Long> selectedIds = commandSelection == null
				? DocumentFrame.taskIds(selection) : commandSelection.stableTaskIds();
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
				"document-read-only", selectedIds, List.of(), frame.getTopViewId());
		}
		int beforeRows = sheet.getRowCount();
		int beforeTasks = frame.project.getTaskList().size();
		try {
			operation.run();
		} catch (RuntimeException failure) {
			return RibbonCommandResult.failed(command.actionId(), failure);
		}
		int afterRows = sheet.getRowCount();
		int afterTasks = frame.project.getTaskList().size();
		if (frame.lastTaskCommandResult != null)
			return frame.lastTaskCommandResult;
		List<Long> ids = DocumentFrame.taskIds(selection);
		RibbonCommandResult result = beforeRows != afterRows || beforeTasks != afterTasks
			? RibbonCommandResult.changed(command.actionId(), ids)
			: command == CommandId.COPY
				? RibbonCommandResult.dispatched(command.actionId())
				: RibbonCommandResult.noChange(command.actionId(), ids);
		return command == CommandId.EXPAND || command == CommandId.COLLAPSE
			? result.withSelectedTaskIds(ids)
			: result;
	}

	/**
	 * Cut and Copy are spreadsheet commands, not task-only commands: the resource
	 * sheet also exposes them and its transfer handler accepts resource rows.
	 */
	private RibbonCommandResult executeSpreadsheetClipboardCommand(CommandId command, Runnable operation) {
		SpreadSheet sheet = frame.getActiveSpreadSheet();
		if (sheet == null)
			return executeLegacyWithoutTable(command, operation);
		frame.finishAnyOperations();
		sheet = frame.getActiveSpreadSheet();
		if (sheet == null)
			return RibbonCommandResult.rejected(command.actionId(), "no-active-spreadsheet");
		List<Node> selection = new ArrayList<>(sheet.getSelectedNodes());
		if (selection.isEmpty())
			return RibbonCommandResult.rejected(command.actionId(), "no-selection");
		if (command == CommandId.CUT && (frame.project == null || frame.project.isReadOnly()))
			return RibbonCommandResult.rejected(command.actionId(), "document-read-only");
		int beforeRows = sheet.getRowCount();
		int beforeTasks = frame.project == null ? 0 : frame.project.getTaskList().size();
		try {
			operation.run();
		} catch (RuntimeException failure) {
			return RibbonCommandResult.failed(command.actionId(), failure);
		}
		if (frame.lastTaskCommandResult != null)
			return frame.lastTaskCommandResult;
		if (command == CommandId.COPY)
			return RibbonCommandResult.dispatched(command.actionId());
		int afterRows = sheet.getRowCount();
		int afterTasks = frame.project == null ? 0 : frame.project.getTaskList().size();
		List<Long> ids = DocumentFrame.taskIds(selection);
		return beforeRows != afterRows || beforeTasks != afterTasks
			? RibbonCommandResult.changed(command.actionId(), ids)
			: RibbonCommandResult.noChange(command.actionId(), ids);
	}

	private RibbonCommandResult executeLegacyWithoutTable(CommandId command, Runnable operation) {
		try {
			operation.run();
			return RibbonCommandResult.dispatched(command.actionId());
		} catch (RuntimeException failure) {
			return RibbonCommandResult.failed(command.actionId(), failure);
		}
	}
}
