/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.task.ProjectTaskKey;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.model.cache.RevisionedProjectionIndex;
import com.microproject.ui.view.timescale.CoordinatesConverter;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;

/** Paint the document's drawings once per chart, including its print/export copies. */
final class GanttDrawingLayer {
	private GanttDrawingLayer() {}

	static void paint(Graphics2D target, CoordinatesConverter coord, RevisionedProjectionIndex projection) {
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
				long uid = drawing.anchorTaskUniqueId();
				if (!ProjectTaskKey.isAssignedId(uid)) continue;
				var key = new ProjectTaskKey(project, projectId, uid);
				int row = projection.rowForKey(new ProjectionRowKey.TaskRow(key, 0));
				if (row < 0) continue; // Filtered/collapsed or no longer present.
				var node = projection.nodeAt(row);
				long start = node.getStart(), end = node.getEnd();
				if (start == 0 || end == 0) continue;
				double left = coord.toX(start);
				double anchor = drawing.anchorSide() == GanttDrawing.AnchorSide.START ? left
						: CoordinatesConverter.adaptSmallBarEndX(left, coord.toX(end), node, null);
				paintShape(g, drawing, anchor);
			}
		} finally {
			g.dispose();
		}
	}

	private static void paintShape(Graphics2D g, GanttDrawing d, double anchor) {
		double x = anchor + d.x(), y = d.y(), w = d.width(), h = d.height();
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
