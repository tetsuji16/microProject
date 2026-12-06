/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule;

/** Position of one interval inside the ordered intervals of a single schedule. */
public enum IntervalRole {
	/** The only interval of the schedule. */
	SINGLE,
	/** The first of several intervals. */
	FIRST,
	/** Neither the first nor the last of several intervals. */
	MIDDLE,
	/** The last of several intervals. */
	LAST
}
