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
package com.microproject.i18n;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.net.URL;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.microproject.field.StaticSelect;

/**
 * A static select maps labels to values both ways, so two options with the same
 * translated label leave one value without a label and make it unselectable.
 */
class SelectOptionLabelsTest {
	private static final String BUNDLE = "com.microproject.i18n.client";

	@Test
	void everyLocaleGivesEachChoiceOfASelectItsOwnLabel() throws Exception {
		List<Choices> selects = selects();
		assertTrue(selects.size() > 10, "configuration.xml selects were not read: " + selects.size());
		List<String> duplicates = new ArrayList<>();
		for (Locale locale : locales()) {
			ResourceBundle bundle = bundle(locale);
			for (Choices select : selects) {
				Map<String, String> keyByLabel = new HashMap<>();
				select.options().keySet().forEach(key -> {
					String other = keyByLabel.put(bundle.getString(key), key);
					if (other != null)
						duplicates.add("'" + locale.toLanguageTag() + "' " + select.name() + ": " + other + " = " + key);
				});
			}
		}
		assertEquals(List.of(), duplicates);
	}

	@Test
	void japaneseTaskTypeChoicesSetTheirOwnValues() throws Exception {
		ResourceBundle japanese = bundle(Locale.JAPANESE);
		StaticSelect select = new StaticSelect();
		// "taskType" also names the dependency-type select, so pick the one by its keys.
		selects().stream().filter(choices -> choices.options().containsKey("SchedulingType.FixedUnits")).findFirst()
				.orElseThrow().options().forEach((key, value) -> select.add(japanese.getString(key), value));

		assertArrayEquals(new Object[] { "固定単位数", "固定期間", "固定作業時間" }, select.getKeyArrayWithoutNull());
		assertEquals(0, select.getValue("固定単位数"));
		assertEquals(1, select.getValue("固定期間"));
		assertEquals(2, select.getValue("固定作業時間"));
		assertEquals("固定単位数", japanese.getString("FixedUnits.FixedUnits"));
	}

	@Test
	void japaneseDaysPerMonthIsNotLabelledAsHours() {
		assertEquals("1か月の稼働日数 :", bundle(Locale.JAPANESE).getString("CalendarDialogBox.DaysPerMonth"));
	}

	private static ResourceBundle bundle(Locale locale) {
		return ResourceBundle.getBundle(BUNDLE, locale,
				ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
	}

	private static List<Locale> locales() throws Exception {
		URL base = SelectOptionLabelsTest.class.getResource("/com/microproject/i18n/client.properties");
		List<Locale> locales = new ArrayList<>(List.of(Locale.ROOT));
		// The core resources are a directory on the test class path.
		try (DirectoryStream<Path> files = Files.newDirectoryStream(Path.of(base.toURI()).getParent(), "client_*.properties")) {
			for (Path file : files) {
				String[] parts = file.getFileName().toString().replaceAll("^client_|\\.properties$", "").split("_");
				locales.add(parts.length > 1 ? Locale.of(parts[0], parts[1]) : Locale.of(parts[0]));
			}
		}
		assertTrue(locales.size() > 1, "no translated bundles found");
		return locales;
	}

	private record Choices(String name, Map<String, Integer> options) {
	}

	/** Every {@code <select>} of configuration.xml; names are not unique. */
	private static List<Choices> selects() throws Exception {
		Document configuration;
		try (InputStream in = SelectOptionLabelsTest.class
				.getResourceAsStream("/com/microproject/configuration/configuration.xml")) {
			configuration = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in);
		}
		List<Choices> selects = new ArrayList<>();
		NodeList nodes = configuration.getElementsByTagName("select");
		for (int i = 0; i < nodes.getLength(); i++) {
			Element select = (Element) nodes.item(i);
			Map<String, Integer> options = new LinkedHashMap<>();
			NodeList children = select.getElementsByTagName("option");
			for (int j = 0; j < children.getLength(); j++) {
				Element option = (Element) children.item(j);
				options.put(option.getAttribute("key"), Integer.valueOf(option.getAttribute("value")));
			}
			selects.add(new Choices(select.getAttribute("name"), options));
		}
		return selects;
	}
}
