/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.collaboration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.session.FileHelper.NativeArchiveStamp;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.util.SafeFileReplace;
import com.microproject.workspace.WorkspaceSetting;

/** Issue #946: one failed poll must not cancel collaboration heartbeats for the rest of the session. */
class CollaborationSessionPollGuardTest {
	@Test
	void failedPollIsContainedSoTheTimerKeepsRunning() throws Exception {
		AtomicInteger polls = new AtomicInteger();
		CountDownLatch thirdPoll = new CountDownLatch(3);
		Timer timer = new Timer("collaboration-poll-guard-test", true);
		try {
			timer.scheduleAtFixedRate(new TimerTask() {
				@Override public void run() {
					CollaborationSession.runGuardedPoll(() -> {
						int poll = polls.incrementAndGet();
						thirdPoll.countDown();
						if (poll == 1)
							throw new IllegalStateException("transient metadata failure");
					});
				}
			}, 0L, 10L);
			assertTrue(thirdPoll.await(5, TimeUnit.SECONDS), "polling must continue after a failed poll");
		} finally {
			timer.cancel();
		}
		assertTrue(polls.get() >= 3);
	}

	@Test
	void pollingKeepsTheOpenedDataAcrossAliasRetargetAndAllowsRealAtomicReplacement(@TempDir Path directory)
			throws Exception {
		Path alpha = Files.writeString(directory.resolve("alpha.mpo"), "original");
		Path beta = Files.writeString(directory.resolve("beta.mpo"), "a different document");
		Path alias = directory.resolve("selected.mpo");
		try {
			Files.createSymbolicLink(alias, alpha);
		} catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
			assumeTrue(false, "Symbolic links are unavailable: " + unavailable);
		}
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("alias poll", undo), undo);
		project.setOpenedFileIdentity(OpenProjectFileIdentity.capture(alias.toString()));
		CollaborationSession session = new CollaborationSession(project, alias.toString(), "local");
		var requests = new AtomicInteger();
		session.setExternalReloadHandler(ignored -> requests.incrementAndGet());
		long now = System.currentTimeMillis();
		try {
			session.pollAt(now);
			Files.delete(alias);
			Files.createSymbolicLink(alias, beta);
			session.pollAt(now + 2_000);
			session.pollAt(now + 4_000);
			assertEquals(0, requests.get(), "another target must not create a data revision");
			assertEquals(CollaborationMetadataStore.buildSidecarFile(alias.toFile()).getAbsolutePath(),
				session.getSidecarFileName(), "existing sidecar name stays attached to the selected path");

			Files.delete(alias);
			Files.createSymbolicLink(alias, alpha);
			session.pollAt(now + 6_000);
			session.pollAt(now + 8_000);
			assertEquals(0, requests.get(), "restoring an unchanged source must not trigger a false refresh");

			Path replacement = Files.writeString(directory.resolve("complete.tmp"), "new revision of the original");
			Files.setLastModifiedTime(replacement, FileTime.fromMillis(Files.getLastModifiedTime(alpha).toMillis() + 5_000));
			SafeFileReplace.replaceDurably(replacement, alpha, true);
			assertEquals(project.getOpenedFileIdentity(), OpenProjectFileIdentity.capture(alpha.toString()),
				"a valid atomic replacement retains the opened path identity");
			session.pollAt(now + 10_000);
			session.pollAt(now + 12_000);
			assertEquals(1, requests.get(), "an actual replacement at the original path still refreshes");
		} finally {
			session.stop();
		}
	}

	@Test
	void rebindHandsOutstandingNotificationToNewOwnerExactlyOnce(@TempDir Path directory) throws Exception {
		Path document = Files.writeString(directory.resolve("open.mpo"), "first revision");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("reload handoff", undo), undo);
		CollaborationSession session = new CollaborationSession(project, document.toString(), "local");
		var olderCalls = new AtomicInteger();
		var currentCalls = new AtomicInteger();
		CollaborationSession.ExternalProjectReloadHandler old = p -> olderCalls.incrementAndGet();
		CollaborationSession.ExternalProjectReloadHandler current = p -> {
			assertTrue(p == project);
			currentCalls.incrementAndGet();
		};
		session.setExternalReloadHandler(old);
		long now = System.currentTimeMillis();
		try {
			session.pollAt(now);
			Files.writeString(document, "next actual revision for the currently open document");
			session.pollAt(now + 2_000);
			session.pollAt(now + 4_000);
			assertEquals(1, olderCalls.get());
			assertEquals(0, currentCalls.get());
			session.transferExternalReloadHandler(current);
			session.transferExternalReloadHandler(current);
			session.pollAt(now + 6_000);
			assertTrue(!session.ownsExternalReloadHandler(old), "the old queued callback lost authority");
			assertTrue(session.ownsExternalReloadHandler(current));
			assertEquals(1, currentCalls.get(), "pending notification transferred once without polling for different data");
		} finally {
			session.stop();
		}
	}

	@Test
	void selectedSidecarRecognizesExistingParentAliasesWithoutFollowingTheSidecar(@TempDir Path directory) throws Exception {
		Path target = Files.createDirectory(directory.resolve("physical"));
		Path alias = directory.resolve("directory-alias");
		try {
			Files.createSymbolicLink(alias, target);
		} catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
			assumeTrue(false, "Symbolic links are unavailable: " + unavailable);
		}
		String raw = alias.resolve("planned.microproject-sync.json").toString();
		var aliasIdentity = SelectedSidecarIdentity.capture(raw);
		var physicalIdentity = SelectedSidecarIdentity.capture(target.resolve("planned.microproject-sync.json").toString());
		assertFalse(aliasIdentity.spelling().equals(physicalIdentity.spelling()));
		assertTrue(aliasIdentity.matches(physicalIdentity), "only the existing parent has to be real");
		assertFalse(aliasIdentity.matches(SelectedSidecarIdentity.capture(target.resolve("other.microproject-sync.json").toString())));
		Files.delete(alias);
		var unavailable = SelectedSidecarIdentity.capture(raw);
		assertTrue(aliasIdentity.matches(unavailable), "losing path access never bypasses an existing exact-spelling reservation");
	}

	@Test
	void selectedSidecarStaysReservedUntilTheExactCloseTransportFinishes(@TempDir Path directory) throws Exception {
		Path alpha = Files.writeString(directory.resolve("alpha.mpo"), "alpha");
		Path beta = Files.writeString(directory.resolve("beta.mpo"), "beta");
		var alphaIdentity = OpenProjectFileIdentity.capture(alpha.toString());
		var betaIdentity = OpenProjectFileIdentity.capture(beta.toString());
		var closing = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var store = new CollaborationMetadataStore(alpha.toFile()) {
			@Override public void beginClosing() {
				closing.countDown();
				try {
					assertTrue(release.await(5, TimeUnit.SECONDS));
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new AssertionError(e);
				}
				super.beginClosing();
			}
		};
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("reserved sidecar", undo), undo);
		project.setOpenedFileIdentity(alphaIdentity);
		CollaborationSession old = new CollaborationSession(project, alpha.toString(), "local", store);
		var sidecar = SelectedSidecarIdentity.capture(old.getSidecarFileName());
		old.start();
		assertTrue(CollaborationSession.sidecarReservedByAnotherOpenFile(sidecar, betaIdentity));
		assertFalse(CollaborationSession.sidecarReservedByAnotherOpenFile(sidecar, alphaIdentity));
		var ended = java.util.concurrent.CompletableFuture.supplyAsync(() -> old.stopAndAwaitClose(5_000));
		try {
			assertTrue(closing.await(5, TimeUnit.SECONDS));
			assertTrue(CollaborationSession.sidecarReservedByAnotherOpenFile(sidecar, betaIdentity),
				"a detached document's collaboration still owns the sidecar while its cleanup is in flight");
		} finally {
			release.countDown();
		}
		assertTrue(ended.get(5, TimeUnit.SECONDS));
		assertFalse(CollaborationSession.sidecarReservedByAnotherOpenFile(sidecar, betaIdentity));
	}

	@Test
	void timedOutCloseReleasesTheReservationOnlyAfterTheOldOperationLeaves(@TempDir Path directory) throws Exception {
		Path alpha = Files.writeString(directory.resolve("alpha.mpo"), "alpha");
		Path beta = Files.writeString(directory.resolve("beta.mpo"), "beta");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("reserved sidecar", undo), undo);
		project.setOpenedFileIdentity(OpenProjectFileIdentity.capture(alpha.toString()));
		var betaIdentity = OpenProjectFileIdentity.capture(beta.toString());
		CollaborationSession old = new CollaborationSession(project, alpha.toString(), "local");
		var sidecar = SelectedSidecarIdentity.capture(old.getSidecarFileName());
		old.start();
		try (var inFlight = old.beginExternalProjectRefresh()) {
			assertFalse(old.stopAndAwaitClose(0L));
			assertTrue(CollaborationSession.sidecarReservedByAnotherOpenFile(sidecar, betaIdentity));
		}
		assertFalse(old.ownsSidecarReservationForTests(),
			"close-operation release retires the exact abandoned reservation without requiring another Open");
		assertFalse(CollaborationSession.sidecarReservedByAnotherOpenFile(sidecar, betaIdentity));
	}

	@Test
	void stoppedSessionIsListedAsHoldingFilesOnlyUntilItsCloseWorkEnds(@TempDir Path directory) throws Exception {
		Path alpha = Files.writeString(directory.resolve("alpha.mpo"), "alpha");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("closing sidecar", undo), undo);
		project.setOpenedFileIdentity(OpenProjectFileIdentity.capture(alpha.toString()));
		CollaborationSession session = new CollaborationSession(project, alpha.toString(), "local");
		String sidecar = session.getSidecarFileName();
		session.start();
		try {
			assertFalse(CollaborationSession.stoppedSessionsStillHoldingFiles().contains(sidecar),
				"an open project's session is not waited for");
			try (var inFlight = session.beginExternalProjectRefresh()) {
				assertFalse(session.stopAndAwaitClose(0L));
				assertTrue(CollaborationSession.stoppedSessionsStillHoldingFiles().contains(sidecar),
					"a closed project whose operation is still running may hold its files");
			}
			assertFalse(CollaborationSession.stoppedSessionsStillHoldingFiles().contains(sidecar),
				"the files are released once the operation leaves");
		} finally {
			session.stop();
		}
	}

	@Test
	void finishedCloseCannotReleaseSidecarWhileAnOldHeartbeatStillWritesIt(@TempDir Path directory) throws Exception {
		Path alpha = Files.writeString(directory.resolve("alpha.mpo"), "alpha");
		Path beta = Files.writeString(directory.resolve("beta.mpo"), "the distinct beta document");
		Path selected = directory.resolve("selected.mpo");
		try {
			Files.createSymbolicLink(selected, alpha);
		} catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
			assumeTrue(false, "Symbolic links are unavailable: " + unavailable);
		}
		var paused = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var pollThread = new java.util.concurrent.atomic.AtomicReference<Thread>();
		var heartbeatStats = new AtomicInteger();
		var store = new CollaborationMetadataStore(selected.toFile()) {
			@Override public <T> T withLockedMetadata(MetadataCallback<T> callback) {
				if (Thread.currentThread() == pollThread.get() && paused.getCount() > 0) {
					paused.countDown();
					try {
						assertTrue(release.await(8, TimeUnit.SECONDS));
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						throw new AssertionError(e);
					}
				}
				return super.withLockedMetadata(callback);
			}

			@Override public void refreshProjectStats(Metadata metadata) {
				if (Thread.currentThread() == pollThread.get()) heartbeatStats.incrementAndGet();
				super.refreshProjectStats(metadata);
			}
		};
		var undo = new DataFactoryUndoController();
		Project original = Project.createProject(ResourcePool.createRourcePool("retiring heartbeat", undo), undo);
		original.initialize(false, false);
		original.setOpenedFileIdentity(OpenProjectFileIdentity.capture(selected.toString()));
		var task = original.createScriptedTask();
		task.setName("Held task");
		CollaborationSession old = new CollaborationSession(original, selected.toString(), "old", store);
		// Another user keeps the underlying metadata file live when the old
		// session leaves. Its unbound fixture models a user outside this process's reservation registry.
		var peerUndo = new DataFactoryUndoController();
		Project peerModel = Project.createProject(ResourcePool.createRourcePool("peer", peerUndo), peerUndo);
		CollaborationSession peer = new CollaborationSession(peerModel, selected.toString(), "peer");
		old.start();
		peer.start();
		try {
			assertTrue(old.tryAcquireTaskLock(task));
			var cycle = java.util.concurrent.CompletableFuture.runAsync(() -> {
				pollThread.set(Thread.currentThread());
				old.pollAt(System.currentTimeMillis() + 10_000);
			});
			boolean stillReserved;
			var sidecar = SelectedSidecarIdentity.capture(old.getSidecarFileName());
			var betaIdentity = OpenProjectFileIdentity.capture(beta.toString());
			try {
				assertTrue(paused.await(5, TimeUnit.SECONDS), "pause a real held task heartbeat before it enters the metadata lock");
				Files.delete(selected);
				Files.createSymbolicLink(selected, beta);
				assertTrue(old.stopAndAwaitClose(3_000), "close transport completes independently of the old poll");
				stillReserved = CollaborationSession.sidecarReservedByAnotherOpenFile(sidecar, betaIdentity);
				assertEquals(stillReserved, old.ownsSidecarReservationForTests(), "only the exact old session contributes");
			} finally {
				release.countDown();
			}
			cycle.get(5, TimeUnit.SECONDS);
			assertTrue(heartbeatStats.get() > 0, "the older heartbeat actually reached the metadata writer");
			assertTrue(stillReserved, "an old heartbeat must keep its exact reservation until it cannot write");
			assertFalse(old.ownsSidecarReservationForTests(), "the final poll eagerly retires the old exact reservation");
			assertFalse(CollaborationSession.sidecarReservedByAnotherOpenFile(sidecar, betaIdentity),
				"independent Beta is eligible only after the old writer cannot touch its sidecar");
			int completedHeartbeatWrites = heartbeatStats.get();
			pollThread.set(Thread.currentThread());
			old.pollAt(System.currentTimeMillis() + 20_000);
			assertEquals(completedHeartbeatWrites, heartbeatStats.get(), "a stopped session cannot begin new writes");
		} finally {
			peer.stop();
			old.stop();
		}
	}

	@Test
	void detachedFirstCloseDoesNotPublishIntoAnotherOpenedFilesSidecar(@TempDir Path directory) throws Exception {
		Path alpha = Files.writeString(directory.resolve("alpha.mpo"), "original");
		Path selected = directory.resolve("selected.mpo");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("reserved sidecar", undo), undo);
		// This is the binding of an open reached via the selected alias before
		// Save As replaced that alias with its own regular file.
		project.setOpenedFileIdentity(OpenProjectFileIdentity.capture(alpha.toString()));
		var store = new CollaborationMetadataStore(selected.toFile());
		var owner = new CollaborationSession(project, selected.toString(), "alpha-owner", store);
		owner.start();
		String newUser = "first-close-owner";
		var local = new LocalWorkspaceStore(selected.toFile(), newUser);
		Files.writeString(selected, "physically distinct save");
		var receipt = NativeArchiveStamp.read(selected);
		var sidecar = SelectedSidecarIdentity.capture(owner.getSidecarFileName());
		try {
			assertTrue(owner.saveWorkspace(new FirstCloseWorkspace("old setting")));
			var original = store.load().getPerUserWorkspace().get("alpha-owner").getWorkspacePayload();
			assertTrue(receipt.isCurrent());
			assertTrue(CollaborationSession.sidecarReservedByAnotherOpenFile(sidecar,
				OpenProjectFileIdentity.capture(selected.toString())));
			CollaborationSession.publishFirstNativeCloseWorkspace(receipt, newUser,
				new FirstCloseWorkspace("new setting"));
			var metadata = store.load();
			var workspaces = metadata.getPerUserWorkspace();
			assertEquals(Files.size(alpha), metadata.getProjectFileLength(), "Alpha must not acquire the other archive's stats");
			assertFalse(workspaces.containsKey(newUser), "a detached save cannot publish into Alpha's metadata");
			assertEquals(original, workspaces.get("alpha-owner").getWorkspacePayload());
			assertFalse(local.hasAnyFallback(), "a detached save must not stage a fallback for Alpha's selection");
			assertTrue(receipt.isCurrent(), "blocking workspace publication must not undo the durable native save");
			assertEquals("original", Files.readString(alpha));
		} finally {
			assertTrue(owner.stopAndAwaitClose(5_000));
		}
		CollaborationSession.publishFirstNativeCloseWorkspace(receipt, newUser, new FirstCloseWorkspace("new setting"));
		var reopenedStore = new CollaborationMetadataStore(selected.toFile());
		assertTrue(reopenedStore.load().getPerUserWorkspace().containsKey(newUser),
			"once the reservation is gone normal publication works");
		assertFalse(local.hasAnyFallback());
	}

	private record FirstCloseWorkspace(String value) implements WorkspaceSetting {}

	@Test
	void ordinaryErrorsAreContainedButJvmErrorsPropagate() {
		assertDoesNotThrow(() -> CollaborationSession.runGuardedPoll(() -> {
			throw new AssertionError("non-fatal error");
		}));
		OutOfMemoryError fatal = new OutOfMemoryError("fatal");
		assertEquals(fatal, assertThrows(OutOfMemoryError.class,
			() -> CollaborationSession.runGuardedPoll(() -> { throw fatal; })));
	}
}
