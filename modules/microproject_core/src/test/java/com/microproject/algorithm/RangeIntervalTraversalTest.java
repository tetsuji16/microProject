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
package com.microproject.algorithm;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

class RangeIntervalTraversalTest {
	@Test
	void filterEntersThenClosesExactlyOnceAcrossEpochAndOverflowBoundaries() {
		for (long end : List.of(-100L, 0L, 100L, Long.MAX_VALUE)) {
			long start = end - 20;
			var interval = RangeIntervalGenerator.betweenInstance(start, end);
			assertBounds(interval, start, start);
			assertTrue(interval.hasNext());
			assertTrue(interval.test(null));
			assertBounds(interval, start, end);
			assertFalse(interval.hasNext());
			assertFalse(interval.test(null));
			assertBounds(interval, end, end);
			assertFalse(interval.test(null));
			assertBounds(interval, end, end);
		}
	}

	@Test
	void defaultAndEmptyRangesDoNotAdvertiseOrAdvancePastTheirEnd() {
		for (var interval : List.of(RangeIntervalGenerator.getInstance(),
				RangeIntervalGenerator.getInstance(-20, -10),
				RangeIntervalGenerator.empty(), RangeIntervalGenerator.betweenInstance(4, 4))) {
			long end = interval.getEnd();
			assertFalse(interval.hasNext());
			assertFalse(interval.test(null));
			assertBounds(interval, end, end);
		}
	}

	@Test
	void queryVisitsActualPreEpochAndMaximumEndWithoutAnExtraOrBackwardsGroup() {
		for (long end : List.of(-100L, Long.MAX_VALUE)) {
			long start = end - 20;
			var input = RangeIntervalGenerator.betweenInstance(start, end);
			// Refuse a bad second interval before Query can loop over it.
			var visited = Query.getInstance().groupBy(input).action(q -> {
				Query group = (Query) q;
				assertTrue(group.getEnd() >= group.getStart());
				assertTrue(group.getStart() >= start && group.getEnd() <= end);
			}).execute();
			assertEquals(2, visited.length);
			assertBounds(visited[0], start, start);
			assertBounds(visited[1], start, end);
		}
	}

	@Test
	@ResourceLock(Resources.TIME_ZONE)
	void dailyGroupsFollowLocalDaylightSavingBoundariesAndClipTheLastDay() {
		TimeZone original = TimeZone.getDefault();
		ZoneId zone = ZoneId.of("America/New_York");
		try {
			TimeZone.setDefault(TimeZone.getTimeZone(zone));
			for (var first : List.of(LocalDate.of(2026,3,7), LocalDate.of(2026,10,31))) {
				long start = first.atStartOfDay(zone).toInstant().toEpochMilli();
				long second = first.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
				long third = first.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli();
				long end = third + 1800000;
				var interval = RangeIntervalGenerator.getInstance(start,end,Calendar.DAY_OF_YEAR);
				assertBounds(interval,start,second);
				assertTrue(interval.hasNext());
				assertTrue(interval.test(null));
				assertBounds(interval,second,third);
				assertTrue(interval.hasNext());
				assertTrue(interval.test(null));
				assertBounds(interval,third,end);
				assertFalse(interval.hasNext());
				assertFalse(interval.test(null));
				assertBounds(interval,end,end);
			}
		} finally {
			TimeZone.setDefault(original);
		}
	}

	private static void assertBounds(IntervalGenerator interval, long start, long end) {
		assertEquals(start, interval.currentStart());
		assertEquals(end, interval.currentEnd());
	}
}
