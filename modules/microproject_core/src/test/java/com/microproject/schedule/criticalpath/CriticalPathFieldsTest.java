/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.schedule.criticalpath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;

class CriticalPathFieldsTest {
	@Test
	void everyInputFieldResolvesAndOnlyScheduleInputsRecalculate() {
		var fields = CriticalPathFields.inputFields();

		for (String id : CriticalPathFields.INPUT_FIELD_IDS)
			assertTrue(fields.contains(Configuration.getFieldFromId(id)), id);
		assertEquals(CriticalPathFields.INPUT_FIELD_IDS.size(), fields.size());
		assertFalse(fields.contains(Configuration.getFieldFromId("Field.name")));
		assertFalse(fields.contains(Configuration.getFieldFromId("Field.notes")));
	}
}
