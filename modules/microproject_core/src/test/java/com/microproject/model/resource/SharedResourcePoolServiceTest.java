/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.microproject.document.ObjectEvent;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class SharedResourcePoolServiceTest {
	@Test
	void poolPrecedenceReusesOneResourceForAssignmentsAcrossProjects() {
		Project poolProject = newProject("pool", "C:/plans/resources.pod");
		Project sharer = newProject("sharer", "C:/plans/sharer.pod");
		Resource poolResource = addResource(poolProject, "Alex");
		Resource sharerResource = addResource(sharer, "Alex");
		// Same persisted identity represents the same shared resource.  Name is
		// deliberately not the identity key.
		poolResource.setUniqueId(101L);
		sharerResource.setUniqueId(101L);
		NormalTask task = new NormalTask(sharer);
		sharer.connectTask(task);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, sharerResource, 1.0D, 0L, this, false);
		ResourcePool sharerPool = sharer.getResourcePool();
		long sharerRevision = sharerPool.getCoordinationRevision();
		long poolRevision = poolProject.getResourcePool().getCoordinationRevision();
		ExecutorService snapshotWorker = Executors.newSingleThreadExecutor();
		AtomicInteger callbacksOutsideCoordinator = new AtomicInteger();
		java.util.List<Long> sharerRevisions = new java.util.ArrayList<>();
		java.util.List<Long> poolRevisions = new java.util.ArrayList<>();
		java.util.List<Object> sharerObjects = new java.util.ArrayList<>();
		java.util.List<Object> poolObjects = new java.util.ArrayList<>();
		ObjectEvent.Listener sharerListener = event -> {
			try {
				Future<Boolean> snapshot = snapshotWorker.submit(() -> {
					try (var _ = sharer.getMutationState().begin()) {
						return true;
					}
				});
				if (snapshot.get(2, TimeUnit.SECONDS)) callbacksOutsideCoordinator.incrementAndGet();
			} catch (Exception failure) {
				throw new AssertionError("shared pool observer ran while the global mutation barrier was held", failure);
			}
			sharerRevisions.add(event.getPublicationRevision());
			sharerObjects.add(event.getObject());
		};
		ObjectEvent.Listener poolListener = event -> {
			try {
				Future<Boolean> snapshot = snapshotWorker.submit(() -> {
					try (var _ = sharer.getMutationState().begin()) {
						return true;
					}
				});
				if (snapshot.get(2, TimeUnit.SECONDS)) callbacksOutsideCoordinator.incrementAndGet();
			} catch (Exception failure) {
				throw new AssertionError("shared pool observer ran while the global mutation barrier was held", failure);
			}
			poolRevisions.add(event.getPublicationRevision());
			poolObjects.add(event.getObject());
		};
		poolProject.getResourcePool().addObjectListener(poolListener);
		sharerPool.addObjectListener(sharerListener);

		try {
			SharedResourcePoolService.getInstance().share(sharer, poolProject,
				SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		} finally {
			poolProject.getResourcePool().removeObjectListener(poolListener);
			sharerPool.removeObjectListener(sharerListener);
			snapshotWorker.shutdownNow();
		}

		assertSame(poolProject.getResourcePool(), sharer.getResourcePool());
		assertSame(poolResource, assignment.getResource());
		assertEquals(1, poolProject.getResourcePool().getResourceList().size());
		assertTrue(callbacksOutsideCoordinator.get() >= 2,
			"both pool observers must run only after sharing releases the coordinator");
		assertEquals(java.util.List.of(sharerRevision + 1), sharerRevisions,
			"source-pool events must carry its own single operation revision");
		assertEquals(java.util.List.of(poolRevision + 1), poolRevisions,
			"destination-pool events must carry its own single operation revision");
		assertTrue(sharerObjects.contains(sharerResource));
		assertTrue(poolObjects.contains(poolResource));
		assertEquals("C:\\plans\\resources.pod", sharer.getSharedResourcePoolFile());
		assertTrue(sharer.isResourcePoolTakesPrecedence());
	}

	@Test
	void failedResolveAfterFirstAssignmentRewireRestoresAllSharedState() {
		Project poolProject = newProject("pool", "C:/plans/atomic-resources.pod");
		Project sharer = newProject("sharer", "C:/plans/atomic-sharer.pod");
		Resource poolResource = addResource(poolProject, "Alex");
		Resource sharerResource = addResource(sharer, "Alex");
		poolResource.setUniqueId(901L);
		sharerResource.setUniqueId(901L);
		NormalTask taskOne = new NormalTask(sharer);
		NormalTask taskTwo = new NormalTask(sharer);
		sharer.connectTask(taskOne);
		sharer.connectTask(taskTwo);
		Assignment first = AssignmentService.getInstance().newAssignment(taskOne, sharerResource, 1.0D, 0L, this, false);
		Assignment second = AssignmentService.getInstance().newAssignment(taskTwo, sharerResource, 2.0D, 0L, this, false);
		ResourcePool originalPool = sharer.getResourcePool();
		boolean sharerWasRegistered = originalPool.getProjects().contains(sharer);
		long sharerRevision = sharer.getMutationState().revision();
		long poolProjectRevision = poolProject.getMutationState().revision();
		sharer.markSaved();
		poolProject.setDirty(true);
		Project.DirtyState sharerDirtyState = sharer.captureDirtyState();
		Project.DirtyState poolDirtyState = poolProject.captureDirtyState();
		long sharerPoolRevision = originalPool.getCoordinationRevision();
		long destinationRevision = poolProject.getResourcePool().getCoordinationRevision();
		long firstWork = first.getWork(null);
		long secondWork = second.getWork(null);
		int[] events = { 0 };
		ObjectEvent.Listener listener = event -> events[0]++;
		originalPool.addObjectListener(listener);
		poolProject.getResourcePool().addObjectListener(listener);
		SharedResourcePoolService.failAfterFirstRewireForTest(() -> { throw new IllegalStateException("injected"); });

		try {
			IllegalStateException failure = assertThrows(IllegalStateException.class, () ->
				SharedResourcePoolService.getInstance().share(sharer, poolProject,
					SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE));
			assertEquals("injected", failure.getMessage());
		} finally {
			SharedResourcePoolService.failAfterFirstRewireForTest(null);
			originalPool.removeObjectListener(listener);
			poolProject.getResourcePool().removeObjectListener(listener);
		}

		assertSame(originalPool, sharer.getResourcePool());
		assertSame(sharerResource, first.getResource());
		assertSame(sharerResource, second.getResource());
		assertEquals(firstWork, first.getWork(null));
		assertEquals(secondWork, second.getWork(null));
		assertTrue(taskOne.findAssignment(sharerResource) == first);
		assertTrue(taskTwo.findAssignment(sharerResource) == second);
		assertTrue(originalPool.getResourceList().contains(sharerResource));
		assertTrue(poolProject.getResourcePool().getResourceList().contains(poolResource));
		assertEquals(sharerWasRegistered, originalPool.getProjects().contains(sharer));
		assertEquals(sharerRevision, sharer.getMutationState().revision());
		assertEquals(poolProjectRevision, poolProject.getMutationState().revision());
		assertEquals(sharerDirtyState, sharer.captureDirtyState(), "clean sharer state must survive rollback");
		assertEquals(poolDirtyState, poolProject.captureDirtyState(), "pre-existing unsaved pool edits must survive rollback");
		assertEquals(sharerPoolRevision, originalPool.getCoordinationRevision());
		assertEquals(destinationRevision, poolProject.getResourcePool().getCoordinationRevision());
		assertEquals(0, events[0]);
		assertTrue(!sharer.getUndoController().canUndo());
		assertTrue(!poolProject.getUndoController().canUndo());
	}

	@Test
	void sharerPrecedenceFailureRestoresPoolOwnedAssignmentsAndUndoState() {
		Project poolProject = newProject("pool", "C:/plans/sharer-precedence-resources.pod");
		Project sharer = newProject("sharer", "C:/plans/sharer-precedence-client.pod");
		Resource poolResource = addResource(poolProject, "Alex");
		Resource sharerResource = addResource(sharer, "Alex");
		poolResource.setUniqueId(902L);
		sharerResource.setUniqueId(902L);
		NormalTask poolTask = new NormalTask(poolProject);
		NormalTask sharerTask = new NormalTask(sharer);
		poolProject.connectTask(poolTask);
		sharer.connectTask(sharerTask);
		Assignment poolAssignment = AssignmentService.getInstance().newAssignment(poolTask, poolResource, 1.0D, 0L, this, false);
		Assignment sharerAssignment = AssignmentService.getInstance().newAssignment(sharerTask, sharerResource, 2.0D, 0L, this, false);
		poolAssignment.importBaselineValues(0, Long.valueOf(10_000L), Long.valueOf(20_000L), Long.valueOf(10L));
		Assignment.BaselineValues baselineValues = poolAssignment.getBaselineValues(0);
		long poolWork = poolAssignment.getWork(null);
		ResourcePool sourcePool = sharer.getResourcePool();
		ResourcePool destinationPool = poolProject.getResourcePool();
		long sharerRevision = sharer.getMutationState().revision();
		long poolProjectRevision = poolProject.getMutationState().revision();
		long sourcePoolRevision = sourcePool.getCoordinationRevision();
		long destinationPoolRevision = destinationPool.getCoordinationRevision();
		boolean[] wasRegistered = { sourcePool.getProjects().contains(sharer), destinationPool.getProjects().contains(poolProject) };
		int[] events = { 0 };
		ObjectEvent.Listener listener = event -> events[0]++;
		sourcePool.addObjectListener(listener);
		destinationPool.addObjectListener(listener);
		sharer.getObjectEventManager().addListener(listener);
		poolProject.getObjectEventManager().addListener(listener);
		SharedResourcePoolService.failAfterFirstRewireForTest(() -> { throw new IllegalStateException("injected"); });

		try {
			IllegalStateException failure = assertThrows(IllegalStateException.class, () ->
				SharedResourcePoolService.getInstance().share(sharer, poolProject,
					SharedResourcePoolService.ConflictPolicy.SHARER_TAKES_PRECEDENCE));
			assertEquals("injected", failure.getMessage());
		} finally {
			SharedResourcePoolService.failAfterFirstRewireForTest(null);
			sourcePool.removeObjectListener(listener);
			destinationPool.removeObjectListener(listener);
			sharer.getObjectEventManager().removeListener(listener);
			poolProject.getObjectEventManager().removeListener(listener);
		}

		assertSame(sourcePool, sharer.getResourcePool());
		assertSame(poolResource, poolAssignment.getResource());
		assertSame(sharerResource, sharerAssignment.getResource());
		assertSame(poolAssignment, poolTask.findAssignment(poolResource));
		assertSame(poolAssignment, poolResource.findAssignment(poolTask));
		assertEquals(poolWork, poolAssignment.getWork(null));
		assertEquals(baselineValues, poolAssignment.getBaselineValues(0));
		assertTrue(destinationPool.getResourceList().contains(poolResource));
		assertTrue(sourcePool.getResourceList().contains(sharerResource));
		assertEquals(wasRegistered[0], sourcePool.getProjects().contains(sharer));
		assertEquals(wasRegistered[1], destinationPool.getProjects().contains(poolProject));
		assertEquals(sharerRevision, sharer.getMutationState().revision());
		assertEquals(poolProjectRevision, poolProject.getMutationState().revision());
		assertEquals(sourcePoolRevision, sourcePool.getCoordinationRevision());
		assertEquals(destinationPoolRevision, destinationPool.getCoordinationRevision());
		assertEquals(0, events[0]);
		assertTrue(!sharer.getUndoController().canUndo());
		assertTrue(!poolProject.getUndoController().canUndo());
	}

	@Test
	void resolvesNegativePoolIdentityAfterItsFileHasMoved() {
		Project pool = newProject("pool", "C:/moved/resources.pod");
		pool.setUniqueId(-1001L);
		Project sharer = newProject("sharer", "C:/plans/sharer.pod");
		sharer.setSharedResourcePoolFile("C:/plans/resources.pod");
		sharer.setSharedResourcePoolProjectId(-1001L);
		assertTrue(SharedResourcePoolService.getInstance().resolve(sharer, java.util.List.of(pool)));
		assertSame(pool.getResourcePool(), sharer.getResourcePool());
	}

	@Test
	void resolvesAStoredPoolReferenceWhenThePoolProjectIsOpenedLater() {
		Project poolProject = newProject("pool", "C:/plans/resources.pod");
		Project sharer = newProject("sharer", "C:/plans/sharer.pod");
		sharer.setSharedResourcePoolFile("C:/plans/resources.pod");

		assertTrue(SharedResourcePoolService.getInstance().resolve(sharer, java.util.List.of(sharer, poolProject)));
		assertSame(poolProject.getResourcePool(), sharer.getResourcePool());
	}

	@Test
	void doesNotMergeSameNamedResourcesWithDifferentPersistentIds() {
		Project poolProject = newProject("pool", "C:/plans/resources.pod");
		Project sharer = newProject("sharer", "C:/plans/sharer.pod");
		Resource poolResource = addResource(poolProject, "Alex");
		poolResource.setUniqueId(101L);
		Resource sharerResource = addResource(sharer, "Alex");
		sharerResource.setUniqueId(202L);

		SharedResourcePoolService.getInstance().share(sharer, poolProject,
				SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);

		assertEquals(2, poolProject.getResourcePool().getResourceList().size());
		assertTrue(poolProject.getResourcePool().getResourceList().contains(poolResource));
		assertTrue(poolProject.getResourcePool().getResourceList().contains(sharerResource));
	}

	@Test
	void doesNotUseAnAmbiguousLegacyNameToMergeResources() {
		Project poolProject = newProject("pool", "C:/plans/resources.pod");
		Project sharer = newProject("sharer", "C:/plans/sharer.pod");
		Resource firstPoolResource = addResource(poolProject, "Alex");
		Resource secondPoolResource = addResource(poolProject, "Alex");
		Resource sharerResource = addResource(sharer, "Alex");
		firstPoolResource.setUniqueId(0L);
		secondPoolResource.setUniqueId(0L);
		sharerResource.setUniqueId(0L);

		SharedResourcePoolService.getInstance().share(sharer, poolProject,
				SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);

		assertEquals(3, poolProject.getResourcePool().getResourceList().size());
		assertTrue(poolProject.getResourcePool().getResourceList().contains(sharerResource));
	}

	@Test
	void rejectsAnUnsavedPoolBecauseItsReferenceCouldNotSurviveReopen() {
		Project poolProject = newProject("pool", null);
		Project sharer = newProject("sharer", "C:/plans/sharer.pod");

		assertThrows(IllegalStateException.class, () -> SharedResourcePoolService.getInstance().share(sharer, poolProject,
			SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE));
		assertTrue(sharer.getSharedResourcePoolFile() == null);
	}

	@Test
	void matchesAStoredPoolReferenceOnlyByCanonicalFileIdentity() {
		Project poolProject = newProject("pool", "C:/plans/resources.pod");
		Project sharer = newProject("sharer", "C:/plans/sharer.pod");
		sharer.setSharedResourcePoolFile("C:/plans/resources.pod");

		assertTrue(SharedResourcePoolService.getInstance().isPoolReference(sharer, poolProject));
	}

	@Test
	void missingStoredPoolIsExplicitlyUnresolvedUntilThePoolIsOpened() {
		Project sharer = newProject("sharer", "C:/plans/sharer.pod");
		sharer.setSharedResourcePoolFile("C:/plans/missing-resources.pod");

		assertTrue(sharer.isSharedResourcePoolUnresolved());
		assertTrue(!SharedResourcePoolService.getInstance().resolve(sharer, java.util.List.of(sharer)));
		assertTrue(sharer.isSharedResourcePoolUnresolved());
	}

	@Test
	void cachedResourceModelFollowsCurrentPoolAndRestoration() {
		Project sharer = newProject("sharer", "C:/plans/model-sharer.pod");
		Project owner = newProject("pool", "C:/plans/model-pool.pod");
		var old = sharer.getResourceModel();
		var service = SharedResourcePoolService.getInstance();
		try (var resolution = service.beginResolutionTransaction()) {
			service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
			assertSame(owner.getResourcePool().getResourceOutline(), sharer.getResourceModel());
			resolution.rollback();
		}
		assertSame(old, sharer.getResourceModel());
		service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		assertSame(owner.getResourcePool().getResourceOutline(), sharer.getResourceModel());
	}

	@Test
	void bindingNotificationIsCommittedOutsideCoordinatorAndNeverOnRollback() {
		Project sharer = newProject("sharer", "C:/plans/binding-sharer.pod");
		Project owner = newProject("pool", "C:/plans/binding-pool.pod");
		ResourcePool old = sharer.getResourcePool();
		var service = SharedResourcePoolService.getInstance();
		var seen = new java.util.ArrayList<com.microproject.model.task.ProjectEvent>();
		sharer.addProjectListener(new com.microproject.model.task.ProjectListener() {
			@Override public void nameChanged(com.microproject.model.task.ProjectEvent event) { }
			@Override public void groupDirtyChanged(com.microproject.model.task.ProjectEvent event) { }
			@Override public void resourcePoolChanged(com.microproject.model.task.ProjectEvent event) {
				assertFalse(com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread());
				assertSame(sharer, event.getProject());
				assertSame(old, event.getOld());
				assertEquals(com.microproject.model.task.ProjectEvent.Kind.RESOURCE_POOL_CHANGED, event.getKind());
				assertSame(owner.getResourcePool(), sharer.getResourcePool());
				seen.add(event);
			}
		});
		try (var resolution = service.beginResolutionTransaction()) {
			service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
			assertTrue(seen.isEmpty());
			resolution.rollback();
		}
		assertTrue(seen.isEmpty());
		assertSame(old, sharer.getResourcePool());
		com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			try (var resolution = service.beginResolutionTransaction()) {
				service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
				assertTrue(seen.isEmpty());
				resolution.commit();
			}
			assertTrue(seen.isEmpty());
		});
		assertEquals(1, seen.size());
		service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		assertEquals(1, seen.size(), "refresh of same pool must not announce a change of owner");
	}


	@Test
	void ordinarySharePublishesOnlyOneBindingNotification() {
		Project sharer = newProject("sharer", "C:/plans/direct-binding-sharer.pod");
		Project owner = newProject("pool", "C:/plans/direct-binding-pool.pod");
		ResourcePool old = sharer.getResourcePool();
		var observed = new java.util.ArrayList<ResourcePool>();
		sharer.addProjectListener(new com.microproject.model.task.ProjectListener() {
			@Override public void nameChanged(com.microproject.model.task.ProjectEvent event) { }
			@Override public void groupDirtyChanged(com.microproject.model.task.ProjectEvent event) { }
			@Override public void resourcePoolChanged(com.microproject.model.task.ProjectEvent event) {
				assertFalse(com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread());
				assertSame(old, event.getOld());
				observed.add(event.getProject().getResourcePool());
			}
		});
		var service = SharedResourcePoolService.getInstance();
		service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		assertEquals(java.util.List.of(owner.getResourcePool()), observed);
		service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		assertEquals(java.util.List.of(owner.getResourcePool()), observed);
	}

	@Test
	void standaloneResolutionScopePublishesOnlyAfterCommitAndClose() {
		Project sharer = newProject("sharer", "C:/plans/standalone-binding-sharer.pod");
		Project owner = newProject("pool", "C:/plans/standalone-binding-pool.pod");
		ResourcePool old = sharer.getResourcePool();
		var observed = new java.util.ArrayList<ResourcePool>();
		sharer.addProjectListener(new com.microproject.model.task.ProjectListener() {
			@Override public void nameChanged(com.microproject.model.task.ProjectEvent event) { }
			@Override public void groupDirtyChanged(com.microproject.model.task.ProjectEvent event) { }
			@Override public void resourcePoolChanged(com.microproject.model.task.ProjectEvent event) {
				assertFalse(com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread());
				assertSame(old, event.getOld());
				observed.add(event.getProject().getResourcePool());
			}
		});
		var service = SharedResourcePoolService.getInstance();
		try (var resolution = service.beginResolutionTransaction()) {
			service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
			assertTrue(observed.isEmpty());
			resolution.commit();
			assertTrue(observed.isEmpty());
		}
		assertEquals(java.util.List.of(owner.getResourcePool()), observed);
		service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		assertEquals(java.util.List.of(owner.getResourcePool()), observed);
	}

	@Test
	void resolutionRollbackRestoresEachProjectsOriginalDirtyState() {
		Project sharer = newProject("sharer", "C:/plans/dirty-rollback-sharer.pod");
		Project owner = newProject("pool", "C:/plans/dirty-rollback-pool.pod");
		addResource(sharer, "Alex");
		addResource(owner, "Alex");
		sharer.markSaved();
		owner.setDirty(true);
		Project.DirtyState sharerDirtyState = sharer.captureDirtyState();
		Project.DirtyState ownerDirtyState = owner.captureDirtyState();
		var service = SharedResourcePoolService.getInstance();

		try (var resolution = service.beginResolutionTransaction()) {
			service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
			resolution.rollback();
		}

		assertEquals(sharerDirtyState, sharer.captureDirtyState());
		assertEquals(ownerDirtyState, owner.captureDirtyState());
	}

	@Test
	void resolutionRollbackPreservesIndependentEditMadeWhileReceiptIsOpen() {
		Project sharer = newProject("sharer", "C:/plans/concurrent-edit-sharer.pod");
		Project owner = newProject("pool", "C:/plans/concurrent-edit-pool.pod");
		addResource(sharer, "Alex");
		addResource(owner, "Alex");
		sharer.markSaved();
		owner.markSaved();
		var service = SharedResourcePoolService.getInstance();

		try (var resolution = service.beginResolutionTransaction()) {
			service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
			try (var edit = sharer.getMutationState().begin()) {
				sharer.setName("Edited during resolution");
				sharer.setDirty(true);
				edit.commit(true);
			}
			service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
			resolution.rollback();
		}

		assertEquals("Edited during resolution", sharer.getName());
		assertTrue(sharer.isDirty());
		assertTrue(sharer.isGroupDirty());
		assertFalse(owner.isDirty());
		assertFalse(owner.isGroupDirty());
	}

	@Test
	void uniqueResourcesKeepProjectionHierarchyAndAssignmentAcrossSharedPool() {
		Project sharer = newProject("sharer", "C:/plans/nested-sharer.pod");
		Project owner = newProject("owner", "C:/plans/nested-owner.pod");
		ResourcePool source = sharer.getResourcePool(), destination = owner.getResourcePool();
		Resource parent = source.createScriptedResource(), child = source.createScriptedResource(), peer = destination.createScriptedResource();
		source.setResourceUniqueId(parent, 2001); source.setResourceUniqueId(child, 2002); destination.setResourceUniqueId(peer, 3001);
		var sourceModel = sharer.getResourceModel(); var destinationModel = owner.getResourceModel();
		var sourceParent = sourceModel.search(parent); var sourceChild = sourceModel.search(child);
		var destinationPeer = destinationModel.search(peer);
		sourceModel.getHierarchy().move(sourceChild, sourceParent, com.microproject.node.model.NodeModel.SILENT);
		var task = new NormalTask(sharer); sharer.connectTask(task);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, child, 1.0D, 0L, this, false);
		var service = SharedResourcePoolService.getInstance();
		try (var scope = service.beginResolutionTransaction()) {
			service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
			assertSame(destinationModel.search(parent), destinationModel.search(child).getParent());
			assertSame(destinationModel.search(child), destinationModel.search(assignment).getParent());
			assertSame(destinationPeer, destinationModel.search(peer));
			assertEquals(3, destination.getResourceList().size());
			assertTrue(source.getResourceList().isEmpty());
			scope.rollback();
		}
		assertSame(sourceParent, sourceModel.search(parent));
		assertSame(sourceChild, sourceModel.search(child));
		assertSame(sourceParent, sourceChild.getParent());
		assertSame(destinationPeer, destinationModel.search(peer));
		assertEquals(1, destination.getResourceList().size());
		assertEquals(2, source.getResourceList().size());
		assertSame(child, assignment.getResource());
		service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		assertSame(destinationModel.search(parent), destinationModel.search(child).getParent());
		assertSame(destinationModel.search(child), destinationModel.search(assignment).getParent());
		assertSame(destinationPeer, destinationModel.search(peer));
		assertSame(child, assignment.getResource());
	}

	@Test
	void sharerPrecedenceDoesNotRemoveDestinationResourceChildrenOrReuseRetiredNode() {
		Project sharer = newProject("sharer", "C:/plans/collision-sharer.pod");
		Project owner = newProject("owner", "C:/plans/collision-owner.pod");
		ResourcePool source = sharer.getResourcePool(), destination = owner.getResourcePool();
		Resource winner = source.createScriptedResource(), loser = destination.createScriptedResource(), child = destination.createScriptedResource();
		source.setResourceUniqueId(winner, 4201); destination.setResourceUniqueId(loser, 4201); destination.setResourceUniqueId(child, 4202);
		var model = owner.getResourceModel(); var oldNode = model.search(loser); var childNode = model.search(child);
		model.getHierarchy().move(childNode, oldNode, com.microproject.node.model.NodeModel.SILENT);
		var task = new NormalTask(owner); owner.connectTask(task);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, loser, 1.0D, 0L, this, false);
		var service = SharedResourcePoolService.getInstance();
		var oldAssignment = model.search(assignment);
		assertTrue(oldAssignment != null, "the original assignment row must exist");
		try (var scope = service.beginResolutionTransaction()) {
			service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.SHARER_TAKES_PRECEDENCE);
			assertSame(model.search(winner), childNode.getParent());
			assertSame(winner, assignment.getResource());
			scope.rollback();
		}
		assertSame(oldNode, model.search(loser));
		assertSame(oldNode, childNode.getParent());
		assertSame(oldAssignment, model.search(assignment));
		assertSame(loser, assignment.getResource());
		service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.SHARER_TAKES_PRECEDENCE);
		assertTrue(oldNode != model.search(winner));
		assertSame(childNode, model.search(child));
		assertSame(model.search(winner), childNode.getParent());
		assertSame(winner, assignment.getResource());
		assertSame(model.search(winner), model.search(assignment).getParent());
		assertTrue(model.search(loser) == null);
		assertEquals(2, destination.getResourceList().size());
	}

	@Test
	void retargetingExistingSharedPoolRefusesBeforeAnyOtherOwnerLosesRowsOrAssignments() {
		Project owner = newProject("owner", "C:/plans/original-pool.pod");
		Project sharer = newProject("sharer", "C:/plans/existing-sharer.pod");
		Project target = newProject("target", "C:/plans/different-pool.pod");
		ResourcePool original = owner.getResourcePool(), priorSharerPool = sharer.getResourcePool(), destination = target.getResourcePool();
		Resource resource = original.createScriptedResource(), peer = destination.createScriptedResource();
		original.setResourceUniqueId(resource, 701L); destination.setResourceUniqueId(peer, 702L);
		var task = new NormalTask(owner); owner.connectTask(task);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this, false);
		var service = SharedResourcePoolService.getInstance();
		service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		var node = owner.getResourceModel().search(resource); var assignmentNode = owner.getResourceModel().search(assignment);
		assertTrue(node != null && assignmentNode != null);
		var destinationNode = target.getResourceModel().search(peer);
		assertEquals(2, original.getProjects().size());
		for (Project p : java.util.List.of(owner, sharer, target)) { p.setDirty(false); p.setGroupDirty(false); }
		long oldRevision = original.getCoordinationRevision(), targetRevision = destination.getCoordinationRevision();
		long ownerRevision = owner.getMutationState().revision(), sharerRevision = sharer.getMutationState().revision(), destinationRevision = target.getMutationState().revision();
		var oldMembers = original.getProjects(); var targetMembers = destination.getProjects();
		assertEquals(SharedResourcePoolService.ShareAdmission.STALE_OWNER,
			service.shareIfCurrent(sharer, target, priorSharerPool, destination, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE));
		assertEquals(SharedResourcePoolService.ShareAdmission.SOURCE_POOL_IN_USE,
			service.shareIfCurrent(sharer, target, original, destination, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE));
		var error = assertThrows(IllegalStateException.class, () -> service.share(sharer, target, SharedResourcePoolService.ConflictPolicy.SHARER_TAKES_PRECEDENCE));
		assertEquals(com.microproject.i18n.Messages.getString("SharedResourcePool.sourcePoolInUse"), error.getMessage());
		assertSame(original, owner.getResourcePool()); assertSame(original, sharer.getResourcePool()); assertSame(destination, target.getResourcePool());
		assertEquals(oldMembers, original.getProjects()); assertEquals(targetMembers, destination.getProjects());
		assertEquals(java.util.List.of(resource), original.getResourceList()); assertEquals(java.util.List.of(peer), destination.getResourceList());
		assertSame(node, owner.getResourceModel().search(resource)); assertSame(assignmentNode, owner.getResourceModel().search(assignment));
		assertSame(destinationNode, target.getResourceModel().search(peer)); assertSame(resource, assignment.getResource());
		assertSame(original, ((ResourceImpl)resource).getGlobalResource().getResourcePool());
		assertEquals(oldRevision, original.getCoordinationRevision()); assertEquals(targetRevision, destination.getCoordinationRevision());
		assertEquals(ownerRevision, owner.getMutationState().revision()); assertEquals(sharerRevision, sharer.getMutationState().revision());
		assertEquals(destinationRevision, target.getMutationState().revision());
		assertFalse(owner.needsSaving()); assertFalse(sharer.needsSaving()); assertFalse(target.needsSaving());
		assertEquals(SharedResourcePoolService.ShareAdmission.READY,
			service.shareIfCurrent(sharer, owner, original, original, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE));
		assertSame(resource, assignment.getResource()); assertSame(node, owner.getResourceModel().search(resource));
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"source-positive", "target-positive"})
	void rejectsOnlyAmbiguousPoolIdentityBeforeTransfer(String scenario) {
		Project sharer = newProject("sharer", "C:/plans/ambiguous-sharer.pod");
		Project owner = newProject("owner", "C:/plans/ambiguous-owner.pod");
		ResourcePool source = sharer.getResourcePool(), target = owner.getResourcePool();
		Resource s1 = source.createScriptedResource(), t1 = target.createScriptedResource();
		s1.setName("Alex"); t1.setName("Alex");
		source.setResourceUniqueId(s1, 901L); target.setResourceUniqueId(t1, 901L);
		if ("target-positive".equals(scenario)) {
			Resource duplicate = target.createScriptedResource(); duplicate.setName("Different"); target.setResourceUniqueId(duplicate, 901L);
		} else {
			Resource duplicate = source.createScriptedResource(); duplicate.setName("Alex");
			source.setResourceUniqueId(duplicate, 901L);
		}
		var sourceRows = source.getResourceList(); var targetRows = target.getResourceList();
		var sourceNodes = sourceRows.stream().map(sharer.getResourceModel()::search).toList();
		var targetNodes = targetRows.stream().map(owner.getResourceModel()::search).toList();
		var service = SharedResourcePoolService.getInstance();
		long sourceRevision = source.getCoordinationRevision(), targetRevision = target.getCoordinationRevision();
		assertEquals(SharedResourcePoolService.ShareAdmission.AMBIGUOUS_IDENTITIES,
			service.shareIfCurrent(sharer, owner, source, target, SharedResourcePoolService.ConflictPolicy.SHARER_TAKES_PRECEDENCE));
		var error = assertThrows(IllegalStateException.class, () -> service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.SHARER_TAKES_PRECEDENCE));
		assertEquals(com.microproject.i18n.Messages.getString("SharedResourcePool.ambiguousIdentities"), error.getMessage());
		assertEquals(sourceRows, source.getResourceList()); assertEquals(targetRows, target.getResourceList());
		assertEquals(sourceNodes, sourceRows.stream().map(sharer.getResourceModel()::search).toList());
		assertEquals(targetNodes, targetRows.stream().map(owner.getResourceModel()::search).toList());
		assertSame(source, sharer.getResourcePool()); assertSame(target, owner.getResourcePool());
		assertEquals(sourceRevision, source.getCoordinationRevision()); assertEquals(targetRevision, target.getCoordinationRevision());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.EnumSource(SharedResourcePoolService.ConflictPolicy.class)
	void preservesRepeatedLegacySourceNamesWithoutMergingOrLeavingStaleRows(SharedResourcePoolService.ConflictPolicy policy) {
		Project sharer = newProject("sharer", "C:/plans/legacy-sharer.pod");
		Project owner = newProject("owner", "C:/plans/legacy-owner.pod");
		ResourcePool source = sharer.getResourcePool(), target = owner.getResourcePool();
		Resource first = source.createScriptedResource(), second = source.createScriptedResource(), remote = target.createScriptedResource();
		first.setName("Alex"); second.setName("Alex"); remote.setName("Alex");
		first.setUniqueId(0L); second.setUniqueId(0L); target.setResourceUniqueId(remote, 801L);
		var remoteNode = owner.getResourceModel().search(remote);
		var service = SharedResourcePoolService.getInstance();
		service.share(sharer, owner, policy);
		assertEquals(3, target.getResourceList().size());
		assertSame(remoteNode, owner.getResourceModel().search(remote));
		assertTrue(owner.getResourceModel().search(first) != null);
		assertTrue(owner.getResourceModel().search(second) != null);
		assertTrue(owner.getResourceModel().search(first) != owner.getResourceModel().search(second));
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.EnumSource(SharedResourcePoolService.ConflictPolicy.class)
	void exactIdClaimIsNotConsumedByDifferentLegacySourceName(SharedResourcePoolService.ConflictPolicy policy) {
		Project sharer = newProject("sharer", "C:/plans/claim-sharer.pod");
		Project owner = newProject("owner", "C:/plans/claim-owner.pod");
		ResourcePool source = sharer.getResourcePool(), target = owner.getResourcePool();
		Resource legacy = source.createScriptedResource(), exact = source.createScriptedResource(), remote = target.createScriptedResource();
		legacy.setName("Alex"); legacy.setUniqueId(0L); exact.setName("Robert"); source.setResourceUniqueId(exact, 811L);
		remote.setName("Alex"); target.setResourceUniqueId(remote, 811L);
		var service = SharedResourcePoolService.getInstance();
		service.share(sharer, owner, policy);
		Resource winner = policy == SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE ? remote : exact;
		assertEquals(2, target.getResourceList().size());
		assertTrue(target.getResourceList().stream().anyMatch(resource -> resource == legacy));
		assertTrue(target.getResourceList().stream().anyMatch(resource -> resource == winner));
		assertTrue(owner.getResourceModel().search(legacy) != null);
		assertTrue(owner.getResourceModel().search(winner) != null);
	}

	@Test
	void uniqueLegacyNameFallbackRemainsSupported() {
		Project sharer = newProject("sharer", "C:/plans/unique-legacy-sharer.pod");
		Project owner = newProject("owner", "C:/plans/unique-legacy-owner.pod");
		Resource legacy = sharer.getResourcePool().createScriptedResource(), remote = owner.getResourcePool().createScriptedResource();
		legacy.setName("Unique Alex"); legacy.setUniqueId(0L); remote.setName("Unique Alex"); remote.setUniqueId(912L);
		SharedResourcePoolService.getInstance().share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		assertEquals(java.util.List.of(remote), owner.getResourcePool().getResourceList());
		assertTrue(owner.getResourceModel().search(remote) != null);
		assertTrue(owner.getResourceModel().search(legacy) == null);
	}


	@Test
	void manualReadOnlyAdmissionRefusesButPersistedResolutionCanLoadReadOnlyBinding() {
		Project sharer = newProject("sharer", "C:/plans/read-only-sharer.pod");
		Project owner = newProject("owner", "C:/plans/read-only-owner.pod");
		ResourcePool source = sharer.getResourcePool(), target = owner.getResourcePool();
		Resource local = source.createScriptedResource(), remote = target.createScriptedResource();
		source.setResourceUniqueId(local, 311L); target.setResourceUniqueId(remote, 312L);
		var localNode = sharer.getResourceModel().search(local); var remoteNode = owner.getResourceModel().search(remote);
		long sourceRevision = source.getCoordinationRevision(), targetRevision = target.getCoordinationRevision();
		var service = SharedResourcePoolService.getInstance();
		owner.setReadOnly(true);
		assertEquals(SharedResourcePoolService.ShareAdmission.READ_ONLY_OWNER,
			service.checkShare(sharer, owner, source, target));
		assertEquals(SharedResourcePoolService.ShareAdmission.READ_ONLY_OWNER,
			service.shareIfCurrent(sharer, owner, source, target, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE));
		assertSame(source, sharer.getResourcePool()); assertSame(target, owner.getResourcePool());
		assertEquals(java.util.List.of(local), source.getResourceList()); assertEquals(java.util.List.of(remote), target.getResourceList());
		assertSame(localNode, sharer.getResourceModel().search(local)); assertSame(remoteNode, owner.getResourceModel().search(remote));
		assertEquals(sourceRevision, source.getCoordinationRevision()); assertEquals(targetRevision, target.getCoordinationRevision());
		sharer.setSharedResourcePoolFile(owner.getFileName()); sharer.setSharedResourcePoolProjectId(owner.getUniqueId());
		assertTrue(service.resolve(sharer, java.util.List.of(sharer, owner)), "Opening a persisted binding is not a manual edit");
		assertSame(target, sharer.getResourcePool());
		assertEquals(2, target.getResourceList().size()); assertTrue(owner.isReadOnly());
	}


	/** Fault injection at the real shared-pool restore call, not a simulated VM failure. */
	private static final class RestoreFaultPool extends ResourcePool {
		private Error failRestore;
		private int restoreCalls;
		RestoreFaultPool(String name, DataFactoryUndoController undo) {
			super(name, undo);
			initializeOutlines();
		}
		@Override public void restoreSharedPoolState(PoolState state) {
			restoreCalls++;
			if (failRestore != null) throw failRestore;
			super.restoreSharedPoolState(state);
		}
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(classes = { OutOfMemoryError.class, InternalError.class, ThreadDeath.class })
	void fatalSharedPoolRestoreDoesNotTurnIntoAnOrdinaryRelinkError(Class<? extends Error> kind) throws Exception {
		Error fatal = kind.getConstructor().newInstance();
		var refused = new IllegalStateException("ordinary relink refused");
		var undo = new DataFactoryUndoController();
		var source = new RestoreFaultPool("fatal source", undo);
		Project sharer = Project.createProject(source, undo);
		sharer.initialize(false, false);
		sharer.setName("fatal sharer");
		sharer.setFileName("C:/plans/fatal-sharer.mpo");
		Project owner = newProject("fatal owner", "C:/plans/fatal-owner.mpo");
		owner.initialize(false, false);
		Resource first = addResource(sharer, "Shared");
		Resource second = addResource(owner, "Shared");
		first.setUniqueId(19331L);
		second.setUniqueId(19331L);
		NormalTask task = new NormalTask(sharer);
		sharer.connectTask(task);
		AssignmentService.getInstance().newAssignment(task, first, 1D, 0L, this, false);
		sharer.markSaved();
		owner.markSaved();
		undo.clear();
		owner.getUndoController().clear();
		long sharerRevision = sharer.getMutationState().revision();
		long ownerRevision = owner.getMutationState().revision();
		var events = new AtomicInteger();
		source.addObjectListener(event -> events.incrementAndGet());
		owner.getResourcePool().addObjectListener(event -> events.incrementAndGet());
		SharedResourcePoolService.failAfterFirstRewireForTest(() -> {
			source.failRestore = fatal;
			throw refused;
		});
		try {
			Error received = assertThrows(Error.class, () -> SharedResourcePoolService.getInstance().share(
				sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE));
			assertSame(fatal, received);
			assertEquals(1, source.restoreCalls, "never restart after the first fatal restore error");
			assertTrue(sharer.isContentUncertain());
			assertTrue(owner.isContentUncertain());
			assertTrue(sharer.keepsLastGoodState(sharer.getFileName()));
			assertTrue(owner.keepsLastGoodState(owner.getFileName()));
			assertEquals(sharerRevision, sharer.getMutationState().revision());
			assertEquals(ownerRevision, owner.getMutationState().revision());
			assertEquals(0, events.get());
			assertFalse(undo.canUndo());
			assertFalse(owner.getUndoController().canUndo());
		} finally {
			SharedResourcePoolService.failAfterFirstRewireForTest(null);
			source.failRestore = null;
			sharer.dispose();
			owner.dispose();
		}
	}

	/** A failed explicit resolution rollback must never be retried by close or commit. */
	@Test
	void resolutionScopeCannotRetryOrCommitAFailedFatalRestore() {
		Error fatal = new InternalError("resolution restore failed");
		var undo = new DataFactoryUndoController();
		var source = new RestoreFaultPool("resolution source", undo);
		Project sharer = Project.createProject(source, undo);
		sharer.initialize(false, false);
		sharer.setFileName("C:/plans/resolution-sharer.mpo");
		Project owner = newProject("resolution owner", "C:/plans/resolution-owner.mpo");
		owner.initialize(false, false);
		Resource first = addResource(sharer, "Shared");
		Resource second = addResource(owner, "Shared");
		first.setUniqueId(19331L);
		second.setUniqueId(19331L);
		var service = SharedResourcePoolService.getInstance();
		try {
			try (var resolution = service.beginResolutionTransaction()) {
				service.share(sharer, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
				assertSame(owner.getResourcePool(), sharer.getResourcePool());
				source.failRestore = fatal;
				assertSame(fatal, assertThrows(Error.class, resolution::rollback));
				assertSame(fatal, assertThrows(Error.class, resolution::commit));
				assertTrue(sharer.isContentUncertain());
				assertTrue(owner.isContentUncertain());
			}
			assertEquals(1, source.restoreCalls);
			assertFalse(com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread());
		} finally {
			source.failRestore = null;
			sharer.dispose();
			owner.dispose();
		}
	}

	/** A fatal second share cannot silently roll back older shares or self-suppress in close. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = { true, false })
	void previousResolutionIsProtectedWhenLaterShareHasFatalRestore(boolean explicitRollback) {
		Error fatal = new InternalError("second share restore failed");
		var undo = new DataFactoryUndoController();
		Project first = newProject("first sharer", "C:/plans/first.mpo");
		var source = new RestoreFaultPool("second source", undo);
		Project second = Project.createProject(source, undo);
		second.setName("second sharer");
		second.setFileName("C:/plans/second.mpo");
		Project owner = newProject("owner", "C:/plans/owner.mpo");
		for (Project project : java.util.List.of(first, second, owner)) {
			project.initialize(false, false);
			Resource resource = addResource(project, "Shared");
			resource.setUniqueId(12311L);
			NormalTask task = new NormalTask(project);
			project.connectTask(task);
			AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this, false);
		}
		var service = SharedResourcePoolService.getInstance();
		var pool = owner.getResourcePool();
		try {
			Error escaped = assertThrows(Error.class, () -> {
				try (var scope = service.beginResolutionTransaction()) {
					service.share(first, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
					assertSame(pool, first.getResourcePool());
					SharedResourcePoolService.failAfterFirstRewireForTest(() -> {
						source.failRestore = fatal;
						throw new IllegalStateException("second relink");
					});
					if (explicitRollback) {
						assertSame(fatal, assertThrows(Error.class, () ->
							service.share(second, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE)));
						scope.rollback();
					} else {
						service.share(second, owner, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
					}
				}
			});
			assertSame(fatal, escaped);
			assertEquals(1, source.restoreCalls);
			assertSame(pool, first.getResourcePool(), "do not start another model restore after fatal");
			assertTrue(first.isContentUncertain());
			assertTrue(second.isContentUncertain());
			assertTrue(owner.isContentUncertain());
			assertFalse(com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread());
		} finally {
			SharedResourcePoolService.failAfterFirstRewireForTest(null);
			source.failRestore = null;
			first.dispose();
			second.dispose();
			owner.dispose();
		}
	}

	private static Project newProject(String name, String fileName) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.setName(name);
		project.setFileName(fileName);
		return project;
	}

	private static Resource addResource(Project project, String name) {
		Resource resource = project.getResourcePool().newResourceInstance();
		resource.setName(name);
		return resource;
	}
}
