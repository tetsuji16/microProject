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
 * LIABILITY, WHETHER IN AN ACTION OF CONTRAT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.microproject.ui.frame;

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

class LoadWarningsBundleGermanParityTest {

	private static Properties load(String resource) throws IOException {
		Properties properties = new Properties();
		try (InputStream in = LoadWarningsBundleGermanParityTest.class.getResourceAsStream(resource);
				Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
			properties.load(reader);
		}
		return properties;
	}

	@Test
	void germanLoadWarningsBundleDefinesEveryKey() throws IOException {
		Properties base = load("/com/microproject/ui/frame/loadwarnings.properties");
		Properties german = load("/com/microproject/ui/frame/loadwarnings_de.properties");
		List<String> missing = new ArrayList<>();
		for (String key : base.stringPropertyNames())
			if (!german.containsKey(key))
				missing.add(key);
		assertTrue(missing.isEmpty(), "loadwarnings_de.properties is missing " + missing);
	}

	@Test
	void germanLoadWarningsBundleHasTranslatedValues() throws IOException {
		Properties base = load("/com/microproject/ui/frame/loadwarnings.properties");
		Properties german = load("/com/microproject/ui/frame/loadwarnings_de.properties");
		assertNotEquals(base.getProperty("midnightCalendar.warning"), german.getProperty("midnightCalendar.warning"));
		assertNotEquals(base.getProperty("legacyCcpm.title"), german.getProperty("legacyCcpm.title"));
		assertNotEquals(base.getProperty("legacyArchive.title"), german.getProperty("legacyArchive.title"));
	}
}
