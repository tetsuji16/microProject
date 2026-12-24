/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.schedule;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;

/** A six-day assignment delayed by one day spans seven days, in whichever direction the dates are found (#3079). */
class AssignmentDelayRecalculationTest {

	private static final long DAY = CalendarOption.getInstance().getMillisPerDay();

	private final Project project = newProject();

	@Test
	void finishNoEarlierThanEndsOnTheConstraintDate() {
		NormalTask task = delayedTask();
		task.setScheduleConstraint(ConstraintType.Kind.FNET, utc("2026-12-23T17:00"));
		assertStaysAt(task, "2026-12-15T08:00", "2026-12-23T17:00");
	}

	/** Two resources share the work, three days each, so the delayed one needs four days. */
	@Test
	void finishNoEarlierThanEndsTheLatestAssignmentOnTheConstraintDate() {
		NormalTask task = delayedTask();
		assign(task, 0L);
		task.setScheduleConstraint(ConstraintType.Kind.FNET, utc("2026-12-23T17:00"));
		assertStaysAt(task, "2026-12-18T08:00", "2026-12-23T17:00");
	}

	/** The delay lies before the finished work, so only the remaining work is placed before the finish. */
	@Test
	void finishNoEarlierThanEndsAStartedTaskOnTheConstraintDate() {
		NormalTask task = delayedTask();
		task.setPercentComplete(0.5D);
		task.setScheduleConstraint(ConstraintType.Kind.FNET, utc("2026-12-23T17:00"));
		project.recalculate();
		assertEquals(utc("2026-12-23T17:00"), task.getEnd());
	}

	@Test
	void finishNoLaterThanEndsOnTheConstraintDate() throws Exception {
		NormalTask predecessor = task(15L);
		NormalTask task = delayedTask();
		DependencyService.getInstance().newDependency(predecessor, task, DependencyType.FS, 0L, this);
		task.setScheduleConstraint(ConstraintType.Kind.FNLT, utc("2026-12-23T17:00"));
		assertStaysAt(task, "2026-12-15T08:00", "2026-12-23T17:00");
	}

	/** Both links ask for a finish of 12/18. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void finishLinksEndTheSuccessorOnTheRequiredDate(boolean fromStart) throws Exception {
		NormalTask predecessor = task(fromStart ? 2L : 10L);
		if (fromStart) predecessor.setScheduleConstraint(ConstraintType.Kind.SNET, utc("2026-12-21T08:00"));
		NormalTask task = delayedTask();
		DependencyService.getInstance().newDependency(predecessor, task, fromStart ? DependencyType.SF : DependencyType.FF, 0L, this);
		assertStaysAt(task, "2026-12-10T08:00", "2026-12-18T17:00");
	}

	@Test
	void lateStartIncludesTheDelay() {
		task(15L);
		NormalTask task = delayedTask();
		project.recalculate();
		assertLateDates(task, "2026-12-17T08:00", "2026-12-25T17:00");
	}

	/** SS and SNLT turn a late start into a late finish. */
	@ParameterizedTest
	@CsvSource({ "SS", "SNLT" })
	void lateFinishFromALateStartIncludesTheDelay(String limit) throws Exception {
		NormalTask successor = task(15L);
		NormalTask task = delayedTask();
		if ("SS".equals(limit))
			DependencyService.getInstance().newDependency(task, successor, DependencyType.SS, 0L, this);
		else
			task.setScheduleConstraint(ConstraintType.Kind.SNLT, task.getStart());
		project.recalculate();
		assertLateDates(task, "2026-12-07T08:00", "2026-12-15T17:00");
	}

	private void assertStaysAt(NormalTask task, String start, String finish) {
		for (int pass = 0; pass < 2; pass++) {
			project.recalculate();
			assertEquals(start + " - " + finish, dateTime(task.getStart()) + " - " + dateTime(task.getEnd()));
		}
	}

	private static void assertLateDates(NormalTask task, String start, String finish) {
		assertEquals(start + " - " + finish, dateTime(task.getLateStart()) + " - " + dateTime(task.getLateFinish()));
	}

	private NormalTask delayedTask() {
		NormalTask task = task(6L);
		assign(task, DAY);
		project.recalculate();
		return task;
	}

	private NormalTask task(long days) {
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(days * DAY);
		task.setManuallyScheduled(false);
		project.recalculate();
		return task;
	}

	private void assign(NormalTask task, long delay) {
		AssignmentService.getInstance().newAssignment(task, project.getResourcePool().newResourceInstance(), 1.0D, delay, this);
	}

	private static Project newProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("test", undo), undo);
		project.initialize(false, false);
		long start = CalendarOption.getInstance().makeValidStart(
			LocalDate.parse("2026-12-07").atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), true);
		project.setStart(start);
		project.setStartConstraint(start);
		return project;
	}

	private static LocalDateTime dateTime(long millis) {
		return LocalDateTime.ofEpochSecond(millis / 1000L, 0, ZoneOffset.UTC);
	}

	private static long utc(String dateTime) {
		return LocalDateTime.parse(dateTime).toInstant(ZoneOffset.UTC).toEpochMilli();
	}
}
