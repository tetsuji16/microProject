/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule;

/** Callback receiving each scheduled interval together with its identity. */
@FunctionalInterface
public interface IdentifiedIntervalConsumer {
	void consumeInterval(ScheduleInterval interval, IntervalIdentity identity);
}
