/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.transaction;

import java.util.Objects;

/**
 * Executes one in-memory model mutation with a captured rollback state.
 *
 * <p>The caller owns serialization (for example, a per-project write lock).
 * Validation and authorization run before state capture; failures during apply,
 * scheduling, or invariant checks restore that state before returning. The
 * commit callback is reached only after those stages succeed. A commit callback
 * must itself publish atomically because external effects cannot be undone by
 * restoring the model snapshot. If publication throws, the transaction reports
 * a COMMIT-stage failure and leaves the already-applied model in place.</p>
 */
public final class ModelTransaction {
	private ModelTransaction() {
	}

	public enum Stage {
		VALIDATE,
		AUTHORIZE,
		CAPTURE,
		APPLY,
		SCHEDULE,
		INVARIANT,
		COMMIT,
		ROLLBACK
	}

	/** A changed mutation and its typed result. */
	public record Mutation<R>(boolean changed, R value) {
		public static <R> Mutation<R> changed(R value) {
			return new Mutation<>(true, value);
		}

		public static <R> Mutation<R> unchanged(R value) {
			return new Mutation<>(false, value);
		}
	}

	/** Transaction callbacks. The snapshot must contain every mutable value the mutation can affect. */
	public interface Steps<S, R> {
		void validate() throws Exception;

		void authorize() throws Exception;

		S capture() throws Exception;

		Mutation<R> apply() throws Exception;

		void schedule() throws Exception;

		void checkInvariants() throws Exception;

		void restore(S snapshot) throws Exception;

		void commit(R result) throws Exception;
	}

	/** Reports unrepaired restoration to the model owner and an enclosing command, if present. */
	public interface RestoreBoundary {
		Throwable failed(Throwable edit, Throwable restore);
		default Error pendingFatal() { return null; }
		default Throwable pendingUnrepaired() { return null; }
	}

	/** Runs the transaction in the documented order and returns the mutation result. */
	public static <S, R> Mutation<R> execute(Steps<S, R> steps) throws ModelTransactionException {
		return execute(steps, RestorationFailure::primary);
	}

	public static <S, R> Mutation<R> execute(Steps<S, R> steps, RestoreBoundary boundary) throws ModelTransactionException {
		Objects.requireNonNull(steps, "steps");
		Objects.requireNonNull(boundary, "boundary");
		checkBoundary(boundary, Stage.VALIDATE);
		runBeforeWrite(Stage.VALIDATE, steps::validate, boundary);
		runBeforeWrite(Stage.AUTHORIZE, steps::authorize, boundary);

		final S snapshot;
		try {
			snapshot = steps.capture();
		} catch (Throwable failure) {
			propagatePreviousFatal(boundary, failure);
			if (failure instanceof Error fatal)
				throw fatal;
			throw new ModelTransactionException(Stage.CAPTURE, failure, null);
		}

		checkBoundary(boundary, Stage.CAPTURE);
		Mutation<R> mutation;
		try {
			mutation = Objects.requireNonNull(steps.apply(), "apply result");
			checkBoundary(boundary, Stage.APPLY);
			if (!mutation.changed())
				return mutation;
			run(Stage.SCHEDULE, steps::schedule);
			checkBoundary(boundary, Stage.SCHEDULE);
			run(Stage.INVARIANT, steps::checkInvariants);
			checkBoundary(boundary, Stage.INVARIANT);
		} catch (ModelTransactionException failure) {
			throw rollback(steps, snapshot, failure, boundary);
		} catch (Throwable failure) {
			throw rollback(steps, snapshot, new ModelTransactionException(Stage.APPLY, failure, null), boundary);
		}

		// Publication may already have reached listeners when a callback fails;
		// no generic snapshot restore can safely retract those external effects.
		try {
			steps.commit(mutation.value());
		} catch (Throwable failure) {
			if (failure instanceof Error fatal)
				throw fatal;
			throw new ModelTransactionException(Stage.COMMIT, failure, null);
		}
		return mutation;
	}

	private static void run(Stage stage, CheckedAction action) throws ModelTransactionException {
		try {
			action.run();
		} catch (Throwable failure) {
			if (failure instanceof Error fatal)
				throw fatal;
			throw new ModelTransactionException(stage, failure, null);
		}
	}

	private static void runBeforeWrite(Stage stage, CheckedAction action, RestoreBoundary boundary) throws ModelTransactionException {
		try { run(stage, action); }
		catch (ModelTransactionException failure) {
			propagatePreviousFatal(boundary, failure.getCause());
			throw failure;
		} catch (Error failure) {
			propagatePreviousFatal(boundary, failure);
			throw failure;
		}
		checkBoundary(boundary, stage);
	}

	private static void propagatePreviousFatal(RestoreBoundary boundary, Throwable failure) {
		Error fatal = boundary.pendingFatal();
		if (fatal != null) {
			RestorationFailure.primary(failure, fatal);
			throw fatal;
		}
	}

	private static void checkBoundary(RestoreBoundary boundary, Stage stage) throws ModelTransactionException {
		Error fatal = boundary.pendingFatal();
		if (fatal != null) throw fatal;
		Throwable unrepaired = boundary.pendingUnrepaired();
		if (unrepaired != null) throw new ModelTransactionException(stage, unrepaired, null);
	}

	private static <S, R> ModelTransactionException rollback(Steps<S, R> steps, S snapshot,
			ModelTransactionException failure, RestoreBoundary boundary) {
		Throwable edit = failure.getCause();
		Error precedingFatal = boundary.pendingFatal();
		if (precedingFatal != null) {
			// An inner transaction already failed to restore. Do not start another model restore.
			boundary.failed(edit, precedingFatal);
			throw precedingFatal;
		}
		try {
			steps.restore(snapshot);
		} catch (Throwable restore) {
			Throwable primary = boundary.failed(edit, restore);
			if (primary instanceof Error error) throw error;
			return new ModelTransactionException(Stage.ROLLBACK, edit, restore, failure.stage());
		}
		if (edit instanceof Error error) throw error;
		return failure;
	}

	@FunctionalInterface
	private interface CheckedAction {
		void run() throws Exception;
	}

	/** Identifies the failed stage. A rollback failure retains both causes. */
	public static final class ModelTransactionException extends Exception {
		private static final long serialVersionUID = 1L;
		private final Stage stage;
		private final Stage failedStage;

		private ModelTransactionException(Stage stage, Throwable cause, Throwable rollbackFailure) {
			this(stage, cause, rollbackFailure, stage);
		}

		private ModelTransactionException(Stage stage, Throwable cause, Throwable rollbackFailure, Stage failedStage) {
			super("Model transaction failed during " + (stage == Stage.ROLLBACK ? failedStage + " and rollback" : stage), cause);
			this.stage = stage;
			this.failedStage = failedStage;
			if (rollbackFailure != null)
				addSuppressed(rollbackFailure);
		}

		/** Returns ROLLBACK when restoration failed, otherwise the original failing stage. */
		public Stage stage() {
			return stage;
		}

		/** Returns the stage that first failed, even when rollback also failed. */
		public Stage failedStage() {
			return failedStage;
		}
	}
}
