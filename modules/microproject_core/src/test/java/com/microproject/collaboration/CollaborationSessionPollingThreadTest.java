/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.collaboration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Polling runs on a scheduled executor thread that is released when the session stops. */
class CollaborationSessionPollingThreadTest {
	private static final String THREAD_PREFIX = "microproject-collaboration-";

	@TempDir
	Path tempDir;

	@Test
	void pollingRunsOnExecutorThreadNotTimerAndStopReleasesIt() throws Exception {
		Path projectFile = Files.createFile(tempDir.resolve("polling-thread.mpo"));
		CollaborationSession session = new CollaborationSession(null, projectFile.toString(), "alice");
		try {
			session.start();
			List<Thread> threads = pollingThreads();
			assertEquals(1, threads.size(), "one polling thread per started session");
			assertTrue(threads.get(0).isDaemon());
			assertFalse(threads.get(0).getClass().getName().equals("java.util.TimerThread"),
				"polling must not run on a java.util.Timer thread");
		} finally {
			session.stop();
		}
		assertNoPollingThreads();
	}

	@Test
	void stopAndAwaitCloseReleasesPollingThreadAndRepeatedSessionsLeaveNone() throws Exception {
		Path projectFile = Files.createFile(tempDir.resolve("polling-repeat.mpo"));
		for (int cycle = 0; cycle < 5; cycle++) {
			CollaborationSession session = new CollaborationSession(null, projectFile.toString(), "alice");
			session.start();
			session.start(); // a second start must not add a second thread
			assertEquals(1, pollingThreads().size());
			assertTrue(session.stopAndAwaitClose(3_000L));
			assertNoPollingThreads();
		}
	}

	@Test
	void stoppingASessionThatNeverStartedCreatesNoThread() throws Exception {
		Path projectFile = Files.createFile(tempDir.resolve("polling-never-started.mpo"));
		CollaborationSession session = new CollaborationSession(null, projectFile.toString(), "alice");
		session.stop();
		session.stop();
		assertNoPollingThreads();
	}

	private static List<Thread> pollingThreads() {
		return Thread.getAllStackTraces().keySet().stream()
			.filter(thread -> thread.getName().startsWith(THREAD_PREFIX) && thread.isAlive())
			.toList();
	}

	private static void assertNoPollingThreads() throws InterruptedException {
		long deadline = System.nanoTime() + 5_000_000_000L;
		while (!pollingThreads().isEmpty() && System.nanoTime() < deadline) {
			Thread.sleep(10L);
		}
		assertTrue(pollingThreads().isEmpty(), "polling thread must terminate after stop");
	}
}
