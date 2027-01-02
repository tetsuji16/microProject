/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Instant;
import java.util.Date;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;

class ActualFinishCorrectionTest {
	@Test
	void theActualFinishOfACompletedTaskCanBeMovedEarlierOrLater() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("actual-finish", undo), undo);
		project.initialize(false, false);
		project.setStartDate(at("2026-04-02T08:00:00Z"));
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(2L * 8L * 3_600_000L);
		project.recalculate();

		for (String day : new String[] { "06", "03", "07", "20", "17" }) {
			long finish = at("2026-04-" + day + "T17:00:00Z");
			task.setActualFinish(finish);
			project.recalculate();
			assertEquals(finish, task.getActualFinish(), day);
			assertEquals(1D, task.getPercentComplete(), day);
			assertEquals(at("2026-04-02T08:00:00Z"), task.getActualStart(), day);
		}

	}

	@Test
	void afterTheActualStartIsEnteredAnEarlierFinishIsAccepted() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("early-start", undo), undo);
		project.initialize(false, false);
		project.setStartDate(at("2030-04-01T08:00:00Z"));
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(2L * 8L * 3_600_000L);
		// Planned two weeks after the project starts.
		task.setScheduleConstraint(ConstraintType.Kind.SNET, at("2030-04-15T08:00:00Z"));
		project.recalculate();
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		var finish = new Date(at("2030-04-04T17:00:00Z"));
		var field = Configuration.getFieldFromId("Field.actualFinish");
		Configuration.getFieldFromId("Field.actualStart").setValue(task, this, new Date(at("2030-04-03T08:00:00Z")), context);
		project.recalculate();
		field.setValue(task, this, finish, context);
		project.recalculate();

		assertEquals(at("2030-04-03T08:00:00Z"), task.getActualStart());
		assertEquals(finish.getTime(), task.getActualFinish());
		assertEquals(2L * 8L * 3_600_000L, task.getDurationMillis());
		var cleared = assertThrows(FieldParseException.class, () -> field.setValue(task, this, null, context));
		assertEquals(Messages.getString("Message.actualFinishCannotBeCleared"), cleared.getMessage());
		assertEquals(finish.getTime(), task.getActualFinish());
	}

	@Test
	void aFinishBeforeTheStartIsRefusedAndChangesNothing() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("early-finish", undo), undo);
		project.initialize(false, false);
		project.setStartDate(at("2030-04-01T08:00:00Z"));
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(2L * 8L * 3_600_000L);
		project.recalculate();

		task.setActualFinish(at("2030-04-04T17:00:00Z"));
		project.recalculate();
		assertRefused(task, at("2030-03-28T17:00:00Z"));
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = {1, 2})
	void rejectedAssignmentFinishLeavesTaskPeersAndHistoryIntact(int resources) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("assignment-finish", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long start = at("2030-04-01T08:00:00Z");
		project.setStartDate(start);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(start);
		task.setDuration(2L * 8L * 3_600_000L);
		task.setEffortDriven(false);
		project.recalculate();
		for (int i = 0; i < resources; i++)
			com.microproject.model.assignment.AssignmentService.getInstance()
				.newAssignment(task, pool.newResourceInstance(), 1D, 0L, this, true);
		task.setActualStart(start);
		project.recalculate();
		var assignments = new java.util.ArrayList<com.microproject.model.assignment.Assignment>();
		for (Object row : task.getAssignments())
			assignments.add((com.microproject.model.assignment.Assignment) row);
		assertEquals(resources, assignments.size());
		var first = assignments.getFirst();
		var field = Configuration.getFieldFromId("Field.actualFinish");
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		var before = state(task);
		var work = assignments.stream().map(a -> a.getWork(null)).toList();
		var durations = assignments.stream().map(a -> a.getDurationMillis()).toList();
		assertEquals(16L * 3_600_000L, first.getWork(null), "the original work must not already be zero");
		assertEquals(resources * 16L * 3_600_000L, task.getWork(null));
		var progress = assignments.stream().map(a -> java.util.List.of(a.getActualStart(), a.getActualFinish(),
			a.getActualWork(null), a.getRemainingWork(null), a.getStop())).toList();
		var history = java.util.List.copyOf(undo.getEditNames());
		for (long finish : new long[] {start, start - 86_400_000L}) {
			var entered = new Date(finish);
			assertThrows(FieldParseException.class, () -> field.validateValue(first, entered, context));
			assertThrows(FieldParseException.class, () -> field.setValue(first, this, entered, context));
			var refusal = assertThrows(IllegalArgumentException.class, () -> first.setActualFinish(finish));
			assertEquals(Messages.getString("Message.assignmentFinishNotAfterStart"), refusal.getMessage());
			assertEquals(before, state(task));
			assertEquals(work, assignments.stream().map(a -> a.getWork(null)).toList());
			assertEquals(durations, assignments.stream().map(a -> a.getDurationMillis()).toList());
			assertEquals(progress, assignments.stream().map(a -> java.util.List.of(a.getActualStart(), a.getActualFinish(),
				a.getActualWork(null), a.getRemainingWork(null), a.getStop())).toList());
			assertEquals(history, undo.getEditNames());
		}
	}

	@Test
	void finishWithoutActualStartCannotEraseUnstartedAssignmentWork() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("unstarted-finish", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long start = at("2030-04-01T08:00:00Z");
		project.setStartDate(start);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(start);
		task.setDuration(16L * 3_600_000L);
		project.recalculate();
		com.microproject.model.assignment.AssignmentService.getInstance()
			.newAssignment(task, pool.newResourceInstance(), 1D, 0L, this, true);
		project.recalculate();
		var assignment = (com.microproject.model.assignment.Assignment) task.getAssignments().iterator().next();
		assertEquals(0L, assignment.getActualStart());
		assertEquals(16L * 3_600_000L, assignment.getWork(null));
		var field = Configuration.getFieldFromId("Field.actualFinish");
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		var snapshot = state(task);
		assertThrows(FieldParseException.class, () -> field.setValue(assignment, this, new Date(start), context));
		assertEquals(snapshot, state(task));
		assertEquals(16L * 3_600_000L, assignment.getWork(null));
		long finish = assignment.getEnd();
		field.setValue(assignment, this, new Date(finish), context);
		project.recalculate();
		assertEquals(finish, assignment.getActualFinish());
		assertEquals(16L * 3_600_000L, assignment.getWork(null));
	}

	@Test
	void zeroDurationImportedAggregateWithPositiveWorkMustNotBeAuthored() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("zero-work-boundary", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long start = at("2030-04-01T08:00:00Z");
		project.setStartDate(start);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setDuration(0L);
		project.recalculate();
		com.microproject.model.assignment.AssignmentService.getInstance()
			.newAssignment(task, pool.newResourceInstance(), 1D, 0L, this, true);
		var assignment = (com.microproject.model.assignment.Assignment) task.getAssignments().iterator().next();
		assertEquals(0L, assignment.getDurationMillis());
		var recorded = new com.microproject.model.assignment.Assignment.ImportedAggregateWork(3_600_000L, 0L, 3_600_000L, 0);
		assignment.restoreImportedAggregateWork(recorded);
		assertEquals(3_600_000L, assignment.getWork(null));
		assertTrue(assignment.refusesActualFinish(start, start));
		assertThrows(RuntimeException.class, () -> assignment.setActualFinish(start));
		assertEquals(recorded, assignment.getImportedAggregateWork());
		assertEquals(3_600_000L, assignment.getWork(null));
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.EnumSource(value = com.microproject.model.resource.ResourceType.Kind.class, names = {"MATERIAL", "COST"})
	void zeroDurationAndZeroQuantityDoNotBecomePositiveWorkFromUnitEncoding(com.microproject.model.resource.ResourceType.Kind kind) {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("zero-quantity", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long start = at("2030-04-01T08:00:00Z");
		project.setStartDate(start);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setDuration(0L);
		project.recalculate();
		var resource = pool.newResourceInstance();
		resource.setResourceTypeKind(kind);
		com.microproject.model.assignment.AssignmentService.getInstance()
			.newAssignment(task, resource, 1D, 0L, this, true);
		var assignment = (com.microproject.model.assignment.Assignment) task.getAssignments().iterator().next();
		assertEquals(0L, assignment.getDurationMillis());
		assertEquals(0L, com.microproject.datatype.Duration.millis(assignment.getWork(null)));
		assertFalse(assignment.refusesActualFinish(start, start));
	}

	private void assertRefused(NormalTask task, long finish) {
		var before = state(task);
		var field = Configuration.getFieldFromId("Field.actualFinish");
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);

		assertThrows(FieldParseException.class, () -> field.setValue(task, this, new Date(finish), context));
		assertThrows(FieldParseException.class, () -> field.validateValue(task, new Date(finish), context));
		task.setActualFinish(finish);

		assertEquals(before, state(task));
	}

	private static String state(NormalTask task) {
		return task.getStart() + "/" + task.getEnd() + " " + task.getActualStart() + "/" + task.getActualFinish() + " "
			+ task.getPercentComplete() + " " + task.getDurationMillis() + " " + task.getWork(null);
	}

	private static long at(String instant) {
		return Instant.parse(instant).toEpochMilli();
	}
}
