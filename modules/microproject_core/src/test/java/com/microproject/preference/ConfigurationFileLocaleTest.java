/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.preference;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;

import org.junit.jupiter.api.Test;

/**
 * The {@code default} choice must keep the locale seen at process start. An in-session
 * language change sets the JVM locale, and resolving {@code default} against it turned
 * the choice into {@code default_JP} (#2113).
 */
class ConfigurationFileLocaleTest {
	@Test
	void defaultCodeUsesTheProcessLocaleAfterTheJvmLocaleChanges() {
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(Locale.JAPAN);
			assertEquals(Locale.US, ConfigurationFile.resolveLocale("default", Locale.US),
				"the default choice must not follow the locale the session just switched to");
			assertEquals(Locale.US, ConfigurationFile.resolveLocale("", Locale.US));
			assertEquals(Locale.JAPAN, ConfigurationFile.resolveLocale(null, Locale.JAPAN));
		} finally {
			Locale.setDefault(original);
		}
	}

	@Test
	void languageOnlyCodeTakesItsCountryFromTheProcessLocale() {
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(Locale.JAPAN);
			assertEquals(new Locale("ja", "US"), ConfigurationFile.resolveLocale("ja", Locale.US),
				"a language-only choice keeps the process country, not the switched locale's country");
			assertEquals(new Locale("ja", "JP"), ConfigurationFile.resolveLocale("ja_JP", Locale.US));
			assertEquals(new Locale("es", "ES", "Traditional"),
				ConfigurationFile.resolveLocale("es_ES_Traditional", Locale.US));
		} finally {
			Locale.setDefault(original);
		}
	}
}
