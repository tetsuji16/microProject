/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.model.calendar;

import java.util.ArrayList;
import java.util.List;

/**
 * An independent copy of the effective working-time rules of one calendar. It compares rule values
 * only: how the calendar shares objects or caches durations does not matter (#3462).
 */
public final class CalendarRules {
	private final WorkDay[] weekDays = new WorkDay[WorkWeek.DAYS_IN_WEEK];
	private final WorkDay[] exceptionDays;
	private final List<WorkWeekPeriod> workWeekPeriods = new ArrayList<>();
	private final List<RecurringCalendarException> recurringExceptions = new ArrayList<>();

	private CalendarRules(CalendarDefinition definition) {
		for (int day = 0; day < weekDays.length; day++) {
			WorkDay weekDay = definition.getWeekDay(day);
			weekDays[day] = weekDay == null ? null : weekDay.clone();
		}
		exceptionDays = definition.getExceptionDays();
		for (WorkWeekPeriod period : definition.getWorkWeekPeriods()) workWeekPeriods.add(period.clone());
		for (RecurringCalendarException exception : definition.getRecurringExceptions())
			recurringExceptions.add(exception.clone());
	}

	public static CalendarRules capture(WorkCalendar calendar) {
		return new CalendarRules(calendar.getConcreteInstance());
	}

	/** Names the first kind of rule that differs, or returns {@code null} when all rules are equal. */
	public String differenceFrom(CalendarRules other) {
		for (int day = 0; day < weekDays.length; day++)
			if (!WorkingCalendar.sameWorkDay(weekDays[day], other.weekDays[day]))
				return "weekday " + (day + 1) + ": " + describe(weekDays[day]) + " / " + describe(other.weekDays[day]);
		if (!WorkingCalendar.sameWorkDays(exceptionDays, other.exceptionDays)) return "exception days";
		if (!WorkingCalendar.sameWorkWeekPeriods(workWeekPeriods, other.workWeekPeriods)) return "work weeks";
		if (!WorkingCalendar.sameRecurringExceptions(recurringExceptions, other.recurringExceptions))
			return "recurring exceptions";
		return null;
	}

	private static String describe(WorkDay day) {
		return day == null ? "none" : day.getWorkingHours().getIntervals().stream().filter(java.util.Objects::nonNull)
			.map(range -> range.getStart() + "-" + range.getEnd()).toList().toString();
	}
}
