/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;

/** View-local timescale shortcuts; never registered on the document root or a cell editor. */
final class GanttTimescaleKeys {
	private GanttTimescaleKeys() {}

	enum Move {
		LEFT(KeyEvent.VK_LEFT), RIGHT(KeyEvent.VK_RIGHT), PAGE_LEFT(KeyEvent.VK_PAGE_UP),
		PAGE_RIGHT(KeyEvent.VK_PAGE_DOWN), START(KeyEvent.VK_HOME), END(KeyEvent.VK_END);

		final int key;
		Move(int key) { this.key = key; }
	}

	static void install(GanttView view, Runnable onNavigation) {
		for (Move move : Move.values()) {
			String action = "gantt.timescale." + move.name();
			view.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(
				KeyStroke.getKeyStroke(move.key, InputEvent.ALT_DOWN_MASK), action);
			view.getActionMap().put(action, new AbstractAction() {
				@Override public boolean isEnabled() {
					Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
					return view.isShowing() && !view.isTaskSheet() && view.ganttScrollPane != null
						&& view.ganttScrollPane.isShowing() && view.spreadSheet != null
						&& !view.spreadSheet.isEditing() && focusAllowed(focus, view.gantt, view.spreadSheet);
				}

				@Override public void actionPerformed(ActionEvent event) {
					if (!isEnabled()) return;
					var pane = view.ganttScrollPane;
					var viewport = pane.getViewport();
					int width = viewport.getExtentSize().width;
					if (width <= 0 || view.coord == null) return;
					double start = Double.NaN;
					double end = Double.NaN;
					if (move == Move.START || move == Move.END) {
						var project = view.documentFrame.getProject();
						if (project == null) return;
						var range = SelectedTasksTimescaleZoom.resolve(java.util.List.of(project));
						if (range == null) return;
						start = view.coord.toX(range.start());
						end = view.coord.toX(range.end());
					}
					int left = viewport.getViewPosition().x;
					int direction = (move == Move.LEFT || move == Move.PAGE_LEFT) ? -1 : 1;
					int unit = pane.getHorizontalScrollBar().getUnitIncrement(direction);
					int next = targetX(move, left, width, viewport.getViewSize().width, unit, start, end);
					onNavigation.run(); // Cancel any deferred automatic initial fit, even at an edge.
					if (next != left) pane.scrollToViewX(next);
				}
			});
		}
	}

	static boolean focusAllowed(Component focus, Component chart, Component sheet) {
		return focus != null && focus.isEnabled() && (focus == chart || focus == sheet);
	}

	/** Arrow step matches the scale-sensitive scrollbar arrows; page step is one actual viewport. */
	static int targetX(Move move, int left, int width, int totalWidth, int unit, double start, double end) {
		if (width <= 0) return left;
		if ((move == Move.START || move == Move.END)
				&& (!Double.isFinite(start) || !Double.isFinite(end) || end < start)) return left;
		double target = switch (move) {
			case LEFT -> left - (double) Math.max(1, unit);
			case RIGHT -> left + (double) Math.max(1, unit);
			case PAGE_LEFT -> left - (double) width;
			case PAGE_RIGHT -> left + (double) width;
			case START -> Math.floor(start);
			case END -> Math.max(Math.floor(start), Math.ceil(end - width));
		};
		return (int) Math.max(0, Math.min(Math.max(0, totalWidth - width), target));
	}
}
