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

import java.util.function.LongSupplier;

import com.microproject.model.calendar.WorkCalendar;
import com.microproject.schedule.IntervalDragRequest;
import com.microproject.schedule.IntervalRole;
import com.microproject.schedule.ScheduleInterval;

/**
 * Side-effect-free decision for a Gantt bar move: normalizes the requested span inside the calendar
 * and selects which update path the task aggregate must run. The aggregate still performs the
 * schedule mutation, recalculation, and parent-date propagation for the returned plan.
 */
final class TaskIntervalMove {
	enum Kind {
		/** The request resolves to the current schedule; no mutation is needed. */
		NO_CHANGE,
		/** Milestone or zero-length bar: both start and finish land on the requested start. */
		MILESTONE,
		/** Leaf task without real assignments: start and finish move to the requested span. */
		LEAF_SCHEDULE,
		/** The first assignment bar was dragged, so the whole task shifts and keeps its duration. */
		TASK_SHIFT,
		/** A non-first bar was resized; assignments move individually. */
		ASSIGNMENT_DRAG,
		/** One segment of a split leaf task was dragged; only that segment changes and the others keep their work. */
		SEGMENT_DRAG;

		/** A direct move changes the predecessor without the field-edit path, so FF/SF successors must be invalidated. */
		boolean invalidatesDependents() {
			return this == LEAF_SCHEDULE || this == TASK_SHIFT || this == SEGMENT_DRAG;
		}

		/** The kinds whose result must be resolved together with dependencies right away. */
		boolean recalculates() {
			return this != NO_CHANGE;
		}
	}

	record Plan(Kind kind, long start, long end) {
	}

	private TaskIntervalMove() {
	}

	/**
	 * The new bounds of the dragged segment of a split task. Each operation reads only the side of the
	 * request it owns: the gesture pins the other side to the task start or end, which is not the
	 * segment's own edge.
	 */
	private static Plan planSegment(IntervalDragRequest request, long requestedStart, long requestedEnd,
			ScheduleInterval oldInterval, WorkCalendar calendar, ProjectContext context) {
		long segmentStart = oldInterval.getStart();
		long segmentEnd = oldInterval.getEnd();
		long start = segmentStart;
		long end = segmentEnd;
		switch (request.operation()) {
		case MOVE -> {
			start = calendar.adjustInsideCalendar(requestedStart, false);
			end = calendar.add(start, calendar.compare(segmentEnd, segmentStart, false), true);
		}
		case RESIZE_START -> start = calendar.adjustInsideCalendar(requestedStart, false);
		case RESIZE_END -> end = context.makeValidEnd(requestedEnd, false);
		}
		// An edge dragged across the other edge would delete the segment; keep the drag as no change.
		if (end <= start || start == segmentStart && end == segmentEnd)
			return new Plan(Kind.NO_CHANGE, segmentStart, segmentEnd);
		return new Plan(Kind.SEGMENT_DRAG, start, end);
	}

	/**
	 * Plans the move that {@code request} asks for. The explicit operation and interval identity decide
	 * the branch; dates are compared only to detect that nothing changes, never to guess the intent.
	 */
	static Plan plan(IntervalDragRequest request, long requestedStart, long requestedEnd, ScheduleInterval oldInterval,
			long taskStart, long taskEnd, boolean milestone, boolean leafWithoutAssignments,
			LongSupplier earliestAssignmentStart, WorkCalendar calendar, ProjectContext context) {
		return plan(request, requestedStart, requestedEnd, oldInterval, taskStart, taskEnd, milestone,
			leafWithoutAssignments, false, earliestAssignmentStart, calendar, context);
	}

	/**
	 * @param splitLeaf true when the task is a leaf without assignments that has work gaps, so the dragged
	 *                  interval can be one segment of several. The request's interval identity says which
	 *                  segment; an identity that is a single interval means the drag is on the whole task.
	 * @param context the owning document's default times, for an end dropped on a day without a time
	 */
	static Plan plan(IntervalDragRequest request, long requestedStart, long requestedEnd, ScheduleInterval oldInterval,
			long taskStart, long taskEnd, boolean milestone, boolean leafWithoutAssignments, boolean splitLeaf,
			LongSupplier earliestAssignmentStart, WorkCalendar calendar, ProjectContext context) {
		boolean requestedZeroDuration = requestedStart == requestedEnd;
		boolean requestedCrossedInterval = requestedStart > requestedEnd;
		boolean endIsMoving = request.operation() == IntervalDragRequest.Operation.RESIZE_END;
		long start = calendar.adjustInsideCalendar(requestedStart, false);
		long end = requestedZeroDuration ? start : context.makeValidEnd(requestedEnd, false);
		if (requestedCrossedInterval) {
			// The moving edge crossed the fixed one: the interval collapses onto the moving edge.
			if (endIsMoving) start = end;
			else end = start;
		}
		if (milestone || oldInterval.getStart() == oldInterval.getEnd()) {
			if (calendar.compare(start, taskStart, false) == 0) return new Plan(Kind.NO_CHANGE, start, start);
			return new Plan(Kind.MILESTONE, start, start);
		}
		if (leafWithoutAssignments && splitLeaf && request.interval().role() != IntervalRole.SINGLE)
			return planSegment(request, requestedStart, requestedEnd, oldInterval, calendar, context);
		if (leafWithoutAssignments) {
			long newStart = start;
			long newEnd = end;
			if (newEnd < newStart) {
				if (endIsMoving) newStart = newEnd;
				else newEnd = newStart;
			}
			if (newStart == taskStart && newEnd == taskEnd) return new Plan(Kind.NO_CHANGE, newStart, newEnd);
			return new Plan(Kind.LEAF_SCHEDULE, newStart, newEnd);
		}
		// The first bar is drawn from the first assignment; dragging its start edge or body shifts the task.
		boolean startMoved = calendar.compare(start, oldInterval.getStart(), false) != 0;
		if (!endIsMoving && request.interval().isFirst() && startMoved) {
			long assignmentStart = earliestAssignmentStart.getAsLong();
			long shift = calendar.compare(start, assignmentStart, false);
			return new Plan(Kind.TASK_SHIFT, calendar.add(taskStart, shift, false), calendar.add(taskEnd, shift, false));
		}
		if (calendar.compare(end, oldInterval.getEnd(), false) == 0) return new Plan(Kind.NO_CHANGE, start, end);
		// A finish drag leaves the dragged bar's start alone. The gesture pins its start side to the task
		// start, which differs from the bar start for a delayed or later bar; passing it on would shift
		// every assignment instead of extending the finish. A collapse onto the finish keeps its start.
		if (endIsMoving && start != end) start = oldInterval.getStart();
		return new Plan(Kind.ASSIGNMENT_DRAG, start, end);
	}
}
