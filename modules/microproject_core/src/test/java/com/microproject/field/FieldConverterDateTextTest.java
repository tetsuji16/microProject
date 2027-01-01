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
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
	private DateFormat previousDateFormat;
	private DateFormat previousShortDateFormat;

	@BeforeEach
	void useJapaneseLocale() {
		previousLocale = Locale.getDefault();
		previousDateFormat = EditOption.getInstance().getDateFormat();
		previousShortDateFormat = EditOption.getInstance().getShortDateFormat();
		useLocale(Locale.JAPAN);
	}

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previousLocale);
		EditOption.getInstance().setDateFormat((SimpleDateFormat) previousDateFormat);
		EditOption.getInstance().setShortDateFormat(previousShortDateFormat);
	}

	private static void useLocale(Locale locale) {
		Locale.setDefault(locale);
		EditOption.getInstance().setDateFormat(DateTime.utcDateFormatInstance());
		EditOption.getInstance().setShortDateFormat(DateTime.utcShortDateFormatInstance());
	}

	@ParameterizedTest
	@ValueSource(strings = { "12/28/2026", "2026/13/1", "2026/2/30", "26/13/1",
			"١٢/٢٨/٢٠٢٦" })
	void anImpossibleDateIsRefusedInsteadOfRolledOver(String text) {
		assertThrows(FieldParseException.class, () -> FieldConverter.convert(text, Date.class, null), text);
	}

	@ParameterizedTest
	@ValueSource(strings = { "2026/12/14x", "26/12/14 abc", "2026/12/14 2026", "12/14 abc", "12/14 10:xx" })
	void charactersLeftAfterTheDateAreRefused(String text) {
		assertThrows(FieldParseException.class, () -> FieldConverter.convert(text, Date.class, null), text);
	}

	@ParameterizedTest
	@ValueSource(strings = { "ar", "de-DE", "en-US", "en-GB", "fa-IR", "fr-FR", "hi-IN", "ja-JP", "ko-KR",
			"ru-RU", "th-TH", "vi-VN", "zh-CN", "zh-TW" })
	void everyLanguageRefusesAnImpossibleDateAndTrailingText(String tag) {
		useLocale(Locale.forLanguageTag(tag));
		String typed = DateTime.utcShortDateFormatInstance().format(Date.from(Instant.parse("2026-12-28T00:00:00Z")));
		for (String text : new String[] { "99/99/2026", typed + "x", "99.99.2026" })
			assertThrows(FieldParseException.class, () -> FieldConverter.convert(text, Date.class, null), tag + " " + text);
	}

	@ParameterizedTest
	@CsvSource({ "06/3/12,2006-03-12", "2026/12/28,2026-12-28" })
	void acceptedInputKeepsItsDay(String text, LocalDate expected) throws Exception {
		assertEquals(expected, gmtDay((Date) FieldConverter.convert(text, Date.class, null)), text);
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

	@org.junit.jupiter.api.Test
	void dialogYearlessInputUsesTheUsersCurrentYear() throws Exception {
		useLocale(previousLocale);
		System.out.println("year-boundary locale=" + Locale.getDefault().toLanguageTag()
			+ " display=" + Locale.getDefault(Locale.Category.DISPLAY).toLanguageTag()
			+ " format=" + Locale.getDefault(Locale.Category.FORMAT).toLanguageTag() + " zone=" + java.time.ZoneId.systemDefault());
		// Independent civil-date oracle, not the parser's own clock helper.
		int before = LocalDate.now().getYear();
		LocalDate actual = gmtDay((Date) FieldConverter.convert("12/14", Date.class, null));
		int after = LocalDate.now().getYear();
		org.junit.jupiter.api.Assertions.assertTrue(actual.equals(LocalDate.of(before, 12, 14)) || actual.equals(LocalDate.of(after, 12, 14)), actual::toString);
	}

	private static LocalDate gmtDay(Date date) {
		return Instant.ofEpochMilli(date.getTime()).atOffset(ZoneOffset.UTC).toLocalDate();
	}
}
