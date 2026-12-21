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
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.MenuActionConstants;

/** Keeps docs/timeline-format-spec.md in step with the Timeline Format commands (#942). */
class TimelineFormatSpecCoverageTest {

	@Test
	void everyTimelineFormatCommandHasASpecRow() throws Exception {
		Path doc = Path.of("..", "..", "docs", "timeline-format-spec.md");
		if (!Files.exists(doc)) doc = Path.of("docs", "timeline-format-spec.md");
		String spec = Files.readString(doc, StandardCharsets.UTF_8);
		List<String> missing = new ArrayList<>();
		int checked = 0;
		for (var field : MenuActionConstants.class.getFields()) {
			if (!Modifier.isStatic(field.getModifiers()) || !field.getName().startsWith("ACTION_TIMELINE_")) continue;
			String id = (String) field.get(null);
			checked++;
			if (!spec.contains("| " + id + " |")) missing.add(id);
		}
		assertTrue(checked >= 20, "expected the Timeline action constants, found " + checked);
		assertTrue(missing.isEmpty(), "Timeline commands without a row in docs/timeline-format-spec.md: " + missing);
		assertFalse(spec.isBlank());
	}
}
