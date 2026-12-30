/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.LOCALE)
class UsabilityStringsCcpmDurationTest {
	// 1h 2min 3.25s, zero, below a minute, a fraction, above 1000 hours, negative, the smallest long.
	private static final long[] MILLIS = {3_723_250L, 0L, 59_999L, 1_250L, 4_442_405_000L, -3_723_250L, Long.MIN_VALUE};

	@Test
	void english() {
		assertDurations("en-US", "1h 2min 3.25s", "0s", "59.999s", "1.25s", "1234h 5s", "-1h 2min 3.25s",
			"-2562047788015h 12min 55.808s");
	}

	@Test
	void japanese() {
		assertDurations("ja-JP", "1時間 2分 3.25秒", "0秒", "59.999秒", "1.25秒", "1234時間 5秒", "-1時間 2分 3.25秒",
			"-2562047788015時間 12分 55.808秒");
	}

	@Test
	void german() {
		assertDurations("de-DE", "1h 2Min. 3,25s", "0s", "59,999s", "1,25s", "1234h 5s", "-1h 2Min. 3,25s",
			"-2562047788015h 12Min. 55,808s");
	}

	@Test
	void arabicUsesOneDigitStyle() {
		assertDurations("ar-SA", "١س ٢د ٣٫٢٥ ث", "٠ ث", "٥٩٫٩٩٩ ث", "١٫٢٥ ث", "١٢٣٤س ٥ ث",
			"\u061c-١س ٢د ٣٫٢٥ ث", "\u061c-٢٥٦٢٠٤٧٧٨٨٠١٥س ١٢د ٥٥٫٨٠٨ ث");
	}

	@Test
	void persianUsesOneDigitStyle() {
		assertDurations("fa-IR", "۱ساعت ۲دقیقه ۳٫۲۵ ثانیه", "۰ ثانیه", "۵۹٫۹۹۹ ثانیه", "۱٫۲۵ ثانیه",
			"۱۲۳۴ساعت ۵ ثانیه", "\u200e\u2212۱ساعت ۲دقیقه ۳٫۲۵ ثانیه",
			"\u200e\u2212۲۵۶۲۰۴۷۷۸۸۰۱۵ساعت ۱۲دقیقه ۵۵٫۸۰۸ ثانیه");
	}

	private static void assertDurations(String languageTag, String... expected) {
		Locale previous = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag(languageTag));
			assertEquals(List.of(expected),
				java.util.Arrays.stream(MILLIS).mapToObj(UsabilityStrings::ccpmDuration).toList());
		} finally {
			Locale.setDefault(previous);
		}
	}
}
