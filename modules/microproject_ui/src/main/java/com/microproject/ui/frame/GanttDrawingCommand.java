/* MIT License, Copyright (c) 2026 microProject */
package com.microproject.ui.frame;

import java.awt.GridLayout;
import javax.swing.*;
import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.task.ProjectTaskKey;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.views.GanttView;

/** A deliberately modal editor: existing bar/row gestures and Delete remain untouched. */
final class GanttDrawingCommand {
	private GanttDrawingCommand() {}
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
		var input = new JTextField(20);
		input.setName("ganttDrawingText");
		input.setEnabled(false);
		textBox.addItemListener(e -> input.setEnabled(textBox.isSelected()));
		var remove = new JRadioButton(menu.getString("RibbonGanttDrawings.remove"));
		remove.setName("ganttDrawingRemove");
		var group = new ButtonGroup(); group.add(add); group.add(remove); group.add(draw); group.add(line); group.add(textBox);
		remove.setEnabled(choices.getItemCount() != 0);
		choices.setEnabled(false);
		remove.addItemListener(e -> choices.setEnabled(remove.isSelected()));
		var label = new JLabel(menu.getString("RibbonGanttDrawings.select"));
		label.setLabelFor(choices);
		var panel = new JPanel(new GridLayout(0, 1)); panel.add(new JLabel(initial.task().getName()));
		panel.add(add); panel.add(draw); panel.add(line); panel.add(textBox); panel.add(input); panel.add(remove); panel.add(label); panel.add(choices);
		if (PopupDialogSupport.showConfirmDialog(manager.getFrame(), panel, menu.getString("RibbonGanttDrawings.text"),
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
		Target now = target(manager);
		if (!initial.equals(now) || project.getMutationState().revision() != rev) return;
		if (draw.isSelected() || line.isSelected() || textBox.isSelected()) {
			var kind = draw.isSelected() ? GanttDrawing.Kind.RECTANGLE : line.isSelected() ? GanttDrawing.Kind.LINE : GanttDrawing.Kind.TEXT_BOX;
			String text = textBox.isSelected() ? input.getText() : "";
			SwingUtilities.invokeLater(() -> {
				if (initial.equals(target(manager))) now.chart().armDrawingGesture(
					bounds -> addGesture(manager, initial, rev, bounds, kind, text));
			});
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
				double top = chart.getRowHeights().yOf(now.row()) + 2;
				double height = Math.max(4, Math.min(16, chart.getRowHeights().heightOf(now.row()) - 4));
				markApplied.run();
				project.getGanttDrawings().add(project, GanttDrawing.Kind.RECTANGLE, now.task().getUniqueId(),
						GanttDrawing.AnchorSide.END, 6, top, 40, height, 0xff005a57, 0xff80ddd6, "");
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
	private static void addGesture(GraphicManager manager, Target initial, long rev, java.awt.Rectangle bounds,
			GanttDrawing.Kind kind, String text) {
		var now = target(manager);
		if (!initial.equals(now) || now.project().getMutationState().revision() != rev) return;
		var p = now.project();
		var frame = manager.getCurrentFrame();
		var selection = DocumentFrame.SelectionSnapshot.capture(frame.getActiveSpreadSheet(), java.util.List.of());
		boolean changed = p.runModelMutation(markApplied -> {
			if (!now.equals(target(manager)) || p.getMutationState().revision() != rev) return false;
			double anchor = now.chart().getCoord().toX(now.task().getStart());
			if (!Double.isFinite(anchor)) return false;
			markApplied.run();
			p.getGanttDrawings().add(p, kind, now.task().getUniqueId(), GanttDrawing.AnchorSide.START,
					bounds.x - anchor, bounds.y, bounds.width, bounds.height, 0xff005a57, 0xff80ddd6, text);
			p.setDirty(true);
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
}
