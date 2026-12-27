/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.task.ProjectTaskKey;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.util.FontUtil;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.model.cache.RevisionedProjectionIndex;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.views.RowHeights;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;

/** Paint the document's drawings once per chart, including its print/export copies. */
final class GanttDrawingLayer {
	private GanttDrawingLayer() {}

	static void paint(Graphics2D target, CoordinatesConverter coord, RowHeights rows,
			RevisionedProjectionIndex projection) {
		paint(target, coord, rows, projection, 0, null);
	}

	/** Paints every drawing; the one with {@code previewId} is drawn shifted by {@code delta} while it is being dragged. */
	static void paint(Graphics2D target, CoordinatesConverter coord, RowHeights rows,
			RevisionedProjectionIndex projection, long previewId, java.awt.Point delta) {
		if (coord == null || coord.getProject() == null) return;
		var project = coord.getProject();
		var drawings = project.findGanttDrawings();
		if (drawings == null || drawings.isEmpty() || PrivacyDisplayMode.isMasked(project)) return;
		long projectId = project.getUniqueId();
		if (!ProjectTaskKey.isAssignedId(projectId)) return;
		Graphics2D g = (Graphics2D) target.create();
		try {
			g.setStroke(new BasicStroke(1f));
			for (var drawing : drawings.getDrawings()) {
				var origin = origin(coord, rows, projection, drawing.anchorTaskUniqueId(), drawing.anchorSide());
				if (origin == null) continue;
				if (drawing.id() == previewId && delta != null) paintShape(g, drawing.withPosition(drawing.x() + delta.x, drawing.y() + delta.y), origin);
				else paintShape(g, drawing, origin);
			}
		} finally {
			g.dispose();
		}
	}

	/**
	 * The point a drawing's offsets are measured from: the bar end of its anchor task and the top of that task's
	 * row. Null when the task is filtered out, collapsed, removed or undated. Painting, hit testing, selection and
	 * new drawings all use this one point.
	 */
	static Point2D origin(CoordinatesConverter coord, RowHeights rows, RevisionedProjectionIndex projection,
			long taskUniqueId, GanttDrawing.AnchorSide side) {
		var project = coord.getProject();
		long projectId = project.getUniqueId();
		if (!ProjectTaskKey.isAssignedId(projectId) || !ProjectTaskKey.isAssignedId(taskUniqueId)) return null;
		int row = projection.rowForKey(new ProjectionRowKey.TaskRow(new ProjectTaskKey(project, projectId, taskUniqueId), 0));
		if (row < 0) return null; // Filtered/collapsed or no longer present.
		var node = projection.nodeAt(row);
		long start = node.getStart(), end = node.getEnd();
		if (start == 0 || end == 0) return null;
		double left = coord.toX(start);
		double x = side == GanttDrawing.AnchorSide.START ? left
				: CoordinatesConverter.adaptSmallBarEndX(left, coord.toX(end), node, null);
		return new Point2D.Double(x, GanttRenderer.rowTop(rows, row));
	}

	/** Chart-space box of a drawing, or null when it is not shown. */
	static Rectangle2D bounds(CoordinatesConverter coord, RowHeights rows, RevisionedProjectionIndex projection,
			GanttDrawing drawing) {
		var origin = origin(coord, rows, projection, drawing.anchorTaskUniqueId(), drawing.anchorSide());
		if (origin == null) return null;
		return new Rectangle2D.Double(origin.getX() + drawing.x(), origin.getY() + drawing.y(), drawing.width(), drawing.height());
	}

	/** The topmost shown drawing under a chart point, or null. Later drawings paint on top. */
	static GanttDrawing hit(CoordinatesConverter coord, RowHeights rows, RevisionedProjectionIndex projection,
			java.awt.Point point) {
		if (coord == null || coord.getProject() == null || PrivacyDisplayMode.isMasked(coord.getProject())) return null;
		var drawings = coord.getProject().findGanttDrawings();
		if (drawings == null) return null;
		var list = drawings.getDrawings();
		for (int i = list.size() - 1; i >= 0; i--) {
			var box = bounds(coord, rows, projection, list.get(i));
			if (box == null) continue;
			if (list.get(i).kind() == GanttDrawing.Kind.LINE) {
				if (new Line2D.Double(box.getMinX(), box.getMinY(), box.getMaxX(), box.getMaxY())
						.ptSegDist(point.x, point.y) <= 4) return list.get(i);
			} else if (new Rectangle2D.Double(box.getX() - 3, box.getY() - 3, box.getWidth() + 6, box.getHeight() + 6)
					.contains(point)) return list.get(i);
		}
		return null;
	}

	private static void paintShape(Graphics2D g, GanttDrawing d, Point2D origin) {
		double x = origin.getX() + d.x(), y = origin.getY() + d.y(), w = d.width(), h = d.height();
		if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(x + w) || !Double.isFinite(y + h)) return;
		Color outline = new Color(d.lineColor(), true);
		if (d.kind() == GanttDrawing.Kind.LINE) {
			g.setColor(outline);
			g.draw(new Line2D.Double(x, y, x + w, y + h));
			return;
		}
		var rect = new Rectangle2D.Double(x, y, w, h);
		if (d.fillColor() != 0) {
			g.setColor(new Color(d.fillColor(), true));
			g.fill(rect);
		}
		g.setColor(outline);
		g.draw(rect);
		if (d.kind() == GanttDrawing.Kind.TEXT_BOX && !d.text().isEmpty()) {
			Graphics2D text = (Graphics2D) g.create();
			try {
				text.clip(rect);
				text.setFont(FontUtil.withJapaneseFallback(text.getFont(), d.text()));
				var metrics = text.getFontMetrics();
				double baseline = y + 2 + metrics.getAscent();
				for (var lines = d.text().lines().iterator(); baseline - metrics.getAscent() < y + h && lines.hasNext();) {
					String line = lines.next();
					text.drawString(line, (float)(x + 2), (float)baseline);
					baseline += metrics.getHeight();
				}
			} finally {
				text.dispose();
			}
		}
	}
}
