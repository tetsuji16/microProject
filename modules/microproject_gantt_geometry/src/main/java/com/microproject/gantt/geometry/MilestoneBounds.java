// MIT License
// Copyright (c) 2026 microProject
package com.microproject.gantt.geometry;

/** Horizontal edges shared by selection handles and dependency anchors. */
public record MilestoneBounds(double left, double right) {
	public static MilestoneBounds at(double center, double shapeHeight, double selectionWidth) {
		double half = Math.max(shapeHeight, selectionWidth) / 2.0;
		return new MilestoneBounds(center - half, center + half);
	}
}
