/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldContext;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

class ProgressUndoBehindPredecessorTest {
	@Test
	void undoReturnsAFinishedSuccessorFromZeroPercent() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("progress-undo", undo), undo);
		project.initialize(false, false);
		project.setStart(at("2030-04-01T08:00:00Z"));
		var first = project.createScriptedTask();
		var task = project.createScriptedTask();
		for (NormalTask added : java.util.List.of(first, task)) {
			project.connectTask(added);
			project.getTaskOutlines().addToAll(added, null);
		}
		first.setDuration(9L * 8L * 3_600_000L);
		task.setDuration(3L * 8L * 3_600_000L);
		DependencyService.getInstance().newDependency(first, task, DependencyType.Kind.FS.code(), 0L, this);
		project.recalculate();
		first.setActualFinish(at("2030-04-11T17:00:00Z"));
		project.recalculate();
		task.setActualFinish(at("2030-04-16T17:00:00Z"));
		project.recalculate();
		String finished = state(task);
		undo.discardAllEdits();

		var model = project.getTaskModel();
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		model.setFieldValue(Configuration.getFieldFromId("Field.percentComplete"), model.search(task), this, 0D, context,
			NodeModel.NORMAL);
		assertEquals(0D, task.getPercentComplete(), "the entry clears the progress");
		assertEquals(0L, task.getActualFinish(), "the entry removes the actual finish");
		String cleared = state(task);

		undo.undo();
		assertEquals(finished, state(task), "Undo");
		undo.redo();
		assertEquals(cleared, state(task), "Redo");
		undo.undo();
		assertEquals(finished, state(task), "Undo again");
	}

	private static String state(NormalTask task) {
		return task.getStart() + "/" + task.getEnd() + " " + task.getActualStart() + "/" + task.getActualFinish() + " "
			+ task.getPercentComplete() + " " + task.getDurationMillis();
	}

	private static long at(String instant) {
		return Instant.parse(instant).toEpochMilli();
	}
}
