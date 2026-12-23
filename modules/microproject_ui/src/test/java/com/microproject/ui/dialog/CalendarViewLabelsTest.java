/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.YearMonth;
import java.util.Locale;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.ui.util.AlternativeCalendarDisplay;

/** The Calendar view's own texts follow the language of the screen (#3033). */
class CalendarViewLabelsTest {
	@ParameterizedTest
	@CsvSource({ "ja-JP, 他 3 件, 2026年12月", "en-US, +3 more, December 2026" })
	void hiddenTaskCountAndMonthHeadingAreLocalized(String tag, String more, String month) {
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag(tag));
			assertEquals(more, CalendarViewDialogBox.moreLabel(3));
			assertEquals(month, AlternativeCalendarDisplay.monthLabel(YearMonth.of(2026, 12), Locale.getDefault()));
		} finally {
			Locale.setDefault(original);
		}
	}
}
