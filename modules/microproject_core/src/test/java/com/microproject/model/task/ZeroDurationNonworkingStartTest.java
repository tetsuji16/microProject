/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.datatype.Duration;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.Node;
import com.microproject.undo.DataFactoryUndoController;

/**
 * #4270: a task without duration finishes when it starts, also outside working hours. Days and times are of June
 * 2030: the 2nd is a Sunday and the 7th a Friday, and the standard week works Monday to Friday, 08-12 and 13-17.
 */
class ZeroDurationNonworkingStartTest {
	private static final long HOUR = 3_600_000L;
	private static final String FRIDAY = "07T17:30", SUNDAY = "02T18:00";

	private Project project;

	@ParameterizedTest
	@ValueSource(strings = { FRIDAY, SUNDAY, "03T00:00", "03T12:30",
		// A working start is the same as before.
		"03T08:00", "03T09:30", "03T12:00", "03T17:00" })
	void aTaskWithoutDurationFinishesWhenItStarts(String start) {
		start(start);
		Node phase = project.createLocalTaskNode(null);
		NormalTask inPhase = task(phase, 0L), plain = task(null, 0L), assigned = task(null, 0L);
		Assignment assignment = AssignmentService.getInstance().newAssignment(assigned,
			project.getResourcePool().newResourceInstance(), 1D, 0L, this);
		for (int pass = 0; pass < 2; pass++) {
			project.recalculate();
			for (NormalTask task : new NormalTask[] { (NormalTask) phase.getImpl(), inPhase, plain, assigned }) {
				assertSpan(start, start, task);
				assertAt(start, task.getLateFinish());
				assertEquals(0L, task.getTotalSlack());
				assertEquals(0L, task.getDurationMillis());
			}
			assertAt(start, assignment.getStart());
			assertAt(start, assignment.getEnd());
			assertAt(start, assignment.getEndWithoutSplitGaps());
			assertAt(start, project.getStart());
			assertAt(start, project.getEnd());
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { FRIDAY, SUNDAY, "03T00:00" })
	void aProjectScheduledFromItsFinishKeepsTheDateToo(String finish) {
		start("03T08:00");
		project.setForward(false);
		project.setEnd(at(finish));
		project.setEndConstraint(at(finish));
		NormalTask task = task(null, 0L);
		project.recalculate();
		assertSpan(finish, finish, task);
		assertEquals(0L, task.getTotalSlack());
		assertAt(finish, project.getStart());
		assertAt(finish, project.getEnd());
	}

	/** All four links without lag join two tasks without duration at one date, and none of them gets negative slack. */
	@ParameterizedTest
	@ValueSource(ints = { DependencyType.FS, DependencyType.SS, DependencyType.FF, DependencyType.SF })
	void linkedTasksWithoutDurationMeetAtOneDate(int type) throws Exception {
		for (String start : new String[] { FRIDAY, SUNDAY }) {
			start(start);
			NormalTask first = task(null, 0L), second = task(null, 0L);
			link(first, second, type, 0L);
			assertSpan(start, start, first);
			assertSpan(start, start, second);
			assertEquals(0L, first.getTotalSlack());
			assertEquals(0L, second.getTotalSlack());
		}
	}

	@ParameterizedTest
	@CsvSource({ FRIDAY + ", 10T08:00, 10T17:00", SUNDAY + ", 03T08:00, 03T17:00" })
	void workAfterATaskWithoutDurationStartsAtTheNextWorkingTime(String start, String workStart, String workFinish) throws Exception {
		start(start);
		NormalTask gate = task(null, 0L), work = task(null, 8 * HOUR);
		link(gate, work, DependencyType.FS, 0L);
		assertSpan(start, start, gate);
		assertSpan(workStart, workFinish, work);
		assertEquals(0L, gate.getTotalSlack());
		assertAt(workFinish, project.getEnd());
	}

	/** The date can be outside working hours although the project starts inside them. */
	@Test
	void elapsedLagAndAFixedDateAlsoGiveOneDate() throws Exception {
		start("03T08:00");
		NormalTask work = task(null, 8 * HOUR), gate = task(null, 0L), fixed = task(null, 0L);
		link(work, gate, DependencyType.FS, Duration.setAsElapsed(HOUR));
		assertSpan("03T18:00", "03T18:00", gate);
		assertAt("03T18:00", project.getEnd());
		fixed.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.MSO, at("08T10:30"));
		project.recalculate();
		assertSpan("08T10:30", "08T10:30", fixed);
	}

	@Test
	void recordedProgressIsScheduledAsBefore() throws Exception {
		start(SUNDAY);
		NormalTask finished = task(null, 0L);
		project.recalculate();
		finished.setPercentComplete(1D);
		project.recalculate();
		assertSpan("03T08:00", "03T08:00", finished);
		// A started task that is not complete still waits for its predecessor.
		start("03T08:00");
		NormalTask work = task(null, 8 * HOUR), started = task(null, 0L);
		link(work, started, DependencyType.FS, 0L);
		started.setActualStart(at("03T08:00"));
		project.recalculate();
		assertSpan("03T08:00", "03T17:00", started);
	}

	/** Negative dates are those of the backward pass. */
	@Test
	void addingNothingToADayOffDoesNotPassAnyWorkingTime() {
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		for (boolean sooner : new boolean[] { true, false }) {
			assertAt("03T08:00", calendar.add(at(SUNDAY), 0L, sooner));
			assertAt("03T08:00", calendar.add(at("01T10:00"), 0L, sooner));
			assertEquals(0L, calendar.compare(calendar.add(at(SUNDAY), 0L, sooner), at(SUNDAY), false));
		}
		assertAt("07T17:00", -calendar.add(-at("09T10:00"), 0L, true));
	}

	private void start(String start) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		project = Project.createProject(ResourcePool.createRourcePool("zero duration", undo), undo);
		project.initialize(false, false);
		project.setStart(at(start));
		project.setStartConstraint(at(start));
	}

	private NormalTask task(Node parent, long duration) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(parent).getImpl();
		task.setDuration(duration);
		return task;
	}

	private void link(NormalTask from, NormalTask to, int type, long lag) throws Exception {
		project.recalculate();
		DependencyService.getInstance().newDependency(from, to, type, lag, this);
		project.recalculate();
	}

	private static long at(String dayAndTime) {
		return LocalDateTime.parse("2030-06-" + dayAndTime).toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	private static void assertSpan(String start, String finish, NormalTask task) {
		assertAt(start, task.getStart());
		assertAt(finish, task.getEnd());
	}

	/** Dates are compared as text, so that a failure can be read. */
	private static void assertAt(String expected, long actual) {
		assertEquals(LocalDateTime.parse("2030-06-" + expected), LocalDateTime.ofEpochSecond(actual / 1000L, 0, ZoneOffset.UTC));
	}
}
