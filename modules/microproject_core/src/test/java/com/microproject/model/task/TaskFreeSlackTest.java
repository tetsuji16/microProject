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
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Calendar;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.datatype.Duration;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkRangeException;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType.Kind;
import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;

class TaskFreeSlackTest {
	private static final long HOUR = 3_600_000L;
	private static final long POSITIVE_TOTAL_SLACK = 24 * HOUR;
	private static final LocalDate MONDAY = LocalDate.of(2026, 1, 5);
	private enum IneffectiveLink { DISABLED, INACTIVE_SUCCESSOR, INACTIVE_PREDECESSOR, UNRESOLVED_SUCCESSOR }

	@ParameterizedTest
	@EnumSource(IneffectiveLink.class)
	void ignoresStoredIneffectiveLinkWithoutRemovingIt(IneffectiveLink ineffective) {
		Project project = project(false);
		Task predecessor = task(project);
		Task successor = task(project);
		if (ineffective == IneffectiveLink.INACTIVE_SUCCESSOR)
			successor.setInactiveTask(true);
		if (ineffective == IneffectiveLink.INACTIVE_PREDECESSOR)
			predecessor.setInactiveTask(true);
		windows(predecessor, at(MONDAY, 8), at(MONDAY, 10), POSITIVE_TOTAL_SLACK);
		windows(successor, at(MONDAY, 10), at(MONDAY, 14), 0);
		long withoutLink = predecessor.getFreeSlack();
		assertEquals(POSITIVE_TOTAL_SLACK, withoutLink, "the no-link control needs positive slack");

		Dependency link = Dependency.getInstance(predecessor,
			ineffective == IneffectiveLink.UNRESOLVED_SUCCESSOR ? null : successor);
		if (ineffective == IneffectiveLink.UNRESOLVED_SUCCESSOR)
			predecessor.getSuccessorList().add(link);
		else
			link.updateDependencyLists();
		if (ineffective == IneffectiveLink.DISABLED)
			link.setDisabled(true);

		assertEquals(withoutLink, predecessor.getFreeSlack(), "non-scheduling links must not consume free slack");
		assertEquals(withoutLink, predecessor.getTotalSlack(), "this does not change total slack");
		assertTrue(predecessor.getSuccessorList().contains(link), "do not remove stored links or placeholders");
		if (ineffective != IneffectiveLink.UNRESOLVED_SUCCESSOR)
			assertTrue(successor.getPredecessorList().contains(link));
		assertFalse(TaskPathAnalyzer.isDriving(link));
		if (ineffective == IneffectiveLink.INACTIVE_SUCCESSOR || ineffective == IneffectiveLink.INACTIVE_PREDECESSOR)
			assertEquals(Set.of(successor), TaskPathAnalyzer.path(predecessor, TaskPathAnalyzer.Kind.SUCCESSORS),
				"structural path discovery still sees enabled inactive links");
	}

	@ParameterizedTest
	@CsvSource({"FS, 2", "FF, 5", "SS, 4", "SF, 7"})
	void activeRelationsUseTheSameAnchorsAndInverseWorkingLag(Kind kind, int hours) {
		Project project = project(false);
		Task predecessor = task(project);
		Task successor = task(project);
		windows(predecessor, at(MONDAY, 8), at(MONDAY, 10), POSITIVE_TOTAL_SLACK);
		windows(successor, at(MONDAY, 14), at(MONDAY, 17), 0);
		link(predecessor, successor, kind, HOUR);

		assertEquals(hours * HOUR, predecessor.getFreeSlack());
	}

	@Test
	void aValidLinkCannotIncreaseFreeSlackAboveTotalSlack() {
		Project project = project(false);
		Task predecessor = task(project);
		Task successor = task(project);
		windows(predecessor, at(MONDAY, 8), at(MONDAY, 10), HOUR);
		windows(successor, at(MONDAY, 14), at(MONDAY, 17), 0);
		link(predecessor, successor, Kind.FS, HOUR);

		assertEquals(HOUR, predecessor.getFreeSlack());
	}

	@Test
	void anEffectiveSuccessorStillLimitsSlackAlongsideADisabledLink() {
		Project project = project(false);
		Task predecessor = task(project);
		Task activeSuccessor = task(project);
		Task disabledSuccessor = task(project);
		windows(predecessor, at(MONDAY, 8), at(MONDAY, 10), POSITIVE_TOTAL_SLACK);
		windows(activeSuccessor, at(MONDAY, 14), at(MONDAY, 17), 0);
		windows(disabledSuccessor, at(MONDAY, 10), at(MONDAY, 14), 0);
		link(predecessor, activeSuccessor, Kind.FS, HOUR);
		Dependency disabled = link(predecessor, disabledSuccessor, Kind.FS, 0);
		disabled.setDisabled(true);

		assertEquals(2 * HOUR, predecessor.getFreeSlack());
		disabled.setDisabled(false);
		assertEquals(0, predecessor.getFreeSlack(), "re-enabling the original link restores its effect");
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void crossProjectAndExternalSuccessorsKeepUsingPredecessorCalendar(boolean external) {
		Task predecessor = task(project(false));
		Task successor = task(project(true)); // 24-hour calendar must not replace the predecessor's calendar.
		successor.setExternal(external);
		LocalDate friday = MONDAY.plusDays(4);
		LocalDate nextMonday = MONDAY.plusWeeks(1);
		windows(predecessor, at(friday, 13), at(friday, 15), POSITIVE_TOTAL_SLACK);
		windows(successor, at(nextMonday, 9), at(nextMonday, 11), 0);
		Dependency link = link(predecessor, successor, Kind.FS, Duration.setAsElapsed(8 * HOUR));

		assertTrue(link.isCrossProject());
		assertEquals(66 * HOUR, successor.getEffectiveWorkCalendar().compare(at(nextMonday, 9), at(friday, 15), false));
		assertEquals(2 * HOUR, predecessor.getFreeSlack(), "the inverse elapsed lag crosses the weekend");
		link.setLag(8 * HOUR);
		assertEquals(-5 * HOUR, predecessor.getFreeSlack(), "an ordinary working lag has a different result");
	}

	@Test
	void realRecalculationKeepsSlackWhenAStoredLinkStopsScheduling() throws Exception {
		Project project = project(false);
		Task predecessor = scheduledTask(project, "Two-hour task", 2);
		Task successor = scheduledTask(project, "Alternative", 1);
		scheduledTask(project, "Independent project finish", 40);
		successor.setManualDates(at(MONDAY, 10), at(MONDAY, 11));
		project.recalculate();
		long unlinked = predecessor.getTotalSlack();
		assertEquals(38 * HOUR, unlinked);
		assertEquals(unlinked, predecessor.getFreeSlack());
		assertEquals(predecessor.getEarlyFinish(), successor.getEarlyStart());

		Dependency link = DependencyService.getInstance().newDependency(predecessor, successor, Kind.FS, 0, this);
		project.recalculate();
		assertEquals(0, predecessor.getFreeSlack());

		successor.setInactiveTask(true);
		project.recalculate();
		assertEquals(unlinked, predecessor.getTotalSlack());
		assertEquals(unlinked, predecessor.getFreeSlack());

		successor.setInactiveTask(false);
		link.setDisabled(true);
		project.recalculate();
		assertEquals(unlinked, predecessor.getTotalSlack());
		assertEquals(unlinked, predecessor.getFreeSlack());
		assertTrue(predecessor.getSuccessorList().contains(link));
		assertTrue(successor.getPredecessorList().contains(link));
	}

	private static Task scheduledTask(Project project, String name, int hours) {
		Task task = (Task) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(hours * HOUR);
		return task;
	}

	private static Project project(boolean continuous) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("free slack fixture", undo), undo);
		project.initialize(false, false);
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		if (continuous) {
			var workDay = new WorkDay();
			try {
				workDay.getWorkingHours().setInterval(0, WorkingHours.hourTime(0), WorkingHours.hourTime(0));
			} catch (WorkRangeException failure) {
				throw new AssertionError(failure);
			}
			for (int day = Calendar.SUNDAY - 1; day <= Calendar.SATURDAY - 1; day++)
				calendar.setWeekDay(day, workDay);
		}
		project.setWorkCalendar(calendar);
		project.setStart(at(MONDAY, 8));
		project.setStartConstraint(at(MONDAY, 8));
		return project;
	}

	private static Task task(Project project) {
		var value = new NormalTask(project);
		project.connectTask(value);
		return value;
	}

	private static void windows(Task task, long start, long finish, long totalSlack) {
		// Settle any lazy backward pass before pinning the controlled schedule windows.
		task.getTotalSlack();
		task.getEarlySchedule().setStart(start);
		task.getEarlySchedule().setFinish(finish);
		task.getLateSchedule().setStart(task.getEffectiveWorkCalendar().add(start, totalSlack, false));
		task.getLateSchedule().setFinish(task.getEffectiveWorkCalendar().add(finish, totalSlack, false));
	}

	private static Dependency link(Task from, Task to, Kind kind, long lag) {
		Dependency dependency = Dependency.getInstance(from, to, kind, lag);
		dependency.updateDependencyLists();
		return dependency;
	}

	private static long at(LocalDate day, int hour) {
		// Model dates store floating project time as GMT-read milliseconds.
		return day.atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
	}
}
