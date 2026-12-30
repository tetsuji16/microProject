/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.PropertyResourceBundle;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClientTranslationsTest {
	private static final Pattern ARGUMENT = Pattern.compile("\\{[0-9]+");

	private static PropertyResourceBundle read(String suffix) throws IOException {
		String name = "client" + suffix + ".properties";
		try (InputStream stream = ClientTranslationsTest.class.getResourceAsStream(name)) {
			assertNotNull(stream, name);
			return new PropertyResourceBundle(stream);
		}
	}

	private static List<String> arguments(String text) {
		return ARGUMENT.matcher(text).results().map(match -> match.group()).distinct().sorted().toList();
	}

	@ParameterizedTest
	@ValueSource(strings = { "ar", "cs", "da", "de", "el", "es", "fa", "fi", "fr", "gl", "hi", "it", "ja",
		"kh", "km", "ko", "nl", "pt", "ru", "sk", "sv", "ta", "th", "tr", "uk", "ur", "vi", "zh", "zh_TW" })
	void eachLanguageContainsTheBaseMessagesAndArguments(String language) throws IOException {
		checkMessages(read(""), read("_" + language), false);
	}

	@Test
	void simplifiedChineseOverridesPreserveArguments() throws IOException {
		checkMessages(read(""), read("_zh_CN"), true);
	}

	private static void checkMessages(PropertyResourceBundle base, PropertyResourceBundle translated,
			boolean overridesOnly) {
		for (String key : base.keySet()) {
			if (overridesOnly && !translated.containsKey(key))
				continue;
			String source = base.getString(key);
			String message = translated.getString(key);
			if (!source.isBlank())
				assertFalse(message.isBlank(), key);
			assertEquals(arguments(source), arguments(message), key);
		}
	}
}
