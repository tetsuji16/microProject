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
package com.microproject.util;

import java.text.DateFormat;
import java.text.ParsePosition;
import java.text.ParseException;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.TimeZone;
import java.util.Locale;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.format.SignStyle;
import java.time.temporal.ChronoField;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class YearlessDateInputParser {
	private static final Pattern YEARLESS_DATE_PATTERN = Pattern.compile("^\\s*(\\d{1,2})\\s*[/-]\\s*(\\d{1,2})(?:\\s+(.*?))?\\s*$");
	private static final Pattern YEAR_PATTERN = Pattern.compile("(?<!\\d)\\d{4}(?!\\d)");
	private static final Pattern HISTORICAL_DATE_PATTERN = Pattern.compile("^(\\d{4})/(\\d{1,2})/(\\d{1,2})$");
	private static final Pattern ISO_DATE_PATTERN = Pattern.compile("^\\s*\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}\\s*$");

	private YearlessDateInputParser() {
	}

	/** True only for the input shape whose interpretation depends on the preceding row. */
	public static boolean needsReferenceDate(String text) {
		if (text == null) return false;
		String normalized = FullWidthInput.normalize(text).trim();
		return !YEAR_PATTERN.matcher(normalized).find() && YEARLESS_DATE_PATTERN.matcher(normalized).matches();
	}

	public static Date parse(String text, DateFormat fallbackFormat, Date referenceDate) throws ParseException {
		return parse(text, fallbackFormat, referenceDate, Clock.systemDefaultZone());
	}

	/** Schedule dates are GMT-read civil dates; no-reference input uses the user's local year. */
	static Date parse(String text, DateFormat fallbackFormat, Date referenceDate, Clock clock) throws ParseException {
		if (text == null) {
			return null;
		}
		String trimmed = FullWidthInput.normalize(text).trim();
		if (trimmed.isEmpty()) {
			return null;
		}

		if (!YEAR_PATTERN.matcher(trimmed).find()) {
			Matcher matcher = YEARLESS_DATE_PATTERN.matcher(trimmed);
			if (matcher.matches()) {
				int month = Integer.parseInt(matcher.group(1));
				int day = Integer.parseInt(matcher.group(2));
				String remainder = matcher.group(3);
				Date reference = referenceDate != null ? referenceDate : new Date(DateTime.midnightToday(clock));
				return buildDate(reference, month, day, remainder);
			}
		}
		if (fallbackFormat != null && ISO_DATE_PATTERN.matcher(trimmed).matches()) {
			return parseStrictIsoDate(trimmed);
		}

		try {
			return parseStrict(fallbackFormat, trimmed);
		} catch (ParseException e) {
			if (YEAR_PATTERN.matcher(trimmed).find()) {
				if (fallbackFormat == null) throw e;
				return parseStrictIsoDate(trimmed);
			} else {
				throw e;
			}
		}
	}

	private static final DateTimeFormatter ISO_INPUT = new DateTimeFormatterBuilder()
			.appendValue(ChronoField.YEAR, 4)
			.appendLiteral('/')
			.appendValue(ChronoField.MONTH_OF_YEAR, 1, 2, SignStyle.NOT_NEGATIVE)
			.appendLiteral('/')
			.appendValue(ChronoField.DAY_OF_MONTH, 1, 2, SignStyle.NOT_NEGATIVE)
			.toFormatter(Locale.ROOT)
			.withChronology(IsoChronology.INSTANCE)
			.withResolverStyle(ResolverStyle.STRICT);

	private static Date parseStrictIsoDate(String text) throws ParseException {
		String normalized = text.replace('-', '/');
		// SimpleDateFormat used GregorianCalendar's Julian/Gregorian cutover. Preserve
		// those historical dates while modern dates use the strict java.time parser.
		Matcher historical = HISTORICAL_DATE_PATTERN.matcher(normalized);
		if (historical.matches() && Integer.parseInt(historical.group(1)) <= 1582) {
			GregorianCalendar calendar = new GregorianCalendar(TimeZone.getTimeZone("GMT"), Locale.ROOT);
			calendar.clear();
			calendar.setLenient(false);
			calendar.set(Integer.parseInt(historical.group(1)), Integer.parseInt(historical.group(2)) - 1,
					Integer.parseInt(historical.group(3)), 0, 0, 0);
			try {
				return calendar.getTime();
			} catch (IllegalArgumentException e) {
				throw new ParseException(text, 0);
			}
		}
		try {
			LocalDate date = LocalDate.parse(normalized, ISO_INPUT);
			return Date.from(date.atStartOfDay(ZoneOffset.UTC).toInstant());
		} catch (java.time.format.DateTimeParseException e) {
			throw new ParseException(text, e.getErrorIndex());
		}
	}

	/**
	 * DateFormat.parse(String) accepts a valid prefix and silently normalizes
	 * impossible dates (for example a swapped year/month).  That is dangerous
	 * in a spreadsheet editor because a typo can move a task to an unrelated
	 * date.  Require the complete input to parse and disable lenient rollover.
	 */
	public static Date parseStrict(DateFormat format, String text) throws ParseException {
		if (format == null) {
			throw new ParseException(text, 0);
		}
		DateFormat strict = (DateFormat) format.clone();
		strict.setLenient(false);
		ParsePosition position = new ParsePosition(0);
		Date result = strict.parse(text, position);
		if (result == null || position.getIndex() != text.length()) {
			int error = position.getErrorIndex() >= 0 ? position.getErrorIndex() : position.getIndex();
			throw new ParseException(text, error);
		}
		// A year typed with more than four digits (for example by inserting digits inside the
		// year) is a typo, not a date 200 thousand years away.
		java.util.Calendar parsed = strict.getCalendar();
		parsed.setTime(result);
		if (parsed.get(java.util.Calendar.YEAR) > 9999 && parsed.get(java.util.Calendar.ERA) == GregorianCalendar.AD) {
			throw new ParseException(text, 0);
		}
		return result;
	}

	private static Date buildDate(Date referenceDate, int month, int day, String remainder) throws ParseException {
		ZoneId zone = DateTime.calendarInstance().getTimeZone().toZoneId();
		ZonedDateTime reference = ZonedDateTime.ofInstant(referenceDate.toInstant(), zone);
		ZonedDateTime candidate;
		try {
			candidate = reference
				.withMonth(month)
				.withDayOfMonth(day)
				.withHour(0)
				.withMinute(0)
				.withSecond(0)
				.withNano(0);

			if (remainder != null && !remainder.isEmpty()) {
				candidate = applyTime(candidate, remainder);
			}

			return Date.from(candidate.toInstant());
		} catch (DateTimeException e) {
			ParseException parseException = new ParseException("Invalid yearless date", 0);
			parseException.initCause(e);
			throw parseException;
		}
	}

	/** Text after the month and day must be a time; anything else is not silently dropped (#3538). */
	private static ZonedDateTime applyTime(ZonedDateTime dateTime, String remainder) throws ParseException {
		String[] parts = remainder.trim().split(":", -1);
		if (parts.length < 2 || parts.length > 3) {
			throw new ParseException(remainder, 0);
		}
		try {
			int hour = Integer.parseInt(parts[0].trim());
			int minute = Integer.parseInt(parts[1].trim());
			ZonedDateTime result = dateTime.withHour(hour).withMinute(minute);
			if (parts.length > 2) {
				result = result.withSecond(Integer.parseInt(parts[2].trim()));
			}
			return result.withNano(0);
		} catch (NumberFormatException invalid) {
			throw new ParseException(remainder, 0);
		}
	}
}
