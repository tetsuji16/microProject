/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Frame;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.GraphicsEnvironment;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.formdev.flatlaf.FlatLaf;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.util.Environment;
import com.microproject.ui.util.FlatUiSupport;

/** Verifies that Windows caption movement is supplied by FlatLaf/Windows. */
class WindowShellNativeDecorationGuiAcceptanceTest {
	private MainRibbonFrame frame;

	@AfterEach
	void closeWindow() throws Exception {
		if (frame != null) SwingUtilities.invokeAndWait(frame::dispose);
	}

	@Test
	void physicalCaptionDragUsesNativeWindowShell() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for this acceptance test.");
		Assumptions.assumeTrue(Environment.isWindows(), "FlatLaf native window shell is Windows-specific.");
		final JLabel[] title = new JLabel[1];
		final JComponent[] brand = new JComponent[1];
		final JComponent[] content = new JComponent[1];
		SwingUtilities.invokeAndWait(() -> {
			frame = new MainRibbonFrame("Native window shell acceptance", "");
			OfficeChromePanel panel = new OfficeChromePanel(frame,
				MenuManager.getInstance(MenuActionMapSupport.noopActionMap()), new JPanel(), () -> { },
				AutoSaveControl.DISABLED);
			content[0] = panel;
			frame.setRibbonPanel(panel);
			title[0] = findTitle(panel);
			brand[0] = findComponent(panel, OfficeChromePanel.BRAND_ICON_NAME);
			// Keep the physical drag/restore journey inside the logical usable work
			// area on scaled runners; the native window manager otherwise clamps
			// the saved restore bounds and invalidates the equality assertion.
			GraphicsConfiguration configuration = frame.getGraphicsConfiguration();
			Rectangle usable = new Rectangle(configuration.getBounds());
			Insets screenInsets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
			usable.x += screenInsets.left;
			usable.y += screenInsets.top;
			usable.width -= screenInsets.left + screenInsets.right;
			usable.height -= screenInsets.top + screenInsets.bottom;
			int width = Math.min(1200, usable.width - 96);
			if (width < 480 || usable.height < 360)
				throw new IllegalStateException("Native caption fixture needs a usable desktop of at least 480x360: " + usable);
			frame.setSize(width, 240);
			frame.setLocation(usable.x + Math.max(0, (usable.width - width) / 2), usable.y + 80);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
			frame.toFront();
		});
		GuiAcceptanceSupport.await(() -> title[0].isShowing() && frame.isActive(),
			"document title was not visible in the active window");
		assertEquals("com.formdev.flatlaf.FlatLightLaf", UIManager.getLookAndFeel().getClass().getName(),
			"a standalone ribbon frame must install FlatLaf before it becomes displayable");
		assertEquals("com.formdev.flatlaf.ui.FlatRootPaneUI", frame.getRootPane().getUI().getClass().getName(),
			"the root pane created by JFrame must be refreshed to FlatLaf");
		assertFalse(frame.isUndecorated(), "FlatLaf must own the native-capable decoration layer");
		assertTrue(FlatLaf.isUseNativeWindowDecorations(),
			"Windows must enable FlatLaf native decorations before creating the shell frame");
		assertEquals(Boolean.TRUE, frame.getRootPane().getClientProperty(WindowShellInstaller.USE_WINDOW_DECORATIONS));
		assertEquals(FlatUiSupport.ribbonChromeHeight(),
			frame.getRootPane().getClientProperty(WindowShellInstaller.TITLE_BAR_HEIGHT),
			"FlatLaf's native caption hit-test band must cover the Office chrome row");
		assertEquals(18, brand[0].getPreferredSize().width);
		assertTrue(brand[0] instanceof JLabel label && label.getIcon() != null,
			"Windows full-content header must show the application icon");
		assertTrue(frame.getIconImage() != null,
			"full-window-content must retain the application icon for native window surfaces");
		assertEquals(Boolean.TRUE, brand[0].getClientProperty("JComponent.titleBarCaption"),
			"the non-interactive brand icon must remain part of the draggable caption");
		assertEquals(Boolean.FALSE, findComponent(content[0], OfficeChromePanel.SEARCH_BOX_NAME)
			.getClientProperty("JComponent.titleBarCaption"),
			"the interactive search box must not be treated as a caption hit target");

		// In FlatLaf full-window-content mode the draggable caption is the
		// document-title component marked as titleBarCaption, not an arbitrary
		// point over the interactive search box.
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(25);
		// AWT can report active while Explorer still owns the native foreground.
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(frame, content[0], robot, true, "native caption drag");
		GuiAcceptanceSupport.awaitMultiClickIntervalSince(robot, System.nanoTime());
		Point before = frame.getLocation();
		// Load the native handles before the pointer moves, so that the trace does not delay the first press.
		var nativeTrace = WindowAcceptanceAssertions.nativeTitleTrace(frame);
		nativeTrace.sample("before-hover");
		Point start = awaitOwnedNativeCaptionPoint(frame, title[0], robot);
		WindowAcceptanceAssertions.logNativeInputState("before caption drag", title[0]);
		nativeTrace.sample("before-press");
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			nativeTrace.sample("pressed");
			// Hold and move in small steps, as a person drags: Windows starts the native move
			// only after it has handled the caption press, which waits for FlatLaf's hit test
			// on the AWT toolkit thread.
			robot.delay(WindowAcceptanceAssertions.NATIVE_TITLE_PRESS_HOLD_MILLIS);
			// Keep the saved restore bounds valid: the desktop window manager clamps a
			// restore rectangle that a larger drag would move beyond the usable work area.
			for (int step = 1; step <= 12; step++)
				robot.mouseMove(start.x + 2 * step, start.y + 2 * step);
			robot.delay(WindowAcceptanceAssertions.NATIVE_TITLE_PRESS_HOLD_MILLIS);
			nativeTrace.sample("before-release");
		} finally {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		robot.waitForIdle();
		nativeTrace.sample("released");
		nativeTrace.print("caption");
		WindowAcceptanceAssertions.logNativeInputState("after caption drag", title[0]);
		GuiAcceptanceSupport.await(() -> !before.equals(frame.getLocation()), "native caption drag did not move the window: before="
			+ before + ", after=" + frame.getLocation() + ", dragTarget=" + start
			+ ", windowBounds=" + frame.getBounds());
		assertNotEquals(before, frame.getLocation());
		WindowAcceptanceAssertions.assertWithinUsableWorkArea(frame, "caption-dragged native window");

		Rectangle normalBounds = frame.getBounds();
		WindowAcceptanceAssertions.hoverNativeTitleButton(robot, frame, "Maximize", 1_200);
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		// Snap Layouts is a native hover popup; Escape alone does not dismiss it reliably.
		// Move into the current window's content and allow the popup to close before testing the button.
		Rectangle movedWindow = frame.getBounds();
		Point popupDismiss = WindowAcceptanceAssertions.robotPointFor(
			new Rectangle(movedWindow.x + movedWindow.width / 2, movedWindow.y + movedWindow.height / 2, 2, 2));
		robot.mouseMove(popupDismiss.x, popupDismiss.y);
		robot.delay(500);
		robot.waitForIdle();
		WindowAcceptanceAssertions.clickNativeTitleButton(robot, frame, "Maximize");
		GuiAcceptanceSupport.await(() -> isMaximized(frame),
			"physical native maximize-button click did not maximize the window");
		WindowAcceptanceAssertions.clickNativeTitleButton(robot, frame, "Restore");
		GuiAcceptanceSupport.await(() -> !isMaximized(frame),
			"physical native restore-button click did not restore the window");
		GuiAcceptanceSupport.await(() -> normalBounds.equals(frame.getBounds()),
			"native caption-button Restore did not recover the pre-maximize bounds: expected=" + normalBounds
				+ ", actual=" + frame.getBounds());
		WindowAcceptanceAssertions.assertWithinUsableWorkArea(frame, "caption-button-restored primary native window");

		assertTrue(frame.isActive(), "the restored native window must remain active for the physical Alt+Space route");
		pressAltSpace(robot);
		pressKey(robot, KeyEvent.VK_X); // Windows system-menu accelerator for Maximize.
		GuiAcceptanceSupport.await(() -> isMaximized(frame),
			"physical Alt+Space system-menu Maximize did not maximize the native window");
		rightClick(robot, title[0]);
		pressKey(robot, KeyEvent.VK_R); // Windows system-menu accelerator for Restore.
		GuiAcceptanceSupport.await(() -> !isMaximized(frame),
			"physical title-area context-menu Restore did not restore the native window");
		GuiAcceptanceSupport.await(() -> normalBounds.equals(frame.getBounds()),
			"native system-menu Restore did not recover the pre-maximize bounds: expected=" + normalBounds
				+ ", actual=" + frame.getBounds());
		WindowAcceptanceAssertions.assertWithinUsableWorkArea(frame, "restored primary native window");

		Rectangle beforeResize = frame.getBounds();
		int edgeX = beforeResize.x + beforeResize.width - Math.max(1, frame.getInsets().right / 2);
		int edgeY = beforeResize.y + beforeResize.height / 2;
		robot.mouseMove(edgeX, edgeY);
		robot.waitForIdle();
		GraphicsConfiguration resizeConfiguration = frame.getGraphicsConfiguration();
		Rectangle resizeScreen = resizeConfiguration == null ? null : resizeConfiguration.getBounds();
		Insets resizeInsets = frame.getInsets();
		Insets screenInsets = resizeConfiguration == null ? null
			: Toolkit.getDefaultToolkit().getScreenInsets(resizeConfiguration);
		PointerInfo pointer = MouseInfo.getPointerInfo();
		Point actualCursor = pointer == null ? null : pointer.getLocation();
		Rectangle usableBounds = resizeScreen == null || screenInsets == null ? null
			: new Rectangle(resizeScreen.x + screenInsets.left, resizeScreen.y + screenInsets.top,
				resizeScreen.width - screenInsets.left - screenInsets.right,
				resizeScreen.height - screenInsets.top - screenInsets.bottom);
		System.out.println("[WINDOW_NATIVE_RESIZE_DIAGNOSTIC] frame=" + frame.getClass().getName()
			+ ",resizable=" + frame.isResizable() + ",bounds=" + beforeResize + ",insets=" + resizeInsets
			+ ",graphicsConfiguration=" + resizeConfiguration + ",screenBounds=" + resizeScreen
			+ ",usableBounds=" + usableBounds + ",target=" + new Point(edgeX, edgeY)
			+ ",actualCursor=" + actualCursor);
		logNativeProbe(frame, "right-edge", new Point(edgeX, edgeY));
		WindowAcceptanceAssertions.logNativeInputState("before resize drag", title[0]);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.delay(WindowAcceptanceAssertions.NATIVE_TITLE_PRESS_HOLD_MILLIS);
		for (int step = 1; step <= 12; step++) robot.mouseMove(edgeX - 5 * step, edgeY);
		robot.delay(WindowAcceptanceAssertions.NATIVE_TITLE_PRESS_HOLD_MILLIS);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		WindowAcceptanceAssertions.logNativeInputState("after resize drag", title[0]);
		GuiAcceptanceSupport.await(() -> frame.getWidth() < beforeResize.width,
			"physical right-edge drag did not resize the native window: before=" + beforeResize
				+ ", after=" + frame.getBounds());
		WindowAcceptanceAssertions.assertWithinUsableWorkArea(frame, "resized primary native window before close");
	}

	/** Wait for the original label center, then sample only inside the title label (not controls). */
	private static Point awaitOwnedNativeCaptionPoint(Frame frame, JLabel title, Robot robot) throws Exception {
		final double[][] points = { { .5, .5 }, { .25, .5 }, { .75, .5 }, { .5, .3 }, { .5, .7 } };
		for (int pass = 0; pass < 4; pass++) {
			for (int index = 0; index < (pass < 2 ? 1 : points.length); index++) {
				double[] fraction = points[index];
				var screen = new java.util.concurrent.atomic.AtomicReference<Point>();
				SwingUtilities.invokeAndWait(() -> {
					Point origin = title.getLocationOnScreen();
					origin.translate((int) (title.getWidth() * fraction[0]), (int) (title.getHeight() * fraction[1]));
					screen.set(origin);
				});
				Point point = screen.get();
				robot.mouseMove(point.x, point.y);
				robot.waitForIdle();
				robot.delay(100);
				if (logNativeProbe(frame, "caption-pass-" + pass + "-point-" + index, point) == 2) return point;
			}
		}
		throw new AssertionError("No point inside the document title label was owned by this HWND as HTCAPTION");
	}

	private static int logNativeProbe(Frame frame, String stage, Point requested) throws Exception {
		var hwnd = new java.util.concurrent.atomic.AtomicLong();
		SwingUtilities.invokeAndWait(() -> {
			try {
				Class<?> borderType = Class.forName("com.formdev.flatlaf.ui.FlatWindowsNativeWindowBorder");
				var instance = borderType.getDeclaredField("instance");
				var windows = borderType.getDeclaredField("windowsMap");
				instance.setAccessible(true);
				windows.setAccessible(true);
				Object proc = ((java.util.Map<?, ?>) windows.get(instance.get(null))).get(frame);
				var hwndField = proc.getClass().getDeclaredField("hwnd");
				hwndField.setAccessible(true);
				hwnd.set(hwndField.getLong(proc));
			} catch (ReflectiveOperationException | RuntimeException failure) {
				System.out.println("[WINDOW_NCHITTEST] FlatLaf HWND unavailable: " + failure);
			}
		});
		System.out.println("[WINDOW_NCHITTEST] stage=" + stage + " hwnd=0x" + Long.toHexString(hwnd.get())
			+ " requested=" + requested + " monitor=" + frame.getGraphicsConfiguration().getBounds()
			+ " transform=" + frame.getGraphicsConfiguration().getDefaultTransform() + " insets=" + frame.getInsets());
		if (hwnd.get() == 0) return -1;
		// Optional read-only Win32 diagnostics; physical Robot and strict outcome checks remain authoritative.
		try (var arena = java.lang.foreign.Arena.ofConfined()) {
			var user32 = java.lang.foreign.SymbolLookup.libraryLookup("user32.dll", arena);
			var linker = java.lang.foreign.Linker.nativeLinker();
			var i32 = java.lang.foreign.ValueLayout.JAVA_INT;
			var i64 = java.lang.foreign.ValueLayout.JAVA_LONG;
			var ptr = java.lang.foreign.ValueLayout.ADDRESS;
			var pos = linker.downcallHandle(user32.find("GetCursorPos").orElseThrow(),
				java.lang.foreign.FunctionDescriptor.of(i32, ptr));
			var at = linker.downcallHandle(user32.find("WindowFromPoint").orElseThrow(),
				java.lang.foreign.FunctionDescriptor.of(ptr, i64)); // Win64 POINT (two int32s) by value
			var hit = linker.downcallHandle(user32.find("SendMessageTimeoutW").orElseThrow(),
				java.lang.foreign.FunctionDescriptor.of(i64, ptr, i32, i64, i64, i32, i32, ptr));
			var point = arena.allocate(i64);
			if ((int) pos.invokeExact(point) == 0) throw new IllegalStateException("GetCursorPos failed");
			int x = point.get(i32, 0);
			int y = point.get(i32, 4);
			var owner = (java.lang.foreign.MemorySegment) at.invokeExact(point.get(i64, 0L));
			var result = arena.allocate(i64);
			long screen = (x & 0xffffL) | ((y & 0xffffL) << 16);
			long ok = (long) hit.invokeExact(java.lang.foreign.MemorySegment.ofAddress(hwnd.get()),
				0x0084, 0L, screen, 2, 500, result); // WM_NCHITTEST, SMTO_ABORTIFHUNG
			System.out.println("[WINDOW_NCHITTEST] stage=" + stage + " nativeCursor=[" + x + "," + y
				+ "] owner=0x" + Long.toHexString(owner.address()) + " sameOwner=" + (owner.address() == hwnd.get())
				+ " result=" + (ok == 0 ? "unavailable" : Long.toString(result.get(i64, 0))));
			return ok != 0 && owner.address() == hwnd.get() ? (int) result.get(i64, 0) : -1;
		} catch (Throwable unavailable) {
			if (unavailable instanceof VirtualMachineError fatal) throw fatal;
			if (unavailable instanceof ThreadDeath fatal) throw fatal;
			System.out.println("[WINDOW_NCHITTEST] probe unavailable: " + unavailable);
			return -1;
		}
	}

	private static boolean isMaximized(MainRibbonFrame target) {
		return (target.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
	}

	private static void pressAltSpace(Robot robot) {
		robot.keyPress(KeyEvent.VK_ALT);
		robot.keyPress(KeyEvent.VK_SPACE);
		robot.keyRelease(KeyEvent.VK_SPACE);
		robot.keyRelease(KeyEvent.VK_ALT);
		robot.waitForIdle();
	}

	private static void pressKey(Robot robot, int keyCode) {
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
		robot.waitForIdle();
	}

	private static void rightClick(Robot robot, Component component) throws Exception {
		Rectangle bounds = WindowAcceptanceAssertions.boundsOnScreen(component);
		Point point = WindowAcceptanceAssertions.robotPointFor(bounds);
		robot.waitForIdle();
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
		robot.waitForIdle();
		robot.delay(500);
		robot.waitForIdle();
	}

	private static JLabel findTitle(java.awt.Container root) {
		for (java.awt.Component child : root.getComponents()) {
			if (child instanceof JLabel label && OfficeChromePanel.DOCUMENT_TITLE_NAME.equals(label.getName())) return label;
			if (child instanceof java.awt.Container container) {
				try { return findTitle(container); } catch (IllegalArgumentException ignored) { }
			}
		}
		throw new IllegalArgumentException("document title was not found");
	}

	private static JComponent findComponent(java.awt.Container root, String name) {
		for (java.awt.Component child : root.getComponents()) {
			if (child instanceof JComponent component && name.equals(component.getName())) return component;
			if (child instanceof java.awt.Container container) {
				try { return findComponent(container, name); } catch (IllegalArgumentException ignored) { }
			}
		}
		throw new IllegalArgumentException("component was not found: " + name);
	}
}
