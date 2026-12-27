/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class ApplicationRestartCoordinatorTest {
	@Test
	void restartIsUnavailableUntilAHandlerIsInstalled() {
		assertFalse(new ApplicationRestartCoordinator().restart(null));
	}

	@Test
	void restartInvokesTheInstalledApplicationActionOnce() {
		ApplicationRestartCoordinator coordinator = new ApplicationRestartCoordinator();
		AtomicInteger restartCount = new AtomicInteger();
		coordinator.setRestartAction(drafts -> restartCount.incrementAndGet());

		assertTrue(coordinator.restart(null));
		assertEquals(1, restartCount.get());
	}
}
