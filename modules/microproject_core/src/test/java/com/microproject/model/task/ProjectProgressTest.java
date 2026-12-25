/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;

/** Actual finish, actual duration and remaining duration of the whole project. */
class ProjectProgressTest {
	@Test
	void anUnfinishedTaskKeepsTheActualFinishEmptyInAnyOrder() {
		for (int unfinished = 0; unfinished < 3; unfinished++) {
			Project project = createProject();
			List<NormalTask> tasks = tasks(project, 3);
			for (int i = 0; i < tasks.size(); i++)
				if (i != unfinished) tasks.get(i).setPercentComplete(1.0D);

			assertEquals(0L, project.getActualFinish(), "unfinished task at " + unfinished);
		}
	}

	@Test
	void theActualFinishIsTheLatestOneWhenEveryTaskIsFinished() {
		Project project = createProject();
		List<NormalTask> tasks = tasks(project, 3);
		long latest = 0;
		for (NormalTask task : tasks) {
			task.setPercentComplete(1.0D);
			latest = Math.max(latest, task.getActualFinish());
		}

		assertEquals(latest, project.getActualFinish());
		assertEquals(project.getDuration(), project.getActualDuration());
		assertEquals(0L, project.getRemainingDuration());
	}

	@Test
	void actualAndRemainingDurationFollowPercentComplete() {
		Project project = createProject();
		List<NormalTask> tasks = tasks(project, 3);
		tasks.get(0).setPercentComplete(1.0D);

		assertAgrees(project);
		assertTrue(project.getActualDuration() > 0L, "a finished task counts although others have not started");
	}

	@Test
	void inactiveTasksDoNotKeepTheProjectUnfinished() {
		Project project = createProject();
		List<NormalTask> tasks = tasks(project, 2);
		tasks.get(0).setInactiveTask(true);
		tasks.get(1).setPercentComplete(1.0D);

		assertEquals(1.0D, project.getPercentComplete());
		assertEquals(tasks.get(1).getActualFinish(), project.getActualFinish());
		assertEquals(0L, project.getRemainingDuration());
	}

	@Test
	void summaryTasksAreNotCountedASecondTime() {
		Project project = createProject();
		List<NormalTask> tasks = tasks(project, 3);
		NormalTask summary = tasks.get(0);
		tasks.get(1).setWbsParent(summary);
		summary.setWbsChildrenNodes(new ArrayList<>(List.of(
			com.microproject.node.NodeFactory.getInstance().createNode(tasks.get(1)))));
		tasks.get(1).setPercentComplete(1.0D);

		// Task 2 (2 days) is done and task 3 (3 days) is not; the summary of task 2 has no weight of its own.
		assertEquals(0.4D, project.getPercentComplete(), 0.000001D);
		assertEquals(0L, project.getActualFinish());
		assertAgrees(project);
	}

	@Test
	void anEmptyProjectHasNoProgress() {
		Project project = createProject();

		assertEquals(0D, project.getPercentComplete());
		assertEquals(0L, project.getActualFinish());
		assertEquals(0L, project.getActualDuration());
	}

	@Test
	void aProjectOfMilestonesIsCompleteWhenEveryMilestoneIs() {
		Project project = createProject();
		List<NormalTask> tasks = tasks(project, 2);
		for (NormalTask task : tasks) task.setDuration(0L);
		tasks.get(0).setPercentComplete(1.0D);

		assertEquals(0D, project.getPercentComplete());
		assertEquals(0L, project.getActualFinish());

		tasks.get(1).setPercentComplete(1.0D);

		assertEquals(1.0D, project.getPercentComplete());
		assertTrue(project.getActualFinish() > 0L);
	}

	@Test
	void readingTheProjectProgressChangesNoTask() {
		Project project = createProject();
		List<NormalTask> tasks = tasks(project, 2);
		tasks.get(0).setPercentComplete(1.0D);
		List<Object> before = values(tasks);

		project.getActualFinish();
		project.getActualDuration();
		project.getRemainingDuration();
		project.getPercentComplete();

		assertEquals(before, values(tasks));
	}

	private static List<Object> values(List<NormalTask> tasks) {
		List<Object> values = new ArrayList<>();
		for (NormalTask task : tasks)
			values.addAll(List.of(task.getStart(), task.getEnd(), task.getActualStart(), task.getActualFinish(),
				task.getDuration(), task.getPercentComplete()));
		return values;
	}

	private static void assertAgrees(Project project) {
		long actual = DateTime.closestDate(project.getDuration() * project.getPercentComplete());
		assertEquals(actual, project.getActualDuration());
		assertEquals(project.getDuration() - actual, project.getRemainingDuration());
	}

	private static Project createProject() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("progress", undoController), undoController);
		project.initialize(false, false);
		return project;
	}

	private static List<NormalTask> tasks(Project project, int count) {
		List<NormalTask> tasks = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			NormalTask task = new NormalTask(project);
			project.connectTask(task);
			project.getSchedulingAlgorithm().addObject(task);
			task.getCurrentSchedule().setStart(project.getStart());
			task.setDuration(CalendarOption.getInstance().getMillisPerDay() * (i + 1));
			tasks.add(task);
		}
		project.recalculate();
		assertTrue(project.getDuration() > 0L);
		project.recalculate();
		return tasks;
	}
}
