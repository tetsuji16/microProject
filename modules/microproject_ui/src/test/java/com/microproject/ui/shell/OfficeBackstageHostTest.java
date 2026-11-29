/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Point;

import javax.swing.JButton;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

class OfficeBackstageHostTest {

	@Test
	void backstageOverlayCapturesPointerEventsAboveTheRibbon() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JRootPane rootPane = new JRootPane();
			JLayeredPane layers = rootPane.getLayeredPane();
			layers.setSize(800, 600);
			JPanel header = new JPanel();
			header.setSize(800, 30);
			JButton ribbonGroup = new JButton("Schedule");
			ribbonGroup.setToolTipText("Show commands in Schedule");
			ribbonGroup.setBounds(400, 100, 120, 40);
			layers.add(ribbonGroup, JLayeredPane.DEFAULT_LAYER);

			OfficeBackstageHost host = new OfficeBackstageHost(rootPane, header);
			JPanel backstage = new JPanel(null);
			host.show(backstage, () -> { });

			Point overRibbon = new Point(450, 120);
			Component overlay = topmostMouseTarget(layers, overRibbon);
			assertNotNull(overlay, "an overlay component must receive the pointer events");
			assertEquals("officeBackstageOverlay", overlay.getName(),
				"pointer events over Backstage must not reach the ribbon underneath");

			host.hide();
			assertEquals(ribbonGroup, topmostMouseTarget(layers, overRibbon));
		});
	}

	/** Mirrors Swing's lightweight dispatch: the frontmost child that listens for mouse events wins. */
	private static Component topmostMouseTarget(JLayeredPane layers, Point point) {
		for (Component child : layers.getComponents()) {
			if (!child.isVisible() || !child.getBounds().contains(point)) continue;
			if (child.getMouseListeners().length > 0 && child.getMouseMotionListeners().length > 0) return child;
		}
		return null;
	}
}
