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
package com.microproject.ui.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** Every image key that a menu definition or the code asks for must resolve to a packaged image. */
class IconManagerUsedKeysTest {
	private static final Path MAIN = Path.of("src/main");
	private static final Pattern STRING_LITERAL = Pattern.compile("\"([^\"\\\\\\r\\n]+)\"");

	@Test
	void everyUsedIconKeyResolvesToAnImage() throws IOException {
		Set<String> used = usedNames();
		used.retainAll(load(MAIN.resolve("resources/com/microproject/ui/view/images.properties")).stringPropertyNames());
		assertTrue(used.contains("print.first") && used.contains("calendar.today"),
				() -> "the scan must see menu definitions and code: " + used);

		List<String> missing = used.stream().filter(key -> IconManager.resolveIconResource(key) == null).toList();

		assertEquals(List.of(), missing, "used icon keys without an image");
	}

	/** Icon values of the menu definitions and string literals of the Java sources. */
	private static Set<String> usedNames() throws IOException {
		Set<String> names = new TreeSet<>();
		// nativeCodePage holds translation sources that no bundle loads.
		for (Path file : filesUnder(MAIN.resolve("resources/com/microproject/ui/menu"), ".properties").stream()
				.filter(path -> !path.toString().contains("nativeCodePage")).toList()) {
			Properties menu = load(file);
			menu.stringPropertyNames().stream()
					.filter(key -> key.endsWith(".icon"))
					.forEach(key -> names.add(menu.getProperty(key).trim()));
		}
		for (Path file : filesUnder(MAIN.resolve("java"), ".java")) {
			Matcher matcher = STRING_LITERAL.matcher(Files.readString(file, StandardCharsets.UTF_8));
			while (matcher.find())
				names.add(matcher.group(1));
		}
		return names;
	}

	private static List<Path> filesUnder(Path root, String suffix) throws IOException {
		try (Stream<Path> files = Files.walk(root)) {
			return files.filter(file -> file.toString().endsWith(suffix)).toList();
		}
	}

	private static Properties load(Path file) throws IOException {
		Properties properties = new Properties();
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.ISO_8859_1)) {
			properties.load(reader);
		}
		return properties;
	}
}
