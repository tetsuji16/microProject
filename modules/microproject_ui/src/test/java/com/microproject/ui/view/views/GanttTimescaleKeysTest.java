/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import javax.swing.JPanel;
import javax.swing.JTextField;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.microproject.ui.view.views.GanttTimescaleKeys.Move.*;

class GanttTimescaleKeysTest {
	@Test void arrowAndPageUseDifferentHorizontalDistances() {
		assertEquals(288, GanttTimescaleKeys.targetX(LEFT, 320, 180, 900, 32, 50, 710));
		assertEquals(352, GanttTimescaleKeys.targetX(RIGHT, 320, 180, 900, 32, 50, 710));
		assertEquals(140, GanttTimescaleKeys.targetX(PAGE_LEFT, 320, 180, 900, 32, 50, 710));
		assertEquals(500, GanttTimescaleKeys.targetX(PAGE_RIGHT, 320, 180, 900, 32, 50, 710));
		assertEquals(0, GanttTimescaleKeys.targetX(PAGE_LEFT, 35, 180, 900, 32, 50, 710));
		assertEquals(720, GanttTimescaleKeys.targetX(PAGE_RIGHT, 700, 180, 900, 32, 50, 710));
	}

	@Test void projectBoundsDoNotUsePaddedExtent() {
		assertEquals(114, GanttTimescaleKeys.targetX(START, 550, 300, 1500, 14, 114.8, 800.2));
		assertEquals(501, GanttTimescaleKeys.targetX(END, 550, 300, 1500, 14, 114.8, 800.2));
		assertEquals(114, GanttTimescaleKeys.targetX(END, 550, 300, 1500, 14, 114.8, 302.2));
		assertEquals(550, GanttTimescaleKeys.targetX(END, 550, 300, 1500, 14, Double.NaN, 302.2));
	}

	@Test void editorDisabledChartAndOtherViewsAreExcluded() {
		var chart = new JPanel();
		var sheet = new JPanel();
		var editor = new JTextField();
		sheet.add(editor);
		assertTrue(GanttTimescaleKeys.focusAllowed(chart, chart, sheet));
		assertTrue(GanttTimescaleKeys.focusAllowed(sheet, chart, sheet));
		assertFalse(GanttTimescaleKeys.focusAllowed(editor, chart, sheet));
		assertFalse(GanttTimescaleKeys.focusAllowed(new JPanel(), chart, sheet));
		chart.setEnabled(false);
		assertFalse(GanttTimescaleKeys.focusAllowed(chart, chart, sheet));
		assertFalse(GanttTimescaleKeys.focusAllowed(null, chart, sheet));
	}
}
