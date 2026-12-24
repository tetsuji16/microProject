/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;

/** The main window cannot get smaller than the size at which it is still usable (#3132). */
class MainWindowMinimumSizeGuiAcceptanceTest {
	private MainRibbonFrame window;

	@AfterEach
	void closeWindow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (window != null) window.dispose();
		});
	}

	@Test
	void neitherASmallSizeNorTheMouseMakesTheWindowSmallerThanTheMinimum() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Dimension minimum = MainRibbonFrame.MINIMUM_SIZE;
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("Minimum size", null);
			// A size smaller than the minimum opens at the minimum.
			window.setBounds(60, 60, 300, 200);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(window::isShowing, "the window did not open");
		assertEquals(minimum, size());

		SwingUtilities.invokeAndWait(() -> window.setSize(minimum.width + 100, minimum.height + 100));
		Robot robot = new GuiRobot();
		robot.setAutoDelay(40);
		robot.waitForIdle();
		Rectangle before = bounds();
		assertEquals(new Dimension(minimum.width + 100, minimum.height + 100), before.getSize());
		// Four pixels from both edges is inside the resize border on both axes, so the corner is grabbed.
		drag(robot, new Point(before.x + before.width - 4, before.y + before.height - 4), -300, -300);
		GuiAcceptanceSupport.await(() -> !window.getSize().equals(before.getSize()), "the mouse did not resize the window");
		robot.waitForIdle();
		Dimension after = size();
		// The native size is rounded at a fractional display scale.
		assertTrue(Math.abs(after.width - minimum.width) <= 1 && Math.abs(after.height - minimum.height) <= 1,
			"the mouse resized the window to " + after);
	}

	private static void drag(Robot robot, Point from, int dx, int dy) {
		robot.mouseMove(from.x, from.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		for (int step = 1; step <= 10; step++) robot.mouseMove(from.x + dx * step / 10, from.y + dy * step / 10);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private Dimension size() throws Exception {
		return bounds().getSize();
	}

	private Rectangle bounds() throws Exception {
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> bounds[0] = window.getBounds());
		return bounds[0];
	}
}
