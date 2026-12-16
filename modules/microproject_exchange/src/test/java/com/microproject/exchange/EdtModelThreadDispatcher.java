/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.exchange;

import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;

import javax.swing.SwingUtilities;

import com.microproject.util.ModelThreadDispatcher;

/**
 * The event dispatch thread as the model thread for exchange tests, as the
 * user interface's own dispatcher does in the application (#2569).  exchange
 * cannot see that class, so its tests register this one through
 * {@code META-INF/services}.
 */
public final class EdtModelThreadDispatcher implements ModelThreadDispatcher {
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
			SwingUtilities.invokeLater(loop::exit);
		}, "test-model-thread-permit-wait");
		waiter.setDaemon(true);
		waiter.start();
		loop.enter();
	}
}
