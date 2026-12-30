/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.PropertyResourceBundle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LoadWarningTranslationsTest {
	private static PropertyResourceBundle read(String suffix) throws IOException {
		String name = "loadwarnings" + suffix + ".properties";
		try (InputStream stream = LoadWarningTranslationsTest.class.getResourceAsStream(name)) {
			assertNotNull(stream, name);
			return new PropertyResourceBundle(stream);
		}
	}

	@Test
	void germanValuesAreTranslated() throws IOException {
		var base = read("");
		var german = read("_de");
		for (String key : List.of("midnightCalendar.warning", "legacyCcpm.title", "legacyArchive.title"))
			assertNotEquals(base.getString(key), german.getString(key), key);
	}

	@ParameterizedTest
	@ValueSource(strings = { "ar", "cs", "da", "de", "el", "es", "fa", "fi", "fr", "gl", "hi", "it", "ja",
		"kh", "km", "ko", "nl", "pt", "ru", "sk", "sv", "ta", "th", "tr", "uk", "ur", "vi", "zh", "zh_TW" })
	void warningTextAndArgumentsArePresent(String language) throws IOException {
		var base = read("");
		var bundle = read("_" + language);
		assertEquals(base.keySet(), bundle.keySet());
		for (String key : base.keySet())
			assertFalse(bundle.getString(key).isBlank(), key);

		Locale locale = Locale.forLanguageTag(language.replace('_', '-'));
		String saved = new MessageFormat(bundle.getString("legacyCcpm.saved"), locale).format(new Object[] { "copy.mpo" });
		assertTrue(saved.contains("\ncopy.mpo\n"), saved);
		String project = new MessageFormat(bundle.getString("legacyArchive.project"), locale)
			.format(new Object[] { "Project A", "Calendar B" });
		assertTrue(project.contains("Project A"), project);
		assertTrue(project.contains("Calendar B"), project);
	}
}
