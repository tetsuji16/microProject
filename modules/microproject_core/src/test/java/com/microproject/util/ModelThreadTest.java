/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

/** Without a user interface on the class path the calling thread owns the model (#2569). */
class ModelThreadTest {
	@Test
	void coreAloneUsesTheCallingThread() {
		assertSame(ModelThread.CALLING_THREAD, ModelThread.dispatcher());
		assertTrue(ModelThread.isModelThread());
	}

	@Test
	void runAndWaitRunsInlineAndLetsFailuresThrough() throws Exception {
		AtomicReference<Thread> ranOn = new AtomicReference<>();
		ModelThread.runAndWait(() -> ranOn.set(Thread.currentThread()));
		assertSame(Thread.currentThread(), ranOn.get());

		IllegalStateException failure = new IllegalStateException("boom");
		assertSame(failure, assertThrows(IllegalStateException.class, () -> ModelThread.runAndWait(() -> {
			throw failure;
		})));
	}

	@Test
	void acquireWaitsForTheHolderToRelease() throws Exception {
		Semaphore guard = new Semaphore(1);
		guard.acquire();
		CountDownLatch acquired = new CountDownLatch(1);
		Thread waiter = new Thread(() -> {
			ModelThread.acquireWhileProcessingEvents(guard);
			acquired.countDown();
		}, "model-thread-test-waiter");
		waiter.setDaemon(true);
		waiter.start();
		assertFalse(acquired.await(200, TimeUnit.MILLISECONDS), "the permit is still held");
		guard.release();
		assertTrue(acquired.await(10, TimeUnit.SECONDS), "the waiter takes the released permit");
		assertFalse(guard.tryAcquire(), "the waiter holds the only permit");
	}
}
