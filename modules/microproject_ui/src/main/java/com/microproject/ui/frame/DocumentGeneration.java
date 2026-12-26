/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.SwingUtilities;

/** Monotonic identity used to discard completions belonging to an old document. */
final class DocumentGeneration {
	private final AtomicLong value = new AtomicLong();

	long current() {
		return value.get();
	}

	long advance() {
		return value.incrementAndGet();
	}

	boolean isCurrent(long token) {
		return value.get() == token;
	}

	/**
	 * A standalone open may own the one generation advance which publishes its
	 * loaded document. Other ownership changes, including away-and-back, remain
	 * stale even if that same document is active again at completion time.
	 * The ownership predicate is evaluated on the EDT at delivery, not submission.
	 */
	void dispatchOpenCompletion(long token, java.util.function.BooleanSupplier ownsLoadedDocument, Runnable completion) {
		Objects.requireNonNull(ownsLoadedDocument, "ownsLoadedDocument");
		Objects.requireNonNull(completion, "completion");
		SwingUtilities.invokeLater(() -> {
			long now = current();
			if (now == token || (now == token + 1 && ownsLoadedDocument.getAsBoolean()))
				completion.run();
		});
	}

	void dispatchCompletion(long token, Runnable completion) {
		Objects.requireNonNull(completion, "completion");
		SwingUtilities.invokeLater(() -> {
			if (isCurrent(token))
				completion.run();
		});
	}
}
