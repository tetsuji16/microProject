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
}
