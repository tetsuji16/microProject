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
		GraphicsConfiguration configuration = window.getGraphicsConfiguration();
		if (configuration == null) {
			return;
		}

		Rectangle usable = new Rectangle(configuration.getBounds());
		Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
		usable.x += insets.left;
		usable.y += insets.top;
		usable.width -= insets.left + insets.right;
		usable.height -= insets.top + insets.bottom;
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

	static void installResizeGuard(Window window) {
		for (var listener : window.getComponentListeners()) {
			if (listener instanceof UsableBoundsGuard)
				return;
		}
		window.addComponentListener(new UsableBoundsGuard(window));
	}

	private static final class UsableBoundsGuard extends ComponentAdapter {
		private static final int SETTLE_DELAY_MILLIS = 160;
		private final Window window;
		private final NormalBoundsSnapshot normalBounds;
		private final Timer settleTimer;
		private final WindowStateListener stateListener;
		private final WindowListener closeListener;

		private UsableBoundsGuard(Window window) {
			this.window = window;
			normalBounds = new NormalBoundsSnapshot(window.getBounds(), isMaximized(window));
			settleTimer = new Timer(SETTLE_DELAY_MILLIS,
				ignored -> settleGeometry());
			settleTimer.setRepeats(false);
			if (window instanceof Frame frame) {
				stateListener = event -> {
					normalBounds.stateChanged(isMaximized(frame));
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

		/** Stops the pending settle timer and detaches every listener this guard added. */
		private void release() {
			settleTimer.stop();
			window.removeComponentListener(this);
			window.removeWindowListener(closeListener);
			if (stateListener != null && window instanceof Frame frame) {
				frame.removeWindowStateListener(stateListener);
			}
		}

		private void settleGeometry() {
			Rectangle restoreBounds = normalBounds.settled(isMaximized(window), window.getBounds());
			if (restoreBounds != null) {
				window.setBounds(restoreBounds);
			}
			WindowBoundsSupport.fitWithinUsableScreen(window);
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
		private boolean maximized;
		private boolean restorePending;

		NormalBoundsSnapshot(Rectangle initialBounds, boolean initiallyMaximized) {
			bounds = new Rectangle(initialBounds);
			maximized = initiallyMaximized;
		}

		void stateChanged(boolean nowMaximized) {
			if (nowMaximized && !maximized) {
				restorePending = false;
			} else if (!nowMaximized && maximized) {
				restorePending = true;
			}
			maximized = nowMaximized;
		}

		void geometryChanged(boolean nowMaximized, Rectangle currentBounds) {
			if (nowMaximized) {
				maximized = true;
				return;
			}
			if (maximized) {
				restorePending = true;
				maximized = false;
			}
			if (!restorePending) {
				bounds = new Rectangle(currentBounds);
			}
		}

		Rectangle settled(boolean nowMaximized, Rectangle currentBounds) {
			if (nowMaximized) {
				maximized = true;
				return null;
			}
			if (restorePending) {
				restorePending = false;
				maximized = false;
				return new Rectangle(bounds);
			}
			maximized = false;
			bounds = new Rectangle(currentBounds);
			return null;
		}
	}

	/** Lowers a minimum size to the bounds that fit the screen, so that AWT accepts those bounds. */
	static Dimension fittedMinimum(Dimension minimum, Rectangle fitted) {
		return new Dimension(Math.min(minimum.width, fitted.width), Math.min(minimum.height, fitted.height));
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
