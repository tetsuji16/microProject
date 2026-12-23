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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

class DateTimeTest {

	private static Clock clock(String zone, String isoWithOffset) {
		return Clock.fixed(ZonedDateTime.parse(isoWithOffset).toInstant(), ZoneId.of(zone));
	}

	private static long utcMidnight(String isoInstant) {
		return Instant.parse(isoInstant).toEpochMilli();
	}

	@Test
	void midnightTodayUsesTokyoDateNotUtcDate() {
		long actual = DateTime.midnightToday(clock("Asia/Tokyo", "2026-03-10T08:00:00+09:00"));
		assertEquals(utcMidnight("2026-03-10T00:00:00Z"), actual);
		assertEquals(0L, actual % 86_400_000L);
	}

	@Test
	void midnightTodayUsesNewYorkDateNotUtcDate() {
		assertEquals(utcMidnight("2026-03-09T00:00:00Z"),
				DateTime.midnightToday(clock("America/New_York", "2026-03-09T21:00:00-04:00")));
	}

	@Test
	void localNowIsTheWallClockReadAsGmt() {
		assertEquals(Instant.parse("2026-12-24T05:30:00Z").toEpochMilli(),
				DateTime.localNow(clock("Asia/Tokyo", "2026-12-24T05:30:00+09:00")));
		assertEquals(Instant.parse("2026-12-23T20:00:00Z").toEpochMilli(),
				DateTime.localNow(clock("America/New_York", "2026-12-23T20:00:00-05:00")));
	}

	@Test
	void midnightTomorrowUsesLocalDate() {
		assertEquals(utcMidnight("2026-03-11T00:00:00Z"),
				DateTime.midnightTomorrow(clock("Asia/Tokyo", "2026-03-10T08:00:00+09:00")));
		assertEquals(utcMidnight("2026-03-10T00:00:00Z"),
				DateTime.midnightTomorrow(clock("America/New_York", "2026-03-09T21:00:00-04:00")));
	}

	@Test
	void midnightTodayAtExactUtcMidnight() {
		assertEquals(utcMidnight("2026-03-10T00:00:00Z"),
				DateTime.midnightToday(Clock.fixed(Instant.parse("2026-03-10T00:00:00Z"), ZoneOffset.UTC)));
	}

	@Test
	void midnightTomorrowAtEndOfTokyoYear() {
		assertEquals(utcMidnight("2027-01-01T00:00:00Z"),
				DateTime.midnightTomorrow(clock("Asia/Tokyo", "2026-12-31T23:59:59+09:00")));
	}

	@Test
	void noArgumentVersionsAreOrdered() {
		assertTrue(DateTime.midnightTomorrow() - DateTime.midnightToday() == 86_400_000L);
	}
}
