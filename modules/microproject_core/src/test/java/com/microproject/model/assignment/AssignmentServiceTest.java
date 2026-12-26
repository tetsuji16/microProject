/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.model.assignment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.EnterpriseResource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.document.ObjectEvent;
import com.microproject.options.CalendarOption;
import com.microproject.transaction.MultipleTransaction;
import com.microproject.transaction.MultipleTransactionManager;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.NodeUndoInfo;

class AssignmentServiceTest {
	@Test
	void assignmentRemovalSnapshotPreservesSourceOrderAndContents() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		Assignment assigned = AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this);
		List<?> source = new ArrayList<>(task.getAssignments());
		List<Object> snapshot = new ArrayList<>();

		AssignmentService.getInstance().remove(source, snapshot);

		assertEquals(source, snapshot);
		assertEquals(source.size(), task.getAssignments().size());
		assertSame(assigned, snapshot.get(0));
	}

	@Test
	void removesAssignmentsFromDetachedBatchCollection() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl firstResource = project.getResourcePool().newResourceInstance();
		ResourceImpl secondResource = project.getResourcePool().newResourceInstance();
		Assignment first = AssignmentService.getInstance().newAssignment(task, firstResource, 1.0D, 0L, this);
		Assignment second = AssignmentService.getInstance().newAssignment(task, secondResource, 1.0D, 0L, this);

		AssignmentService.getInstance().remove(List.of(first, second), null, false);

		assertNull(task.findAssignment(firstResource));
		assertNull(task.findAssignment(secondResource));
		assertNull(firstResource.findAssignment(task));
		assertNull(secondResource.findAssignment(task));
	}

	@Test
	void appendingAssignmentsLeavesResourceNumberingStable() {
		Project project = createProject();
		ResourcePool pool = project.getResourcePool();
		ResourceImpl firstResource = pool.newResourceInstance();
		ResourceImpl secondResource = pool.newResourceInstance();
		long firstResourceId = firstResource.getId();
		long secondResourceId = secondResource.getId();
		NormalTask firstTask = createTask(project);
		NormalTask secondTask = createTask(project);

		AssignmentService.getInstance().newAssignment(firstTask, firstResource, 1.0D, 0L, this);
		AssignmentService.getInstance().newAssignment(secondTask, firstResource, 1.0D, 0L, this);

		assertEquals(firstResourceId, firstResource.getId());
		assertEquals(secondResourceId, secondResource.getId());
	}

	@Test
	void collectionRemovalIsOneProjectAndPoolCommandWithOneUndoGroup() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourcePool pool = project.getResourcePool();
		ResourceImpl firstResource = pool.newResourceInstance();
		ResourceImpl secondResource = pool.newResourceInstance();
		Assignment first = AssignmentService.getInstance().newAssignment(task, firstResource, 1.0D, 0L, this);
		Assignment second = AssignmentService.getInstance().newAssignment(task, secondResource, 1.0D, 0L, this);
		long firstWork = 8L * 60L * 60L * 1000L;
		long firstActual = 2L * 60L * 60L * 1000L;
		first.setWork(firstWork, null);
		first.setActualWork(firstActual, null);
		long firstRemaining = first.getRemainingWork();
		long secondWork = second.getWork(null);
		long secondActual = second.getActualWork(null);
		long secondRemaining = second.getRemainingWork();
		long taskStart = task.getStart();
		long taskFinish = task.getEnd();
		project.getUndoController().clear();
		long projectRevision = project.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();

		AssignmentService.getInstance().remove(List.of(first, second), this, true);

		assertNull(task.findAssignment(firstResource));
		assertNull(task.findAssignment(secondResource));
		assertEquals(projectRevision + 1, project.getMutationState().revision());
		assertEquals(poolRevision + 1, pool.getCoordinationRevision());
		project.getUndoController().undo();
		Assignment restoredFirst = task.findAssignment(firstResource);
		Assignment restoredSecond = task.findAssignment(secondResource);
		assertNotNull(restoredFirst, "one Undo restores the entire removal command");
		assertNotNull(restoredSecond, "one Undo restores every assignment in the batch");
		assertSame(restoredFirst, firstResource.findAssignment(task));
		assertSame(restoredSecond, secondResource.findAssignment(task));
		assertEquals(firstWork, restoredFirst.getWork(null));
		assertEquals(firstActual, restoredFirst.getActualWork(null));
		assertEquals(firstRemaining, restoredFirst.getRemainingWork());
		assertEquals(secondWork, restoredSecond.getWork(null));
		assertEquals(secondActual, restoredSecond.getActualWork(null));
		assertEquals(secondRemaining, restoredSecond.getRemainingWork());
		assertEquals(taskStart, task.getStart());
		assertEquals(taskFinish, task.getEnd());
		project.getUndoController().redo();
		assertNull(task.findAssignment(firstResource), "one Redo reapplies the entire removal command");
		assertNull(task.findAssignment(secondResource));
	}

	@Test
	void collectionRemovalFailureRestoresAssignmentsAndDiscardsAtomicCommandState() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourcePool pool = project.getResourcePool();
		ResourceImpl firstResource = pool.newResourceInstance();
		FailingResource secondResource = failingResource(pool, FailureMode.AFTER_REMOVE);
		Assignment first = AssignmentService.getInstance().newAssignment(task, firstResource, 1.0D, 0L, this);
		Assignment second = AssignmentService.getInstance().newAssignment(task, secondResource, 1.0D, 0L, this);
		first.setWork(12L * 60L * 60L * 1000L, null);
		second.setWork(8L * 60L * 60L * 1000L, null);
		long firstWork = first.getWork(null);
		long secondWork = second.getWork(null);
		long taskDuration = task.getDuration();
		TaskSnapshot snapshot = (TaskSnapshot) task.getCurrentSnapshot();
		project.getUndoController().clear();
		long projectRevision = project.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();
		List<ObjectEvent> projectEvents = new ArrayList<>();
		List<ObjectEvent> poolEvents = new ArrayList<>();
		project.addObjectListener(event -> { if (event.isCreate() || event.isDelete()) projectEvents.add(event); });
		pool.addObjectListener(event -> { if (event.isCreate() || event.isDelete()) poolEvents.add(event); });

		assertThrows(IllegalStateException.class,
			() -> AssignmentService.getInstance().remove(List.of(first, second), this));

		assertSame(first, task.findAssignment(firstResource));
		assertSame(first, firstResource.findAssignment(task));
		assertSame(second, task.findAssignment(secondResource));
		assertSame(second, secondResource.findAssignment(task));
		assertEquals(List.of(first, second), new ArrayList<>(task.getAssignments()));
		assertEquals(firstWork, first.getWork(null));
		assertEquals(secondWork, second.getWork(null));
		assertEquals(taskDuration, task.getDuration());
		assertSame(snapshot, task.getCurrentSnapshot());
		assertFalse(project.getUndoController().canUndo());
		assertEquals(projectRevision, project.getMutationState().revision());
		assertEquals(poolRevision, pool.getCoordinationRevision());
		assertTrue(projectEvents.isEmpty());
		assertTrue(poolEvents.isEmpty());
	}

	@Test
	void collectionRemovalObserverFailureAfterCommitKeepsCommittedState() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourcePool pool = project.getResourcePool();
		ResourceImpl firstResource = pool.newResourceInstance();
		ResourceImpl secondResource = pool.newResourceInstance();
		Assignment first = AssignmentService.getInstance().newAssignment(task, firstResource, 1.0D, 0L, this);
		Assignment second = AssignmentService.getInstance().newAssignment(task, secondResource, 1.0D, 0L, this);
		project.getUndoController().clear();
		AtomicBoolean failOnce = new AtomicBoolean(true);
		AtomicBoolean publicationSawReleasedBarrier = new AtomicBoolean();
		IllegalStateException observerFailure = new IllegalStateException("injected object-event observer failure");
		ObjectEvent.Listener listener = event -> {
			if (event.isDelete()) {
				publicationSawReleasedBarrier.set(!project.getMutationState().isHeldByCurrentThread());
				if (failOnce.compareAndSet(true, false)) throw observerFailure;
			}
		};
		pool.addObjectListener(listener);
		long projectRevision = project.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();
		try {
			assertSame(observerFailure, assertThrows(IllegalStateException.class,
				() -> AssignmentService.getInstance().remove(List.of(first, second), this)));

			assertNull(task.findAssignment(firstResource));
			assertNull(firstResource.findAssignment(task));
			assertNull(task.findAssignment(secondResource));
			assertNull(secondResource.findAssignment(task));
			assertFalse(project.getUndoController().canUndo());
			assertEquals(projectRevision + 1, project.getMutationState().revision());
			assertEquals(poolRevision + 1, pool.getCoordinationRevision());
			assertTrue(publicationSawReleasedBarrier.get());
			assertEquals(0, project.getObjectEventManager().pendingEventCount());
			assertEquals(0, pool.getObjectEventManager().pendingEventCount());
		} finally {
			pool.removeObjectListener(listener);
		}
	}

	@Test
	void mixedProjectCollectionRemovalKeepsPerProjectUndoAndOneSharedPoolRevision() {
		Project firstProject = createProject();
		ResourcePool pool = firstProject.getResourcePool();
		DataFactoryUndoController secondUndo = new DataFactoryUndoController();
		Project secondProject = Project.createProject(pool, secondUndo);
		secondProject.initialize(false, false);
		pool.addProject(secondProject);
		NormalTask firstTask = createTask(firstProject);
		NormalTask secondTask = createTask(secondProject);
		ResourceImpl firstResource = pool.newResourceInstance();
		ResourceImpl secondResource = pool.newResourceInstance();
		Assignment first = AssignmentService.getInstance().newAssignment(firstTask, firstResource, 1.0D, 0L, this);
		Assignment second = AssignmentService.getInstance().newAssignment(secondTask, secondResource, 1.0D, 0L, this);
		firstProject.getUndoController().clear();
		secondUndo.clear();
		long firstRevision = firstProject.getMutationState().revision();
		long secondRevision = secondProject.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();

		AssignmentService.getInstance().remove(List.of(first, second), this, true);

		assertNull(firstTask.findAssignment(firstResource));
		assertNull(secondTask.findAssignment(secondResource));
		assertEquals(firstRevision + 1, firstProject.getMutationState().revision());
		assertEquals(secondRevision + 1, secondProject.getMutationState().revision());
		assertEquals(poolRevision + 1, pool.getCoordinationRevision(),
			"one logical collection command advances a shared pool once");
		firstProject.getUndoController().undo();
		assertNotNull(firstTask.findAssignment(firstResource));
		assertNull(secondTask.findAssignment(secondResource), "Undo remains owned by its task project");
		secondUndo.undo();
		assertNotNull(secondTask.findAssignment(secondResource));
		assertSame(firstTask.findAssignment(firstResource), firstResource.findAssignment(firstTask));
		assertSame(secondTask.findAssignment(secondResource), secondResource.findAssignment(secondTask));
	}

	@Test
	void mixedProjectCollectionRemovalKeepsEarlierCommitWhenLaterProjectFails() {
		Project firstProject = createProject();
		ResourcePool pool = firstProject.getResourcePool();
		DataFactoryUndoController secondUndo = new DataFactoryUndoController();
		Project secondProject = Project.createProject(pool, secondUndo);
		secondProject.initialize(false, false);
		pool.addProject(secondProject);
		NormalTask firstTask = createTask(firstProject);
		NormalTask secondTask = createTask(secondProject);
		ResourceImpl firstResource = pool.newResourceInstance();
		FailingResource secondResource = failingResource(pool, FailureMode.AFTER_REMOVE);
		Assignment first = AssignmentService.getInstance().newAssignment(firstTask, firstResource, 1.0D, 0L, this);
		Assignment second = AssignmentService.getInstance().newAssignment(secondTask, secondResource, 1.0D, 0L, this);
		firstProject.getUndoController().clear();
		secondUndo.clear();
		long firstRevision = firstProject.getMutationState().revision();
		long secondRevision = secondProject.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();
		List<ObjectEvent> firstProjectEvents = new ArrayList<>();
		List<ObjectEvent> secondProjectEvents = new ArrayList<>();
		List<ObjectEvent> poolEvents = new ArrayList<>();
		firstProject.addObjectListener(event -> { if (event.isCreate() || event.isDelete()) firstProjectEvents.add(event); });
		secondProject.addObjectListener(event -> { if (event.isCreate() || event.isDelete()) secondProjectEvents.add(event); });
		pool.addObjectListener(event -> { if (event.isCreate() || event.isDelete()) poolEvents.add(event); });

		assertThrows(IllegalStateException.class,
			() -> AssignmentService.getInstance().remove(List.of(first, second), this, true));

		assertNull(firstTask.findAssignment(firstResource), "the first project group remains committed");
		assertNull(firstResource.findAssignment(firstTask));
		assertSame(second, secondTask.findAssignment(secondResource), "the failed second group is restored");
		assertSame(second, secondResource.findAssignment(secondTask));
		assertEquals(firstRevision + 1, firstProject.getMutationState().revision());
		assertEquals(secondRevision, secondProject.getMutationState().revision());
		assertEquals(poolRevision + 1, pool.getCoordinationRevision());
		assertTrue(firstProject.getUndoController().canUndo(), "the committed first group keeps its Undo edit");
		assertFalse(secondUndo.canUndo(), "the failed second group publishes no Undo edit");
		assertEquals(List.of(first), firstProjectEvents.stream().filter(ObjectEvent::isDelete)
			.map(ObjectEvent::getObject).toList());
		assertTrue(secondProjectEvents.isEmpty(), "the failed group publishes no project events");
		assertEquals(List.of(first), poolEvents.stream().filter(ObjectEvent::isDelete)
			.map(ObjectEvent::getObject).toList(), "the shared pool publishes only the committed assignment");
	}

	@Test
	void collectionRemovalBalancesPoolTransactionsWhenObserversThrow() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourcePool pool = project.getResourcePool();
		ResourceImpl resource = pool.newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this, false);
		AtomicBoolean failBegin = new AtomicBoolean(true);
		AtomicBoolean failBeginRollback = new AtomicBoolean(false);
		AtomicBoolean failEnd = new AtomicBoolean(false);
		IllegalStateException beginFailure = new IllegalStateException("injected transaction observer failure");
		MultipleTransaction.Listener listener = event -> {
			if (event.isBegin() && failBegin.compareAndSet(true, false)) {
				failBeginRollback.set(true);
				throw beginFailure;
			}
			if (!event.isBegin() && failBeginRollback.compareAndSet(true, false)) throw beginFailure;
			if (!event.isBegin() && failEnd.compareAndSet(true, false))
				throw new IllegalStateException("injected transaction end observer failure");
		};
		pool.addMultipleTransactionListener(listener);
		List<Integer> initialDepth = transactionDepths(project, pool);
		long projectRevision = project.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();
		try {
			assertThrows(IllegalStateException.class,
				() -> AssignmentService.getInstance().remove(List.of(assignment), this, true));
			assertSame(assignment, task.findAssignment(resource), "failed begin occurs before mutation");
			assertEquals(projectRevision, project.getMutationState().revision());
			assertEquals(poolRevision, pool.getCoordinationRevision());
			assertEquals(initialDepth, transactionDepths(project, pool),
				"a failed begin is balanced by the transaction manager");

			failEnd.set(true);
			assertThrows(IllegalStateException.class,
				() -> AssignmentService.getInstance().remove(List.of(assignment), this, true));
			assertSame(assignment, task.findAssignment(resource), "failed transaction closure restores the model change");
			assertSame(assignment, resource.findAssignment(task));
			assertEquals(projectRevision, project.getMutationState().revision());
			assertEquals(poolRevision, pool.getCoordinationRevision());
			assertEquals(initialDepth, transactionDepths(project, pool),
				"end failures do not strand other pool/project transactions");
		} finally {
			pool.removeMultipleTransactionListener(listener);
		}
	}

	@Test
	void singleEventSourceRemovalPreservesInputSnapshotAndRemovesAssignments() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl firstResource = project.getResourcePool().newResourceInstance();
		ResourceImpl secondResource = project.getResourcePool().newResourceInstance();
		Assignment first = AssignmentService.getInstance().newAssignment(task, firstResource, 1.0D, 0L, this);
		Assignment second = AssignmentService.getInstance().newAssignment(task, secondResource, 1.0D, 0L, this);
		List<Assignment> source = new ArrayList<>(List.of(first, second));
		List<Assignment> expected = List.copyOf(source);

		AssignmentService.getInstance().remove(source, this);

		assertEquals(expected, source);
		assertNull(task.findAssignment(firstResource));
		assertNull(task.findAssignment(secondResource));
		assertNull(firstResource.findAssignment(task));
		assertNull(secondResource.findAssignment(task));
	}

	@Test
	void newAssignmentConnectsTaskAndResource() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();

		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this);

		assertNotNull(assignment);
		assertSame(assignment, task.findAssignment(resource));
		assertSame(assignment, resource.findAssignment(task));
	}

	@Test
	void publishedNullSourceConnectAndRemoveRefreshTaskAndResourceSnapshots() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourcePool pool = project.getResourcePool();
		ResourceImpl resource = pool.newResourceInstance();
		Assignment assignment = Assignment.getInstance(task, resource, 1.0D, 0L);
		List<Object> projectUpdates = new ArrayList<>();
		List<Object> poolUpdates = new ArrayList<>();
		project.addObjectListener(event -> { if (event.isUpdate()) projectUpdates.add(event.getObject()); });
		pool.addObjectListener(event -> { if (event.isUpdate()) poolUpdates.add(event.getObject()); });
		long projectRevision = project.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();

		assertTrue(AssignmentService.getInstance().connect(assignment, null, true));
		assertSame(assignment, task.findAssignment(resource));
		assertSame(assignment, resource.findAssignment(task));
		assertEquals(projectRevision + 1, project.getMutationState().revision());
		assertEquals(poolRevision + 1, pool.getCoordinationRevision());
		assertTrue(projectUpdates.contains(task), "the task view receives an update after connect");
		assertTrue(poolUpdates.contains(resource), "the shared-resource view receives an update after connect");
		project.getUndoController().undo();
		assertNull(task.findAssignment(resource), "standalone connect records Undo without a node-model listener");
		project.getUndoController().redo();
		assertSame(assignment, task.findAssignment(resource));

		projectUpdates.clear();
		poolUpdates.clear();
		projectRevision = project.getMutationState().revision();
		poolRevision = pool.getCoordinationRevision();
		AssignmentService.getInstance().remove(assignment, null, true);
		assertNull(task.findAssignment(resource));
		assertNull(resource.findAssignment(task));
		assertEquals(projectRevision + 1, project.getMutationState().revision());
		assertEquals(poolRevision + 1, pool.getCoordinationRevision());
		assertTrue(projectUpdates.contains(task), "the task view receives an update after remove");
		assertTrue(poolUpdates.contains(resource), "the shared-resource view receives an update after remove");
		project.getUndoController().undo();
		assertNotNull(task.findAssignment(resource), "standalone remove records Undo without a node-model listener");
		assertSame(task.findAssignment(resource), resource.findAssignment(task));
		project.getUndoController().redo();
		assertNull(task.findAssignment(resource));
	}

	@Test
	void newAssignmentsSkipsDuplicateResourcesAndRestoresTaskState() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		int initialSchedulingType = task.getSchedulingType();
		boolean initialEffortDriven = task.isEffortDriven();

		AssignmentService.getInstance().newAssignments(Arrays.asList(task), Arrays.asList(resource, resource), 1.0D, 0L, this, true);

		assertEquals(initialSchedulingType, task.getSchedulingType());
		assertEquals(initialEffortDriven, task.isEffortDriven());
		assertEquals(1, countAssignmentsForResource(task, resource));
		assertNotNull(task.findAssignment(resource));
		assertNotNull(resource.findAssignment(task));
	}

	@Test
	void newAssignmentsUseOneNestedProjectRevisionAndNoRevisionForDuplicateResources() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		long initialRevision = project.getMutationState().revision();
		long initialPoolRevision = project.getResourcePool().getCoordinationRevision();
		int[] poolEvents = { 0 };
		long[] observedRevision = { -1L };
		AtomicBoolean acquiredBarrierFromObserver = new AtomicBoolean();
		ObjectEvent.Listener listener = event -> {
			poolEvents[0]++;
			observedRevision[0] = event.getPublicationRevision();
			Thread barrierProbe = new Thread(() -> {
				var scope = project.getMutationState().begin();
				try {
					acquiredBarrierFromObserver.set(true);
				} finally {
					scope.close();
				}
			}, "assignment-event-barrier-probe");
			barrierProbe.setDaemon(true);
			barrierProbe.start();
			try {
				barrierProbe.join(1000L);
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				throw new AssertionError(interrupted);
			}
		};
		project.getResourcePool().addObjectListener(listener);

		try {
			project.runModelMutation(markApplied -> {
				AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource),
						1.0D, 0L, this, false);
				assertEquals(0, poolEvents[0], "nested pool events wait for the outer project commit");
				markApplied.run();
				return true;
			});
		} finally {
			project.getResourcePool().removeObjectListener(listener);
		}

		assertNotNull(task.findAssignment(resource));
		assertEquals(initialRevision + 1, project.getMutationState().revision(),
			"the nested assignment command shares its outer project revision");
		assertEquals(1, poolEvents[0], "pool facts publish once after the outer commit");
		assertEquals(initialPoolRevision + 1, observedRevision[0], "pool facts carry the pool's own revision");
		assertEquals(initialPoolRevision + 1, project.getResourcePool().getCoordinationRevision());
		assertTrue(acquiredBarrierFromObserver.get(), "observers run after the project barrier is released");

		AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource),
				1.0D, 0L, this, false);

		assertEquals(initialRevision + 1, project.getMutationState().revision(),
			"an assignment request that only encounters existing resources is a no-op");
		assertEquals(initialPoolRevision + 1, project.getResourcePool().getCoordinationRevision(),
			"a no-op must not advance the shared pool revision");
		assertFalse(project.getMutationState().isHeldByCurrentThread());
		project.getUndoController().clear();
		AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource),
				1.0D, 0L, this, true);
		assertFalse(project.getUndoController().canUndo(),
			"a duplicate assignment request must not create an empty schedule-backup undo edit");
	}

	@Test
	void projectOnlyMutationDoesNotAdvanceSharedPoolRevision() {
		Project project = createProject();
		long projectRevision = project.getMutationState().revision();
		long poolRevision = project.getResourcePool().getCoordinationRevision();

		assertTrue(project.runModelMutation(markApplied -> {
			markApplied.run();
			return true;
		}));

		assertEquals(projectRevision + 1, project.getMutationState().revision());
		assertEquals(poolRevision, project.getResourcePool().getCoordinationRevision(),
			"a project-only schedule change has no shared-pool publication");
	}

	@Test
	void assignmentInSharedPoolUsesCoordinatedProjectAndPoolPublication() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourcePool pool = project.getResourcePool();
		DataFactoryUndoController otherUndo = new DataFactoryUndoController();
		Project otherProject = Project.createProject(pool, otherUndo);
		otherProject.initialize(false, false);
		pool.addProject(otherProject);
		NormalTask otherTask = createTask(otherProject);
		ResourceImpl resource = pool.newResourceInstance();
		ResourceImpl otherResource = pool.newResourceInstance();
		long otherTaskStart = otherTask.getStart();
		project.getUndoController().clear();
		otherProject.getUndoController().clear();
		long projectRevision = project.getMutationState().revision();
		long otherRevision = otherProject.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();
		List<Long> poolEventRevisions = java.util.Collections.synchronizedList(new ArrayList<>());
		pool.addObjectListener(event -> {
			poolEventRevisions.add(event.getPublicationRevision());
		});
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		AtomicReference<Throwable> failure = new AtomicReference<>();
		Thread firstWriter = sharedPoolWriter(task, resource, ready, start, failure);
		Thread secondWriter = sharedPoolWriter(otherTask, otherResource, ready, start, failure);
		firstWriter.start();
		secondWriter.start();
		try {
			assertTrue(ready.await(2, TimeUnit.SECONDS), "both project writers must reach the shared pool boundary");
			start.countDown();
			firstWriter.join(2000L);
			secondWriter.join(2000L);
			assertFalse(firstWriter.isAlive() || secondWriter.isAlive(), "both shared pool writes must finish");
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new AssertionError(interrupted);
		} finally {
			start.countDown();
		}

		assertNotNull(task.findAssignment(resource));
		assertNotNull(otherTask.findAssignment(otherResource));
		assertNull(failure.get(), () -> "shared pool writer failed: " + failure.get());
		assertEquals(projectRevision + 1, project.getMutationState().revision());
		assertEquals(otherRevision + 1, otherProject.getMutationState().revision());
		assertEquals(poolRevision + 2, pool.getCoordinationRevision(),
			"each committed write advances the independent pool revision once");
		assertEquals(2, poolEventRevisions.size(), "each write publishes its shared resource facts once");
		assertEquals(java.util.Set.of(poolRevision + 1, poolRevision + 2), new java.util.HashSet<>(poolEventRevisions));
		assertEquals(otherTaskStart, otherTask.getStart(), "another member's task is not automatically leveled");
		project.getUndoController().undo();
		assertNull(task.findAssignment(resource), "Undo follows the task-owning project's history");
		assertNotNull(otherTask.findAssignment(otherResource), "Undo leaves the other project's task intact");
		otherProject.getUndoController().undo();
		assertNull(otherTask.findAssignment(otherResource));
	}

	private Thread sharedPoolWriter(NormalTask task, ResourceImpl resource, CountDownLatch ready,
			CountDownLatch start, AtomicReference<Throwable> failure) {
		return new Thread(() -> {
			ready.countDown();
			try {
				if (!start.await(2, TimeUnit.SECONDS))
					throw new AssertionError("shared pool writers were not released");
				AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), 1.0D, 0L, this, true);
			} catch (Throwable current) {
				failure.compareAndSet(null, current);
			}
		}, "assignment-shared-pool-writer-" + task.getName());
	}

	@Test
	void concurrentAssignmentCommandsKeepTheirUndoGroupsSeparateWhenPublicationOverlaps() throws Exception {
		Project project = createProject();
		NormalTask firstTask = (NormalTask) project.createLocalTaskNode(null).getImpl();
		NormalTask secondTask = (NormalTask) project.createLocalTaskNode(null).getImpl();
		ResourceImpl firstResource = project.getResourcePool().newResourceInstance();
		ResourceImpl secondResource = project.getResourcePool().newResourceInstance();
		project.getUndoController().clear();
		CountDownLatch firstPublicationEntered = new CountDownLatch(1);
		CountDownLatch releaseFirstPublication = new CountDownLatch(1);
		CountDownLatch firstCommandFinished = new CountDownLatch(1);
		AtomicReference<Throwable> firstFailure = new AtomicReference<>();
		ObjectEvent.Listener listener = event -> {
			if (event.isCreate() && event.getObject() instanceof Assignment assignment
					&& assignment.getResource() == firstResource) {
				firstPublicationEntered.countDown();
				try {
					if (!releaseFirstPublication.await(2, TimeUnit.SECONDS))
						throw new AssertionError("first assignment publication was not released");
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					throw new AssertionError(interrupted);
				}
			}
		};
		project.getResourcePool().addObjectListener(listener);
		Thread firstCommand = new Thread(() -> {
			try {
				AssignmentService.getInstance().newAssignments(List.of(firstTask), List.of(firstResource),
					1.0D, 0L, this, true);
			} catch (Throwable failure) {
				firstFailure.set(failure);
			} finally {
				firstCommandFinished.countDown();
			}
		}, "assignment-command-first-publication");
		firstCommand.start();
		try {
			assertTrue(firstPublicationEntered.await(2, TimeUnit.SECONDS),
				"the first command must reach post-commit pool publication");
			AssignmentService.getInstance().newAssignments(List.of(secondTask), List.of(secondResource),
				1.0D, 0L, this, true);
			assertNotNull(secondTask.findAssignment(secondResource));
			assertFalse(project.getUndoController().canUndo(), "unfinished publication must block older Undo history");
			assertFalse(project.getUndoController().canRedo());
		} finally {
			releaseFirstPublication.countDown();
			project.getResourcePool().removeObjectListener(listener);
			assertTrue(firstCommandFinished.await(2, TimeUnit.SECONDS), "the first command must finish");
		}
		assertNull(firstFailure.get(), () -> "first assignment command failed: " + firstFailure.get());
		assertEquals(2, project.getUndoController().getEditNames().size(),
			"overlapping publications must leave one independent undo entry per command");
		project.getUndoController().undo();
		assertNotNull(firstTask.findAssignment(firstResource), "Undo must follow commit order, not publication order");
		assertNull(secondTask.findAssignment(secondResource));
		project.getUndoController().undo();
		assertNull(firstTask.findAssignment(firstResource));
		assertEquals(2, project.getUndoController().getEditNames().size(), "Undo must not record new delayed edits");
		assertTrue(project.getUndoController().canRedo(), "both committed command groups must remain redoable");
		project.getUndoController().redo();
		assertNotNull(firstTask.findAssignment(firstResource));
		assertNull(secondTask.findAssignment(secondResource));
		project.getUndoController().redo();
		assertNotNull(secondTask.findAssignment(secondResource));
	}

	@Test
	void rolledBackNestedPoolFactsRefreshCommittedAssignmentAfterOuterUnlock() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourcePool pool = project.getResourcePool();
		ResourceImpl resource = pool.newResourceInstance();
		ResourceImpl secondResource = pool.newResourceInstance();
		long initialRevision = project.getMutationState().revision();
		long initialPoolRevision = pool.getCoordinationRevision();
		List<Boolean> observedUpdates = new ArrayList<>();
		List<Object> observedObjects = new ArrayList<>();
		List<Long> observedRevisions = new ArrayList<>();
		ObjectEvent.Listener listener = event -> {
			observedUpdates.add(event.isUpdate());
			observedObjects.add(event.getObject());
			observedRevisions.add(event.getPublicationRevision());
		};
		pool.addObjectListener(listener);

		try {
			project.runModelMutation(markApplied -> {
				AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource),
						1.0D, 0L, this, false);
				AssignmentService.getInstance().newAssignments(List.of(task), List.of(secondResource),
						1.0D, 0L, this, false);
				assertEquals(0, observedUpdates.size(), "duplicate participant enlistment stays deferred");
				pool.getObjectEventManager().beginBatch();
				pool.fireUpdateEvent(this, secondResource);
				pool.getObjectEventManager().endBatch(false);
				markApplied.run();
				return true;
			});
		} finally {
			pool.removeObjectListener(listener);
		}

		assertNotNull(task.findAssignment(resource));
		assertNotNull(task.findAssignment(secondResource));
		assertEquals(initialRevision + 1, project.getMutationState().revision());
		assertEquals(2, observedUpdates.size(), "rolled-back facts are replaced by committed-state refreshes");
		assertTrue(observedUpdates.get(0));
		assertTrue(observedUpdates.get(1));
		assertTrue(observedObjects.contains(resource));
		assertTrue(observedObjects.contains(secondResource));
		assertEquals(initialPoolRevision + 1, observedRevisions.get(0));
		assertEquals(initialPoolRevision + 1, observedRevisions.get(1));
	}

	@Test
	void failedSharedPoolReconnectRestoresSourceAssociationAndDiscardsPublication() {
		Project taskProject = createProject();
		Project destinationProject = createProject();
		NormalTask task = createTask(taskProject);
		ResourceImpl source = taskProject.getResourcePool().newResourceInstance();
		ResourceImpl destination = destinationProject.getResourcePool().newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, source, 1.0D, 0L, this, false);
		long totalWork = 8L * 60L * 60L * 1000L;
		long actualWork = 2L * 60L * 60L * 1000L;
		assignment.setWork(totalWork, null);
		assignment.setActualWork(actualWork, null);
		long taskStart = task.getStart();
		long taskFinish = task.getEnd();
		ResourcePool sourcePool = taskProject.getResourcePool();
		ResourcePool destinationPool = destinationProject.getResourcePool();
		long projectRevision = taskProject.getMutationState().revision();
		long sourcePoolRevision = sourcePool.getCoordinationRevision();
		long destinationPoolRevision = destinationPool.getCoordinationRevision();
		List<Long> sourceRevisions = new ArrayList<>();
		List<Long> destinationRevisions = new ArrayList<>();
		ObjectEvent.Listener sourceListener = event -> sourceRevisions.add(event.getPublicationRevision());
		ObjectEvent.Listener destinationListener = event -> destinationRevisions.add(event.getPublicationRevision());
		sourcePool.addObjectListener(sourceListener);
		destinationPool.addObjectListener(destinationListener);
		AssignmentService failingService = new AssignmentService() {
			@Override protected boolean connectForSharedPoolRewire(Assignment candidate) {
				if (candidate.getResource() == destination) return false;
				return super.connectForSharedPoolRewire(candidate);
			}
		};

		try {
			assertThrows(IllegalStateException.class,
				() -> failingService.rewireSharedPoolAssignment(assignment, destination, this));
		} finally {
			sourcePool.removeObjectListener(sourceListener);
			destinationPool.removeObjectListener(destinationListener);
		}

		assertSame(assignment, task.findAssignment(source));
		assertSame(assignment, source.findAssignment(task));
		assertNull(task.findAssignment(destination));
		assertNull(destination.findAssignment(task));
		assertEquals(totalWork, assignment.getWork(null));
		assertEquals(actualWork, assignment.getActualWork(null));
		assertEquals(totalWork - actualWork, assignment.getRemainingWork());
		assertEquals(taskStart, task.getStart());
		assertEquals(taskFinish, task.getEnd());
		assertEquals(projectRevision, taskProject.getMutationState().revision());
		assertEquals(sourcePoolRevision, sourcePool.getCoordinationRevision());
		assertEquals(destinationPoolRevision, destinationPool.getCoordinationRevision());
		assertTrue(sourceRevisions.isEmpty());
		assertTrue(destinationRevisions.isEmpty());
		assertFalse(taskProject.getUndoController().canUndo(),
			() -> "failed reconnect must not create an Undo edit: " + taskProject.getUndoController().getEditNames());
	}

	@Test
	void failedSharedPoolReconnectAfterResourceAttachRestoresStateAndDiscardsPublication() {
		Project taskProject = createProject();
		Project destinationProject = createProject();
		NormalTask task = createTask(taskProject);
		ResourceImpl source = taskProject.getResourcePool().newResourceInstance();
		FailingResource destination = failingResource(destinationProject.getResourcePool(), FailureMode.AFTER_ATTACH);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, source, 1.0D, 0L, this, false);
		assignment.setWork(8L * 60L * 60L * 1000L, null);
		assignment.setActualWork(2L * 60L * 60L * 1000L, null);
		long taskStart = task.getStart();
		long taskFinish = task.getEnd();
		long assignmentWork = assignment.getWork(null);
		long assignmentActualWork = assignment.getActualWork(null);
		TaskSnapshot taskSnapshot = (TaskSnapshot) task.getCurrentSnapshot();
		long projectRevision = taskProject.getMutationState().revision();
		ResourcePool sourcePool = taskProject.getResourcePool();
		ResourcePool destinationPool = destinationProject.getResourcePool();
		long sourcePoolRevision = sourcePool.getCoordinationRevision();
		long destinationPoolRevision = destinationPool.getCoordinationRevision();
		List<ObjectEvent> projectEvents = new ArrayList<>();
		List<ObjectEvent> sourceEvents = new ArrayList<>();
		List<ObjectEvent> destinationEvents = new ArrayList<>();
		taskProject.addObjectListener(projectEvents::add);
		sourcePool.addObjectListener(sourceEvents::add);
		destinationPool.addObjectListener(destinationEvents::add);

		assertThrows(IllegalStateException.class,
			() -> AssignmentService.getInstance().rewireSharedPoolAssignment(assignment, destination, this));

		assertSame(assignment, task.findAssignment(source));
		assertSame(assignment, source.findAssignment(task));
		assertNull(task.findAssignment(destination));
		assertNull(destination.findAssignment(task));
		assertSame(task, assignment.getTask());
		assertSame(source, assignment.getResource());
		assertEquals(taskStart, task.getStart());
		assertEquals(taskFinish, task.getEnd());
		assertEquals(assignmentWork, assignment.getWork(null));
		assertEquals(assignmentActualWork, assignment.getActualWork(null));
		assertSame(taskSnapshot, task.getCurrentSnapshot());
		assertEquals(projectRevision, taskProject.getMutationState().revision());
		assertEquals(sourcePoolRevision, sourcePool.getCoordinationRevision());
		assertEquals(destinationPoolRevision, destinationPool.getCoordinationRevision());
		assertTrue(projectEvents.isEmpty());
		assertTrue(sourceEvents.isEmpty());
		assertTrue(destinationEvents.isEmpty());
		assertFalse(taskProject.getUndoController().canUndo());
		assertNotNull(destination.attemptedAssignment);
	}

	@Test
	void sharedPoolRewireRefreshesBothResourcesWithOnePoolRevision() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl source = project.getResourcePool().newResourceInstance();
		ResourceImpl destination = project.getResourcePool().newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, source, 1.0D, 0L, this, false);
		ResourcePool pool = project.getResourcePool();
		long poolRevision = pool.getCoordinationRevision();
		List<Object> observedObjects = new ArrayList<>();
		List<Long> observedRevisions = new ArrayList<>();
		ObjectEvent.Listener listener = event -> {
			observedObjects.add(event.getObject());
			observedRevisions.add(event.getPublicationRevision());
		};
		pool.addObjectListener(listener);
		try {
			AssignmentService.getInstance().rewireSharedPoolAssignment(assignment, destination, this);
		} finally {
			pool.removeObjectListener(listener);
		}

		assertSame(assignment, task.findAssignment(destination));
		assertSame(assignment, destination.findAssignment(task));
		assertNull(task.findAssignment(source));
		assertNull(source.findAssignment(task));
		assertTrue(observedObjects.contains(source), "source resource views must be invalidated");
		assertTrue(observedObjects.contains(destination), "destination resource views must be invalidated");
		assertFalse(observedRevisions.isEmpty());
		assertTrue(observedRevisions.stream().allMatch(revision -> revision == poolRevision + 1),
			"one shared-pool operation must publish one pool revision");
		assertEquals(poolRevision + 1, pool.getCoordinationRevision());
	}

	@Test
	void newAssignmentsPreservesRequestedDelayAndDoesNotCreateUndoWhenDisabled() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		long delay = 2L * 60L * 60L * 1000L;

		AssignmentService.getInstance().newAssignments(Arrays.asList(task), Arrays.asList(resource),
				1.0D, delay, this, false);

		assertEquals(delay, task.findAssignment(resource).getDelay());
		org.junit.jupiter.api.Assertions.assertFalse(project.getUndoController().canUndo());
	}

	@Test
	void newAssignmentsRejectsTasksFromDifferentProjectsBeforeMutatingEitherProject() {
		Project firstProject = createProject();
		Project secondProject = createProject();
		NormalTask firstTask = createTask(firstProject);
		NormalTask secondTask = createTask(secondProject);
		ResourceImpl resource = firstProject.getResourcePool().newResourceInstance();

		assertThrows(IllegalArgumentException.class, () -> AssignmentService.getInstance().newAssignments(
				Arrays.asList(firstTask, secondTask), Arrays.asList(resource), 1.0D, 0L, this, true));

		assertEquals(0, countAssignmentsForResource(firstTask, resource));
		assertEquals(1, secondTask.getAssignments().size(), "the pre-existing default assignment must remain");
	}

	@Test
	void newAssignmentsBatchesResourcePoolTransaction() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl first = project.getResourcePool().newResourceInstance();
		ResourceImpl second = project.getResourcePool().newResourceInstance();
		int[] transactionEvents = { 0 };
		MultipleTransaction.Listener listener = event -> transactionEvents[0]++;
		project.getResourcePool().addMultipleTransactionListener(listener);

		try {
			AssignmentService.getInstance().newAssignments(Arrays.asList(task), Arrays.asList(first, second),
					1.0D, 0L, this, true);
		} finally {
			project.getResourcePool().removeMultipleTransactionListener(listener);
		}

		assertEquals(2, transactionEvents[0]);
	}

	@Test
	void oneNewAssignmentsCommandRunsOneSchedulingCalculationAcrossEventPublication() {
		Project project = createProject();
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		int before = project.getSchedulingAlgorithm().getCalculationStateCount();

		AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), 1.0D, 0L, this, true);

		assertEquals(3, project.getSchedulingAlgorithm().getCalculationStateCount() - before,
			"one assignment command should publish its facts inside the scheduling transaction");
		project.getUndoController().undo();
		assertNull(task.findAssignment(resource), "the grouped command must retain one-step undo");
	}

	@Test
	void newAssignmentsFailureAfterResourceAttachRestoresModelAndDiscardsPublication() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourcePool pool = project.getResourcePool();
		ResourceImpl originalResource = pool.newResourceInstance();
		Assignment original = AssignmentService.getInstance().newAssignment(task, originalResource, 1.0D, 0L, this, false);
		ResourceImpl firstResource = pool.newResourceInstance();
		FailingResource failingResource = failingResource(pool, FailureMode.AFTER_ATTACH);
		TaskSnapshot originalSnapshot = (TaskSnapshot) task.getCurrentSnapshot();
		List<Assignment> originalSnapshotAssignments = new ArrayList<>();
		for (Object value : originalSnapshot.getAssignments()) originalSnapshotAssignments.add((Assignment) value);
		List<ObjectEvent> projectEvents = new ArrayList<>();
		List<ObjectEvent> poolEvents = new ArrayList<>();
		project.addObjectListener(projectEvents::add);
		pool.addObjectListener(poolEvents::add);
		project.getUndoController().clear();
		long projectRevision = project.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();
		List<Integer> transactionDepth = transactionDepths(project, pool);
		long duration = task.getDuration();
		int schedulingType = task.getSchedulingType();
		boolean effortDriven = task.isEffortDriven();

		assertThrows(IllegalStateException.class, () -> AssignmentService.getInstance().newAssignments(
			List.of(task), List.of(firstResource, failingResource), 1.0D, 0L, this, true));

		assertSame(original, task.findAssignment(originalResource));
		assertSame(original, originalResource.findAssignment(task));
		assertNull(task.findAssignment(firstResource));
		assertNull(firstResource.findAssignment(task));
		assertNull(task.findAssignment(failingResource));
		assertNull(failingResource.findAssignment(task));
		assertNotNull(failingResource.attemptedAssignment);
		assertEquals(1, task.getAssignments().size());
		assertEquals(duration, task.getDuration());
		assertEquals(schedulingType, task.getSchedulingType());
		assertEquals(effortDriven, task.isEffortDriven());
		assertSame(originalSnapshot, task.getCurrentSnapshot());
		List<Assignment> restoredSnapshotAssignments = new ArrayList<>();
		for (Object value : ((TaskSnapshot) task.getCurrentSnapshot()).getAssignments()) restoredSnapshotAssignments.add((Assignment) value);
		assertEquals(originalSnapshotAssignments, restoredSnapshotAssignments);
		assertFalse(project.getUndoController().canUndo());
		assertEquals(projectRevision, project.getMutationState().revision());
		assertEquals(poolRevision, pool.getCoordinationRevision());
		assertEquals(transactionDepth, transactionDepths(project, pool),
			"failed assignment command must release both scheduling transaction boundaries");
		assertTrue(projectEvents.isEmpty());
		assertTrue(poolEvents.isEmpty());
	}

	@Test
	void singleNewAssignmentFailureRestoresTaskSideAttachment() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourcePool pool = project.getResourcePool();
		ResourceImpl originalResource = pool.newResourceInstance();
		Assignment original = AssignmentService.getInstance().newAssignment(task, originalResource, 1.0D, 0L, this, false);
		FailingResource failingResource = failingResource(pool, FailureMode.AFTER_ATTACH);
		List<ObjectEvent> projectEvents = new ArrayList<>();
		List<ObjectEvent> poolEvents = new ArrayList<>();
		project.addObjectListener(projectEvents::add);
		pool.addObjectListener(poolEvents::add);
		project.getUndoController().clear();
		long projectRevision = project.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();

		assertThrows(IllegalStateException.class, () -> AssignmentService.getInstance().newAssignment(
			task, failingResource, 1.0D, 0L, this, true));

		assertSame(original, task.findAssignment(originalResource));
		assertSame(original, originalResource.findAssignment(task));
		assertNull(task.findAssignment(failingResource));
		assertNull(failingResource.findAssignment(task));
		assertNotNull(failingResource.attemptedAssignment);
		assertFalse(project.getUndoController().canUndo());
		assertEquals(projectRevision, project.getMutationState().revision());
		assertEquals(poolRevision, pool.getCoordinationRevision());
		assertTrue(projectEvents.isEmpty());
		assertTrue(poolEvents.isEmpty());
	}

	@Test
	void connectFailureRestoresTaskSideAttachment() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourcePool pool = project.getResourcePool();
		FailingResource failingResource = failingResource(pool, FailureMode.AFTER_ATTACH);
		Assignment assignment = Assignment.getInstance(task, failingResource, 1.0D, 0L);
		List<ObjectEvent> projectEvents = new ArrayList<>();
		List<ObjectEvent> poolEvents = new ArrayList<>();
		project.addObjectListener(projectEvents::add);
		pool.addObjectListener(poolEvents::add);
		project.getUndoController().clear();
		long projectRevision = project.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();

		assertThrows(IllegalStateException.class, () -> AssignmentService.getInstance().connect(
			assignment, this, new NodeUndoInfo(true)));

		assertNull(task.findAssignment(failingResource));
		assertNull(failingResource.findAssignment(task));
		assertNotNull(failingResource.attemptedAssignment);
		assertFalse(project.getUndoController().canUndo());
		assertEquals(projectRevision, project.getMutationState().revision());
		assertEquals(poolRevision, pool.getCoordinationRevision());
		assertTrue(projectEvents.isEmpty());
		assertTrue(poolEvents.isEmpty());
	}

	@Test
	void singleRemoveFailureAfterResourceDetachRestoresBothLinks() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourcePool pool = project.getResourcePool();
		FailingResource resource = failingResource(pool, FailureMode.AFTER_REMOVE);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this, false);
		List<ObjectEvent> projectEvents = new ArrayList<>();
		List<ObjectEvent> poolEvents = new ArrayList<>();
		project.addObjectListener(projectEvents::add);
		pool.addObjectListener(poolEvents::add);
		project.getUndoController().clear();
		long projectRevision = project.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();

		assertThrows(IllegalStateException.class, () -> AssignmentService.getInstance().remove(
			assignment, true, this, new NodeUndoInfo(true)));

		assertSame(assignment, task.findAssignment(resource));
		assertSame(assignment, resource.findAssignment(task));
		assertFalse(project.getUndoController().canUndo());
		assertEquals(projectRevision, project.getMutationState().revision());
		assertEquals(poolRevision, pool.getCoordinationRevision());
		assertTrue(projectEvents.isEmpty());
		assertTrue(poolEvents.isEmpty());
	}

	@Test
	void replaceAssignmentWithActualWorkRetainsSourceAndTransfersRemainingWork() {
		Project project = createProject();
		NormalTask task = createTask(project);
		long day = CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(2L * day);
		ResourceImpl original = project.getResourcePool().newResourceInstance();
		ResourceImpl replacement = project.getResourcePool().newResourceInstance();
		Assignment source = AssignmentService.getInstance().newAssignment(task, original, 1.0D, 0L, this);
		long originalWork = source.getWork(null);
		source.setActualWork(originalWork / 2L, null);
		long actualWork = source.getActualWork(null);
		long remainingWork = source.getRemainingWork();

		List<Assignment> replacements = AssignmentService.getInstance().replaceAssignment(source,
				List.of(replacement), this, true);
		// The desktop route schedules a recalculation after the assignment
		// mutation; verify the actual/remaining split survives that same pass.
		project.recalculate();

		assertEquals(1, replacements.size());
		Assignment replacementAssignment = replacements.get(0);
		assertSame(source, task.findAssignment(original), "actuals must remain with the original resource");
		assertEquals(actualWork, source.getActualWork(null));
		assertEquals(0L, source.getRemainingWork(), "the original resource must no longer own remaining work");
		assertSame(replacementAssignment, task.findAssignment(replacement));
		assertEquals(remainingWork, replacementAssignment.getRemainingWork(),
				"the replacement must receive the original remaining work");

		project.getUndoController().undo();
		assertSame(source, task.findAssignment(original));
		assertEquals(actualWork, source.getActualWork(null));
		assertEquals(remainingWork, source.getRemainingWork());
		project.getUndoController().redo();
		Assignment redoneReplacement = task.findAssignment(replacement);
		assertSame(replacementAssignment, redoneReplacement);
		assertEquals(actualWork, source.getActualWork(null));
		assertEquals(0L, source.getRemainingWork());
		assertEquals(remainingWork, redoneReplacement.getRemainingWork());

	}

	@Test
	void replaceAssignmentFixedDuration16hWith2hActualKeepsFiniteUnits() {
		// Reproduces issue #2212 scenario 1:
		// Fixed duration 16h, work-driven off. Both resources 100% units.
		// Original has 2h actual work, replaced with available resource.
		// Original's 2h actual remains but Units = Infinity (bug), new resource remaining work = 15h (107.14%).
		Project project = createProject();
		NormalTask task = createTask(project);
		long hour = 3600000L;
		task.setDuration(16L * hour); // 16 hours fixed duration
		task.setSchedulingType(com.microproject.schedule.SchedulingType.Kind.FIXED_DURATION);
		task.setEffortDriven(false); // work-driven off

		ResourceImpl original = project.getResourcePool().newResourceInstance();
		ResourceImpl other = project.getResourcePool().newResourceInstance();
		ResourceImpl replacement = project.getResourcePool().newResourceInstance();

		// Create TWO assignments: original (16h) and other (16h)
		Assignment source = AssignmentService.getInstance().newAssignment(task, original, 1.0D, 0L, this);
		Assignment otherAssignment = AssignmentService.getInstance().newAssignment(task, other, 1.0D, 0L, this);
		long originalWork = source.getWork(null);
		assertEquals(16L * hour, originalWork, "initial work should match 16h duration at 100% units");

		// Set 2h actual work on original
		source.setActualWork(2L * hour, null);
		long actualWork = source.getActualWork(null);
		long remainingWork = source.getRemainingWork();
		assertEquals(2L * hour, actualWork);
		assertEquals(14L * hour, remainingWork, "remaining work should be 14h");
		assertEquals(1.0D, source.getUnits(), 0.001, "initial units should be 100%");

		// Replace original assignment
		List<Assignment> replacements = AssignmentService.getInstance().replaceAssignment(source,
				List.of(replacement), this, true);
		project.recalculate();

		assertEquals(1, replacements.size());
		Assignment replacementAssignment = replacements.get(0);

		// DEBUG: Print units values
		// System.out.println("DEBUG: Source units after replace: " + source.getUnits());
		// System.out.println("DEBUG: Source units isInfinite: " + Double.isInfinite(source.getUnits()));
		// System.out.println("DEBUG: Source actual work: " + source.getActualWork(null));
		// System.out.println("DEBUG: Source remaining work: " + source.getRemainingWork());
		// System.out.println("DEBUG: Replacement units: " + replacementAssignment.getUnits());
		// System.out.println("DEBUG: Replacement remaining work: " + replacementAssignment.getRemainingWork());
		// System.out.println("DEBUG: Other assignment units: " + otherAssignment.getUnits());
		// System.out.println("DEBUG: Other assignment remaining work: " + otherAssignment.getRemainingWork());

		// Source should keep actual work, have 0 remaining work, and FINITE units
		assertSame(source, task.findAssignment(original));
		assertEquals(actualWork, source.getActualWork(null), "source actual work should be preserved");
		assertEquals(0L, source.getRemainingWork(), "source should have no remaining work");
		assertTrue(Double.isFinite(source.getUnits()), "source units must not become Infinity (bug #2212)");
		assertEquals(1.0D, source.getUnits(), 0.001, "source units should remain 100%");

		// Replacement should get the remaining work (14h), not 15h (107.14%)
		assertSame(replacementAssignment, task.findAssignment(replacement));
		assertEquals(remainingWork, replacementAssignment.getRemainingWork(),
				"replacement should receive the original remaining work (14h), not 15h");
		assertEquals(1.0D, replacementAssignment.getUnits(), 0.001, "replacement units should be 100%");

		// Other assignment should be unchanged
		assertSame(otherAssignment, task.findAssignment(other));
		assertEquals(16L * hour, otherAssignment.getWork(null), "other assignment work should be unchanged");
		assertEquals(1.0D, otherAssignment.getUnits(), 0.001, "other assignment units should be unchanged");

		// Verify Undo/Redo
		project.getUndoController().undo();
		assertSame(source, task.findAssignment(original));
		assertEquals(actualWork, source.getActualWork(null));
		assertEquals(remainingWork, source.getRemainingWork());
		assertEquals(1.0D, source.getUnits(), 0.001, "source units should be 100% after undo");

		project.getUndoController().redo();
		Assignment redoneReplacement = task.findAssignment(replacement);
		assertSame(replacementAssignment, redoneReplacement);
		assertEquals(actualWork, source.getActualWork(null));
		assertEquals(0L, source.getRemainingWork());
		assertEquals(remainingWork, redoneReplacement.getRemainingWork());
		assertTrue(Double.isFinite(source.getUnits()), "source units must not become Infinity after redo");
		assertEquals(1.0D, source.getUnits(), 0.001, "source units should remain 100% after redo");
	}

	@Test
	void replaceAssignmentFixedUnits6hWith24hPeerKeepsCorrectWork() {
		// Reproduces issue #2212 scenario 2:
		// Fixed units, not started, effort-driven off.
		// 6h planned resource replaced with available resource while keeping 24h resource.
		// Bug: new resource becomes 24h instead of 6h.
		Project project = createProject();
		NormalTask task = createTask(project);
		long hour = 3600000L;
		task.setSchedulingType(com.microproject.schedule.SchedulingType.Kind.FIXED_UNITS);
		task.setEffortDriven(false); // work-driven off

		ResourceImpl original = project.getResourcePool().newResourceInstance();
		ResourceImpl other = project.getResourcePool().newResourceInstance();
		ResourceImpl replacement = project.getResourcePool().newResourceInstance();

		// Create TWO assignments: original (6h) and other (24h)
		Assignment source = AssignmentService.getInstance().newAssignment(task, original, 1.0D, 0L, this);
		source.setWork(6L * hour, null); // 6h work

		Assignment otherAssignment = AssignmentService.getInstance().newAssignment(task, other, 1.0D, 0L, this);
		otherAssignment.setWork(24L * hour, null); // 24h work

		assertEquals(6L * hour, source.getWork(null), "original work should be 6h");
		assertEquals(24L * hour, otherAssignment.getWork(null), "other work should be 24h");
		assertEquals(1.0D, source.getUnits(), 0.001, "original units should be 100%");
		assertEquals(1.0D, otherAssignment.getUnits(), 0.001, "other units should be 100%");

		// Replace original assignment (6h) with replacement
		List<Assignment> replacements = AssignmentService.getInstance().replaceAssignment(source,
				List.of(replacement), this, true);
		project.recalculate();

		assertEquals(1, replacements.size());
		Assignment replacementAssignment = replacements.get(0);

		// DEBUG: Print values
		// System.out.println("DEBUG2: Source work after replace: " + source.getWork(null));
		// System.out.println("DEBUG2: Source units after replace: " + source.getUnits());
		// System.out.println("DEBUG2: Replacement work: " + replacementAssignment.getWork(null));
		// System.out.println("DEBUG2: Replacement units: " + replacementAssignment.getUnits());
		// System.out.println("DEBUG2: Other work: " + otherAssignment.getWork(null));
		// System.out.println("DEBUG2: Other units: " + otherAssignment.getUnits());

		// Source should be removed (no actual work)
		assertNull(task.findAssignment(original), "original assignment should be removed");

		// Replacement should get 6h work (original's work), not 24h
		assertSame(replacementAssignment, task.findAssignment(replacement));
		assertEquals(6L * hour, replacementAssignment.getWork(null),
				"replacement should receive the original work (6h), not 24h");
		assertEquals(1.0D, replacementAssignment.getUnits(), 0.001, "replacement units should be 100%");

		// Other assignment should be unchanged
		assertSame(otherAssignment, task.findAssignment(other));
		assertEquals(24L * hour, otherAssignment.getWork(null), "other assignment work should be unchanged");
		assertEquals(1.0D, otherAssignment.getUnits(), 0.001, "other assignment units should be unchanged");

		// Verify Undo/Redo
		project.getUndoController().undo();
		assertSame(source, task.findAssignment(original));
		assertEquals(6L * hour, source.getWork(null));
		assertEquals(1.0D, source.getUnits(), 0.001);

		project.getUndoController().redo();
		Assignment redoneReplacement = task.findAssignment(replacement);
		assertSame(replacementAssignment, redoneReplacement);
		assertNull(task.findAssignment(original));
		assertEquals(6L * hour, redoneReplacement.getWork(null));
		assertEquals(1.0D, redoneReplacement.getUnits(), 0.001);
	}

	@Test
	void replaceAssignmentWithoutActualWorkRemovesSource() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl original = project.getResourcePool().newResourceInstance();
		ResourceImpl replacement = project.getResourcePool().newResourceInstance();
		Assignment source = AssignmentService.getInstance().newAssignment(task, original, 1.0D, 0L, this);

		List<Assignment> replacements = AssignmentService.getInstance().replaceAssignment(source,
				List.of(replacement), this, true);

		assertEquals(1, replacements.size());
		assertNull(task.findAssignment(original));
		assertSame(replacements.get(0), task.findAssignment(replacement));
	}

	@Test
	void replaceAssignmentFailureAfterSourceRemovalRestoresLinksDetailsUndoAndEvents() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl original = project.getResourcePool().newResourceInstance();
		Assignment source = AssignmentService.getInstance().newAssignment(task, original, 1.0D, 0L, this, false);
		long sourceWork = source.getWork(null);
		FailingResource replacement = failingResource(project.getResourcePool(), FailureMode.BEFORE_ATTACH);
		List<ObjectEvent> projectEvents = new ArrayList<>();
		List<ObjectEvent> poolEvents = new ArrayList<>();
		project.addObjectListener(event -> { if (event.isCreate() || event.isDelete()) projectEvents.add(event); });
		project.getResourcePool().addObjectListener(event -> {
			if (event.isCreate() || event.isDelete()) poolEvents.add(event);
		});

		assertThrows(IllegalStateException.class, () -> AssignmentService.getInstance().replaceAssignment(source,
				List.of(replacement), this, true));

		assertSame(source, task.findAssignment(original));
		assertSame(source, original.findAssignment(task));
		assertNull(task.findAssignment(replacement));
		assertNull(replacement.findAssignment(task));
		assertEquals(sourceWork, source.getWork(null));
		assertFalse(project.getUndoController().canUndo());
		assertTrue(projectEvents.isEmpty());
		assertTrue(poolEvents.isEmpty());
	}

	@Test
	void replaceAssignmentFailureAfterFirstReplacementRestoresActualWorkAndDiscardsEvents() {
		Project project = createProject();
		NormalTask task = createTask(project);
		long day = CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(2L * day);
		ResourceImpl original = project.getResourcePool().newResourceInstance();
		Assignment source = AssignmentService.getInstance().newAssignment(task, original, 1.0D, 0L, this, false);
		source.setActualWork(source.getWork(null) / 2L, null);
		long sourceWork = source.getWork(null);
		long sourceActualWork = source.getActualWork(null);
		long taskDuration = task.getDuration();
		ResourceImpl firstReplacement = project.getResourcePool().newResourceInstance();
		FailingResource secondReplacement = failingResource(project.getResourcePool(), FailureMode.AFTER_ATTACH);
		List<ObjectEvent> projectEvents = new ArrayList<>();
		List<ObjectEvent> poolEvents = new ArrayList<>();
		project.addObjectListener(event -> { if (event.isCreate() || event.isDelete()) projectEvents.add(event); });
		project.getResourcePool().addObjectListener(event -> {
			if (event.isCreate() || event.isDelete()) poolEvents.add(event);
		});

		assertThrows(IllegalStateException.class, () -> AssignmentService.getInstance().replaceAssignment(source,
				List.of(firstReplacement, secondReplacement), this, true));

		assertSame(source, task.findAssignment(original));
		assertSame(source, original.findAssignment(task));
		assertNull(task.findAssignment(firstReplacement));
		assertNull(firstReplacement.findAssignment(task));
		assertNull(task.findAssignment(secondReplacement));
		assertNull(secondReplacement.findAssignment(task));
		assertNotNull(secondReplacement.attemptedAssignment);
		assertEquals(sourceWork, source.getWork(null));
		assertEquals(sourceActualWork, source.getActualWork(null));
		assertEquals(taskDuration, task.getDuration());
		assertFalse(project.getUndoController().canUndo());
		assertTrue(projectEvents.isEmpty());
		assertTrue(poolEvents.isEmpty());
	}

	private FailingResource failingResource(ResourcePool pool, FailureMode failureMode) {
		FailingResource resource = new FailingResource(new EnterpriseResource(pool), failureMode);
		pool.addAndInitializeId(resource);
		return resource;
	}

	private enum FailureMode { BEFORE_ATTACH, AFTER_ATTACH, AFTER_REMOVE }

	private static final class FailingResource extends ResourceImpl {
		private final FailureMode failureMode;
		private boolean failed;
		private Assignment attemptedAssignment;

		private FailingResource(EnterpriseResource delegate, FailureMode failureMode) {
			super(delegate);
			this.failureMode = failureMode;
		}

		@Override
		public void addAssignment(Assignment assignment) {
			if (!failed && (failureMode == FailureMode.BEFORE_ATTACH || failureMode == FailureMode.AFTER_ATTACH)) {
				failed = true;
				attemptedAssignment = assignment;
				if (failureMode == FailureMode.BEFORE_ATTACH)
					throw new IllegalStateException("Injected failure before resource attach");
				super.addAssignment(assignment);
				if (failureMode == FailureMode.AFTER_ATTACH)
					throw new IllegalStateException("Injected failure after resource attach");
			}
			super.addAssignment(assignment);
		}

		@Override
		public void removeAssignment(Assignment assignment) {
			super.removeAssignment(assignment);
			if (!failed && failureMode == FailureMode.AFTER_REMOVE) {
				failed = true;
				throw new IllegalStateException("Injected failure after resource detach");
			}
		}
	}

	@Test
	void replaceAssignmentLeavesSourceUntouchedWhenTaskBecomesReadOnly() {
		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl original = project.getResourcePool().newResourceInstance();
		ResourceImpl replacement = project.getResourcePool().newResourceInstance();
		Assignment source = AssignmentService.getInstance().newAssignment(task, original, 1.0D, 0L, this);
		project.setReadOnly(true);

		List<Assignment> replacements = AssignmentService.getInstance().replaceAssignment(source,
				List.of(replacement), this, true);

		assertEquals(0, replacements.size());
		assertSame(source, task.findAssignment(original));
		assertNull(task.findAssignment(replacement));
	}

	@Test
	void deletingLastAssignmentPreservesProgressAcrossUndoAndRedo() {
		Project project = createProject();
		NormalTask task = createTask(project);
		long day = 8 * 3_600_000L;
		task.setRawDuration(day);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		AssignmentService service = AssignmentService.getInstance();
		service.newAssignments(List.of(task), List.of(resource), 1d, 0L, this, true);
		task.setPercentComplete(0.25d);
		assertEquals(day, task.getWork(null));
		assertEquals(0.25d, task.getPercentComplete(), 1e-9);
		service.remove(task.findAssignment(resource), this, true);
		for (int step = 0; step < 6; step++) {
			if (step % 2 == 0) assertNull(task.findAssignment(resource));
			else assertNotNull(task.findAssignment(resource));
			assertEquals(day, task.getWork(null), "step " + step);
			assertEquals(0.25d, task.getPercentComplete(), 1e-9, "step " + step);
			if (step % 2 == 0) project.getUndoController().undo();
			else if (step < 5) project.getUndoController().redo();
		}
	}

	private Project createProject() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		return project;
	}

	private NormalTask createTask(Project project) {
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		return task;
	}

	private int countAssignmentsForResource(NormalTask task, ResourceImpl resource) {
		int count = 0;
		for (Iterator<?> iterator = task.getAssignments().iterator(); iterator.hasNext();) {
			Assignment assignment = (Assignment) iterator.next();
			if (resource.equals(assignment.getResource())) {
				count++;
			}
		}
		return count;
	}

	/** The project and pool each keep their own transaction depth (#1889). */
	private static List<Integer> transactionDepths(Project project, ResourcePool pool) {
		return List.of(project.getMultipleTransactionManager().getDepth(), pool.getMultipleTransactionDepth());
	}
}
