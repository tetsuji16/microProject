/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import java.awt.Color;
import java.awt.Graphics;
import java.text.MessageFormat;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Map;

import javax.accessibility.AccessibleContext;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.task.Task;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;

/** A short-lived screen cue. Never changes selection, task path, dates or history. */
public final class DurationChangeFeedback {
	private record Dates(long start, long end) {
		Dates(Task task) { this(task.getStart(), task.getEnd()); }
		boolean matches(Task task) { return start == task.getStart() && end == task.getEnd(); }
	}

	private final Gantt chart;
	private final Timer expiry;
	private Map<Task, Dates> moved = Map.of();
	private Task source;
	private long duration;
	private String text;
	private String compact;
	private String description;
	private String previousDescription;
	private AccessibleContext accessible;
	private javax.swing.undo.UndoableEdit undoStep;

	DurationChangeFeedback(Gantt chart) {
		this.chart = chart;
		expiry = new Timer(6000, event -> clear());
		expiry.setRepeats(false);
	}

	public void bind(SpreadSheet sheet) {
		((SpreadSheetModel) sheet.getModel()).setDurationFeedback(task -> {
			if (!SwingUtilities.isEventDispatchThread()) return null;
			clear();
			if (task == null || !sheet.isEditing() || !chart.isShowing() || !local(task)) return null;
			long before = task.getDurationMillis();
			var history = chart.getProject().getUndoController();
			var previousStep = history == null ? null : history.nextEdit(true);
			Map<Task, Dates> dates = successors(task);
			return () -> {
				if (chart.isShowing() && local(task) && task.getDurationMillis() != before)
					showChanges(task, dates, sheet, previousStep);
			};
		});
	}

	public void unbind(SpreadSheet sheet) {
		((SpreadSheetModel) sheet.getModel()).setDurationFeedback(null);
		clear();
	}

	private boolean local(Task task) {
		return !task.isExternal() && task.getOwningProject() == chart.getProject();
	}

	// Stop at document boundaries, even for a link that would eventually lead back here.
	private Map<Task, Dates> successors(Task task) {
		Map<Task, Dates> dates = new IdentityHashMap<>();
		var pending = new ArrayDeque<Task>();
		pending.add(task);
		while (!pending.isEmpty()) {
			for (var link : pending.removeFirst().getSuccessorList()) {
				if (link instanceof Dependency dep && !dep.isDisabled() && dep.getSuccessor() instanceof Task next
						&& next != task && local(next) && !dates.containsKey(next)) {
					dates.put(next, new Dates(next));
					pending.addLast(next);
				}
			}
		}
		return dates;
	}

	private void showChanges(Task task, Map<Task, Dates> dates, SpreadSheet sheet,
			javax.swing.undo.UndoableEdit previousStep) {
		dates.entrySet().removeIf(entry -> !local(entry.getKey()) || entry.getValue().matches(entry.getKey()));
		if (dates.isEmpty()) return;
		dates.replaceAll((next, before) -> new Dates(next));
		moved = dates;
		source = task;
		duration = task.getDurationMillis();
		text = MessageFormat.format(UsabilityStrings.text("gantt.duration.changed"), moved.size());
		compact = MessageFormat.format(UsabilityStrings.text("gantt.duration.compact"), moved.size());
		var history = chart.getProject().getUndoController();
		// A previously available Undo may belong to an unrelated command. Do not
		// advertise it if the edit was merged or the new history step is pending.
		var next = history == null || !history.canUndo() ? null : history.nextEdit(true);
		undoStep = next != previousStep ? next : null;
		description = undoStep == null ? text : text + "  " + UsabilityStrings.text("gantt.duration.undo");
		accessible = sheet.getAccessibleContext();
		if (accessible != null) {
			previousDescription = accessible.getAccessibleDescription();
			accessible.setAccessibleDescription(description);
		}
		expiry.restart();
		chart.repaint();
	}

	public void clear() {
		expiry.stop();
		if (source == null) return;
		source = null;
		moved = Map.of();
		if (accessible != null && description.equals(accessible.getAccessibleDescription()))
			accessible.setAccessibleDescription(previousDescription);
		accessible = null;
		previousDescription = description = text = compact = null;
		undoStep = null;
		chart.repaint();
	}

	public boolean highlights(Task task) {
		Dates dates = moved.get(task);
		return dates != null && source.getDurationMillis() == duration && dates.matches(task);
	}

	/** Full details remain in the task table's accessible description on narrow charts. */
	public String labelFor(java.awt.FontMetrics metrics, int availableWidth) {
		if (text == null) return "";
		var history = chart.getProject().getUndoController();
		if (undoStep != null && history != null && history.canUndo() && history.nextEdit(true) == undoStep
				&& metrics.stringWidth(description) <= availableWidth) return description;
		if (metrics.stringWidth(text) <= availableWidth) return text;
		return metrics.stringWidth(compact) <= availableWidth ? compact : "";
	}

	void paint(Graphics graphics) {
		if (source == null || source.getDurationMillis() != duration || chart.getCache() == null) return;
		var bounds = chart.getVisibleRect();
		var projection = chart.getCache().getVisibleNodes().getProjectionIndex();
		var heights = chart.getRowHeights();
		Graphics g = graphics.create();
		try {
			int start = Math.max(0, heights.rowAt(bounds.y));
			int limit = Math.min(projection.size(), heights.getRowCount());
			for (int row = start; row < limit; row++) {
				int y = heights.yOf(row);
				if (y >= bounds.y + bounds.height) break;
				var node = projection.nodeAt(row).getNode();
				if (node == null || !(node.getImpl() instanceof Task task) || !highlights(task)) continue;
				g.setColor(new Color(0, 158, 143, 42));
				g.fillRect(bounds.x, y, bounds.width, heights.heightOf(row));
				g.setColor(new Color(0, 142, 130));
				g.fillRect(bounds.x, y, 4, heights.heightOf(row));
			}
			var metrics = g.getFontMetrics();
			String label = labelFor(metrics, bounds.width - 28);
			if (label.isEmpty() || bounds.height < metrics.getHeight() + 20) return;
			int width = metrics.stringWidth(label) + 16;
			int x = bounds.x + Math.max(4, bounds.width - width - 6);
			int y = bounds.y + bounds.height - metrics.getHeight() - 14;
			g.setColor(new Color(12, 73, 73, 232));
			g.fillRoundRect(x, y, width, metrics.getHeight() + 8, 10, 10);
			g.setColor(Color.WHITE);
			g.drawString(label, x + 8, y + 4 + metrics.getAscent());
		} finally {
			g.dispose();
		}
	}
}
