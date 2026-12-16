/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.ui.util;

import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;

import javax.swing.SwingUtilities;

import com.microproject.util.ModelThreadDispatcher;

/** Makes Swing's event dispatch thread the model thread; found by {@link java.util.ServiceLoader} (#2569). */
public final class SwingModelThreadDispatcher implements ModelThreadDispatcher {
	@Override
	public boolean isModelThread() {
		return SwingUtilities.isEventDispatchThread();
	}

	@Override
	public void runAndWait(Runnable task) throws InterruptedException, ExecutionException {
		if (SwingUtilities.isEventDispatchThread()) {
			task.run();
			return;
		}
		try {
			SwingUtilities.invokeAndWait(task);
		} catch (InvocationTargetException failure) {
			throw new ExecutionException(failure.getCause());
		}
	}

	@Override
	public void acquireWhileProcessingEvents(Semaphore semaphore) {
		if (semaphore.tryAcquire()) return;
		if (!SwingUtilities.isEventDispatchThread()) {
			semaphore.acquireUninterruptibly();
			return;
		}
		SecondaryLoop loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
		Thread waiter = new Thread(() -> {
			semaphore.acquireUninterruptibly();
			// Posted rather than called directly so it runs only after the EDT has entered the loop.
			SwingUtilities.invokeLater(loop::exit);
		}, "model-thread-permit-wait");
		waiter.setDaemon(true);
		waiter.start();
		loop.enter();
	}
}
