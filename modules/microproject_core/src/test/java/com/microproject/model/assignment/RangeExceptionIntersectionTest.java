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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.SchedulingType;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;

/** Issue #2387: a multi-day resource exception must cover every day of an assignment calendar. */
class RangeExceptionIntersectionTest {
	private static final long HOUR = WorkCalendar.MILLIS_IN_HOUR;
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	private final AssignmentService service = AssignmentService.getInstance();

	private record Result(long start, long end, long work) {}

	private enum Holidays { RANGE, SINGLE_DAYS, NONE }

	private static WorkingCalendar resourceCalendar(Holidays holidays) {
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		long monday = DateTime.dayFloor(MONDAY);
		long tuesday = DateTime.nextDay(monday);
		if (holidays == Holidays.RANGE) {
			WorkDay range = new WorkDay(monday, tuesday);
			range.getWorkingHours().setNonWorking();
			calendar.addOrReplaceException(range);
		} else if (holidays == Holidays.SINGLE_DAYS) {
			for (long day : new long[] { monday, tuesday }) {
				WorkDay single = new WorkDay(day, day);
				single.getWorkingHours().setNonWorking();
				calendar.addOrReplaceException(single);
			}
		}
		return calendar;
	}

	@Test
	void intersectionKeepsEveryDayOfARangeException() throws Exception {
		WorkingCalendar task = WorkingCalendar.getStandardBasedInstance();
		long monday = DateTime.dayFloor(MONDAY);
		long tuesday = DateTime.nextDay(monday);
		long wednesday = DateTime.nextDay(tuesday);
		for (Holidays holidays : new Holidays[] { Holidays.RANGE, Holidays.SINGLE_DAYS }) {
			WorkingCalendar resource = resourceCalendar(holidays);
			for (WorkingCalendar intersection : new WorkingCalendar[] { task.intersectWith(resource), resource.intersectWith(task) }) {
				assertFalse(intersection.getConcreteInstance().getWorkDay(monday).getWorkingHours().hasHours(), holidays + " Monday");
				assertFalse(intersection.getConcreteInstance().getWorkDay(tuesday).getWorkingHours().hasHours(), holidays + " Tuesday");
				assertTrue(intersection.getConcreteInstance().getWorkDay(wednesday).getWorkingHours().hasHours(), holidays + " Wednesday");
			}
		}
	}

	@Test
	void rangeExceptionReachesTheAssignmentWithAnExplicitTaskCalendar() {
		Result range = schedule(Holidays.RANGE, true, false);
		Result single = schedule(Holidays.SINGLE_DAYS, true, false);
		Result noTaskCalendar = schedule(Holidays.RANGE, false, false);
		assertEquals(single, range, "a Monday-Tuesday range must schedule like two single-day holidays");
		assertEquals(single, noTaskCalendar, "an explicit task calendar must not change the result");
		assertEquals(Instant.parse("2030-06-05T12:00:00Z").toEpochMilli(), range.end(),
			"the holidays push the 4 hours to Wednesday: " + Instant.ofEpochMilli(range.end()));
		assertEquals(4L * HOUR, range.work());
	}

	@Test
	void ignoringResourceCalendarsAndOrdinaryWeeksAreUnchanged() {
		Result ignored = schedule(Holidays.RANGE, true, true);
		Result plain = schedule(Holidays.NONE, true, false);
		assertEquals(plain, ignored, "ignore-resource-calendar keeps the task calendar only");
		assertTrue(plain.start() < DateTime.nextDay(DateTime.dayFloor(MONDAY)), "an ordinary week starts on Monday");
	}

	private Result schedule(Holidays holidays, boolean explicitTaskCalendar, boolean ignoreResourceCalendar) {
		var undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("Range exception", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(MONDAY);
		task.setDuration(4L * HOUR);
		task.setSchedulingType(SchedulingType.Kind.FIXED_UNITS);
		task.setEffortDriven(false);
		if (explicitTaskCalendar) task.setWorkCalendar(WorkingCalendar.getStandardBasedInstance());
		task.setIgnoreResourceCalendar(ignoreResourceCalendar);
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Resource");
		resource.setWorkCalendar(resourceCalendar(holidays));
		Assignment assignment = service.newAssignment(task, resource, 1D, 0L, this);
		project.recalculate();
		Result result = new Result(assignment.getStart(), assignment.getEnd(), assignment.getWork(null));
		project.dispose();
		return result;
	}
}
