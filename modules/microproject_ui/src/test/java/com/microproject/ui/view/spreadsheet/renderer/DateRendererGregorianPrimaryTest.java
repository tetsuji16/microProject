/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet.renderer;

import java.text.DateFormat;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DateRendererGregorianPrimaryTest {
	@Test
	void eraLocaleKeepsPrimaryGregorianOnBothSidesOfProjectClockMidnight() {
		var locale = Locale.forLanguageTag("ja-JP-u-ca-japanese");
		var original = DateFormat.getDateInstance(DateFormat.SHORT, locale);
		original.setTimeZone(TimeZone.getTimeZone("Asia/Tokyo"));
		var before = Date.from(Instant.parse("2019-04-30T14:59:00Z"));
		var after = Date.from(Instant.parse("2019-04-30T15:00:00Z"));
		var primary = DateRenderer.gregorianPrimary(original, locale, false);
		assertEquals("gregory", primary.getCalendar().getCalendarType());
		assertEquals("2019/04/30", primary.format(before));
		assertEquals("2019/05/01", primary.format(after));
		assertTrue(original.format(after).contains("令和"), "the original editable formatting is untouched");
		assertEquals(original.getTimeZone(), primary.getTimeZone());
	}

	@Test
	void buddhistLocaleRetainsTheTimeWithoutSubstitutingTheBuddhistYear() {
		var locale = Locale.forLanguageTag("th-TH-u-ca-buddhist");
		var original = DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, locale);
		original.setTimeZone(TimeZone.getTimeZone("Asia/Bangkok"));
		var value = Date.from(Instant.parse("2025-01-01T00:25:00Z"));
		var primary = DateRenderer.gregorianPrimary(original, locale, true);
		var expected = DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT,
			Locale.forLanguageTag("th-TH-u-ca-gregory"));
		expected.setTimeZone(original.getTimeZone());
		assertEquals(expected.format(value), primary.format(value));
		assertNotEquals(original.format(value), primary.format(value));
	}

	@Test
	void repeatedPaintsReuseOneConversionAndTheEditorUsesTheSameCalendar() {
		var locale = Locale.forLanguageTag("ja-JP-u-ca-japanese");
		var original = DateFormat.getDateInstance(DateFormat.SHORT, locale);
		original.setTimeZone(TimeZone.getTimeZone("Asia/Tokyo"));
		var first = DateRenderer.gregorianPrimary(original, locale, false);
		assertSame(first, DateRenderer.gregorianPrimary(original, locale, false));
		var editing = com.microproject.ui.util.AlternativeCalendarDisplay.gregorianPrimary(original, locale, false);
		var value = Date.from(Instant.parse("2019-04-30T15:00:00Z"));
		assertEquals(first.format(value), editing.format(value), "F2 opens the date that the cell shows");
		original.setTimeZone(TimeZone.getTimeZone("UTC"));
		var moved = DateRenderer.gregorianPrimary(original, locale, false);
		assertEquals(TimeZone.getTimeZone("UTC"), moved.getTimeZone(), "a changed project clock is not served from the cache");
	}

	@Test
	void explicitlyGregorianFormatterIsReusedWithoutChangingExistingPatterns() {
		var custom = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
		assertSame(custom, DateRenderer.gregorianPrimary(custom, Locale.forLanguageTag("ja-JP-u-ca-japanese"), true));
	}
}
