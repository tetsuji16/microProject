/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

import javax.swing.SwingUtilities;

/** Condition wait for tests: replaces fixed sleeps with a bounded poll (issue #1052). */
public final class TestAwait {
	private static final long POLL_MILLIS = 20L;

	private TestAwait() {
	}

	/**
	 * Polls {@code condition} every 20 ms until it holds and returns. Fails with an
	 * {@link AssertionError} naming {@code description} when {@code timeout} elapses first.
	 */
	public static void awaitTrue(BooleanSupplier condition, Duration timeout, String description)
			throws InterruptedException {
		long deadline = System.nanoTime() + timeout.toNanos();
		while (true) {
			if (condition.getAsBoolean()) return;
			long remaining = deadline - System.nanoTime();
			if (remaining <= 0L) break;
			java.util.concurrent.TimeUnit.MILLISECONDS.sleep(Math.min(POLL_MILLIS, Math.max(1L, remaining / 1_000_000L)));
		}
		if (condition.getAsBoolean()) return;
		throw new AssertionError("Timed out after " + timeout + " waiting for: " + description);
	}

	/** Observes each complete Swing state on the EDT with the same bounded polling budget.
	 * Queued observations that miss the deadline are cancelled, not executed later. */
	public static void awaitTrueOnEdt(BooleanSupplier condition, Duration timeout, String description)
			throws InterruptedException {
		if (SwingUtilities.isEventDispatchThread())
			throw new IllegalStateException("EDT condition waits must run outside the EDT");
		long deadline = System.nanoTime() + timeout.toNanos();
		while (true) {
			long remaining = deadline - System.nanoTime();
			if (remaining <= 0) break;
			FutureTask<Boolean> sample = new FutureTask<>(condition::getAsBoolean);
			SwingUtilities.invokeLater(sample);
			try {
				if (sample.get(remaining, TimeUnit.NANOSECONDS)) return;
			} catch (TimeoutException timedOut) {
				break;
			} catch (ExecutionException failed) {
				if (failed.getCause() instanceof AssertionError assertion) throw assertion;
				if (failed.getCause() instanceof RuntimeException runtime) throw runtime;
				throw new AssertionError("EDT observation failed: " + description, failed.getCause());
			} finally {
				sample.cancel(false);
			}
			remaining = deadline - System.nanoTime();
			if (remaining > 0)
				TimeUnit.NANOSECONDS.sleep(Math.min(TimeUnit.MILLISECONDS.toNanos(POLL_MILLIS), remaining));
		}
		throw new AssertionError("Timed out after " + timeout + " waiting on the EDT for: " + description);
	}
}
