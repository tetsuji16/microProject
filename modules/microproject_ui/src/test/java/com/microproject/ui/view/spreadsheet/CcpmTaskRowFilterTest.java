/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CcpmTaskRowFilterTest {
	@Test
	void modesMatchOnlyTheirSnapshotCategory() {
		assertTrue(CcpmTaskRowFilter.matches(CcpmTaskFilterMode.ALL, false, false, false, false));
		assertTrue(CcpmTaskRowFilter.matches(CcpmTaskFilterMode.CRITICAL_CHAIN, true, false, false, false));
		assertFalse(CcpmTaskRowFilter.matches(CcpmTaskFilterMode.CRITICAL_CHAIN, false, true, true, true));
		assertTrue(CcpmTaskRowFilter.matches(CcpmTaskFilterMode.ACTIONABLE, false, true, false, false));
		assertTrue(CcpmTaskRowFilter.matches(CcpmTaskFilterMode.CONFLICTS, false, false, true, false));
		assertTrue(CcpmTaskRowFilter.matches(CcpmTaskFilterMode.UNFINISHED, false, false, false, true));
		assertFalse(CcpmTaskRowFilter.matches(CcpmTaskFilterMode.UNFINISHED, true, true, true, false));
	}
}
