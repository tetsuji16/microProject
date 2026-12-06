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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.ListIterator;
import java.text.ParsePosition;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.MutableTreeNode;
import javax.swing.tree.TreeNode;

import org.junit.jupiter.api.Test;

import com.microproject.association.InvalidAssociationException;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.TimeUnit;
import com.microproject.node.Node;
import com.microproject.node.NodeException;
import com.microproject.node.NodeVisitor;
import com.microproject.field.FieldContext;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.criticalpath.PredecessorTaskList;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.ConstraintType;
import com.microproject.schedule.IntervalDragRequest;
import com.microproject.schedule.IntervalIdentity;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.SchedulingType;
import com.microproject.undo.DataFactoryUndoController;

class NormalTaskDurationTest {
	// Document-derived compatibility rule: Microsoft describes an automatically
	// scheduled new task as estimated at one day; the separate "Duration is entered
	// in" option controls unitless input. Preserve one working day while parsing a
	// bare value in the configured unit. Sources:
	// https://support.microsoft.com/en-us/project/duration-task-field
	// https://support.microsoft.com/en-us/project/change-the-default-task-duration-unit
	@Test
	void newTaskDefaultDurationIsOneOwningProjectDayEvenWhenEntryUnitIsHours() {
		Project project = createProject();
		DurationDefaults defaults = new DurationDefaults(360.0D, 1800.0D, 20.0D,
			TimeUnit.HOURS, TimeUnit.MINUTES);
		project.setDurationDefaults(defaults);

		NormalTask task = new NormalTask(project);

		assertEquals(6L * 60L * 60L * 1000L, Duration.millis(task.getRawDuration()));
		assertEquals(TimeUnit.DAYS, Duration.getType(task.getRawDuration()));
		assertTrue(task.isEstimated());

		ParsePosition position = new ParsePosition(0);
		Duration enteredOne = (Duration) DurationFormat.getProjectInstance().parseObject("1", position, defaults);
		assertEquals(60L * 60L * 1000L, Duration.millis(enteredOne.getEncodedMillis()),
			"the separate Duration is entered in setting interprets a bare value as hours");
	}

	@Test
	void explicitTaskDurationUnitsRemainDistinctFromProjectDefaultAndCalendarChanges() {
		Project project = createProject();
		DurationDefaults defaults = new DurationDefaults(360.0D, 1800.0D, 20.0D,
			TimeUnit.HOURS, TimeUnit.MINUTES);
		project.setDurationDefaults(defaults);
		NormalTask oneDay = createTask(project);
		NormalTask sixHours = createTask(project);
		oneDay.setDuration(Duration.getInstance(1.0D, TimeUnit.DAYS, defaults));
		sixHours.setDuration(Duration.getInstance(6.0D, TimeUnit.HOURS, defaults));

		assertEquals(6L * 60L * 60L * 1000L, Duration.millis(oneDay.getDuration()));
		assertEquals(Duration.millis(oneDay.getDuration()), Duration.millis(sixHours.getDuration()));
		assertEquals(TimeUnit.DAYS, oneDay.getDurationDisplayUnit());
		assertEquals(TimeUnit.HOURS, sixHours.getDurationDisplayUnit());

		FieldContext context = new FieldContext();
		context.setDurationDefaultsResolver(project::getDurationDefaults);
		com.microproject.field.Field durationField = Configuration.getFieldFromId("Field.duration");
		assertEquals("1 day", durationField.getText(oneDay, context));
		assertEquals("6 hours", durationField.getText(sixHours, context));

		CalendarOption changed = CalendarOption.getNewInstance();
		changed.setHoursPerDay(7.0D);
		changed.setHoursPerWeek(35.0D);
		changed.setDaysPerMonth(21.0D);
		project.setCalendarOption(changed);
		assertEquals("0.857 days", durationField.getText(oneDay, context));
		assertEquals("6 hours", durationField.getText(sixHours, context));
	}

	@Test
	void onlyPlannedDurationUsesTheTasksExplicitDisplayUnit() {
		Project project = createProject();
		DurationDefaults defaults = new DurationDefaults(360.0D, 1800.0D, 20.0D,
			TimeUnit.HOURS, TimeUnit.HOURS);
		project.setDurationDefaults(defaults);
		NormalTask task = createTask(project);
		task.setDuration(Duration.getInstance(1.0D, TimeUnit.DAYS, defaults));
		task.saveCurrentToSnapshot(Integer.valueOf(0));

		FieldContext context = new FieldContext();
		context.setDurationDefaultsResolver(project::getDurationDefaults);
		assertEquals("1 day", Configuration.getFieldFromId("Field.duration").getText(task, context));

		task.setPercentComplete(0.5D);

		assertEquals("1 day", Configuration.getFieldFromId("Field.duration").getText(task, context));
		assertEquals("3 hours", Configuration.getFieldFromId("Field.actualDuration").getText(task, context));
		assertEquals("3 hours", Configuration.getFieldFromId("Field.remainingDuration").getText(task, context));
		assertEquals(6L * 60L * 60L * 1000L, Duration.millis(task.getBaselineDuration(0)),
			"progress presentation must not substitute the current duration into the saved baseline");
	}

	@Test
	void taskDisplayUnitFollowsScheduleSnapshotRestore() {
		Project project = createProject();
		DurationDefaults defaults = new DurationDefaults(360.0D, 1800.0D, 20.0D,
			TimeUnit.HOURS, TimeUnit.MINUTES);
		project.setDurationDefaults(defaults);
		NormalTask task = createTask(project);
		task.setDuration(Duration.getInstance(1.0D, TimeUnit.DAYS, defaults));
		task.saveCurrentToSnapshot(Integer.valueOf(1));
		task.setDuration(Duration.getInstance(6.0D, TimeUnit.HOURS, defaults));
		assertEquals(TimeUnit.HOURS, task.getDurationDisplayUnit());

		task.setCurrentSnapshot(task.getSnapshot(Integer.valueOf(1)));

		assertEquals(TimeUnit.DAYS, task.getDurationDisplayUnit());
		assertEquals(6L * 60L * 60L * 1000L, Duration.millis(task.getDuration()));
	}

	@Test
	void calendarOptionChangesRefreshOnlyOwningProjectDurationDefaults() {
		Project sixHourProject = createProject();
		Project otherProject = createProject();
		sixHourProject.setDurationDefaults(new DurationDefaults(360.0D, 1800.0D, 20.0D,
			TimeUnit.HOURS, TimeUnit.MINUTES));
		otherProject.setDurationDefaults(new DurationDefaults(480.0D, 2400.0D, 20.0D,
			TimeUnit.DAYS, TimeUnit.HOURS));
		FieldContext context = new FieldContext();
		context.setDurationDefaultsResolver(sixHourProject::getDurationDefaults);
		FieldContext otherContext = new FieldContext();
		otherContext.setDurationDefaultsResolver(otherProject::getDurationDefaults);

		CalendarOption changed = CalendarOption.getNewInstance();
		changed.setHoursPerDay(7.0D);
		changed.setHoursPerWeek(35.0D);
		changed.setDaysPerMonth(21.0D);
		sixHourProject.setCalendarOption(changed);

		assertEquals(420.0D, context.getDurationDefaults().minutesPerDay());
		assertEquals(2100.0D, context.getDurationDefaults().minutesPerWeek());
		assertEquals(21.0D, context.getDurationDefaults().daysPerMonth());
		assertEquals(TimeUnit.HOURS, context.getDurationDefaults().durationEnteredIn());
		assertEquals(TimeUnit.MINUTES, context.getDurationDefaults().workUnit());
		assertEquals(480.0D, otherProject.getDurationDefaults().minutesPerDay());
		ParsePosition sixHourPosition = new ParsePosition(0);
		Duration oneHour = (Duration) DurationFormat.getProjectInstance().parseObject("1", sixHourPosition,
			context.getDurationDefaults());
		ParsePosition eightHourPosition = new ParsePosition(0);
		Duration oneEightHourDay = (Duration) DurationFormat.getProjectInstance().parseObject("1", eightHourPosition,
			otherContext.getDurationDefaults());
		assertEquals(60L * 60L * 1000L, Duration.millis(oneHour.getEncodedMillis()));
		assertEquals(8L * 60L * 60L * 1000L, Duration.millis(oneEightHourDay.getEncodedMillis()));
	}

	@Test
	void attachingImportedAssignmentPreservesItsWorkAndDelay() {
		for (boolean withDefault : new boolean[] {false, true}) {
			Project project = createProject();
			NormalTask task = createTask(project);
			task.setDuration(8L * 60L * 60L * 1000L);
			if (withDefault) task.addDefaultAssignment();
			project.setInitialized(false);
			ResourceImpl resource = project.getResourcePool().newResourceInstance();
			Assignment imported = Assignment.getInstance(task, resource, 1.0d, 0L);
			imported.setWork(16L * 60L * 60L * 1000L, null);
			imported.setActualWork(4L * 60L * 60L * 1000L, null);
			imported.setDelay(2L * 60L * 60L * 1000L);
			long work = imported.getWork(null);
			long actualWork = imported.getActualWork(null);
			long delay = imported.getDelay();

			task.addAssignment(imported);

			assertSame(imported, task.findAssignment(resource));
			assertEquals(work, imported.getWork(null));
			assertEquals(actualWork, imported.getActualWork(null));
			assertEquals(delay, imported.getDelay());
		}
	}

	@Test
	void constraintKindApiKeepsPersistedCodesAndUnknownValues() throws Exception {
		Project project = createProject();
		NormalTask task = createTask(project);
		assertEquals(project.getDefaultConstraintTypeKind(), task.getConstraintTypeKind());

		task.setConstraintTypeKind(ConstraintType.Kind.ALAP);
		assertEquals(ConstraintType.Kind.ALAP, task.getConstraintTypeKind());
		assertEquals(ConstraintType.Kind.ALAP.code(), task.getConstraintType());

		task.setScheduleConstraint(ConstraintType.Kind.SNET, 0L);
		assertEquals(ConstraintType.Kind.SNET, task.getConstraintTypeKind());
		assertEquals(ConstraintType.Kind.SNET.code(), task.getConstraintType());

		task.setScheduleConstraint(999, 0L);
		assertNull(task.getConstraintTypeKind());
		assertEquals(999, task.getConstraintType());
		assertEquals(0L, task.getConstraintDate());
	}

	@Test
	void arrangeTaskKeepsSummaryChildrenBetweenParentMarkers() {
		Project project = createProject();
		NormalTask parent = createTask(project);
		NormalTask child = createTask(project);
		attachChildren(parent, child);
		parent.setMarkerStatus(false);
		child.setMarkerStatus(false);
		List<Object> ordered = new ArrayList<>();

		parent.arrangeTask(ordered, true, 0);

		assertEquals(3, ordered.size());
		PredecessorTaskList.TaskReference begin = (PredecessorTaskList.TaskReference) ordered.get(0);
		PredecessorTaskList.TaskReference childReference = (PredecessorTaskList.TaskReference) ordered.get(1);
		PredecessorTaskList.TaskReference end = (PredecessorTaskList.TaskReference) ordered.get(2);
		assertSame(parent, begin.getTask());
		assertEquals(-1, begin.getType());
		assertSame(child, childReference.getTask());
		assertEquals(0, childReference.getType());
		assertSame(parent, end.getTask());
		assertEquals(1, end.getType());
	}

	@Test
	void arrangeTaskVisitsEnabledPredecessorBeforeTask() throws InvalidAssociationException {
		Project project = createProject();
		NormalTask predecessor = createTask(project);
		NormalTask successor = createTask(project);
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		predecessor.setMarkerStatus(false);
		successor.setMarkerStatus(false);
		List<Object> ordered = new ArrayList<>();

		successor.arrangeTask(ordered, true, 0);

		assertEquals(2, ordered.size());
		assertSame(predecessor, ((PredecessorTaskList.TaskReference) ordered.get(0)).getTask());
		assertSame(successor, ((PredecessorTaskList.TaskReference) ordered.get(1)).getTask());
	}

	@Test
	void durationInputKeepsStartAndMovesFinishForRegularTask() {
		Project project = createProject();
		NormalTask task = createTask(project);

		long start = task.getStart();
		long duration = 3L * day();
		long expectedEnd = task.getEffectiveWorkCalendar().add(start, duration, false);

		task.setDuration(duration);

		assertEquals(start, task.getStart());
		assertEquals(expectedEnd, task.getEnd());
		assertEquals(duration, task.getDuration());
	}

	@Test
	void durationChangeDoesNotInvalidateIndependentTaskSchedules() {
		Project project = createProject();
		NormalTask changed = createTask(project);
		NormalTask independent = createTask(project);
		changed.getCurrentSchedule().setStart(project.getWorkCalendar().add(project.getStart(), day(), false));
		independent.getCurrentSchedule().setStart(project.getWorkCalendar().add(project.getStart(), 10L * day(), false));
		changed.setDuration(day());
		independent.setDuration(day());
		project.recalculate();
		long independentStart = independent.getStart();
		long independentEnd = independent.getEnd();
		int independentCalculationState = independent.getCalculationStateCount();

		changed.setDuration(3L * day());

		assertEquals(independentStart, independent.getStart());
		assertEquals(independentEnd, independent.getEnd());
		assertEquals(independentCalculationState, independent.getCalculationStateCount(),
			"a duration edit should invalidate its dependency/WBS closure without dirtying every project boundary task");
	}

	@Test
	void isolatedTaskDurationDoesNotSnapshotUnrelatedProjectTasks() {
		Project project = createProject();
		class SnapshotProbeTask extends NormalTask {
			int snapshots;
			SnapshotProbeTask(Project owner) { super(owner); }
			@Override public Object backupDetail() {
				snapshots++;
				return super.backupDetail();
			}
		}
		SnapshotProbeTask existing = new SnapshotProbeTask(project);
		project.connectTask(existing);
		project.getSchedulingAlgorithm().addObject(existing);
		existing.setDuration(day());
		existing.snapshots = 0;
		NormalTask newTask = new NormalTask(project);
		project.connectTask(newTask);
		project.getSchedulingAlgorithm().addObject(newTask);

		newTask.setDuration(3L * day());

		assertEquals(0, existing.snapshots,
			"isolated task setup must not take an O(project task count) rollback snapshot");
	}

	@Test
	void projectReferenceAloneDoesNotMakeDetachedTaskEligibleForLocalRollback() {
		Project project = createProject();
		class SnapshotProbeTask extends NormalTask {
			int snapshots;
			SnapshotProbeTask(Project owner) { super(owner); }
			@Override public Object backupDetail() {
				snapshots++;
				return super.backupDetail();
			}
		}
		SnapshotProbeTask attached = new SnapshotProbeTask(project);
		project.connectTask(attached);
		project.getSchedulingAlgorithm().addObject(attached);
		attached.setDuration(day());
		attached.snapshots = 0;
		NormalTask detached = project.newStandaloneNormalTaskInstance();
		long revision = project.getMutationState().revision();
		List<String> undoHistory = List.copyOf(project.getUndoController().getEditNames());

		detached.setDuration(2L * day());

		assertSame(project, detached.getProject());
		assertNull(detached.getOwningProject());
		assertTrue(project.getTasks().stream().noneMatch(task -> task == detached));
		assertTrue(attached.snapshots > 0,
			"an ownerless task must use the conservative project rollback path, even when it references the project");
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(undoHistory, project.getUndoController().getEditNames());
	}

	@Test
	void isolatedTaskDurationFailureRestoresTheLocalStateAndPublicationBoundary() {
		Project project = createProject();
		AtomicBoolean injectFailure = new AtomicBoolean();
		RuntimeException injected = new IllegalStateException("isolated duration failure after partial mutation");
		class FailingTask extends NormalTask {
			FailingTask(Project owner) { super(owner); }
			@Override public void markAllDependentTasksAsNeedingRecalculation(boolean doSelf) {
				super.markAllDependentTasksAsNeedingRecalculation(doSelf);
				if (injectFailure.compareAndSet(true, false)) throw injected;
			}
		}
		FailingTask task = new FailingTask(project);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.setDuration(2L * day());
		project.recalculate();
		boolean estimated = task.isEstimated();
		int displayUnit = task.getDurationDisplayUnit();
		long duration = task.getDuration();
		long start = task.getStart();
		long end = task.getEnd();
		int calculationState = task.getCalculationStateCount();
		boolean dirty = task.isDirty();
		Project.DirtyState projectDirty = project.captureDirtyState();
		long revision = project.getMutationState().revision();
		List<String> undoHistory = List.copyOf(project.getUndoController().getEditNames());
		AtomicInteger objectEvents = new AtomicInteger();
		AtomicInteger scheduleEvents = new AtomicInteger();
		project.addObjectListener(event -> objectEvents.incrementAndGet());
		project.addScheduleListener(event -> scheduleEvents.incrementAndGet());
		injectFailure.set(true);

		RuntimeException thrown = assertThrows(RuntimeException.class, () -> task.setDuration(3L * day()));

		assertSame(injected, thrown);
		assertEquals(duration, task.getDuration());
		assertEquals(start, task.getStart());
		assertEquals(end, task.getEnd());
		assertEquals(estimated, task.isEstimated());
		assertEquals(displayUnit, task.getDurationDisplayUnit());
		assertEquals(calculationState, task.getCalculationStateCount());
		assertEquals(dirty, task.isDirty());
		assertEquals(projectDirty, project.captureDirtyState());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(undoHistory, project.getUndoController().getEditNames());
		assertEquals(0, objectEvents.get());
		assertEquals(0, scheduleEvents.get());
		assertFalse(project.getMutationState().isHeldByCurrentThread());
	}

	@Test
	void successfulDurationChangePublishesOneProjectRevision() {
		Project project = createProject();
		NormalTask task = createTask(project);
		long revision = project.getMutationState().revision();
		long duration = 3L * day();

		task.setDuration(duration);

		assertEquals(duration, task.getDuration());
		assertEquals(revision + 1, project.getMutationState().revision());
	}

	@Test
	void detachedInternalTaskDurationChangeDoesNotPublishProjectRevision() {
		Project project = createProject();
		NormalTask detachedInternalTask = new NormalTask(true, project);
		long revision = project.getMutationState().revision();

		detachedInternalTask.setDuration(day());

		assertEquals(day(), detachedInternalTask.getDuration());
		assertEquals(revision, project.getMutationState().revision());
	}

	@Test
	void finishAnchoredDurationInputKeepsFinishAndMovesStart() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setDuration(2L * day());
		task.setScheduleConstraint(ConstraintType.FNLT, task.getEnd());

		long finish = task.getEnd();
		long duration = day();
		long expectedStart = task.getEffectiveWorkCalendar().add(finish, -duration, true);

		task.setDuration(duration);

		assertEquals(finish, task.getEnd());
		assertEquals(expectedStart, task.getStart());
		assertEquals(duration, task.getDuration());
	}

	@Test
	void durationShorterThanActualMarksTaskComplete() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setDuration(3L * day());
		task.setActualDuration(2L * day());

		task.setDuration(day());

		assertEquals(1.0D, task.getPercentComplete());
	}

	@Test
	void durationFailureAfterScheduleMutationRestoresProjectStateAtomically() throws InvalidAssociationException {
		Project project = createProject();
		AtomicBoolean injectFailure = new AtomicBoolean();
		AtomicBoolean observedPartialSchedule = new AtomicBoolean();
		AtomicBoolean observedMetadataDelta = new AtomicBoolean();
		AtomicBoolean observedDependentInvalidation = new AtomicBoolean();
		AtomicReference<NormalTask> successorRef = new AtomicReference<>();
		AtomicReference<NormalTask> downstreamRef = new AtomicReference<>();
		RuntimeException injected = new IllegalStateException("injected after duration schedule mutation");
		class FailingTask extends NormalTask {
			long originalStart;
			long originalEnd;
			int originalCalculationState;
			int originalSuccessorCalculationState;
			int originalDownstreamCalculationState;
			FailingTask(Project owner) { super(owner); }
			@Override public void markAllDependentTasksAsNeedingRecalculation(boolean doSelf) {
				super.markAllDependentTasksAsNeedingRecalculation(doSelf);
				if (injectFailure.compareAndSet(true, false)) {
					observedPartialSchedule.set(getDuration() == day()
						&& (getStart() != originalStart || getEnd() != originalEnd));
					observedMetadataDelta.set(!isEstimated() && getDurationDisplayUnit() == TimeUnit.HOURS);
					NormalTask linkedSuccessor = successorRef.get();
					NormalTask linkedDownstream = downstreamRef.get();
					observedDependentInvalidation.set(getCalculationStateCount() > originalCalculationState
						&& linkedSuccessor.getCalculationStateCount() > originalSuccessorCalculationState
						&& linkedDownstream.getCalculationStateCount() > originalDownstreamCalculationState);
					throw injected;
				}
			}
		}
		FailingTask task = new FailingTask(project);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		NormalTask successor = createTask(project);
		successorRef.set(successor);
		NormalTask downstream = createTask(project);
		downstreamRef.set(downstream);
		task.setDuration(3L * day());
		task.setActualDuration(2L * day());
		successor.setDuration(day());
		downstream.setDuration(day());
		DependencyService.getInstance().newDependency(task, successor, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(successor, downstream, DependencyType.FS, 0L, this);
		project.recalculate();
		long start = task.getStart();
		long finish = task.getEnd();
		int taskCalculationState = task.getCalculationStateCount();
		int successorCalculationState = successor.getCalculationStateCount();
		int downstreamCalculationState = downstream.getCalculationStateCount();
		long successorStart = successor.getStart();
		long downstreamStart = downstream.getStart();
		long duration = task.getDuration();
		long actualDuration = task.getActualDuration();
		double progress = task.getPercentComplete();
		boolean estimated = task.isEstimated();
		int displayUnit = task.getDurationDisplayUnit();
		boolean taskDirty = task.isDirty();
		boolean successorDirty = successor.isDirty();
		boolean downstreamDirty = downstream.isDirty();
		boolean projectDirty = project.isDirty();
		long revision = project.getMutationState().revision();
		var undo = project.getUndoController();
		List<String> undoNames = List.copyOf(undo.getEditNames());
		boolean canUndo = undo.canUndo();
		boolean canRedo = undo.canRedo();
		String redoName = undo.getRedoName();
		AtomicInteger objectEvents = new AtomicInteger();
		AtomicInteger scheduleEvents = new AtomicInteger();
		project.addObjectListener(event -> objectEvents.incrementAndGet());
		project.addScheduleListener(event -> scheduleEvents.incrementAndGet());
		task.originalStart = start;
		task.originalEnd = finish;
		task.originalCalculationState = taskCalculationState;
		task.originalSuccessorCalculationState = successorCalculationState;
		task.originalDownstreamCalculationState = downstreamCalculationState;
		injectFailure.set(true);

		assertSame(injected, assertThrows(RuntimeException.class,
			() -> task.setDuration(Duration.setAsTimeUnit(Duration.setAsEstimated(day(), false), TimeUnit.HOURS))));

		assertTrue(observedPartialSchedule.get(), "injected failure must follow changed task dates and duration");
		assertTrue(observedMetadataDelta.get(), "estimated/display-unit metadata must change before injection");
		assertTrue(observedDependentInvalidation.get(), "task and transitive dependent calculation states must advance before injection");
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
		assertEquals(duration, task.getDuration());
		assertEquals(actualDuration, task.getActualDuration());
		assertEquals(progress, task.getPercentComplete());
		assertEquals(estimated, task.isEstimated());
		assertEquals(displayUnit, task.getDurationDisplayUnit());
		assertEquals(successorStart, successor.getStart());
		assertEquals(downstreamStart, downstream.getStart());
		assertEquals(taskCalculationState, task.getCalculationStateCount());
		assertEquals(successorCalculationState, successor.getCalculationStateCount());
		assertEquals(downstreamCalculationState, downstream.getCalculationStateCount());
		assertEquals(taskDirty, task.isDirty());
		assertEquals(successorDirty, successor.isDirty());
		assertEquals(downstreamDirty, downstream.isDirty());
		assertEquals(projectDirty, project.isDirty());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(canUndo, undo.canUndo());
		assertEquals(canRedo, undo.canRedo());
		assertEquals(undoNames, undo.getEditNames());
		assertEquals(redoName, undo.getRedoName());
		assertEquals(0, objectEvents.get());
		assertEquals(0, scheduleEvents.get());
	}

	@Test
	void taskSheetStartEditKeepsDurationAndMovesFinish() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setDuration(2L * day());
		FieldContext context = taskSheetContext();

		long newStart = task.getEffectiveWorkCalendar().add(task.getStart(), day(), false);
		// the finish is the end of the last working period, not the start of the next one
		long expectedFinish = task.getEffectiveWorkCalendar().add(newStart, 2L * day(), true);

		long revision = project.getMutationState().revision();
		task.setStart(newStart, context);

		assertEquals(newStart, task.getStart());
		assertEquals(expectedFinish, task.getEnd());
		assertEquals(2L * day(), task.getDuration());
		assertEquals(revision + 1, project.getMutationState().revision());
	}

	@Test
	void taskSheetStartFailureRestoresDependentScheduleAndPublicationState() throws InvalidAssociationException {
		Project project = createProject();
		AtomicBoolean injectFailure = new AtomicBoolean();
		AtomicBoolean observedMutation = new AtomicBoolean();
		RuntimeException injected = new IllegalStateException("injected after start schedule mutation");
		class FailingTask extends NormalTask {
			long originalStart;
			FailingTask(Project owner) { super(owner); }
			@Override public void markAllDependentTasksAsNeedingRecalculation(boolean doSelf) {
				super.markAllDependentTasksAsNeedingRecalculation(doSelf);
				if (injectFailure.compareAndSet(true, false)) {
					observedMutation.set(getStart() != originalStart);
					throw injected;
				}
			}
		}
		FailingTask task = new FailingTask(project);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		NormalTask successor = createTask(project);
		task.setDuration(day());
		successor.setDuration(day());
		DependencyService.getInstance().newDependency(task, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		long start = task.getStart();
		long finish = task.getEnd();
		long successorStart = successor.getStart();
		boolean taskDirty = task.isDirty();
		boolean successorDirty = successor.isDirty();
		boolean projectDirty = project.isDirty();
		long revision = project.getMutationState().revision();
		var undo = project.getUndoController();
		List<String> undoNames = List.copyOf(undo.getEditNames());
		boolean canUndo = undo.canUndo();
		boolean canRedo = undo.canRedo();
		AtomicInteger objectEvents = new AtomicInteger();
		AtomicInteger scheduleEvents = new AtomicInteger();
		project.addObjectListener(event -> objectEvents.incrementAndGet());
		project.addScheduleListener(event -> scheduleEvents.incrementAndGet());
		task.originalStart = start;
		injectFailure.set(true);
		long newStart = task.getEffectiveWorkCalendar().add(start, day(), false);

		assertSame(injected, assertThrows(RuntimeException.class, () -> task.setStart(newStart, taskSheetContext())));
		assertTrue(observedMutation.get());
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
		assertEquals(successorStart, successor.getStart());
		assertEquals(taskDirty, task.isDirty());
		assertEquals(successorDirty, successor.isDirty());
		assertEquals(projectDirty, project.isDirty());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(canUndo, undo.canUndo());
		assertEquals(canRedo, undo.canRedo());
		assertEquals(undoNames, undo.getEditNames());
		assertEquals(0, objectEvents.get());
		assertEquals(0, scheduleEvents.get());
	}

	@Test
	void taskSheetFinishFailureRestoresDependentScheduleAndPublicationState() throws InvalidAssociationException {
		Project project = createProject();
		AtomicBoolean injectFailure = new AtomicBoolean();
		AtomicBoolean observedMutation = new AtomicBoolean();
		RuntimeException injected = new IllegalStateException("injected after finish schedule mutation");
		class FailingTask extends NormalTask {
			long originalFinish;
			FailingTask(Project owner) { super(owner); }
			@Override public void markAllDependentTasksAsNeedingRecalculation(boolean doSelf) {
				super.markAllDependentTasksAsNeedingRecalculation(doSelf);
				if (injectFailure.compareAndSet(true, false)) {
					observedMutation.set(getEnd() != originalFinish);
					throw injected;
				}
			}
		}
		FailingTask task = new FailingTask(project);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		NormalTask successor = createTask(project);
		task.setDuration(day());
		successor.setDuration(day());
		DependencyService.getInstance().newDependency(task, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		long start = task.getStart();
		long finish = task.getEnd();
		long successorStart = successor.getStart();
		int taskCalculationState = task.getCalculationStateCount();
		int successorCalculationState = successor.getCalculationStateCount();
		long duration = task.getDuration();
		boolean estimated = task.isEstimated();
		int displayUnit = task.getDurationDisplayUnit();
		boolean taskDirty = task.isDirty();
		boolean successorDirty = successor.isDirty();
		boolean projectDirty = project.isDirty();
		long revision = project.getMutationState().revision();
		var undo = project.getUndoController();
		List<String> undoNames = List.copyOf(undo.getEditNames());
		boolean canUndo = undo.canUndo();
		boolean canRedo = undo.canRedo();
		AtomicInteger objectEvents = new AtomicInteger();
		AtomicInteger scheduleEvents = new AtomicInteger();
		project.addObjectListener(event -> objectEvents.incrementAndGet());
		project.addScheduleListener(event -> scheduleEvents.incrementAndGet());
		task.originalFinish = finish;
		injectFailure.set(true);
		long newFinish = task.getEffectiveWorkCalendar().add(finish, day(), false);

		assertSame(injected, assertThrows(RuntimeException.class, () -> task.setEnd(newFinish, taskSheetContext())));
		assertTrue(observedMutation.get());
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
		assertEquals(duration, task.getDuration());
		assertEquals(estimated, task.isEstimated());
		assertEquals(displayUnit, task.getDurationDisplayUnit());
		assertEquals(successorStart, successor.getStart());
		assertEquals(taskCalculationState, task.getCalculationStateCount());
		assertEquals(successorCalculationState, successor.getCalculationStateCount());
		assertEquals(taskDirty, task.isDirty());
		assertEquals(successorDirty, successor.isDirty());
		assertEquals(projectDirty, project.isDirty());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(canUndo, undo.canUndo());
		assertEquals(canRedo, undo.canRedo());
		assertEquals(undoNames, undo.getEditNames());
		assertEquals(0, objectEvents.get());
		assertEquals(0, scheduleEvents.get());
	}

	// Document-derived compatibility rule (Microsoft Project, "Change a task duration"):
	// editing Finish keeps Start and recalculates Duration unless the last two fields
	// changed were Finish and Duration, in which case Duration is kept and Start moves.
	// Assignments and Work then follow the task type exactly as for a Duration edit.
	// https://support.microsoft.com/en-us/project/change-a-task-duration
	@Test
	void taskSheetFinishEditWithoutDurationEditExtendsDurationAndWork() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setDuration(2L * day());
		Assignment assignment = assignResource(project, task);
		project.recalculate();
		long start = task.getStart();
		double work = task.getWork();
		assertTrue(work > 0.0d);
		long newFinish = task.getEffectiveWorkCalendar().add(task.getEnd(), 2L * day(), false);
		AtomicInteger objectEvents = new AtomicInteger();
		project.addObjectListener(event -> objectEvents.incrementAndGet());
		project.addScheduleListener(event -> objectEvents.incrementAndGet());

		task.setEnd(newFinish, taskSheetContext());

		assertEquals(start, task.getStart());
		assertEquals(4L * day(), task.getDuration());
		assertEquals(2.0d * work, task.getWork(), 1.0d);
		assertTrue(objectEvents.get() > 0, "the edit must notify listeners so the sheet refreshes Work");
		assertTaskMatchesAssignment(task, assignment);
		project.recalculate();
		assertEquals(start, task.getStart());
		assertEquals(4L * day(), task.getDuration());
		assertEquals(2.0d * work, task.getWork(), 1.0d);
		assertTaskMatchesAssignment(task, assignment);
	}

	@Test
	void taskSheetFinishEditAfterDurationEditKeepsDurationAndMovesStart() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setDuration(2L * day());
		Assignment assignment = assignResource(project, task);
		project.recalculate();
		FieldContext context = taskSheetContext();
		TaskSheetScheduleWorkflow.apply(task, TaskSheetScheduleWorkflow.DURATION_FIELD_ID, 4L * day());
		double work = task.getWork();
		long newFinish = task.getEffectiveWorkCalendar().add(task.getEnd(), 2L * day(), false);

		task.setEnd(newFinish, context);

		assertEquals(4L * day(), task.getDuration());
		assertEquals(work, task.getWork(), 1.0d);
		assertEquals(0L, task.getEffectiveWorkCalendar().compare(newFinish, task.getEnd(), false));
		assertTrue(task.getStart() > project.getStart());
		assertTaskMatchesAssignment(task, assignment);
		project.recalculate();
		assertEquals(4L * day(), task.getDuration());
		assertEquals(work, task.getWork(), 1.0d);
		assertTaskMatchesAssignment(task, assignment);
	}

	@Test
	void taskSheetFinishEditOnFixedWorkTaskKeepsWorkAndChangesUnits() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setSchedulingType(SchedulingType.Kind.FIXED_WORK);
		task.setDuration(2L * day());
		Assignment assignment = assignResource(project, task);
		project.recalculate();
		long start = task.getStart();
		double work = task.getWork();
		double units = assignment.getUnits();
		long newFinish = task.getEffectiveWorkCalendar().add(task.getEnd(), 2L * day(), false);

		task.setEnd(newFinish, taskSheetContext());

		assertEquals(start, task.getStart());
		assertEquals(4L * day(), task.getDuration());
		assertEquals(work, task.getWork(), 1.0d);
		assertTrue(assignment.getUnits() < units, "units must drop when the same work spans a longer duration");
		project.recalculate();
		assertEquals(4L * day(), task.getDuration());
		assertEquals(work, task.getWork(), 1.0d);
		assertTaskMatchesAssignment(task, assignment);
	}

	@Test
	void taskSheetStartEditWithAssignmentKeepsDurationWorkAndConsistentDates() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setDuration(2L * day());
		Assignment assignment = assignResource(project, task);
		project.recalculate();
		double work = task.getWork();
		long newStart = task.getEffectiveWorkCalendar().add(task.getStart(), day(), false);

		task.setStart(newStart, taskSheetContext());

		assertEquals(newStart, task.getStart());
		assertEquals(2L * day(), task.getDuration());
		assertEquals(work, task.getWork(), 1.0d);
		assertTaskMatchesAssignment(task, assignment);
		project.recalculate();
		assertEquals(newStart, task.getStart());
		assertEquals(2L * day(), task.getDuration());
		assertEquals(work, task.getWork(), 1.0d);
		assertTaskMatchesAssignment(task, assignment);
	}

	@Test
	void summaryWorkRollupFollowsChildFinishEdit() {
		Project project = createProject();
		NormalTask parent = createTask(project);
		NormalTask child = createTask(project);
		child.setDuration(2L * day());
		assignResource(project, child);
		attachChildren(parent, child);
		project.recalculate();
		double work = child.getWork();
		assertTrue(work > 0.0d);
		assertEquals(work, parent.getWork(), 1.0d);
		long newFinish = child.getEffectiveWorkCalendar().add(child.getEnd(), 2L * day(), false);

		child.setEnd(newFinish, taskSheetContext());
		project.recalculate();

		assertEquals(2.0d * work, child.getWork(), 1.0d);
		assertEquals(2.0d * work, parent.getWork(), 1.0d);
	}

	@Test
	void ganttRightEdgeResizeMatchesFinishEditDurationAndWork() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setDuration(2L * day());
		Assignment assignment = assignResource(project, task);
		project.recalculate();
		double work = task.getWork();
		long start = task.getStart();
		long oldEnd = task.getEnd();
		long newEnd = task.getEffectiveWorkCalendar().add(oldEnd, 2L * day(), false);

		com.microproject.schedule.ScheduleService.getInstance()
			.setInterval(this, task, start, newEnd, new ScheduleInterval(start, oldEnd), null);
		project.recalculate();

		assertEquals(start, task.getStart());
		assertEquals(4L * day(), task.getDuration());
		assertEquals(2.0d * work, task.getWork(), 1.0d);
		assertTaskMatchesAssignment(task, assignment);
	}

	private Assignment assignResource(Project project, NormalTask task) {
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		return AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
	}

	private void assertTaskMatchesAssignment(NormalTask task, Assignment assignment) {
		assertEquals(task.getStart(), assignment.getStart(), "assignment start must equal task start");
		assertEquals(0L, task.getEffectiveWorkCalendar().compare(task.getEnd(), assignment.getEnd(), false),
			"assignment end must equal task end in working time");
	}

	@Test
	void setEndUpdatesEachAssignedResourceEnd() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setDuration(2L * day());
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
		long originalAssignmentEnd = assignment.getEnd();
		long newEnd = task.getEffectiveWorkCalendar().add(task.getEnd(), day(), false);

		task.setEnd(newEnd);

		assertTrue(task.getEnd() >= newEnd,
			"the normalized task finish must not precede the requested finish");
		assertTrue(assignment.getEnd() > originalAssignmentEnd,
			"extending the task finish must extend its resource assignment");
	}

	@Test
	void predecessorDurationInputReschedulesFinishToStartSuccessor() throws InvalidAssociationException {
		Project project = createProject();
		NormalTask predecessor = createTask(project);
		NormalTask successor = createTask(project);
		predecessor.setDuration(day());
		successor.setDuration(day());
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		recalculate(project, predecessor);
		long successorStartBefore = successor.getStart();

		predecessor.setDuration(2L * day());
		recalculate(project, predecessor);

		assertTrue(successor.getStart() > successorStartBefore,
				"successorStartBefore=" + successorStartBefore + " successorStart=" + successor.getStart()
						+ " predecessorEnd=" + predecessor.getEnd());
		assertTrue(successor.getStart() >= predecessor.getEnd(),
				"successorStart=" + successor.getStart() + " predecessorEnd=" + predecessor.getEnd());
	}

	@Test
	void successorDurationInputKeepsDependencyAlignedStartAndMovesFinish() throws InvalidAssociationException {
		Project project = createProject();
		NormalTask predecessor = createTask(project);
		NormalTask successor = createTask(project);
		predecessor.setDuration(day());
		successor.setDuration(day());
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		recalculate(project, predecessor);

		long dependencyAlignedStart = successor.getStart();

		successor.setDuration(2L * day());
		recalculate(project, successor);

		assertEquals(dependencyAlignedStart, successor.getStart());
		assertTrue(successor.getEnd() > dependencyAlignedStart);
		assertEquals(2L * day(), successor.getDuration());
	}

	@Test
	void durationInputHonorsStartToStartDependency() throws InvalidAssociationException {
		Project project = createProject();
		NormalTask predecessor = createTask(project);
		NormalTask successor = createTask(project);
		predecessor.setDuration(day());
		successor.setDuration(day());
		delayStartByLeadTask(project, predecessor);
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.SS, 0L, this);
		recalculate(project, predecessor);

		predecessor.setDuration(2L * day());
		recalculate(project, predecessor);

		assertTrue(predecessor.getStart() > project.getStart(), "the predecessor must start after the project start");
		assertEquals(predecessor.getStart(), successor.getStart());
	}

	@Test
	void durationInputHonorsFinishToFinishDependency() throws InvalidAssociationException {
		Project project = createProject();
		NormalTask predecessor = createTask(project);
		NormalTask successor = createTask(project);
		predecessor.setDuration(day());
		successor.setDuration(day());
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FF, 0L, this);
		recalculate(project, predecessor);

		predecessor.setDuration(2L * day());
		recalculate(project, predecessor);

		assertEquals(predecessor.getEnd(), successor.getEnd(),
				"successorEnd=" + successor.getEnd() + " predecessorEnd=" + predecessor.getEnd());
	}

	@Test
	void durationInputHonorsStartToFinishDependency() throws InvalidAssociationException {
		Project project = createProject();
		NormalTask predecessor = createTask(project);
		NormalTask successor = createTask(project);
		predecessor.setDuration(day());
		successor.setDuration(day());
		delayStartByLeadTask(project, predecessor);
		var dependency = DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.SF, 0L, this);
		recalculate(project, predecessor);

		predecessor.setDuration(2L * day());
		recalculate(project, predecessor);

		assertTrue(predecessor.getStart() > project.getStart() + day(),
			"the predecessor must start more than a day after the project start");
		assertEquals(0L, project.getEffectiveWorkCalendar().compare(successor.getEnd(), predecessor.getStart(), false),
				"successorEnd=" + successor.getEnd() + " predecessorStart=" + predecessor.getStart()
					+ " successorStart=" + successor.getStart() + " early=" + successor.getEarlyStart() + "/" + successor.getEarlyFinish()
					+ " dependencyDate=" + dependency.getDate(true) + " convertedStart="
					+ dependency.calcForwardDependencyDate(predecessor.getStart(), predecessor.getEnd(), true));
	}

	// Issue #1838: Microsoft defines SF as "the successor cannot finish until the predecessor starts"
	// (https://support.microsoft.com/en-us/office/link-tasks-in-a-project-31c5a5d5-5f69-4f3c-8de1-7ba7ec4f6b8e).
	// When the project is scheduled from its finish, the predecessor starts as late as the link allows: when
	// the successor finishes.
	@Test
	void backwardScheduleStartsAStartToFinishPredecessorWhenItsSuccessorFinishes() throws InvalidAssociationException {
		Project project = createProject();
		project.setForward(false);
		NormalTask predecessor = createTask(project);
		NormalTask successor = createTask(project);
		NormalTask last = createTask(project);
		for (NormalTask task : List.of(predecessor, successor, last))
			task.setForward(false);
		predecessor.setDuration(day());
		successor.setDuration(day());
		last.setDuration(3L * day());
		DependencyService.getInstance().newDependency(successor, last, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.SF, 0L, this);
		project.recalculate();

		assertEquals(0L, project.getEffectiveWorkCalendar().compare(project.getFinishDate(), last.getEnd(), false),
			"the last task must finish at the project finish");
		assertEquals(0L, project.getEffectiveWorkCalendar().compare(last.getStart(), successor.getEnd(), false));
		assertStartToFinishMeetsPredecessorStart(predecessor, successor);
	}

	@Test
	void draggingTheFirstBarOfAnAssignedTaskMovesItOnceByTheDraggedAmount() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setDuration(2L * day());
		Assignment assignment = assignResource(project, task);
		project.recalculate();
		WorkCalendar cal = task.getEffectiveWorkCalendar();
		long oldStart = assignment.getStart();
		long oldEnd = assignment.getEnd();
		long oldDelay = assignment.getDelay();
		long oldDuration = task.getDuration();
		long shift = 2L * day();
		long movedStart = cal.add(oldStart, shift, false);

		// The Gantt drag (GanttInteractor.applyIntervalDrag) pins the drop point with SNET first.
		task.setScheduleConstraint(ConstraintType.Kind.SNET, movedStart);
		task.moveInterval(this, movedStart, cal.add(oldEnd, shift, false), new ScheduleInterval(oldStart, oldEnd), false);
		project.recalculate();

		assertEquals(0L, cal.compare(task.getStart(), movedStart, false), "the task must move by the dragged amount only");
		assertEquals(0L, cal.compare(assignment.getStart(), movedStart, false), "the bar must land where it was dropped");
		assertEquals(oldDelay, assignment.getDelay(), "the move must not be added to the assignment delay as well");
		assertEquals(Duration.millis(oldDuration), Duration.millis(task.getDuration()));
		assertTaskMatchesAssignment(task, assignment);
	}

	@Test
	void draggingTheFirstBarOfADelayedAssignmentKeepsTheDelayAndLandsTheBarAtTheDropPoint() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setDuration(2L * day());
		Assignment assignment = assignResource(project, task);
		assignment.setDelay(day());
		project.recalculate();
		WorkCalendar cal = task.getEffectiveWorkCalendar();
		long oldTaskStart = task.getStart();
		long oldStart = assignment.getStart();
		long oldEnd = assignment.getEnd();
		long oldDelay = assignment.getDelay();
		assertEquals(day(), cal.compare(oldStart, oldTaskStart, false), "precondition: the first bar starts one delay after the task");
		long shift = 2L * day();
		long movedStart = cal.add(oldStart, shift, false);
		ScheduleInterval firstBar = new ScheduleInterval(oldStart, oldEnd);

		// GanttInteractor pins SNET at the task start implied by the drop point.
		long constraintDate = task.getStartForFirstBarStart(movedStart, firstBar);
		assertEquals(0L, cal.compare(constraintDate, cal.add(oldTaskStart, shift, false), false));
		task.setScheduleConstraint(ConstraintType.Kind.SNET, constraintDate);
		task.moveInterval(this, movedStart, cal.add(oldEnd, shift, false), firstBar, false);
		project.recalculate();

		assertEquals(0L, cal.compare(assignment.getStart(), movedStart, false), "the bar must land where it was dropped");
		assertEquals(0L, cal.compare(task.getStart(), cal.add(oldTaskStart, shift, false), false), "the task must move by the dragged amount only");
		assertEquals(oldDelay, assignment.getDelay());
		assertEquals(movedStart, task.getStartForFirstBarStart(movedStart, new ScheduleInterval(task.getStart(), task.getEnd())),
			"without a lead the drop point is the task start");
	}

	@Test
	void draggingTheFinishOfADelayedAssignmentBarOnlyExtendsTheFinish() {
		Project project = createProject();
		NormalTask task = createTask(project);
		task.setDuration(2L * day());
		Assignment assignment = assignResource(project, task);
		assignment.setDelay(day());
		project.recalculate();
		WorkCalendar cal = task.getEffectiveWorkCalendar();
		long taskStart = task.getStart();
		long barStart = assignment.getStart();
		long barEnd = assignment.getEnd();
		long oldDelay = assignment.getDelay();
		assertEquals(day(), cal.compare(barStart, taskStart, false), "precondition: the first bar starts one delay after the task");
		long newEnd = cal.add(barEnd, day(), false);

		// GanttInteractor pins the start side of an end drag to the task start.
		task.moveInterval(this, taskStart, newEnd, new ScheduleInterval(barStart, barEnd), false,
			IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END, IntervalIdentity.of(0, 1)));
		project.recalculate();

		assertEquals(0L, cal.compare(task.getStart(), taskStart, false), "the task must not move");
		assertEquals(0L, cal.compare(assignment.getStart(), barStart, false), "the bar start must not move");
		assertEquals(oldDelay, assignment.getDelay());
		assertEquals(0L, cal.compare(assignment.getEnd(), newEnd, false), "the requested finish must be honored");
	}

	@Test
	void directMoveKeepsFinishBasedDependenciesAlignedWithoutAssignments() throws InvalidAssociationException {
		for (int type : new int[] { DependencyType.FF, DependencyType.SF }) {
			Project project = createProject();
			NormalTask predecessor = createTask(project);
			NormalTask successor = createTask(project);
			predecessor.setDuration(day());
			successor.setDuration(day());
			DependencyService.getInstance().newDependency(predecessor, successor, type, 0L, this);
			project.recalculate();
			long oldStart = predecessor.getStart();
			long oldEnd = predecessor.getEnd();
			long shift = 2L * day();
			long movedStart = predecessor.getEffectiveWorkCalendar().add(oldStart, shift, false);
			long movedEnd = predecessor.getEffectiveWorkCalendar().add(oldEnd, shift, false);
			predecessor.moveInterval(this, movedStart, movedEnd,
				new ScheduleInterval(oldStart, oldEnd), false);
			project.recalculate();
			if (type == DependencyType.FF)
				assertEquals(predecessor.getEnd(), successor.getEnd());
			else
				assertStartToFinishMeetsPredecessorStart(predecessor, successor);
		}
	}

	@Test
	void crossProjectDependenciesUseTheSameSchedulingRulesForAllFourLinkTypes() throws InvalidAssociationException {
		for (int type : new int[] { DependencyType.FS, DependencyType.SS, DependencyType.FF, DependencyType.SF }) {
			Project predecessorProject = createProject();
			Project successorProject = createProject();
			NormalTask predecessor = createTask(predecessorProject);
			NormalTask successor = createTask(successorProject);
			predecessor.setDuration(2L * day());
			successor.setDuration(day());
			if (type == DependencyType.SS || type == DependencyType.SF)
				delayStartByLeadTask(predecessorProject, predecessor);
			DependencyService.getInstance().newDependency(predecessor, successor, type, 0L, this);
			predecessorProject.recalculate();
			successorProject.recalculate();

			switch (type) {
			case DependencyType.FS -> assertTrue(successor.getStart() >= predecessor.getEnd());
			case DependencyType.SS -> assertEquals(predecessor.getStart(), successor.getStart());
			case DependencyType.FF -> assertEquals(predecessor.getEnd(), successor.getEnd());
			case DependencyType.SF -> assertStartToFinishMeetsPredecessorStart(predecessor, successor);
			default -> throw new AssertionError("Unexpected dependency type: " + type);
			}
		}
	}

	@Test
	void summaryDurationInputDoesNotResizeChildren() {
		Project project = createProject();
		NormalTask parent = createTask(project);
		NormalTask firstChild = createTask(project);
		NormalTask secondChild = createTask(project);

		long start = project.getStart();
		configureTask(firstChild, start, day());
		configureTask(secondChild, firstChild.getEnd(), day());
		attachChildren(parent, firstChild, secondChild);
		parent.setParentDuration();

		long originalFirstStart = firstChild.getStart();
		long originalFirstEnd = firstChild.getEnd();
		long originalSecondStart = secondChild.getStart();
		long originalSecondEnd = secondChild.getEnd();

		parent.setDuration(10L * day());

		assertEquals(10L * day(), parent.getDuration());
		assertEquals(originalFirstStart, firstChild.getStart());
		assertEquals(originalFirstEnd, firstChild.getEnd());
		assertEquals(originalSecondStart, secondChild.getStart());
		assertEquals(originalSecondEnd, secondChild.getEnd());
	}

	@Test
	void taskSheetSummaryDurationEditUpdatesEnvelopeOnly() {
		Project project = createProject();
		NormalTask parent = createTask(project);
		NormalTask child = createTask(project);
		configureTask(child, project.getStart(), day());
		attachChildren(parent, child);
		FieldContext context = taskSheetContext();

		parent.setDuration(10L * day(), context);

		assertTrue(parent.hasSummaryEnvelope());
		assertEquals(10L * day(), parent.getSummaryEnvelope().getManualDuration().longValue());
		assertEquals(child.getStart(), parent.calculateRollupSpan().getStart());
		assertEquals(child.getEnd(), parent.calculateRollupSpan().getFinish());
	}

	@Test
	void taskSheetSummaryDurationFieldUpdateUsesEnvelope() throws Exception {
		Project project = createProject();
		NormalTask parent = createTask(project);
		NormalTask child = createTask(project);
		configureTask(child, project.getStart(), day());
		attachChildren(parent, child);
		FieldContext context = taskSheetContext();

		Configuration.getFieldFromId("Field.duration").setValue(parent, this, new Duration(10L * day()), context);

		assertTrue(parent.hasSummaryEnvelope());
		assertEquals(10L * day(), parent.getSummaryEnvelope().getManualDuration().longValue());
	}

	@Test
	void taskSheetSummaryStartEditKeepsRollupSeparate() {
		Project project = createProject();
		NormalTask parent = createTask(project);
		NormalTask child = createTask(project);
		configureTask(child, project.getStart(), day());
		attachChildren(parent, child);
		FieldContext context = taskSheetContext();
		long manualStart = child.getEffectiveWorkCalendar().add(child.getStart(), -day(), false);

		parent.setStart(manualStart, context);

		assertTrue(parent.hasSummaryEnvelope());
		assertEquals(manualStart, parent.getSummaryEnvelope().getManualStart().longValue());
		assertEquals(child.getStart(), parent.calculateRollupSpan().getStart());
	}

	private Project createProject() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		return project;
	}

	private NormalTask createTask(Project project) {
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		return task;
	}

	/** Pushes the task two days past the project start so a link to it cannot be satisfied by default dates. */
	private static void assertStartToFinishMeetsPredecessorStart(NormalTask predecessor, NormalTask successor) {
		// Microsoft Project: with SF the successor cannot finish until the predecessor starts, and an
		// as-soon-as-possible successor finishes then, with no working time in between.
		assertEquals(0L, successor.getEffectiveWorkCalendar().compare(predecessor.getStart(), successor.getEnd(), false),
			"successorEnd=" + successor.getEnd() + " predecessorStart=" + predecessor.getStart());
	}

	private void delayStartByLeadTask(Project project, NormalTask task) throws InvalidAssociationException {
		NormalTask lead = createTask(project);
		lead.setDuration(2L * day());
		DependencyService.getInstance().newDependency(lead, task, DependencyType.FS, 0L, this);
	}

	private void configureTask(NormalTask task, long start, long duration) {
		task.getCurrentSchedule().setStart(start);
		task.setDuration(duration);
	}

	private void recalculate(Project project, NormalTask task) {
		project.recalculate();
	}

	private long day() {
		return CalendarOption.getInstance().getMillisPerDay();
	}

	private FieldContext taskSheetContext() {
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		return context;
	}

	private void attachChildren(NormalTask parent, NormalTask... children) {
		for (NormalTask child : children)
			child.setWbsParent(parent);
		parent.setWbsChildrenNodes(childNodes(children));
	}

	private List<Node> childNodes(NormalTask... tasks) {
		List<Node> nodes = new ArrayList<Node>(tasks.length);
		for (NormalTask task : tasks)
			nodes.add(new TestNode(task));
		return nodes;
	}

	private static final class TestNode implements Node {
		private Object impl;
		private final List<MutableTreeNode> children = new ArrayList<MutableTreeNode>();
		private MutableTreeNode parent;
		private boolean dirty;
		private int subprojectLevel;

		private TestNode(Object impl) {
			this.impl = impl;
		}

		public void accept(NodeVisitor visitor) {
			visitor.accept(this);
		}

		public Class getType() throws NodeException {
			return impl == null ? Object.class : impl.getClass();
		}

		public boolean isVirtual() {
			return false;
		}

		public void setVirtual(boolean virtual) {
		}

		public boolean isVoid() {
			return false;
		}

		public void setVoid(boolean voidNode) {
		}

		public boolean isRoot() {
			return false;
		}

		public void setRoot(boolean root) {
		}

		public boolean hasNumber() {
			return false;
		}

		public Object getImpl() {
			return impl;
		}

		public void setImpl(Object imp) {
			impl = imp;
		}

		public ListIterator childrenIterator() {
			return children.listIterator();
		}

		public ListIterator childrenIterator(int i) {
			return children.listIterator(i);
		}

		public List getChildren() {
			return children;
		}

		public void add(MutableTreeNode node) {
			children.add(node);
			node.setParent(this);
		}

		public DefaultMutableTreeNode getPreviousSibling() {
			return null;
		}

		public DefaultMutableTreeNode getNextSibling() {
			return null;
		}

		public boolean isIndentable(int value) {
			return true;
		}

		public boolean isLazyParent() {
			return false;
		}

		public boolean canBeChildOf(Node parent) {
			return true;
		}

		public boolean isDirty() {
			return dirty;
		}

		public void setDirty(boolean dirty) {
			this.dirty = dirty;
		}

		public int getSubprojectLevel() {
			return subprojectLevel;
		}

		public void setSubprojectLevel(int subprojectLevel) {
			this.subprojectLevel = subprojectLevel;
		}

		public boolean isInSubproject() {
			return false;
		}

		public void insert(MutableTreeNode child, int index) {
			children.add(index, child);
			child.setParent(this);
		}

		public void remove(int index) {
			children.remove(index);
		}

		public void remove(MutableTreeNode node) {
			children.remove(node);
		}

		public void setUserObject(Object object) {
			impl = object;
		}

		public void removeFromParent() {
			if (parent != null)
				parent.remove(this);
		}

		public void setParent(MutableTreeNode newParent) {
			parent = newParent;
		}

		public TreeNode getChildAt(int childIndex) {
			return (TreeNode) children.get(childIndex);
		}

		public int getChildCount() {
			return children.size();
		}

		public TreeNode getParent() {
			return (TreeNode) parent;
		}

		public int getIndex(TreeNode node) {
			return children.indexOf(node);
		}

		public boolean getAllowsChildren() {
			return true;
		}

		public boolean isLeaf() {
			return children.isEmpty();
		}

		public java.util.Enumeration children() {
			return java.util.Collections.enumeration(children);
		}
	}
}
