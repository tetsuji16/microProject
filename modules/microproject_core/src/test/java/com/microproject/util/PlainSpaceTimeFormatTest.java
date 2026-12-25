/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.timescale.CalendarUtil;

/** Issue #3180: the fonts have no glyph for the narrow no-break space that English formats put before AM and PM. */
@ResourceLock(Resources.LOCALE)
class PlainSpaceTimeFormatTest {
	private static final long MORNING = 1_767_600_000_000L; // 2026-01-05 08:00 GMT

	@Test
	void englishTimesHaveAPlainSpaceBeforeAmAndPm() {
		inEnglish(() -> {
			for (DateFormat format : List.of(DateTime.dateFormatInstance(), DateTime.utcDateFormatInstance(),
					SpecialDateFormat.getSpecialInstance())) {
				String text = format.format(new Date(MORNING));
				assertFalse(text.contains("\u202f"), text);
			}
			assertFalse(DateTime.extendedUtcDateFormatInstance().format(MORNING).contains("\u202f"));
			assertFalse(CalendarUtil.toString(MORNING).contains("\u202f"));
		});
	}

	@Test
	void bothSpacesAreReadAsTheSameTime() {
		inEnglish(() -> {
			for (DateFormat format : List.of(DateTime.utcDateFormatInstance(), SpecialDateFormat.getSpecialInstance())) {
				String text = format.format(new Date(MORNING));
				try {
					assertEquals(new Date(MORNING), format.parse(text));
					assertEquals(new Date(MORNING), format.parse(text.replace(" AM", "\u202fAM")));
				} catch (java.text.ParseException failure) {
					throw new AssertionError(failure);
				}
			}
		});
	}

	private static void inEnglish(Runnable check) {
		Locale before = Locale.getDefault();
		Locale.setDefault(Locale.US);
		try {
			check.run();
		} finally {
			Locale.setDefault(before);
		}
	}
}
