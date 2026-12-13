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
package com.microproject.field;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

class CustomFieldsImplTest {
	@Test
	void numericReceiptDoesNotResizeOldStorageAndDistinguishesCaptureFromConfirmation() {
		var fields = new CustomFieldsImpl();
		var numbers = fields.number = new double[] {0.12};
		var durations = fields.duration = new long[] {42L};
		var snapshot = fields.scalarSnapshot();
		assertEquals(0.0, fields.getCustomNumber(19));
		assertEquals(0L, fields.getCustomDuration(9));
		org.junit.jupiter.api.Assertions.assertTrue(snapshot.matches(fields, true));
		assertSame(numbers, fields.number);
		assertSame(durations, fields.duration);
		fields.setCustomNumber(0, 0.125);
		fields.setCustomNumber(0, 0.12);
		org.junit.jupiter.api.Assertions.assertFalse(snapshot.matches(fields, true), "ABA during capture");
		org.junit.jupiter.api.Assertions.assertTrue(snapshot.matches(fields, false), "reverted after export");
		fields.setCustomDuration(9, com.microproject.datatype.Duration.getInstance(0, com.microproject.datatype.TimeUnit.HOURS));
		org.junit.jupiter.api.Assertions.assertFalse(snapshot.matches(fields, false), "duration units are part of the value");
	}

	@Test
	void textReceiptUsesRawSlotsWithoutNormalizingOldStorage() {
		var fields = new CustomFieldsImpl();
		var shortText = fields.text = new String[] {"first"};
		var snapshot = fields.scalarSnapshot();
		org.junit.jupiter.api.Assertions.assertNull(fields.getCustomText(29));
		fields.setCustomText(0, new String("first"));
		fields.setCustomText(29, null);
		assertSame(shortText, fields.text);
		org.junit.jupiter.api.Assertions.assertTrue(snapshot.matches(fields, true));
		for (int i = 0; i < 30; i++) {
			String prior = fields.getCustomText(i);
			fields.setCustomText(i, "");
			org.junit.jupiter.api.Assertions.assertFalse(snapshot.matches(fields, false));
			fields.setCustomText(i, prior);
			org.junit.jupiter.api.Assertions.assertTrue(snapshot.matches(fields, false));
		}
		org.junit.jupiter.api.Assertions.assertFalse(snapshot.matches(fields, true), "ABA during capture");
		var longText = fields.text = new String[31];
		longText[30] = "legacy";
		fields.scalarSnapshot();
		fields.getCustomText(0);
		fields.setCustomText(29, "last");
		assertSame(longText, fields.text);
		assertEquals("legacy", longText[30]);
	}

	@Test
	void dateStartAndFinishReceiptsUseRawSlotsAndDetectEditsDuringCapture() {
		var fields = new CustomFieldsImpl();
		var shortDates = fields.date = new long[] {1000L};
		var snapshot = fields.scalarSnapshot();
		assertEquals(0L, fields.getCustomDate(9));
		assertEquals(0L, fields.getCustomStart(9));
		assertEquals(0L, fields.getCustomFinish(9));
		assertSame(shortDates, fields.date, "reading must not resize legacy storage");
		org.junit.jupiter.api.Assertions.assertTrue(snapshot.matches(fields, true));
		fields.setCustomStart(0, 0L);
		fields.setCustomFinish(0, 0L);
		org.junit.jupiter.api.Assertions.assertTrue(snapshot.matches(fields, true), "storing the same value is no edit");
		for (int kind = 0; kind < 3; kind++) {
			for (int i = 0; i < 10; i++) {
				long prior = get(fields, kind, i);
				set(fields, kind, i, prior + 1L);
				org.junit.jupiter.api.Assertions.assertFalse(snapshot.matches(fields, false), kind + ":" + i);
				set(fields, kind, i, prior);
				org.junit.jupiter.api.Assertions.assertTrue(snapshot.matches(fields, false), kind + ":" + i);
			}
		}
		org.junit.jupiter.api.Assertions.assertFalse(snapshot.matches(fields, true), "ABA during capture");
	}

	private static long get(CustomFieldsImpl fields, int kind, int i) {
		return kind == 0 ? fields.getCustomDate(i) : kind == 1 ? fields.getCustomStart(i) : fields.getCustomFinish(i);
	}

	private static void set(CustomFieldsImpl fields, int kind, int i, long value) {
		if (kind == 0) fields.setCustomDate(i, value);
		else if (kind == 1) fields.setCustomStart(i, value);
		else fields.setCustomFinish(i, value);
	}

	@Test
	void cloneCopiesTextArrayButReusesImmutableStrings() {
		CustomFieldsImpl fields = new CustomFieldsImpl();
		fields.text = new String[] { new String("value"), null };

		CustomFieldsImpl clone = (CustomFieldsImpl) fields.clone();

		assertNotSame(fields.text, clone.text);
		assertArrayEquals(fields.text, clone.text);
		assertSame(fields.text[0], clone.text[0]);
		clone.text[0] = "changed";
		assertEquals("value", fields.text[0]);
	}
}
