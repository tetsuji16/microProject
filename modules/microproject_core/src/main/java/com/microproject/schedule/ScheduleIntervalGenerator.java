/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule;

import java.util.ArrayList;
import java.util.List;

/** Produces scheduled intervals for a callback. */
@FunctionalInterface
public interface ScheduleIntervalGenerator {
	void consumeIntervals(Object object, IntervalConsumer consumer);

	/** Produces the same intervals, each carrying its index and role among them. */
	default void consumeIdentifiedIntervals(Object object, IdentifiedIntervalConsumer consumer) {
		List<ScheduleInterval> intervals = new ArrayList<>();
		consumeIntervals(object, intervals::add);
		IntervalIdentity.assign(intervals, consumer);
	}
}
