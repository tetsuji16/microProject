/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

/** Small races in the job infrastructure (issue #1891). */
class JobInfrastructureRaceTest {
	private static final int THREADS = 8;
	private static final int KEYS_PER_THREAD = 20_000;

	@Test
	void timingsRecordedFromSeveralThreadsAreAllKept() {
		assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
			Queue<String> missing = new ConcurrentLinkedQueue<>();
			Job job = new Job(new JobQueue("timing-race-test", false), "timing", "Timing", false) {
				@Override
				public void log(String s) {
					if (s.endsWith("...end"))
						missing.add(s);
				}
			};
			CountDownLatch start = new CountDownLatch(1);
			AtomicReference<Throwable> failure = new AtomicReference<>();
			List<Thread> threads = new ArrayList<>();
			for (int t = 0; t < THREADS; t++) {
				int thread = t;
				threads.add(Thread.ofPlatform().start(() -> {
					try {
						start.await();
						for (int i = 0; i < KEYS_PER_THREAD; i++)
							job.logBegin(thread + ":" + i);
						for (int i = 0; i < KEYS_PER_THREAD; i++)
							job.logEnd(thread + ":" + i);
					} catch (Throwable e) {
						failure.compareAndSet(null, e);
					}
				}));
			}
			start.countDown();
			for (Thread thread : threads)
				thread.join();
			if (failure.get() != null)
				throw new AssertionError("timing record failed", failure.get());
			assertEquals(0, missing.size(), "begin times lost: " + missing.size());
		});
	}

	@Test
	void anErrorInOneCompletionCallbackDoesNotSkipTheRemainingCallbacks() {
		Job job = new Job(new JobQueue("completion-error-test", false), "completion", "Completion", false);
		AtomicBoolean secondRan = new AtomicBoolean();
		AssertionError thrown = new AssertionError("callback error");
		job.addCompletionRunnable(() -> {
			throw thrown;
		});
		job.addCompletionRunnable(() -> secondRan.set(true));

		Error error = assertThrows(Error.class, job::execute);

		assertTrue(secondRan.get(), "the callback after the failing one must still run");
		assertEquals(thrown, error, "the error is reported to the caller after every callback ran");
	}

	@Test
	void mutexLockReportsWhetherThisCallLockedIt() {
		Mutex mutex = new Mutex();
		assertTrue(mutex.lock());
		assertFalse(mutex.lock(), "a second lock must report that the mutex was already locked");
		mutex.unlock();
		assertTrue(mutex.lock());
	}
}
