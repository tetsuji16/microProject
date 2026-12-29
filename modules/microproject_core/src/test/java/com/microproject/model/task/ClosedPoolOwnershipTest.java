/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.microproject.job.JobQueue;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.session.SessionFactory;
import com.microproject.undo.DataFactoryUndoController;

class ClosedPoolOwnershipTest {
    @TempDir Path folder;

    private Project attach(ProjectFactory factory, ResourcePool pool, String name, DataFactoryUndoController undo) throws Exception {
        var project = Project.createProject(pool, undo);
        project.initialize(false, false);
        project.setName(name);
        project.setLocal(true);
        project.setFileName(Files.writeString(folder.resolve(name + ".pod"), "saved project data").toString());
        project.setGroupDirty(false);
        assertTrue(factory.addProject(project, false, false));
        return project;
    }

    private static void close(ProjectFactory factory, Project project) throws Exception {
        factory.removeProject(project, true, false, false);
        long deadline = System.nanoTime() + 15_000_000_000L;
        while (factory.hasPendingClose(project) && System.nanoTime() < deadline) Thread.sleep(10);
        assertFalse(factory.hasPendingClose(project));
        assertNull(factory.findFromId(project.getUniqueId()));
    }

    @Test
    void acceptedFinalCloseRetiresOnlyUnownedPoolAndPreservesOtherSharedOwners() throws Exception {
        var factory = ProjectFactory.createInstance();
        var poolFactory = ResourcePoolFactory.getInstance();
        List<ResourcePool> previousPools = new ArrayList<>(poolFactory.getResourcePools());
        var globalField = ResourcePool.class.getDeclaredField("globalPool");
        globalField.setAccessible(true);
        Object previousGlobal = globalField.get(null);
        var previousQueue = SessionFactory.getInstance().getJobQueue();
        SessionFactory.getInstance().setJobQueue(new JobQueue("close-pool-test", false));
        try {
            var otherPool = ResourcePool.createRourcePool("other", new DataFactoryUndoController());
            var other = attach(factory, otherPool, "other-owner", otherPool.getUndoController());
            otherPool.newResourceInstance().setName("Other resource");
            var shared = ResourcePool.createRourcePool("shared", new DataFactoryUndoController());
            var first = attach(factory, shared, "first", shared.getUndoController());
            var second = attach(factory, shared, "second", new DataFactoryUndoController());
            var resource = shared.newResourceInstance();
            resource.setName("Shared resource");
            var task = second.createScriptedTask();
            task.setName("Keep scheduled work");
            var assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this);
            second.recalculate();
            long finish = task.getEnd();
            second.setGroupDirty(false);
            assertEquals(List.of(first, second), shared.getProjects());
            assertSame(resource, ResourcePool.findResource("Shared resource"));

            close(factory, first);
            assertEquals(List.of(second), shared.getProjects());
            assertTrue(poolFactory.getResourcePools().stream().anyMatch(p -> p == shared));
            assertSame(resource, ResourcePool.findResource("Shared resource"));
            assertSame(second, factory.findFromId(second.getUniqueId()));
            assertSame(resource, assignment.getResource());
            assertTrue(resource.getAssignments().contains(assignment));
            assertEquals(finish, task.getEnd());
            var undo = second.getUndoController();
            assertTrue(undo.canUndo(), "live surviving owner's history is available");
            undo.undo();
            assertFalse(resource.getAssignments().contains(assignment));
            undo.redo();
            assertTrue(resource.getAssignments().contains(assignment));
            assertSame(resource, assignment.getResource());
            second.setGroupDirty(false);

            close(factory, second);
            assertTrue(shared.getProjects().isEmpty());
            assertFalse(poolFactory.getResourcePools().stream().anyMatch(p -> p == shared));
            assertTrue(poolFactory.getResourcePools().stream().anyMatch(p -> p == otherPool));
            assertSame(otherPool.getResourceList().getLast(), ResourcePool.findResource("Other resource"));
            assertNull(ResourcePool.findResource("Shared resource"));
            assertSame(other, factory.findFromId(other.getUniqueId()));

            close(factory, other);
            assertTrue(otherPool.getProjects().isEmpty());
            assertFalse(poolFactory.getResourcePools().stream().anyMatch(p -> p == otherPool));
            assertNotSame(otherPool, globalField.get(null));
            assertNull(ResourcePool.findResource("Other resource"));
        } finally {
            // Restore fixture-only process globals; production close must not clear unrelated owner pools.
            poolFactory.getResourcePools().clear();
            poolFactory.getResourcePools().addAll(previousPools);
            globalField.set(null, previousGlobal);
            SessionFactory.getInstance().setJobQueue(previousQueue);
        }
    }

	@Test
	void acceptedCloseKeepsExplicitPoolReservationFixedDuringSurvivorLeveling() throws Exception {
		var factory = ProjectFactory.createInstance();
		var poolFactory = ResourcePoolFactory.getInstance();
		List<ResourcePool> previousPools = new ArrayList<>(poolFactory.getResourcePools());
		var globalField = ResourcePool.class.getDeclaredField("globalPool");
		globalField.setAccessible(true);
		Object previousGlobal = globalField.get(null);
		var previousQueue = SessionFactory.getInstance().getJobQueue();
		SessionFactory.getInstance().setJobQueue(new JobQueue("leveling-closed-reservation-test", false));
		try {
			var explicitPool = ResourcePool.createRourcePool("saved-leveling-pool", new DataFactoryUndoController());
			Project poolOwner = attach(factory, explicitPool, "saved-pool-owner", explicitPool.getUndoController());
			Project closing = attach(factory, ResourcePool.createRourcePool("closing", new DataFactoryUndoController()),
				"closing-sharer", new DataFactoryUndoController());
			Project survivor = attach(factory, ResourcePool.createRourcePool("survivor", new DataFactoryUndoController()),
				"live-sharer", new DataFactoryUndoController());
			var poolResource = explicitPool.newResourceInstance();
			poolResource.setName("Shared engineer");
			explicitPool.setResourceUniqueId(poolResource, 8101L);
			var closingResource = closing.getResourcePool().newResourceInstance();
			closingResource.setName("Shared engineer");
			closing.getResourcePool().setResourceUniqueId(closingResource, 8101L);
			var survivorResource = survivor.getResourcePool().newResourceInstance();
			survivorResource.setName("Shared engineer");
			survivor.getResourcePool().setResourceUniqueId(survivorResource, 8101L);
			var closedTask = closing.createScriptedTask();
			closedTask.setName("Saved booking");
			closedTask.setPriority(100);
			var liveTask = survivor.createScriptedTask();
			liveTask.setName("Open work");
			liveTask.setPriority(900);
			var closedBooking = AssignmentService.getInstance().newAssignment(closedTask, closingResource, 1D, 0L, this);
			var liveAssignment = AssignmentService.getInstance().newAssignment(liveTask, survivorResource, 1D, 0L, this);
			SharedResourcePoolService.getInstance().share(closing, poolOwner,
				SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
			SharedResourcePoolService.getInstance().share(survivor, poolOwner,
				SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
			assertSame(poolResource, closedBooking.getResource());
			assertSame(poolResource, liveAssignment.getResource());
			long bookingStart = closedBooking.getStart(), bookingEnd = closedBooking.getEnd();
			closing.setGroupDirty(false);
			survivor.setGroupDirty(false);
			poolOwner.setGroupDirty(false);
			byte[] closingFile = Files.readAllBytes(Path.of(closing.getFileName()));
			var service = new ResourceLevelingService();
			var oldPlan = service.preview(survivor, List.of(poolResource), ResourceLevelingService.Options.defaults());
			close(factory, closing);
			assertNull(closing.getSchedulingAlgorithm());
			assertThrows(IllegalStateException.class, oldPlan::apply);
			long revision = closing.getMutationState().revision();
			long taskStart = closedTask.getStart(), taskEnd = closedTask.getEnd(), delay = closedTask.getLevelingDelay();

			var plan = service.preview(survivor, List.of(poolResource), ResourceLevelingService.Options.defaults());
			assertTrue(plan.isComplete());
			assertEquals(List.of(liveTask), plan.changes().stream().map(ResourceLevelingService.Change::task).toList());
			assertTrue(plan.changes().getFirst().projectedStart() >= bookingEnd);
			var undo = survivor.getUndoController();
			undo.clear();
			plan.apply(undo.getEditSupport());
			assertTrue(liveAssignment.getStart() >= bookingEnd);
			assertTrue(poolResource.getAssignments().contains(closedBooking));
			assertEquals(bookingStart, closedBooking.getStart());
			assertEquals(bookingEnd, closedBooking.getEnd());
			assertEquals(taskStart, closedTask.getStart());
			assertEquals(taskEnd, closedTask.getEnd());
			assertEquals(delay, closedTask.getLevelingDelay());
			assertFalse(closing.isDirty());
			assertEquals(revision, closing.getMutationState().revision());
			assertArrayEquals(closingFile, Files.readAllBytes(Path.of(closing.getFileName())));
			assertTrue(undo.canUndo());
			undo.undo();
			assertEquals(0L, liveTask.getLevelingDelay());
			undo.redo();
			assertTrue(liveTask.getLevelingDelay() > 0L);
			assertEquals(bookingStart, closedBooking.getStart());
			assertEquals(bookingEnd, closedBooking.getEnd());
		} finally {
			poolFactory.getResourcePools().clear();
			poolFactory.getResourcePools().addAll(previousPools);
			globalField.set(null, previousGlobal);
			SessionFactory.getInstance().setJobQueue(previousQueue);
		}
	}
}
