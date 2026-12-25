/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import com.microproject.options.EditOption;
import com.microproject.util.DateTime;
import java.text.DateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Presentation for GMT-read schedule values (ADR-0003), not wall-clock instants. */
public final class ScheduleDateDisplay {
	private static final ZoneOffset PLAN_ZONE = ZoneOffset.UTC;

	private ScheduleDateDisplay() { }

	public static DateFormat date(int style) {
		return inPlanZone(DateFormat.getDateInstance(style));
	}

	public static String dateTime(long value) {
		return inPlanZone(DateTime.withPlainSpaces(DateFormat.getDateTimeInstance())).format(new Date(value));
	}

	/** A schedule date written as the sheet writes it: the user's or the locale's short date. */
	public static String tableDate(long value) {
		return tableDateFormat().format(new Date(value));
	}

	/** {@link #tableDate} followed by the time on the project clock. */
	public static String tableDateTime(long value) {
		return withTime(tableDateFormat(), new Date(value));
	}

	/** A moment of the real clock, such as a file's last change: the sheet's date order in the PC's zone. */
	public static String clockDateTime(Date value) {
		DateFormat date = tableDateFormat();
		date.setTimeZone(TimeZone.getDefault());
		return withTime(date, value);
	}

	/** A copy of the sheet's date-only format, safe to change. */
	public static DateFormat tableDateFormat() {
		return (DateFormat) AlternativeCalendarDisplay.gregorianPrimary(EditOption.getInstance().getShortDateFormat(),
				Locale.getDefault(Locale.Category.FORMAT), false).clone();
	}

	private static String withTime(DateFormat date, Date value) {
		DateFormat time = DateTime.withPlainSpaces(
				DateFormat.getTimeInstance(DateFormat.SHORT, Locale.getDefault(Locale.Category.FORMAT)));
		time.setTimeZone(date.getTimeZone());
		return date.format(value) + " " + time.format(value);
	}

	public static OffsetDateTime atProjectClock(long value) {
		return Instant.ofEpochMilli(value).atOffset(PLAN_ZONE);
	}

	public static LocalDate day(long value) {
		return atProjectClock(value).toLocalDate();
	}

	public static long midnight(LocalDate day) {
		return day.atStartOfDay(PLAN_ZONE).toInstant().toEpochMilli();
	}

	public static DateFormat inPlanZone(DateFormat format) {
		// Retain the existing locale's date style and calendar (e.g. Thai Buddhist years).
		format.setTimeZone(TimeZone.getTimeZone(PLAN_ZONE));
		return format;
	}
}
