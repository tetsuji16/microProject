/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import java.time.Clock;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Locale;

import com.microproject.datatype.DurationDefaults;
import com.microproject.options.CalendarOption;
import com.microproject.util.DateTime;

/** Immutable calculation inputs. Schedule values encode local wall time in UTC. */
public record ProjectContext(DurationDefaults durationDefaults, LocalTime startTime,
		LocalTime finishTime, int weekStartsOn, Locale locale, Clock clock) {
	static ProjectContext capture(CalendarOption calendar, DurationDefaults units, Locale locale, Clock clock) {
		return new ProjectContext(units,
			CalendarOption.timeOfDay(calendar.getDefaultStartTime(), calendar.getDefaultStartHour()).withSecond(0),
			CalendarOption.timeOfDay(calendar.getDefaultEndTime(), calendar.getDefaultEndHour()).withSecond(0),
			calendar.getWeekStartsOn(), locale, clock);
	}

	/** Inputs for a value that belongs to no document: the defaults, never those of the active document. */
	public static ProjectContext detached() {
		CalendarOption option = CalendarOption.getDefaultInstance();
		return capture(option, DurationDefaults.PRODUCT_DEFAULTS.withCalendar(option),
			Locale.getDefault(), Clock.systemDefaultZone());
	}

	public ZoneId zoneId() { return clock.getZone(); }
	public long today() { return DateTime.midnightToday(clock); }
	public double workingDayFraction() { return durationDefaults.minutesPerDay() / 1440.0; }

	public long makeValidStart(long value, boolean force) {
		return applyTime(value, force, startTime);
	}

	public long makeValidEnd(long value, boolean force) {
		return applyTime(value, force, finishTime);
	}

	private static long applyTime(long value, boolean force, LocalTime time) {
		long minute = DateTime.minuteFloor(value);
		long day = DateTime.dayFloor(minute);
		return force || minute == day ? day + time.toSecondOfDay() * 1000L : minute;
	}
}
