/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.ui.frame;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import com.microproject.model.task.Portfolio;
import com.microproject.ui.dialog.CalendarViewDialogBox;
import com.microproject.ui.dialog.CriticalChainStatusDialogBox;
import com.microproject.ui.dialog.TeamPlannerDialogBox;
import com.microproject.ui.dialog.TimelineDialogBox;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.report.ReportView;
import com.microproject.ui.view.chart.ChartMode;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.views.BaseView;
import com.microproject.ui.view.views.ChartView;
import com.microproject.ui.view.views.DockableProjectToolView;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.PertView;
import com.microproject.ui.view.views.ProjectView;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.ui.view.views.TreeView;
import com.microproject.ui.view.views.UsageDetailView;

/**
 * Creates the views a {@link DocumentFrame} hosts, the first time each one is asked
 * for (#1929). The view fields stay on the frame, which closes and resets them
 * through its hosted-view slots, so the frame's public getters only delegate here
 * and every caller keeps calling the frame.
 */
final class DocumentViewHost implements MenuActionConstants {
	private final DocumentFrame frame;

	DocumentViewHost(DocumentFrame frame) {
		this.frame = frame;
	}

	GanttView ganttView() {
		if (frame.ganttView == null) {
			GanttView view = new GanttView(frame, frame.graphicManager.getMenuManager(), frame.mainView.getSynchronizer());
			frame.ganttView = view;
			view.init(frame.getTaskNodeModelCache(), frame.getTaskModel(), frame.coord);
			view.setSpreadsheetGridVisible(showRowLines());
			Gantt gantt = view.getGantt();
			if (gantt != null) {
				gantt.getInteractor().setModeListener(frame.statusBar::setMode);
				gantt.addPropertyChangeListener("selectedDrawingId", e -> frame.graphicManager.syncGanttViewRibbonState());
			}
			if (frame.restoreWorkspaceFor(view) == null)
				view.fitProjectRangeOnInitialDisplay();
		}
		return frame.ganttView;
	}

	UsageDetailView taskUsageDetailView() {
		if (frame.taskUsageDetailView == null)
			usageView(true, false, ACTION_TASK_USAGE_DETAIL, view -> frame.taskUsageDetailView = view);
		return frame.taskUsageDetailView;
	}

	UsageDetailView resourceUsageDetailView() {
		if (frame.resourceUsageDetailView == null)
			usageView(false, false, ACTION_RESOURCE_USAGE_DETAIL, view -> frame.resourceUsageDetailView = view);
		return frame.resourceUsageDetailView;
	}

	UsageDetailView taskUsageView() {
		if (frame.taskUsageView == null)
			usageView(true, true, ACTION_TASK_USAGE, view -> frame.taskUsageView = view);
		return frame.taskUsageView;
	}

	UsageDetailView resourceUsageView() {
		if (frame.resourceUsageView == null)
			usageView(false, true, ACTION_RESOURCE_USAGE, view -> frame.resourceUsageView = view);
		return frame.resourceUsageView;
	}

	PertView pertView() {
		if (frame.pertView == null) {
			PertView view = new PertView(frame, frame.graphicManager.getMenuManager());
			frame.pertView = view;
			view.init(frame.getTaskNodeModelCache(), frame.getTaskModel());
			frame.restoreWorkspaceFor(view);
		}
		return frame.pertView;
	}

	TreeView wbsView() {
		if (frame.wbsView == null) {
			TreeView view = new TreeView(frame, frame.graphicManager.getMenuManager());
			frame.wbsView = view;
			view.init(frame.getTaskNodeModelCache(), frame.getTaskModel(), ACTION_WBS, frame.addTransformerInitializationClosure());
			frame.restoreWorkspaceFor(view);
		}
		return frame.wbsView;
	}

	TreeView rbsView() {
		if (frame.rbsView == null) {
			TreeView view = new TreeView(frame, frame.graphicManager.getMenuManager());
			frame.rbsView = view;
			view.init(frame.getResourceNodeModelCache(), frame.getResourceModel(), ACTION_RBS,
				frame.addTransformerInitializationClosure());
			frame.restoreWorkspaceFor(view);
		}
		return frame.rbsView;
	}

	BaseView reportView() {
		if (frame.reportView == null) {
			ReportView view = new ReportView(frame);
			frame.reportView = view;
			view.init(frame.coord);
			frame.restoreWorkspaceFor(view);
		}
		return frame.reportView;
	}

	/** A chart owns its transformer; only the active pane may update the shared ribbon. */
	private ChartView createChart(ChartMode mode) {
		ChartView view = new ChartView(frame, mode, frame.graphicManager.getMenuManager(),
			frame.mainView.getSynchronizer(), frame.addTransformerInitializationClosure());
		view.getFilterConfiguration().getTransform().addViewTransformerListener(event ->
			SwingUtilities.invokeLater(() -> {
				if (frame.graphicManager.getCurrentFrame() == frame && frame.getNamedFilterChart() == view)
					frame.graphicManager.refreshNamedFilterRibbon();
			}));
		return view;
	}

	ChartView chartView() {
		if (frame.chartView == null) {
			ChartView view = createChart(ChartMode.REPORT_CHART);
			frame.chartView = view;
			view.init(frame.coord);
			frame.restoreWorkspaceFor(view);
		}
		return frame.chartView;
	}

	ChartView histogramView() {
		if (frame.histogramView == null) {
			ChartView view = createChart(ChartMode.RESOURCE_GRAPH);
			frame.histogramView = view;
			view.init(frame.coord);
			view.setResourceSelectionListener(() -> SwingUtilities.invokeLater(() -> {
				if (frame.resourceGraphFocus.isActive() && frame.activeBottomView == frame.histogramView)
					frame.getGraphicManager().syncGanttViewRibbonState();
			}));
			frame.restoreWorkspaceFor(view);
		}
		return frame.histogramView;
	}

	ResourceView resourceView() {
		if (frame.resourceView == null) {
			ResourceView view = new ResourceView(frame.getResourceNodeModelCache(), frame.getResourceModel(),
				frame.project.getResourcePool(), false, frame.graphicManager.isEditingMasterProject());
			frame.resourceView = view;
			view.setSpreadsheetGridVisible(showRowLines());
			frame.restoreWorkspaceFor(view);
			view.getSpreadSheet().bindCellWrap(frame.project,
				com.microproject.model.format.SheetColumnWraps.View.RESOURCE_SHEET);
			SpreadSheet sheet = view.getSpreadSheet();
			sheet.setWrapCommandUpdate(() -> frame.graphicManager.refreshColumnWrapRibbonState(sheet));
		}
		return frame.resourceView;
	}

	ProjectView projectView() {
		if (frame.projectView == null) {
			Portfolio portfolio = frame.getGraphicManager().getProjectFactory().getPortfolio();
			ProjectView view = new ProjectView(portfolio.getNodeModel(), portfolio);
			frame.projectView = view;
			frame.restoreWorkspaceFor(view);
		}
		return frame.projectView;
	}

	DockableProjectToolView timelineView() {
		if (frame.timelineView == null) {
			DockableProjectToolView view = new DockableProjectToolView(frame.project, ACTION_TIMELINE,
				TimelineDialogBox.createEmbeddedPanel(frame.getGraphicManager().getFrame(), frame.project));
			frame.timelineView = view;
			frame.restoreWorkspaceFor(view);
			TimelineDialogBox timelineDialog = embedded(view, TimelineDialogBox.DIALOG_PROPERTY, TimelineDialogBox.class);
			if (timelineDialog != null)
				timelineDialog.setSelectionListener(this::syncSelectionButtons);
		}
		return frame.timelineView;
	}

	DockableProjectToolView calendarView() {
		if (frame.calendarView == null) {
			DockableProjectToolView view = new DockableProjectToolView(frame.project, ACTION_CALENDAR_VIEW,
				CalendarViewDialogBox.createEmbeddedPanel(frame.getGraphicManager().getFrame(), frame.project));
			frame.calendarView = view;
			frame.restoreWorkspaceFor(view);
		}
		return frame.calendarView;
	}

	DockableProjectToolView teamPlannerView() {
		if (frame.teamPlannerView == null) {
			DockableProjectToolView view = new DockableProjectToolView(frame.project, ACTION_DELEGATE_TASKS,
				TeamPlannerDialogBox.createEmbeddedPanel(frame.getGraphicManager().getFrame(), frame.project,
					frame::activateGanttView));
			frame.teamPlannerView = view;
			frame.restoreWorkspaceFor(view);
			TeamPlannerDialogBox planner = embedded(view, TeamPlannerDialogBox.DIALOG_PROPERTY, TeamPlannerDialogBox.class);
			if (planner != null)
				planner.setSelectionListener(this::syncSelectionButtons);
		}
		return frame.teamPlannerView;
	}

	DockableProjectToolView criticalChainNetworkView() {
		if (frame.criticalChainNetworkView == null) {
			JPanel panel = CriticalChainStatusDialogBox.createEmbeddedNetworkPanel(frame.getGraphicManager().getFrame(),
				frame.project);
			frame.criticalChainNetworkView = new DockableProjectToolView(frame.project, ACTION_CCPM_NETWORK, panel);
			CriticalChainStatusDialogBox dialog = CriticalChainStatusDialogBox.embeddedNetwork(panel);
			if (dialog != null)
				dialog.setCloseAction(() -> frame.activateGanttView());
		}
		return frame.criticalChainNetworkView;
	}

	/** The dialog embedded in a tool view under {@code property}, or null when the view or dialog is absent. */
	static <T> T embedded(DockableProjectToolView view, Object property, Class<T> type) {
		if (view == null)
			return null;
		for (java.awt.Component child : view.getComponents())
			if (child instanceof JComponent component && type.isInstance(component.getClientProperty(property)))
				return type.cast(component.getClientProperty(property));
		return null;
	}

	/** Stores the new view on the frame before it is initialized, as the frame's getters did. */
	private void usageView(boolean tasks, boolean usage, String action, java.util.function.Consumer<UsageDetailView> store) {
		UsageDetailView view = new UsageDetailView(frame, frame.graphicManager.getMenuManager(), frame.mainView.getSynchronizer());
		store.accept(view);
		view.init(tasks ? frame.getTaskNodeModelCache() : frame.getResourceNodeModelCache(), tasks, frame.coord, usage,
			action, frame.addTransformerInitializationClosure());
		view.setSpreadsheetGridVisible(showRowLines());
		frame.restoreWorkspaceFor(view);
	}

	private boolean showRowLines() {
		return frame.getGraphicManager().getPreferences().isShowRowLines();
	}

	private void syncSelectionButtons() {
		frame.getGraphicManager().syncGanttViewRibbonState();
		frame.getGraphicManager().setButtonState(frame.getSelectedImpl(), frame.project);
	}
}
