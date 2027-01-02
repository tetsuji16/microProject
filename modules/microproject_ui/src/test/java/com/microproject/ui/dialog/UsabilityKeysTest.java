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
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/** A key without text in the base bundle reaches the screen as it is written in the code (#4228). */
class UsabilityKeysTest {
	private static final Path SOURCES = Path.of("src/main/java");
	private static final Pattern CALL = Pattern.compile("\\bUsability(?:Strings|Text)\\s*\\.\\s*text\\s*\\(");
	private static final Pattern LITERAL = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
	private static final Pattern KEY = Pattern.compile("[a-z]\\w*(?:\\.\\w+)+");

	@Test
	void everyKeyWrittenInACallIsInTheBundle() throws IOException {
		var bundle = UsabilityTranslationsTest.read("");
		var missing = new TreeSet<String>();
		int calls = 0;
		try (var files = Files.walk(SOURCES)) {
			for (Path file : files.filter(path -> path.toString().endsWith(".java")).sorted().toList()) {
				String source = Files.readString(file);
				for (var call = CALL.matcher(source); call.find();) {
					var literal = LITERAL.matcher(argument(source, call.end()));
					while (literal.find()) {
						// A prefix such as "team.util." is completed at run time. A component name is no key.
						if (!KEY.matcher(literal.group(1)).matches()) continue;
						calls++;
						if (!bundle.containsKey(literal.group(1)))
							missing.add(file.getFileName() + ": " + literal.group(1));
					}
				}
			}
		}
		assertTrue(calls > 300, "the scan found only " + calls + " keys");
		assertEquals(new TreeSet<String>(), missing);
	}

	/** The first argument of the call whose opening parenthesis ends at {@code start}. */
	private static String argument(String source, int start) {
		int depth = 0;
		boolean quoted = false;
		for (int i = start; i < source.length(); i++) {
			char c = source.charAt(i);
			if (quoted) {
				if (c == '\\') i++;
				else if (c == '"') quoted = false;
			} else if (c == '"') quoted = true;
			else if (c == '(') depth++;
			else if (c == ',' && depth == 0 || c == ')' && depth-- == 0) return source.substring(start, i);
		}
		return source.substring(start);
	}
}
