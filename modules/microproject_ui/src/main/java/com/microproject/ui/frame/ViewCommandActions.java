/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.event.ActionEvent;
import java.util.List;

import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.view.views.GanttView;

/** Registers the commands that switch the view, arrange the windows and show or hide parts of them. */
final class ViewCommandActions {
	private final GraphicManager manager;
	private ViewBarVisibility viewBarVisibility;
	private Runnable viewBarListener;

	ViewCommandActions(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_DELEGATE_TASKS, new DelegateTasksAction());
		manager.actionsMap.addHandler(ACTION_TIMELINE, new TimelineAction());
		manager.actionsMap.addHandler(ACTION_CALENDAR_VIEW, new ViewAction(ACTION_CALENDAR_VIEW));
		manager.actionsMap.addHandler(ACTION_TASK_BOARD, new TaskBoardAction());
		manager.actionsMap.addHandler(ACTION_MY_DAY, new MyDayAction());
		manager.actionsMap.addHandler(ACTION_CUSTOM_REPORT, new CustomReportAction());
		manager.actionsMap.addHandler(ACTION_CALENDAR_VIEW_SETTINGS, new CalendarViewSettingsAction());
		manager.actionsMap.addHandler(ACTION_TOGGLE_PRIVACY_MASK, new TogglePrivacyMaskAction());
		manager.actionsMap.addHandler(ACTION_GANTT, new ViewAction(ACTION_GANTT));
		manager.actionsMap.addHandler(ACTION_TRACKING_GANTT, new ViewAction(ACTION_TRACKING_GANTT));
		manager.actionsMap.addHandler(ACTION_TASK_SHEET, new ViewAction(ACTION_TASK_SHEET));
		manager.actionsMap.addHandler(ACTION_CCPM_MANAGEMENT, new ViewAction(ACTION_CCPM_MANAGEMENT));
		manager.actionsMap.addHandler(ACTION_TASK_USAGE_DETAIL, new ViewAction(ACTION_TASK_USAGE_DETAIL));
		manager.actionsMap.addHandler(ACTION_RESOURCE_USAGE_DETAIL, new ViewAction(ACTION_RESOURCE_USAGE_DETAIL));
		manager.actionsMap.addHandler(ACTION_NETWORK, new ViewAction(ACTION_NETWORK));
		manager.actionsMap.addHandler(ACTION_WBS, new ViewAction(ACTION_WBS));
		manager.actionsMap.addHandler(ACTION_RBS, new ViewAction(ACTION_RBS));
		manager.actionsMap.addHandler(ACTION_REPORT, new ViewAction(ACTION_REPORT));
		manager.actionsMap.addHandler(ACTION_PROJECTS, new ViewAction(ACTION_PROJECTS));
		manager.actionsMap.addHandler(ACTION_RESOURCES, new ViewAction(ACTION_RESOURCES));
		manager.actionsMap.addHandler(ACTION_HISTOGRAM, new ViewAction(ACTION_HISTOGRAM));
		manager.actionsMap.addHandler(ACTION_CHARTS, new ViewAction(ACTION_CHARTS));
		manager.actionsMap.addHandler(ACTION_TASK_USAGE, new ViewAction(ACTION_TASK_USAGE));
		manager.actionsMap.addHandler(ACTION_REPORT_DETAIL_GANTT, new ViewAction(ACTION_REPORT_DETAIL_GANTT) {
			@Override protected boolean allowed(boolean enable) {
				return !enable || manager.getCurrentFrame() != null && manager.getCurrentFrame().supportsReportDetailGantt();
			}
		});
		manager.actionsMap.addHandler(ACTION_TASK_FORM, new ViewAction(ACTION_TASK_FORM) {
			@Override protected boolean allowed(boolean enable) {
				return !enable || manager.getCurrentFrame() != null && manager.getCurrentFrame().supportsTaskForm();
			}
		});
		manager.actionsMap.addHandler(ACTION_TASK_DETAILS_FORM, new ViewAction(ACTION_TASK_DETAILS_FORM) {
			@Override protected boolean allowed(boolean enable) {
				return !enable || manager.getCurrentFrame() != null && manager.getCurrentFrame().supportsTaskForm();
			}
		});
		manager.actionsMap.addHandler(ACTION_RESOURCE_FORM, new ViewAction(ACTION_RESOURCE_FORM) {
			@Override protected boolean allowed(boolean enable) {
				return !enable || manager.getCurrentFrame() != null && manager.getCurrentFrame().supportsResourceForm();
			}
		});
		manager.actionsMap.addHandler(ACTION_RESOURCE_USAGE, new ViewAction(ACTION_RESOURCE_USAGE));
		manager.actionsMap.addHandler(ACTION_DETAILS, new ViewAction(ACTION_DETAILS));
		manager.actionsMap.addHandler(ACTION_NO_SUB_WINDOW, new ViewAction(ACTION_NO_SUB_WINDOW));
		manager.actionsMap.addHandler(ACTION_ARRANGE_ALL, new ArrangeAllAction());
		manager.actionsMap.addHandler(ACTION_SWITCH_WINDOWS, new SwitchWindowsAction());
		manager.actionsMap.addHandler(ACTION_TEAM_PLANNER, new TeamPlannerAction());
		manager.actionsMap.addHandler(ACTION_VIEW_BAR, new ViewBarAction());
		followViewBarVisibility();
	}

	/** Opens the calendar view settings dialog; the Task Views group dialog launcher runs it. */
	private final class CalendarViewSettingsAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive())
				manager.getCurrentFrame().doCalendarViewDialog();
		}
	}

	private final class DelegateTasksAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive())
				manager.getCurrentFrame().doDelegateTasksDialog();
		}
	}

	private final class TogglePrivacyMaskAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive()) return;
			DocumentFrame frame = manager.getCurrentFrame();
			if (!frame.finishInformationEdit()) return;
			boolean masked = PrivacyDisplayMode.toggle(frame.getProject());
			com.microproject.ui.view.views.ProjectsDialog.refreshVisibleOverview();
			frame.refreshNamedReportDisplay();
			frame.refreshCcpmPrivacyDisplay();
			frame.refreshInformationPane();
			frame.syncPrivacyMaskToggle();
			GanttView ganttView = frame.getGanttView();
			if (ganttView != null) {
				if (ganttView.getGantt() != null) ganttView.getGantt().repaint();
				if (ganttView.getSpreadSheet() != null) ganttView.getSpreadSheet().repaint();
			}
			frame.repaint();
			if (frame.getCalendarViewDialog() != null) {
				frame.getCalendarViewDialog().refreshTaskList();
				frame.getCalendarViewDialog().repaint();
			}
			if (frame.getEmbeddedCalendarDialog() != null) {
				frame.getEmbeddedCalendarDialog().refreshTaskList();
				frame.getEmbeddedCalendarDialog().repaint();
			}
			if (frame.getTimelineView() != null) frame.getTimelineView().repaint();
			if (frame.getEmbeddedTeamPlannerDialog() != null) frame.getEmbeddedTeamPlannerDialog().settingsChanged();
			frame.setTabTitle(masked ? "Project (Masked)" : frame.getProject().getName());
		}
	}

	/** Shows one view in the top or bottom pane of the active document. */
	private class ViewAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		private String viewName;
		public ViewAction(String viewName) {
			this.viewName = viewName;
		}
		public void actionPerformed(ActionEvent e) {
			manager.setMeAsLastGraphicManager();
			if (manager.getCurrentFrame() == null)
				return;
			if (!manager.beforeViewSwitchRoute(viewName))
				return;
			// Only physical Report-band chart controls are toggles. Restore,
			// Recent, galleries and exclusive view selectors remain idempotent.
			DocumentFrame frame = manager.getCurrentFrame();
			boolean toggleOff = com.microproject.ui.ribbon.ReportChartPaneToggle.invokedBy(e)
				&& frame.isActiveBottomView(viewName);
			if (toggleOff) {
				if (!frame.deactivateBottomView()) return;
				manager.setColorTheme(frame.getTopViewId());
			} else {
				if (frame.activateViewCommand(viewName) == DocumentViewHost.ViewActivation.CANCELLED) return;
				manager.setColorTheme(viewName);
			}
			manager.recentReports.remember(viewName);
			manager.setButtonState(null,manager.getCurrentFrame().getProject()); // disable buttons because no selection when first activated
		}
		public final String getViewName() {
			return viewName;
		}
	}

	/** View tab Task Board: opens the project's task board window; cards open the same task in the Gantt chart. */
	private final class TaskBoardAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive() || manager.getCurrentFrame() == null) return;
			DocumentFrame frame = manager.getCurrentFrame();
			if (frame.getProject() == null) return;
			com.microproject.ui.taskboard.TaskBoardDialog.show(manager.getFrame(), frame.getProject(),
					new com.microproject.ui.taskboard.TaskBoard.Host() {
						@Override public void openTask(long taskId) {
							frame.showTaskInGantt(taskId);
						}
						@Override public boolean revealTask(long taskId) {
							return frame.showTaskInGantt(taskId);
						}
						@Override public List<Long> selectedTaskIds() {
							return frame.selectedTaskUniqueIds();
						}
					});
		}
	}

	/** View tab My Day: opens home, my tasks and today's schedule; rows open the same task in the Gantt chart. */
	private final class MyDayAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive() || manager.getCurrentFrame() == null) return;
			DocumentFrame frame = manager.getCurrentFrame();
			if (frame.getProject() == null) return;
			com.microproject.ui.myday.MyDayDialog.show(manager.getFrame(), frame.getProject(),
					taskId -> frame.showTaskInGantt(taskId));
		}
	}

	/** View > Gantt Chart > View Bar: shows or hides the view icons in every open window. */
	private final class ViewBarAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			ViewBarVisibility visibility = ViewBarVisibility.shared();
			visibility.setVisible(!visibility.isVisible());
			// Swing flips a check item before it calls the Action.
			syncViewBarToggle();
		}
	}

	private void followViewBarVisibility() {
		if (viewBarListener == null) {
			viewBarVisibility = ViewBarVisibility.shared();
			viewBarListener = this::syncViewBarToggle;
			viewBarVisibility.addListener(viewBarListener);
		}
		syncViewBarToggle();
	}

	/** The visibility setting is shared by all windows and outlives this one. */
	void stopFollowingViewBar() {
		if (viewBarListener == null) return;
		viewBarVisibility.removeListener(viewBarListener);
		viewBarListener = null;
	}

	private void syncViewBarToggle() {
		manager.getMenuManager().setActionSelected(ACTION_VIEW_BAR, ViewBarVisibility.shared().isVisible());
	}

	private final class TeamPlannerAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive()) manager.getCurrentFrame().doDelegateTasksDialog();
		}
	}

	/** View > Switch Windows: activates the next open project; the ribbon menu lists them all. */
	private final class SwitchWindowsAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			List<DocumentFrame> frames = manager.openDocumentFrames();
			if (frames.size() < 2)
				return;
			int current = frames.indexOf(manager.getCurrentFrame());
			manager.setCurrentFrame(frames.get((current + 1) % frames.size()));
		}
	}

	private final class ArrangeAllAction extends MenuActionsMap.GlobalMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			manager.getFrameManager().arrangeAll();
		}
		protected boolean allowed(boolean enable) {
			return manager.getFrameManager() != null && manager.getFrameManager().getAllFrames().size() > 1;
		}
	}

	private final class TimelineAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive()) manager.getCurrentFrame().toggleTimelineView();
		}
	}

	private final class CustomReportAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive()) {
				manager.getCurrentFrame().doCustomReportDialog();
				manager.recentReports.remember(ACTION_CUSTOM_REPORT);
			}
		}
	}
}
