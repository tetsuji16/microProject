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
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;

class UsabilityBundleGermanParityTest {

	private static Properties load(String resource) throws IOException {
		Properties properties = new Properties();
		try (InputStream in = UsabilityBundleGermanParityTest.class.getResourceAsStream(resource);
				Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
			properties.load(reader);
		}
		return properties;
	}

	@Test
	void germanUsabilityBundleDefinesEveryKey() throws IOException {
		Properties base = load("/com/microproject/ui/dialog/usability.properties");
		Properties german = load("/com/microproject/ui/dialog/usability_de.properties");
		List<String> missing = new ArrayList<>();
		for (String key : base.stringPropertyNames())
			if (!german.containsKey(key))
				missing.add(key);
		assertTrue(missing.isEmpty(), "usability_de.properties is missing " + missing);
	}

	@Test
	void germanUsabilityBundleHasTranslatedValues() throws IOException {
		Properties base = load("/com/microproject/ui/dialog/usability.properties");
		Properties german = load("/com/microproject/ui/dialog/usability_de.properties");
		assertNotEquals(base.getProperty("preferences.title"), german.getProperty("preferences.title"));
		assertNotEquals(base.getProperty("preferences.general"), german.getProperty("preferences.general"));
		assertNotEquals(base.getProperty("preferences.display"), german.getProperty("preferences.display"));
		assertNotEquals(base.getProperty("preferences.save"), german.getProperty("preferences.save"));
		assertNotEquals(base.getProperty("preferences.apply"), german.getProperty("preferences.apply"));
		assertNotEquals(base.getProperty("preferences.cancel"), german.getProperty("preferences.cancel"));
		assertNotEquals(base.getProperty("dialog.yes"), german.getProperty("dialog.yes"));
		assertNotEquals(base.getProperty("dialog.no"), german.getProperty("dialog.no"));
	}
}
