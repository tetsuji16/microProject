/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.text.ChoiceFormat;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UsabilityTranslationsTest {
	private static final Pattern ARGUMENT = Pattern.compile("\\{[0-9]+");

	static PropertyResourceBundle read(String suffix) throws IOException {
		String name = "usability" + suffix + ".properties";
		try (InputStream stream = UsabilityTranslationsTest.class.getResourceAsStream(name)) {
			assertNotNull(stream, name);
			return new PropertyResourceBundle(stream);
		}
	}

	private static List<String> arguments(String pattern) {
		return ARGUMENT.matcher(pattern).results().map(match -> match.group()).distinct().sorted().toList();
	}

	@Test
	void germanValuesAreTranslated() throws IOException {
		var base = read("");
		var german = read("_de");
		for (String key : List.of("preferences.title", "preferences.general", "preferences.display",
				"preferences.save", "preferences.apply", "preferences.cancel", "dialog.yes", "dialog.no"))
			assertNotEquals(base.getString(key), german.getString(key), key);
	}

	@ParameterizedTest
	@ValueSource(strings = { "ar", "cs", "da", "de", "el", "es", "fa", "fi", "fr", "gl", "hi", "it", "ja",
		"kh", "km", "ko", "nl", "pt", "ru", "sk", "sv", "ta", "th", "tr", "uk", "ur", "vi", "zh", "zh_TW" })
	void everyMessageHasTextAndPreservesArguments(String language) throws IOException {
		var base = read("");
		var bundle = read("_" + language);
		assertEquals(base.keySet(), bundle.keySet());
		Locale locale = Locale.forLanguageTag(language.replace('_', '-'));
		for (String key : base.keySet()) {
			String value = bundle.getString(key);
			assertFalse(value.isBlank(), key);
			assertEquals(javax.swing.plaf.basic.BasicHTML.isHTMLString(base.getString(key)),
				javax.swing.plaf.basic.BasicHTML.isHTMLString(value), key);
			assertEquals(base.getString(key).lines().count(), value.lines().count(), key);
			var expected = arguments(base.getString(key));
			assertEquals(expected, arguments(value), key);
			if (!expected.isEmpty()) {
				var format = new MessageFormat(value, locale);
				if (language.equals("de") || language.equals("fr"))
					assertFormats(key, new MessageFormat(base.getString(key), locale), format);
				assertEquals(expected.size(), format.getFormatsByArgumentIndex().length, key);
				for (int count : new int[] { 0, 1, 2 })
					assertEquals(List.of(), arguments(format.format(new Object[] { count, 10, 20, 30, 40, 50 })), key);
			}
		}
	}

	private static void assertFormats(String key, MessageFormat base, MessageFormat translation) {
		var expected = base.getFormatsByArgumentIndex();
		var actual = translation.getFormatsByArgumentIndex();
		assertEquals(expected.length, actual.length, key);
		for (int i = 0; i < expected.length; i++) {
			assertEquals(expected[i] == null ? null : expected[i].getClass(),
				actual[i] == null ? null : actual[i].getClass(), key + " argument " + i);
			if (expected[i] instanceof ChoiceFormat choice) {
				var translated = (ChoiceFormat) actual[i];
				assertArrayEquals(choice.getLimits(), translated.getLimits(), key);
				for (int branch = 0; branch < choice.getFormats().length; branch++) {
					String original = choice.getFormats()[branch].toString();
					String text = translated.getFormats()[branch].toString();
					assertFalse(text.isBlank(), key);
					assertEquals(arguments(original), arguments(text), key);
					assertEquals(numberArguments(original), numberArguments(text), key);
				}
			}
		}
	}

	private static List<String> numberArguments(String pattern) {
		return Pattern.compile("\\{[0-9]+,number(?:,[^}]+)?}").matcher(pattern).results()
			.map(match -> match.group()).sorted().toList();
	}
}
