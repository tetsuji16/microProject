/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.reports.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.PropertyResourceBundle;

import org.junit.jupiter.api.Test;

class ReportLabelsTest {
	private static PropertyResourceBundle labels(String suffix) throws IOException {
		try (InputStream input = ReportLabelsTest.class.getResourceAsStream("ReportLabels" + suffix + ".properties")) {
			return new PropertyResourceBundle(input);
		}
	}

	@Test
	void eachLanguageHasEverySheetLabel() throws IOException {
		var base = labels("");
		for (String language : "ar cs da de el es fa fi fr gl hi it ja kh km ko nl pt ru sk sv ta th tr uk ur vi zh zh_TW".split(" ")) {
			var translated = labels("_" + language);
			assertEquals(base.keySet(), translated.keySet(), language);
			for (String key : base.keySet())
				assertFalse(translated.getString(key).isBlank(), language + " " + key);
		}
	}

	@Test
	void requestedEnglishDoesNotFallBackToTheDesktopLanguage() {
		Locale original = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		try {
			Locale.setDefault(Locale.JAPAN);
			assertEquals("Duration", ReportModelFactory.sheetLabels(Locale.US).getString("duration"));
			assertEquals("Dauer", ReportModelFactory.sheetLabels(Locale.GERMANY).getString("duration"));
			assertEquals("期間", ReportModelFactory.sheetLabels(Locale.JAPAN).getString("duration"));
		} finally {
			Locale.setDefault(original);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
		}
	}
}
