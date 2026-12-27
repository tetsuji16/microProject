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
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.BookingType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.undo.DataFactoryUndoController;

class CcpmClearAfterReloadTest {
	private record Work(long resourceId, long taskStart, long taskEnd, long taskDelay,
		long assignmentStart, long assignmentEnd, long assignmentDelay) { }

	@Test
	void clearRestoresBothTasksAndAssignmentsAfterReload(@TempDir Path directory) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Shared", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Shared engineer");
		project.initialize(false, false);
		long monday = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		long tuesday = Instant.parse("2030-06-04T08:00:00Z").toEpochMilli();
		project.setStart(monday);
		project.setStartConstraint(monday);
		var resource = pool.newResourceInstance();
		resource.setName("Engineer");
		// Temporary negative IDs can be reassigned on the first native save.
		resource.setUniqueId(101L);
		resource.setBookingTypeKind(BookingType.Kind.COMMITTED);
		long taskId = 201L;
		for (String name : List.of("Design", "Review")) {
			var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setUniqueId(taskId++);
			task.setName(name);
			task.getCurrentSchedule().setStart(monday);
			task.setDuration(8L * 60 * 60 * 1000);
			AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		}
		project.recalculate();
		var original = schedule(project);
		assertEquals(2, original.size());
		assertTrue(original.values().stream().allMatch(work -> work.taskStart() == monday && work.assignmentStart() == monday));

		var service = new CriticalChainService();
		service.settings(project).setEnabled(true);
		service.settings(project).setLevelAssignments(false);
		service.apply(project, List.of(resource));
		var applied = schedule(project);
		assertEquals(List.of(monday, tuesday), applied.values().stream().map(Work::taskStart).sorted().toList());
		assertTrue(applied.values().stream().allMatch(work -> work.assignmentStart() == work.taskStart()));

		Path file = directory.resolve("applied.mpo");
		try (var output = Files.newOutputStream(file)) {
			assertTrue(new MpoFileImporter().saveProject(project, output));
		}
		Project reopened;
		try (var input = Files.newInputStream(file)) {
			reopened = new MpoFileImporter().loadProject(input);
		}
		var restored = new CriticalChainService();
		assertNotNull(restored.findBaseline(reopened));
		assertEquals(applied, schedule(reopened));
		restored.clear(reopened);
		assertNull(restored.findBaseline(reopened));
		assertEquals(original, schedule(reopened));
	}

	private static Map<Long, Work> schedule(Project project) {
		Map<Long, Work> result = new HashMap<>();
		for (var item : project.getTaskList()) {
			NormalTask task = (NormalTask) item;
			assertEquals(1, task.getAssignments().size());
			Assignment assignment = (Assignment) task.getAssignments().iterator().next();
			result.put(task.getUniqueId(), new Work(assignment.getResource().getUniqueId(),
				task.getStart(), task.getEnd(), task.getLevelingDelay(),
				assignment.getStart(), assignment.getEnd(), assignment.getLevelingDelay()));
		}
		return result;
	}
}
