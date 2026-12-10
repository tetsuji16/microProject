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
package com.microproject.model.availability;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.TreeMap;
import java.util.function.LongConsumer;

import com.microproject.interval.ValueObjectForInterval;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;

/** Snapshot of a resource's half-open availability rows, in the project clock. */
public final class DatedResourceCapacity {
	private record Span(long start, long end, double units, int order) { }

	private final NavigableMap<Long, Double> changes = new TreeMap<>();
	private final double initial;
	private final double ceiling;

	public DatedResourceCapacity(Resource resource) {
		Objects.requireNonNull(resource, "resource");
		AvailabilityTable table = resource.getAvailabilityTable();
		List<ValueObjectForInterval> rows = table == null ? List.of() : table.getList();
		if (rows.isEmpty()) {
			// ResourceImpl's usual scalar getter depends on the very table that is missing.
			double legacyUnits = resource instanceof ResourceImpl implementation
				? implementation.getGlobalResource().getMaximumUnits() : resource.getMaximumUnits();
			initial = Math.max(0D, legacyUnits);
			ceiling = initial;
			return;
		}

		initial = 0D; // Explicit rows do not lend their capacity to dates outside their bounds.
		double upperBound = 0D;
		NavigableMap<Long, List<Span>> boundaries = new TreeMap<>();
		int order = 0;
		for (ValueObjectForInterval row : rows) {
			if (row instanceof Availability available && row.getEnd() > row.getStart()) {
				double units = Math.max(0D, available.getMaximumUnits());
				var span = new Span(row.getStart(), row.getEnd(), units, order++);
				boundaries.computeIfAbsent(span.start(), ignored -> new ArrayList<>()).add(span);
				boundaries.computeIfAbsent(span.end(), ignored -> new ArrayList<>());
				upperBound = Math.max(upperBound, units);
			}
		}
		ceiling = upperBound;

		// A legacy overlap uses the latest-start covering row (last stored row on a tie).
		var active = new PriorityQueue<>(Comparator.comparingLong(Span::start).thenComparingInt(Span::order).reversed());
		double previous = initial;
		for (var boundary : boundaries.entrySet()) {
			long time = boundary.getKey();
			active.addAll(boundary.getValue());
			while (!active.isEmpty() && active.peek().end() <= time) active.remove();
			double current = active.isEmpty() ? 0D : active.peek().units();
			if (Double.compare(current, previous) != 0) changes.put(time, current);
			previous = current;
		}
	}

	public double unitsAt(long time) {
		var latest = changes.floorEntry(time);
		return latest == null ? initial : latest.getValue();
	}

	/** Conservative bound across all rows; a fitting slot is not guaranteed. */
	public double maximumPossibleUnits() {
		return ceiling;
	}

	/** Reports changes strictly inside the given span. Query its start with {@link #unitsAt(long)}. */
	public void forEachChange(long start, long end, LongConsumer visitor) {
		if (start < end)
			for (long time : changes.subMap(start, false, end, false).navigableKeySet()) visitor.accept(time);
	}
}
