/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.views.RowHeights;

class GanttScrollableHeightTest {
	@Test
	void rowCountIsLimitedToRowsRowHeightsKnows() {
		// The cache already holds 53 rows while RowHeights is still bound to the 52-row projection.
		RowHeights rowHeights = new RowHeights(20, 52);

		int rowCount = Gantt.knownRowCount(53, rowHeights);

		assertEquals(52, rowCount);
		assertDoesNotThrow(() -> rowHeights.totalHeight(rowCount));
	}

	@Test
	void rowCountKeepsCacheSizeWhenRowHeightsIsAheadOrEqual() {
		RowHeights rowHeights = new RowHeights(20, 10);

		assertEquals(10, Gantt.knownRowCount(10, rowHeights));
		assertEquals(4, Gantt.knownRowCount(4, rowHeights));
	}
}
