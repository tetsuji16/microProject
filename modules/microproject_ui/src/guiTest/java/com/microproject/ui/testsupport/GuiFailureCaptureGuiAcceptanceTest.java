/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Failure screenshots must cover only showing application windows, never the desktop. */
class GuiFailureCaptureGuiAcceptanceTest {
	@TempDir
	Path temp;

	@Test
	void writesOnePngPerShowingWindowWithTheWindowBoundsAndNothingWithoutWindows() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		disposeAllWindows();
		Path none = Files.createDirectories(temp.resolve("none"));
		assertTrue(GuiEnvironmentExtension.captureShowingWindows(none, "empty").isEmpty());
		try (var files = Files.list(none)) {
			assertEquals(0, files.count(), "No window is showing, so no image may be written");
		}
		assertEquals(null, GuiEnvironmentExtension.showingWindowsBounds());

		JFrame[] frames = new JFrame[2];
		try {
			SwingUtilities.invokeAndWait(() -> {
				frames[0] = frame(new Rectangle(60, 60, 220, 140), Color.RED);
				frames[1] = frame(new Rectangle(340, 120, 180, 100), Color.BLUE);
			});
			Robot robot = new GuiRobot();
			robot.waitForIdle();
			Path shown = Files.createDirectories(temp.resolve("shown"));
			List<Path> written = GuiEnvironmentExtension.captureShowingWindows(shown, "failure");
			assertEquals(2, written.size(), "One PNG per showing window");
			try (var files = Files.list(shown)) {
				assertEquals(2, files.count());
			}
			List<Rectangle> expected = List.of(frames[0].getBounds(), frames[1].getBounds());
			for (Path file : written) {
				BufferedImage image = ImageIO.read(file.toFile());
				assertTrue(expected.stream().anyMatch(
					b -> b.width == image.getWidth() && b.height == image.getHeight()),
					file + " must match a window's bounds, was " + image.getWidth() + "x" + image.getHeight());
			}

			Rectangle union = GuiEnvironmentExtension.showingWindowsBounds();
			assertEquals(frames[0].getBounds().union(frames[1].getBounds()), union);
			BufferedImage masked = GuiEnvironmentExtension.captureShowingWindowsOnly(robot, union);
			assertEquals(union.width, masked.getWidth());
			assertEquals(union.height, masked.getHeight());
			// The union's top-right corner lies outside both windows.
			assertEquals(0xffffff, masked.getRGB(union.width - 1, 0) & 0xffffff, "Pixels outside every window are blank");
		} finally {
			disposeAllWindows();
		}
	}

	private static JFrame frame(Rectangle bounds, Color color) {
		JFrame frame = new JFrame();
		frame.setUndecorated(true);
		frame.getContentPane().setBackground(color);
		frame.setBounds(bounds);
		frame.setVisible(true);
		return frame;
	}

	private static void disposeAllWindows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window window : Window.getWindows()) if (window.isShowing()) window.dispose();
		});
	}
}
