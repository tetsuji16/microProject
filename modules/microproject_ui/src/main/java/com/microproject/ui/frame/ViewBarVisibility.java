/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.prefs.Preferences;

/** Whether the View Bar is shown: one user-scoped choice that every open window follows. */
final class ViewBarVisibility {
	private static final String KEY = "viewBarVisible";
	private static ViewBarVisibility shared;

	private final Preferences node;
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

	ViewBarVisibility(Preferences node) {
		this.node = node;
	}

	static synchronized ViewBarVisibility shared() {
		if (shared == null)
			shared = new ViewBarVisibility(Preferences.userNodeForPackage(ViewBarVisibility.class));
		return shared;
	}

	/** Lets a test keep its choice out of the user's preferences; {@code null} restores them. */
	static synchronized void replaceShared(ViewBarVisibility replacement) {
		shared = replacement;
	}

	boolean isVisible() {
		return node.getBoolean(KEY, false);
	}

	void setVisible(boolean visible) {
		if (visible == isVisible())
			return;
		node.putBoolean(KEY, visible);
		listeners.forEach(Runnable::run);
	}

	void addListener(Runnable listener) {
		listeners.add(listener);
	}

	void removeListener(Runnable listener) {
		listeners.remove(listener);
	}
}
