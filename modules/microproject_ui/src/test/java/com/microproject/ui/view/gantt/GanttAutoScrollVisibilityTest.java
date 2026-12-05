/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Rectangle;

import org.junit.jupiter.api.Test;

class GanttAutoScrollVisibilityTest {
	private final Rectangle visible = new Rectangle(100, 0, 400, 300);

	@Test
	void barStartingExactlyAtRightEdgeIsNotVisible() {
		assertFalse(Gantt.isAlreadyVisible(visible, 500, 540));
	}

	@Test
	void barEndingExactlyAtLeftEdgeIsNotVisible() {
		assertFalse(Gantt.isAlreadyVisible(visible, 60, 100));
	}

	@Test
	void barInsideVisibleAreaIsVisible() {
		assertTrue(Gantt.isAlreadyVisible(visible, 150, 250));
	}

	@Test
	void barPartlyOverlappingEitherEdgeIsVisible() {
		assertTrue(Gantt.isAlreadyVisible(visible, 50, 150));
		assertTrue(Gantt.isAlreadyVisible(visible, 450, 600));
	}

	@Test
	void barCoveringWholeVisibleAreaIsVisible() {
		assertTrue(Gantt.isAlreadyVisible(visible, 50, 600));
	}

	@Test
	void barFullyOutsideIsNotVisible() {
		assertFalse(Gantt.isAlreadyVisible(visible, 10, 50));
		assertFalse(Gantt.isAlreadyVisible(visible, 600, 700));
	}

	@Test
	void milestoneAtLeftEdgeIsVisible() {
		assertTrue(Gantt.isAlreadyVisible(visible, 100, 100));
	}
}
