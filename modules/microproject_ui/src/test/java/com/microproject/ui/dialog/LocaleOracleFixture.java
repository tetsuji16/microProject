/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import java.util.Locale;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.options.CalendarOption;
import com.microproject.options.EditOption;

/** Independent locale expectations for work summaries and planner utilization. */
final class LocaleOracleFixture implements AutoCloseable {
	private final Locale previous = Locale.getDefault();
	private final Locale previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);
	private final Locale previousFormat = Locale.getDefault(Locale.Category.FORMAT);
	private final String language;

	// Read the raw references: getters can initialize singletons and conceal a null prior state.
	private final java.lang.reflect.Field poolField = field(ResourcePool.class, "globalPool");
	private final java.lang.reflect.Field calendarField = field(CalendarOption.class, "instance");
	private final java.lang.reflect.Field calendarDefaultsField = field(CalendarOption.class, "defaultState");
	private final java.lang.reflect.Field editField = field(EditOption.class, "instance");
	private final Object previousPool = get(poolField);
	private final CalendarOption previousCalendar = (CalendarOption)get(calendarField);
	private final Object previousCalendarDefaults = get(calendarDefaultsField);
	private final Object previousEdit = get(editField);

	private LocaleOracleFixture(String tag, boolean formatOnly) {
		Locale selected = Locale.forLanguageTag(tag);
		language = selected.getLanguage();
		try {
			if (formatOnly) Locale.setDefault(Locale.Category.FORMAT, selected);
			else Locale.setDefault(selected);
			Messages.reset();
			set(editField, new EditOption());
			CalendarOption.setInstance(previousCalendar == null
				? CalendarOption.getNewInstance() : previousCalendar.copy());
		} catch (RuntimeException | Error failure) {
			try { close(); } catch (RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
			throw failure;
		}
	}

	static LocaleOracleFixture use(String tag) {
		return new LocaleOracleFixture(tag, false);
	}

	static LocaleOracleFixture formatOnly(String tag) {
		return new LocaleOracleFixture(tag, true);
	}

	static java.lang.reflect.Field field(Class<?> type, String name) {
		try {
			var field = type.getDeclaredField(name);
			field.setAccessible(true);
			return field;
		} catch (ReflectiveOperationException e) { throw new AssertionError(e); }
	}

	static Object get(java.lang.reflect.Field field) {
		try { return field.get(null); }
		catch (IllegalAccessException e) { throw new AssertionError(e); }
	}

	static void set(java.lang.reflect.Field field, Object value) {
		try { field.set(null, value); }
		catch (IllegalAccessException e) { throw new AssertionError(e); }
	}

	String workLabel() {
		return switch (language) {
			case "en" -> "Work";
			case "ja" -> "作業時間";
			case "de" -> "Arbeit";
			default -> throw new AssertionError("Unsupported oracle language: " + language);
		};
	}

	String eightHours() {
		return switch (language) {
			case "en" -> "8 hours";
			case "ja" -> "8 時間";
			case "de" -> "8 Stunden";
			default -> throw new AssertionError(language);
		};
	}

	String twoDays() {
		return switch (language) {
			case "en" -> "2 days";
			case "ja" -> "2 日";
			case "de" -> "2 Tage";
			default -> throw new AssertionError(language);
		};
	}

	String fullUtilization() {
		return switch (language) {
			case "en", "ja" -> "100%";
			case "de" -> "100\u00a0%";
			default -> throw new AssertionError(language);
		};
	}

	String atCapacity() {
		return switch (language) {
			case "en" -> "At capacity";
			case "ja" -> "上限と同じ";
			case "de" -> "Bei Kapazität";
			default -> throw new AssertionError(language);
		};
	}

	@Override public void close() {
		Locale.setDefault(previous);
		Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
		Locale.setDefault(Locale.Category.FORMAT, previousFormat);
		try {
			set(editField, previousEdit);
		} finally {
			try {
				CalendarOption.setInstance(previousCalendar);
				set(calendarDefaultsField, previousCalendarDefaults);
			} finally {
				set(poolField, previousPool);
				Messages.reset();
			}
		}
	}
}
