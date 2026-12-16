/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.util;

import java.util.Iterator;
import java.util.ServiceLoader;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;

/**
 * Finds the {@link ModelThreadDispatcher} once.  The first one that
 * {@link ServiceLoader} offers wins; with none on the class path the calling
 * thread is the model thread, which suits headless use (#2569).
 */
public final class ModelThread {
	/** Used when no user interface supplies a dispatcher: every thread may change the model. */
	static final ModelThreadDispatcher CALLING_THREAD = new ModelThreadDispatcher() {
		@Override
		public boolean isModelThread() {
			return true;
		}

		@Override
		public void runAndWait(Runnable task) {
			task.run();
		}

		@Override
		public void acquireWhileProcessingEvents(Semaphore semaphore) {
			semaphore.acquireUninterruptibly();
		}
	};

	private static final ModelThreadDispatcher DISPATCHER = load();

	private ModelThread() {
	}

	private static ModelThreadDispatcher load() {
		Iterator<ModelThreadDispatcher> found = ServiceLoader.load(ModelThreadDispatcher.class).iterator();
		return found.hasNext() ? found.next() : CALLING_THREAD;
	}

	/** The dispatcher in use. */
	public static ModelThreadDispatcher dispatcher() {
		return DISPATCHER;
	}

	/** @see ModelThreadDispatcher#isModelThread() */
	public static boolean isModelThread() {
		return DISPATCHER.isModelThread();
	}

	/** @see ModelThreadDispatcher#runAndWait(Runnable) */
	public static void runAndWait(Runnable task) throws InterruptedException, ExecutionException {
		DISPATCHER.runAndWait(task);
	}

	/** @see ModelThreadDispatcher#acquireWhileProcessingEvents(Semaphore) */
	public static void acquireWhileProcessingEvents(Semaphore semaphore) {
		DISPATCHER.acquireWhileProcessingEvents(semaphore);
	}
}
