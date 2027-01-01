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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.job.JobRunnable;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.FilePathUtils;
import com.microproject.util.OpenProjectFileIdentity;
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
	void aPoolLinkWithANegativeUidIsNotAStandaloneDocument(@TempDir Path temp) throws Exception {
		var factory = ProjectFactory.createInstance();
		var model = factory.getPortfolio().getNodeModel();
		Project project = project(temp.resolve("project.mpo"));
		Project other = project(temp.resolve("other.mpo"));
		factory.addProject(project, false, false);
		factory.addProject(other, false, false);
		project.setOpenedFileIdentity(com.microproject.util.OpenProjectFileIdentity.capture(project.getFileName()));
		for (long uid : new long[] { 4101L, -4101L }) {
			project.setUniqueId(uid);
			project.setLocal(true);
			project.setDirty(true);
			assertTrue(LocalProjectClose.captureConsent(model, project).coversDeferredStandaloneSave(), "unlinked " + uid);
			project.setSharedResourcePoolProjectId(uid - 1L);
			assertFalse(LocalProjectClose.captureConsent(model, project).coversDeferredStandaloneSave(), "sharer " + uid);
			project.setSharedResourcePoolProjectId(0L);
			other.setSharedResourcePoolProjectId(uid);
			assertFalse(LocalProjectClose.captureConsent(model, project).coversDeferredStandaloneSave(), "pool " + uid);
			other.setSharedResourcePoolProjectId(0L);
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

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void terminalJobBeforeClosePreparationReleasesOnlyItsExactSaveClaim(boolean failJob, @TempDir Path temp)
			throws Exception {
		var factory = ProjectFactory.createInstance();
		var model = factory.getPortfolio().getNodeModel();
		Path source = temp.resolve("terminal-close.mpo");
		Project owner = project(source);
		Project sibling = project(temp.resolve("other-close.mpo"));
		var binding = OpenProjectFileIdentity.capture(source.toString());
		assertNotNull(binding);
		owner.setOpenedFileIdentity(binding);
		owner.setGroupDirty(true);
		byte[] original = Files.readAllBytes(source);
		var modified = Files.getLastModifiedTime(source);
		factory.addProject(owner, false, false);
		factory.addProject(sibling, false, false);
		Node exactNode = model.search(owner);
		var pending = LocalProjectClose.captureConsent(model, owner);
		var siblingClose = LocalProjectClose.captureConsent(model, sibling);
		assertTrue(pending.coversDeferredStandaloneSave());
		assertTrue(siblingClose.prepare(false, () -> true));
		try {
			var queue = new JobQueue("standalone-close-terminal-test", false);
			var done = new CountDownLatch(1);
			var enteredPreparation = new AtomicInteger();
			var failure = new IllegalStateException("controlled termination before close preparation");
			var job = new Job(queue, "terminal-close", "Terminal close", false);
			job.addRunnable(new JobRunnable("Claim close-save and stop before any writer") {
				@Override public Object run() {
					assertTrue(pending.beginDeferredStandaloneSave(getJob()));
					assertTrue(LocalProjectClose.hasPendingClose(owner));
					assertTrue(LocalProjectClose.hasPendingClose(sibling));
					// Observe completion after the exact-owner rollback callback.
					getJob().addCompletionRunnable(done::countDown);
					if (failJob) throw failure;
					getJob().cancel();
					return null;
				}
			});
			job.addRunnable(new JobRunnable("Close preparation must not run") {
				@Override public Object run() { enteredPreparation.incrementAndGet(); return null; }
			});
			assertTrue(queue.trySchedule(job));
			assertTrue(done.await(8, TimeUnit.SECONDS), "terminal job did not complete after acquiring its claim");
			if (failJob) assertSame(failure, job.getFailureException());
			else {
				assertTrue(job.isCanceled());
				assertNull(job.getFailureException());
			}
			assertEquals(0, enteredPreparation.get());
			assertFalse(LocalProjectClose.hasPendingClose(owner));
			assertTrue(LocalProjectClose.hasPendingClose(sibling), "one job must not remove a sibling's close ticket");
			assertSame(exactNode, model.search(owner));
			assertSame(binding, owner.getOpenedFileIdentity());
			assertTrue(owner.needsSaving());
			assertArrayEquals(original, Files.readAllBytes(source));
			assertEquals(modified, Files.getLastModifiedTime(source));

			var retry = LocalProjectClose.captureConsent(model, owner);
			var retried = new CountDownLatch(1);
			var retryJob = new Job(queue, "new-close", "Fresh close", false);
			retryJob.addRunnable(new JobRunnable("Fresh exact claim and accepted close revalidation") {
				@Override public Object run() {
					assertTrue(retry.beginDeferredStandaloneSave(getJob()));
					getJob().addCompletionRunnable(retried::countDown);
					assertTrue(retry.prepare(false, () -> true));
					assertTrue(retry.awaitQuiescence(getJob()::isCanceled));
					assertTrue(retry.accept(nodes -> {
						assertEquals(1, nodes.size());
						assertSame(exactNode, nodes.getFirst());
						ProjectFactory.removePortfolioNodesAndPublish(model, nodes);
					}, null, getJob()::isCanceled));
					retry.awaitAcceptedCleanup();
					return null;
				}
			});
			assertTrue(queue.trySchedule(retryJob));
			assertTrue(retried.await(8, TimeUnit.SECONDS), "the same owner could not complete a fresh close");
			assertNull(model.search(owner));
			assertFalse(LocalProjectClose.hasPendingClose(owner));
			assertTrue(LocalProjectClose.hasPendingClose(sibling));
			assertSame(binding, owner.getOpenedFileIdentity());
			assertArrayEquals(original, Files.readAllBytes(source));
			assertEquals(modified, Files.getLastModifiedTime(source));
		} finally {
			pending.releaseRejectedPreparation();
			siblingClose.releaseRejectedPreparation();
		}
	}

	@Test
	void standaloneDeferredSaveExcludesSharedPoolAndPossibleIncomingLinks(@TempDir Path temp) throws Exception {
		var factory = ProjectFactory.createInstance();
		var model = factory.getPortfolio().getNodeModel();
		Path source = temp.resolve("scope-owner.mpo");
		Project owner = project(source);
		Project peer = project(temp.resolve("scope-peer.mpo"));
		owner.setOpenedFileIdentity(OpenProjectFileIdentity.capture(source.toString()));
		owner.setGroupDirty(true);
		assertNotNull(owner.getOpenedFileIdentity());
		factory.addProject(owner, false, false);
		factory.addProject(peer, false, false);
		var ordinary = LocalProjectClose.captureConsent(model, owner);
		assertTrue(ordinary.coversDeferredStandaloneSave(), "an unrelated standalone peer is not a conflict");
		ResourcePool independent = peer.getResourcePool();
		peer.setResourcePool(owner.getResourcePool());
		assertFalse(ordinary.isStandaloneSaveConsentCurrent());
		assertFalse(LocalProjectClose.captureConsent(model, owner).coversDeferredStandaloneSave());
		peer.setResourcePool(independent);
		owner.setSharedResourcePoolProjectId(peer.getUniqueId());
		assertNull(owner.getSharedResourcePoolFile());
		assertFalse(ordinary.isStandaloneSaveConsentCurrent(), "even a metadata-only pool is out of scope");
		owner.setSharedResourcePoolProjectId(0L);
		assertTrue(ordinary.isStandaloneSaveConsentCurrent());

		assertNotSame(owner.getResourcePool(), peer.getResourcePool());
		peer.setSharedResourcePoolProjectId(0L);
		peer.setSharedResourcePoolFile(source.toString());
		assertTrue(peer.isSharedResourcePoolUnresolved());
		assertFalse(ordinary.isStandaloneSaveConsentCurrent(), "a path-only peer pool can still refer to this owner");
		assertFalse(LocalProjectClose.captureConsent(model, owner).coversDeferredStandaloneSave());
		peer.setSharedResourcePoolProjectId(owner.getUniqueId() + 1L);
		assertFalse(LocalProjectClose.captureConsent(model, owner).coversDeferredStandaloneSave(),
			"stale numeric peer metadata does not disprove the stored path");
		peer.setSharedResourcePoolFile(null);
		peer.setSharedResourcePoolProjectId(0L);
		assertTrue(ordinary.isStandaloneSaveConsentCurrent(), "an unrelated standalone peer remains supported");

		Task incoming = peer.getTaskOutlineIterator().next();
		incoming.setUniqueId(owner.getTaskOutlineIterator().next().getUniqueId());
		incoming.setProjectId(owner.getUniqueId());
		incoming.setExternalProjectFile(source.toString());
		peer.addExternalTask(incoming);
		assertFalse(ordinary.isStandaloneSaveConsentCurrent());
		assertFalse(LocalProjectClose.captureConsent(model, owner).coversDeferredStandaloneSave());

		Path separateSource = temp.resolve("scope-standalone.mpo");
		Project standalone = project(separateSource);
		standalone.setOpenedFileIdentity(OpenProjectFileIdentity.capture(separateSource.toString()));
		standalone.setGroupDirty(true);
		Project unboundPeer = project(temp.resolve("scope-unbound-peer.mpo"), false);
		var noLinks = ProjectFactory.createInstance();
		var noLinksModel = noLinks.getPortfolio().getNodeModel();
		noLinks.addProject(standalone, false, false);
		noLinks.addProject(unboundPeer, false, false);
		assertTrue(LocalProjectClose.captureConsent(noLinksModel, standalone).coversDeferredStandaloneSave());
		var unloaded = new DefaultSubProj(unboundPeer, standalone.getUniqueId() + 1L);
		unloaded.setStoredSubprojectPath(separateSource.toString());
		assertNull(unloaded.getSubproject());
		unboundPeer.addToDefaultOutline(null, NodeFactory.getInstance().createNode(unloaded));
		assertFalse(LocalProjectClose.captureConsent(noLinksModel, standalone).coversDeferredStandaloneSave());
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
