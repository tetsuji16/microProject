/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Pins the interface contracts documented for the snapshot and task types in #1505:
 * document identity, the zero-based baseline index with {@code 0} meaning "no baseline",
 * the project baseline rollup, notes and priority storage, and the identity-only task
 * link reference.
 */
class SnapshotTaskContractTest {
	private static final long START = 1767225600000L; // 2026-01-01T00:00:00Z

	@Test
	void taskDocumentIsItsOwningProject() {
		Project project = createProject();
		NormalTask task = createTask(project);

		assertSame(project, task.getProject(), "HasProject reports the owning project");
		assertSame(project, task.getDocument(), "BelongsToDocument reports the owning project");
		assertSame(project, project.getDocument(), "a project is its own document");
	}

	@Test
	void absentBaselineReadsZeroAndSavedBaselineKeepsTheScheduleValues() {
		Project project = createProject();
		NormalTask task = createTask(project);
		long taskStart = startTask(task, START);

		for (int index = 0; index <= 10; index++) {
			assertEquals(0L, task.getBaselineStart(index), "no baseline saved for index " + index);
			assertEquals(0L, task.getBaselineFinish(index), "no baseline saved for index " + index);
			assertEquals(0L, task.getBaselineDuration(index), "no baseline saved for index " + index);
		}
		assertEquals(0L, project.getBaselineStart(Snapshottable.BASELINE), "empty project baseline reads zero");

		long taskEnd = task.getEnd();
		long taskDuration = task.getCurrentSchedule().getRawDuration();
		assertTrue(taskEnd > taskStart, "the fixture must schedule a real span");
		task.saveCurrentToSnapshot(Snapshottable.BASELINE);

		assertEquals(taskStart, task.getBaselineStart(0));
		assertEquals(taskEnd, task.getBaselineFinish(0));
		assertEquals(taskDuration, task.getBaselineDuration(0));
		assertEquals(0L, task.getBaselineStart(1), "baseline 1 stays empty when only the saved baseline was captured");
	}

	@Test
	void projectBaselineRollsUpTheEarliestStartAndLatestFinish() {
		Project project = createProject();
		NormalTask early = createTask(project);
		NormalTask late = createTask(project);
		startTask(early, START);
		startTask(late, START + 4L * day());
		early.saveCurrentToSnapshot(Snapshottable.BASELINE);
		late.saveCurrentToSnapshot(Snapshottable.BASELINE);

		assertTrue(early.getBaselineStart(0) < late.getBaselineStart(0), "the fixture must give distinct baseline starts");
		assertEquals(early.getBaselineStart(0), project.getBaselineStart(0),
			"project baseline start is the earliest task baseline start");
		assertEquals(late.getBaselineFinish(0), project.getBaselineFinish(0),
			"project baseline finish is the latest task baseline finish");
		assertTrue(project.getBaselineDuration(0) > 0L,
			"project baseline duration is the working time between the rolled-up start and finish");
	}

	/**
	 * Issue #1903: Microsoft Project priorities run from 0 to 1000 (1000 = never leveled).
	 * Values outside that range that reach the setter (from a file or a program) are clamped to
	 * the nearest bound. Source: https://support.microsoft.com/en-us/office/priority-fields-f0afa4f6-d7ff-4e81-8f2a-cd3a5fb4d2c8
	 */
	@ParameterizedTest(name = "{0} -> {1}")
	@CsvSource({ "-2147483648, 0", "-1, 0", "0, 0", "1, 1", "999, 999", "1000, 1000", "1001, 1000",
		"2147483647, 1000" })
	void priorityOutsideTheMicrosoftRangeIsClampedToItsNearestBound(int requested, int stored) {
		Project project = createProject();
		NormalTask task = createTask(project);

		task.setPriority(requested);
		project.setPriority(requested);

		assertEquals(stored, task.getPriority(), "task priority");
		assertEquals(stored, project.getPriority(), "project priority");
	}

	@Test
	void notesAndPriorityStoreTheValueWithoutNormalizingIt() {
		Project project = createProject();
		NormalTask task = createTask(project);

		assertEquals(500, task.getPriority(), "priority defaults to 500");
		assertEquals("", task.getNotes(), "notes default to the empty string");
		assertEquals(500, project.getPriority(), "project priority defaults to 500");

		task.setPriority(1000);
		task.setNotes("first line\nsecond line");
		assertEquals(1000, task.getPriority(), "priority is stored unchanged");
		assertEquals("first line\nsecond line", task.getNotes(), "notes keep embedded line breaks");

		task.setNotes(null);
		assertNull(task.getNotes(), "setNotes stores null unchanged");
	}

	@Test
	void taskLinkReferenceCarriesIdentityOnly() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setUniqueId(42L);

		TaskLinkReference reference = new TaskLinkReferenceImpl(task.getUniqueId(), project);

		assertEquals(42L, reference.getUniqueId());
		assertSame(project, reference.getProject(), "the reference keeps the project that scopes the unique id");
		assertFalse(reference.dependsOn(task), "a reference is never scheduled");
		assertNull(reference.getHasCalendar(), "a reference has no calendar");
		assertTrue(reference.getDependencyList(true).isEmpty(), "a reference carries no predecessor list");
		assertTrue(reference.getDependencyList(false).isEmpty(), "a reference carries no successor list");
	}

	private static Project createProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("snapshot contract", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask createTask(Project project) {
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		return task;
	}

	/**
	 * Schedules the task from {@code start} for two working days and returns the start the
	 * project actually stored.
	 */
	private static long startTask(NormalTask task, long start) {
		task.getCurrentSchedule().setStart(start);
		task.setDuration(Duration.getInstance(2.0D, TimeUnit.DAYS));
		return task.getStart();
	}

	private static long day() {
		return 24L * 60L * 60L * 1000L;
	}
}
