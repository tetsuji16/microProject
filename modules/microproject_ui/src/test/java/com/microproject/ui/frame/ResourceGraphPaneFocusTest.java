/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Toolkit;
import java.awt.event.MouseEvent;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class ResourceGraphPaneFocusTest {
	@Test
	void followsOnlyItsDocumentAndDetachesWithoutAddingAnEvent() throws Exception {
		AtomicInteger context = new AtomicInteger();
		AtomicInteger sync = new AtomicInteger();
		SwingUtilities.invokeAndWait(() -> {
			JPanel document = new JPanel();
			JPanel graph = new JPanel();
			JPanel sheet = new JPanel();
			JPanel outside = new JPanel();
			document.add(graph);
			document.add(sheet);
			ResourceGraphPaneFocus focus = new ResourceGraphPaneFocus(() -> document, () -> graph,
				context::incrementAndGet, sync::incrementAndGet);
			var before = Toolkit.getDefaultToolkit().getAWTEventListeners().length;
			try {
				focus.track(true);
				focus.track(true);
				assertEquals(before + 1, Toolkit.getDefaultToolkit().getAWTEventListeners().length);
				assertEquals(1, context.get());
				assertTrue(focus.isActive());
				press(outside);
				assertTrue(focus.isActive());
				press(sheet);
				assertFalse(focus.isActive());
				press(graph);
				assertTrue(focus.isActive());
				assertEquals(3, context.get());
				assertEquals(0, sync.get(), "synchronization must wait for the current input dispatch to finish");
			} finally {
				focus.detach();
			}
			assertEquals(before, Toolkit.getDefaultToolkit().getAWTEventListeners().length);
			press(sheet);
			assertEquals(3, context.get());
		});
		SwingUtilities.invokeAndWait(() -> assertEquals(1, sync.get()));
	}

	private static void press(JPanel target) {
		target.dispatchEvent(new MouseEvent(target, MouseEvent.MOUSE_PRESSED, 0L, 0, 0, 0, 1, false));
	}
}
