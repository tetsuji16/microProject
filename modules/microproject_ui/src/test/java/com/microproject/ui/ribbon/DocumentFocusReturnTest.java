/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

class DocumentFocusReturnTest {
	/** A title bar button must not count as the place the user was working in (#3234). */
	@Test
	void aButtonOfTheTitleBarIsNotPartOfTheDocument() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JPanel chrome = new JPanel();
			chrome.putClientProperty(ModernRibbonPanel.WINDOW_CHROME_PROPERTY, Boolean.TRUE);
			JButton undo = new JButton();
			chrome.add(undo);
			assertTrue(DocumentFocusReturn.isRibbonOrBareWindow(undo));
			JButton inDocument = new JButton();
			new JPanel().add(inDocument);
			assertFalse(DocumentFocusReturn.isRibbonOrBareWindow(inDocument));
		});
	}
}
