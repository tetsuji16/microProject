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
package com.microproject.ui.view.spreadsheet.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;

import org.junit.jupiter.api.Test;

import com.microproject.util.DateTime;
import com.microproject.util.YearlessDateInputParser;
class YearlessDateInputParserTest {
	@Test
	void yearlessDateKeepsTheReferenceYearWhenAlreadyEarlier() throws Exception {
		Date reference = DateTime.calendarInstance(2020, Calendar.DECEMBER, 1).getTime();
		Date parsed = YearlessDateInputParser.parse("2/2", new SimpleDateFormat("yyyy/MM/dd"), reference);

		assertEquals(DateTime.calendarInstance(2020, Calendar.FEBRUARY, 2).getTime(), parsed);
	}

	@Test
	void yearlessDateKeepsSameYearWhenAlreadyLater() throws Exception {
		Date reference = DateTime.calendarInstance(2020, Calendar.DECEMBER, 1).getTime();
		Date parsed = YearlessDateInputParser.parse("12/2", new SimpleDateFormat("yyyy/MM/dd"), reference);

		assertEquals(DateTime.calendarInstance(2020, Calendar.DECEMBER, 2).getTime(), parsed);
	}

	@Test
	void fullDateInputUsesTheRequestedDateWithoutLenientRollover() throws Exception {
		SimpleDateFormat canonicalFormat = DateTime.dateFormatInstance("yyyy/MM/dd");
		Date parsed = YearlessDateInputParser.parse("2026/09/02", canonicalFormat, null);

		assertEquals("2026/09/02", canonicalFormat.format(parsed));
	}

	@Test
	void malformedFullDateIsRejectedInsteadOfNormalized() {
		org.junit.jupiter.api.Assertions.assertThrows(Exception.class,
				() -> YearlessDateInputParser.parse("2026/99/99", new SimpleDateFormat("yyyy/MM/dd"), null));
	}

	@Test
	void dialogDateFieldUsesTheUsersCurrentYear() throws Exception {
		System.out.println("year-boundary locale=" + java.util.Locale.getDefault().toLanguageTag()
			+ " display=" + java.util.Locale.getDefault(java.util.Locale.Category.DISPLAY).toLanguageTag()
			+ " format=" + java.util.Locale.getDefault(java.util.Locale.Category.FORMAT).toLanguageTag() + " zone=" + java.time.ZoneId.systemDefault());
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var field = new com.microproject.ui.dialog.util.MicroProjectDateField(DateTime.dateFormatInstance("yyyy/MM/dd"));
			int before = java.time.LocalDate.now().getYear();
			field.getTextField().setText("12/14");
			var actual = field.getDateValue().toInstant();
			int after = java.time.LocalDate.now().getYear();
			org.junit.jupiter.api.Assertions.assertTrue(java.util.stream.IntStream.of(before, after).anyMatch(year ->
				java.time.LocalDate.of(year, 12, 14).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().equals(actual)), actual::toString);
		});
	}

	@Test
	void dialogDateFieldDoesNotAcceptAYearOfMoreThanFourDigits() {
		SimpleDateFormat format = new SimpleDateFormat("yyyy/MM/dd");
		com.microproject.ui.dialog.util.MicroProjectDateField field = new com.microproject.ui.dialog.util.MicroProjectDateField(format);
		field.getTextField().setText("202630/11/16");
		org.junit.jupiter.api.Assertions.assertNull(field.getDateValue());
		field.getTextField().setText("2026/11/16");
		org.junit.jupiter.api.Assertions.assertNotNull(field.getDateValue());
	}
}
