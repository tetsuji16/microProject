/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule.ccpm;

import java.io.Serializable;
import java.util.Objects;

import com.microproject.model.calendar.CalendarDefinition;
import com.microproject.model.calendar.WorkCalendar;

/** An isolated effective calendar definition captured for a CCPM plan generation. */
public final class FrozenCalendar implements Serializable {
	private static final long serialVersionUID = 1L;

	private final CalendarDefinition definition;

	private FrozenCalendar(CalendarDefinition definition) {
		this.definition = definition;
	}

	/** Captures weekly rules, inherited exceptions, recurrences, and dated work-week periods. */
	public static FrozenCalendar capture(WorkCalendar calendar) {
		Objects.requireNonNull(calendar, "calendar");
		try {
			return new FrozenCalendar(calendar.getConcreteInstance().clone());
		} catch (CloneNotSupportedException impossible) {
			throw new IllegalStateException("Calendar definition must be cloneable", impossible);
		}
	}

	/** Returns scheduled working milliseconds from start to end, preserving direction. */
	public long workingMillis(long start, long end) {
		if (end >= start) return definition.compare(end, start, false);
		return -definition.compare(start, end, false);
	}

	/** Returns an independent effective definition for persistence or inspection. */
	public CalendarDefinition copyDefinition() {
		try {
			return definition.clone();
		} catch (CloneNotSupportedException impossible) {
			throw new IllegalStateException("Calendar definition must be cloneable", impossible);
		}
	}
}
