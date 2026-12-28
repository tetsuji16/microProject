/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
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
