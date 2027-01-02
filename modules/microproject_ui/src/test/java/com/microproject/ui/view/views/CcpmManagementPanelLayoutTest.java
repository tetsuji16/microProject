/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.util.Locale;

import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class CcpmManagementPanelLayoutTest {
	private final Locale previous = Locale.getDefault();

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previous);
	}

	@Test
	void germanToolbarButtonsAreNotCutOffWhenTheRowScrolls() throws Exception {
		Locale.setDefault(Locale.GERMANY);
		SwingUtilities.invokeAndWait(() -> {
			var panel = new CcpmManagementPanel(null, null, null, null, null, null, null, null, null, null);
			panel.setSize(600, 1);
			panel.setSize(600, panel.getPreferredSize().height);
			layout(panel);
			var row = find(panel);
			var buttons = (Container) row.getViewport().getView();
			assertTrue(row.getHorizontalScrollBar().isVisible(), "the German toolbar must be wider than the panel");
			assertTrue(row.getViewport().getHeight() >= buttons.getPreferredSize().height,
				"the scroll bar must not cover the buttons");
			var summary = (javax.swing.JComponent) panel.getComponent(0);
			var flow = (java.awt.FlowLayout) buttons.getLayout();
			assertEquals(flow.getHgap(), summary.getInsets().left, "the summary lines up with the first button");
		});
	}

	private static JScrollPane find(Container parent) {
		for (Component child : parent.getComponents())
			if (child instanceof JScrollPane scroll) return scroll;
		throw new AssertionError("no toolbar row");
	}

	private static void layout(Container parent) {
		parent.doLayout();
		for (Component child : parent.getComponents())
			if (child instanceof Container nested) layout(nested);
	}
}
