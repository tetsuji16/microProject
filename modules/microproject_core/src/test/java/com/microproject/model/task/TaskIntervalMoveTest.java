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
import com.microproject.schedule.IntervalDragRequest;
import com.microproject.schedule.IntervalIdentity;
import com.microproject.schedule.IntervalRole;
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

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(move(), requested, requested, new ScheduleInterval(start, start),
			start, start, true, false, neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.MILESTONE, plan.kind());
		assertEquals(requested, plan.start());
		assertEquals(requested, plan.end(), "a milestone keeps a zero-length span");
	}

	@Test
	void requestingTheCurrentMilestoneStartNeedsNoUpdate() {
		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(move(), start, start, new ScheduleInterval(start, start),
			start, start, true, false, neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.NO_CHANGE, plan.kind());
	}

	@Test
	void aZeroLengthBarIsTreatedAsAMilestoneEvenWhenTheTaskIsNotOne() {
		long requested = calendar.add(start, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(move(), requested, requested, new ScheduleInterval(start, start),
			start, finish, false, false, neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.MILESTONE, plan.kind());
	}

	@Test
	void movingAnUnassignedLeafSchedulesTheRequestedSpan() {
		long requestedStart = calendar.add(start, MILLIS_IN_HOUR, false);
		long requestedFinish = calendar.add(finish, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(move(), requestedStart, requestedFinish, bar, start, finish,
			false, true, neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.LEAF_SCHEDULE, plan.kind());
		assertEquals(requestedStart, plan.start());
		assertEquals(requestedFinish, plan.end());
	}

	@Test
	void anUnassignedLeafRequestedAtItsCurrentSpanNeedsNoUpdate() {
		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(move(), start, finish, bar, start, finish, false, true,
			neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.NO_CHANGE, plan.kind());
	}

	@Test
	void aCrossedRequestThatKeepsTheStartCollapsesTheBarToItsEnd() {
		long requestedFinish = calendar.add(start, -MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(resizeEnd(), start, requestedFinish, bar, start, finish, false, true,
			neverConsulted(), calendar, ProjectContext.detached());

		long expectedCollapse = ProjectContext.detached().makeValidEnd(requestedFinish, false);

		assertEquals(TaskIntervalMove.Kind.LEAF_SCHEDULE, plan.kind());
		assertEquals(expectedCollapse, plan.start());
		assertEquals(expectedCollapse, plan.end());
	}

	@Test
	void aCrossedRequestThatMovesTheStartCollapsesTheBarToItsStart() {
		long requestedStart = calendar.add(start, MILLIS_IN_HOUR, false);
		long requestedFinish = calendar.add(start, -MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(move(), requestedStart, requestedFinish, bar, start, finish,
			false, true, neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.LEAF_SCHEDULE, plan.kind());
		assertEquals(requestedStart, plan.start());
		assertEquals(requestedStart, plan.end());
	}

	@Test
	void draggingTheFirstAssignmentBarShiftsTheWholeTaskByTheSameAmount() {
		long requestedStart = calendar.add(start, 2L * MILLIS_IN_HOUR, false);
		long requestedFinish = calendar.add(finish, 2L * MILLIS_IN_HOUR, false);
		long shift = calendar.compare(requestedStart, start, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(move(), requestedStart, requestedFinish, bar, start, finish,
			false, false, () -> start, calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.TASK_SHIFT, plan.kind());
		assertEquals(calendar.add(start, shift, false), plan.start());
		assertEquals(calendar.add(finish, shift, false), plan.end(), "the task keeps its duration");
	}

	@Test
	void anAssignmentDrivenBarRequestedAtItsCurrentSpanNeedsNoUpdate() {
		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(resizeEnd(), start, finish, bar, start, finish, false, false,
			() -> start, calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.NO_CHANGE, plan.kind());
	}

	@Test
	void aZeroDurationRequestAtTheCurrentStartCollapsesTheAssignedBar() {
		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(resizeEnd(), start, start, bar, start, finish, false, false,
			() -> start, calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.ASSIGNMENT_DRAG, plan.kind());
		assertEquals(start, plan.start());
		assertEquals(start, plan.end(), "a zero-duration request keeps a zero-length span");
	}

	@Test
	void resizingTheEndOfASegmentReadsOnlyTheRequestedEnd() {
		long pinnedTaskStart = calendar.add(start, -MILLIS_IN_HOUR, false);
		long requestedFinish = calendar.add(finish, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(segmentResizeEnd(1), pinnedTaskStart, requestedFinish, bar,
			pinnedTaskStart, calendar.add(finish, 8L * MILLIS_IN_HOUR, false), false, true, true, neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.SEGMENT_DRAG, plan.kind());
		assertEquals(start, plan.start(), "the segment keeps its own start, not the pinned task start");
		assertEquals(requestedFinish, plan.end());
	}

	@Test
	void resizingTheStartOfASegmentReadsOnlyTheRequestedStart() {
		long requestedStart = calendar.add(start, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(resizeStartOf(IntervalIdentity.of(1, 3)), requestedStart, finish,
			bar, start, finish, false, true, true, neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.SEGMENT_DRAG, plan.kind());
		assertEquals(requestedStart, plan.start());
		assertEquals(finish, plan.end());
	}

	@Test
	void movingASegmentKeepsItsWorkingLengthWhateverEndWasRequested() {
		long requestedStart = calendar.add(start, 2L * MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(IntervalDragRequest.move(IntervalIdentity.of(1, 3)),
			requestedStart, calendar.add(finish, 100L * MILLIS_IN_HOUR, false), bar, start, finish, false, true, true,
			neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.SEGMENT_DRAG, plan.kind());
		assertEquals(requestedStart, plan.start());
		assertEquals(calendar.add(requestedStart, 4L * MILLIS_IN_HOUR, true), plan.end());
	}

	@Test
	void dragASegmentEdgeAcrossTheOtherEdgeNeedsNoUpdate() {
		long beforeSegment = calendar.add(start, -MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(segmentResizeEnd(1), start, beforeSegment, bar, start, finish,
			false, true, true, neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.NO_CHANGE, plan.kind());
	}

	@Test
	void aSingleIntervalIdentityOnASplitLeafStillSchedulesTheWholeTask() {
		long requestedFinish = calendar.add(finish, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(resizeEnd(), start, requestedFinish, bar, start, finish, false,
			true, true, neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.LEAF_SCHEDULE, plan.kind());
		assertEquals(start, plan.start());
		assertEquals(requestedFinish, plan.end());
	}

	@Test
	void aLeafWithoutGapsIsNeverTreatedAsASegmentEvenWithAMultiIntervalIdentity() {
		long requestedFinish = calendar.add(finish, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(segmentResizeEnd(0), start, requestedFinish, bar, start, finish,
			false, true, false, neverConsulted(), calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.LEAF_SCHEDULE, plan.kind());
	}

	private static IntervalDragRequest segmentResizeEnd(int index) {
		return IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END, IntervalIdentity.of(index, 3));
	}

	private static IntervalDragRequest move() {
		return IntervalDragRequest.move(IntervalIdentity.of(0, 1));
	}

	private static IntervalDragRequest resizeEnd() {
		return IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END, IntervalIdentity.of(0, 1));
	}

	private static IntervalDragRequest resizeStartOf(IntervalIdentity identity) {
		return IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_START, identity);
	}

	@Test
	void resizingTheFinishNeverShiftsTheTaskEvenWhenTheRequestedStartDiffers() {
		long requestedStart = calendar.add(start, MILLIS_IN_HOUR, false);
		long requestedFinish = calendar.add(finish, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(resizeEnd(), requestedStart, requestedFinish, bar, start,
			finish, false, false, () -> start, calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.ASSIGNMENT_DRAG, plan.kind());
		assertEquals(start, plan.start(), "finish resize must not apply the conflicting requested start");
		assertEquals(requestedFinish, plan.end(), "finish resize must move the end to the requested date");
	}

	@Test
	void resizingTheStartOfTheFirstBarShiftsTheWholeTask() {
		long requestedStart = calendar.add(start, MILLIS_IN_HOUR, false);
		long shift = calendar.compare(requestedStart, start, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(resizeStartOf(IntervalIdentity.of(0, 2)), requestedStart,
			finish, bar, start, finish, false, false, () -> start, calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.TASK_SHIFT, plan.kind());
		assertEquals(calendar.add(start, shift, false), plan.start());
	}

	@Test
	void resizingTheStartOfALaterBarDoesNotShiftTheTask() {
		long laterStart = calendar.add(start, 2L * MILLIS_IN_HOUR, false);
		ScheduleInterval later = new ScheduleInterval(laterStart, finish);
		long requestedStart = calendar.add(laterStart, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(resizeStartOf(new IntervalIdentity(1, IntervalRole.LAST)),
			requestedStart, calendar.add(finish, MILLIS_IN_HOUR, false), later, start, finish, false, false, () -> start, calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.ASSIGNMENT_DRAG, plan.kind());
	}

	@Test
	void resizingTheFinishOfALaterBarKeepsThatBarsStartInsteadOfTheTaskStart() {
		long laterStart = calendar.add(start, 2L * MILLIS_IN_HOUR, false);
		ScheduleInterval later = new ScheduleInterval(laterStart, finish);
		long requestedFinish = calendar.add(finish, MILLIS_IN_HOUR, false);

		// The Gantt pins the start side of an end drag to the task start, not to the dragged bar's start.
		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(
			IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END, new IntervalIdentity(1, IntervalRole.LAST)),
			start, requestedFinish, later, start, finish, false, false, () -> start, calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.ASSIGNMENT_DRAG, plan.kind());
		assertEquals(laterStart, plan.start(), "only the finish changes, so the dragged bar keeps its start");
		assertEquals(requestedFinish, plan.end());
	}

	@Test
	void resizingTheFinishOfAFirstBarThatStartsAfterTheTaskKeepsTheBarStart() {
		long barStart = calendar.add(start, 2L * MILLIS_IN_HOUR, false);
		ScheduleInterval delayedBar = new ScheduleInterval(barStart, finish);
		long requestedFinish = calendar.add(finish, MILLIS_IN_HOUR, false);

		TaskIntervalMove.Plan plan = TaskIntervalMove.plan(resizeEnd(), start, requestedFinish, delayedBar, start, finish,
			false, false, () -> barStart, calendar, ProjectContext.detached());

		assertEquals(TaskIntervalMove.Kind.ASSIGNMENT_DRAG, plan.kind());
		assertEquals(barStart, plan.start());
		assertEquals(requestedFinish, plan.end());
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
