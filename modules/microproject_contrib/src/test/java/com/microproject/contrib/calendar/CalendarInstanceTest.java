/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.contrib.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;

import org.jdesktop.swing.calendar.DateSpan;
import org.junit.jupiter.api.Test;

/** The single contrib calendar factory keeps returning a GMT calendar regardless of the default zone. */
class CalendarInstanceTest {
	@Test
	void calendarInstanceUsesGmtRegardlessOfDefaultTimeZone() {
		TimeZone previous = TimeZone.getDefault();
		try {
			TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
			GregorianCalendar calendar = JXXMonthView.calendarInstance();
			assertEquals("GMT", calendar.getTimeZone().getID());
		} finally {
			TimeZone.setDefault(previous);
		}
	}

	@Test
	void weekdayDuplicatesAreEliminatedByTheGmtWeekday() {
		TimeZone previous = TimeZone.getDefault();
		try {
			TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
			GregorianCalendar tuesdayEvening = JXXMonthView.calendarInstance();
			tuesdayEvening.clear();
			tuesdayEvening.set(2026, Calendar.JUNE, 2, 20, 0, 0); // Wednesday morning in Tokyo
			ContribIntervals intervals = new ContribIntervals();
			intervals.add(new DateSpan(tuesdayEvening.getTimeInMillis(), tuesdayEvening.getTimeInMillis()));

			boolean[] wednesdayOnly = new boolean[7];
			wednesdayOnly[Calendar.WEDNESDAY - 1] = true;
			intervals.eliminateWeekdayDuplicates(wednesdayOnly);
			assertEquals(1, intervals.size(), "the GMT weekday is Tuesday, so a Wednesday filter keeps it");

			boolean[] tuesdayOnly = new boolean[7];
			tuesdayOnly[Calendar.TUESDAY - 1] = true;
			intervals.eliminateWeekdayDuplicates(tuesdayOnly);
			assertEquals(0, intervals.size());
		} finally {
			TimeZone.setDefault(previous);
		}
	}
}
