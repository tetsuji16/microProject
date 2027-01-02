/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.datatype.Duration;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.Node;
import com.microproject.schedule.ConstraintType;
import com.microproject.schedule.ScheduleService;
import com.microproject.undo.DataFactoryUndoController;

/**
 * #4106: a project start outside working hours must not become the start of an automatic task. Days and times are
 * of June 2030: the 2nd is a Sunday, and the standard week works Monday to Friday, 08-12 and 13-17.
 */
class NonworkingProjectStartTest {
	private static final long HOUR = 3_600_000L;
	private static final String SUNDAY = "02T18:00", MONDAY = "03T08:00", TUESDAY = "04T08:00";

	private Project project;

	@ParameterizedTest
	@CsvSource({
		"02T18:00, 03T08:00", "03T00:00, 03T08:00", "03T12:00, 03T13:00", "03T17:00, 04T08:00", "07T17:30, 10T08:00",
		// A working instant is not touched, whatever its second.
		"03T08:00, 03T08:00", "03T09:30, 03T09:30", "03T11:59:59, 03T11:59:59", "03T08:00:00.500, 03T08:00:00.500"})
	void anAutomaticTaskStartsWhenWorkCanBegin(String projectStart, String expected) {
		start(projectStart);
		Node parentNode = project.createLocalTaskNode(null);
		NormalTask parent = (NormalTask) parentNode.getImpl();
		NormalTask child = task(parentNode);
		NormalTask plain = task(null);
		NormalTask assigned = task(null);
		Assignment assignment = assign(assigned, null);
		for (int i = 0; i < 2; i++) {
			project.recalculate();
			for (NormalTask task : new NormalTask[] { parent, child, plain, assigned })
				assertAt(expected, task.getStart());
			assertAt(expected, assignment.getStart());
			assertEquals(plain.getEnd(), assigned.getEnd());
			assertEquals(8 * HOUR, parent.getDurationMillis());
			assertEquals(8 * HOUR, assignment.getWork(null));
			assertAt(projectStart, project.getStart(), "the project keeps its own start");
			assertEquals(0L, plain.getTotalSlack());
		}
	}

	/** The calendar of the project, of the task or only of the resource can have working time when the project starts. */
	@ParameterizedTest
	@ValueSource(strings = { "project", "task", "resource" })
	void aCalendarThatWorksOnSundayEveningKeepsTheSundayStart(String owner) throws Exception {
		start(SUNDAY);
		WorkingCalendar evening = calendar("Sunday evening");
		day(evening, 0, 17, 23);
		if ("project".equals(owner)) project.setWorkCalendar(evening);
		NormalTask task = task(null);
		if ("task".equals(owner)) task.setWorkCalendar(evening);
		assign(task, "resource".equals(owner) ? evening : null);
		project.recalculate();
		assertAt(SUNDAY, task.getStart());
	}

	@Test
	void theFirstResourceToWorkDecidesTheStart() throws Exception {
		start(SUNDAY);
		WorkingCalendar absent = calendar("Off on Monday");
		day(absent, 1, 0, 0);
		NormalTask alone = task(null);
		Assignment late = assign(alone, absent);
		NormalTask shared = task(null);
		assign(shared, absent);
		assign(shared, null);
		project.recalculate();
		assertAt(TUESDAY, alone.getStart());
		assertAt(TUESDAY, late.getStart());
		assertAt("04T17:00", alone.getEnd());
		assertAt(MONDAY, shared.getStart());
		// A start inside the working time of the task is not moved to the calendar of its resource.
		project.setStart(at(MONDAY));
		project.setStartConstraint(at(MONDAY));
		project.recalculate();
		assertAt(MONDAY, alone.getStart());
		assertAt("04T17:00", alone.getEnd());
	}

	@Test
	void aHolidayOnTheFirstDayMovesUnstartedWorkOnly() {
		start(MONDAY);
		WorkingCalendar calendar = calendar("Own week");
		project.setWorkCalendar(calendar);
		NormalTask open = task(null);
		NormalTask started = task(null);
		Assignment assignment = assign(started, null);
		project.recalculate();
		started.setPercentComplete(0.75D);
		project.recalculate();
		CalendarService service = CalendarService.getInstance();
		WorkingCalendar edit = service.makeScratchCopy(calendar);
		WorkDay holiday = new WorkDay(at("03T00:00"), at("03T00:00"));
		holiday.setWorkingHours(new WorkingHours());
		edit.addOrReplaceException(holiday);
		assertTrue(service.commitCalendar(calendar, edit));
		project.recalculate();
		assertAt(TUESDAY, open.getStart());
		assertAt(MONDAY, started.getStart(), "recorded work does not move");
		assertAt(MONDAY, started.getActualStart());
		assertAt(MONDAY, assignment.getActualStart());
	}

	@ParameterizedTest
	@CsvSource({ "SNLT, 05T08:00, 02T18:00", "FNLT, 05T17:00, 02T18:00", "SNET, 02T12:00, 03T08:00", "MSO, 02T18:00, 02T18:00" })
	void aConstrainedTaskIsScheduledAsBefore(ConstraintType.Kind kind, String date, String expected) {
		start(SUNDAY);
		NormalTask task = task(null);
		task.setScheduleConstraint(kind, at(date));
		project.recalculate();
		assertAt(expected, task.getStart());
		assertAt("03T17:00", task.getEnd());
	}

	@Test
	void workThatIgnoresWorkingTimeKeepsTheProjectStart() {
		start(SUNDAY);
		NormalTask elapsed = task(null);
		elapsed.setRawDuration(Duration.setAsElapsed(24L * HOUR));
		NormalTask milestone = task(null);
		milestone.setDuration(0L);
		NormalTask manual = task(null);
		manual.setManuallyScheduled(true);
		manual.setManualDates(at("02T19:00"), at("03T17:00"));
		project.recalculate();
		assertAt(SUNDAY, elapsed.getStart());
		assertAt(SUNDAY, milestone.getStart());
		assertAt("02T19:00", manual.getStart());
	}

	@Test
	void aSplitTaskKeepsItsGapAndFinish() {
		start(MONDAY);
		NormalTask task = task(null);
		task.setDuration(16 * HOUR);
		project.recalculate();
		assertTrue(ScheduleService.getInstance().split(this, task, at(TUESDAY), at("06T08:00"), null));
		project.recalculate();
		assertAt("05T17:00", task.getEnd());
		project.setStart(at(SUNDAY));
		project.setStartConstraint(at(SUNDAY));
		for (int i = 0; i < 2; i++) {
			project.recalculate();
			assertAt(MONDAY, task.getStart());
			assertAt("05T17:00", task.getEnd());
		}
	}

	@Test
	void aSuccessorFollowsTheWorkingStart() throws Exception {
		start(SUNDAY);
		NormalTask first = task(null);
		NormalTask parallel = task(null);
		NormalTask next = task(null);
		project.recalculate();
		DependencyService.getInstance().newDependency(first, parallel, DependencyType.SS, 2 * HOUR, this);
		DependencyService.getInstance().newDependency(first, next, DependencyType.FS, 0L, this);
		project.recalculate();
		assertAt("03T10:00", parallel.getStart());
		assertAt(TUESDAY, next.getStart());
	}

	private void start(String projectStart) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		project = Project.createProject(ResourcePool.createRourcePool("nonworking start", undo), undo);
		project.initialize(false, false);
		project.setStart(at(projectStart));
		project.setStartConstraint(at(projectStart));
	}

	private NormalTask task(Node parent) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(parent).getImpl();
		task.setDuration(8 * HOUR);
		return task;
	}

	private Assignment assign(NormalTask task, WorkingCalendar calendar) {
		ResourceImpl worker = project.getResourcePool().newResourceInstance();
		if (calendar != null) worker.setWorkCalendar(calendar);
		return AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, this);
	}

	private static WorkingCalendar calendar(String name) {
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		calendar.setName(name);
		return calendar;
	}

	/** Gives a day of the week, Sunday being 0, one span of working time, or none. */
	private static void day(WorkingCalendar calendar, int day, int from, int to) throws Exception {
		WorkDay workDay = new WorkDay();
		WorkingHours hours = new WorkingHours();
		if (to > from) hours.setInterval(0, from * HOUR, to * HOUR);
		workDay.setWorkingHours(hours);
		calendar.setWeekDay(day, workDay);
	}

	private static long at(String dayAndTime) {
		return LocalDateTime.parse("2030-06-" + dayAndTime).toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	/** Dates are compared as text, so that a failure can be read. */
	private static void assertAt(String expected, long actual) {
		assertAt(expected, actual, null);
	}

	private static void assertAt(String expected, long actual, String message) {
		assertEquals(LocalDateTime.parse("2030-06-" + expected), LocalDateTime.ofEpochSecond(Math.floorDiv(actual, 1000L),
			(int) Math.floorMod(actual, 1000L) * 1_000_000, ZoneOffset.UTC), message);
	}
}
