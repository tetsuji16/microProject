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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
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
	@CsvSource({ MONDAY + ", false", TUESDAY + ", false", MONDAY + ", true", TUESDAY + ", true" })
	void recalculateKeepsEverySegmentOfAThreeSegmentTask(String startDate, boolean withResource) {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = newProject(undoController, startDate);
		NormalTask task = splitTask(project, undoController, withResource);
		List<String> before = taskIntervals(task);
		long finish = task.getEnd();
		assertEquals(3, before.size());

		project.recalculate();

		assertEquals(before, taskIntervals(task));
		assertEquals(finish, task.getEnd());
	}

	@ParameterizedTest
	@CsvSource({ MONDAY + ", false", TUESDAY + ", false", DST_WEEKEND + ", false",
		MONDAY + ", true", TUESDAY + ", true", DST_WEEKEND + ", true" })
	void predecessorPushMovesSegmentsTogetherAndKeepsGaps(String startDate, boolean withResource) throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = newProject(undoController, startDate);
		NormalTask predecessor = autoTask(project, 2L);
		NormalTask task = splitTask(project, undoController, withResource);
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
	@CsvSource({ "0.2, false", "0.5, false", "1.0, false", "0.2, true", "0.5, true", "1.0, true" })
	void recalculateKeepsAProgressedManualSplit(double percentComplete, boolean withResource) {
		for (String startDate : List.of(MONDAY, TUESDAY)) {
			DataFactoryUndoController undoController = new DataFactoryUndoController();
			Project project = newProject(undoController, startDate);
			NormalTask task = splitTask(project, undoController, withResource);
			task.setPercentComplete(percentComplete);
			List<String> before = taskIntervals(task);
			long finish = task.getEnd();

			for (int pass = 0; pass < 3; pass++) {
				project.recalculate();
				assertEquals(finish, task.getEnd(), startDate + " pass " + pass);
				assertEquals(before, taskIntervals(task), startDate + " pass " + pass);
				if (percentComplete == 1.0D) assertEquals(task.getEnd(), task.getStop(), startDate + " pass " + pass);
			}
		}
	}

	/** Every assignment works around the same gaps; the latest one decides the finish (#2971). */
	@ParameterizedTest
	@CsvSource({ "0, 0, 0.0, 2026-12-16T17:00", "0, 1, 0.0, 2026-12-17T17:00", "1, 1, 0.0, 2026-12-17T17:00",
		"0, 0, 0.5, 2026-12-16T17:00", "0, 1, 0.5, 2026-12-17T17:00", "1, 1, 0.5, 2026-12-17T17:00" })
	void recalculateKeepsTheGapsForSeveralAndDelayedAssignments(long firstDelay, long secondDelay,
			double percentComplete, String expectedFinish) {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = newProject(undoController, MONDAY);
		NormalTask task = autoTask(project, 6L);
		task.setEffortDriven(false);
		assign(project, task, firstDelay * DAY);
		assign(project, task, secondDelay * DAY);
		splitTask(task, undoController);
		project.recalculate();
		if (percentComplete > 0D) task.setPercentComplete(percentComplete);
		List<String> before = taskIntervals(task);
		long expected = LocalDateTime.parse(expectedFinish).toInstant(ZoneOffset.UTC).toEpochMilli();
		assertEquals(3, before.size());

		for (int pass = 0; pass < 3; pass++) {
			project.recalculate();
			assertEquals(expected, task.getEnd(), "pass " + pass);
			assertEquals(before, taskIntervals(task), "pass " + pass);
		}
	}

	/** The fixture works on 12/7, 12/9 and 12/11-12/16, so progress must skip the gaps on 12/8 and 12/10 (#2933). */
	@ParameterizedTest
	@CsvSource({
		"0.2, 2026-12-09T09:36, false", "0.5, 2026-12-11T17:00, false", "1.0, 2026-12-16T17:00, false",
		"0.2, 2026-12-09T09:36, true", "0.5, 2026-12-11T17:00, true", "1.0, 2026-12-16T17:00, true" })
	void stopOfASplitTaskSkipsTheGaps(double percentComplete, String expectedStop, boolean withResource) {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = newProject(undoController, MONDAY);
		NormalTask task = splitTask(project, undoController, withResource);
		long work = task.getWork(null);
		long expected = LocalDateTime.parse(expectedStop).toInstant(ZoneOffset.UTC).toEpochMilli();

		task.setPercentComplete(percentComplete);
		assertEquals(expected, task.getStop());
		// getCompletedThrough must match getStop for split tasks (issue #2972)
		assertEquals(expected, task.getCompletedThrough(), "getCompletedThrough must skip gaps like getStop");
		if (percentComplete == 1.0D) assertEquals(task.getEnd(), task.getStop());
		assertTrue(task.getResume() >= task.getStop());
		assertEquals(work * percentComplete, task.getActualWork(null), 1000D, "gaps must not become actual work");

		task.setPercentComplete(0D);
		task.setStop(expected);
		assertEquals(expected, task.getStop(), "a stop date must read back unchanged");
		assertEquals(percentComplete, task.getPercentComplete(), 1e-6D);

		// setCompletedThrough round-trip for split tasks (issue #2972)
		task.setPercentComplete(0D);
		task.setCompletedThrough(expected);
		assertEquals(expected, task.getCompletedThrough(), "setCompletedThrough must read back unchanged");
		assertEquals(percentComplete, task.getPercentComplete(), 1e-6D);
	}

	/**
	 * The fixture works on days 0, 2 and 4-7 and is 20% complete (1.2 days). The predecessor releases the
	 * remaining 4.8 days inside the second work segment, inside the second gap, or after both gaps.
	 */
	@ParameterizedTest
	@CsvSource({ "2.5, false", "3.0, false", "5.0, false", "2.5, true", "3.0, true", "5.0, true" })
	void dependencyMovesOnlyTheRemainingWorkOfAProgressedManualSplit(double predecessorDays, boolean withResource) throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = newProject(undoController, MONDAY);
		NormalTask predecessor = autoTask(project, 1L);
		predecessor.setDuration((long) (predecessorDays * DAY));
		NormalTask task = splitTask(project, undoController, withResource);
		task.setPercentComplete(0.2D);
		project.recalculate();
		List<String> original = taskIntervals(task);
		long originalFinish = task.getEnd();
		long start = task.getStart();

		DependencyService dependencyService = DependencyService.getInstance();
		Dependency dependency = dependencyService.newDependency(predecessor, task, DependencyType.FS, 0L, this);
		project.recalculate();

		WorkCalendar calendar = task.getEffectiveWorkCalendar();
		List<long[]> expected = new ArrayList<>();
		expected.add(span(calendar, start, 0D, 1D));
		expected.add(span(calendar, start, 2D, 2.2D));
		if (predecessorDays == 2.5D) {
			expected.add(span(calendar, start, 2.5D, 3D));
			expected.add(span(calendar, start, 4D, 8.3D));
		} else if (predecessorDays == 3.0D) {
			expected.add(span(calendar, start, 4D, 8.8D));
		} else {
			expected.add(span(calendar, start, 5D, 9.8D));
		}
		List<String> pushed = taskIntervals(task);
		assertEquals(intervalTexts(expected), pushed);
		assertEquals(expected.get(expected.size() - 1)[1], task.getEnd());
		project.recalculate();
		assertEquals(pushed, taskIntervals(task));

		dependencyService.remove(dependency, this, false);
		project.recalculate();
		assertEquals(originalFinish, task.getEnd());
		assertEquals(original, taskIntervals(task));
	}

	/** Positions are working days after the task start. A whole-day end is a gap start, stored as the next opening. */
	private long[] span(WorkCalendar calendar, long start, double fromDays, double toDays) {
		return new long[] { calendar.add(start, Math.round(fromDays * DAY), false),
			calendar.add(start, Math.round(toDays * DAY), toDays != Math.rint(toDays)) };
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
		target.relocateSplitGaps(dayStart);
		target.getCurrentSchedule().setStart(dayStart);
		target.getCurrentSchedule().setFinish(finish);
		assertEquals(sourceWork, segmentAndGapWork(target),
			"the target's pre-copy split geometry must not come back when it moves");
	}

	/** The late start includes the gaps, so a predecessor without real float stays critical (#3067). */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void lateStartIncludesTheGapsAndKeepsThePredecessorCritical(boolean withResource) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask predecessor = autoTask(project, 2L);
		NormalTask task = splitTask(project, undo, withResource);
		DependencyService.getInstance().newDependency(predecessor, task, DependencyType.FS, 0L, this);

		for (int pass = 0; pass < 2; pass++) {
			project.recalculate();
			assertDates(predecessor, "2026-12-07T08:00", "2026-12-08T17:00");
			assertDates(task, "2026-12-09T08:00", "2026-12-18T17:00");
			assertEquals(List.of(DAY, DAY, DAY, DAY, 4L * DAY), segmentAndGapWork(task));
			assertNoFloat(task, "2026-12-09T08:00", "2026-12-18T17:00");
			assertNoFloat(predecessor, "2026-12-07T08:00", "2026-12-08T17:00");
		}
	}

	/** A contour that already holds the gaps must not get the gaps of the task a second time (#3067). */
	@Test
	void lateStartDoesNotAddTheGapsAgainToAContourThatHoldsThem() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask predecessor = autoTask(project, 2L);
		NormalTask task = splitTaskWithGapsInItsContour(project, undo);
		DependencyService.getInstance().newDependency(predecessor, task, DependencyType.FS, 0L, this);
		project.recalculate();

		assertDates(task, "2026-12-09T08:00", "2026-12-18T17:00");
		assertNoFloat(task, "2026-12-09T08:00", "2026-12-18T17:00");
		assertNoFloat(predecessor, "2026-12-07T08:00", "2026-12-08T17:00");
	}

	/** SS and SNLT turn a late start into a late finish, so they need the same gaps (#3067). */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void lateFinishFromALateStartIncludesTheGaps(boolean withResource) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask task = splitTask(project, undo, withResource);
		NormalTask successor = autoTask(project, 10L);
		Dependency dependency = DependencyService.getInstance().newDependency(task, successor, DependencyType.SS, 0L, this);
		project.recalculate();
		assertNoFloat(task, "2026-12-07T08:00", "2026-12-16T17:00");

		DependencyService.getInstance().remove(dependency, this, false);
		task.setScheduleConstraint(ConstraintType.Kind.SNLT, task.getStart());
		project.recalculate();
		assertNoFloat(task, "2026-12-07T08:00", "2026-12-16T17:00");
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void lateStartOfAProgressedSplitIncludesTheGaps(boolean withResource) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask task = splitTask(project, undo, withResource);
		task.setPercentComplete(0.5D);
		project.recalculate();
		assertNoFloat(task, "2026-12-07T08:00", "2026-12-16T17:00");
	}

	/** A start taken from a required finish leaves room for the gaps, so the task ends on that date (#3073). */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void finishNoEarlierThanEndsASplitOnTheConstraintDate(boolean withResource) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask task = splitTask(project, undo, withResource);
		task.setScheduleConstraint(ConstraintType.Kind.FNET, utc("2026-12-23T17:00"));
		assertSplitStaysAt(project, task, "2026-12-14T08:00", "2026-12-23T17:00");
	}

	/** The gaps keep their work length when the start found from the finish moves them across a weekend (#3073). */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void finishNoEarlierThanKeepsGapsThatMoveAcrossAWeekend(boolean withResource) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask task = splitTask(project, undo, withResource);
		task.setScheduleConstraint(ConstraintType.Kind.FNET, utc("2026-12-28T17:00"));
		assertSplitStaysAt(project, task, "2026-12-17T08:00", "2026-12-28T17:00");
	}

	@Test
	void finishNoEarlierThanDoesNotAddTheGapsAgainToAContourThatHoldsThem() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask task = splitTaskWithGapsInItsContour(project, undo);
		task.setScheduleConstraint(ConstraintType.Kind.FNET, utc("2026-12-23T17:00"));
		for (int pass = 0; pass < 2; pass++) {
			project.recalculate();
			assertDates(task, "2026-12-14T08:00", "2026-12-23T17:00");
		}
	}

	/** The delayed assignment ends nine working days after the task starts. */
	@Test
	void finishNoEarlierThanIncludesTheDelayOfASplitAssignment() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask task = autoTask(project, 6L);
		assign(project, task, DAY);
		splitTask(task, undo);
		task.setScheduleConstraint(ConstraintType.Kind.FNET, utc("2026-12-23T17:00"));
		for (int pass = 0; pass < 2; pass++) {
			project.recalculate();
			assertDates(task, "2026-12-11T08:00", "2026-12-23T17:00");
		}
	}

	/** FNLT takes the start from the finish as well, here against a predecessor that asks for a later start (#3073). */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void finishNoLaterThanEndsASplitOnTheConstraintDate(boolean withResource) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask predecessor = autoTask(project, 10L);
		NormalTask task = splitTask(project, undo, withResource);
		DependencyService.getInstance().newDependency(predecessor, task, DependencyType.FS, 0L, this);
		task.setScheduleConstraint(ConstraintType.Kind.FNLT, utc("2026-12-23T17:00"));
		assertSplitStaysAt(project, task, "2026-12-14T08:00", "2026-12-23T17:00");
	}

	/** FF and SF ask for a finish of 12/18, so the split successor must not end later by its gaps (#3073). */
	@ParameterizedTest
	@CsvSource({ "FF, false", "FF, true", "SF, false", "SF, true" })
	void finishLinksEndASplitSuccessorOnTheRequiredDate(String type, boolean withResource) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		boolean fromStart = "SF".equals(type);
		NormalTask predecessor = autoTask(project, fromStart ? 2L : 10L);
		if (fromStart) predecessor.setScheduleConstraint(ConstraintType.Kind.SNET, utc("2026-12-21T08:00"));
		NormalTask task = splitTask(project, undo, withResource);
		DependencyService.getInstance().newDependency(predecessor, task, fromStart ? DependencyType.SF : DependencyType.FF, 0L, this);
		assertSplitStaysAt(project, task, "2026-12-09T08:00", "2026-12-18T17:00");
	}

	/** The constraint delays only the remaining work, and the gaps before it are not counted again (#3073). */
	@ParameterizedTest
	@CsvSource({ "0.1, false", "0.1, true", "0.5, false", "0.5, true" })
	void finishNoEarlierThanEndsAProgressedSplitOnTheConstraintDate(double complete, boolean withResource) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask task = splitTask(project, undo, withResource);
		task.setPercentComplete(complete);
		task.setScheduleConstraint(ConstraintType.Kind.FNET, utc("2026-12-23T17:00"));
		project.recalculate();
		assertDates(task, "2026-12-07T08:00", "2026-12-23T17:00");
	}

	/** An ALAP task takes its dates from the late schedule, which must include and move the gaps (#3072). */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void asLateAsPossibleKeepsTheGapsOfASplit(boolean withResource) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		autoTask(project, 15L);
		NormalTask task = splitTask(project, undo, withResource);
		task.setScheduleConstraint(ConstraintType.Kind.ALAP, 0L);
		assertSplitStaysAt(project, task, "2026-12-16T08:00", "2026-12-25T17:00");
	}

	/** The successor limits the late finish, so the split ends right before it (#3072). */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void asLateAsPossibleSplitEndsBeforeItsSuccessor(boolean withResource) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		autoTask(project, 15L);
		NormalTask task = splitTask(project, undo, withResource);
		NormalTask successor = autoTask(project, 2L);
		DependencyService.getInstance().newDependency(task, successor, DependencyType.FS, 0L, this);
		task.setScheduleConstraint(ConstraintType.Kind.ALAP, 0L);
		successor.setScheduleConstraint(ConstraintType.Kind.ALAP, 0L);
		assertSplitStaysAt(project, task, "2026-12-14T08:00", "2026-12-23T17:00");
		assertDates(successor, "2026-12-24T08:00", "2026-12-25T17:00");
	}

	/** Going back to ASAP returns the split to the project start with the same gaps (#3072). */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void switchingBetweenAlapAndAsapKeepsTheGaps(boolean withResource) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		autoTask(project, 15L);
		NormalTask task = splitTask(project, undo, withResource);
		List<String> original = taskIntervals(task);
		task.setScheduleConstraint(ConstraintType.Kind.ALAP, 0L);
		project.recalculate();
		task.setScheduleConstraint(ConstraintType.Kind.ASAP, 0L);
		assertSplitStaysAt(project, task, "2026-12-07T08:00", "2026-12-16T17:00");
		assertEquals(original, taskIntervals(task));
	}

	@Test
	void asLateAsPossibleDoesNotAddTheGapsAgainToAContourThatHoldsThem() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		autoTask(project, 15L);
		NormalTask task = splitTaskWithGapsInItsContour(project, undo);
		task.setScheduleConstraint(ConstraintType.Kind.ALAP, 0L);
		for (int pass = 0; pass < 2; pass++) {
			project.recalculate();
			assertDates(task, "2026-12-16T08:00", "2026-12-25T17:00");
		}
	}

	/** Scheduling from the finish takes ALAP dates from the late schedule and ASAP dates from the early one (#3072). */
	@ParameterizedTest
	@CsvSource({ "ALAP, false", "ALAP, true", "ASAP, false", "ASAP, true" })
	void schedulingFromTheFinishKeepsTheGapsOfASplit(ConstraintType.Kind constraint, boolean withResource) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = newProject(undo, MONDAY);
		NormalTask longTask = autoTask(project, 15L);
		NormalTask task = splitTask(project, undo, withResource);
		project.setForward(false);
		project.setEndConstraint(utc("2026-12-25T17:00"));
		longTask.setScheduleConstraint(ConstraintType.Kind.ALAP, 0L);
		task.setScheduleConstraint(constraint, 0L);
		if (constraint == ConstraintType.Kind.ALAP)
			assertSplitStaysAt(project, task, "2026-12-16T08:00", "2026-12-25T17:00");
		else
			assertSplitStaysAt(project, task, "2026-12-07T08:00", "2026-12-16T17:00");
	}

	private void assertSplitStaysAt(Project project, NormalTask task, String start, String finish) {
		for (int pass = 0; pass < 2; pass++) {
			project.recalculate();
			assertDates(task, start, finish);
			assertEquals(List.of(DAY, DAY, DAY, DAY, 4L * DAY), segmentAndGapWork(task));
		}
	}

	private NormalTask splitTaskWithGapsInItsContour(Project project, DataFactoryUndoController undo) throws Exception {
		NormalTask task = autoTask(project, 6L);
		assign(project, task, 0L);
		Assignment assignment = (Assignment) task.getAssignments().getFirst();
		WorkCalendar calendar = task.getEffectiveWorkCalendar();
		long start = task.getStart();
		assignment.split(this, calendar.add(start, DAY, false), calendar.add(start, 2L * DAY, false));
		assignment.split(this, calendar.add(start, 3L * DAY, false), calendar.add(start, 4L * DAY, false));
		splitTask(task, undo);
		assertTrue(assignment.getWorkContour().isPersonal());
		assertEquals(8L * DAY, assignment.getDuration());
		return task;
	}

	private void assertDates(NormalTask task, String start, String finish) {
		assertEquals(start + " - " + finish, dateTime(task.getStart()) + " - " + dateTime(task.getEnd()));
	}

	private void assertNoFloat(NormalTask task, String lateStart, String lateFinish) {
		assertEquals(LocalDateTime.parse(lateStart), LocalDateTime.ofEpochSecond(task.getLateStart() / 1000L, 0, ZoneOffset.UTC));
		assertEquals(LocalDateTime.parse(lateFinish), LocalDateTime.ofEpochSecond(task.getLateFinish() / 1000L, 0, ZoneOffset.UTC));
		assertEquals(0L, task.getStartSlack());
		assertEquals(0L, task.getFinishSlack());
		assertTrue(task.isCritical());
	}

	private static LocalDateTime dateTime(long millis) {
		return LocalDateTime.ofEpochSecond(millis / 1000L, 0, ZoneOffset.UTC);
	}

	private static long utc(String dateTime) {
		return LocalDateTime.parse(dateTime).toInstant(ZoneOffset.UTC).toEpochMilli();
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

	private NormalTask splitTask(Project project, DataFactoryUndoController undoController, boolean withResource) {
		NormalTask task = autoTask(project, 6L);
		if (withResource) assign(project, task, 0L);
		return splitTask(task, undoController);
	}

	private void assign(Project project, NormalTask task, long delay) {
		AssignmentService.getInstance().newAssignment(task, project.getResourcePool().newResourceInstance(), 1.0D, delay, this);
	}

	private NormalTask splitTask(NormalTask task, DataFactoryUndoController undoController) {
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
