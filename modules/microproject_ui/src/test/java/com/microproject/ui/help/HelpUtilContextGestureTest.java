/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.help;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.JPanel;

import org.junit.jupiter.api.Test;

class HelpUtilContextGestureTest {
	private final Component first = new JPanel();
	private final Component second = new JPanel();
	private final HelpUtil.ContextGesture gesture = new HelpUtil.ContextGesture();
	private final List<String> opened = new ArrayList<>();

	@Test
	void repeatedPressDoesNotReResolveOrOpenAndTwoDistinctReleasesEachOpenOnce() {
		var resolutions = new AtomicInteger();
		for (int i = 1; i <= 2; i++) {
			for (int repeat = 0; repeat < 3; repeat++) {
				assertTrue(gesture.dispatch(key(KeyEvent.KEY_PRESSED, 0), first, () -> {
					resolutions.incrementAndGet();
					return "Gantt";
				}, opened::add));
			}
			assertEquals(i, resolutions.get());
			assertEquals(i - 1, opened.size());
			assertTrue(gesture.dispatch(key(KeyEvent.KEY_RELEASED, 0), first, () -> "different", opened::add));
			assertFalse(dispatch(KeyEvent.KEY_RELEASED, 0, first));
			assertEquals(java.util.Collections.nCopies(i, "Gantt"), opened);
		}
	}

	@Test
	void modifiedChordsAndReleasesWithoutAContextPressNeverOpen() {
		for (int modifier : new int[]{InputEvent.CTRL_DOWN_MASK, InputEvent.SHIFT_DOWN_MASK,
				InputEvent.ALT_DOWN_MASK, InputEvent.META_DOWN_MASK, InputEvent.ALT_GRAPH_DOWN_MASK}) {
			assertFalse(dispatch(KeyEvent.KEY_PRESSED, modifier, first));
			assertFalse(dispatch(KeyEvent.KEY_RELEASED, modifier, first));
		}
		assertFalse(dispatch(KeyEvent.KEY_RELEASED, 0, first));
		assertFalse(gesture.dispatch(key(KeyEvent.KEY_PRESSED, 0), first, () -> null, opened::add));
		assertFalse(dispatch(KeyEvent.KEY_RELEASED, 0, first));
		assertEquals(List.of(), opened);
	}

	@Test
	void windowSwitchAndLostReleaseCancelTheOldGestureButDoNotBlockTheNextOne() {
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first));
		assertFalse(dispatch(KeyEvent.KEY_RELEASED, 0, second));
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first));
		gesture.cancel(); // activeWindow changes before the release reaches us.
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, second)); // Native repeat after the switch.
		gesture.cancel();
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first)); // Still held after refocus.
		assertFalse(dispatch(KeyEvent.KEY_RELEASED, 0, first));
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first));
		assertTrue(dispatch(KeyEvent.KEY_RELEASED, 0, first));
		assertEquals(List.of("Gantt"), opened);
	}

	@Test
	void modifierPressedDuringBareF1CancelsAndReleaseOrderCannotRearmIt() {
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first));
		var ctrl = new KeyEvent(first, KeyEvent.KEY_PRESSED, 1, InputEvent.CTRL_DOWN_MASK,
			KeyEvent.VK_CONTROL, KeyEvent.CHAR_UNDEFINED);
		assertFalse(gesture.dispatch(ctrl, first, () -> "Gantt", opened::add));
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first)); // Ctrl came up before the repeated F1.
		assertFalse(dispatch(KeyEvent.KEY_RELEASED, 0, first));
		assertFalse(dispatch(KeyEvent.KEY_PRESSED, InputEvent.CTRL_DOWN_MASK, first));
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first)); // Modified F1 first; Ctrl then released.
		assertFalse(dispatch(KeyEvent.KEY_RELEASED, 0, first));
		assertEquals(List.of(), opened);
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first));
		assertTrue(dispatch(KeyEvent.KEY_RELEASED, 0, first));
		assertEquals(List.of("Gantt"), opened);
	}

	@Test
	void changingFocusedPaneCancelsEvenWhenTheOwningWindowDidNotChange() {
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first));
		gesture.cancel(); // the focusOwner property changed inside the same frame.
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, second));
		assertFalse(dispatch(KeyEvent.KEY_RELEASED, 0, second));
		assertEquals(List.of(), opened);
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, second));
		assertTrue(dispatch(KeyEvent.KEY_RELEASED, 0, second));
		assertEquals(List.of("Gantt"), opened);
	}

	@Test
	void releaseLostOutsideTheAppMakesOneAmbiguousTapResetWithoutOpening() {
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first));
		gesture.cancel();
		// The OS delivered key-up outside this app. No release reaches the dispatcher.
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first)); // First genuinely fresh tap.
		assertFalse(dispatch(KeyEvent.KEY_RELEASED, 0, first));
		assertEquals(List.of(), opened);
		assertTrue(dispatch(KeyEvent.KEY_PRESSED, 0, first));
		assertTrue(dispatch(KeyEvent.KEY_RELEASED, 0, first));
		assertEquals(List.of("Gantt"), opened);
	}

	private boolean dispatch(int id, int modifiers, Component window) {
		return gesture.dispatch(key(id, modifiers), window, () -> "Gantt", opened::add);
	}

	private KeyEvent key(int id, int modifiers) {
		return new KeyEvent(first, id, 1, modifiers, KeyEvent.VK_F1, KeyEvent.CHAR_UNDEFINED);
	}
}
