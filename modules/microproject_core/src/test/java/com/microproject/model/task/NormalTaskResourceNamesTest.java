/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.SchedulingType;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;

class NormalTaskResourceNamesTest {
	@Test
	void typingAnUnregisteredResourceNameCreatesAndAssignsOneLocalWorkResource() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("resource-name-entry", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();

		task.setResourceNames("Aiko");

		assertEquals(1, pool.getResourceList().size());
		assertEquals("Aiko", pool.getResourceList().getFirst().getName());
		assertEquals("Aiko", task.getResourceNames());
		assertEquals(1, task.getAssignments().size());
	}

	@Test
	void typingAnExistingResourceNameReusesThatResourceInsteadOfCreatingAnother() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("resource-name-reuse", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		Resource resource = pool.newResourceInstance();
		resource.setName("Aiko");
		NormalTask task = project.createScriptedTask();

		task.setResourceNames("Aiko");

		assertEquals(1, pool.getResourceList().size());
		assertSame(resource, ((Assignment) task.getAssignments().getFirst()).getResource());
	}

	// Microsoft, "Change the task type for more accurate scheduling":
	// https://support.microsoft.com/en-us/project/change-the-task-type-for-more-accurate-scheduling
	// Fixed work: changing units recalculates duration; fixed duration: it recalculates work.
	@ParameterizedTest
	@CsvSource({
		"FIXED_WORK,50,80,160", "FIXED_WORK,100,80,80", "FIXED_WORK,200,80,40",
		"FIXED_DURATION,50,40,80", "FIXED_DURATION,100,80,80"
	})
	void initialResourceUnitsAndHistoryRespectTaskType(SchedulingType.Kind type, int percent,
			int workHours, int durationHours) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Resource units", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long monday = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(monday);
		project.setStartConstraint(monday);
		var alpha = pool.newResourceInstance();
		alpha.setName("Alpha");
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(monday);
		task.setSchedulingType(type);
		task.setEffortDriven(type == SchedulingType.Kind.FIXED_WORK);
		task.setDuration(Duration.setAsDays(80L * HOUR));
		if (type == SchedulingType.Kind.FIXED_WORK) task.setWork(80L * HOUR);
		project.recalculate();
		undo.clear();
		var original = (Assignment) task.getAssignments().getFirst();
		assertAllocation(task, original.getResource(), 1D, 80, 80, monday);

		var model = project.getTaskModel();
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		project.runModelCommand(mark -> {
			mark.run();
			model.setFieldValue(Configuration.getFieldFromId("Field.resourceNames"), model.search(task),
				this, "Alpha[" + percent + "%]", context, NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, result -> true);
		project.recalculate();
		var assigned = task.findAssignment(alpha);
		assertAllocation(task, alpha, percent / 100D, workHours, durationHours, monday);

		for (int step = 0; step < 2; ++step) {
			undo.undo();
			project.recalculate();
			assertSame(original, task.getAssignments().getFirst());
			assertEquals(0, undo.getUndoNames(2).size());
			assertEquals(0, alpha.getAssignments().size());
			assertAllocation(task, original.getResource(), 1D, 80, 80, monday);
			undo.redo();
			project.recalculate();
			assertSame(assigned, task.findAssignment(alpha));
			assertSame(assigned, alpha.findAssignment(task));
			assertEquals(1, alpha.getAssignments().size());
			assertAllocation(task, alpha, percent / 100D, workHours, durationHours, monday);
		}
	}

	private static final long HOUR = 3_600_000L;

	private static void assertAllocation(NormalTask task, Resource resource, double units,
			int workHours, int durationHours, long start) {
		assertEquals(1, task.getAssignments().size());
		var assignment = (Assignment) task.getAssignments().getFirst();
		assertSame(resource, assignment.getResource());
		assertEquals(units, assignment.getUnits());
		assertEquals(workHours * HOUR, assignment.getWork(null));
		assertEquals(workHours * HOUR, task.getWork(null));
		assertEquals(workHours * HOUR, task.getRemainingWork(null));
		assertEquals(0L, task.getActualWork(null));
		assertEquals(durationHours * HOUR, Duration.millis(task.getDuration()));
		assertEquals(start, task.getStart());
		String finish = switch (durationHours) {
			case 40 -> "2030-06-07T17:00:00Z";
			case 80 -> "2030-06-14T17:00:00Z";
			case 160 -> "2030-06-28T17:00:00Z";
			default -> throw new AssertionError("Missing standard-calendar finish");
		};
		assertEquals(java.time.Instant.parse(finish).toEpochMilli(), task.getEnd());
		assertEquals(task.getStart(), assignment.getStart());
		assertEquals(task.getEnd(), assignment.getEnd());
	}
}
