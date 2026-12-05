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
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.Date;

import org.junit.jupiter.api.Test;

/** Characterization of the GMT-read floor, step and id helpers across boundary dates. */
class DateTimeBoundaryTest {

	private static long ms(String iso) {
		return Instant.parse(iso).toEpochMilli();
	}

	@Test
	void dayFloorTruncatesToGmtMidnight() {
		assertEquals(ms("2025-12-31T00:00:00Z"), DateTime.dayFloor(ms("2025-12-31T23:59:59.999Z")));
		assertEquals(ms("2026-01-01T00:00:00Z"), DateTime.dayFloor(ms("2026-01-01T00:00:00Z")));
		assertEquals(ms("2024-02-29T00:00:00Z"), DateTime.dayFloor(ms("2024-02-29T13:45:10Z")));
		assertEquals(ms("1969-12-31T00:00:00Z"), DateTime.dayFloor(-1L));
		assertEquals(ms("2026-03-29T00:00:00Z"), DateTime.dayFloor(new Date(ms("2026-03-29T01:30:00Z"))).getTime());
	}

	@Test
	void hourMinuteAndSecondFloors() {
		assertEquals(ms("2026-03-08T07:00:00Z"), DateTime.hourFloor(ms("2026-03-08T07:59:59.999Z")));
		assertEquals(ms("2026-03-08T07:12:00Z"), DateTime.minuteFloor(ms("2026-03-08T07:12:59.999Z")));
		assertEquals(ms("2026-03-08T07:12:34Z"), DateTime.closestDate(ms("2026-03-08T07:12:34.999Z")));
		assertEquals(ms("1969-12-31T23:00:00Z"), DateTime.hourFloor(-1L));
	}

	@Test
	void nextDayCrossesMonthYearAndLeapDay() {
		assertEquals(ms("2026-01-01T00:00:00Z"), DateTime.nextDay(ms("2025-12-31T00:00:00Z")));
		assertEquals(ms("2024-02-29T00:00:00Z"), DateTime.nextDay(ms("2024-02-28T00:00:00Z")));
		assertEquals(ms("2024-03-01T00:00:00Z"), DateTime.nextDay(ms("2024-02-29T00:00:00Z")));
		assertEquals(ms("2025-03-01T00:00:00Z"), DateTime.nextDay(ms("2025-02-28T00:00:00Z")));
		assertEquals(ms("2026-03-30T10:15:00Z"), DateTime.nextDay(ms("2026-03-29T10:15:00Z")));
		assertEquals(ms("2026-03-09T00:00:00Z"), DateTime.midnightNextDay(ms("2026-03-08T17:00:00Z")));
		assertEquals(ms("2027-01-01T00:00:00Z"), DateTime.midnightNextDay(ms("2026-12-31T23:59:59Z")));
	}

	@Test
	void hour24IsOneDayAfterEpoch() {
		assertEquals(86_400_000L, DateTime.hour24());
	}

	@Test
	void toIdAndFromIdRoundTrip() {
		assertEquals(20240229, DateTime.toId(ms("2024-02-29T23:59:59Z")));
		assertEquals(20251231, DateTime.toId(ms("2025-12-31T00:00:00Z")));
		assertEquals(ms("2024-02-29T00:00:00Z"), DateTime.fromId(20240229));
		assertEquals(20260101, DateTime.toId(DateTime.fromId(20260101)));
		// lenient rollover of a nonexistent date, as the calendar-based code did
		assertEquals(ms("2025-03-01T00:00:00Z"), DateTime.fromId(20250229));
	}

	@Test
	void daysBetweenCountsElapsedDaysAcrossBoundaries() {
		assertEquals(1, DateTime.daysBetween(new Date(ms("2025-12-31T00:00:00Z")), new Date(ms("2026-01-01T00:00:00Z"))));
		assertEquals(2, DateTime.daysBetween(new Date(ms("2024-02-28T00:00:00Z")), new Date(ms("2024-03-01T00:00:00Z"))));
		assertEquals(1, DateTime.daysBetween(new Date(ms("2025-02-28T00:00:00Z")), new Date(ms("2025-03-01T00:00:00Z"))));
		assertEquals(0, DateTime.daysBetween(new Date(ms("2026-03-08T00:00:00Z")), new Date(ms("2026-03-08T22:00:00Z"))));
		assertEquals(1, DateTime.daysBetween(new Date(ms("2026-03-08T00:00:00Z")), new Date(ms("2026-03-09T00:00:00Z"))));
		assertEquals(366, DateTime.daysBetween(new Date(ms("2024-01-01T00:00:00Z")), new Date(ms("2025-01-01T00:00:00Z"))));
	}

	@Test
	void gmtHelpersAreIdentityOnTheStoredValue() {
		long v = ms("2026-03-08T07:00:00Z");
		assertEquals(v, DateTime.gmt(new Date(v)));
		assertEquals(v, DateTime.fromGmt(v));
		assertEquals(v, DateTime.fromGmt(new Date(v)).getTime());
		assertEquals(0L, DateTime.gmt(null));
	}
}
