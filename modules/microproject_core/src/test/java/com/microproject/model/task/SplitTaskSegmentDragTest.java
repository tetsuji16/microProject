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

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.IntervalDragRequest;
import com.microproject.schedule.IntervalIdentity;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ScheduleService;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.EditSupport;

/**
 * Dragging one segment of a split task edits that segment only: the other segments keep their work
 * and the task start moves by no more than the drag. The fixture is an unassigned leaf with three
 * segments in the default Monday-Friday 08:00-17:00 calendar (eight working hours a day), laid out
 * across a weekend so that a raw time shift and a working-time shift give different answers.
 *
 * <pre>
 * A  Mon 03 08:00 - Mon 03 17:00  (1 day)
 * gap Mon 03 17:00 - Wed 05 08:00
 * B  Wed 05 08:00 - Thu 06 17:00  (2 days)
 * gap Thu 06 17:00 - Mon 10 08:00 (the weekend)
 * C  Mon 10 08:00 - Tue 11 17:00  (2 days)
 * </pre>
 *
 * The requested start and end below are the values {@code GanttInteractor.requestedInterval} sends for
 * the gesture: a body move shifts both ends by the raw drag, a start drag changes only the start, and
 * an end drag pins the start side to the task start.
 */
class SplitTaskSegmentDragTest {
	private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("dd HH:mm");
	private static final long HOUR = 60L * 60L * 1000L;
	private static final long DAY = 8L * HOUR;

	@Test
	void draggingTheEndOfTheFirstSegmentExtendsItAndPushesTheOthersByWorkingTime() {
		NormalTask task = fixture();
		ScheduleInterval segment = segment(task, 0);

		drag(task, resizeEnd(0), at(3, 8), at(4, 17), segment);

		assertTask(task, "03 08:00", "12 17:00", 6, List.of("03 08:00-04 17:00", "06 08:00-07 17:00", "11 08:00-12 17:00"),
			List.of("04 17:00-06 08:00", "07 17:00-11 08:00"));
	}

	@Test
	void draggingTheEndOfAMiddleSegmentExtendsItAndPushesOnlyTheLaterOnes() {
		NormalTask task = fixture();
		ScheduleInterval segment = segment(task, 1);

		drag(task, resizeEnd(1), at(3, 8), at(7, 17), segment);

		assertTask(task, "03 08:00", "12 17:00", 6, List.of("03 08:00-03 17:00", "05 08:00-07 17:00", "11 08:00-12 17:00"),
			List.of("03 17:00-05 08:00", "07 17:00-11 08:00"));
	}

	@Test
	void shrinkingAMiddleSegmentPullsTheLaterOnesBackByWorkingTimeAcrossTheWeekend() {
		NormalTask task = fixture();
		ScheduleInterval segment = segment(task, 1);

		drag(task, resizeEnd(1), at(3, 8), at(5, 17), segment);

		assertTask(task, "03 08:00", "10 17:00", 4, List.of("03 08:00-03 17:00", "05 08:00-05 17:00", "07 08:00-10 17:00"),
			List.of("03 17:00-05 08:00", "05 17:00-07 08:00"));
	}

	@Test
	void draggingTheEndOfTheLastSegmentOnlyExtendsTheFinish() {
		NormalTask task = fixture();
		ScheduleInterval segment = segment(task, 2);

		drag(task, resizeEnd(2), at(3, 8), at(12, 17), segment);

		assertTask(task, "03 08:00", "12 17:00", 6, List.of("03 08:00-03 17:00", "05 08:00-06 17:00", "10 08:00-12 17:00"),
			List.of("03 17:00-05 08:00", "06 17:00-10 08:00"));
	}

	@Test
	void movingTheLastSegmentEarlierKeepsItsWorkAndTheOtherSegments() {
		NormalTask task = fixture();
		ScheduleInterval segment = segment(task, 2);

		moveBody(task, 2, at(7, 8), segment);

		assertTask(task, "03 08:00", "10 17:00", 5, List.of("03 08:00-03 17:00", "05 08:00-06 17:00", "07 08:00-10 17:00"),
			List.of("03 17:00-05 08:00", "06 17:00-07 08:00"));
	}

	@Test
	void movingAMiddleSegmentOntoTheWeekendStopsAgainstTheNextSegmentWithoutLosingWork() {
		NormalTask task = fixture();
		ScheduleInterval segment = segment(task, 1);

		// Saturday 12:00 is not working time: the drop lands on Monday 08:00, where segment C already starts.
		moveBody(task, 1, at(8, 12), segment);

		assertTask(task, "03 08:00", "11 17:00", 5, List.of("03 08:00-03 17:00", "06 08:00-07 17:00", "10 08:00-11 17:00"),
			List.of("03 17:00-06 08:00", "07 17:00-10 08:00"));
	}

	@Test
	void movingTheFirstSegmentLaterMovesTheTaskStartByTheDragOnly() {
		NormalTask task = fixture();
		ScheduleInterval segment = segment(task, 0);

		moveBody(task, 0, at(4, 8), segment);

		assertTask(task, "04 08:00", "11 17:00", 5, List.of("04 08:00-04 17:00", "05 08:00-06 17:00", "10 08:00-11 17:00"),
			List.of("04 17:00-05 08:00", "06 17:00-10 08:00"));
	}

	@Test
	void draggingTheStartOfAMiddleSegmentEarlierExtendsItIntoTheGap() {
		NormalTask task = fixture();
		ScheduleInterval segment = segment(task, 1);

		drag(task, resizeStart(1), at(4, 8), segment.getEnd(), segment);

		assertTask(task, "03 08:00", "11 17:00", 6, List.of("03 08:00-03 17:00", "04 08:00-06 17:00", "10 08:00-11 17:00"),
			List.of("03 17:00-04 08:00", "06 17:00-10 08:00"));
	}

	@Test
	void draggingTheStartOfTheFirstSegmentEarlierMovesOnlyTheTaskStart() {
		NormalTask task = fixture();
		ScheduleInterval segment = segment(task, 0);

		// Friday 31 May 08:00 is the previous working day, over the weekend before the task.
		long friday = LocalDateTime.of(2030, 5, 31, 8, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
		drag(task, resizeStart(0), friday, segment.getEnd(), segment);

		assertTask(task, "31 08:00", "11 17:00", 6, List.of("31 08:00-03 17:00", "05 08:00-06 17:00", "10 08:00-11 17:00"),
			List.of("03 17:00-05 08:00", "06 17:00-10 08:00"));
	}

	@Test
	void droppingAnEdgeOnTheWeekendBeforeTheTaskStartLeavesTheTaskUnchanged() {
		NormalTask task = fixture();
		ScheduleInterval segment = segment(task, 0);

		// Saturday 12:00 moves forward to Monday 08:00, which is where the first segment already starts.
		drag(task, resizeStart(0), at(1, 12), segment.getEnd(), segment);

		assertTask(task, "03 08:00", "11 17:00", 5, List.of("03 08:00-03 17:00", "05 08:00-06 17:00", "10 08:00-11 17:00"),
			List.of("03 17:00-05 08:00", "06 17:00-10 08:00"));
	}

	private final DataFactoryUndoController undoController = new DataFactoryUndoController();

	@Test
	void undoAndRedoRestoreTheGapsAndReplayTheDragOfTheSameSegment() {
		NormalTask task = fixture();
		undoController.discardAllEdits();
		List<TaskSplitInterval> originalGaps = task.getTaskSplitIntervals();
		ScheduleInterval segment = segment(task, 2);
		moveBody(task, 2, at(7, 8), segment, undoController.getEditSupport());
		List<TaskSplitInterval> draggedGaps = task.getTaskSplitIntervals();
		assertEquals("10 17:00", format(task.getEnd()));

		// Undo recalculates the task, and the recalculation recomputes the finish without the gaps; that is
		// separate from the drag, so the gaps are compared and the finish is put back by hand.
		undoController.undo();
		assertEquals(originalGaps, task.getTaskSplitIntervals());
		task.getCurrentSchedule().setFinish(at(11, 17));
		undoController.redo();
		assertEquals(draggedGaps, task.getTaskSplitIntervals(), "redo replays the drag of the last segment, not a guessed one");
		assertEquals("03 08:00", format(task.getStart()));
		assertEquals("10 17:00", format(task.getEnd()));
	}

	@Test
	void aWholeTaskDragStillMovesAnUnsplitLeafAsOneBar() {
		NormalTask task = fixture();
		task.restoreTaskSplitIntervals(this, List.of());
		task.getCurrentSchedule().setFinish(at(7, 17));
		ScheduleInterval bar = segment(task, 0);
		assertEquals("03 08:00-07 17:00", format(bar.getStart()) + "-" + format(bar.getEnd()));

		drag(task, IntervalDragRequest.move(IntervalIdentity.of(0, 1)), at(5, 8), at(7, 17) + 2 * 24 * HOUR, bar);

		assertEquals("05 08:00", format(task.getStart()));
		assertEquals("11 17:00", format(task.getEnd()));
		assertEquals(5 * DAY, task.getDurationMillis());
		assertEquals(List.of(), task.getTaskSplitIntervals());
	}

	private NormalTask fixture() {
		ResourcePool resourcePool = ResourcePool.createRourcePool("split-segment-drag", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		long start = at(3, 8);
		project.setStart(start);
		project.setStartConstraint(start);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(start);
		task.setDuration(5L * CalendarOption.getInstance().getMillisPerDay());
		task.restoreTaskSplitIntervals(this, List.of(
			new TaskSplitInterval(at(3, 17) - start, at(5, 8) - start),
			new TaskSplitInterval(at(6, 17) - start, at(10, 8) - start)));
		task.getCurrentSchedule().setFinish(at(11, 17));
		assertTask(task, "03 08:00", "11 17:00", 5, List.of("03 08:00-03 17:00", "05 08:00-06 17:00", "10 08:00-11 17:00"),
			List.of("03 17:00-05 08:00", "06 17:00-10 08:00"));
		return task;
	}

	private static long at(int dayOfJune, int hour) {
		return LocalDateTime.of(2030, 6, dayOfJune, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	private static String format(long millis) {
		return FORMAT.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneOffset.UTC));
	}

	private static ScheduleInterval segment(NormalTask task, int index) {
		List<ScheduleInterval> segments = new ArrayList<>();
		task.consumeIntervals(segments::add);
		return segments.get(index);
	}

	private static IntervalDragRequest resizeEnd(int index) {
		return IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END, IntervalIdentity.of(index, 3));
	}

	private static IntervalDragRequest resizeStart(int index) {
		return IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_START, IntervalIdentity.of(index, 3));
	}

	private void moveBody(NormalTask task, int index, long droppedStart, ScheduleInterval segment) {
		moveBody(task, index, droppedStart, segment, null);
	}

	private void moveBody(NormalTask task, int index, long droppedStart, ScheduleInterval segment, EditSupport undoSupport) {
		long end = segment.getEnd() + (droppedStart - segment.getStart());
		ScheduleService.getInstance().setInterval(this, task, droppedStart, end, segment, undoSupport,
			IntervalDragRequest.move(IntervalIdentity.of(index, 3)));
	}

	private void drag(NormalTask task, IntervalDragRequest request, long start, long end, ScheduleInterval segment) {
		ScheduleService.getInstance().setInterval(this, task, start, end, segment, null, request);
	}

	private void assertTask(NormalTask task, String start, String end, int days, List<String> segments, List<String> gaps) {
		List<String> actualSegments = new ArrayList<>();
		task.consumeIntervals(i -> actualSegments.add(format(i.getStart()) + "-" + format(i.getEnd())));
		List<String> actualGaps = new ArrayList<>();
		for (TaskSplitInterval gap : task.getTaskSplitIntervals())
			actualGaps.add(format(task.getStart() + gap.startOffset()) + "-" + format(task.getStart() + gap.endOffset()));
		assertEquals(start, format(task.getStart()), "task start");
		assertEquals(end, format(task.getEnd()), "task finish");
		assertEquals(days * DAY, task.getDurationMillis(), "task duration");
		assertEquals(segments, actualSegments, "segments");
		assertEquals(gaps, actualGaps, "gaps");
		assertEquals(0, task.getConstraintType(), "a segment drag through the schedule service leaves the constraint type alone");
		assertEquals(0L, task.getConstraintDate(), "a segment drag through the schedule service leaves the constraint date alone");
	}
}
