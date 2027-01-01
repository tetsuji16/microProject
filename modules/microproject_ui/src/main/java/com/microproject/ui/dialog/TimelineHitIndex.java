/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.Point;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/** Z-ordered hit geometry from a single painted Timeline, never a copied picture. */
final class TimelineHitIndex<T> {
	private record Entry<T>(T task, Shape shape) { }
	private final List<Entry<T>> entries = new ArrayList<>();

	void record(T task, Shape shape) {
		entries.add(new Entry<>(Objects.requireNonNull(task), new Path2D.Double(shape)));
	}

	T hit(Point point, Predicate<T> stillVisible) {
		for (int i = entries.size() - 1; i >= 0; i--) {
			Entry<T> entry = entries.get(i);
			// Do not click through a stale foreground object onto one underneath it.
			if (entry.shape.contains(point)) return stillVisible.test(entry.task) ? entry.task : null;
		}
		return null;
	}

	static <T> List<T> selection(List<T> before, T hit, boolean control) {
		if (hit == null) return control ? List.copyOf(before) : List.of();
		if (!control) return List.of(hit);
		var next = new ArrayList<>(before);
		if (!next.removeIf(task -> task == hit)) next.add(hit);
		return List.copyOf(next);
	}
}
