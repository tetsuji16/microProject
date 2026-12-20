/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.MouseEvent;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

/** A click on the control that opened a ribbon popup closes it instead of reopening it. */
class RibbonPopupReopenGuardTest {

	@Test
	void theClickWhosePressClosedThePopupDoesNotReopenIt() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JButton invoker = new JButton();
			RibbonPopupReopenGuard guard = RibbonPopupReopenGuard.install(invoker, new JPopupMenu());
			MouseEvent press = press(invoker, 1000L);

			guard.popupClosedDuring(press);
			guard.mousePressed(press);
			assertFalse(guard.allowsOpen(), "the press that closed the popup must not reopen it");
		});
	}

	@Test
	void thePressOnAnArrowChildCountsAsAPressOnTheInvoker() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JButton invoker = new JButton();
			JButton arrow = new JButton();
			invoker.add(arrow);
			RibbonPopupReopenGuard guard = RibbonPopupReopenGuard.install(invoker, new JPopupMenu());
			MouseEvent press = press(arrow, 1000L);

			guard.popupClosedDuring(press);
			guard.mousePressed(press(invoker, 1000L));
			assertFalse(guard.allowsOpen());
		});
	}

	@Test
	void aLaterPressOpensThePopupAgain() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JButton invoker = new JButton();
			RibbonPopupReopenGuard guard = RibbonPopupReopenGuard.install(invoker, new JPopupMenu());
			guard.popupClosedDuring(press(invoker, 1000L));
			guard.mousePressed(press(invoker, 1000L));
			assertFalse(guard.allowsOpen());

			guard.mousePressed(press(invoker, 2000L));
			assertTrue(guard.allowsOpen());
		});
	}

	@Test
	void closingByAPressElsewhereDoesNotBlockTheNextClick() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JButton invoker = new JButton();
			RibbonPopupReopenGuard guard = RibbonPopupReopenGuard.install(invoker, new JPopupMenu());
			guard.popupClosedDuring(press(new JPanel(), 1000L));
			guard.mousePressed(press(invoker, 1000L));
			assertTrue(guard.allowsOpen());
		});
	}

	@Test
	void theSuppressionEndsAfterTheReleaseSoKeyboardActivationOpens() throws Exception {
		RibbonPopupReopenGuard[] guard = new RibbonPopupReopenGuard[1];
		SwingUtilities.invokeAndWait(() -> {
			JButton invoker = new JButton();
			guard[0] = RibbonPopupReopenGuard.install(invoker, new JPopupMenu());
			guard[0].popupClosedDuring(press(invoker, 1000L));
			guard[0].mousePressed(press(invoker, 1000L));
			guard[0].mouseReleased(new MouseEvent(invoker, MouseEvent.MOUSE_RELEASED, 1001L, 0, 1, 1, 1, false,
				MouseEvent.BUTTON1));
			assertFalse(guard[0].allowsOpen(), "the click of this release is still suppressed");
		});
		SwingUtilities.invokeAndWait(() -> assertTrue(guard[0].allowsOpen()));
	}

	private static MouseEvent press(java.awt.Component source, long when) {
		return new MouseEvent(source, MouseEvent.MOUSE_PRESSED, when, 0, 1, 1, 1, false, MouseEvent.BUTTON1);
	}
}
