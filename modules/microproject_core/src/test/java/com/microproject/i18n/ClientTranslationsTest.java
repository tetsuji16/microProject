/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.i18n;

import static com.microproject.i18n.ClientTranslationCheck.problems;
import static com.microproject.i18n.ClientTranslationCheck.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.PropertyResourceBundle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class ClientTranslationsTest {
	@ParameterizedTest
	@MethodSource("com.microproject.i18n.ClientTranslationCheck#languages")
	void eachLanguageContainsTheBaseMessagesAndArguments(String language) throws IOException {
		assertEquals(List.of(), problems(read(""), read("_" + language), language));
	}

	@Test
	void simplifiedChineseOverridesPreserveArguments() throws IOException {
		assertEquals(List.of(), problems(read(""), read("_zh_CN"), "zh_CN"));
	}

	@Test
	void configuredLanguagesStillCoverAllShippedDictionaries() throws Exception {
		assertTrue(ClientTranslationCheck.languages().containsAll(List.of("ar", "cs", "da", "de", "el",
			"es", "fa", "fi", "fr", "gl", "hi", "it", "ja", "kh", "km", "ko", "nl", "pt", "ru",
			"sk", "sv", "ta", "th", "tr", "uk", "ur", "vi", "zh", "zh_TW")));
	}

	private static PropertyResourceBundle bundle(String text) throws IOException {
		return new PropertyResourceBundle(new StringReader(text));
	}

	@Test
	void reportsEveryBrokenKeyAndAllowsReorderedArguments() throws IOException {
		var base = bundle("a=Title\nb=Open\nc={0} of {1}\nd=\n");
		assertEquals(List.of(), problems(base, bundle("a=Titel\nb=Öffnen\nc={1}: {0}\nd=\n"), "de"));
		assertEquals(List.of("de a: missing key", "de b: blank value", "de c: expected arguments [0, 1], got [0]"),
			problems(base, bundle("b=  \nc={0}\nd=\n"), "de"));
	}

	@Test
	void regionalOverrideCanOmitKeysButCannotBreakThem() throws IOException {
		var base = bundle("a=Title\nb={0}\n");
		assertEquals(List.of(), problems(base, bundle("b=第{0}项"), "zh_CN"));
		assertEquals(List.of("zh_CN a: blank value", "zh_CN b: expected arguments [0], got [1]"),
			problems(base, bundle("a=\nb={1}"), "zh_CN"));
	}
}
