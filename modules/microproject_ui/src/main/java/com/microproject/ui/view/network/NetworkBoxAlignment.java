/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network;

import java.awt.geom.Rectangle2D;
import java.util.LinkedHashMap;
import java.util.Map;

import com.microproject.view.network.PertManualPositions.Position;

/** Alignment in unzoomed diagram coordinates. */
public enum NetworkBoxAlignment {
	LEFT, MIDDLE, RIGHT, TOP, BOTTOM, CENTER;

	record Box(Rectangle2D bounds, Position manualCenter) { }

	/**
	 * Move only the selected boxes and only on the alignment axis. A box's
	 * drawable bounds need not be centered on its nominal layout center.
	 */
	Map<Long, Position> plan(Map<Long, Box> selected) {
		if (selected.size() < 2) return Map.of();
		Rectangle2D envelope = null;
		for (Box box : selected.values()) {
			envelope = envelope == null ? (Rectangle2D) box.bounds().clone() : envelope.createUnion(box.bounds());
		}
		double alignment = coordinate(envelope);
		Map<Long, Position> moves = new LinkedHashMap<>();
		for (var entry : selected.entrySet()) {
			Box box = entry.getValue();
			double shift = alignment - coordinate(box.bounds());
			if (Math.abs(shift) <= 0.0001) continue;
			Position center = box.manualCenter();
			moves.put(entry.getKey(), switch (this) {
				case LEFT, RIGHT, CENTER -> new Position(center.x() + shift, center.y());
				case TOP, BOTTOM, MIDDLE -> new Position(center.x(), center.y() + shift);
			});
		}
		return moves;
	}

	private double coordinate(Rectangle2D bounds) {
		return switch (this) {
			case LEFT -> bounds.getMinX();
			case RIGHT -> bounds.getMaxX();
			case CENTER -> bounds.getCenterX();
			case TOP -> bounds.getMinY();
			case BOTTOM -> bounds.getMaxY();
			case MIDDLE -> bounds.getCenterY();
		};
	}
}
