/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.AbstractButton;
import javax.swing.JFrame;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.imageio.ImageIO;

import com.microproject.ui.menu.testsupport.UiComponentWalker;

/** Shared native-window geometry assertions for physical Robot acceptance journeys. */
public final class WindowAcceptanceAssertions {
	private WindowAcceptanceAssertions() {
	}

	/** Read the actual active menu path on Swing's EDT, not a list of potential menu items. */
	public static JPopupMenu openPopupOf(AbstractButton button) {
		return NetworkDiagramGuiSupport.onEdt(() -> java.util.Arrays.stream(javax.swing.MenuSelectionManager.defaultManager()
			.getSelectedPath()).filter(JPopupMenu.class::isInstance).map(JPopupMenu.class::cast)
			.filter(menu -> menu.isShowing() && menu.getInvoker() == button).findFirst().orElse(null));
	}

	/** Reach a menu trigger with Tab, then dismiss and reopen without a pointer or a focus request. */
	public static void assertKeyboardMenuCycle(Robot robot, AbstractButton button) throws Exception {
		for (int i = 0; i < 80; i++) {
			tap(robot, java.awt.event.KeyEvent.VK_TAB);
			if (NetworkDiagramGuiSupport.onEdt(button::isFocusOwner)) break;
		}
		assertTrue(NetworkDiagramGuiSupport.onEdt(button::isFocusOwner), "Tab must reach " + button.getName());
		for (int i = 0; i < 2; i++) {
			tap(robot, java.awt.event.KeyEvent.VK_SPACE);
			GuiAcceptanceSupport.await(() -> openPopupOf(button) != null, "Space must open " + button.getName());
			tap(robot, java.awt.event.KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> openPopupOf(button) == null && NetworkDiagramGuiSupport.onEdt(button::isFocusOwner),
				"Escape must close the menu and restore keyboard focus to " + button.getName());
		}
	}

	private static void tap(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.waitForIdle();
	}

	public static void assertWithinUsableWorkArea(JFrame frame, String description) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			GraphicsConfiguration configuration = frame.getGraphicsConfiguration();
			assertTrue(configuration != null, description + " must have a graphics configuration");
			Rectangle screen = configuration.getBounds();
			Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
			Rectangle usable = new Rectangle(screen.x + insets.left, screen.y + insets.top,
				screen.width - insets.left - insets.right, screen.height - insets.top - insets.bottom);
			Rectangle bounds = frame.getBounds();
			assertTrue(usable.contains(bounds), () -> description + " must fit the usable work area; frame=" + bounds
				+ ", usable=" + usable + ", screen=" + screen + ", insets=" + insets);
		});
	}

	public static AbstractButton findFlatLafTitleButton(JFrame frame, String accessibleName) throws Exception {
		AbstractButton[] result = new AbstractButton[1];
		SwingUtilities.invokeAndWait(() -> result[0] = UiComponentWalker.flatten(frame.getRootPane()).stream()
			.filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast)
			.filter(button -> button.isShowing()
				&& button.getClass().getName().startsWith("com.formdev.flatlaf.ui.FlatTitlePane$")
				&& button.getAccessibleContext() != null
				&& accessibleName.equals(button.getAccessibleContext().getAccessibleName()))
			.findFirst().orElse(null));
		assertTrue(result[0] != null, () -> "FlatLaf native title-bar button is absent: " + accessibleName);
		return result[0];
	}


	/**
	 * Physically clicks a current component only after Robot hover confirms the
	 * pointer is over that same showing component. The bounds are refreshed after
	 * every move because native window geometry can still settle between snapshots.
	 */
	public static void clickComponent(Robot robot, Component component) throws Exception {
		clickComponent(robot, component, true);
	}

	/**
	 * Clicks a control that its owner may rebuild while the pointer is on the way, as the ribbon does when a
	 * late native resize changes its width (#2962). When the control leaves the screen before the press,
	 * {@code current} finds its replacement on the EDT; it may return null while none is shown.
	 * The deadline and the pointer checks are those of {@link #clickComponent(Robot, Component)}.
	 *
	 * @return the control that received the click
	 */
	public static Component clickCurrentComponent(Robot robot, Component component,
			java.util.function.Supplier<? extends Component> current) throws Exception {
		return clickComponent(robot, component, current, true, 0);
	}

	/**
	 * A collapsed ribbon group closes after one of its commands runs (#2133), as in Office. A test that
	 * clicks a second command of that group reopens the group with its own button first, as a user does.
	 */
	private static void reopenClosedRibbonGroup(Robot robot, Component component) throws Exception {
		Component[] invoker = new Component[1];
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			if (component.isShowing()) return;
			for (Component parent = component.getParent(); parent != null; parent = parent.getParent()) {
				if (parent instanceof JPopupMenu popup) {
					if (!popup.isVisible() && popup.getInvoker() != null && popup.getInvoker().isShowing())
						invoker[0] = popup.getInvoker();
					return;
				}
			}
		});
		if (invoker[0] == null) return;
		clickComponent(robot, invoker[0], true);
		long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
		while (System.nanoTime() < deadline && !onEdtShowing(component))
			Thread.sleep(25);
	}

	private static boolean onEdtShowing(Component component) throws Exception {
		boolean[] showing = new boolean[1];
		javax.swing.SwingUtilities.invokeAndWait(() -> showing[0] = component.isShowing());
		return showing[0];
	}

	/** Physically verifies that a disabled component remains inert when clicked. */
	public static void clickDisabledComponent(Robot robot, Component component) throws Exception {
		clickComponent(robot, component, false);
	}

	private static void clickComponent(Robot robot, Component component, boolean expectedEnabled) throws Exception {
		clickComponent(robot, component, () -> component, expectedEnabled, 0);
	}

	private static Component shownOrReplacement(Component component,
			java.util.function.Supplier<? extends Component> current) throws Exception {
		Component[] result = { component };
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			if (component.isShowing()) return;
			Component replacement = current.get();
			if (replacement != null) result[0] = replacement;
		});
		return result[0];
	}

	private static Component clickComponent(Robot robot, Component component,
			java.util.function.Supplier<? extends Component> current, boolean expectedEnabled, int holdMillis)
			throws Exception {
		reopenClosedRibbonGroup(robot, component);
		long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
		List<JPopupMenu> popupAncestors = popupAncestors(component);
		Point lastRobotTarget = null;
		PointerSnapshot last = pointerSnapshot(component);
		PointerSnapshot initial = last;
		PointerSnapshot previous = last;
		List<String> observedTransitions = new ArrayList<>();
		while (System.nanoTime() < deadline) {
			if (last.showing() && last.enabled() == expectedEnabled && last.bounds() != null && !last.bounds().isEmpty()) {
				Point target = new Point(last.bounds().x + last.bounds().width / 2,
					last.bounds().y + last.bounds().height / 2);
				lastRobotTarget = target;
				robot.mouseMove(target.x, target.y);
				robot.waitForIdle();
				last = pointerSnapshot(component);
				appendPointerTransition(observedTransitions, previous, last);
				previous = last;
				if (last.showing() && last.enabled() == expectedEnabled && isInside(last.localMouse(), last.size()))
					break;
			}
			// Fixed sleep kept: the loop re-moves the Robot pointer every pass and cannot be a pure condition wait.
			Thread.sleep(25);
			component = shownOrReplacement(component, current);
			last = pointerSnapshot(component);
			appendPointerTransition(observedTransitions, previous, last);
			previous = last;
		}
		if (last == null || !last.showing() || last.enabled() != expectedEnabled || last.bounds() == null || last.bounds().isEmpty()
			|| !isInside(last.localMouse(), last.size())) {
			Point requestedLogicalTarget = last == null || last.bounds() == null ? null
				: new Point(last.bounds().x + last.bounds().width / 2, last.bounds().y + last.bounds().height / 2);
			throw new AssertionError("Robot pointer did not enter the current component before click dispatch; target={"
				+ (last == null ? "unavailable" : last.identity()) + "}; bounds="
				+ (last == null ? null : last.bounds()) + "; size=" + (last == null ? null : last.size())
				+ "; localMouse=" + (last == null ? null : last.localMouse()) + "; showing="
				+ (last != null && last.showing()) + "; enabled=" + (last != null && last.enabled())
				+ "; expectedEnabled=" + expectedEnabled + "; initial={" + pointerDescription(initial)
				+ "}; transitions=" + (observedTransitions.isEmpty() ? "none" : String.join(" -> ", observedTransitions)
					+ (observedTransitions.size() == 20 ? " (first 20 transitions; further transitions omitted)" : ""))
				+ "; test=" + currentTestCaller() + "; windows={" + showingWindows() + "}"
				+ "; coordinateDiagnostic={" + coordinateDiagnostic(component, requestedLogicalTarget) + "}"
				+ diagnosticDetails(expectedEnabled, lastRobotTarget, popupAncestors));
		}
		System.out.println("[GUI_PHYSICAL_CLICK] test=" + currentTestCaller() + " target=" + last.identity()
			+ " bounds=" + last.bounds() + " localHover=" + last.localMouse());
		try {
			robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
			if (holdMillis > 0) robot.delay(holdMillis);
		} finally {
			robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		}
		robot.waitForIdle();
		robot.delay(150);
		return component;
	}

	private static String coordinateDiagnostic(Component component, Point logicalTarget) throws Exception {
		Point awtPointer = null;
		try {
			if (MouseInfo.getPointerInfo() != null) awtPointer = MouseInfo.getPointerInfo().getLocation();
		} catch (java.awt.HeadlessException ignored) { }
		String[] device = new String[1];
		SwingUtilities.invokeAndWait(() -> {
			GraphicsConfiguration configuration = component.getGraphicsConfiguration();
			device[0] = configuration == null ? "unavailable" : "bounds=" + configuration.getBounds()
				+ ",defaultTransform=" + configuration.getDefaultTransform();
		});
		int dpi = Toolkit.getDefaultToolkit().getScreenResolution();
		Point dpiScaledCandidate = logicalTarget == null ? null : robotPointFor(
			new Rectangle(logicalTarget.x, logicalTarget.y, 0, 0));
		return "componentLogicalScreenTarget=" + logicalTarget + ",awtPointerAfterMove=" + awtPointer
			+ ",toolkitDpi=" + dpi + ",robotPointForDpiScaledCandidate=" + dpiScaledCandidate
			+ ",sun.java2d.uiScale=" + System.getProperty("sun.java2d.uiScale", "default")
			+ ",componentDevice={" + device[0] + "}";
	}

	private static List<JPopupMenu> popupAncestors(Component component) throws Exception {
		AtomicReference<List<JPopupMenu>> result = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			List<JPopupMenu> ancestors = new ArrayList<>();
			for (Component current = component; current != null; current = current.getParent())
				if (current instanceof JPopupMenu popup) ancestors.add(popup);
			result.set(ancestors);
		});
		return result.get();
	}

	private static String diagnosticDetails(boolean enabledExpected, Point robotTarget, List<JPopupMenu> popups)
		throws Exception {
		if (enabledExpected) return "";
		Point pointer = null;
		try {
			if (MouseInfo.getPointerInfo() != null) pointer = MouseInfo.getPointerInfo().getLocation();
		} catch (java.awt.HeadlessException ignored) { }
		AtomicReference<List<String>> popupStates = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			List<String> states = new ArrayList<>();
			for (JPopupMenu popup : popups)
				states.add("visible=" + popup.isVisible() + ",showing=" + popup.isShowing()
					+ ",bounds=" + popup.getBounds() + ",invoker=" + (popup.getInvoker() == null ? "null"
						: popup.getInvoker().getClass().getSimpleName() + "@" + safeScreenLocation(popup.getInvoker())));
			popupStates.set(states);
		});
		return "; diagnostic={robotRequestedCenter=" + robotTarget
			+ ",awtPointer=" + pointer + ",popupAncestors=" + popupStates.get() + "}";
	}

	private static void appendPointerTransition(List<String> history, PointerSnapshot before, PointerSnapshot after) {
		if (before == null || after == null) return;
		boolean visibilityChanged = before.showing() != after.showing();
		boolean boundsChanged = !java.util.Objects.equals(before.bounds(), after.bounds());
		if (!visibilityChanged && !boundsChanged) return;
		if (history.size() >= 20) return;
		history.add(pointerDescription(before) + " => " + pointerDescription(after));
	}

	private static Point safeScreenLocation(Component component) {
		try { return component.getLocationOnScreen(); }
		catch (java.awt.IllegalComponentStateException ignored) { return null; }
	}

	private static String pointerDescription(PointerSnapshot snapshot) {
		if (snapshot == null) return "unavailable";
		return "showing=" + snapshot.showing() + ",enabled=" + snapshot.enabled()
			+ ",bounds=" + snapshot.bounds() + ",size=" + snapshot.size()
			+ ",mouse=" + snapshot.localMouse() + ",target=" + snapshot.identity();
	}

	private record PointerSnapshot(boolean showing, boolean enabled, Rectangle bounds,
		java.awt.Dimension size, Point localMouse, String identity) {
	}

	private static PointerSnapshot pointerSnapshot(Component component) throws Exception {
		PointerSnapshot[] result = new PointerSnapshot[1];
		SwingUtilities.invokeAndWait(() -> {
			boolean showing = component.isShowing();
			Rectangle bounds = null;
			if (showing) {
				try {
					bounds = new Rectangle(component.getLocationOnScreen(), component.getSize());
				} catch (java.awt.IllegalComponentStateException ignored) {
					showing = false;
				}
			}
			Point localMouse = showing ? component.getMousePosition() : null;
			String identity = component.getClass().getName() + "[name=" + component.getName() + "]";
			if (component instanceof AbstractButton button)
				identity += "[action=" + button.getActionCommand() + ",text=" + button.getText() + "]";
			result[0] = new PointerSnapshot(showing, component.isEnabled(), bounds,
				component.getSize(), localMouse, identity);
		});
		return result[0];
	}

	private static boolean isInside(Point point, java.awt.Dimension size) {
		return point != null && size != null && point.x >= 0 && point.y >= 0
			&& point.x < size.width && point.y < size.height;
	}

	private static String currentTestCaller() {
		for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
			String className = frame.getClassName();
			String methodName = frame.getMethodName();
			if (className.equals(WindowAcceptanceAssertions.class.getName())
				|| className.startsWith("com.microproject.ui.testsupport.")
				|| className.equals("java.lang.Thread")
				|| methodName.equals("click") || methodName.equals("clickAndAwaitSelected"))
				continue;
			return className + "#" + methodName + ":" + frame.getLineNumber();
		}
		return "unknown";
	}

	private static String showingWindows() throws Exception {
		String[] result = new String[1];
		SwingUtilities.invokeAndWait(() -> {
			StringBuilder windows = new StringBuilder();
			for (java.awt.Window window : java.awt.Window.getWindows()) {
				if (!window.isShowing()) continue;
				if (windows.length() > 0) windows.append("; ");
				windows.append(window.getClass().getSimpleName()).append("[active=").append(window.isActive())
					.append(",focused=").append(window.isFocused()).append(",bounds=").append(window.getBounds()).append("]");
			}
			result[0] = windows.toString();
		});
		return result[0];
	}

	public static Rectangle boundsOnScreen(Component component) throws Exception {
		Rectangle[] result = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> result[0] = new Rectangle(component.getLocationOnScreen(), component.getSize()));
		return result[0];
	}

	public static void hoverNativeTitleButton(Robot robot, JFrame frame, String accessibleName, int durationMillis)
		throws Exception {
		Rectangle bounds = boundsOnScreen(findFlatLafTitleButton(frame, accessibleName));
		Point target = robotPointFor(bounds);
		robot.mouseMove(target.x, target.y);
		robot.delay(durationMillis);
		robot.waitForIdle();
		captureDesktop(robot, frame, "native-title-button-" + accessibleName + "-hover");
	}

	/**
	 * Physically clicks a FlatLaf title-bar button only after the pointer is over
	 * that button. The bounds are read again on every pass because a window that
	 * was just moved can still be settling when the first snapshot is taken.
	 */
	public static void clickNativeTitleButton(Robot robot, JFrame frame, String accessibleName) throws Exception {
		AbstractButton button = findFlatLafTitleButton(frame, accessibleName);
		awaitNativeTitleHitSpot(robot, frame, button, accessibleName);
		logNativeInputState("before " + accessibleName, button);
		List<String> events = java.util.Collections.synchronizedList(new ArrayList<>());
		long started = System.nanoTime();
		java.awt.event.AWTEventListener recorder = event -> {
			Object source = event.getSource();
			Component component = source instanceof Component c ? c : null;
			if (component == null || SwingUtilities.getWindowAncestor(component) != frame && component != frame) return;
			if (events.size() >= 40) return;
			StringBuilder line = new StringBuilder("+")
				.append(java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)).append("ms ");
			if (event instanceof java.awt.event.MouseEvent mouse) {
				line.append(java.awt.event.MouseEvent.class.getSimpleName()).append(':').append(mouseEventName(mouse.getID()))
					.append('@').append(component.getClass().getSimpleName()).append(component == button ? "(target)" : "")
					.append(' ').append(mouse.getX()).append(',').append(mouse.getY());
				if (mouse.isConsumed()) line.append(" consumed");
			} else if (event instanceof java.awt.event.WindowEvent window) {
				line.append("WindowEvent:").append(window.getID());
			} else {
				line.append(event.getClass().getSimpleName()).append(':').append(event.getID());
			}
			events.add(line.toString());
		};
		long mask = java.awt.AWTEvent.MOUSE_EVENT_MASK | java.awt.AWTEvent.WINDOW_EVENT_MASK;
		java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(recorder, mask);
		try {
			clickComponent(robot, button, () -> button, true, NATIVE_TITLE_PRESS_HOLD_MILLIS);
		} finally {
			// clickComponent waits for the EDT after the release, so the events it caused are already recorded.
			java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(recorder);
		}
		logNativeInputState("after " + accessibleName + " events=" + (events.isEmpty() ? "none" : String.join(" | ", events)),
			button);
	}

	private static String mouseEventName(int id) {
		return switch (id) {
			case java.awt.event.MouseEvent.MOUSE_PRESSED -> "pressed";
			case java.awt.event.MouseEvent.MOUSE_RELEASED -> "released";
			case java.awt.event.MouseEvent.MOUSE_CLICKED -> "clicked";
			case java.awt.event.MouseEvent.MOUSE_ENTERED -> "entered";
			case java.awt.event.MouseEvent.MOUSE_EXITED -> "exited";
			default -> String.valueOf(id);
		};
	}

	/**
	 * Records what could take a physical press on the native title bar away from its target (#2530):
	 * a menu selection left by an earlier popup, other showing windows such as popups or tool tips,
	 * which window is active and focused, and the button model. The gate prints these lines for a
	 * failed test, so a lost press can be told apart from one that reached the button.
	 */
	public static void logNativeInputState(String moment, Component target) throws Exception {
		System.out.println("[GUI_INPUT_STATE] test=" + currentTestCaller() + " moment=" + moment + " "
			+ nativeInputState(target));
	}

	private static String nativeInputState(Component target) throws Exception {
		AtomicReference<String> result = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			StringBuilder state = new StringBuilder();
			javax.swing.MenuElement[] path = javax.swing.MenuSelectionManager.defaultManager().getSelectedPath();
			state.append("menuPath=").append(path.length);
			for (javax.swing.MenuElement element : path)
				state.append(':').append(element.getComponent().getClass().getName());
			java.awt.KeyboardFocusManager focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager();
			state.append(" active=").append(windowName(focus.getActiveWindow()))
				.append(" focusOwner=").append(focus.getFocusOwner() == null ? null
					: focus.getFocusOwner().getClass().getName());
			if (target instanceof AbstractButton button) {
				javax.swing.ButtonModel model = button.getModel();
				state.append(" button={armed=").append(model.isArmed()).append(",pressed=").append(model.isPressed())
					.append(",rollover=").append(model.isRollover()).append(",showing=").append(button.isShowing())
					.append('}');
			}
			try {
				if (MouseInfo.getPointerInfo() != null)
					state.append(" pointer=").append(MouseInfo.getPointerInfo().getLocation());
			} catch (java.awt.HeadlessException ignored) { }
			state.append(" windows=[");
			boolean first = true;
			for (java.awt.Window window : java.awt.Window.getWindows()) {
				if (!window.isShowing()) continue;
				if (!first) state.append(", ");
				first = false;
				state.append(windowName(window)).append("{type=").append(window.getType()).append(",bounds=")
					.append(window.getBounds()).append(",onTop=").append(window.isAlwaysOnTop()).append(",active=")
					.append(window.isActive()).append('}');
			}
			result.set(state.append(']').toString());
		});
		return result.get();
	}

	private static String windowName(java.awt.Window window) {
		if (window == null) return "null";
		String name = window.getName();
		return window.getClass().getName() + (name == null ? "" : "#" + name);
	}

	/**
	 * Windows asks FlatLaf which part of the title bar is under the pointer, and FlatLaf answers from
	 * the button bounds it stored the last time it updated them. It updates them later on the EDT after
	 * the window is resized, activated or laid out again. A press that arrives before that update is
	 * tested against the old layout, so a click on Close can land on the caption instead (#2507).
	 * Wait until the stored bounds hold the button's centre, and fail with both rectangles if they never do.
	 */
	private static void awaitNativeTitleHitSpot(Robot robot, JFrame frame, AbstractButton button, String accessibleName)
		throws Exception {
		String fieldName = nativeHitSpotField(accessibleName);
		long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
		NativeHitSpot spot = nativeHitSpot(frame, button, fieldName);
		NativeHitSpot initial = spot;
		long started = System.nanoTime();
		while (spot.available() && !spot.matches() && System.nanoTime() < deadline) {
			robot.waitForIdle();
			SwingUtilities.invokeAndWait(() -> { });
			Thread.sleep(25);
			spot = nativeHitSpot(frame, button, fieldName);
		}
		System.out.println("[GUI_NATIVE_HIT_SPOT] test=" + currentTestCaller() + " button=" + accessibleName + " " + spot
			+ " initial={" + initial + "} waitedMillis="
			+ java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
		if (spot.available() && !spot.matches())
			throw new AssertionError("FlatLaf did not update the native title-bar hit area for " + accessibleName
				+ " within 5 s, so Windows would test the click against an old layout; " + spot);
	}

	private static String nativeHitSpotField(String accessibleName) {
		String name = accessibleName.toLowerCase(java.util.Locale.ROOT);
		if (name.contains("close")) return "closeButtonBounds";
		if (name.contains("minimi") || name.contains("iconify")) return "minimizeButtonBounds";
		return "maximizeButtonBounds";
	}

	/** What FlatLaf's Windows window procedure would use for this button, or unavailable off Windows. */
	private record NativeHitSpot(boolean available, Rectangle stored, Point buttonCentre, int titleBarHeight,
		String reason) {
		boolean matches() {
			return stored != null && buttonCentre != null && stored.contains(buttonCentre);
		}

		@Override
		public String toString() {
			return available ? "nativeSpot=" + stored + " buttonCentreInWindow=" + buttonCentre + " titleBarHeight="
				+ titleBarHeight + " matches=" + matches() : "nativeSpot=unavailable(" + reason + ")";
		}
	}

	private static NativeHitSpot nativeHitSpot(JFrame frame, AbstractButton button, String fieldName) throws Exception {
		AtomicReference<NativeHitSpot> result = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				Class<?> borderClass = Class.forName("com.formdev.flatlaf.ui.FlatWindowsNativeWindowBorder");
				java.lang.reflect.Field instanceField = borderClass.getDeclaredField("instance");
				instanceField.setAccessible(true);
				Object border = instanceField.get(null);
				if (border == null) {
					result.set(new NativeHitSpot(false, null, null, 0, "no native window border"));
					return;
				}
				java.lang.reflect.Field mapField = borderClass.getDeclaredField("windowsMap");
				mapField.setAccessible(true);
				Object wndProc = ((java.util.Map<?, ?>) mapField.get(border)).get(frame);
				if (wndProc == null) {
					result.set(new NativeHitSpot(false, null, null, 0, "window has no native decoration"));
					return;
				}
				java.lang.reflect.Field boundsField = wndProc.getClass().getDeclaredField(fieldName);
				boundsField.setAccessible(true);
				java.lang.reflect.Field heightField = wndProc.getClass().getDeclaredField("titleBarHeight");
				heightField.setAccessible(true);
				Rectangle stored = (Rectangle) boundsField.get(wndProc);
				Point centre = SwingUtilities.convertPoint(button, button.getWidth() / 2, button.getHeight() / 2, frame);
				result.set(new NativeHitSpot(true, stored == null ? null : new Rectangle(stored), centre,
					heightField.getInt(wndProc), null));
			} catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
				result.set(new NativeHitSpot(false, null, null, 0, unavailable.toString()));
			}
		});
		return result.get();
	}

	/**
	 * How long a physical press on the native title bar is held before it is released. FlatLaf
	 * answers Windows' hit test for the title buttons and the caption on the AWT toolkit thread,
	 * so Windows handles the press only after that thread gets to it. Releasing about 40 ms after
	 * the press, as an instant robot click does, can leave Windows a release with no press it has
	 * handled yet; a person's click lasts longer than that.
	 */
	public static final int NATIVE_TITLE_PRESS_HOLD_MILLIS = 150;

	public static Point robotPointFor(Rectangle bounds) {
		double dpiScale = Toolkit.getDefaultToolkit().getScreenResolution() / 96.0d;
		return new Point((int) Math.round((bounds.x + bounds.width / 2) * dpiScale),
			(int) Math.round((bounds.y + bounds.height / 2) * dpiScale));
	}

	private static void captureDesktop(Robot robot, JFrame frame, String label) throws Exception {
		Rectangle[] screenBounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> screenBounds[0] = frame.getGraphicsConfiguration().getBounds());
		BufferedImage screenshot = robot.createScreenCapture(screenBounds[0]);
		Path directory = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts"));
		Files.createDirectories(directory);
		String environment = (System.getProperty("user.language", "unknown") + "-"
			+ System.getProperty("sun.java2d.uiScale", "default")).replaceAll("[^A-Za-z0-9_.-]", "_");
		String artifactName = label + "-" + environment;
		GuiEnvironmentExtension.writeEnvironmentSnapshot(directory, artifactName);
		ImageIO.write(screenshot, "png", directory.resolve(artifactName + ".png").toFile());
	}
}
