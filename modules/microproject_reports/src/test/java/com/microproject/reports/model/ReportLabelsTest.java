/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.reports.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.configuration.Dictionary;
import com.microproject.configuration.ReportDefinition;
import com.microproject.model.task.Project;
import com.microproject.reports.adapter.DataSourceProvider;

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
	void germanProjectDetailsReportUsesGermanHeadings() throws IOException {
		Locale original = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		// These singletons cache their first locale; load them before switching so other tests are unaffected.
		Configuration.getInstance();
		Dictionary.getInstance();
		try {
			Locale.setDefault(Locale.GERMANY);
			Project project = LegacyReportBaselineTest.fixtureProject();
			ReportDefinition definition = DataSourceProvider.getFromName("Project Details");
			assertNotNull(definition);
			ReportModel report = ReportModelFactory.create(definition, null,
				LegacyReportBaselineTest.source(definition, project), project.getName());

			var base = labels("");
			var german = labels("_de");
			assertEquals(Stream.of("dates", "duration", "work", "costs", "notes").map(german::getString).toList(),
				report.sections().stream().map(ReportModel.Section::title).toList());
			for (String key : base.keySet()) {
				String english = base.getString(key);
				if (english.equals(german.getString(key))) continue;
				assertFalse(report.displayLabels().contains(english), key);
				assertTrue(report.sections().stream().noneMatch(section -> english.equals(section.title())), key);
			}
			assertTrue(report.displayLabels().contains(german.getString("start")), report.displayLabels().toString());
		} finally {
			Locale.setDefault(original);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
		}
	}

	@Test
	void germanValuesAreTranslated() throws IOException {
		var base = labels("");
		var german = labels("_de");
		for (String key : new String[] { "dates", "duration", "work", "costs", "start", "finish" })
			assertNotEquals(base.getString(key), german.getString(key), key);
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
