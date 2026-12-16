/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.util.ModelThread;

/** With the user interface on the class path, the event dispatch thread owns the model (#2569). */
class SwingModelThreadDispatcherTest {
	@Test
	void theUserInterfaceSuppliesTheEventDispatchThread() throws Exception {
		assertInstanceOf(SwingModelThreadDispatcher.class, ModelThread.dispatcher());
		assertFalse(ModelThread.isModelThread());
		AtomicBoolean onEdt = new AtomicBoolean();
		SwingUtilities.invokeAndWait(() -> onEdt.set(ModelThread.isModelThread()));
		assertTrue(onEdt.get());
	}

	@Test
	void workFromAnotherThreadRunsOnTheEventDispatchThread() throws Exception {
		AtomicBoolean ranOnEdt = new AtomicBoolean();
		ModelThread.runAndWait(() -> ranOnEdt.set(SwingUtilities.isEventDispatchThread()));
		assertTrue(ranOnEdt.get());

		IllegalStateException failure = new IllegalStateException("boom");
		ExecutionException reported = assertThrows(ExecutionException.class, () -> ModelThread.runAndWait(() -> {
			throw failure;
		}));
		assertSame(failure, reported.getCause());
	}

	@Test
	void waitingOnTheEventDispatchThreadKeepsProcessingEvents() throws Exception {
		Semaphore guard = new Semaphore(1);
		guard.acquire();
		CountDownLatch acquired = new CountDownLatch(1);
		AtomicReference<Throwable> edtFailure = new AtomicReference<>();
		SwingUtilities.invokeLater(() -> {
			try {
				ModelThread.acquireWhileProcessingEvents(guard);
			} catch (Throwable failure) {
				edtFailure.set(failure);
			} finally {
				acquired.countDown();
			}
		});
		Thread.sleep(200); // let the EDT reach the wait
		// The holder needs the EDT before it releases; this would deadlock if the wait blocked it.
		ModelThread.runAndWait(() -> { });
		guard.release();
		assertTrue(acquired.await(30, TimeUnit.SECONDS), "the EDT takes the permit once it is released");
		assertNull(edtFailure.get());
		assertFalse(guard.tryAcquire(), "the EDT holds the only permit");
	}
}
