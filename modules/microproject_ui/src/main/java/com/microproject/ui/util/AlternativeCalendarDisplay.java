/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import java.io.IOException;
import java.nio.charset.Charset;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.chrono.Chronology;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.format.TextStyle;
import java.time.temporal.ChronoField;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.microproject.contrib.calendar.YearMonthText;
import com.microproject.util.Environment;

/** Formats a secondary calendar date while keeping the ISO date authoritative. */
public final class AlternativeCalendarDisplay {
	private static final Pattern WINDOWS_CALENDAR_VALUE = Pattern.compile(
		"(?im)^\\s*iCalendarType\\s+REG_\\w+\\s+(\\d+)\\s*$");
	private static final class Windows {
		private static final Chronology CALENDAR = readWindowsCalendar();
	}

	private AlternativeCalendarDisplay() {
	}

	public static String monthLabel(YearMonth month, Locale locale) {
		String isoLabel = YearMonthText.format(month, locale);
		String alternateLabel = companionMonth(month, locale);
		return alternateLabel.isEmpty() ? isoLabel : isoLabel + " (" + alternateLabel + ")";
	}

	/** Returns the selected chronology's month label, or an empty string for ISO-only locales. */
	public static String companionMonth(YearMonth month, Locale locale) {
		return companionDate(month.atDay(1), locale);
	}

	/** Date column and month-header companion; a limited chronology must never break an ISO cell. */
	public static String companionDate(LocalDate date, Locale locale) {
		CalendarLabels labels = selection(locale);
		return labels == null ? "" : labels.date(date, locale, FormatStyle.MEDIUM);
	}

	/** The grid's companion day number, never its selection or scheduling value. */
	public static String companionDay(LocalDate isoDate, Locale locale) {
		CalendarLabels labels = selection(locale);
		return labels == null ? "" : labels.day(isoDate);
	}

	private record PrimaryKey(java.text.DateFormat source, Locale locale, boolean showTime, java.util.TimeZone zone) { }
	private static PrimaryKey lastPrimaryKey;
	private static java.text.DateFormat lastPrimary;

	/**
	 * The Gregorian primary format for display and editing. A Unicode calendar preference (for example
	 * {@code ja-JP-u-ca-japanese}) must not displace the primary date, so the cell, its editor and the value
	 * typed back all use the same calendar. A format that is already Gregorian is returned unchanged.
	 * Callers are on the EDT; the last conversion is reused so painting does not rebuild a format per cell.
	 */
	public static java.text.DateFormat gregorianPrimary(java.text.DateFormat format, Locale locale, boolean showTime) {
		if ("gregory".equals(format.getCalendar().getCalendarType())) return format;
		var key = new PrimaryKey(format, locale, showTime, format.getTimeZone());
		if (key.equals(lastPrimaryKey)) return lastPrimary;
		// Rebuild the localized short/timed pattern rather than retaining an era-dependent pattern.
		Locale isoLocale = new Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("ca", "gregory").build();
		java.text.DateFormat primary = showTime
			? com.microproject.util.DateTime.withPlainSpaces(
				java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.DEFAULT, java.text.DateFormat.DEFAULT, isoLocale))
			: java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, isoLocale);
		primary.setCalendar(new java.util.GregorianCalendar(format.getTimeZone(), isoLocale));
		primary.setLenient(format.isLenient());
		lastPrimaryKey = key;
		lastPrimary = primary;
		return primary;
	}

	public static boolean hasAlternateCalendar(Locale locale) {
		return selection(locale) != null;
	}

	public static String calendarLegend(Locale locale) {
		if (!hasAlternateCalendar(locale)) {
			if (isJapanese(locale)) {
				return "グレゴリオ暦のみを表示しています。曜日・選択・稼働時間の編集はグレゴリオ暦の日付を基準にします。";
			}
			return "Gregorian calendar only. Weekdays, selection, and working-time edits use Gregorian dates.";
		}
		String calendarName = calendarName(locale);
		String source = CalendarDisplayPreference.current() != CalendarDisplayPreference.SYSTEM
			? (isJapanese(locale) ? "表示設定" : "display preferences")
			: localeChronology(locale) != null || "chinese".equals(locale.getUnicodeLocaleType("ca"))
			? (isJapanese(locale) ? "言語/地域設定" : "locale settings")
			: (isJapanese(locale) ? "Windows の地域設定" : "Windows regional settings");
		if (isJapanese(locale))
			return "大きな数字はグレゴリオ暦、小さな数字は" + calendarName + "（" + source
				+ "）の日付です。曜日・選択・稼働時間の編集はグレゴリオ暦の日付を基準にします。";
		return "Large dates are Gregorian; small dates use " + calendarName + " (" + source
			+ "). Weekdays, selection, and working-time edits use Gregorian dates.";
	}

	public static String calendarName(Locale locale) {
		CalendarLabels labels = selection(locale);
		return labels == null ? "ISO (" + IsoChronology.INSTANCE.getDisplayName(TextStyle.FULL, locale) + ")" : labels.name(locale);
	}

	public static String dayTooltip(LocalDate date, Locale locale) {
		String gregorian = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(date);
		CalendarLabels labels = selection(locale);
		if (labels == null)
			return isJapanese(locale) ? "グレゴリオ暦: " + gregorian : "Gregorian date: " + gregorian;
		String alternate = labels.date(date, locale, FormatStyle.FULL);
		if (alternate.isEmpty())
			return isJapanese(locale) ? "グレゴリオ暦: " + gregorian + "（選択中の暦の対応範囲外）"
				: "Gregorian date: " + gregorian + " (outside the selected calendar’s supported range)";
		return isJapanese(locale) ? "グレゴリオ暦: " + gregorian + " / 選択中の別暦: " + alternate
			: "Gregorian date: " + gregorian + " / Selected calendar: " + alternate;
	}

	private static boolean isJapanese(Locale locale) {
		return locale != null && "ja".equals(locale.getLanguage());
	}

	/** Rendering only. No conversion back into the project's Gregorian date or edit format. */
	private interface CalendarLabels {
		String date(LocalDate iso, Locale locale, FormatStyle style);
		String day(LocalDate iso);
		String name(Locale locale);
	}

	private record JavaCalendar(Chronology chronology) implements CalendarLabels {
		public String date(LocalDate iso, Locale locale, FormatStyle style) {
			try {
				return DateTimeFormatter.ofLocalizedDate(style).withLocale(locale).withChronology(chronology).format(iso);
			} catch (DateTimeException outsideCalendarRange) { return ""; }
		}
		public String day(LocalDate iso) {
			try { return Integer.toString(chronology.date(iso).get(ChronoField.DAY_OF_MONTH)); }
			catch (DateTimeException outsideCalendarRange) { return ""; }
		}
		public String name(Locale locale) {
			return chronology.getId() + " (" + chronology.getDisplayName(TextStyle.FULL, locale) + ")";
		}
	}

	private enum ChineseCalendar implements CalendarLabels {
		INSTANCE;
		public String date(LocalDate iso, Locale locale, FormatStyle style) {
			var value = ChineseLunisolarDisplay.date(iso);
			if (value == null) return "";
			return style == FormatStyle.FULL ? name(locale) + ": " + value.label(locale) : value.shortLabel(locale);
		}
		public String day(LocalDate iso) {
			var value = ChineseLunisolarDisplay.date(iso);
			return value == null ? "" : Integer.toString(value.day());
		}
		public String name(Locale locale) { return isJapanese(locale) ? "中国農暦（太陰太陽暦）" : "Chinese lunisolar calendar"; }
	}

	private static CalendarLabels selection(Locale locale) {
		CalendarDisplayPreference preference = CalendarDisplayPreference.current();
		String calendarType = locale.getUnicodeLocaleType("ca");
		if (preference == CalendarDisplayPreference.CHINESE_LUNISOLAR ||
				(preference == CalendarDisplayPreference.SYSTEM && "chinese".equals(calendarType)))
			return ChineseCalendar.INSTANCE;
		Chronology chosen = preference.chronology;
		if (preference == CalendarDisplayPreference.SYSTEM) {
			chosen = localeChronology(locale);
			if (chosen == null && calendarType == null) chosen = Windows.CALENDAR;
		}
		return chosen == null || IsoChronology.INSTANCE.equals(chosen) ? null : new JavaCalendar(chosen);
	}

	private record LocaleChronology(Locale locale, Chronology chronology) {
	}

	private static volatile LocaleChronology cachedLocaleChronology;

	private static Chronology localeChronology(Locale locale) {
		LocaleChronology cached = cachedLocaleChronology;
		if (cached != null && Objects.equals(cached.locale(), locale))
			return cached.chronology();
		Chronology resolved = resolveLocaleChronology(locale);
		cachedLocaleChronology = new LocaleChronology(locale, resolved);
		return resolved;
	}

	private static Chronology resolveLocaleChronology(Locale locale) {
		try {
			Chronology selected = Chronology.ofLocale(locale);
			if (!IsoChronology.INSTANCE.equals(selected))
				return selected;
		} catch (DateTimeException exception) {
			// An unsupported locale calendar may still have a supported Windows selection.
		}
		return null;
	}

	static Chronology chronologyForWindowsCalendarId(String calendarId) {
		String chronologyId = switch (calendarId == null ? "" : calendarId) {
			case "3" -> "Japanese";
			case "4" -> "Minguo";
			case "7" -> "ThaiBuddhist";
			case "23" -> "Hijrah-umalqura";
			default -> null;
		};
		if (chronologyId == null)
			return null;
		try {
			return Chronology.of(chronologyId);
		} catch (DateTimeException exception) {
			return null;
		}
	}

	static String parseWindowsCalendarId(String commandOutput) {
		Matcher matcher = WINDOWS_CALENDAR_VALUE.matcher(commandOutput == null ? "" : commandOutput);
		return matcher.find() ? matcher.group(1) : null;
	}

	private static Chronology readWindowsCalendar() {
		if (!Environment.isWindows())
			return null;
		try {
			Process process = new ProcessBuilder("reg.exe", "query", "HKCU\\Control Panel\\International",
				"/v", "iCalendarType").redirectErrorStream(true).start();
			if (!process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
				process.destroyForcibly();
				return null;
			}
			if (process.exitValue() != 0)
				return null;
			String output = new String(process.getInputStream().readAllBytes(), Charset.defaultCharset());
			return chronologyForWindowsCalendarId(parseWindowsCalendarId(output));
		} catch (IOException exception) {
			return null;
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			return null;
		}
	}
}
