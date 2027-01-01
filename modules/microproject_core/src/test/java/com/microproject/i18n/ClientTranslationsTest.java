/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.io.InputStream;
import java.io.StringReader;
import java.util.List;
import java.util.PropertyResourceBundle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class ClientTranslationsTest {
	private static PropertyResourceBundle read(String language) throws IOException {
		String name = ClientTranslationContract.fileName(language);
		try (InputStream stream = ClientTranslationsTest.class.getResourceAsStream(name)) {
			assertNotNull(stream, name);
			return ClientTranslationContract.read(stream);
		}
	}

	static List<String> languages() {
		return ClientTranslationContract.FULL_LANGUAGES;
	}

	@ParameterizedTest
	@MethodSource("languages")
	void eachLanguageContainsTheBaseMessagesAndArguments(String language) throws IOException {
		checkMessages(language);
	}

	@Test
	void simplifiedChineseOverridesPreserveArguments() throws IOException {
		checkMessages(ClientTranslationContract.OVERRIDE_LANGUAGE);
	}

	private static void checkMessages(String language) throws IOException {
		var failures = ClientTranslationContract.violations(read(""), read(language), language);
		assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
	}

	private static PropertyResourceBundle bundle(String properties) throws IOException {
		return new PropertyResourceBundle(new StringReader(properties));
	}

	@Test
	void contractReportsEveryMissingBlankAndArgumentMismatchWithoutDependingOnOrder() throws IOException {
		var source = bundle("required=Hello\nblank=Required\nformat={1} and {0}, again {0}\nallowedBlank=\n");
		var correct = bundle("required=Hola\nblank=Value\nformat={0} and {1}\nallowedBlank=\nextra=Ignored");
		assertEquals(List.of(), ClientTranslationContract.violations(source, correct, "de"));
		var bad = bundle("blank=   \nformat={1} then {2}\nallowedBlank=\n");
		assertEquals(List.of(
			"de: blank: blank translation",
			"de: format: argument mismatch (expected [{0, {1], found [{1, {2])",
			"de: required: missing required key"),
			ClientTranslationContract.violations(source, bad, "de"));
	}

	@Test
	void simplifiedChineseDoesNotRequireEveryBaseKeyButValidatesEachSuppliedOverride() throws IOException {
		var source = bundle("one=Hello\ntwo={0}\nempty=\n");
		assertEquals(List.of(), ClientTranslationContract.violations(source, bundle("extra=Other\ntwo={0}\n"), "zh_CN"));
		assertEquals(List.of("zh_CN: one: blank translation",
			"zh_CN: two: argument mismatch (expected [{0], found [{1])"),
			ClientTranslationContract.violations(source, bundle("one=\ntwo={1}\n"), "zh_CN"));
	}

	@Test
	void directoryEntryPointChecksAllThirtyBundlesAndReportsFilesAndReasons(@TempDir Path directory) throws IOException {
		var full = Set.of("ar", "cs", "da", "de", "el", "es", "fa", "fi", "fr", "gl", "hi", "it", "ja",
			"kh", "km", "ko", "nl", "pt", "ru", "sk", "sv", "ta", "th", "tr", "uk", "ur", "vi", "zh", "zh_TW");
		assertEquals(full, Set.copyOf(ClientTranslationContract.FULL_LANGUAGES));
		assertEquals(29, ClientTranslationContract.FULL_LANGUAGES.size());
		Files.writeString(directory.resolve("client.properties"), "k=Hello {0}\nother=Title\n");
		for (String language : full)
			Files.writeString(directory.resolve("client_" + language + ".properties"), "k=Translated {0}\nother=Title\n");
		Files.writeString(directory.resolve("client_zh_CN.properties"), "k=Override {0}\n");
		var captured = new ByteArrayOutputStream();
		try (var output = new PrintStream(captured, true, StandardCharsets.UTF_8)) {
			assertEquals(0, ClientTranslationContract.run(directory, output));
			assertEquals(List.of("Client translations: 30 bundles checked"), captured.toString(StandardCharsets.UTF_8).lines().toList());
			captured.reset();
			Files.delete(directory.resolve("client_ja.properties"));
			Files.writeString(directory.resolve("client_de.properties"), "k=Wrong {1}\n");
			Files.writeString(directory.resolve("client_fr.properties"), "k=\nother=Title\n");
			Files.writeString(directory.resolve("client_zh_CN.properties"), "k=Wrong {2}\n");
			assertEquals(1, ClientTranslationContract.run(directory, output));
			var diagnostics = captured.toString(StandardCharsets.UTF_8).lines().toList();
			assertEquals(7, diagnostics.size());
			assertEquals("Client translations: 6 violation(s)", diagnostics.getLast());
			assertTrue(diagnostics.contains("de: k: argument mismatch (expected [{0], found [{1])"));
			assertTrue(diagnostics.contains("de: other: missing required key"));
			assertTrue(diagnostics.contains("fr: k: blank translation"));
			assertTrue(diagnostics.contains("fr: k: argument mismatch (expected [{0], found [])"));
			assertTrue(diagnostics.contains("zh_CN: k: argument mismatch (expected [{0], found [{2])"));
			assertTrue(diagnostics.stream().anyMatch(line -> line.startsWith("ja: client_ja.properties: unreadable bundle: ")));
			assertTrue(diagnostics.stream().noneMatch(line -> line.startsWith("zh_CN: other:")));
		}
	}
}
