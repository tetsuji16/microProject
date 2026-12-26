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

import java.text.DateFormat;
import java.text.ParseException;
import java.util.Date;

import javax.swing.JTable;

import com.microproject.field.Field;
import com.microproject.field.FieldConverter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectContext;
import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.options.CalendarOption;
import com.microproject.options.EditOption;
import com.microproject.util.DateTime;
import com.microproject.util.YearlessDateInputParser;

/**
 * Shared date-input helpers used by spreadsheet and dialog editors.
 */
public final class DateFieldSupport {
	private DateFieldSupport() {
	}

	public static DateFormat dateFormatFor(Field field) {
		java.util.Locale locale = java.util.Locale.getDefault(java.util.Locale.Category.FORMAT);
		if (field != null && field.isDateOnly()) {
			return AlternativeCalendarDisplay.gregorianPrimary(EditOption.getInstance().getShortDateFormat(), locale, false);
		}
		// Same primary calendar as DateRenderer, so F2 opens the date that the cell shows.
		return AlternativeCalendarDisplay.gregorianPrimary(EditOption.getInstance().getDateFormat(), locale,
			CalendarOption.getInstance().isShowTimeInDates());
	}

	/** The default times of the document that owns {@code owner}; a pool of several documents has no single one. */
	public static ProjectContext contextFor(NodeModelDataFactory owner) {
		if (owner instanceof Project project) return project.context();
		if (owner instanceof ResourcePool pool && pool.getProjects().size() == 1)
			return pool.getProjects().get(0).context();
		return ProjectContext.detached();
	}

	public static Date defaultDateFor(Field field, ProjectContext context) {
		long date = context.today();
		if (field != null) {
			if (field.isStartValue()) {
				date = context.makeValidStart(date, true);
			} else if (field.isEndValue()) {
				date = context.makeValidEnd(date, true);
			}
		}
		return new Date(date);
	}

	public static Date parseYearless(String text, DateFormat fallbackFormat, Date referenceDate) throws ParseException {
		return YearlessDateInputParser.parse(text, fallbackFormat, referenceDate);
	}

	/** Leave explicit dates, optional null dates and non-date fields to their existing converter. */
	public static Object resolveYearless(Field field, String text, java.util.function.Supplier<Date> anchor) {
		if (field == null || !field.isDate() || !YearlessDateInputParser.needsReferenceDate(text)) return text;
		try {
			return parseYearless(text, dateFormatFor(field), anchor.get());
		} catch (ParseException invalid) {
			throw new IllegalArgumentException(com.microproject.i18n.Messages.getString("Message.invalidDate"), invalid);
		}
	}

	public static Date referenceDateFromPreviousRows(JTable table, int editingRow, int editingColumn) {
		if (table == null || editingRow <= 0 || editingColumn < 0) {
			return null;
		}
		for (int row = editingRow - 1; row >= 0; row--) {
			Object candidate = table.getValueAt(row, editingColumn);
			if (candidate instanceof Date date && !DateTime.getZeroDate().equals(date)) {
				return date;
			}
		}
		return null;
	}

	public static String annotationTextFor(Object value, Field field) {
		if (value == null) {
			return null;
		}
		if (value instanceof Date date) {
			return annotationTextFor(date, field);
		}
		return FieldConverter.toString(value, value.getClass(), null);
	}

	public static String annotationTextFor(Date value, Field field) {
		if (value == null) {
			return null;
		}
		DateFormat format = dateFormatFor(field);
		String text = format.format(value);
		if (field == null || field.isDateOnly()) {
			return shortenShortDateText(text);
		}
		return text;
	}

	private static String shortenShortDateText(String text) {
		if (text == null) {
			return null;
		}
		int slash = text.lastIndexOf('/');
		if (slash > 0) {
			return text.substring(0, slash);
		}
		return text;
	}
}
