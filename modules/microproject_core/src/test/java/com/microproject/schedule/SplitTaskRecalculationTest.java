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
package com.microproject.schedule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;

class SplitTaskRecalculationTest {

	private static final long DAY = CalendarOption.getInstance().getMillisPerDay();

	/** A Monday start and a Tuesday start (the second gap then spans a weekend); fixed so the test does not depend on the run day (#2172). */
	private static final String MONDAY = "2026-12-07";
	private static final String TUESDAY = "2026-12-08";
	/** The middle of this six-day task crosses the US spring daylight-saving change. */
	private static final String DST_WEEKEND = "2026-03-06";

	@ParameterizedTest
	@ValueSource(strings = { MONDAY, TUESDAY })
	void recalculateKeepsEverySegmentOfAnUnassignedThreeSegmentTask(String startDate) {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = newProject(undoController, startDate);
		NormalTask task = splitTask(project, undoController);
		List<String> before = taskIntervals(task);
		long finish = task.getEnd();
		assertEquals(3, before.size());

		project.recalculate();

		assertEquals(before, taskIntervals(task));
		assertEquals(finish, task.getEnd());
	}

	@ParameterizedTest
	@ValueSource(strings = { MONDAY, TUESDAY, DST_WEEKEND })
	void predecessorPushMovesSegmentsTogetherAndKeepsGaps(String startDate) throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = newProject(undoController, startDate);
		NormalTask predecessor = autoTask(project, 2L);
		NormalTask task = splitTask(project, undoController);
		List<long[]> before = intervals(task);
		long finish = task.getEnd();
		assertEquals(3, before.size());

		DependencyService dependencyService = DependencyService.getInstance();
		Dependency dependency = dependencyService.newDependency(predecessor, task, DependencyType.FS, 0L, this);
		project.recalculate();

		List<long[]> after = intervals(task);
		assertEquals(3, after.size());
		long shift = after.get(0)[0] - before.get(0)[0];
		assertTrue(shift > 0, "predecessor must push the task");
		WorkCalendar calendar = task.getEffectiveWorkCalendar();
		for (int i = 0; i < 3; i++) {
			assertEquals(calendar.compare(before.get(i)[1], before.get(i)[0], false),
				calendar.compare(after.get(i)[1], after.get(i)[0], false),
				"segment " + i + " must keep its length");
			if (i > 0) {
				assertEquals(DAY, calendar.compare(before.get(i)[0], before.get(i - 1)[1], false),
					"fixture must have a one-working-day gap before segment " + i);
				assertEquals(DAY, calendar.compare(after.get(i)[0], after.get(i - 1)[1], false),
					"gap before segment " + i + " must keep its working time");
			}
		}
		assertEquals(after.get(2)[1], task.getEnd());
		assertTrue(task.getEnd() > finish);
		List<String> pushed = taskIntervals(task);
		project.recalculate();
		assertEquals(pushed, taskIntervals(task), "recalculation must not translate the split a second time");

		dependencyService.remove(dependency, this, false);
		project.recalculate();
		assertEquals(finish, task.getEnd(), "taking away the push must restore the original finish");
		assertEquals(intervalTexts(before), taskIntervals(task),
			"pushing and pulling a split through nonworking days must not drift");
	}

	@ParameterizedTest
	@ValueSource(longs = { 1L, 2L })
	void hourlyPushAndPullKeepsWorkAroundALunchBoundary(long hours) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask predecessor = autoTask(project, 2L);
		NormalTask task = autoTask(project, 3L);
		WorkCalendar calendar = task.getEffectiveWorkCalendar();
		long gapStart = calendar.add(task.getStart(), DAY / 2L, false);
		long gapEnd = calendar.add(gapStart, DAY / 2L, false);
		ScheduleService.getInstance().split(this, task, gapStart, gapEnd, undo.getEditSupport());
		List<Long> work = segmentAndGapWork(task);
		List<String> original = taskIntervals(task);
		assertEquals(List.of(DAY / 2L, DAY / 2L, 5L * DAY / 2L), work);

		DependencyService.getInstance().newDependency(predecessor, task, DependencyType.Kind.FS,
			hours * WorkCalendar.MILLIS_IN_HOUR, this, project);
		project.recalculate();
		assertEquals(work, segmentAndGapWork(task));
		List<String> pushed = taskIntervals(task);

		undo.undo();
		project.recalculate();
		assertEquals(original, taskIntervals(task), "Undo must restore exact bar timestamps at lunch");
		assertEquals(work, segmentAndGapWork(task));
		undo.redo();
		project.recalculate();
		assertEquals(pushed, taskIntervals(task), "Redo must repeat the same translation across lunch");
	}

	@Test
	void copyingDifferentSplitsDoesNotKeepTheTargetTasksOldRelocationOrigin() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask predecessor = autoTask(project, 2L);
		NormalTask source = autoTask(project, 3L);
		NormalTask target = autoTask(project, 3L);
		WorkCalendar calendar = target.getEffectiveWorkCalendar();
		long dayStart = target.getStart();
		ScheduleService service = ScheduleService.getInstance();
		service.split(this, target, calendar.add(dayStart, DAY / 2L, false),
			calendar.add(dayStart, DAY, false), undo.getEditSupport());
		service.split(this, source, calendar.add(dayStart, DAY, false),
			calendar.add(dayStart, 2L * DAY, false), undo.getEditSupport());
		DependencyService.getInstance().newDependency(predecessor, target, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(predecessor, source, DependencyType.FS, 0L, this);
		project.recalculate();
		assertEquals(source.getStart(), target.getStart());

		source.cloneTo(target);
		List<Long> sourceWork = segmentAndGapWork(source);
		assertEquals(sourceWork, segmentAndGapWork(target));
		// Invoke the same candidate/commit operations as forward calculation, without
		// relying on the dependencies of the copied task in this model-level check.
		long finish = target.calcOffsetFrom(dayStart, dayStart, true, true, true);
		target.relocateUnassignedSplitGaps(dayStart);
		target.getCurrentSchedule().setStart(dayStart);
		target.getCurrentSchedule().setFinish(finish);
		assertEquals(sourceWork, segmentAndGapWork(target),
			"the target's pre-copy split geometry must not come back when it moves");
	}

	private List<Long> segmentAndGapWork(NormalTask task) {
		List<Long> result = new ArrayList<>();
		WorkCalendar calendar = task.getEffectiveWorkCalendar();
		long previousEnd = 0L;
		for (long[] segment : intervals(task)) {
			if (previousEnd != 0L) result.add(calendar.compare(segment[0], previousEnd, false));
			result.add(calendar.compare(segment[1], segment[0], false));
			previousEnd = segment[1];
		}
		return result;
	}

	private NormalTask autoTask(Project project, long days) {
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(days * DAY);
		task.setManuallyScheduled(false);
		project.recalculate();
		return task;
	}

	private Project newProject(DataFactoryUndoController undoController, String startDate) {
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		long start = CalendarOption.getInstance().makeValidStart(
			LocalDate.parse(startDate).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), true);
		project.setStart(start);
		project.setStartConstraint(start);
		return project;
	}

	private NormalTask splitTask(Project project, DataFactoryUndoController undoController) {
		NormalTask task = autoTask(project, 6L);
		WorkCalendar calendar = task.getEffectiveWorkCalendar();
		long start = task.getStart();
		long gap1From = calendar.add(start, DAY, false);
		long gap1To = calendar.add(gap1From, DAY, false);
		ScheduleService.getInstance().split(this, task, gap1From, gap1To, undoController.getEditSupport());
		long gap2From = calendar.add(gap1To, DAY, false);
		long gap2To = calendar.add(gap2From, DAY, false);
		ScheduleService.getInstance().split(this, task, gap2From, gap2To, undoController.getEditSupport());
		return task;
	}

	private List<long[]> intervals(NormalTask task) {
		List<long[]> intervals = new ArrayList<>();
		task.consumeIntervals(interval -> intervals.add(new long[] { interval.getStart(), interval.getEnd() }));
		return intervals;
	}

	private List<String> taskIntervals(NormalTask task) {
		return intervalTexts(intervals(task));
	}

	private List<String> intervalTexts(List<long[]> intervals) {
		return intervals.stream().map(interval -> interval[0] + ":" + interval[1]).toList();
	}
}
