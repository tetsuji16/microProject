/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.shell;

import java.awt.Dimension;
import java.awt.Frame;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.awt.event.WindowStateListener;

import javax.swing.Timer;

/** Keeps windows reachable inside their monitor's usable work area. */
public final class WindowBoundsSupport {
	private WindowBoundsSupport() {
	}

	/**
	 * Shrinks and moves a normal window when its current bounds extend outside
	 * the usable area of its current monitor. Maximized windows remain owned by
	 * the native window manager.
	 */
	public static void fitWithinUsableScreen(Window window) {
		if (window == null || GraphicsEnvironment.isHeadless() || isMaximized(window)) {
			return;
		}
		installResizeGuard(window);
		Rectangle usable = usableWorkArea(window);
		if (usable.width <= 0 || usable.height <= 0) {
			return;
		}

		Rectangle fitted = fittedBounds(window.getBounds(), usable);
		if (!fitted.equals(window.getBounds())) {
			// AbstractDialog locks its packed size as a minimum. Lower that floor
			// when the monitor cannot fit the packed dialog, otherwise AWT ignores
			// the smaller bounds and leaves scrollable content clipped off-screen.
			Dimension minimum = window.getMinimumSize();
			Dimension fittedMinimum = fittedMinimum(minimum, fitted);
			if (!fittedMinimum.equals(minimum)) window.setMinimumSize(fittedMinimum);
			window.setBounds(fitted);
		}
	}

	/** Work area of the window's own monitor, in the same logical coordinates as its bounds. */
	public static Rectangle usableWorkArea(Window window) {
		GraphicsConfiguration configuration = window.getGraphicsConfiguration();
		if (configuration == null) return new Rectangle();
		Rectangle usable = new Rectangle(configuration.getBounds());
		Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
		usable.x += insets.left;
		usable.y += insets.top;
		usable.width -= insets.left + insets.right;
		usable.height -= insets.top + insets.bottom;
		return usable;
	}

	static void installResizeGuard(Window window) {
		resizeGuard(window);
	}

	private static UsableBoundsGuard resizeGuard(Window window) {
		for (var listener : window.getComponentListeners()) {
			if (listener instanceof UsableBoundsGuard guard) return guard;
		}
		UsableBoundsGuard guard = new UsableBoundsGuard(window);
		window.addComponentListener(guard);
		return guard;
	}

	/** The normal floor, even while an explicit arrangement has temporarily fitted a smaller cell. */
	public static Dimension normalArrangementMinimum(Window window) {
		return resizeGuard(window).normalArrangementMinimum();
	}

	/** Apply an explicit arrangement; unlike ordinary resizing this can fit a smaller cell. */
	public static void arrangeWindow(Window window, Rectangle bounds, boolean restoreWithoutFocus) {
		resizeGuard(window).arrange(bounds, restoreWithoutFocus);
	}

	private static final class UsableBoundsGuard extends ComponentAdapter {
		private static final int SETTLE_DELAY_MILLIS = 160;
		private final Window window;
		private final NormalBoundsSnapshot normalBounds;
		private final Timer settleTimer;
		private final WindowStateListener stateListener;
		private final WindowListener closeListener;
		private Dimension arrangementMinimum;
		private boolean arrangementFocusSuppressed;

		private UsableBoundsGuard(Window window) {
			this.window = window;
			normalBounds = new NormalBoundsSnapshot(window.getBounds(), isMaximized(window));
			settleTimer = new Timer(SETTLE_DELAY_MILLIS,
				ignored -> settleGeometry());
			settleTimer.setRepeats(false);
			if (window instanceof Frame frame) {
				stateListener = event -> {
					normalBounds.stateChanged(isMaximized(frame), frame.getBounds());
					settleTimer.restart();
				};
				frame.addWindowStateListener(stateListener);
			} else {
				stateListener = null;
			}
			closeListener = new WindowAdapter() {
				@Override
				public void windowClosed(WindowEvent event) {
					release();
				}
			};
			window.addWindowListener(closeListener);
		}

		private Dimension normalArrangementMinimum() {
			return arrangementMinimum == null ? window.getMinimumSize() : new Dimension(arrangementMinimum);
		}

		private void arrange(Rectangle bounds, boolean restoreWithoutFocus) {
			if (!restoreWithoutFocus) restoreArrangementFocusability();
			Dimension normal = normalArrangementMinimum();
			Dimension fitted = fittedMinimum(normal, bounds);
			arrangementMinimum = normal.equals(fitted) ? null : normal;
			if (!window.getMinimumSize().equals(fitted)) window.setMinimumSize(fitted);
			boolean restoring = window instanceof Frame frame && frame.getExtendedState() != Frame.NORMAL;
			try {
				if (restoring && restoreWithoutFocus && window.getFocusableWindowState()) {
					// Native deiconification may asynchronously activate/raise a peer
					// even after the command's owning frame was brought to front.
					// Keep only that background restore non-focusable until the
					// existing native geometry settle, then return its normal policy.
					arrangementFocusSuppressed = true;
					window.setFocusableWindowState(false);
				}
				if (restoring) ((Frame) window).setExtendedState(Frame.NORMAL);
				normalBounds.arrangementRequested(bounds, restoring);
				window.setBounds(bounds);
				settleTimer.restart();
			} catch (RuntimeException | Error failure) {
				restoreArrangementFocusability();
				throw failure;
			}
		}

		private void restoreArrangementFocusability() {
			if (!arrangementFocusSuppressed) return;
			arrangementFocusSuppressed = false;
			window.setFocusableWindowState(true);
		}

		/** Regain each ordinary minimum dimension only once the normal-size window can accept it. */
		private void restoreArrangementMinimum() {
			if (arrangementMinimum == null || isMaximized(window)) return;
			Dimension current = window.getMinimumSize();
			Rectangle actual = window.getBounds();
			Dimension restored = restoredMinimum(current, arrangementMinimum, actual);
			if (!restored.equals(current)) window.setMinimumSize(restored);
			if (restored.equals(arrangementMinimum)) arrangementMinimum = null;
		}

		/** Stops the pending settle timer and detaches every listener this guard added. */
		private void release() {
			settleTimer.stop();
			restoreArrangementFocusability();
			window.removeComponentListener(this);
			window.removeWindowListener(closeListener);
			if (stateListener != null && window instanceof Frame frame) {
				frame.removeWindowStateListener(stateListener);
			}
		}

		private void settleGeometry() {
			try {
				Rectangle restoreBounds = normalBounds.settled(isMaximized(window), window.getBounds());
				if (restoreBounds != null) {
					window.setBounds(restoreBounds);
				}
				WindowBoundsSupport.fitWithinUsableScreen(window);
				// A native restore may still report maximized geometry while applying
				// its normal target. Keep the compact minimum until that target settles.
				if (restoreBounds == null) restoreArrangementMinimum();
			} finally {
				restoreArrangementFocusability();
			}
		}

		@Override
		public void componentShown(ComponentEvent event) {
			// The native peer and its work-area geometry are authoritative only
			// after the window is shown. Re-clamp now, before the user can interact
			// with a dialog whose packed bounds exceeded the usable screen.
			WindowBoundsSupport.fitWithinUsableScreen(window);
		}

		@Override
		public void componentResized(ComponentEvent event) {
			// Native maximize/restore transitions may publish temporary full-work-area
			// bounds; clamp only after the window manager's geometry has settled.
			normalBounds.geometryChanged(isMaximized(window), window.getBounds());
			settleTimer.restart();
		}

		@Override
		public void componentMoved(ComponentEvent event) {
			normalBounds.geometryChanged(isMaximized(window), window.getBounds());
			settleTimer.restart();
		}
	}

	static final class NormalBoundsSnapshot {
		private Rectangle bounds;
		private Rectangle lastMaximizedBounds;
		private boolean maximized;
		private boolean restorePending;
		private boolean explicitRestorePending;
		private boolean restoredTargetObserved;

		NormalBoundsSnapshot(Rectangle initialBounds, boolean initiallyMaximized) {
			bounds = new Rectangle(initialBounds);
			maximized = initiallyMaximized;
		}

		void arrangementRequested(Rectangle target, boolean restoring) {
			bounds = new Rectangle(target);
			maximized = false;
			restorePending = restoring || restorePending || restoredTargetObserved;
			explicitRestorePending = restorePending;
			restoredTargetObserved = false;
		}

		void stateChanged(boolean nowMaximized, Rectangle currentBounds) {
			updateState(nowMaximized);
			if (nowMaximized) rememberMaximizedGeometry(currentBounds);
			else acknowledgeRestoreTarget(currentBounds);
		}

		private void updateState(boolean nowMaximized) {
			if (nowMaximized && !maximized) {
				clearRestore();
				lastMaximizedBounds = null;
			} else if (!nowMaximized && maximized) {
				restorePending = true;
			}
			maximized = nowMaximized;
		}

		private void rememberMaximizedGeometry(Rectangle currentBounds) {
			// The state flag can change before native geometry leaves the saved normal
			// rectangle; do not mistake that original rectangle for a maximized one.
			if (!bounds.equals(currentBounds))
				lastMaximizedBounds = new Rectangle(currentBounds);
		}

		private void acknowledgeRestoreTarget(Rectangle currentBounds) {
			if (restorePending && !explicitRestorePending && bounds.equals(currentBounds)) {
				// The saved normal geometry has been observed on the restored native peer.
				// Any subsequent ordinary resize must now be honored, even before the
				// existing geometry-settle timer fires. Explicit tiling still owns its
				// requested target until the native transition settles.
				restorePending = false;
				restoredTargetObserved = true;
			}
		}

		private boolean lateMaximizedGeometry(Rectangle currentBounds) {
			return restoredTargetObserved && currentBounds.equals(lastMaximizedBounds);
		}

		private void clearRestore() {
			restorePending = false;
			explicitRestorePending = false;
			restoredTargetObserved = false;
		}

		void geometryChanged(boolean nowMaximized, Rectangle currentBounds) {
			stateChanged(nowMaximized, currentBounds);
			if (!nowMaximized && !restorePending && !lateMaximizedGeometry(currentBounds)) {
				bounds = new Rectangle(currentBounds);
			}
		}

		Rectangle settled(boolean nowMaximized, Rectangle currentBounds) {
			stateChanged(nowMaximized, currentBounds);
			if (nowMaximized) return null;
			boolean restore = restorePending || lateMaximizedGeometry(currentBounds);
			clearRestore();
			if (restore) return new Rectangle(bounds);
			bounds = new Rectangle(currentBounds);
			return null;
		}
	}

	/** Lowers a minimum size to the bounds that fit the screen, so that AWT accepts those bounds. */
	static Dimension fittedMinimum(Dimension minimum, Rectangle fitted) {
		return new Dimension(Math.min(minimum.width, fitted.width), Math.min(minimum.height, fitted.height));
	}

	static Dimension restoredMinimum(Dimension current, Dimension normal, Rectangle actual) {
		return new Dimension(actual.width >= normal.width ? normal.width : current.width,
			actual.height >= normal.height ? normal.height : current.height);
	}

	public static Rectangle fittedBounds(Rectangle bounds, Rectangle usable) {
		Rectangle fitted = new Rectangle(bounds);
		fitted.width = Math.min(fitted.width, usable.width);
		fitted.height = Math.min(fitted.height, usable.height);
		fitted.x = Math.max(usable.x, Math.min(fitted.x, usable.x + usable.width - fitted.width));
		fitted.y = Math.max(usable.y, Math.min(fitted.y, usable.y + usable.height - fitted.height));
		return fitted;
	}

	private static boolean isMaximized(Window window) {
		return window instanceof Frame frame && (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0;
	}
}
