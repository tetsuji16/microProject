/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;

class TaskSheetScheduleWorkflowTest {
	@Test
	void dateOnlyEditsUseTheOwnerEvenWhenAnotherDocumentIsActive() {
		var previous = com.microproject.options.CalendarOption.getInstance();
		try {
			Project owner = createProject();
			Project other = createProject();
			var settings = com.microproject.options.CalendarOption.getNewInstance();
			settings.setDefaultStartTime(new java.util.GregorianCalendar(2030, 5, 3, 9, 30));
			settings.setDefaultEndTime(new java.util.GregorianCalendar(2030, 5, 3, 16, 30));
			owner.setCalendarOption(settings);
			var otherSettings = com.microproject.options.CalendarOption.getNewInstance();
			otherSettings.setDefaultStartTime(new java.util.GregorianCalendar(2030, 5, 3, 10, 0));
			otherSettings.setDefaultEndTime(new java.util.GregorianCalendar(2030, 5, 3, 15, 0));
			other.setCalendarOption(otherSettings);
			long monday = java.time.Instant.parse("2030-06-03T00:00:00Z").toEpochMilli();
			owner.setStartDate(monday + 8 * 3_600_000L);
			var task = owner.createScriptedTask();
			task.setDuration(3_600_000L);
			owner.recalculate();
			Project.activateCalendarOption(other);
			TaskSheetScheduleWorkflow.applyStart(task, monday + 86_400_000L);
			assertEquals(monday + 86_400_000L + 570 * 60_000L, task.getStart());
			TaskSheetScheduleWorkflow.applyFinish(task, monday + 2 * 86_400_000L);
			assertEquals(monday + 2 * 86_400_000L + 990 * 60_000L, task.getEnd());
			task.setDeadline(monday);
			assertEquals(monday + 990 * 60_000L, task.getDeadline());
		} finally {
			com.microproject.options.CalendarOption.setInstance(previous);
		}
	}

	@Test
	void draggedFinishWithoutATimeUsesTheOwnerEvenWhenAnotherDocumentIsActive() {
		var previous = com.microproject.options.CalendarOption.getInstance();
		try {
			Project owner = createProject();
			Project other = createProject();
			var settings = com.microproject.options.CalendarOption.getNewInstance();
			settings.setDefaultEndTime(new java.util.GregorianCalendar(2030, 5, 3, 16, 30));
			owner.setCalendarOption(settings);
			var otherSettings = com.microproject.options.CalendarOption.getNewInstance();
			otherSettings.setDefaultEndTime(new java.util.GregorianCalendar(2030, 5, 3, 15, 0));
			other.setCalendarOption(otherSettings);
			long monday = java.time.Instant.parse("2030-06-03T00:00:00Z").toEpochMilli();
			owner.setStartDate(monday + 8 * 3_600_000L);
			NormalTask task = owner.createScriptedTask();
			task.setDuration(3_600_000L);
			owner.recalculate();
			Project.activateCalendarOption(other);

			long start = task.getStart();
			long droppedDay = monday + 2 * 86_400_000L;
			task.moveInterval(this, start, droppedDay,
				new com.microproject.schedule.ScheduleInterval(start, task.getEnd()), false,
				com.microproject.schedule.IntervalDragRequest.resize(
					com.microproject.schedule.IntervalDragRequest.Operation.RESIZE_END,
					com.microproject.schedule.IntervalIdentity.of(0, 1)));
			assertEquals(droppedDay + 990 * 60_000L, task.getEnd());
		} finally {
			com.microproject.options.CalendarOption.setInstance(previous);
		}
	}

	@Test
	void finishEditKeepsEnteredWorkingDayWhenAnExactLinkStartsAtFractionalSecond() throws Exception {
		for (long lagMillis : new long[]{0L, 600L}) {
			long monday = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
			long tuesdayFinish = java.time.Instant.parse("2030-06-04T17:00:00Z").toEpochMilli();
			Project project = createProject();
			project.setStartDate(monday);
			var milestone = project.createScriptedTask();
			milestone.setDuration(0L);
			var task = project.createScriptedTask();
			task.setDuration(day());
			project.recalculate();
			DependencyService.getInstance().newDependency(milestone, task, DependencyType.Kind.FS, lagMillis, this);
			project.recalculate();
			long start = monday + lagMillis;
			assertEquals(start, task.getStart());
			var model = project.getTaskModel();
			model.setFieldValue(Configuration.getFieldFromId("Field.finish"), model.search(task), this,
				new Date(tuesdayFinish), taskSheetContext(), com.microproject.node.model.NodeModel.NORMAL);
			assertEquals(start, task.getStart(), "editing Finish should leave the dependency start alone");
			assertEquals(tuesdayFinish, task.getEnd(), "the entered Tuesday is not Monday");
			assertEquals(2 * day() - lagMillis, Duration.millis(task.getDuration()));
		}
	}

	@Test
	void durationEditSucceedsWithoutUndoController() {
		Project project = Project.createProject(ResourcePool.createRourcePool("task sheet test", null), null);
		project.initialize(false, false);
		NormalTask task = createTask(project);
		long oldFinish = task.getEnd();
		long newDuration = 2L * day();

		task.setDuration(newDuration, taskSheetContext());

		assertNull(project.getUndoController());
		assertEquals(newDuration, task.getDuration());
		assertTrue(task.getEnd() > oldFinish);
	}

	@Test
	void durationPinCoversOnlyTheNextFinishEdit() {
		Project project = createProject();
		project.setStart(gmt(8, 3, 8));
		NormalTask task = createTask(project);
		task.setManuallyScheduled(true);
		task.setManualDates(gmt(8, 3, 8), gmt(8, 3, 17));
		long day = day();
		task.setDuration(day);
		project.recalculate();
		TaskSheetScheduleWorkflow.applyDuration(task, 2L * day);
		assertTrue(task.durationPinnedByScheduleEdit);
		long pinnedDuration = task.getDuration();
		WorkCalendar calendar = task.getEffectiveWorkCalendar();

		TaskSheetScheduleWorkflow.applyFinish(task, calendar.add(task.getEnd(), day, false));

		assertEquals(Duration.millis(pinnedDuration), Duration.millis(task.getDuration()));
		assertFalse(task.durationPinnedByScheduleEdit);
		long start = task.getStart();

		TaskSheetScheduleWorkflow.applyFinish(task, calendar.add(task.getEnd(), day, false));

		// the end of a working day and the start of the next are the same working instant
		assertEquals(0L, calendar.compare(task.getStart(), start, false));
		assertTrue(Duration.millis(task.getDuration()) > Duration.millis(pinnedDuration));
	}

	@Test
	void undoAndRedoOfADurationEditRestoreTheDurationPin() throws Exception {
		Project project = createProject();
		project.setStart(gmt(8, 3, 8));
		NormalTask task = createTask(project);
		task.setManuallyScheduled(true);
		long day = day();
		task.setManualDates(gmt(8, 3, 8), gmt(8, 3, 17));
		task.setDuration(day);
		project.recalculate();
		assertFalse(task.durationPinnedByScheduleEdit);
		long start = task.getStart();

		task.setDuration(2L * day, taskSheetContext());
		assertTrue(task.durationPinnedByScheduleEdit);
		var undo = project.getUndoController();
		undo.undo();
		assertFalse(task.durationPinnedByScheduleEdit, "undo must also drop the pin set by the undone edit");
		undo.redo();
		assertTrue(task.durationPinnedByScheduleEdit, "redo must bring the pin back");
		undo.undo();

		// with the pin gone, a Finish edit recalculates Duration and keeps Start
		WorkCalendar calendar = task.getEffectiveWorkCalendar();
		long oldDuration = task.getDuration();
		TaskSheetScheduleWorkflow.applyFinish(task, calendar.add(task.getEnd(), day, false));
		assertEquals(0L, calendar.compare(task.getStart(), start, false));
		assertTrue(Duration.millis(task.getDuration()) > Duration.millis(oldDuration));
	}


	@Test
	void finishCellHistoryRestoresDurationRuleAndCalculatedSchedule() throws Exception {
		Project project = createProject();
		long monday = gmt(6, 8, 8);
		project.setStart(monday);
		project.setStartConstraint(monday);
		NormalTask task = project.createScriptedTask();
		task.setManualDates(monday, gmt(6, 8, 17));
		NormalTask successor = project.createScriptedTask();
		successor.setDuration(day());
		var link = DependencyService.getInstance().newDependency(task, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		task.setDuration(2L * day(), taskSheetContext());
		long beforeFinish = task.getEnd();
		long beforeSuccessorStart = successor.getStart();
		long beforeProjectEnd = project.getEnd();
		long beforeConstraintDate = task.getConstraintDate();
		var beforeConstraintType = task.getConstraintTypeKind();
		var model = project.getTaskModel();
		var node = model.search(task);
		var finish = Configuration.getFieldFromId("Field.finish");
		var value = new Date(gmt(6, 15, 0));

		project.runModelCommand(markApplied -> {
			markApplied.run();
			model.setFieldValue(finish, node, this, value, taskSheetContext(), com.microproject.node.model.NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, ignored -> true);
		assertEquals(gmt(6, 12, 8), task.getStart());
		assertEquals(gmt(6, 15, 17), task.getEnd());
		assertEquals(2L * day(), Duration.millis(task.getDuration()));
		assertFalse(task.durationPinnedByScheduleEdit);
		long afterSuccessorStart = successor.getStart();
		long afterProjectEnd = project.getEnd();
		assertTrue(afterSuccessorStart > beforeSuccessorStart);
		assertTrue(afterProjectEnd > beforeProjectEnd);
		long afterConstraintDate = task.getConstraintDate();
		var afterConstraintType = task.getConstraintTypeKind();

		var undo = project.getUndoController();
		undo.undo();
		assertEquals(monday, task.getStart());
		assertEquals(beforeFinish, task.getEnd());
		assertEquals(2L * day(), Duration.millis(task.getDuration()));
		assertEquals(beforeSuccessorStart, successor.getStart());
		assertEquals(beforeProjectEnd, project.getEnd());
		assertEquals(beforeConstraintDate, task.getConstraintDate());
		assertEquals(beforeConstraintType, task.getConstraintTypeKind());
		assertTrue(task.durationPinnedByScheduleEdit);
		assertTrue(task.isManuallyScheduled());
		assertTrue(successor.getPredecessorList().contains(link));

		undo.redo();
		assertEquals(gmt(6, 12, 8), task.getStart());
		assertEquals(gmt(6, 15, 17), task.getEnd());
		assertEquals(afterSuccessorStart, successor.getStart());
		assertEquals(afterProjectEnd, project.getEnd());
		assertEquals(afterConstraintDate, task.getConstraintDate());
		assertEquals(afterConstraintType, task.getConstraintTypeKind());
		assertFalse(task.durationPinnedByScheduleEdit);
		undo.undo();
		project.runModelCommand(markApplied -> {
			markApplied.run();
			model.setFieldValue(finish, node, this, value, taskSheetContext(), com.microproject.node.model.NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, ignored -> true);
		assertEquals(gmt(6, 12, 8), task.getStart());
		assertEquals(gmt(6, 15, 17), task.getEnd());
		assertEquals(2L * day(), Duration.millis(task.getDuration()));
		assertTrue(successor.getPredecessorList().contains(link));
	}
	@Test
	void durationEditRecalculatesSuccessorAsOneUndoableTransaction() throws Exception {
		Project project = createProject();
		NormalTask predecessor = createTask(project);
		NormalTask successor = createTask(project);
		long day = day();
		predecessor.setDuration(day);
		successor.setDuration(day);
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		long start = predecessor.getStart();
		long oldFinish = predecessor.getEnd();
		long oldSuccessorStart = successor.getStart();
		long revision = project.getMutationState().revision();

		predecessor.setDuration(2L * day, taskSheetContext());

		assertEquals(start, predecessor.getStart());
		assertTrue(predecessor.getEnd() > oldFinish);
		assertTrue(successor.getStart() > oldSuccessorStart);
		assertEquals(revision + 1L, project.getMutationState().revision());
		var undo = project.getUndoController();
		undo.undo();
		assertEquals(start, predecessor.getStart());
		assertEquals(oldFinish, predecessor.getEnd());
		assertEquals(oldSuccessorStart, successor.getStart());
		undo.redo();
		assertEquals(start, predecessor.getStart());
		assertTrue(predecessor.getEnd() > oldFinish);
		assertTrue(successor.getStart() > oldSuccessorStart);
	}

	@Test
	// Document-derived MSP rule: automatic tasks recalculate dates from Duration, and FS links propagate the change.
	// https://support.microsoft.com/en-us/project/how-project-schedules-tasks-behind-the-scenes
	// https://support.microsoft.com/en-us/project/change-a-task-duration
	void unassignedAutomaticDurationEditKeepsModeAndRecalculatesDependentTasksAndSummaryOnUndoRedo() throws Exception {
		Project project = createProject();
		project.setStart(gmt(6, 8, 8));
		project.setStartConstraint(gmt(6, 8, 8));
		NormalTask predecessor = createTask(project);
		NormalTask edited = createTask(project);
		NormalTask child = createTask(project);
		NormalTask summary = createTask(project);
		child.setWbsParent(summary);
		summary.setWbsChildrenNodes(List.of(com.microproject.node.NodeFactory.getInstance().createNode(child)));
		long day = day();
		predecessor.setDuration(3L * day);
		edited.setDuration(day);
		child.setDuration(day);
		DependencyService.getInstance().newDependency(predecessor, edited, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(edited, child, DependencyType.FS, 0L, this);
		project.recalculate();

		assertFalse(edited.isManuallyScheduled());
		long oldStart = edited.getStart();
		long oldFinish = edited.getEnd();
		long oldDuration = edited.getDuration();
		ConstraintType.Kind oldConstraint = edited.getConstraintTypeKind();
		long oldConstraintDate = edited.getConstraintDate();
		long oldChildStart = child.getStart();
		long oldChildFinish = child.getEnd();
		long oldSummaryFinish = summary.calculateRollupSpan().getFinish();
		var undo = project.getUndoController();

		edited.setDuration(2L * day, taskSheetContext());

		assertFalse(edited.isManuallyScheduled());
		assertEquals(gmt(6, 11, 8), edited.getStart());
		assertEquals(gmt(6, 12, 17), edited.getEnd());
		assertEquals(2L * day, Duration.millis(edited.getDuration()));
		assertTrue(child.getStart() > oldChildStart);
		assertTrue(child.getEnd() > oldChildFinish);
		assertEquals(child.getEnd(), summary.calculateRollupSpan().getFinish());

		undo.undo();
		assertEquals(oldStart, edited.getStart());
		assertEquals(oldFinish, edited.getEnd());
		assertEquals(oldDuration, edited.getDuration());
		assertFalse(edited.isManuallyScheduled());
		assertEquals(oldConstraint, edited.getConstraintTypeKind());
		assertEquals(oldConstraintDate, edited.getConstraintDate());
		assertEquals(oldChildStart, child.getStart());
		assertEquals(oldChildFinish, child.getEnd());
		assertEquals(oldSummaryFinish, summary.calculateRollupSpan().getFinish());

		undo.redo();
		assertFalse(edited.isManuallyScheduled());
		assertEquals(gmt(6, 11, 8), edited.getStart());
		assertEquals(gmt(6, 12, 17), edited.getEnd());
		assertEquals(2L * day, Duration.millis(edited.getDuration()));
		assertEquals(child.getEnd(), summary.calculateRollupSpan().getFinish());
	}

	@Test
	// Document-derived MSP rule: after Duration, entering Finish keeps the duration and automatic scheduling mode.
	// https://support.microsoft.com/en-us/project/change-a-task-duration
	void unassignedAutomaticFinishEditKeepsModeAndCalendarDurationOnUndoRedo() throws Exception {
		Project project = createProject();
		project.setStart(gmt(8, 3, 8));
		project.setStartConstraint(gmt(8, 3, 8));
		NormalTask task = project.createScriptedTask();
		task.setScheduleConstraint(ConstraintType.Kind.SNET, gmt(8, 3, 8));
		task.setDuration(2L * day());
		project.recalculate();
		task.durationPinnedByScheduleEdit = true;
		assertFalse(task.isManuallyScheduled());
		long oldStart = task.getStart();
		long oldFinish = task.getEnd();
		long oldDuration = task.getDuration();
		ConstraintType.Kind oldConstraint = task.getConstraintTypeKind();
		long oldConstraintDate = task.getConstraintDate();
		var undo = project.getUndoController();
		Field finish = Configuration.getFieldFromId("Field.finish");
		var model = project.getTaskModel();
		var node = model.search(task);
		project.runModelCommand(markApplied -> {
			markApplied.run();
			model.setFieldValue(finish, node, this, new Date(gmt(8, 5, 0)), taskSheetContext(),
				com.microproject.node.model.NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, ignored -> true);

		assertFalse(task.isManuallyScheduled());
		assertEquals(gmt(8, 4, 8), task.getStart());
		assertEquals(gmt(8, 5, 17), task.getEnd());
		assertEquals(2.0, durationDays(task));
		long afterFinish = task.getEnd();
		long afterDuration = task.getDuration();
		ConstraintType.Kind afterConstraint = task.getConstraintTypeKind();
		long afterConstraintDate = task.getConstraintDate();
		assertEquals(ConstraintType.Kind.FNET, afterConstraint,
			"a Finish beyond the old project end must retain the constraint kind chosen before recalculation");
		assertEquals(gmt(8, 5, 17), afterConstraintDate);

		undo.undo();
		assertEquals(oldStart, task.getStart());
		assertEquals(oldFinish, task.getEnd());
		assertEquals(oldDuration, task.getDuration());
		assertFalse(task.isManuallyScheduled());
		assertEquals(oldConstraint, task.getConstraintTypeKind());
		assertEquals(oldConstraintDate, task.getConstraintDate());

		undo.redo();
		assertEquals(gmt(8, 4, 8), task.getStart());
		assertEquals(afterFinish, task.getEnd());
		assertEquals(afterDuration, task.getDuration());
		assertFalse(task.isManuallyScheduled());
		assertEquals(afterConstraint, task.getConstraintTypeKind());
		assertEquals(afterConstraintDate, task.getConstraintDate());
	}

	@Test
	// Document-derived MSP rule: automatic Finish entries set a forward or backward constraint
	// according to the project's scheduling direction, not its current calculated end date.
	// https://support.microsoft.com/en-gb/project/finish-task-field
	void automaticFinishConstraintFollowsProjectDirection() {
		for (boolean forward : new boolean[] {true, false}) {
			Project project = createProject();
			project.setForward(forward);
			project.setStart(gmt(8, 3, 8));
			project.setStartConstraint(gmt(8, 3, 8));
			NormalTask task = project.createScriptedTask();
			task.setDuration(day());
			project.recalculate();
			long finish = forward ? gmt(8, 5, 17) : gmt(8, 4, 17);

			TaskSheetScheduleWorkflow.applyFinish(task, finish);

			assertEquals(forward ? ConstraintType.Kind.FNET : ConstraintType.Kind.FNLT,
				task.getConstraintTypeKind(), "forward=" + forward);
		}
	}

	@Test
	void assignedAutomaticFinishConstraintUsesProjectDirection() {
		Project project = createProject();
		project.setStart(gmt(8, 3, 8));
		project.setStartConstraint(gmt(8, 3, 8));
		NormalTask task = project.createScriptedTask();
		task.setDuration(day());
		var resource = project.getResourcePool().newResourceInstance();
		AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
		project.recalculate();
		task.durationPinnedByScheduleEdit = true;

		TaskSheetScheduleWorkflow.applyFinish(task, gmt(8, 5, 17));

		assertEquals(ConstraintType.Kind.FNET, task.getConstraintTypeKind());
	}

	@Test
	// A finish constraint on an FS successor must not move it before its predecessor or inflate its duration.
	void tooEarlyFinishOnForwardFsSuccessorKeepsLinkAndOneDayDurationOnCorrectionUndoRedo() throws Exception {
		Project project = createProject();
		project.setStart(gmt(3, 4, 8));
		project.setStartConstraint(gmt(3, 4, 8));
		NormalTask predecessor = project.createScriptedTask();
		predecessor.setDuration(7L * day());
		NormalTask successor = project.createScriptedTask();
		successor.setDuration(day());
		var link = DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		assertEquals(gmt(3, 12, 17), predecessor.getEnd());
		assertEquals(gmt(3, 13, 8), successor.getStart());
		assertEquals(gmt(3, 13, 17), successor.getEnd());
		var undo = project.getUndoController();
		ConstraintType.Kind originalConstraint = successor.getConstraintTypeKind();
		long originalConstraintDate = successor.getConstraintDate();

		setFinishField(project, successor, gmt(3, 2, 0));

		assertEquals(ConstraintType.Kind.FNET, successor.getConstraintTypeKind());
		assertEquals(gmt(3, 2, 17), successor.getConstraintDate());
		assertEquals(gmt(3, 13, 8), successor.getStart());
		assertEquals(gmt(3, 13, 17), successor.getEnd());
		assertEquals(day(), successor.getDuration());
		assertTrue(successor.getPredecessorList().contains(link));
		long correctedFinish = gmt(3, 13, 0);
		setFinishField(project, successor, correctedFinish);
		assertEquals(gmt(3, 13, 8), successor.getStart());
		assertEquals(gmt(3, 13, 17), successor.getEnd());
		assertEquals(day(), successor.getDuration());
		assertEquals(ConstraintType.Kind.FNET, successor.getConstraintTypeKind());
		assertEquals(gmt(3, 13, 17), successor.getConstraintDate());

		undo.undo();
		assertEquals(gmt(3, 13, 8), successor.getStart());
		assertEquals(gmt(3, 13, 17), successor.getEnd());
		assertEquals(day(), successor.getDuration());
		assertTrue(successor.getPredecessorList().contains(link));
		assertEquals(ConstraintType.Kind.FNET, successor.getConstraintTypeKind());
		assertEquals(gmt(3, 2, 17), successor.getConstraintDate());
		undo.undo();
		assertEquals(gmt(3, 13, 8), successor.getStart());
		assertEquals(gmt(3, 13, 17), successor.getEnd());
		assertEquals(day(), successor.getDuration());
		assertTrue(successor.getPredecessorList().contains(link));
		assertEquals(originalConstraint, successor.getConstraintTypeKind());
		assertEquals(originalConstraintDate, successor.getConstraintDate());

		undo.redo();
		undo.redo();
		assertEquals(gmt(3, 13, 8), successor.getStart());
		assertEquals(gmt(3, 13, 17), successor.getEnd());
		assertEquals(day(), successor.getDuration());
		assertTrue(successor.getPredecessorList().contains(link));
		assertEquals(ConstraintType.Kind.FNET, successor.getConstraintTypeKind());
		assertEquals(gmt(3, 13, 17), successor.getConstraintDate());
	}

	private void setStartField(Project project, NormalTask task, long value) throws Exception {
		var model = project.getTaskModel();
		var node = model.search(task);
		Field start = Configuration.getFieldFromId("Field.start");
		project.runModelCommand(markApplied -> {
			markApplied.run();
			model.setFieldValue(start, node, this, new Date(value), taskSheetContext(),
				com.microproject.node.model.NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, ignored -> true);
	}

	private void setFinishField(Project project, NormalTask task, long value) throws Exception {
		var model = project.getTaskModel();
		var node = model.search(task);
		Field finish = Configuration.getFieldFromId("Field.finish");
		project.runModelCommand(markApplied -> {
			markApplied.run();
			model.setFieldValue(finish, node, this, new Date(value), taskSheetContext(),
				com.microproject.node.model.NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, ignored -> true);
	}

	@Test
	// Document-derived MSP rule: changing an automatically scheduled task's Duration recalculates Finish and linked dates.
	// https://support.microsoft.com/en-us/project/change-a-task-duration
	void durationEditWithRealAssignmentRecalculatesFinishAndSuccessorAsOneUndoableTransaction() throws Exception {
		Project project = createProject();
		NormalTask predecessor = createTask(project);
		NormalTask successor = createTask(project);
		long day = day();
		predecessor.setDuration(day);
		successor.setDuration(day);
		var resource = project.getResourcePool().newResourceInstance();
		AssignmentService.getInstance().newAssignment(predecessor, resource, 1.0d, 0L, this);
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		long start = predecessor.getStart();
		long oldFinish = predecessor.getEnd();
		long oldSuccessorStart = successor.getStart();

		predecessor.setDuration(2L * day, taskSheetContext());

		assertFalse(predecessor.isManuallyScheduled());
		assertEquals(start, predecessor.getStart(), "Duration edit must keep the assigned task's Start");
		assertTrue(predecessor.getEnd() > oldFinish, "Duration edit must extend the assigned task's Finish");
		assertTrue(successor.getStart() > oldSuccessorStart, "the FS successor must move after the assigned task's new Finish");
		var undo = project.getUndoController();
		undo.undo();
		assertEquals(day, predecessor.getDuration());
		assertEquals(start, predecessor.getStart());
		assertEquals(oldFinish, predecessor.getEnd());
		assertEquals(oldSuccessorStart, successor.getStart());
		undo.redo();
		assertEquals(2L * day, predecessor.getDuration());
		assertEquals(start, predecessor.getStart());
		assertTrue(predecessor.getEnd() > oldFinish);
		assertTrue(successor.getStart() > oldSuccessorStart);
	}

	@Test
	void lateDurationFailureRestoresDatesMetadataCountersHistoryAndObservers() throws Exception {
		Project project = createProject();
		AtomicBoolean injectFailure = new AtomicBoolean();
		AtomicBoolean sawParentUpdate = new AtomicBoolean();
		RuntimeException injected = new IllegalStateException("injected after duration manual-date update");
		class FailingTask extends NormalTask {
			long originalFinish;
			NormalTask parent;
			FailingTask(Project owner) { super(owner); }
			@Override protected void assignParentActualDatesFromChildren() {
				super.assignParentActualDatesFromChildren();
				if (injectFailure.compareAndSet(true, false)) {
					sawParentUpdate.set(getEnd() != originalFinish && parent != null);
					throw injected;
				}
			}
		}
		FailingTask task = new FailingTask(project);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.setManuallyScheduled(true);
		NormalTask parent = createTask(project);
		task.parent = parent;
		task.setWbsParent(parent);
		parent.setWbsChildrenNodes(List.of(com.microproject.node.NodeFactory.getInstance().createNode(task)));
		NormalTask successor = createTask(project);
		long day = day();
		task.setDuration(day);
		successor.setDuration(day);
		DependencyService.getInstance().newDependency(task, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		long start = task.getStart();
		long finish = task.getEnd();
		long duration = task.getDuration();
		long successorStart = successor.getStart();
		long parentStart = parent.getStart();
		long parentFinish = parent.getEnd();
		long parentActualStart = parent.getActualStart();
		long parentActualFinish = parent.getActualFinish();
		int taskState = task.getCalculationStateCount();
		int successorState = successor.getCalculationStateCount();
		int parentState = parent.getCalculationStateCount();
		boolean estimated = task.isEstimated();
		int displayUnit = task.getDurationDisplayUnit();
		boolean taskDirty = task.isDirty();
		boolean successorDirty = successor.isDirty();
		boolean parentDirty = parent.isDirty();
		boolean projectDirty = project.isDirty();
		long revision = project.getMutationState().revision();
		var undo = project.getUndoController();
		List<String> history = List.copyOf(undo.getEditNames());
		boolean canUndo = undo.canUndo();
		boolean canRedo = undo.canRedo();
		AtomicInteger objectEvents = new AtomicInteger();
		AtomicInteger scheduleEvents = new AtomicInteger();
		project.addObjectListener(event -> objectEvents.incrementAndGet());
		project.addScheduleListener(event -> scheduleEvents.incrementAndGet());
		task.originalFinish = finish;
		injectFailure.set(true);

		assertSame(injected, assertThrows(RuntimeException.class,
			() -> task.setDuration(2L * day, taskSheetContext())));

		assertTrue(sawParentUpdate.get());
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
		assertEquals(duration, task.getDuration());
		assertEquals(successorStart, successor.getStart());
		assertEquals(parentStart, parent.getStart());
		assertEquals(parentFinish, parent.getEnd());
		assertEquals(parentActualStart, parent.getActualStart());
		assertEquals(parentActualFinish, parent.getActualFinish());
		assertEquals(taskState, task.getCalculationStateCount());
		assertEquals(successorState, successor.getCalculationStateCount());
		assertEquals(parentState, parent.getCalculationStateCount());
		assertEquals(estimated, task.isEstimated());
		assertEquals(displayUnit, task.getDurationDisplayUnit());
		assertEquals(taskDirty, task.isDirty());
		assertEquals(successorDirty, successor.isDirty());
		assertEquals(parentDirty, parent.isDirty());
		assertEquals(projectDirty, project.isDirty());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(history, undo.getEditNames());
		assertEquals(canUndo, undo.canUndo());
		assertEquals(canRedo, undo.canRedo());
		assertEquals(0, objectEvents.get());
		assertEquals(0, scheduleEvents.get());
	}

	@Test
	void wbsParentDurationEditUpdatesOnlyManualEnvelope() {
		Project project = createProject();
		NormalTask parent = createTask(project);
		NormalTask child = createTask(project);
		child.setWbsParent(parent);
		parent.setWbsChildrenNodes(List.of(com.microproject.node.NodeFactory.getInstance().createNode(child)));
		child.setDuration(day());
		long childStart = child.getStart();
		long childFinish = child.getEnd();

		parent.setDuration(3L * day(), taskSheetContext());

		assertEquals(3L * day(), parent.getSummaryEnvelope().getManualDuration().longValue());
		assertEquals(childStart, child.getStart());
		assertEquals(childFinish, child.getEnd());
	}

	@Test
	void manualDurationFinishesAtTheEndOfTheLastWorkingDay() {
		NormalTask task = createManualFortyDayTask();

		assertEquals(gmt(9, 25, 17), task.getEnd());
		assertFalse(ScheduleDiagnosticsService.hasWarning(task));
	}

	@Test
	void manualFinishOnANonWorkingDayFinishesAtThePreviousWorkingDayEnd() {
		NormalTask task = createManualFortyDayTask();
		task.durationPinnedByScheduleEdit = false;

		TaskSheetScheduleWorkflow.applyFinish(task, gmt(9, 27, 17));

		assertEquals(gmt(8, 3, 8), task.getStart());
		assertEquals(gmt(9, 25, 17), task.getEnd());
		assertEquals(40.0, durationDays(task));
		assertFalse(ScheduleDiagnosticsService.hasWarning(task));
	}

	@Test
	void manualFinishOnAWorkingDayIsKeptAsEntered() {
		NormalTask task = createManualFortyDayTask();
		task.durationPinnedByScheduleEdit = false;

		TaskSheetScheduleWorkflow.applyFinish(task, gmt(9, 24, 17));

		assertEquals(gmt(8, 3, 8), task.getStart());
		assertEquals(gmt(9, 24, 17), task.getEnd());
		assertEquals(39.0, durationDays(task));
		assertFalse(ScheduleDiagnosticsService.hasWarning(task));
	}

	@Test
	void manualFinishAfterADurationEditMovesStartWithoutAWarning() {
		NormalTask task = createManualFortyDayTask();
		assertTrue(task.durationPinnedByScheduleEdit);

		TaskSheetScheduleWorkflow.applyFinish(task, gmt(9, 27, 17));

		assertEquals(gmt(9, 25, 17), task.getEnd());
		assertEquals(40.0, durationDays(task));
		assertFalse(ScheduleDiagnosticsService.hasWarning(task));
	}

	@Test
	void finishTypedAsADateOnlyEndsAtTheDefaultEndTimeOfThatDay() throws Exception {
		for (boolean manual : new boolean[] {false, true}) {
			NormalTask task = createFortyDayTask(manual);
			task.durationPinnedByScheduleEdit = false;
			Field finish = Configuration.getFieldFromId("Field.finish");

			// the day after the current finish (Fri 9/25) must not fall back to 9/25
			finish.setText(task, finish.getFormat(task).format(new Date(gmt(9, 28, 0))), taskSheetContext());
			assertEquals(gmt(9, 28, 17), task.getEnd(), "manual=" + manual);
			assertEquals(41.0, durationDays(task), "manual=" + manual);

			finish.setText(task, finish.getFormat(task).format(new Date(gmt(9, 30, 0))), taskSheetContext());
			assertEquals(gmt(8, 3, 8), task.getStart(), "manual=" + manual);
			assertEquals(gmt(9, 30, 17), task.getEnd(), "manual=" + manual);
			assertEquals(43.0, durationDays(task), "manual=" + manual);
		}
	}

	@Test
	void startTypedAsADateOnlyKeepsTheDurationAndEndsOnTheLastWorkingDay() throws Exception {
		for (boolean manual : new boolean[] {false, true}) {
			Project project = createProject();
			project.setStart(gmt(8, 3, 8));
			NormalTask task = createTask(project);
			task.setManuallyScheduled(manual);
			TaskSheetScheduleWorkflow.applyDuration(task, 3L * day());
			Field start = Configuration.getFieldFromId("Field.start");
			Field finish = Configuration.getFieldFromId("Field.finish");

			// Tue 8/11 for three days is Tue, Wed and Thu: the finish is Thu 8/13, not Fri 8/14
			start.setText(task, start.getFormat(task).format(new Date(gmt(8, 11, 0))), taskSheetContext());
			assertEquals(gmt(8, 11, 8), task.getStart(), "manual=" + manual);
			assertEquals(gmt(8, 13, 17), task.getEnd(), "manual=" + manual);
			assertEquals(finish.getFormat(task).format(new Date(gmt(8, 13, 0))),
					finish.getFormat(task).format(new Date(task.getEnd())), "manual=" + manual);
			assertEquals(3.0, durationDays(task), "manual=" + manual);
		}
	}

	@Test
	void startTypedAsADateOnlyOnATaskWithoutADurationEndsTheSameDay() throws Exception {
		for (boolean manual : new boolean[] {false, true}) {
			Project project = createProject();
			project.setStart(gmt(8, 3, 8));
			NormalTask task = createTask(project);
			task.setManuallyScheduled(manual);
			Field start = Configuration.getFieldFromId("Field.start");
			Field finish = Configuration.getFieldFromId("Field.finish");

			// no duration was entered: the default one day ends Tue 8/11 17:00, not Wed 8/12 08:00
			start.setText(task, start.getFormat(task).format(new Date(gmt(8, 11, 0))), taskSheetContext());
			assertEquals(gmt(8, 11, 8), task.getStart(), "manual=" + manual);
			assertEquals(gmt(8, 11, 17), task.getEnd(), "manual=" + manual);
			assertEquals(finish.getFormat(task).format(new Date(gmt(8, 11, 0))),
					finish.getFormat(task).format(new Date(task.getEnd())), "manual=" + manual);
		}
	}

	@Test
	void finishTypedAfterADurationEditStartsOnTheFirstWorkingDay() throws Exception {
		for (boolean manual : new boolean[] {false, true}) {
			Project project = createProject();
			project.setStart(gmt(8, 3, 8));
			NormalTask task = createTask(project);
			task.setManuallyScheduled(manual);
			TaskSheetScheduleWorkflow.applyDuration(task, 3L * day());
			Field start = Configuration.getFieldFromId("Field.start");
			Field finish = Configuration.getFieldFromId("Field.finish");

			// three days ending Thu 8/20 start Tue 8/18, not Mon 8/17 at the end of the day
			finish.setText(task, finish.getFormat(task).format(new Date(gmt(8, 20, 0))), taskSheetContext());
			assertEquals(gmt(8, 20, 17), task.getEnd(), "manual=" + manual);
			assertEquals(gmt(8, 18, 8), task.getStart(), "manual=" + manual);
			assertEquals(start.getFormat(task).format(new Date(gmt(8, 18, 0))),
					start.getFormat(task).format(new Date(task.getStart())), "manual=" + manual);
			assertEquals(3.0, durationDays(task), "manual=" + manual);
		}
	}

	@Test
	void startTypedBeforeThePredecessorFinishKeepsTheLinkAndSetsSnet() throws Exception {
		Project project = createProject();
		project.setStart(gmt(8, 3, 8));
		project.setStartConstraint(gmt(8, 3, 8));
		NormalTask predecessor = createTask(project);
		NormalTask successor = createTask(project);
		TaskSheetScheduleWorkflow.applyDuration(predecessor, 5L * day());
		successor.setDuration(2L * day());
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		long linkedStart = successor.getStart();
		assertEquals(gmt(8, 10, 8), linkedStart);
		Field start = Configuration.getFieldFromId("Field.start");

		start.setText(successor, start.getFormat(successor).format(new Date(gmt(8, 5, 0))), taskSheetContext());
		project.recalculate();

		assertEquals(linkedStart, successor.getStart(), "the link keeps the successor after the predecessor finish");
		assertEquals(ConstraintType.Kind.SNET, successor.getConstraintTypeKind());
		assertEquals(gmt(8, 5, 8), successor.getConstraintDate());
		assertFalse(successor.isManuallyScheduled());
	}

	@Test
	void startTypedBeforeTheProjectStartOnAForwardFsSuccessorSetsSnetAndKeepsTheLink() throws Exception {
		Project project = createProject();
		project.setStart(gmt(8, 10, 8));
		project.setStartConstraint(gmt(8, 10, 8));
		NormalTask predecessor = project.createScriptedTask();
		NormalTask successor = project.createScriptedTask();
		TaskSheetScheduleWorkflow.applyDuration(predecessor, 5L * day());
		successor.setDuration(2L * day());
		var link = DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		assertEquals(gmt(8, 14, 17), predecessor.getEnd());
		long linkedStart = successor.getStart();
		assertEquals(gmt(8, 17, 8), linkedStart);
		long linkedEnd = successor.getEnd();
		ConstraintType.Kind originalConstraint = successor.getConstraintTypeKind();
		long originalConstraintDate = successor.getConstraintDate();

		setStartField(project, successor, gmt(8, 5, 0));

		assertEquals(ConstraintType.Kind.SNET, successor.getConstraintTypeKind());
		assertEquals(gmt(8, 5, 8), successor.getConstraintDate());
		assertEquals(linkedStart, successor.getStart());
		assertEquals(linkedEnd, successor.getEnd());
		assertEquals(2.0, durationDays(successor));
		assertTrue(successor.getPredecessorList().contains(link));

		var undo = project.getUndoController();
		undo.undo();
		assertEquals(linkedStart, successor.getStart());
		assertEquals(linkedEnd, successor.getEnd());
		assertEquals(originalConstraint, successor.getConstraintTypeKind());
		assertEquals(originalConstraintDate, successor.getConstraintDate());
		assertTrue(successor.getPredecessorList().contains(link));

		undo.redo();
		assertEquals(ConstraintType.Kind.SNET, successor.getConstraintTypeKind());
		assertEquals(gmt(8, 5, 8), successor.getConstraintDate());
		assertEquals(linkedStart, successor.getStart());
		assertEquals(linkedEnd, successor.getEnd());
		assertTrue(successor.getPredecessorList().contains(link));
	}

	@Test
	void startTypedOnABackwardAutomaticTaskAlwaysSetsSnlt() throws Exception {
		for (long typed : new long[] { gmt(8, 5, 0), gmt(8, 20, 0) }) {
			Project project = createProject();
			project.setForward(false);
			project.setStart(gmt(8, 3, 8));
			project.setStartConstraint(gmt(8, 3, 8));
			NormalTask task = createTask(project);
			task.setDuration(2L * day());
			project.recalculate();
			Field start = Configuration.getFieldFromId("Field.start");

			start.setText(task, start.getFormat(task).format(new Date(typed)), taskSheetContext());
			project.recalculate();

			assertEquals(ConstraintType.Kind.SNLT, task.getConstraintTypeKind(), "typed=" + new Date(typed));
			assertEquals(typed + 8L * 60L * 60L * 1000L, task.getConstraintDate(), "typed=" + new Date(typed));
		}
	}

	@Test
	void startTypedAfterThePredecessorFinishStartsOnThatDay() throws Exception {
		Project project = createProject();
		project.setStart(gmt(8, 3, 8));
		project.setStartConstraint(gmt(8, 3, 8));
		NormalTask predecessor = createTask(project);
		NormalTask successor = createTask(project);
		TaskSheetScheduleWorkflow.applyDuration(predecessor, 5L * day());
		successor.setDuration(2L * day());
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		Field start = Configuration.getFieldFromId("Field.start");

		start.setText(successor, start.getFormat(successor).format(new Date(gmt(8, 12, 0))), taskSheetContext());
		project.recalculate();

		assertEquals(gmt(8, 12, 8), successor.getStart());
		assertEquals(ConstraintType.Kind.SNET, successor.getConstraintTypeKind());
		assertEquals(gmt(8, 12, 8), successor.getConstraintDate());
		assertEquals(2.0, durationDays(successor));
	}

	@Test
	void finishTypedOnAPartlyCompleteTaskKeepsStartAndPercentAndChangesDuration() throws Exception {
		for (boolean manual : new boolean[] {false, true}) {
			NormalTask task = createPartlyCompleteTask(manual);
			Field finish = Configuration.getFieldFromId("Field.finish");

			// the task started Mon 8/3 and now ends Fri 8/21: three weeks, not a move of the whole task
			finish.setText(task, finish.getFormat(task).format(new Date(gmt(8, 21, 0))), taskSheetContext());
			task.getProject().recalculate();

			assertEquals(gmt(8, 3, 8), task.getStart(), "manual=" + manual);
			assertEquals(gmt(8, 3, 8), task.getActualStart(), "manual=" + manual);
			assertEquals(gmt(8, 21, 17), task.getEnd(), "manual=" + manual);
			assertEquals(15.0, durationDays(task), "manual=" + manual);
			assertEquals(0.5, task.getPercentComplete(), 1e-9, "manual=" + manual);
		}
	}

	@Test
	void startTypedOnAPartlyCompleteTaskUpdatesActualStartAndKeepsTheDuration() throws Exception {
		for (boolean manual : new boolean[] {false, true}) {
			NormalTask task = createPartlyCompleteTask(manual);
			Field start = Configuration.getFieldFromId("Field.start");

			start.setText(task, start.getFormat(task).format(new Date(gmt(8, 5, 0))), taskSheetContext());
			task.getProject().recalculate();

			assertEquals(gmt(8, 5, 8), task.getActualStart(), "manual=" + manual);
			assertEquals(gmt(8, 5, 8), task.getStart(), "manual=" + manual);
			assertEquals(5.0, durationDays(task), "manual=" + manual);
			assertEquals(gmt(8, 11, 17), task.getEnd(), "manual=" + manual);
			assertEquals(0.5, task.getPercentComplete(), 1e-9, "manual=" + manual);
		}
	}

	@Test
	// Document-derived MSP rule ("Change a task duration"): a Finish typed after a Start keeps the
	// Start, recalculates Duration, and constrains the Finish (FNET in a forward project).
	void forwardAutomaticStartThenFinishKeepsStartAndRecalculatesDuration() throws Exception {
		for (long[] projectStart : new long[][] {{gmt(1, 1, 8)}}) {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			ResourcePool pool = com.microproject.model.resource.ResourcePoolFactory.getInstance().createResourcePool("Untitled 1", undo);
			pool.setLocal(true);
			Project project = Project.createProject(pool, undo);
			undo.setDataFactory(project);
			project.setName("Untitled 1");
			project.setMaster(true);
			project.setInitialized(true);
			project.setStart(projectStart[0]);
			project.setStartConstraint(projectStart[0]);
			NormalTask unrelated = createTask(project);
			NormalTask task = createTask(project);
			project.recalculate();
			Field start = Configuration.getFieldFromId("Field.start");
			Field finish = Configuration.getFieldFromId("Field.finish");
			start.setText(unrelated, start.getFormat(unrelated).format(new Date(gmt(12, 1, 0))), taskSheetContext());
			finish.setText(unrelated, finish.getFormat(unrelated).format(new Date(gmt(12, 1, 0))), taskSheetContext());
			String label = "projectStart=" + projectStart[0];

			start.setText(task, start.getFormat(task).format(new Date(gmt(11, 30, 0))), taskSheetContext());
			project.recalculate();
			assertEquals(gmt(11, 30, 8), task.getStart(), label);
			finish.setText(task, finish.getFormat(task).format(new Date(gmt(12, 4, 0))), taskSheetContext());
			project.recalculate();

			assertEquals(gmt(11, 30, 8), task.getStart(), label);
			assertEquals(gmt(12, 4, 17), task.getEnd(), label);
			assertEquals(5.0, durationDays(task), label);
			assertEquals(ConstraintType.Kind.FNET, task.getConstraintTypeKind(), label);
			assertEquals(gmt(12, 4, 17), task.getConstraintDate(), label);
		}
	}

	/** Five days from Mon 8/3, half complete, so that its actual start is Mon 8/3. */
	private NormalTask createPartlyCompleteTask(boolean manual) {
		Project project = createProject();
		project.setStart(gmt(8, 3, 8));
		project.setStartConstraint(gmt(8, 3, 8));
		NormalTask task = createTask(project);
		task.setManuallyScheduled(manual);
		task.setDuration(5L * day());
		task.setPercentComplete(0.5);
		project.recalculate();
		assertEquals(gmt(8, 3, 8), task.getActualStart());
		return task;
	}

	private NormalTask createManualFortyDayTask() {
		return createFortyDayTask(true);
	}

	private NormalTask createFortyDayTask(boolean manual) {
		Project project = createProject();
		project.setStart(gmt(8, 3, 8));
		project.setStartConstraint(gmt(8, 3, 8));
		NormalTask task = createTask(project);
		task.setManuallyScheduled(manual);
		if (!manual)
			task.setScheduleConstraint(ConstraintType.Kind.SNET, gmt(8, 3, 8));
		TaskSheetScheduleWorkflow.applyDuration(task, 40L * day());
		assertEquals(manual, task.isManuallyScheduled());
		assertEquals(gmt(8, 3, 8), task.getStart(), "manual=" + manual + ", constraint=" + task.getConstraintTypeKind());
		return task;
	}

	private double durationDays(Task task) {
		return Duration.millis(task.getDuration()) / (double) day();
	}

	private static long gmt(int month, int day, int hour) {
		return LocalDateTime.of(2026, month, day, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	private Project createProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("task sheet test", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private NormalTask createTask(Project project) {
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		return task;
	}

	private FieldContext taskSheetContext() {
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		return context;
	}

	private long day() {
		return com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
	}
}
