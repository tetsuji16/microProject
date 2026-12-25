/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.timescale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Calendar;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.util.DateTime;

class TimeScaleLocaleTest {
	private final Locale originalLocale = Locale.getDefault();

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(originalLocale);
	}

	@Test
	void builtInLabelsUseJapaneseMonthAndWeekdayNames() {
		Locale.setDefault(Locale.JAPAN);
		TimeScale scale = scale("E d MMM", "MMM y");
		long date = DateTime.calendarInstance(2026, Calendar.SEPTEMBER, 10).getTimeInMillis();

		assertEquals("木 10", scale.getText1(date));
		assertEquals("2026年9月", scale.getText2(date));
	}

	@Test
	void theDayOfAWeekPutsTheYearFirstInJapaneseOnly() {
		TimeScale scale = scale("d MMM yy", "MMM");
		long date = DateTime.calendarInstance(2026, Calendar.SEPTEMBER, 10).getTimeInMillis();
		Locale.setDefault(Locale.JAPAN);
		assertEquals("26年9月10日", scale.getText1(date));
		Locale.setDefault(Locale.ENGLISH);
		assertEquals("10 Sep 26", scale.getText1(date));
	}

	@Test
	void quartersAndHalvesAreJapaneseOnTheJapaneseScaleOnly() {
		TimeScale scale = scale("QQ, yyyy", "LL, yyyy");
		long june = DateTime.calendarInstance(2026, Calendar.JUNE, 30).getTimeInMillis();
		long july = DateTime.calendarInstance(2026, Calendar.JULY, 1).getTimeInMillis();
		Locale.setDefault(Locale.JAPAN);
		assertEquals("2026年第2四半期", scale.getText1(june));
		assertEquals("2026年上期", scale.getText2(june));
		assertEquals("2026年下期", scale.getText2(july));
		Locale.setDefault(Locale.ENGLISH);
		assertTrue(scale.getText1(june).endsWith(" 2, 2026"));
		assertTrue(scale.getText2(july).endsWith(" 2, 2026"));
	}

	@Test
	void aShortMonthKeepsBothDigits() {
		TimeScale scale = scale("MMM", "yyyy");
		scale.setTrunc1(1);
		long october = DateTime.calendarInstance(2026, Calendar.OCTOBER, 1).getTimeInMillis();
		for (Locale numbered : new Locale[] {Locale.JAPAN, Locale.KOREA, Locale.CHINA}) {
			Locale.setDefault(numbered);
			assertEquals("10", scale.getText1(october), numbered.toString());
		}
		Locale.setDefault(Locale.ENGLISH);
		assertEquals("O", scale.getText1(october));
	}

	@Test
	void anExistingScaleFollowsAChangedApplicationLocale() {
		Locale.setDefault(Locale.ENGLISH);
		TimeScale scale = scale("E d MMM", "MMM y");
		long date = DateTime.calendarInstance(2026, Calendar.SEPTEMBER, 10).getTimeInMillis();
		assertTrue(scale.getText1(date).contains("Thu"));

		Locale.setDefault(Locale.JAPAN);
		assertEquals("木 10", scale.getText1(date));
		assertEquals("2026年9月", scale.getText2(date));
	}

	@Test
	void nonBuiltInPatternsRemainLocaleAwareAndAreNotRewritten() {
		Locale.setDefault(Locale.JAPAN);
		TimeScale scale = scale("yyyy/MM/dd", "yyyy年MM月");
		long date = DateTime.calendarInstance(2026, Calendar.SEPTEMBER, 10).getTimeInMillis();

		assertEquals("2026/09/10", scale.getText1(date));
		assertEquals("2026年09月", scale.getText2(date));
	}

	private static TimeScale scale(String pattern1, String pattern2) {
		TimeScale scale = new TimeScale();
		scale.setCalendarField1(Calendar.DAY_OF_MONTH);
		scale.setNumber1(1);
		scale.setPattern1(pattern1);
		scale.setPattern2(pattern2);
		return scale;
	}
}
