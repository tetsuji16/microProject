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
package com.microproject.model.assignment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Calendar;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.datatype.Duration;
import com.microproject.field.FieldParseException;
import com.microproject.schedule.SchedulingType;
import com.microproject.model.calendar.InvalidCalendarIntersectionException;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.transaction.MultipleTransaction;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/**
 * Regression test for issue #346: the "結果作業時間が無効です" (invalid calendar
 * intersection) dialog used to be raised synchronously inside the scheduling /
 * recalculation path. Because the task's intersection calendar is reset to null
 * on every recompute ({@code AssignmentDetail.invalidateAssignmentCalendar()}),
 * the same invalid state re-triggered the modal alert on every recalc pass, so
 * dismissing it with OK immediately popped it up again — an endless OK-loop that
 * froze the UI.
 *
 * <p>The fix ({@code AssignmentCalendarSupport}) raises the alert at most once
 * per task/session via a one-shot guard and defers the modal to the EDT so it
 * never re-enters the scheduling call stack. This test reproduces the recompute
 * loop and asserts the alert fires exactly once, not repeatedly.
 */
class InvalidIntersectionFreezeTest {

	@AfterEach
	void tearDown() {
		// Restore production behavior and clear the one-shot warning history so
		// the static guard does not leak across tests.
		AssignmentCalendarSupport.resetNotifier();
		AssignmentCalendarSupport.resetWarningHistory();
	}

	@Test
	void invalidIntersectionWarnsAtMostOnceAcrossRecomputeLoop() {
		// Build two disjoint working calendars so intersectWith throws.
		// getStandardBasedInstance() is based on the standard Mon-Fri calendar
		// (all seven week days defined), so getDerivedWeekDay never returns null.
		WorkingCalendar taskCal = WorkingCalendar.getStandardBasedInstance();
		WorkingCalendar resourceCal = WorkingCalendar.getStandardBasedInstance();
		// taskCal works Monday-Wednesday only.
		taskCal.setWeekDay(Calendar.THURSDAY - 1, new WorkDay());
		taskCal.setWeekDay(Calendar.FRIDAY - 1, new WorkDay());
		// resourceCal works Thursday-Friday only.
		resourceCal.setWeekDay(Calendar.MONDAY - 1, new WorkDay());
		resourceCal.setWeekDay(Calendar.TUESDAY - 1, new WorkDay());
		resourceCal.setWeekDay(Calendar.WEDNESDAY - 1, new WorkDay());

		// Precondition: the two calendars genuinely have no intersection, so
		// resolve() throws InvalidCalendarIntersectionException without the guard.
		assertThrows(InvalidCalendarIntersectionException.class,
				() -> taskCal.intersectWith(resourceCal));

		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		task.setWorkCalendar(taskCal);
		resource.setWorkCalendar(resourceCal);

		Assignment assignment = AssignmentService.getInstance()
				.newAssignment(task, resource, 1.0D, 0L, this);

		AtomicInteger alertCount = new AtomicInteger();
		// Override the production notifier (which shows a Swing modal) with a
		// counter so the test is headless-safe and observable.
		Consumer<Task> countingNotifier = t -> alertCount.incrementAndGet();
		AssignmentCalendarSupport.notifier = countingNotifier;

		// Simulate the freeze loop: repeated recalculation that invalidates the
		// cached intersection calendar and re-resolves. Before the fix this
		// re-entered the modal alert on every pass and froze the UI.
		for (int i = 0; i < 20; i++) {
			assignment.invalidateAssignmentCalendar();
			assignment.getEffectiveWorkCalendar();
			if (i == 0) {
				assertTrue(task.isInvalidIntersectionCalendar(),
						"the task indicator must expose an invalid intersection when first detected");
			}
		}

		assertTrue(task.isIgnoreResourceCalendar(),
				"an invalid intersection must persist the MS Project-compatible ignore-resource-calendar choice");
		assertEquals(task.getEffectiveWorkCalendar(), assignment.getEffectiveWorkCalendar(),
				"after the warning, the assignment must use the task calendar and remain schedulable");
		assertEquals(1, alertCount.get(),
				"the invalid-intersection alert must fire exactly once per task/session, not in a loop");
	}

	@Test
	void invalidIntersectionDuringImportUsesTheFallbackWithoutAModalAlert() {
		WorkingCalendar taskCal = WorkingCalendar.getStandardBasedInstance();
		WorkingCalendar resourceCal = WorkingCalendar.getStandardBasedInstance();
		taskCal.setWeekDay(Calendar.THURSDAY - 1, new WorkDay());
		taskCal.setWeekDay(Calendar.FRIDAY - 1, new WorkDay());
		resourceCal.setWeekDay(Calendar.MONDAY - 1, new WorkDay());
		resourceCal.setWeekDay(Calendar.TUESDAY - 1, new WorkDay());
		resourceCal.setWeekDay(Calendar.WEDNESDAY - 1, new WorkDay());

		Project project = createProject();
		NormalTask task = createTask(project);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		task.setWorkCalendar(taskCal);
		resource.setWorkCalendar(resourceCal);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this);
		AtomicInteger alertCount = new AtomicInteger();
		AssignmentCalendarSupport.notifier = ignored -> alertCount.incrementAndGet();

		Environment.setImporting(true);
		try {
			assignment.getEffectiveWorkCalendar();
		} finally {
			Environment.setImporting(false);
		}

		assertTrue(task.isIgnoreResourceCalendar());
		assertEquals(task.getEffectiveWorkCalendar(), assignment.getEffectiveWorkCalendar());
		assertEquals(0, alertCount.get(), "startup/import repair must not show a modal error");
	}

	@ParameterizedTest
	@CsvSource({ "resourceNames,4,false", "resourceNames,8,false", "resourceInitials,4,false",
			"resourceInitials,8,false", "resourceNames,8,true", "resourceInitials,8,true" })
	void recordedWorkPreviewDoesNotSelectIgnoreOrWarn(String field, int actualHours, boolean explicitIgnore)
			throws Exception {
		long hour = 3_600_000L;
		long monday = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Calendar preview", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStart(monday);
		project.setStartConstraint(monday);
		WorkingCalendar taskCal = WorkingCalendar.getStandardBasedInstance();
		WorkingCalendar resourceCal = WorkingCalendar.getStandardBasedInstance();
		for (int day = Calendar.MONDAY; day <= Calendar.WEDNESDAY; day++)
			resourceCal.setWeekDay(day - 1, new WorkDay());
		for (int day = Calendar.THURSDAY; day <= Calendar.FRIDAY; day++)
			taskCal.setWeekDay(day - 1, new WorkDay());
		assertThrows(InvalidCalendarIntersectionException.class, () -> taskCal.intersectWith(resourceCal));
		var resource = pool.createScriptedResource();
		resource.setName("R");
		resource.setInitials("RR");
		resource.setWorkCalendar(resourceCal);
		var task = project.createScriptedTask();
		task.setWorkCalendar(taskCal);
		task.setIgnoreResourceCalendar(explicitIgnore);
		task.getCurrentSchedule().setStart(monday);
		task.setSchedulingType(SchedulingType.Kind.FIXED_WORK);
		task.setEffortDriven(true);
		task.setDuration(Duration.setAsDays(80 * hour));
		task.setWork(80 * hour);
		project.recalculate();
		task.setActualWork(actualHours * hour, null);
		project.recalculate();
		undo.clear();
		task.setDirty(false);
		project.setGroupDirty(false);
		var prior = task.getAssignments().getFirst();
		long revision = project.getMutationState().revision();
		long stop = task.getStop();
		long end = task.getEnd();
		var alerts = new AtomicInteger();
		AssignmentCalendarSupport.notifier = ignored -> alerts.incrementAndGet();
		boolean initials = "resourceInitials".equals(field);
		String text = initials ? "RR" : "R[50%]";
		if (explicitIgnore)
			task.validateInitialResourceText("Field." + field, text);
		else
			assertThrows(FieldParseException.class, () -> task.validateInitialResourceText("Field." + field, text));
		assertEquals(explicitIgnore, task.isIgnoreResourceCalendar());
		assertEquals(0, alerts.get());
		assertEquals(revision, project.getMutationState().revision());
		assertSame(prior, task.getAssignments().getFirst());
		assertFalse(task.isDirty());
		assertFalse(project.isGroupDirty());
		assertFalse(undo.canUndo());
		if (explicitIgnore) {
			if (initials) task.setResourceInitials(text);
			else task.setResourceNames(text);
			project.recalculate();
			assertEquals(1, task.getRealAssignments().size());
		} else {
			if (initials) assertThrows(FieldParseException.class, () -> task.setResourceInitials(text));
			else assertThrows(FieldParseException.class, () -> task.setResourceNames(text));
			assertEquals(revision, project.getMutationState().revision());
			assertSame(prior, task.getAssignments().getFirst());
			assertEquals(end, task.getEnd());
			assertFalse(task.isDirty());
			assertFalse(project.isGroupDirty());
			assertFalse(undo.canUndo());
		}
		assertEquals(explicitIgnore, task.isIgnoreResourceCalendar());
		assertEquals(0, alerts.get());
		assertEquals(stop, task.getStop());
		assertEquals(80 * hour, task.getWork(null));
		assertEquals(actualHours * hour, task.getActualWork(null));
		assertEquals((80 - actualHours) * hour, task.getRemainingWork(null));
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
		return task;
	}
}
