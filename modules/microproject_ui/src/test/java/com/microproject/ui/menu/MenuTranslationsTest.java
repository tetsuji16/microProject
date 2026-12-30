/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MenuTranslationsTest {
	private static PropertyResourceBundle read(String suffix) throws IOException {
		String name = "menu" + suffix + ".properties";
		try (InputStream stream = MenuTranslationsTest.class.getResourceAsStream(name)) {
			assertNotNull(stream, name);
			return new PropertyResourceBundle(stream);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "ar", "cs", "da", "de", "el", "es", "fa", "fi", "fr", "gl", "hi", "it", "ja",
		"kh", "km", "ko", "nl", "pt", "ru", "sk", "sv", "ta", "th", "tr", "uk", "ur", "vi", "zh", "zh_TW" })
	void menuTextIsPresentWithoutParentFallback(String language) throws IOException {
		var base = read("");
		var translated = read("_" + language);
		for (String key : base.keySet()) {
			if (key.endsWith(".action") || key.endsWith(".type") || key.endsWith(".icon") || key.endsWith(".activation"))
				continue;
			String label = translated.getString(key);
			assertFalse(label.isBlank(), key);
			assertEquals(base.getString(key).contains("{0}"), label.contains("{0}"), key);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "ar", "cs", "da", "de", "el", "es", "fa", "fi", "fr", "gl", "hi", "it", "ja",
		"kh", "km", "ko", "nl", "pt", "ru", "sk", "sv", "ta", "th", "tr", "uk", "ur", "vi", "zh", "zh-CN", "zh-TW" })
	void projectTabIsDistinctFromFileAndTaskEvenWithRegionalOverrides(String tag) {
		var menus = ResourceBundle.getBundle("com.microproject.ui.menu.menu", Locale.forLanguageTag(tag));
		String project = menus.getString("ProjectRibbonTask.title").strip();
		assertNotEquals(menus.getString("FileRibbonTask.title").strip(), project);
		assertNotEquals(menus.getString("TaskRibbonTask.title").strip(), project);
	}

	@Test
	void germanProjectAndFileTabsAreDistinctAndContextualTabsAreTranslated() throws IOException {
		var base = read("");
		var german = read("_de");
		assertEquals("Projekt", german.getString("ProjectRibbonTask.title"));
		assertEquals("Datei", german.getString("FileRibbonTask.title"));
		for (String key : base.keySet())
			if (key.endsWith(".contextualTitle"))
				assertNotEquals(base.getString(key), german.getString(key), key);
	}
}
