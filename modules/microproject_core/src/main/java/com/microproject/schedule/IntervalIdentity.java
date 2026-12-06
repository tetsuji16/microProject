/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule;

import java.util.List;

/**
 * Identity of one interval produced for a schedule: its zero-based position in
 * generation order and its role among its siblings. The identity is assigned when
 * the intervals are generated, so callers never have to count intervals.
 */
public record IntervalIdentity(int index, IntervalRole role) {

	public IntervalIdentity {
		if (index < 0) throw new IllegalArgumentException("index must not be negative: " + index);
		if (role == null) throw new IllegalArgumentException("role must not be null");
	}

	/** Identity of the interval at {@code index} among {@code count} intervals. */
	public static IntervalIdentity of(int index, int count) {
		if (count <= 0 || index >= count) throw new IllegalArgumentException("index " + index + " out of range for count " + count);
		IntervalRole role = count == 1 ? IntervalRole.SINGLE
				: index == 0 ? IntervalRole.FIRST
				: index == count - 1 ? IntervalRole.LAST
				: IntervalRole.MIDDLE;
		return new IntervalIdentity(index, role);
	}

	/** True for the first (or only) interval. */
	public boolean isFirst() {
		return index == 0;
	}

	/**
	 * The one place that attaches identities: hands every interval of {@code intervals}, in order,
	 * to {@code consumer} together with its identity.
	 */
	public static void assign(List<ScheduleInterval> intervals, IdentifiedIntervalConsumer consumer) {
		int count = intervals.size();
		for (int i = 0; i < count; i++) {
			consumer.consumeInterval(intervals.get(i), of(i, count));
		}
	}
}
