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
package com.microproject.field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.text.DateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.options.EditOption;
import com.microproject.util.DateTime;
import com.microproject.util.YearlessDateInputParser;

/**
 * The Task Information dialog converts typed dates through {@link FieldConverter}; the task sheet
 * parses them with {@link YearlessDateInputParser}. Both entry points must read the same text as
 * the same day (#2085). Stored values are GMT-read milliseconds (ADR-0003).
 */
class FieldConverterDateTextTest {
	private static final LocalDate DAY = LocalDate.of(2026, 12, 14);
	private Locale previousLocale;

	@BeforeEach
	void useJapaneseLocale() {
		previousLocale = Locale.getDefault();
		Locale.setDefault(Locale.JAPAN);
	}

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previousLocale);
	}

	@ParameterizedTest
	@ValueSource(strings = { "2026/12/14", "2026-12-14", "2026/12/14 ", "２０２６/１２/１４" })
	void dialogConversionReadsTheTypedDay(String text) throws Exception {
		Date converted = (Date) FieldConverter.convert(text, Date.class, null);
		assertEquals(DAY, gmtDay(converted), text);
	}

	@ParameterizedTest
	@ValueSource(strings = { "26/12/14", "26/12/14 " })
	void dialogConversionStillReadsATwoDigitYear(String text) throws Exception {
		Date converted = (Date) FieldConverter.convert(text, Date.class, null);
		assertEquals(DAY, gmtDay(converted), text);
	}

	@ParameterizedTest
	@ValueSource(strings = { "2026/12/14", "2026-12-14", "12/14" })
	void dialogAndTaskSheetReadTheSameDay(String text) throws Exception {
		Date sheet = YearlessDateInputParser.parse(text, EditOption.getInstance().getDateFormat(), null);
		Date dialog = (Date) FieldConverter.convert(text, Date.class, null);
		assertEquals(gmtDay(sheet), gmtDay(dialog), text);
	}

	@Test
	void rejectsDateWrittenInAnotherLocalesOrder() {
		withJapaneseShortFormat(() -> assertThrows(FieldParseException.class,
				() -> FieldConverter.convert("12/28/2026", Date.class, null)));
	}

	@Test
	void rejectsTrailingTextAfterADate() {
		withJapaneseShortFormat(() -> assertThrows(FieldParseException.class,
				() -> FieldConverter.convert("2026/12/14xyz", Date.class, null)));
	}

	@Test
	void stillReadsTwoDigitYearsAndIsoDates() throws Exception {
		withJapaneseShortFormat(() -> {
			assertEquals(LocalDate.of(2006, 3, 12),
					gmtDay((Date) FieldConverter.convert("06/3/12", Date.class, null)));
			assertEquals(LocalDate.of(2026, 12, 28),
					gmtDay((Date) FieldConverter.convert("2026/12/28", Date.class, null)));
		});
	}

	private static void withJapaneseShortFormat(ThrowingBody body) {
		EditOption option = EditOption.getInstance();
		DateFormat previous = option.getShortDateFormat();
		option.setShortDateFormat(DateTime.utcShortDateFormatInstance());
		try {
			body.run();
		} catch (RuntimeException failure) {
			throw failure;
		} catch (Exception failure) {
			throw new AssertionError(failure);
		} finally {
			option.setShortDateFormat(previous);
		}
	}

	@FunctionalInterface
	private interface ThrowingBody {
		void run() throws Exception;
	}

	private static LocalDate gmtDay(Date date) {
		return Instant.ofEpochMilli(date.getTime()).atOffset(ZoneOffset.UTC).toLocalDate();
	}
}
