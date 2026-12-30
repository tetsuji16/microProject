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
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.time.Instant;
import java.text.SimpleDateFormat;
import java.util.TimeZone;

import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import com.microproject.field.Field;
import com.microproject.options.CalendarOption;
import com.microproject.options.EditOption;
import com.microproject.ui.view.spreadsheet.renderer.DateRenderer;
import com.microproject.util.DateTime;

@Isolated("global locale and date preferences")
class DateFieldSupportTest {
	@Test
	void defaultDateUsesStartAndEndFieldRules() {
		Field startField = new Field();
		startField.setStartValue(true);
		Field endField = new Field();
		endField.setEndValue(true);

		var settings = CalendarOption.getNewInstance();
		settings.setDefaultStartHour(10);
		settings.setDefaultEndHour(15);
		var undo = new com.microproject.undo.DataFactoryUndoController();
		var pool = com.microproject.model.resource.ResourcePool.createRourcePool("default-dates", undo);
		var owner = com.microproject.model.task.Project.createProject(pool, undo);
		owner.setCalendarOption(settings);
		var context = DateFieldSupport.contextFor(owner);

		Date startDate = DateFieldSupport.defaultDateFor(startField, context);
		Date endDate = DateFieldSupport.defaultDateFor(endField, context);

		assertEquals(new Date(settings.makeValidStart(DateTime.midnightToday(), true)), startDate);
		assertEquals(new Date(settings.makeValidEnd(DateTime.midnightToday(), true)), endDate);
	}

	@Test
	void referenceDateScansPreviousRowsForLastRealDate() {
		Date firstDate = DateTime.calendarInstance(2026, Calendar.JUNE, 3).getTime();
		Date secondDate = DateTime.calendarInstance(2026, Calendar.JUNE, 5).getTime();
		DefaultTableModel model = new DefaultTableModel(
			new Object[][] {
				{ firstDate },
				{ null },
				{ secondDate },
			},
			new Object[] { "Date" }
		);
		JTable table = new JTable(model);

		Date reference = DateFieldSupport.referenceDateFromPreviousRows(table, 2, 0);

		assertEquals(firstDate, reference);
		assertNull(DateFieldSupport.referenceDateFromPreviousRows(table, 0, 0));
	}

	@Test
	void dateFormatSelectionReturnsNonNullFormat() {
		Field field = new Field();
		field.setDateOnly(true);

		assertNotNull(DateFieldSupport.dateFormatFor(field));
		assertNotNull(DateFieldSupport.dateFormatFor(null));
	}

	@Test
	void annotationTextUsesDateOnlyShorteningRules() throws Exception {
		// Independent literals from the known Gregorian date, not EditOption's potentially Buddhist year.
		record Example(String tag, String shortened, String complete, String timed) {}
		for (Example example : java.util.List.of(
				new Example("en-US", "7/4", "7/4/26", "Jul 4, 2026, 3:30:00 PM"),
				new Example("ja-JP", "2026/07", "2026/07/04", "2026/07/04 15:30:00"),
				new Example("th-TH", "4/7", "4/7/26", "4 ก.ค. 2026 15:30:00"))) {
			GregorianPrimaryDateTestSupport.withLocale(Locale.forLanguageTag(example.tag()), () -> {
				Date date = Date.from(Instant.parse("2026-07-04T15:30:00Z"));
				Field dateOnlyField = new Field();
				dateOnlyField.setDateOnly(true);
				Field dateTimeField = new Field();
				assertEquals(example.shortened(), DateFieldSupport.annotationTextFor(date, dateOnlyField));
				assertEquals(example.complete(), DateFieldSupport.annotationTextFor(date, dateTimeField));
				CalendarOption.getInstance().setShowTimeInDates(true);
				assertEquals(example.shortened(), DateFieldSupport.annotationTextFor(date, dateOnlyField));
				assertEquals(example.timed(), DateFieldSupport.annotationTextFor(date, dateTimeField));
			});
		}
	}

	@Test
	void annotationTextPassesThroughNonDateValues() {
		assertEquals("alpha", DateFieldSupport.annotationTextFor("alpha", null));
	}

	@Test
	void projectDateCellRendererUsesTheActiveDateFormat() throws Exception {
		record Example(String tag, String gregorian) {}
		for (Example example : java.util.List.of(
				new Example("en-US", "1/2/26"), new Example("ja-JP", "2026/01/02"),
				new Example("th-TH", "2/1/26"))) {
			GregorianPrimaryDateTestSupport.withLocale(Locale.forLanguageTag(example.tag()), () -> {
				Date date = Date.from(Instant.parse("2026-01-02T00:00:00Z"));
				var renderer = new DateRenderer();
				JLabel rendered = (JLabel) renderer.getTableCellRendererComponent(null, date, false, false, 0, 0);
				assertEquals(example.gregorian(), rendered.getText());
				// A custom Gregorian format remains the active user's format, not a forced locale default.
				var custom = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
				custom.setTimeZone(TimeZone.getTimeZone("UTC"));
				EditOption.getInstance().setShortDateFormat(custom);
				renderer.getTableCellRendererComponent(null, date, false, false, 0, 0);
				assertEquals("2026-01-02", rendered.getText());
			});
		}
	}
}
