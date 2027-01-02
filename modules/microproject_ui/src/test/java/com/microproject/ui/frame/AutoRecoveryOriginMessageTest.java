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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.application.AutoRecoveryStore;

class AutoRecoveryOriginMessageTest {
	private static AutoRecoveryStore.Entry entry(String original) {
		return new AutoRecoveryStore.Entry(7, "Plan", original, Instant.parse("2026-12-04T12:34:56Z"),
			Path.of("C:/recovery/7.recovery.mpo"), Path.of("C:/recovery/7.recovery.properties"), false);
	}

	@Test
	void offerAndDiscardMessagesNameFileAndOriginButNeverTheSnapshotFolder() {
		AutoRecoveryStore.Entry entry = entry("C:\\work\\alpha\\Plan.mpo");
		for (String message : new String[] { AutoRecoveryManager.offerMessage(entry), AutoRecoveryManager.discardMessage(entry) }) {
			assertTrue(message.contains("Plan.mpo"), message);
			assertTrue(message.contains("C:\\work\\alpha"), message);
			assertFalse(message.contains("7.recovery"), message);
		}
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
		"C:\\Plan.mpo | C:\\",
		"C:/Plan.mpo | C:/",
		"\\\\?\\C:\\Plan.mpo | \\\\?\\C:\\",
		"\\\\.\\d:\\Plan.mpo | \\\\.\\d:\\",
		"/Plan.mpo | /",
		"\\Plan.mpo | \\",
		"C:\\work\\Plan.mpo | C:\\work",
		"\\\\server\\share\\Plan.mpo | \\\\server\\share",
		"/work/Plan.mpo | /work"
	})
	void recoveryAndDiscardUseTheRecordedParent(String original, String parent) {
		var candidate = entry(original);
		assertEquals("Plan.mpo", candidate.originalDocumentName());
		assertEquals(parent, AutoRecoveryManager.originDescription(candidate));
		for (String message : new String[] { AutoRecoveryManager.offerMessage(candidate),
				AutoRecoveryManager.discardMessage(candidate) }) {
			assertTrue(message.lines().anyMatch(line -> line.endsWith(parent)), message);
			assertTrue(message.contains("Plan.mpo"), message);
			assertFalse(message.contains("7.recovery"), message);
		}
	}

	@Test
	void unknownAndUnsavedOriginsAreStatedRatherThanGuessed() {
		String legacy = AutoRecoveryManager.offerMessage(entry("Plan.mpo"));
		assertTrue(legacy.contains("Plan.mpo"));
		assertTrue(legacy.contains(AutoRecoveryManager.originDescription(entry("Plan.mpo"))));
		assertFalse(AutoRecoveryManager.originDescription(entry("Plan.mpo")).contains("Plan"));
		assertFalse(AutoRecoveryManager.originDescription(entry(null)).isBlank());
		assertFalse(AutoRecoveryManager.originDescription(entry(null)).equals(AutoRecoveryManager.originDescription(entry("Plan.mpo"))));
	}
}
