/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.util;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;

/**
 * The thread that owns the live project model.  A user interface supplies its
 * own (Swing's event dispatch thread) through {@link java.util.ServiceLoader};
 * without one, the calling thread owns the model (#2569).
 */
public interface ModelThreadDispatcher {
	/** Whether the current thread is the model thread. */
	boolean isModelThread();

	/**
	 * Runs {@code task} on the model thread and waits for it.  On the model
	 * thread the task runs inline and its failures propagate unchanged; run
	 * elsewhere, a failure is reported as an {@link ExecutionException} whose
	 * cause is what the task threw.
	 */
	void runAndWait(Runnable task) throws InterruptedException, ExecutionException;

	/**
	 * Acquires one permit of {@code semaphore} on the model thread without
	 * freezing it: events keep being processed while the permit is awaited,
	 * so a holder that needs the model thread before it releases can finish.
	 */
	void acquireWhileProcessingEvents(Semaphore semaphore);
}
