/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.session.LocalSession;
import com.microproject.session.SaveOptions;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;

/**
 * A workspace rebuild (locale change, Refresh) tears down the old window with
 * GraphicManager.cleanUp, which calls {@link JobQueue#cancel()} on the queue that
 * SessionFactory also uses for saves, while the projects stay open. A save the
 * user pressed while a load still held the critical section must still run.
 */
class JobQueuePendingSaveCancellationTest {
	@BeforeEach
	void installSwingDispatcher() {
		UiDispatch.setDispatcher(new UiDispatcher() {
			@Override public void invokeLater(Runnable task) { SwingUtilities.invokeLater(task); }
			@Override public boolean isDispatchThread() { return SwingUtilities.isEventDispatchThread(); }
		});
	}

	@AfterEach
	void restoreDispatcher() {
		UiDispatch.setDispatcher(null);
	}

	@Test
	void saveWaitingBehindALoadStillRunsWhenTheWindowQueueIsCancelled() throws Exception {
		CountDownLatch saveWaiting = new CountDownLatch(1);
		AtomicReference<String> saveAdmissionThread = new AtomicReference<>();
		JobQueue queue = new JobQueue("GraphicManager", false) {
			@Override public boolean tryBeginCriticalSection(Job job) {
				if ("saveProject".equals(job.getName())) {
					saveAdmissionThread.set(Thread.currentThread().getName());
					saveWaiting.countDown();
				}
				return super.tryBeginCriticalSection(job);
			}
		};
		LocalSession session = new LocalSession();
		session.setJobQueue(queue);

		CountDownLatch loadRunning = new CountDownLatch(1);
		CountDownLatch releaseLoad = new CountDownLatch(1);
		Job load = new Job(queue, "loadProject", "Loading...", false);
		load.addRunnable(new JobRunnable("load holding the critical section") {
			@Override public Object run() throws Exception {
				loadRunning.countDown();
				assertTrue(releaseLoad.await(10, TimeUnit.SECONDS));
				return null;
			}
		});

		// The production save job, with a witness for the write step.
		Job save = session.getSaveProjectJob(List.of(), new SaveOptions());
		assertNotNull(save);
		AtomicInteger writes = new AtomicInteger();
		CountDownLatch saveDone = new CountDownLatch(1);
		save.addRunnable(new JobRunnable("write witness") {
			@Override public Object run() {
				writes.incrementAndGet();
				return null;
			}
		});
		save.addCompletionRunnable(saveDone::countDown);

		try {
			// Both requests come from the EDT, as Open and Save do, so each is admitted on a
			// "_scheduler" thread rather than in the JobQueue thread group.
			SwingUtilities.invokeAndWait(() -> queue.schedule(load));
			assertTrue(loadRunning.await(5, TimeUnit.SECONDS));
			SwingUtilities.invokeAndWait(() -> session.schedule(save));
			assertTrue(saveWaiting.await(5, TimeUnit.SECONDS));
			assertEquals("saveProject_scheduler", saveAdmissionThread.get());
			assertEquals(Thread.State.NEW, save.getState(), "the save worker has not started");
			assertTrue(queue.hasExecutingJobs());

			// GraphicManager.cleanUp(...) runs on the EDT and cancels its queue.
			SwingUtilities.invokeAndWait(queue::cancel);
		} finally {
			releaseLoad.countDown();
		}

		assertTrue(saveDone.await(10, TimeUnit.SECONDS));
		assertFalse(save.isCanceled(), "closing the window must not cancel a save that is waiting its turn");
		assertEquals(1, writes.get(), "the waiting save must still write");
	}
}
