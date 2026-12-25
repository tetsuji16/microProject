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

	/** A real physical caption click, not sending Alt, must establish rendered window readiness. */
	@Test
	void windowActivationUsesCaptionClickWithoutSendingKeys() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		disposeAllWindows();
		JFrame[] windows = new JFrame[2];
		JTextField[] target = new JTextField[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				target[0] = new JTextField("Owned activation fixture");
				windows[0] = captionFrame(new Rectangle(40, 40, 280, 170), target[0]);
				windows[1] = captionFrame(new Rectangle(370, 40, 250, 170), new JTextField("Previously active window"));
			});
			CaptionOnlyRobot noKeyboard = new CaptionOnlyRobot();
			clickInside(new GuiRobot(), windows[1].getBounds());
			GuiAcceptanceSupport.await(() -> windows[1].isFocused(), "fixture must start at the other window");
			GuiAcceptanceSupport.activateAndAwaitRenderedWindow(windows[0], target[0], noKeyboard, true,
				"Owned caption activation");
			assertTrue(windows[0].isFocused(), "the intended window must own Java focus");
			assertCaptionGesture(noKeyboard, windows[0]);
			assertEquals("Owned activation fixture", target[0].getText(), "activation must not edit content");
		} finally {
			disposeAllWindows();
		}
	}

	private static final class CaptionOnlyRobot extends Robot {
		final java.util.List<java.awt.Point> moves = new java.util.ArrayList<>();
		final java.util.List<Integer> presses = new java.util.ArrayList<>(), releases = new java.util.ArrayList<>();
		CaptionOnlyRobot() throws java.awt.AWTException { super(); }
		@Override public synchronized void keyPress(int code) {
			throw new AssertionError("Activation must not send a key: " + KeyEvent.getKeyText(code));
		}
		@Override public synchronized void keyRelease(int code) {
			throw new AssertionError("Activation must not release a key: " + KeyEvent.getKeyText(code));
		}
		@Override public void mouseMove(int x, int y) {
			moves.add(new java.awt.Point(x, y));
			super.mouseMove(x, y);
		}
		@Override public void mousePress(int buttons) {
			presses.add(buttons);
			super.mousePress(buttons);
		}
		@Override public void mouseRelease(int buttons) {
			releases.add(buttons);
			super.mouseRelease(buttons);
		}
	}

	private static void assertCaptionGesture(CaptionOnlyRobot robot, Window target) throws Exception {
		java.awt.Point[] expected = new java.awt.Point[1];
		SwingUtilities.invokeAndWait(() -> expected[0] = GuiAcceptanceSupport.captionActivationPoint(target));
		assertEquals(List.of(expected[0]), robot.moves, "one semantic caption pointer move");
		assertEquals(List.of(InputEvent.BUTTON1_DOWN_MASK), robot.presses, "one physical left press");
		assertEquals(List.of(InputEvent.BUTTON1_DOWN_MASK), robot.releases, "one physical left release");
	}

	private static JFrame captionFrame(Rectangle bounds, JTextField input) {
		JFrame frame = new JFrame("Caption activation fixture");
		frame.setUndecorated(true);
		var caption = new javax.swing.JPanel();
		caption.setPreferredSize(new java.awt.Dimension(1, 32));
		caption.setBackground(Color.BLUE);
		caption.setFocusable(false);
		caption.putClientProperty("JComponent.titleBarCaption", true);
		frame.add(caption, java.awt.BorderLayout.NORTH);
		frame.add(input, java.awt.BorderLayout.CENTER);
		frame.setBounds(bounds);
		frame.setVisible(true);
		return frame;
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
		JTextField[] input = new JTextField[1];
		Process decoy = null;
		try {
			SwingUtilities.invokeAndWait(() -> {
				input[0] = new JTextField();
				target[0] = captionFrame(targetBounds, input[0]);
			});
			Robot robot = new GuiRobot();
			clickInside(robot, targetBounds);
			long ownPid = ProcessHandle.current().pid();
			GuiAcceptanceSupport.await(() -> input[0].isFocusOwner()
				&& GuiDesktopSessionCoordinator.windowsKeyboardForeground().pid() == ownPid, "owned field did not get native and Java keyboard focus");
			robot.keyPress(KeyEvent.VK_A);
			robot.keyRelease(KeyEvent.VK_A);
			GuiAcceptanceSupport.await(() -> "a".equalsIgnoreCase(input[0].getText()), "owned key must reach the field");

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
				assertTrue(!GuiDesktopSessionCoordinator.nativeActivationForegroundReady(),
					"foreign foreground must not satisfy activation readiness");
				Files.delete(marker);
				var clickRefusal = assertThrows(GuiDesktopSessionCoordinator.DesktopContendedException.class,
					GuiDesktopSessionCoordinator::verifyDesktopBeforeActivationClick);
				assertTrue(clickRefusal.getMessage().contains("Robot caption click blocked"), clickRefusal.toString());
				assertTrue(Files.readString(marker).contains("foregroundPid=" + child.pid()));

			} finally {
				if (previous == null) System.clearProperty(markerKey);
				else System.setProperty(markerKey, previous);
			}
			assertEquals(0, sent.get(), "no keyboard event may be sent to the foreign foreground");
			assertEquals("a", input[0].getText().toLowerCase(java.util.Locale.ROOT));
			// Recover the intended window using the real shared caption route, not a key.
			CaptionOnlyRobot noKeyboard = new CaptionOnlyRobot();
			GuiAcceptanceSupport.activateAndAwaitRenderedWindow(target[0], input[0], noKeyboard, true,
				"Return from non-overlapping decoy");
			assertCaptionGesture(noKeyboard, target[0]);
			assertTrue(GuiDesktopSessionCoordinator.nativeActivationForegroundReady());
			assertEquals(ownPid, GuiDesktopSessionCoordinator.windowsKeyboardForeground().pid());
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
