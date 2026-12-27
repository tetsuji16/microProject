/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** Read-only Chinese lunisolar display. Input is the already-determined ISO project day. */
final class ChineseLunisolarDisplay {
	static final LocalDate FIRST = LocalDate.of(1901, 2, 19);
	static final LocalDate LAST = LocalDate.of(2101, 1, 28);

	/** The year identifies the Gregorian year in which this lunar year began; it is not an era year. */
	record Date(int newYear, int month, boolean leap, int day) {
		/**
		 * Cell and header form. It names the calendar, as era-based calendars do; a bare year, month and day
		 * beside the primary date would read as a second Gregorian date.
		 */
		String shortLabel(Locale locale) {
			boolean japanese = "ja".equals(locale.getLanguage());
			return (japanese ? "農暦" : "Lunar ") + newYear + "/" + (leap ? (japanese ? "閏" : "leap ") : "") + month + "/" + day;
		}

		/** Long form for text that already names the calendar. */
		String label(Locale locale) {
			if ("ja".equals(locale.getLanguage()))
				return newYear + "年" + (leap ? "閏" : "") + month + "月" + day + "日";
			return newYear + ", " + (leap ? "leap month " : "month ") + month + ", day " + day;
		}
	}

	private ChineseLunisolarDisplay() {}

	static Date date(LocalDate iso) {
		if (iso.isBefore(FIRST) || iso.isAfter(LAST)) return null;
		int year = Math.min(iso.getYear(), 2100);
		ChineseLunisolarTable.Year data = ChineseLunisolarTable.forYear(year);
		if (iso.isBefore(data.newYear(year))) data = ChineseLunisolarTable.forYear(--year);
		int remaining = (int)ChronoUnit.DAYS.between(data.newYear(year), iso);
		int leap = data.leapAfter();
		for (int ordinal = 1; ordinal <= (leap == 0 ? 12 : 13); ordinal++) {
			int count = data.length(ordinal);
			if (remaining < count) {
				int number = leap != 0 && ordinal > leap ? ordinal - 1 : ordinal;
				return new Date(year, number, leap != 0 && ordinal == leap + 1, remaining + 1);
			}
			remaining -= count;
		}
		throw new IllegalStateException("noncontiguous Chinese calendar year data");
	}
}
