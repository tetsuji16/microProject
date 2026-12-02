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
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.criticalpath.CriticalPath;
import com.microproject.undo.DataFactoryUndoController;

class CriticalPathConcurrentTaskOrderTest {
	@Test
	void taskOrderResetWaitsForLateDateReadAndKeepsSerialScheduleResults() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(
				ResourcePool.createRourcePool("critical path task-order race", undoController), undoController);
		project.initialize(false, false);
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		List<NormalTask> tasks = new ArrayList<>();
		for (int i = 0; i < 32; i++) {
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setDuration((i % 3L + 1L) * day);
			tasks.add(task);
			if (i > 0) {
				DependencyService.getInstance().newDependency(tasks.get(i - 1), task, DependencyType.FS, 0L, this);
			}
		}
		project.recalculate();
		long[] expected = readLateDatesAndSlack(tasks.getFirst());
		project.recalculate(); // leave the deferred backward pass pending

		CriticalPath criticalPath = (CriticalPath) project.getSchedulingAlgorithm();
		CountDownLatch resetStarted = new CountDownLatch(1);
		CountDownLatch readStarted = new CountDownLatch(1);
		AtomicReference<Thread> resetThread = new AtomicReference<>();
		AtomicReference<Thread> readThread = new AtomicReference<>();
		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			Future<?> reset = null;
			Future<long[]> lateDateRead = null;
			synchronized (criticalPath) {
				reset = executor.submit(() -> {
					resetThread.set(Thread.currentThread());
					resetStarted.countDown();
					criticalPath.reset();
				});
				lateDateRead = executor.submit(() -> {
					readThread.set(Thread.currentThread());
					readStarted.countDown();
					return readLateDatesAndSlack(tasks.getFirst());
				});
				assertWaitsForCriticalPathMonitor(reset, resetThread, resetStarted,
						"task-order reset must wait for the critical-path monitor");
				assertWaitsForCriticalPathMonitor(lateDateRead, readThread, readStarted,
						"late-date calculation must wait for the critical-path monitor");
			}

			reset.get(5, TimeUnit.SECONDS);
			assertArrayEquals(expected, lateDateRead.get(5, TimeUnit.SECONDS));
		}

		project.recalculate();
		assertArrayEquals(expected, readLateDatesAndSlack(tasks.getFirst()),
				"resetting task order must preserve the serial late-date and slack results");
	}

	private long[] readLateDatesAndSlack(NormalTask task) {
		return new long[] { task.getEarlyStart(), task.getEarlyFinish(), task.getLateStart(), task.getLateFinish(),
				task.getTotalSlack() };
	}

	private void assertWaitsForCriticalPathMonitor(Future<?> operation, AtomicReference<Thread> thread,
			CountDownLatch started, String message) throws InterruptedException {
		assertTrue(started.await(5, TimeUnit.SECONDS));
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (!operation.isDone() && thread.get().getState() != Thread.State.BLOCKED
				&& System.nanoTime() < deadline) {
			Thread.yield();
		}
		assertFalse(operation.isDone(), message);
		assertEquals(Thread.State.BLOCKED, thread.get().getState(), message);
	}
}
