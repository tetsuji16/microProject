/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

import com.microproject.ui.util.GanttColorPalette;

/** Paints resolved task marks without access to rows, tasks, preferences or the active view. */
final class GanttShapePainter {
	private static final Stroke PROGRESS_BAR_STROKE = new BasicStroke(1.25f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

	private GanttShapePainter() {}

	private static void fill(Graphics2D graphics, Shape shape, Paint paint) {
		if (paint instanceof Color color) graphics.setColor(color);
		else graphics.setPaint(paint);
		graphics.fill(shape);
	}

	static void drawMilestone(String shapeName, Graphics2D g2, double size, double x, double y,
			Color fillColor, Color strokeColor) {
		Shape path = GanttRendererSupport.individualMilestoneShape(shapeName, size, x, y);
		if (path == null)
			return;
		Color oldColor = g2.getColor();
		Paint oldPaint = g2.getPaint();
		try {
			g2.setColor(fillColor);
			g2.fill(path);
			g2.setColor(strokeColor);
			g2.draw(path);
		} finally {
			g2.setColor(oldColor);
			g2.setPaint(oldPaint);
		}
	}

	static void paintCapsule(Graphics2D g2, Rectangle2D bounds, Color fillColor, Color accentColor,
			boolean backgroundLayer, GanttColorPalette palette, boolean texture) {
		if (g2 == null || bounds == null)
			return;

		Paint oldPaint = g2.getPaint();
		Color oldColor = g2.getColor();
		double arc = Math.min(bounds.getHeight(), bounds.getWidth());
		try {
			RoundRectangle2D outer = new RoundRectangle2D.Double(
					bounds.getX(),
					bounds.getY(),
					bounds.getWidth(),
					bounds.getHeight(),
					arc,
					arc);
			Paint outerPaint = palette.createBarPaint(fillColor, bounds, backgroundLayer, texture);
			fill(g2, outer, outerPaint);

			if (!backgroundLayer)
				return;

			double inset = Math.max(0.75d, bounds.getHeight() * 0.12d);
			double innerWidth = Math.max(1.0d, bounds.getWidth() - inset * 2.0d);
			double innerHeight = Math.max(1.0d, bounds.getHeight() - inset * 2.0d);
			RoundRectangle2D inner = new RoundRectangle2D.Double(
					bounds.getX() + inset,
					bounds.getY() + inset,
					innerWidth,
					innerHeight,
					Math.min(innerHeight, innerWidth),
					Math.min(innerHeight, innerWidth));
			Paint innerPaint = palette.createBarPaint(fillColor, inner.getBounds2D(), false, texture);
			fill(g2, inner, innerPaint);

			g2.setColor(accentColor);
			g2.draw(inner);
		} finally {
			g2.setColor(oldColor);
			g2.setPaint(oldPaint);
		}
	}

	static void paintSummary(Graphics2D g2, Rectangle2D bounds, Color barColor, Color progressColor,
			Color accentColor, double progressRatio, GanttColorPalette palette, boolean texture) {
		if (g2 == null || bounds == null)
			return;

		Paint oldPaint = g2.getPaint();
		Color oldColor = g2.getColor();
		try {
			Color baseColor = barColor == null ? palette.getProjectLineColor() : barColor;
			Color progressBaseColor = palette.getSummaryProgressColor(progressColor == null ? baseColor : progressColor);
			Color summaryFill = palette.getSummaryBackgroundColor(baseColor);
			Color summaryStroke = accentColor == null ? baseColor : accentColor;
			Rectangle2D backgroundBand = new Rectangle2D.Double(
					bounds.getX(),
					bounds.getY(),
					bounds.getWidth(),
					bounds.getHeight());
			Paint backgroundPaint = palette.createBarPaint(summaryFill, bounds, false, texture);
			fill(g2, backgroundBand, backgroundPaint);

			Rectangle2D progressBounds = GanttBarSupport.summaryProgressBounds(bounds, progressRatio);
			if (progressBounds != null) {
				Rectangle2D progressBand = new Rectangle2D.Double(
						progressBounds.getX(),
						progressBounds.getY(),
						progressBounds.getWidth(),
						progressBounds.getHeight());
				Paint progressPaint = palette.createBarPaint(progressBaseColor, progressBand.getBounds2D(), false, texture);
				fill(g2, progressBand, progressPaint);
				paintProgressIndicator(g2, progressBand);
			}

			g2.setColor(summaryStroke);
			g2.draw(backgroundBand);
		} finally {
			g2.setColor(oldColor);
			g2.setPaint(oldPaint);
		}
	}

	static void paintProgressIndicator(Graphics2D g2, Rectangle2D bounds) {
		if (g2 == null || bounds == null || bounds.getWidth() <= 0.0d)
			return;
		Color oldColor = g2.getColor();
		Paint oldPaint = g2.getPaint();
		Stroke oldStroke = g2.getStroke();
		try {
			double inset = Math.min(2.0d, bounds.getWidth() / 2.0d);
			double startX = bounds.getX() + inset;
			double endX = Math.max(startX, bounds.getMaxX() - inset);
			g2.setColor(Color.BLACK);
			g2.setStroke(PROGRESS_BAR_STROKE);
			g2.draw(new Line2D.Double(startX, bounds.getCenterY(), endX, bounds.getCenterY()));
		} finally {
			g2.setColor(oldColor);
			g2.setPaint(oldPaint);
			g2.setStroke(oldStroke);
		}
	}

}
