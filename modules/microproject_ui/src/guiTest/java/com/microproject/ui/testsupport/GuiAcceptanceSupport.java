/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.ComboPopup;

import com.microproject.model.task.Project;
import com.microproject.ui.util.SwingUiDispatcher;

/** Shared deterministic waits for non-headless Swing acceptance tests. */
public final class GuiAcceptanceSupport {
	private GuiAcceptanceSupport() {
	}

	/** Establishes a test-only clean baseline after a live document has been published to Swing. */
	public static void markFixtureSaved(Project project) {
		var recorder = GuiRunRecorder.current();
		assertNotNull(recorder.directory(), "the GUI recorder must be active");
		int before = recorder.count("edt-violation");
		SwingUiDispatcher.runAndWait(project::markSaved);
		assertEquals(before, recorder.count("edt-violation"), "fixture save-state setup must stay on the EDT");
	}

	/**
	 * Waits past the platform double-click interval so the next physical click on the same
	 * point is an independent single click. Two fast clicks on one task cell are a genuine
	 * double-click, which opens Task Information (MSP behavior).
	 */
	public static void awaitMultiClickIntervalElapsed(Robot robot) {
		awaitMultiClickIntervalSince(robot, System.nanoTime());
	}

	/** Waits only for the part of the double-click interval that has not passed since {@code lastClickNanos}. */
	public static void awaitMultiClickIntervalSince(Robot robot, long lastClickNanos) {
		Object interval = Toolkit.getDefaultToolkit().getDesktopProperty("awt.multiClickInterval");
		long millis = (interval instanceof Integer value ? value : 500) + 100L;
		long remaining = millis - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - lastClickNanos);
		if (remaining > 0) robot.delay((int) remaining);
	}

	public static void await(BooleanSupplier condition, String message) throws Exception {
		await(condition, message, () -> "");
	}

	/** As {@link #await(BooleanSupplier, String)}; a timed-out wait adds {@code state}, read at that moment, to its message. */
	public static void await(BooleanSupplier condition, String message, java.util.function.Supplier<String> state)
			throws Exception {
		try {
			TestAwait.awaitTrue(condition, java.time.Duration.ofSeconds(5), message);
		} catch (AssertionError timedOut) {
			assertTrue(false, message + state.get());
		}
	}

	/**
	 * Waits until the window and the given containers have a valid layout. Swing's revalidate
	 * stops at the nearest validate root while invalidate marks every ancestor up to the
	 * window, so each check first lays the window out on the EDT, as Swing's next layout pass
	 * would. A window that keeps invalidating itself still fails at the usual deadline.
	 */
	public static void awaitLaidOut(Window window, String message, Container... containers) throws Exception {
		Objects.requireNonNull(window, "window");
		await(() -> {
			boolean[] valid = new boolean[1];
			try {
				SwingUtilities.invokeAndWait(() -> {
					window.validate();
					boolean allValid = window.isValid();
					for (Container container : containers) allValid &= container.isValid();
					valid[0] = allValid;
				});
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				return false;
			} catch (java.lang.reflect.InvocationTargetException failure) {
				throw new IllegalStateException("layout check failed on the EDT", failure.getCause());
			}
			return valid[0];
		}, message);
	}

	/**
	 * Waits until the Backstage Print page has replaced its placeholder with the real preview.
	 * The page moves the same Preview button from the placeholder into the real preview once its
	 * document and printers are ready, so a click read from the placeholder's position can miss.
	 */
	public static void awaitBackstagePrintPreviewReady(Robot robot, Component inWindow) throws Exception {
		Objects.requireNonNull(robot, "robot");
		Window[] window = new Window[1];
		SwingUtilities.invokeAndWait(() -> window[0] = inWindow instanceof Window own ? own
			: SwingUtilities.getWindowAncestor(inWindow));
		Objects.requireNonNull(window[0], "Backstage Print page has no window");
		await(() -> {
			boolean[] ready = new boolean[1];
			try {
				SwingUtilities.invokeAndWait(() -> ready[0] = com.microproject.ui.menu.testsupport.UiComponentWalker
					.flatten(window[0]).stream()
					.anyMatch(component -> "officeBackstagePrintPreviewCanvas".equals(component.getName())
						&& component.isShowing()));
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				return false;
			} catch (java.lang.reflect.InvocationTargetException failure) {
				throw new IllegalStateException("print preview check failed on the EDT", failure.getCause());
			}
			return ready[0];
		}, "Backstage Print page did not install its print preview");
		awaitLaidOut(window[0], "Backstage Print page did not lay out after its print preview arrived");
		awaitInputAndEventQueueIdle(robot, "Backstage Print preview");
	}

	/** Drains Robot input and then the AWT queue under one bounded deadline. */
	public static void awaitInputAndEventQueueIdle(Robot robot, String description) throws Exception {
		if (robot == null) throw new IllegalArgumentException("Robot is required");
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		FutureTask<Void> robotIdleTask = new FutureTask<>(() -> {
			robot.waitForIdle();
			return null;
		});
		Thread robotIdleWaiter = new Thread(robotIdleTask, "gui-acceptance-robot-idle");
		robotIdleWaiter.setDaemon(true);
		robotIdleWaiter.start();
		try {
			awaitTask(robotIdleTask, deadline, description + " Robot input drain");
		} catch (Exception | Error failure) {
			robotIdleTask.cancel(false);
			throw failure;
		}
		FutureTask<Void> eventQueueBarrier = new FutureTask<>(() -> null);
		EventQueue.invokeLater(eventQueueBarrier);
		awaitTask(eventQueueBarrier, deadline, description + " AWT event-queue drain");
	}

	/** Finds a visible button by its semantic label, including the LAF mnemonic suffix. */
	public static AbstractButton findShowingButtonByText(Component root, String expectedText) throws Exception {
		if (root == null || expectedText == null)
			throw new IllegalArgumentException("A component root and expected button label are required");
		AbstractButton[] result = new AbstractButton[1];
		Runnable lookup = () -> result[0] = findShowingButton(root, expectedText);
		if (EventQueue.isDispatchThread()) lookup.run();
		else SwingUtilities.invokeAndWait(lookup);
		if (result[0] == null)
			throw new AssertionError("Showing button not found for semantic label: " + expectedText);
		return result[0];
	}

	private static AbstractButton findShowingButton(Component component, String expectedText) {
		if (component instanceof AbstractButton button && button.isShowing()
			&& hasButtonLabel(button, expectedText)) return button;
		if (component instanceof Container container) {
			for (Component child : container.getComponents()) {
				AbstractButton found = findShowingButton(child, expectedText);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static boolean hasButtonLabel(AbstractButton button, String expectedText) {
		String actualText = button.getText();
		if (expectedText.equals(actualText)) return true;
		int mnemonic = button.getMnemonic();
		return mnemonic != 0 && (expectedText + " (" + KeyEvent.getKeyText(mnemonic) + ")").equals(actualText);
	}

	/**
	 * Physically activates an application window, waits for real on-screen content,
	 * and checks focus and captured pixels before the next physical command.
	 */
	public static void activateAndAwaitRenderedWindow(Window window, Component visibleContent, Robot robot,
		boolean alwaysOnTop, String description) throws Exception {
		if (window == null || visibleContent == null || robot == null)
			throw new IllegalArgumentException("Window, visible content, and Robot are required");
		if (!(visibleContent instanceof javax.swing.JComponent))
			throw new IllegalArgumentException("Visible content must be a Swing component");
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		FutureTask<Point> activationPointTask = new FutureTask<>(() -> {
			window.toFront();
			window.requestFocus();
			window.setAlwaysOnTop(alwaysOnTop);
			return captionActivationPoint(window);
		});
		EventQueue.invokeLater(activationPointTask);
		Point activationPoint = awaitTask(activationPointTask, deadline, description + " activation setup");
		// Foreground ownership is the result of the caption click, not a precondition
		// that can be manufactured by sending a bare Alt to the current foreground.
		robot.mouseMove(activationPoint.x, activationPoint.y);
		// Two activations in a row must not become one double click. Windows answers a double click on
		// the top edge of a window by stretching it to the height of the screen (#3070).
		awaitMultiClickIntervalSince(robot, lastActivationClick);
		// Revalidate the same semantic caption after the double-click wait; do not
		// click through an intervening active Java modal dialog onto a different control.
		FutureTask<Boolean> captionStillLive = new FutureTask<>(() -> {
			Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
			boolean blocked = active != window && active instanceof java.awt.Dialog dialog
				&& dialog.isModal() && dialog.isShowing() && dialog.getBounds().contains(activationPoint);
			return !blocked && window.isShowing() && activationPoint.equals(captionActivationPoint(window));
		});
		EventQueue.invokeLater(captionStillLive);
		assertTrue(awaitTask(captionStillLive, deadline, description + " caption revalidation"),
			description + " activation caption moved or is blocked by a Java modal dialog");
		java.awt.Rectangle boundsBeforeClick = window.getBounds();
		long sincePreviousClick = System.nanoTime() - lastActivationClick;
		java.awt.PointerInfo pointer = java.awt.MouseInfo.getPointerInfo();
		// Fractional device scaling can round a logical point by one pixel.
		assertTrue(pointer != null && Math.abs(pointer.getLocation().x - activationPoint.x) <= 1
			&& Math.abs(pointer.getLocation().y - activationPoint.y) <= 1,
			description + " activation pointer left its semantic caption point");
		GuiDesktopSessionCoordinator.verifyDesktopBeforeActivationClick();
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		lastActivationClick = System.nanoTime();
		if (System.nanoTime() >= deadline)
			throw new AssertionError(description + " physical activation exceeded its existing deadline");
		try {
			awaitRenderedWindow(window, visibleContent, robot, description, deadline);
		} catch (AssertionError notReady) {
			throw new AssertionError(notReady.getMessage() + "; activation click at " + activationPoint + ", "
				+ TimeUnit.NANOSECONDS.toMillis(sincePreviousClick) + " ms after the previous one, window bounds "
				+ boundsBeforeClick + " -> " + window.getBounds() + ", showing: " + GuiTimeoutDiagnostics.windows(), notReady);
		}
	}

	private static long lastActivationClick = System.nanoTime() - TimeUnit.MINUTES.toNanos(1);

	/** A point on the title bar that only activates the window: no button or field is there. Call it on the EDT. */
	public static Point captionActivationPoint(Window window) {
		List<JComponent> captionTargets = new ArrayList<>();
		collectCaptionTargets(window, captionTargets);
		JComponent target = captionTargets.stream()
			.filter(Component::isShowing)
			.filter(component -> component.getComponentCount() == 0)
			.filter(component -> !component.isFocusable())
			.filter(component -> component.getWidth() > 0 && component.getHeight() > 0)
			.max(Comparator.comparingLong(component -> (long) component.getWidth() * component.getHeight()))
			.orElse(null);
		if (target != null) {
			Point location = target.getLocationOnScreen();
			Point windowLocation = window.getLocationOnScreen();
			Point activationPoint = new Point(location.x + target.getWidth() / 2,
				location.y + target.getHeight() / 2);
			Component hitTarget = SwingUtilities.getDeepestComponentAt(window,
				activationPoint.x - windowLocation.x, activationPoint.y - windowLocation.y);
			if (hitTarget == target) return activationPoint;
			throw new AssertionError("Semantic title-bar caption point did not resolve to its marked component");
		}
		java.awt.Insets insets = window.getInsets();
		if (insets.top <= 0)
			throw new AssertionError("Window has no visible semantic caption target or native title-bar inset");
		Point location = window.getLocationOnScreen();
		int rightCaptionLimit = Math.max(1, window.getWidth() - insets.right - 24);
		int leftCaptionOffset = Math.min(Math.max(40, insets.left + 24), rightCaptionLimit);
		return new Point(location.x + leftCaptionOffset, location.y + Math.max(1, insets.top / 2));
	}

	private static void collectCaptionTargets(Container parent, List<JComponent> targets) {
		for (Component child : parent.getComponents()) {
			if (child instanceof JComponent swingChild
				&& Boolean.TRUE.equals(swingChild.getClientProperty("JComponent.titleBarCaption")))
				targets.add(swingChild);
			if (child instanceof Container container) collectCaptionTargets(container, targets);
		}
	}

	private static void awaitRenderedWindow(Window window, Component visibleContent, Robot robot, String description,
		long deadline) throws Exception {
		javax.swing.JComponent swingContent = (javax.swing.JComponent) visibleContent;
		FutureTask<Boolean> paintTask = new FutureTask<>(() -> {
			window.validate();
			if (!window.isShowing() || !swingContent.isShowing() || !hasArea(swingContent.getSize()))
				return false;
			// Swing repaint requests can be coalesced without a corresponding AWT
			// PaintEvent. paintImmediately paints this visible component to its real
			// onscreen peer; the completed FutureTask is the EDT completion sentinel.
			swingContent.paintImmediately(0, 0, swingContent.getWidth(), swingContent.getHeight());
			return true;
		});
		EventQueue.invokeLater(paintTask);
		while (System.nanoTime() < deadline && !paintTask.isDone()) waitForTask(paintTask, deadline);
		if (!paintTask.isDone()) paintTask.cancel(false);
		boolean paintCompleted = false;
		if (paintTask.isDone() && !paintTask.isCancelled()) {
			try {
				paintCompleted = paintTask.get();
			} catch (ExecutionException failure) {
				throw new AssertionError(description + " onscreen paint failed", failure.getCause());
			}
		}
		final boolean onscreenPaintCompleted = paintCompleted;
		Toolkit.getDefaultToolkit().sync();
		FutureTask<WindowRenderSnapshot> snapshotTask = null;
		WindowRenderSnapshot snapshot = null;
		int inspections = 0;
		boolean inspectionPending = false;
		boolean nativeOwned = false;
		while (System.nanoTime() < deadline) {
			if (snapshotTask == null) {
				// Swing validates only up to the nearest validate root (for example a
				// JScrollPane) on revalidate, while invalidate marks every ancestor up to
				// the window. A revalidate after the first validate would otherwise leave
				// the window invalid while the EDT is idle, so lay it out before each
				// inspection, as Swing's next layout pass would. A window that keeps
				// invalidating itself still fails at the unchanged deadline.
				snapshotTask = new FutureTask<>(() -> {
					window.validate();
					return inspectWindow(window, visibleContent, onscreenPaintCompleted);
				});
				EventQueue.invokeLater(snapshotTask);
			}
			// A deadline reached while the EDT inspection is queued keeps the last
			// completed snapshot, so the failure names the condition that never held.
			if (!completesBy(snapshotTask, deadline, description + " readiness inspection")) {
				inspectionPending = true;
				break;
			}
			snapshot = snapshotTask.resultNow();
			inspections++;
			nativeOwned = snapshot.ready() && GuiDesktopSessionCoordinator.nativeActivationForegroundReady();
			if (nativeOwned && System.nanoTime() < deadline) break;
			snapshotTask = null;
		}
		if (!nativeOwned) GuiDesktopSessionCoordinator.verifyNativeActivationForeground();
		if (snapshot == null || !snapshot.ready() || !nativeOwned || System.nanoTime() >= deadline)
			throw new AssertionError(description + " did not become visible, rendered, and foreground-ready: nativeOwned="
				+ nativeOwned + ", paintCompleted="
				+ paintCompleted + ", inspections=" + inspections + ", inspectionPendingOnEdt=" + inspectionPending
				+ ", lastSnapshot=" + snapshot + ", focus=" + focusState()
				+ ", invalidComponents=" + invalidComponents(window) + ", edt=" + edtStack() + ", remainingMs="
				+ TimeUnit.NANOSECONDS.toMillis(Math.max(0L, deadline - System.nanoTime())));
		Toolkit.getDefaultToolkit().sync();
		assertTrue(snapshot.windowBounds().contains(snapshot.contentBounds()),
			description + " content must fit within its native window bounds");
		BufferedImage screenshot = robot.createScreenCapture(snapshot.contentBounds());
		assertTrue(screenshot.getWidth() > 0 && screenshot.getHeight() > 0,
			description + " must have a non-empty on-screen content capture");
		assertTrue(hasRenderedVariation(screenshot), description + " content capture must show rendered UI pixels");
		FutureTask<Boolean> finalJavaFocus = new FutureTask<>(() ->
			KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() == window
				&& window.isShowing() && window.isActive() && window.isFocused());
		EventQueue.invokeLater(finalJavaFocus);
		assertTrue(awaitTask(finalJavaFocus, deadline, description + " final Java focus inspection"),
			description + " lost intended window focus during capture");
		GuiDesktopSessionCoordinator.verifyNativeActivationForeground();
		assertTrue(System.nanoTime() < deadline, description + " rendered readiness exceeded its existing deadline");
	}

	private static void waitForTask(FutureTask<?> task, long deadline) throws Exception {
		long remaining = deadline - System.nanoTime();
		if (remaining <= 0) return;
		try {
			task.get(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(25)), TimeUnit.NANOSECONDS);
		} catch (TimeoutException waitingForEdt) {
			// Keep waiting for the current bounded EDT operation.
		} catch (ExecutionException failure) {
			throw new AssertionError("Swing readiness EDT operation failed", failure.getCause());
		}
	}

	private static <T> T awaitTask(FutureTask<T> task, long deadline, String description) throws Exception {
		if (!completesBy(task, deadline, description))
			throw new AssertionError(description + " exceeded the existing readiness deadline");
		return task.resultNow();
	}

	/**
	 * Waits for {@code task} until {@code deadline} and reports whether it completed.
	 * A task may complete with a {@code null} result, so completion is not read from
	 * the result.
	 */
	private static boolean completesBy(FutureTask<?> task, long deadline, String description) throws Exception {
		while (System.nanoTime() < deadline) {
			long remaining = deadline - System.nanoTime();
			try {
				task.get(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(25)), TimeUnit.NANOSECONDS);
				return true;
			} catch (TimeoutException waitingForEdt) {
				// Keep waiting until the shared readiness deadline.
			} catch (ExecutionException failure) {
				throw new AssertionError(description + " failed", failure.getCause());
			}
		}
		if (!task.isDone() || task.isCancelled()) return false;
		try {
			task.get();
			return true;
		} catch (ExecutionException failure) {
			throw new AssertionError(description + " failed", failure.getCause());
		}
	}

	/**
	 * The deepest invalid components under {@code root}, read off the EDT for a
	 * failure message. A component that is invalidated without a later revalidate
	 * keeps its window invalid; this names where that happened.
	 */
	private static String invalidComponents(Component root) {
		List<String> found = new ArrayList<>();
		collectInvalid(root, root.getClass().getSimpleName(), found);
		return found.isEmpty() ? "none" : String.join(";", found);
	}

	private static boolean collectInvalid(Component component, String path, List<String> found) {
		if (component.isValid()) return false;
		boolean deeper = false;
		if (component instanceof Container container) {
			for (Component child : container.getComponents())
				deeper |= collectInvalid(child, path + "/" + child.getClass().getSimpleName(), found);
		}
		if (!deeper && found.size() < 8) found.add(path);
		return true;
	}

	/** The top of the EDT stack, read off the EDT for a failure message. */
	private static String edtStack() {
		return Thread.getAllStackTraces().entrySet().stream()
			.filter(entry -> entry.getKey().getName().startsWith("AWT-EventQueue"))
			.map(entry -> java.util.Arrays.stream(entry.getValue()).limit(12).map(String::valueOf)
				.collect(java.util.stream.Collectors.joining(" <- ", entry.getKey().getState() + ": ", "")))
			.collect(java.util.stream.Collectors.joining(" | "));
	}

	/** Java focus state read off the EDT for a failure message; the values are only diagnostic. */
	private static String focusState() {
		KeyboardFocusManager focus = KeyboardFocusManager.getCurrentKeyboardFocusManager();
		java.awt.Component owner = focus.getFocusOwner();
		return "activeWindow=" + windowIdentity(focus.getActiveWindow())
			+ ", focusedWindow=" + windowIdentity(focus.getFocusedWindow())
			+ ", focusOwner=" + (owner == null ? "none" : owner.getClass().getName())
			+ ", showingWindows=" + java.util.Arrays.stream(Window.getWindows())
				.filter(Window::isShowing)
				.map(candidate -> windowIdentity(candidate) + (candidate.isAlwaysOnTop() ? "[onTop]" : ""))
				.collect(java.util.stream.Collectors.joining(","));
	}

	private static WindowRenderSnapshot inspectWindow(Window window, Component visibleContent, boolean paintCompleted) {
		boolean windowShowing = window.isShowing();
		boolean contentShowing = visibleContent.isShowing();
		boolean windowValid = window.isValid();
		boolean contentValid = visibleContent.isValid();
		Window activeWindow = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		boolean activeWindowMatches = activeWindow == window;
		boolean windowActive = window.isActive();
		boolean windowFocused = window.isFocused();
		String activeWindowIdentity = windowIdentity(activeWindow);
		String visibleModalBlockers = java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate != window && candidate.isShowing())
			.filter(candidate -> candidate instanceof java.awt.Dialog dialog && dialog.isModal())
			.map(GuiAcceptanceSupport::windowIdentity)
			.collect(java.util.stream.Collectors.joining(","));
		if (!windowShowing || !contentShowing)
			return new WindowRenderSnapshot(false, windowShowing, contentShowing, windowValid, contentValid, false,
				activeWindowMatches, windowActive, windowFocused, activeWindowIdentity, visibleModalBlockers,
				paintCompleted, new Rectangle(), new Rectangle());
		Rectangle windowBounds = window.getBounds();
		Rectangle contentBounds = new Rectangle(visibleContent.getLocationOnScreen(), visibleContent.getSize());
		java.awt.Point windowLocation = window.getLocationOnScreen();
		windowBounds.setLocation(windowLocation);
		boolean sized = hasArea(window.getSize()) && hasArea(visibleContent.getSize());
		boolean active = activeWindowMatches && windowActive && windowFocused;
		boolean ready = windowShowing && contentShowing && contentValid && sized && active && paintCompleted;
		return new WindowRenderSnapshot(ready, windowShowing, contentShowing, windowValid, contentValid, sized,
			activeWindowMatches, windowActive, windowFocused, activeWindowIdentity, visibleModalBlockers,
			paintCompleted, windowBounds, contentBounds);
	}

	private static String windowIdentity(Window window) {
		return window == null ? "none" : window.getClass().getName() + "@"
			+ Integer.toHexString(System.identityHashCode(window));
	}

	private static boolean hasArea(java.awt.Dimension size) {
		return size != null && size.width > 0 && size.height > 0;
	}

	private record WindowRenderSnapshot(boolean ready, boolean showing, boolean contentShowing, boolean windowValid,
		boolean contentValid, boolean sized, boolean activeWindowMatches, boolean windowActive, boolean windowFocused,
		String activeWindowIdentity, String visibleModalBlockers, boolean paintCompleted, Rectangle windowBounds,
		Rectangle contentBounds) { }

	private static boolean hasRenderedVariation(BufferedImage image) {
		int first = image.getRGB(0, 0);
		int stepX = Math.max(1, image.getWidth() / 32);
		int stepY = Math.max(1, image.getHeight() / 32);
		for (int y = 0; y < image.getHeight(); y += stepY) {
			for (int x = 0; x < image.getWidth(); x += stepX) {
				if (image.getRGB(x, y) != first) return true;
			}
		}
		return false;
	}

	/**
	 * Returns screen bounds that can actually receive a physical click on this row.
	 * Run on the EDT immediately before the gesture. Keep a partially visible row in place;
	 * scroll only if the requested row is completely outside the viewport.
	 */
	public static Rectangle visibleListCellOnScreen(JList<?> list, int index) {
		if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("List geometry requires the EDT");
		if (!list.isShowing() || index < 0 || index >= list.getModel().getSize())
			throw new AssertionError("No showing list row " + index + " in " + list.getName());
		Rectangle cell = list.getCellBounds(index, index);
		if (cell == null) throw new AssertionError("No layout for list row " + index);
		Rectangle visible = cell.intersection(list.getVisibleRect());
		if (visible.isEmpty()) {
			list.ensureIndexIsVisible(index);
			cell = list.getCellBounds(index, index);
			visible = cell == null ? new Rectangle() : cell.intersection(list.getVisibleRect());
		}
		if (visible.isEmpty())
			throw new AssertionError("No visible pixels for list row " + index + "; cell=" + cell + ", viewport=" + list.getVisibleRect());
		Point center = new Point(visible.x + visible.width / 2, visible.y + visible.height / 2);
		Window owner = SwingUtilities.getWindowAncestor(list);
		Point local = SwingUtilities.convertPoint(list, center, owner);
		Component target = SwingUtilities.getDeepestComponentAt(owner, local.x, local.y);
		if (target != list && (target == null || !SwingUtilities.isDescendingFrom(target, list)))
			throw new AssertionError("List row " + index + " is covered at " + center + " by " + target);
		Point origin = list.getLocationOnScreen();
		visible.translate(origin.x, origin.y);
		return visible;
	}

	/** Selects a combo-box item by physically clicking its rendered popup row. */
	public static void selectComboBoxItem(Robot robot, JComboBox<?> combo, int index) throws Exception {
		if (combo == null || index < 0 || index >= combo.getItemCount())
			throw new AssertionError("Invalid physical combo-box selection index " + index);
		WindowAcceptanceAssertions.clickComponent(robot, combo);
		await(combo::isPopupVisible, "the physically clicked combo-box dropdown did not open");
		PopupCell target = popupCell(combo, index);
		robot.mouseMove(target.screenPoint().x, target.screenPoint().y);
		robot.waitForIdle();
		AtomicReference<Boolean> pointerOverCell = new AtomicReference<>(false);
		SwingUtilities.invokeAndWait(() -> {
			Point pointer = target.list().getMousePosition();
			pointerOverCell.set(target.list().isShowing() && pointer != null && target.cellBounds().contains(pointer));
		});
		if (!pointerOverCell.get())
			throw new AssertionError("Robot pointer did not enter the target combo popup row; combo=" + combo.getName()
				+ ", index=" + index + ", item=" + target.item() + ", cell=" + target.cellBounds());
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		} finally {
			robot.waitForIdle();
		}
		robot.delay(150);
		await(() -> combo.getSelectedIndex() == index && !combo.isPopupVisible(),
			"physical popup-row click did not select combo item " + index + " (" + target.item() + ")");
	}

	public static String comboState(JComboBox<?> combo) throws Exception {
		AtomicReference<String> state = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			StringBuilder result = new StringBuilder("name=").append(combo.getName())
				.append(" selectedIndex=").append(combo.getSelectedIndex())
				.append(" selectedItem=").append(combo.getSelectedItem())
				.append(" popupVisible=").append(combo.isPopupVisible())
				.append(" focusOwner=").append(focus == null ? "null"
					: focus.getClass().getName() + "/" + focus.getName());
			for (int key : new int[] { KeyEvent.VK_HOME, KeyEvent.VK_DOWN, KeyEvent.VK_ENTER }) {
				javax.swing.KeyStroke stroke = javax.swing.KeyStroke.getKeyStroke(key, 0);
				Object binding = combo.getInputMap(JComponent.WHEN_FOCUSED).get(stroke);
				Object action = binding == null ? null : combo.getActionMap().get(binding);
				result.append(" key[").append(KeyEvent.getKeyText(key)).append("]=" ).append(binding)
					.append('/').append(action == null ? "null" : action.getClass().getName());
			}
			state.set(result.toString());
		});
		return state.get();
	}

	private static PopupCell popupCell(JComboBox<?> combo, int index) throws Exception {
		AtomicReference<PopupCell> cell = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			if (!(combo.getUI().getAccessibleChild(combo, 0) instanceof ComboPopup popup))
				throw new AssertionError("Combo-box UI does not expose its live popup list: " + combo.getUI().getClass());
			JList<?> list = popup.getList();
			if (list == null || list.getModel().getSize() != combo.getItemCount())
				throw new AssertionError("Combo popup list does not match combo model size for " + combo.getName());
			for (int row = 0; row < combo.getItemCount(); row++) {
				if (!Objects.equals(combo.getItemAt(row), list.getModel().getElementAt(row)))
					throw new AssertionError("Combo popup list model differs at row " + row + " for " + combo.getName());
			}
			list.ensureIndexIsVisible(index);
			Rectangle bounds = list.getCellBounds(index, index);
			if (bounds == null || !list.isShowing() || !list.getVisibleRect().contains(bounds))
				throw new AssertionError("Target combo popup row is not rendered: combo=" + combo.getName()
					+ ", index=" + index + ", bounds=" + bounds + ", visible=" + list.getVisibleRect());
			Point location = list.getLocationOnScreen();
			Point center = new Point(location.x + bounds.x + bounds.width / 2,
				location.y + bounds.y + bounds.height / 2);
			cell.set(new PopupCell(list, bounds, center, list.getModel().getElementAt(index)));
		});
		return cell.get();
	}

	private record PopupCell(JList<?> list, Rectangle cellBounds, Point screenPoint, Object item) { }

	/**
	 * Runs Swing cleanup without allowing a native-window/EDT deadlock to hang a
	 * whole GUI test worker forever.  The action is still executed on the EDT;
	 * the timeout only bounds the caller's wait and leaves the failure observable.
	 */
	public static void runOnEdtWithTimeout(Runnable action, String description) throws Exception {
		if (SwingUtilities.isEventDispatchThread()) {
			action.run();
			return;
		}
		FutureTask<Void> task = new FutureTask<>(() -> {
			action.run();
			return null;
		});
		SwingUtilities.invokeLater(task);
		try {
			task.get(5, TimeUnit.SECONDS);
		} catch (TimeoutException exception) {
			task.cancel(true);
			throw new AssertionError(description + " timed out on the EDT", exception);
		} catch (ExecutionException exception) {
			Throwable cause = exception.getCause();
			if (cause instanceof Exception checked) throw checked;
			if (cause instanceof Error error) throw error;
			throw new AssertionError(description + " failed on the EDT", cause);
		}
	}
}
