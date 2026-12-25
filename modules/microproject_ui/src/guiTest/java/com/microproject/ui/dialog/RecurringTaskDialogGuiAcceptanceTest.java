/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.AbstractButton;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.i18n.Messages;

/** Robot coverage for the recurring-task form's scrollable layout and Cancel route. */
class RecurringTaskDialogGuiAcceptanceTest {
	private RecurringTaskDialog dialog;

	@AfterEach
	void closeDialog() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (dialog != null)
				dialog.dispose();
		});
	}

	@Test
	void robotRecurringTaskFormKeepsContentReachableAndCancelCloses() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		SwingUtilities.invokeAndWait(() -> {
			dialog = RecurringTaskDialog.getInstance(null);
			dialog.setAlwaysOnTop(true);
			SwingUtilities.invokeLater(dialog::doModal);
		});
		GuiAcceptanceSupport.await(() -> dialog != null && dialog.isShowing(),
				"recurring-task dialog did not become visible");
		SwingUtilities.invokeAndWait(() -> {
			dialog.toFront();
			dialog.requestFocusInWindow();
			dialog.setAlwaysOnTop(true);
		});
		assertTrue(findScrollPane(dialog) != null, "recurring-task form must use a scrollable content viewport");
		assertTrue(dialog.getButtonPanel().getHeight() > 0, "recurring-task buttons must remain laid out");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		Rectangle dialogBounds = new Rectangle(dialog.getLocationOnScreen(), dialog.getSize());
		robot.mouseMove(dialogBounds.x + Math.min(40, dialogBounds.width / 2), dialogBounds.y + 12);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		AbstractButton cancel = cancelButton(dialog);
		AtomicBoolean clicked = new AtomicBoolean();
		cancel.addActionListener(event -> clicked.set(true));
		Rectangle bounds = new Rectangle(cancel.getLocationOnScreen(), cancel.getSize());
		robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		robot.delay(150);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(),
			"Cancel did not close recurring-task dialog; actionEvent=" + clicked.get() + " bounds=" + bounds);
	}

	/** Windows/Office rule: Enter on the focused Cancel button cancels instead of running the default OK. */
	@Test
	void robotEnterOnFocusedCancelPressesCancelNotOk() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		SwingUtilities.invokeAndWait(() -> {
			dialog = RecurringTaskDialog.getInstance(null);
			dialog.setAlwaysOnTop(true);
			SwingUtilities.invokeLater(dialog::doModal);
		});
		GuiAcceptanceSupport.await(() -> dialog != null && dialog.isShowing(),
				"recurring-task dialog did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(dialog, dialog.getContentPane(), robot, true,
			"Recurring Task Cancel keyboard fixture");
		AbstractButton cancel = cancelButton(dialog);
		AtomicBoolean cancelPressed = new AtomicBoolean();
		SwingUtilities.invokeAndWait(() -> {
			cancel.addActionListener(event -> cancelPressed.set(true));
			cancel.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(cancel::isFocusOwner, "Cancel did not take keyboard focus");
		robot.keyPress(java.awt.event.KeyEvent.VK_ENTER);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ENTER);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Enter on focused Cancel did not close the dialog");
		assertTrue(cancelPressed.get(), "Enter on the focused Cancel button must press Cancel, not the default OK");
		assertTrue(dialog.getDialogResult() != javax.swing.JOptionPane.OK_OPTION, "the dialog must not report OK");
	}

	/** #2687: the form offers the project calendar (default) first, labelled, and keeps it reachable. */
	@Test
	void calendarChoiceIsShownWithTheProjectCalendarAsDefault() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		SwingUtilities.invokeAndWait(() -> {
			dialog = RecurringTaskDialog.getInstance(null);
			dialog.setAlwaysOnTop(true);
			SwingUtilities.invokeLater(dialog::doModal);
		});
		GuiAcceptanceSupport.await(() -> dialog != null && dialog.isShowing(),
				"recurring-task dialog did not become visible");
		javax.swing.JComboBox<?>[] found = new javax.swing.JComboBox<?>[1];
		String defaultLabel = Messages.getString("RecurringTaskDialog.CalendarDefault");
		SwingUtilities.invokeAndWait(() -> found[0] = findCombo(dialog, defaultLabel));
		assertTrue(found[0] != null, "calendar combo with the default entry not found: " + defaultLabel);
		assertTrue(found[0].isShowing() && found[0].getHeight() > 0, "calendar combo must be laid out");
		assertTrue(defaultLabel.equals(String.valueOf(found[0].getSelectedItem())), "project calendar is the default choice");
	}

	private static javax.swing.JComboBox<?> findCombo(java.awt.Container root, String firstItem) {
		for (java.awt.Component child : root.getComponents()) {
			if (child instanceof javax.swing.JComboBox<?> combo && combo.getItemCount() > 0
					&& firstItem.equals(String.valueOf(combo.getItemAt(0))))
				return combo;
			if (child instanceof java.awt.Container container) {
				javax.swing.JComboBox<?> combo = findCombo(container, firstItem);
				if (combo != null)
					return combo;
			}
		}
		return null;
	}

	private static JScrollPane findScrollPane(java.awt.Container root) {
		for (java.awt.Component child : root.getComponents()) {
			if (child instanceof JScrollPane pane)
				return pane;
			if (child instanceof java.awt.Container container) {
				JScrollPane pane = findScrollPane(container);
				if (pane != null)
					return pane;
			}
		}
		return null;
	}

	private static AbstractButton cancelButton(RecurringTaskDialog value) throws Exception {
		AbstractButton[] result = new AbstractButton[1];
		String text = Messages.getString("ButtonText.Cancel");
		SwingUtilities.invokeAndWait(() -> result[0] = findButton(value, text));
		if (result[0] == null)
			throw new AssertionError("Cancel button not found: " + text);
		return result[0];
	}

	private static AbstractButton findButton(java.awt.Container root, String text) {
		for (java.awt.Component child : root.getComponents()) {
			if (child instanceof AbstractButton button && text.equals(button.getText()) && button.isShowing())
				return button;
			if (child instanceof java.awt.Container container) {
				AbstractButton button = findButton(container, text);
				if (button != null)
					return button;
			}
		}
		return null;
	}
}
