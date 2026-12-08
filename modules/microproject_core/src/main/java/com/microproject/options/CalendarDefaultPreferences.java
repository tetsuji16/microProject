/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.options;

import java.time.LocalTime;
import java.util.Calendar;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;
import com.microproject.util.DateTime;

/** Versioned app-owned preferences, separate from project data and the former draft's keys. */
final class CalendarDefaultPreferences {
	static final String NODE = "/com/microproject/options/calendar-defaults";
	static final String LEGACY_NODE = "/com/microproject/options/calendar";
	static final String SNAPSHOT = "snapshot";
	private static final int SECONDS_PER_DAY = 86_400;
	private static final Logger LOG = Logger.getLogger(CalendarDefaultPreferences.class.getName());

	private CalendarDefaultPreferences() { }

	record State(CalendarOption option, DurationDefaults durationDefaults) {
		State withOption(CalendarOption option) {
			return new State(option, durationDefaults.withCalendar(option));
		}
	}

	static State load() {
		try {
			return load(Preferences.userRoot());
		} catch (SecurityException denied) {
			LOG.log(Level.WARNING, "Calendar default preferences could not be read", denied);
			return product();
		}
	}

	static State load(Preferences root) {
		try {
			String persisted = root.nodeExists(NODE) ? root.node(NODE).get(SNAPSHOT, null) : null;
			if (persisted != null) return parse(persisted);
			if (root.nodeExists(LEGACY_NODE)) {
				Preferences legacy = root.node(LEGACY_NODE);
				if ("true".equals(legacy.get("calendarDefaultsSaved", null))) return readLegacy(legacy);
			}
		} catch (BackingStoreException | RuntimeException invalid) {
			// A corrupt new snapshot must not resurrect obsolete draft values or rewrite installed data.
			LOG.log(Level.WARNING, "Calendar defaults are unavailable; using product defaults", invalid);
		}
		return product();
	}

	static void save(State state) throws BackingStoreException {
		save(Preferences.userRoot(), state);
	}

	static void save(Preferences root, State state) throws BackingStoreException {
		String next = encode(state); // Never touch preferences unless every field is valid.
		Preferences store = root.node(NODE);
		String before = store.get(SNAPSHOT, null);
		try {
			store.put(SNAPSHOT, next);
			store.flush();
		} catch (BackingStoreException | RuntimeException failure) {
			try {
				if (before == null) store.remove(SNAPSHOT);
				else store.put(SNAPSHOT, before);
				store.flush();
			} catch (BackingStoreException | RuntimeException rollbackFailure) {
				failure.addSuppressed(rollbackFailure);
			}
			throw failure;
		}
	}

	private static State product() {
		return new State(CalendarOption.getNewInstance(), DurationDefaults.PRODUCT_DEFAULTS);
	}

	private static String encode(State state) {
		CalendarOption o = state.option();
		DurationDefaults d = state.durationDefaults();
		String snapshot = String.join("|", "2", Integer.toString(o.getWeekStartsOn()),
			Integer.toString(o.getFiscalYearStartsIn()),
			Integer.toString(CalendarOption.timeOfDay(o.getDefaultStartTime(), o.getDefaultStartHour()).toSecondOfDay()),
			Integer.toString(CalendarOption.timeOfDay(o.getDefaultEndTime(), o.getDefaultEndHour()).toSecondOfDay()),
			Double.toString(o.getHoursPerDay()), Double.toString(o.getHoursPerWeek()), Double.toString(o.getDaysPerMonth()),
			Long.toString(o.getDefaultDuration()), Boolean.toString(o.isShowTimeInDates()),
			Boolean.toString(o.isAddedCalendarTimeIsNonStop()), Integer.toString(d.durationEnteredIn()), Integer.toString(d.workUnit()));
		parse(snapshot);
		return snapshot;
	}

	private static State parse(String text) {
		String[] f = text.split("\\|", -1);
		if (f.length != 13 || !"2".equals(f[0])) throw new IllegalArgumentException("Unknown calendar defaults snapshot");
		CalendarOption o = CalendarOption.getNewInstance();
		o.setWeekStartsOn(integer(f[1], Calendar.SUNDAY, Calendar.SATURDAY));
		o.setFiscalYearStartsIn(integer(f[2], 0, 12));
		o.setDefaultStartTime(clock(integer(f[3], 0, SECONDS_PER_DAY - 1)));
		o.setDefaultEndTime(clock(integer(f[4], 0, SECONDS_PER_DAY - 1)));
		setWorkingUnits(o, f[5], f[6], f[7]);
		o.setDefaultDuration(validateDuration(Long.parseLong(f[8])));
		o.setShowTimeInDates(booleanValue(f[9]));
		o.setAddedCalendarTimeIsNonStop(booleanValue(f[10]));
		return state(o, timeUnit(f[11]), timeUnit(f[12]));
	}

	private static State readLegacy(Preferences old) {
		CalendarOption o = CalendarOption.getNewInstance();
		o.setWeekStartsOn(integer(old.get("weekStartsOn", ""), Calendar.SUNDAY, Calendar.SATURDAY));
		// Keep the stored form representation (1–12, or untouched January 0) for POD compatibility.
		o.setFiscalYearStartsIn(integer(old.get("fiscalYearStartsIn", ""), 0, 12));
		o.setDefaultStartHour(integer(old.get("defaultStartHour", ""), 0, 23));
		o.setDefaultEndHour(integer(old.get("defaultEndHour", ""), 0, 23));
		setWorkingUnits(o, old.get("hoursPerDay", ""), old.get("hoursPerWeek", ""), old.get("daysPerMonth", ""));
		o.setAddedCalendarTimeIsNonStop(booleanValue(old.get("addedCalendarTimeIsNonStop", "")));
		o.setShowTimeInDates(booleanValue(old.get("showTimeInDates", "")));
		return state(o, DurationDefaults.PRODUCT_DEFAULTS.durationEnteredIn(), DurationDefaults.PRODUCT_DEFAULTS.workUnit());
	}

	private static State state(CalendarOption o, int durationUnit, int workUnit) {
		return new State(o, new DurationDefaults(o.getHoursPerDay() * 60D, o.getHoursPerWeek() * 60D,
			o.getDaysPerMonth(), durationUnit, workUnit));
	}

	private static void setWorkingUnits(CalendarOption o, String day, String week, String month) {
		o.setHoursPerDay(wholeUnit(day, 60, 1440));
		o.setHoursPerWeek(wholeUnit(week, 60, 10080));
		o.setDaysPerMonth(wholeUnit(month, 1, 31));
	}

	/** The existing project exchange header requires exact whole minutes and whole days. */
	private static double wholeUnit(String text, int scale, int max) {
		double value = Double.parseDouble(text);
		double scaled = value * scale;
		if (!Double.isFinite(scaled) || scaled < 1 || scaled > max || scaled != Math.rint(scaled))
			throw new IllegalArgumentException("Calendar default is outside the supported range or precision");
		return value;
	}

	private static java.util.GregorianCalendar clock(int secondOfDay) {
		LocalTime time = LocalTime.ofSecondOfDay(secondOfDay);
		var clock = DateTime.calendarInstance();
		clock.set(Calendar.HOUR_OF_DAY, time.getHour());
		clock.set(Calendar.MINUTE, time.getMinute());
		clock.set(Calendar.SECOND, time.getSecond());
		clock.set(Calendar.MILLISECOND, 0);
		return clock;
	}

	private static int integer(String text, int min, int max) {
		int value = Integer.parseInt(text);
		if (value < min || value > max) throw new IllegalArgumentException("Invalid calendar default field");
		return value;
	}

	private static int timeUnit(String text) {
		int unit = integer(text, TimeUnit.MINUTES, TimeUnit.ELAPSED_YEARS);
		if (unit == TimeUnit.PERCENT) throw new IllegalArgumentException("Time unit cannot be a percentage");
		return unit;
	}

	private static long validateDuration(long encoded) {
		long millis = Duration.millis(encoded);
		int type = Duration.getType(encoded);
		if (encoded < 0 || millis <= 0 || millis > DateTime.getMaxDate().getTime()
				|| type == TimeUnit.PERCENT || type == TimeUnit.ELAPSED_PERCENT || type == TimeUnit.NON_TEMPORAL)
			throw new IllegalArgumentException("Invalid default task duration");
		return encoded;
	}

	private static boolean booleanValue(String text) {
		return switch (text) {
			case "true" -> true;
			case "false" -> false;
			default -> throw new IllegalArgumentException("Invalid calendar default flag");
		};
	}
}
