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
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.Arrays;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.datatype.Duration;
import com.microproject.options.CalendarOption;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.util.DateTime;

class RecurringTaskGeneratorTest {
	@Test
	void dailyRecurringHonorsCountAndAddsSixWorkingHoursAcrossNonworkingTime() {
		RecurringTaskSpec spec = new RecurringTaskSpec(
			"Daily",
			instant("2026-06-04T11:00:00Z"),
			Duration.setAsEstimated(6 * 60 * 60 * 1000L, true),
			RecurringTaskSpec.PatternType.DAILY,
			RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES,
			0L,
			3,
			null);

		List<RecurringTaskGenerator.Occurrence> occurrences =
			RecurringTaskGenerator.generateOccurrences(spec, defaultCalendar());

		assertEquals(List.of(
			instant("2026-06-04T11:00:00Z"),
			instant("2026-06-05T11:00:00Z"),
			instant("2026-06-08T08:00:00Z")),
			occurrences.stream().map(RecurringTaskGenerator.Occurrence::getStart).toList());
		// Standard calendar: 08:00–12:00 and 13:00–17:00, Monday through Friday.
		// Thursday and Friday consume five hours before 17:00; the sixth is on the next workday.
		assertEquals(List.of(
			instant("2026-06-05T09:00:00Z"),
			instant("2026-06-08T09:00:00Z"),
			instant("2026-06-08T15:00:00Z")),
			occurrences.stream().map(RecurringTaskGenerator.Occurrence::getFinish).toList());
	}

	@Test
	void occurrenceGenerationStillStopsAtSafetyLimitForVeryLargeCount() {
		RecurringTaskSpec spec = new RecurringTaskSpec(
			"Large daily range",
			start(2026, Calendar.JUNE, 1),
			0L,
			RecurringTaskSpec.PatternType.DAILY,
			RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES,
			0L,
			Integer.MAX_VALUE,
			null);

		assertThrows(IllegalStateException.class,
			() -> RecurringTaskGenerator.generateOccurrences(spec, defaultCalendar()));
	}

	@Test
	void weeklyRecurringUsesSelectedWeekdaysOnly() {
		RecurringTaskSpec spec = new RecurringTaskSpec(
			"Weekly",
			start(2026, Calendar.JUNE, 1),
			0L,
			RecurringTaskSpec.PatternType.WEEKLY,
			RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES,
			0L,
			4,
			new LinkedHashSet<Integer>(Arrays.asList(Calendar.MONDAY, Calendar.WEDNESDAY)));

		List<RecurringTaskGenerator.Occurrence> occurrences =
			RecurringTaskGenerator.generateOccurrences(spec, defaultCalendar());

		assertEquals(4, occurrences.size());
		assertEquals(start(2026, Calendar.JUNE, 1), occurrences.get(0).getStart());
		assertEquals(start(2026, Calendar.JUNE, 3), occurrences.get(1).getStart());
		assertEquals(start(2026, Calendar.JUNE, 8), occurrences.get(2).getStart());
		assertEquals(start(2026, Calendar.JUNE, 10), occurrences.get(3).getStart());
	}

	@ParameterizedTest
	@CsvSource({
		"2021-01-29, 2021-03-29, 2021-04-29", // no February 29 in a common year
		"2024-01-29, 2024-02-29, 2024-03-29"  // a leap-year February 29 is a normal occurrence
	})
	void monthlyRecurringSkipsMissingDayWithoutLosingItsAnchor(String first, String second, String third) {
		RecurringTaskSpec spec = new RecurringTaskSpec(
			"Monthly",
			morning(first),
			0L,
			RecurringTaskSpec.PatternType.MONTHLY,
			RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES,
			0L,
			3,
			null);

		List<RecurringTaskGenerator.Occurrence> occurrences =
			RecurringTaskGenerator.generateOccurrences(spec, defaultCalendar());

		List<Long> expected = List.of(morning(first), morning(second), morning(third));
		assertEquals(expected, occurrences.stream().map(RecurringTaskGenerator.Occurrence::getStart).toList());
		assertEquals(expected, occurrences.stream().map(RecurringTaskGenerator.Occurrence::getFinish).toList());
	}

	@Test
	void endByDateStopsAtBoundary() {
		RecurringTaskSpec spec = new RecurringTaskSpec(
			"Boundary",
			start(2026, Calendar.JUNE, 1),
			0L,
			RecurringTaskSpec.PatternType.DAILY,
			RecurringTaskSpec.RangeType.END_BY_DATE,
			end(2026, Calendar.JUNE, 3),
			0,
			null);

		List<RecurringTaskGenerator.Occurrence> occurrences =
			RecurringTaskGenerator.generateOccurrences(spec, defaultCalendar());

		assertEquals(3, occurrences.size());
		assertEquals(start(2026, Calendar.JUNE, 3), occurrences.get(2).getStart());
	}

	@Test
	void weeklyRecurringRequiresAtLeastOneWeekday() {
		assertThrows(IllegalArgumentException.class,
			() -> new RecurringTaskSpec(
				"Invalid",
				start(2026, Calendar.JUNE, 1),
				0L,
				RecurringTaskSpec.PatternType.WEEKLY,
				RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES,
				0L,
				1,
				new LinkedHashSet<Integer>()));
	}

	/** Documented recurrence intervals: https://support.microsoft.com/en-us/project/create-recurring-tasks */
	@Test
	void alternatingWeeksKeepEverySelectedWeekdayAndTheInclusiveEndDate() {
		var days = java.util.Set.of(Calendar.MONDAY, Calendar.WEDNESDAY);
		for (var range : RecurringTaskSpec.RangeType.values()) {
			var spec = new RecurringTaskSpec("review", morning("2030-06-03"), 3_600_000L,
				RecurringTaskSpec.PatternType.WEEKLY, 2, range, morning("2030-06-17"), 4, days);
			var result = RecurringTaskGenerator.generateOccurrences(spec, defaultCalendar(), Calendar.MONDAY);
			var expected = range == RecurringTaskSpec.RangeType.END_BY_DATE
				? List.of("03", "05", "17") : List.of("03", "05", "17", "19");
			assertEquals(expected.stream().map(day -> morning("2030-06-" + day)).toList(),
				result.stream().map(RecurringTaskGenerator.Occurrence::getStart).toList());
			assertEquals(expected.stream().map(day -> instant("2030-06-" + day + "T09:00:00Z")).toList(),
				result.stream().map(RecurringTaskGenerator.Occurrence::getFinish).toList());
		}
	}

	@Test
	void everyThirdDayUsesTheEnteredCalendarDateNotTheWeekendAdjustmentAsItsAnchor() {
		var spec = new RecurringTaskSpec("daily", morning("2030-06-01"), 0, RecurringTaskSpec.PatternType.DAILY,
			3, RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES, 0, 4, null);
		assertEquals(List.of("03", "04", "07", "10").stream().map(day -> morning("2030-06-" + day)).toList(),
			RecurringTaskGenerator.generateOccurrences(spec, defaultCalendar()).stream()
				.map(RecurringTaskGenerator.Occurrence::getStart).toList());
	}

	@Test
	void everyOtherMonthSkipsImpossibleDatesWithoutChangingPhase() {
		var spec = new RecurringTaskSpec("monthly", morning("2030-01-31"), 0, RecurringTaskSpec.PatternType.MONTHLY,
			2, RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES, 0, 5, null);
		assertEquals(List.of("2030-01-31", "2030-04-01", "2030-05-31", "2030-07-31", "2031-01-31")
			.stream().map(RecurringTaskGeneratorTest::morning).toList(),
			RecurringTaskGenerator.generateOccurrences(spec, defaultCalendar()).stream()
				.map(RecurringTaskGenerator.Occurrence::getStart).toList());
	}

	@Test
	void startMidweekDoesNotTurnAWeekIntoSevenDaysFromTheFirstOccurrence() {
		// Friday June 7 is inside the active Monday-based week; the following Monday is not.
		var spec = new RecurringTaskSpec("weekly", morning("2030-06-06"), 0, RecurringTaskSpec.PatternType.WEEKLY,
			2, RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES, 0, 3,
			java.util.Set.of(Calendar.MONDAY, Calendar.FRIDAY));
		assertEquals(List.of("2030-06-07", "2030-06-17", "2030-06-21").stream()
			.map(RecurringTaskGeneratorTest::morning).toList(),
			RecurringTaskGenerator.generateOccurrences(spec, defaultCalendar(), Calendar.MONDAY).stream()
				.map(RecurringTaskGenerator.Occurrence::getStart).toList());
	}

	private static long morning(String date) {
		return instant(date + "T08:00:00Z");
	}

	private static long instant(String dateTime) {
		// The scheduling engine represents local calendar fields as GMT-read millisecond values.
		return Instant.parse(dateTime).toEpochMilli();
	}

	private WorkCalendar defaultCalendar() {
		return CalendarService.getInstance().getDefaultInstance();
	}

	private long start(int year, int month, int dayOfMonth) {
		return CalendarOption.getInstance().makeValidStart(
			DateTime.calendarInstance(year, month, dayOfMonth).getTimeInMillis(),
			true);
	}

	private long end(int year, int month, int dayOfMonth) {
		return CalendarOption.getInstance().makeValidEnd(
			DateTime.calendarInstance(year, month, dayOfMonth).getTimeInMillis(),
			true);
	}
}
