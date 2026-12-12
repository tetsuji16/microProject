// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import java.util.ArrayList;
import java.util.List;
import com.microproject.model.calendar.WorkingCalendar;

/** Calendars from aggregate-only projects, including ones not currently referenced by a task. */
public final class LegacyAggregateCalendars {
	private final List<WorkingCalendar> calendars = new ArrayList<>();
	public void add(WorkingCalendar calendar) { calendars.add(calendar); }
	public List<WorkingCalendar> calendars() { return List.copyOf(calendars); }
}
