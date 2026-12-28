/*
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
 */
package com.microproject.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/** Reads the German file on its own, so a key that is missing there cannot pass by falling back to English. */
class GermanClientBundleTest {
	private static final String RECURRING_PREFIX = "RecurringTaskDialog.";
	/** "Start" is the German word the other fields of this file use as well. */
	private static final Set<String> SAME_IN_BOTH_LANGUAGES = Set.of("RecurringTaskDialog.Start");

	private static PropertyResourceBundle load(String resource) throws IOException {
		try (InputStream in = GermanClientBundleTest.class.getResourceAsStream(resource)) {
			return new PropertyResourceBundle(in);
		}
	}

	@Test
	void recurringTaskDialogIsFullyTranslated() throws IOException {
		PropertyResourceBundle base = load("/com/microproject/i18n/client.properties");
		PropertyResourceBundle german = load("/com/microproject/i18n/client_de.properties");
		Set<String> keys = new TreeSet<>();
		for (String key : base.keySet())
			if (key.startsWith(RECURRING_PREFIX))
				keys.add(key);
		assertTrue(keys.contains("RecurringTaskDialog.Title"), "the base bundle must define the dialog's texts");

		Set<String> missing = new TreeSet<>(keys);
		missing.removeAll(german.keySet());
		assertTrue(missing.isEmpty(), "client_de.properties is missing " + missing);
		for (String key : keys)
			if (!SAME_IN_BOTH_LANGUAGES.contains(key))
				assertNotEquals(base.getString(key), german.getString(key), key + " is still English");
	}

	@Test
	void recurringTaskDialogTextsResolveForGermany() {
		ResourceBundle german = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.GERMANY);

		assertEquals("Periodischer Vorgang", german.getString("RecurringTaskDialog.Title"));
		assertEquals("Wöchentlich", german.getString("RecurringTaskDialog.PatternWeekly"));
		assertEquals("Geben Sie eine gültige Dauer ein.", german.getString("RecurringTaskDialog.ErrorDuration"));
	}

	@Test
	void contactFieldNamesAPersonNotAContract() throws IOException {
		assertEquals("Kontakt", load("/com/microproject/i18n/client_de.properties").getString("Field.contact"));
	}
}
