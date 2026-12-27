/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import com.microproject.ui.view.views.SelectedTasksTimescaleZoom.DateRange;

/**
 * Decides how far the chart moves to show the selected tasks. It prefers no movement, then
 * the shortest scroll, then a coarser scale; it never zooms in, because alternating between
 * short and long tasks would keep changing the scale.
 */
final class SelectionFollowPolicy {
	static final int EDGE_MARGIN = 24;
	static final double ZOOM_MARGIN_RATIO = 0.15;

	private SelectionFollowPolicy() {
	}

	/** Horizontal position of a time at one of the available scales. */
	@FunctionalInterface
	interface Axis {
		double toX(int scale, long time);
	}

	/** The visible part of the chart: current scale, number of scales, left edge and width. */
	record View(int scale, int scaleCount, double left, int width) {
	}

	/** {@code left} is measured at {@code scale} and may lie before the current origin. */
	record Placement(int scale, double left) {
	}

	/**
	 * @param all range of the whole selection
	 * @param last range of the task selected last; used alone when {@code all} does not fit
	 * @param lastIsSummary summary tasks never change the scale
	 * @return the new placement, or null when the chart stays where it is
	 */
	static Placement place(Axis axis, View view, DateRange all, DateRange last, boolean lastIsSummary) {
		DateRange range = length(axis, view.scale(), all) <= view.width() ? all : last;
		double start = axis.toX(view.scale(), range.start());
		double end = axis.toX(view.scale(), range.end());
		double right = view.left() + view.width();
		if (start >= view.left() && end <= right)
			return null;
		double length = end - start;
		if (length <= view.width()) {
			double margin = Math.min(EDGE_MARGIN, (view.width() - length) / 2);
			return new Placement(view.scale(), start < view.left() ? start - margin : end + margin - view.width());
		}
		int coarsest = view.scaleCount() - 1;
		if (lastIsSummary || view.scale() >= coarsest)
			return start >= view.left() && start < right ? null
					: new Placement(view.scale(), start - EDGE_MARGIN);
		int target = view.scale() + 1;
		while (target < coarsest
				&& length(axis, target, range) > view.width() * (1 - 2 * ZOOM_MARGIN_RATIO))
			target++;
		double free = view.width() - length(axis, target, range);
		double margin = free < 0 ? EDGE_MARGIN : Math.min(view.width() * ZOOM_MARGIN_RATIO, free / 2);
		return new Placement(target, axis.toX(target, range.start()) - margin);
	}

	private static double length(Axis axis, int scale, DateRange range) {
		return axis.toX(scale, range.end()) - axis.toX(scale, range.start());
	}
}
