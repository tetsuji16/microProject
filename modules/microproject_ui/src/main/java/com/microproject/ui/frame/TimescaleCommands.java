/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.event.ActionEvent;
import java.util.List;

import javax.swing.JComboBox;
import javax.swing.JOptionPane;

import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.view.views.BaseView;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.UsageDetailView;

/** Registers the timescale, zoom and scroll commands of the charts, and names their time units. */
final class TimescaleCommands {
	private final GraphicManager manager;

	TimescaleCommands(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_TIMESCALE, new TimescaleAction());
		manager.actionsMap.addHandler(ACTION_ZOOM_IN, new ZoomInAction());
		manager.actionsMap.addHandler(ACTION_ZOOM_OUT, new ZoomOutAction());
		manager.actionsMap.addHandler(ACTION_ZOOM_SELECTED_TASKS, new ZoomSelectedTasksAction());
		manager.actionsMap.addHandler(ACTION_FOLLOW_SELECTED_TASK, new FollowSelectedTaskAction());
		manager.actionsMap.addHandler(ACTION_ZOOM_ENTIRE_PROJECT, new ZoomEntireProjectAction());
		manager.actionsMap.addHandler(ACTION_SCROLL_TO_TASK, new ScrollToTaskAction());
		manager.actionsMap.addHandler(ACTION_SCROLL_TO_TODAY, new ScrollToTodayAction());
	}

	private final class TimescaleAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeChooserRoute(ACTION_TIMESCALE)) return;
			showTimescaleChooser();
		}
	}

	private final class ZoomInAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			applyZoom(true);
		}
	}

	private final class ZoomOutAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			applyZoom(false);
		}
	}

	private final class ZoomSelectedTasksAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive()) {
				BaseView activeView = manager.getCurrentFrame().activeCommandTopView();
				if (activeView instanceof UsageDetailView usageView && usageView.canZoomToSelectedTasks())
					usageView.zoomToSelectedTasks();
				else if (activeView instanceof GanttView ganttView && ganttView.canZoomToSelectedTasks())
					ganttView.zoomToSelectedTasks();
			}
			manager.setZoomButtons();
		}
	}

	private final class ZoomEntireProjectAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive()) {
				BaseView activeView = manager.getCurrentFrame().activeCommandTopView();
				if (activeView instanceof UsageDetailView usageView && usageView.canZoomToProject())
					usageView.zoomToProject();
				else if (activeView instanceof GanttView ganttView && ganttView.canZoomToProject())
					ganttView.zoomToProject();
			}
			manager.setZoomButtons();
		}
	}

	private final class FollowSelectedTaskAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeToggleRoute(ACTION_FOLLOW_SELECTED_TASK)) return;
			GlobalPreferences prefs = manager.getPreferences();
			prefs.setFollowSelectedTask(!prefs.isFollowSelectedTask());
			if (prefs.isFollowSelectedTask() && manager.isDocumentActive()
					&& manager.getCurrentFrame().activeCommandTopView() instanceof GanttView ganttView)
				ganttView.startFollowingSelectedTask();
			manager.setZoomButtons();
		}
	}

	private final class ScrollToTodayAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive() && manager.getCurrentFrame().activeCommandTopView() instanceof GanttView ganttView)
				ganttView.scrollToToday();
		}
	}

	private final class ScrollToTaskAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive() && manager.getCurrentFrame().canScrollToTask()
					&& manager.getCurrentFrame().hasTaskSelection(true, 1, false))
				manager.getCurrentFrame().doScrollToTask();
		}
	}

	/**
	 * The one place that turns a row of the Team Planner Timescale list into the planner's unit. Both the
	 * View tab's Timescale gallery and its options dialog pass the row they chose, so the list order and the
	 * labels and command indices share the enum order.
	 *
	 * @return false when the row does not name a unit, leaving the planner unchanged
	 */
	static boolean chooseTeamPlannerTimescale(com.microproject.ui.dialog.TeamPlannerDialogBox planner, int index) {
		com.microproject.ui.dialog.TeamPlannerViewSettings.Timescale unit =
			com.microproject.ui.dialog.TeamPlannerViewSettings.Timescale.at(index);
		if (unit == null)
			return false;
		planner.setTimescale(unit);
		return true;
	}

	List<String> timescaleLabels(GanttView ganttView) {
		if (ganttView == null)
			return List.of();
		return List.of(DocumentStatusBar.formatScaleChoices(manager.getMenuManager().getString("RibbonTimescale.text"),
			ganttView.getScaleCount(), ganttView::getTimeScale));
	}

	private void showTimescaleChooser() {
		com.microproject.ui.dialog.TeamPlannerDialogBox planner = manager.getActiveTeamPlannerDialog();
		if (planner != null) {
			showTeamPlannerTimescaleChooser(planner);
			return;
		}
		GanttView ganttView = manager.getActiveGanttView();
		if (ganttView == null)
			return;
		MenuManager menu = manager.getMenuManager();
		int scaleCount = ganttView.getScaleCount();
		String[] labels = DocumentStatusBar.formatScaleChoices(menu.getString("RibbonTimescale.text"),
			scaleCount, ganttView::getTimeScale);
		int selectedIndex = chooseTimescaleIndex(labels, ganttView.getScale());
		chooseGanttScale(ganttView, selectedIndex);
	}

	/** A chooser retains the exact chart it opened for. Never apply an old choice to a retired or different chart. */
	boolean chooseGanttScale(GanttView owner, int index) {
		if (owner == null || manager.getActiveGanttView() != owner || index < 0 || index >= owner.getScaleCount())
			return false;
		manager.setMeAsLastGraphicManager();
		owner.setScale(index);
		manager.setZoomButtons();
		return true;
	}

	/**
	 * The Team Planner follows the same View tab Timescale command as the Gantt chart, but chooses one of the
	 * planner's own time units. Choosing a unit fixes the pixels per day and the two date-header bands.
	 */
	private void showTeamPlannerTimescaleChooser(com.microproject.ui.dialog.TeamPlannerDialogBox planner) {
		int selectedIndex = chooseTimescaleIndex(teamPlannerTimescaleLabels(), planner.getTimescale().ordinal());
		if (manager.getActiveTeamPlannerDialog() == planner && chooseTeamPlannerTimescale(planner, selectedIndex))
			manager.setZoomButtons();
	}

	private int chooseTimescaleIndex(String[] labels, int currentIndex) {
		JComboBox<String> combo = new JComboBox<>(labels);
		combo.setSelectedIndex(currentIndex);
		int choice = PopupDialogSupport.showConfirmDialog(manager.getFrame(), combo,
			manager.getMenuManager().getString("RibbonTimescale.text"), JOptionPane.OK_CANCEL_OPTION,
			JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION);
		return choice == JOptionPane.OK_OPTION ? combo.getSelectedIndex() : -1;
	}

	static String[] teamPlannerTimescaleLabels() {
		return java.util.Arrays.stream(com.microproject.ui.dialog.TeamPlannerViewSettings.Timescale.values())
			.map(TimescaleCommands::teamPlannerTimescaleLabel)
			.toArray(String[]::new);
	}

	static String teamPlannerTimescaleLabel(com.microproject.ui.dialog.TeamPlannerViewSettings.Timescale unit) {
		var upper = unit.coarser();
		return DocumentStatusBar.formatScaleHierarchy(upper.calendarField(), upper.calendarAmount(),
			unit.calendarField(), unit.calendarAmount());
	}

	/** Shared execution and command-state refresh for Ribbon and document shortcuts. */
	void applyZoom(boolean zoomIn) {
		manager.setMeAsLastGraphicManager();
		if (manager.isDocumentActive()) {
			DocumentFrame frame = manager.getCurrentFrame();
			if (zoomIn) frame.doZoomIn();
			else frame.doZoomOut();
		}
		manager.setZoomButtons();
	}
}
