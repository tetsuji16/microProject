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

import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.HashSet;
import java.time.LocalDate;
import java.util.List;

import com.microproject.model.calendar.WorkCalendar;
import com.microproject.util.DateTime;

public final class RecurringTaskGenerator {
	private static final int MAX_GENERATION_ATTEMPTS = 5000;

	public static final class Occurrence {
		private final long start;
		private final long finish;

		public Occurrence(long start, long finish) {
			this.start = start;
			this.finish = finish;
		}

		public long getStart() {
			return start;
		}

		public long getFinish() {
			return finish;
		}
	}

	private RecurringTaskGenerator() {
	}

	public static List<Occurrence> generateOccurrences(RecurringTaskSpec spec, WorkCalendar calendar) {
		validateInputs(spec, calendar);
		long normalizedStart = calendar.adjustInsideCalendar(spec.getStart(), false);
		int expectedOccurrences = spec.getRangeType() == RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES
			? Math.min(spec.getOccurrenceCount(), MAX_GENERATION_ATTEMPTS)
			: 0;
		ArrayList<Occurrence> occurrences = new ArrayList<>(expectedOccurrences);
		HashSet<Long> seenStarts = new HashSet<>(expectedOccurrences * 4 / 3 + 1);
		GregorianCalendar cursor = DateTime.calendarInstance();
		cursor.setTimeInMillis(normalizedStart);
		int targetDayOfMonth = cursor.get(Calendar.DAY_OF_MONTH);
		long firstWeek = weekNumber(cursor);
		long endBoundary = resolveEndBoundary(spec);
		int generationAttempts = 0;

		while (!reachedRangeLimit(spec, occurrences.size(), cursor.getTimeInMillis(), endBoundary)) {
			if (++generationAttempts > MAX_GENERATION_ATTEMPTS)
				throw new IllegalStateException("Recurring task generation exceeded safety limit");
			Long candidate = nextCandidate(spec, cursor, normalizedStart, targetDayOfMonth, firstWeek);
			if (candidate == null)
				continue;
			long adjustedStart = calendar.adjustInsideCalendar(candidate.longValue(), false);
			if (adjustedStart < normalizedStart)
				continue;
			if (adjustedStart > endBoundary)
				break;
			if (!seenStarts.add(Long.valueOf(adjustedStart)))
				continue;
			occurrences.add(new Occurrence(adjustedStart, calculateFinish(spec, calendar, adjustedStart)));
		}
		return occurrences;
	}

	private static void validateInputs(RecurringTaskSpec spec, WorkCalendar calendar) {
		if (spec == null)
			throw new IllegalArgumentException("spec is required");
		if (calendar == null)
			throw new IllegalArgumentException("calendar is required");
	}

	private static boolean reachedRangeLimit(RecurringTaskSpec spec, int currentCount, long candidate, long endBoundary) {
		if (spec.getRangeType() == RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES)
			return currentCount >= spec.getOccurrenceCount();
		return candidate > endBoundary;
	}

	private static long resolveEndBoundary(RecurringTaskSpec spec) {
		return spec.getRangeType() == RecurringTaskSpec.RangeType.END_BY_DATE
			? spec.getEndDate()
			: Long.MAX_VALUE;
	}

	private static long calculateFinish(RecurringTaskSpec spec, WorkCalendar calendar, long adjustedStart) {
		long durationMillis = spec.getDuration();
		if (durationMillis == 0L)
			return adjustedStart;
		return calendar.add(adjustedStart, durationMillis, false);
	}

	private static Long nextCandidate(
		RecurringTaskSpec spec,
		GregorianCalendar cursor,
		long normalizedStart,
		int targetDayOfMonth,
		long firstWeek) {
		switch (spec.getPatternType()) {
		case DAILY:
			return nextDailyCandidate(cursor, spec.getInterval());
		case WEEKLY:
			return nextWeeklyCandidate(spec, cursor, normalizedStart, firstWeek);
		case MONTHLY:
			return nextMonthlyCandidate(cursor, normalizedStart, targetDayOfMonth, spec.getInterval());
		default:
			throw new IllegalArgumentException("Unsupported pattern type " + spec.getPatternType());
		}
	}

	private static Long nextDailyCandidate(GregorianCalendar cursor, int interval) {
		long daily = cursor.getTimeInMillis();
		cursor.add(Calendar.DAY_OF_MONTH, interval);
		return Long.valueOf(daily);
	}

	private static Long nextWeeklyCandidate(
		RecurringTaskSpec spec,
		GregorianCalendar cursor,
		long normalizedStart,
		long firstWeek) {
		while (true) {
			long weekly = cursor.getTimeInMillis();
			int dayOfWeek = cursor.get(Calendar.DAY_OF_WEEK);
			// #2686: only every interval-th calendar week, counted from the week that holds the start date.
			boolean activeWeek = (weekNumber(cursor) - firstWeek) % spec.getInterval() == 0;
			cursor.add(Calendar.DAY_OF_MONTH, 1);
			if (activeWeek && weekly >= normalizedStart && spec.getWeeklyDays().contains(Integer.valueOf(dayOfWeek)))
				return Long.valueOf(weekly);
		}
	}

	private static Long nextMonthlyCandidate(
		GregorianCalendar cursor,
		long normalizedStart,
		int targetDayOfMonth,
		int interval) {
		while (true) {
			GregorianCalendar candidate = createMonthlyCandidate(cursor);
			int maxDay = candidate.getActualMaximum(Calendar.DAY_OF_MONTH);
			cursor.add(Calendar.MONTH, interval);
			cursor.set(Calendar.DAY_OF_MONTH, 1);
			if (targetDayOfMonth > maxDay)
				continue;
			candidate.set(Calendar.DAY_OF_MONTH, targetDayOfMonth);
			long monthly = candidate.getTimeInMillis();
			if (monthly >= normalizedStart)
				return Long.valueOf(monthly);
		}
	}

	/** Index of the calendar week (first day per the calendar's locale) holding the cursor day. */
	private static long weekNumber(GregorianCalendar cursor) {
		long epochDay = LocalDate.of(cursor.get(Calendar.YEAR), cursor.get(Calendar.MONTH) + 1,
			cursor.get(Calendar.DAY_OF_MONTH)).toEpochDay();
		long offset = Math.floorMod(cursor.get(Calendar.DAY_OF_WEEK) - cursor.getFirstDayOfWeek(), 7);
		return Math.floorDiv(epochDay - offset, 7L);
	}

	private static GregorianCalendar createMonthlyCandidate(GregorianCalendar cursor) {
		int year = cursor.get(Calendar.YEAR);
		int month = cursor.get(Calendar.MONTH);
		GregorianCalendar candidate = DateTime.calendarInstance(year, month, 1);
		candidate.set(Calendar.HOUR_OF_DAY, cursor.get(Calendar.HOUR_OF_DAY));
		candidate.set(Calendar.MINUTE, cursor.get(Calendar.MINUTE));
		candidate.set(Calendar.SECOND, cursor.get(Calendar.SECOND));
		candidate.set(Calendar.MILLISECOND, cursor.get(Calendar.MILLISECOND));
		return candidate;
	}
}
