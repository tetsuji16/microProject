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

import java.util.ArrayList;
import java.util.List;

import com.microproject.model.calendar.WorkCalendar;
import com.microproject.schedule.IntervalDragRequest;
import com.microproject.schedule.ScheduleInterval;

/**
 * Side-effect-free result of dragging one segment of a split task. Only the dragged segment changes
 * its own work: resizing an end pushes (or pulls) the later segments by the same amount of working
 * time, and moving a segment keeps the other segments where they are. Gaps are whatever lies between
 * the resulting segments, so the work of every other segment is preserved.
 */
final class TaskSegmentMove {
	/**
	 * The task span and segments after the drag.
	 *
	 * @param start        new task start
	 * @param finish       new task finish
	 * @param segments     the segments in order
	 * @param workChange   change of the task's working duration (the dragged segment's length change)
	 */
	record Result(long start, long finish, List<ScheduleInterval> segments, long workChange) {

		/** The nonworking gaps between the segments, including a gap before the first or after the last one. */
		List<TaskSplitInterval> gaps() {
			List<TaskSplitInterval> gaps = new ArrayList<>();
			long cursor = start;
			for (ScheduleInterval segment : segments) {
				if (segment.getStart() > cursor)
					gaps.add(new TaskSplitInterval(cursor - start, segment.getStart() - start));
				cursor = segment.getEnd();
			}
			if (finish > cursor)
				gaps.add(new TaskSplitInterval(cursor - start, finish - start));
			return gaps;
		}
	}

	private TaskSegmentMove() {
	}

	/**
	 * @param segments  the current segments in order
	 * @param start     the current task start
	 * @param finish    the current task finish
	 * @param index     the dragged segment
	 * @param operation which part of the segment was dragged
	 * @param newStart  the dragged segment's start after the drag, inside the calendar
	 * @param newEnd    the dragged segment's finish after the drag, inside the calendar
	 * @return the schedule after the drag, or null when {@code index} is not a segment
	 */
	static Result apply(List<ScheduleInterval> segments, long start, long finish, int index,
			IntervalDragRequest.Operation operation, long newStart, long newEnd, WorkCalendar calendar) {
		if (index < 0 || index >= segments.size())
			return null;
		ScheduleInterval old = segments.get(index);
		boolean first = index == 0;
		boolean last = index == segments.size() - 1;
		long oldLength = calendar.compare(old.getEnd(), old.getStart(), false);
		long targetStart = newStart;
		long targetEnd = newEnd;
		if (!first && operation != IntervalDragRequest.Operation.RESIZE_END) {
			// The segment cannot reach back into the previous one.
			long floor = calendar.adjustInsideCalendar(segments.get(index - 1).getEnd(), false);
			if (targetStart < floor) {
				targetStart = floor;
				if (operation == IntervalDragRequest.Operation.MOVE)
					targetEnd = calendar.add(targetStart, oldLength, true);
			}
		}
		if (!last && operation == IntervalDragRequest.Operation.MOVE) {
			// ... nor into the next one: slide back by the overlap, keeping the segment's work.
			long ceiling = segments.get(index + 1).getStart();
			if (targetEnd > ceiling) {
				long overlap = calendar.compare(targetEnd, ceiling, false);
				targetStart = calendar.add(targetStart, -overlap, false);
				targetEnd = calendar.add(targetStart, oldLength, true);
			}
		}
		long newLength = calendar.compare(targetEnd, targetStart, false);
		List<ScheduleInterval> moved = new ArrayList<>(segments.size());
		for (int i = 0; i < index; i++)
			moved.add(segments.get(i));
		moved.add(new ScheduleInterval(targetStart, targetEnd));
		long pushed = operation == IntervalDragRequest.Operation.RESIZE_END
			? calendar.compare(targetEnd, old.getEnd(), false) : 0L;
		for (int i = index + 1; i < segments.size(); i++) {
			ScheduleInterval later = segments.get(i);
			if (pushed == 0L) {
				moved.add(later);
				continue;
			}
			long length = calendar.compare(later.getEnd(), later.getStart(), false);
			long shiftedStart = calendar.add(later.getStart(), pushed, false);
			moved.add(new ScheduleInterval(shiftedStart, calendar.add(shiftedStart, length, true)));
		}
		long newTaskStart = segments.get(0).getStart() == start ? moved.get(0).getStart()
			: Math.min(start, moved.get(0).getStart());
		long lastEnd = moved.get(moved.size() - 1).getEnd();
		long newTaskFinish;
		if (segments.get(segments.size() - 1).getEnd() == finish)
			newTaskFinish = lastEnd;
		else if (pushed != 0L && !last)
			newTaskFinish = lastEnd + (finish - segments.get(segments.size() - 1).getEnd());
		else
			newTaskFinish = Math.max(finish, lastEnd);
		return new Result(newTaskStart, newTaskFinish, List.copyOf(moved), newLength - oldLength);
	}
}
