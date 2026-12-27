/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class ChineseLunisolarDisplayTest {
	private static void expect(String iso, int year, int month, boolean leap, int day) {
		assertEquals(new ChineseLunisolarDisplay.Date(year, month, leap, day), ChineseLunisolarDisplay.date(LocalDate.parse(iso)), iso);
	}

	@Test
	void independentObservatoryDatesDistinguishTwoMonthsWithTheSameNumber() {
		// HKO nongli_calendar_2023.csv and nongli_calendar_2025.csv: exact civil labels, not inferred moon phases.
		expect("2023-03-21", 2023, 2, false, 30);
		expect("2023-03-22", 2023, 2, true, 1);
		expect("2025-01-28", 2024, 12, false, 29);
		expect("2025-01-29", 2025, 1, false, 1);
		expect("2025-06-25", 2025, 6, false, 1);
		expect("2025-07-24", 2025, 6, false, 30);
		expect("2025-07-25", 2025, 6, true, 1);
		expect("2025-08-22", 2025, 6, true, 29);
		expect("2025-08-23", 2025, 7, false, 1);
	}

	@Test
	void everySupportedCivilDayHasOneValidSuccessorAndTheEndsDoNotExtrapolate() {
		var first = ChineseLunisolarDisplay.FIRST;
		var last = ChineseLunisolarDisplay.LAST;
		assertEquals(73028, ChronoUnit.DAYS.between(first, last) + 1);
		assertNull(ChineseLunisolarDisplay.date(first.minusDays(1)));
		assertNull(ChineseLunisolarDisplay.date(last.plusDays(1)));
		expect("1901-02-19", 1901, 1, false, 1);
		expect("2101-01-28", 2100, 12, false, 29);
		var old = ChineseLunisolarDisplay.date(first);
		for (LocalDate iso = first.plusDays(1); !iso.isAfter(last); iso = iso.plusDays(1)) {
			var now = ChineseLunisolarDisplay.date(iso);
			assertTrue(now.day() >= 1 && now.day() <= 30);
			if (now.day() > 1) {
				assertEquals(new ChineseLunisolarDisplay.Date(old.newYear(), old.month(), old.leap(), old.day() + 1), now);
			} else {
				assertTrue(old.day() == 29 || old.day() == 30);
				if (now.newYear() != old.newYear()) assertEquals(new ChineseLunisolarDisplay.Date(old.newYear() + 1, 1, false, 1), now);
				else if (now.leap()) { assertFalse(old.leap()); assertEquals(old.month(), now.month()); }
				else assertEquals(old.month() + 1, now.month());
			}
			old = now;
		}
	}

	@Test
	void explicitOrLocaleModeShowsLeapFlagButNeverConvertsOutOfRangeOrUnrelatedCalendars() {
		var was = CalendarDisplayPreference.current();
		try {
			CalendarDisplayPreference.select(CalendarDisplayPreference.CHINESE_LUNISOLAR);
			var firstSix = LocalDate.of(2025, 6, 25);
			var secondSix = LocalDate.of(2025, 7, 25);
			assertEquals("Lunar 2025/6/1", AlternativeCalendarDisplay.companionDate(firstSix, Locale.US));
			assertEquals("Lunar 2025/leap 6/1", AlternativeCalendarDisplay.companionDate(secondSix, Locale.US));
			// Without the calendar's name, the second line of a date cell reads as another Gregorian date.
			assertEquals("農暦2025/6/1", AlternativeCalendarDisplay.companionDate(firstSix, Locale.JAPAN));
			assertEquals("農暦2025/閏6/1", AlternativeCalendarDisplay.companionDate(secondSix, Locale.JAPAN));
			assertTrue(AlternativeCalendarDisplay.dayTooltip(secondSix, Locale.JAPAN).contains("中国農暦（太陰太陽暦）: 2025年閏6月1日"));
			assertEquals("", AlternativeCalendarDisplay.companionDay(LocalDate.of(1850, 1, 1), Locale.US));
			assertTrue(AlternativeCalendarDisplay.dayTooltip(LocalDate.of(2200, 1, 1), Locale.US).contains("outside"));
			CalendarDisplayPreference.select(CalendarDisplayPreference.SYSTEM);
			var chinese = Locale.forLanguageTag("en-US-u-ca-chinese");
			assertEquals("Lunar 2025/leap 6/1", AlternativeCalendarDisplay.companionDate(secondSix, chinese));
			assertEquals("", AlternativeCalendarDisplay.companionDate(secondSix, Locale.forLanguageTag("ja-JP-u-ca-dangi")));
			CalendarDisplayPreference.select(CalendarDisplayPreference.GREGORIAN);
			assertEquals("", AlternativeCalendarDisplay.companionDate(secondSix, chinese));
		} finally { CalendarDisplayPreference.select(was); }
	}
}
