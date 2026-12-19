/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.FormatStyle;
import java.util.Locale;

/** Formats the same human-facing observation time in the chart and confirmation dialog. */
public final class ObservationTimeDisplay {
	private ObservationTimeDisplay() { }

	public static String format(Instant instant) {
		return format(instant, Locale.getDefault(Locale.Category.FORMAT), ZoneId.systemDefault());
	}

	public static String format(Instant instant, Locale locale, ZoneId zone) {
		return new DateTimeFormatterBuilder()
			.appendLocalized(FormatStyle.MEDIUM, FormatStyle.MEDIUM)
			.appendLiteral(" (UTC")
			.appendOffset("+HH:MM:ss", "+00:00")
			.appendLiteral(')')
			.toFormatter(locale)
			.withZone(zone)
			.format(instant);
	}
}
