/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import javax.swing.Action;

import com.microproject.model.resource.Resource;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.dialog.assignment.TimesheetDialog;
import com.microproject.ui.frame.InformationSelectionResolver.InformationSelection;
import com.microproject.ui.frame.InformationSelectionResolver.InformationSelectionKind;
import com.microproject.ui.frame.InformationSelectionResolver.InformationTarget;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.view.views.UsageDetailView;

/** Registers the Information, Task Inspector, assignment and timesheet commands. */
final class InformationCommandActions {
	private final GraphicManager manager;

	InformationCommandActions(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_INFORMATION, new InformationAction());
		manager.actionsMap.addHandler("RibbonTaskInformation", new RibbonTaskInformationAction());
		manager.actionsMap.addHandler("RibbonAssignmentInformation", new RibbonAssignmentInformationAction());
		manager.actionsMap.addHandler("RibbonTaskInspector", new RibbonTaskInspectorAction());
		manager.actionsMap.addHandler(ACTION_INSPECT_TASK, new InspectTaskAction());
		manager.actionsMap.addHandler(ACTION_SHOW_TASK_WARNINGS, new ShowTaskWarningsAction());
		manager.actionsMap.addHandler(ACTION_SHOW_TASK_SUGGESTIONS, new ShowTaskSuggestionsAction());
		manager.actionsMap.addHandler(ACTION_SHOW_IGNORED_PROBLEMS, new ShowIgnoredProblemsAction());
		manager.actionsMap.addHandler("RibbonResourceInformation", new RibbonResourceInformationAction());
		manager.actionsMap.addHandler(ACTION_NOTES, new NotesAction());
		manager.actionsMap.addHandler(ACTION_ASSIGN_RESOURCES, new AssignResourcesAction());
		manager.actionsMap.addHandler(ACTION_TIMESHEET, new TimesheetAction());
	}

	private void showTaskInformationForSelection(Action action, boolean notes) {
		GraphicManager.traceUi("task-information.command received notes=" + notes);
		InformationTarget target = manager.resolveInformationTarget(false, true, false);
		if (target == null) {
			manager.publishTaskCommandOutcome(action,
				RibbonCommandResult.rejected("RibbonTaskInformation", "no-selection")
					.withSelectedTaskIds(manager.selectedTaskIdsForActiveFrame()));
			return;
		}
		manager.finishAnyOperations();
		if (!manager.beforeTaskInformationRoute(target.task(), notes, target.assignmentResourcesTab())) {
			manager.publishTaskCommandOutcome(action, new RibbonCommandResult("RibbonTaskInformation",
				RibbonCommandResult.Status.REJECTED, "route-rejected", List.of(target.task().getUniqueId()),
				List.of(), ""));
			return;
		}
		List<Long> selectedTaskIds = List.of(target.task().getUniqueId());
		try {
			boolean visible = manager.presentTaskInformationDialog(target.task(), notes, target.assignmentResourcesTab());
			RibbonCommandResult outcome = visible
				? new RibbonCommandResult("RibbonTaskInformation", RibbonCommandResult.Status.DISPATCHED,
					"", selectedTaskIds, List.of(), "")
				: new RibbonCommandResult("RibbonTaskInformation", RibbonCommandResult.Status.FAILED,
					"dialog-not-visible", selectedTaskIds, List.of(), "");
			manager.publishTaskCommandOutcome(action, outcome);
		} catch (RuntimeException | Error failure) {
			manager.publishTaskCommandOutcome(action, RibbonCommandResult.failed("RibbonTaskInformation", failure)
				.withSelectedTaskIds(selectedTaskIds));
			throw failure;
		}
	}

	private void showResourceInformationForSelection(boolean notes) {
		manager.executeInformation(manager.resolveInformationTarget(false, false, true), notes);
	}

	private final class InformationAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.doInformationDialog(false);
		}
	}

	private final class RibbonTaskInformationAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			GraphicManager.traceUi("task-information.ribbon actionPerformed source=" + GraphicManager.describeUiObject(arg0.getSource()));
			manager.setMeAsLastGraphicManager();
			showTaskInformationForSelection(this, false);
		}
	}

	private final class RibbonAssignmentInformationAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			DocumentFrame frame = manager.getCurrentFrame();
			InformationSelection selection = manager.informationSelectionSnapshot();
			String rejection = frame == null ? "no-active-document"
				: !(frame.getActiveTopView() instanceof UsageDetailView) ? "wrong-view"
				: selection.kind() != InformationSelectionKind.ASSIGNMENT ? "no-assignment-selection"
				: !manager.isDocumentWritable() ? "read-only" : null;
			if (rejection != null) {
				GraphicManager.traceUi("assignment-information rejected reason=" + rejection + " selection=" + selection.kind()
					+ " activeView=" + (frame == null ? "" : frame.getTopViewId()));
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected("RibbonAssignmentInformation", rejection));
				return;
			}
			String stage = "finish-operations";
			try {
				manager.finishAnyOperations();
				stage = "dialog-presentation";
				GraphicManager.traceUi("assignment-information presenting selection=" + selection.kind()
					+ " activeView=" + frame.getTopViewId() + " editable=" + manager.isDocumentWritable());
				boolean visible = manager.presentAssignmentInformationDialog(selection.assignment());
				RibbonCommandResult result = visible
					? new RibbonCommandResult("RibbonAssignmentInformation", RibbonCommandResult.Status.DISPATCHED,
						"", List.of(), List.of(), frame.getTopViewId())
					: new RibbonCommandResult("RibbonAssignmentInformation", RibbonCommandResult.Status.FAILED,
						"dialog-not-visible", List.of(), List.of(), frame.getTopViewId());
				manager.publishTaskCommandOutcome(this, result);
			} catch (RuntimeException | Error failure) {
				StackTraceElement origin = failure.getStackTrace().length == 0 ? null : failure.getStackTrace()[0];
				String reason = stage + ":" + failure.getClass().getSimpleName()
					+ ":" + Objects.toString(failure.getMessage(), "")
					+ (origin == null ? "" : " @ " + origin);
				manager.publishTaskCommandOutcome(this, new RibbonCommandResult("RibbonAssignmentInformation",
					RibbonCommandResult.Status.FAILED, reason, List.of(), List.of(), frame.getTopViewId()));
				throw failure;
			}
		}
	}

	private final class RibbonTaskInspectorAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			DocumentFrame frame = manager.getCurrentFrame();
			if (frame != null) frame.toggleTaskInspector();
		}
	}

	private final class InspectTaskAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			DocumentFrame frame = manager.getCurrentFrame();
			if (frame != null) frame.inspectTask();
		}
	}

	private final class ShowTaskWarningsAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeToggleRoute(ACTION_SHOW_TASK_WARNINGS)) return;
			GlobalPreferences prefs = manager.getPreferences();
			prefs.setShowTaskWarnings(!prefs.isShowTaskWarnings());
			manager.syncTaskDiagnosticToggles();
		}
	}

	private final class ShowTaskSuggestionsAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeToggleRoute(ACTION_SHOW_TASK_SUGGESTIONS)) return;
			GlobalPreferences prefs = manager.getPreferences();
			prefs.setShowTaskSuggestions(!prefs.isShowTaskSuggestions());
			manager.syncTaskDiagnosticToggles();
		}
	}

	private final class ShowIgnoredProblemsAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			DocumentFrame frame = manager.getCurrentFrame();
			if (frame != null) frame.showIgnoredDiagnostics();
		}
	}

	private final class RibbonResourceInformationAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			showResourceInformationForSelection(false);
		}
	}

	private final class NotesAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.doInformationDialog(true);
		}
	}

	private final class AssignResourcesAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeAssignResourcesRoute(manager.getCurrentFrame())) return;
			manager.showAssignmentDialog(manager.getCurrentFrame());
		}
	}

	private final class TimesheetAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeTimesheetRoute(manager.getCurrentFrame())) return;
			showTimesheetDialog(manager.getCurrentFrame());
		}
	}

	private void showTimesheetDialog(DocumentFrame documentFrame) {
		if (documentFrame == null || documentFrame.getProject() == null)
			return;

		documentFrame.finishAnyOperations();
		TimesheetDialog dialog = new TimesheetDialog(documentFrame, getSelectedResourcesForTimesheet(documentFrame));
		dialog.pack();
		dialog.setLocationRelativeTo(documentFrame);
		dialog.setVisible(true);
	}

	private List<Resource> getSelectedResourcesForTimesheet(DocumentFrame documentFrame) {
		List<Object> selectedImpls = documentFrame.getSelectedImpls(false);
		ArrayList<Resource> selectedResources = new ArrayList<>(selectedImpls.size());
		for (Object impl : selectedImpls) {
			if (impl instanceof Resource)
				selectedResources.add((Resource) impl);
		}
		return selectedResources;
	}
}
