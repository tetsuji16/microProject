/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.model.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.microproject.datatype.Duration;
import com.microproject.util.DateTime;

class CalendarDefinitionTest {
	@Test
	void epochBoundaryIsAWorkingDayNotAnIteratorSentinel() throws Exception {
		var calendar = standardWeekCalendar();
		long hour = 3_600_000L;
		long thursdayStart = 8 * hour; // 1970-01-01, a Thursday
		long thursdayFinish = 17 * hour;
		long fridayFinish = 24 * hour + thursdayFinish;
		var warnings = new java.util.ArrayList<String>();
		var logger = java.util.logging.Logger.getLogger(CalendarDefinition.class.getName());
		var guard = new java.util.logging.Handler() {
			@Override public void publish(java.util.logging.LogRecord record) {
				if (record.getLevel().intValue() >= java.util.logging.Level.WARNING.intValue())
					warnings.add(record.getMessage());
			}
			@Override public void flush() {}
			@Override public void close() {}
		};
		logger.addHandler(guard);
		try {
			long normalized = calendar.adjustInsideCalendar(24 * hour - 1, true);
			org.junit.jupiter.api.Assertions.assertAll(
				() -> assertEquals(thursdayFinish, normalized, "end of first supported workday"),
				() -> assertEquals(eightHours(), calendar.getWorkDay(0).getDuration()),
				() -> assertEquals(fridayFinish, calendar.add(thursdayStart, 2 * eightHours(), true)),
				() -> assertEquals(thursdayStart, calendar.add(fridayFinish, -2 * eightHours(), false)),
				() -> assertEquals(2 * eightHours(), calendar.compare(fridayFinish, thursdayStart, false)),
				() -> assertEquals(thursdayFinish, calendar.clone().adjustInsideCalendar(24 * hour - 1, true)),
				() -> assertEquals(thursdayFinish, calendar.intersectWith(standardWeekCalendar()).adjustInsideCalendar(24 * hour - 1, true)),
				() -> assertTrue(warnings.stream().noneMatch(message -> message.contains("invalid calendar iterator")), warnings.toString()));
		} finally { logger.removeHandler(guard); }
	}

	@Test
	void actualEpochExceptionAndNormalExceptionsAreNotDiscardedAsSentinels() throws Exception {
		var calendar = standardWeekCalendar();
		long hour = 3_600_000L;
		long thursdayStart = 8 * hour;
		long fridayFinish = 41 * hour;
		long mondayFinish = 4 * 24 * hour + 17 * hour;
		calendar.addOrReplaceException(nonWorkingDay(0L));
		assertEquals(0L, calendar.getWorkDay(0).getDuration());
		assertEquals(fridayFinish, calendar.add(thursdayStart, eightHours(), true));
		assertEquals(mondayFinish, calendar.add(thursdayStart, 2 * eightHours(), true));
		assertEquals(fridayFinish, calendar.clone().add(thursdayStart, eightHours(), true));
		assertEquals(fridayFinish, calendar.intersectWith(standardWeekCalendar()).add(thursdayStart, eightHours(), true));
		// Ordinary future exception and both directions around the 1970 boundary.
		var other = standardWeekCalendar();
		other.addOrReplaceException(nonWorkingDay(24 * hour));
		assertEquals(mondayFinish, other.add(thursdayStart, 2 * eightHours(), true));
		assertEquals(thursdayStart, other.add(mondayFinish, -2 * eightHours(), false));
		assertEquals(2 * eightHours(), other.compare(mondayFinish, thursdayStart, false));
	}

	@Test
	void rangedEpochExceptionAndWeekSkippingKeepRealEndPointHours() {
		long hour = 3_600_000L;
		var ranged = standardWeekCalendar();
		ranged.addOrReplaceException(nonWorkingRange(0L, 24 * hour));
		assertEquals(0L, ranged.getWorkDay(0L).getDuration());
		assertEquals(0L, ranged.getWorkDay(24 * hour).getDuration());
		long mondayFinish = 4 * 24 * hour + 17 * hour;
		assertEquals(mondayFinish, ranged.add(8 * hour, eightHours(), true));
		assertEquals(eightHours(), ranged.compare(mondayFinish, 8 * hour, false));

		var calendar = standardWeekCalendar();
		long weekWork = 5 * eightHours();
		long wednesdayFinish = 6 * 24 * hour + 17 * hour;
		assertEquals(wednesdayFinish, calendar.add(8 * hour, weekWork, true));
		assertEquals(8 * hour, calendar.add(wednesdayFinish, -weekWork, false));
		calendar.addOrReplaceException(nonWorkingDay(24 * hour));
		calendar.invalidate();
		long nextThursdayFinish = 7 * 24 * hour + 17 * hour;
		assertEquals(nextThursdayFinish, calendar.add(8 * hour, weekWork, true));
		assertEquals(8 * hour, calendar.add(nextThursdayFinish, -weekWork, false));
	}

	@Test
	void syntheticMarkersNeverOverrideInheritedOrRecurringEpochExceptions() {
		long hour = 3_600_000L;
		var recurringCalendar = standardWeekCalendar();
		var recurring = CalendarRecurrence.daily(0L, 1, false,
			CalendarRecurrence.EndMode.AFTER_OCCURRENCES, 0L, 1);
		recurringCalendar.addOrReplaceRecurringException(
			new RecurringCalendarException(nonWorkingDay(0L), recurring));
		recurringCalendar.addSentinelsAndMakeArray();
		var base = standardWeekCalendar();
		base.addOrReplaceException(nonWorkingDay(0L));
		var inherited = new CalendarDefinition(base, standardWeekCalendar());
		var override = standardWeekCalendar();
		var working = new WorkDay(0L, 0L);
		working.setWorkingHours(WorkingHours.getDefault());
		override.addOrReplaceException(working);
		var overridden = new CalendarDefinition(base, override);
		org.junit.jupiter.api.Assertions.assertAll(
			() -> assertEquals(0L, recurringCalendar.getWorkDay(0L).getDuration()),
			() -> assertEquals(41 * hour, recurringCalendar.add(8 * hour, eightHours(), true)),
			() -> assertEquals(0L, inherited.getWorkDay(0L).getDuration()),
			() -> assertEquals(41 * hour, inherited.add(8 * hour, eightHours(), true)),
			() -> assertEquals(eightHours(), overridden.getWorkDay(0L).getDuration()));
	}

	@Test
	void baselineSnapshotRoundTripPreservesOrdinaryAndAuthoredEpochDays() throws Exception {
		long hour = 3_600_000L;
		var ordinary = WorkingCalendar.getStandardBasedInstance();
		var ordinaryCopy = ordinary.copyForBaselineSnapshot();
		assertEquals(0, ordinaryCopy.getExceptionDays().length);
		var restored = roundTrip(ordinaryCopy);
		assertEquals(0, restored.getExceptionDays().length);
		assertEquals(eightHours(), restored.getConcreteInstance().getWorkDay(0L).getDuration());
		assertEquals(17 * hour, restored.adjustInsideCalendar(24 * hour - 1, true));
		var holiday = WorkingCalendar.getStandardBasedInstance();
		holiday.setDayNonWorking(0L);
		var restoredHoliday = roundTrip(holiday.copyForBaselineSnapshot());
		assertEquals(1, restoredHoliday.getExceptionDays().length);
		assertEquals(0L, restoredHoliday.getExceptionDays()[0].getStart());
		assertEquals(0L, restoredHoliday.getConcreteInstance().getWorkDay(0L).getDuration());
		assertEquals(41 * hour, restoredHoliday.add(8 * hour, eightHours(), true));
	}

	private static WorkingCalendar roundTrip(WorkingCalendar calendar) throws Exception {
		var bytes = new java.io.ByteArrayOutputStream();
		try (var output = new java.io.ObjectOutputStream(bytes)) { output.writeObject(calendar); }
		try (var input = new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray()))) {
			return (WorkingCalendar) input.readObject();
		}
	}

	@Test
	void fractionalWorkingDayBoundariesAreNotDifferentCalendarDays() {
		CalendarDefinition calendar = standardWeekCalendar();
		long monday = timestamp(2030, Calendar.JUNE, 3, 8);
		long tuesdayFinish = timestamp(2030, Calendar.JUNE, 4, 17);
		long fridayFinish = timestamp(2030, Calendar.MAY, 31, 17);
		long workDay = eightHours();
		for (long fraction : new long[]{0L, 1L, 420L, 600L, 999L}) {
			long start = monday + fraction;
			long expected = 2 * workDay - fraction;
			assertEquals(fraction, calendar.compare(start, monday, false));
			assertEquals(expected, calendar.compare(tuesdayFinish, start, false));
			assertEquals(-expected, calendar.compare(start, tuesdayFinish, false));
			assertEquals(tuesdayFinish, calendar.add(start, expected, true));
			assertEquals(start, calendar.add(tuesdayFinish, -expected, false));
			assertEquals(fraction, calendar.compare(start, fridayFinish, false));
		}
	}

	@Test
	void subsecondSchedulingRespectsCalendarExceptionsInBothDirections() {
		CalendarDefinition calendar = standardWeekCalendar();
		calendar.addOrReplaceException(nonWorkingDay(timestamp(2030, Calendar.JUNE, 4, 0)));
		long start = timestamp(2030, Calendar.JUNE, 3, 8) + 600L;
		long finish = timestamp(2030, Calendar.JUNE, 5, 17);
		long work = 2 * eightHours() - 600L;
		assertEquals(work, calendar.compare(finish, start, false));
		assertEquals(-work, calendar.compare(start, finish, false));
		assertEquals(finish, calendar.add(start, work, true));
		assertEquals(start, calendar.add(finish, -work, false));
		assertEquals(-work, calendar.compare(-finish, -start, false));
		assertEquals(-finish, calendar.add(-start, -work, false));
		assertEquals(finish - start, calendar.compare(finish, start, true));
	}

	@Test
	void hostClockTransitionsDoNotChangeProjectWorkingIntervalsAtFractionalSeconds() {
		CalendarDefinition calendar = standardWeekCalendar();
		// Project dates are floating wall times on the model's GMT clock, not host-zone instants.
		// These weekends cross the spring and autumn transitions in America/Los_Angeles.
		long[] starts = {timestamp(2026, Calendar.MARCH, 6, 8), timestamp(2026, Calendar.OCTOBER, 30, 8)};
		long[] finishes = {timestamp(2026, Calendar.MARCH, 9, 17), timestamp(2026, Calendar.NOVEMBER, 2, 17)};
		for (int i = 0; i < starts.length; i++) {
			long start = starts[i] + 600L;
			long finish = finishes[i];
			long working = 2 * eightHours() - 600L;
			assertEquals(working, calendar.compare(finish, start, false));
			assertEquals(-working, calendar.compare(start, finish, false));
			assertEquals(finish, calendar.add(start, working, true));
			assertEquals(start, calendar.add(finish, -working, false));
		}
	}

	@Test
	void schedulingCacheScopesAreIsolatedEvenWhenCalendarInstancesAreShared() {
		CalendarDefinition sharedCalendar = standardWeekCalendar();
		long date = timestamp(2024, Calendar.JUNE, 3, 9);
		try (CalendarDefinition.AddCacheScope firstScope = CalendarDefinition.beginAddCacheScope()) {
			sharedCalendar.add(date, eightHours(), true);
			assertEquals(1, firstScope.cachedCalendarCount());
			assertEquals(1, firstScope.cachedResultCount(sharedCalendar));
			try (CalendarDefinition.AddCacheScope secondScope = CalendarDefinition.beginAddCacheScope()) {
				sharedCalendar.add(date, eightHours(), true);
				assertEquals(1, secondScope.cachedCalendarCount());
				assertEquals(1, secondScope.cachedResultCount(sharedCalendar));
			}
			assertEquals(1, firstScope.cachedResultCount(sharedCalendar),
					"ending another project scope must not discard this project's results");
		}
		assertTrue(sharedCalendar.addCache.isEmpty(),
				"schedule-scoped values must not leak into the shared instance cache");
	}

	@Test
	void invalidatingCalendarClearsValuesFromTheActiveSchedulingScope() {
		CalendarDefinition calendar = standardWeekCalendar();
		long mondayAtNine = timestamp(2024, Calendar.JUNE, 3, 9);
		CalendarDefinition updatedCalendar = standardWeekCalendar();
		markMondayAsNonWorking(updatedCalendar);
		long updatedResult = updatedCalendar.add(mondayAtNine, eightHours(), true);
		try (CalendarDefinition.AddCacheScope scope = CalendarDefinition.beginAddCacheScope()) {
			long cachedResult = calendar.add(mondayAtNine, eightHours(), true);
			assertNotEquals(updatedResult, cachedResult, "the calendar edit must change this calculation");

			markMondayAsNonWorking(calendar);
			calendar.invalidate();

			assertEquals(updatedResult, calendar.add(mondayAtNine, eightHours(), true),
					"the active scheduling scope must not return a result calculated before invalidation");
			assertEquals(1, scope.cachedCalendarCount());
			assertEquals(1, scope.cachedResultCount(calendar));
		}
	}

	private static void markMondayAsNonWorking(CalendarDefinition calendar) {
		calendar.addOrReplaceException(nonWorkingDay(DateTime.calendarInstance(2024, Calendar.JUNE, 3).getTimeInMillis()));
		calendar.addSentinelsAndMakeArray();
		calendar.invalidate();
	}

	@Test
	void calendarDefinitionExposesIdentityAndValidity() {
		CalendarDefinition calendar = standardWeekCalendar();

		assertEquals("CalendarDefinition", calendar.getName());
		assertEquals(WorkCalendar.CALENDAR_CATEGORY, calendar.getCategory());
		assertFalse(calendar.isInvalid());
		assertEquals(null, calendar.getBaseCalendar());
		assertEquals(true, calendar.dependsOn(calendar));

		calendar.setName("Custom");
		assertEquals("Custom", calendar.getName());
		assertThrows(IllegalArgumentException.class, () -> calendar.setName(null));
	}
	@Test
	void addSkipsWeekendAndExceptionDays() {
		CalendarDefinition calendar = standardWeekCalendar();
		calendar.addOrReplaceException(nonWorkingDay(DateTime.calendarInstance(2024, Calendar.JUNE, 4).getTimeInMillis()));

		long start = timestamp(2024, Calendar.JUNE, 3, 9);
		long result = calendar.add(start, eightHours(), true);

		assertEquals(timestamp(2024, Calendar.JUNE, 5, 9), result);
	}

	@Test
	void compareCountsWorkingTimeAcrossExceptionDays() {
		CalendarDefinition calendar = standardWeekCalendar();
		calendar.addOrReplaceException(nonWorkingDay(DateTime.calendarInstance(2024, Calendar.JUNE, 4).getTimeInMillis()));

		long earlier = timestamp(2024, Calendar.JUNE, 3, 9);
		long later = timestamp(2024, Calendar.JUNE, 5, 9);

		assertEquals(eightHours(), calendar.compare(later, earlier, false));
		assertEquals(-eightHours(), calendar.compare(earlier, later, false));
	}

	@Test
	void getWorkDayPrefersExceptionDaysOverWeekdays() {
		CalendarDefinition calendar = standardWeekCalendar();
		WorkDay exception = nonWorkingDay(DateTime.calendarInstance(2024, Calendar.JUNE, 4).getTimeInMillis());
		calendar.addOrReplaceException(exception);

		assertEquals(exception.getStart(), calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 4, 0)).getStart());
		assertEquals(exception.getStart(), calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 4, 9)).getStart());
		assertEquals(exception.getStart(), calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 4, 18)).getStart());
		assertEquals(WorkDay.getDefaultWorkDay().getDuration(), calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 3, 9)).getDuration());
	}

	@Test
	void rangedExceptionAppliesToEveryCoveredCalendarDay() {
		CalendarDefinition calendar = standardWeekCalendar();
		long start = DateTime.calendarInstance(2024, Calendar.JUNE, 4).getTimeInMillis();
		long end = DateTime.calendarInstance(2024, Calendar.JUNE, 5).getTimeInMillis();
		calendar.addOrReplaceException(nonWorkingRange(start, end));
		calendar.addSentinelsAndMakeArray();

		assertFalse(calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 4, 12)).isWorking());
		assertFalse(calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 5, 12)).isWorking());
		assertTrue(calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 6, 12)).isWorking());
	}

	@Test
	void schedulingSkipsEntireRangedNonWorkingException() {
		CalendarDefinition calendar = standardWeekCalendar();
		long start = DateTime.calendarInstance(2024, Calendar.JUNE, 4).getTimeInMillis();
		long end = DateTime.calendarInstance(2024, Calendar.JUNE, 5).getTimeInMillis();
		calendar.addOrReplaceException(nonWorkingRange(start, end));
		calendar.addSentinelsAndMakeArray();

		long mondayAtNine = timestamp(2024, Calendar.JUNE, 3, 9);
		assertEquals(timestamp(2024, Calendar.JUNE, 6, 9), calendar.add(mondayAtNine, eightHours(), true));
		assertEquals(eightHours(), calendar.compare(timestamp(2024, Calendar.JUNE, 6, 9), mondayAtNine, false));
	}

	@Test
	void datedWorkWeekPatternDrivesSchedulingAndDayExceptionsRemainMoreSpecific() {
		CalendarDefinition calendar = standardWeekCalendar();
		WorkWeek datedWeek = new WorkWeek();
		for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++)
			datedWeek.setWeekDay(day, nonWorkingDay(0L));
		datedWeek.setWeekDay(Calendar.TUESDAY - 1, copyOf(WorkDay.getDefaultWorkDay()));
		datedWeek.setWeekDay(Calendar.THURSDAY - 1, copyOf(WorkDay.getDefaultWorkDay()));
		long monday = DateTime.calendarInstance(2024, Calendar.JUNE, 3).getTimeInMillis();
		long sunday = DateTime.calendarInstance(2024, Calendar.JUNE, 9).getTimeInMillis();
		calendar.addOrReplaceWorkWeekPeriod(new WorkWeekPeriod("Summer shift", monday, sunday, datedWeek));

		assertFalse(calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 3, 12)).isWorking());
		assertTrue(calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 4, 12)).isWorking());
		assertTrue(calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 6, 12)).isWorking());
		assertTrue(calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 10, 12)).isWorking(),
				"The default weekly pattern resumes after the dated Work Week ends");

		long mondayAtNine = timestamp(2024, Calendar.JUNE, 3, 9);
		assertEquals(timestamp(2024, Calendar.JUNE, 4, 17), calendar.add(mondayAtNine, eightHours(), true));
		assertEquals(eightHours(), calendar.compare(timestamp(2024, Calendar.JUNE, 4, 17), mondayAtNine, false));

		WorkDay holiday = nonWorkingDay(DateTime.calendarInstance(2024, Calendar.JUNE, 4).getTimeInMillis());
		calendar.addOrReplaceException(holiday);
		assertFalse(calendar.getWorkDay(timestamp(2024, Calendar.JUNE, 4, 12)).isWorking(),
				"A specific calendar exception must override its active dated work-week pattern");
	}

	@Test
	void datedWorkWeekIsCopiedIntoScratchCalendarsWithoutAliasing() {
		WorkingCalendar source = WorkingCalendar.getStandardBasedInstance();
		WorkWeek pattern = new WorkWeek();
		for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++) pattern.setWeekDay(day, nonWorkingDay(0L));
		long start = DateTime.calendarInstance(2024, Calendar.JUNE, 3).getTimeInMillis();
		long end = DateTime.calendarInstance(2024, Calendar.JUNE, 9).getTimeInMillis();
		source.addOrReplaceWorkWeekPeriod(new WorkWeekPeriod("Temporary", start, end, pattern));

		WorkingCalendar scratch = source.makeScratchCopy();
		assertEquals(1, scratch.getEffectiveWorkWeekPeriods().size());
		assertFalse(scratch.getMonthDayDescriptor(timestamp(2024, Calendar.JUNE, 3, 12)).isWorking());
		WorkWeekPeriod exposedCopy = scratch.getWorkWeekPeriods().getFirst();
		exposedCopy.setName("Detached edit");
		assertEquals("Temporary", scratch.getWorkWeekPeriods().getFirst().getName(),
			"Public getters must not expose mutable periods owned by the calendar");
	}

	@Test
	void cloneKeepsCalendarExceptionsDeeplyIndependent() throws CloneNotSupportedException {
		CalendarDefinition original = standardWeekCalendar();
		WorkDay exception = new WorkDay(timestamp(2024, Calendar.JUNE, 8, 0));
		exception.setWorkingHours(WorkingHours.getDefault().clone());
		original.addOrReplaceException(exception);

		CalendarDefinition copy = original.clone();
		WorkDay copiedException = copy.dayExceptions.first();
		assertNotSame(exception, copiedException);
		assertNotSame(exception.getWorkingHours(), copiedException.getWorkingHours());
	}

	@Test
	void addWithZeroWorkingTimeWeekDegradesGracefully() {
		// Issue #175: a week with no working time must not divide by zero
		// (ArithmeticException) or walk non-working days forever.
		CalendarDefinition calendar = new CalendarDefinition();
		for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++) {
			calendar.week.setWeekDay(day, nonWorkingDay(0L));
		}
		calendar.addSentinelsAndMakeArray();

		long start = timestamp(2024, Calendar.JUNE, 3, 9);
		long result = calendar.add(start, eightHours(), true);

		// Falls back to elapsed-time arithmetic: no crash, deterministic result.
		assertEquals(start + eightHours(), result);
	}

	@Test
	void elapsedAdditionPreservesWallClockTimeForEitherSchedulingDirection() {
		CalendarDefinition calendar = standardWeekCalendar();
		long mondayAtFive = timestamp(2024, Calendar.JUNE, 3, 17);
		long fourElapsedHours = Duration.setAsElapsed(4L * 60L * 60L * 1000L);
		long mondayAtNine = mondayAtFive + Duration.millis(fourElapsedHours);

		assertEquals(mondayAtNine, calendar.add(mondayAtFive, fourElapsedHours, true));
		assertEquals(mondayAtNine, calendar.add(mondayAtFive, fourElapsedHours, false));
		assertEquals(-mondayAtFive + Duration.millis(fourElapsedHours), calendar.add(-mondayAtFive, fourElapsedHours, true),
			"negative dates preserve the scheduler's reverse-pass sign convention");

		long newYearEveAtEleven = timestamp(2024, Calendar.DECEMBER, 31, 23);
		long newYearDayAtOne = timestamp(2025, Calendar.JANUARY, 1, 1);
		assertEquals(newYearDayAtOne,
			calendar.add(newYearEveAtEleven, Duration.setAsElapsed(2L * 60L * 60L * 1000L), false),
			"elapsed addition crosses the year boundary by exact wall-clock milliseconds");
	}

	@Test
	void addWithZeroWorkingTimeWeekIsSignConsistentWithElapsedPath() {
		// Issue #175: a no-working-time calendar must behave exactly like the
		// elapsed-time path, including for negative (reverse-scheduling) dates.
		CalendarDefinition calendar = new CalendarDefinition();
		for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++) {
			calendar.week.setWeekDay(day, nonWorkingDay(0L));
		}
		calendar.addSentinelsAndMakeArray();

		long start = -timestamp(2024, Calendar.JUNE, 3, 9);
		long result = calendar.add(start, eightHours(), true);

		assertEquals(start + eightHours(), result);
	}

	@Test
	void addWithNonWorkingWeekAndWorkingExceptionSchedulesAsElapsedTime() {
		// Issue #175: a week with no working weekdays is degenerate even when an
		// exception day carries working time - the fine-tuning walk would loop
		// forever when the schedule direction never reaches that exception. It
		// must degrade to elapsed-time arithmetic instead of hanging.
		CalendarDefinition calendar = new CalendarDefinition();
		for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++) {
			calendar.week.setWeekDay(day, nonWorkingDay(0L));
		}
		WorkDay workingException = new WorkDay(timestamp(2024, Calendar.JUNE, 1, 0));
		workingException.setWorkingHours(WorkingHours.getDefault().clone());
		workingException.initialize();
		calendar.addOrReplaceException(workingException);
		calendar.addSentinelsAndMakeArray();
		assertTrue(workingException.getDuration() > 0); // the exception really carries working time

		long start = timestamp(2024, Calendar.JUNE, 3, 9); // after the working exception
		long result = calendar.add(start, eightHours(), true);

		assertEquals(start + eightHours(), result);
	}

	@Test
	void addWithUninitializedWeekTreatsNullDaysAsDefaultWorkingDays() {
		// Issue #175: an uninitialized week (all null weekdays) resolves each day
		// to the default working day instead of dividing by the cached zero.
		CalendarDefinition calendar = new CalendarDefinition();
		calendar.addSentinelsAndMakeArray();

		long start = timestamp(2024, Calendar.JUNE, 3, 9);
		long result = calendar.add(start, eightHours(), true);

		// Default 8h working day: Mon 09:00 + 8h -> Tue 09:00.
		assertEquals(timestamp(2024, Calendar.JUNE, 4, 9), result);
	}

	@Test
	void iteratorReuseHandsNestedBorrowersDistinctInstances() {
		CalendarDefinition.CalendarIterator outer = CalendarDefinition.CalendarIteratorFactory.getInstance();
		CalendarDefinition.CalendarIterator inner = CalendarDefinition.CalendarIteratorFactory.getInstance();
		try {
			assertNotSame(outer, inner, "a nested calculation must not share the outer calculation's iterator");
		} finally {
			CalendarDefinition.CalendarIteratorFactory.recycle(inner);
			CalendarDefinition.CalendarIteratorFactory.recycle(outer);
		}
		CalendarDefinition.CalendarIterator reused = CalendarDefinition.CalendarIteratorFactory.getInstance();
		try {
			assertSame(outer, reused, "the most recently recycled iterator is reused first");
		} finally {
			CalendarDefinition.CalendarIteratorFactory.recycle(reused);
		}
	}

	@Test
	void idleIteratorsKeptPerThreadAreCapped() {
		int capacity = CalendarDefinition.CalendarIteratorFactory.MAX_IDLE_PER_THREAD;
		List<CalendarDefinition.CalendarIterator> borrowed = new ArrayList<>();
		for (int index = 0; index < capacity + 3; index++)
			borrowed.add(CalendarDefinition.CalendarIteratorFactory.getInstance());
		for (CalendarDefinition.CalendarIterator iterator : borrowed)
			CalendarDefinition.CalendarIteratorFactory.recycle(iterator);
		assertEquals(capacity, CalendarDefinition.CalendarIteratorFactory.idleCount());
	}

	@Test
	@Timeout(value = 30, unit = TimeUnit.SECONDS)
	void nineThreadsCanEachHoldAnIteratorAtTheSameTime() throws Exception {
		int threads = 9;
		CyclicBarrier allHolding = new CyclicBarrier(threads);
		ExecutorService executor = Executors.newFixedThreadPool(threads);
		try {
			List<Future<?>> results = new ArrayList<>();
			for (int index = 0; index < threads; index++) {
				results.add(executor.submit(() -> {
					CalendarDefinition.CalendarIterator iterator = CalendarDefinition.CalendarIteratorFactory.getInstance();
					try {
						// Commons Pool 1 allowed 8 active objects and blocked the ninth borrower.
						allHolding.await(10, TimeUnit.SECONDS);
					} finally {
						CalendarDefinition.CalendarIteratorFactory.recycle(iterator);
					}
					return null;
				}));
			}
			for (Future<?> result : results)
				result.get(20, TimeUnit.SECONDS);
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	@Timeout(value = 60, unit = TimeUnit.SECONDS)
	void concurrentScheduledTimeComparisonsMatchTheSingleThreadedResult() throws Exception {
		CalendarDefinition calendar = standardWeekCalendar();
		long earlier = timestamp(2024, Calendar.JUNE, 3, 9);
		long later = timestamp(2024, Calendar.JUNE, 21, 15);
		long expected = calendar.compare(later, earlier, false);
		int threads = 9;
		ExecutorService executor = Executors.newFixedThreadPool(threads);
		try {
			List<Future<Boolean>> results = new ArrayList<>();
			for (int index = 0; index < threads; index++) {
				results.add(executor.submit(() -> {
					for (int round = 0; round < 2_000; round++) {
						if (calendar.compare(later, earlier, false) != expected)
							return false;
					}
					return true;
				}));
			}
			for (Future<Boolean> result : results)
				assertTrue(result.get(50, TimeUnit.SECONDS));
		} finally {
			executor.shutdownNow();
		}
	}

	/** #3174: work ending with the morning finishes at noon, and the next work starts after the break. */
	@Test
	void workEndingAtABreakFinishesBeforeItAndTheNextWorkStartsAfterIt() throws WorkRangeException {
		CalendarDefinition standard = standardWeekCalendar();
		long hour = eightHours() / 8;
		long fridayEight = timestamp(2026, Calendar.DECEMBER, 25, 8);
		long mondayEight = timestamp(2026, Calendar.DECEMBER, 28, 8);
		assertEquals(timestamp(2026, Calendar.DECEMBER, 25, 12), standard.add(fridayEight, 4 * hour, true));
		assertEquals(timestamp(2026, Calendar.DECEMBER, 28, 12), standard.add(fridayEight, 12 * hour, true));
		assertEquals(timestamp(2026, Calendar.DECEMBER, 25, 13), standard.add(mondayEight, -4 * hour, false));

		CalendarDefinition three = standardWeekCalendar();
		WorkingHours ranges = new WorkingHours();
		ranges.setInterval(0, 8 * hour, 10 * hour);
		ranges.setInterval(1, 11 * hour, 13 * hour);
		ranges.setInterval(2, 14 * hour, 16 * hour);
		WorkDay friday = nonWorkingDay(0L);
		friday.setWorkingHours(ranges);
		three.week.setWeekDay(Calendar.FRIDAY - 1, friday);
		three.week.updateWorkingDuration();
		assertEquals(timestamp(2026, Calendar.DECEMBER, 25, 10), three.add(fridayEight, 2 * hour, true));
		assertEquals(timestamp(2026, Calendar.DECEMBER, 25, 11), three.add(fridayEight, 2 * hour, false));
		assertEquals(timestamp(2026, Calendar.DECEMBER, 25, 13), three.add(fridayEight, 4 * hour, true));
		assertEquals(timestamp(2026, Calendar.DECEMBER, 25, 14), three.add(fridayEight, 4 * hour, false));
	}

	@Test
	void additionAgreesWithCountingDayByDayAroundWholeWeeks() throws WorkRangeException {
		CalendarDefinition singleException = standardWeekCalendar();
		singleException.addOrReplaceException(nonWorkingDay(timestamp(2027, Calendar.JANUARY, 1, 0)));
		CalendarDefinition workingSaturday = standardWeekCalendar();
		WorkDay saturday = nonWorkingDay(timestamp(2027, Calendar.JANUARY, 2, 0));
		saturday.setWorkingHours(WorkDay.getDefaultWorkDay().getWorkingHours());
		workingSaturday.addOrReplaceException(saturday);
		CalendarDefinition rangedException = standardWeekCalendar();
		rangedException.addOrReplaceException(nonWorkingRange(timestamp(2026, Calendar.DECEMBER, 30, 0),
			timestamp(2027, Calendar.JANUARY, 4, 0)));
		CalendarDefinition shortFriday = standardWeekCalendar();
		WorkDay friday = nonWorkingDay(0L);
		WorkingHours morning = new WorkingHours();
		morning.setInterval(0, eightHours(), 11 * eightHours() / 8);
		friday.setWorkingHours(morning);
		shortFriday.week.setWeekDay(Calendar.FRIDAY - 1, friday);
		shortFriday.week.updateWorkingDuration();

		List<String> differences = new ArrayList<>();
		collectDifferences("standard", standardWeekCalendar(), differences);
		collectDifferences("one day off", singleException, differences);
		collectDifferences("working Saturday", workingSaturday, differences);
		collectDifferences("ranged exception", rangedException, differences);
		collectDifferences("short Friday", shortFriday, differences);
		assertTrue(differences.isEmpty(), () -> differences.size() + " differences, first: "
			+ differences.subList(0, Math.min(8, differences.size())));
	}

	private static void collectDifferences(String name, CalendarDefinition calendar, List<String> differences) {
		for (int startDay = 21; startDay < 28; startDay++) { // Monday to Sunday
			for (int hour : new int[]{0, 8, 10, 12, 17}) {
				long start = timestamp(2026, Calendar.DECEMBER, startDay, hour);
				for (int hours = 1; hours <= 15 * 8; hours++) {
					for (int sign : new int[]{1, -1}) {
						long duration = sign * hours * eightHours() / 8;
						for (boolean useSooner : new boolean[]{true, false}) {
							long expected = countDayByDay(calendar, start, duration, useSooner);
							long actual = calendar.add(start, duration, useSooner);
							long mirrored = -calendar.add(-start, -duration, !useSooner);
							if (actual != expected || mirrored != expected)
								differences.add(name + " " + new java.util.Date(start).toInstant() + " " + sign * hours + "h sooner="
									+ useSooner + ": " + new java.util.Date(actual).toInstant() + " instead of "
									+ new java.util.Date(expected).toInstant());
						}
					}
				}
			}
		}
	}

	/** The plain definition: walk one day at a time and use up the working hours of each day. */
	private static long countDayByDay(CalendarDefinition calendar, long start, long duration, boolean useSooner) {
		boolean forward = duration > 0;
		long left = Math.abs(duration);
		Calendar day = DateTime.calendarInstance();
		day.setTimeInMillis(start);
		day.set(Calendar.HOUR_OF_DAY, 0);
		for (int count = 0; count < 100; count++) {
			WorkingHours hours = calendar.getWorkDay(day.getTimeInMillis()).getWorkingHours();
			List<WorkRange> ranges = new ArrayList<>();
			for (int index = 0; index < 5; index++)
				if (hours.getInterval(index) != null) ranges.add(hours.getInterval(index));
			if (!forward) java.util.Collections.reverse(ranges);
			for (WorkRange range : ranges) {
				long from = day.getTimeInMillis() + range.getStart();
				long to = day.getTimeInMillis() + range.getEnd();
				if (forward) from = Math.max(from, start);
				else to = Math.min(to, start);
				if (to <= from) continue;
				// At an exact boundary the sooner answer is the end of work, the later one the next start.
				boolean stopAtBoundary = forward == useSooner;
				if (left < to - from || (stopAtBoundary && left == to - from))
					return forward ? from + left : to - left;
				left -= to - from;
			}
			day.add(Calendar.DATE, forward ? 1 : -1);
		}
		throw new AssertionError("no result within 100 days");
	}

	@Test
	void definitionIntersectionKeepsDatedWorkWeeks() throws Exception {
		long dayLength = 86_400_000L;
		var closed = standardWeekCalendar();
		var week = new WorkWeek();
		for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++) week.setWeekDay(day, nonWorkingDay(0L));
		closed.addOrReplaceWorkWeekPeriod(new WorkWeekPeriod("Closure", 4 * dayLength, 4 * dayLength, week));
		var result = standardWeekCalendar().intersectWith(closed);
		assertEquals(eightHours(), result.getWorkDay(dayLength).getDuration(), "Friday before");
		assertEquals(0L, result.getWorkDay(4 * dayLength).getDuration(), "closed Monday");
		assertEquals(eightHours(), result.getWorkDay(5 * dayLength).getDuration(), "Tuesday after");
	}

	private static CalendarDefinition standardWeekCalendar() {
		CalendarDefinition calendar = new CalendarDefinition();
		for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++) {
			calendar.week.setWeekDay(day, nonWorkingDay(0L));
		}
		for (int day = Calendar.MONDAY - 1; day <= Calendar.FRIDAY - 1; day++) {
			calendar.week.setWeekDay(day, copyOf(WorkDay.getDefaultWorkDay()));
		}
		calendar.addSentinelsAndMakeArray();
		return calendar;
	}

	private static WorkDay nonWorkingDay(long day) {
		return new WorkDay(day);
	}

	private static WorkDay nonWorkingRange(long start, long end) {
		return new WorkDay(start, end);
	}

	private static WorkDay copyOf(WorkDay workDay) {
		return workDay.clone();
	}

	private static long timestamp(int year, int month, int dayOfMonth, int hourOfDay) {
		Calendar calendar = DateTime.calendarInstance(year, month, dayOfMonth);
		calendar.set(Calendar.HOUR_OF_DAY, hourOfDay);
		return calendar.getTimeInMillis();
	}

	private static long eightHours() {
		return 8L * 60L * 60L * 1000L;
	}
}
