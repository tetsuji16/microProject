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

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.function.LongSupplier;

import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.undo.DataFactoryUndoController;

class TaskIntervalMoveTest {
	private static final long MILLIS_IN_HOUR = 60L * 60L * 1000L;

	private final WorkCalendar calendar = newCalendar();
	private final long start = workingStart();
	private final long finish = calendar.add(start, 4L * MILLIS_IN_HOUR, false);
	private final ScheduleInterval bar = new ScheduleInterval(start, finish);

	@Test
	void movingAMilestoneReturnsTheRequestedWorkingStart() {
		long requested = calendar.add(start, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(requested, requested, new ScheduleInterval(start, start),
			start, start, true, false, neverConsulted(), calendar);

		assertEquals(TaskIntervalMove.Kind.MILESTONE, plan.kind());
		assertEquals(requested, plan.start());
		assertEquals(requested, plan.end(), "a milestone keeps a zero-length span");
	}

	@Test
	void requestingTheCurrentMilestoneStartNeedsNoUpdate() {
		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(start, start, new ScheduleInterval(start, start),
			start, start, true, false, neverConsulted(), calendar);

		assertEquals(TaskIntervalMove.Kind.NO_CHANGE, plan.kind());
	}

	@Test
	void aZeroLengthBarIsTreatedAsAMilestoneEvenWhenTheTaskIsNotOne() {
		long requested = calendar.add(start, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(requested, requested, new ScheduleInterval(start, start),
			start, finish, false, false, neverConsulted(), calendar);

		assertEquals(TaskIntervalMove.Kind.MILESTONE, plan.kind());
	}

	@Test
	void movingAnUnassignedLeafSchedulesTheRequestedSpan() {
		long requestedStart = calendar.add(start, MILLIS_IN_HOUR, false);
		long requestedFinish = calendar.add(finish, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(requestedStart, requestedFinish, bar, start, finish,
			false, true, neverConsulted(), calendar);

		assertEquals(TaskIntervalMove.Kind.LEAF_SCHEDULE, plan.kind());
		assertEquals(requestedStart, plan.start());
		assertEquals(requestedFinish, plan.end());
	}

	@Test
	void anUnassignedLeafRequestedAtItsCurrentSpanNeedsNoUpdate() {
		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(start, finish, bar, start, finish, false, true,
			neverConsulted(), calendar);

		assertEquals(TaskIntervalMove.Kind.NO_CHANGE, plan.kind());
	}

	@Test
	void aCrossedRequestThatKeepsTheStartCollapsesTheBarToItsEnd() {
		long requestedFinish = calendar.add(start, -MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(start, requestedFinish, bar, start, finish, false, true,
			neverConsulted(), calendar);

		long expectedCollapse = CalendarOption.getInstance().makeValidEnd(requestedFinish, false);

		assertEquals(TaskIntervalMove.Kind.LEAF_SCHEDULE, plan.kind());
		assertEquals(expectedCollapse, plan.start());
		assertEquals(expectedCollapse, plan.end());
	}

	@Test
	void aCrossedRequestThatMovesTheStartCollapsesTheBarToItsStart() {
		long requestedStart = calendar.add(start, MILLIS_IN_HOUR, false);
		long requestedFinish = calendar.add(start, -MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(requestedStart, requestedFinish, bar, start, finish,
			false, true, neverConsulted(), calendar);

		assertEquals(TaskIntervalMove.Kind.LEAF_SCHEDULE, plan.kind());
		assertEquals(requestedStart, plan.start());
		assertEquals(requestedStart, plan.end());
	}

	@Test
	void draggingTheFirstAssignmentBarShiftsTheWholeTaskByTheSameAmount() {
		long requestedStart = calendar.add(start, 2L * MILLIS_IN_HOUR, false);
		long requestedFinish = calendar.add(finish, 2L * MILLIS_IN_HOUR, false);
		long shift = calendar.compare(requestedStart, start, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(requestedStart, requestedFinish, bar, start, finish,
			false, false, () -> start, calendar);

		assertEquals(TaskIntervalMove.Kind.TASK_SHIFT, plan.kind());
		assertEquals(calendar.add(start, shift, false), plan.start());
		assertEquals(calendar.add(finish, shift, false), plan.end(), "the task keeps its duration");
	}

	@Test
	void changingOnlyTheFinishMovesTheAssignmentsInsteadOfTheTask() {
		long requestedFinish = calendar.add(finish, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(start, requestedFinish, bar, start, finish, false, false,
			() -> start, calendar);

		assertEquals(TaskIntervalMove.Kind.ASSIGNMENT_DRAG, plan.kind());
		assertEquals(start, plan.start());
		assertEquals(requestedFinish, plan.end());
	}

	@Test
	void anAssignmentDrivenBarRequestedAtItsCurrentSpanNeedsNoUpdate() {
		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(start, finish, bar, start, finish, false, false,
			() -> start, calendar);

		assertEquals(TaskIntervalMove.Kind.NO_CHANGE, plan.kind());
	}

	@Test
	void aZeroDurationRequestAtTheCurrentStartCollapsesTheAssignedBar() {
		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(start, start, bar, start, finish, false, false,
			() -> start, calendar);

		assertEquals(TaskIntervalMove.Kind.ASSIGNMENT_DRAG, plan.kind());
		assertEquals(start, plan.start());
		assertEquals(start, plan.end(), "a zero-duration request keeps a zero-length span");
	}

	private static LongSupplier neverConsulted() {
		return () -> {
			throw new AssertionError("a milestone or unassigned leaf must not scan assignments");
		};
	}

	private static WorkCalendar newCalendar() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		return task.getEffectiveWorkCalendar();
	}

	private long workingStart() {
		GregorianCalendar day = new GregorianCalendar(2026, Calendar.JANUARY, 5, 8, 0, 0);
		day.set(Calendar.MILLISECOND, 0);
		return calendar.adjustInsideCalendar(day.getTimeInMillis(), false);
	}
}
