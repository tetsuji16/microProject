/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.util.UiDispatch;

/**
 * Dispatches deferred model work on the Swing thread, as the application does. Without it
 * {@code Project.initialize} recalculates on a background thread, which rebuilds the columns of a time-phased
 * table while the test reads them (#3527).
 */
public final class SwingDispatchExtension implements BeforeAllCallback, AfterAllCallback {
	@Override
	public void beforeAll(ExtensionContext context) {
		UiDispatch.setDispatcher(new SwingUiDispatcher());
	}

	@Override
	public void afterAll(ExtensionContext context) {
		UiDispatch.setDispatcher(null);
	}
}
