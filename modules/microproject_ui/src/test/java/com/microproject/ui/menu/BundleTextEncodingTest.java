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
package com.microproject.ui.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;

import org.junit.jupiter.api.Test;

/** A text saved in the wrong encoding keeps U+FFFD in place of its letters, and the ribbon shows it (#3733). */
class BundleTextEncodingTest {
	private static final char REPLACEMENT = '\uFFFD';
	/** Leftover copies that no locale loads. */
	private static final List<String> UNUSED = List.of("menu_it2.properties", "menu_zh_CN1.properties", "menu_zh_CN3.properties");

	@Test
	void noMenuTextHasAReplacementCharacter() throws Exception {
		assertNoReplacementCharacter("/com/microproject/ui/menu/menu.properties", "menu*.properties");
	}

	@Test
	void noClientTextHasAReplacementCharacter() throws Exception {
		assertNoReplacementCharacter("/com/microproject/i18n/client.properties", "client*.properties");
	}

	@Test
	void restoredTextsAreReadWithTheirLetters() {
		assertEquals("Einfügen", menuText("de", "RibbonPaste.text"));
		assertEquals("Vorgang einfügen", menuText("de", "RibbonInsert.text"));
		assertEquals("Vergrößern", menuText("de", "RibbonZoomIn.text"));
		assertEquals("Información", menuText("es", "RibbonTaskInformation.text"));
		assertEquals("Tâche", menuText("fr", "TaskRibbonTask.title"));
		assertEquals("Kopiëren", menuText("nl", "RibbonCopy.text"));
		assertEquals("Visões", menuText("pt", "TaskViewsZoomRibbonBand.title"));
		assertEquals("Görev", menuText("tr", "TaskRibbonTask.title"));
	}

	private static String menuText(String language, String key) {
		return ResourceBundle.getBundle("com.microproject.ui.menu.menu", Locale.of(language),
			ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)).getString(key);
	}

	private static void assertNoReplacementCharacter(String base, String glob) throws IOException, URISyntaxException {
		URL url = BundleTextEncodingTest.class.getResource(base);
		if ("jar".equals(url.getProtocol())) {
			String[] parts = url.toURI().toString().split("!", 2);
			try (FileSystem jar = FileSystems.newFileSystem(java.net.URI.create(parts[0]), java.util.Map.of())) {
				assertNoReplacementCharacter(jar.getPath(parts[1]).getParent(), glob);
			}
		} else {
			assertNoReplacementCharacter(Path.of(url.toURI()).getParent(), glob);
		}
	}

	private static void assertNoReplacementCharacter(Path directory, String glob) throws IOException {
		List<String> broken = new ArrayList<>();
		int read = 0;
		try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, glob)) {
			for (Path file : files) {
				String name = file.getFileName().toString();
				if (UNUSED.contains(name))
					continue;
				read++;
				try (InputStream in = Files.newInputStream(file)) {
					// As ResourceBundle reads it: UTF-8, or ISO-8859-1 for a file that is not UTF-8.
					PropertyResourceBundle bundle = new PropertyResourceBundle(in);
					for (String key : bundle.keySet())
						if (bundle.getString(key).indexOf(REPLACEMENT) >= 0)
							broken.add(name + ":" + key);
				}
			}
		}
		assertTrue(read > 10, "only " + read + " files matched " + glob);
		assertTrue(broken.isEmpty(), "broken texts: " + broken);
	}
}
