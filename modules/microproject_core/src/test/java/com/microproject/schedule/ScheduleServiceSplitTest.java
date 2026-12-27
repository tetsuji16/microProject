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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.field.FieldContext;

import com.microproject.document.ObjectEvent;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;
import com.microproject.options.CalendarOption;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.task.Project;
import com.microproject.model.task.NormalTask;
import com.microproject.schedule.IntervalConsumer;
import com.microproject.undo.DataFactoryUndoController;

class ScheduleServiceSplitTest {
	@Test
	void failedOrdinaryTaskSplitRestoresModelAndDiscardsEventsAndUndo() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project) {
			@Override
			public void split(Object source, long from, long to) {
				super.split(source, from, to);
				throw new IllegalStateException("split application failed");
			}
		};
		project.connectTask(task);
		task.setDuration(3L * CalendarOption.getInstance().getMillisPerDay());
		undoController.discardAllEdits();
		task.setDirty(false);
		project.markSaved();
		long originalStart = task.getStart();
		long originalEnd = task.getEnd();
		long originalDuration = task.getDurationMillis();
		List<com.microproject.model.task.TaskSplitInterval> originalDetails = task.getTaskSplitIntervals();
		long splitFrom = task.getEffectiveWorkCalendar().add(originalStart,
			CalendarOption.getInstance().getMillisPerDay(), false);
		long splitTo = task.getEffectiveWorkCalendar().add(splitFrom,
			CalendarOption.getInstance().getMillisPerDay(), false);
		long revision = project.getMutationState().revision();
		AtomicInteger objectEvents = new AtomicInteger();
		AtomicInteger scheduleEvents = new AtomicInteger();
		ObjectEvent.Listener objectListener = event -> objectEvents.incrementAndGet();
		com.microproject.schedule.ScheduleEventListener scheduleListener = event -> scheduleEvents.incrementAndGet();
		project.addObjectListener(objectListener);
		project.addScheduleListener(scheduleListener);
		try {
			assertEquals("split application failed", assertThrows(IllegalStateException.class,
				() -> ScheduleService.getInstance().split(this, task, splitFrom, splitTo,
					undoController.getEditSupport())).getMessage());
		} finally {
			project.removeObjectListener(objectListener);
			project.removeScheduleListener(scheduleListener);
		}

		assertEquals(originalDetails, task.getTaskSplitIntervals());
		assertTrue(task.getManualTaskSplitIntervals().isEmpty());
		assertTrue(task.getLevelingTaskSplitIntervals().isEmpty());
		assertEquals(originalStart, task.getStart());
		assertEquals(originalEnd, task.getEnd());
		assertEquals(originalDuration, task.getDurationMillis());
		assertFalse(task.isDirty());
		assertFalse(project.isDirty());
		assertFalse(project.isGroupDirty(), "rollback must also restore the group-dirty flag");
		assertEquals(revision, project.getMutationState().revision());
		assertFalse(undoController.canUndo());
		assertFalse(undoController.canRedo());
		assertEquals(0, objectEvents.get());
		assertEquals(0, scheduleEvents.get());
	}

	@Test
	void failedOrdinaryAssignmentSplitRestoresAssignmentAndTaskAndDiscardsEventsAndUndo() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		long day = CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(3L * day);
		Assignment sourceAssignment = AssignmentService.getInstance().newAssignment(task,
			resourcePool.newResourceInstance(), 1.0D, 0L, this);
		Assignment assignment = sourceAssignment;
		ScheduleService failingService = new ScheduleService() {
			@Override
			void applyOrdinarySplit(com.microproject.schedule.Schedule schedule, Object source, long from, long to) {
				super.applyOrdinarySplit(schedule, source, from, to);
				throw new IllegalStateException("assignment split application failed");
			}
		};
		undoController.discardAllEdits();
		assignment.setDirty(false);
		task.setDirty(false);
		project.setDirty(false);
		long originalStart = assignment.getStart();
		long originalEnd = assignment.getEnd();
		long originalTaskStart = task.getStart();
		long originalTaskEnd = task.getEnd();
		long originalDuration = task.getDurationMillis();
		List<String> originalAssignmentIntervals = assignmentIntervals(assignment);
		List<String> originalTaskIntervals = taskIntervals(task);
		long splitFrom = assignment.getEffectiveWorkCalendar().add(originalStart, day, false);
		long splitTo = assignment.getEffectiveWorkCalendar().add(splitFrom, day, false);
		long revision = project.getMutationState().revision();
		AtomicInteger objectEvents = new AtomicInteger();
		AtomicInteger scheduleEvents = new AtomicInteger();
		ObjectEvent.Listener objectListener = event -> objectEvents.incrementAndGet();
		com.microproject.schedule.ScheduleEventListener scheduleListener = event -> scheduleEvents.incrementAndGet();
		project.addObjectListener(objectListener);
		project.addScheduleListener(scheduleListener);
		try {
			assertEquals("assignment split application failed", assertThrows(IllegalStateException.class,
				() -> failingService.split(this, assignment, splitFrom, splitTo,
					undoController.getEditSupport())).getMessage());
		} finally {
			project.removeObjectListener(objectListener);
			project.removeScheduleListener(scheduleListener);
		}

		assertEquals(originalAssignmentIntervals, assignmentIntervals(assignment));
		assertEquals(originalTaskIntervals, taskIntervals(task));
		assertEquals(originalStart, assignment.getStart());
		assertEquals(originalEnd, assignment.getEnd());
		assertEquals(originalTaskStart, task.getStart());
		assertEquals(originalTaskEnd, task.getEnd());
		assertEquals(originalDuration, task.getDurationMillis());
		assertFalse(assignment.isDirty());
		assertFalse(task.isDirty());
		assertFalse(project.isDirty());
		assertEquals(revision, project.getMutationState().revision());
		assertFalse(undoController.canUndo());
		assertFalse(undoController.canRedo());
		assertEquals(0, objectEvents.get());
		assertEquals(0, scheduleEvents.get());
	}

	@Test
	void failedIntervalMoveRestoresTaskAndDiscardsEventsAndUndo() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project) {
			@Override
			public void moveInterval(Object source, long start, long end, ScheduleInterval oldInterval, boolean isChild) {
				super.moveInterval(source, start, end, oldInterval, isChild);
				throw new IllegalStateException("interval application failed");
			}
		};
		project.connectTask(task);
		task.setDuration(2L * CalendarOption.getInstance().getMillisPerDay());
		undoController.discardAllEdits();
		task.setDirty(false);
		project.setDirty(false);
		long originalStart = task.getStart();
		long originalEnd = task.getEnd();
		long revision = project.getMutationState().revision();
		AtomicInteger objectEvents = new AtomicInteger();
		AtomicInteger scheduleEvents = new AtomicInteger();
		ObjectEvent.Listener objectListener = event -> objectEvents.incrementAndGet();
		com.microproject.schedule.ScheduleEventListener scheduleListener = event -> scheduleEvents.incrementAndGet();
		project.addObjectListener(objectListener);
		project.addScheduleListener(scheduleListener);
		try {
			assertEquals("interval application failed", assertThrows(IllegalStateException.class,
				() -> ScheduleService.getInstance().setInterval(this, task, originalStart + CalendarOption.getInstance().getMillisPerDay(),
					originalEnd + CalendarOption.getInstance().getMillisPerDay(), new ScheduleInterval(originalStart, originalEnd),
					undoController.getEditSupport())).getMessage());
		} finally {
			project.removeObjectListener(objectListener);
			project.removeScheduleListener(scheduleListener);
		}

		assertEquals(originalStart, task.getStart());
		assertEquals(originalEnd, task.getEnd());
		assertFalse(task.isDirty());
		assertFalse(project.isDirty());
		assertEquals(revision, project.getMutationState().revision());
		assertFalse(undoController.canUndo());
		assertFalse(undoController.canRedo());
		assertEquals(0, objectEvents.get());
		assertEquals(0, scheduleEvents.get());
	}

	@Test
	void failedAssignmentIntervalMoveRestoresAssignmentTaskAndDiscardsEventsAndUndo() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		task.setDuration(2L * CalendarOption.getInstance().getMillisPerDay());
		Assignment original = AssignmentService.getInstance().newAssignment(task, resourcePool.newResourceInstance(), 1.0D, 0L, this);
		Assignment assignment = original;
		ScheduleService failingService = new ScheduleService() {
			@Override
			protected void applyInterval(com.microproject.schedule.Schedule schedule, Object source,
					long start, long end, ScheduleInterval interval) {
				super.applyInterval(schedule, source, start, end, interval);
				if (schedule == assignment) throw new IllegalStateException("assignment interval application failed");
			}
		};
		undoController.discardAllEdits();
		assignment.setDirty(false);
		task.setDirty(false);
		project.setDirty(false);
		long originalStart = original.getStart();
		long originalEnd = original.getEnd();
		long taskStart = task.getStart();
		long taskEnd = task.getEnd();
		long revision = project.getMutationState().revision();
		AtomicInteger objectEvents = new AtomicInteger();
		AtomicInteger scheduleEvents = new AtomicInteger();
		ObjectEvent.Listener objectListener = event -> objectEvents.incrementAndGet();
		com.microproject.schedule.ScheduleEventListener scheduleListener = event -> scheduleEvents.incrementAndGet();
		project.addObjectListener(objectListener);
		project.addScheduleListener(scheduleListener);
		try {
			assertEquals("assignment interval application failed", assertThrows(IllegalStateException.class,
				() -> failingService.setInterval(this, assignment,
					originalStart + CalendarOption.getInstance().getMillisPerDay(),
					originalEnd + CalendarOption.getInstance().getMillisPerDay(), new ScheduleInterval(originalStart, originalEnd),
					undoController.getEditSupport())).getMessage());
		} finally {
			project.removeObjectListener(objectListener);
			project.removeScheduleListener(scheduleListener);
		}

		assertEquals(originalStart, original.getStart());
		assertEquals(originalEnd, original.getEnd());
		assertEquals(taskStart, task.getStart());
		assertEquals(taskEnd, task.getEnd());
		assertFalse(assignment.isDirty());
		assertFalse(original.isDirty());
		assertFalse(task.isDirty());
		assertFalse(project.isDirty());
		assertEquals(revision, project.getMutationState().revision());
		assertFalse(undoController.canUndo());
		assertFalse(undoController.canRedo());
		assertEquals(0, objectEvents.get());
		assertEquals(0, scheduleEvents.get());
	}

	@Test
	void splittingProjectDoesNotCreateUndoEditWhenNothingChanges() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);

		long originalStart = project.getStart();
		long originalEnd = project.getEnd();

		ScheduleService.getInstance().split(this, project, originalStart, originalStart, undoController.getEditSupport());

		assertEquals(originalStart, project.getStart());
		assertEquals(originalEnd, project.getEnd());
		assertFalse(undoController.canUndo());
	}

	@Test
	void splitReturnsFalseForReadOnlySchedules() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		task.setExternal(true);

		long originalStart = task.getStart();
		long originalEnd = task.getEnd();

		boolean changed = ScheduleService.getInstance().split(this, task, originalStart, originalStart, undoController.getEditSupport());

		assertFalse(changed);
		assertEquals(originalStart, task.getStart());
		assertEquals(originalEnd, task.getEnd());
		assertFalse(undoController.canUndo());
	}

	@Test
	void setCompletedReturnsFalseForReadOnlySchedules() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		task.setExternal(true);

		long originalCompleted = task.getCompletedThrough();
		boolean changed = ScheduleService.getInstance().setCompleted(this, task, originalCompleted + 24L * 60L * 60L * 1000L,
				undoController.getEditSupport());

		assertFalse(changed);
		assertEquals(originalCompleted, task.getCompletedThrough());
		assertFalse(undoController.canUndo());
	}

	@Test
	void splittingUnassignedTaskAddsTaskOwnedGapAndUndoRedoRestoreIt() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		task.setDuration(3L * CalendarOption.getInstance().getMillisPerDay());
		undoController.discardAllEdits();
		project.setDirty(false);
		task.setDirty(false);
		long originalStart = task.getStart();
		long originalEnd = task.getEnd();
		long splitFrom = task.getEffectiveWorkCalendar().add(originalStart,
			CalendarOption.getInstance().getMillisPerDay(), false);
		long splitEnd = task.getEffectiveWorkCalendar().add(splitFrom,
			CalendarOption.getInstance().getMillisPerDay(), false);

		boolean changed = ScheduleService.getInstance().split(this, task, splitFrom, splitEnd,
			undoController.getEditSupport());

		assertTrue(changed);
		assertEquals(originalStart, task.getStart());
		assertTrue(task.getEnd() > originalEnd, "task finish must move to retain work after the nonworking gap");
		assertEquals(List.of(originalStart + ":" + splitFrom, splitEnd + ":" + task.getEnd()), taskIntervals(task));
		assertTrue(undoController.canUndo());
		undoController.undo();
		assertTrue(task.getTaskSplitIntervals().isEmpty());
		assertEquals(List.of(originalStart + ":" + originalEnd), taskIntervals(task));
		undoController.redo();
		assertEquals(List.of(originalStart + ":" + splitFrom, splitEnd + ":" + task.getEnd()), taskIntervals(task));
		long splitFinish = task.getEnd();
		project.recalculate();
		assertEquals(splitFinish, task.getEnd(), "ordinary schedule recalculation must not erase a task-owned gap");
		assertEquals(List.of(originalStart + ":" + splitFrom, splitEnd + ":" + task.getEnd()), taskIntervals(task));
	}

	@Test
	void splittingAssignedTaskAddsOneGapAndUndoRedoRestoreIt() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		long day = CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(3L * day);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task,
			resourcePool.newResourceInstance(), 1.0D, 0L, this);
		Assignment secondAssignment = AssignmentService.getInstance().newAssignment(task,
			resourcePool.newResourceInstance(), 1.0D, 0L, this);
		long splitFrom = assignment.getEffectiveWorkCalendar().add(task.getStart(), day, false);
		long splitTo = assignment.getEffectiveWorkCalendar().add(splitFrom, day, false);
		List<String> originalIntervals = assignmentIntervals(assignment);
		List<String> originalSecondIntervals = assignmentIntervals(secondAssignment);
		List<String> originalTaskIntervals = taskIntervals(task);
		long originalDuration = assignment.getDurationMillis();
		undoController.discardAllEdits();

		boolean changed = ScheduleService.getInstance().split(this, task, splitFrom, splitTo,
			undoController.getEditSupport());

		assertTrue(changed);
		List<String> splitTaskIntervals = taskIntervals(task);
		List<String> splitIntervals = assignmentIntervals(assignment);
		assertEquals(2, splitIntervals.size(), "the work of every assigned resource is interrupted with its task");
		assertTrue(splitIntervals.get(1).startsWith(splitTo + ":"), splitIntervals::toString);
		assertEquals(splitIntervals, assignmentIntervals(secondAssignment));
		assertEquals(originalDuration, assignment.getDurationMillis(), "the contour holds no gap");
		assertTrue(splitTaskIntervals.size() > originalTaskIntervals.size());
		assertTrue(undoController.canUndo());
		undoController.undo();
		assertEquals(originalIntervals, assignmentIntervals(assignment));
		assertEquals(originalSecondIntervals, assignmentIntervals(secondAssignment));
		assertEquals(originalTaskIntervals, taskIntervals(task));
		undoController.redo();
		assertEquals(splitIntervals, assignmentIntervals(assignment));
		assertEquals(splitIntervals, assignmentIntervals(secondAssignment));
		assertEquals(splitTaskIntervals, taskIntervals(task));
		long splitFinish = task.getEnd();
		project.recalculate();
		assertEquals(splitFinish, task.getEnd(), "ordinary schedule recalculation must preserve task-owned gaps with assignments");
		assertEquals(splitTaskIntervals, taskIntervals(task));
	}

	/** #3174: a split that leaves the work ending with a morning reports noon, and clearing it restores the finish. */
	@Test
	void splitEndingWithTheMorningFinishesAtNoonAndClearLevelingRestoresTheFinish() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("test", undoController), undoController);
		project.initialize(false, false);
		long fixedStart = LocalDateTime.of(2030, 6, 3, 8, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
		project.setStart(fixedStart);
		project.setStartConstraint(fixedStart);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		long day = CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(3L * day);
		var calendar = task.getEffectiveWorkCalendar();
		long splitFrom = calendar.add(task.getStart(), day, false);
		long splitTo = calendar.add(splitFrom, day, false);
		assertTrue(ScheduleService.getInstance().split(this, task, splitFrom, splitTo, null));
		long finishBefore = task.getEnd();

		assertTrue(ScheduleService.getInstance().splitForLeveling(this, task,
			calendar.add(splitFrom, day / 2L, false), calendar.add(splitTo, day / 2L, false)));
		assertEquals(LocalDateTime.of(2030, 6, 7, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), task.getEnd());

		new ResourceLevelingService().clear(project, undoController.getEditSupport());
		assertEquals(finishBefore, task.getEnd());
	}

	@Test
	void overlappingSplitExtendsTheGapOnlyByNewlyAddedTime() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		// A fixed Monday keeps both gaps and the finish inside one working week, so the run day does not change the result (#2172).
		long fixedStart = LocalDateTime.of(2030, 6, 3, 8, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
		project.setStart(fixedStart);
		project.setStartConstraint(fixedStart);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		long day = CalendarOption.getInstance().getMillisPerDay();
		long halfDay = day / 2L;
		task.setDuration(3L * day);
		long originalStart = task.getStart();
		long originalEnd = task.getEnd();
		long splitFrom = task.getEffectiveWorkCalendar().add(originalStart, day, false);
		long splitTo = task.getEffectiveWorkCalendar().add(splitFrom, day, false);

		assertTrue(ScheduleService.getInstance().split(this, task, splitFrom, splitTo, undoController.getEditSupport()));
		long finishAfterFirstSplit = task.getEnd();
		long overlapFrom = task.getEffectiveWorkCalendar().add(splitFrom, halfDay, false);
		long extendedTo = task.getEffectiveWorkCalendar().add(splitTo, halfDay, false);

		assertTrue(ScheduleService.getInstance().split(this, task, overlapFrom, extendedTo, undoController.getEditSupport()));
		assertEquals(finishAfterFirstSplit + halfDay, task.getEnd(),
			"overlapping a prior gap must extend the schedule only by its newly added portion");
		assertEquals(1, task.getTaskSplitIntervals().size(), "overlapping split intervals must have one canonical union");
		assertTrue(task.getEnd() > originalEnd);
	}

	@Test
	void repeatingAnExistingSplitIsANoOpWithoutUndoOrDirtyState() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		task.setDuration(3L * CalendarOption.getInstance().getMillisPerDay());
		long splitFrom = task.getEffectiveWorkCalendar().add(task.getStart(),
			CalendarOption.getInstance().getMillisPerDay(), false);
		long splitTo = task.getEffectiveWorkCalendar().add(splitFrom,
			CalendarOption.getInstance().getMillisPerDay(), false);
		assertTrue(ScheduleService.getInstance().split(this, task, splitFrom, splitTo, undoController.getEditSupport()));
		undoController.discardAllEdits();
		project.setDirty(false);
		task.setDirty(false);

		assertFalse(ScheduleService.getInstance().split(this, task, splitFrom, splitTo, undoController.getEditSupport()));
		assertFalse(undoController.canUndo(), "a repeated split must not create phantom Undo history");
		assertFalse(project.isDirty(), "a repeated split must not dirty the project");
		assertFalse(task.isDirty(), "a repeated split must not dirty the task");
	}

	@Test
	void clearLevelingRemovesOnlyGeneratedSplitCoverageAndUndoRestoresIt() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		// A fixed Monday keeps the manual gap and the finish inside one working week, so the run day does not change the result (#2282).
		long fixedStart = LocalDateTime.of(2030, 6, 3, 8, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
		project.setStart(fixedStart);
		project.setStartConstraint(fixedStart);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		long day = CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(5L * day);
		long start = task.getStart();
		long originalEnd = task.getEnd();
		long manualFrom = task.getEffectiveWorkCalendar().add(start, day, false);
		long manualTo = task.getEffectiveWorkCalendar().add(manualFrom, day, false);
		assertTrue(ScheduleService.getInstance().split(this, task, manualFrom, manualTo, null));
		long generatedFrom = task.getEffectiveWorkCalendar().add(start, day + day / 2L, false);
		long generatedTo = task.getEffectiveWorkCalendar().add(start, 2L * day + day / 2L, false);
		assertTrue(ScheduleService.getInstance().splitForLeveling(this, task, generatedFrom, generatedTo));
		assertEquals(1, task.getTaskSplitIntervals().size(), "manual and generated overlap should remain one visible gap");
		assertEquals(1, task.getManualTaskSplitIntervals().size());
		assertEquals(1, task.getLevelingTaskSplitIntervals().size());
		long endWithBoth = task.getEnd();

		new ResourceLevelingService().clear(project, undoController.getEditSupport());
		assertEquals(List.of(new com.microproject.model.task.TaskSplitInterval(manualFrom - start, manualTo - start)),
			task.getTaskSplitIntervals(), "clear must preserve the manual interval even where it overlapped a generated split");
		assertTrue(task.getEnd() < endWithBoth);
		assertTrue(undoController.canUndo(), "clear must be undoable when it removes generated split state");
		undoController.undo();
		assertEquals(endWithBoth, task.getEnd());
		assertEquals(1, task.getLevelingTaskSplitIntervals().size());
		undoController.redo();
		assertEquals(originalEnd + (manualTo - manualFrom), task.getEnd(),
			"after clearing, only the manual gap's elapsed duration remains");
		assertTrue(task.getLevelingTaskSplitIntervals().isEmpty());
	}

	@Test
	void manualOwnershipAddedOverGeneratedSplitIsUndoableAndSurvivesClear() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		long day = CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(5L * day);
		long start = task.getStart();
		long generatedFrom = task.getEffectiveWorkCalendar().add(start, day, false);
		long generatedTo = task.getEffectiveWorkCalendar().add(generatedFrom, day, false);
		assertTrue(ScheduleService.getInstance().splitForLeveling(this, task, generatedFrom, generatedTo));
		List<com.microproject.model.task.TaskSplitInterval> visibleBeforeManual = task.getTaskSplitIntervals();
		long finishBeforeManual = task.getEnd();
		undoController.discardAllEdits();

		assertTrue(ScheduleService.getInstance().split(this, task, generatedFrom, generatedTo,
			undoController.getEditSupport()),
			"adding manual ownership is a real edit even when it does not change visible split coverage");
		assertEquals(visibleBeforeManual, task.getTaskSplitIntervals());
		assertEquals(finishBeforeManual, task.getEnd());
		assertEquals(1, task.getManualTaskSplitIntervals().size());
		assertEquals(1, task.getLevelingTaskSplitIntervals().size());
		assertTrue(undoController.canUndo());

		undoController.undo();
		assertTrue(task.getManualTaskSplitIntervals().isEmpty());		assertEquals(1, task.getLevelingTaskSplitIntervals().size());
		undoController.redo();
		assertEquals(1, task.getManualTaskSplitIntervals().size());
		assertEquals(1, task.getLevelingTaskSplitIntervals().size());

		new ResourceLevelingService().clear(project, undoController.getEditSupport());
		assertEquals(visibleBeforeManual, task.getTaskSplitIntervals(),
			"clearing leveling must retain the gap that now has manual ownership");
		assertEquals(1, task.getManualTaskSplitIntervals().size());
		assertTrue(task.getLevelingTaskSplitIntervals().isEmpty());
	}

	@Test
	void samePositionSplitGapUsesTheEffectiveCalendarsWorkingDay() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("split-gap-six-hour-day", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		DurationDefaults defaults = new DurationDefaults(360.0D, 1800.0D, 20.0D,
			TimeUnit.HOURS, TimeUnit.HOURS);
		project.setDurationDefaults(defaults);
		WorkingCalendar calendar = WorkingCalendar.getInstanceBasedOn(project.getWorkCalendar());
		calendar.setName("split six-hour day");
		WorkingHours hours = new WorkingHours();
		hours.setInterval(0, WorkingHours.hourTime(9), WorkingHours.hourTime(15));
		WorkDay working = new WorkDay();
		working.setWorkingHours(hours);
		calendar.setWeekDays(working);
		WorkDay nonWorking = new WorkDay();
		nonWorking.getWorkingHours().setNonWorking();
		calendar.setWeekends(nonWorking);
		calendar.invalidate();
		long start = LocalDateTime.of(2030, 6, 3, 9, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
		project.setStart(start);
		project.setStartConstraint(start);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		task.setWorkCalendar(calendar);
		task.getCurrentSchedule().setStart(start);
		task.setDuration(Duration.getInstance(3.0D, TimeUnit.DAYS, defaults));
		project.recalculate();
		long originalEnd = task.getEnd();
		undoController.discardAllEdits();
		long sixHours = 6L * 60L * 60L * 1000L;
		long oneWorkingDay = 24L * 60L * 60L * 1000L;
		assertEquals(sixHours, task.getEffectiveWorkCalendar().getConcreteInstance().getWorkDay(start).getDuration(),
			"fixture must schedule on a six-hour working day");

		assertTrue(ScheduleService.getInstance().split(this, task, task.getStart(), task.getStart(),
			undoController.getEditSupport()));
		assertEquals(List.of(new com.microproject.model.task.TaskSplitInterval(0L, oneWorkingDay)),
			task.getTaskSplitIntervals(),
			"a click-size split on a six-hour day must cover exactly one six-hour working day, not eight hours");
		assertEquals(originalEnd + oneWorkingDay, task.getEnd());

		undoController.undo();
		assertTrue(task.getTaskSplitIntervals().isEmpty());
		assertEquals(originalEnd, task.getEnd());
		undoController.redo();
		assertEquals(List.of(new com.microproject.model.task.TaskSplitInterval(0L, oneWorkingDay)),
			task.getTaskSplitIntervals());
		assertEquals(originalEnd + oneWorkingDay, task.getEnd());
	}

	@Test
	void samePositionSplitGapStaysEightHoursOnTheDefaultCalendar() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("split-gap-eight-hour-day", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		long start = LocalDateTime.of(2030, 6, 3, 8, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
		project.setStart(start);
		project.setStartConstraint(start);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		task.getCurrentSchedule().setStart(start);
		task.setDuration(3L * CalendarOption.getInstance().getMillisPerDay());
		project.recalculate();
		long originalEnd = task.getEnd();
		long oneWorkingDay = 24L * 60L * 60L * 1000L;

		assertTrue(ScheduleService.getInstance().split(this, task, task.getStart(), task.getStart(),
			undoController.getEditSupport()));
		assertEquals(List.of(new com.microproject.model.task.TaskSplitInterval(0L, oneWorkingDay)),
			task.getTaskSplitIntervals(), "a click-size split on an eight-hour day must cover one working day");
		assertEquals(originalEnd + oneWorkingDay, task.getEnd());
	}

	private List<String> taskIntervals(NormalTask task) {
		List<String> intervals = new ArrayList<>();
		task.consumeIntervals(interval -> intervals.add(interval.getStart() + ":" + interval.getEnd()));
		return List.copyOf(intervals);
	}

	private List<String> assignmentIntervals(Assignment assignment) {
		List<String> intervals = new ArrayList<>();
		assignment.consumeIntervals(interval -> intervals.add(interval.getStart() + ":" + interval.getEnd()));
		return List.copyOf(intervals);
	}

	@Test
	void setCompletedClampsProgressDragToTheTaskInterval() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		task.setDuration(2L * 8L * 60L * 60L * 1000L);

		assertTrue(ScheduleService.getInstance().setCompleted(this, task, task.getEnd() + 60L * 60L * 1000L,
			undoController.getEditSupport()));
		assertTrue(task.getCompletedThrough() >= task.getStart());
		assertTrue(task.getCompletedThrough() <= task.getEnd());

		assertTrue(ScheduleService.getInstance().setCompleted(this, task, task.getStart() - 60L * 60L * 1000L,
			undoController.getEditSupport()));
		assertTrue(task.getCompletedThrough() >= task.getStart());
		assertTrue(task.getCompletedThrough() <= task.getEnd());
	}

	@Test
	void setCompletedUndoRestoresPercentDerivedProgressExactly() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setDuration(3L * 8L * 60L * 60L * 1000L);
		project.recalculate();
		task.setPercentComplete(0.4d);
		long originalCompleted = task.getCompletedThrough();
		long laterCompleted = task.getEffectiveWorkCalendar().add(originalCompleted, 8L * 60L * 60L * 1000L, false);

		assertTrue(ScheduleService.getInstance().setCompleted(this, task, laterCompleted, undoController.getEditSupport()));
		long updatedCompleted = task.getCompletedThrough();
		assertTrue(updatedCompleted > originalCompleted);
		undoController.undo();
		assertEquals(originalCompleted, task.getCompletedThrough(), "Undo must restore the exact prior progress instant"
			+ "; percent=" + task.getPercentComplete() + ", actualDuration=" + task.getActualDuration()
			+ ", actualStart=" + task.getActualStart() + ", assignments=" + task.getAssignments().size());
		undoController.redo();
		assertEquals(updatedCompleted, task.getCompletedThrough());
	}

	@Test
	void consumeIntervalsRecoversAfterConsumerThrows() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		NormalTask task = new NormalTask(project);
		project.connectTask(task);

		assertThrows(RuntimeException.class, () ->
				ScheduleService.getInstance().consumeIntervals(task, new IntervalConsumer() {
					public void consumeInterval(ScheduleInterval interval) {
						throw new RuntimeException("boom");
					}
				}));

		AtomicInteger count = new AtomicInteger();
		ScheduleService.getInstance().consumeIntervals(task, new IntervalConsumer() {
			public void consumeInterval(ScheduleInterval interval) {
				count.incrementAndGet();
			}
		});

		assertEquals(1, count.get());
	}

	/**
	 * Calendar and dependency expectations are literal dates in the fixture's normal
	 * Monday–Friday, 8-hour calendar, not values calculated by the scheduling engine.
	 */
	@Nested
	class IntervalDependencyPropagation {
		private final long monday = utc("2026-06-08T08:00:00Z");
		private final long wednesdayFinish = utc("2026-06-10T17:00:00Z");
		private final long thursday = utc("2026-06-11T08:00:00Z");
		private final long fridayFinish = utc("2026-06-12T17:00:00Z");
		private final long nextMonday = utc("2026-06-15T08:00:00Z");

		private record Fixture(Project project, NormalTask predecessor, NormalTask successor,
				DataFactoryUndoController undo) { }

		private long utc(String date) {
			return java.time.Instant.parse(date).toEpochMilli();
		}

		private long day() {
			return 8L * 60L * 60L * 1000L;
		}

		private Fixture fixture(int dependency, long lag, boolean manualPredecessor, boolean manualSuccessor)
				throws Exception {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("drag-dependency", undo), undo);
			project.initialize(false, false);
			project.setStart(monday);
			project.setStartConstraint(monday);
			NormalTask predecessor = project.createScriptedTask();
			predecessor.setName("A");
			predecessor.setScheduleConstraint(ConstraintType.Kind.SNET, monday);
			predecessor.setDuration(3 * day());
			NormalTask successor = project.createScriptedTask();
			successor.setName("B");
			successor.setDuration(day());
			DependencyService.getInstance()
				.newDependency(predecessor, successor, dependency, lag, project);
			project.recalculate();
			if (manualPredecessor) predecessor.setManuallyScheduled(true);
			if (manualSuccessor) successor.setManuallyScheduled(true);
			project.recalculate();
			undo.discardAllEdits();
			return new Fixture(project, predecessor, successor, undo);
		}

		private void resize(Fixture f, long finish) {
			NormalTask task = f.predecessor();
			assertTrue(ScheduleService.getInstance().setInterval(this, task, task.getStart(), finish,
				new ScheduleInterval(task.getStart(), task.getEnd()), f.undo().getEditSupport(),
				IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END, IntervalIdentity.of(0, 1))));
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {
			"auto", "one-day-lag", "manual-predecessor", "manual-successor"
		})
		void finishResizePublishesOnlyFullyCalculatedDependencyDatesAndReplaysHistory(String mode) throws Exception {
			boolean manualPredecessor = mode.equals("manual-predecessor");
			boolean manualSuccessor = mode.equals("manual-successor");
			boolean lagged = mode.equals("one-day-lag");
			Fixture f = fixture(DependencyType.FS, lagged ? day() : 0L,
				manualPredecessor, manualSuccessor);
			long initialSuccessor = lagged ? utc("2026-06-12T08:00:00Z") : thursday;
			long expectedSuccessor = manualSuccessor ? initialSuccessor
				: lagged ? utc("2026-06-16T08:00:00Z") : nextMonday;
			assertEquals(monday, f.predecessor().getStart());
			assertEquals(wednesdayFinish, f.predecessor().getEnd());
			assertEquals(initialSuccessor, f.successor().getStart());
			assertEquals(manualPredecessor, f.predecessor().isManuallyScheduled());
			assertEquals(manualSuccessor, f.successor().isManuallyScheduled());

			List<List<Long>> scheduleFacts = new ArrayList<>();
			ScheduleEventListener observer = event -> {
				if (ScheduleEvent.SCHEDULE.equals(event.getType()))
					scheduleFacts.add(List.of(event.getPublicationRevision(), f.predecessor().getEnd(),
						f.successor().getStart()));
			};
			long revision = f.project().getMutationState().revision();
			f.project().addScheduleListener(observer);
			try {
				resize(f, fridayFinish);
			} finally {
				f.project().removeScheduleListener(observer);
			}
			assertEquals(fridayFinish, f.predecessor().getEnd());
			assertEquals(expectedSuccessor, f.successor().getStart());
			assertEquals(1, scheduleFacts.size(), "one final publication, not an intermediate duration pulse");
			assertEquals(List.of(revision + 1, fridayFinish, expectedSuccessor), scheduleFacts.getFirst());
			assertTrue(f.undo().canUndo());
			f.undo().undo();
			assertEquals(wednesdayFinish, f.predecessor().getEnd());
			assertEquals(initialSuccessor, f.successor().getStart());
			assertFalse(f.undo().canUndo(), "one gesture must be one undoable edit");
			f.undo().redo();
			assertEquals(fridayFinish, f.predecessor().getEnd());
			assertEquals(expectedSuccessor, f.successor().getStart());
			assertEquals(manualPredecessor, f.predecessor().isManuallyScheduled());
			assertEquals(manualSuccessor, f.successor().isManuallyScheduled());
			f.project().recalculate();
			assertEquals(fridayFinish, f.predecessor().getEnd(), "authored manual dates must remain stable");
			assertEquals(expectedSuccessor, f.successor().getStart(), "committed dates must already be resolved");
		}

		@Test
		void taskTableDurationControlAlreadyResolvesTheSameFinishToStartDependency() throws Exception {
			Fixture f = fixture(DependencyType.FS, 0L, false, false);
			FieldContext context = new FieldContext();
			context.setTaskSheetUpdate(true);
			f.predecessor().setDuration(5 * day(), context);
			assertEquals(fridayFinish, f.predecessor().getEnd());
			assertEquals(nextMonday, f.successor().getStart());
		}

		@Test
		void splitAndLastSegmentResizeRescheduleTheSuccessorAndUndoRedoBothOperations() throws Exception {
			Fixture f = fixture(DependencyType.FS, 0L, false, false);
			long splitFinish = utc("2026-06-11T17:00:00Z");
			long afterSplitSuccessor = utc("2026-06-12T08:00:00Z");
			assertTrue(ScheduleService.getInstance().split(this, f.predecessor(),
				utc("2026-06-09T08:00:00Z"), utc("2026-06-10T08:00:00Z"), f.undo().getEditSupport()));
			assertEquals(splitFinish, f.predecessor().getEnd());
			assertEquals(afterSplitSuccessor, f.successor().getStart());
			List<ScheduleInterval> bars = new ArrayList<>();
			f.predecessor().consumeIntervals(bars::add);
			assertEquals(2, bars.size());
			assertTrue(ScheduleService.getInstance().setInterval(this, f.predecessor(), monday, fridayFinish,
				bars.getLast(), f.undo().getEditSupport(), IntervalDragRequest.resize(
					IntervalDragRequest.Operation.RESIZE_END, IntervalIdentity.of(1, 2))));
			assertEquals(fridayFinish, f.predecessor().getEnd());
			assertEquals(nextMonday, f.successor().getStart());
			f.undo().undo();
			assertEquals(splitFinish, f.predecessor().getEnd());
			assertEquals(afterSplitSuccessor, f.successor().getStart());
			f.undo().undo();
			assertEquals(wednesdayFinish, f.predecessor().getEnd());
			assertEquals(thursday, f.successor().getStart());
			f.undo().redo();
			assertEquals(splitFinish, f.predecessor().getEnd());
			assertEquals(afterSplitSuccessor, f.successor().getStart());
			f.undo().redo();
			assertEquals(fridayFinish, f.predecessor().getEnd());
			assertEquals(nextMonday, f.successor().getStart());
		}

		@ParameterizedTest
		@ValueSource(booleans = { false, true })
		void failedIntervalAfterSchedulingRestoresEntireDependencyChainAndNoEventOrHistory(boolean prepared) throws Exception {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("failed-interval", undo), undo);
			project.initialize(false, false);
			project.setStart(monday);
			project.setStartConstraint(monday);
			NormalTask first = new NormalTask(project) {
				@Override public void moveInterval(Object source, long start, long end, ScheduleInterval old, boolean isChild) {
					super.moveInterval(source, start, end, old, isChild);
					getLateStart(); // force the failed schedule's deferred late pass too
					// Fails only after the real schedule and all dependent dates have been applied.
					throw new IllegalStateException("after interval calculation");
				}
			};
			project.connectTask(first);
			project.getSchedulingAlgorithm().addObject(first);
			first.setScheduleConstraint(ConstraintType.Kind.SNET, monday);
			first.setDuration(3 * day());
			NormalTask second = project.createScriptedTask();
			NormalTask third = project.createScriptedTask();
			second.setDuration(day());
			third.setDuration(day());
			var service = DependencyService.getInstance();
			int fs = DependencyType.FS;
			var firstLink = service.newDependency(first, second, fs, 0L, project);
			var secondLink = service.newDependency(second, third, fs, 0L, project);
			NormalTask unrelated = project.createScriptedTask();
			unrelated.setDuration(day());
			project.recalculate();
			undo.discardAllEdits();
			project.markSaved();
			List<NormalTask> chain = List.of(first, second, third, unrelated);
			chain.forEach(task -> task.setDirty(false));
			List<List<Long>> before = scheduleState(chain);
			List<Long> dependencyDates = List.of(firstLink.getDate(true), firstLink.getDate(false),
				secondLink.getDate(true), secondLink.getDate(false));
			int schedulerGeneration = project.getSchedulingAlgorithm().getCalculationStateCount();
			boolean schedulerMarker = project.getSchedulingAlgorithm().getMarkerStatus();
			long end = project.getEnd();
			long revision = project.getMutationState().revision();
			Object beforePreparedConstraint = prepared ? first.backupDetail() : null;
			if (prepared) first.setScheduleConstraint(ConstraintType.Kind.SNET, thursday);
			AtomicInteger scheduleEvents = new AtomicInteger();
			AtomicInteger objectEvents = new AtomicInteger();
			ScheduleEventListener scheduleListener = event -> scheduleEvents.incrementAndGet();
			ObjectEvent.Listener objectListener = event -> objectEvents.incrementAndGet();
			project.addScheduleListener(scheduleListener);
			project.addObjectListener(objectListener);
			try {
				assertEquals("after interval calculation", assertThrows(IllegalStateException.class,
					() -> ScheduleService.getInstance().setInterval(this, first, prepared ? thursday : monday, fridayFinish,
						new ScheduleInterval(monday, wednesdayFinish), undo.getEditSupport(),
						beforePreparedConstraint)).getMessage());
			} finally {
				project.removeScheduleListener(scheduleListener);
				project.removeObjectListener(objectListener);
			}
			assertEquals(before, scheduleState(chain), "current/early/late dates, slack, criticality and task generations must be restored");
			assertEquals(ConstraintType.Kind.SNET, first.getConstraintTypeKind());
			assertEquals(monday, first.getConstraintDate(), "the supplied pre-constraint detail must be restored before engine caches");
			assertEquals(dependencyDates, List.of(firstLink.getDate(true), firstLink.getDate(false),
				secondLink.getDate(true), secondLink.getDate(false)));
			assertEquals(schedulerGeneration, project.getSchedulingAlgorithm().getCalculationStateCount());
			assertEquals(schedulerMarker, project.getSchedulingAlgorithm().getMarkerStatus());
			assertEquals(end, project.getEnd());
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(0, scheduleEvents.get());
			assertEquals(0, objectEvents.get());
			assertFalse(undo.canUndo());
			assertTrue(chain.stream().noneMatch(NormalTask::isDirty));
			assertFalse(project.isGroupDirty());
		}

		private List<List<Long>> scheduleState(List<NormalTask> tasks) {
			// Force the deferred calculation once before capturing scheduler generations.
			tasks.forEach(NormalTask::getLateStart);
			return tasks.stream().map(task -> List.of(task.getStart(), task.getEnd(), task.getEarlyStart(),
				task.getEarlyFinish(), task.getLateStart(), task.getLateFinish(), task.getTotalSlack(),
				task.getFreeSlack(), task.isCritical() ? 1L : 0L, (long) task.getCalculationStateCount())).toList();
		}

		@Test
		void authoredConstraintReplacementClearsOldIncompatibleWindows() throws Exception {
			Fixture f = fixture(DependencyType.FS, 0L, false, false);
			NormalTask task = f.predecessor();
			task.setScheduleConstraint(ConstraintType.Kind.FNLT, wednesdayFinish);
			task.setScheduleConstraint(ConstraintType.Kind.SNET, thursday);
			f.project().recalculate();
			assertEquals(thursday, task.getStart());
			assertEquals(thursday, task.getWindowEarlyStart());
			assertEquals(0L, task.getWindowLateFinish(), "the old FNLT must not cap the new SNET");
			task.setScheduleConstraint(ConstraintType.Kind.FNLT, wednesdayFinish);
			f.project().recalculate();
			assertEquals(0L, task.getWindowEarlyStart());
			assertEquals(wednesdayFinish, task.getWindowLateFinish());
			task.setScheduleConstraint(ConstraintType.Kind.MSO, monday);
			assertEquals(monday, task.getWindowEarlyStart());
			assertEquals(monday, task.getWindowLateStart());
			assertEquals(0L, task.getWindowLateFinish());
			task.setScheduleConstraint(ConstraintType.Kind.FNET, fridayFinish);
			assertEquals(0L, task.getWindowEarlyStart());
			assertEquals(0L, task.getWindowLateStart());
			assertEquals(fridayFinish, task.getWindowEarlyFinish());
			task.setScheduleConstraint(ConstraintType.Kind.ASAP, 0L);
			assertEquals(0L, task.getConstraintDate());
			assertEquals(0L, task.getWindowEarlyFinish());
			assertEquals(monday, f.project().getStartConstraint(), "task constraint replacement must not clear the project boundary");
		}

		@Test
		void finishToFinishSuccessorFollowsBothExtensionAndShrink() throws Exception {
			Fixture f = fixture(DependencyType.FF, 0L, false, false);
			assertEquals(wednesdayFinish, f.successor().getEnd());
			resize(f, fridayFinish);
			assertEquals(fridayFinish, f.predecessor().getEnd());
			assertEquals(fridayFinish, f.successor().getEnd());
			long tuesday = utc("2026-06-09T17:00:00Z");
			resize(f, tuesday);
			assertEquals(tuesday, f.predecessor().getEnd());
			assertEquals(tuesday, f.successor().getEnd());
			f.undo().undo();
			assertEquals(fridayFinish, f.successor().getEnd());
			f.undo().redo();
			assertEquals(tuesday, f.successor().getEnd());
		}

		@ParameterizedTest
		@ValueSource(ints = {
			DependencyType.SS, DependencyType.SF
		})
		void startBasedLinksFollowPreparedStartConstraint(int kind) throws Exception {
			Fixture f = fixture(kind, 0L, false, false);
			long tuesday = utc("2026-06-09T08:00:00Z");
			long thursdayFinish = utc("2026-06-11T17:00:00Z");
			f.predecessor().setScheduleConstraint(ConstraintType.Kind.SNET, tuesday);
			assertTrue(ScheduleService.getInstance().setInterval(this, f.predecessor(), tuesday, thursdayFinish,
				new ScheduleInterval(monday, wednesdayFinish), f.undo().getEditSupport(),
				IntervalDragRequest.move(IntervalIdentity.of(0, 1))));
			assertEquals(tuesday, f.predecessor().getStart());
			assertEquals(thursdayFinish, f.predecessor().getEnd());
			if (kind == DependencyType.SS)
				assertEquals(tuesday, f.successor().getStart());
			else
				assertEquals(utc("2026-06-08T17:00:00Z"), f.successor().getEnd());
		}

		@Test
		void noOpDoesNotNotifyOrAddHistory() throws Exception {
			Fixture f = fixture(DependencyType.FS, 0L, false, false);
			long revision = f.project().getMutationState().revision();
			AtomicInteger count = new AtomicInteger();
			ScheduleEventListener listener = event -> count.incrementAndGet();
			f.project().addScheduleListener(listener);
			try {
				assertFalse(ScheduleService.getInstance().setInterval(this, f.predecessor(), monday, wednesdayFinish,
					new ScheduleInterval(monday, wednesdayFinish), f.undo().getEditSupport(),
					IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END, IntervalIdentity.of(0, 1))));
			} finally {
				f.project().removeScheduleListener(listener);
			}
			assertEquals(0, count.get());
			assertFalse(f.undo().canUndo());
			assertEquals(revision, f.project().getMutationState().revision());
			assertEquals(thursday, f.successor().getStart());
		}

		@Test
		void extendingStartedTaskPreservesActualPortion() throws Exception {
			Fixture f = fixture(DependencyType.FS, 0L, false, false);
			f.predecessor().setPercentComplete(0.5D);
			f.project().recalculate();
			f.undo().discardAllEdits();
			long completedWork = 12L * 60L * 60L * 1000L;
			assertEquals(monday, f.predecessor().getActualStart());
			assertEquals(completedWork, f.predecessor().getActualDuration());
			assertEquals(completedWork, f.predecessor().getActualWork(null));
			resize(f, fridayFinish);
			assertEquals(monday, f.predecessor().getActualStart());
			assertEquals(completedWork, f.predecessor().getActualDuration());
			assertEquals(completedWork, f.predecessor().getActualWork(null));
			assertEquals(fridayFinish, f.predecessor().getEnd());
			assertEquals(nextMonday, f.successor().getStart());
			f.undo().undo();
			assertEquals(wednesdayFinish, f.predecessor().getEnd());
			assertEquals(completedWork, f.predecessor().getActualDuration());
			f.undo().redo();
			assertEquals(fridayFinish, f.predecessor().getEnd());
			assertEquals(completedWork, f.predecessor().getActualDuration());
		}
		@Test
		void repeatingSplitWithLiveSuccessorDoesNotCommitOrNotify() throws Exception {
			Fixture f = fixture(DependencyType.FS, 0L, false, false);
			long from = utc("2026-06-09T08:00:00Z");
			long to = utc("2026-06-10T08:00:00Z");
			assertTrue(ScheduleService.getInstance().split(this, f.predecessor(), from, to, f.undo().getEditSupport()));
			f.undo().discardAllEdits();
			f.project().markSaved();
			f.predecessor().setDirty(false);
			f.successor().setDirty(false);
			long revision = f.project().getMutationState().revision();
			List<List<Long>> before = scheduleState(List.of(f.predecessor(), f.successor()));
			AtomicInteger count = new AtomicInteger();
			ScheduleEventListener listener = event -> count.incrementAndGet();
			f.project().addScheduleListener(listener);
			try {
				assertFalse(ScheduleService.getInstance().split(this, f.predecessor(), from, to, f.undo().getEditSupport()));
			} finally {
				f.project().removeScheduleListener(listener);
			}
			assertEquals(before, scheduleState(List.of(f.predecessor(), f.successor())));
			assertEquals(0, count.get());
			assertEquals(revision, f.project().getMutationState().revision());
			assertFalse(f.undo().canUndo());
			assertFalse(f.predecessor().isDirty());
			assertFalse(f.successor().isDirty());
		}

		@Test
		void failedAssignedIntervalRestoresCalculatedStateAndWorkAcrossDependencyChain() throws Exception {
			Fixture f = fixture(DependencyType.FS, 0L, false, false);
			NormalTask first = f.predecessor();
			NormalTask second = f.successor();
			var assignment = AssignmentService.getInstance().newAssignment(first,
				f.project().getResourcePool().newResourceInstance(), 1D, 0L, this);
			NormalTask unrelated = f.project().createScriptedTask();
			unrelated.setDuration(day());
			var secondAssignment = AssignmentService.getInstance().newAssignment(second,
				f.project().getResourcePool().newResourceInstance(), 1D, 0L, this);
			var unrelatedAssignment = AssignmentService.getInstance().newAssignment(unrelated,
				f.project().getResourcePool().newResourceInstance(), 1D, 0L, this);
			f.project().recalculate();
			f.undo().discardAllEdits();
			f.project().markSaved();
			List<NormalTask> tasks = List.of(first, second, unrelated);
			tasks.forEach(task -> task.setDirty(false));
			assignment.setDirty(false);
			secondAssignment.setDirty(false);
			unrelatedAssignment.setDirty(false);
			List<List<Long>> before = scheduleState(tasks);
			var dependency = (com.microproject.model.dependency.Dependency) second.getPredecessorList().iterator().next();
			List<Long> cache = List.of(dependency.getDate(true), dependency.getDate(false));
			List<Long> assignmentBefore = List.of(assignment.getStart(), assignment.getEnd(),
				assignment.getWork(null), assignment.getActualWork(null), assignment.getRemainingWork());
			int generation = f.project().getSchedulingAlgorithm().getCalculationStateCount();
			long revision = f.project().getMutationState().revision();
			long end = f.project().getEnd();
			long[] during = new long[2];
			ScheduleService failing = new ScheduleService() {
				@Override void applyInterval(Schedule schedule, Object source, long start, long finish, ScheduleInterval old) {
					super.applyInterval(schedule, source, start, finish, old);
					during[0] = assignment.getEnd();
					during[1] = second.getStart();
					unrelated.getLateStart();
					throw new IllegalStateException("after assignment interval calculation");
				}
			};
			AtomicInteger count = new AtomicInteger();
			ScheduleEventListener listener = event -> count.incrementAndGet();
			f.project().addScheduleListener(listener);
			try {
				assertEquals("after assignment interval calculation", assertThrows(IllegalStateException.class,
					() -> failing.setInterval(this, assignment, assignment.getStart(), fridayFinish,
						new ScheduleInterval(assignment.getStart(), assignment.getEnd()), f.undo().getEditSupport())).getMessage());
			} finally {
				f.project().removeScheduleListener(listener);
			}
			assertEquals(fridayFinish, during[0], "failure must occur after a real assignment extension");
			assertEquals(nextMonday, during[1], "the successor must have been rescheduled before the injected failure");
			assertEquals(before, scheduleState(tasks));
			assertEquals(assignmentBefore, List.of(assignment.getStart(), assignment.getEnd(),
				assignment.getWork(null), assignment.getActualWork(null), assignment.getRemainingWork()));
			assertEquals(cache, List.of(dependency.getDate(true), dependency.getDate(false)));
			assertEquals(generation, f.project().getSchedulingAlgorithm().getCalculationStateCount());
			assertEquals(end, f.project().getEnd());
			assertEquals(revision, f.project().getMutationState().revision());
			assertEquals(0, count.get());
			assertFalse(f.undo().canUndo());
			assertFalse(assignment.isDirty());
			assertFalse(secondAssignment.isDirty());
			assertFalse(unrelatedAssignment.isDirty());
			assertTrue(tasks.stream().noneMatch(NormalTask::isDirty));
		}

		@Test
		void exactConstrainedHistoryReplaysCalculatedStateTwice() throws Exception {
			Fixture f = fixture(DependencyType.FS, 0L, false, false);
			NormalTask first = f.predecessor();
			NormalTask second = f.successor();
			NormalTask independent = f.project().createScriptedTask();
			independent.setDuration(day());
			f.project().recalculate();
			f.undo().discardAllEdits();
			List<NormalTask> tasks = List.of(first, second, independent);
			List<List<Long>> initial = scheduleState(tasks);
			long initialEnd = f.project().getEnd();
			int initialGeneration = f.project().getSchedulingAlgorithm().getCalculationStateCount();
			var link = (com.microproject.model.dependency.Dependency) second.getPredecessorList().iterator().next();
			List<Long> initialCache = List.of(link.getDate(true), link.getDate(false));
			long moved = utc("2026-06-11T08:00:00Z");
			long movedFinish = utc("2026-06-15T17:00:00Z");
			f.project().runAtomicModelCommand(mark -> {
				var snapshot = com.microproject.model.task.ProjectTaskSnapshot.captureWithScheduling(f.project());
				var generations = com.microproject.model.task.ProjectTaskSnapshot.captureCalculationStates(f.project());
				mark.run();
				first.setScheduleConstraint(ConstraintType.Kind.SNET, moved);
				assertTrue(ScheduleService.getInstance().setInterval(this, first, moved, movedFinish,
					new ScheduleInterval(monday, wednesdayFinish), null,
					IntervalDragRequest.move(IntervalIdentity.of(0, 1))));
				independent.getLateStart(); // checkpoint includes the derived slack and late pass.
				com.microproject.undo.ScheduleEdit.postExactProjectSnapshotEdit(f.project(), snapshot, generations,
					com.microproject.model.task.ProjectTaskSnapshot.captureCalculationStates(f.project()), this);
				return null;
			}, ignored -> true, ignored -> null);
			List<List<Long>> movedState = scheduleState(tasks);
			long movedEnd = f.project().getEnd();
			int movedGeneration = f.project().getSchedulingAlgorithm().getCalculationStateCount();
			List<Long> movedCache = List.of(link.getDate(true), link.getDate(false));
			assertEquals(moved, first.getStart());
			assertEquals(movedFinish, first.getEnd());
			assertEquals(utc("2026-06-16T08:00:00Z"), second.getStart());
			assertFalse(initial.equals(movedState));
			for (int replay = 0; replay < 2; replay++) {
				f.undo().undo();
				assertEquals(initial, scheduleState(tasks));
				assertEquals(initialEnd, f.project().getEnd());
				assertEquals(initialGeneration, f.project().getSchedulingAlgorithm().getCalculationStateCount());
				assertEquals(initialCache, List.of(link.getDate(true), link.getDate(false)));
				assertEquals(monday, first.getConstraintDate());
				f.undo().redo();
				assertEquals(movedState, scheduleState(tasks));
				assertEquals(movedEnd, f.project().getEnd());
				assertEquals(movedGeneration, f.project().getSchedulingAlgorithm().getCalculationStateCount());
				assertEquals(movedCache, List.of(link.getDate(true), link.getDate(false)));
				assertEquals(moved, first.getConstraintDate());
			}
		}

		@Test
		void failedIntervalPreservesAnOuterSuspendedSchedulingRequest() throws Exception {
			Fixture f = fixture(DependencyType.FS, 0L, false, false);
			Project project = f.project();
			NormalTask failing = new NormalTask(project) {
				@Override public void moveInterval(Object source, long start, long finish,
						ScheduleInterval old, boolean isChild) {
					super.moveInterval(source, start, finish, old, isChild);
					throw new IllegalStateException("failed inside suspended scheduler");
				}
			};
			project.connectTask(failing);
			project.getSchedulingAlgorithm().addObject(failing);
			failing.setScheduleConstraint(ConstraintType.Kind.SNET, monday);
			failing.setDuration(day());
			project.recalculate();
			long originalStart = failing.getStart();
			long originalFinish = failing.getEnd();
			int transaction = project.fireMultipleTransaction(0, true);
			try {
				// An earlier valid change is awaiting the caller's final transaction end.
				f.predecessor().setDuration(5 * day());
				f.predecessor().recalculate(this);
				assertEquals(thursday, f.successor().getStart());
				assertEquals("failed inside suspended scheduler", assertThrows(IllegalStateException.class,
					() -> ScheduleService.getInstance().setInterval(this, failing, originalStart, fridayFinish,
						new ScheduleInterval(originalStart, originalFinish), f.undo().getEditSupport())).getMessage());
				assertEquals(originalFinish, failing.getEnd());
				assertEquals(thursday, f.successor().getStart(),
					"rollback must not resume the enclosing scheduling transaction");
			} finally {
				project.fireMultipleTransaction(transaction, false);
			}
			assertEquals(fridayFinish, f.predecessor().getEnd());
			assertEquals(nextMonday, f.successor().getStart(),
				"the preexisting deferred scheduling request must survive the failed nested command");
			assertEquals(originalStart, failing.getStart());
			assertEquals(originalFinish, failing.getEnd());
			assertFalse(f.undo().canUndo(), "the failed nested command must not add an edit");
		}

	}
}
