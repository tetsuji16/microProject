/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;

class RemainingDurationEntryTest {
	private static final long DAY = 8L * 3_600_000L;

	@ParameterizedTest
	@CsvSource({
		// percent complete, manually scheduled, remaining days entered, duration days, actual days
		"0, false, 6, 6, 0",
		"0, true, 6, 6, 0",
		"0.5, false, 6, 8, 2",
		"0.5, true, 6, 8, 2",
		"1, false, 6, 10, 4",
		"1, false, 2, 6, 4",
		"0.5, false, 2, 4, 2",
		"0.5, false, 3, 5, 2",
		"0.5, true, 3, 5, 2",
		"0.5, false, 4, 6, 2",
		"0.5, false, 5, 7, 2",
		"0, false, 4, 4, 0",
		"0.5, false, 1, 4, 3",
		"0, false, 2, 4, 2",
	})
	void remainingDurationEntry(double percent, boolean manual, int entered, int duration, int actual) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("remaining", undo), undo);
		project.initialize(false, false);
		project.setStartDate(Instant.parse("2030-04-01T08:00:00Z").toEpochMilli());
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(4L * DAY);
		if (manual)
			task.setManuallyScheduled(true);
		project.recalculate();
		task.setPercentComplete(percent);
		project.recalculate();
		long actualStart = task.getActualStart();

		task.setRemainingDuration(entered * DAY);
		project.recalculate();

		assertEquals(duration * DAY, task.getDurationMillis(), "duration");
		assertEquals(actual * DAY, com.microproject.datatype.Duration.millis(task.getActualDuration()), "actual duration");
		assertEquals((double) actual / duration, task.getPercentComplete(), 0.001D, "percent complete");
		if (actualStart != 0L && actual != 0)
			assertEquals(actualStart, task.getActualStart(), "actual start");
		assertEquals(task.getEffectiveWorkCalendar().add(task.getStart(), duration * DAY, true), task.getEnd(), "finish");
	}
}
