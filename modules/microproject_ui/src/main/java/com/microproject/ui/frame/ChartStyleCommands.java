/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.util.Objects;
import java.util.function.ToIntFunction;

import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.SheetTextStylesDialog;
import com.microproject.ui.frame.workspace.FrameManager;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.views.BaseView;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.ui.view.views.UsageDetailView;

/** Registers the bar, text, gridline, label, layout and drawing commands of the charts and sheets. */
final class ChartStyleCommands {
	private final GraphicManager manager;

	ChartStyleCommands(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_GRIDLINES, new GridlinesAction());
		manager.actionsMap.addHandler(ACTION_SHEET_GRIDLINES, new SheetGridlinesAction());
		manager.actionsMap.addHandler(ACTION_TEXT_STYLES, new TextStylesAction());
		manager.actionsMap.addHandler(ACTION_LAYOUT, new LayoutAction());
		manager.actionsMap.addHandler(ACTION_TOGGLE_PROGRESS_LINE, new ToggleProgressLineAction());
		manager.actionsMap.addHandler(ACTION_LABEL_RESOURCE_NAMES, new LabelResourceNamesAction());
		manager.actionsMap.addHandler(ACTION_LABEL_TASK_NAME, new LabelTaskNameAction());
		// Keep the legacy action id as a compatibility alias, but expose only the
		// canonical Bar Styles command in the current ribbon/menu definition.
		BarStylesAction barStylesAction = new BarStylesAction();
		manager.actionsMap.addHandler(ACTION_BAR, barStylesAction);
		manager.actionsMap.addHandler(ACTION_BAR_STYLES, barStylesAction);
		manager.actionsMap.addHandler(ACTION_DRAWINGS, new MenuActionsMap.DocumentMenuAction() {
			public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (manager.beforeChooserRoute(ACTION_DRAWINGS)) GanttDrawingCommand.show(manager);
			}
		});
		manager.actionsMap.addHandler(ACTION_DRAW_RECTANGLE, drawingToolAction(ACTION_DRAW_RECTANGLE, com.microproject.model.gantt.GanttDrawing.Kind.RECTANGLE));
		manager.actionsMap.addHandler(ACTION_DRAW_LINE, drawingToolAction(ACTION_DRAW_LINE, com.microproject.model.gantt.GanttDrawing.Kind.LINE));
		manager.actionsMap.addHandler(ACTION_DRAW_TEXT_BOX, drawingToolAction(ACTION_DRAW_TEXT_BOX, com.microproject.model.gantt.GanttDrawing.Kind.TEXT_BOX));
		manager.actionsMap.addHandler(ACTION_DRAWING_PROPERTIES, new MenuActionsMap.DocumentMenuAction() {
			public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (manager.beforeChooserRoute(ACTION_DRAWING_PROPERTIES)) GanttDrawingCommand.showProperties(manager);
			}
		});
	}

	private final class GridlinesAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeChooserRoute(ACTION_GRIDLINES)) return;
			if (manager.getActiveResourceGraphView() != null) {
				manager.actionsMap.getConcreteAction(ACTION_RESOURCE_GRAPH_GRIDLINES).actionPerformed(arg0);
				return;
			}
			if (!GraphicsEnvironment.isHeadless())
				com.microproject.ui.dialog.GridlinesDialogBox.show(manager.getFrame(), manager.getActiveGanttView());
		}
	}

	/** Gantt, usage and resource views keep their own gridline state (saved in the workspace), so it is set through the view. */
	static void applySheetGridVisibility(BaseView sheetView, boolean visible) {
		if (sheetView instanceof GanttView ganttView)
			ganttView.setSpreadsheetGridVisible(visible);
		else if (sheetView instanceof UsageDetailView usageDetailView)
			usageDetailView.setSpreadsheetGridVisible(visible);
		else if (sheetView instanceof ResourceView resourceView)
			resourceView.setSpreadsheetGridVisible(visible);
		else
			sheetView.getSpreadSheet().setGridVisible(visible);
	}

	private final class SheetGridlinesAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeChooserRoute(ACTION_SHEET_GRIDLINES)) return;
			com.microproject.ui.dialog.CalendarViewDialogBox calendar = manager.getActiveCalendarDialog();
			if (calendar != null) {
				if (GraphicsEnvironment.isHeadless()) return;
				javax.swing.JCheckBox calendarGrid = new javax.swing.JCheckBox(
					manager.getMenuManager().getString("RibbonSheetGridlines.text"), calendar.isGridlinesVisible());
				int answer = PopupDialogSupport.showConfirmDialog(manager.getFrame(), calendarGrid,
					manager.getMenuManager().getString("RibbonSheetGridlines.text"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION);
				if (answer == JOptionPane.OK_OPTION) calendar.setGridlinesVisible(calendarGrid.isSelected());
				return;
			}
			BaseView sheetView = manager.getActiveSheetView();
			if (sheetView == null || GraphicsEnvironment.isHeadless()) return;
			javax.swing.JCheckBox visible = new javax.swing.JCheckBox(
				manager.getMenuManager().getString("RibbonSheetGridlines.text"), sheetView.getSpreadSheet().isGridVisible());
			int choice = PopupDialogSupport.showConfirmDialog(manager.getFrame(), visible,
				manager.getMenuManager().getString("RibbonSheetGridlines.text"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION);
			if (choice == JOptionPane.OK_OPTION) {
				applySheetGridVisibility(sheetView, visible.isSelected());
				manager.syncGanttViewRibbonState();
			}
		}
	}

	private final class TextStylesAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeChooserRoute(ACTION_TEXT_STYLES)) return;
			if (manager.getActiveResourceGraphView() != null) {
				manager.actionsMap.getConcreteAction(ACTION_RESOURCE_GRAPH_TEXT_STYLES).actionPerformed(arg0);
				return;
			}
			if (manager.getActiveTimelineDialog() != null) {
				manager.actionsMap.getConcreteAction(ACTION_TIMELINE_TEXT_STYLES).actionPerformed(arg0);
				return;
			}
			if (manager.getActiveTeamPlannerDialog() != null) {
				manager.actionsMap.getConcreteAction(ACTION_TEAM_PLANNER_TEXT_STYLES).actionPerformed(arg0);
				return;
			}
			BaseView sheetView = manager.getActiveSheetView();
			if (sheetView != null) {
				if (GraphicsEnvironment.isHeadless()) return;
				DocumentFrame frame = manager.getCurrentFrame();
				String viewId = frame.getTopViewId();
				boolean resourceView = ACTION_RESOURCES.equals(viewId) || ACTION_RESOURCE_USAGE_DETAIL.equals(viewId);
				Project owner = frame.getProject();
				Frame dialogOwner = manager.getFrame();
				Runnable barLabels = bindGanttTextStyleChooser(frame, combo -> confirmGanttTextStyle(dialogOwner, combo));
				new SheetTextStylesDialog(dialogOwner, owner,
					resourceView ? SheetTextStylesDialog.resourceCategories() : SheetTextStylesDialog.taskCategories(),
					barLabels, () -> refreshProjectWrapGeometry(owner)).doModal();
				return;
			}
			Frame dialogOwner = manager.getFrame();
			Runnable barLabels = bindGanttTextStyleChooser(manager.getCurrentFrame(), combo -> confirmGanttTextStyle(dialogOwner, combo));
			if (barLabels != null)
				barLabels.run();
		}
	}

	private static void refreshProjectWrapGeometry(Project owner) {
		if (!SwingUtilities.isEventDispatchThread()) {
			SwingUtilities.invokeLater(() -> refreshProjectWrapGeometry(owner));
			return;
		}
		liveFramesForProject(owner).forEach(DocumentFrame::refreshWrappedRowGeometry);
	}

	/** An Undo edit survives a language rebuild; find current views of the same model, not the old frame. */
	static java.util.stream.Stream<DocumentFrame> liveFramesForProject(Project owner) {
		return GraphicManager.getGraphicManagers().stream()
				.map(window -> window.getFrameForProject(owner)).filter(java.util.Objects::nonNull);
	}

	/** Adapter of one Drawing-group tool: arms the shape gesture on the active Gantt chart. */
	private MenuActionsMap.DocumentMenuAction drawingToolAction(String actionId, com.microproject.model.gantt.GanttDrawing.Kind kind) {
		return new MenuActionsMap.DocumentMenuAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) {
				manager.setMeAsLastGraphicManager();
				if (manager.beforeChooserRoute(actionId)) GanttDrawingCommand.arm(manager, kind);
			}
		};
	}

	private final class BarStylesAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeChooserRoute(ACTION_BAR_STYLES)) return;
			if (manager.getActiveResourceGraphView() != null) {
				manager.actionsMap.getConcreteAction(ACTION_RESOURCE_GRAPH_BAR_STYLES).actionPerformed(arg0);
				return;
			}
			showBarStyleChooser();
		}
	}

	private final class LayoutAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeChooserRoute(ACTION_LAYOUT)) return;
			showLayoutChooser();
		}
	}

	private final class ToggleProgressLineAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (!manager.beforeToggleRoute(ACTION_TOGGLE_PROGRESS_LINE)) return;
			if (!manager.isActiveGanttView())
				return;
			new ProgressLineCommands(manager).showDialog();
		}
		protected boolean allowed(boolean enable) {
			return !enable || manager.isDocumentWritable();
		}
	}

	// The button model may already have changed when the action fires. Use the chart's actual choice.
	private void toggleGanttLabel(String actionId, String fieldId) {
		manager.setMeAsLastGraphicManager();
		if (!manager.beforeToggleRoute(actionId)) return;
		GanttView view = manager.getActiveGanttView();
		if (view != null)
			view.setCurrentAnnotationFieldId(fieldId.equals(view.getCurrentAnnotationFieldId())
				? Gantt.ANNOTATION_FIELD_HIDDEN : fieldId);
	}

	private final class LabelResourceNamesAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			toggleGanttLabel(ACTION_LABEL_RESOURCE_NAMES, GanttView.ANNOTATION_FIELD_RESOURCE_NAMES);
		}
	}

	private final class LabelTaskNameAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			toggleGanttLabel(ACTION_LABEL_TASK_NAME, GanttView.ANNOTATION_FIELD_TASK_NAME);
		}
	}

	private void showBarStyleChooser() {
		GanttChartOwner owner = captureGanttChartOwner(manager.getCurrentFrame());
		if (!ownsGanttChart(owner)) return;
		MenuManager menu = manager.getMenuManager();
		JComboBox<String> combo = ganttBarStyleChooser(owner.view());
		int choice = PopupDialogSupport.showConfirmDialog(manager.getFrame(), combo,
				menu.getString("RibbonBarStyles.text"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION);
		if (choice == JOptionPane.OK_OPTION && ownsGanttChart(owner)) {
			owner.view().setBarStyles((String) combo.getSelectedItem());
			manager.refreshSaveStatus(false);
		}
	}

	private static JComboBox<String> ganttBarStyleChooser(GanttView view) {
		JComboBox<String> combo = new JComboBox<>(new String[] { "standard", "Tracking" });
		combo.setSelectedItem(view.getCurrentBarStyleName());
		return combo;
	}

	private record GanttAnnotationChoice(String fieldId, String label) {
		@Override public String toString() { return label; }
	}

	private JComboBox<GanttAnnotationChoice> ganttAnnotationChooser(GanttView view) {
		MenuManager menu = manager.getMenuManager();
		GanttAnnotationChoice[] choices = {
			new GanttAnnotationChoice(GanttView.ANNOTATION_FIELD_RESOURCE_NAMES, menu.getString("RibbonLabelResourceNames.text")),
			new GanttAnnotationChoice(GanttView.ANNOTATION_FIELD_TASK_NAME, menu.getString("RibbonLabelTaskName.text")),
			new GanttAnnotationChoice(Gantt.ANNOTATION_FIELD_HIDDEN, Messages.getString("Gantt.Popup.annotationHidden"))
		};
		JComboBox<GanttAnnotationChoice> combo = new JComboBox<>(choices);
		for (GanttAnnotationChoice choice : choices) {
			if (choice.fieldId().equals(view.getCurrentAnnotationFieldId())) {
				combo.setSelectedItem(choice);
				break;
			}
		}
		return combo;
	}

	private static void applyGanttAnnotationChoice(GanttView view, JComboBox<GanttAnnotationChoice> choices) {
		if (choices.getSelectedItem() instanceof GanttAnnotationChoice choice
				&& !Objects.equals(view.getCurrentAnnotationFieldId(), choice.fieldId()))
			view.setCurrentAnnotationFieldId(choice.fieldId());
	}

	private int confirmGanttTextStyle(Frame owner, JComboBox<?> combo) {
		return PopupDialogSupport.showConfirmDialog(owner, combo,
			manager.getMenuManager().getString("RibbonTextStyles.text"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION);
	}

	private record GanttChartOwner(FrameManager workspace, DocumentFrame document, Project project, GanttView view) { }

	private GanttChartOwner captureGanttChartOwner(DocumentFrame document) {
		if (!GraphicManager.isGanttView(document) || document.ganttView == null)
			return null;
		return new GanttChartOwner(manager.frameManager, document, document.getProject(), document.ganttView);
	}

	private boolean ownsGanttChart(GanttChartOwner owner) {
		return owner != null && !manager.cleanedUp && owner.workspace() != null && owner.workspace() == manager.frameManager
			&& owner.workspace().isActive() && manager.getFrameForProject(owner.project()) == owner.document()
			&& owner.document().ganttView == owner.view() && owner.view().getGantt() != null
			&& !manager.getProjectFactory().hasPendingClose(owner.project());
	}

	/** Keeps the outer dialog's chart even if asynchronous opening activates another document. */
	Runnable bindGanttTextStyleChooser(DocumentFrame document, ToIntFunction<JComboBox<?>> confirm) {
		GanttChartOwner owner = captureGanttChartOwner(document);
		if (!ownsGanttChart(owner))
			return null;
		return () -> {
			if (!ownsGanttChart(owner))
				return;
			JComboBox<GanttAnnotationChoice> combo = ganttAnnotationChooser(owner.view());
			if (confirm.applyAsInt(combo) == JOptionPane.OK_OPTION && ownsGanttChart(owner))
				applyGanttAnnotationChoice(owner.view(), combo);
		};
	}

	private void showLayoutChooser() {
		Frame dialogOwner = manager.getFrame();
		showLayoutChooser(manager.getCurrentFrame(), panel -> PopupDialogSupport.showConfirmDialog(dialogOwner, panel,
			manager.getMenuManager().getString("RibbonLayout.text"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION));
	}

	void showLayoutChooser(DocumentFrame document, ToIntFunction<JPanel> confirm) {
		GanttChartOwner owner = captureGanttChartOwner(document);
		if (!ownsGanttChart(owner))
			return;
		GanttView ganttView = owner.view();
		MenuManager menu = manager.getMenuManager();
		int scaleCount = ganttView.getScaleCount();
		String[] scaleLabels = DocumentStatusBar.formatScaleChoices(menu.getString("RibbonTimescale.text"),
			scaleCount, ganttView::getTimeScale);
		JComboBox<String> timescaleCombo = new JComboBox<>(scaleLabels);
		timescaleCombo.setSelectedIndex(ganttView.getScale());
		JComboBox<String> barStyleCombo = ganttBarStyleChooser(ganttView);
		JComboBox<GanttAnnotationChoice> labelCombo = ganttAnnotationChooser(ganttView);
		JCheckBox gridlines = new JCheckBox(menu.getString("RibbonGridlines.text"), ganttView.isSpreadsheetGridVisible());

		JPanel panel = new JPanel(new GridLayout(0, 1, 0, 8));
		panel.setBorder(new EmptyBorder(8, 8, 8, 8));
		panel.add(new JLabel(menu.getString("RibbonTimescale.text")));
		panel.add(timescaleCombo);
		panel.add(new JLabel(menu.getString("RibbonBarStyles.text")));
		panel.add(barStyleCombo);
		panel.add(new JLabel(menu.getString("RibbonTextStyles.text")));
		panel.add(labelCombo);
		panel.add(gridlines);

		if (confirm.applyAsInt(panel) != JOptionPane.OK_OPTION || !ownsGanttChart(owner))
			return;
		ganttView.setScale(timescaleCombo.getSelectedIndex());
		ganttView.setBarStyles((String) barStyleCombo.getSelectedItem());
		manager.refreshSaveStatus(false);
		applyGanttAnnotationChoice(ganttView, labelCombo);
		ganttView.setSpreadsheetGridVisible(gridlines.isSelected());
		ganttView.getGantt().repaint();
		manager.setZoomButtons();
		manager.syncGanttViewRibbonState();
	}
}
