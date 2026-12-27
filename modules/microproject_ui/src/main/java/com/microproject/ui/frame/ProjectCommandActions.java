/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.event.ActionEvent;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JDialog;

import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.dialog.AbstractDialog;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.view.IconManager;
import com.microproject.ui.view.views.ProjectsDialog;

/** Registers the commands that act on the whole active project. */
final class ProjectCommandActions {
	private final GraphicManager manager;

	ProjectCommandActions(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_PROJECT_INFORMATION, new ProjectInformationAction());
		manager.actionsMap.addHandler(ACTION_DEFINE_CODE, new DefineCodeAction());
		manager.actionsMap.addHandler(ACTION_PROJECTS_DIALOG, new ProjectsDialogAction());
		manager.actionsMap.addHandler(ACTION_TEAM_FILTER, new TeamFilterAction());
		manager.actionsMap.addHandler(ACTION_DOCUMENTS, new DocumentsAction());
		manager.actionsMap.addHandler(ACTION_CHANGE_WORKING_TIME, new ChangeWorkingTimeAction());
		manager.actionsMap.addHandler(ACTION_UPDATE_TASKS, new UpdateTasksAction());
		manager.actionsMap.addHandler(ACTION_UPDATE_PROJECT, new UpdateProjectAction());
		manager.actionsMap.addHandler(ACTION_MOVE_PROJECT, new MoveProjectAction());
		manager.actionsMap.addHandler(ACTION_RECALCULATE, new RecalculateAction());
		manager.actionsMap.addHandler(ACTION_SAVE_BASELINE, new SaveBaselineAction());
		manager.actionsMap.addHandler(ACTION_CLEAR_BASELINE, new ClearBaselineAction());
	}

	private final class ProjectInformationAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.finishAnyOperations();
			manager.doProjectInformationDialog();
		}
	}

	private final class ProjectsDialogAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeProjectsDialogRoute(manager.getCurrentFrame().getProject())) return;
			ProjectsDialog.show(manager);
		}
	}

	private final class TeamFilterAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			GlobalPreferences preferences=manager.getPreferences();
			boolean teamOnly=!preferences.isShowProjectResourcesOnly();
			preferences.setShowProjectResourcesOnly(teamOnly);
			List<AbstractButton> buttons = manager.getMenuManager().getToolBarFactory().getButtonsFromId("TeamFilter"); //$NON-NLS-1$
			if (buttons!=null){
				for (AbstractButton button : buttons) {
					button.setIcon(IconManager.getIcon(teamOnly?"menu24.showTeamResources":"menu24.showAllResources")); //$NON-NLS-1$ //$NON-NLS-2$
				}
			}
			manager.getMenuManager().setActionSelected(ACTION_TEAM_FILTER,teamOnly);
		}
	}

	private final class DocumentsAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive())
				return;
			invokeFieldAction(ACTION_DOCUMENTS,manager.getCurrentFrame().getProject());
		}
	}

	private void invokeFieldAction(String action, Object obj) {
		Field f = FieldDictionary.getInstance().getActionField(action);
		if (f != null)
			f.invokeAction(obj);
	}

	final class RecalculateAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive())
				manager.recalculateProject(manager.getCurrentFrame().getProject());
		}
	}

	private final class ChangeWorkingTimeAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			JDialog dlg = AbstractDialog.containedInDialog(arg0.getSource());
			boolean restrict = dlg != null;
			if (!manager.beforeChangeWorkingTimeRoute(manager.getCurrentFrame().getProject(), restrict)) return;
			if (manager.isDocumentActive())
				manager.getCurrentFrame().doChangeWorkingTimeDialog(restrict);
		}
	}

	private final class UpdateTasksAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			DocumentFrame frame = manager.getCurrentFrame();
			if (!manager.isDocumentActive() || frame == null) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected("RibbonUpdateTasks", "no-active-document"));
				return;
			}
			if (!manager.beforeUpdateTasksRoute(frame)) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected("RibbonUpdateTasks", "route-rejected"));
				return;
			}
			List<Long> selectedTaskIds = frame.getSelectedTaskIds();
			manager.publishTaskCommandOutcome(this, RibbonCommandResult.dispatched("RibbonUpdateTasks")
				.withSelectedTaskIds(selectedTaskIds));
			try {
				boolean accepted = frame.doUpdateTasksDialog();
				RibbonCommandResult outcome = accepted
					? RibbonCommandResult.dispatched("RibbonUpdateTasks")
					: new RibbonCommandResult("RibbonUpdateTasks", RibbonCommandResult.Status.NO_CHANGE,
						"dialog-cancelled");
				manager.publishTaskCommandOutcome(this, outcome.withSelectedTaskIds(selectedTaskIds));
			} catch (RuntimeException | Error failure) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.failed("RibbonUpdateTasks", failure)
					.withSelectedTaskIds(selectedTaskIds));
				throw failure;
			}
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	private final class UpdateProjectAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeUpdateProjectRoute(manager.getCurrentFrame())) return;
			if (manager.isDocumentActive()) {
				// The confirmation dialog is modal and blocks this action until it
				// closes. Publish the physical dispatch before entering it so every
				// route exposes the same observable two-phase command lifecycle.
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.dispatched(CommandId.UPDATE_PROJECT.actionId()));
				manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(CommandId.UPDATE_PROJECT));
			}
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	private final class DefineCodeAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive())
				manager.getCurrentFrame().doDefineCodeDialog();
		}
	}

	private final class SaveBaselineAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeSaveBaselineRoute(manager.getCurrentFrame())) return;
			if (manager.isDocumentActive())
				manager.getCurrentFrame().doBaselineDialog(true);
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	private final class ClearBaselineAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeClearBaselineRoute(manager.getCurrentFrame())) return;
			if (manager.isDocumentActive())
				manager.getCurrentFrame().doBaselineDialog(false);
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	private final class MoveProjectAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeMoveProjectRoute(manager.getCurrentFrame())) return;
			if (manager.isDocumentActive())
				manager.getCurrentFrame().doMoveProjectDialog();
		}
		protected boolean allowed(boolean enable) {
			if (!enable) return true;
			return manager.isDocumentWritable() && manager.getCurrentFrame() != null && manager.getCurrentFrame().getProject().isForward();
		}
	}
}
