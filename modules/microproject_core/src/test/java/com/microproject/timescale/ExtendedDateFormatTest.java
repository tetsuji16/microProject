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
package com.microproject.timescale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.util.Calendar;
import java.util.Locale;

import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.util.DateTime;

class ExtendedDateFormatTest {
	private static final Locale LOCALE = Locale.ENGLISH;

	private static final long FEBRUARY = DateTime.calendarInstance(2026, Calendar.FEBRUARY, 15).getTimeInMillis();
	private static final long MAY = DateTime.calendarInstance(2026, Calendar.MAY, 15).getTimeInMillis();
	private static final long AUGUST = DateTime.calendarInstance(2026, Calendar.AUGUST, 15).getTimeInMillis();
	private static final long NOVEMBER = DateTime.calendarInstance(2026, Calendar.NOVEMBER, 15).getTimeInMillis();

	private static String format(String pattern, long millis) {
		return new ExtendedDateFormat(pattern, LOCALE).format(millis);
	}

	@Test
	void singleQuarterLetterAppendsTheQuarterNumber() {
		String prefix = Messages.getString("Date.Quarter1");
		assertEquals(prefix + "1", format("Q", FEBRUARY));
		assertEquals(prefix + "2", format("Q", MAY));
		assertEquals(prefix + "3", format("Q", AUGUST));
		assertEquals(prefix + "4", format("Q", NOVEMBER));
	}

	@Test
	void doubleQuarterLetterUsesTheLongLabelAndASeparator() {
		String prefix = Messages.getString("Date.Quarter2");
		assertEquals(prefix + " 1", format("QQ", FEBRUARY));
		assertEquals(prefix + " 4", format("QQ", NOVEMBER));
	}

	@Test
	void singleHalfLetterAppendsTheHalfNumber() {
		String prefix = Messages.getString("Date.Half1");
		assertEquals(prefix + "1", format("L", FEBRUARY));
		assertEquals(prefix + "1", format("L", MAY));
		assertEquals(prefix + "2", format("L", AUGUST));
		assertEquals(prefix + "2", format("L", NOVEMBER));
	}

	@Test
	void doubleHalfLetterUsesTheLongLabelAndASeparator() {
		String prefix = Messages.getString("Date.Half2");
		assertEquals(prefix + " 1", format("LL", FEBRUARY));
		assertEquals(prefix + " 2", format("LL", NOVEMBER));
	}

	@Test
	void plainPatternsKeepTheirLocaleFormatting() {
		assertEquals("2026/02/15", format("yyyy/MM/dd", FEBRUARY));
		assertEquals("Feb 2026", format("MMM yyyy", FEBRUARY));
	}

	@Test
	void quarterAndHalfPrefixesCombineWithAPlainPattern() {
		String quarter = Messages.getString("Date.Quarter1");
		String half = Messages.getString("Date.Half1");
		assertEquals(quarter + "3 Aug 2026", format("Q MMM yyyy", AUGUST));
		assertEquals(half + "2 Nov 2026", format("L MMM yyyy", NOVEMBER));
	}

	@Test
	void threeOrMoreConsecutiveLNotTreatedAsPrefix() {
		// LLL is month short name in DateTimeFormatter, not a half-year prefix
		assertEquals("Feb 15", format("LLL d", FEBRUARY));
		assertEquals("May 15", format("LLL d", MAY));
		// LLLL is full month name
		assertEquals("February 15", format("LLLL d", FEBRUARY));
		// LLLLL is narrow month name
		assertEquals("F 15", format("LLLLL d", FEBRUARY));
	}

	@Test
	void threeOrMoreConsecutiveQNotTreatedAsPrefix() {
		// QQQ is not a standard DateTimeFormatter pattern, but should not be treated as QQ + Q
		// This should fall through to DateTimeFormatter which will reject it, then fall back
		assertDoesNotThrow(() -> new ExtendedDateFormat("QQQ", LOCALE));
	}

	@Test
	void invalidPatternFallsBackToSimpleDateFormat() {
		// 'aa' is rejected by DateTimeFormatter (a is single letter) but accepted by SimpleDateFormat
		ExtendedDateFormat fmt = new ExtendedDateFormat("aa", LOCALE);
		assertDoesNotThrow(() -> fmt.format(FEBRUARY));
		// Verify it produces something reasonable (AM/PM)
		String result = fmt.format(FEBRUARY);
		assertEquals("AM", result); // February 15 2026 00:00 GMT is AM
	}

	@Test
	void invalidPatternFallsBackToDefaultFormat() {
		// Unclosed quote is rejected by both DateTimeFormatter and SimpleDateFormat
		ExtendedDateFormat fmt = new ExtendedDateFormat("'abc", LOCALE);
		assertDoesNotThrow(() -> fmt.format(FEBRUARY));
		// Should fall back to yyyy-MM-dd
		assertEquals("2026-02-15", fmt.format(FEBRUARY));
	}

	@Test
	void constructorDoesNotThrowForAnyPattern() {
		assertDoesNotThrow(() -> new ExtendedDateFormat("invalid{{{", LOCALE));
		assertDoesNotThrow(() -> new ExtendedDateFormat("", LOCALE));
		assertDoesNotThrow(() -> new ExtendedDateFormat(null, LOCALE));
		assertDoesNotThrow(() -> new ExtendedDateFormat("yyyy/MM/dd", LOCALE));
		assertDoesNotThrow(() -> new ExtendedDateFormat("QQQQ", LOCALE));
		assertDoesNotThrow(() -> new ExtendedDateFormat("LLLL", LOCALE));
	}
}
