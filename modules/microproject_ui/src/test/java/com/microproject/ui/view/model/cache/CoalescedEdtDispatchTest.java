/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.model.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class CoalescedEdtDispatchTest {
	private final Deque<Runnable> edtTasks = new ArrayDeque<>();
	private final List<Long> delivered = new ArrayList<>();

	@Test
	void burstSubmissionsMergeIntoOneEdtTaskAndOneDelivery() {
		CoalescedEdtDispatch<Long> dispatcher = dispatcher();

		dispatcher.submit(1L);
		dispatcher.submit(5L);
		dispatcher.submit(3L);

		assertEquals(1, edtTasks.size(), "a burst must queue one EDT task");
		runEdtTasks();
		assertEquals(List.of(5L), delivered, "the merge policy sees the whole burst exactly once");
	}

	@Test
	void submissionAfterDeliverySchedulesANewEdtTask() {
		CoalescedEdtDispatch<Long> dispatcher = dispatcher();

		dispatcher.submit(1L);
		runEdtTasks();
		dispatcher.submit(2L);

		assertEquals(1, edtTasks.size());
		runEdtTasks();
		assertEquals(List.of(1L, 2L), delivered);
	}

	@Test
	void failedDeliveryLeavesTheDispatcherUsable() {
		AtomicInteger attempts = new AtomicInteger();
		CoalescedEdtDispatch<Long> dispatcher = new CoalescedEdtDispatch<>(Math::max, value -> {
			if (attempts.incrementAndGet() == 1)
				throw new IllegalStateException("delivery failed");
			delivered.add(value);
		}, edtTasks::add);

		dispatcher.submit(1L);
		assertThrows(IllegalStateException.class, this::runEdtTasks);
		assertTrue(edtTasks.isEmpty());

		dispatcher.submit(4L);
		assertEquals(1, edtTasks.size(), "the pending batch is taken before delivery, so a failure cannot block the next submit");
		runEdtTasks();
		assertEquals(List.of(4L), delivered);
	}

	@Test
	void concurrentSubmissionsDeliverOneMergedRequest() throws Exception {
		CoalescedEdtDispatch<Long> dispatcher = dispatcher();
		int writers = 8;
		CountDownLatch start = new CountDownLatch(1);
		CountDownLatch done = new CountDownLatch(writers);
		List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
		for (int i = 0; i < writers; i++) {
			long value = i + 1;
			new Thread(() -> {
				try {
					start.await();
					dispatcher.submit(value);
				} catch (Throwable failure) {
					failures.add(failure);
				} finally {
					done.countDown();
				}
			}).start();
		}
		start.countDown();
		assertTrue(done.await(5, TimeUnit.SECONDS), "all writers must finish");

		assertTrue(failures.isEmpty(), () -> "submissions failed: " + failures);
		assertEquals(1, edtTasks.size());
		runEdtTasks();
		assertEquals(List.of((long) writers), delivered, "one delivery carries the merge of every concurrent request");
	}

	private CoalescedEdtDispatch<Long> dispatcher() {
		return new CoalescedEdtDispatch<>(Math::max, delivered::add, edtTasks::add);
	}

	private void runEdtTasks() {
		Runnable task;
		while ((task = edtTasks.poll()) != null)
			task.run();
	}
}
