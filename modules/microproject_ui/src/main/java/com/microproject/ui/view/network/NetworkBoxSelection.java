/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network;

import java.awt.geom.Rectangle2D;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Session-only selection; a layout/cache rebuild may replace every GraphicNode. */
final class NetworkBoxSelection {
	enum Direction { LEFT, RIGHT, UP, DOWN }
	enum Edge { TOP, BOTTOM, LEFT, RIGHT }
	private final LinkedHashSet<Long> selected = new LinkedHashSet<>();
	private Long focused;

	Set<Long> ids() { return Set.copyOf(selected); }
	boolean contains(long id) { return selected.contains(id); }
	Long focus() { return focused; }

	/** Moves the focus to an already selected box. */
	boolean focus(Long id) {
		if (!selected.contains(id) || id.equals(focused)) return false;
		focused = id;
		return true;
	}

	boolean select(Long id) {
		if (id == null ? selected.isEmpty() : selected.size() == 1 && selected.contains(id)) return false;
		selected.clear();
		if (id != null) selected.add(id);
		focused = id;
		return true;
	}

	boolean toggle(Long id) {
		if (id == null) return false;
		if (selected.remove(id)) {
			if (id.equals(focused)) focused = selected.isEmpty() ? null : selected.getLast();
		} else {
			selected.add(id);
			focused = id;
		}
		return true;
	}

	boolean retain(Set<Long> visible) {
		boolean changed = selected.retainAll(visible);
		if (focused != null && !selected.contains(focused)) focused = selected.isEmpty() ? null : selected.getLast();
		return changed;
	}

	boolean move(Map<Long, Rectangle2D> visible, Direction direction, boolean extend) {
		boolean changed = retain(visible.keySet());
		return goTo(destination(visible, direction), extend) || changed;
	}

	boolean jump(Map<Long, Rectangle2D> visible, Edge edge, boolean extend) {
		boolean changed = retain(visible.keySet());
		return goTo(edgeBox(visible, edge), extend) || changed;
	}

	private boolean goTo(Long next, boolean extend) {
		if (next == null) return false;
		if (!extend) return select(next);
		boolean needsPaint = selected.add(next) || !next.equals(focused);
		focused = next;
		return needsPaint;
	}

	/** Ties: Top takes the leftmost box, Bottom the rightmost, Left the top one, Right the bottom one; then the lowest (highest) ID. */
	private static Long edgeBox(Map<Long, Rectangle2D> visible, Edge edge) {
		Comparator<Map.Entry<Long, Rectangle2D>> vertical = Comparator.comparingDouble(entry -> entry.getValue().getCenterY());
		Comparator<Map.Entry<Long, Rectangle2D>> horizontal = Comparator.comparingDouble(entry -> entry.getValue().getCenterX());
		Comparator<Map.Entry<Long, Rectangle2D>> order = (edge == Edge.TOP || edge == Edge.BOTTOM
			? vertical.thenComparing(horizontal) : horizontal.thenComparing(vertical)).thenComparing(Map.Entry::getKey);
		var boxes = visible.entrySet().stream();
		return (edge == Edge.TOP || edge == Edge.LEFT ? boxes.min(order) : boxes.max(order)).map(Map.Entry::getKey).orElse(null);
	}

	private Long destination(Map<Long, Rectangle2D> visible, Direction direction) {
		Rectangle2D from = focused == null ? null : visible.get(focused);
		if (from == null) {
			return visible.entrySet().stream().min(Comparator
				.<Map.Entry<Long, Rectangle2D>>comparingDouble(entry -> entry.getValue().getCenterY())
				.thenComparingDouble(entry -> entry.getValue().getCenterX())
				.thenComparingLong(Map.Entry::getKey)).map(Map.Entry::getKey).orElse(null);
		}
		return visible.entrySet().stream()
			.filter(entry -> ahead(from, entry.getValue(), direction))
			.min(Comparator.<Map.Entry<Long, Rectangle2D>>comparingDouble(entry -> distance(from, entry.getValue()))
				.thenComparingLong(Map.Entry::getKey))
			.map(Map.Entry::getKey).orElse(null);
	}

	private static boolean ahead(Rectangle2D from, Rectangle2D target, Direction direction) {
		return switch (direction) {
			case LEFT -> target.getCenterX() < from.getCenterX();
			case RIGHT -> target.getCenterX() > from.getCenterX();
			case UP -> target.getCenterY() < from.getCenterY();
			case DOWN -> target.getCenterY() > from.getCenterY();
		};
	}

	private static double distance(Rectangle2D a, Rectangle2D b) {
		return java.awt.geom.Point2D.distanceSq(a.getCenterX(), a.getCenterY(), b.getCenterX(), b.getCenterY());
	}
}
