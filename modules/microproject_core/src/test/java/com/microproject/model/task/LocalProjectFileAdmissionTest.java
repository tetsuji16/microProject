/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;

class LocalProjectFileAdmissionTest {
	@TempDir
	Path folder;

	@Test
	void pendingOpenIntentPreventsAWriteReservation() throws Exception {
		Path target = Files.writeString(folder.resolve("target.mpo"), "existing");
		var admission = new LocalProjectFileAdmission();
		var open = admission.requestOpen(target.toString());
		var openLease = open.ready().get(1, TimeUnit.SECONDS);

		var write = admission.tryReserveWrites(List.of(target.toString()));

		assertFalse(write.acquired(), "a save must see an open intent before it is registered in the portfolio");
		assertNull(write.lease());
		openLease.close();
		assertNotNull(admission.tryReserveWrites(List.of(target.toString())).lease());
	}

	@Test
	void openWaitsOffTheEventThreadUntilAnActiveWriteLeaseIsReleased() throws Exception {
		Path target = Files.writeString(folder.resolve("target.mpo"), "existing");
		var admission = new LocalProjectFileAdmission();
		var write = admission.tryReserveWrites(List.of(target.toString()));
		assertTrue(write.acquired());

		var open = admission.requestOpen(target.toString());

		assertFalse(open.ready().isDone(), "the request is queued without waiting on the caller");
		write.lease().close();
		var openLease = open.ready().get(1, TimeUnit.SECONDS);
		assertNotNull(openLease);
		openLease.close();
		assertTrue(admission.tryReserveWrites(List.of(target.toString())).acquired());
	}

	@Test
	void equivalentAliasPathsShareTheSameReservation() throws Exception {
		Path target = Files.writeString(folder.resolve("target.mpo"), "existing");
		Path aliasDirectory = Files.createDirectory(folder.resolve("alias"));
		String alias = aliasDirectory.resolve("..").resolve("target.mpo").toString();
		var admission = new LocalProjectFileAdmission();
		var open = admission.requestOpen(alias);
		var openLease = open.ready().get(1, TimeUnit.SECONDS);

		assertFalse(admission.tryReserveWrites(List.of(target.toString())).acquired());
		openLease.close();
		assertTrue(admission.tryReserveWrites(List.of(alias)).acquired());
	}

	@Test
	void multipleTargetsAreReservedAtomicallyWhenOneHasAPendingOpen() throws Exception {
		Path first = Files.writeString(folder.resolve("first.mpo"), "first");
		Path second = Files.writeString(folder.resolve("second.mpo"), "second");
		var admission = new LocalProjectFileAdmission();
		var open = admission.requestOpen(second.toString());
		var openLease = open.ready().get(1, TimeUnit.SECONDS);

		var blockedBatch = admission.tryReserveWrites(List.of(first.toString(), second.toString()));
		assertFalse(blockedBatch.acquired());
		openLease.close();

		var acceptedBatch = admission.tryReserveWrites(List.of(first.toString(), second.toString()));
		assertTrue(acceptedBatch.acquired());
		assertFalse(admission.tryReserveWrites(List.of(first.toString())).acquired(),
			"failure must not leak a partial reservation on the first path");
		acceptedBatch.lease().close();
		assertTrue(admission.tryReserveWrites(List.of(first.toString(), second.toString())).acquired());
	}

	@Test
	void linkedOutputsFromDifferentOwnersCannotReserveTheSameTarget() throws Exception {
		Path target = Files.writeString(folder.resolve("target.mpo"), "existing");
		Project firstOwner = project("first");
		Project secondOwner = project("second");
		var admission = new LocalProjectFileAdmission();
		var prepared = admission.prepareWriteTargets(List.of(
			new LocalProjectFileAdmission.SaveTarget(firstOwner, target.toString()),
			new LocalProjectFileAdmission.SaveTarget(secondOwner, target.toString())));

		assertFalse(admission.tryReserveWrites(prepared).acquired());
		var other = admission.tryReserveWrites(List.of(folder.resolve("other.mpo").toString()));
		assertTrue(other.acquired(),
			"a rejected multi-output batch must leave no partial target reservation");
		other.lease().close();
	}

	@Test
	void duplicateOpenReservationsRequireEveryCompletionBeforeAWrite() throws Exception {
		Path target = Files.writeString(folder.resolve("target.mpo"), "existing");
		var admission = new LocalProjectFileAdmission();
		var first = admission.requestOpen(target.toString());
		var second = admission.requestOpen(target.toString());
		var firstLease = first.ready().get(1, TimeUnit.SECONDS);
		var secondLease = second.ready().get(1, TimeUnit.SECONDS);

		firstLease.close();
		assertFalse(admission.tryReserveWrites(List.of(target.toString())).acquired());
		secondLease.close();
		assertTrue(admission.tryReserveWrites(List.of(target.toString())).acquired());
	}

	@Test
	void ownOpenFileMayBeSavedButAnotherOwnerMayNot() throws Exception {
		Path target = Files.writeString(folder.resolve("target.mpo"), "existing");
		var admission = new LocalProjectFileAdmission();
		Project owner = project("owner");
		Project other = project("other");
		var open = admission.requestOpen(target.toString());
		var lease = open.ready().get(1, TimeUnit.SECONDS);
		open.bindOwner(owner);

		var ownWrite = admission.tryReserveWrites(admission.prepareWriteTargets(
			List.of(new LocalProjectFileAdmission.SaveTarget(owner, target.toString()))));
		assertTrue(ownWrite.acquired(), "the open document may save its own path");
		ownWrite.lease().close();
		assertFalse(admission.tryReserveWrites(admission.prepareWriteTargets(
			List.of(new LocalProjectFileAdmission.SaveTarget(other, target.toString())))).acquired());
		lease.close();
	}

	@Test
	void cancelingQueuedOpenReleasesItsPathIntent() throws Exception {
		Path target = Files.writeString(folder.resolve("target.mpo"), "existing");
		var admission = new LocalProjectFileAdmission();
		var writer = admission.tryReserveWrites(List.of(target.toString()));
		var open = admission.requestOpen(target.toString());
		open.close();
		writer.lease().close();
		assertTrue(admission.tryReserveWrites(List.of(target.toString())).acquired());
	}

	@Test
	void concurrentOwnerBindingAndCloseCannotLeakAnOpenLease() throws Exception {
		Path target = Files.writeString(folder.resolve("target.mpo"), "existing");
		var admission = new LocalProjectFileAdmission();
		Project owner = project("owner");
		Project other = project("other");
		for (int i = 0; i < 100; i++) {
			var request = admission.requestOpen(target.toString());
			var lease = request.ready().get(1, TimeUnit.SECONDS);
			CountDownLatch start = new CountDownLatch(1);
			Thread binder = new Thread(() -> {
				await(start);
				request.bindOwner(owner);
			});
			Thread closer = new Thread(() -> {
				await(start);
				lease.close();
			});
			binder.start();
			closer.start();
			start.countDown();
			binder.join();
			closer.join();
			var write = admission.tryReserveWrites(admission.prepareWriteTargets(
				List.of(new LocalProjectFileAdmission.SaveTarget(other, target.toString()))));
			assertTrue(write.acquired(), "bind/close interleaving left an open token behind");
			write.lease().close();
		}
	}

	@Test
	void repeatedProjectionOfOneOwnerLeavesBothSaveAdmissionPathsUsable() throws Exception {
		Path target = Files.writeString(folder.resolve("linked.mpo"), "original");
		var factory = ProjectFactory.createInstance();
		var owner = project("linked");
		owner.setFileName(target.toString());
		var other = project("separate document");
		other.setUniqueId(owner.getUniqueId()); // a document ID is not its live write owner
		factory.addProject(owner, false, false);
		factory.addProject(owner, false, false);
		var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
		try {
			worker.submit(() -> {
				assertNull(factory.findOtherOpenDocumentAt(owner, target.toString()));
				var own = factory.tryReserveSaveTargets(List.of(new LocalProjectFileAdmission.SaveTarget(owner, target.toString())));
				assertTrue(own.acquired());
				own.lease().close();
				org.junit.jupiter.api.Assertions.assertSame(owner, factory.findOtherOpenDocumentAt(other, target.toString()));
				var denied = factory.tryReserveSaveTargets(List.of(new LocalProjectFileAdmission.SaveTarget(other, target.toString())));
				assertFalse(denied.acquired());
				org.junit.jupiter.api.Assertions.assertSame(owner, denied.blockingOwner());
			}).get(5, TimeUnit.SECONDS);
		} finally {
			// Release a failing old implementation from its snapshot retry loop as well.
			com.microproject.transaction.ProjectMutationState.coordinated(() -> { factory.portfolio = new Portfolio(factory); });
			worker.shutdownNow();
		}
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new AssertionError(interrupted);
		}
	}

	private static Project project(String name) {
		var undo = new DataFactoryUndoController();
		return Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
	}
}
