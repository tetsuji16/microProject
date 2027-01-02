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
package com.microproject.model.resource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.microproject.schedule.ConstraintType;

import com.microproject.i18n.Messages;
import com.microproject.options.CalendarOption;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.availability.Availability;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.node.NodeFactory;
import com.microproject.schedule.ScheduleService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.undo.DataFactoryUndoController;

class ResourceLevelingServiceTest {
	@Test
	void previewDelaysSecondOverlappingTaskWithoutMutatingProject() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First", 1L);
		NormalTask second = task(fixture.project, "Second", 1L);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);

		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), wholeTaskOptions());

		assertEquals(1, plan.changes().size());
		assertEquals(second, plan.changes().getFirst().task());
		assertTrue(plan.changes().getFirst().addedDelayMillis() > 0L);
		assertEquals(0L, second.getLevelingDelay(), "preview must not mutate the task");
		assertTrue(plan.isComplete());
	}

	/** Issue #4251: the shared unassigned placeholder has no capacity to level against. */
	@Test
	void unassignedPlaceholderHasNoLevelingCapacity() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First unassigned", 1L);
		NormalTask second = task(fixture.project, "Second unassigned", 1L);
		var assignments = AssignmentService.getInstance();
		for (NormalTask task : List.of(first, second)) {
			var real = assignments.newAssignment(task, fixture.resource, 1D, 0L, this);
			assignments.remove(real, this, false);
			assertTrue(task.getAssignments().stream().anyMatch(value -> value instanceof Assignment a && a.isDefault()));
		}
		Resource unassigned = ResourceImpl.getUnassignedInstance();
		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(
			fixture.project, List.of(unassigned), wholeTaskOptions());
		assertTrue(plan.changes().isEmpty(), "parallel unassigned work must not be delayed");
		assertTrue(plan.isComplete(), "the unassigned row must not report an unresolved conflict");
	}

	/** Issue #4251 review: a real resource named like the unassigned row is still leveled. */
	@Test
	void realResourceWithUnassignedNameIsStillLeveled() {
		Fixture fixture = fixture();
		fixture.resource.setName(Messages.getString("Text.Unassigned"));
		NormalTask first = task(fixture.project, "First", 1L);
		NormalTask second = task(fixture.project, "Second", 1L);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), wholeTaskOptions());
		assertEquals(1, plan.changes().size());
		assertEquals(second, plan.changes().getFirst().task());
		assertTrue(plan.isComplete());
	}

	@Test
	void savedPoolReservationForClosedProjectRemainsFixedCapacity() {
		DataFactoryUndoController poolUndo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("shared-leveling-test", poolUndo);
		Project closedProject = Project.createProject(pool, new DataFactoryUndoController());
		closedProject.initialize(false, false);
		Project liveProject = Project.createProject(pool, new DataFactoryUndoController());
		liveProject.initialize(false, false);
		Project secondLiveProject = Project.createProject(pool, new DataFactoryUndoController());
		secondLiveProject.initialize(false, false);
		pool.addProject(closedProject);
		pool.addProject(liveProject);
		pool.addProject(secondLiveProject);
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Shared engineer");
		NormalTask closedTask = task(closedProject, "Saved external booking", 1L);
		NormalTask liveTask = task(liveProject, "Open task", 1L);
		NormalTask secondLiveTask = task(secondLiveProject, "Other open task", 1L);
		closedTask.setPriority(100);
		liveTask.setPriority(900);
		Assignment closedBooking = AssignmentService.getInstance().newAssignment(closedTask, resource, 1D, 0L, this);
		Assignment liveAssignment = AssignmentService.getInstance().newAssignment(liveTask, resource, 1D, 0L, this);
		Assignment secondLiveAssignment = AssignmentService.getInstance().newAssignment(secondLiveTask, resource, 1D, 0L, this);
		closedProject.recalculate();
		liveProject.recalculate();
		secondLiveProject.recalculate();
		long bookingStart = closedBooking.getStart();
		long bookingEnd = closedBooking.getEnd();
		long closedRevision = closedProject.getMutationState().revision();
		closedProject.setGroupDirty(false);
		ResourceLevelingService service = new ResourceLevelingService();
		ResourceLevelingService.Plan previewBeforeClose = service.preview(liveProject,
			List.of(resource), wholeTaskOptions());
		pool.removeProject(closedProject); // accepted close leaves the saved pool booking in place
		closedProject.disconnect();

		assertThrows(IllegalStateException.class, previewBeforeClose::apply,
			"a plan made while the owner was open must become stale at close");
		ResourceLevelingService.Plan plan = service.preview(liveProject, List.of(resource), wholeTaskOptions());

		assertTrue(plan.isComplete());
		assertEquals(Set.of(liveTask, secondLiveTask), plan.changes().stream()
			.map(ResourceLevelingService.Change::task).collect(Collectors.toSet()));
		assertTrue(plan.unresolved().isEmpty());
		assertEquals(bookingStart, closedBooking.getStart());
		assertEquals(bookingEnd, closedBooking.getEnd());
		var undo = liveProject.getUndoController();
		undo.clear();
		plan.apply(undo.getEditSupport());
		assertTrue(liveAssignment.getStart() >= closedBooking.getEnd());
		assertTrue(secondLiveAssignment.getStart() >= closedBooking.getEnd());
		assertEquals(bookingStart, closedBooking.getStart());
		assertEquals(bookingEnd, closedBooking.getEnd());
		assertFalse(closedProject.isDirty());
		assertEquals(closedRevision, closedProject.getMutationState().revision());
		assertTrue(resource.getAssignments().contains(closedBooking), "the pool keeps its saved external booking");
		long leveledStart = liveAssignment.getStart();
		assertTrue(undo.canUndo());
		undo.undo();
		assertEquals(0L, liveTask.getLevelingDelay());
		assertEquals(0L, secondLiveTask.getLevelingDelay());
		undo.redo();
		assertEquals(leveledStart, liveAssignment.getStart());
		assertEquals(bookingStart, closedBooking.getStart());
		assertEquals(bookingEnd, closedBooking.getEnd());
		assertTrue(resource.getAssignments().contains(closedBooking));
		assertFalse(closedProject.isDirty());
		assertEquals(closedRevision, closedProject.getMutationState().revision());
		resource.setMaximumUnits(0D);
		var all = service.preview(liveProject, List.of(resource), wholeTaskOptions());
		assertEquals(Set.of(closedTask,liveTask,secondLiveTask),all.unresolved().stream()
			.map(ResourceLevelingService.Conflict::task).collect(Collectors.toSet()));
		assertFalse(all.hasChanges());
		var mine = service.previewSelectedTasks(liveProject,List.of(resource),wholeTaskOptions(),List.of(liveTask));
		assertEquals(List.of(new ResourceLevelingService.Conflict(resource,liveTask,
			ResourceLevelingService.ConflictReason.NO_LATER_CAPACITY)),mine.unresolved());
		assertFalse(mine.hasChanges());
		assertEquals(bookingStart, closedBooking.getStart());
		assertEquals(bookingEnd, closedBooking.getEnd());
		assertFalse(closedProject.isDirty());
		assertEquals(closedRevision, closedProject.getMutationState().revision());
	}

	@Test
	void manuallyScheduledAssignmentsRemainCapacityAndMoveOnlyWhenOptedIn() {
		// Microsoft exposes a separate “Level manually scheduled tasks” option.
		// Task-mode guidance says manual dates otherwise remain fixed. This is a
		// document-derived compatibility rule, not a measurement against MSP.
		// https://support.microsoft.com/en-us/project/resource-leveling-dialog-box
		// https://support.microsoft.com/en-us/project/task-mode-task-field
		Fixture fixture = fixture();
		NormalTask manualFirst = task(fixture.project, "Manual first", 1L);
		NormalTask manualSecond = task(fixture.project, "Manual second", 1L);
		manualFirst.setManuallyScheduled(true);
		manualSecond.setManuallyScheduled(false);
		manualFirst.setPriority(100);
		manualSecond.setPriority(900);
		AssignmentService.getInstance().newAssignment(manualFirst, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(manualSecond, fixture.resource, 1D, 0L, this);
		ResourceLevelingService service = new ResourceLevelingService();

		ResourceLevelingService.Plan excluded = service.preview(fixture.project, List.of(fixture.resource),
			wholeTaskOptions());
		assertEquals(List.of(manualSecond), excluded.changes().stream()
			.map(ResourceLevelingService.Change::task).toList(),
			"manual assignments count as fixed load and constrain otherwise movable work, regardless of priority");
		assertTrue(excluded.unresolved().isEmpty(), "fixed manual work is not a movable-task failure");
		assertEquals(0L, manualFirst.getLevelingDelay());
		assertEquals(0L, manualSecond.getLevelingDelay());

		manualSecond.setManuallyScheduled(true);
		var options = new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD,
			false, true, Long.MIN_VALUE, Long.MAX_VALUE, false,
			ResourceLevelingService.Sensitivity.DAY, false, true);
		ResourceLevelingService.Plan included = service.previewSelectedTasks(fixture.project,
			List.of(fixture.resource), options, List.of(manualSecond));
		assertEquals(List.of(manualSecond), included.changes().stream()
			.map(ResourceLevelingService.Change::task).toList(),
			"selected scope may move its manual target while the unselected manual task stays fixed");
		long originalStart = manualSecond.getStart();
		long expectedStart = included.changes().getFirst().projectedStart();
		var undo = fixture.project.getUndoController();
		undo.getEditSupport().beginUpdate();
		try {
			included.apply(undo.getEditSupport());
		} finally {
			undo.getEditSupport().endUpdate();
		}
		assertTrue(manualSecond.getLevelingDelay() > 0L);
		assertEquals(expectedStart, manualSecond.getStart(), "opt-in must apply the projected start to the manual task");
		undo.undo();
		assertEquals(0L, manualSecond.getLevelingDelay());
		assertEquals(originalStart, manualSecond.getStart());
		undo.redo();
		assertTrue(manualSecond.getLevelingDelay() > 0L);
		assertEquals(expectedStart, manualSecond.getStart());
		new ResourceLevelingService().clear(fixture.project, List.of(manualSecond), undo.getEditSupport());
		assertEquals(originalStart, manualSecond.getStart(), "Clear restores dates generated by opt-in leveling");
		undo.undo();
		assertEquals(expectedStart, manualSecond.getStart(), "Undo Clear restores the leveled manual dates");
		undo.redo();
		assertEquals(originalStart, manualSecond.getStart());
	}

	@Test
	void clearPreservesManualDateEditsMadeAfterOptInLeveling() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First", 1L);
		NormalTask manual = task(fixture.project, "Manual", 1L);
		manual.setManuallyScheduled(true);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(manual, fixture.resource, 1D, 0L, this);
		var options = new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD,
			false, true, Long.MIN_VALUE, Long.MAX_VALUE, false,
			ResourceLevelingService.Sensitivity.DAY, false, true);
		ResourceLevelingService service = new ResourceLevelingService();
		service.preview(fixture.project, List.of(fixture.resource), options).apply();
		long editedStart = manual.getManualStart() + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		manual.setManualDates(editedStart, manual.getManualFinish() + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR);

		service.clear(fixture.project, List.of(manual), null);

		assertEquals(editedStart, manual.getStart(), "Clear must not overwrite a later manual edit");
		assertEquals(0L, com.microproject.datatype.Duration.millis(manual.getLevelingDelay()));
	}

	@Test
	void clearAfterSwitchingLeveledTaskToAutomaticOnlyDropsProvenance() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First", 1L);
		NormalTask manual = task(fixture.project, "Manual", 1L);
		manual.setManuallyScheduled(true);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(manual, fixture.resource, 1D, 0L, this);
		var options = new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD,
			false, true, Long.MIN_VALUE, Long.MAX_VALUE, false,
			ResourceLevelingService.Sensitivity.DAY, false, true);
		ResourceLevelingService service = new ResourceLevelingService();
		service.preview(fixture.project, List.of(fixture.resource), options).apply();
		long leveledManualStart = manual.getManualStart();
		assertTrue(manual.getLevelingManualDateState() != null);
		manual.setManuallyScheduled(false);
		long automaticManualStart = manual.getManualStart();

		service.clear(fixture.project);

		assertEquals(automaticManualStart, manual.getManualStart(), "Clear must leave inactive manual date provenance alone after switching mode");
		assertEquals(leveledManualStart, automaticManualStart, "switching mode must keep captured manual dates without changing them");
		assertEquals(0L, com.microproject.datatype.Duration.millis(manual.getLevelingDelay()));
		assertEquals(null, manual.getLevelingManualDateState());
	}

	@Test
	void stateOnlyClearRestoresManualDatesAndUndoRestoresProvenance() {
		Fixture fixture = fixture();
		NormalTask manual = task(fixture.project, "Manual", 1L);
		manual.setManuallyScheduled(true);
		long originalStart = manual.getManualStart();
		long originalFinish = manual.getManualFinish();
		long shift = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		manual.setManualDates(originalStart + shift, originalFinish + shift);
		manual.setLevelingManualDateState(new Task.LevelingManualDateState(originalStart, originalFinish,
			originalStart + shift, originalFinish + shift));
		var undo = fixture.project.getUndoController();
		undo.clear();

		assertEquals(List.of(manual), new ResourceLevelingService().clear(fixture.project, List.of(manual), undo.getEditSupport()));
		assertEquals(originalStart, manual.getManualStart());
		assertEquals(null, manual.getLevelingManualDateState());
		undo.undo();
		assertEquals(originalStart + shift, manual.getManualStart());
		assertTrue(manual.getLevelingManualDateState() != null);
		undo.redo();
		assertEquals(originalStart, manual.getManualStart());
		assertEquals(null, manual.getLevelingManualDateState());
	}

	@Test
	void manualTaskOptInDoesNotOverridePriorityOrActualProgressProtections() {
		Fixture fixture = fixture();
		NormalTask blocker = task(fixture.project, "Fixed blocker", 1L);
		NormalTask protectedTask = task(fixture.project, "Priority protected", 1L);
		NormalTask inProgress = task(fixture.project, "In progress", 1L);
		protectedTask.setManuallyScheduled(true);
		protectedTask.setPriority(1000);
		inProgress.setManuallyScheduled(true);
		inProgress.setPercentComplete(0.5D);
		AssignmentService.getInstance().newAssignment(blocker, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(protectedTask, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(inProgress, fixture.resource, 1D, 0L, this);
		var options = new ResourceLevelingService.Options(ResourceLevelingService.Order.ID_ONLY,
			false, true, Long.MIN_VALUE, Long.MAX_VALUE, false,
			ResourceLevelingService.Sensitivity.DAY, false, true);

		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(fixture.project,
			List.of(fixture.resource), options);
		assertTrue(plan.changes().isEmpty());
		assertTrue(plan.unresolved().stream().anyMatch(value -> value.reason() == ResourceLevelingService.ConflictReason.PRIORITY_1000));
		assertTrue(plan.unresolved().stream().anyMatch(value -> value.reason() == ResourceLevelingService.ConflictReason.IN_PROGRESS));
	}

	/**
	 * Issue #1902: Microsoft Project leveling never delays tasks with a Must Start On or Must Finish On
	 * constraint, As Late As Possible tasks in a project scheduled from the start, or As Soon As Possible
	 * tasks in a project scheduled from the finish. Source:
	 * https://support.microsoft.com/en-us/office/resource-leveling-dialog-box-8b8f7b28-0d6b-4c24-a7d6-ae1d6ef4a4c4
	 * The fixed task keeps its dates and the other overlapping task is delayed instead.
	 */
	@ParameterizedTest(name = "{0} forward={1}")
	@CsvSource({ "MSO, true, ASAP", "MFO, true, ASAP", "ALAP, true, ASAP", "ASAP, false, ALAP" })
	void levelingDoesNotDelayTasksWhoseConstraintFixesTheirDates(ConstraintType.Kind fixedKind, boolean forward,
			ConstraintType.Kind movableKind) {
		Fixture fixture = fixture();
		fixture.project.setForward(forward);
		NormalTask movable = task(fixture.project, "Movable", 1L);
		NormalTask fixed = task(fixture.project, "Fixed by constraint", 1L);
		AssignmentService.getInstance().newAssignment(movable, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(fixed, fixture.resource, 1D, 0L, this);
		// Constraints are set without an update event so both tasks keep overlapping dates.
		long start = fixture.project.getStart();
		movable.setScheduleConstraint(movableKind, 0L);
		fixed.setScheduleConstraint(fixedKind, fixedKind == ConstraintType.Kind.MFO
			? start + CalendarOption.getInstance().getMillisPerDay() : start);
		movable.getCurrentSchedule().setStart(start);
		fixed.getCurrentSchedule().setStart(start);
		assertEquals(movable.getStart(), fixed.getStart(), "fixture tasks must overlap");
		var options = new ResourceLevelingService.Options(ResourceLevelingService.Order.ID_ONLY, false, true,
			Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, false, false);

		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(fixture.project,
			List.of(fixture.resource), options);

		assertTrue(plan.changes().stream().noneMatch(change -> change.task() == fixed),
			fixedKind + " must not receive a leveling delay: " + plan.changes());
		assertTrue(plan.changes().stream().anyMatch(change -> change.task() == movable
			&& change.addedDelayMillis() > 0L), "the movable task is delayed instead: " + plan.changes());
	}

	@Test
	void applyRejectsStaleResourceAndAssignmentInputsBeforeMutation() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First", 1L);
		NormalTask second = task(fixture.project, "Second", 1L);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		Assignment secondAssignment = AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		ResourceLevelingService.Plan staleAssignment = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), wholeTaskOptions());
		secondAssignment.forceUnits(0.5D);
		assertThrows(IllegalStateException.class, staleAssignment::apply,
			"assignment edits after preview must invalidate its capacity calculation");
		assertEquals(0L, second.getLevelingDelay());

		ResourceLevelingService.Plan staleCapacity = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), wholeTaskOptions());
		fixture.resource.setMaximumUnits(0.5D);
		assertThrows(IllegalStateException.class, staleCapacity::apply,
			"resource unit changes after preview must invalidate its capacity calculation");
		assertEquals(0L, second.getLevelingDelay());
	}

	@Test
	void applyRejectsChangesToEffectiveCalendarRulesEvenWhenCalendarIdentityIsUnchanged() {
		Fixture fixture = fixture();
		var calendar = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
		fixture.resource.setWorkCalendar(calendar);
		NormalTask first = task(fixture.project, "First", 1L);
		NormalTask second = task(fixture.project, "Second", 1L);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		ResourceLevelingService.Plan stale = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), wholeTaskOptions());
		assertTrue(stale.hasChanges());
		var workingMonday = calendar.getConcreteInstance().getWeekDay(1).clone();
		calendar.setWeekDay(0, workingMonday);
		calendar.invalidate();
		assertThrows(IllegalStateException.class, stale::apply);
		assertEquals(0L, second.getLevelingDelay());
	}

	@Test
	void applyRejectsAddedCalendarExceptionOutsideCurrentTaskDates() {
		Fixture fixture = fixture();
		var calendar = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
		fixture.resource.setWorkCalendar(calendar);
		NormalTask first = task(fixture.project, "First", 1L);
		NormalTask second = task(fixture.project, "Second", 1L);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		ResourceLevelingService.Plan stale = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), wholeTaskOptions());
		long later = second.getEnd() + 30L * com.microproject.model.calendar.WorkCalendar.MILLIS_IN_DAY;
		calendar.addOrReplaceException(new com.microproject.model.calendar.WorkDay(later, later, "Later exception"));
		assertThrows(IllegalStateException.class, stale::apply);
		assertEquals(0L, second.getLevelingDelay());
	}

	@Test
	void emptyPlanStillRejectsChangedCalendarRules() {
		Fixture fixture = fixture();
		var calendar = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
		fixture.resource.setWorkCalendar(calendar);
		NormalTask task = task(fixture.project, "Only task", 1L);
		AssignmentService.getInstance().newAssignment(task, fixture.resource, 1D, 0L, this);
		ResourceLevelingService.Plan stale = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), wholeTaskOptions());
		assertFalse(stale.hasChanges());
		var workingMonday = calendar.getConcreteInstance().getWeekDay(1).clone();
		calendar.setWeekDay(0, workingMonday);
		calendar.invalidate();
		assertThrows(IllegalStateException.class, stale::apply);
		assertEquals(0L, task.getLevelingDelay());
	}

	@Test
	void applyRejectsStaleTaskScheduleRevisionBeforeMutation() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First", 1L);
		NormalTask second = task(fixture.project, "Second", 1L);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		ResourceLevelingService.Plan stale = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), wholeTaskOptions());
		second.setPriority(900);

		assertThrows(IllegalStateException.class, stale::apply,
			"project scheduling edits after preview must invalidate its task ordering");
		assertEquals(0L, second.getLevelingDelay());
	}

	@Test
	void levelingSensitivityComparesWorkWithinTheSelectedCalendarPeriod() {
		assertEquals(ResourceLevelingService.Sensitivity.DAY, ResourceLevelingService.Options.defaults().sensitivity(),
			"day basis is the product default while Microsoft support pages conflict on the default");
		Fixture fixture = fixture();
		List<NormalTask> tasks = new java.util.ArrayList<>();
		for (int index = 0; index < 6; index++) {
			NormalTask task = task(fixture.project, "Task " + index, 1L);
			tasks.add(task);
			AssignmentService.getInstance().newAssignment(task, fixture.resource, 1D, 0L, this);
		}
		ResourceLevelingService service = new ResourceLevelingService();
		long workday = CalendarOption.getInstance().getMillisPerDay();
		// The current Resource Leveling dialog documentation lists Minute, Hour,
		// Day, Week, and Month. The support page and the separate distribution
		// guidance disagree on the default (Month vs Day), so Day is our explicit
		// product default, not an MSP-parity claim.
		// https://support.microsoft.com/en-us/project/resource-leveling-dialog-box
		// https://support.microsoft.com/en-us/project/distribute-project-work-evenly-level-resource-assignments
		ResourceLevelingService.Plan daily = previewAt(service, fixture, ResourceLevelingService.Sensitivity.DAY);
		ResourceLevelingService.Plan weekly = previewAt(service, fixture, ResourceLevelingService.Sensitivity.WEEK);
		ResourceLevelingService.Plan monthly = previewAt(service, fixture, ResourceLevelingService.Sensitivity.MONTH);
		ResourceLevelingService.Plan hourly = previewAt(service, fixture, ResourceLevelingService.Sensitivity.HOUR);
		ResourceLevelingService.Plan minutely = previewAt(service, fixture, ResourceLevelingService.Sensitivity.MINUTE);

		assertTrue(workday > 0L);
		Set<NormalTask> expectedDelayed = Set.copyOf(tasks.subList(1, tasks.size()));
		assertEquals(expectedDelayed, daily.changes().stream().map(ResourceLevelingService.Change::task).collect(Collectors.toSet()));
		assertTrue(daily.changes().stream().allMatch(change -> change.addedDelayMillis() >= workday));
		assertEquals(Set.of(tasks.getLast()), weekly.changes().stream().map(ResourceLevelingService.Change::task).collect(Collectors.toSet()),
			"48 hours exceed normal 40-hour weekly availability");
		assertTrue(monthly.changes().isEmpty(), "48 hours fit within monthly availability");
		assertEquals(expectedDelayed, hourly.changes().stream().map(ResourceLevelingService.Change::task).collect(Collectors.toSet()));
		assertEquals(expectedDelayed, minutely.changes().stream().map(ResourceLevelingService.Change::task).collect(Collectors.toSet()));
	}

	@Test
	void minuteAndHourUseTheirOwnWorkBucketsWhileDayAggregationFits() {
		Fixture fixture = fixture();
		long oneHour = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		long overlapStart = fixture.project.getEffectiveWorkCalendar().add(fixture.project.getStart(), oneHour, false);
		NormalTask first = task(fixture.project, "Short first", 1L);
		NormalTask second = task(fixture.project, "Short second", 1L);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		first.setStart(overlapStart);
		second.setStart(overlapStart);
		first.setDuration(oneHour);
		second.setDuration(oneHour);
		ResourceLevelingService service = new ResourceLevelingService();

		assertEquals(oneHour, first.getEffectiveWorkCalendar().compare(first.getEnd(), first.getStart(), false),
			"the independent fixture must contain one work-hour per assignment");
		assertTrue(previewAt(service, fixture, ResourceLevelingService.Sensitivity.DAY).changes().isEmpty(),
			"two hours fit the resource's daily capacity");
		for (ResourceLevelingService.Sensitivity sensitivity : List.of(
			ResourceLevelingService.Sensitivity.MINUTE, ResourceLevelingService.Sensitivity.HOUR)) {
			ResourceLevelingService.Plan plan = previewAt(service, fixture, sensitivity);
			assertEquals(List.of(second), plan.changes().stream()
				.map(ResourceLevelingService.Change::task).toList(), sensitivity + " buckets expose the overlapping work");
		}
	}

	@ParameterizedTest
	@CsvSource({ "1.0", "0.0" })
	void datedLevelingUsesFutureRowEvenWhenCapacityTodayIsZero(double todayUnits) throws Exception {
		Fixture fixture = fixture();
		DatedPeriodBookings bookings = datedPeriodBookings(fixture, todayUnits);
		ResourceLevelingService service = new ResourceLevelingService();
		assertEquals(todayUnits, fixture.resource.getMaximumUnits());
		ResourceLevelingService.Plan day = previewAt(service, fixture, ResourceLevelingService.Sensitivity.DAY);
		assertEquals(List.of(), day.changes(), "integrated day capacity is 5h, covering 1.5h of assigned work");
		assertTrue(day.unresolved().isEmpty());
		ResourceLevelingService.Plan hour = previewAt(service, fixture, ResourceLevelingService.Sensitivity.HOUR);
		assertEquals(List.of(bookings.second().getTask()),
			hour.changes().stream().map(ResourceLevelingService.Change::task).toList(),
			"before the cutover 60% fits 100%, but the second hour exceeds 50%");
		assertTrue(hour.unresolved().isEmpty());
		long original = bookings.second().getStart();
		assertEquals(bookings.morning() + 3L * bookings.hour(), hour.changes().getFirst().projectedStart());
		var undo = fixture.project.getUndoController();
		undo.clear();
		hour.apply(undo.getEditSupport());
		assertEquals(bookings.morning() + 3L * bookings.hour(), bookings.second().getStart());
		assertEquals(original, bookings.first().getStart());
		undo.undo();
		assertEquals(original, bookings.second().getStart());
		assertFalse(undo.canUndo(), "applying the preview still represents a single edit");
		undo.redo();
		assertEquals(bookings.morning() + 3L * bookings.hour(), bookings.second().getStart());
	}

	@Test
	void overlappingLegacyAvailabilityUsesLatestCoveringRowWithoutSummingIt() throws Exception {
		Fixture fixture = fixture();
		DatedPeriodBookings bookings = datedPeriodBookings(fixture, 1D);
		bookings.before().setEnd(bookings.morning() + 3L * bookings.hour());
		ResourceLevelingService.Plan hour = previewAt(new ResourceLevelingService(), fixture, ResourceLevelingService.Sensitivity.HOUR);
		assertEquals(List.of(bookings.second().getTask()),
			hour.changes().stream().map(ResourceLevelingService.Change::task).toList(),
			"the 50% covering row overrides the earlier 100% row, not 150% combined capacity");
		assertTrue(hour.unresolved().isEmpty());
		assertEquals(bookings.morning() + bookings.hour(), bookings.second().getStart(),
			"preview must not mutate the original schedule");
	}

	@Test
	void finiteAvailabilityGapCannotBorrowExpiredCapacity() throws Exception {
		Fixture fixture = fixture();
		DatedPeriodBookings bookings = datedPeriodBookings(fixture, 1D);
		bookings.after().setEnd(bookings.morning() + 2L * bookings.hour());
		ResourceLevelingService.Plan hour = previewAt(new ResourceLevelingService(), fixture, ResourceLevelingService.Sensitivity.HOUR);
		assertTrue(hour.changes().isEmpty());
		assertTrue(hour.unresolved().stream().anyMatch(conflict -> conflict.task() == bookings.first().getTask()),
			"even one spanning booking is infeasible in the explicitly uncovered hour");
	}

	@Test
	void emptyLegacyAvailabilityUsesScalarAndInvalidatesPreviewWhenItChanges() throws Exception {
		Fixture fixture = fixture();
		DatedPeriodBookings bookings = datedPeriodBookings(fixture, 1D);
		fixture.resource.getGlobalResource().setMaximumUnits(0.50D);
		fixture.resource.getAvailabilityTable().getValueObjects().clear();
		ResourceLevelingService.Plan hour = previewAt(new ResourceLevelingService(), fixture, ResourceLevelingService.Sensitivity.HOUR);
		assertEquals(List.of(bookings.second().getTask()),
			hour.changes().stream().map(ResourceLevelingService.Change::task).toList());
		assertTrue(hour.unresolved().isEmpty());
		long original = bookings.second().getStart();
		fixture.resource.getGlobalResource().setMaximumUnits(0.40D);
		assertThrows(IllegalStateException.class, hour::apply);
		assertEquals(original, bookings.second().getStart(), "a stale preview must not partially apply");
	}

	private DatedPeriodBookings datedPeriodBookings(Fixture fixture, double todayUnits) throws Exception {
		long hour = 3_600_000L;
		// Pick a Monday safely after the wall-clock row regardless of the JVM's locale/timezone.
		long morning = java.time.LocalDate.now(java.time.Clock.systemUTC()).plusWeeks(2)
			.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY))
			.atTime(8, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli();
		Project project = fixture.project;
		project.setStart(morning);
		project.setStartConstraint(morning);
		fixture.resource.setMaximumUnits(todayUnits);
		var table = fixture.resource.getAvailabilityTable();
		Availability before = (Availability) table.newValueObject(morning);
		before.setMaximumUnits(1D);
		Availability after = (Availability) table.newValueObject(morning + 2L * hour);
		after.setMaximumUnits(0.50D);
		Assignment first = datedLevelingBooking(fixture, "First", morning + hour, 2L * hour);
		Assignment control = datedLevelingBooking(fixture, "Earlier control", morning, hour);
		Assignment second = datedLevelingBooking(fixture, "Second", morning + hour, 2L * hour);
		project.recalculate();
		assertEquals(List.of(morning + hour, morning, morning + hour),
			List.of(first, control, second).stream().map(Assignment::getStart).toList());
		assertEquals(List.of(morning + 3L * hour, morning + hour, morning + 3L * hour),
			List.of(first, control, second).stream().map(Assignment::getEnd).toList());
		return new DatedPeriodBookings(morning, hour, before, after, first, second);
	}

	private Assignment datedLevelingBooking(Fixture fixture, String name, long start, long duration) {
		NormalTask task = fixture.project.createScriptedTask();
		task.setName(name);
		task.setDuration(duration);
		new TeamPlannerService().reschedule(task, start, this);
		Assignment result = AssignmentService.getInstance().newAssignment(task, fixture.resource, 0.30D, 0L, this);
		result.adjustRemainingDuration(duration, false);
		return result;
	}

	private record DatedPeriodBookings(long morning, long hour, Availability before, Availability after,
		Assignment first, Assignment second) { }

	@Test
	void sensitivityBucketsUseUtcAndConfiguredWeekStartBoundaries() {
		java.util.GregorianCalendar timestamp = com.microproject.util.DateTime.calendarInstance();
		timestamp.clear();
		timestamp.set(2026, java.util.Calendar.APRIL, 8, 13, 47, 32);
		long value = timestamp.getTimeInMillis();
		assertEquals(0, timestamp.getTimeZone().getOffset(value), "project buckets use the shared UTC calendar basis");
		java.util.GregorianCalendar minute = com.microproject.util.DateTime.calendarInstance();
		minute.setTimeInMillis(ResourceLevelingService.periodStart(value, ResourceLevelingService.Sensitivity.MINUTE));
		assertEquals(13, minute.get(java.util.Calendar.HOUR_OF_DAY));
		assertEquals(47, minute.get(java.util.Calendar.MINUTE));
		assertEquals(0, minute.get(java.util.Calendar.SECOND));
		java.util.GregorianCalendar hour = com.microproject.util.DateTime.calendarInstance();
		hour.setTimeInMillis(ResourceLevelingService.periodStart(value, ResourceLevelingService.Sensitivity.HOUR));
		assertEquals(13, hour.get(java.util.Calendar.HOUR_OF_DAY));
		assertEquals(0, hour.get(java.util.Calendar.MINUTE));

		CalendarOption option = CalendarOption.getInstance();
		int previousWeekStart = option.getWeekStartsOn();
		try {
			option.setWeekStartsOn(java.util.Calendar.MONDAY);
			java.util.GregorianCalendar week = com.microproject.util.DateTime.calendarInstance();
			week.setTimeInMillis(ResourceLevelingService.periodStart(value, ResourceLevelingService.Sensitivity.WEEK));
			assertEquals(java.util.Calendar.MONDAY, week.get(java.util.Calendar.DAY_OF_WEEK));
			assertEquals(0, week.get(java.util.Calendar.HOUR_OF_DAY));
			option.setWeekStartsOn(java.util.Calendar.SUNDAY);
			week.setTimeInMillis(ResourceLevelingService.periodStart(value, ResourceLevelingService.Sensitivity.WEEK,
				java.util.Calendar.MONDAY));
			assertEquals(java.util.Calendar.MONDAY, week.get(java.util.Calendar.DAY_OF_WEEK));
			week.setTimeInMillis(ResourceLevelingService.periodStart(value, ResourceLevelingService.Sensitivity.WEEK));
			assertEquals(java.util.Calendar.SUNDAY, week.get(java.util.Calendar.DAY_OF_WEEK));
			assertEquals(0, week.get(java.util.Calendar.HOUR_OF_DAY));
		} finally {
			option.setWeekStartsOn(previousWeekStart);
		}
	}

	@Test
	void hourlySensitivityUsesTimephasedContourWorkInsteadOfConstantAssignmentUnits() {
		Fixture fixture = fixture();
		long hour = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		fixture.resource.setMaximumUnits(0.75D);
		NormalTask contoured = task(fixture.project, "Back-loaded", 1L);
		NormalTask candidate = task(fixture.project, "Early hour", 1L);
		Assignment firstAssignment = AssignmentService.getInstance().newAssignment(contoured, fixture.resource, 0.5D, 0L, this);
		AssignmentService.getInstance().newAssignment(candidate, fixture.resource, 0.5D, 0L, this);
		contoured.setDuration(10L * hour);
		candidate.setDuration(hour);
		firstAssignment.setWorkContourTypeKind(ContourTypes.Kind.BACK_LOADED);
		long start = firstAssignment.getStart();
		long firstHourWork = firstAssignment.work(start, start + hour);
		assertTrue(firstHourWork > 0L && firstHourWork < hour / 4L,
			"fixture must independently prove the back-loaded contour has low first-hour work");

		ResourceLevelingService.Plan plan = previewAt(new ResourceLevelingService(), fixture,
			ResourceLevelingService.Sensitivity.HOUR);
		assertTrue(plan.changes().isEmpty(), () -> plan.changes() + " / " + plan.unresolved() +
			"0.05 + 0.5 units of first-hour work fit 0.75 availability; constant units would falsely level it");
	}

	@Test
	void hourlySensitivityDoesNotCountAssignmentWorkInsideTaskOwnedSplitGaps() {
		Fixture fixture = fixture();
		long hour = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		NormalTask first = task(fixture.project, "Task with manual gap", 1L);
		NormalTask second = task(fixture.project, "Gap occupant", 1L);
		Assignment firstAssignment = AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		first.setDuration(8L * hour);
		long gapStart = first.getEffectiveWorkCalendar().add(first.getStart(), hour, false);
		long gapEnd = first.getEffectiveWorkCalendar().add(gapStart, hour, false);
		assertTrue(ScheduleService.getInstance().split(this, first, gapStart, gapEnd, null));
		assertEquals(0L, firstAssignment.work(gapStart, gapEnd),
			"no work of the assignment is shown in the gap of its task");
		second.setStart(gapStart);
		Assignment secondAssignment = AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		second.setDuration(hour);

		ResourceLevelingService.Plan plan = previewAt(new ResourceLevelingService(), fixture,
			ResourceLevelingService.Sensitivity.HOUR);
		assertTrue(plan.changes().isEmpty(), () -> plan.changes() + " / " + plan.unresolved() + " an empty task gap must not consume resource capacity");
	}

	@Test
	void shiftedCandidateRetainsItsContourAtTheNewScheduledStart() {
		Fixture fixture = fixture();
		long hour = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		fixture.resource.setMaximumUnits(0.5D);
		NormalTask blocker = task(fixture.project, "Earlier assignment", 1L);
		NormalTask candidateTask = task(fixture.project, "Shifted back-loaded", 1L);
		AssignmentService.getInstance().newAssignment(blocker, fixture.resource, 0.5D, 0L, this);
		Assignment candidate = AssignmentService.getInstance().newAssignment(candidateTask, fixture.resource, 0.5D, 0L, this);
		blocker.setDuration(hour);
		candidateTask.setDuration(10L * hour);
		candidate.setWorkContourTypeKind(ContourTypes.Kind.BACK_LOADED);
		long originalStart = candidate.getStart();
		long firstHourWork = candidate.work(originalStart, originalStart + hour);
		assertTrue(firstHourWork > 0L && firstHourWork < hour / 4L);

		ResourceLevelingService.Plan plan = previewAt(new ResourceLevelingService(), fixture,
			ResourceLevelingService.Sensitivity.HOUR);
		assertEquals(1, plan.changes().size(), () -> plan.changes() + " / " + plan.unresolved());
		assertEquals(hour, plan.changes().getFirst().newDelay());
		assertTrue(plan.unresolved().isEmpty(), () -> plan.unresolved().toString());
	}

	@Test
	void singleAssignmentTaskDelayMovesTheTaskWithItsAssignment() {
		// Issue #2352: assignment starts are derived from the task start, so the delay shared by every
		// assignment is stored on the task. The task then starts with its only assignment and keeps its duration.
		Fixture fixture = fixture();
		NormalTask anchor = task(fixture.project, "Anchor", 1L);
		NormalTask target = task(fixture.project, "Target", 1L);
		anchor.setPriority(900);
		AssignmentService.getInstance().newAssignment(anchor, fixture.resource, 1D, 0L, this);
		Assignment assignment = AssignmentService.getInstance().newAssignment(target, fixture.resource, 1D, 0L, this);
		long assignmentStart = assignment.getStart();
		long duration = target.getDuration();
		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(fixture.project,
			List.of(fixture.resource), ResourceLevelingService.Options.defaults());
		assertEquals(1, plan.changes().size(), "the shared assignment delay is planned on the task");
		assertTrue(plan.hasChanges());
		plan.apply();
		assertTrue(com.microproject.datatype.Duration.millis(target.getLevelingDelay()) > 0L);
		assertEquals(0L, com.microproject.datatype.Duration.millis(assignment.getLevelingDelay()));
		assertTrue(assignment.getStart() > assignmentStart, "the leveled assignment must start later");
		assertTaskMatchesAssignments(target);
		assertEquals(duration, target.getDuration(), "a one-assignment task keeps its duration");
	}

	@Test
	void assignmentLevelingKeepsTaskDatesConsistentAndClearRestoresThem() throws Exception {
		// Issue #2352 example: Design 5d -> Build 4d and Testing 3d on the same resource -> Release.
		Fixture fixture = fixture();
		NormalTask design = task(fixture.project, "Design", 5L);
		NormalTask build = task(fixture.project, "Build", 4L);
		NormalTask testing = task(fixture.project, "Testing", 3L);
		NormalTask release = task(fixture.project, "Release", 1L);
		DependencyService.getInstance().newDependency(design, build, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(design, testing, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(build, release, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(testing, release, DependencyType.FS, 0L, this);
		AssignmentService.getInstance().newAssignment(build, fixture.resource, 1D, 0L, this);
		Assignment testingAssignment = AssignmentService.getInstance().newAssignment(testing, fixture.resource, 1D, 0L, this);
		long[] before = dates(build, testing, release);

		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(fixture.project,
			List.of(fixture.resource), ResourceLevelingService.Options.defaults());
		plan.apply();

		long day = CalendarOption.getInstance().getMillisPerDay();
		assertEquals(testing.getEffectiveWorkCalendar().add(build.getEnd(), 0L, false), testing.getStart(),
			"Testing starts when Build releases the resource");
		assertEquals(testingAssignment.getStart(), testing.getStart());
		assertEquals(3L * day, testing.getDuration(), "Testing keeps its 3-day duration");
		assertTaskMatchesAssignments(build);
		assertTaskMatchesAssignments(testing);
		assertTrue(release.getStart() >= testing.getEnd(), "the successor follows the leveled finish");

		new ResourceLevelingService().clear(fixture.project);
		assertArrayEquals(before, dates(build, testing, release), "clear restores start, finish and duration");
		assertEquals(0L, com.microproject.datatype.Duration.millis(testing.getLevelingDelay()));
		assertEquals(0L, com.microproject.datatype.Duration.millis(testingAssignment.getLevelingDelay()));
	}

	@Test
	void multiAssignmentTaskStartsWithItsEarliestLeveledAssignment() {
		Fixture fixture = fixture();
		ResourceImpl second = fixture.project.getResourcePool().newResourceInstance();
		second.setName("Engineer2");
		NormalTask blockerOne = task(fixture.project, "Blocker1", 1L);
		NormalTask blockerTwo = task(fixture.project, "Blocker2", 2L);
		NormalTask target = task(fixture.project, "Target", 3L);
		blockerOne.setPriority(900);
		blockerTwo.setPriority(900);
		AssignmentService.getInstance().newAssignment(blockerOne, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(blockerTwo, second, 1D, 0L, this);
		Assignment first = AssignmentService.getInstance().newAssignment(target, fixture.resource, 1D, 0L, this);
		Assignment later = AssignmentService.getInstance().newAssignment(target, second, 1D, 0L, this);
		long[] before = dates(target);

		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(fixture.project,
			List.of(fixture.resource, second), ResourceLevelingService.Options.defaults());
		plan.apply();

		assertTrue(first.getStart() < later.getStart(), "the two assignments are delayed by different amounts");
		assertTrue(com.microproject.datatype.Duration.millis(later.getLevelingDelay()) > 0L,
			"the assignment-specific remainder stays on the assignment");
		assertTaskMatchesAssignments(target);

		plan.revert();
		assertArrayEquals(before, dates(target), "undo restores the task dates");
		new ResourceLevelingService().preview(fixture.project, List.of(fixture.resource, second),
			ResourceLevelingService.Options.defaults()).apply();
		assertTaskMatchesAssignments(target);
		new ResourceLevelingService().clear(fixture.project);
		assertArrayEquals(before, dates(target), "clear restores the task dates");
	}

	private static void assertTaskMatchesAssignments(NormalTask task) {
		long start = Long.MAX_VALUE;
		long end = Long.MIN_VALUE;
		for (Object value : task.getAssignments()) {
			Assignment assignment = (Assignment) value;
			start = Math.min(start, assignment.getStart());
			end = Math.max(end, assignment.getEnd());
		}
		assertEquals(start, task.getStart(), task.getName() + " starts with its earliest assignment");
		assertEquals(end, task.getEnd(), task.getName() + " finishes with its latest assignment");
		assertEquals(task.getEffectiveWorkCalendar().compare(task.getEnd(), task.getStart(), false),
			com.microproject.datatype.Duration.millis(task.getDuration()),
			task.getName() + " duration is the working time from start to finish");
	}

	private static long[] dates(NormalTask... tasks) {
		long[] result = new long[tasks.length * 3];
		for (int index = 0; index < tasks.length; index++) {
			result[index * 3] = tasks[index].getStart();
			result[index * 3 + 1] = tasks[index].getEnd();
			result[index * 3 + 2] = com.microproject.datatype.Duration.millis(tasks[index].getDuration());
		}
		return result;
	}

	@Test
	void minuteSensitivityBoundsLongRangeBeforeBuildingPeriodBuckets() {
		long minute = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_MINUTE;
		assertTrue(ResourceLevelingService.exceedsBucketLimit(0L, 100_001L * minute,
			ResourceLevelingService.Sensitivity.MINUTE));
		assertFalse(ResourceLevelingService.exceedsBucketLimit(0L, 100_000L * minute,
			ResourceLevelingService.Sensitivity.MINUTE));
	}

	@Test
	void candidateWhoseOwnLoadExceedsCapacityDoesNotTreatLongMaxAsADate() {
		Fixture fixture = fixture();
		long hour = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		fixture.resource.setMaximumUnits(0.25D);
		NormalTask task = task(fixture.project, "Cannot fit", 1L);
		AssignmentService.getInstance().newAssignment(task, fixture.resource, 0.5D, 0L, this);
		task.setDuration(hour);

		ResourceLevelingService.Plan plan = previewAt(new ResourceLevelingService(), fixture,
			ResourceLevelingService.Sensitivity.HOUR);
		assertTrue(plan.changes().isEmpty());
		assertTrue(plan.unresolved().stream().anyMatch(conflict ->
			conflict.reason() == ResourceLevelingService.ConflictReason.NO_LATER_CAPACITY), () -> plan.unresolved().toString());
	}

	private ResourceLevelingService.Plan previewAt(ResourceLevelingService service, Fixture fixture,
		ResourceLevelingService.Sensitivity sensitivity) {
		return service.preview(fixture.project, List.of(fixture.resource), new ResourceLevelingService.Options(
			ResourceLevelingService.Order.ID_ONLY, false, true, Long.MIN_VALUE, Long.MAX_VALUE, false,
			sensitivity, false, false));
	}

	@Test
	void proposedResourcesAreExcludedByDefaultAndIncludedOnlyByExplicitOption() {
		// Document-derived MSP rule: proposed resources are excluded unless the
		// leveling dialog explicitly opts them in. See the current Desktop support
		// guidance and the leveling dialog option:
		// https://support.microsoft.com/en-us/project/resource-leveling-dialog-box
		// https://support.microsoft.com/en-us/project/distribute-project-work-evenly-level-resource-assignments
		Fixture fixture = fixture();
		fixture.resource.setBookingTypeKind(BookingType.Kind.PROPOSED);
		NormalTask first = task(fixture.project, "Proposed first", 1L);
		NormalTask second = task(fixture.project, "Proposed second", 1L);
		ResourceImpl committed = fixture.project.getResourcePool().newResourceInstance();
		committed.setName("Committed resource");
		NormalTask committedFirst = task(fixture.project, "Committed first", 1L);
		NormalTask committedSecond = task(fixture.project, "Committed second", 1L);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(committedFirst, committed, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(committedSecond, committed, 1D, 0L, this);
		ResourceLevelingService service = new ResourceLevelingService();

		ResourceLevelingService.Plan defaultPlan = service.preview(fixture.project, null,
			wholeTaskOptions());
		assertEquals(List.of(committedSecond), defaultPlan.changes().stream()
			.map(ResourceLevelingService.Change::task).toList(),
			"default leveling keeps committed resources active and excludes proposed-resource conflicts");
		assertTrue(defaultPlan.unresolved().isEmpty(), "excluded proposed work is not a leveling conflict");
		assertEquals(0L, second.getLevelingDelay(), "excluded proposed work must remain unscheduled");

		ResourceLevelingService.Plan includedPlan = service.preview(fixture.project, null,
			new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD, false, true,
				Long.MIN_VALUE, Long.MAX_VALUE, true, ResourceLevelingService.Sensitivity.DAY, false, false));
		assertEquals(2, includedPlan.changes().size(), "explicit inclusion adds proposed resources to committed resources");
		ResourceLevelingService.Plan selectedPlan = service.preview(fixture.project, List.of(fixture.resource),
			new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD, false, true,
				Long.MIN_VALUE, Long.MAX_VALUE, true, ResourceLevelingService.Sensitivity.DAY, false, false));
		assertEquals(1, selectedPlan.changes().size(), "the selected-resource scope must remain authoritative");
		assertEquals(second, selectedPlan.changes().getFirst().task());
		var undo = fixture.project.getUndoController();
		selectedPlan.apply(undo.getEditSupport());
		assertTrue(second.getLevelingDelay() > 0L, "explicitly included proposed work must be leveled");
		assertEquals(0L, committedSecond.getLevelingDelay(), "unselected committed resources must remain untouched");
		undo.undo();
		assertEquals(0L, second.getLevelingDelay(), "Undo must restore the proposed-resource assignment schedule");
		undo.redo();
		assertTrue(second.getLevelingDelay() > 0L, "Redo must restore the leveled schedule");
		assertEquals(0L, committedSecond.getLevelingDelay(), "Redo must not affect the unselected resource scope");
	}

	@Test
	void selectedTaskLevelingMovesOnlySelectedTasksAgainstFixedUnselectedAssignments() {
		Fixture fixture = fixture();
		NormalTask fixed = task(fixture.project, "Unselected", 1L);
		NormalTask selected = task(fixture.project, "Selected", 1L);
		NormalTask selectedSecond = task(fixture.project, "Selected second", 1L);
		AssignmentService.getInstance().newAssignment(selected, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(fixed, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(selectedSecond, fixture.resource, 1D, 0L, this);

		ResourceLevelingService.Plan plan = new ResourceLevelingService().previewSelectedTasks(
			fixture.project, null,
			new ResourceLevelingService.Options(ResourceLevelingService.Order.ID_ONLY, false,
				true, Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, false, false),
			List.of(selected, selectedSecond));

		assertEquals(Set.of(selected, selectedSecond), plan.changes().stream()
			.map(ResourceLevelingService.Change::task).collect(Collectors.toSet()));
		assertTrue(selected.getLevelingDelay() == 0L, "preview must not mutate the selected task");
		assertEquals(0L, selectedSecond.getLevelingDelay(), "preview must not mutate the second selected task");
		assertTrue(plan.changes().getFirst().addedDelayMillis() > 0L,
			"selected tasks must move around fixed unselected assignments");
		assertTrue(plan.changes().stream().anyMatch(change -> change.task() == selectedSecond
			&& change.addedDelayMillis() > 0L), "every selected task that conflicts must be leveled");
		assertEquals(0L, fixed.getLevelingDelay(), "unselected tasks must remain unchanged");
		assertTrue(plan.isComplete());

		plan.apply(fixture.project.getUndoController().getEditSupport());
		assertTrue(selected.getLevelingDelay() > 0L);
		assertTrue(selectedSecond.getLevelingDelay() > 0L);
		assertEquals(0L, fixed.getLevelingDelay());
		fixture.project.getUndoController().undo();
		assertEquals(0L, selected.getLevelingDelay());
		assertEquals(0L, selectedSecond.getLevelingDelay());
		assertEquals(0L, fixed.getLevelingDelay());
		fixture.project.getUndoController().redo();
		assertTrue(selected.getLevelingDelay() > 0L);
		assertTrue(selectedSecond.getLevelingDelay() > 0L);
		assertEquals(0L, fixed.getLevelingDelay());
	}

	@Test
	void selectedTaskLevelingWithNoSelectionProducesNoChanges() {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Task", 1L);
		AssignmentService.getInstance().newAssignment(task, fixture.resource, 1D, 0L, this);

		ResourceLevelingService.Plan plan = new ResourceLevelingService().previewSelectedTasks(
			fixture.project, null, ResourceLevelingService.Options.defaults(), List.of());

		assertTrue(plan.changes().isEmpty());
		assertTrue(plan.splits().isEmpty());
		assertTrue(plan.unresolved().isEmpty());
		assertEquals(0L, task.getLevelingDelay());
	}

	@Test
	void selectedTaskLevelingRejectsTasksFromAnotherProject() {
		Fixture fixture = fixture();
		Fixture other = fixture();
		NormalTask foreignTask = task(other.project, "Foreign", 1L);

		assertThrows(IllegalArgumentException.class, () -> new ResourceLevelingService().previewSelectedTasks(
			fixture.project, null, ResourceLevelingService.Options.defaults(), List.of(foreignTask)));
	}

	@Test
	void applyAndRevertRoundTripLevelingDelay() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First", 1L);
		NormalTask second = task(fixture.project, "Second", 1L);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), wholeTaskOptions());

		plan.apply();
		assertTrue(second.getLevelingDelay() > 0L);
		plan.revert();
		assertEquals(0L, second.getLevelingDelay());
	}

	@Test
	void applyPostsUndoableLevelingEdit() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First", 1L);
		NormalTask second = task(fixture.project, "Second", 1L);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), wholeTaskOptions());
		var undo = fixture.project.getUndoController();
		undo.clear();

		plan.apply(undo.getEditSupport());
		assertTrue(second.getLevelingDelay() > 0L);
		assertTrue(undo.canUndo());
		assertThrows(IllegalStateException.class, plan::apply,
			"the captured preview is stale after its first successful apply");
		assertTrue(second.getLevelingDelay() > 0L, "a stale reapply must not disturb the committed result");
		undo.undo();
		assertEquals(0L, second.getLevelingDelay());
		undo.redo();
		assertTrue(second.getLevelingDelay() > 0L);
	}

	/** Issue #3570: projects compare by name, but each of them is a document of its own. */
	@ParameterizedTest
	@CsvSource({"0", "1"})
	void levelingTwoProjectsWithOneNameRecalculatesUndoesAndRedoesBoth(int historyOwner) {
		TwoPlans plans = twoPlans();
		long[] before = dates(plans.first, plans.second);
		long[] unchangedBlockers = dates(plans.blockers.toArray(NormalTask[]::new));
		var undo = plans.fixtures.get(historyOwner).project.getUndoController();
		var peerUndo = plans.fixtures.get(1 - historyOwner).project.getUndoController();
		undo.clear();
		peerUndo.clear();

		plans.plan.apply(undo.getEditSupport());
		long[] leveled = dates(plans.first, plans.second);
		assertLeveledBoth(plans, before);
		assertArrayEquals(unchangedBlockers, dates(plans.blockers.toArray(NormalTask[]::new)));
		assertTrue(undo.canUndo());
		assertEquals(1, undo.getEditNames().size());
		assertFalse(peerUndo.canUndo(), "the edit belongs only to the requested history");

		plans.fixtures.forEach(fixture -> fixture.project.markSaved());
		plans.fixtures.forEach(fixture -> assertFalse(fixture.project.needsSaving()));
		undo.undo();
		assertArrayEquals(before, dates(plans.first, plans.second));
		assertEquals(0L, plans.first.getLevelingDelay());
		assertEquals(0L, plans.second.getLevelingDelay());
		plans.fixtures.forEach(fixture -> assertTrue(fixture.project.needsSaving()));
		assertTrue(undo.canRedo());
		plans.fixtures.forEach(fixture -> fixture.project.markSaved());
		undo.redo();
		assertArrayEquals(leveled, dates(plans.first, plans.second));
		assertLeveledBoth(plans, before);
		assertArrayEquals(unchangedBlockers, dates(plans.blockers.toArray(NormalTask[]::new)));
	}

	@Test
	void failedLevelingOfTwoProjectsWithOneNameRestoresBoth() throws Exception {
		TwoPlans plans = twoPlans();
		long[] before = dates(plans.first, plans.second);
		long[] revisions = plans.fixtures.stream().mapToLong(f -> f.project.getMutationState().revision()).toArray();
		AtomicInteger published = new AtomicInteger();
		for (Fixture f : plans.fixtures) {
			f.project.getUndoController().clear();
			f.project.addObjectListener(event -> published.incrementAndGet());
			f.project.addScheduleListener(event -> published.incrementAndGet());
		}
		var apply = ResourceLevelingService.Plan.class.getDeclaredMethod("applyAtomically",
			com.microproject.undo.EditSupport.class, java.util.Collection.class, Runnable.class, Runnable.class);
		apply.setAccessible(true);
		var failure = new IllegalArgumentException("injected after the changes");
		Runnable invariant = () -> { throw failure; };
		var owner = plans.fixtures.getFirst().project.getUndoController();
		var thrown = assertThrows(java.lang.reflect.InvocationTargetException.class,
			() -> apply.invoke(plans.plan, owner.getEditSupport(), List.of(), null, invariant));
		assertSame(failure, thrown.getCause().getCause().getCause());

		assertEquals(0L, plans.first.getLevelingDelay());
		assertEquals(0L, plans.second.getLevelingDelay());
		assertArrayEquals(before, dates(plans.first, plans.second));
		assertArrayEquals(revisions, plans.fixtures.stream().mapToLong(f -> f.project.getMutationState().revision()).toArray());
		plans.fixtures.forEach(fixture -> {
			assertFalse(fixture.project.needsSaving());
			assertFalse(fixture.project.getUndoController().canUndo());
		});
		assertEquals(0, published.get(), "rejected plan must not publish either project");
		// A fresh commit of the restored plan also proves both event batches closed.
		plans.plan.apply(owner.getEditSupport());
		assertLeveledBoth(plans, before);
	}

	@ParameterizedTest
	@CsvSource({"false", "true"})
	void levelingTwoProjectsWithOneNameDoesNotRequireAnUndoController(boolean recordHistory) {
		TwoPlans plans = twoPlans();
		long[] before = dates(plans.first, plans.second);
		var undo = plans.fixtures.getFirst().project.getUndoController();
		undo.clear();
		plans.fixtures.getLast().project.setUndoController(null);
		plans.plan.apply(recordHistory ? undo.getEditSupport() : null);
		assertLeveledBoth(plans, before);
		assertEquals(recordHistory, undo.canUndo());
		if (recordHistory) {
			undo.undo();
			assertArrayEquals(before, dates(plans.first, plans.second));
		}
	}

	private void assertLeveledBoth(TwoPlans plans, long[] before) {
		for (int index = 0; index < 2; index++) {
			NormalTask task = index == 0 ? plans.first : plans.second;
			assertSame(plans.fixtures.get(index).project, task.getOwningProject());
			assertTrue(task.getStart() > before[index * 3], "delayed task is rescheduled for document " + index);
			assertTrue(task.getStart() >= plans.blockers.get(index).getEnd(), "separate capacity resolved for document " + index);
			assertEquals(CalendarOption.getInstance().getMillisPerDay(),
				com.microproject.datatype.Duration.millis(task.getLevelingDelay()));
			assertTrue(task.getOwningProject().needsSaving(), "delay must be saved for document " + index);
		}
	}

	private record TwoPlans(List<Fixture> fixtures, List<NormalTask> blockers, NormalTask first,
		NormalTask second, ResourceLevelingService.Plan plan) { }

	/** Two distinct projects named "Plan" with different dates and per-document resource conflicts. */
	private TwoPlans twoPlans() {
		List<Fixture> fixtures = List.of(fixture(), fixture());
		assertNotSame(fixtures.getFirst().project, fixtures.getLast().project);
		List<NormalTask> delayed = new ArrayList<>();
		List<NormalTask> blockers = new ArrayList<>();
		for (int index = 0; index < fixtures.size(); index++) {
			Fixture fixture = fixtures.get(index);
			fixture.project.setName("Plan");
			fixture.project.setStartDate(com.microproject.util.DateTime.calendarInstance(
				2030, java.util.Calendar.JUNE, index == 0 ? 3 : 10).getTimeInMillis());
			NormalTask first = task(fixture.project, "First", 1L);
			NormalTask second = task(fixture.project, "Second", 1L);
			AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
			AssignmentService.getInstance().newAssignment(second, fixture.resource, 1D, 0L, this);
			fixture.project.recalculate();
			fixture.project.markSaved();
			assertFalse(fixture.project.needsSaving());
			assertEquals(first.getStart(), second.getStart());
			assertEquals(0L, second.getLevelingDelay());
			blockers.add(first);
			delayed.add(second);
		}
		assertEquals(fixtures.getFirst().project, fixtures.getLast().project, "name equality is the collision under test");
		assertNotEquals(delayed.getFirst().getStart(), delayed.getLast().getStart());
		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(
			fixtures.stream().map(Fixture::resource).toList(), wholeTaskOptions());
		assertEquals(2, plan.changes().size());
		for (NormalTask task : delayed)
			assertTrue(plan.changes().stream().anyMatch(change -> change.task() == task));
		return new TwoPlans(fixtures, blockers, delayed.get(0), delayed.get(1), plan);
	}

	@Test
	void scopedClearRemovesOnlyGeneratedSplitsAndIsUndoable() {
		Fixture fixture = fixture();
		NormalTask selected = task(fixture.project, "Selected", 1L);
		NormalTask untouched = task(fixture.project, "Untouched", 1L);
		long from = selected.getStart() + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		long to = from + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		selected.splitForLeveling(this, from, to);
		selected.split(this, from, to);
		untouched.splitForLeveling(this, untouched.getStart() + 3_600_000L, untouched.getStart() + 7_200_000L);
		selected.setLevelingDelay(com.microproject.datatype.Duration.millis(86_400_000L));
		untouched.setLevelingDelay(com.microproject.datatype.Duration.millis(172_800_000L));
		var undo = fixture.project.getUndoController();
		undo.clear();

		List<Task> affected = new ResourceLevelingService().clear(fixture.project, List.of(selected),
			undo.getEditSupport());

		assertEquals(List.of(selected), affected);
		assertEquals(0L, com.microproject.datatype.Duration.millis(selected.getLevelingDelay()));
		assertTrue(selected.getLevelingTaskSplitIntervals().isEmpty());
		assertEquals(1, selected.getManualTaskSplitIntervals().size(), "manual overlap remains owned by the user");
		assertEquals(172_800_000L, com.microproject.datatype.Duration.millis(untouched.getLevelingDelay()));
		assertEquals(1, untouched.getLevelingTaskSplitIntervals().size(), "selection clear leaves other tasks unchanged");
		assertTrue(undo.canUndo());

		undo.undo();
		assertEquals(86_400_000L, com.microproject.datatype.Duration.millis(selected.getLevelingDelay()));
		assertEquals(1, selected.getLevelingTaskSplitIntervals().size());
		undo.redo();
		assertEquals(0L, com.microproject.datatype.Duration.millis(selected.getLevelingDelay()));
		assertTrue(selected.getLevelingTaskSplitIntervals().isEmpty());
		assertEquals(1, selected.getManualTaskSplitIntervals().size());
	}

	@Test
	void scopedClearRejectsTasksOwnedByAnotherProjectBeforeMutation() {
		Fixture fixture = fixture();
		Fixture other = fixture();
		NormalTask target = task(fixture.project, "Target", 1L);
		NormalTask foreign = task(other.project, "Foreign", 1L);
		target.setLevelingDelay(com.microproject.datatype.Duration.millis(86_400_000L));

		assertThrows(IllegalArgumentException.class, () -> new ResourceLevelingService().clear(
			fixture.project, List.of(foreign), null));
		assertEquals(86_400_000L, com.microproject.datatype.Duration.millis(target.getLevelingDelay()),
			"invalid scoped requests must not mutate project tasks");
	}

	@Test
	void clearRejectsReadOnlyTaskInProjectWideScopeBeforeMutation() {
		Fixture fixture = fixture();
		NormalTask editable = task(fixture.project, "Editable", 1L);
		NormalTask linked = task(fixture.project, "Linked", 1L);
		editable.setLevelingDelay(com.microproject.datatype.Duration.millis(86_400_000L));
		linked.setLevelingDelay(com.microproject.datatype.Duration.millis(172_800_000L));
		linked.setExternal(true);

		assertThrows(IllegalStateException.class,
			() -> new ResourceLevelingService().clear(fixture.project, null, null));
		assertEquals(86_400_000L, com.microproject.datatype.Duration.millis(editable.getLevelingDelay()));
		assertEquals(172_800_000L, com.microproject.datatype.Duration.millis(linked.getLevelingDelay()));
	}

	@Test
	void failedClearRestoresEveryTaskAndDoesNotPublishUndo() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First", 1L);
		ThrowingClearTask second = new ThrowingClearTask(fixture.project);
		second.setName("Second");
		fixture.project.connectTask(second);
		fixture.project.getSchedulingAlgorithm().addObject(second);
		second.getCurrentSchedule().setStart(fixture.project.getStart());
		second.setDuration(CalendarOption.getInstance().getMillisPerDay());
		for (NormalTask target : List.of(first, second)) {
			long from = target.getStart() + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
			target.splitForLeveling(this, from, from + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR);
			target.setLevelingDelay(com.microproject.datatype.Duration.millis(86_400_000L));
		}
		var undo = fixture.project.getUndoController();
		undo.clear();
		second.failAfterClear = true;

		assertThrows(IllegalStateException.class,
			() -> new ResourceLevelingService().clear(fixture.project, null, undo.getEditSupport()));
		for (NormalTask target : List.of(first, second)) {
			assertEquals(86_400_000L, com.microproject.datatype.Duration.millis(target.getLevelingDelay()));
			assertEquals(1, target.getLevelingTaskSplitIntervals().size());
		}
		assertFalse(undo.canUndo(), "a rolled-back clear must not leave an Undo edit");
	}

	@Test
	void failedApplyRestoresMutatedSplitAndDoesNotPublishUndo() {
		Fixture fixture = fixture();
		ThrowingApplySplitTask longTask = new ThrowingApplySplitTask(fixture.project);
		longTask.setName("Long task");
		fixture.project.connectTask(longTask);
		fixture.project.getSchedulingAlgorithm().addObject(longTask);
		longTask.getCurrentSchedule().setStart(fixture.project.getStart());
		longTask.setDuration(3L * CalendarOption.getInstance().getMillisPerDay());
		NormalTask blocker = task(fixture.project, "Priority work", 1L);
		blocker.setPriority(900);
		long oneDayLater = fixture.project.getEffectiveWorkCalendar().add(
			fixture.project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false);
		blocker.setStart(oneDayLater);
		AssignmentService.getInstance().newAssignment(longTask, fixture.resource, 1D, 0L, this);
		Assignment blockerAssignment = AssignmentService.getInstance().newAssignment(blocker, fixture.resource, 1D, 0L, this);
		long start = longTask.getStart();
		long finish = longTask.getEnd();
		var undo = fixture.project.getUndoController();
		undo.clear();
		longTask.failAfterSplit = true;

		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), new ResourceLevelingService.Options(
				ResourceLevelingService.Order.PRIORITY_STANDARD, false, true, Long.MIN_VALUE, Long.MAX_VALUE,
				false, ResourceLevelingService.Sensitivity.DAY, false, false));
		assertFalse(plan.splits().isEmpty());
		assertThrows(IllegalStateException.class, () -> plan.apply(undo.getEditSupport()));

		assertTrue(longTask.getLevelingTaskSplitIntervals().isEmpty(), "the partial split must be restored");
		assertEquals(start, longTask.getStart());
		assertEquals(finish, longTask.getEnd());
		assertFalse(undo.canUndo(), "a rolled-back apply must not leave an Undo edit");
	}

	@Test
	void failedApplyRestoresGeneratedAssignmentSplitAndManualProvenance() {
		Fixture fixture = fixture();
		ThrowingRecalculateTask longTask = new ThrowingRecalculateTask(fixture.project);
		longTask.setName("Long task");
		fixture.project.connectTask(longTask);
		fixture.project.getSchedulingAlgorithm().addObject(longTask);
		longTask.getCurrentSchedule().setStart(fixture.project.getStart());
		longTask.setDuration(5L * CalendarOption.getInstance().getMillisPerDay());
		NormalTask blocker = task(fixture.project, "Priority work", 1L);
		blocker.setPriority(900);
		blocker.setStart(fixture.project.getEffectiveWorkCalendar().add(
			fixture.project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false));
		Assignment target = AssignmentService.getInstance().newAssignment(longTask, fixture.resource, 1D, 0L, this);
		Assignment blockerAssignment = AssignmentService.getInstance().newAssignment(blocker, fixture.resource, 1D, 0L, this);
		ResourceImpl otherResource = fixture.project.getResourcePool().newResourceInstance();
		otherResource.setName("Manual split resource");
		NormalTask manuallySplitTask = task(fixture.project, "Manual work", 3L);
		Assignment manuallySplitAssignment = AssignmentService.getInstance().newAssignment(
			manuallySplitTask, otherResource, 1D, 0L, this);
		long otherGap = manuallySplitTask.getStart() + 3L * com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		manuallySplitTask.split(this, otherGap, otherGap + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR);
		long assignmentGap = manuallySplitAssignment.getStart() + 2L * com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		manuallySplitAssignment.split(this, assignmentGap,
			assignmentGap + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR);
		String manualAssignmentContour = manuallySplitAssignment.getWorkContour()
			.toString(manuallySplitAssignment.getDurationMillis());
		long manualAssignmentDuration = manuallySplitAssignment.getDurationMillis();
		List<com.microproject.model.task.TaskSplitInterval> unrelatedManualSplits = manuallySplitTask.getManualTaskSplitIntervals();
		String originalContour = target.getWorkContour().toString(target.getDurationMillis());
		long originalDuration = target.getDurationMillis();
		long assignmentStart = target.getStart();
		long assignmentEnd = target.getEnd();
		List<com.microproject.model.task.TaskSplitInterval> manualTaskSplits = longTask.getManualTaskSplitIntervals();
		long taskStart = longTask.getStart();
		long taskEnd = longTask.getEnd();
		long taskDuration = longTask.getDuration();
		boolean taskDirty = longTask.isDirty();
		boolean assignmentDirty = target.isDirty();
		boolean projectDirty = fixture.project.isDirty();
		var undo = fixture.project.getUndoController();
		undo.clear();
		undo.getEditSupport().postEdit(new javax.swing.undo.AbstractUndoableEdit() {
			private static final long serialVersionUID = 1L;
			@Override public String getPresentationName() { return "existing checkpoint"; }
		});
		undo.undo();
		List<String> undoNames = undo.getEditNames();
		String redoName = undo.getRedoName();
		long revision = fixture.project.getMutationState().revision();
		AtomicInteger objectEvents = new AtomicInteger();
		AtomicInteger scheduleEvents = new AtomicInteger();
		RuntimeException injected = new IllegalStateException("injected after assignment leveling split");
		longTask.failure = injected;

		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(fixture.project,
			List.of(fixture.resource), new ResourceLevelingService.Options(
				ResourceLevelingService.Order.PRIORITY_STANDARD, false, true, Long.MIN_VALUE, Long.MAX_VALUE,
				false, ResourceLevelingService.Sensitivity.HOUR, true, false));
		assertEquals(1, plan.assignmentSplits().size(), "fixture must exercise assignment-level Apply: "
			+ plan.unresolved() + " / " + plan.assignmentSplits());
		fixture.project.addObjectListener(event -> objectEvents.incrementAndGet());
		fixture.project.addScheduleListener(event -> scheduleEvents.incrementAndGet());
		longTask.failNextRecalculate.set(true);

		RuntimeException failure = assertThrows(RuntimeException.class, () -> plan.apply(undo.getEditSupport()));
		assertSame(injected, failure.getCause().getCause(), "Apply must preserve the original exception in its cause chain");
		assertNull(target.getLevelingSplitState(), "rollback must remove generated split ownership");
		assertEquals(originalContour, target.getWorkContour().toString(target.getDurationMillis()),
			"rollback must restore the assignment contour from before Apply");
		assertEquals(originalDuration, target.getDurationMillis());
		assertEquals(assignmentStart, target.getStart());
		assertEquals(assignmentEnd, target.getEnd());
		assertEquals(manualTaskSplits, longTask.getManualTaskSplitIntervals(), "user-owned task split must remain");
		assertTrue(longTask.getLevelingTaskSplitIntervals().isEmpty());
		assertEquals(taskStart, longTask.getStart());
		assertEquals(taskEnd, longTask.getEnd());
		assertEquals(taskDuration, longTask.getDuration());
		assertEquals(unrelatedManualSplits, manuallySplitTask.getManualTaskSplitIntervals(),
			"rollback must preserve pre-existing user-owned task split provenance");
		assertEquals(manualAssignmentDuration, manuallySplitAssignment.getDurationMillis());
		assertEquals(manualAssignmentContour, manuallySplitAssignment.getWorkContour()
			.toString(manuallySplitAssignment.getDurationMillis()),
			"rollback must preserve pre-existing user-owned assignment contour provenance");
		assertEquals(taskDirty, longTask.isDirty());
		assertEquals(assignmentDirty, target.isDirty());
		assertEquals(projectDirty, fixture.project.isDirty());
		assertEquals(revision, fixture.project.getMutationState().revision());
		assertEquals(undoNames, undo.getEditNames());
		assertEquals(redoName, undo.getRedoName());
		assertFalse(undo.canUndo());
		assertTrue(undo.canRedo());
		assertEquals(0, objectEvents.get());
		assertEquals(0, scheduleEvents.get());
	}

	@Test
	void failedApplyRestoresEveryAssignmentDelayAndDoesNotPublishUndo() {
		Fixture fixture = fixture();
		ResourceImpl secondResource = fixture.project.getResourcePool().newResourceInstance();
		secondResource.setName("Second resource");
		NormalTask first = task(fixture.project, "First assignment", 3L);
		ThrowingDirtyTask second = new ThrowingDirtyTask(fixture.project);
		second.setName("Second assignment");
		fixture.project.connectTask(second);
		fixture.project.getSchedulingAlgorithm().addObject(second);
		second.getCurrentSchedule().setStart(fixture.project.getStart());
		second.setDuration(3L * CalendarOption.getInstance().getMillisPerDay());
		NormalTask firstBlocker = task(fixture.project, "First blocker", 1L);
		NormalTask secondBlocker = task(fixture.project, "Second blocker", 1L);
		firstBlocker.setPriority(900);
		secondBlocker.setPriority(900);
		long oneDayLater = fixture.project.getEffectiveWorkCalendar().add(
			fixture.project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false);
		firstBlocker.setStart(oneDayLater);
		secondBlocker.setStart(oneDayLater);
		Assignment firstAssignment = AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		Assignment secondAssignment = AssignmentService.getInstance().newAssignment(second, secondResource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(firstBlocker, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(secondBlocker, secondResource, 1D, 0L, this);
		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource, secondResource), new ResourceLevelingService.Options(
				ResourceLevelingService.Order.PRIORITY_STANDARD, false, false, Long.MIN_VALUE, Long.MAX_VALUE,
				false, ResourceLevelingService.Sensitivity.DAY, true, false));
		// Issue #2352: each one-assignment task carries its shared delay on the task.
		assertEquals(2, plan.changes().size());
		var undo = fixture.project.getUndoController();
		undo.clear();
		long revision = fixture.project.getMutationState().revision();
		second.failNextDirty = true;

		assertThrows(IllegalStateException.class, () -> plan.apply(undo.getEditSupport()));

		assertEquals(0L, com.microproject.datatype.Duration.millis(firstAssignment.getLevelingDelay()));
		assertEquals(0L, com.microproject.datatype.Duration.millis(secondAssignment.getLevelingDelay()));
		assertEquals(0L, com.microproject.datatype.Duration.millis(first.getLevelingDelay()));
		assertEquals(0L, com.microproject.datatype.Duration.millis(second.getLevelingDelay()));
		assertEquals(revision, fixture.project.getMutationState().revision(), "a failed apply must not publish a revision");
		assertFalse(undo.canUndo(), "a rolled-back multi-assignment apply must not leave an Undo edit");
	}

	@Test
	void invariantFailureAfterClearRestoresTasksAndDoesNotPublishUndo() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First", 1L);
		InvariantFailClearTask second = new InvariantFailClearTask(fixture.project);
		second.setName("Second");
		fixture.project.connectTask(second);
		fixture.project.getSchedulingAlgorithm().addObject(second);
		second.getCurrentSchedule().setStart(fixture.project.getStart());
		second.setDuration(CalendarOption.getInstance().getMillisPerDay());
		for (NormalTask target : List.of(first, second)) {
			long from = target.getStart() + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
			target.splitForLeveling(this, from, from + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR);
			target.setLevelingDelay(com.microproject.datatype.Duration.millis(86_400_000L));
		}
		var undo = fixture.project.getUndoController();
		undo.clear();
		second.failInvariantAfterClear = true;

		IllegalStateException failure = assertThrows(IllegalStateException.class,
			() -> new ResourceLevelingService().clear(fixture.project, null, undo.getEditSupport()));
		assertTrue(failure.getMessage().contains("INVARIANT"));
		second.failInvariantAfterClear = false;
		for (NormalTask target : List.of(first, second)) {
			assertEquals(86_400_000L, com.microproject.datatype.Duration.millis(target.getLevelingDelay()));
			assertEquals(1, target.getLevelingTaskSplitIntervals().size());
		}
		assertFalse(undo.canUndo(), "an invariant rollback must not leave an Undo edit");
	}

	@Test
	void priorityOneThousandReportsUnresolvedConflict() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project, "First", 1L);
		NormalTask protectedTask = task(fixture.project, "Protected", 1L);
		protectedTask.setPriority(1000);
		AssignmentService.getInstance().newAssignment(first, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(protectedTask, fixture.resource, 1D, 0L, this);

		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), new ResourceLevelingService.Options(
				ResourceLevelingService.Order.ID_ONLY, false, Long.MIN_VALUE, Long.MAX_VALUE));

		assertFalse(plan.isComplete());
		assertTrue(plan.unresolved().stream().anyMatch(value -> value.reason() == ResourceLevelingService.ConflictReason.PRIORITY_1000));
	}

	@Test
	void previewCanSplitAnUnstartedTaskAroundAHigherPriorityAssignment() {
		Fixture fixture = fixture();
		NormalTask longTask = task(fixture.project, "Long task", 3L);
		NormalTask blocker = task(fixture.project, "Priority work", 1L);
		blocker.setPriority(900);
		long oneDayLater = fixture.project.getEffectiveWorkCalendar().add(
			fixture.project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false);
		blocker.setStart(oneDayLater);
		AssignmentService.getInstance().newAssignment(longTask, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(blocker, fixture.resource, 1D, 0L, this);

		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), new ResourceLevelingService.Options(
				ResourceLevelingService.Order.PRIORITY_STANDARD, false, true, Long.MIN_VALUE, Long.MAX_VALUE,
				false, ResourceLevelingService.Sensitivity.DAY, false, false));

		assertEquals(1, plan.splits().size());
		assertEquals(longTask, plan.splits().getFirst().task());
		assertTrue(plan.isComplete());
	}

	@Test
	void taskLevelingCanSplitFieldMustAlsoAllowSplitting() {
		// Microsoft documents the global split option and the per-task Leveling
		// Can Split Yes/No field as conjunctive gates. This is document-derived.
		// https://support.microsoft.com/en-us/project/resource-leveling-dialog-box
		Fixture fixture = fixture();
		NormalTask longTask = task(fixture.project, "Long task", 3L);
		NormalTask blocker = task(fixture.project, "Priority work", 1L);
		blocker.setPriority(900);
		long oneDayLater = fixture.project.getEffectiveWorkCalendar().add(
			fixture.project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false);
		blocker.setStart(oneDayLater);
		AssignmentService.getInstance().newAssignment(longTask, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(blocker, fixture.resource, 1D, 0L, this);
		longTask.setLevelingCanSplit(false);

		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), new ResourceLevelingService.Options(
				ResourceLevelingService.Order.PRIORITY_STANDARD, false, true, Long.MIN_VALUE, Long.MAX_VALUE,
				false, ResourceLevelingService.Sensitivity.DAY, false, false));

		assertTrue(plan.splits().isEmpty(), "the per-task No value blocks the global split setting");
		assertTrue(plan.changes().stream().anyMatch(change -> change.task() == longTask && change.addedDelayMillis() > 0L),
			"the task remains eligible for ordinary whole-task leveling");
		longTask.setLevelingCanSplit(true);
		ResourceLevelingService.Plan globallyDisabled = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), new ResourceLevelingService.Options(
				ResourceLevelingService.Order.PRIORITY_STANDARD, false, false, Long.MIN_VALUE, Long.MAX_VALUE,
				false, ResourceLevelingService.Sensitivity.DAY, false, false));
		assertTrue(globallyDisabled.splits().isEmpty(), "task Yes cannot bypass the global split No");
	}

	@Test
	void levelingCanTargetOneAssignmentOrMoveItsWholeTask() {
		// Microsoft documents the global Level Assignments option as selected by
		// default and allows the task-sheet field to override it per task. This is
		// document-derived compatibility, not an empirical MSP run.
		// https://support.microsoft.com/en-us/project/resource-leveling-dialog-box
		assertTrue(ResourceLevelingService.Options.defaults().levelAssignments(),
			"global assignment-level leveling defaults on per Microsoft's documented dialog behavior");
		Fixture fixture = fixture();
		ResourceImpl independent = fixture.project.getResourcePool().newResourceInstance();
		independent.setName("Independent");
		NormalTask longTask = task(fixture.project, "Long task", 3L);
		NormalTask blocker = task(fixture.project, "Priority work", 1L);
		blocker.setPriority(900);
		long oneDayLater = fixture.project.getEffectiveWorkCalendar().add(
			fixture.project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false);
		blocker.setStart(oneDayLater);
		Assignment targetAssignment = AssignmentService.getInstance().newAssignment(longTask, fixture.resource, 1D, 0L, this);
		Assignment unaffectedAssignment = AssignmentService.getInstance().newAssignment(longTask, independent, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(blocker, fixture.resource, 1D, 0L, this);
		long unaffectedStart = unaffectedAssignment.getStart();

		ResourceLevelingService.Plan assignmentPlan = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), new ResourceLevelingService.Options(
				ResourceLevelingService.Order.PRIORITY_STANDARD, false, false, Long.MIN_VALUE,
				Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, true, false));
		assertTrue(assignmentPlan.changes().isEmpty());
		assertEquals(1, assignmentPlan.assignmentChanges().size());
		assertSame(targetAssignment, assignmentPlan.assignmentChanges().getFirst().assignment());
		assignmentPlan.apply();
		assertTrue(targetAssignment.getStart() > unaffectedAssignment.getStart());
		assertEquals(unaffectedStart, unaffectedAssignment.getStart());
		assertTrue(new ResourceLevelingService().tasksWithLevelingState(fixture.project, null).contains(longTask));
		var undo = fixture.project.getUndoController();
		undo.clear();
		new ResourceLevelingService().clear(fixture.project, null, undo.getEditSupport());
		assertEquals(0L, com.microproject.datatype.Duration.millis(targetAssignment.getLevelingDelay()));
		undo.undo();
		assertTrue(com.microproject.datatype.Duration.millis(targetAssignment.getLevelingDelay()) > 0L);
		undo.redo();
		assertEquals(0L, com.microproject.datatype.Duration.millis(targetAssignment.getLevelingDelay()));
		longTask.setLevelAssignments(true);
		ResourceLevelingService.Plan globallyDisabled = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), new ResourceLevelingService.Options(
				ResourceLevelingService.Order.PRIORITY_STANDARD, false, false, Long.MIN_VALUE,
				Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, false, false));
		assertTrue(globallyDisabled.assignmentChanges().isEmpty());
		assertTrue(globallyDisabled.changes().stream().anyMatch(change -> change.task() == longTask),
			"the global No value forces whole-task leveling even when the task field is Yes");
		longTask.setLevelAssignments(false);
		ResourceLevelingService.Plan taskPlan = new ResourceLevelingService().preview(
			fixture.project, List.of(fixture.resource), new ResourceLevelingService.Options(
				ResourceLevelingService.Order.PRIORITY_STANDARD, false, false, Long.MIN_VALUE,
				Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, true, false));
		assertTrue(taskPlan.assignmentChanges().isEmpty());
		assertTrue(taskPlan.changes().stream().anyMatch(change -> change.task() == longTask));
		taskPlan.apply();
		assertEquals(targetAssignment.getStart(), unaffectedAssignment.getStart(),
			"disabling assignment-level leveling applies one whole-task delay");
	}

	@ParameterizedTest
	@CsvSource({"0,FIXED_UNITS", "0.333,FIXED_UNITS", "1,FIXED_UNITS",
		"0.333,FIXED_WORK", "0.333,FIXED_DURATION"})
	void fractionalAssignmentFinishRemainsInsideLeafAndSummary(double completion,
			com.microproject.schedule.SchedulingType.Kind schedulingType) {
		Fixture fixture = fixture();
		long monday = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		fixture.project.setStart(monday);
		fixture.project.setStartConstraint(monday);
		NormalTask leaf = task(fixture.project, "Assigned task", 1L);
		NormalTask summary = task(fixture.project, "Summary", 0L);
		leaf.setWbsParent(summary);
		summary.setWbsChildrenNodes(List.of(NodeFactory.getInstance().createNode(leaf)));
		leaf.setSchedulingType(schedulingType);
		Assignment assignment = AssignmentService.getInstance().newAssignment(leaf, fixture.resource, 1D, 0L, this);
		long duration = CalendarOption.getInstance().getMillisPerDay() + 888L;
		assignment.setDuration(duration);
		assignment.setPercentComplete(completion);
		long planned = assignment.getWork(null);
		long actual = assignment.getActualWork(null);
		long remaining = assignment.getRemainingWork(null);
		fixture.project.recalculate();

		assertEquals(duration, assignment.getDurationMillis());
		assertEquals(completion, assignment.getPercentComplete());
		assertEquals(planned, assignment.getWork(null));
		assertEquals(actual, assignment.getActualWork(null));
		assertEquals(remaining, assignment.getRemainingWork(null));
		long exactFinish = assignment.getEffectiveWorkCalendar().add(assignment.getStart(), duration, true);
		assertEquals(exactFinish, assignment.getEnd());
		assertEquals(exactFinish, leaf.getEnd());
		assertEquals(exactFinish, summary.getEnd());
		fixture.project.recalculate();
		assertEquals(exactFinish, leaf.getEnd());
		assertEquals(exactFinish, summary.getEnd());
	}

	@Test
	void backwardProjectKeepsRecordedWorkAndActualStartWhileCoveringFractionalAssignment() {
		Fixture fixture = fixture();
		Project project = fixture.project;
		Project.activateCalendarOption(project);
		long first = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		long deadline = java.time.Instant.parse("2030-06-14T17:00:00Z").toEpochMilli();
		project.setStart(first);
		project.setStartConstraint(first);
		project.setForward(false);
		project.setFinishDate(deadline);
		NormalTask summary = project.createScriptedTask();
		NormalTask leaf = project.createScriptedTask();
		project.getTaskModel().indent(List.of(project.getTaskModel().search(leaf)), 1,
			com.microproject.node.model.NodeModel.NORMAL);
		long fullDay = CalendarOption.getInstance().getMillisPerDay();
		Assignment assignment = AssignmentService.getInstance().newAssignment(leaf, fixture.resource, 1D, 0L, this);
		assignment.setDuration(fullDay + 888L);
		assignment.setPercentComplete(1D);
		long recordedStart = leaf.getActualStart();
		assertTrue(recordedStart > 0L);
		for (int pass = 0; pass < 2; pass++) {
			project.recalculate();
			assertEquals(fullDay + 888L, assignment.getWork(null));
			assertEquals(fullDay, assignment.getActualWork(null));
			assertEquals(888L, assignment.getRemainingWork(null));
			assertEquals(recordedStart, leaf.getActualStart());
			assertEquals(recordedStart, leaf.getStart());
			long ending = assignment.getEffectiveWorkCalendar().add(recordedStart, fullDay + 888L, true);
			assertEquals(ending, assignment.getEnd());
			assertEquals(ending, leaf.getEnd());
			assertEquals(ending, summary.getEnd());
		}
	}

	@Test
	void assignmentLevelingSplitCanBeClearedAndUndoneWithoutChangingTaskOrOtherAssignments() throws Exception {
		Fixture fixture = fixture();
		NormalTask longTask = task(fixture.project, "Long task", 5L);
		NormalTask summary = task(fixture.project, "Summary", 0L);
		longTask.setWbsParent(summary);
		summary.setWbsChildrenNodes(List.of(NodeFactory.getInstance().createNode(longTask)));
		NormalTask blocker = task(fixture.project, "Priority work", 1L);
		blocker.setPriority(900);
		long day = CalendarOption.getInstance().getMillisPerDay();
		long oneDayLater = fixture.project.getEffectiveWorkCalendar().add(
			fixture.project.getStart(), day, false);
		blocker.setStart(oneDayLater);
		Assignment target = AssignmentService.getInstance().newAssignment(longTask, fixture.resource, 1D, 0L, this);
		long manualGapStart = target.getStart() + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		target.split(this, manualGapStart, manualGapStart + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR);
		ResourceImpl otherResource = fixture.project.getResourcePool().newResourceInstance();
		otherResource.setName("Other");
		Assignment unaffected = AssignmentService.getInstance().newAssignment(longTask, otherResource, 1D, 0L, this);
		Assignment blockerAssignment = AssignmentService.getInstance().newAssignment(blocker, fixture.resource, 1D, 0L, this);
		NormalTask successor = task(fixture.project, "Successor", 1L);
		DependencyService.getInstance().newDependency(longTask, successor, DependencyType.FS, 0L, this);
		long taskStart = longTask.getStart();
		long unaffectedStart = unaffected.getStart();
		long beforeDuration = target.getDurationMillis();
		String beforeContour = target.getWorkContour().toString(beforeDuration);
		ResourceLevelingService service = new ResourceLevelingService();
		ResourceLevelingService.Plan plan = service.preview(fixture.project, List.of(fixture.resource),
			new ResourceLevelingService.Options(ResourceLevelingService.Order.PRIORITY_STANDARD, false, true,
				Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.HOUR, true, false));

		assertTrue(plan.changes().isEmpty(), "assignment mode must not move the shared task");
		assertTrue(plan.splits().isEmpty(), "assignment mode must not add a whole-task split");
		assertEquals(1, plan.assignmentSplits().size(), "the target assignment can split around the blocker: "
			+ plan.unresolved() + " changes=" + plan.assignmentChanges() + " target=" + target.getStart() + ".."
			+ target.getEnd() + " blocker=" + blockerAssignment.getStart() + ".." + blockerAssignment.getEnd());
		plan.apply();
		assertNotNull(target.getLevelingSplitState());
		assertEquals(taskStart, longTask.getStart());
		assertEquals(unaffectedStart, unaffected.getStart());
		assertTrue(longTask.getEnd() >= target.getEnd(), "task finish must cover the extended assignment span");
		assertTrue(summary.getEnd() >= target.getEnd(), "automatic summary finish must roll up the extended assignment");
		assertTrue(successor.getStart() >= longTask.getEnd(), "FS successor must follow the updated task finish");
		assertNotEquals(beforeContour, target.getWorkContour().toString(target.getDurationMillis()));

		var undo = fixture.project.getUndoController();
		undo.clear();
		service.clear(fixture.project, null, undo.getEditSupport());
		assertNull(target.getLevelingSplitState());
		assertEquals(beforeDuration, target.getDurationMillis());
		assertEquals(beforeContour, target.getWorkContour().toString(beforeDuration));
		undo.undo();
		assertNotNull(target.getLevelingSplitState(), "Undo restores the generated assignment split and its ownership");
		undo.redo();
		assertNull(target.getLevelingSplitState());
	}

	@Test
	void projectedSplitsRetainReadOnlyAndInvalidRangePreflight() {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project, "Imported assignment", 5L);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, fixture.resource, 1D, 0L, this);
		fixture.project.recalculate();
		var calendar = assignment.getEffectiveWorkCalendar();
		long day = CalendarOption.getInstance().getMillisPerDay();
		long from = calendar.add(assignment.getStart(), day, false);
		long until = calendar.add(from, day, false);
		var editableProjection = assignment.copyForLevelingProjection();
		assertFalse(editableProjection.splitLevelingProjection(until, from));
		assertNull(editableProjection.getLevelingSplitState());
		assertEquals(assignment.getWorkContour().getTypeKind(), editableProjection.getWorkContour().getTypeKind());
		assertThrows(IllegalStateException.class, () -> assignment.splitLevelingProjection(from, until));
		assertTrue(editableProjection.splitLevelingProjection(from, until), "The same valid range must split when editable");
		assignment.restoreImportedAggregateWork(new Assignment.ImportedAggregateWork(5L * day, 0L, 5L * day, 0));
		assertTrue(assignment.isReadOnly(), "Imported aggregate totals protect the assignment");
		var readOnlyProjection = assignment.copyForLevelingProjection();
		assertFalse(readOnlyProjection.splitLevelingProjection(from, until));
		assertNull(readOnlyProjection.getLevelingSplitState());
		assertNull(assignment.getLevelingSplitState());
		assertEquals(5L * day, assignment.getImportedAggregateWork().workMillis());
	}

	@Test
	void dialogDefaultSettingsPlanAnAssignmentSplitAroundAnInteriorBlocker() {
		// Mirrors the Resource Leveling dialog fixture: product-default CCPM settings
		// (priority/standard order, day sensitivity, assignment leveling) after recalculation.
		Fixture fixture = fixture();
		NormalTask longTask = task(fixture.project, "Long task", 5L);
		NormalTask blocker = task(fixture.project, "Priority work", 1L);
		blocker.setPriority(900);
		blocker.setStart(fixture.project.getEffectiveWorkCalendar().add(
			fixture.project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false));
		AssignmentService.getInstance().newAssignment(longTask, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(blocker, fixture.resource, 1D, 0L, this);
		fixture.project.recalculate();
		com.microproject.schedule.ccpm.CriticalChainService.Settings defaults =
			new com.microproject.schedule.ccpm.CriticalChainService.Settings();
		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(fixture.project,
			List.of(fixture.resource), new ResourceLevelingService.Options(defaults.getLevelingOrder(),
				defaults.isOnlyWithinAvailableSlack(), defaults.isAllowTaskSplits(), Long.MIN_VALUE, Long.MAX_VALUE,
				defaults.isIncludeProposedResources(), defaults.getSensitivity(), defaults.isLevelAssignments(), defaults.isLevelManuallyScheduledTasks()));

		assertEquals(1, plan.assignmentSplits().size(), "dialog defaults must offer the assignment split: "
			+ plan.unresolved() + " changes=" + plan.assignmentChanges());
	}

	@Test
	void assignmentLevelingClearRejectsAContourEditedAfterApply() {
		Fixture fixture = fixture();
		NormalTask longTask = task(fixture.project, "Long task", 5L);
		NormalTask blocker = task(fixture.project, "Priority work", 1L);
		blocker.setPriority(900);
		blocker.setStart(fixture.project.getEffectiveWorkCalendar().add(
			fixture.project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false));
		Assignment target = AssignmentService.getInstance().newAssignment(longTask, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(blocker, fixture.resource, 1D, 0L, this);
		ResourceLevelingService service = new ResourceLevelingService();
		ResourceLevelingService.Plan plan = service.preview(fixture.project, List.of(fixture.resource),
			new ResourceLevelingService.Options(ResourceLevelingService.Order.PRIORITY_STANDARD, false, true,
				Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.HOUR, true, false));
		assertEquals(1, plan.assignmentSplits().size());
		plan.apply();
		String generatedContour = target.getWorkContour().toString(target.getDurationMillis());
		target.extend(target.getStart(), target.getEnd(), com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR);
		String userContour = target.getWorkContour().toString(target.getDurationMillis());

		assertThrows(IllegalStateException.class, () -> service.clear(fixture.project));
		assertEquals(userContour, target.getWorkContour().toString(target.getDurationMillis()));
		assertNotEquals(generatedContour, userContour);
		assertNotNull(target.getLevelingSplitState());
	}

	@Test
	void assignmentLevelingSplitLeavesPartialAndCompleteActualWorkUntouched() {
		for (double percentComplete : new double[] {0.5D, 1.0D}) {
			Fixture fixture = fixture();
			NormalTask targetTask = task(fixture.project, "Actual work " + percentComplete, 5L);
			NormalTask blockerTask = task(fixture.project, "Blocker " + percentComplete, 1L);
			blockerTask.setPriority(900);
			blockerTask.setStart(fixture.project.getEffectiveWorkCalendar().add(
				fixture.project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false));
			Assignment target = AssignmentService.getInstance().newAssignment(targetTask, fixture.resource, 1D, 0L, this);
			AssignmentService.getInstance().newAssignment(blockerTask, fixture.resource, 1D, 0L, this);
			target.setPercentComplete(percentComplete);
			long actualWorkBefore = target.getActualWork(null);

			ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(fixture.project,
				List.of(fixture.resource), new ResourceLevelingService.Options(ResourceLevelingService.Order.PRIORITY_STANDARD,
					false, true, Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.HOUR, true, false));

			assertTrue(plan.assignmentSplits().isEmpty(), "generated assignment splits must not rewrite actual work at "
				+ percentComplete * 100 + "% complete");
			assertEquals(actualWorkBefore, target.getActualWork(null));
		}
	}

	@Test
	void clearingAppliedLevelingPreservesActualWorkAndUnselectedState() {
		Fixture fixture = fixture();
		NormalTask targetTask = task(fixture.project, "Leveled task", 5L);
		NormalTask blockerTask = task(fixture.project, "Unselected blocker", 1L);
		blockerTask.setPriority(900);
		blockerTask.setStart(fixture.project.getEffectiveWorkCalendar().add(
			fixture.project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false));
		Assignment target = AssignmentService.getInstance().newAssignment(targetTask, fixture.resource, 1D, 0L, this);
		Assignment blocker = AssignmentService.getInstance().newAssignment(blockerTask, fixture.resource, 1D, 0L, this);
		String beforeContour = target.getWorkContour().toString(target.getDurationMillis());
		ResourceLevelingService service = new ResourceLevelingService();
		var undo = fixture.project.getUndoController();
		ResourceLevelingService.Plan plan = service.previewSelectedTasks(fixture.project, List.of(fixture.resource),
			new ResourceLevelingService.Options(ResourceLevelingService.Order.PRIORITY_STANDARD, false, true,
				Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.HOUR, true, false),
			List.of(targetTask));
		assertEquals(1, plan.assignmentSplits().size(), "the unselected blocker must remain fixed while target splits");
		plan.apply(undo.getEditSupport());
		assertNotNull(target.getLevelingSplitState());

		long totalWork = target.getWork(null);
		long actualWork = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		target.setImportedTimephasedWork(
			com.microproject.model.assignment.contour.PersonalContour.getInstance(new com.microproject.model.assignment.contour.AbstractContourBucket[] {
				com.microproject.model.assignment.contour.PersonalContourBucket.getInstance(actualWork, 1.0D) }),
			com.microproject.model.assignment.contour.PersonalContour.getInstance(new com.microproject.model.assignment.contour.AbstractContourBucket[] {
				com.microproject.model.assignment.contour.PersonalContourBucket.getInstance(totalWork - actualWork, 1.0D) }));
		assertTrue(target.hasImportedTimephasedWork());
		fixture.project.setStatusDate(targetTask.getStart() + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR);
		long expectedActual = target.getActualWork(null);
		long expectedRemaining = target.getRemainingWork();
		long expectedWork = target.getWork(null);
		String generatedContour = target.getWorkContour().toString(target.getDurationMillis());
		long blockerStart = blocker.getStart();
		long blockerEnd = blocker.getEnd();
		long blockerDelay = blocker.getLevelingDelay();

		service.clear(fixture.project, List.of(targetTask), undo.getEditSupport());
		assertNull(target.getLevelingSplitState());
		assertEquals(expectedActual, target.getActualWork(null));
		assertEquals(expectedRemaining, target.getRemainingWork());
		assertEquals(expectedWork, target.getWork(null));
		assertEquals(beforeContour, target.getWorkContour().toString(target.getDurationMillis()),
			"Clear restores the pre-leveling contour");
		assertEquals(blockerStart, blocker.getStart());
		assertEquals(blockerEnd, blocker.getEnd());
		assertEquals(blockerDelay, blocker.getLevelingDelay());
		assertEquals(expectedActual, target.getActualWork(null), "actual work must remain stable after clear");
		assertTrue(fixture.project.isStatusDateSet());
		long statusDate = fixture.project.getStatusDate();
		undo.undo();
		assertNotNull(target.getLevelingSplitState(), "Undo Clear restores the generated split provenance");
		assertEquals(generatedContour, target.getWorkContour().toString(target.getDurationMillis()));
		assertEquals(expectedActual, target.getActualWork(null));
		assertEquals(expectedRemaining, target.getRemainingWork());
		assertEquals(statusDate, fixture.project.getStatusDate());
		undo.redo();
		assertNull(target.getLevelingSplitState(), "Redo Clear removes only the generated split provenance");
		assertEquals(expectedActual, target.getActualWork(null));
		assertEquals(expectedRemaining, target.getRemainingWork());
		assertEquals(expectedWork, target.getWork(null));
		assertEquals(beforeContour, target.getWorkContour().toString(target.getDurationMillis()));
		assertEquals(statusDate, fixture.project.getStatusDate());
		assertEquals(blockerStart, blocker.getStart());
		assertEquals(blockerEnd, blocker.getEnd());
	}

	@Test
	void clearingLevelingPreservesAssignmentStartEditedByTheUser() {
		Fixture fixture = fixture();
		NormalTask longTask = task(fixture.project, "Long task", 3L);
		NormalTask blocker = task(fixture.project, "Priority work", 1L);
		blocker.setPriority(900);
		long oneDayLater = fixture.project.getEffectiveWorkCalendar().add(
			fixture.project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false);
		blocker.setStart(oneDayLater);
		Assignment target = AssignmentService.getInstance().newAssignment(longTask, fixture.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(blocker, fixture.resource, 1D, 0L, this);
		ResourceLevelingService.Plan plan = new ResourceLevelingService().preview(fixture.project,
			List.of(fixture.resource), new ResourceLevelingService.Options(ResourceLevelingService.Order.PRIORITY_STANDARD,
				false, false, Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, true, false));
		plan.apply();
		long userStart = target.getEffectiveWorkCalendar().add(target.getStart(), CalendarOption.getInstance().getMillisPerDay(), false);
		target.setStart(userStart);
		assertEquals(0L, com.microproject.datatype.Duration.millis(target.getLevelingDelay()));
		assertEquals(userStart, target.getStart());

		new ResourceLevelingService().clear(fixture.project);
		assertEquals(userStart, target.getStart(), "Clear must retain the user's assignment start edit");
		assertTrue(com.microproject.datatype.Duration.millis(target.getDelay()) > 0L);
	}

	/** #3148: from the seventh task on, all tasks were put on the same Saturday when the project started on a Friday. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = {25, 26, 27, 28})
	void twelveOneDayTasksOfOneResourceAreLeveledToOneTaskPerWorkingDay(int startDay) {
		Fixture fixture = fixture();
		fixture.project.setStartDate(com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.DECEMBER, startDay)
			.getTimeInMillis());
		List<NormalTask> tasks = new ArrayList<>();
		for (int index = 0; index < 12; index++) {
			NormalTask task = task(fixture.project, "Task " + index, 1L);
			AssignmentService.getInstance().newAssignment(task, fixture.resource, 1D, 0L, this);
			tasks.add(task);
		}
		fixture.project.recalculate();
		ResourceLevelingService service = new ResourceLevelingService();
		ResourceLevelingService.Plan plan = service.preview(fixture.project, List.of(fixture.resource), wholeTaskOptions());
		assertTrue(plan.isComplete());
		plan.apply();

		java.time.LocalDate day = java.time.LocalDate.of(2026, 12, startDay);
		List<java.time.LocalDate> expected = new ArrayList<>();
		for (; expected.size() < 12; day = day.plusDays(1))
			if (day.getDayOfWeek().getValue() < 6) expected.add(day);
		assertEquals(expected, tasks.stream().map(task -> java.time.Instant.ofEpochMilli(task.getStart())
			.atZone(java.time.ZoneOffset.UTC).toLocalDate()).sorted().toList());
	}

	/** #4221: two tasks that leveling may not move hold one resource at the same time. */
	@ParameterizedTest
	@CsvSource({ "MSO,DAY,FIXED_BY_CONSTRAINT", "MSO,HOUR,FIXED_BY_CONSTRAINT", "MFO,DAY,FIXED_BY_CONSTRAINT",
		"ALAP,DAY,FIXED_BY_CONSTRAINT", "MANUAL,DAY,MANUALLY_SCHEDULED", "MANUAL,MONTH," })
	void fixedTasksThatOverloadAResourceStayUnresolvedAndKeepTheirDates(String kind, ResourceLevelingService.Sensitivity sensitivity,
			ResourceLevelingService.ConflictReason reason) {
		Fixture f = fixture();
		NormalTask first = task(f.project, "First", 1L);
		NormalTask second = task(f.project, "Second", 1L);
		for (NormalTask task : List.of(first, second)) {
			AssignmentService.getInstance().newAssignment(task, f.resource, 1D, 0L, this);
			fix(task, kind);
		}
		f.project.recalculate();
		assertTrue(first.getStart() < second.getEnd() && second.getStart() < first.getEnd(), "the two tasks overlap");
		f.project.markSaved();
		f.project.getUndoController().clear();
		long[] before = dates(first, second);
		long revision = f.project.getMutationState().revision();
		var options = new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD, false, true,
			Long.MIN_VALUE, Long.MAX_VALUE, false, sensitivity, false, false);

		var plan = new ResourceLevelingService().preview(f.project, List.of(f.resource), options);

		assertEquals(reason == null ? List.of() : List.of(new ResourceLevelingService.Conflict(f.resource, first, reason),
			new ResourceLevelingService.Conflict(f.resource, second, reason)), plan.unresolved());
		assertEquals(reason == null, plan.isComplete(), "a month has room for both");
		assertFalse(plan.hasChanges());
		plan.apply(f.project.getUndoController().getEditSupport());
		assertArrayEquals(before, dates(first, second));
		assertEquals(revision, f.project.getMutationState().revision());
		assertFalse(f.project.needsSaving());
		assertFalse(f.project.getUndoController().canUndo());
	}

	private static void fix(NormalTask task, String kind) {
		Project project = task.getOwningProject();
		if (kind.equals("MANUAL")) {
			task.setManuallyScheduled(true);
			return;
		}
		ConstraintType.Kind constraint = ConstraintType.Kind.valueOf(kind);
		task.setScheduleConstraint(constraint, constraint == ConstraintType.Kind.MFO ? task.getEnd()
			: constraint == ConstraintType.Kind.MSO ? project.getStart() : 0L);
	}

	@Test
	void fixedConflictsUseDatedHourlyCapacityAndRequestedRange() throws Exception {
		Fixture f = fixture();
		DatedPeriodBookings bookings = datedPeriodBookings(f, 1D);
		for (Assignment assignment : List.of(bookings.first(), bookings.second())) {
			NormalTask task = (NormalTask) assignment.getTask();
			task.setScheduleConstraint(ConstraintType.Kind.MSO, task.getStart());
		}
		f.project.recalculate();
		long morning = bookings.morning(), hour = bookings.hour();
		assertEquals(morning + hour, bookings.first().getStart());
		assertEquals(morning + hour, bookings.second().getStart());
		long[] original = dates((NormalTask) bookings.first().getTask(), (NormalTask) bookings.second().getTask());
		var service = new ResourceLevelingService();
		assertTrue(previewAt(service, f, ResourceLevelingService.Sensitivity.DAY).isComplete(), "daily 5h capacity exceeds 1.5h load");
		var before = new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD, false, true,
			morning + hour, morning + 2L * hour, false, ResourceLevelingService.Sensitivity.HOUR, false, false);
		assertTrue(service.preview(f.project, null, before).isComplete(), "60% fits 100% before the cutover");
		var after = new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD, false, true,
			morning + 2L * hour, morning + 3L * hour, false, ResourceLevelingService.Sensitivity.HOUR, false, false);
		var plan = service.preview(f.project, null, after);
		assertEquals(Set.of(bookings.first().getTask(), bookings.second().getTask()), plan.unresolved().stream()
			.map(ResourceLevelingService.Conflict::task).collect(Collectors.toSet()), "60% exceeds 50% after the cutover");
		assertTrue(plan.unresolved().stream().allMatch(conflict -> conflict.reason() == ResourceLevelingService.ConflictReason.FIXED_BY_CONSTRAINT));
		assertFalse(plan.hasChanges());
		assertArrayEquals(original, dates((NormalTask) bookings.first().getTask(), (NormalTask) bookings.second().getTask()));
	}

	@Test
	void aMovableTaskStillAvoidsFixedTasksThatOverloadTheResource() {
		Fixture f = fixture();
		NormalTask movable = task(f.project, "Movable", 1L);
		NormalTask first = task(f.project, "First", 1L);
		NormalTask second = task(f.project, "Second", 1L);
		AssignmentService.getInstance().newAssignment(movable, f.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(first, f.resource, 1D, 0L, this);
		fix(first, "MSO");
		fix(second, "MSO");
		f.project.recalculate();
		var service = new ResourceLevelingService();
		var alone = service.preview(f.project, List.of(f.resource), wholeTaskOptions());
		assertTrue(alone.isComplete(), "one fixed task is avoided");
		assertEquals(List.of(movable), alone.changes().stream().map(ResourceLevelingService.Change::task).toList());

		AssignmentService.getInstance().newAssignment(second, f.resource, 1D, 0L, this);
		f.project.recalculate();
		var plan = service.preview(f.project, List.of(f.resource), wholeTaskOptions());
		assertEquals(alone.changes(), plan.changes(), "the movable task goes to the same place");
		assertEquals(Set.of(first, second), plan.unresolved().stream()
			.map(ResourceLevelingService.Conflict::task).collect(Collectors.toSet()));
		long[] fixed = dates(first, second);
		plan.apply();
		assertEquals(plan.changes().getFirst().projectedStart(), movable.getStart());
		assertTrue(movable.getStart() >= first.getEnd());
		assertArrayEquals(fixed, dates(first, second));
	}

	@Test
	void onlyFixedTasksThatReallyMeetOnTheResourceAreUnresolved() {
		Fixture f = fixture();
		ResourceImpl other = f.project.getResourcePool().newResourceInstance();
		other.setName("Other");
		var calendar = f.project.getEffectiveWorkCalendar();
		long day = CalendarOption.getInstance().getMillisPerDay();
		NormalTask monday = task(f.project, "First day", 1L);
		NormalTask elsewhere = task(f.project, "Other resource", 1L);
		NormalTask later = task(f.project, "Later", 1L);
		NormalTask half = task(f.project, "Half time", 1L);
		NormalTask otherHalf = task(f.project, "Other half", 1L);
		NormalTask done = task(f.project, "Done", 1L);
		AssignmentService.getInstance().newAssignment(monday, f.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(elsewhere, other, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(later, f.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(done, f.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(half, f.resource, 0.5D, 0L, this);
		AssignmentService.getInstance().newAssignment(otherHalf, f.resource, 0.5D, 0L, this);
		for (NormalTask task : List.of(monday, elsewhere, done)) fix(task, "MSO");
		later.setScheduleConstraint(ConstraintType.Kind.MSO, calendar.add(f.project.getStart(), 3L * day, false));
		for (NormalTask task : List.of(half, otherHalf))
			task.setScheduleConstraint(ConstraintType.Kind.MSO, calendar.add(f.project.getStart(), 5L * day, false));
		done.setPercentComplete(1D);
		f.project.recalculate();
		assertEquals(monday.getStart(), done.getStart());
		assertEquals(half.getStart(), otherHalf.getStart());
		var service = new ResourceLevelingService();
		assertTrue(service.preview(f.project, null, wholeTaskOptions()).isComplete());

		// A date range looks only at the periods inside it.
		NormalTask long1 = task(f.project, "Long", 5L);
		AssignmentService.getInstance().newAssignment(long1, f.resource, 1D, 0L, this);
		fix(long1, "MSO");
		f.project.recalculate();
		var all = service.preview(f.project, null, wholeTaskOptions());
		assertEquals(Set.of(monday, later, long1), all.unresolved().stream()
			.map(ResourceLevelingService.Conflict::task).collect(Collectors.toSet()));
		long rangeStart = calendar.add(f.project.getStart(), 2L * day, false);
		var second = new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD, false, true,
			rangeStart, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, false, false);
		assertEquals(Set.of(later, long1), service.preview(f.project, null, second).unresolved().stream()
			.map(ResourceLevelingService.Conflict::task).collect(Collectors.toSet()));
		var between = new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD, false, true,
			rangeStart, calendar.add(rangeStart, day / 2L, true), false, ResourceLevelingService.Sensitivity.DAY, false, false);
		assertTrue(service.preview(f.project, null, between).isComplete(), "nobody else works on the third day");
	}

	@Test
	void aFixedTaskReportsOnlyOverloadsOfItsRemainingWork() {
		Fixture f = fixture();
		NormalTask started = task(f.project, "Started", 2L);
		NormalTask past = task(f.project, "First day", 1L);
		AssignmentService.getInstance().newAssignment(started, f.resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(past, f.resource, 1D, 0L, this);
		fix(started, "MSO");
		fix(past, "MSO");
		started.setPercentComplete(0.5D);
		f.project.recalculate();
		var plan = new ResourceLevelingService().preview(f.project, List.of(f.resource), wholeTaskOptions());
		assertEquals(List.of(new ResourceLevelingService.Conflict(f.resource, past,
			ResourceLevelingService.ConflictReason.FIXED_BY_CONSTRAINT)), plan.unresolved());
	}

	@Test
	void fixedConflictsFollowTheSelectedTasks() {
		Fixture f = fixture();
		NormalTask first = task(f.project, "First", 1L);
		NormalTask second = task(f.project, "Second", 1L);
		NormalTask free = task(f.project, "Unassigned", 1L);
		for (NormalTask task : List.of(first, second)) {
			AssignmentService.getInstance().newAssignment(task, f.resource, 1D, 0L, this);
			fix(task, "MSO");
		}
		f.project.recalculate();
		var service = new ResourceLevelingService();
		assertEquals(List.of(new ResourceLevelingService.Conflict(f.resource, first,
			ResourceLevelingService.ConflictReason.FIXED_BY_CONSTRAINT)),
			service.previewSelectedTasks(f.project, null, wholeTaskOptions(), List.of(first)).unresolved());
		assertTrue(service.previewSelectedTasks(f.project, null, wholeTaskOptions(), List.of(free)).isComplete());
	}

	@Test
	void aFixedTaskConflictsWithASavedBookingButTheBookingIsNotReported() {
		ResourcePool pool = ResourcePool.createRourcePool("fixed-booking", new DataFactoryUndoController());
		Project closed = Project.createProject(pool, new DataFactoryUndoController());
		closed.initialize(false, false);
		Project live = Project.createProject(pool, new DataFactoryUndoController());
		live.initialize(false, false);
		pool.addProject(closed);
		pool.addProject(live);
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Shared engineer");
		NormalTask booking = task(closed, "Saved booking", 1L);
		NormalTask otherBooking = task(closed, "Other saved booking", 1L);
		NormalTask mine = task(live, "Mine", 1L);
		for (NormalTask task : List.of(booking, otherBooking, mine))
			AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		closed.recalculate();
		live.recalculate();
		pool.removeProject(closed);
		closed.disconnect();
		closed.setGroupDirty(false);
		long revision = closed.getMutationState().revision();
		long[] bookings = dates(booking, otherBooking);
		var service = new ResourceLevelingService();
		var movable = service.preview(live, List.of(resource), wholeTaskOptions());
		assertTrue(movable.isComplete(), "two saved bookings are not this plan's conflict");
		assertEquals(List.of(mine), movable.changes().stream().map(ResourceLevelingService.Change::task).toList());

		fix(mine, "MSO");
		live.recalculate();
		var plan = service.preview(live, List.of(resource), wholeTaskOptions());
		assertEquals(List.of(new ResourceLevelingService.Conflict(resource, mine,
			ResourceLevelingService.ConflictReason.FIXED_BY_CONSTRAINT)), plan.unresolved());
		assertFalse(plan.hasChanges());
		assertArrayEquals(bookings, dates(booking, otherBooking));
		assertFalse(closed.isDirty());
		assertEquals(revision, closed.getMutationState().revision());
	}

	/** Files keep their own task numbers, so two open documents of one resource pool can use the same one. */
	@Test
	void fixedTasksOfTwoDocumentsWithTheSameUniqueIdAreBothUnresolved() {
		ResourcePool pool = ResourcePool.createRourcePool("same-task-id", new DataFactoryUndoController());
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Shared engineer");
		List<NormalTask> tasks = new ArrayList<>();
		for (String name : List.of("First", "Second")) {
			Project project = Project.createProject(pool, new DataFactoryUndoController());
			project.initialize(false, false);
			pool.addProject(project);
			NormalTask task = task(project, name, 1L);
			task.setUniqueId(7L);
			AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
			fix(task, "MSO");
			project.recalculate();
			tasks.add(task);
		}
		assertTrue(tasks.get(0).getStart() < tasks.get(1).getEnd() && tasks.get(1).getStart() < tasks.get(0).getEnd());

		var plan = new ResourceLevelingService().preview(List.of(resource), wholeTaskOptions());

		assertEquals(2, plan.unresolved().size());
		for (NormalTask task : tasks)
			assertEquals(1L, plan.unresolved().stream().filter(conflict -> conflict.task() == task
				&& conflict.reason() == ResourceLevelingService.ConflictReason.FIXED_BY_CONSTRAINT).count(), task.getName());
	}

	@Test
	void zeroCapacityReportsPositiveWorkWithoutMovingItOrFlaggingUnrelatedTasks() {
		var f = fixture();
		var real = task(f.project, "Work that cannot fit", 1L);
		var unassigned = task(f.project, "No assignment", 1L);
		var completed = task(f.project, "Done", 1L);
		var milestone = task(f.project, "No work", 0L);
		var as = AssignmentService.getInstance();
		var needed = as.newAssignment(real, f.resource, 1D, 0L, this);
		as.newAssignment(completed, f.resource, 1D, 0L, this);
		as.newAssignment(milestone, f.resource, 1D, 0L, this);
		completed.setPercentComplete(1D);
		f.resource.setMaximumUnits(0D);
		f.project.recalculate();
		var service = new ResourceLevelingService();
		var options = wholeTaskOptions();
		long start = real.getStart(), finish = real.getEnd(), work = needed.getWork(null);
		long rev = f.project.getMutationState().revision();
		assertTrue(work > 0L);
		assertEquals(0L, milestone.getRemainingWork()); assertEquals(0L, completed.getRemainingWork());
		var plan = service.preview(f.project, List.of(f.resource), options);
		assertFalse(plan.isComplete()); assertFalse(plan.hasChanges());
		assertEquals(List.of(new ResourceLevelingService.Conflict(f.resource, real,
			ResourceLevelingService.ConflictReason.NO_LATER_CAPACITY)), plan.unresolved());
		assertEquals(start, real.getStart()); assertEquals(finish, real.getEnd());
		assertEquals(work, needed.getWork(null)); assertEquals(rev, f.project.getMutationState().revision());
		assertTrue(service.previewSelectedTasks(f.project,List.of(f.resource),options,List.of(unassigned)).isComplete());
		var future = new ResourceLevelingService.Options(options.order(),false,false,
			finish,Long.MAX_VALUE,false,options.sensitivity(),false,false);
		assertTrue(service.preview(f.project,List.of(f.resource),future).isComplete());
		var slice = new ResourceLevelingService.Options(options.order(),false,false,
			start,start + 3_600_000L,false,options.sensitivity(),false,false);
		assertFalse(service.preview(f.project,List.of(f.resource),slice).isComplete(),
			"the first planned working hour remains infeasible");
		f.resource.setBookingTypeKind(BookingType.Kind.PROPOSED);
		assertTrue(service.preview(f.project,List.of(f.resource),options).isComplete());
		f.resource.setBookingTypeKind(BookingType.Kind.COMMITTED);
		f.resource.setResourceType(ResourceType.Kind.MATERIAL.code());
		assertTrue(service.preview(f.project,List.of(f.resource),options).isComplete());
	}

	@Test
	void aScalarIsNotAnEmptyDayAndAnActualPrefixIsNotRemainingDemand() {
		var f=fixture(); var project=f.project();
		var task=task(project,"Partly complete",2L);
		var a=AssignmentService.getInstance().newAssignment(task,f.resource(),1D,0L,this);
		project.recalculate();
		long start=a.getStart(), oneHour=3_600_000L, work=a.getWork(null);
		task.setPercentComplete(.5D);
		f.resource().setMaximumUnits(0D);
		var service=new ResourceLevelingService();
		var firstHour=new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD,false,false,
			start,start+oneHour,false,ResourceLevelingService.Sensitivity.HOUR,false,false);
		assertEquals(0L,a.knownRemainingWorkIn(start,start+oneHour).orElseThrow());
		assertTrue(service.preview(project,List.of(f.resource()),firstHour).isComplete(),"actual hours must not be flagged");
		a.restoreImportedAggregateWork(new Assignment.ImportedAggregateWork(work,work/2,work/2,0));
		assertTrue(a.knownRemainingWorkIn(start,start+oneHour).isEmpty());
		var expected=new ResourceLevelingService.Conflict(f.resource(),task,
			ResourceLevelingService.ConflictReason.UNKNOWN_REMAINING_DISTRIBUTION);
		assertEquals(List.of(expected),service.preview(project,List.of(f.resource()),firstHour).unresolved());
		assertEquals(work/2,a.knownRemainingWorkIn(a.getStart(),a.getEnd()).orElseThrow());
		assertEquals(ResourceLevelingService.ConflictReason.NO_LATER_CAPACITY,
			service.preview(project,List.of(f.resource()),wholeTaskOptions()).unresolved().getFirst().reason());
		a.restoreImportedAggregateWork(new Assignment.ImportedAggregateWork(work,null,null,0));
		assertTrue(a.knownRemainingWorkIn(a.getStart(),a.getEnd()).isEmpty(),"source omits actual and remaining");
		assertEquals(List.of(expected),service.preview(project,List.of(f.resource()),wholeTaskOptions()).unresolved());
		a.restoreImportedAggregateWork(new Assignment.ImportedAggregateWork(work,work,0L,0));
		assertEquals(0L,a.knownRemainingWorkIn(start,start+oneHour).orElseThrow());
		assertTrue(service.preview(project,List.of(f.resource()),firstHour).isComplete());
	}

	private Fixture fixture() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("leveling-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Engineer");
		return new Fixture(project, resource);
	}

	private static ResourceLevelingService.Options wholeTaskOptions() {
		return new ResourceLevelingService.Options(ResourceLevelingService.Order.STANDARD, false, true,
			Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, false, false);
	}

	private NormalTask task(Project project, String name, long days) {
		NormalTask task = new NormalTask(project);
		task.setName(name);
		task.setManuallyScheduled(false);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(days * CalendarOption.getInstance().getMillisPerDay());
		return task;
	}

	private record Fixture(Project project, ResourceImpl resource) {
	}

	private static final class ThrowingClearTask extends NormalTask {
		private boolean failAfterClear;
		private ThrowingClearTask(Project project) { super(project); }
		@Override public boolean clearLevelingGeneratedSplits(Object eventSource) {
			boolean changed = super.clearLevelingGeneratedSplits(eventSource);
			if (failAfterClear) throw new IllegalStateException("injected clear failure");
			return changed;
		}
	}

	private static final class ThrowingApplySplitTask extends NormalTask {
		private boolean failAfterSplit;
		private ThrowingApplySplitTask(Project project) { super(project); }
		@Override public void splitForLeveling(Object eventSource, long from, long to) {
			super.splitForLeveling(eventSource, from, to);
			if (failAfterSplit) throw new IllegalStateException("injected apply failure");
		}
	}

	private static final class ThrowingRecalculateTask extends NormalTask {
		private final AtomicBoolean failNextRecalculate = new AtomicBoolean();
		private RuntimeException failure;
		private ThrowingRecalculateTask(Project project) { super(project); }
		@Override public void recalculate(Object eventSource) {
			if (failNextRecalculate.compareAndSet(true, false)) throw failure;
			super.recalculate(eventSource);
		}
	}

	private static final class ThrowingDirtyTask extends NormalTask {
		private boolean failNextDirty;
		private ThrowingDirtyTask(Project project) { super(project); }
		@Override public void setDirty(boolean dirty) {
			if (failNextDirty) {
				failNextDirty = false;
				throw new IllegalStateException("injected second assignment failure");
			}
			super.setDirty(dirty);
		}
	}

	private static final class InvariantFailClearTask extends NormalTask {
		private boolean failInvariantAfterClear;
		private InvariantFailClearTask(Project project) { super(project); }
		@Override public boolean clearLevelingGeneratedSplits(Object eventSource) {
			boolean changed = super.clearLevelingGeneratedSplits(eventSource);
			failInvariantAfterClear = true;
			return changed;
		}
		@Override public java.util.List<com.microproject.model.task.TaskSplitInterval> getLevelingTaskSplitIntervals() {
			if (failInvariantAfterClear && super.getLevelingTaskSplitIntervals().isEmpty())
				return java.util.List.of(new com.microproject.model.task.TaskSplitInterval(0L, 1L));
			return super.getLevelingTaskSplitIntervals();
		}
	}
}
