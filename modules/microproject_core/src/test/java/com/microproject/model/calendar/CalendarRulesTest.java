/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.model.calendar;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CalendarRulesTest {
	private static WorkingCalendar calendar() {
		return WorkingCalendar.getInstanceBasedOn(CalendarService.getInstance().getDefaultInstance());
	}

	private static WorkDay day(int endHour) throws WorkRangeException {
		WorkDay day = new WorkDay();
		day.getWorkingHours().setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(endHour));
		return day;
	}

	@Test
	void equalRulesMatchWhateverTheObjectSharing() throws Exception {
		WorkingCalendar shared = calendar();
		WorkDay one = day(12);
		for (int weekday = 0; weekday < WorkWeek.DAYS_IN_WEEK; weekday++) shared.setWeekDay(weekday, one);
		shared.invalidate();
		CalendarRules before = CalendarRules.capture(shared);

		for (int weekday = 0; weekday < WorkWeek.DAYS_IN_WEEK; weekday++) shared.setWeekDay(weekday, day(12));
		shared.invalidate();
		assertNull(before.differenceFrom(CalendarRules.capture(shared)));
		shared.getConcreteInstance().getWeekDay(1).getWorkingHours().duration = 1L; // a cached value, not a rule
		assertNull(before.differenceFrom(CalendarRules.capture(shared)));
	}

	@Test
	void changedWeekdayAndExceptionAreReported() throws Exception {
		WorkingCalendar calendar = calendar();
		CalendarRules before = CalendarRules.capture(calendar);
		calendar.setWeekDay(1, day(12));
		calendar.invalidate();
		CalendarRules shorter = CalendarRules.capture(calendar);
		assertTrue(before.differenceFrom(shorter).startsWith("weekday 2"));

		calendar.addOrReplaceException(new WorkDay(1_900_000_000_000L));
		assertNotNull(shorter.differenceFrom(CalendarRules.capture(calendar)));
	}
}
