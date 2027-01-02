/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.model.NodeModel;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

/**
 * #4177: a fatal error that stops a restore ends the whole command, also when a caller inside the command
 * goes on after it. The errors are made in advance; nothing here says that a real failure of the virtual
 * machine can be survived.
 */
class FatalRestoreFailureTest {
	private Document a;
	private Document b;
	private Document c;
	private AlertPresenter oldPresenter;
	private boolean oldBatch;
	private boolean oldClient;
	private final List<String> warnings = new ArrayList<>();
	private final List<String> olderRestores = new ArrayList<>();

	private static final class Document {
		final Project project;
		final NormalTask task;
		final DataFactoryUndoController undo = new DataFactoryUndoController();
		final List<Object> events = new ArrayList<>();
		final long revision;
		final String original;

		Document(String name) {
			project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
			project.initialize(false, false);
			project.setName(name);
			project.setFileName(name + ".mpo");
			task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			original = "Task of " + name;
			task.setName(original);
			project.recalculate();
			project.setAllDirty();
			project.markSaved();
			undo.clear();
			project.addObjectListener(events::add);
			project.addScheduleListener(events::add);
			revision = project.getMutationState().revision();
		}

		void rename(String name) {
			try {
				project.getTaskModel().setFieldValue(Configuration.getFieldFromId("Field.name"),
					project.getTaskModel().search(task), this, name, null, NodeModel.NORMAL);
			} catch (FieldParseException unexpected) {
				throw new AssertionError(unexpected);
			}
		}

		/** Returns whether the edit reported success. */
		boolean edit(Runnable work) {
			return project.runModelCommand(mark -> {
				mark.run();
				work.run();
				return Boolean.TRUE;
			}, Boolean.TRUE::equals, changed -> Boolean.TRUE);
		}

		void assertNothingReported() {
			assertEquals(revision, project.getMutationState().revision(), project.getName());
			assertEquals(List.of(), events, project.getName());
			assertFalse(undo.canUndo(), project.getName());
			assertFalse(undo.getEditSupport().hasPendingHistory(), project.getName());
		}

		void assertUncertain() {
			assertTrue(project.isContentUncertain(), project.getName());
			assertTrue(project.isReadOnly(), project.getName());
			assertTrue(project.keepsLastGoodState(project.getFileName()), project.getName());
			assertNothingReported();
		}

		void assertUntouched() {
			assertEquals(original, task.getName());
			assertFalse(project.isContentUncertain(), project.getName());
			assertFalse(project.isReadOnly(), project.getName());
			assertFalse(project.needsSaving(), project.getName());
			assertNothingReported();
		}
	}

	@BeforeEach
	void createDocuments() throws Exception {
		a = new Document("A");
		b = new Document("B");
		c = new Document("C");
		var presenter = Alert.class.getDeclaredField("presenter");
		presenter.setAccessible(true);
		oldPresenter = (AlertPresenter) presenter.get(null);
		oldBatch = Environment.isBatchMode();
		oldClient = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new AlertPresenter() {
			@Override public void warn(Object message, Object parent) { }
			@Override public void error(Object message, Object parent) {
				assertFalse(ProjectMutationState.isCoordinatorHeldByCurrentThread());
				warnings.add(String.valueOf(message));
			}
			@Override public int confirmYesNo(Object message) { return Alert.NO_OPTION; }
			@Override public int confirm(Object message) { return Alert.CANCEL_OPTION; }
			@Override public boolean okCancel(Object message) { return false; }
			@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
		});
	}

	@AfterEach
	void restoreEnvironment() {
		Alert.setPresenter(oldPresenter);
		Environment.setClientSide(oldClient);
		Environment.setBatchMode(oldBatch);
		for (Document document : List.of(a, b, c)) document.project.dispose();
	}

	private static Error error(Class<? extends Error> kind) throws ReflectiveOperationException {
		return kind.getConstructor().newInstance();
	}

	/** An edit of B that fails, and whose way back stops at the error. */
	private void failInB(Throwable editFailure, Error restoreFailure) {
		b.edit(() -> {
			b.rename("Half of B");
			b.project.beforeRestore(() -> { throw restoreFailure; });
			sneak(editFailure);
		});
	}

	@SuppressWarnings("unchecked")
	private static <E extends Throwable> void sneak(Throwable failure) throws E { throw (E) failure; }

	private void assertBothStayAsTheyWere() {
		assertEquals("Half of A", a.task.getName());
		assertEquals("Half of B", b.task.getName());
		assertEquals(List.of(), olderRestores, "nothing may be restored after the error");
		a.assertUncertain();
		b.assertUncertain();
		assertEquals(Set.of(Messages.format("Message.contentUncertain", "A"), Messages.format("Message.contentUncertain", "B")),
			Set.copyOf(warnings));
		assertEquals(2, warnings.size());
		assertFalse(ProjectMutationState.isCoordinatorHeldByCurrentThread());
	}

	/** The cause and suppressed errors can be followed to an end, and each is listed once. */
	private static Set<Throwable> diagnosis(Throwable failure) {
		Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		collect(failure, seen);
		return seen;
	}

	private static void collect(Throwable failure, Set<Throwable> seen) {
		if (failure == null) return;
		assertTrue(seen.add(failure), "listed twice: " + failure);
		collect(failure.getCause(), seen);
		for (Throwable suppressed : failure.getSuppressed()) collect(suppressed, seen);
	}

	@ParameterizedTest
	@CsvSource({
		"java.lang.OutOfMemoryError,goes on", "java.lang.InternalError,goes on", "java.lang.ThreadDeath,goes on",
		"java.lang.OutOfMemoryError,throws it again", "java.lang.InternalError,throws it again", "java.lang.ThreadDeath,throws it again",
		"java.lang.OutOfMemoryError,throws another", "java.lang.InternalError,throws another", "java.lang.ThreadDeath,throws another",
		"java.lang.OutOfMemoryError,wraps it", "java.lang.InternalError,wraps it", "java.lang.ThreadDeath,wraps it" })
	void theEditAroundAnUnrestoredOneNeverReportsSuccess(Class<? extends Error> kind, String caller) throws Exception {
		Error fatal = error(kind);
		var refused = new IllegalStateException("the edit of B failed");
		var another = new IllegalArgumentException("the edit of A failed as well");
		boolean[] success = { false };
		Throwable[] receivedInside = { null };

		Throwable received = assertThrows(Throwable.class, () -> success[0] = a.edit(() -> {
			a.project.beforeRestore(() -> olderRestores.add("A"));
			a.rename("Half of A");
			Throwable inner = receivedInside[0] = assertThrows(Throwable.class, () -> failInB(refused, fatal));
			switch (caller) {
				case "throws it again" -> sneak(inner);
				case "throws another" -> throw another;
				case "wraps it" -> throw new IllegalStateException("wrapped", inner);
				default -> { }
			}
		}), () -> "reported success; revision " + a.revision + " -> " + a.project.getMutationState().revision()
			+ ", events " + a.events.size() + ", uncertain " + a.project.isContentUncertain());

		assertFalse(success[0]);
		assertSame(fatal, received);
		assertSame(fatal, receivedInside[0], "the caller of the inner edit can tell it from a refused one");
		assertBothStayAsTheyWere();
		Set<Throwable> diagnosis = diagnosis(received);
		assertTrue(diagnosis.contains(refused), "what was refused first stays known");
		assertEquals(caller.equals("throws another"), diagnosis.contains(another));
	}

	/** The exception is caught inside the inner command already, so the outer one sees no failure at all. */
	@ParameterizedTest
	@ValueSource(classes = { OutOfMemoryError.class, InternalError.class, ThreadDeath.class })
	void anInnerEditThatCatchesTheErrorReportsNoSuccessEither(Class<? extends Error> kind) throws Exception {
		Error fatal = error(kind);
		boolean[] success = { false, false };
		Throwable received = assertThrows(Throwable.class, () -> success[0] = a.edit(() -> {
			a.project.beforeRestore(() -> olderRestores.add("A"));
			a.rename("Half of A");
			assertSame(fatal, assertThrows(Throwable.class, () -> success[1] = b.edit(() ->
				assertThrows(Throwable.class, () -> failInB(new IllegalStateException("the edit of B failed"), fatal)))));
		}));
		assertSame(fatal, received);
		assertFalse(success[0] || success[1]);
		assertBothStayAsTheyWere();
	}

	@ParameterizedTest
	@ValueSource(classes = { OutOfMemoryError.class, InternalError.class, ThreadDeath.class })
	void noOtherDocumentIsWrittenAfterTheErrorAndTheNextEditWorks(Class<? extends Error> kind) throws Exception {
		Error fatal = error(kind);
		boolean[] wrote = { false };
		assertSame(fatal, assertThrows(Throwable.class, () -> a.edit(() -> {
			a.rename("Half of A");
			assertThrows(Throwable.class, () -> failInB(new IllegalStateException("the edit of B failed"), fatal));
			assertSame(fatal, assertThrows(Throwable.class, () -> c.edit(() -> wrote[0] = true)));
			assertSame(fatal, assertThrows(Throwable.class, () -> c.rename("Half of C")));
		})));
		assertFalse(wrote[0]);
		assertBothStayAsTheyWere();
		c.assertUntouched();

		c.rename("Later");
		assertEquals("Later", c.task.getName());
		assertEquals(c.revision + 1, c.project.getMutationState().revision());
		assertFalse(c.events.isEmpty());
		c.undo.undo();
		assertEquals(c.original, c.task.getName());
	}

	/** C finished inside the command before the error, so its success is taken back with the rest. */
	@Test
	void anEditThatFinishedBeforeTheErrorIsWithdrawn() {
		var fatal = new OutOfMemoryError("made in advance");
		assertSame(fatal, assertThrows(Throwable.class, () -> a.edit(() -> {
			a.rename("Half of A");
			c.rename("Finished inside");
			assertThrows(Throwable.class, () -> failInB(new IllegalStateException("the edit of B failed"), fatal));
		})));
		assertEquals("Finished inside", c.task.getName());
		c.assertUncertain();
		a.assertUncertain();
		b.assertUncertain();
		assertEquals(3, warnings.size());
	}

	/** The outer command only calls another one; its own document is protected all the same. */
	@Test
	void aCommandThatOnlyCallsTheUnrestoredEditReportsNoSuccess() {
		var fatal = new InternalError("made in advance");
		assertSame(fatal, assertThrows(Throwable.class, () -> a.project.runModelCommand(outer -> {
			assertThrows(Throwable.class, () -> b.edit(() -> {
				b.project.beforeRestore(() -> { throw fatal; });
				throw new IllegalStateException("the edit of B failed");
			}));
			return Boolean.TRUE;
		}, Boolean.TRUE::equals, changed -> Boolean.TRUE)));
		a.assertUncertain();
		b.assertUncertain();
		assertFalse(ProjectMutationState.isCoordinatorHeldByCurrentThread());
	}

	/** The edit itself failed with such an error, but the way back works: nothing is uncertain. */
	@ParameterizedTest
	@ValueSource(classes = { OutOfMemoryError.class, InternalError.class, ThreadDeath.class,
		AssertionError.class, IllegalStateException.class })
	void aFailedEditWithAWorkingWayBackIsTakenBack(Class<? extends Throwable> kind) throws Exception {
		Throwable failure = kind.getConstructor().newInstance();
		assertSame(failure, assertThrows(Throwable.class, () -> a.edit(() -> {
			a.rename("Half of A");
			b.edit(() -> {
				b.rename("Half of B");
				sneak(failure);
			});
		})));
		a.assertUntouched();
		b.assertUntouched();

		// Caught inside: B has its own state to go back to, so the outer edit goes on.
		assertTrue(a.edit(() -> {
			a.rename("Accepted");
			assertSame(failure, assertThrows(Throwable.class, () -> b.edit(() -> {
				b.rename("Half of B");
				sneak(failure);
			})));
		}));
		assertEquals("Accepted", a.task.getName());
		assertEquals(a.revision + 1, a.project.getMutationState().revision());
		assertTrue(a.undo.canUndo());
		b.assertUntouched();
		assertEquals(List.of(), warnings);
	}

	/** #3696: an ordinary failure of one restore leaves the older ones running and the first failure primary. */
	@ParameterizedTest
	@ValueSource(classes = { AssertionError.class, IllegalStateException.class })
	void anOrdinaryRestoreFailureKeepsItsHandling(Class<? extends Throwable> kind) throws Exception {
		Throwable broken = kind.getConstructor().newInstance();
		var refused = new IllegalArgumentException("the edit failed");
		assertSame(refused, assertThrows(Throwable.class, () -> a.edit(() -> {
			a.project.beforeRestore(() -> olderRestores.add("A"));
			a.rename("Half of A");
			b.edit(() -> {
				b.rename("Half of B");
				b.project.beforeRestore(() -> sneak(broken));
				throw refused;
			});
		})));
		assertEquals(List.of(broken), List.of(refused.getSuppressed()));
		assertEquals(List.of("A"), olderRestores);
		assertEquals(a.original, a.task.getName());
		assertEquals(b.original, b.task.getName());
		a.assertUncertain();
		b.assertUncertain();
		assertEquals(2, warnings.size());
	}
	/** #4250: the inner restore failed ordinarily; catching its edit exception cannot commit the outer command. */
	@ParameterizedTest
	@ValueSource(classes = { AssertionError.class, IllegalStateException.class })
	void caughtOrdinaryRestoreFailureCannotReportOuterSuccess(Class<? extends Throwable> kind) throws Exception {
		Throwable broken = kind.getConstructor().newInstance();
		var refused = new IllegalArgumentException("B edit failed");
		boolean[] success = { false };
		assertThrows(Throwable.class, () -> success[0] = a.edit(() -> {
			a.project.beforeRestore(() -> olderRestores.add("A"));
			a.rename("Half of A");
			assertSame(refused, assertThrows(Throwable.class, () -> b.edit(() -> {
				b.rename("Half of B");
				b.project.beforeRestore(() -> sneak(broken));
				throw refused;
			})));
			assertEquals(List.of(broken), List.of(refused.getSuppressed()));
		}));
		assertFalse(success[0]);
		assertEquals(List.of("A"), olderRestores, "ordinary failures still run older restores");
		assertEquals(a.original, a.task.getName());
		assertEquals(b.original, b.task.getName());
		a.assertUncertain();
		b.assertUncertain();
		c.assertUntouched();
		assertEquals(2, warnings.size());
		assertFalse(ProjectMutationState.isCoordinatorHeldByCurrentThread());
	}

	/** Fault injection through the real ProjectTaskMutation caller, not a native GUI nesting claim. */
	private static final class BrokenRestoreTask extends NormalTask {
		private Error restoreFailure;
		private int failedRestores;

		BrokenRestoreTask(Project owner) { super(owner); }

		@Override public void restoreDetail(Object source, Object backup, boolean isChild) {
			if (restoreFailure != null) {
				failedRestores++;
				throw restoreFailure;
			}
			super.restoreDetail(source, backup, isChild);
		}
	}

	@ParameterizedTest
	@ValueSource(classes = { OutOfMemoryError.class, InternalError.class, ThreadDeath.class })
	void actualTaskMutationRestoreFatalCannotBeCaughtAndCommittedOutside(Class<? extends Error> kind) throws Exception {
		Error fatal = error(kind);
		var refused = new IllegalStateException("inner task mutation failed");
		// Add the injected task before recording this fresh document's baseline.
		var undo = new DataFactoryUndoController();
		Project owner = Project.createProject(ResourcePool.createRourcePool("D", undo), undo);
		owner.initialize(false, false);
		owner.setName("D");
		owner.setFileName("D.mpo");
		BrokenRestoreTask fault = new BrokenRestoreTask(owner);
		owner.connectTask(fault);
		owner.addToDefaultOutline(null, com.microproject.node.NodeFactory.getInstance().createNode(fault));
		fault.setName("Original D");
		owner.recalculate();
		owner.markSaved();
		undo.clear();
		long revision = owner.getMutationState().revision();
		var events = new ArrayList<Object>();
		owner.addObjectListener(events::add);
		owner.addScheduleListener(events::add);
		try {
			Throwable[] observedInside = { null };
			boolean[] reported = { false };
			Error escaped = assertThrows(Error.class, () -> reported[0] = a.edit(() -> {
				a.project.beforeRestore(() -> olderRestores.add("A"));
				a.rename("Half of A");
				observedInside[0] = assertThrows(Throwable.class, () ->
					ProjectTaskMutation.run(owner, ProjectTaskSnapshot::capture, this, this, "injected",
						new ProjectTaskMutation.Operation() {
							@Override public void authorize() { }
							@Override public void apply() {
								fault.setName("Half of D");
								fault.restoreFailure = fatal;
								throw refused;
							}
						}));
			}));
			assertSame(fatal, escaped);
			assertSame(fatal, observedInside[0]);
			assertFalse(reported[0]);
			assertEquals(1, fault.failedRestores, "first fatal restore must not be retried");
			assertEquals(List.of(), olderRestores);
			assertTrue(owner.isContentUncertain());
			assertTrue(owner.isReadOnly());
			assertTrue(owner.keepsLastGoodState(owner.getFileName()));
			assertEquals(revision, owner.getMutationState().revision());
			assertEquals(List.of(), events);
			assertFalse(undo.canUndo());
			assertFalse(undo.getEditSupport().hasPendingHistory());
			a.assertUncertain();
			b.assertUntouched();
			c.assertUntouched();
			assertTrue(diagnosis(escaped).contains(refused));
		} finally { owner.dispose(); }
	}

	/** An enclosing staged transaction may not publish after its apply callback caught an unrepaired edit. */
	@ParameterizedTest
	@ValueSource(classes = { AssertionError.class, IllegalStateException.class })
	void nestedStagedTransactionDoesNotCommitAfterOrdinaryRestoreFailure(Class<? extends Throwable> kind) throws Exception {
		var broken = kind.getConstructor().newInstance();
		var refused = new IllegalArgumentException("B edit failed");
		var stages = new ArrayList<String>();
		var observed = new Throwable[1];
		assertThrows(Throwable.class, () -> a.edit(() -> {
			a.rename("Half of A");
			var steps = new com.microproject.transaction.ModelTransaction.Steps<String, Boolean>() {
				@Override public void validate() { }
				@Override public void authorize() { }
				@Override public String capture() { return a.task.getName(); }
				@Override public com.microproject.transaction.ModelTransaction.Mutation<Boolean> apply() {
					a.rename("Staged A");
					assertSame(refused, assertThrows(Throwable.class, () -> b.edit(() -> {
						b.rename("Half of B");
						b.project.beforeRestore(() -> sneak(broken));
						throw refused;
					})));
					return com.microproject.transaction.ModelTransaction.Mutation.changed(Boolean.TRUE);
				}
				@Override public void schedule() { stages.add("schedule"); }
				@Override public void checkInvariants() { stages.add("invariant"); }
				@Override public void restore(String before) { stages.add("restore"); a.task.setName(before); }
				@Override public void commit(Boolean value) { stages.add("commit"); }
			};
			observed[0] = assertThrows(com.microproject.transaction.ModelTransaction.ModelTransactionException.class,
				() -> com.microproject.transaction.ModelTransaction.execute(steps, Project.modelRestoreBoundary(List.of(a.project))));
		}));
		assertEquals(List.of("restore"), stages);
		assertTrue(diagnosis(observed[0]).contains(refused));
		assertEquals(a.original, a.task.getName());
		assertEquals(b.original, b.task.getName());
		a.assertUncertain();
		b.assertUncertain();
		c.assertUntouched();
	}

}
