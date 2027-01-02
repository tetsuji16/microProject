/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.ACTION_CCPM_BUFFER_STATUS;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_CCPM_CLEAR;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_CCPM_NETWORK;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_CCPM_SETTINGS;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_TOGGLE_CRITICAL_CHAIN;

import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;

import com.microproject.model.task.Project;
import com.microproject.ui.menu.MenuActionsMap;

/** Registers the critical chain commands. */
final class CriticalChainCommandActions {
	private final GraphicManager manager;

	CriticalChainCommandActions(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_CCPM_SETTINGS, new CCPMSettingsAction());
		manager.actionsMap.addHandler(ACTION_CCPM_CLEAR, new CCPMClearAction());
		manager.actionsMap.addHandler(ACTION_CCPM_BUFFER_STATUS, new CCPMBufferStatusAction());
		manager.actionsMap.addHandler(ACTION_CCPM_NETWORK, new CCPMNetworkAction());
		manager.actionsMap.addHandler(ACTION_TOGGLE_CRITICAL_CHAIN, new ToggleCriticalChainAction());
	}

	/** Project-level entry point; the dialog owns preview, apply, and cancel semantics. */
	private final class CCPMSettingsAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive()) manager.getCurrentFrame().doCriticalChainDialog();
		}
	}

	private final class CCPMClearAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive() || !manager.isDocumentWritable()) return;
			Project project = manager.getCurrentFrame().getProject();
			manager.finishAnyOperations();
			if (!GraphicsEnvironment.isHeadless()
				&& !com.microproject.ui.dialog.ResourceLevelingDialogBox.confirmClear(manager.getFrame())) return;
			if (!manager.isDocumentActive() || manager.getCurrentFrame().getProject() != project
				|| !manager.isDocumentWritable()) return;
			try {
				if (!new com.microproject.schedule.ccpm.CriticalChainService().clearWithReport(project).cleared()) return;
			} catch (com.microproject.schedule.ccpm.CriticalChainService.CommittedPlanNoticeException notice) {
				// Cleared with its Undo step; only a display failed to follow it.
				java.util.logging.Logger.getLogger(CriticalChainCommandActions.class.getName())
					.log(java.util.logging.Level.WARNING, notice.getMessage(), notice);
			}
			manager.getMenuManager().setActionSelected(ACTION_TOGGLE_CRITICAL_CHAIN, false);
			manager.getCurrentFrame().repaint();
			manager.setButtonState(null, project);
		}
	}

	private final class CCPMBufferStatusAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive()) {
				manager.recentReports.remember(ACTION_CCPM_BUFFER_STATUS);
				com.microproject.ui.dialog.CriticalChainStatusDialogBox.show(
					manager.getFrame(), manager.getCurrentFrame().getProject(), com.microproject.ui.dialog.CriticalChainStatusDialogBox.Surface.BUFFER_STATUS);
			}
		}
	}

	private final class CCPMNetworkAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive()) manager.getCurrentFrame().activateView(ACTION_CCPM_NETWORK);
		}
	}

	private final class ToggleCriticalChainAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive()) return;
			Project project = manager.getCurrentFrame().getProject();
			com.microproject.schedule.ccpm.CriticalChainService service = new com.microproject.schedule.ccpm.CriticalChainService();
			if (service.findSettings(project) == null || service.findBaseline(project) == null) return;
			boolean visible = com.microproject.ui.view.gantt.CriticalChainDisplayState.toggle(project);
			manager.getMenuManager().setActionSelected(ACTION_TOGGLE_CRITICAL_CHAIN, visible);
			manager.getCurrentFrame().repaint();
		}
	}
}
