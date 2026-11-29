/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.ObjectStreamClass;
import java.io.ObjectStreamField;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import sun.misc.Unsafe;

/**
 * Pins what listeners of {@code DocumentSelectedEvent} rely on: the frame reported as current and
 * previous, the static listener registry order and removal, and the serialized class identity.
 */
class DocumentSelectedEventContractTest {
	private final List<DocumentSelectedEvent.Listener> registered = new ArrayList<>();

	@BeforeEach
	void resetCachedPreviousFrame() throws Exception {
		setCachedPrevious(null);
	}

	@AfterEach
	void unregisterListeners() throws Exception {
		for (DocumentSelectedEvent.Listener listener : registered)
			DocumentSelectedEvent.removeListener(listener);
		registered.clear();
		setCachedPrevious(null);
	}

	@Test
	void eachEventCarriesTheFrameOfThePreviousEvent() throws Exception {
		DocumentFrame first = allocateUninitializedDocumentFrame();
		DocumentFrame second = allocateUninitializedDocumentFrame();
		List<DocumentSelectedEvent> events = record();

		DocumentSelectedEvent.fire(this, first);
		DocumentSelectedEvent.fire(this, second);

		assertEquals(2, events.size());
		assertNull(events.get(0).getPrevious(), "the first event has no previous frame");
		assertSame(first, events.get(0).getCurrent());
		assertSame(first, events.get(1).getPrevious());
		assertSame(second, events.get(1).getCurrent());
		assertSame(this, events.get(1).getSource());
	}

	@Test
	void directConstructionAlsoAdvancesTheCachedPreviousFrame() throws Exception {
		DocumentFrame first = allocateUninitializedDocumentFrame();
		DocumentFrame second = allocateUninitializedDocumentFrame();

		DocumentSelectedEvent firstEvent = new DocumentSelectedEvent(this, first);
		DocumentSelectedEvent secondEvent = new DocumentSelectedEvent(this, second);

		assertNull(firstEvent.getPrevious());
		assertSame(first, firstEvent.getCurrent());
		assertSame(first, secondEvent.getPrevious());
		assertSame(second, secondEvent.getCurrent());
	}

	@Test
	void listenersAreNotifiedInRegistrationOrderAndRemovalStopsNotifications() {
		List<String> calls = new ArrayList<>();
		DocumentSelectedEvent.Listener first = event -> calls.add("first");
		DocumentSelectedEvent.Listener second = event -> calls.add("second");
		addListener(first);
		addListener(second);

		DocumentSelectedEvent.fire(this, null);
		assertEquals(List.of("first", "second"), calls);

		DocumentSelectedEvent.removeListener(first);
		calls.clear();
		DocumentSelectedEvent.fire(this, null);
		assertEquals(List.of("second"), calls, "a removed listener must not be notified again");
	}

	@Test
	void serializedIdentityAndFieldsMatchSavedData() {
		ObjectStreamClass descriptor = ObjectStreamClass.lookup(DocumentSelectedEvent.class);

		assertEquals(-1882234298777797617L, descriptor.getSerialVersionUID());
		assertEquals(List.of("current", "previous"),
			Arrays.stream(descriptor.getFields()).map(ObjectStreamField::getName).toList());
		for (ObjectStreamField field : descriptor.getFields())
			assertEquals(DocumentFrame.class, field.getType());
	}

	private void addListener(DocumentSelectedEvent.Listener listener) {
		DocumentSelectedEvent.addListener(listener);
		registered.add(listener);
	}

	private List<DocumentSelectedEvent> record() {
		List<DocumentSelectedEvent> events = new ArrayList<>();
		addListener(events::add);
		return events;
	}

	private static void setCachedPrevious(DocumentFrame frame) throws Exception {
		Field field = DocumentSelectedEvent.class.getDeclaredField("cachedPrevious");
		field.setAccessible(true);
		field.set(null, frame);
	}

	private static DocumentFrame allocateUninitializedDocumentFrame() throws Exception {
		var field = Unsafe.class.getDeclaredField("theUnsafe");
		field.setAccessible(true);
		return (DocumentFrame) ((Unsafe) field.get(null)).allocateInstance(DocumentFrame.class);
	}
}
