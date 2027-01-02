/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.ACTION_GANTT;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_SHEET;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_TRACKING_GANTT;

import java.util.ArrayList;
import java.util.List;

import com.microproject.model.task.Project;
import com.microproject.node.transform.CommonTransformFactory;
import com.microproject.node.transform.TransformList;
import com.microproject.node.transform.ViewConfiguration;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.ui.dialog.TeamPlannerDialogBox;
import com.microproject.ui.ribbon.RibbonDropDownSource;
import com.microproject.ui.toolbar.TransformComboBoxModel;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.views.GanttView;
import com.microproject.undo.UndoController;

/**
 * What the ribbon lists of one window show and do: filter, group, highlight, timescale, font, lower
 * view, undo and redo history, recent reports and open windows.
 */
final class RibbonDropDownLists implements RibbonDropDownSource {
	private static final List<Integer> FONT_SIZES = List.of(8, 9, 10, 11, 12, 14, 16, 18, 20, 22, 24, 26, 28, 36, 48, 72);
	private static final String RIBBON_UNDO_ID = "RibbonTopBarUndo";
	private static final String RIBBON_REDO_ID = "RibbonTopBarRedo";
	private static final int HISTORY_LIST_SIZE = 20;
	private static final String RIBBON_SWITCH_WINDOWS_ID = "RibbonSwitchWindows";

	private final GraphicManager manager;

	RibbonDropDownLists(GraphicManager manager) {
		this.manager = manager;
	}

	@Override
	public List<String> popupEntries(String commandId) {
		if (RIBBON_SWITCH_WINDOWS_ID.equals(commandId)) {
			List<DocumentFrame> frames = manager.openDocumentFrames();
			List<String> names = new ArrayList<>(frames.size());
			for (int index = 0; index < frames.size(); index++) {
				Project project = frames.get(index).getProject();
				names.add((index + 1) + " " + (project == null ? "" : project.getName()));
			}
			return names;
		}
		if (GraphicManager.RIBBON_RECENT_REPORTS_ID.equals(commandId)) {
			if (!manager.isDocumentActive())
				return List.of();
			List<String> names = new ArrayList<>(manager.recentReports.actionIds.size());
			for (String actionId : manager.recentReports.actionIds)
				names.add(manager.getMenuManager().getString("Ribbon" + actionId + ".text"));
			return names;
		}
		return isHistoryCommand(commandId) ? historyPopupSnapshot(commandId).labels() : List.of();
	}

	@Override
	public PopupSnapshot popupSnapshot(String commandId) {
		return isHistoryCommand(commandId) ? historyPopupSnapshot(commandId)
			: RibbonDropDownSource.super.popupSnapshot(commandId);
	}

	private boolean isHistoryCommand(String commandId) {
		return RIBBON_UNDO_ID.equals(commandId) || RIBBON_REDO_ID.equals(commandId);
	}

	private PopupSnapshot historyPopupSnapshot(String commandId) {
		boolean undo = RIBBON_UNDO_ID.equals(commandId);
		DocumentFrame owner = manager.getCurrentFrame();
		Project project = owner == null ? null : owner.getProject();
		UndoController controller = project == null || !manager.isDocumentActive() ? null : owner.getUndoController();
		long generation = manager.documentGeneration.current();
		if (controller == null || DocumentFrame.hasRetiredHistory(controller)) return new PopupSnapshot(List.of(), index -> {});
		UndoController.HistorySnapshot history = controller.snapshotHistory(undo, HISTORY_LIST_SIZE);
		List<String> names = history.names();
		List<String> entries = new ArrayList<>(names.size());
		for (int index = 0; index < names.size(); index++) {
			String name = names.get(index);
			entries.add(name == null || name.isBlank() ? "#" + (index + 1) : name);
		}
		return new PopupSnapshot(entries, index -> {
			if (index < 0 || index >= names.size()) return;
			for (int step = 0; step <= index; step++) {
				if (manager.getCurrentFrame() != owner || !manager.isDocumentActive() || owner.getProject() != project
					|| owner.getUndoController() != controller || manager.documentGeneration.current() != generation
					|| !history.matchesRemainingPrefix(step, index + 1)) return;
				if (step == 0) manager.setMeAsLastGraphicManager();
				if (!manager.replayHistoryStep(owner, undo)) return;
			}
		});
	}

	/** Choosing entry {@code n} undoes or redoes the steps up to and including it. */
	@Override
	public void selectPopupEntry(String commandId, int index) {
		if (RIBBON_SWITCH_WINDOWS_ID.equals(commandId)) {
			List<DocumentFrame> frames = manager.openDocumentFrames();
			if (index >= 0 && index < frames.size()) {
				manager.setMeAsLastGraphicManager();
				manager.setCurrentFrame(frames.get(index));
			}
			return;
		}
		if (GraphicManager.RIBBON_RECENT_REPORTS_ID.equals(commandId)) {
			manager.setMeAsLastGraphicManager();
			manager.recentReports.open(index);
			return;
		}
		if (isHistoryCommand(commandId)) historyPopupSnapshot(commandId).choose().accept(index);
	}

	/** The parameterless task conditions of the active task view that the Highlight list offers after "No Highlight". */
	private List<CommonTransformFactory> highlightFactories() {
		DocumentFrame frame = manager.getCurrentFrame();
		if (frame == null || !manager.isDocumentActive())
			return List.of();
		String viewId = frame.getTopViewId();
		// First scope: the task table beside the Gantt chart and the Task Sheet.
		ViewConfiguration view = !ACTION_GANTT.equals(viewId)
			&& !ACTION_TRACKING_GANTT.equals(viewId) && !ACTION_TASK_SHEET.equals(viewId)
			&& !com.microproject.ui.menu.MenuActionConstants.ACTION_CCPM_MANAGEMENT.equals(viewId)
			? null : frame.topTransformConfiguration();
		TransformList list = TransformList.getInstance("user_filters");
		if (view == null || view.getTransform() == null || list == null)
			return List.of();
		return list.getFactories(view, "user_filters").stream()
			.filter(factory -> !ViewTransformer.FILTER_NONE_ID.equals(factory.getId())
				&& factory.getParameters() == null)
			.toList();
	}

	private ViewTransformer highlightTransformer() {
		DocumentFrame frame = manager.getCurrentFrame();
		ViewConfiguration view = frame == null || frame.getTopViewId() == null
			? null : frame.topTransformConfiguration();
		return view == null ? null : view.getTransform();
	}

	private TransformComboBoxModel model(String commandId) {
		int type = ViewTransformCommands.RIBBON_FILTER_ID.equals(commandId) ? TransformComboBoxModel.FILTER
				: ViewTransformCommands.RIBBON_GROUP_ID.equals(commandId) ? TransformComboBoxModel.GROUPER : 0;
		DocumentFrame frame = manager.getCurrentFrame();
		if (type == 0 || frame == null)
			return null;
		ViewConfiguration view =
			ViewTransformCommands.configurationOf(frame, type);
		if (view == null || view.getTransform() == null)
			return null;
		TransformComboBoxModel model = new TransformComboBoxModel(type);
		model.setView(view);
		return model;
	}

	@Override
	public String currentValue(String commandId) {
		if (GraphicManager.RIBBON_LOWER_VIEW_PICKER_ID.equals(commandId)) {
			DocumentFrame active = manager.isDocumentActive() ? manager.getCurrentFrame() : null;
			String item = active == null ? null : active.currentLowerViewRibbonItem();
			return manager.getMenuManager().getString((item == null ? commandId : item) + ".text");
		}
		if (GraphicManager.RIBBON_TIMESCALE_ID.equals(commandId)) {
			TeamPlannerDialogBox planner = manager.getActiveTeamPlannerDialog();
			if (planner != null)
				return TimescaleCommands.teamPlannerTimescaleLabel(planner.getTimescale());
			GanttView ganttView = manager.getActiveGanttView();
			List<String> labels = new TimescaleCommands(manager).timescaleLabels(ganttView);
			int scale = ganttView == null ? -1 : ganttView.getScale();
			return scale >= 0 && scale < labels.size() ? labels.get(scale) : null;
		}
		if (GraphicManager.RIBBON_FONT_NAME_ID.equals(commandId) || GraphicManager.RIBBON_FONT_SIZE_ID.equals(commandId)) {
			DocumentFrame frame = manager.isDocumentActive() ? manager.getCurrentFrame() : null;
			if (frame == null)
				return null;
			if (GraphicManager.RIBBON_FONT_NAME_ID.equals(commandId))
				return frame.selectedTaskFontFamily();
			int size = frame.selectedTaskFontSize();
			return size <= 0 ? null : Integer.toString(size);
		}
		if (ViewTransformCommands.RIBBON_HIGHLIGHT_ID.equals(commandId)) {
			ViewTransformer transformer = highlightTransformer();
			if (transformer == null || highlightFactories().isEmpty())
				return null;
			for (CommonTransformFactory factory : highlightFactories())
				if (factory.getId().equals(transformer.getHighlightFilterId()))
					return factory.getName();
			return manager.getMenuManager().getString("RibbonHighlightClear.text");
		}
		TransformComboBoxModel model = model(commandId);
		return model == null || model.getSelectedItem() == null ? null : model.getSelectedItem().toString();
	}

	@Override
	public List<String> choices(String commandId) {
		if (GraphicManager.RIBBON_TIMESCALE_ID.equals(commandId))
			return manager.getActiveTeamPlannerDialog() != null
				? List.of(TimescaleCommands.teamPlannerTimescaleLabels())
				: new TimescaleCommands(manager).timescaleLabels(manager.getActiveGanttView());
		if (GraphicManager.RIBBON_FONT_NAME_ID.equals(commandId))
			return List.of(java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
		if (GraphicManager.RIBBON_FONT_SIZE_ID.equals(commandId))
			return FONT_SIZES.stream().map(String::valueOf).toList();
		if (ViewTransformCommands.RIBBON_HIGHLIGHT_ID.equals(commandId)) {
			List<CommonTransformFactory> factories = highlightFactories();
			if (factories.isEmpty())
				return List.of();
			List<String> labels = new ArrayList<>(factories.size());
			for (CommonTransformFactory factory : factories)
				labels.add(factory.getName());
			return labels;
		}
		TransformComboBoxModel model = model(commandId);
		List<String> names = new ArrayList<>();
		for (int index = 0; model != null && index < model.getSize(); index++)
			names.add(model.getElementAt(index).toString());
		return names;
	}

	@Override
	public PopupSnapshot choiceSnapshot(String commandId) {
		if (!GraphicManager.RIBBON_TIMESCALE_ID.equals(commandId))
			return RibbonDropDownSource.super.choiceSnapshot(commandId);
		TeamPlannerDialogBox planner = manager.getActiveTeamPlannerDialog();
		if (planner != null) {
			return new PopupSnapshot(List.of(TimescaleCommands.teamPlannerTimescaleLabels()), index -> {
				if (manager.getActiveTeamPlannerDialog() != planner
						|| !TimescaleCommands.chooseTeamPlannerTimescale(planner, index))
					return;
				manager.setMeAsLastGraphicManager();
				manager.setZoomButtons();
			});
		}
		GanttView owner = manager.getActiveGanttView();
		TimescaleCommands commands = new TimescaleCommands(manager);
		return new PopupSnapshot(commands.timescaleLabels(owner), index -> commands.chooseGanttScale(owner, index));
	}

	@Override
	public void select(String commandId, int index) {
		if (GraphicManager.RIBBON_TIMESCALE_ID.equals(commandId)) {
			choiceSnapshot(commandId).choose().accept(index);
			return;
		}
		if (GraphicManager.RIBBON_FONT_NAME_ID.equals(commandId) || GraphicManager.RIBBON_FONT_SIZE_ID.equals(commandId)) {
			List<String> options = choices(commandId);
			DocumentFrame frame = manager.isDocumentActive() ? manager.getCurrentFrame() : null;
			if (frame == null || !manager.isDocumentWritable() || index < 0 || index >= options.size())
				return;
			manager.setMeAsLastGraphicManager();
			if (GraphicManager.RIBBON_FONT_NAME_ID.equals(commandId))
				frame.setSelectedTaskFontFamily(options.get(index));
			else
				frame.setSelectedTaskFontSize(Integer.parseInt(options.get(index)));
			manager.getMenuManager().refreshRibbonDropDown(commandId);
			return;
		}
		if (ViewTransformCommands.RIBBON_HIGHLIGHT_ID.equals(commandId)) {
			// A viewing aid: it repaints the table rows only and never touches the model, the schedule or the Undo history.
			List<CommonTransformFactory> factories = highlightFactories();
			ViewTransformer transformer = highlightTransformer();
			if (transformer == null || index < 0 || index >= factories.size())
				return;
			manager.setMeAsLastGraphicManager();
			transformer.setHighlightFilterId(factories.get(index).getId());
			manager.viewTransforms.refreshList(ViewTransformCommands.RIBBON_HIGHLIGHT_ID);
			return;
		}
		TransformComboBoxModel model = model(commandId);
		if (model == null || index < 0 || index >= model.getSize())
			return;
		manager.setMeAsLastGraphicManager();
		DocumentFrame frame = manager.getCurrentFrame();
		CommonSpreadSheet spreadSheet = ViewTransformCommands.RIBBON_FILTER_ID.equals(commandId) && frame.getNamedFilterChart() != null
			? null : frame.getTopSpreadSheet();
		if (spreadSheet != null) {
			if (spreadSheet.isEditing())
				spreadSheet.getCellEditor().stopCellEditing();
			spreadSheet.clearSelection();
		}
		model.changeTransform(model.getElementAt(index));
		manager.viewTransforms.refreshLists();
	}
}
