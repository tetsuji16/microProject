/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.serialize;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class CachedProgressOrderTest {
	@ParameterizedTest
	@CsvSource({ "03, 05", "05, 03" })
	void theLatestCachedFinishStandsInEitherOrder(String first, String second) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("cached-progress", undo), undo);
		project.initialize(false, false);
		project.setStartDate(at("2030-04-01T08:00:00Z"));
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(2L * 8L * 3_600_000L);
		project.recalculate();

		for (String day : new String[] { first, second })
			Serializer.applyCachedProgress(task, project.getStart(), at("2030-04-" + day + "T17:00:00Z"));

		assertEquals(at("2030-04-05T17:00:00Z"), task.getActualFinish());
		assertEquals(project.getStart(), task.getActualStart());
	}

	private static long at(String instant) {
		return Instant.parse(instant).toEpochMilli();
	}
}
