/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;

import com.microproject.options.CalendarOption;
import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;

class TaskMoveServiceTest {
	@Test
	void autoScheduledTaskGetsStartNoEarlierThanConstraintAtTheShiftedStart() {
		Project project = project();
		NormalTask task = task(project, "Auto");
		project.recalculate();
		long start = task.getStart();
		ConstraintType.Kind initialKind = task.getConstraintTypeKind();
		long initialConstraintDate = task.getConstraintDate();
		long expected = project.getWorkCalendar().add(start, day() * 5L, false);

		var result = new TaskMoveService().moveByWorkingDays(project, List.of(task), TaskMoveService.WEEK);

		assertEquals(1, result.changedCount());
		assertEquals(ConstraintType.Kind.SNET, task.getConstraintTypeKind());
		assertEquals(expected, task.getConstraintDate());
		assertEquals(expected, task.getStart());
		assertFalse(task.isManuallyScheduled());

		result.change().undo();
		assertEquals(start, task.getStart());
		assertEquals(initialKind, task.getConstraintTypeKind());
		assertEquals(initialConstraintDate, task.getConstraintDate());
		result.change().redo();
		assertEquals(expected, task.getStart());
	}

	@Test
	void manuallyScheduledTaskShiftsStartAndFinishAndKeepsDuration() {
		Project project = project();
		NormalTask task = task(project, "Manual");
		ConstraintType.Kind initialKind = task.getConstraintTypeKind();
		long start = project.getWorkCalendar().add(project.getStart(), day() * 3L, false);
		long finish = project.getWorkCalendar().add(start, day() * 2L, false);
		task.setManualDates(start, finish);
		project.recalculate();
		long duration = task.getEffectiveWorkCalendar().compare(task.getEnd(), task.getStart(), false);

		var result = new TaskMoveService().moveByWorkingDays(project, List.of(task), TaskMoveService.DAY);

		assertEquals(1, result.changedCount());
		assertTrue(task.isManuallyScheduled());
		assertEquals(project.getWorkCalendar().add(start, day(), false), task.getStart());
		assertEquals(duration, task.getEffectiveWorkCalendar().compare(task.getEnd(), task.getStart(), false));
		assertEquals(initialKind, task.getConstraintTypeKind());

		result.change().undo();
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
	}

	@Test
	void movingBackShiftsEarlierAndZeroOrSummaryTargetsChangeNothing() {
		Project project = project();
		NormalTask task = task(project, "Back");
		long start = project.getWorkCalendar().add(project.getStart(), day() * 10L, false);
		task.setManualDates(start, project.getWorkCalendar().add(start, day(), false));
		project.recalculate();

		var back = new TaskMoveService().moveByWorkingDays(project, List.of(task), -TaskMoveService.WEEK);
		assertEquals(1, back.changedCount());
		assertEquals(project.getWorkCalendar().add(start, -day() * 5L, false), task.getStart());

		var none = new TaskMoveService().moveByWorkingDays(project, List.of(task), 0);
		assertFalse(none.change().hasChanged());
		assertEquals(0, new TaskMoveService().moveByWorkingDays(project, List.of(), 1).changedCount());
	}

	// Issue #1847: a one-day move uses the working day of the task's calendar, not the application-wide 8 hours.
	@ParameterizedTest(name = "{0}:00-{1}:00, manual={2}")
	@CsvSource({ "9, 15, true", "9, 15, false", "8, 16, true", "8, 16, false" })
	void movingOneDayKeepsTheStartTimeOnTheNextWorkingDay(int startHour, int endHour, boolean manual) throws Exception {
		long hour = 60L * 60L * 1000L;
		long hoursPerDay = endHour - startHour;
		Project project = project();
		project.setDurationDefaults(new DurationDefaults(hoursPerDay * 60.0D, hoursPerDay * 300.0D, 20.0D,
			TimeUnit.HOURS, TimeUnit.HOURS));
		WorkingCalendar calendar = WorkingCalendar.getInstanceBasedOn(project.getWorkCalendar());
		calendar.setName("Move calendar");
		for (int weekDay = 0; weekDay < 7; weekDay++) {
			WorkDay derived = calendar.getDerivedWeekDay(weekDay);
			if (derived == null || !derived.isWorking())
				continue;
			WorkingHours hours = new WorkingHours();
			hours.setInterval(0, WorkingHours.hourTime(startHour), WorkingHours.hourTime(endHour));
			WorkDay workDay = new WorkDay();
			workDay.setWorkingHours(hours);
			calendar.setWeekDay(weekDay, workDay);
		}
		NormalTask task = task(project, "Move");
		task.setWorkCalendar(calendar);
		long monday = com.microproject.util.DateTime.calendarInstance(2030, java.util.Calendar.JUNE, 3).getTimeInMillis();
		long mondayStart = monday + startHour * hour;
		long tuesdayStart = mondayStart + 24L * hour;
		long nextMondayStart = mondayStart + 7L * 24L * hour;
		if (manual) {
			task.setManualDates(mondayStart, mondayStart + hoursPerDay * hour);
		} else {
			task.setDuration(hoursPerDay * hour);
			task.setScheduleConstraint(ConstraintType.Kind.SNET, mondayStart);
		}
		project.recalculate();
		assertEquals(mondayStart, task.getStart());
		long duration = task.getEffectiveWorkCalendar().compare(task.getEnd(), task.getStart(), false);
		ConstraintType.Kind kind = task.getConstraintTypeKind();

		new TaskMoveService().moveByWorkingDays(project, List.of(task), TaskMoveService.DAY);
		assertEquals(tuesdayStart, task.getStart(), "one day moves Monday " + startHour + ":00 to Tuesday " + startHour + ":00");
		assertEquals(duration, task.getEffectiveWorkCalendar().compare(task.getEnd(), task.getStart(), false));
		assertEquals(manual, task.isManuallyScheduled());
		assertEquals(manual ? kind : ConstraintType.Kind.SNET, task.getConstraintTypeKind());

		new TaskMoveService().moveByWorkingDays(project, List.of(task), -TaskMoveService.DAY);
		assertEquals(mondayStart, task.getStart());
		new TaskMoveService().moveByWorkingDays(project, List.of(task), TaskMoveService.WEEK);
		assertEquals(nextMondayStart, task.getStart(), "a week moves five working days");
		assertEquals(duration, task.getEffectiveWorkCalendar().compare(task.getEnd(), task.getStart(), false));
	}

	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("move-test", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask task(Project project, String name) {
		NormalTask task = new NormalTask(project);
		task.setName(name);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(day());
		return task;
	}

	private static long day() {
		return CalendarOption.getInstance().getMillisPerDay();
	}

	// Issue #1956: a working day moves to the same time into the next working day, even when the days differ in length.
	@Test
	void movingWorkingDaysKeepsTheTimeIntoTheDayOnACalendarWithAShortDay() throws Exception {
		long hour = 60L * 60L * 1000L;
		Project project = project();
		WorkingCalendar calendar = WorkingCalendar.getInstanceBasedOn(project.getWorkCalendar());
		calendar.setName("Short Tuesday");
		for (int weekDay = 1; weekDay <= 3; weekDay++) {
			WorkingHours hours = new WorkingHours();
			hours.setInterval(0, WorkingHours.hourTime(9), WorkingHours.hourTime(weekDay == 2 ? 13 : 17));
			WorkDay workDay = new WorkDay();
			workDay.setWorkingHours(hours);
			calendar.setWeekDay(weekDay, workDay);
		}
		long monday = com.microproject.util.DateTime.calendarInstance(2030, java.util.Calendar.JUNE, 3).getTimeInMillis();
		long tuesday = monday + 24L * hour;
		long wednesday = tuesday + 24L * hour;

		assertEquals(tuesday + 10L * hour, TaskMoveService.moveWorkingDays(calendar, monday + 10L * hour, 1));
		assertEquals(wednesday + 10L * hour, TaskMoveService.moveWorkingDays(calendar, monday + 10L * hour, 2));
		assertEquals(tuesday + 10L * hour, TaskMoveService.moveWorkingDays(calendar, wednesday + 10L * hour, -1));
		assertEquals(monday + 10L * hour, TaskMoveService.moveWorkingDays(calendar, wednesday + 10L * hour, -2));
		assertEquals(wednesday + 15L * hour, TaskMoveService.moveWorkingDays(calendar, monday + 15L * hour, 2),
			"15:00 (six working hours in) moves to 15:00 two working days later");
		assertEquals(tuesday + 9L * hour, TaskMoveService.moveWorkingDays(calendar, monday + 15L * hour, 1),
			"a four-hour Tuesday has no 15:00, so the move lands at the start of Tuesday, not on Wednesday");
	}
}
