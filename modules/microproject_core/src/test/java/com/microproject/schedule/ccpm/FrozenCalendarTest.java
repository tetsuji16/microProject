/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule.ccpm;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;

class FrozenCalendarTest {
	private static final long HOUR = 3_600_000L;

	@Test
	void capturesEffectiveWeeklyCalendarAndKeepsSignedWorkingTime() {
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		FrozenCalendar frozen = FrozenCalendar.capture(calendar);
		long fridayMorning = 1 * 24 * HOUR + 8 * HOUR;
		long mondayEnd = 4 * 24 * HOUR + 17 * HOUR;

		assertEquals(16 * HOUR, frozen.workingMillis(fridayMorning, mondayEnd));
		assertEquals(-16 * HOUR, frozen.workingMillis(mondayEnd, fridayMorning));
		assertEquals(0L, frozen.workingMillis(fridayMorning, fridayMorning));
	}

	@Test
	void capturesInheritedAndDatedCalendarExceptionsIndependentlyOfLaterEdits() {
		WorkingCalendar base = WorkingCalendar.getStandardBasedInstance();
		base.addOrReplaceException(new WorkDay(6 * 24 * HOUR));
		WorkingCalendar derived = WorkingCalendar.getInstanceBasedOn(base);
		FrozenCalendar frozen = FrozenCalendar.capture(derived);
		long mondayMorning = 4 * 24 * HOUR + 8 * HOUR;
		long wednesdayEnd = 6 * 24 * HOUR + 17 * HOUR;

		assertEquals(16 * HOUR, frozen.workingMillis(mondayMorning, wednesdayEnd));
		base.removeException(new WorkDay(6 * 24 * HOUR));
		derived.invalidate();
		assertEquals(16 * HOUR, frozen.workingMillis(mondayMorning, wednesdayEnd));
		assertEquals(24 * HOUR, derived.compare(wednesdayEnd, mondayMorning, false));
	}
}
