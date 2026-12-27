/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import java.util.function.Consumer;

/** Owns the optional action that replaces the current application shell. */
final class ApplicationRestartCoordinator {
	private Consumer<FormDrafts> restartAction;

	/** @param restartAction receives the input that the new shell has to show again */
	void setRestartAction(Consumer<FormDrafts> restartAction) {
		this.restartAction = restartAction;
	}

	boolean restart(FormDrafts drafts) {
		if (restartAction == null)
			return false;
		restartAction.accept(drafts);
		return true;
	}
}
