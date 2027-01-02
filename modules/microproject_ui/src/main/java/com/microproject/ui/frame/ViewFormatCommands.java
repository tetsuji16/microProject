/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;

import com.microproject.field.Field;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskPathAnalyzer;
import com.microproject.node.Node;
import com.microproject.ui.dialog.CalendarViewDialogBox;
import com.microproject.ui.dialog.CalendarViewSettings;
import com.microproject.ui.dialog.TeamPlannerDialogBox;
import com.microproject.ui.dialog.TeamPlannerViewSettings;
import com.microproject.ui.dialog.TimelineDialogBox;
import com.microproject.ui.dialog.TimelineViewSettings;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.view.chart.ResourceGraphSettings;
import com.microproject.ui.view.gantt.GanttBarColorScheme;
import com.microproject.ui.view.network.NetworkBoxAlignment;
import com.microproject.ui.view.network.NetworkDisplayOptions;
import com.microproject.ui.view.views.BaseView;
import com.microproject.ui.view.views.ChartView;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.PertView;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.util.Alert;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/**
 * The commands of the contextual Format tabs: Gantt chart, sheet, usage, Network Diagram, Calendar,
 * Timeline, Team Planner and Resource Graph. Each acts on the active view, then refreshes the ribbon.
 */
final class ViewFormatCommands {
	static final ResourceGraphSettings.GraphType[] RESOURCE_GRAPH_TYPES = ResourceGraphSettings.GraphType.values();
	static final String[] RESOURCE_GRAPH_TYPE_ACTIONS = {
		ACTION_RESOURCE_GRAPH_PEAK_UNITS, ACTION_RESOURCE_GRAPH_WORK, ACTION_RESOURCE_GRAPH_CUMULATIVE_WORK,
		ACTION_RESOURCE_GRAPH_OVERALLOCATION, ACTION_RESOURCE_GRAPH_PERCENT_ALLOCATION, ACTION_RESOURCE_GRAPH_REMAINING_AVAILABILITY,
		ACTION_RESOURCE_GRAPH_COST, ACTION_RESOURCE_GRAPH_CUMULATIVE_COST, ACTION_RESOURCE_GRAPH_WORK_AVAILABILITY,
		ACTION_RESOURCE_GRAPH_UNIT_AVAILABILITY };

	private final GraphicManager manager;

	ViewFormatCommands(GraphicManager manager) {
		this.manager = manager;
	}

	/** Adds every command of the contextual Format tabs. */
	void register() {
		// Gantt Chart Format contextual tab
		manager.actionsMap.addHandler(ACTION_GFMT_INSERT_COLUMN, sheetFormatAction(ACTION_GFMT_INSERT_COLUMN, view -> view.getSpreadSheet().insertColumnFromRibbon()));
		manager.actionsMap.addHandler(ACTION_GFMT_HIDE_COLUMN, sheetFormatAction(ACTION_GFMT_HIDE_COLUMN, view -> view.getSpreadSheet().hideColumnFromRibbon()));
		manager.actionsMap.addHandler(ACTION_GFMT_WRAP_TEXT, sheetFormatAction(ACTION_GFMT_WRAP_TEXT, view -> {
			var sheet = view.getSpreadSheet();
			sheet.toggleColumnCellWrap(sheet.getRibbonCellWrapField());
		}));
		manager.actionsMap.addHandler(ACTION_GFMT_FIELD_SETTINGS, sheetFormatAction(ACTION_GFMT_FIELD_SETTINGS, view -> view.getSpreadSheet().showFieldSettingsFromRibbon()));
		manager.actionsMap.addHandler(ACTION_GFMT_ALIGN_LEFT, sheetFormatAction(ACTION_GFMT_ALIGN_LEFT, view -> view.getSpreadSheet().setColumnAlignment(view.getSpreadSheet().getRibbonFieldIndex(), SpreadSheetFieldArray.ALIGN_LEFT)));
		manager.actionsMap.addHandler(ACTION_GFMT_ALIGN_CENTER, sheetFormatAction(ACTION_GFMT_ALIGN_CENTER, view -> view.getSpreadSheet().setColumnAlignment(view.getSpreadSheet().getRibbonFieldIndex(), SpreadSheetFieldArray.ALIGN_CENTER)));
		manager.actionsMap.addHandler(ACTION_GFMT_ALIGN_RIGHT, sheetFormatAction(ACTION_GFMT_ALIGN_RIGHT, view -> view.getSpreadSheet().setColumnAlignment(view.getSpreadSheet().getRibbonFieldIndex(), SpreadSheetFieldArray.ALIGN_RIGHT)));
		manager.actionsMap.addHandler(ACTION_GFMT_FORMAT_BAR, ganttFormatAction(ACTION_GFMT_FORMAT_BAR, GanttView::showFormatBarDialog));
		manager.actionsMap.addHandler(ACTION_GFMT_CRITICAL_TASKS, ganttFormatAction(ACTION_GFMT_CRITICAL_TASKS, view -> view.setCriticalTasksVisible(!view.isCriticalTasksVisible())));
		manager.actionsMap.addHandler(ACTION_GFMT_SLACK, ganttFormatAction(ACTION_GFMT_SLACK, view -> view.setSlackVisible(!view.isSlackVisible())));
		manager.actionsMap.addHandler(ACTION_GFMT_LATE_TASKS, ganttFormatAction(ACTION_GFMT_LATE_TASKS, view -> view.setLateTasksVisible(!view.isLateTasksVisible())));
		manager.actionsMap.addHandler(ACTION_GFMT_BASELINE, ganttFormatAction(ACTION_GFMT_BASELINE, view -> view.setBaselineVisible(!view.isBaselineVisible())));
		manager.actionsMap.addHandler(ACTION_GFMT_SLIPPAGE, ganttFormatAction(ACTION_GFMT_SLIPPAGE, view -> view.setSlippageVisible(!view.isSlippageVisible())));
		manager.actionsMap.addHandler(ACTION_TOGGLE_CCPM_BUFFERS, ganttFormatAction(ACTION_TOGGLE_CCPM_BUFFERS, view -> view.setCcpmBuffersVisible(!view.isCcpmBuffersVisible())));
		manager.actionsMap.addHandler(ACTION_GFMT_OUTLINE_NUMBERS, sheetFormatAction(ACTION_GFMT_OUTLINE_NUMBERS, view -> view.setOutlineNumbersVisible(!view.isOutlineNumbersVisible())));
		manager.actionsMap.addHandler(ACTION_GFMT_SUMMARY_TASKS, summaryTasksAction());
		manager.actionsMap.addHandler(ACTION_GFMT_PROJECT_SUMMARY_TASK, projectSummaryTaskAction());
		registerNetworkCalendarFormatActions();
		registerTimelineTeamPlannerFormatActions();
		registerResourceGraphFormatActions();
		manager.actionsMap.addHandler(ACTION_REPORT_TABLE_BANDED_ROWS, viewCommand(ACTION_REPORT_TABLE_BANDED_ROWS,
			manager::getActiveNamedTableReport, com.microproject.ui.report.ReportView::toggleSelectedTableBandedRows, view -> { }));
		manager.actionsMap.addHandler(ACTION_NETWORK_LAYOUT_NOW, new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeToggleRoute(ACTION_NETWORK_LAYOUT_NOW)) return;
				if (manager.getActiveNetworkView() != null) manager.getActiveNetworkView().layoutNow();
			}
		});
		manager.actionsMap.addHandler(ACTION_NETWORK_ALIGN_LEFT, networkToggle(ACTION_NETWORK_ALIGN_LEFT, view -> view.alignSelectedBoxes(NetworkBoxAlignment.LEFT)));
		manager.actionsMap.addHandler(ACTION_NETWORK_ALIGN_MIDDLE, networkToggle(ACTION_NETWORK_ALIGN_MIDDLE, view -> view.alignSelectedBoxes(NetworkBoxAlignment.MIDDLE)));
		manager.actionsMap.addHandler(ACTION_NETWORK_ALIGN_RIGHT, networkToggle(ACTION_NETWORK_ALIGN_RIGHT, view -> view.alignSelectedBoxes(NetworkBoxAlignment.RIGHT)));
		manager.actionsMap.addHandler(ACTION_NETWORK_ALIGN_TOP, networkToggle(ACTION_NETWORK_ALIGN_TOP, view -> view.alignSelectedBoxes(NetworkBoxAlignment.TOP)));
		manager.actionsMap.addHandler(ACTION_NETWORK_ALIGN_BOTTOM, networkToggle(ACTION_NETWORK_ALIGN_BOTTOM, view -> view.alignSelectedBoxes(NetworkBoxAlignment.BOTTOM)));
		manager.actionsMap.addHandler(ACTION_NETWORK_ALIGN_CENTER, networkToggle(ACTION_NETWORK_ALIGN_CENTER, view -> view.alignSelectedBoxes(NetworkBoxAlignment.CENTER)));
		manager.actionsMap.addHandler(ACTION_GFMT_PATH_PREDECESSORS, ganttFormatAction(ACTION_GFMT_PATH_PREDECESSORS, view -> view.setTaskPathKind(TaskPathAnalyzer.Kind.PREDECESSORS)));
		manager.actionsMap.addHandler(ACTION_GFMT_PATH_DRIVING_PREDECESSORS, ganttFormatAction(ACTION_GFMT_PATH_DRIVING_PREDECESSORS, view -> view.setTaskPathKind(TaskPathAnalyzer.Kind.DRIVING_PREDECESSORS)));
		manager.actionsMap.addHandler(ACTION_GFMT_PATH_SUCCESSORS, ganttFormatAction(ACTION_GFMT_PATH_SUCCESSORS, view -> view.setTaskPathKind(TaskPathAnalyzer.Kind.SUCCESSORS)));
		manager.actionsMap.addHandler(ACTION_GFMT_PATH_DRIVEN_SUCCESSORS, ganttFormatAction(ACTION_GFMT_PATH_DRIVEN_SUCCESSORS, view -> view.setTaskPathKind(TaskPathAnalyzer.Kind.DRIVEN_SUCCESSORS)));
		manager.actionsMap.addHandler(ACTION_GFMT_PATH_REMOVE, ganttFormatAction(ACTION_GFMT_PATH_REMOVE, view -> view.setTaskPathKind(null)));
		manager.actionsMap.addHandler(ACTION_GFMT_STYLE_DEFAULT, ganttFormatAction(ACTION_GFMT_STYLE_DEFAULT, view -> view.setBarColorScheme(GanttBarColorScheme.DEFAULT)));
		manager.actionsMap.addHandler(ACTION_GFMT_STYLE_BLUE, ganttFormatAction(ACTION_GFMT_STYLE_BLUE, view -> view.setBarColorScheme(GanttBarColorScheme.BLUE)));
		manager.actionsMap.addHandler(ACTION_GFMT_STYLE_GREEN, ganttFormatAction(ACTION_GFMT_STYLE_GREEN, view -> view.setBarColorScheme(GanttBarColorScheme.GREEN)));
		manager.actionsMap.addHandler(ACTION_GFMT_STYLE_ORANGE, ganttFormatAction(ACTION_GFMT_STYLE_ORANGE, view -> view.setBarColorScheme(GanttBarColorScheme.ORANGE)));
		manager.actionsMap.addHandler(ACTION_GFMT_STYLE_PURPLE, ganttFormatAction(ACTION_GFMT_STYLE_PURPLE, view -> view.setBarColorScheme(GanttBarColorScheme.PURPLE)));
		manager.actionsMap.addHandler(ACTION_GFMT_STYLE_GRAY, ganttFormatAction(ACTION_GFMT_STYLE_GRAY, view -> view.setBarColorScheme(GanttBarColorScheme.GRAY)));
		// Usage Format tabs: detail rows of the usage grid
		manager.actionsMap.addHandler(ACTION_USAGE_DETAIL_WORK, usageDetailAction(ACTION_USAGE_DETAIL_WORK, "Field.work"));
		manager.actionsMap.addHandler(ACTION_USAGE_DETAIL_ACTUAL_WORK, usageDetailAction(ACTION_USAGE_DETAIL_ACTUAL_WORK, "Field.actualWork"));
		manager.actionsMap.addHandler(ACTION_USAGE_DETAIL_BASELINE_WORK, usageDetailAction(ACTION_USAGE_DETAIL_BASELINE_WORK, "Field.baselineWork"));
		manager.actionsMap.addHandler(ACTION_USAGE_DETAIL_CUMULATIVE_WORK, usageDetailAction(ACTION_USAGE_DETAIL_CUMULATIVE_WORK, "Field.cumulativeWork"));
		manager.actionsMap.addHandler(ACTION_USAGE_DETAIL_OVERALLOCATION, usageDetailAction(ACTION_USAGE_DETAIL_OVERALLOCATION, "Field.overallocation"));
		manager.actionsMap.addHandler(ACTION_USAGE_DETAIL_REMAINING_AVAILABILITY, usageDetailAction(ACTION_USAGE_DETAIL_REMAINING_AVAILABILITY, "Field.remainingAvailability"));
		manager.actionsMap.addHandler(ACTION_USAGE_DETAIL_COST, usageDetailAction(ACTION_USAGE_DETAIL_COST, "Field.cost"));
		manager.actionsMap.addHandler(ACTION_USAGE_DETAIL_ACTUAL_COST, usageDetailAction(ACTION_USAGE_DETAIL_ACTUAL_COST, "Field.actualCost"));
		manager.actionsMap.addHandler(ACTION_USAGE_DETAILS_ADD, new UsageDetailsAddAction());
	}

	/** Adapter of one Gantt Chart Format command: acts on the active Gantt view, then refreshes the ribbon state. */
	private MenuActionsMap.DocumentMenuAction ganttFormatAction(String actionId, Consumer<GanttView> body) {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeToggleRoute(actionId)) return;
				GanttView view = manager.getActiveGanttView();
				if (view == null) return;
				body.accept(view);
				manager.syncGanttViewRibbonState();
			}
		};
	}

	/** Adapter of one sheet Format command (Columns, Show/Hide): acts on the active spreadsheet-based view. */
	private MenuActionsMap.DocumentMenuAction sheetFormatAction(String actionId, Consumer<BaseView> body) {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeToggleRoute(actionId)) return;
				BaseView view = manager.getActiveSheetView();
				if (view == null) return;
				body.accept(view);
				manager.syncGanttViewRibbonState();
			}
		};
	}

	/** Summary Tasks toggle: acts on the active spreadsheet-based view, or on the Network Diagram. */
	private MenuActionsMap.DocumentMenuAction summaryTasksAction() {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeToggleRoute(ACTION_GFMT_SUMMARY_TASKS)) return;
				BaseView view = manager.getActiveSummaryTasksView();
				if (view == null) return;
				view.setSummaryTasksVisible(!view.isSummaryTasksVisible());
				manager.syncGanttViewRibbonState();
			}
		};
	}

	/** Project Summary Task toggle: acts on the active Gantt Chart, Task Sheet or Task Usage view. */
	private MenuActionsMap.DocumentMenuAction projectSummaryTaskAction() {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeToggleRoute(ACTION_GFMT_PROJECT_SUMMARY_TASK)) return;
				BaseView view = manager.getActiveSheetView();
				if (view == null || !view.supportsProjectSummaryTaskToggle()) return;
				view.setProjectSummaryTaskVisible(!view.isProjectSummaryTaskVisible());
				if (view instanceof GanttView ganttView) ganttView.storeProjectSummaryTaskVisibility();
				else if (view instanceof UsageDetailView usageView) usageView.storeProjectSummaryTaskVisibility();
				manager.syncGanttViewRibbonState();
			}
		};
	}

	/** Adapter of one usage Details toggle: shows or hides one detail row of the active usage view. */
	private MenuActionsMap.DocumentMenuAction usageDetailAction(String actionId, String fieldId) {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeToggleRoute(actionId)) return;
				UsageDetailView view = manager.getActiveUsageView();
				if (view == null) return;
				view.toggleDetailField(fieldId);
				manager.syncGanttViewRibbonState();
			}
		};
	}

	/** Add Details: picks further detail rows (those not shown yet) for the active usage view. */
	private final class UsageDetailsAddAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeChooserRoute(ACTION_USAGE_DETAILS_ADD)) return;
			UsageDetailView view = manager.getActiveUsageView();
			if (view == null || GraphicsEnvironment.isHeadless()) return;
			List<Field> available = view.getAvailableDetailFields();
			if (available.isEmpty()) return;
			JList<Field> list = new JList<>(available.toArray(new Field[0]));
			int choice = PopupDialogSupport.showConfirmDialog(manager.getFrame(), new JScrollPane(list),
					manager.getMenuManager().getString("RibbonUsageDetailsAdd.text"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION);
			if (choice == JOptionPane.OK_OPTION) {
				view.addDetailFields(list.getSelectedValuesList());
				manager.syncGanttViewRibbonState();
			}
		}
	}

	/** A toggle of the Network Diagram Format tab, acting on the active Network view. */
	private MenuActionsMap.DocumentMenuAction networkToggle(String actionId, Consumer<PertView> toggle) {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeToggleRoute(actionId)) return;
				PertView view = manager.getActiveNetworkView();
				if (view == null) return;
				toggle.accept(view);
				manager.syncGanttViewRibbonState();
			}
		};
	}

	/** A dialog command of the Network Diagram Format tab: shows the panel and applies it on OK. */
	private MenuActionsMap.DocumentMenuAction networkDialog(String actionId, String titleKey,
			Function<PertView, NetworkCalendarFormatDialogs.OptionPanel> panelFactory, Consumer<PertView> afterApply) {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeChooserRoute(actionId)) return;
				PertView view = manager.getActiveNetworkView();
				if (view == null) return;
				NetworkCalendarFormatDialogs.OptionPanel panel = panelFactory.apply(view);
				if (!manager.confirmNetworkFormatOptions(panel, titleKey)) return;
				panel.apply();
				afterApply.accept(view);
				manager.syncGanttViewRibbonState();
			}
		};
	}

	/** The box kinds of the tasks selected in the Network Diagram; every kind when nothing is selected. */
	private List<NetworkDisplayOptions.BoxType> selectedBoxTypes() {
		Set<NetworkDisplayOptions.BoxType> types = new TreeSet<>();
		DocumentFrame frame = manager.getCurrentFrame();
		if (frame != null)
			for (Object node : frame.getSelectedTaskNodes(false, false))
				if (node instanceof Node selected)
					types.add(NetworkDisplayOptions.boxType(selected.getImpl()));
		return types.isEmpty()
			? List.of(NetworkDisplayOptions.BoxType.values())
			: new ArrayList<>(types);
	}

	/** A command or toggle of the Calendar Format tab, acting on the active Calendar view. */
	private MenuActionsMap.DocumentMenuAction calendarCommand(String actionId, boolean toggle,
			Consumer<CalendarViewDialogBox> run) {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeToggleRoute(actionId)) return;
				CalendarViewDialogBox calendar = manager.getActiveCalendarDialog();
				if (calendar == null) return;
				run.accept(calendar);
				manager.syncGanttViewRibbonState();
			}
		};
	}

	private void registerNetworkCalendarFormatActions() {
		Function<String, String> text = manager::formatText;
		manager.actionsMap.addHandler(ACTION_NETWORK_BOX_COLLAPSED, networkToggle(ACTION_NETWORK_BOX_COLLAPSED,
			view -> view.setCollapsedBoxes(!view.getDisplayOptions().isCollapsed())));
		manager.actionsMap.addHandler(ACTION_NETWORK_LINK_LABELS, networkToggle(ACTION_NETWORK_LINK_LABELS,
			view -> view.setLinkLabels(!view.getDisplayOptions().isLinkLabels())));
		manager.actionsMap.addHandler(ACTION_NETWORK_STRAIGHT_LINKS, networkToggle(ACTION_NETWORK_STRAIGHT_LINKS,
			view -> view.setStraightLinks(!view.getDisplayOptions().isStraightLinks())));
		manager.actionsMap.addHandler(ACTION_NETWORK_PROGRESS_MARKS, networkToggle(ACTION_NETWORK_PROGRESS_MARKS,
			view -> view.setProgressMarks(!view.getDisplayOptions().isProgressMarks())));
		manager.actionsMap.addHandler(ACTION_NETWORK_BOX_STYLES, networkDialog(ACTION_NETWORK_BOX_STYLES, "RibbonNetworkBoxStyles.text",
			view -> NetworkCalendarFormatDialogs.boxStyles(view.getDisplayOptions(), List.of(NetworkDisplayOptions.BoxType.values()), text),
			PertView::repaintDiagram));
		manager.actionsMap.addHandler(ACTION_NETWORK_BOX_FORMAT, networkDialog(ACTION_NETWORK_BOX_FORMAT, "RibbonNetworkBoxFormat.text",
			view -> NetworkCalendarFormatDialogs.boxStyles(view.getDisplayOptions(), selectedBoxTypes(), text),
			PertView::repaintDiagram));
		manager.actionsMap.addHandler(ACTION_NETWORK_LAYOUT_OPTIONS, networkDialog(ACTION_NETWORK_LAYOUT_OPTIONS, "RibbonNetworkLayout.text",
			view -> NetworkCalendarFormatDialogs.networkLayout(new NetworkCalendarFormatDialogs.NetworkLayoutChoice(
				view.getDisplayOptions().isStraightLinks(), view.getDisplayOptions().getBoxSpacing(), view.isSummaryTasksVisible()), text,
				choice -> view.applyLayoutChoice(choice.straight(), choice.spacing(), choice.summaryTasks())),
			PertView::refreshLayout));
		manager.actionsMap.addHandler(ACTION_CALENDAR_TEXT_STYLES, calendarDialog(ACTION_CALENDAR_TEXT_STYLES, "RibbonCalendarTextStyles.text",
			settings -> NetworkCalendarFormatDialogs.calendarTextStyles(settings, text)));
		manager.actionsMap.addHandler(ACTION_CALENDAR_BAR_STYLES, calendarDialog(ACTION_CALENDAR_BAR_STYLES, "RibbonCalendarBarStyles.text",
			settings -> NetworkCalendarFormatDialogs.calendarBarStyles(settings, text)));
		manager.actionsMap.addHandler(ACTION_CALENDAR_LAYOUT_OPTIONS, calendarDialog(ACTION_CALENDAR_LAYOUT_OPTIONS, "RibbonCalendarLayout.text",
			settings -> NetworkCalendarFormatDialogs.calendarLayout(settings, text)));
		manager.actionsMap.addHandler(ACTION_CALENDAR_LAYOUT_NOW, calendarCommand(ACTION_CALENDAR_LAYOUT_NOW, false,
			CalendarViewDialogBox::layoutNow));
		manager.actionsMap.addHandler(ACTION_CALENDAR_BEST_FIT, calendarCommand(ACTION_CALENDAR_BEST_FIT, false,
			CalendarViewDialogBox::weekHeightBestFit));
		manager.actionsMap.addHandler(ACTION_CALENDAR_TASK_LIST, calendarCommand(ACTION_CALENDAR_TASK_LIST, true, calendar -> {
			calendar.getSettings().setTaskListVisible(!calendar.getSettings().isTaskListVisible());
			calendar.settingsChanged();
		}));
	}

	/** A command or toggle of a view-specific Format tab, acting on that view's active dialog. */
	private <D> MenuActionsMap.DocumentMenuAction viewCommand(String actionId, Supplier<D> active,
			Consumer<D> run, Consumer<D> after) {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeToggleRoute(actionId)) return;
				D dialog = active.get();
				if (dialog == null) return;
				run.accept(dialog);
				after.accept(dialog);
				manager.syncGanttViewRibbonState();
			}
		};
	}

	/** Resource Graph Format tab: the Graph options, Values, Previous/Next Resource and the three format dialogs. */
	private void registerResourceGraphFormatActions() {
		Function<String, String> text = manager::formatText;
		Supplier<ChartView> graph = manager::getActiveResourceGraphView;
		Consumer<ChartView> refresh = ChartView::resourceGraphSettingsChanged;
		Consumer<ChartView> none = view -> { };
		manager.actionsMap.addHandler(ACTION_RESOURCE_GRAPH_TEXT_STYLES, viewDialog(ACTION_RESOURCE_GRAPH_TEXT_STYLES, graph, "ResourceGraph.title.textStyles",
			view -> ResourceGraphFormatDialogs.textStyle(view.getResourceGraphSettings(), text), refresh));
		manager.actionsMap.addHandler(ACTION_RESOURCE_GRAPH_GRIDLINES, viewDialog(ACTION_RESOURCE_GRAPH_GRIDLINES, graph, "ResourceGraph.title.gridlines",
			view -> ResourceGraphFormatDialogs.gridlines(view.getResourceGraphSettings(), text), refresh));
		manager.actionsMap.addHandler(ACTION_RESOURCE_GRAPH_BAR_STYLES, viewDialog(ACTION_RESOURCE_GRAPH_BAR_STYLES, graph, "ResourceGraph.title.barStyles",
			view -> ResourceGraphFormatDialogs.barStyles(view.getResourceGraphSettings(), text), refresh));
		for (int i = 0; i < RESOURCE_GRAPH_TYPES.length; i++) {
			ResourceGraphSettings.GraphType type = RESOURCE_GRAPH_TYPES[i];
			String action = RESOURCE_GRAPH_TYPE_ACTIONS[i];
			manager.actionsMap.addHandler(action, viewCommand(action, graph, view -> view.getResourceGraphSettings().setGraphType(type), refresh));
		}
		manager.actionsMap.addHandler(ACTION_RESOURCE_GRAPH_SHOW_VALUES, viewCommand(ACTION_RESOURCE_GRAPH_SHOW_VALUES, graph,
			view -> view.getResourceGraphSettings().setShowValues(!view.getResourceGraphSettings().isShowValues()), refresh));
		manager.actionsMap.addHandler(ACTION_RESOURCE_GRAPH_PREVIOUS_RESOURCE, viewCommand(ACTION_RESOURCE_GRAPH_PREVIOUS_RESOURCE, graph,
			view -> view.selectAdjacentResource(-1), none));
		manager.actionsMap.addHandler(ACTION_RESOURCE_GRAPH_NEXT_RESOURCE, viewCommand(ACTION_RESOURCE_GRAPH_NEXT_RESOURCE, graph,
			view -> view.selectAdjacentResource(1), none));
	}

	private void registerTimelineTeamPlannerFormatActions() {
		Function<String, String> text = manager::formatText;
		Supplier<TimelineDialogBox> timeline = manager::getActiveTimelineDialog;
		Consumer<TimelineDialogBox> refresh = TimelineDialogBox::settingsChanged;
		Consumer<TimelineDialogBox> none = dialog -> { };
		manager.actionsMap.addHandler(ACTION_TIMELINE_TEXT_STYLES, viewDialog(ACTION_TIMELINE_TEXT_STYLES, timeline, "RibbonTimelineTextStyles.text",
			dialog -> TimelineTeamPlannerFormatDialogs.timelineTextStyles(dialog.getSettings(), text), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_SET_DATE_RANGE, viewDialog(ACTION_TIMELINE_SET_DATE_RANGE, timeline, "RibbonTimelineDateRange.text",
			dialog -> {
				if (!dialog.canEditSelectedBar()) return null;
				int bar=dialog.selectedBar();
				return TimelineTeamPlannerFormatDialogs.barDateRange(dialog.getSettings().barRangeOverride(bar),
					dialog.getSettings().getInheritedBarRange(),dialog.axisRange(bar),
					range -> { if (timeline.get() == dialog) dialog.changeSelectedBarRange(bar,range); },text);
			}, refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_VIEW_TEXT_LINE_HEIGHT, viewDialog(ACTION_TIMELINE_VIEW_TEXT_LINE_HEIGHT, timeline, "RibbonTimelineTextLines.text",
			dialog -> TimelineTeamPlannerFormatDialogs.textLines(dialog.getSettings().getTextLines(),
				TimelineViewSettings.MIN_TEXT_LINES, TimelineViewSettings.MAX_TEXT_LINES,
				dialog.getSettings()::setTextLines, text), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_ADD_EXISTING_TASKS, viewDialog(ACTION_TIMELINE_ADD_EXISTING_TASKS, timeline, "RibbonTimelineAddExisting.text",
			dialog -> TimelineTeamPlannerFormatDialogs.existingTasks(
				dialog.allTasks().stream().filter(task -> !task.isDisplayOnTimeline()).toList(),
				chosen -> dialog.displayTasks(chosen, true), text), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_SHOW_TASK_DATES, viewCommand(ACTION_TIMELINE_SHOW_TASK_DATES, timeline,
			dialog -> dialog.getSettings().setShowTaskDates(!dialog.getSettings().isShowTaskDates()), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_SHOW_TODAY, viewCommand(ACTION_TIMELINE_SHOW_TODAY, timeline,
			dialog -> dialog.getSettings().setShowToday(!dialog.getSettings().isShowToday()), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_SHOW_TIMESCALE, viewCommand(ACTION_TIMELINE_SHOW_TIMESCALE, timeline,
			dialog -> dialog.getSettings().setShowTimescale(!dialog.getSettings().isShowTimescale()), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_SHOW_TASK_PROGRESS, viewCommand(ACTION_TIMELINE_SHOW_TASK_PROGRESS, timeline,
			dialog -> dialog.getSettings().setShowProgress(!dialog.getSettings().isShowProgress()), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_VIEW_EXPAND, viewCommand(ACTION_TIMELINE_VIEW_EXPAND, timeline,
			dialog -> dialog.getSettings().setExpanded(!dialog.getSettings().isExpanded()), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_BAR_SET_LABEL, viewCommand(ACTION_TIMELINE_BAR_SET_LABEL, timeline,
			dialog -> dialog.getSettings().setBarLabels(!dialog.getSettings().isBarLabels()), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_VIEW_OVERLAPPED_TASKS_SHOW, viewCommand(ACTION_TIMELINE_VIEW_OVERLAPPED_TASKS_SHOW, timeline,
			dialog -> dialog.getSettings().setShowOverlapped(!dialog.getSettings().isShowOverlapped()), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_VIEW_PAN_AND_ZOOM_SHOW, viewCommand(ACTION_TIMELINE_VIEW_PAN_AND_ZOOM_SHOW, timeline,
			dialog -> dialog.getSettings().setShowPanZoom(!dialog.getSettings().isShowPanZoom()), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_INSERT_BAR, viewCommand(ACTION_TIMELINE_INSERT_BAR, timeline,
			dialog -> dialog.insertBar(), refresh));
		manager.actionsMap.addHandler(ACTION_TIMELINE_INSERT_TASK, viewCommand(ACTION_TIMELINE_INSERT_TASK, timeline,
			dialog -> dialog.insertNewTask(false, false), none));
		manager.actionsMap.addHandler(ACTION_TIMELINE_INSERT_CALLOUT, viewCommand(ACTION_TIMELINE_INSERT_CALLOUT, timeline,
			dialog -> dialog.insertNewTask(false, true), none));
		manager.actionsMap.addHandler(ACTION_TIMELINE_INSERT_MILESTONE, viewCommand(ACTION_TIMELINE_INSERT_MILESTONE, timeline,
			dialog -> dialog.insertNewTask(true, false), none));
		manager.actionsMap.addHandler(ACTION_TIMELINE_DISPLAY_ON_TIMELINE, viewCommand(ACTION_TIMELINE_DISPLAY_ON_TIMELINE, timeline,
			dialog -> dialog.displayTasks(dialog.getSelectedTasks(), !allDisplayedOnTimeline(dialog)), none));
		manager.actionsMap.addHandler(ACTION_TIMELINE_DISPLAY_AS_CALLOUT, viewCommand(ACTION_TIMELINE_DISPLAY_AS_CALLOUT, timeline,
			dialog -> dialog.setCallouts(dialog.getSelectedTasks(), !allCallouts(dialog)), none));
		manager.actionsMap.addHandler(ACTION_TIMELINE_REMOVE_TASK, viewCommand(ACTION_TIMELINE_REMOVE_TASK, timeline,
			dialog -> dialog.displayTasks(dialog.getSelectedTasks(), false), none));
		manager.actionsMap.addHandler(ACTION_TIMELINE_COPY_FOR_EMAIL, viewCommand(ACTION_TIMELINE_COPY_FOR_EMAIL, timeline,
			dialog -> dialog.copyPicture(TimelineDialogBox.PictureSize.EMAIL), none));
		manager.actionsMap.addHandler(ACTION_TIMELINE_COPY_FOR_PRESENTATION, viewCommand(ACTION_TIMELINE_COPY_FOR_PRESENTATION, timeline,
			dialog -> dialog.copyPicture(TimelineDialogBox.PictureSize.PRESENTATION), none));
		manager.actionsMap.addHandler(ACTION_TIMELINE_COPY_FULL_SIZE, viewCommand(ACTION_TIMELINE_COPY_FULL_SIZE, timeline,
			dialog -> dialog.copyPicture(TimelineDialogBox.PictureSize.FULL), none));

		Supplier<TeamPlannerDialogBox> planner = manager::getActiveTeamPlannerDialog;
		Consumer<TeamPlannerDialogBox> plannerRefresh = TeamPlannerDialogBox::settingsChanged;
		String[] outlineActions = { ACTION_TEAM_PLANNER_OUTLINE_SHOW_ALL, ACTION_TEAM_PLANNER_OUTLINE_LEVEL1, ACTION_TEAM_PLANNER_OUTLINE_LEVEL2,
			ACTION_TEAM_PLANNER_OUTLINE_LEVEL3, ACTION_TEAM_PLANNER_OUTLINE_LEVEL4, ACTION_TEAM_PLANNER_OUTLINE_LEVEL5,
			ACTION_TEAM_PLANNER_OUTLINE_LEVEL6, ACTION_TEAM_PLANNER_OUTLINE_LEVEL7, ACTION_TEAM_PLANNER_OUTLINE_LEVEL8,
			ACTION_TEAM_PLANNER_OUTLINE_LEVEL9 };
		for (int level = 0; level < outlineActions.length; level++) {
			int outlineLevel = level;
			manager.actionsMap.addHandler(outlineActions[level], viewCommand(outlineActions[level], planner,
				dialog -> dialog.getSettings().setOutlineLevel(outlineLevel), plannerRefresh));
		}
		manager.actionsMap.addHandler(ACTION_TEAM_PLANNER_GRIDLINES, viewCommand(ACTION_TEAM_PLANNER_GRIDLINES, planner,
			dialog -> dialog.getSettings().setGridlines(!dialog.getSettings().isGridlines()), plannerRefresh));
		manager.actionsMap.addHandler(ACTION_TEAM_PLANNER_TEXT_STYLES, viewDialog(ACTION_TEAM_PLANNER_TEXT_STYLES, planner, "RibbonTeamPlannerTextStyles.text",
			dialog -> TimelineTeamPlannerFormatDialogs.textStyle(dialog.getSettings().getTextStyle(), dialog.getSettings()::setTextStyle, text), plannerRefresh));
		manager.actionsMap.addHandler(ACTION_TEAM_PLANNER_TEXT_LINES, viewDialog(ACTION_TEAM_PLANNER_TEXT_LINES, planner, "RibbonTeamPlannerTextLines.text",
			dialog -> TimelineTeamPlannerFormatDialogs.textLines(dialog.getSettings().getTextLines(),
				TeamPlannerViewSettings.MIN_TEXT_LINES, TeamPlannerViewSettings.MAX_TEXT_LINES,
				dialog.getSettings()::setTextLines, text), plannerRefresh));
		manager.actionsMap.addHandler(ACTION_TEAM_PLANNER_SELECTED_FILL, viewDialog(ACTION_TEAM_PLANNER_SELECTED_FILL, planner, "RibbonTeamPlannerSelectedFill.text",
			dialog -> {
				List<Task> selected = dialog.getSelectedTasks();
				Integer current = selected.isEmpty() ? null : dialog.getSettings().getTaskFill(selected.get(0).getUniqueId());
				return TimelineTeamPlannerFormatDialogs.color(manager.formatText("RibbonTeamPlannerSelectedFill.text"), current,
					rgb -> selected.forEach(task -> dialog.getSettings().setTaskFill(task.getUniqueId(), rgb)), text);
			}, plannerRefresh));
		manager.actionsMap.addHandler(ACTION_TEAM_PLANNER_SELECTED_BORDER, viewDialog(ACTION_TEAM_PLANNER_SELECTED_BORDER, planner, "RibbonTeamPlannerSelectedBorder.text",
			dialog -> {
				List<Task> selected = dialog.getSelectedTasks();
				Integer current = selected.isEmpty() ? null : dialog.getSettings().getTaskBorder(selected.get(0).getUniqueId());
				return TimelineTeamPlannerFormatDialogs.color(manager.formatText("RibbonTeamPlannerSelectedBorder.text"), current,
					rgb -> selected.forEach(task -> dialog.getSettings().setTaskBorder(task.getUniqueId(), rgb)), text);
			}, plannerRefresh));
		registerTeamPlannerCategory("Auto", TeamPlannerViewSettings.Category.AUTO,
			ACTION_TEAM_PLANNER_AUTO_BORDER, ACTION_TEAM_PLANNER_AUTO_FILL, ACTION_TEAM_PLANNER_AUTO_RESET);
		registerTeamPlannerCategory("Manual", TeamPlannerViewSettings.Category.MANUAL,
			ACTION_TEAM_PLANNER_MANUAL_BORDER, ACTION_TEAM_PLANNER_MANUAL_FILL, ACTION_TEAM_PLANNER_MANUAL_RESET);
		registerTeamPlannerCategory("Actual", TeamPlannerViewSettings.Category.ACTUAL,
			ACTION_TEAM_PLANNER_ACTUAL_BORDER, ACTION_TEAM_PLANNER_ACTUAL_FILL, ACTION_TEAM_PLANNER_ACTUAL_RESET);
		registerTeamPlannerCategory("External", TeamPlannerViewSettings.Category.EXTERNAL,
			ACTION_TEAM_PLANNER_EXTERNAL_BORDER, ACTION_TEAM_PLANNER_EXTERNAL_FILL, ACTION_TEAM_PLANNER_EXTERNAL_RESET);
		registerTeamPlannerCategory("Late", TeamPlannerViewSettings.Category.LATE,
			ACTION_TEAM_PLANNER_LATE_BORDER, ACTION_TEAM_PLANNER_LATE_FILL, ACTION_TEAM_PLANNER_LATE_RESET);
		manager.actionsMap.addHandler(ACTION_TEAM_PLANNER_PREVENT_OVERALLOCATION, viewCommand(ACTION_TEAM_PLANNER_PREVENT_OVERALLOCATION, planner,
			dialog -> dialog.getSettings().setPreventOverallocation(!dialog.getSettings().isPreventOverallocation()), plannerRefresh));
		manager.actionsMap.addHandler(ACTION_TEAM_PLANNER_EXPAND_ROWS, viewCommand(ACTION_TEAM_PLANNER_EXPAND_ROWS, planner,
			dialog -> dialog.getSettings().setExpandRows(!dialog.getSettings().isExpandRows()), plannerRefresh));
		manager.actionsMap.addHandler(ACTION_TEAM_PLANNER_UNASSIGNED_TASKS_SHOW, viewCommand(ACTION_TEAM_PLANNER_UNASSIGNED_TASKS_SHOW, planner,
			dialog -> dialog.getSettings().setShowUnassigned(!dialog.getSettings().isShowUnassigned()), plannerRefresh));
		manager.actionsMap.addHandler(ACTION_TEAM_PLANNER_UNSCHEDULED_TASKS_SHOW, viewCommand(ACTION_TEAM_PLANNER_UNSCHEDULED_TASKS_SHOW, planner,
			dialog -> dialog.getSettings().setShowUnscheduled(!dialog.getSettings().isShowUnscheduled()), plannerRefresh));
	}

	static boolean allDisplayedOnTimeline(TimelineDialogBox dialog) {
		List<Task> selected = dialog.getSelectedTasks();
		return !selected.isEmpty() && selected.stream().allMatch(Task::isDisplayOnTimeline);
	}

	static boolean allCallouts(TimelineDialogBox dialog) {
		List<Task> selected = dialog.getSelectedTasks();
		return !selected.isEmpty() && selected.stream().allMatch(task -> dialog.getSettings().isCallout(task.getUniqueId()));
	}

	private MenuActionsMap.DocumentMenuAction calendarDialog(String actionId, String titleKey,
			Function<CalendarViewSettings, NetworkCalendarFormatDialogs.OptionPanel> panelFactory) {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeChooserRoute(actionId)) return;
				CalendarViewDialogBox calendar = manager.getActiveCalendarDialog();
				if (calendar == null || GraphicsEnvironment.isHeadless()) return;
				NetworkCalendarFormatDialogs.OptionPanel panel = panelFactory.apply(calendar.getSettings());
				int answer = PopupDialogSupport.showConfirmDialog(manager.getFrame(), panel, manager.formatText(titleKey),
					JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION);
				if (answer != JOptionPane.OK_OPTION) return;
				panel.apply();
				calendar.settingsChanged();
				manager.syncGanttViewRibbonState();
			}
		};
	}

	/** A dialog command of a view-specific Format tab: shows the panel and applies it on OK. */
	private <D> MenuActionsMap.DocumentMenuAction viewDialog(String actionId, Supplier<D> active, String titleKey,
			Function<D, NetworkCalendarFormatDialogs.OptionPanel> panelFactory, Consumer<D> after) {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (!manager.beforeChooserRoute(actionId)) return;
				D dialog = active.get();
				if (dialog == null || GraphicsEnvironment.isHeadless()) return;
				NetworkCalendarFormatDialogs.OptionPanel panel = panelFactory.apply(dialog);
				if (panel == null) return; // captured target is unavailable
				int answer = PopupDialogSupport.showConfirmDialog(manager.getFrame(), panel, manager.formatText(titleKey),
					JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION);
				if (answer != JOptionPane.OK_OPTION) return;
				if (!panel.validateInput()) {
					Alert.warn(panel.validationMessage, manager.getFrame());
					return;
				}
				panel.apply();
				after.accept(dialog);
				manager.syncGanttViewRibbonState();
			}
		};
	}

	/** The Border, Fill and Reset commands of one Team Planner task category. */
	private void registerTeamPlannerCategory(String key, TeamPlannerViewSettings.Category category,
			String borderAction, String fillAction, String resetAction) {
		Function<String, String> text = manager::formatText;
		Supplier<TeamPlannerDialogBox> planner = manager::getActiveTeamPlannerDialog;
		Consumer<TeamPlannerDialogBox> refresh = TeamPlannerDialogBox::settingsChanged;
		String borderKey = "RibbonTeamPlanner" + key + "Border.text";
		String fillKey = "RibbonTeamPlanner" + key + "Fill.text";
		manager.actionsMap.addHandler(borderAction, viewDialog(borderAction, planner, "RibbonTeamPlanner" + key + "Style.text",
			dialog -> TimelineTeamPlannerFormatDialogs.color(manager.formatText(borderKey), dialog.getSettings().getBorder(category),
				rgb -> dialog.getSettings().setBorder(category, rgb), text), refresh));
		manager.actionsMap.addHandler(fillAction, viewDialog(fillAction, planner, "RibbonTeamPlanner" + key + "Style.text",
			dialog -> TimelineTeamPlannerFormatDialogs.color(manager.formatText(fillKey), dialog.getSettings().getFill(category),
				rgb -> dialog.getSettings().setFill(category, rgb), text), refresh));
		manager.actionsMap.addHandler(resetAction, viewCommand(resetAction, planner,
			dialog -> dialog.getSettings().resetCategory(category), refresh));
	}
}
