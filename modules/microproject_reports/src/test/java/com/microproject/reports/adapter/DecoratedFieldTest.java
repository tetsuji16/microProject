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
package com.microproject.reports.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;

class DecoratedFieldTest {
	@Test
	void parsesFormattedFieldAndMethodMetadata() {
		DecoratedField field = new DecoratedField("MODTextMETHODsummary_FIELDduration");

		assertEquals("duration", field.getFieldName());
		assertEquals("summary", field.getMethod());
		assertTrue(field.isTextField());
		assertFalse(field.isTimeBased());
		assertEquals(Configuration.getFieldFromId("Field.duration"), field.fieldForReportField());
	}

	@Test
	void parsesTimeRangeWithoutLosingFieldSuffix() {
		DecoratedField field = new DecoratedField("FIELDdurationTIME100_250_");

		assertEquals("durationTIME100_250_", field.getFieldName());
		assertTrue(field.isTimeBased());
		assertEquals(100L, field.getStart());
		assertEquals(250L, field.getEnd());
	}

	@Test
	void preservesLegacyExceptionsForMalformedMetadata() {
		assertThrows(StringIndexOutOfBoundsException.class, () -> new DecoratedField("FIELDdurationTIME100"));
		assertThrows(StringIndexOutOfBoundsException.class, () -> new DecoratedField("FIELDdurationTIME100_250"));
		assertThrows(NumberFormatException.class, () -> new DecoratedField("FIELDdurationTIMEstart_end_"));
		assertThrows(StringIndexOutOfBoundsException.class, () -> new DecoratedField("METHODsummary"));
		assertThrows(NullPointerException.class, () -> new DecoratedField(null));
	}
}
