/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.Action;

import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.model.task.Project;
import com.microproject.model.task.SubProj;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.ribbon.CommandId;
import com.microproject.session.FileHelper;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.frame.InformationSelectionResolver.InformationSelection;
import com.microproject.ui.frame.InformationSelectionResolver.InformationSelectionKind;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.view.chart.ResourceGraphSettings;
import com.microproject.ui.view.gantt.GanttBarColorScheme;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.views.BaseView;
import com.microproject.ui.view.views.ChartView;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.PertView;
import com.microproject.ui.view.views.UsageDetailView;

/**
 * Decides which commands are enabled and which toggles are selected for the active document of one
 * window. A new command adds its rule here, not to {@link GraphicManager}.
 */
final class RibbonStateSynchronizer {
	/** Usage Details toggles: action id and the distribution field each one shows as a detail row. */
	private static final String[][] USAGE_DETAIL_ACTIONS = {
		{ ACTION_USAGE_DETAIL_WORK, "Field.work" },
		{ ACTION_USAGE_DETAIL_ACTUAL_WORK, "Field.actualWork" },
		{ ACTION_USAGE_DETAIL_BASELINE_WORK, "Field.baselineWork" },
		{ ACTION_USAGE_DETAIL_CUMULATIVE_WORK, "Field.cumulativeWork" },
		{ ACTION_USAGE_DETAIL_OVERALLOCATION, "Field.overallocation" },
		{ ACTION_USAGE_DETAIL_REMAINING_AVAILABILITY, "Field.remainingAvailability" },
		{ ACTION_USAGE_DETAIL_COST, "Field.cost" },
		{ ACTION_USAGE_DETAIL_ACTUAL_COST, "Field.actualCost" }
	};

	private final GraphicManager manager;

	RibbonStateSynchronizer(GraphicManager manager) {
		this.manager = manager;
	}

	private MenuManager menu() {
		return manager.getMenuManager();
	}

	void setButtonState(Object currentImpl, Project project) {
		Set<String> actions=getActionSet();
		InformationSelection informationSelection = manager.informationSelectionSnapshot();
		boolean infoEnabled = informationSelection.targetFor(true, true, true, manager.taskType, manager.resourceType) != null;
		boolean taskInfoEnabled = manager.resolveTaskInspectorTarget(informationSelection, manager.taskType) != null;
		boolean resourceInfoEnabled = informationSelection.targetFor(false, false, true, manager.taskType, manager.resourceType) != null;
		DocumentFrame editFrame = manager.getCurrentFrame();
		SpreadSheet editSheet = editFrame == null ? null : editFrame.getActiveSpreadSheet();
		boolean hasClipboardSelection = editSheet != null && !editSheet.getSelectedNodes().isEmpty();
		boolean hasProjectSummarySelection = editFrame != null && editFrame.hasProjectSummaryRowSelected();
		GraphicManager.traceUi("button-state impl=" + GraphicManager.describeUiObject(currentImpl)
			+ " taskInformationEnabled=" + taskInfoEnabled
			+ " documentActive=" + manager.isDocumentActive());

		boolean readOnly = !manager.isDocumentWritable();
		menu().setActionEnabled(ACTION_DRAWINGS, !readOnly && GanttDrawingCommand.available(manager));
		boolean drawingTarget = !readOnly && GanttDrawingCommand.available(manager);
		menu().setActionEnabled(ACTION_DRAW_RECTANGLE, drawingTarget);
		menu().setActionEnabled(ACTION_DRAW_LINE, drawingTarget);
		menu().setActionEnabled(ACTION_DRAW_TEXT_BOX, drawingTarget);
		menu().setActionEnabled(ACTION_DRAWING_PROPERTIES, !readOnly && GanttDrawingCommand.propertiesAvailable(manager));
		menu().setActionEnabled(ACTION_INFORMATION,infoEnabled);
		menu().setActionEnabled("RibbonTaskInformation", taskInfoEnabled);
		menu().setActionEnabled("RibbonTaskInspector", taskInfoEnabled);
		menu().setActionEnabled(ACTION_INSPECT_TASK, taskInfoEnabled);
		menu().setActionEnabled(ACTION_SHOW_TASK_WARNINGS, manager.isDocumentActive());
		menu().setActionEnabled(ACTION_SHOW_TASK_SUGGESTIONS, manager.isDocumentActive());
		menu().setActionEnabled(ACTION_SHOW_IGNORED_PROBLEMS, manager.getCurrentFrame() != null);
		manager.syncTaskDiagnosticToggles();
		menu().setActionEnabled("RibbonResourceInformation", resourceInfoEnabled);
		boolean assignmentInformationEnabled = manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveTopView() instanceof UsageDetailView
			&& informationSelection.kind() == InformationSelectionKind.ASSIGNMENT && !readOnly;
		menu().setActionEnabled("RibbonAssignmentInformation", assignmentInformationEnabled);
		menu().setActionEnabled(ACTION_NOTES,infoEnabled);
		menu().setActionEnabled(ACTION_INSERT_TASK, !readOnly && (manager.taskType || manager.resourceType)&&(actions==null||actions.contains(ACTION_INSERT_TASK)));
		menu().setActionEnabled(ACTION_INSERT_RESOURCE, !readOnly && manager.resourceType && (actions==null||actions.contains(ACTION_INSERT_RESOURCE)));
		menu().setActionEnabled(ACTION_INSERT_RECURRING, !readOnly && manager.taskType);
		menu().setActionEnabled(ACTION_CUT,!readOnly && hasClipboardSelection && (actions==null||actions.contains(ACTION_CUT)));
		menu().setActionEnabled(ACTION_COPY,hasClipboardSelection&&(actions==null||actions.contains(ACTION_COPY)));
		menu().setActionEnabled(ACTION_PASTE,!readOnly && (actions==null||actions.contains(ACTION_PASTE)));
		menu().setActionEnabled(ACTION_DELETE,!readOnly && !hasProjectSummarySelection
			&& (actions==null||actions.contains(ACTION_DELETE)));
		menu().setActionEnabled("RibbonFormatPainter", !readOnly && manager.taskType && editFrame != null
			&& editFrame.canStartFormatPainter());
		boolean canFormatTaskText = !readOnly && manager.taskType && editFrame != null && editFrame.canFormatSelectedTaskText();
		for (String fontAction : List.of(ACTION_BOLD, ACTION_ITALIC, ACTION_FONT_COLOR,
				ACTION_UNDERLINE, ACTION_BACKGROUND_COLOR, ACTION_FONT_NAME, ACTION_FONT_SIZE))
			menu().setActionEnabled(fontAction, canFormatTaskText);
		menu().setActionSelected(ACTION_BOLD, canFormatTaskText && editFrame.isSelectedTaskTextBold());
		menu().setActionSelected(ACTION_ITALIC, canFormatTaskText && editFrame.isSelectedTaskTextItalic());
		menu().setActionSelected(ACTION_UNDERLINE, canFormatTaskText && editFrame.isSelectedTaskTextUnderline());
		menu().refreshRibbonDropDown(GraphicManager.RIBBON_FONT_NAME_ID);
		menu().refreshRibbonDropDown(GraphicManager.RIBBON_FONT_SIZE_ID);
		for (CommandId moveCommand : TaskCommandActions.MOVE_AND_TIMELINE)
			menu().setActionEnabled(moveCommand.actionId(), canFormatTaskText);
		menu().setActionSelected(CommandId.TASK_ADD_TO_TIMELINE.actionId(),
			canFormatTaskText && editFrame.isSelectedTaskOnTimeline());
		// After hierarchy Undo/Redo the lead node supplied by the selection event
		// may still describe the pre-mutation row.  Command enablement must use the
		// same stable task selection that execution uses, not that stale singleton.
		List<com.microproject.node.Node> selectedTaskNodes = manager.getCurrentFrame() == null
			? java.util.List.of() : manager.getCurrentFrame().getSelectedTaskNodes(false, true);
		List<com.microproject.node.Node> hierarchyTaskNodes = manager.getCurrentFrame() == null
			? java.util.List.of() : manager.getCurrentFrame().getSelectedTaskNodes(true, true);
		List<com.microproject.node.Node> pureHierarchyTaskNodes = manager.getCurrentFrame() == null
			? java.util.List.of() : manager.getCurrentFrame().getSelectedTaskNodes(true, false);
		boolean isTask = currentImpl instanceof Task || !selectedTaskNodes.isEmpty();
		boolean isLinkedSubproject = manager.selectedSubprojectReference() != null;
		boolean hasEditableTaskSelection = !hierarchyTaskNodes.isEmpty();
		boolean hasOutlineTaskSelection = manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().hasTaskSelection(false, 1, false);
		boolean hasPureHierarchySelection = manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().hasTaskSelection(true, 1, false);
		boolean canOutdent = pureHierarchyTaskNodes.stream().anyMatch(DocumentFrame::canOutdent);
		// The task table owns both hierarchy commands even while its model cache is
		// being rebuilt after an indent/undo/redo.  Consulting the transient action
		// list here caused the ribbon and root shortcut to remain disabled although
		// the canonical command had a valid task selection.
		boolean hierarchyCommandsAvailable = isTask || actions == null
			|| actions.contains(ACTION_INDENT) || actions.contains(ACTION_OUTDENT);
		menu().setActionEnabled(ACTION_INDENT,
				!readOnly && !hasProjectSummarySelection && hasPureHierarchySelection && hierarchyCommandsAvailable);
		menu().setActionEnabled(ACTION_OUTDENT,
				!readOnly && !hasProjectSummarySelection && hasPureHierarchySelection && canOutdent && hierarchyCommandsAvailable);
		menu().setActionEnabled(ACTION_MOVE_TASK_UP,!readOnly && isTask && manager.getCurrentFrame() != null && manager.getCurrentFrame().canMoveSelectedTasks(-1));
		menu().setActionEnabled(ACTION_MOVE_TASK_DOWN,!readOnly && isTask && manager.getCurrentFrame() != null && manager.getCurrentFrame().canMoveSelectedTasks(1));
		menu().setActionEnabled(ACTION_EXPAND,
				!readOnly && hasOutlineTaskSelection && (actions==null||actions.contains(ACTION_EXPAND)));
		menu().setActionEnabled(ACTION_COLLAPSE,
				!readOnly && hasOutlineTaskSelection && (actions==null||actions.contains(ACTION_COLLAPSE)));
		boolean hasLinkSelection = hierarchyTaskNodes.size() >= 2;
		menu().setActionEnabled(ACTION_LINK, !readOnly && !hasProjectSummarySelection && hasLinkSelection);
		menu().setActionEnabled(ACTION_UNLINK, !readOnly && hasEditableTaskSelection);
		boolean taskModeEnabled = !readOnly && manager.taskType && hasEditableTaskSelection;
		menu().setActionEnabled(ACTION_TASK_MODE_MANUAL, taskModeEnabled);
		menu().setActionEnabled(ACTION_TASK_MODE_AUTOMATIC, taskModeEnabled);
		menu().setActionEnabled(ACTION_INACTIVATE_TASK,
			!readOnly && manager.taskType && hasEditableTaskSelection && manager.getCurrentFrame() != null);
		menu().setActionEnabled(ACTION_HIDE_SELECTED_TASKS,
				!readOnly && manager.getCurrentFrame() != null
					&& !manager.getCurrentFrame().getSelectedVisibilityTaskNodes().isEmpty());
		menu().setActionEnabled(ACTION_SHOW_ALL_TASKS,
				!readOnly && TaskVisibilityService.hasHiddenTasks(project));
		menu().setActionEnabled(ACTION_ASSIGN_RESOURCES, !readOnly && hasEditableTaskSelection);
		menu().setActionEnabled(ACTION_TIMESHEET,!readOnly && project != null);
		menu().setActionEnabled(ACTION_LEVEL_RESOURCES,!readOnly && project != null);
		menu().setActionEnabled(ACTION_LEVEL_ALL,!readOnly && project != null);
		menu().setActionEnabled(CommandId.RESOURCE_LEVEL_RESOURCE.actionId(), !readOnly && project != null);
		menu().setActionEnabled(ACTION_LEVEL_SELECTION,
			!readOnly && manager.getCurrentFrame() != null && manager.getCurrentFrame().hasTaskSelection(true, 1, false));
		menu().setActionEnabled(ACTION_CLEAR_LEVEL_ALL, !readOnly && project != null);
		menu().setActionEnabled(ACTION_CLEAR_LEVEL_SELECTION,
			!readOnly && manager.getCurrentFrame() != null && manager.getCurrentFrame().hasTaskSelection(true, 1, false));
		menu().setActionEnabled(ACTION_NEXT_OVERALLOCATION,
			manager.getCurrentFrame() != null && manager.getCurrentFrame().canNavigateToNextOverallocatedTask());
		boolean hasCcpmPlan = project != null && new com.microproject.schedule.ccpm.CriticalChainService().findBaseline(project) != null;
		menu().setActionEnabled(ACTION_CCPM_SETTINGS,!readOnly && project != null);
		menu().setActionEnabled(ACTION_CCPM_CLEAR,!readOnly && hasCcpmPlan);
		menu().setActionEnabled(ACTION_CCPM_BUFFER_STATUS,project != null);
		menu().setActionEnabled(ACTION_CCPM_NETWORK,project != null);
		menu().setActionEnabled(ACTION_CCPM_MANAGEMENT, project != null);
		menu().setActionEnabled(ACTION_TEAM_PLANNER, project != null);
		menu().setActionEnabled(ACTION_RECENT_REPORTS, project != null);
		menu().setActionEnabled(ACTION_TOGGLE_CRITICAL_CHAIN,hasCcpmPlan && manager.isActiveGanttView());
		describeCcpmToggle(ACTION_TOGGLE_CRITICAL_CHAIN, hasCcpmPlan);
		updateCcpmBufferToggle(project);
		menu().setActionSelected(ACTION_TOGGLE_CRITICAL_CHAIN,
			hasCcpmPlan && com.microproject.ui.view.gantt.CriticalChainDisplayState.isVisible(project));
		menu().setActionEnabled(ACTION_DELEGATE_TASKS, !readOnly && hasEditableTaskSelection);
		menu().setActionEnabled(ACTION_UPDATE_TASKS,
				!readOnly && hasEditableTaskSelection);
		// MSP documents Mark on Track as an operation on selected tasks. Keep its
		// enablement aligned with the typed selection snapshot used by dispatch.
		menu().setActionEnabled(ACTION_MARK_ON_TRACK,
				!readOnly && manager.taskType && hasEditableTaskSelection);
		// Task > Schedule % Complete uses the same typed selection as Mark on Track.
		for (String percentAction : List.of(ACTION_PERCENT_COMPLETE_0, ACTION_PERCENT_COMPLETE_25,
				ACTION_PERCENT_COMPLETE_50, ACTION_PERCENT_COMPLETE_75, ACTION_PERCENT_COMPLETE_100))
			menu().setActionEnabled(percentAction, !readOnly && manager.taskType && hasEditableTaskSelection);
		// Milestone / Summary insert at the task table selection like Insert.
		menu().setActionEnabled(ACTION_INSERT_MILESTONE, !readOnly && manager.taskType && manager.getCurrentFrame() != null);
		menu().setActionEnabled(ACTION_INSERT_SUMMARY, !readOnly && manager.taskType && hasEditableTaskSelection);
		menu().setActionEnabled(ACTION_CLEAR_CONTENTS, !readOnly && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null);
		for (String fillAction : List.of(ACTION_FILL_DOWN, ACTION_FILL_UP, ACTION_FILL_LEFT, ACTION_FILL_RIGHT))
			menu().setActionEnabled(fillAction, !readOnly && manager.getCurrentFrame() != null
					&& manager.getCurrentFrame().getActiveSpreadSheet() != null);
		menu().setActionEnabled(ACTION_SELECT_ALL, manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null);
		menu().setActionEnabled(ACTION_CALENDAR_OPTIONS,manager.getCurrentFrame() != null);
		manager.refreshStatusDateControl(project);


		boolean insertProject = manager.getCurrentFrame() != null && project != null && manager.getCurrentFrame().isCurrentRowInMainProject();


		menu().setActionEnabled(ACTION_INSERT_PROJECT,!readOnly &&insertProject);
		menu().setActionEnabled(ACTION_REFRESH_SUBPROJECTS, project != null
				&& project.getTasks().stream().anyMatch(SubProj.class::isInstance));
		menu().setActionEnabled(ACTION_OPEN_SUBPROJECT, isLinkedSubproject);
		menu().setActionEnabled(ACTION_REMOVE_SUBPROJECT, !readOnly && isLinkedSubproject);

		DocumentFrame frame=manager.getCurrentFrame();
		menu().setActionEnabled(ACTION_SCROLL_TO_TASK,
				frame != null && frame.hasTaskSelection(true, 1, false)
					&& frame.canScrollToTask());
		boolean hasDocument = manager.getCurrentFrame() != null;
		menu().setActionEnabled(ACTION_CHOOSE_FILTER, hasDocument);
		menu().setActionEnabled(ACTION_HIGHLIGHT_FILTER, hasDocument);
		menu().setActionEnabled(ACTION_CHOOSE_SORT, hasDocument);
		menu().setActionEnabled(ACTION_CHOOSE_GROUP, hasDocument);
		manager.viewTransforms.refreshLists();

		if (manager.getCurrentFrame() != null) {
			manager.getCurrentFrame().refreshUndoButtons();
		}
		boolean printable = manager.getCurrentFrame()!= null && manager.getCurrentFrame().isPrintable();
		menu().setActionEnabled(ACTION_PRINT,printable);
		menu().setActionEnabled(ACTION_PRINT_PREVIEW,printable);

		setZoomButtons();

		Field f = FieldDictionary.getInstance().getActionField(ACTION_DOCUMENTS);
		menu().setActionVisible(ACTION_DOCUMENTS,manager.getCurrentFrame() != null && f != null);
		menu().setActionEnabled(ACTION_DOCUMENTS,manager.getCurrentFrame() != null && isEnabledFieldAction(ACTION_DOCUMENTS,  manager.getCurrentFrame().getProject()));


	}

	void setZoomButtons() {
		DocumentFrame frame = manager.getCurrentFrame();
		menu().setActionEnabled(ACTION_ZOOM_IN,frame != null && frame.canZoomIn());
		menu().setActionEnabled(ACTION_ZOOM_OUT,frame != null && frame.canZoomOut());
		BaseView activeView = frame == null ? null : frame.getActiveTopView();
		boolean canZoomSelection = activeView instanceof UsageDetailView usageView
				? usageView.canZoomToSelectedTasks()
				: activeView instanceof GanttView ganttView && ganttView.canZoomToSelectedTasks();
		menu().setActionEnabled(ACTION_ZOOM_SELECTED_TASKS, canZoomSelection);
		boolean canZoomProject = activeView instanceof UsageDetailView usageView
				? usageView.canZoomToProject()
				: activeView instanceof GanttView ganttView && ganttView.canZoomToProject();
		menu().setActionEnabled(ACTION_ZOOM_ENTIRE_PROJECT, canZoomProject);
		menu().refreshRibbonDropDown(GraphicManager.RIBBON_TIMESCALE_ID);
		boolean canScrollChart = activeView instanceof GanttView ganttView && ganttView.canScrollChart();
		menu().setActionEnabled(ACTION_SCROLL_TO_TODAY, canScrollChart);
		menu().setActionEnabled(ACTION_FOLLOW_SELECTED_TASK, canScrollChart);
		menu().setActionSelected(ACTION_FOLLOW_SELECTED_TASK, manager.getPreferences().isFollowSelectedTask());

	}

	/** Also called on selection changes that do not mutate the document. */
	void syncNetworkAlignmentRibbonState() {
		PertView view = manager.getActiveNetworkView();
		boolean canAlign = view != null && view.canAlignSelectedBoxes();
		for (String action : new String[] { ACTION_NETWORK_ALIGN_LEFT, ACTION_NETWORK_ALIGN_MIDDLE,
				ACTION_NETWORK_ALIGN_RIGHT, ACTION_NETWORK_ALIGN_TOP, ACTION_NETWORK_ALIGN_BOTTOM, ACTION_NETWORK_ALIGN_CENTER }) {
			menu().setActionEnabled(action, canAlign);
		}
	}

	/** The CCPM display toggles need an applied plan; the tip says so while there is none. */
	private void describeCcpmToggle(String actionId, boolean hasCcpmPlan) {
		Action action = menu().getActionFromId(actionId);
		if (action == null) return;
		String tip = hasCcpmPlan ? menu().getFullTipText(actionId)
			: com.microproject.ui.dialog.UsabilityStrings.text("ccpm.toggleUnavailable");
		action.putValue(Action.SHORT_DESCRIPTION, tip);
		action.putValue(Action.LONG_DESCRIPTION, tip);
	}

	private void updateCcpmBufferToggle(Project project) {
		boolean hasCcpmPlan = project != null
			&& new com.microproject.schedule.ccpm.CriticalChainService().findBaseline(project) != null;
		boolean available = hasCcpmPlan && manager.isActiveGanttView();
		menu().setActionEnabled(ACTION_TOGGLE_CCPM_BUFFERS, available);
		menu().setActionSelected(ACTION_TOGGLE_CCPM_BUFFERS,
			available && manager.getCurrentFrame().getGanttView().isCcpmBuffersVisible());
		describeCcpmToggle(ACTION_TOGGLE_CCPM_BUFFERS, hasCcpmPlan);
	}

	void syncGanttViewRibbonState() {
		boolean ganttActive = manager.isActiveGanttView();
		menu().setActionEnabled("TaskSplit", ganttActive && manager.canStartSplitOnActiveGantt());
		BaseView sheetView = manager.getActiveSheetView();
		boolean sheetActive = sheetView != null;
		menu().setActionEnabled(ACTION_TOGGLE_PROGRESS_LINE, ganttActive);
		menu().setActionEnabled(ACTION_LABEL_RESOURCE_NAMES, ganttActive);
		menu().setActionEnabled(ACTION_LABEL_TASK_NAME, ganttActive);
		menu().setActionEnabled(ACTION_BAR, ganttActive);
		menu().setActionEnabled(ACTION_TIMESCALE, ganttActive || manager.getActiveTeamPlannerDialog() != null);
		menu().setActionEnabled(ACTION_GRIDLINES, ganttActive || manager.getActiveResourceGraphView() != null);
		menu().setActionEnabled(ACTION_SHEET_GRIDLINES, sheetActive || manager.getActiveCalendarDialog() != null);
		menu().setActionEnabled(ACTION_NETWORK_LAYOUT_NOW, manager.getActiveNetworkView() != null);
		syncNetworkAlignmentRibbonState();
		PertView networkView = manager.getActiveNetworkView();
		com.microproject.ui.dialog.CalendarViewDialogBox calendarView = manager.getActiveCalendarDialog();
		for (String action : new String[] { ACTION_NETWORK_BOX_COLLAPSED, ACTION_NETWORK_BOX_FORMAT, ACTION_NETWORK_BOX_STYLES,
				ACTION_NETWORK_LAYOUT_OPTIONS, ACTION_NETWORK_LINK_LABELS, ACTION_NETWORK_STRAIGHT_LINKS, ACTION_NETWORK_PROGRESS_MARKS })
			menu().setActionEnabled(action, networkView != null);
		for (String action : new String[] { ACTION_CALENDAR_TEXT_STYLES, ACTION_CALENDAR_BAR_STYLES, ACTION_CALENDAR_LAYOUT_NOW,
				ACTION_CALENDAR_BEST_FIT, ACTION_CALENDAR_LAYOUT_OPTIONS, ACTION_CALENDAR_TASK_LIST })
			menu().setActionEnabled(action, calendarView != null);
		menu().setActionSelected(ACTION_NETWORK_BOX_COLLAPSED, networkView != null && networkView.getDisplayOptions().isCollapsed());
		menu().setActionSelected(ACTION_NETWORK_LINK_LABELS, networkView != null && networkView.getDisplayOptions().isLinkLabels());
		menu().setActionSelected(ACTION_NETWORK_STRAIGHT_LINKS, networkView != null && networkView.getDisplayOptions().isStraightLinks());
		menu().setActionSelected(ACTION_NETWORK_PROGRESS_MARKS, networkView != null && networkView.getDisplayOptions().isProgressMarks());
		menu().setActionSelected(ACTION_CALENDAR_TASK_LIST, calendarView != null && calendarView.getSettings().isTaskListVisible());
		syncTimelineTeamPlannerRibbonState();
		syncResourceGraphRibbonState();
		var selectedChart = manager.getActiveNamedChartReport();
		menu().setActionEnabled(ACTION_REPORT_CHART_LEGEND, selectedChart != null && selectedChart.canFormatSelectedChart());
		menu().setActionSelected(ACTION_REPORT_CHART_LEGEND, selectedChart != null && selectedChart.selectedChartLegend());
		var selectedReport = manager.getActiveNamedTableReport();
		menu().setActionEnabled(ACTION_REPORT_TABLE_BANDED_ROWS, selectedReport != null && selectedReport.canFormatSelectedTable());
		menu().setActionSelected(ACTION_REPORT_TABLE_BANDED_ROWS, selectedReport != null && selectedReport.selectedTableBandedRows());
		menu().setActionEnabled(ACTION_TEXT_STYLES, ganttActive || sheetActive || manager.getActiveTimelineDialog() != null
			|| manager.getActiveTeamPlannerDialog() != null || manager.getActiveResourceGraphView() != null);
		menu().setActionEnabled(ACTION_BAR_STYLES, ganttActive || manager.getActiveResourceGraphView() != null);
		menu().setActionEnabled(ACTION_LAYOUT, ganttActive);
		menu().setActionEnabled(ACTION_DRAWINGS, ganttActive && GanttDrawingCommand.available(manager));
		boolean ganttDrawingTarget = ganttActive && GanttDrawingCommand.available(manager);
		menu().setActionEnabled(ACTION_DRAW_RECTANGLE, ganttDrawingTarget);
		menu().setActionEnabled(ACTION_DRAW_LINE, ganttDrawingTarget);
		menu().setActionEnabled(ACTION_DRAW_TEXT_BOX, ganttDrawingTarget);
		menu().setActionEnabled(ACTION_DRAWING_PROPERTIES, ganttActive && GanttDrawingCommand.propertiesAvailable(manager));
		menu().setActionEnabled(ACTION_GFMT_INSERT_COLUMN, sheetActive);
		menu().setActionEnabled(ACTION_GFMT_HIDE_COLUMN, sheetActive);
		menu().setActionEnabled(ACTION_GFMT_FIELD_SETTINGS, sheetActive);
		updateColumnWrapRibbonState(sheetActive ? sheetView.getSpreadSheet() : null);
		menu().setActionEnabled(ACTION_GFMT_ALIGN_LEFT, sheetActive);
		menu().setActionEnabled(ACTION_GFMT_ALIGN_CENTER, sheetActive);
		menu().setActionEnabled(ACTION_GFMT_ALIGN_RIGHT, sheetActive);
		menu().setActionEnabled(ACTION_GFMT_FORMAT_BAR, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_CRITICAL_TASKS, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_SLACK, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_LATE_TASKS, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_BASELINE, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_SLIPPAGE, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_PATH_PREDECESSORS, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_PATH_DRIVING_PREDECESSORS, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_PATH_SUCCESSORS, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_PATH_DRIVEN_SUCCESSORS, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_PATH_REMOVE, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_STYLE_DEFAULT, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_STYLE_BLUE, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_STYLE_GREEN, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_STYLE_ORANGE, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_STYLE_PURPLE, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_STYLE_GRAY, ganttActive);
		menu().setActionEnabled(ACTION_GFMT_OUTLINE_NUMBERS, sheetActive);
		BaseView summaryView = manager.getActiveSummaryTasksView();
		menu().setActionEnabled(ACTION_GFMT_SUMMARY_TASKS, summaryView != null && summaryView.supportsSummaryTasksToggle());
		menu().setActionEnabled(ACTION_GFMT_PROJECT_SUMMARY_TASK, sheetView != null && sheetView.supportsProjectSummaryTaskToggle());

		updateGanttAnnotationRibbonState(ganttActive ? manager.getCurrentFrame().getGanttView() : null);
		updateSaveAvailability(false);
		menu().setActionSelected(ACTION_GFMT_CRITICAL_TASKS, ganttActive && manager.getCurrentFrame().getGanttView().isCriticalTasksVisible());
		menu().setActionSelected(ACTION_GFMT_SLACK, ganttActive && manager.getCurrentFrame().getGanttView().isSlackVisible());
		menu().setActionSelected(ACTION_GFMT_LATE_TASKS, ganttActive && manager.getCurrentFrame().getGanttView().isLateTasksVisible());
		menu().setActionSelected(ACTION_GFMT_BASELINE, ganttActive && manager.getCurrentFrame().getGanttView().isBaselineVisible());
		menu().setActionSelected(ACTION_GFMT_SLIPPAGE, ganttActive && manager.getCurrentFrame().getGanttView().isSlippageVisible());
		updateCcpmBufferToggle(manager.getCurrentFrame() == null ? null : manager.getCurrentFrame().getProject());
		menu().setActionSelected(ACTION_GFMT_OUTLINE_NUMBERS, sheetActive && sheetView.isOutlineNumbersVisible());
		menu().setActionSelected(ACTION_GFMT_SUMMARY_TASKS, summaryView != null && summaryView.isSummaryTasksVisible());
		menu().setActionSelected(ACTION_GFMT_PROJECT_SUMMARY_TASK, sheetView != null && sheetView.isProjectSummaryTaskVisible());
		UsageDetailView usageView = sheetView instanceof UsageDetailView view ? view : null;
		for (String[] detail : USAGE_DETAIL_ACTIONS) {
			menu().setActionEnabled(detail[0], usageView != null);
			menu().setActionSelected(detail[0], usageView != null && usageView.isDetailFieldVisible(detail[1]));
		}
		menu().setActionEnabled(ACTION_USAGE_DETAILS_ADD, usageView != null);
		menu().setActionSelected(ACTION_GFMT_STYLE_DEFAULT, ganttActive && manager.getCurrentFrame().getGanttView().getBarColorScheme() == GanttBarColorScheme.DEFAULT);
		menu().setActionSelected(ACTION_GFMT_STYLE_BLUE, ganttActive && manager.getCurrentFrame().getGanttView().getBarColorScheme() == GanttBarColorScheme.BLUE);
		menu().setActionSelected(ACTION_GFMT_STYLE_GREEN, ganttActive && manager.getCurrentFrame().getGanttView().getBarColorScheme() == GanttBarColorScheme.GREEN);
		menu().setActionSelected(ACTION_GFMT_STYLE_ORANGE, ganttActive && manager.getCurrentFrame().getGanttView().getBarColorScheme() == GanttBarColorScheme.ORANGE);
		menu().setActionSelected(ACTION_GFMT_STYLE_PURPLE, ganttActive && manager.getCurrentFrame().getGanttView().getBarColorScheme() == GanttBarColorScheme.PURPLE);
		menu().setActionSelected(ACTION_GFMT_STYLE_GRAY, ganttActive && manager.getCurrentFrame().getGanttView().getBarColorScheme() == GanttBarColorScheme.GRAY);
	}

	/** Enable and check state of the Timeline Format and Team Planner Format tabs. */
	private void syncTimelineTeamPlannerRibbonState() {
		com.microproject.ui.dialog.TimelineDialogBox timeline = manager.getActiveTimelineDialog();
		com.microproject.ui.dialog.TeamPlannerDialogBox planner = manager.getActiveTeamPlannerDialog();
		for (String action : new String[] { ACTION_TIMELINE_TEXT_STYLES, ACTION_TIMELINE_SET_DATE_RANGE, ACTION_TIMELINE_SHOW_TASK_DATES,
				ACTION_TIMELINE_SHOW_TODAY, ACTION_TIMELINE_SHOW_TIMESCALE, ACTION_TIMELINE_SHOW_TASK_PROGRESS, ACTION_TIMELINE_VIEW_EXPAND,
				ACTION_TIMELINE_BAR_SET_LABEL, ACTION_TIMELINE_VIEW_OVERLAPPED_TASKS_SHOW, ACTION_TIMELINE_VIEW_PAN_AND_ZOOM_SHOW,
				ACTION_TIMELINE_VIEW_TEXT_LINE_HEIGHT, ACTION_TIMELINE_INSERT_BAR, ACTION_TIMELINE_ADD_EXISTING_TASKS,
				ACTION_TIMELINE_INSERT_TASK, ACTION_TIMELINE_INSERT_CALLOUT, ACTION_TIMELINE_INSERT_MILESTONE,
				ACTION_TIMELINE_COPY_FOR_EMAIL, ACTION_TIMELINE_COPY_FOR_PRESENTATION, ACTION_TIMELINE_COPY_FULL_SIZE })
			menu().setActionEnabled(action, timeline != null);
		boolean timelineSelection = timeline != null && !timeline.getSelectedTasks().isEmpty();
		for (String action : new String[] { ACTION_TIMELINE_DISPLAY_ON_TIMELINE, ACTION_TIMELINE_DISPLAY_AS_CALLOUT, ACTION_TIMELINE_REMOVE_TASK })
			menu().setActionEnabled(action, timelineSelection);
		com.microproject.ui.dialog.TimelineViewSettings timelineSettings = timeline == null ? null : timeline.getSettings();
		menu().setActionSelected(ACTION_TIMELINE_SHOW_TASK_DATES, timelineSettings != null && timelineSettings.isShowTaskDates());
		menu().setActionSelected(ACTION_TIMELINE_SHOW_TODAY, timelineSettings != null && timelineSettings.isShowToday());
		menu().setActionSelected(ACTION_TIMELINE_SHOW_TIMESCALE, timelineSettings != null && timelineSettings.isShowTimescale());
		menu().setActionSelected(ACTION_TIMELINE_SHOW_TASK_PROGRESS, timelineSettings != null && timelineSettings.isShowProgress());
		menu().setActionSelected(ACTION_TIMELINE_VIEW_EXPAND, timelineSettings != null && timelineSettings.isExpanded());
		menu().setActionSelected(ACTION_TIMELINE_BAR_SET_LABEL, timelineSettings != null && timelineSettings.isBarLabels());
		menu().setActionSelected(ACTION_TIMELINE_VIEW_OVERLAPPED_TASKS_SHOW, timelineSettings != null && timelineSettings.isShowOverlapped());
		menu().setActionSelected(ACTION_TIMELINE_VIEW_PAN_AND_ZOOM_SHOW, timelineSettings != null && timelineSettings.isShowPanZoom());
		menu().setActionSelected(ACTION_TIMELINE_DISPLAY_ON_TIMELINE, timelineSelection && ViewFormatCommands.allDisplayedOnTimeline(timeline));
		menu().setActionSelected(ACTION_TIMELINE_DISPLAY_AS_CALLOUT, timelineSelection && ViewFormatCommands.allCallouts(timeline));

		for (String action : new String[] { ACTION_TEAM_PLANNER_OUTLINE_SHOW_ALL, ACTION_TEAM_PLANNER_OUTLINE_LEVEL1,
				ACTION_TEAM_PLANNER_OUTLINE_LEVEL2, ACTION_TEAM_PLANNER_OUTLINE_LEVEL3, ACTION_TEAM_PLANNER_OUTLINE_LEVEL4,
				ACTION_TEAM_PLANNER_OUTLINE_LEVEL5, ACTION_TEAM_PLANNER_OUTLINE_LEVEL6, ACTION_TEAM_PLANNER_OUTLINE_LEVEL7,
				ACTION_TEAM_PLANNER_OUTLINE_LEVEL8, ACTION_TEAM_PLANNER_OUTLINE_LEVEL9, ACTION_TEAM_PLANNER_GRIDLINES,
				ACTION_TEAM_PLANNER_TEXT_STYLES, ACTION_TEAM_PLANNER_TEXT_LINES, ACTION_TEAM_PLANNER_AUTO_BORDER, ACTION_TEAM_PLANNER_AUTO_FILL,
				ACTION_TEAM_PLANNER_AUTO_RESET, ACTION_TEAM_PLANNER_MANUAL_BORDER, ACTION_TEAM_PLANNER_MANUAL_FILL,
				ACTION_TEAM_PLANNER_MANUAL_RESET, ACTION_TEAM_PLANNER_ACTUAL_BORDER, ACTION_TEAM_PLANNER_ACTUAL_FILL,
				ACTION_TEAM_PLANNER_ACTUAL_RESET, ACTION_TEAM_PLANNER_EXTERNAL_BORDER, ACTION_TEAM_PLANNER_EXTERNAL_FILL,
				ACTION_TEAM_PLANNER_EXTERNAL_RESET, ACTION_TEAM_PLANNER_LATE_BORDER, ACTION_TEAM_PLANNER_LATE_FILL,
				ACTION_TEAM_PLANNER_LATE_RESET, ACTION_TEAM_PLANNER_PREVENT_OVERALLOCATION, ACTION_TEAM_PLANNER_EXPAND_ROWS,
				ACTION_TEAM_PLANNER_UNASSIGNED_TASKS_SHOW, ACTION_TEAM_PLANNER_UNSCHEDULED_TASKS_SHOW })
			menu().setActionEnabled(action, planner != null);
		boolean plannerSelection = planner != null && !planner.getSelectedTasks().isEmpty();
		menu().setActionEnabled(ACTION_TEAM_PLANNER_SELECTED_FILL, plannerSelection);
		menu().setActionEnabled(ACTION_TEAM_PLANNER_SELECTED_BORDER, plannerSelection);
		com.microproject.ui.dialog.TeamPlannerViewSettings plannerSettings = planner == null ? null : planner.getSettings();
		menu().setActionSelected(ACTION_TEAM_PLANNER_GRIDLINES, plannerSettings != null && plannerSettings.isGridlines());
		menu().setActionSelected(ACTION_TEAM_PLANNER_PREVENT_OVERALLOCATION, plannerSettings != null && plannerSettings.isPreventOverallocation());
		menu().setActionSelected(ACTION_TEAM_PLANNER_EXPAND_ROWS, plannerSettings != null && plannerSettings.isExpandRows());
		menu().setActionSelected(ACTION_TEAM_PLANNER_UNASSIGNED_TASKS_SHOW, plannerSettings != null && plannerSettings.isShowUnassigned());
		menu().setActionSelected(ACTION_TEAM_PLANNER_UNSCHEDULED_TASKS_SHOW, plannerSettings != null && plannerSettings.isShowUnscheduled());
	}

	/** Enable and check state of the Resource Graph Format tab. */
	private void syncResourceGraphRibbonState() {
		ChartView graph = manager.getActiveResourceGraphView();
		boolean active = graph != null;
		ResourceGraphSettings settings = active ? graph.getResourceGraphSettings() : null;
		for (int i = 0; i < ViewFormatCommands.RESOURCE_GRAPH_TYPES.length; i++) {
			menu().setActionEnabled(ViewFormatCommands.RESOURCE_GRAPH_TYPE_ACTIONS[i], active);
			menu().setActionSelected(ViewFormatCommands.RESOURCE_GRAPH_TYPE_ACTIONS[i], active && settings.getGraphType() == ViewFormatCommands.RESOURCE_GRAPH_TYPES[i]);
		}
		menu().setActionEnabled(ACTION_RESOURCE_GRAPH_TEXT_STYLES, active);
		menu().setActionEnabled(ACTION_RESOURCE_GRAPH_GRIDLINES, active);
		menu().setActionEnabled(ACTION_RESOURCE_GRAPH_BAR_STYLES, active);
		menu().setActionEnabled(ACTION_RESOURCE_GRAPH_SHOW_VALUES, active);
		menu().setActionSelected(ACTION_RESOURCE_GRAPH_SHOW_VALUES, active && settings.isShowValues());
		menu().setActionEnabled(ACTION_RESOURCE_GRAPH_PREVIOUS_RESOURCE, active && graph.hasAdjacentResource(-1));
		menu().setActionEnabled(ACTION_RESOURCE_GRAPH_NEXT_RESOURCE, active && graph.hasAdjacentResource(1));
	}

	/** Refreshes the visible label commands only for the active chart. */
	void refreshGanttAnnotationRibbonState(GanttView changed) {
		if (changed == manager.getActiveGanttView()) {
			updateGanttAnnotationRibbonState(changed);
			updateSaveAvailability(false);
		}
	}

	private void updateGanttAnnotationRibbonState(GanttView view) {
		menu().setActionSelected(ACTION_LABEL_RESOURCE_NAMES, view != null && view.isResourceNameAnnotationSelected());
		menu().setActionSelected(ACTION_LABEL_TASK_NAME, view != null && view.isTaskNameAnnotationSelected());
	}

	void refreshColumnWrapRibbonState(com.microproject.ui.view.spreadsheet.SpreadSheet changed) {
		var view = manager.getActiveSheetView();
		if (view != null && view.getSpreadSheet() == changed) updateColumnWrapRibbonState(changed);
	}

	private void updateColumnWrapRibbonState(com.microproject.ui.view.spreadsheet.SpreadSheet sheet) {
		String fieldId = sheet == null ? null : sheet.getRibbonCellWrapField();
		menu().setActionEnabled(ACTION_GFMT_WRAP_TEXT, sheet != null && sheet.canWrapColumn(fieldId));
		menu().setActionSelected(ACTION_GFMT_WRAP_TEXT, sheet != null && sheet.isColumnCellWrap(fieldId));
	}

	void updateSaveAvailability(boolean isSaving) {
		DocumentFrame frame = manager.getCurrentFrame();
		Project project = frame == null ? null : frame.getProject();
		boolean pending = project != null && !project.isReadOnly() && FileHelper.isMpoFile(project.getFileName())
			&& project.getGanttAnnotationState().pending();
		menu().setActionEnabled(ACTION_SAVE_PROJECT,
			project != null && ((!isSaving && (project.needsSaving()
				|| !project.isReadOnly() && frame.hasOpenCellEntry())) || pending));
	}

	private Set<String> getActionSet(){
		Set<String> actions=null;
		DocumentFrame df=manager.getCurrentFrame();
		if (df!=null){
			SpreadSheet sp=df.getActiveSpreadSheet();
			actions=new HashSet<>();
			if (sp!=null){
				String[] a=sp.getActionList();
				if (a!=null){
					for (int i=0;i<a.length;i++) actions.add(a[i]);
				}
			}
		}
		return actions;
	}

	private boolean isEnabledFieldAction(String action, Object obj) {
		Field f = FieldDictionary.getInstance().getActionField(ACTION_DOCUMENTS);
		return (obj != null && f != null && f.getValue(obj,null) != null);

	}
}
