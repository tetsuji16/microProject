/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Rectangle;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.views.RowHeights;

class GanttRendererVisibilityTest {
	@Test
	void clipsAreBoundedToVisibleRowsBeforeCreatingAnIterator() {
		assertEquals(0, GanttRenderer.clampVisibleRow(-1, 10));
		assertEquals(2, GanttRenderer.clampVisibleRow(2, 10));
		assertEquals(10, GanttRenderer.clampVisibleRow(15, 10));
		assertEquals(0, GanttRenderer.clampVisibleRow(-3, 0));
	}


	@Test
	void skipsDependencyWhoseEndpointRowsAreOutsideThePaintClip() {
		Rectangle clip = new Rectangle(0, 100, 800, 120);

		assertFalse(GanttRenderer.isDependencyPotentiallyVisible(0, 1, 24, clip));
		assertTrue(GanttRenderer.isDependencyPotentiallyVisible(5, 7, 24, clip));
	}

	@Test
	void keepsLinksThatTouchTheExpandedClipBoundary() {
		Rectangle clip = new Rectangle(0, 100, 800, 120);

		assertTrue(GanttRenderer.isDependencyPotentiallyVisible(3, 3, 24, clip));
		assertTrue(GanttRenderer.isDependencyPotentiallyVisible(9, 9, 24, clip));
	}

	@Test
	void restoreClipResetsAnUnclippedGraphicsSoLaterAnnotationsAreNotNarrowed() {
		java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(100, 100, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g2 = image.createGraphics();
		try {
			assertEquals(null, g2.getClip());
			java.awt.Shape saved = g2.getClip();
			g2.clipRect(10, 10, 20, 20);
			GanttRenderer.restoreClip(g2, saved);
			assertEquals(null, g2.getClip());

			g2.clipRect(0, 0, 50, 50);
			saved = g2.getClip();
			g2.clipRect(10, 10, 20, 20);
			GanttRenderer.restoreClip(g2, saved);
			assertEquals(new Rectangle(0, 0, 50, 50), g2.getClipBounds());
		} finally {
			g2.dispose();
		}
	}

	@Test
	void progressLineEndUsesTheLastIncludedRowHeightNotTheTrailingRow() {
		RowHeights heights = new RowHeights(24, 5);
		heights.setRowHeight(4, 100);
		double lastY = heights.yOf(2) + 12;

		assertEquals(lastY + 12, GanttRenderer.progressLineEndY(heights, 2, lastY), 0.0001);
	}

	@Test
	void endRowIncludesPartialBottomRowForScreenAndOutputPaths() {
		RowHeights heights = new RowHeights(24, 10);
		// maxY = 60 lies inside row 2 (48..72); that row must be painted, so end is 3.
		assertEquals(3, GanttRenderer.endRowExclusive(heights, 60));
		heights.setRowHeight(0, 100);
		assertEquals(1, GanttRenderer.endRowExclusive(heights, 99));
		assertEquals(2, GanttRenderer.endRowExclusive(heights, 110));
	}

	@Test
	void usesCumulativeRowHeightsWhenRowsHaveOverrides() {
		RowHeights heights = new RowHeights(24, 20);
		heights.setRowHeight(0, 240);
		heights.setRowHeight(1, 240);
		// Rows 5..6 start at y = 480 + 3 * 24 = 552, inside this clip.
		Rectangle clip = new Rectangle(0, 560, 800, 100);

		assertFalse(GanttRenderer.isDependencyPotentiallyVisible(5, 6, 24, clip));
		assertTrue(GanttRenderer.isDependencyPotentiallyVisible(5, 6, heights, clip));
		assertFalse(GanttRenderer.isDependencyPotentiallyVisible(0, 0, heights, new Rectangle(0, 900, 800, 100)));
	}

	@Test
	void rowHeightsOverloadMatchesDefaultHeightBehaviourWithoutOverrides() {
		RowHeights heights = new RowHeights(24, 20);
		Rectangle clip = new Rectangle(0, 100, 800, 120);

		assertFalse(GanttRenderer.isDependencyPotentiallyVisible(0, 1, heights, clip));
		assertTrue(GanttRenderer.isDependencyPotentiallyVisible(5, 7, heights, clip));
		assertTrue(GanttRenderer.isDependencyPotentiallyVisible(30, 30, heights, new Rectangle(0, 700, 800, 100)));
	}
}
