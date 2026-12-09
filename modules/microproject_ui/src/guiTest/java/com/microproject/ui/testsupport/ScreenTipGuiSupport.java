/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import javax.swing.JComponent;
import javax.swing.JToolTip;
import javax.swing.SwingUtilities;

import com.microproject.model.task.Task;

/** Shared physical-pointer and visible ScreenTip assertions for Calendar and Gantt. */
public final class ScreenTipGuiSupport {
	private ScreenTipGuiSupport() { }

	public static void hover(Robot robot, Window window, JComponent target, Point inside, String expected)
			throws Exception {
		Point outside = onEdt(() -> {
			Point screen = window.getLocationOnScreen();
			// Leave the chart/canvas before entering the next bar segment, so a previous
			// popup cannot satisfy the next physical-hover assertion.
			screen.translate(window.getWidth() / 2, 5);
			return screen;
		});
		Point screen = onEdt(() -> {
			Point point = new Point(inside);
			SwingUtilities.convertPointToScreen(point, target);
			return point;
		});
		robot.mouseMove(outside.x, outside.y);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !visibleTip(target, null)),
			"the previous ScreenTip must disappear before testing " + inside);
		robot.mouseMove(screen.x, screen.y);
		GuiAcceptanceSupport.await(() -> onEdt(() -> visibleTip(target, expected)),
			"physical hover at " + inside + " must show " + expected);
	}

	public static void assertProjectDatesOnly(Task task, String tooltip) {
		DateFormat dates = DateFormat.getDateInstance(DateFormat.SHORT, Locale.getDefault());
		dates.setTimeZone(TimeZone.getTimeZone("GMT"));
		String expected = "<br>" + dates.format(new Date(task.getStart())) + " → "
			+ dates.format(new Date(task.getEnd())) + "<br>";
		assertTrue(tooltip.contains(expected), () -> "expected the two project-calendar dates without times: "
			+ expected + ", actual " + tooltip);
	}

	private static boolean visibleTip(JComponent target, String expected) {
		for (Window window : Window.getWindows())
			if (window.isVisible() && containsTooltip(window, target, expected)) return true;
		return false;
	}

	private static boolean containsTooltip(Component child, JComponent target, String expected) {
		if (child instanceof JToolTip tooltip && tooltip.isShowing() && tooltip.getComponent() == target
			&& tooltip.getTipText() != null && (expected == null || tooltip.getTipText().contains(expected)))
			return true;
		if (child instanceof Container container)
			for (Component nested : container.getComponents())
				if (containsTooltip(nested, target, expected)) return true;
		return false;
	}
}
