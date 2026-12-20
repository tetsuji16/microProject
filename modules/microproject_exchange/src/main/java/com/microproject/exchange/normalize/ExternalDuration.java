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
package com.microproject.exchange.normalize;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;

/**
 * A duration as it appears in an external file (quantity, unit, elapsed or working, percentage or
 * time span), independent of the library that parsed it. This is the single place that turns such
 * a value into a core duration and back; importers and exporters must not repeat the arithmetic.
 *
 * <p>Elapsed units have a fixed wall-clock length: a day is 24 hours, a week 7 days, a month 30
 * days and a year 365 days. Working days, weeks, months and years follow the source project's
 * declared defaults, or the same fixed lengths when no defaults are known.
 *
 * @param amount quantity in {@code unit}, or the percentage when {@code percent} is set
 * @param unit time unit; ignored for percentages
 * @param elapsed wall-clock (elapsed) rather than working time
 * @param percent the value is a percentage, not a time span
 */
public record ExternalDuration(double amount, Unit unit, boolean elapsed, boolean percent) {

	/** Time units shared by every external format. */
	public enum Unit {
		MINUTES, HOURS, DAYS, WEEKS, MONTHS, YEARS
	}

	/** Milliseconds in one minute; the one rounding boundary used when minutes are exchanged. */
	public static final long MILLIS_PER_MINUTE = 60_000L;

	private static final double MINUTES_PER_HOUR = 60.0d;
	private static final double MINUTES_PER_ELAPSED_DAY = 1440.0d;
	private static final double MINUTES_PER_ELAPSED_WEEK = 7 * MINUTES_PER_ELAPSED_DAY;
	private static final long MILLIS_PER_ELAPSED_DAY = 86_400_000L;
	private static final long MILLIS_PER_ELAPSED_MONTH = 30 * MILLIS_PER_ELAPSED_DAY;
	private static final long MILLIS_PER_ELAPSED_YEAR = 365 * MILLIS_PER_ELAPSED_DAY;
	private static final double MINUTES_PER_ELAPSED_MONTH = MILLIS_PER_ELAPSED_MONTH / MILLIS_PER_MINUTE;
	private static final double MINUTES_PER_ELAPSED_YEAR = MILLIS_PER_ELAPSED_YEAR / MILLIS_PER_MINUTE;
	private static final long MAX_MILLIS = (1L << 57) - 1L;

	public ExternalDuration {
		if (unit == null)
			unit = Unit.MINUTES;
	}

	/** A working or elapsed time span. */
	public static ExternalDuration of(double amount, Unit unit, boolean elapsed) {
		return new ExternalDuration(amount, unit, elapsed, false);
	}

	/** A percentage (for example a lag expressed as a percent of the predecessor). */
	public static ExternalDuration ofPercent(double percent, boolean elapsed) {
		return new ExternalDuration(percent, Unit.MINUTES, elapsed, true);
	}

	/**
	 * Expresses a core millisecond value as minutes, keeping the elapsed flag. This is the only
	 * place that divides engine milliseconds into external minutes.
	 */
	public static ExternalDuration ofMillis(long millis, boolean elapsed) {
		return of((double) millis / MILLIS_PER_MINUTE, Unit.MINUTES, elapsed);
	}

	/** Maps an MPXJ duration; {@code null} stays {@code null}, an unknown unit counts as minutes. */
	public static ExternalDuration fromMpxj(org.mpxj.Duration duration) {
		if (duration == null)
			return null;
		org.mpxj.TimeUnit source = duration.getUnits();
		if (source == null)
			return of(duration.getDuration(), Unit.MINUTES, false);
		boolean elapsed = source.isElapsed();
		return switch (source) {
			case PERCENT, ELAPSED_PERCENT -> ofPercent(duration.getDuration(), elapsed);
			case HOURS, ELAPSED_HOURS -> of(duration.getDuration(), Unit.HOURS, elapsed);
			case DAYS, ELAPSED_DAYS -> of(duration.getDuration(), Unit.DAYS, elapsed);
			case WEEKS, ELAPSED_WEEKS -> of(duration.getDuration(), Unit.WEEKS, elapsed);
			case MONTHS, ELAPSED_MONTHS -> of(duration.getDuration(), Unit.MONTHS, elapsed);
			case YEARS, ELAPSED_YEARS -> of(duration.getDuration(), Unit.YEARS, elapsed);
			default -> of(duration.getDuration(), Unit.MINUTES, elapsed);
		};
	}

	/** Maps an MPXJ unit to the core unit constant; {@code null} and unknown units are minutes. */
	public static int projectTimeUnit(org.mpxj.TimeUnit unit) {
		if (unit == null)
			return TimeUnit.MINUTES;
		return fromMpxj(org.mpxj.Duration.getInstance(0, unit)).projectTimeUnit();
	}

	/** The core unit constant for this value. */
	public int projectTimeUnit() {
		if (percent)
			return elapsed ? TimeUnit.ELAPSED_PERCENT : TimeUnit.PERCENT;
		return switch (unit) {
			case MINUTES -> elapsed ? TimeUnit.ELAPSED_MINUTES : TimeUnit.MINUTES;
			case HOURS -> elapsed ? TimeUnit.ELAPSED_HOURS : TimeUnit.HOURS;
			case DAYS -> elapsed ? TimeUnit.ELAPSED_DAYS : TimeUnit.DAYS;
			case WEEKS -> elapsed ? TimeUnit.ELAPSED_WEEKS : TimeUnit.WEEKS;
			case MONTHS -> elapsed ? TimeUnit.ELAPSED_MONTHS : TimeUnit.MONTHS;
			case YEARS -> elapsed ? TimeUnit.ELAPSED_YEARS : TimeUnit.YEARS;
		};
	}

	/** The MPXJ representation, used when writing. */
	public org.mpxj.Duration toMpxj() {
		org.mpxj.TimeUnit target;
		if (percent) {
			target = elapsed ? org.mpxj.TimeUnit.ELAPSED_PERCENT : org.mpxj.TimeUnit.PERCENT;
		} else {
			target = switch (unit) {
				case MINUTES -> elapsed ? org.mpxj.TimeUnit.ELAPSED_MINUTES : org.mpxj.TimeUnit.MINUTES;
				case HOURS -> elapsed ? org.mpxj.TimeUnit.ELAPSED_HOURS : org.mpxj.TimeUnit.HOURS;
				case DAYS -> elapsed ? org.mpxj.TimeUnit.ELAPSED_DAYS : org.mpxj.TimeUnit.DAYS;
				case WEEKS -> elapsed ? org.mpxj.TimeUnit.ELAPSED_WEEKS : org.mpxj.TimeUnit.WEEKS;
				case MONTHS -> elapsed ? org.mpxj.TimeUnit.ELAPSED_MONTHS : org.mpxj.TimeUnit.MONTHS;
				case YEARS -> elapsed ? org.mpxj.TimeUnit.ELAPSED_YEARS : org.mpxj.TimeUnit.YEARS;
			};
		}
		return org.mpxj.Duration.getInstance(amount, target);
	}

	/**
	 * Core milliseconds for a time span; an elapsed value carries the elapsed flag. Working days,
	 * weeks, months and years use {@code defaults} (the source project's declared values) or, when
	 * {@code null}, the fixed wall-clock lengths. A percentage is rejected.
	 */
	public long toMillis(org.mpxj.TimeUnitDefaultsContainer defaults) {
		if (percent)
			throw new IllegalArgumentException("Percent durations must be converted as percentages");
		double minutes;
		if (defaults == null || elapsed || unit == Unit.MINUTES || unit == Unit.HOURS) {
			minutes = amount * fixedMinutesPerUnit();
		} else {
			minutes = toMpxj().convertUnits(org.mpxj.TimeUnit.MINUTES, defaults).getDuration();
		}
		long millis = checkedMillis(minutes * MILLIS_PER_MINUTE);
		return elapsed ? Duration.setAsElapsed(millis) : millis;
	}

	/**
	 * Core milliseconds for a delay-like value (leveling delay, lag). A percentage has no meaning as
	 * a time span, so it counts as no delay instead of failing the whole import.
	 */
	public long toDelayMillis(org.mpxj.TimeUnitDefaultsContainer defaults) {
		return percent ? 0L : toMillis(defaults);
	}

	/**
	 * Encodes this value as a task-schedule duration using the owning project's unit defaults.
	 * Raw milliseconds can overlap the internal unit bits and are not safe to store directly.
	 */
	public long toProjectDuration(DurationDefaults defaults) {
		return Duration.getInstance(amount, projectTimeUnit(), defaults);
	}

	/** Null-safe form of {@link #toMillis}: {@code null} is zero. */
	public static long toMillis(org.mpxj.Duration duration, org.mpxj.TimeUnitDefaultsContainer defaults) {
		ExternalDuration value = fromMpxj(duration);
		return value == null ? 0L : value.toMillis(defaults);
	}

	/** Null-safe form of {@link #toDelayMillis}: {@code null} is zero. */
	public static long toDelayMillis(org.mpxj.Duration duration, org.mpxj.TimeUnitDefaultsContainer defaults) {
		ExternalDuration value = fromMpxj(duration);
		return value == null ? 0L : value.toDelayMillis(defaults);
	}

	/** Null-safe form of {@link #toProjectDuration}: {@code null} is zero. */
	public static long toProjectDuration(org.mpxj.Duration duration, DurationDefaults defaults) {
		ExternalDuration value = fromMpxj(duration);
		return value == null ? 0L : value.toProjectDuration(defaults);
	}

	/** Parses an MSPDI ISO duration as exact elapsed milliseconds. */
	public static Long parseMspdiMillis(String value) {
		if (value == null || value.isBlank()) return null;
		java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
			"^P(?:(\\d+)Y)?(?:(\\d+)M)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+(?:\\.\\d+)?)S)?)?$").matcher(value);
		if (!matcher.matches() || (matcher.group(1) == null && matcher.group(2) == null
				&& matcher.group(3) == null && matcher.group(4) == null && matcher.group(5) == null
				&& matcher.group(6) == null))
			throw new IllegalArgumentException("Invalid MSPDI duration: " + value);
		long years = matcher.group(1) == null ? 0L : Long.parseLong(matcher.group(1));
		long months = matcher.group(2) == null ? 0L : Long.parseLong(matcher.group(2));
		long days = matcher.group(3) == null ? 0L : Long.parseLong(matcher.group(3));
		long hours = matcher.group(4) == null ? 0L : Long.parseLong(matcher.group(4));
		long minutes = matcher.group(5) == null ? 0L : Long.parseLong(matcher.group(5));
		java.math.BigDecimal seconds = matcher.group(6) == null ? java.math.BigDecimal.ZERO
			: new java.math.BigDecimal(matcher.group(6));
		long millis = seconds.movePointRight(3).longValueExact();
		long total = Math.multiplyExact(years, MILLIS_PER_ELAPSED_YEAR);
		// These match the core's existing elapsed duration factors (365d/year,
		// 30d/month); do not reinterpret them using the project working calendar.
		total = Math.addExact(total, Math.multiplyExact(months, MILLIS_PER_ELAPSED_MONTH));
		total = Math.addExact(total, Math.multiplyExact(days, 86_400_000L));
		total = Math.addExact(total, Math.multiplyExact(hours, 3_600_000L));
		total = Math.addExact(total, Math.multiplyExact(minutes, 60_000L));
		return Long.valueOf(Math.addExact(total, millis));
	}


	/** Formats exact MSPDI clock work without losing fractional milliseconds. */
	public static String formatMspdiMillis(long millis) {
		if (millis < 0L) throw new IllegalArgumentException("MSPDI work row has negative work");
		long hours = millis / 3_600_000L;
		long minutes = (millis % 3_600_000L) / 60_000L;
		long seconds = millis % 60_000L / 1_000L;
		long fractionalMillis = millis % 1_000L;
		String secondsText = Long.toString(seconds);
		if (fractionalMillis != 0L) {
			String fraction = String.format(java.util.Locale.ROOT, "%03d", Long.valueOf(fractionalMillis));
			secondsText += "." + fraction.replaceFirst("0+$", "");
		}
		return "PT" + hours + "H" + minutes + "M" + secondsText + "S";
	}


	private double fixedMinutesPerUnit() {
		return switch (unit) {
			case MINUTES -> 1.0d;
			case HOURS -> MINUTES_PER_HOUR;
			case DAYS -> MINUTES_PER_ELAPSED_DAY;
			case WEEKS -> MINUTES_PER_ELAPSED_WEEK;
			case MONTHS -> MINUTES_PER_ELAPSED_MONTH;
			case YEARS -> MINUTES_PER_ELAPSED_YEAR;
		};
	}

	private static long checkedMillis(double value) {
		if (!Double.isFinite(value) || value < -MAX_MILLIS || value > MAX_MILLIS)
			throw new IllegalArgumentException("MPXJ duration is outside the supported millisecond range");
		return Math.round(value);
	}
}
