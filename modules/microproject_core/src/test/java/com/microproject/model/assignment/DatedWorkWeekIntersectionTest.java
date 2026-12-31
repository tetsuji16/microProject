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
package com.microproject.model.assignment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.CalendarRecurrence;
import com.microproject.model.calendar.RecurringCalendarException;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkWeek;
import com.microproject.model.calendar.WorkWeekPeriod;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.SchedulingType;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #4037: dated work weeks must survive in the effective assignment calendar. */
class DatedWorkWeekIntersectionTest {
	private static final long HOUR = WorkCalendar.MILLIS_IN_HOUR;
	/** Monday 2030-06-03; the standard calendar works Monday to Friday, 08-12 and 13-17. */
	private static final long MONDAY = day("2030-06-03");

	private static long day(String date) {
		return Instant.parse(date + "T00:00:00Z").toEpochMilli();
	}

	/** A working day with the given start/end hour pairs; no pair means a day off. */
	private static WorkDay hours(int... pairs) {
		WorkingHours working = new WorkingHours();
		try {
			if (pairs.length == 0) working.setNonWorking();
			for (int i = 0; i < pairs.length; i += 2)
				working.setInterval(i / 2, pairs[i] * HOUR, pairs[i + 1] * HOUR);
		} catch (Exception exception) {
			throw new AssertionError(exception);
		}
		WorkDay result = new WorkDay();
		result.setWorkingHours(working);
		return result;
	}

	private static WorkWeekPeriod everyDay(String first, String last, WorkDay hours) {
		WorkWeek week = new WorkWeek();
		for (int i = 0; i < WorkWeek.DAYS_IN_WEEK; i++) week.setWeekDay(i, hours.clone());
		return new WorkWeekPeriod(first + "-" + last, day(first), day(last), week);
	}

	private static WorkingCalendar calendar(WorkWeekPeriod... periods) {
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		for (WorkWeekPeriod period : periods) calendar.addOrReplaceWorkWeekPeriod(period);
		return calendar;
	}

	private static void assertHours(WorkingCalendar left, WorkingCalendar right, String date, long expected)
			throws Exception {
		assertEquals(expected * HOUR, duration(left.intersectWith(right), date), date);
		assertEquals(expected * HOUR, duration(right.intersectWith(left), date), date + " reversed");
	}

	private static long duration(WorkCalendar calendar, String date) {
		return calendar.getConcreteInstance().getWorkDay(day(date)).getDuration();
	}

	@Test void oneDayClosureReachesANewAssignment() {
		Booking booking = book(true);
		try {
			WorkCalendar effective = booking.assignment.getEffectiveWorkCalendar();
			assertEquals(8 * HOUR, duration(effective, "2030-06-03"));
			assertEquals(0L, duration(effective, "2030-06-04"));
			assertEquals(8 * HOUR, duration(effective, "2030-06-05"));
		} finally {
			booking.project.dispose();
		}
	}

	@Test void aTaskSpanningTheClosedDayFinishesOneWorkingDayLater() {
		Booking open = book(false);
		Booking closed = book(true);
		try {
			assertEquals(day("2030-06-04") + 17 * HOUR, open.assignment.getEnd());
			assertEquals(day("2030-06-05") + 17 * HOUR, closed.assignment.getEnd());
			assertEquals(16 * HOUR, closed.assignment.getWork(null));
		} finally {
			open.project.dispose();
			closed.project.dispose();
		}
	}

	@Test void partlyOverlappingPeriodsOfBothSidesAreSegmented() throws Exception {
		var left = calendar(everyDay("2030-06-03", "2030-06-05", hours(8, 12)));
		var right = calendar(everyDay("2030-06-04", "2030-06-06", hours(10, 16)));
		assertHours(left, right, "2030-06-02", 0); // Sunday before both periods
		assertHours(left, right, "2030-06-03", 4); // left period only, 08-12
		assertHours(left, right, "2030-06-04", 2); // both, 10-12
		assertHours(left, right, "2030-06-05", 2); // both, last day of left
		assertHours(left, right, "2030-06-06", 5); // right only: 10-12 and 13-16
		assertHours(left, right, "2030-06-07", 8);
		assertHours(left, right, "2030-06-10", 8);
	}

	@Test void separatePeriodsLeaveTheGapOrdinary() throws Exception {
		var left = calendar(everyDay("2030-06-04", "2030-06-04", hours()), everyDay("2030-06-10", "2030-06-10", hours()));
		var right = calendar();
		assertHours(left, right, "2030-06-04", 0);
		assertHours(left, right, "2030-06-05", 8);
		assertHours(left, right, "2030-06-10", 0);
		assertHours(left, right, "2030-06-11", 8);
	}

	@Test void aNullWeekdayFallsBackToTheOrdinaryWeek() throws Exception {
		WorkWeek week = new WorkWeek();
		week.setWeekDay(2, hours()); // Tuesday only
		var left = calendar(new WorkWeekPeriod("Tuesday off", MONDAY, day("2030-06-07"), week));
		var right = calendar(everyDay("2030-06-05", "2030-06-05", hours(8, 12)));
		assertHours(left, right, "2030-06-03", 8);
		assertHours(left, right, "2030-06-04", 0);
		assertHours(left, right, "2030-06-05", 4);
		assertHours(left, right, "2030-06-06", 8);
	}

	@Test void aLaterStartingPeriodWinsOverAnInheritedOne() throws Exception {
		var base = calendar(everyDay("2030-06-03", "2030-06-07", hours(8, 12)));
		var derived = WorkingCalendar.getInstanceBasedOn(base);
		derived.addOrReplaceWorkWeekPeriod(everyDay("2030-06-04", "2030-06-04", hours()));
		var other = calendar();
		assertHours(derived, other, "2030-06-03", 4);
		assertHours(derived, other, "2030-06-04", 0);
		assertHours(derived, other, "2030-06-05", 4);
	}

	@Test void explicitAndRecurringExceptionsKeepPrecedenceOverDatedWeeks() throws Exception {
		for (boolean recurring : new boolean[] { false, true }) {
			// Exception 10-16 on Tuesday, opposite a dated 08-12 week: 10-12.
			var week = calendar(everyDay("2030-06-03", "2030-06-07", hours(8, 12)));
			var excepted = withException(calendar(), recurring, hours(10, 16));
			assertHours(week, excepted, "2030-06-04", 2);
			assertHours(week, excepted, "2030-06-05", 4);
			// Same side as the dated week: the exception replaces it, so 10-12 and 13-16.
			var sameSide = withException(calendar(everyDay("2030-06-03", "2030-06-07", hours(8, 12))),
				recurring, hours(10, 16));
			assertHours(sameSide, calendar(), "2030-06-04", 5);
			assertHours(sameSide, calendar(), "2030-06-05", 4);
			// A working exception reopens a day closed by the same side's dated week.
			var reopened = withException(calendar(everyDay("2030-06-03", "2030-06-07", hours())),
				recurring, hours(8, 12));
			assertHours(reopened, calendar(), "2030-06-04", 4);
			assertHours(reopened, calendar(), "2030-06-05", 0);
		}
	}

	private static WorkingCalendar withException(WorkingCalendar calendar, boolean recurring, WorkDay hours) {
		long tuesday = day("2030-06-04");
		WorkDay exception = new WorkDay(tuesday, tuesday);
		exception.setWorkingHours(hours.getWorkingHours());
		if (recurring)
			calendar.addOrReplaceRecurringException(new RecurringCalendarException(exception,
				CalendarRecurrence.daily(tuesday, 1, false, CalendarRecurrence.EndMode.AFTER_OCCURRENCES, tuesday, 1)));
		else
			calendar.addOrReplaceException(exception);
		return calendar;
	}

	private record Booking(Project project, Assignment assignment) {}

	/** A two-day task booked from Monday; the resource optionally takes Tuesday off by dated work week. */
	private Booking book(boolean tuesdayClosed) {
		var undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("Dated week", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long start = MONDAY + 8 * HOUR;
		project.setStart(start);
		project.setStartConstraint(start);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(start);
		task.setDuration(16 * HOUR);
		task.setSchedulingType(SchedulingType.Kind.FIXED_UNITS);
		task.setEffortDriven(false);
		task.setWorkCalendar(calendar());
		task.setIgnoreResourceCalendar(false);
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Resource");
		resource.setWorkCalendar(tuesdayClosed
			? calendar(everyDay("2030-06-04", "2030-06-04", hours())) : calendar());
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		project.recalculate();
		return new Booking(project, assignment);
	}
}
