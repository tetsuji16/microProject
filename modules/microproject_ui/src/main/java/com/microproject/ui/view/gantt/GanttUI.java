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

import java.awt.Point;

import com.microproject.ui.view.graph.GraphUI;
import com.microproject.ui.view.graph.GraphZone;
import com.microproject.ui.view.model.cache.GraphicDependency;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.model.task.Task;

/**
 *
 */
public class GanttUI extends GraphUI{
	private static final long serialVersionUID = -5650277887013240824L;

	public static final int PROGRESS_BAR_ZONE_ID=1;
	/**
	 *
	 */
	public GanttUI(Gantt gantt) {
		super(gantt,new GanttRenderer(gantt));
		interactor=new GanttInteractor(this);
	}

	public GanttRenderer getGanttRenderer() {
		return (GanttRenderer)graphRenderer;
	}

	public GanttInteractor getInteractor() {
		return (GanttInteractor) interactor;
	}





	@Override
	public GraphZone getLinkAt(double x, double y) {
		var renderer = getGanttRenderer();
		if (!renderer.prepareLinkHitTest()) return null;
		return super.getLinkAt(x, y);
	}

	@Override
	protected java.awt.Shape linkHitPath(GraphicDependency dependency) {
		return getGanttRenderer().paintedLinkPath(dependency);
	}


    public double getBarY(int row){
		return ((Gantt)graph).getRowHeights().contentYOf(row)+config.getGanttBarYOffset();
    }

	public GraphZone getNodeAt(double x,double y){
		if (!getGanttRenderer().isBarProjectionCurrent()) return null;
		int row=getRowAt(y);
		if (row<0||row>=graph.getModel().getCache().getSize()) return null;
		GraphicNode node=(GraphicNode)graph.getModel().getCache().getElementAt(row);
		var shape = getGanttRenderer().barShapeFor(node);
		double y0=getBarY(row)+shape.offset();
		double h=shape.height();
		double delta=config.getSelectionSquare();
		if (y<y0/*-delta*/||y>y0/*+delta*/+h) return null;
		CoordinatesConverter coord=getCoord();
		double t=coord.toTime(x);
		double deltat=coord.toDuration(delta);
		GanttRenderer renderer = getGanttRenderer();
		GraphZone zone = new GraphZone();
		if (((Gantt) graph).isProgressLineEnabled()
				&& renderer.shouldIncludeInProgressLine(node)
				&& isWithinProgressLineHitTarget(renderer, node, x, y)) {
			zone.setObject(node);
			zone.setZoneId(PROGRESS_BAR_ZONE_ID);
			return zone;
		}
		if  (node.contains(t,deltat,deltat,coord)==null) return null;
		double progessH=config.getGanttProgressBarHeight();
		zone.setObject(node);
		if (y>=y0+h/2-progessH/2&&y<y0+h/2+progessH/2) zone.setZoneId(PROGRESS_BAR_ZONE_ID);
		return zone;


    }

	/**
	 * A short zero-progress bar can have its apparent center claimed by the
	 * existing progress hit box. Find an addressable upper-edge link target
	 * on that exact displayed bar, without changing either hit region.
	 */
	Point compactBarLinkMarkerAt(Point pointer, GraphZone hoveredZone) {
		if (hoveredZone == null || getInteractor().isReadOnly() || getInteractor().isSplitMode()
				|| !(hoveredZone.getObject() instanceof GraphicNode node)
				|| !(node.getNode().getImpl() instanceof Task task)
				|| task.isMilestone() || task.isWbsParent() || task.isInSubproject()
				|| task.isReadOnly() || !node.isLinkable() || node.getIntervalCount() != 1
				|| node.getCompleted() != node.getStart()) return null;
		CoordinatesConverter coord = getCoord();
		double startX = coord.toX(node.getStart());
		double endX = CoordinatesConverter.adaptSmallBarEndX(startX, coord.toX(node.getEnd()), node, config);
		int centerX = (int) Math.round((startX + endX) / 2.0d);
		// Leave enough painted body to mark three independently visible pixels.
		// Use the same forward hit tolerance as the zero-progress drag.
		if (centerX - 1 < startX || centerX + 1 >= endX
				|| pointer.x < startX || pointer.x >= endX
				|| coord.toTime(centerX) > node.getStart() + coord.toDuration(config.getSelectionProgress1())) return null;
		int row = getRowAt(pointer.y);
		var shape = getGanttRenderer().barShapeFor(node);
		double top = getBarY(row) + shape.offset();
		double centerY = top + shape.height() / 2.0d;
		if (!matchesNodeZone(centerX, (int) Math.round(centerY), node, PROGRESS_BAR_ZONE_ID)) return null;
		int firstY = (int) Math.ceil(top);
		// Prefer a pixel just inside the upper edge; never point to the
		// progress-line halo, a neighbouring bar, or outside the viewport.
		for (int y = firstY + 1; y < centerY; y++) {
			if (!((Gantt) graph).getVisibleRect().contains(centerX - 1, y, 3, 1)) continue;
			if (matchesNodeZone(centerX - 1, y, node, 0)
					&& matchesNodeZone(centerX, y, node, 0) && matchesNodeZone(centerX + 1, y, node, 0)) {
				return new Point(centerX, y);
			}
		}
		return null;
	}

	private boolean matchesNodeZone(int x, int y, GraphicNode node, int zoneId) {
		GraphZone hit = getNodeAt(x, y);
		return hit != null && hit.getObject() == node && hit.getZoneId() == zoneId;
	}

	/**
	 * Returns the task represented by a visible Gantt row without requiring the
	 * pointer to be over its bar.  Selection uses this row-level hit target;
	 * editing gestures continue to use {@link #getNodeAt(double, double)} so a
	 * click in calendar whitespace can never start moving a task bar.
	 */
	public GraphicNode getTaskRowAt(double y) {
		Gantt gantt = (Gantt) graph;
		int row = getRowAt(y);
		if (row < 0 || graph.getModel().getCache() == null || row >= graph.getModel().getCache().getSize()) {
			return null;
		}
		Object element = graph.getModel().getCache().getElementAt(row);
		return element instanceof GraphicNode node ? node : null;
	}

	/** Returns -1 for y coordinates outside the actual row area. */
	public int getRowAt(double y) {
		Gantt gantt = (Gantt) graph;
		if (gantt.getCache() == null || y < 0 || y >= gantt.getRowHeights().totalHeight(Gantt.knownRowCount(gantt.getCache().getSize(), gantt.getRowHeights()))) return -1;
		return gantt.getRowHeights().rowAt((int) Math.floor(y));
	}



	public CoordinatesConverter getCoord() {
		return ((GanttParams)graphRenderer.getGraphInfo()).getCoord();
	}

	private boolean isWithinProgressLineHitTarget(GanttRenderer renderer, GraphicNode node, double x, double y) {
		Task task = (Task) node.getNode().getImpl();
		double radius = Math.max(config.getSelectionSquare(),
			Math.max(config.getGanttProgressBarHeight() / 2.0d, 4.0d));
		return isWithinProgressLineHitTarget(x, y,
			renderer.getProgressLineX(getCoord(), task), renderer.getProgressLineY(node), radius);
	}

	static boolean isWithinProgressLineHitTarget(double x, double y,
			double progressX, double progressY, double radius) {
		return Math.abs(x - progressX) <= radius && Math.abs(y - progressY) <= radius;
	}
}

