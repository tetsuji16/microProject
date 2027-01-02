/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.ui.frame;

import java.awt.Component;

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
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeListener;
import com.microproject.ui.view.views.BaseView;
import com.microproject.ui.view.views.ChartView;
import com.microproject.ui.view.views.DockableProjectToolView;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.PertView;
import com.microproject.ui.view.views.ProjectView;
import com.microproject.ui.view.views.ResourceFormView;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.ui.view.views.TaskFormView;
import com.microproject.ui.view.views.TreeView;
import com.microproject.ui.view.views.UsageDetailView;

/**
 * Creates the views a {@link DocumentFrame} hosts, the first time each one is asked
 * for, and puts them in the upper and lower panes (#1929). The view fields stay on
 * the frame, which closes and resets them through its hosted-view slots, so the
 * frame's public methods only delegate here and every caller keeps calling the frame.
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
				if (frame.lowerPaneFocus.isActive() && frame.activeBottomView == frame.histogramView)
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
			((com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel()).bindResourceHistoryOwner(frame.project);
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
				TimelineDialogBox.createEmbeddedPanel(frame.getGraphicManager().getFrame(), frame.project, frame::closeTimelinePane));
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
			if (dialog != null) {
				dialog.setCloseAction(() -> frame.activateGanttView());
			}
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

	ResourceFormView resourceFormView() {
		if (frame.resourceFormView == null)
			frame.resourceFormView = new ResourceFormView(frame.project, frame::getTopSpreadSheet);
		return frame.resourceFormView;
	}

	TaskFormView taskFormView() {
		if (frame.taskFormView == null) {
			frame.taskFormView = new TaskFormView(frame.project, frame);
			frame.registerTaskFormListeners();
		}
		return frame.taskFormView;
	}

	TaskFormView taskDetailsFormView() {
		if (frame.taskDetailsFormView == null) {
			frame.taskDetailsFormView = new TaskFormView(frame.project, frame, true);
			frame.registerTaskFormListeners();
		}
		return frame.taskDetailsFormView;
	}

	enum ViewActivation { TOP, BOTTOM, CANCELLED }

	ViewActivation activateView(String viewName) {
		if (viewName == null || viewName.length() == 0) {
			return activateTopView(frame.getGanttView(), ACTION_GANTT) ? ViewActivation.TOP : ViewActivation.CANCELLED;
		}
		BaseView topView = null;
		BaseView bottomView = null;
		boolean top = true;
		if (viewName.equals(ACTION_GANTT)) {
			return activateTopView(frame.getGanttView(), ACTION_GANTT) ? ViewActivation.TOP : ViewActivation.CANCELLED;
		} else if (viewName.equals(ACTION_TRACKING_GANTT)) {
			return activateTopView(frame.getGanttView(), ACTION_TRACKING_GANTT) ? ViewActivation.TOP : ViewActivation.CANCELLED;
		} else if (viewName.equals(ACTION_TASK_SHEET)) {
			return activateTopView(frame.getGanttView(), ACTION_TASK_SHEET) ? ViewActivation.TOP : ViewActivation.CANCELLED;
		} else if (viewName.equals(ACTION_CCPM_MANAGEMENT)) {
			return activateTopView(frame.getGanttView(), ACTION_CCPM_MANAGEMENT) ? ViewActivation.TOP : ViewActivation.CANCELLED;
		} else if (viewName.equals(ACTION_TASK_USAGE_DETAIL))
			topView = frame.getTaskUsageDetailView();
		else if (viewName.equals(ACTION_RESOURCE_USAGE_DETAIL))
			topView = frame.getResourceUsageDetailView();
		else if (viewName.equals(ACTION_NETWORK))
			topView = frame.getPertView();
		else if (viewName.equals(ACTION_CCPM_NETWORK)) {
			var selected = frame.selectedCcpmTask();
			var network = frame.getCriticalChainNetworkView();
			var dialog = embedded(network, CriticalChainStatusDialogBox.EMBEDDED_DIALOG_PROPERTY, CriticalChainStatusDialogBox.class);
			if (dialog != null) dialog.setInitialTask(selected);
			topView = network;
		}
		else if (viewName.equals(ACTION_WBS))
			topView = frame.getWBSView();
		else if (viewName.equals(ACTION_RBS))
			topView = frame.getRBSView();
		else if (viewName.equals(ACTION_REPORT)) {
			topView = frame.getReportView();
			if (topView == null)
				topView = frame.getGanttView();
		}
		else if (viewName.equals(ACTION_RESOURCES))
			topView = frame.getResourceView();
		else if (viewName.equals(ACTION_PROJECTS))
			topView = frame.getProjectView();
		else if (viewName.equals(ACTION_TIMELINE))
			frame.setTimelineVisible(true);
		else if (viewName.equals(ACTION_CALENDAR_VIEW))
			topView = frame.getCalendarView();
		else if (viewName.equals(ACTION_DELEGATE_TASKS))
			topView = frame.getTeamPlannerView();
		else if (viewName.equals(ACTION_HISTOGRAM))
			bottomView = frame.getHistogramView();
		else if (viewName.equals(ACTION_CHARTS))
			bottomView = frame.getChartView();
		else if (viewName.equals(ACTION_TASK_USAGE))
			bottomView = frame.getTaskUsageView();
		else if (viewName.equals(ACTION_RESOURCE_USAGE))
			bottomView = frame.getResourceUsageView();
		else if (viewName.equals(ACTION_REPORT_DETAIL_GANTT)) {
			if (!frame.supportsReportDetailGantt()) return ViewActivation.CANCELLED;
			bottomView = reportDetailGantt();
		}
		else if (viewName.equals(ACTION_RESOURCE_FORM)) {
			if (!frame.supportsResourceForm()) return ViewActivation.CANCELLED;
			bottomView = resourceFormView();
		}
		else if (viewName.equals(ACTION_TASK_FORM)) {
			if (!frame.supportsTaskForm()) return ViewActivation.CANCELLED;
			bottomView = taskFormView();
		}
		else if (viewName.equals(ACTION_TASK_DETAILS_FORM)) {
			if (!frame.supportsTaskForm()) return ViewActivation.CANCELLED;
			bottomView = taskDetailsFormView();
		}
		else if (viewName.equals(ACTION_DETAILS)) {
			if (frame.activeBottomView != null) {
				if (!deactivateBottomView()) return ViewActivation.CANCELLED;
			}
			else {
				boolean topIsResource = frame.activeTopView != null && frame.activeTopView.showsResources() && !frame.activeTopView.showsTasks();
				String restoreName = frame.lastBottomViewName;
				if (restoreName == null || ACTION_NO_SUB_WINDOW.equals(restoreName)
					|| !isBottomViewNameCompatibleWithTop(restoreName, topIsResource)) {
					restoreName = topIsResource ? ACTION_RESOURCE_USAGE : ACTION_TASK_USAGE;
				}
				frame.activateBottomView(getBottomViewForRestore(restoreName), restoreName);
			}
		}
		else if (viewName.equals(ACTION_NO_SUB_WINDOW) && !deactivateBottomView())
			return ViewActivation.CANCELLED;

		if (topView != null && !activateTopView(topView, viewName))
			return ViewActivation.CANCELLED;

		if (bottomView != null) {
			if (!activateBottomView(bottomView, viewName)) return ViewActivation.CANCELLED;
			top = false;
		}
		return top ? ViewActivation.TOP : ViewActivation.BOTTOM;
	}

	boolean activateTopView(BaseView view,String viewName) {
		// Standard, Tracking and Task Sheet share one GanttView but are distinct presentations.
		if ((frame.activeTopView != view || !viewName.equals(frame.getTopViewId()))
				&& !frame.finishInformationEdit())
			return keepTopView(viewName);
		// A view without a task sheet closes the form below it, so ask before anything moves.
		if (frame.activeBottomView instanceof TaskFormView && !frame.supportsTaskForm(view) && !mayHideBottomView())
			return keepTopView(viewName);
		if (frame.activeTopView != view || !viewName.equals(frame.getTopViewId())) {
			frame.rememberCcpmTaskView();
			frame.endCcpmNavigation();
		}
		if (view instanceof GanttView gantt && (ACTION_GANTT.equals(viewName)
				|| ACTION_TRACKING_GANTT.equals(viewName) || ACTION_TASK_SHEET.equals(viewName)
				|| ACTION_CCPM_MANAGEMENT.equals(viewName))) {
			if (gantt.isCcpmManagement() != ACTION_CCPM_MANAGEMENT.equals(viewName)
					&& !gantt.finishCcpmCellEdit()) return keepTopView(viewName);
			gantt.setTracking(ACTION_TRACKING_GANTT.equals(viewName));
			gantt.setCcpmManagement(ACTION_CCPM_MANAGEMENT.equals(viewName));
			gantt.setTaskSheet(ACTION_TASK_SHEET.equals(viewName) || ACTION_CCPM_MANAGEMENT.equals(viewName));
		}
		// Report is the only top workspace allowed to host the canonical Gantt below it.
		if (ACTION_REPORT_DETAIL_GANTT.equals(frame.lastBottomButton)
				&& (view != frame.reportView || !ACTION_REPORT.equals(viewName)))
			frame.deactivateBottomView();
		frame.showWaitCursor(true);
		if (frame.findDialog != null)
			frame.findDialog.setVisible(false);
		CommonSpreadSheet ss = frame.getTopSpreadSheet();
		if (ss != null)
			ss.removeSelectionNodeListener(frame);
		// A retained toolbar focus may not cause the Gantt interactor's
		// focus listener to run when a different top view (such as Timeline)
		// replaces the chart. Do not retire the shared Gantt/Tracking view.
		if (frame.activeTopView != view && frame.activeTopView instanceof GanttView previous
				&& previous.getGantt() != null && previous.getGantt().getInteractor() != null)
			previous.getGantt().getInteractor().cancelSplitMode();
		frame.deactivateTopView();
		frame.activeTopView = view;
		frame.mainView.setTop((Component)view);
		view.onActivate(true);
		ss = view.getSpreadSheet();
		if (view instanceof GanttView && ss != null) frame.bindTaskGuide(ss.getModel());
		if (ss != null)
			ss.addSelectionNodeListener(frame);
		if (frame.activeBottomView instanceof ResourceFormView form) {
			if (frame.supportsResourceForm())
				form.onActivate(true);
			else
				frame.deactivateBottomView();
		}
		if (frame.activeBottomView instanceof TaskFormView) {
			if (!frame.supportsTaskForm())
				frame.deactivateBottomView();
			else
				frame.refreshTaskFormSelection();
		}
		// The new upper view raises no selection event for a chart that stayed open below it.
		if (frame.activeBottomView instanceof ChartView chart)
			pushCurrentSelectionToBottomView(chart);

		frame.toggleMinWidth();
		frame.lastTopButton = viewName;
		frame.lowerPaneFocus.reset();
		frame.timelineFocus.reset();
		frame.refreshUndoButtons();
		frame.refreshStatusBarViews();
		frame.refreshStatusBarSelection();
		if (frame.ownsSharedViewControls()) {
			frame.menuManager.setActionSelected(viewName, true);
			frame.refreshSharedViewType();
			frame.getGraphicManager().setEnabledDocumentMenuActions(true);
			frame.getGraphicManager().updateRibbonContext(frame.getRibbonContextViewId());
		}
		frame.fireViewChanged();
		frame.showWaitCursor(false);
		return true;
//this doesn't have any effect		setFrameIcon(menuManager.getToolButtonFromId(viewName).getIcon());

	}

	/** The user stayed in the current upper view: puts its selector back and reports the refusal. */
	private boolean keepTopView(String refusedViewName) {
		if (frame.ownsSharedViewControls()) {
			frame.menuManager.setActionSelected(refusedViewName, false);
			frame.menuManager.setActionSelected(frame.getTopViewId(), true);
		}
		return false;
	}

	private GanttView reportDetailGantt() {
		GanttView view = frame.getGanttView();
		if (frame.activeTopView == view || frame.mainView.getTopComponent() == view)
			throw new IllegalStateException("Gantt is already the primary view");
		// Use the saved Standard presentation; opening a pane must not edit its profile.
		view.setTracking(false);
		view.setTaskSheet(false);
		return view;
	}

	/**
	 * Asks about an unconfirmed Task Form draft before any route hides the lower pane. On a refusal the pane,
	 * the draft and the selectors stay as they are, and the route must not continue.
	 */
	boolean mayHideBottomView() {
		TaskFormView form = draftedTaskForm();
		if (form == null)
			return true;
		if (frame.getGraphicManager().confirmTaskFormDiscard(form)) {
			form.discardDraft();
			return true;
		}
		if (frame.ownsSharedViewControls())
			frame.setBottomActionSelected(frame.lastBottomButton);
		return false;
	}

	/** Asks whether an unconfirmed Task Form draft may go with its document. The draft itself stays. */
	boolean mayCloseWithTaskFormDraft() {
		TaskFormView form = draftedTaskForm();
		return form == null || frame.getGraphicManager().confirmTaskFormDiscardOnDocumentClose(form);
	}

	/** Drops the draft but not the task shown, because the close can still be cancelled at the save prompt. */
	void resetTaskFormDraft() {
		TaskFormView form = draftedTaskForm();
		if (form != null)
			form.resetDraft();
	}

	/** Puts a draft back into the form of a rebuilt screen. As before, OK waits until the row of the draft is selected. */
	void restoreTaskFormDraft(String viewName, TaskFormView.Draft draft) {
		if (!(frame.activeBottomView instanceof TaskFormView open && viewName.equals(open.getViewName())))
			activateView(viewName);
		if (!(frame.activeBottomView instanceof TaskFormView form))
			return;
		SpreadSheet sheet = frame.getTopSpreadSheet();
		int row = sheet == null ? -1 : sheet.taskNodeToViewRow(draft.row());
		// The form follows the lead row, which a restored multiple selection does not remember.
		if (row >= 0 && sheet.isRowSelected(row))
			sheet.addRowSelectionInterval(row, row);
		form.restoreDraft(draft);
	}

	/** @return the open Task Form when it holds input that OK has not confirmed, otherwise null */
	TaskFormView draftedTaskForm() {
		return frame.activeBottomView instanceof TaskFormView form && form.hasDraft() ? form : null;
	}

	/** @return false when the user keeps the draft of the form that the new view would replace */
	boolean activateBottomView(BaseView view,String viewName) {
		if (view == null || ACTION_NO_SUB_WINDOW.equals(viewName))
			return deactivateBottomView();

		boolean sameView = frame.activeBottomView == view
				&& frame.mainView.getBottomComponent() == view
				&& viewName.equals(frame.lastBottomButton);
		if (sameView) {
			if (frame.ownsSharedViewControls())
				frame.setBottomActionSelected(viewName);
			return true;
		}
		if (frame.activeBottomView != view && !mayHideBottomView())
			return false;

		if (frame.activeBottomView != null && frame.activeBottomView != view) {
			frame.detachReportDetailGanttSelection();
			frame.activeBottomView.onActivate(false);
		}
		if (frame.mainView.getBottomComponent() != view) {
			frame.mainView.removeBottom();
			frame.mainView.setBottom((Component) view);
		}
		frame.activeBottomView = view;
		view.onActivate(true);
		frame.lastBottomButton = viewName;
		frame.lastBottomViewName = viewName;
		if (frame.ownsSharedViewControls())
			frame.setBottomActionSelected(viewName);
		frame.toggleMinWidth();
		frame.refreshUndoButtons();
		frame.refreshStatusBarViews();
		trackBottomPaneFocus(view instanceof ChartView || view instanceof TaskFormView);
		frame.fireViewChanged();
		if (ACTION_REPORT_DETAIL_GANTT.equals(viewName))
			frame.attachReportDetailGanttSelection(view.getSpreadSheet());

		if (view instanceof TaskFormView)
			frame.refreshTaskFormSelection();
		else if (view instanceof SelectionNodeListener selectionListener)
			pushCurrentSelectionToBottomView(selectionListener);
		return true;
	}

	private void pushCurrentSelectionToBottomView(SelectionNodeListener selectionListener) {
		if (selectionListener == null)
			return;
		CommonSpreadSheet topSpreadSheet = frame.getTopSpreadSheet();
		if (topSpreadSheet != null) {
			selectionListener.selectionChanged(new SelectionNodeEvent(
				topSpreadSheet,
				SelectionNodeEvent.SELECTION_CHANGED,
				topSpreadSheet.getSelectedNodes(),
				topSpreadSheet.getCurrentRowNode(),
				topSpreadSheet.getSpreadSheetCategory()));
			return;
		}
		if (frame.lastSelectionEvent != null)
			selectionListener.selectionChanged(frame.lastSelectionEvent);
	}

	/** @return false when the user keeps the draft of the open form, which then stays open */
	boolean deactivateBottomView() {
		if (!mayHideBottomView())
			return false;
		frame.detachReportDetailGanttSelection();
		if (frame.activeBottomView != null)
			frame.lastBottomViewName = frame.lastBottomButton;
		if (frame.activeBottomView != null)
			frame.activeBottomView.onActivate(false);
		if (frame.mainView.getBottomComponent() != null)
			frame.mainView.removeBottom();
		frame.lastBottomButton = ACTION_NO_SUB_WINDOW;
		frame.activeBottomView = null;
		if (frame.ownsSharedViewControls())
			frame.setBottomActionSelected(ACTION_NO_SUB_WINDOW);
		frame.toggleMinWidth();
		frame.refreshUndoButtons();
		frame.refreshStatusBarViews();
		trackBottomPaneFocus(false);
		frame.fireViewChanged();
		return true;
	}

	private void trackBottomPaneFocus(boolean contextualPane) {
		boolean remainsActive = frame.lowerPaneFocus.isActive() && contextualPane;
		frame.lowerPaneFocus.track(contextualPane);
		// Switching between tracked panes changes the view identity even if the
		// logical lower-pane focus flag did not change.
		if (remainsActive && frame.ownsSharedViewControls()) {
			frame.getGraphicManager().updateRibbonContext(frame.getRibbonContextViewId());
			frame.getGraphicManager().refreshNamedFilterRibbon();
		}
	}

	private BaseView getBottomViewForRestore(String restoreName) {
		return switch (restoreName) {
			case ACTION_REPORT_DETAIL_GANTT -> reportDetailGantt();
			case ACTION_HISTOGRAM -> frame.getHistogramView();
			case ACTION_CHARTS -> frame.getChartView();
			case ACTION_RESOURCE_USAGE -> frame.getResourceUsageView();
			case ACTION_RESOURCE_FORM -> resourceFormView();
			case ACTION_TASK_FORM -> taskFormView();
			case ACTION_TASK_DETAILS_FORM -> taskDetailsFormView();
			default -> frame.getTaskUsageView();
		};
	}

	/**
	 * Details restores the last bottom view only when it matches the kind of the top view, so a resource view
	 * never shows task usage. Histogram and Charts apply to both kinds; an unknown name falls back to compatible.
	 */
	private boolean isBottomViewNameCompatibleWithTop(String bottomViewName, boolean topIsResource) {
		if (ACTION_REPORT_DETAIL_GANTT.equals(bottomViewName))
			return frame.supportsReportDetailGantt();
		if (ACTION_HISTOGRAM.equals(bottomViewName) || ACTION_CHARTS.equals(bottomViewName))
			return true;
		if (ACTION_TASK_USAGE.equals(bottomViewName))
			return !topIsResource;
		if (ACTION_RESOURCE_USAGE.equals(bottomViewName))
			return topIsResource;
		if (ACTION_RESOURCE_FORM.equals(bottomViewName))
			return frame.supportsResourceForm();
		if (ACTION_TASK_FORM.equals(bottomViewName) || ACTION_TASK_DETAILS_FORM.equals(bottomViewName))
			return frame.supportsTaskForm();
		return true;
	}
}
