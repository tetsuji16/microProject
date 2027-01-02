/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Instant;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;

/** A task finished before its planned start keeps its duration and work and starts that much earlier. */
class EarlyActualFinishTest {
	private static final long DAY = 8L * 3_600_000L;

	// April 2026: the 1st is a Wednesday, the 3rd a Friday, the 6th a Monday. Working time is 8-12 and 13-17.
	// A finish on Saturday the 4th or Sunday the 5th counts as Friday 17:00, the last working moment before it.
	@ParameterizedTest
	@CsvSource({
		"2, 2026-04-03T17, 2026-04-02T08, 2026-04-03T17",
		"2, 2026-04-04T17, 2026-04-02T08, 2026-04-03T17",
		"3, 2026-04-01T17, 2026-03-30T08, 2026-04-01T17",
		"1, 2026-04-05T17, 2026-04-03T08, 2026-04-03T17" })
	void theStartIsCountedBackFromTheFinish(int days, String entered, String start, String finish) {
		for (int resources = 0; resources <= 2; resources++)
			for (boolean manual : new boolean[] { false, true })
				for (boolean late : new boolean[] { false, true })
					check(days, entered, start, finish, resources, manual, late);
	}

	private static void check(int days, String entered, String start, String finish, int resources, boolean manual, boolean late) {
		String name = days + " days, " + resources + " resources, manual " + manual + ", planned after the project start " + late;
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("early", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		// Either the project itself starts on Monday the 6th, or only the task does.
		project.setStartDate(at(late ? "2026-03-02T08" : "2026-04-06T08"));
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(days * DAY);
		// Otherwise a second resource would halve the duration.
		task.setEffortDriven(false);
		if (late)
			task.setScheduleConstraint(ConstraintType.Kind.SNET, at("2026-04-06T08"));
		project.recalculate();
		for (int index = 0; index < resources; index++)
			com.microproject.model.assignment.AssignmentService.getInstance()
				.newAssignment(task, pool.newResourceInstance(), 1D, 0L, EarlyActualFinishTest.class, true);
		if (manual)
			task.setManuallyScheduled(true);
		project.recalculate();
		assertEquals(at("2026-04-06T08"), task.getStart(), name);
		long work = task.getWork(null);

		task.setActualFinish(at(entered));
		project.recalculate();

		assertEquals(at(start), task.getActualStart(), name);
		assertEquals(at(start), task.getStart(), name);
		assertEquals(at(finish), task.getActualFinish(), name);
		assertEquals(days * DAY, task.getDurationMillis(), name);
		assertEquals(work, task.getWork(null), name);
		assertEquals(1D, task.getPercentComplete(), name);
		for (Object value : task.getAssignments()) {
			assertEquals(at(start), ((Assignment) value).getStart(), name);
			assertEquals(at(finish), ((Assignment) value).getEnd(), name);
		}
		// The recorded start now limits a correction; a later finish is accepted.
		assertFalse(task.refusesActualFinish(at("2026-04-07T17")), name);
		task.setActualFinish(at("2026-04-07T17"));
		project.recalculate();
		assertEquals(at(start), task.getActualStart(), name);
		assertEquals(at("2026-04-07T17"), task.getActualFinish(), name);
	}

	/** The actual start entered before the finish also moves a manual task, whose own start does not follow it. */
	@ParameterizedTest
	@CsvSource({ "false", "true" })
	void aRecordedStartBeforeAManualTaskHoldsAfterRecalculation(boolean recalculatedBetween) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("early", undo), undo);
		project.initialize(false, false);
		project.setStartDate(at("2026-03-02T08"));
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(2 * DAY);
		task.setScheduleConstraint(ConstraintType.Kind.SNET, at("2026-04-06T08"));
		project.recalculate();
		task.setManuallyScheduled(true);
		project.recalculate();

		task.setActualStart(at("2026-04-01T08"));
		if (recalculatedBetween)
			project.recalculate();
		task.setActualFinish(at("2026-04-03T17"));
		project.recalculate();

		assertEquals(at("2026-04-01T08"), task.getActualStart());
		assertEquals(at("2026-04-01T08"), task.getStart());
		assertEquals(at("2026-04-03T17"), task.getActualFinish());
		assertEquals(3 * DAY, task.getDurationMillis());
	}

	private static long at(String hour) {
		return Instant.parse(hour + ":00:00Z").toEpochMilli();
	}
}
