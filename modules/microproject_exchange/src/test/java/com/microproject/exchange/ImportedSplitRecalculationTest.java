/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ScheduleService;

/** A split made on a task with imported timephased work stays through later schedule calculations (#3337). */
class ImportedSplitRecalculationTest {
	private static final long HOUR = 3_600_000L;
	private static final long WORK = 55L * HOUR;

	@Test
	void repeatedRecalculationKeepsTheSplit() throws Exception {
		Fixture f = new Fixture();
		List<?> gaps = f.task.getTaskSplitIntervals();
		List<Double> profile = f.profile();
		for (int i = 0; i < 3; i++) {
			f.project.recalculate();
			f.assertSplit("2011-02-07T08:00:00", "2011-02-21T17:00:00");
			assertEquals(gaps, f.task.getTaskSplitIntervals());
			assertEquals(profile, f.profile());
		}
		assertEquals(88 * HOUR, f.task.getEffectiveWorkCalendar().compare(f.task.getLateFinish(), f.task.getLateStart(), false),
			"the late dates leave room for the work and the gap");
	}

	@Test
	void successorAndUndoRedoFollowTheSplitFinish() throws Exception {
		Fixture f = new Fixture(false);
		NormalTask successor = f.newTask("Successor", 8 * HOUR);
		DependencyService.getInstance().newDependency(f.task, successor, DependencyType.FS, 0L, this);
		f.project.recalculate();
		var undo = f.project.getUndoController();
		undo.discardAllEdits();
		f.split(undo.getEditSupport());
		for (int i = 0; i < 2; i++) {
			f.project.recalculate();
			f.assertSplit("2011-02-07T08:00:00", "2011-02-21T17:00:00");
			assertEquals(wall("2011-02-22T08:00:00"), successor.getStart());
		}
		undo.undo();
		f.project.recalculate();
		assertEquals(wall("2011-02-18T17:00:00"), f.task.getEnd());
		assertEquals(wall("2011-02-21T08:00:00"), successor.getStart());
		undo.redo();
		f.project.recalculate();
		f.assertSplit("2011-02-07T08:00:00", "2011-02-21T17:00:00");
		assertEquals(wall("2011-02-22T08:00:00"), successor.getStart());
	}

	/** Moved to Thursday the elapsed gap would fall on a weekend; it keeps one working day of interruption. */
	@Test
	void predecessorMovesTheGapWithTheWork() throws Exception {
		Fixture f = new Fixture();
		NormalTask predecessor = f.newTask("Predecessor", 32 * HOUR);
		DependencyService.getInstance().newDependency(predecessor, f.task, DependencyType.FS, 0L, this);
		for (int i = 0; i < 2; i++) {
			f.project.recalculate();
			f.assertSplit("2011-02-11T08:00:00", "2011-02-25T17:00:00");
		}
	}

	/** The same applies to a standard contour: its profile never contains a gap made on the task. */
	@Test
	void standardContourKeepsTheSplit() throws Exception {
		Fixture f = new Fixture(false);
		NormalTask bell = (NormalTask) f.project.findByUniqueId(10);
		assertEquals(wall("2011-03-01T14:20:00"), bell.getEnd());
		assertTrue(ScheduleService.getInstance().split(this, bell, wall("2011-02-08T08:00:00"),
			wall("2011-02-09T08:00:00"), f.project.getUndoController().getEditSupport()));
		for (int i = 0; i < 2; i++) {
			f.project.recalculate();
			assertEquals(wall("2011-03-02T14:20:00"), bell.getEnd());
		}
	}

	@Test
	void constraintAndProgressKeepTheSplit() throws Exception {
		Fixture f = new Fixture();
		f.task.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, wall("2011-02-07T08:00:00"));
		f.project.recalculate();
		f.assertSplit("2011-02-07T08:00:00", "2011-02-21T17:00:00");

		Fixture started = new Fixture();
		started.task.setPercentComplete(0.5D);
		long actual = started.assignment.getActualWork(null);
		long end = started.task.getEnd();
		for (int i = 0; i < 2; i++) {
			started.project.recalculate();
			assertEquals(wall("2011-02-21T17:00:00"), end);
			assertEquals(end, started.task.getEnd());
			assertEquals(actual, started.assignment.getActualWork(null));
			assertEquals(WORK, started.assignment.getWork(null));
		}
	}

	@Test
	void savedMpoReopensAndRecalculatesWithTheSplit() throws Exception {
		Fixture f = new Fixture();
		f.project.recalculate();
		var out = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(f.project, out));
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(out.toByteArray()));
		NormalTask task = (NormalTask) reopened.findByUniqueId(17);
		for (int i = 0; i < 2; i++) {
			reopened.recalculate();
			assertEquals(wall("2011-02-07T08:00:00"), task.getStart());
			assertEquals(wall("2011-02-21T17:00:00"), task.getEnd());
			assertEquals(f.task.getTaskSplitIntervals(), task.getTaskSplitIntervals());
			assertEquals(WORK, ((Assignment) task.getAssignments().getFirst()).getWork(null));
		}
	}

	private static long wall(String date) {
		return MpxDates.toModelWallTime(LocalDateTime.parse(date));
	}

	private final class Fixture {
		final Project project;
		final NormalTask task;
		final Assignment assignment;

		Fixture() throws Exception {
			this(true);
		}

		Fixture(boolean split) throws Exception {
			var path = Path.of("testdata/mpxj/mpp9timephasedsegments.mpp").toAbsolutePath();
			project = new MspImporter().importProject(path.toString(), (v, l) -> {});
			task = (NormalTask) project.findByUniqueId(17);
			assignment = (Assignment) task.getAssignments().getFirst();
			if (split) split(project.getUndoController().getEditSupport());
		}

		void split(com.microproject.undo.EditSupport undo) {
			assertTrue(ScheduleService.getInstance().split(ImportedSplitRecalculationTest.this, task,
				wall("2011-02-08T08:00:00"), wall("2011-02-09T08:00:00"), undo));
		}

		NormalTask newTask(String name, long duration) {
			NormalTask created = project.createScriptedTask();
			created.setName(name);
			created.setDuration(duration);
			return created;
		}

		List<Double> profile() {
			return assignment.getWorkContour().toArrayList().stream().map(bucket -> bucket.getUnits()).toList();
		}

		void assertSplit(String start, String finish) {
			assertEquals(wall(start), task.getStart());
			assertEquals(wall(finish), task.getEnd());
			assertEquals(80 * HOUR, task.getDurationMillis());
			assertEquals(1, task.getTaskSplitIntervals().size());
			assertEquals(WORK, assignment.getWork(null));
			assertEquals(0L, assignment.getActualWork(null));
			assertEquals(WORK, assignment.getRemainingWork());
			assertTrue(assignment.hasImportedTimephasedWork());
		}
	}
}
