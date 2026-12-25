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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** Issue #3264: the layout indents the Update Project choices, not spaces inside their texts. */
class UpdateProjectLabelTextTest {
	private static final List<String> KEYS = List.of(
			"UpdateProjectDialogBox.SelectedTasks",
			"UpdateProjectDialogBox.RescheduleCompletedWorkToStartAfter",
			"UpdateProjectDialogBox.UpdateWorkAsCompleteThrough");

	@Test
	void updateProjectLabelsDoNotStartWithSpaceInAnyLanguage() throws IOException, URISyntaxException {
		Path directory = Path.of(getClass().getResource("/com/microproject/i18n/client.properties").toURI()).getParent();
		List<Path> bundles;
		try (Stream<Path> files = Files.walk(directory)) {
			bundles = files.filter(file -> file.getFileName().toString().matches("client(_\\w+)?\\.properties")).toList();
		}
		assertTrue(bundles.size() > 1, "the translated bundles are checked too: " + bundles);
		List<String> indented = new ArrayList<>();
		for (Path bundle : bundles) {
			Properties properties = new Properties();
			try (InputStream in = Files.newInputStream(bundle)) {
				properties.load(in);
			}
			for (String key : KEYS) {
				String value = properties.getProperty(key);
				if (value != null && !value.isEmpty() && Character.isWhitespace(value.charAt(0)))
					indented.add(bundle.getFileName() + " " + key);
			}
		}
		assertFalse(indented.size() > 0, () -> "labels start with space: " + indented);
	}
}
