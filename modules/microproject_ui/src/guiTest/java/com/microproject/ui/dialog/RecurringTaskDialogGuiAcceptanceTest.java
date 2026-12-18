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
		AbstractButton cancel = cancelButton(dialog);
		AtomicBoolean cancelPressed = new AtomicBoolean();
		cancel.addActionListener(event -> cancelPressed.set(true));
		SwingUtilities.invokeAndWait(() -> {
			dialog.toFront();
			cancel.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(cancel::isFocusOwner, "Cancel did not take keyboard focus");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		robot.keyPress(java.awt.event.KeyEvent.VK_ENTER);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ENTER);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Enter on focused Cancel did not close the dialog");
		assertTrue(cancelPressed.get(), "Enter on the focused Cancel button must press Cancel, not the default OK");
		assertTrue(dialog.getDialogResult() != javax.swing.JOptionPane.OK_OPTION, "the dialog must not report OK");
	}

	@Test
	void entersIntervalUsingTheDialogAndCreatesTheSpacedSpec() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		SwingUtilities.invokeAndWait(() -> {
			dialog = RecurringTaskDialog.getInstance(null);
			dialog.setAlwaysOnTop(true);
			SwingUtilities.invokeLater(dialog::doModal);
		});
		GuiAcceptanceSupport.await(() -> dialog != null && dialog.isShowing(), "dialog not visible");
		javax.swing.JTextField interval = onEdt(() ->
			(javax.swing.JTextField) findNamed(dialog, "recurringInterval"));
		var name = onEdt(() -> (javax.swing.JTextField) findNamed(dialog, "recurringName"));
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		click(robot, name);
		robot.keyPress(java.awt.event.KeyEvent.VK_R);
		robot.keyRelease(java.awt.event.KeyEvent.VK_R);
		click(robot, interval);
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_3);
		robot.keyRelease(java.awt.event.KeyEvent.VK_3);
		click(robot, onEdt(() -> findButton(dialog, Messages.getString("RecurringTaskDialog.Create"))));
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Create did not accept the form");
		org.junit.jupiter.api.Assertions.assertEquals(3, dialog.getSpec().getInterval());
	}

	private static <T> T onEdt(java.util.concurrent.Callable<T> action) throws Exception {
		var task = new java.util.concurrent.FutureTask<>(action);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}

	private static java.awt.Component findNamed(java.awt.Container root, String name) {
		for (var child : root.getComponents()) {
			if (name.equals(child.getName())) return child;
			if (child instanceof java.awt.Container container) {
				var result = findNamed(container, name);
				if (result != null) return result;
			}
		}
		return null;
	}

	private static void click(Robot robot, java.awt.Component component) throws Exception {
		Rectangle bounds = onEdt(() -> new Rectangle(component.getLocationOnScreen(), component.getSize()));
		robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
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
