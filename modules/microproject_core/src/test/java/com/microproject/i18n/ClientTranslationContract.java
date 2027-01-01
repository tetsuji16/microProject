/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.PropertyResourceBundle;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Client bundles have no inheritance during validation. Simplified Chinese intentionally
 * supplies only overrides. The source launcher and JUnit use these exact same rules.
 */
public final class ClientTranslationContract {
	private ClientTranslationContract() {}

	static final List<String> FULL_LANGUAGES = List.of("ar", "cs", "da", "de", "el", "es", "fa", "fi",
		"fr", "gl", "hi", "it", "ja", "kh", "km", "ko", "nl", "pt", "ru", "sk", "sv", "ta", "th",
		"tr", "uk", "ur", "vi", "zh", "zh_TW");
	static final String OVERRIDE_LANGUAGE = "zh_CN";
	private static final Pattern ARGUMENT = Pattern.compile("\\{[0-9]+");

	private static List<String> arguments(String text) {
		return ARGUMENT.matcher(text).results().map(match -> match.group()).distinct().sorted().toList();
	}

	static List<String> violations(PropertyResourceBundle base, PropertyResourceBundle translated, String language) {
		List<String> problems = new ArrayList<>();
		for (String key : new TreeSet<>(base.keySet())) {
			String prefix = language + ": " + key + ": ";
			if (!translated.containsKey(key)) {
				if (!OVERRIDE_LANGUAGE.equals(language)) problems.add(prefix + "missing required key");
				continue;
			}
			String source = base.getString(key);
			String message = translated.getString(key);
			if (!source.isBlank() && message.isBlank())
				problems.add(prefix + "blank translation");
			List<String> expected = arguments(source);
			List<String> actual = arguments(message);
			if (!expected.equals(actual))
				problems.add(prefix + "argument mismatch (expected " + expected + ", found " + actual + ")");
		}
		return List.copyOf(problems);
	}

	static String fileName(String language) {
		return "client" + (language.isEmpty() ? "" : "_" + language) + ".properties";
	}

	static PropertyResourceBundle read(InputStream stream) throws IOException {
		return new PropertyResourceBundle(stream);
	}

	private static PropertyResourceBundle read(Path directory, String language) throws IOException {
		try (InputStream stream = Files.newInputStream(directory.resolve(fileName(language)))) {
			return read(stream);
		}
	}

	static int run(Path directory, PrintStream out) {
		PropertyResourceBundle base;
		try {
			base = read(directory, "");
		} catch (IOException | IllegalArgumentException failure) {
			out.println("base: " + fileName("") + ": " + failure);
			return 1;
		}
		List<String> languages = new ArrayList<>(FULL_LANGUAGES);
		languages.add(OVERRIDE_LANGUAGE);
		List<String> problems = new ArrayList<>();
		for (String language : languages) {
			try {
				problems.addAll(violations(base, read(directory, language), language));
			} catch (IOException | IllegalArgumentException failure) {
				problems.add(language + ": " + fileName(language) + ": unreadable bundle: " + failure);
			}
		}
		problems.forEach(out::println);
		if (!problems.isEmpty()) {
			out.println("Client translations: " + problems.size() + " violation(s)");
			return 1;
		}
		out.println("Client translations: " + languages.size() + " bundles checked");
		return 0;
	}

	public static void main(String[] args) {
		if (args.length != 1) {
			System.err.println("usage: java ClientTranslationContract.java <client bundle directory>");
			System.exit(2);
		}
		int status = run(Path.of(args[0]), System.out);
		if (status != 0) System.exit(status);
	}
}
