/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.chrono.Chronology;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.temporal.ChronoField;
import java.util.Locale;

import org.junit.jupiter.api.Test;

class AlternativeCalendarDisplayTest {
	@Test
	void isoLocaleKeepsTheExistingSingleCalendarLabel() {
		Locale locale = Locale.US;

		assertEquals("January 2026", AlternativeCalendarDisplay.monthLabel(YearMonth.of(2026, 1), locale));
		assertEquals("", AlternativeCalendarDisplay.companionDay(LocalDate.of(2026, 1, 12), locale));
	}

	@Test
	void legendAndTooltipsIdentifyGregorianAsTheWorkingDate() {
		LocalDate date = LocalDate.of(2026, 10, 18);
		String english = AlternativeCalendarDisplay.calendarLegend(Locale.US);
		String japanese = AlternativeCalendarDisplay.calendarLegend(Locale.JAPAN);
		assertTrue(english.contains("Gregorian calendar only"));
		assertTrue(english.contains("working-time edits use Gregorian dates"));
		assertTrue(japanese.contains("グレゴリオ暦のみ"));
		assertTrue(AlternativeCalendarDisplay.dayTooltip(date, Locale.US).contains("Gregorian date:"));
		assertTrue(AlternativeCalendarDisplay.dayTooltip(date, Locale.JAPAN).contains("グレゴリオ暦:"));
	}

	@Test
	void activeAlternativeCalendarIsNamedInLegendAndFullDateTooltip() {
		Locale japaneseCalendar = Locale.forLanguageTag("ja-JP-u-ca-japanese");
		Locale englishCalendar = Locale.forLanguageTag("en-US-u-ca-islamic-umalqura");
		LocalDate date = LocalDate.of(2026, 10, 18);
		String legend = AlternativeCalendarDisplay.calendarLegend(japaneseCalendar);
		String tooltip = AlternativeCalendarDisplay.dayTooltip(date, japaneseCalendar);
		assertTrue(legend.contains("小さな数字"));
		assertTrue(legend.contains(Chronology.ofLocale(japaneseCalendar)
			.getDisplayName(java.time.format.TextStyle.FULL, japaneseCalendar)));
		assertTrue(tooltip.contains("グレゴリオ暦:"));
		assertTrue(tooltip.contains("選択中の別暦:"));
		assertTrue(tooltip.contains("令和"));
		assertTrue(legend.contains(Chronology.ofLocale(japaneseCalendar)
			.getDisplayName(java.time.format.TextStyle.FULL, japaneseCalendar)));
		assertTrue(legend.contains("言語/地域設定"));
		String englishLegend = AlternativeCalendarDisplay.calendarLegend(englishCalendar);
		assertTrue(englishLegend.contains(Chronology.ofLocale(englishCalendar)
			.getDisplayName(java.time.format.TextStyle.FULL, englishCalendar)));
		assertTrue(englishLegend.contains("locale settings"));
		assertTrue(AlternativeCalendarDisplay.dayTooltip(date, englishCalendar).contains("Selected calendar:"));
	}

	@Test
	void explanationsFollowEachDictionaryAndFallBackToEnglish() {
		var previous = CalendarDisplayPreference.current();
		Locale original = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		try {
			// A Japanese host must not leak into another language's or an unsupported language's text.
			Locale.setDefault(Locale.JAPAN);
			LocalDate date = LocalDate.of(2026, 12, 30);
			CalendarDisplayPreference.select(CalendarDisplayPreference.THAI_BUDDHIST);
			Locale thai = Locale.forLanguageTag("th-TH");
			String legend = AlternativeCalendarDisplay.calendarLegend(thai);
			String tooltip = AlternativeCalendarDisplay.dayTooltip(date, thai);
			assertEquals("ตัวเลขขนาดใหญ่เป็นวันที่เกรกอเรียน ตัวเลขขนาดเล็กใช้ThaiBuddhist (ปฏิทินพุทธ) "
				+ "(การกำหนดลักษณะการแสดงผล) วันในสัปดาห์ การเลือก และการแก้ไขเวลาทำงานใช้วันที่เกรกอเรียน", legend);
			assertEquals("วันที่เกรกอเรียน: วันพุธที่ 30 ธันวาคม ค.ศ. 2026 / ปฏิทินที่เลือก: "
				+ "วันพุธที่ 30 ธันวาคม พ.ศ. 2569", tooltip);
			// The chronology identifier is the only Latin text, as it is in English and Japanese.
			assertFalse((legend.replace("ThaiBuddhist", "") + tooltip).matches("(?s).*[A-Za-z].*"));

			assertEquals("Large dates are Gregorian; small dates use ThaiBuddhist (Buddhist Calendar) (display preferences). "
				+ "Weekdays, selection, and working-time edits use Gregorian dates.",
				AlternativeCalendarDisplay.calendarLegend(Locale.US));
			assertEquals("Gregorian date: Wednesday, December 30, 2026 / Selected calendar: Wednesday, December 30, 2569 BE",
				AlternativeCalendarDisplay.dayTooltip(date, Locale.US));
			assertEquals("大きな数字はグレゴリオ暦、小さな数字はThaiBuddhist (仏暦)（表示設定）の日付です。"
				+ "曜日・選択・稼働時間の編集はグレゴリオ暦の日付を基準にします。",
				AlternativeCalendarDisplay.calendarLegend(Locale.JAPAN));
			assertEquals("グレゴリオ暦: 2026年12月30日水曜日 / 選択中の別暦: 仏暦2569年12月30日水曜日",
				AlternativeCalendarDisplay.dayTooltip(date, Locale.JAPAN));
			assertEquals("Date grégorienne : mercredi 30 décembre 2026 / Calendrier sélectionné : mercredi 30 décembre 2569 E. B.",
				AlternativeCalendarDisplay.dayTooltip(date, Locale.FRANCE));
			assertTrue(AlternativeCalendarDisplay.calendarLegend(Locale.FRANCE).contains("(préférences d’affichage)"));
			assertTrue(AlternativeCalendarDisplay.dayTooltip(date, Locale.GERMANY).startsWith("Gregorianisches Datum: "));
			assertTrue(AlternativeCalendarDisplay.dayTooltip(date, Locale.forLanguageTag("ar"))
				.startsWith("التاريخ الميلادي: "));
			assertTrue(AlternativeCalendarDisplay.calendarLegend(Locale.forLanguageTag("zz"))
				.startsWith("Large dates are Gregorian; small dates use "));

			CalendarDisplayPreference.select(CalendarDisplayPreference.CHINESE_LUNISOLAR);
			assertEquals("Chinese lunisolar calendar", AlternativeCalendarDisplay.calendarName(Locale.US));
			assertEquals("中国農暦（太陰太陽暦）", AlternativeCalendarDisplay.calendarName(Locale.JAPAN));
			assertEquals("Calendrier luni-solaire chinois", AlternativeCalendarDisplay.calendarName(Locale.FRANCE));
			assertEquals("Date grégorienne : lundi 1 janvier 1800 (hors de la plage prise en charge par le calendrier sélectionné)",
				AlternativeCalendarDisplay.dayTooltip(LocalDate.of(1800, 1, 1), Locale.FRANCE).replace("mercredi", "lundi"));

			CalendarDisplayPreference.select(CalendarDisplayPreference.GREGORIAN);
			assertEquals("Gregorian calendar only. Weekdays, selection, and working-time edits use Gregorian dates.",
				AlternativeCalendarDisplay.calendarLegend(Locale.US));
			assertEquals("グレゴリオ暦のみを表示しています。曜日・選択・稼働時間の編集はグレゴリオ暦の日付を基準にします。",
				AlternativeCalendarDisplay.calendarLegend(Locale.JAPAN));
			assertEquals("แสดงเฉพาะปฏิทินเกรกอเรียน วันในสัปดาห์ การเลือก และการแก้ไขเวลาทำงานใช้วันที่เกรกอเรียน",
				AlternativeCalendarDisplay.calendarLegend(thai));
			assertEquals("Date grégorienne : mercredi 30 décembre 2026",
				AlternativeCalendarDisplay.dayTooltip(date, Locale.FRANCE));
		} finally {
			CalendarDisplayPreference.select(previous);
			Locale.setDefault(original);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
		}
	}

	@Test
	void japaneseCalendarAddsEraAwareMonthAndDayLabels() {
		Locale locale = Locale.forLanguageTag("ja-JP-u-ca-japanese");
		YearMonth may2019 = YearMonth.of(2019, 5);

		assertTrue(AlternativeCalendarDisplay.monthLabel(may2019, locale).contains("令和"));
		assertEquals("1", AlternativeCalendarDisplay.companionDay(LocalDate.of(2019, 5, 1), locale));
	}

	@Test
	void repeatedAndAlternatingLocalesReturnConsistentLabels() {
		Locale japanese = Locale.forLanguageTag("ja-JP-u-ca-japanese");
		LocalDate date = LocalDate.of(2019, 5, 1);
		for (int round = 0; round < 3; round++) {
			assertEquals("1", AlternativeCalendarDisplay.companionDay(date, japanese));
			assertEquals("1", AlternativeCalendarDisplay.companionDay(date, japanese));
			assertEquals("", AlternativeCalendarDisplay.companionDay(date, Locale.US));
			assertEquals("", AlternativeCalendarDisplay.companionDay(date, Locale.US));
			assertTrue(AlternativeCalendarDisplay.hasAlternateCalendar(japanese));
			assertFalse(AlternativeCalendarDisplay.hasAlternateCalendar(Locale.US));
		}
	}

	@Test
	void unsupportedCalendarExtensionFallsBackToGregorianLabels() {
		Locale locale = Locale.forLanguageTag("en-US-u-ca-notreal");

		assertEquals("January 2026", AlternativeCalendarDisplay.monthLabel(YearMonth.of(2026, 1), locale));
		assertEquals("", AlternativeCalendarDisplay.companionDay(LocalDate.of(2026, 1, 12), locale));
	}

	@Test
	void windowsCalendarIdentifiersMapOnlyToEquivalentChronologies() {
		assertEquals("Japanese", AlternativeCalendarDisplay.chronologyForWindowsCalendarId("3").getId());
		assertEquals("Minguo", AlternativeCalendarDisplay.chronologyForWindowsCalendarId("4").getId());
		assertEquals("ThaiBuddhist", AlternativeCalendarDisplay.chronologyForWindowsCalendarId("7").getId());
		assertEquals("Hijrah-umalqura", AlternativeCalendarDisplay.chronologyForWindowsCalendarId("23").getId());
		assertNull(AlternativeCalendarDisplay.chronologyForWindowsCalendarId("6"));
		assertNull(AlternativeCalendarDisplay.chronologyForWindowsCalendarId("8"));
	}

	@Test
	void parsesCurrentWindowsCalendarValueWithoutAssumingTheRegistryDefault() {
		String output = "HKEY_CURRENT_USER\\Control Panel\\International\n"
			+ "    iCalendarType    REG_SZ    23\n";

		assertEquals("23", AlternativeCalendarDisplay.parseWindowsCalendarId(output));
		assertNull(AlternativeCalendarDisplay.parseWindowsCalendarId("iCalendarType REG_SZ invalid"));
	}

	@Test
	void hijrahCalendarAddsItsOwnMonthAndDayLabelsWithoutChangingIsoDates() {
		Locale locale = Locale.forLanguageTag("en-US-u-ca-islamic-umalqura");
		LocalDate isoDate = LocalDate.of(2026, 1, 12);
		Chronology chronology = Chronology.ofLocale(locale);
		String expectedDay = Integer.toString(chronology.date(isoDate).get(ChronoField.DAY_OF_MONTH));
		String expectedMonth = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
			.withLocale(locale).withChronology(chronology).format(YearMonth.of(2026, 1).atDay(1));

		assertEquals(expectedDay, AlternativeCalendarDisplay.companionDay(isoDate, locale));
		assertFalse(AlternativeCalendarDisplay.monthLabel(YearMonth.of(2026, 1), locale).equals("January 2026"));
		assertTrue(AlternativeCalendarDisplay.monthLabel(YearMonth.of(2026, 1), locale).contains(expectedMonth));
	}

	@Test
	void hijrahLabelsFollowGregorianDatesAcrossLeapDayMonthAndYearBoundaries() {
		Locale locale = Locale.forLanguageTag("en-US-u-ca-islamic-umalqura");
		Chronology chronology = Chronology.ofLocale(locale);
		for (LocalDate isoDate : new LocalDate[] {
			LocalDate.of(2024, 2, 28), LocalDate.of(2024, 2, 29), LocalDate.of(2024, 3, 1),
			LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 1)
		}) {
			var alternateDate = chronology.date(isoDate);
			assertEquals(Integer.toString(alternateDate.get(ChronoField.DAY_OF_MONTH)),
				AlternativeCalendarDisplay.companionDay(isoDate, locale));
			String expectedMonth = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
				.withLocale(locale).withChronology(chronology).format(YearMonth.from(isoDate).atDay(1));
			assertEquals(expectedMonth, AlternativeCalendarDisplay.companionMonth(YearMonth.from(isoDate), locale));
		}
	}

	@Test
	void explicitDisplayChoiceOverridesSystemAndNeverConvertsTheInputOrUsesTheHostTimeZone() throws Exception {
		var previous = CalendarDisplayPreference.current();
		var formatLocale = Locale.getDefault(Locale.Category.FORMAT);
		try {
			var locale = Locale.forLanguageTag("en-US-u-ca-japanese");
			Locale.setDefault(Locale.Category.FORMAT, Locale.US);
			CalendarDisplayPreference.select(CalendarDisplayPreference.GREGORIAN);
			assertEquals("", AlternativeCalendarDisplay.companionDate(LocalDate.of(2019, 5, 1), locale));
			CalendarDisplayPreference.select(CalendarDisplayPreference.JAPANESE);
			assertTrue(AlternativeCalendarDisplay.dayTooltip(LocalDate.of(2019, 4, 30), Locale.JAPAN).contains("平成"));
			assertTrue(AlternativeCalendarDisplay.dayTooltip(LocalDate.of(2019, 5, 1), Locale.JAPAN).contains("令和"));
			assertTrue(AlternativeCalendarDisplay.dayTooltip(LocalDate.of(1800, 1, 1), Locale.JAPAN).contains("範囲外"));
			CalendarDisplayPreference.select(CalendarDisplayPreference.UMM_AL_QURA);
			assertEquals("1", AlternativeCalendarDisplay.companionDay(LocalDate.of(2024, 3, 11), locale));
			assertTrue(AlternativeCalendarDisplay.calendarLegend(Locale.US).contains("display preferences"));
			assertTrue(AlternativeCalendarDisplay.dayTooltip(LocalDate.of(2200, 5, 1), Locale.US).contains("outside"));
			var millis = java.time.Instant.parse("2024-03-11T00:00:00Z").toEpochMilli();
			assertEquals("11 (1)", com.microproject.ui.view.timescale.TimeScaleComponent.formatCalendarLabel(
				"11", millis, millis + 86_400_000L, false));
			javax.swing.SwingUtilities.invokeAndWait(() -> {
				var table = new javax.swing.JTable(1, 1);
				var date = new java.util.Date(millis);
				table.setValueAt(date, 0, 0);
				var renderer = new com.microproject.ui.view.spreadsheet.renderer.DateRenderer();
				var cell = (javax.swing.JLabel)renderer.getTableCellRendererComponent(table, date, false, false, 0, 0);
				String primary = com.microproject.options.EditOption.getInstance().getDateFormat().format(date);
				assertEquals(primary + " (" + AlternativeCalendarDisplay.companionDate(LocalDate.of(2024, 3, 11), Locale.US) + ")", cell.getText());
				assertTrue(cell.getToolTipText().contains("1445"));
				assertEquals(millis, ((java.util.Date)table.getValueAt(0, 0)).getTime());
				renderer.getTableCellRendererComponent(table, null, false, false, 0, 0);
				assertNull(cell.getToolTipText(), "a blank cell must not inherit another date");
			});
			CalendarDisplayPreference.select(CalendarDisplayPreference.SYSTEM);
			assertEquals("", AlternativeCalendarDisplay.companionDate(LocalDate.of(2024, 3, 11),
				Locale.forLanguageTag("en-u-ca-hebrew")));
		} finally {
			CalendarDisplayPreference.select(previous);
			Locale.setDefault(Locale.Category.FORMAT, formatLocale);
		}
	}

	@Test
	void calendarModeRoundTripsAsAUserPreferenceAndBadValuesUseSystem() throws Exception {
		var previous = CalendarDisplayPreference.current();
		var store = java.util.prefs.Preferences.userNodeForPackage(CalendarDisplayPreference.class);
		var scratch = store.node("test-" + java.util.UUID.randomUUID());
		try {
			CalendarDisplayPreference.select(CalendarDisplayPreference.MINGUO);
			assertEquals(CalendarDisplayPreference.MINGUO, CalendarDisplayPreference.read(store));
			scratch.put("secondaryCalendar", "unknown-calendar");
			assertEquals(CalendarDisplayPreference.SYSTEM, CalendarDisplayPreference.read(scratch));
		} finally {
			scratch.removeNode();
			CalendarDisplayPreference.select(previous);
		}
	}
}
