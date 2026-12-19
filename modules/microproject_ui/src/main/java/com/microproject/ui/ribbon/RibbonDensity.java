/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.ui.ribbon;

/**
 * How much of a command group stays on the ribbon.  The standard desktop window
 * is typically 1024-1200 px wide; treating every width below 1200 as compact
 * hid too many commands even when the full band set still fit, so the measured
 * band widths, not a width bucket, decide the final presentation.
 */
enum RibbonDensity {
	FULL(Integer.MIN_VALUE, false),
	COMPACT(Integer.MIN_VALUE, true),
	/** Keeps primary commands direct while moving secondary commands into one band overflow. */
	PRIORITY_COMPACT(50, true),
	/** A proxy represents one command group; it never represents a whole tab. */
	COLLAPSED(Integer.MAX_VALUE, false);

	private final int collapsedPriority;
	private final boolean compacted;

	RibbonDensity(int collapsedPriority, boolean compacted) {
		this.collapsedPriority = collapsedPriority;
		this.compacted = compacted;
	}

	static RibbonDensity forWidth(int width) {
		// Width buckets are not an Office ribbon policy.  Locale, DPI and the
		// actual command set determine the required width, so buildTabBody()
		// selects the first presentation that measures within the client area.
		return FULL;
	}

	boolean isCompacted() {
		return compacted;
	}

	boolean collapses(int priority) {
		return priority <= collapsedPriority;
	}

}
