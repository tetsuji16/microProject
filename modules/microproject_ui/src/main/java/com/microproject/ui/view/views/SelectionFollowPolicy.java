/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import com.microproject.ui.view.views.SelectedTasksTimescaleZoom.DateRange;

/**
 * Decides how far the chart moves to show the selected tasks. It prefers no movement, then
 * the shortest scroll, then a coarser scale. A scale it made coarser goes back towards the
 * one the user chose as soon as the selection allows it, and never becomes finer than that.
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

	/**
	 * The visible part of the chart. {@code userScale} is the scale the user chose; it is finer
	 * than {@code scale} only after following made the chart coarser.
	 */
	record View(int scale, int userScale, int scaleCount, double left, int width) {
	}

	/** {@code left} is measured at {@code scale} and may lie before the current origin. */
	record Placement(int scale, double left) {
	}

	/**
	 * @param all range of the whole selection
	 * @param last range of the task selected last; used alone when {@code all} does not fit
	 * @param lastIsSummary summary tasks never make the scale coarser
	 * @return the new placement, or null when the chart stays where it is
	 */
	static Placement place(Axis axis, View view, DateRange all, DateRange last, boolean lastIsSummary) {
		DateRange range = length(axis, view.userScale(), all) <= view.width() ? all : last;
		double start = axis.toX(view.scale(), range.start());
		double end = axis.toX(view.scale(), range.end());
		double right = view.left() + view.width();
		boolean fitsUserScale = length(axis, view.userScale(), range) <= view.width();
		if (view.scale() > view.userScale() && (fitsUserScale || !lastIsSummary)) {
			int finer = fitsUserScale ? view.userScale() : finestWithMargin(axis, view, range);
			if (finer < view.scale()) {
				// The task keeps its place on the screen as far as it still fits there.
				double free = view.width() - length(axis, finer, range);
				double margin = Math.min(fitsUserScale ? EDGE_MARGIN : view.width() * ZOOM_MARGIN_RATIO, free / 2);
				double offset = Math.clamp(start - view.left(), margin, free - margin);
				return new Placement(finer, axis.toX(finer, range.start()) - offset);
			}
		}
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
		int target = finestWithMargin(axis, view, range);
		double free = view.width() - length(axis, target, range);
		double margin = free < 0 ? EDGE_MARGIN : Math.min(view.width() * ZOOM_MARGIN_RATIO, free / 2);
		return new Placement(target, axis.toX(target, range.start()) - margin);
	}

	/** The finest scale coarser than the user's that shows the range with side margins, else the coarsest. */
	private static int finestWithMargin(Axis axis, View view, DateRange range) {
		int target = view.userScale() + 1;
		while (target < view.scaleCount() - 1
				&& length(axis, target, range) > view.width() * (1 - 2 * ZOOM_MARGIN_RATIO))
			target++;
		return target;
	}

	private static double length(Axis axis, int scale, DateRange range) {
		return axis.toX(scale, range.end()) - axis.toX(scale, range.start());
	}
}
