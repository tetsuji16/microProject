/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.model.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.model.event.CacheEvent;

class NodeCacheEventTraversalTest {
	@Test
	void firesVisibleNodeEventsInRegistrationOrderAndClearsThem() {
		NodeCache cache = new NodeCache();
		List<String> delivered = new ArrayList<>();
		VisibleNodes first = visibleNodes("first");
		VisibleNodes second = visibleNodes("second");
		first.addNodeModelListener(event -> delivered.add("first"));
		second.addNodeModelListener(event -> delivered.add("second"));
		cache.addVisibleElements(first);
		cache.addVisibleElements(second);

		cache.fireEvents(this);

		assertEquals(List.of("first", "second"), delivered);
		assertTrue(first.getEvents().isEmpty());
		assertTrue(second.getEvents().isEmpty());
	}

	@Test
	void firesSharedEventsInRegistrationOrder() {
		NodeCache cache = new NodeCache();
		List<String> delivered = new ArrayList<>();
		VisibleNodes first = visibleNodes("first");
		VisibleNodes second = visibleNodes("second");
		first.addNodeModelListener(event -> delivered.add("first"));
		second.addNodeModelListener(event -> delivered.add("second"));
		cache.addVisibleElements(first);
		cache.addVisibleElements(second);
		List<CacheEvent> nodeEvents = List.of(
				new CacheEvent(this, CacheEvent.NODES_CHANGED, List.of("task"), List.of()));

		cache.fireEvents(this, nodeEvents, List.of());

		assertEquals(List.of("first", "second"), delivered);
	}

	@Test
	void acceptsNullChangeSetAsNoIncrementalChanges() {
		NodeCache cache = new NodeCache();
		VisibleNodes nodes = visibleNodes("empty");
		cache.addVisibleElements(nodes);

		cache.updateVisibleElements(null);

		assertTrue(nodes.getElements().isEmpty());
	}

	@Test
	void clearsEveryRegisteredVisibleView() {
		NodeCache cache = new NodeCache();
		VisibleNodes first = visibleNodes("first");
		VisibleNodes second = visibleNodes("second");
		first.getElements().add(new GraphicNode(null, 0));
		second.getElements().add(new GraphicNode(null, 0));
		cache.addVisibleElements(first);
		cache.addVisibleElements(second);

		cache.clear();

		assertTrue(first.getElements().isEmpty());
		assertTrue(second.getElements().isEmpty());
	}

	@Test
	void closingAViewDuringDispatchDoesNotSkipTheFollowingView() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			NodeCache cache = new NodeCache();
			VisibleNodes first = visibleNodes("first");
			VisibleNodes next = visibleNodes("next");
			List<String> delivered = new ArrayList<>();
			first.addNodeModelListener(event -> {
				delivered.add("first");
				cache.removeVisibleElements(first);
			});
			next.addNodeModelListener(event -> delivered.add("next"));
			cache.addVisibleElements(first);
			cache.addVisibleElements(next);
			cache.fireEvents(this);
			assertEquals(List.of("first", "next"), delivered);
		});
	}

	@Test
	void closingAndEditingDuringNotificationCannotMutateTheDeliveredBatch() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			NodeCache cache = new NodeCache();
			VisibleNodes nodes = visibleNodes("initial");
			CacheEvent first = nodes.getEvents().getFirst();
			CacheEvent other = new CacheEvent(this, CacheEvent.NODES_CHANGED, List.of("other"), List.of());
			nodes.addEvent(other);
			List<CacheEvent> seen = new ArrayList<>();
			nodes.addNodeModelListener(event -> {
				for (CacheEvent entry : event.getNodeEvents()) {
					seen.add(entry);
					if (entry == first) {
						nodes.clearEvents();
						nodes.addEvent(other);
						nodes.addEvent(other);
					}
				}
			});
			cache.fireEvents(this, nodes);
			assertEquals(List.of(first, other), seen);
			cache.fireEvents(this, nodes);
			assertEquals(List.of(first, other, other, other), seen);
		});
	}

	@Test
	void unboundSiblingMissesTheBatchAndSurvivingSiblingStillReceivesIt() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			for (boolean broadcast : List.of(false, true)) {
				NodeCache cache = new NodeCache();
				VisibleNodes first = visibleNodes("first");
				VisibleNodes closed = visibleNodes("closed");
				VisibleNodes live = visibleNodes("live");
				List<String> delivered = new ArrayList<>();
				first.addNodeModelListener(event -> {
					delivered.add("first");
					cache.removeVisibleElements(closed);
				});
				closed.addNodeModelListener(event -> delivered.add("closed"));
				live.addNodeModelListener(event -> delivered.add("live"));
				for (var view : List.of(first, closed, live)) cache.addVisibleElements(view);
				if (broadcast) cache.fireEvents(this, first.getEvents(), List.of());
				else cache.fireEvents(this);
				assertEquals(List.of("first", "live"), delivered);
			}
		});
	}

	@Test
	void listenerExceptionPropagatesWithoutConsumingOtherPendingUpdates() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			NodeCache cache = new NodeCache();
			VisibleNodes first = visibleNodes("first");
			VisibleNodes second = visibleNodes("second");
			cache.addVisibleElements(first);
			cache.addVisibleElements(second);
			CacheEvent next = new CacheEvent(first, CacheEvent.NODES_CHANGED, List.of("next"), List.of());
			CacheEvent edge = new CacheEvent(second, CacheEvent.NODES_CHANGED, List.of("edge"), List.of());
			second.getVisibleDependencies().addEvent(edge);
			IllegalStateException failure = new IllegalStateException("listener");
			com.microproject.ui.view.model.event.CacheListener failing = event -> {
				first.addEvent(next);
				throw failure;
			};
			first.addNodeModelListener(failing);
			List<CacheEvent> seen = new ArrayList<>();
			second.addNodeModelListener(event -> {
				seen.addAll(event.getNodeEvents());
				seen.addAll(event.getEdgeEvents());
			});
			var initial = second.getEvents().getFirst();
			org.junit.jupiter.api.Assertions.assertSame(failure,
					org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> cache.fireEvents(this)));
			assertTrue(seen.isEmpty());
			first.removeNodeModelListener(failing);
			first.addNodeModelListener(event -> seen.addAll(event.getNodeEvents()));
			cache.fireEvents(this);
			assertEquals(List.of(next, initial, edge), seen);
		});
	}

	private static VisibleNodes visibleNodes(String name) {
		VisibleNodes nodes = new VisibleNodes(name, ignored -> { });
		nodes.setVisibleDependencies(new VisibleDependencies(name));
		nodes.addEvent(new CacheEvent(nodes, CacheEvent.NODES_CHANGED, List.of(name), List.of()));
		return nodes;
	}
}
