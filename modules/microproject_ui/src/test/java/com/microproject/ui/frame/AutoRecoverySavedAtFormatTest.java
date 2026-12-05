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

import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;

import org.junit.jupiter.api.Test;

class AutoRecoverySavedAtFormatTest {
	private static final Instant SAVED_AT = Instant.parse("2026-12-04T12:34:56Z");

	@Test
	void japaneseDisplayUsesTheLocalZoneAndJapanesePattern() {
		String displayed = AutoRecoveryManager.formatSavedAt(SAVED_AT, Locale.JAPAN,
			ZoneId.of("Asia/Tokyo"));

		assertEquals("2026/12/04 21:34", displayed);
		assertFalse(displayed.contains("Z"), "a recovery time must not be shown as a UTC ISO instant");
	}

	@Test
	void englishDisplayUsesTheLocalZoneAndEnglishPattern() {
		String displayed = AutoRecoveryManager.formatSavedAt(SAVED_AT, Locale.US,
			ZoneId.of("America/New_York"));

		assertEquals("Dec 4, 2026, 7:34\u202fAM", displayed);
		assertFalse(displayed.contains("Z"), "a recovery time must not be shown as a UTC ISO instant");
	}
}
