/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JTextField;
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

	/** The keyboard must not follow a foreign foreground even when the two windows do not overlap. */
	@Test
	void nativeKeyboardGuardAcceptsOwnedInputAndRejectsNonOverlappingForeground() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"), "Win32 foreground ownership.");
		disposeAllWindows();
		var targetBounds = new Rectangle(30, 30, 240, 120);
		var decoyBounds = new Rectangle(340, 30, 240, 120);
		assertTrue(!targetBounds.intersects(decoyBounds));
		JFrame[] target = new JFrame[1];
		JTextField input = new JTextField();
		Process decoy = null;
		try {
			SwingUtilities.invokeAndWait(() -> {
				target[0] = new JFrame("Owned keyboard guard fixture");
				target[0].setUndecorated(true);
				target[0].add(input);
				target[0].setBounds(targetBounds);
				target[0].setVisible(true);
			});
			Robot robot = new GuiRobot();
			clickInside(robot, targetBounds);
			long ownPid = ProcessHandle.current().pid();
			GuiAcceptanceSupport.await(() -> input.isFocusOwner()
				&& GuiDesktopSessionCoordinator.windowsKeyboardForeground().pid() == ownPid, "owned field did not get native and Java keyboard focus");
			robot.keyPress(KeyEvent.VK_A);
			robot.keyRelease(KeyEvent.VK_A);
			GuiAcceptanceSupport.await(() -> "a".equalsIgnoreCase(input.getText()), "owned key must reach the field");

			Path ready = temp.resolve("decoy-ready");
			Path log = temp.resolve("decoy.log");
			String classpath = Path.of(KeyboardDecoy.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
			decoy = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
				"-cp", classpath, KeyboardDecoy.class.getName(), ready.toString()).redirectErrorStream(true)
				.redirectOutput(log.toFile()).start();
			Process child = decoy;
			GuiAcceptanceSupport.await(() -> child.isAlive() && Files.isRegularFile(ready),
				"test-owned decoy window did not become visible");
			// Only this test-owned, spatially separate decoy is clicked. Never send a physical key to it.
			clickInside(new Robot(), decoyBounds);
			GuiAcceptanceSupport.await(() -> GuiDesktopSessionCoordinator.windowsKeyboardForeground().pid() == child.pid(),
				"the non-overlapping test-owned decoy did not get native foreground");
			assertTrue(GuiDesktopSessionCoordinator.windowsKeyboardForeground().hwnd() != 0);
			AtomicInteger sent = new AtomicInteger();
			// Exercise the real monitored keyboard preflight and marker path. This is a
			// deliberately staged contention case, so use a temporary marker rather
			// than stopping the rest of the acceptance run.
			String markerKey = "microproject.gui.contentionMarker";
			String previous = System.getProperty(markerKey);
			Path marker = temp.resolve("expected-keyboard-contention.marker");
			try {
				System.setProperty(markerKey, marker.toString());
				var dispatch = new GuiRobot.KeyboardDispatch(
					GuiDesktopSessionCoordinator::verifyDesktopBeforeRobotKeyPress,
					key -> sent.incrementAndGet(), key -> sent.incrementAndGet());
				var refusal = assertThrows(GuiDesktopSessionCoordinator.DesktopContendedException.class,
					() -> dispatch.press(KeyEvent.VK_B));
				assertTrue(refusal.getMessage().contains("GUI_ENVIRONMENT_CONTENDED"));
				assertTrue(refusal.getMessage().contains("foregroundPid=" + child.pid()));
				String evidence = Files.readString(marker);
				assertTrue(evidence.contains("foregroundPid=" + child.pid()), evidence);
				assertTrue(evidence.contains("hwnd=0x"), evidence);
				assertTrue(evidence.contains("expectedPid=" + ownPid), evidence);
				assertTrue(evidence.contains("key=B"), evidence);
				assertTrue(evidence.contains("javaFocusOwner="), evidence);
			} finally {
				if (previous == null) System.clearProperty(markerKey);
				else System.setProperty(markerKey, previous);
			}
			assertEquals(0, sent.get(), "no keyboard event may be sent to the foreign foreground");
			assertEquals("a", input.getText().toLowerCase(java.util.Locale.ROOT));
		} finally {
			if (decoy != null) {
				decoy.destroy();
				if (!decoy.waitFor(3, TimeUnit.SECONDS)) {
					decoy.destroyForcibly();
					assertTrue(decoy.waitFor(3, TimeUnit.SECONDS), "test-owned decoy did not exit");
				}
			}
			disposeAllWindows();
		}
	}

	private static void clickInside(Robot robot, Rectangle bounds) {
		robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	/** Only the owned fixture process; no system program or user window is activated. */
	public static final class KeyboardDecoy {
		public static void main(String[] args) throws Exception {
			SwingUtilities.invokeAndWait(() -> {
				JFrame frame = new JFrame("Foreign keyboard guard fixture");
				frame.setUndecorated(true);
				frame.add(new JTextField());
				frame.setBounds(340, 30, 240, 120);
				frame.setVisible(true);
			});
			Files.createFile(Path.of(args[0]));
			new java.util.concurrent.CountDownLatch(1).await();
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
