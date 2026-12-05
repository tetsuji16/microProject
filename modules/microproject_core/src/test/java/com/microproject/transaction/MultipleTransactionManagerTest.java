/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.microproject.document.Document;

class MultipleTransactionManagerTest {
	private static final Document DOCUMENT = (Document) Proxy.newProxyInstance(
		MultipleTransactionManagerTest.class.getClassLoader(), new Class<?>[] { Document.class },
		(proxy, method, arguments) -> null);

	@Test
	void listenersKeepRegistrationOrderAndRemovalDropsLastDuplicate() {
		MultipleTransactionManager manager = new MultipleTransactionManager();
		List<String> calls = new ArrayList<>();
		MultipleTransaction.Listener first = event -> calls.add("first");
		MultipleTransaction.Listener second = event -> calls.add("second");
		manager.addListener(first);
		manager.addListener(second);
		manager.addListener(first);

		manager.removeListener(first);
		manager.fire(DOCUMENT, 17, true);
		manager.fire(DOCUMENT, 17, false);

		assertEquals(List.of("first", "second", "first", "second"), calls);
	}

	@Test
	void listenerChangesDuringDispatchApplyOnNextEvent() {
		MultipleTransactionManager manager = new MultipleTransactionManager();
		List<String> calls = new ArrayList<>();
		MultipleTransaction.Listener second = event -> calls.add("second");
		manager.addListener(event -> {
			calls.add("first");
			manager.removeListener(second);
		});
		manager.addListener(second);

		manager.fire(DOCUMENT, 18, true);
		manager.fire(DOCUMENT, 18, false);

		assertEquals(List.of("first", "second", "first"), calls);
	}

	/**
	 * Issue #1889: an open transaction on one document must not keep another document's transaction
	 * from reaching its final end, or that document's schedule stays suspended.
	 */
	@Test
	void anotherDocumentsOpenTransactionDoesNotHideThisDocumentsFinalEnd() {
		MultipleTransactionManager first = new MultipleTransactionManager();
		MultipleTransactionManager second = new MultipleTransactionManager();
		List<MultipleTransaction> secondEvents = new ArrayList<>();
		second.addListener(secondEvents::add);

		int outer = first.fire(DOCUMENT, 0, true);
		int inner = second.fire(DOCUMENT, 0, true);
		second.fire(DOCUMENT, inner, false);
		first.fire(DOCUMENT, outer, false);

		assertEquals(2, secondEvents.size());
		assertFalse(secondEvents.get(0).isFinalEnd(), "a begin is never a final end");
		assertEquals(1, secondEvents.get(0).getDepth(), "the second document's own nesting starts at one");
		assertTrue(secondEvents.get(1).isFinalEnd(),
			"the second document's outermost end is final even while the first document is still open");
	}

	/** Transactions fired concurrently on separate documents each keep their own balanced depth. */
	@Test
	void concurrentTransactionsOnSeparateDocumentsEachReachTheirFinalEnds() throws Exception {
		int threads = 8;
		int pairs = 2_000;
		ExecutorService executor = Executors.newFixedThreadPool(threads);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Integer>> results = new ArrayList<>();
		try {
			for (int thread = 0; thread < threads; thread++) {
				results.add(executor.submit(() -> {
					MultipleTransactionManager manager = new MultipleTransactionManager();
					AtomicInteger finalEnds = new AtomicInteger();
					manager.addListener(event -> { if (event.isFinalEnd()) finalEnds.incrementAndGet(); });
					start.await();
					for (int pair = 0; pair < pairs; pair++) {
						int id = manager.fire(DOCUMENT, 0, true);
						manager.fire(DOCUMENT, id, false);
					}
					return finalEnds.get();
				}));
			}
			start.countDown();
			for (Future<Integer> result : results)
				assertEquals(pairs, result.get(30, TimeUnit.SECONDS).intValue(),
					"every outermost end on a document must be reported as final");
		} finally {
			executor.shutdownNow();
		}
	}
}
