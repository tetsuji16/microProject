package com.microproject.contrib.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.jdesktop.swing.calendar.DateSpan;
import org.junit.jupiter.api.Test;

class ContribIntervalsTest {
	@Test
	void dateSpanStoresStartAndEndInstants() {
		DateSpan span = new DateSpan(10L, 20L);

		assertEquals(10L, span.getStart());
		assertEquals(20L, span.getEnd());
	}

	@Test
	void intervalsMergeOverlappingDateSpans() {
		ContribIntervals intervals = new ContribIntervals();

		intervals.add(new DateSpan(10L, 20L));
		intervals.add(new DateSpan(18L, 25L));

		assertEquals(1, intervals.size());
		assertEquals(10L, intervals.getStart());
		assertEquals(25L, intervals.getEnd());
		assertTrue(intervals.containsDate(12L));
		assertTrue(intervals.containsDate(24L));
	}

	@Test
	void bulkCopyPreservesRangesWhileSingleAdditionMergesTouchingRanges() {
		ContribIntervals spans = new ContribIntervals();
		assertEquals(-1L, spans.getStart());
		assertEquals(-1L, spans.getEnd());
		spans.addAll(java.util.List.of(new DateSpan(30, 40), new DateSpan(10, 20), new DateSpan(15, 25)));
		assertEquals(3, spans.size());
		spans.add(new DateSpan(20, 30));
		assertEquals(1, spans.size());
		assertTrue(spans.containsDate(10));
		assertTrue(spans.containsDate(40));
	}

	@Test
	void weekdaySubtractionKeepsTheOtherClosedDateRanges() {
		long monday = java.time.LocalDate.of(2030, 6, 3).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli();
		long tuesday = monday + 86_400_000L;
		long wednesday = tuesday + 86_400_000L;
		var selected = new boolean[7];
		selected[java.util.Calendar.TUESDAY - 1] = true;
		ContribIntervals spans = new ContribIntervals();
		spans.add(new DateSpan(monday, wednesday));
		spans.eliminateWeekdayDuplicates(selected);
		assertEquals(java.util.List.of(new DateSpan(monday, tuesday - 1), new DateSpan(wednesday, wednesday)),
				java.util.List.copyOf(spans));
		assertTrue(spans.containsDate(monday));
		org.junit.jupiter.api.Assertions.assertFalse(spans.containsDate(tuesday));
		assertTrue(spans.containsDate(wednesday));
		// A later explicit range still uses the normal coalescing operation.
		spans.add(new DateSpan(monday, wednesday));
		assertEquals(java.util.List.of(new DateSpan(monday, wednesday)), java.util.List.copyOf(spans));
		java.util.Arrays.fill(selected, true);
		spans.eliminateWeekdayDuplicates(selected);
		assertTrue(spans.isEmpty());
	}

	@Test
	void multipleWeekdayHeadersSubtractEveryOccurrenceAcrossWeeks() {
		long monday = java.time.LocalDate.of(2030, 6, 3).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli();
		long day = 86_400_000L;
		long end = monday + 13 * day + day / 2;
		ContribIntervals spans = new ContribIntervals();
		spans.add(new DateSpan(monday, end));
		boolean[] headers = new boolean[7];
		headers[java.util.Calendar.MONDAY - 1] = true;
		headers[java.util.Calendar.WEDNESDAY - 1] = true;
		spans.eliminateWeekdayDuplicates(headers);
		for (int date = 0; date < 14; date++) {
			boolean keep = date % 7 != 0 && date % 7 != 2;
			assertEquals(keep, spans.containsDate(monday + date * day), "midnight " + date);
			assertEquals(keep, spans.containsDate(monday + date * day + day / 2), "noon " + date);
		}
		assertEquals(end, spans.getEnd());
		org.junit.jupiter.api.Assertions.assertFalse(spans.containsDate(end + 1));
	}
}
