/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Reads what the schedule would become, without keeping the change. The change runs as a model command that is
 * always taken back: the model, its Undo history, its revision and its unsaved mark end as they began, in every
 * document the change reached, and nothing is announced. The result must hold values, not live model state.
 */
public final class ScheduleTrial {
	private ScheduleTrial() { }

	/** Ends a successful trial through the failure path of the command, which is what puts the model back. */
	private static final class TakenBack extends RuntimeException {
		private static final long serialVersionUID = 1L;
		private final transient Object result;
		private TakenBack(Object result) {
			super("schedule trial", null, true, false);
			this.result = result;
		}
	}

	/** The change recalculates the schedule itself when its setters do not. */
	public static <T> T evaluate(Project project, Runnable change, Supplier<T> read) {
		Objects.requireNonNull(change, "change");
		Objects.requireNonNull(read, "read");
		if (!project.isInitialized() || com.microproject.util.Environment.isImporting())
			throw new IllegalStateException("A document that is still loading has no schedule to try");
		if (project.getMutationState().hasActiveScopeForCurrentThread())
			throw new IllegalStateException("A schedule trial cannot run inside another edit");
		try {
			project.<Boolean, RuntimeException>runModelCommand(markApplied -> {
				markApplied.run();
				change.run();
				throw new TakenBack(read.get());
			}, ignored -> false, java.util.function.UnaryOperator.identity());
			throw new AssertionError("A schedule trial never commits");
		} catch (TakenBack done) {
			if (done.getSuppressed().length > 0)
				throw new IllegalStateException("The schedule trial could not be taken back", done);
			@SuppressWarnings("unchecked") T result = (T) done.result;
			return result;
		}
	}
}
