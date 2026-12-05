/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;
import java.util.List;
import org.junit.jupiter.api.Test;

class TaskWarningsServiceTest {
	@Test
	void setIgnoreWarningsChangesOnlyTasksThatDifferAndUndoRestoresThem() {
		Project project = project();
		NormalTask first = task(project, "First");
		NormalTask second = task(project, "Second");
		NormalTask untouched = task(project, "Untouched");
		second.setIgnoreWarnings(true);
		TaskWarningsService service = new TaskWarningsService();

		TaskWarningsService.Result result = service.setIgnoreWarnings(project, List.of(first, second), true);

		assertEquals(1, result.changedCount(), "a task that already ignores warnings is not a change");
		assertTrue(first.isIgnoreWarnings());
		assertTrue(second.isIgnoreWarnings());
		assertFalse(untouched.isIgnoreWarnings());
		assertTrue(result.change().hasChanged());
		result.change().undo();
		assertFalse(first.isIgnoreWarnings());
		assertTrue(second.isIgnoreWarnings());
		result.change().redo();
		assertTrue(first.isIgnoreWarnings());
	}

	@Test
	void setIgnoreWarningsWithNoDifferenceReportsUnchanged() {
		Project project = project();
		NormalTask task = task(project, "Plain");

		TaskWarningsService.Result result = new TaskWarningsService().setIgnoreWarnings(project, List.of(task), false);

		assertEquals(0, result.changedCount());
		assertFalse(result.change().hasChanged());
		assertFalse(task.isIgnoreWarnings());
	}

	@Test
	void showIgnoredProblemsClearsEveryIgnoredTaskInTheProject() {
		Project project = project();
		NormalTask ignoredOne = task(project, "Ignored one");
		NormalTask ignoredTwo = task(project, "Ignored two");
		NormalTask normal = task(project, "Normal");
		ignoredOne.setIgnoreWarnings(true);
		ignoredTwo.setIgnoreWarnings(true);

		TaskWarningsService.Result result = new TaskWarningsService().showIgnoredProblems(project);

		assertEquals(2, result.changedCount());
		assertFalse(ignoredOne.isIgnoreWarnings());
		assertFalse(ignoredTwo.isIgnoreWarnings());
		assertFalse(normal.isIgnoreWarnings());
		result.change().undo();
		assertTrue(ignoredOne.isIgnoreWarnings());
		assertTrue(ignoredTwo.isIgnoreWarnings());
	}

	@Test
	void setIgnoreWarningsRejectsTasksFromAnotherProject() {
		Project project = project();
		NormalTask foreign = task(project(), "Foreign");

		assertThrows(IllegalArgumentException.class,
			() -> new TaskWarningsService().setIgnoreWarnings(project, List.of(foreign), true));
		assertFalse(foreign.isIgnoreWarnings());
	}

	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("task-warnings", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask task(Project project, String name) {
		NormalTask task = new NormalTask(project);
		task.setName(name);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		return task;
	}
}
