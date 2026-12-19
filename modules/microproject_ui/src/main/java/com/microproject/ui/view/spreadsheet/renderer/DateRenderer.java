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
package com.microproject.ui.view.spreadsheet.renderer;

import java.awt.Component;
import java.text.DateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.Locale;
import javax.swing.JTable;
import com.microproject.options.CalendarOption;
import com.microproject.options.EditOption;
import com.microproject.ui.util.AlternativeCalendarDisplay;

/** Secondary calendar text belongs to the renderer, never to the editable cell or clipboard value. */
public class DateRenderer extends SimpleRenderer {
	private boolean secondaryLine;

	public boolean hasSecondaryLine() { return secondaryLine; }

	@Override
	public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
			boolean focused, int row, int column) {
		String tooltip = null;
		secondaryLine = false;
		if (value instanceof Date date) {
			Locale locale = Locale.getDefault(Locale.Category.FORMAT);
			DateFormat format = gregorianPrimary(EditOption.getInstance().getDateFormat(), locale,
				CalendarOption.getInstance().isShowTimeInDates());
			String primary = format.format(date);
			// Use the primary formatter's project-clock day, not the host clock day at that instant.
			value = primary;
			if (AlternativeCalendarDisplay.hasAlternateCalendar(locale)) {
				LocalDate day = LocalDate.ofInstant(Instant.ofEpochMilli(date.getTime()), format.getTimeZone().toZoneId());
				String secondary = AlternativeCalendarDisplay.companionDate(day, locale);
				if (!secondary.isEmpty()) {
					secondaryLine = table instanceof com.microproject.ui.view.spreadsheet.SpreadSheet sheet
						&& sheet.supportsStackedCalendarDates();
					value = secondaryLine ? twoLines(primary, secondary) : primary + " (" + secondary + ")";
					tooltip = AlternativeCalendarDisplay.dayTooltip(day, locale);
				}
			}
		}
		Component result = super.getTableCellRendererComponent(table, value, selected, focused, row, column);
		getAccessibleContext().setAccessibleName(tooltip);
		setToolTipText(tooltip); // renderers are reused across rows, including empty cells
		return result;
	}
	static String twoLines(String primary, String secondary) {
		return "<html><nobr>" + escape(primary) + "</nobr><br><nobr>" + escape(secondary) + "</nobr></html>";
	}

	private static String escape(String value) {
		return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	/** A Unicode calendar preference must not displace the primary date in this renderer. */
	static DateFormat gregorianPrimary(DateFormat format, Locale locale, boolean showTime) {
		if ("gregory".equals(format.getCalendar().getCalendarType())) return format;
		// Rebuild the localized short/timed pattern rather than retaining an era-dependent pattern.
		Locale isoLocale = new Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("ca", "gregory").build();
		DateFormat primary = showTime
			? DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, isoLocale)
			: DateFormat.getDateInstance(DateFormat.SHORT, isoLocale);
		primary.setCalendar(new GregorianCalendar(format.getTimeZone(), isoLocale));
		return primary;
	}
}
