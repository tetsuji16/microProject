/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import org.junit.jupiter.api.Test;

class SelectionFollowTriggerTest {
	private final List<Integer> followed = new ArrayList<>();
	private boolean enabled = true;
	private int selection;
	private final SelectionFollowTrigger trigger = new SelectionFollowTrigger(() -> enabled,
			() -> followed.add(selection));

	@Test
	void followsOnlyTheLastOfSeveralQuickSelections() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (selection = 1; selection < 5; selection++)
				trigger.selectionChanged();
		});
		settle();
		assertEquals(List.of(5), followed);
	}

	@Test
	void doesNothingWhenSwitchedOffOrCancelled() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			trigger.selectionChanged();
			trigger.cancel();
		});
		settle();
		SwingUtilities.invokeAndWait(() -> {
			trigger.selectionChanged();
			enabled = false;
		});
		settle();
		SwingUtilities.invokeAndWait(trigger::selectionChanged);
		settle();
		assertEquals(List.of(), followed);
	}

	/** A longer timer started later on the same Swing timer queue expires after the trigger's. */
	private static void settle() throws Exception {
		var done = new CountDownLatch(1);
		SwingUtilities.invokeAndWait(() -> {
			var timer = new Timer(SelectionFollowTrigger.SETTLE_MILLIS * 2, event -> done.countDown());
			timer.setRepeats(false);
			timer.start();
		});
		assertTrue(done.await(10, TimeUnit.SECONDS));
	}
}
