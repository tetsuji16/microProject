/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.EventQueue;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldParseException;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.model.NodeModel;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

/** #4031: an edit made while an ended command still announces its result is a command of its own. */
class CommandAnnouncementIsolationTest {
	private Document failing;
	private Document healthy;
	private AlertPresenter oldPresenter;
	private boolean oldBatch;
	private boolean oldClient;
	private final List<String> warnings = new ArrayList<>();
	private Runnable whileWarning = () -> { };

	private record Document(Project project, NormalTask first, NormalTask second, DataFactoryUndoController undo) {
		static Document create(String name) {
			var undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
			project.initialize(false, false);
			project.setName(name);
			NormalTask first = (NormalTask) project.createLocalTaskNode(null).getImpl();
			NormalTask second = (NormalTask) project.createLocalTaskNode(null).getImpl();
			first.setName("First");
			second.setName("Second");
			project.recalculate();
			project.setAllDirty();
			project.markSaved();
			undo.clear();
			return new Document(project, first, second, undo);
		}

		void rename(NormalTask task, String name) {
			try {
				project.getTaskModel().setFieldValue(Configuration.getFieldFromId("Field.name"),
					project.getTaskModel().search(task), this, name, null, NodeModel.NORMAL);
			} catch (FieldParseException unexpected) {
				throw new AssertionError(unexpected);
			}
		}

		List<String> names() { return List.of(first.getName(), second.getName()); }

		/** A batch whose second row is refused; the caller of the row goes on, as a table edit does. */
		void renameBothButRefuseTheSecond() {
			project.runModelCommand(batch -> {
				batch.run();
				rename(first, "PARTIAL");
				assertThrows(IllegalArgumentException.class, () -> project.runModelMutation(row -> {
					row.run();
					second.setName("REFUSED");
					throw new IllegalArgumentException("the second row was refused");
				}));
				return Boolean.TRUE;
			}, Boolean.TRUE::equals, changed -> Boolean.TRUE);
		}

		/** An edit that fails and whose restore fails too, so that the document warns about its content. */
		void failWithoutRestore() {
			project.runModelCommand(edit -> {
				edit.run();
				rename(first, "Uncertain");
				project.beforeRestore(() -> { throw new IllegalStateException("the restore failed"); });
				throw new IllegalStateException("the edit failed");
			}, Boolean.TRUE::equals, changed -> Boolean.TRUE);
		}
	}

	@BeforeEach
	void createDocuments() throws Exception {
		failing = Document.create("failing");
		healthy = Document.create("healthy");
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
				warnings.add(String.valueOf(message));
				whileWarning.run();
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
		failing.project().dispose();
		healthy.project().dispose();
	}

	@Test
	void aFatalRestoreFailureProtectsBothDocumentsEvenWhenOlderCapturesCannotRun() {
		var fatal = new OutOfMemoryError("simulated restore failure");
		var failure = assertThrows(OutOfMemoryError.class, () -> failing.project().runModelCommand(outer -> {
			outer.run();
			failing.rename(failing.first(), "Outer");
			healthy.rename(healthy.first(), "Inner");
			failing.project().beforeRestore(() -> { throw fatal; });
			throw new IllegalStateException("edit failed");
		}, Boolean.TRUE::equals, changed -> Boolean.TRUE));

		assertSame(fatal, failure); // #4177: not the failure of the edit, which a caller takes for a refusal
		assertEquals("edit failed", failure.getSuppressed()[0].getMessage());
		assertEquals("Outer", failing.first().getName());
		assertEquals("Inner", healthy.first().getName());
		assertTrue(failing.project().isContentUncertain());
		assertTrue(healthy.project().isContentUncertain());
		assertTrue(failing.project().isReadOnly());
		assertTrue(healthy.project().isReadOnly());
	}

	@Test
	void aRefusedBatchFromTheEventLoopOfAWarningIsTakenBackAsAWhole() throws Exception {
		long revision = healthy.project().getMutationState().revision();
		Throwable[] refused = new Throwable[1];
		boolean[] coordinatorHeld = { true };
		List<String> visibleNames = new ArrayList<>();
		List<Boolean> readOnly = new ArrayList<>();
		whileWarning = () -> {
			coordinatorHeld[0] = ProjectMutationState.isCoordinatorHeldByCurrentThread();
			SecondaryLoop loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
			EventQueue.invokeLater(() -> {
				try {
					visibleNames.addAll(failing.names());
					readOnly.add(failing.project().isReadOnly());
					healthy.renameBothButRefuseTheSecond();
				} catch (Throwable failure) {
					refused[0] = failure;
				} finally {
					loop.exit();
				}
			});
			assertTrue(loop.enter());
		};

		EventQueue.invokeAndWait(() -> {
			var failure = assertThrows(IllegalStateException.class, failing::failWithoutRestore);
			assertEquals("the edit failed", failure.getMessage());
			assertEquals("the restore failed", failure.getSuppressed()[0].getMessage());
		});

		assertFalse(coordinatorHeld[0]);
		assertEquals(List.of("First", "Second"), visibleNames);
		assertEquals(List.of(true), readOnly);
		assertEquals(1, warnings.size());
		assertTrue(failing.project().isContentUncertain());
		assertInstanceOf(IllegalStateException.class, refused[0], "the batch must not report success");
		assertEquals(List.of("First", "Second"), healthy.names());
		assertEquals(revision, healthy.project().getMutationState().revision());
		assertFalse(healthy.project().needsSaving());
		assertFalse(healthy.undo().canUndo());
		assertFalse(healthy.project().isContentUncertain());
	}

	@Test
	void anAcceptedEditFromAWarningCommitsWithItsOwnHistory() {
		whileWarning = () -> healthy.rename(healthy.first(), "Renamed");
		assertThrows(IllegalStateException.class, failing::failWithoutRestore);

		assertEquals(List.of("Renamed", "Second"), healthy.names());
		assertTrue(healthy.project().needsSaving());
		healthy.undo().undo();
		assertEquals(List.of("First", "Second"), healthy.names());
		healthy.undo().redo();
		assertEquals(List.of("Renamed", "Second"), healthy.names());
	}

	/** The announcement of a successful command is the same situation: its rollback is over. */
	@Test
	void aRefusedBatchFromTheAnnouncementOfASuccessfulEditIsTakenBackAsAWhole() {
		Throwable[] refused = new Throwable[1];
		boolean[] once = { false };
		failing.project().addObjectListener(event -> {
			if (once[0]) return;
			once[0] = true;
			try {
				healthy.renameBothButRefuseTheSecond();
			} catch (IllegalStateException expected) {
				refused[0] = expected;
			}
		});
		failing.rename(failing.first(), "Accepted");

		assertTrue(once[0]);
		assertInstanceOf(IllegalStateException.class, refused[0], "the batch must not report success");
		assertEquals("Accepted", failing.first().getName());
		assertEquals(List.of("First", "Second"), healthy.names());
	}

	@Test
	void theNextEditAfterANestedOneStartsFresh() throws Exception {
		whileWarning = () -> assertThrows(IllegalStateException.class, healthy::renameBothButRefuseTheSecond);
		assertThrows(IllegalStateException.class, failing::failWithoutRestore);
		var current = CommandRollback.class.getDeclaredField("CURRENT");
		current.setAccessible(true);
		assertNull(((ThreadLocal<?>) current.get(null)).get());
		healthy.rename(healthy.second(), "Later");
		assertEquals(List.of("First", "Later"), healthy.names());
	}
}
