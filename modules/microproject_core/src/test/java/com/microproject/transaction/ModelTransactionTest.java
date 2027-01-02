/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ModelTransactionTest {
	@Test
	void validationAuthorizationCaptureAndApplyFailuresDoNotCommitPartialState() {
		for (ModelTransaction.Stage stage : new ModelTransaction.Stage[] {
				ModelTransaction.Stage.VALIDATE, ModelTransaction.Stage.AUTHORIZE,
				ModelTransaction.Stage.CAPTURE, ModelTransaction.Stage.APPLY }) {
			Fixture fixture = new Fixture(stage);
			ModelTransaction.ModelTransactionException failure = assertThrows(
				ModelTransaction.ModelTransactionException.class,
				() -> ModelTransaction.execute(fixture));

			assertEquals(stage, failure.failedStage());
			assertEquals(4, fixture.value, "failed stage must leave the model at its pre-transaction value");
			assertEquals(0, fixture.commits, "failed stage must not publish a commit");
		}
	}

	@Test
	void schedulingAndInvariantFailuresRestoreStateAndSkipCommit() {
		for (ModelTransaction.Stage stage : new ModelTransaction.Stage[] {
				ModelTransaction.Stage.SCHEDULE, ModelTransaction.Stage.INVARIANT }) {
			Fixture fixture = new Fixture(stage);
			ModelTransaction.ModelTransactionException failure = assertThrows(
				ModelTransaction.ModelTransactionException.class,
				() -> ModelTransaction.execute(fixture));

			assertEquals(stage, failure.failedStage());
			assertEquals(4, fixture.value);
			assertEquals(0, fixture.commits);
		}
	}

	@Test
	void rollbackFailureRetainsOriginalAndRollbackCauses() {
		Fixture fixture = new Fixture(ModelTransaction.Stage.INVARIANT);
		fixture.failRestore = true;

		ModelTransaction.ModelTransactionException failure = assertThrows(
			ModelTransaction.ModelTransactionException.class,
			() -> ModelTransaction.execute(fixture));

		assertEquals(ModelTransaction.Stage.ROLLBACK, failure.stage());
		assertEquals(ModelTransaction.Stage.INVARIANT, failure.failedStage());
		assertSame(fixture.failure, failure.getCause());
		assertEquals(1, failure.getSuppressed().length);
	}

	@Test
	void commitFailureDoesNotAttemptUnsafeModelRollback() {
		Fixture fixture = new Fixture(null);
		fixture.failCommit = true;

		ModelTransaction.ModelTransactionException failure = assertThrows(
			ModelTransaction.ModelTransactionException.class,
			() -> ModelTransaction.execute(fixture));

		assertEquals(ModelTransaction.Stage.COMMIT, failure.failedStage());
		assertEquals(5, fixture.value, "publication failure is reported after model commit");
		assertEquals(1, fixture.commits);
	}

	@Test
	void fatalErrorsPropagateAfterRestoringCapturedState() {
		Fixture fixture = new Fixture(null);
		fixture.failure = new AssertionError("fatal apply failure");
		fixture.failApply = true;

		AssertionError failure = assertThrows(AssertionError.class,
			() -> ModelTransaction.execute(fixture));

		assertSame(fixture.failure, failure);
		assertEquals(4, fixture.value);
		assertEquals(0, fixture.commits);
	}

	@Test
	void fatalPublicationErrorsPropagateAndKeepCommittedState() {
		Fixture fixture = new Fixture(null);
		AssertionError fatal = new AssertionError("fatal publication failure");
		fixture.failure = fatal;
		fixture.failCommit = true;

		AssertionError thrown = assertThrows(AssertionError.class,
			() -> ModelTransaction.execute(fixture));

		assertSame(fatal, thrown);
		assertEquals(5, fixture.value);
		assertEquals(1, fixture.commits);
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void fatalRollbackFailurePreservesOriginalErrorAndRestores(boolean same) {
		Fixture fixture = new Fixture(null);
		AssertionError original = new AssertionError("fatal apply failure");
		AssertionError restore = same ? original : new AssertionError("distinct rollback failure");
		fixture.failure = original;
		fixture.failApply = true;
		fixture.restoreFatal = restore;
		Error failure = assertThrows(Error.class, () -> ModelTransaction.execute(fixture));
		assertSame(original, failure);
		assertEquals(same ? 0 : 1, failure.getSuppressed().length);
		if (!same) assertSame(restore, failure.getSuppressed()[0]);
		assertEquals(4, fixture.value);
		assertEquals(0, fixture.commits);
		assertEquals(1, fixture.restores);
	}

	/** #4272: a fatal restore error is not a checked transaction failure. Made in advance; no real VM damage. */
	@ParameterizedTest
	@ValueSource(classes = { OutOfMemoryError.class, InternalError.class, ThreadDeath.class })
	void fatalRestoreErrorIsPrimaryAfterOrdinaryApplyFailure(Class<? extends Error> kind) throws Exception {
		Fixture fixture = new Fixture(ModelTransaction.Stage.INVARIANT);
		Error fatal = kind.getConstructor().newInstance();
		fixture.restoreFatal = fatal;
		Error thrown = assertThrows(Error.class, () -> ModelTransaction.execute(fixture));
		assertSame(fatal, thrown);
		assertEquals(java.util.List.of(fixture.failure), java.util.List.of(thrown.getSuppressed()));
		assertEquals(0, fixture.commits);
		assertEquals(1, fixture.restores);
	}

	@Test
	void fatalApplyErrorWithSuccessfulRestoreIsNotAReportedRestoreFailure() {
		var fixture = new Fixture(null);
		fixture.failure = new InternalError("fatal apply with normal restore");
		fixture.failApply = true;
		var reports = new java.util.concurrent.atomic.AtomicInteger();
		assertSame(fixture.failure, assertThrows(Error.class, () -> ModelTransaction.execute(fixture, (edit, restore) -> {
			reports.incrementAndGet();
			return RestorationFailure.primary(edit, restore);
		})));
		assertEquals(0, reports.get());
		assertEquals(1, fixture.restores);
		assertEquals(4, fixture.value);
		assertEquals(0, fixture.commits);
	}

	@Test
	void distinctFatalRestoreErrorSupersedesFatalApplyWithoutCycles() {
		var fixture = new Fixture(null);
		var apply = new InternalError("apply");
		var restore = new OutOfMemoryError("restore");
		fixture.failure = apply;
		fixture.failApply = true;
		fixture.restoreFatal = restore;
		assertSame(restore, assertThrows(Error.class, () -> ModelTransaction.execute(fixture)));
		assertEquals(java.util.List.of(apply), java.util.List.of(restore.getSuppressed()));
		assertEquals(0, apply.getSuppressed().length);
		assertEquals(1, fixture.restores);
		assertEquals(0, fixture.commits);
	}

	/** A caught restore failure during a non-writing phase may not proceed to apply. */
	@ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"VALIDATE,false", "AUTHORIZE,false", "CAPTURE,false", "VALIDATE,true", "AUTHORIZE,true", "CAPTURE,true"})
	void fatalRestoreLatchBeforeApplyStopsAllLaterSteps(String phase, boolean failAfterLatch) {
		var fatal = new InternalError("nested restore fatal");
		Error[] pending = { null };
		var phases = new java.util.ArrayList<String>();
		ModelTransaction.Steps<Integer, Integer> steps = new ModelTransaction.Steps<>() {
			private void visit(String stage) {
				phases.add(stage);
				if (phase.equals(stage)) {
					pending[0] = fatal;
					if (failAfterLatch) throw new IllegalStateException("another refusal after nested failure");
				}
			}
			@Override public void validate() { visit("VALIDATE"); }
			@Override public void authorize() { visit("AUTHORIZE"); }
			@Override public Integer capture() { visit("CAPTURE"); return 1; }
			@Override public ModelTransaction.Mutation<Integer> apply() { visit("APPLY"); return ModelTransaction.Mutation.changed(2); }
			@Override public void schedule() { visit("SCHEDULE"); }
			@Override public void checkInvariants() { visit("INVARIANT"); }
			@Override public void restore(Integer before) { visit("RESTORE"); }
			@Override public void commit(Integer result) { visit("COMMIT"); }
		};
		ModelTransaction.RestoreBoundary boundary = new ModelTransaction.RestoreBoundary() {
			@Override public Throwable failed(Throwable edit, Throwable restore) { return RestorationFailure.primary(edit, restore); }
			@Override public Error pendingFatal() { return pending[0]; }
		};
		assertSame(fatal, assertThrows(Error.class, () -> ModelTransaction.execute(steps, boundary)));
		var expected = java.util.List.of("VALIDATE", "AUTHORIZE", "CAPTURE");
		assertEquals(expected.subList(0, expected.indexOf(phase) + 1), phases);
	}

	private static final class Fixture implements ModelTransaction.Steps<Integer, Integer> {
		private final ModelTransaction.Stage failingStage;
		private int value = 4;
		private int commits;
		private boolean failRestore;
		private Error restoreFatal;
		private int restores;
		private boolean failCommit;
		private boolean failApply;
		private Throwable failure = new IllegalStateException("injected failure");

		Fixture(ModelTransaction.Stage failingStage) {
			this.failingStage = failingStage;
		}

		@Override public void validate() throws Exception {
			if (failingStage == ModelTransaction.Stage.VALIDATE) throw (Exception) failure;
		}
		@Override public void authorize() throws Exception {
			if (failingStage == ModelTransaction.Stage.AUTHORIZE) throw (Exception) failure;
		}
		@Override public Integer capture() throws Exception {
			if (failingStage == ModelTransaction.Stage.CAPTURE) throw (Exception) failure;
			return value;
		}
		@Override public ModelTransaction.Mutation<Integer> apply() {
			value++;
			if (failApply) throw (Error) failure;
			if (failingStage == ModelTransaction.Stage.APPLY) throw (IllegalStateException) failure;
			return ModelTransaction.Mutation.changed(value);
		}
		@Override public void schedule() throws Exception {
			if (failingStage == ModelTransaction.Stage.SCHEDULE) throw (Exception) failure;
		}
		@Override public void checkInvariants() throws Exception {
			if (failingStage == ModelTransaction.Stage.INVARIANT) throw (Exception) failure;
		}
		@Override public void restore(Integer snapshot) {
			restores++;
			if (failRestore) throw new IllegalStateException("injected rollback failure");
			value = snapshot;
			if (restoreFatal != null) throw restoreFatal;
		}
		@Override public void commit(Integer result) {
			commits++;
			if (failCommit) {
				if (failure instanceof Error fatal) throw fatal;
				throw new IllegalStateException("injected publication failure");
			}
		}
	}
}
