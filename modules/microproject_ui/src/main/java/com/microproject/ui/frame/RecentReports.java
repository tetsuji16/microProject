/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.Action;

import com.microproject.ui.menu.MenuActionsMap;

/** The reports opened in this window, most recent first, and the command that reopens the last one. */
final class RecentReports {
	private static final int RECENT_REPORT_LIMIT = 8;
	/** Report commands remembered by Report > Recent; each is also a registered action id. */
	private static final List<String> REPORT_ACTION_IDS = List.of(ACTION_REPORT, ACTION_CHARTS, ACTION_HISTOGRAM,
		ACTION_TASK_USAGE, ACTION_RESOURCE_USAGE, ACTION_CUSTOM_REPORT, ACTION_CCPM_BUFFER_STATUS);
	/** Report action ids opened in this session, most recent first. */
	final List<String> actionIds = new ArrayList<>();
	private final GraphicManager manager;

	RecentReports(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_RECENT_REPORTS, new RecentReportsAction());
	}

	void remember(String actionId) {
		if (!REPORT_ACTION_IDS.contains(actionId))
			return;
		actionIds.remove(actionId);
		actionIds.add(0, actionId);
		while (actionIds.size() > RECENT_REPORT_LIMIT)
			actionIds.remove(actionIds.size() - 1);
	}

	/** Report > Recent: reopens the report opened last in this session. */
	private final class RecentReportsAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			open(0);
		}
	}

	void open(int index) {
		if (!manager.isDocumentActive() || index < 0 || index >= actionIds.size())
			return;
		Action action = manager.actionsMap.getConcreteAction(actionIds.get(index));
		if (action != null && action.isEnabled())
			action.actionPerformed(new ActionEvent(manager, ActionEvent.ACTION_PERFORMED, actionIds.get(index)));
	}
}
