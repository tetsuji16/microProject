/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.WindowEvent;

import javax.swing.JFrame;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class WindowBoundsSupportTest {
	@Test
	void movesWindowInsideUsableAreaWithoutResizingIt() {
		Rectangle original = new Rectangle(87, 87, 900, 650);

		Rectangle fitted = WindowBoundsSupport.fittedBounds(original, new Rectangle(0, 0, 1280, 672));

		assertEquals(new Rectangle(87, 22, 900, 650), fitted);
		assertEquals(new Rectangle(87, 87, 900, 650), original, "bounds calculation must not mutate the caller's rectangle");
	}

	@Test
	void shrinksOversizedWindowAndKeepsItWithinOffsetMonitorWorkArea() {
		Rectangle fitted = WindowBoundsSupport.fittedBounds(
			new Rectangle(500, 600, 1200, 900), new Rectangle(1920, 40, 1280, 680));

		assertEquals(new Rectangle(1920, 40, 1200, 680), fitted);
	}

	@Test
	void lowersTheMinimumSizeOnlyWhereTheScreenIsSmaller() {
		Dimension minimum = new Dimension(640, 340);

		assertEquals(new Dimension(600, 340), WindowBoundsSupport.fittedMinimum(minimum, new Rectangle(0, 0, 600, 700)));
		assertEquals(new Dimension(640, 300), WindowBoundsSupport.fittedMinimum(minimum, new Rectangle(0, 0, 900, 300)));
		assertEquals(minimum, WindowBoundsSupport.fittedMinimum(minimum, new Rectangle(0, 0, 900, 700)));
	}

	@Test
	void leavesWindowAloneWhenAlreadyInsideUsableArea() {
		Rectangle original = new Rectangle(240, 60, 900, 650);

		assertEquals(original, WindowBoundsSupport.fittedBounds(original, new Rectangle(0, 0, 1280, 720)));
	}

	@Test
	void restoreTransitionCannotReplaceLastNormalBoundsWithMaximizedGeometry() {
		Rectangle normal = new Rectangle(120, 90, 900, 650);
		Rectangle maximized = new Rectangle(0, 0, 1280, 720);
		WindowBoundsSupport.NormalBoundsSnapshot snapshot =
			new WindowBoundsSupport.NormalBoundsSnapshot(normal, false);

		snapshot.stateChanged(true, maximized);
		snapshot.geometryChanged(true, maximized);
		snapshot.stateChanged(false, maximized);
		snapshot.geometryChanged(false, maximized);

		assertEquals(normal, snapshot.settled(false, maximized));
	}

	@Test
	void normalBoundsCanChangeAfterRestoreHasSettled() {
		Rectangle normal = new Rectangle(120, 90, 900, 650);
		Rectangle restored = new Rectangle(130, 100, 910, 660);
		Rectangle maximized = new Rectangle(0, 0, 1280, 720);
		WindowBoundsSupport.NormalBoundsSnapshot snapshot =
			new WindowBoundsSupport.NormalBoundsSnapshot(normal, false);

		snapshot.stateChanged(true, maximized);
		snapshot.stateChanged(false, maximized);
		assertEquals(normal, snapshot.settled(false, maximized));
		snapshot.geometryChanged(false, restored);

		assertEquals(null, snapshot.settled(false, restored));
		snapshot.stateChanged(true, maximized);
		snapshot.stateChanged(false, maximized);
		assertEquals(restored, snapshot.settled(false, maximized));
	}

	@Test
	void nativeRestoreReceiptLetsAnImmediateOrdinaryResizeBecomeTheNewNormalBounds() {
		Rectangle normal = new Rectangle(8, 8, 1200, 700);
		Rectangle wide = new Rectangle(-8, -8, 1936, 1048);
		Rectangle narrow = new Rectangle(8, 8, 640, 700);
		var snapshot = new WindowBoundsSupport.NormalBoundsSnapshot(normal, false);
		snapshot.stateChanged(true, wide);
		snapshot.geometryChanged(true, wide);
		snapshot.stateChanged(false, wide);
		snapshot.geometryChanged(false, normal); // actual native restore receipt
		snapshot.geometryChanged(false, narrow); // ordinary next resize before the settle timer
		assertNull(snapshot.settled(false, narrow), "settling must not overwrite the new restored width");
		snapshot.stateChanged(true, wide);
		snapshot.geometryChanged(true, wide);
		snapshot.stateChanged(false, wide);
		assertEquals(narrow, snapshot.settled(false, wide), "next maximize/restore must remember the new width");
	}

	@Test
	void lateDuplicateMaximizedGeometryDoesNotReplaceTheNewNormalResize() {
		Rectangle normal = new Rectangle(8, 8, 1200, 700);
		Rectangle wide = new Rectangle(-8, -8, 1936, 1048);
		Rectangle narrow = new Rectangle(8, 8, 640, 700);
		var snapshot = new WindowBoundsSupport.NormalBoundsSnapshot(normal, false);
		snapshot.stateChanged(true, wide);
		snapshot.geometryChanged(true, wide);
		snapshot.stateChanged(false, wide);
		snapshot.geometryChanged(false, normal);
		snapshot.geometryChanged(false, narrow);
		snapshot.geometryChanged(false, wide); // stale maximized bounds, not an ordinary resize
		assertEquals(narrow, snapshot.settled(false, wide), "a late old maximized rectangle must not discard the new normal target");
	}

	@Test
	void restoreStateEventCanAcknowledgeTheActualNormalTargetBeforeComponentEvents() {
		Rectangle normal = new Rectangle(8, 8, 1200, 700);
		Rectangle wide = new Rectangle(-8, -8, 1936, 1048);
		Rectangle narrow = new Rectangle(8, 8, 640, 700);
		var snapshot = new WindowBoundsSupport.NormalBoundsSnapshot(normal, false);
		snapshot.stateChanged(true, normal); // native state before native geometry
		snapshot.geometryChanged(true, wide);
		snapshot.stateChanged(false, normal); // state callback already observes restored bounds
		snapshot.geometryChanged(false, narrow);
		assertNull(snapshot.settled(false, narrow));
		snapshot.stateChanged(true, wide);
		snapshot.stateChanged(false, wide);
		assertEquals(narrow, snapshot.settled(false, wide));
	}

	@Test
	void componentRestoreReceiptBeforeStateEventAlsoRetainsTheNextResize() {
		Rectangle normal = new Rectangle(8, 8, 1200, 700);
		Rectangle wide = new Rectangle(-8, -8, 1936, 1048);
		Rectangle narrow = new Rectangle(8, 8, 640, 700);
		var snapshot = new WindowBoundsSupport.NormalBoundsSnapshot(normal, false);
		snapshot.geometryChanged(true, wide);
		snapshot.geometryChanged(false, normal);
		snapshot.geometryChanged(false, narrow);
		snapshot.stateChanged(false, narrow);
		assertNull(snapshot.settled(false, narrow));
	}

	@Test
	void explicitArrangementAfterRestoreReceiptStillOwnsItsRequestedTarget() {
		Rectangle normal = new Rectangle(8, 8, 1200, 700);
		Rectangle wide = new Rectangle(-8, -8, 1936, 1048);
		Rectangle tiled = new Rectangle(0, 0, 512, 360);
		var snapshot = new WindowBoundsSupport.NormalBoundsSnapshot(normal, false);
		snapshot.stateChanged(true, wide);
		snapshot.stateChanged(false, normal);
		snapshot.arrangementRequested(tiled, false);
		snapshot.geometryChanged(false, normal);
		assertEquals(tiled, snapshot.settled(false, normal));
	}

	@Test
	void explicitArrangementReplacesThePendingNativeRestoreTarget() {
		var snapshot = new WindowBoundsSupport.NormalBoundsSnapshot(new Rectangle(100, 100, 800, 600), false);
		snapshot.stateChanged(true, new Rectangle(0, 0, 1280, 720));
		snapshot.stateChanged(false, new Rectangle(0, 0, 1280, 720));
		var tiled = new Rectangle(0, 0, 512, 360);
		snapshot.arrangementRequested(tiled, true);
		snapshot.geometryChanged(false, new Rectangle(100, 100, 800, 600));
		assertEquals(tiled, snapshot.settled(false, new Rectangle(100, 100, 800, 600)));
	}

	@Test
	void compactArrangementRegainsOrdinaryMinimumOnlyWhereTheNormalWindowFits() {
		Dimension original = new Dimension(640, 340), compact = new Dimension(512, 288);
		assertEquals(compact, WindowBoundsSupport.restoredMinimum(compact, original, new Rectangle(0, 0, 512, 288)));
		Dimension widthRecovered = new Dimension(640, 288);
		assertEquals(widthRecovered, WindowBoundsSupport.restoredMinimum(compact, original, new Rectangle(0, 0, 640, 288)));
		assertEquals(original, WindowBoundsSupport.restoredMinimum(widthRecovered, original, new Rectangle(0, 0, 640, 340)));
	}

	@Test
	void windowClosedDetachesGuardListeners() {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		JFrame frame = new JFrame();
		try {
			int components = frame.getComponentListeners().length;
			int windows = frame.getWindowListeners().length;
			int states = frame.getWindowStateListeners().length;

			WindowBoundsSupport.installResizeGuard(frame);
			frame.setFocusableWindowState(false);
			WindowBoundsSupport.arrangeWindow(frame, new Rectangle(0, 0, 640, 340), true);
			assertEquals(false, frame.getFocusableWindowState(), "an already non-focusable window must remain so");
			assertEquals(components + 1, frame.getComponentListeners().length);
			assertTrue(frame.getWindowListeners().length > windows);
			assertTrue(frame.getWindowStateListeners().length > states);

			frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSED));

			assertEquals(components, frame.getComponentListeners().length);
			assertEquals(windows, frame.getWindowListeners().length);
			assertEquals(states, frame.getWindowStateListeners().length);
			assertEquals(false, frame.getFocusableWindowState(), "guard cleanup cannot change a user-owned focusability policy");
		} finally {
			frame.dispose();
		}
	}
}
