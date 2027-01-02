/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PropertyResourceBundle;
import java.util.TreeSet;
import java.util.regex.Pattern;

import javax.xml.xpath.XPathFactory;

import org.xml.sax.InputSource;

/** Source-file launcher and JUnit share the same direct (no parent fallback) bundle checks. */
public final class ClientTranslationCheck {
	private static final Pattern ARGUMENT = Pattern.compile("\\{([0-9]+)");
	private static final String CONFIG = "/com/microproject/configuration/configuration.xml";

	private ClientTranslationCheck() { }

	public static List<String> languages() throws Exception {
		try (InputStream stream = resource(CONFIG)) {
			String configured = XPathFactory.newInstance().newXPath().evaluate(
				"/configuration/constants/String[normalize-space(name)='com.microproject.configuration.Settings.LANGUAGES']/value",
				new InputSource(stream));
			if (configured.isBlank())
				throw new IOException("Missing Settings.LANGUAGES in " + CONFIG);
			var languages = new TreeSet<>(Arrays.asList(configured.strip().split(";")));
			languages.removeAll(List.of("default", "en", "zh_CN"));
			languages.add("zh_TW"); // Separate full dictionary selected through the region.
			return List.copyOf(languages);
		}
	}

	public static List<String> languageTags() throws Exception {
		var tags = new ArrayList<String>();
		for (String language : languages())
			tags.add(language.replace('_', '-'));
		tags.add("zh-CN");
		return tags;
	}

	private static InputStream resource(String name) throws IOException {
		InputStream stream = ClientTranslationCheck.class.getResourceAsStream(name);
		if (stream == null)
			throw new IOException("Missing resource: " + name);
		return stream;
	}

	static PropertyResourceBundle read(String suffix) throws IOException {
		try (InputStream stream = resource("client" + suffix + ".properties")) {
			return new PropertyResourceBundle(stream);
		}
	}

	private static List<String> arguments(String text) {
		return ARGUMENT.matcher(text).results().map(match -> match.group(1)).distinct().sorted().toList();
	}

	static List<String> problems(PropertyResourceBundle base, PropertyResourceBundle translated, String language) {
		var failures = new ArrayList<String>();
		for (String key : new TreeSet<>(base.keySet())) {
			String location = language + " " + key + ": ";
			if (!translated.containsKey(key)) {
				if (!language.equals("zh_CN"))
					failures.add(location + "missing key");
				continue;
			}
			String source = base.getString(key);
			String message = translated.getString(key);
			if (!source.isBlank() && message.isBlank())
				failures.add(location + "blank value");
			var expected = arguments(source);
			var actual = arguments(message);
			if (!expected.equals(actual))
				failures.add(location + "expected arguments " + expected + ", got " + actual);
		}
		return failures;
	}

	public static void main(String[] args) throws Exception {
		var base = read("");
		var languages = new ArrayList<>(languages());
		languages.add("zh_CN");
		var failures = new ArrayList<String>();
		for (String language : languages) {
			try {
				failures.addAll(problems(base, read("_" + language), language));
			} catch (IOException | IllegalArgumentException error) {
				failures.add(language + ": " + error.getMessage());
			}
		}
		if (!failures.isEmpty()) {
			failures.forEach(System.err::println);
			System.exit(1);
		}
		System.out.println("Checked " + languages.size() + " client dictionaries against " + base.keySet().size() + " base keys.");
	}
}
