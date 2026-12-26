/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.theme;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;

import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.FlatUiSupport;

/**
 * Switches the dark/light theme of all open windows at run time.
 *
 * <p>{@link #applyTheme(boolean)} re-installs the look and feel and the
 * microProject tokens, updates the UI of every window, and finally notifies
 * listeners so that components holding cached icons can refresh them. Colors
 * need no work here: defaults are UI resources, and components keep any other
 * theme color as a {@link ThemeColor}.
 */
public final class ThemeManager {
	private static final Logger logger = Logger.getLogger(ThemeManager.class.getName());
	private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private static volatile int themeRevision;
	/** Whether the dark theme was the last one applied to a view that can be shown again later. */
	private static final String APPLIED_DARK_PROPERTY = "MicroProject.appliedDarkTheme";

	private ThemeManager() {
	}

	/** Registers a listener that runs on the EDT after every theme switch. Remove it explicitly. */
	public static void addThemeListener(Runnable listener) {
		if (listener != null)
			listeners.add(listener);
	}

	public static void removeThemeListener(Runnable listener) {
		listeners.remove(listener);
	}

	/**
	 * Runs {@code listener} on theme switches only while {@code component} is
	 * displayable; it is unregistered again when the component is removed, so
	 * no leak is possible. A component that returns after a switch is told then.
	 */
	public static void bindToComponent(JComponent component, Runnable themeChange) {
		boolean[] appliedDark = { isDark() };
		Runnable listener = () -> {
			appliedDark[0] = isDark();
			themeChange.run();
		};
		component.addHierarchyListener(event -> {
			if ((event.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) == 0)
				return;
			if (component.isDisplayable()) {
				if (!listeners.contains(listener))
					listeners.add(listener);
				if (appliedDark[0] != isDark())
					listener.run(); // the theme changed while the component was removed
			} else {
				listeners.remove(listener);
			}
		});
		if (component.isDisplayable())
			addThemeListener(listener);
	}

	public static boolean isDark() {
		return FlatUiSupport.isDarkTheme();
	}

	/**
	 * Monotonic counter bumped on every switch. Components that are cached outside
	 * the window trees (row popups, for instance) compare it to refresh themselves
	 * lazily, because no window traversal ever reaches them.
	 */
	public static int getThemeRevision() {
		return themeRevision;
	}

	/**
	 * Refreshes a component that lives outside every window tree, such as a row
	 * popup cached on its table. Its look and feel defaults are those of the theme
	 * it was last updated with, because no window traversal reaches it.
	 */
	public static void refreshComponentOutsideWindowTree(JComponent component) {
		if (component == null)
			return;
		SwingUtilities.updateComponentTreeUI(component);
		component.repaint();
	}

	/**
	 * Call before a view that is kept while it is not shown is added to its window again.
	 * No window traversal reaches it in between, so it may still have the other theme.
	 */
	public static void refreshReattachedView(Component view) {
		if (!(view instanceof JComponent component))
			return;
		Object appliedDark = component.getClientProperty(APPLIED_DARK_PROPERTY);
		if (appliedDark != null && !appliedDark.equals(isDark()))
			refreshComponentOutsideWindowTree(component);
		component.putClientProperty(APPLIED_DARK_PROPERTY, isDark());
	}

	/** Applies the theme to the whole application. Safe to call from any thread. */
	public static void applyTheme(boolean dark) {
		if (SwingUtilities.isEventDispatchThread()) {
			doApply(dark);
			return;
		}
		try {
			SwingUtilities.invokeAndWait(() -> doApply(dark));
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		} catch (InvocationTargetException ex) {
			logger.log(Level.WARNING, "Theme switch failed", ex.getCause());
		}
	}

	private static void doApply(boolean dark) {
		FlatLafSupport.reapplyLookAndFeel(dark);
		// Caches that compare the revision must see it only once the new colours are in place.
		themeRevision++;
		FlatUiSupport.updateAllWindowTrees();
		Window[] windows = Window.getWindows();
		for (Window window : windows)
			markApplied(window);
		for (Runnable listener : new ArrayList<>(listeners)) {
			try {
				listener.run();
			} catch (RuntimeException ex) {
				logger.log(Level.WARNING, "Theme listener failed", ex);
			}
		}
		for (Window window : windows) {
			window.invalidate();
			window.validate();
			window.repaint();
		}
	}

	/** Kept views inside a window were just updated, so showing them again needs no refresh. */
	private static void markApplied(Component component) {
		if (component instanceof JComponent view && view.getClientProperty(APPLIED_DARK_PROPERTY) != null)
			view.putClientProperty(APPLIED_DARK_PROPERTY, isDark());
		if (component instanceof Container container)
			for (Component child : container.getComponents())
				markApplied(child);
	}
}
