/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import org.junit.jupiter.api.Test;

import com.microproject.util.ModelThread;

/**
 * The exchange tests exercise merged MPO operations against the event dispatch
 * thread, as the application does; this fails if that registration is lost (#2569).
 */
class ModelThreadRegistrationTest {
	@Test
	void exchangeTestsUseTheEventDispatchThread() {
		assertInstanceOf(EdtModelThreadDispatcher.class, ModelThread.dispatcher());
	}
}
