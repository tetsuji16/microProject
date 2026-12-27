/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import java.util.function.BooleanSupplier;

import javax.swing.Timer;

/** Runs the follow action once, after the table selection has stopped changing. Used on the EDT. */
final class SelectionFollowTrigger {
	static final int SETTLE_MILLIS = 150;

	private final BooleanSupplier enabled;
	private final Timer timer;

	SelectionFollowTrigger(BooleanSupplier enabled, Runnable follow) {
		this.enabled = enabled;
		timer = new Timer(SETTLE_MILLIS, event -> {
			if (enabled.getAsBoolean())
				follow.run();
		});
		timer.setRepeats(false);
	}

	void selectionChanged() {
		if (enabled.getAsBoolean())
			timer.restart();
	}

	void cancel() {
		timer.stop();
	}
}
