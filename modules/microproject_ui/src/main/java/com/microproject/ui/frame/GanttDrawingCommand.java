/* MIT License, Copyright (c) 2026 microProject */
package com.microproject.ui.frame;

import java.awt.GridLayout;
import javax.swing.*;
import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.task.ProjectTaskKey;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.util.ColorChoiceButton;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.views.GanttView;

/** A deliberately modal editor: existing bar/row gestures and Delete remain untouched. */
final class GanttDrawingCommand {
	private GanttDrawingCommand() {}
	private static final int LINE_COLOR = 0xff005a57;
	private static final int FILL_COLOR = 0xff80ddd6;
	private record Target(Project project, Gantt chart, Task task, int row) {}
	static boolean available(GraphicManager manager) { return target(manager) != null; }

	private static Target target(GraphicManager manager) {
		var frame = manager.getCurrentFrame();
		if (frame == null || !(frame.getActiveTopView() instanceof GanttView view) || view.isTaskSheet()) return null;
		var p = frame.getProject();
		var chart = view.getGantt();
		if (p == null || p.isReadOnly() || p.getCollaborationSession() != null || PrivacyDisplayMode.isMasked(p)
				|| chart == null || chart.getProject() != p || chart.getCache() == null) return null;
		var selected = frame.getSelectedTaskNodes(false, false);
		if (selected.size() != 1 || !(selected.get(0).getImpl() instanceof Task t)
				|| t.isReadOnly() || t.getOwningProject() != p || t.getStart() == 0
				|| !ProjectTaskKey.isAssignedId(p.getUniqueId()) || !ProjectTaskKey.isAssignedId(t.getUniqueId())) return null;
		var key = new ProjectTaskKey(p, p.getUniqueId(), t.getUniqueId());
		var projection = chart.getCache().getVisibleNodes().getProjectionIndex();
		int row = projection.rowForKey(new ProjectionRowKey.TaskRow(key, 0));
		return row < 0 ? null : new Target(p, chart, t, row);
	}

	/**
	 * Ribbon Drawing group: arms one drawing tool on the active chart. The shape is anchored to the selected task,
	 * so the tool is unavailable (and its ribbon button disabled) until exactly one task is selected. Nothing is
	 * written before the mouse is released, or for a text box before its text is finished. Esc, a focus change
	 * during the drag or a too-small drag leaves the project untouched.
	 */
	static void arm(GraphicManager manager, GanttDrawing.Kind kind) {
		manager.finishAnyOperations();
		Target initial = target(manager);
		if (initial == null) return;
		startDrawing(manager, initial, kind);
	}

	/** Arms the chart for one drag. A text box is typed into where it was dragged and added together with its text. */
	private static void startDrawing(GraphicManager manager, Target initial, GanttDrawing.Kind kind) {
		long rev = initial.project().getMutationState().revision();
		SwingUtilities.invokeLater(() -> {
			if (!initial.equals(target(manager))) return;
			initial.chart().armDrawingGesture(kind == GanttDrawing.Kind.LINE, bounds -> {
				if (!initial.equals(target(manager)) || initial.project().getMutationState().revision() != rev) return;
				var origin = initial.chart().drawingOrigin(initial.task().getUniqueId(), GanttDrawing.AnchorSide.START);
				if (origin == null) return;
				// Offsets from the anchor, taken while the chart still looks the way the shape was dragged.
				var offset = new java.awt.geom.Point2D.Double(bounds.x - origin.getX(), bounds.y - origin.getY());
				if (!Double.isFinite(offset.x) || !Double.isFinite(offset.y)) return;
				var frame = manager.getCurrentFrame();
				if (kind == GanttDrawing.Kind.TEXT_BOX)
					initial.chart().editDrawingText(bounds, LINE_COLOR, FILL_COLOR, manager.getMenuManager().getString("RibbonDrawTextBox.prompt"),
						text -> addDrawing(manager, frame, initial, kind, offset, bounds, text));
				else addDrawing(manager, frame, initial, kind, offset, bounds, "");
			});
		});
	}

	private record Writable(Project project, Gantt chart, GanttDrawing drawing) {}

	private static Writable selectedDrawing(GraphicManager manager) {
		var frame = manager.getCurrentFrame();
		if (frame == null || !(frame.getActiveTopView() instanceof GanttView view) || view.isTaskSheet()) return null;
		var p = frame.getProject();
		var chart = view.getGantt();
		if (p == null || p.isReadOnly() || p.getCollaborationSession() != null || PrivacyDisplayMode.isMasked(p)
				|| chart == null || chart.getProject() != p) return null;
		var drawing = chart.getSelectedDrawing();
		return drawing == null ? null : new Writable(p, chart, drawing);
	}

	static boolean propertiesAvailable(GraphicManager manager) { return selectedDrawing(manager) != null; }

	/** Changes the colors of one drawing as a single undoable operation; false when nothing changed. */
	static boolean applyColors(Project project, long drawingId, int lineColor, int fillColor) {
		var store = project.findGanttDrawings();
		if (store == null || project.isReadOnly()) return false;
		return project.runModelMutation(markApplied -> {
			var current = store.find(drawingId);
			if (current == null) return false;
			if (current.lineColor() == lineColor && current.fillColor() == fillColor) return false;
			markApplied.run();
			store.format(project, drawingId, lineColor, fillColor, current.text());
			project.setDirty(true);
			return true;
		});
	}

	/** Ribbon DrawingProperties: line and fill color of the selected drawing; one Undo per OK, nothing on Cancel. */
	static void showProperties(GraphicManager manager) {
		Writable initial = selectedDrawing(manager);
		if (initial == null) return;
		var menu = manager.getMenuManager();
		var drawing = initial.drawing();
		var line = new java.awt.Color[] { new java.awt.Color(drawing.lineColor(), false) };
		var fill = new java.awt.Color[] { drawing.fillColor() == 0 ? null : new java.awt.Color(drawing.fillColor(), false) };
		var lineButton = colorButton("ganttDrawingLineColor", menu.getString("RibbonDrawingProperties.lineColor"), line);
		var fillButton = colorButton("ganttDrawingFillColor", menu.getString("RibbonDrawingProperties.fillColor"), fill);
		var noFill = new JCheckBox(menu.getString("RibbonDrawingProperties.noFill"), fill[0] == null);
		noFill.setName("ganttDrawingNoFill");
		boolean line2d = drawing.kind() == GanttDrawing.Kind.LINE;
		fillButton.setEnabled(!line2d && !noFill.isSelected());
		noFill.setEnabled(!line2d);
		noFill.addItemListener(e -> fillButton.setEnabled(!noFill.isSelected()));
		var panel = new JPanel(new GridLayout(0, 1, 0, 6));
		panel.add(lineButton);
		if (!line2d) { panel.add(fillButton); panel.add(noFill); }
		if (PopupDialogSupport.showConfirmDialog(manager.getFrame(), panel, menu.getString("RibbonDrawingProperties.dialogTitle"),
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
		var now = selectedDrawing(manager);
		if (now == null || now.drawing().id() != drawing.id() || now.project() != initial.project()) return;
		int lineArgb = 0xff000000 | line[0].getRGB();
		int fillArgb = line2d ? drawing.fillColor() : noFill.isSelected() || fill[0] == null ? 0 : 0xff000000 | fill[0].getRGB();
		var frame = manager.getCurrentFrame();
		if (applyColors(now.project(), drawing.id(), lineArgb, fillArgb) && frame == manager.getCurrentFrame()) {
			now.chart().repaint();
			frame.refreshUndoButtons();
			manager.syncGanttViewRibbonState();
		}
	}

	static JButton colorButton(String name, String caption, java.awt.Color[] holder) {
		var button = new ColorChoiceButton[1];
		button[0] = new ColorChoiceButton(name, caption, caption, null, false, chosen -> {
			holder[0] = chosen;
			button[0].showColor(chosen);
		});
		button[0].setHorizontalAlignment(SwingConstants.LEFT);
		button[0].showColor(holder[0]);
		return button[0];
	}

	static void show(GraphicManager manager) {
		Target initial = target(manager);
		if (initial == null) return;
		var project = initial.project();
		long rev = project.getMutationState().revision();
		var store = project.findGanttDrawings();
		var choices = new JComboBox<GanttDrawing>();
		choices.setName("ganttDrawingSelection");
		if (store != null) for (var d : store.getDrawings())
			if (d.anchorTaskUniqueId() == initial.task().getUniqueId()) choices.addItem(d);
		var menu = manager.getMenuManager();
		choices.setRenderer(new DefaultListCellRenderer() {
			@Override public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
					boolean selected, boolean focus) {
				super.getListCellRendererComponent(list, value, index, selected, focus);
				if (value instanceof GanttDrawing drawing)
					setText(menu.getString("RibbonGanttDrawings." + drawing.kind().name()) + " #" + drawing.id());
				return this;
			}
		});
		var add = new JRadioButton(menu.getString("RibbonGanttDrawings.add"), true);
		var draw = new JRadioButton(menu.getString("RibbonGanttDrawings.drag"));
		draw.setName("ganttDrawRectangle");
		var line = new JRadioButton(menu.getString("RibbonGanttDrawings.dragLine"));
		line.setName("ganttDrawLine");
		var textBox = new JRadioButton(menu.getString("RibbonGanttDrawings.dragText"));
		textBox.setName("ganttDrawTextBox");
		var remove = new JRadioButton(menu.getString("RibbonGanttDrawings.remove"));
		remove.setName("ganttDrawingRemove");
		var group = new ButtonGroup(); group.add(add); group.add(remove); group.add(draw); group.add(line); group.add(textBox);
		remove.setEnabled(choices.getItemCount() != 0);
		choices.setEnabled(false);
		remove.addItemListener(e -> choices.setEnabled(remove.isSelected()));
		var label = new JLabel(menu.getString("RibbonGanttDrawings.select"));
		label.setLabelFor(choices);
		var panel = new JPanel(new GridLayout(0, 1)); panel.add(new JLabel(initial.task().getName()));
		panel.add(add); panel.add(draw); panel.add(line); panel.add(textBox); panel.add(remove); panel.add(label); panel.add(choices);
		if (PopupDialogSupport.showConfirmDialog(manager.getFrame(), panel, menu.getString("RibbonGanttDrawings.text"),
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
		Target now = target(manager);
		if (!initial.equals(now) || project.getMutationState().revision() != rev) return;
		if (draw.isSelected() || line.isSelected() || textBox.isSelected()) {
			var kind = draw.isSelected() ? GanttDrawing.Kind.RECTANGLE : line.isSelected() ? GanttDrawing.Kind.LINE : GanttDrawing.Kind.TEXT_BOX;
			startDrawing(manager, now, kind);
			return;
		}
		var frame = manager.getCurrentFrame();
		var selection = DocumentFrame.SelectionSnapshot.capture(frame.getActiveSpreadSheet(), java.util.List.of());
		boolean changed = project.runModelMutation(markApplied -> {
			if (project.getMutationState().revision() != rev || project.isReadOnly() || project.getCollaborationSession() != null) return false;
			if (remove.isSelected()) {
				var chosen = (GanttDrawing) choices.getSelectedItem();
				if (chosen == null || store == null || store.find(chosen.id()) != chosen) return false;
				markApplied.run(); store.remove(project, chosen.id());
			} else {
				var chart = now.chart();
				double height = Math.max(4, Math.min(16, chart.getRowHeights().heightOf(now.row()) - 4));
				markApplied.run();
				project.getGanttDrawings().add(project, GanttDrawing.Kind.RECTANGLE, now.task().getUniqueId(),
						GanttDrawing.AnchorSide.END, 6, 2, 40, height, LINE_COLOR, FILL_COLOR, "");
			}
			project.setDirty(true);
			return true;
		});
		if (changed && frame == manager.getCurrentFrame()) {
			selection.restore();
			now.chart().repaint();
			frame.refreshUndoButtons();
			manager.syncGanttViewRibbonState();
			SwingUtilities.invokeLater(() -> { if (manager.getCurrentFrame() == frame) manager.syncGanttViewRibbonState(); });
		}
	}
	/** Adds one drawing as one undoable edit. The selection may have moved on while a text was typed, so it is not consulted. */
	private static void addDrawing(GraphicManager manager, DocumentFrame frame, Target drawn, GanttDrawing.Kind kind, java.awt.geom.Point2D offset,
			java.awt.Rectangle bounds, String text) {
		var p = drawn.project();
		var selection = DocumentFrame.SelectionSnapshot.capture(frame.getActiveSpreadSheet(), java.util.List.of());
		boolean changed = p.runModelMutation(markApplied -> {
			long task = drawn.task().getUniqueId();
			if (p.isReadOnly() || p.getCollaborationSession() != null || PrivacyDisplayMode.isMasked(p)
					|| drawn.task().isReadOnly() || p.findByUniqueId(task) != drawn.task()) return false;
			markApplied.run();
			p.getGanttDrawings().add(p, kind, task, GanttDrawing.AnchorSide.START,
					offset.getX(), offset.getY(), bounds.width, bounds.height, LINE_COLOR, FILL_COLOR, text);
			p.setDirty(true);
			return true;
		});
		if (!changed) return;
		drawn.chart().repaint();
		if (frame == manager.getCurrentFrame()) {
			selection.restore();
			frame.refreshUndoButtons();
			manager.syncGanttViewRibbonState();
			SwingUtilities.invokeLater(() -> { if (manager.getCurrentFrame() == frame) manager.syncGanttViewRibbonState(); });
		}
	}
}
