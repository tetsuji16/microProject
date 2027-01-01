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

import com.microproject.gantt.geometry.MilestoneBounds;

import java.awt.Shape;
import java.awt.geom.Rectangle2D;

import com.microproject.view.configuration.GraphicConfiguration;
import static com.microproject.ui.view.graph.GestureState.*;
import com.microproject.ui.view.graph.GestureState;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.model.task.Task;
import com.microproject.schedule.ScheduleInterval;

/**
 * Shared geometry helper for Gantt selection and hit-test rectangles.
 */
final class GanttSelectionGeometrySupport {

	private final GraphicNode node;
	private final CoordinatesConverter coord;
	private final GanttUI ui;
	private final GraphicConfiguration config;
	private final double x0;
	private final double x;
	private final GestureState state;
	private final boolean selectedIntervalIsFirst;
	private final ScheduleInterval selectedInterval;

	GanttSelectionGeometrySupport(GraphicNode node, CoordinatesConverter coord, GanttUI ui, GraphicConfiguration config,
			double x0, double x, GestureState state, boolean selectedIntervalIsFirst, ScheduleInterval selectedInterval) {
		this.node = node;
		this.coord = coord;
		this.ui = ui;
		this.config = config;
		this.x0 = x0;
		this.x = x;
		this.state = state;
		this.selectedIntervalIsFirst = selectedIntervalIsFirst;
		this.selectedInterval = selectedInterval;
	}

	Shape createBarShadowBounds() {
		if (node == null || coord == null || ui == null || config == null) {
			return null;
		}
		double deltaX = x - x0;
		double xStart = getSelectionStartForNode(node, coord, config, barShape().height());
		if (state == PROGRESS_BAR_MOVE) {
			double completedX = coord.toX(node.getCompleted());
			return new Rectangle2D.Double(
					xStart,
					barY(node) + barShape().offset() + (barShape().height() - config.getGanttProgressBarHeight()) / 2.0d,
					completedX - xStart + deltaX,
					config.getGanttProgressBarHeight());
		}
		double xEnd = (selectedIntervalIsFirst && state == BAR_MOVE)
				? getSelectionEndForNode(node, coord, config, barShape().height())
				: getSelectionEndForInterval(node, coord, config, selectedInterval, barShape().height());
		double w = xEnd - xStart;
		switch (state) {
		case BAR_MOVE:
			return new Rectangle2D.Double(xStart + deltaX, barY(node) + barShape().offset(), w, barShape().height());
		case BAR_MOVE_START:
			return new Rectangle2D.Double(xStart + deltaX, barY(node) + barShape().offset(), w - deltaX, barShape().height());
		case BAR_MOVE_END:
			return new Rectangle2D.Double(xStart, barY(node) + barShape().offset(), w + deltaX, barShape().height());
		default:
			return null;
		}
	}

	Rectangle2D createLinkSelectionShadowBounds() {
		if (node == null || coord == null || ui == null || config == null) {
			return null;
		}
		double xStart = getSelectionStartForNode(node, coord, config, barShape().height());
		double xEnd = getSelectionEndForNode(node, coord, config, barShape().height());
		return new Rectangle2D.Double(xStart, barY(node) + barShape().offset(), xEnd - xStart, barShape().height());
	}

	double getSelectionStartForNode() {
		return getSelectionStartForNode(node, coord, config, barShape().height());
	}

	double getSelectionEndForNode() {
		return getSelectionEndForNode(node, coord, config, barShape().height());
	}

	double getSelectionEndForInterval() {
		return getSelectionEndForInterval(node, coord, config, selectedInterval, barShape().height());
	}

	double getLinkOriginX() {
		if (node == null || coord == null || config == null) {
			return 0.0d;
		}
		long start = selectedIntervalIsFirst || selectedInterval == null ? node.getStart() : selectedInterval.getStart();
		double xStart = coord.toX(start);
		double xEnd = selectedIntervalIsFirst ? getSelectionEndForNode() : getSelectionEndForInterval();
		return (xStart + xEnd) / 2.0d;
	}

	double getLinkOriginY() {
		if (node == null || ui == null) {
			return 0.0d;
		}
		return barY(node) + barShape().offset() + barShape().height() / 2.0d;
	}

	private GanttRenderer.BarShape barShape() {
		return ui.getGanttRenderer().barShapeFor(node);
	}

	static double getSelectionEndForNode(GraphicNode node, CoordinatesConverter coord, GraphicConfiguration config, double shapeHeight) {
		if (isMilestoneNode(node)) {
			return milestoneSelectionEnd(coord.toX(node.getStart()), shapeHeight, config.getSelectionSquare());
		}
		return CoordinatesConverter.adaptSmallBarEndX(coord.toX(node.getStart()), coord.toX(node.getEnd()), node, config);
	}

	static double getSelectionEndForInterval(GraphicNode node, CoordinatesConverter coord, GraphicConfiguration config, ScheduleInterval interval, double shapeHeight) {
		if (node == null || coord == null || config == null || interval == null) {
			return 0.0d;
		}
		if (interval != null && interval.getEnd() == interval.getStart() && isMilestoneNode(node)) {
			return milestoneSelectionEnd(coord.toX(interval.getStart()), shapeHeight, config.getSelectionSquare());
		}
		return coord.toX(interval.getEnd());
	}

	static double getSelectionStartForNode(GraphicNode node, CoordinatesConverter coord, GraphicConfiguration config, double shapeHeight) {
		double x = coord.toX(node.getStart());
		if (!isMilestoneNode(node)) {
			return x;
		}
		return milestoneSelectionStart(x, shapeHeight, config.getSelectionSquare());
	}

	static boolean isMilestoneNode(GraphicNode node) {
		if (node == null || node.getNode() == null || !(node.getNode().getImpl() instanceof Task)) {
			return false;
		}
		return ((Task) node.getNode().getImpl()).isMilestone();
	}

	static double getMilestoneSelectionEnd(double xCenter, GraphicNode node, GraphicConfiguration config, double shapeHeight) {
		return milestoneSelectionEnd(xCenter, shapeHeight, config.getSelectionSquare());
	}

	static double milestoneSelectionStart(double xCenter, double shapeHeight, double selectionSquare) {
		return MilestoneBounds.at(xCenter, shapeHeight, selectionSquare).left();
	}

	static double milestoneSelectionEnd(double xCenter, double shapeHeight, double selectionSquare) {
		return MilestoneBounds.at(xCenter, shapeHeight, selectionSquare).right();
	}

	private double barY(GraphicNode node) {
		int row = ui.getGraph().getCache().getVisibleNodes().getProjectionIndex().rowForNode(node);
		return row < 0 ? Double.NaN : ui.getBarY(row);
	}
}
