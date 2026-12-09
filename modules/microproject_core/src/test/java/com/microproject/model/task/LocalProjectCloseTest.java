/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.model.resource.ResourcePool;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.FilePathUtils;
import com.microproject.workspace.WorkspaceSetting;

class LocalProjectCloseTest {
	@Test
	void replacementWithTheSameLegacyIdIsNotClosedByTheOldAttempt(@TempDir Path temp) throws Exception {
		var factory = ProjectFactory.createInstance();
		Project original = project(temp.resolve("original.mpo"));
		Project replacement = project(temp.resolve("replacement.mpo"));
		replacement.setUniqueId(original.getUniqueId());
		factory.addProject(original, false, false);
		CollaborationSession session = startSession(original);
		var attempt = LocalProjectClose.captureConsent(factory.getPortfolio().getNodeModel(), original);
		assertNotNull(attempt);
		try {
			try (var operation = session.beginExternalProjectRefresh()) {
				assertTrue(attempt.prepare(false, () -> true));
				assertTrue(factory.getPortfolio().replaceProject(original, replacement, false));
			}
			assertTrue(attempt.awaitQuiescence(() -> false));
			assertFalse(attempt.accept(nodes -> fail("old project must not detach the replacement"), null, () -> false));
			attempt.releaseRejectedPreparation();
			assertSame(replacement, factory.findFromId(replacement.getUniqueId()));
			assertSame(session, original.getCollaborationSession());
			assertTrue(session.tryAcquireTaskLock(original.getTaskOutlineIterator().next()));
		} finally {
			attempt.releaseRejectedPreparation();
			session.stop();
		}
	}

	@Test
	void cancellationReopensAdmissionWithoutReplacingTheSession(@TempDir Path temp) throws Exception {
		var factory = ProjectFactory.createInstance();
		Project project = project(temp.resolve("cancel.mpo"));
		factory.addProject(project, false, false);
		CollaborationSession session = startSession(project);
		var attempt = LocalProjectClose.captureConsent(factory.getPortfolio().getNodeModel(), project);
		assertNotNull(attempt);
		try {
			try (var originalOperation = session.beginExternalProjectRefresh()) {
				assertTrue(attempt.prepare(false, () -> true));
				AtomicInteger checks = new AtomicInteger();
				assertFalse(attempt.awaitQuiescence(() -> checks.incrementAndGet() >= 2),
					"cancellation must not wait for the held operation");
				assertNull(session.beginClosePreparation(), "the attempt acquired a reversible ticket before cancellation");
				attempt.releaseRejectedPreparation();
			}
			assertSame(project, factory.findFromId(project.getUniqueId()));
			assertSame(session, project.getCollaborationSession());
			assertTrue(session.tryAcquireTaskLock(project.getTaskOutlineIterator().next()));
		} finally {
			attempt.releaseRejectedPreparation();
			session.stop();
		}
	}

	@Test
	void acceptedCleanupFinishesBeforeUndoCanReopenTheSameModelEvenWithoutAJobWait(@TempDir Path temp)
			throws Exception {
		var factory = ProjectFactory.createInstance();
		var model = factory.getPortfolio().getNodeModel();
		Project project = project(temp.resolve("project.mpo"), false);
		factory.addProject(project, false, false);
		CollaborationSession session = startSession(project);
		Path oldArtifact = Files.writeString(temp.resolve("old-extraction"), "old");
		Path reopenedArtifact = temp.resolve("reopened-extraction");
		var releaseStarted = new CountDownLatch(1);
		var finishRelease = new CountDownLatch(1);
		var restored = new CompletableFuture<Boolean>();
		var reopenedOwner = new AtomicReference<Project>();
		var attempt = LocalProjectClose.captureConsent(model, project);
		assertNotNull(attempt);
		try {
			assertTrue(attempt.prepare(false, () -> true));
			assertTrue(attempt.awaitQuiescence(() -> false));
			assertTrue(attempt.accept(nodes -> {
				project.getResourcePool().removeProject(project);
				project.disconnect();
				ProjectFactory.removePortfolioNodesAndPublish(model, nodes);
				ProjectMutationState.publishAfterAllScopes(() ->
					LocalProjectClose.afterTransportCleanup(project, () -> {
						releaseStarted.countDown();
						try {
							assertTrue(finishRelease.await(8, TimeUnit.SECONDS));
							Files.delete(oldArtifact);
						} catch (Exception e) {
							throw new AssertionError(e);
						}
					}));
			}, null, () -> false));
			assertTrue(releaseStarted.await(8, TimeUnit.SECONDS));
			assertNull(factory.findFromId(project.getUniqueId()), "the model must detach before transport or artifact I/O");
			LocalProjectClose.afterCloseCompleted(project, () -> {
				try {
					assertFalse(Files.exists(oldArtifact));
					// Exercise the exact identity handoff, rather than initializing a
					// synthetic scheduling engine on this transport worker.
					reopenedOwner.set(project);
					Files.writeString(reopenedArtifact, "new");
					restored.complete(true);
				} catch (Throwable failure) {
					restored.completeExceptionally(failure);
				}
			});
			assertFalse(restored.isDone(), "an Undo/reopen callback must stay pending until old release completes");
			finishRelease.countDown();
			assertTrue(restored.get(8, TimeUnit.SECONDS));
			assertSame(project, reopenedOwner.get());
			assertEquals("new", Files.readString(reopenedArtifact));
		} finally {
			finishRelease.countDown();
			attempt.releaseRejectedPreparation();
			session.stop();
		}
	}

	@Test
	void changingAnExternalAliasAfterProbeRejectsItsStaleCloseTransition(@TempDir Path temp) throws Exception {
		var factory = ProjectFactory.createInstance();
		var model = factory.getPortfolio().getNodeModel();
		Path originalPath = temp.resolve("target.mpo");
		Project target = project(originalPath);
		Project survivor = project(temp.resolve("survivor.mpo"));
		factory.addProject(target, false, false);
		factory.addProject(survivor, false, false);
		var task = survivor.getTaskOutlineIterator().next();
		task.setUniqueId(target.getTaskOutlineIterator().next().getUniqueId());
		task.setProjectId(target.getUniqueId() + 1);
		Path alias;
		try {
			alias = Files.createSymbolicLink(temp.resolve("alias.mpo"), originalPath);
		} catch (UnsupportedOperationException | java.io.IOException unavailable) {
			alias = temp.resolve(".").resolve(originalPath.getFileName());
		}
		assertTrue(FilePathUtils.sameFileIdentity(alias.toString(), originalPath.toString()));
		task.setExternalProjectFile(alias.toString());
		task.setExternal(false);
		survivor.addExternalTask(task);

		var stale = LocalProjectClose.captureConsent(model, target);
		assertNotNull(stale);
		assertTrue(stale.prepare(false, () -> true));
		assertTrue(stale.awaitQuiescence(() -> false));
		task.setExternalProjectFile(temp.resolve("different.mpo").toString());
		assertFalse(stale.accept(nodes -> fail("stale alias must not close the project"), null, () -> false));
		stale.releaseRejectedPreparation();
		assertFalse(task.isExternal());
		assertSame(target, factory.findFromId(target.getUniqueId()));

		task.setExternalProjectFile(alias.toString());
		var accepted = LocalProjectClose.captureConsent(model, target);
		assertNotNull(accepted);
		assertTrue(accepted.prepare(false, () -> true));
		assertTrue(accepted.awaitQuiescence(() -> false));
		assertTrue(accepted.accept(nodes -> ProjectFactory.removePortfolioNodesAndPublish(model, nodes), null, () -> false));
		assertTrue(task.isExternal(), "canonical file alias still counts when no project-id match exists");
		assertSame(survivor, factory.findFromId(survivor.getUniqueId()));
	}

	@Test
	void editorInspectionFailureIsAVetoNotAnOptionalWorkspaceFailure(@TempDir Path temp) throws Exception {
		var factory = ProjectFactory.createInstance();
		var model = factory.getPortfolio().getNodeModel();
		Project project = project(temp.resolve("unverifiable.mpo"));
		factory.addProject(project, false, false);
		var attempt = LocalProjectClose.captureConsent(model, project);
		assertNotNull(attempt);
		assertTrue(attempt.prepare(false, () -> true));
		assertTrue(attempt.awaitQuiescence(() -> false));
		assertFalse(attempt.accept(nodes -> fail("close must not detach an unverifiable editor"), new ProjectFactory.CloseView() {
			@Override public boolean hasUncommittedEdit(Project p) { throw new IllegalStateException("editor unavailable"); }
			@Override public WorkspaceSetting captureWorkspace(Project p) { return fail("workspace capture must not bypass verification"); }
		}, () -> false));
		assertSame(project, factory.findFromId(project.getUniqueId()));
	}

	private static Project project(Path path) throws Exception {
		return project(path, true);
	}

	private static Project project(Path path, boolean includeTask) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool(path.getFileName().toString(), undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName(path.getFileName().toString());
		project.setLocal(true);
		project.initialize(false, false);
		if (includeTask) {
			var task = project.createScriptedTask();
			task.setName("Editable task");
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
		}
		project.setFileName(Files.writeString(path, "file identity for metadata ownership").toString());
		project.markSaved();
		return project;
	}

	private static CollaborationSession startSession(Project project) {
		var session = CollaborationSession.create(project, project.getFileName(), "close-core-test");
		assertNotNull(session);
		project.setCollaborationSession(session);
		session.start();
		return session;
	}
}
