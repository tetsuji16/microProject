/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import com.microproject.util.DateTime;
import java.text.DateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;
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
