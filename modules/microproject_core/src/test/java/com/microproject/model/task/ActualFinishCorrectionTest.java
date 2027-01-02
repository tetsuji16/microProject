/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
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

	private static long at(String instant) {
		return Instant.parse(instant).toEpochMilli();
	}
}
