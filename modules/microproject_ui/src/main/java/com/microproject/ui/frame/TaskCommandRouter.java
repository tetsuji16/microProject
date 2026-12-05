/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import javax.swing.JOptionPane;

import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.undo.EditSupport;
import com.microproject.ui.view.undo.SwingUndoAdapter;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.frame.ActiveTaskSelectionResolver;

/**
 * Routes task commands from DocumentFrame to their implementations.
 * This class separates command routing logic from DocumentFrame's view and frame management.
 */
final class TaskCommandRouter {

    private final DocumentFrame frame;

    TaskCommandRouter(DocumentFrame frame) {
        this.frame = frame;
    }

    /**
     * Routes a resource leveling command.
     * Returns null if the command is not a resource leveling command.
     */
    RibbonCommandResult routeResourceLevelingCommand(CommandId command) {
        return switch (command) {
            case RESOURCE_LEVEL_SELECTION -> applyResourceLevelSelection(command);
            case RESOURCE_LEVEL_RESOURCE -> applyResourceLevelResources(command);
            case RESOURCE_LEVEL_ALL -> applyResourceLevelAll(command);
            case RESOURCE_CLEAR_LEVEL_SELECTION -> clearResourceLeveling(command, true);
            case RESOURCE_CLEAR_LEVEL_ALL -> clearResourceLeveling(command, false);
            default -> null;
        };
    }

    private RibbonCommandResult applyResourceLevelSelection(CommandId command) {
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
            plan = new ResourceLevelingService().previewSelectedTasks(frame.getProject(), null,
                ResourceLevelingService.Options.defaults(), selectedTasks);
        } catch (RuntimeException failure) {
            return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.FAILED,
                failure.getClass().getSimpleName(), selectedIds, List.of(), frame.getTopViewId());
        }
        return applyResourceLevelingPlan(command, plan, selectedIds, selectedNodes, null);
    }

    private RibbonCommandResult applyResourceLevelResources(CommandId command) {
        var project = frame.getProject();
        if (project == null || project.isReadOnly())
            return RibbonCommandResult.rejected(command.actionId(), project == null ? "no-active-document" : "document-read-only");
        frame.finishAnyOperations();
        List<Resource> all = new ArrayList<>(project.getResourcePool().getResourceList());
        if (all.isEmpty())
            return RibbonCommandResult.noChange(command.actionId(), frame.getSelectedTaskIds()).withActiveView(frame.getTopViewId());
        List<Resource> chosen;
        if (frame.levelResourcePicker != null)
            chosen = frame.levelResourcePicker.apply(all);
        else if (java.awt.GraphicsEnvironment.isHeadless())
            return RibbonCommandResult.rejected(command.actionId(), "dialog-unavailable");
        else
            chosen = frame.pickResourcesToLevel(all);
        if (chosen == null || chosen.isEmpty())
            return RibbonCommandResult.noChange(command.actionId(), frame.getSelectedTaskIds()).withActiveView(frame.getTopViewId());
        List<Long> selectedIds = frame.getSelectedTaskIds();
        DocumentFrame.SelectionSnapshot selectionSnapshot = DocumentFrame.SelectionSnapshot.capture(frame.getActiveSpreadSheet(), List.of());
        ResourceLevelingService.Plan plan;
        try {
            plan = new ResourceLevelingService().preview(project, chosen, ResourceLevelingService.Options.defaults());
        } catch (RuntimeException failure) {
            return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.FAILED,
                failure.getClass().getSimpleName(), selectedIds, List.of(), frame.getTopViewId());
        }
        return applyResourceLevelingPlan(command, plan, selectedIds, selectionSnapshot.selectedNodes, selectionSnapshot);
    }

    private RibbonCommandResult applyResourceLevelAll(CommandId command) {
        ActiveTaskSelectionResolver.Selection current = frame.resolveTaskSelection(true, true);
        List<Long> selectedIds = current.stableTaskIds();
        RibbonCommandResult rejection = frame.editableTaskRejection(command, current, 0);
        if (rejection != null) return rejection;

        frame.finishAnyOperations();
        DocumentFrame.SelectionSnapshot selectionSnapshot = DocumentFrame.SelectionSnapshot.capture(frame.getActiveSpreadSheet(), List.of());
        ResourceLevelingService.Plan plan;
        try {
            plan = new ResourceLevelingService().preview(frame.getProject(), null, ResourceLevelingService.Options.defaults());
        } catch (RuntimeException failure) {
            return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.FAILED,
                failure.getClass().getSimpleName(), selectedIds, List.of(), frame.getTopViewId());
        }
        return applyResourceLevelingPlan(command, plan, selectedIds, selectionSnapshot.selectedNodes, selectionSnapshot);
    }

    private RibbonCommandResult applyResourceLevelingPlan(CommandId command, ResourceLevelingService.Plan plan,
        List<Long> selectedIds, List<Node> selectedNodes, DocumentFrame.SelectionSnapshot selectionSnapshot) {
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
                frame.statusBar.setMessage(UsabilityStrings.text("leveling.noChanges"));
                return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.NO_CHANGE,
                    "no-leveling-changes", selectedIds, List.of(), frame.getTopViewId());
            }
            frame.statusBar.setMessage(UsabilityStrings.text("leveling.unresolved"));
            return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
                "unresolved-overallocation", selectedIds, List.of(), frame.getTopViewId());
        }
        if (!plan.isComplete()) {
            int answer = JOptionPane.showConfirmDialog(frame,
                UsabilityStrings.text("leveling.partial"),
                UsabilityStrings.text("leveling.title"),
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.YES_OPTION)
                return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
                    "partial-leveling-cancelled", selectedIds, List.of(), frame.getTopViewId());
        }
        if (!com.microproject.ui.view.collaboration.CollaborationHelper.tryLockNodes(frame.getProject(), affectedTasks, frame,
            CommandId.RESOURCE_LEVEL_ALL == command ? "level all tasks" : "level selected tasks"))
            return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.REJECTED,
                "collaboration-lock-denied", selectedIds, List.of(), frame.getTopViewId());
        EditSupport edits = frame.getProject().getUndoController().getEditSupport();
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
                UsabilityStrings.text("leveling.applied"), affectedIds.size(),
                plan.splits().size() + plan.assignmentSplits().size()));
            return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.CHANGED,
                "", selectedIds, affectedIds, frame.getTopViewId());
        } catch (RuntimeException failure) {
            return new RibbonCommandResult(command.actionId(), RibbonCommandResult.Status.FAILED,
                failure.getClass().getSimpleName(), selectedIds, List.of(), frame.getTopViewId());
        }
    }

    private static void addIdentity(List<Task> list, Task task) {
        if (task != null && !list.contains(task)) list.add(task);
    }

    private RibbonCommandResult clearResourceLeveling(CommandId command, boolean selectedOnly) {
        ActiveTaskSelectionResolver.Selection selection = frame.resolveTaskSelection(true, false);
        List<Long> selectedIds = selection.stableTaskIds();
        RibbonCommandResult rejection = frame.editableTaskRejection(command, selection, selectedOnly ? 1 : 0);
        if (rejection != null) return rejection;

        frame.finishAnyOperations();
        List<Task> targets = selectedOnly
            ? selection.nodes().stream().map(Node::getImpl).filter(Task.class::isInstance).map(Task.class::cast).toList()
            : null;
        ResourceLevelingService service = new ResourceLevelingService();
        List<Task> changedTasks = service.tasksWithLevelingState(frame.getProject(), targets);
        if (changedTasks.isEmpty())
            return RibbonCommandResult.noChange(command.actionId(), selectedIds).withActiveView(frame.getTopViewId());
        if (changedTasks.stream().anyMatch(Task::isReadOnly))
            return RibbonCommandResult.rejected(command.actionId(), "task-read-only").withSelectedTaskIds(selectedIds);
        EditSupport edits = frame.getProject().getUndoController().getEditSupport();
        if (edits == null)
            return RibbonCommandResult.rejected(command.actionId(), "undo-unavailable").withSelectedTaskIds(selectedIds);

        String scope = selectedOnly
            ? UsabilityStrings.text("leveling.clear.scopeSelection")
            : UsabilityStrings.text("leveling.clear.scopeAll");
        String prompt = java.text.MessageFormat.format(
            UsabilityStrings.text("leveling.clear.confirm"), scope, changedTasks.size());
        int answer = JOptionPane.showConfirmDialog(frame, prompt,
            UsabilityStrings.text("leveling.title"), JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE);
        if (answer != JOptionPane.YES_OPTION)
            return RibbonCommandResult.rejected(command.actionId(), "clear-leveling-cancelled").withSelectedTaskIds(selectedIds);
        if (!com.microproject.ui.view.collaboration.CollaborationHelper.tryLockNodes(frame.getProject(), changedTasks, frame,
            selectedOnly ? "clear leveling for selected tasks" : "clear leveling for all tasks"))
            return RibbonCommandResult.rejected(command.actionId(), "collaboration-lock-denied").withSelectedTaskIds(selectedIds);
        DocumentFrame.SelectionSnapshot viewSelection = DocumentFrame.SelectionSnapshot.capture(frame.getActiveSpreadSheet(), List.of());
        try {
            List<Task> affected = service.clear(frame.getProject(), targets, edits);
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