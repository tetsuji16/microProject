/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.util.IdentityCollections.addIdentity;

import java.util.ArrayList;
import java.util.List;

import javax.swing.JOptionPane;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.frame.DocumentFrame.SelectionSnapshot;
import com.microproject.ui.view.collaboration.CollaborationHelper;
import com.microproject.ui.view.spreadsheet.SpreadSheet;

/**
 * Resource &gt; Level commands of one document frame: Level Selection, Level
 * Resource, Level All and Clear Leveling. Moved out of {@link DocumentFrame}
 * unchanged; {@link DocumentFrame#routeTaskCommand} delegates here (#1930).
 */
final class ResourceLevelingCommands {
	private final DocumentFrame frame;

	ResourceLevelingCommands(DocumentFrame frame) {
		this.frame = frame;
	}

	private Project project() {
		return frame.getProject();
	}

	RibbonCommandResult applyResourceLevelSelection(CommandId command) {
		ActiveTaskSelectionResolver.Selection snapshot = frame.resolveTaskSelection(true, false);
		List<Node> selectedNodes = new ArrayList<>(snapshot.nodes());
		List<Long> selectedIds = snapshot.stableTaskIds();
		RibbonCommandResult rejection = frame.editableTaskRejection(command, snapshot, 1);
		if (rejection != null) return rejection;

		List<Task> selectedTasks = selectedNodes.stream().map(Node::getImpl)
			.filter(Task.class::isInstance).map(Task.class::cast).toList();
		frame.finishAnyOperations();
		ResourceLevelingService.Plan plan;
		try {
			plan = new ResourceLevelingService().previewSelectedTasks(project(), null,
				ResourceLevelingService.Options.defaults(), selectedTasks);
		} catch (RuntimeException failure) {
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.FAILED,
				failure.getClass().getSimpleName(), selectedIds, List.of(), frame.getTopViewId());
		}
		return applyResourceLevelingPlan(command, plan, selectedIds, selectedNodes, null);
	}

	/** Resource &gt; Level &gt; Level Resource: levels only the resources picked in a dialog, as one undoable edit. */
	RibbonCommandResult applyResourceLevelResources(CommandId command) {
		if (project() == null || project().isReadOnly())
			return RibbonCommandResult.rejected(command.actionId(), project() == null ? "no-active-document" : "document-read-only");
		frame.finishAnyOperations();
		List<com.microproject.model.resource.Resource> all = new ArrayList<>(project().getResourcePool().getResourceList());
		if (all.isEmpty())
			return RibbonCommandResult.noChange(command.actionId(), frame.getSelectedTaskIds()).withActiveView(frame.getTopViewId());
		List<com.microproject.model.resource.Resource> chosen;
		if (frame.levelResourcePicker != null)
			chosen = frame.levelResourcePicker.apply(all);
		else if (java.awt.GraphicsEnvironment.isHeadless())
			return RibbonCommandResult.rejected(command.actionId(), "dialog-unavailable");
		else
			chosen = pickResourcesToLevel(all);
		if (chosen == null || chosen.isEmpty())
			return RibbonCommandResult.noChange(command.actionId(), frame.getSelectedTaskIds()).withActiveView(frame.getTopViewId());
		List<Long> selectedIds = frame.getSelectedTaskIds();
		SelectionSnapshot selectionSnapshot = SelectionSnapshot.capture(frame.getActiveSpreadSheet(), List.of());
		ResourceLevelingService.Plan plan;
		try {
			plan = new ResourceLevelingService().preview(project(), chosen, ResourceLevelingService.Options.defaults());
		} catch (RuntimeException failure) {
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.FAILED,
				failure.getClass().getSimpleName(), selectedIds, List.of(), frame.getTopViewId());
		}
		return applyResourceLevelingPlan(command, plan, selectedIds, selectionSnapshot.selectedNodes, selectionSnapshot);
	}

	private List<com.microproject.model.resource.Resource> pickResourcesToLevel(List<com.microproject.model.resource.Resource> all) {
		javax.swing.DefaultListModel<String> model = new javax.swing.DefaultListModel<>();
		for (com.microproject.model.resource.Resource resource : all)
			model.addElement(String.valueOf(resource.getName()));
		javax.swing.JList<String> list = new javax.swing.JList<>(model);
		list.setVisibleRowCount(Math.min(12, Math.max(4, all.size())));
		javax.swing.JPanel panel = new javax.swing.JPanel(new java.awt.BorderLayout(0, 6));
		panel.add(new javax.swing.JLabel(Messages.getString("LevelResource.prompt")), java.awt.BorderLayout.NORTH);
		panel.add(new javax.swing.JScrollPane(list), java.awt.BorderLayout.CENTER);
		int answer = JOptionPane.showConfirmDialog(frame, panel, Messages.getString("LevelResource.title"),
			JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
		if (answer != JOptionPane.OK_OPTION) return List.of();
		List<com.microproject.model.resource.Resource> chosen = new ArrayList<>();
		for (int index : list.getSelectedIndices()) chosen.add(all.get(index));
		return chosen;
	}

	RibbonCommandResult applyResourceLevelAll(CommandId command) {
		ActiveTaskSelectionResolver.Selection current = frame.resolveTaskSelection(true, true);
		List<Long> selectedIds = current.stableTaskIds();
		RibbonCommandResult rejection = frame.editableTaskRejection(command, current, 0);
		if (rejection != null) return rejection;

		frame.finishAnyOperations();
		SelectionSnapshot selectionSnapshot = SelectionSnapshot.capture(frame.getActiveSpreadSheet(), List.of());
		ResourceLevelingService.Plan plan;
		try {
			plan = new ResourceLevelingService().preview(project(), null, ResourceLevelingService.Options.defaults());
		} catch (RuntimeException failure) {
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.FAILED,
				failure.getClass().getSimpleName(), selectedIds, List.of(), frame.getTopViewId());
		}
		return applyResourceLevelingPlan(command, plan, selectedIds, selectionSnapshot.selectedNodes, selectionSnapshot);
	}

	private RibbonCommandResult applyResourceLevelingPlan(CommandId command, ResourceLevelingService.Plan plan,
		List<Long> selectedIds, List<Node> selectedNodes, SelectionSnapshot selectionSnapshot) {
		// Level Assignments stores delays/splits on assignments, so a plan can mutate without any task-level change.
		List<Task> affectedTasks = new ArrayList<>();
		plan.changes().stream().map(ResourceLevelingService.Change::task).forEach(task -> addIdentity(affectedTasks, task));
		plan.splits().stream().map(ResourceLevelingService.Split::task).forEach(task -> addIdentity(affectedTasks, task));
		plan.assignmentChanges().stream().map(ResourceLevelingService.AssignmentChange::assignment)
			.map(com.microproject.model.assignment.Assignment::getTask).forEach(task -> addIdentity(affectedTasks, task));
		plan.assignmentSplits().stream().map(ResourceLevelingService.AssignmentSplit::assignment)
			.map(com.microproject.model.assignment.Assignment::getTask).forEach(task -> addIdentity(affectedTasks, task));
		List<Long> affectedIds = affectedTasks.stream().map(Task::getUniqueId)
			.filter(java.util.Objects::nonNull).distinct().toList();
		if (!plan.hasChanges()) {
			if (plan.unresolved().isEmpty()) {
				frame.statusBar.setMessage(com.microproject.ui.dialog.UsabilityStrings.text("leveling.noChanges"));
				return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.NO_CHANGE,
					"no-leveling-changes", selectedIds, List.of(), frame.getTopViewId());
			}
			frame.statusBar.setMessage(com.microproject.ui.dialog.UsabilityStrings.text("leveling.unresolved"));
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
				"unresolved-overallocation", selectedIds, List.of(), frame.getTopViewId());
		}
		if (!plan.isComplete()) {
			int answer = JOptionPane.showConfirmDialog(frame,
				java.text.MessageFormat.format(com.microproject.ui.dialog.UsabilityStrings.text("leveling.partial"),
					plan.unresolved().size()),
				com.microproject.ui.dialog.UsabilityStrings.text("leveling.title"),
				JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
			if (answer != JOptionPane.YES_OPTION)
				return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
					"partial-leveling-cancelled", selectedIds, List.of(), frame.getTopViewId());
		}
		if (!CollaborationHelper.tryLockNodes(project(), affectedTasks, frame,
			CommandId.RESOURCE_LEVEL_ALL == command ? "level all tasks" : "level selected tasks"))
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
				"collaboration-lock-denied", selectedIds, List.of(), frame.getTopViewId());
		com.microproject.undo.EditSupport edits = project().getUndoController().getEditSupport();
		if (edits == null)
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
				"undo-unavailable", selectedIds, List.of(), frame.getTopViewId());
		try {
			plan.apply(edits);
			if (selectionSnapshot != null) {
				// Level All is a momentary command; restore the user's current row/cell
				// selection after schedule recalculation changes the view projection.
				selectionSnapshot.restore();
			} else {
				SpreadSheet sheet = frame.getActiveSpreadSheet();
				if (sheet != null) sheet.restoreTaskRowSelection(selectedNodes);
			}
			frame.refreshUndoButtonsSafely();
			frame.statusBar.setMessage(java.text.MessageFormat.format(
				com.microproject.ui.dialog.UsabilityStrings.text("leveling.applied"), affectedIds.size(),
				plan.splits().size() + plan.assignmentSplits().size()));
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.CHANGED,
				"", selectedIds, affectedIds, frame.getTopViewId());
		} catch (RuntimeException failure) {
			return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.FAILED,
				failure.getClass().getSimpleName(), selectedIds, List.of(), frame.getTopViewId());
		}
	}

	RibbonCommandResult clearResourceLeveling(CommandId command, boolean selectedOnly) {
		ActiveTaskSelectionResolver.Selection selection = frame.resolveTaskSelection(true, false);
		List<Long> selectedIds = selection.stableTaskIds();
		RibbonCommandResult rejection = frame.editableTaskRejection(command, selection, selectedOnly ? 1 : 0);
		if (rejection != null) return rejection;

		frame.finishAnyOperations();
		List<Task> targets = selectedOnly
			? selection.nodes().stream().map(Node::getImpl).filter(Task.class::isInstance).map(Task.class::cast).toList()
			: null;
		ResourceLevelingService service = new ResourceLevelingService();
		List<Task> changedTasks = service.tasksWithLevelingState(project(), targets);
		if (changedTasks.isEmpty())
			return RibbonCommandResult.noChange(command.actionId(), selectedIds).withActiveView(frame.getTopViewId());
		if (changedTasks.stream().anyMatch(Task::isReadOnly))
			return RibbonCommandResult.rejected(command.actionId(), "task-read-only").withSelectedTaskIds(selectedIds);
		com.microproject.undo.EditSupport edits = project().getUndoController().getEditSupport();
		if (edits == null)
			return RibbonCommandResult.rejected(command.actionId(), "undo-unavailable").withSelectedTaskIds(selectedIds);

		String scope = selectedOnly
			? com.microproject.ui.dialog.UsabilityStrings.text("leveling.clear.scopeSelection")
			: com.microproject.ui.dialog.UsabilityStrings.text("leveling.clear.scopeAll");
		String prompt = java.text.MessageFormat.format(
			com.microproject.ui.dialog.UsabilityStrings.text("leveling.clear.confirm"), scope, changedTasks.size());
		int answer = JOptionPane.showConfirmDialog(frame, prompt,
			com.microproject.ui.dialog.UsabilityStrings.text("leveling.title"), JOptionPane.YES_NO_OPTION,
			JOptionPane.WARNING_MESSAGE);
		if (answer != JOptionPane.YES_OPTION)
			return RibbonCommandResult.rejected(command.actionId(), "clear-leveling-cancelled").withSelectedTaskIds(selectedIds);
		if (!CollaborationHelper.tryLockNodes(project(), changedTasks, frame,
			selectedOnly ? "clear leveling for selected tasks" : "clear leveling for all tasks"))
			return RibbonCommandResult.rejected(command.actionId(), "collaboration-lock-denied").withSelectedTaskIds(selectedIds);
		SelectionSnapshot viewSelection = SelectionSnapshot.capture(frame.getActiveSpreadSheet(), List.of());
		try {
			List<Task> affected = service.clear(project(), targets, edits);
			viewSelection.restore();
			frame.refreshUndoButtonsSafely();
			return affected.isEmpty()
				? RibbonCommandResult.noChange(command.actionId(), selectedIds).withActiveView(frame.getTopViewId())
				: new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.CHANGED, "", selectedIds,
					affected.stream().map(Task::getUniqueId).filter(java.util.Objects::nonNull).toList(), frame.getTopViewId());
		} catch (RuntimeException failure) {
			return RibbonCommandResult.failed(command.actionId(), failure).withSelectedTaskIds(selectedIds);
		}
	}
}
