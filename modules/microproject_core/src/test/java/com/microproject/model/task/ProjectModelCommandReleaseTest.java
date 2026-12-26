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

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #946: a failed command must not leave the process-wide mutation coordinator held. */
class ProjectModelCommandReleaseTest {
	@Test
	void releasesCoordinatorWhenChangedResultCallbackFails() throws Exception {
		Project project = newProject();
		IllegalStateException failure = new IllegalStateException("changedResult");
		IllegalStateException thrown = assertThrows(IllegalStateException.class,
			() -> project.runModelCommand(markApplied -> Boolean.TRUE, result -> { throw failure; }, result -> result));
		assertSame(failure, thrown);
		assertCoordinatorReleased(project);
		assertEventsStillPublish(project);
	}

	@Test
	void releasesCoordinatorAndAnnouncesNothingWhenResultCallbackFails() throws Exception {
		Project project = newProject();
		AtomicInteger scheduleEvents = new AtomicInteger();
		project.addScheduleListener(event -> scheduleEvents.incrementAndGet());
		IllegalStateException failure = new IllegalStateException("resultWhenEventsWereEmitted");
		long revision = project.getMutationState().revision();
		assertThrows(IllegalStateException.class, () -> project.runModelCommand(markApplied -> {
			markApplied.run();
			project.fireScheduleChanged(project, ScheduleEvent.SCHEDULE);
			return Boolean.TRUE;
		}, Boolean.TRUE::equals, result -> { throw failure; }));
		assertEquals(0, scheduleEvents.get(), "a failed command is taken back and announces nothing (#410)");
		assertEquals(revision, project.getMutationState().revision());
		assertCoordinatorReleased(project);
		assertEventsStillPublish(project);
	}

	@Test
	void rejectsClosedScopeBeforeDetachingPendingEvents() {
		Project project = newProject();
		AtomicInteger scheduleEvents = new AtomicInteger();
		project.addScheduleListener(event -> scheduleEvents.incrementAndGet());
		project.beginEventBatch();
		project.fireScheduleChanged(project, ScheduleEvent.SCHEDULE);
		ProjectMutationState.Scope closed = project.getMutationState().begin();
		closed.close();

		assertThrows(IllegalStateException.class, () -> project.commitEventBatch(closed, true));
		assertTrue(project.pendingEventCount() > 0, "failed commit validation must preserve deferred facts");
		long revision = project.getMutationState().revision();
		try (ProjectMutationState.Scope mutation = project.getMutationState().begin()) {
			Project.PendingEventBatch pending = project.commitEventBatch(mutation, true);
			project.publishEventBatch(pending);
		}
		assertTrue(scheduleEvents.get() > 0, "the preserved facts must still reach observers");
		assertEquals(revision + 1, project.getMutationState().revision());
	}

	private static Project newProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("release", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static void assertCoordinatorReleased(Project project) throws Exception {
		assertFalse(project.getMutationState().isHeldByCurrentThread());
		ExecutorService other = Executors.newSingleThreadExecutor();
		try {
			assertEquals(Boolean.TRUE, other.submit(() -> ProjectMutationState.coordinated(() -> Boolean.TRUE))
				.get(5, TimeUnit.SECONDS), "another thread must acquire the coordinator");
		} finally {
			other.shutdownNow();
		}
	}

	private static void assertEventsStillPublish(Project project) {
		AtomicInteger scheduleEvents = new AtomicInteger();
		project.addScheduleListener(event -> scheduleEvents.incrementAndGet());
		assertTrue(project.runModelMutation(markApplied -> {
			markApplied.run();
			project.fireScheduleChanged(project, ScheduleEvent.SCHEDULE);
			return true;
		}));
		assertTrue(scheduleEvents.get() > 0, "the event batch must be closed so later commands publish");
	}
}
