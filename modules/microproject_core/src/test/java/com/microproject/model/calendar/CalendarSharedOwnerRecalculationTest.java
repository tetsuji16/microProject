/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.model.calendar;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;

/** Weak calendar backlinks must still deliver a base-calendar edit to every live owner. */
class CalendarSharedOwnerRecalculationTest {
	private record Owner(Project project, NormalTask task, Assignment assignment, WorkingCalendar derived) { }

	@Test void bothLiveProjectsRecalculateAfterClosedCalendarOwnerCollected() throws Exception {
		var poolField = ResourcePool.class.getDeclaredField("globalPool");
		poolField.setAccessible(true);
		Object previousPool = poolField.get(null);
		var service = CalendarService.getInstance();
		var base = WorkingCalendar.getStandardBasedInstance();
		base.setName("Shared calendar lifetime control");
		Owner first = null, second = null;
		try {
			var closed = closedOwner(base);
			first = owner(base, "first-live");
			second = owner(base, "second-live");
			assertNotSame(first.project().getResourcePool(), second.project().getResourcePool());
			long until = System.nanoTime() + Duration.ofSeconds(10).toNanos();
			while (closed.stream().anyMatch(ref -> ref.get() != null) && System.nanoTime() < until) {
				System.gc();
				Thread.sleep(100);
			}
			assertTrue(closed.stream().allMatch(ref -> ref.get() == null),
				"Closed private project and derived calendar must not be retained by the shared base");
			assertTrue(first.derived().getObjectsUsing().contains(first.project()));
			assertTrue(second.derived().getObjectsUsing().contains(second.project()));
			assertDates(List.of(first, second), time(19, 17)); // Fri + Mon, two 8-hour working days.
			first.project().getUndoController().clear();
			second.project().getUndoController().clear();

			var scratch = service.makeScratchCopy(base);
			var hours = new WorkingHours();
			hours.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
			hours.setInterval(1, WorkingHours.hourTime(13), WorkingHours.hourTime(17));
			var saturday = new WorkDay();
			saturday.setWorkingHours(hours);
			scratch.setWeekDay(Calendar.SATURDAY - 1, saturday);
			long revision1 = first.project().getMutationState().revision();
			long revision2 = second.project().getMutationState().revision();
			assertTrue(service.commitCalendars(Map.of(base, scratch), first.project().getUndoController().getEditSupport()));
			assertEquals(revision1 + 1, first.project().getMutationState().revision());
			assertEquals(revision2 + 1, second.project().getMutationState().revision());
			assertDates(List.of(first, second), time(17, 17)); // Both live schedules now end Saturday.
			assertTrue(first.project().getUndoController().canUndo());
			assertFalse(second.project().getUndoController().canUndo(), "History belongs to the editing document");
			first.project().getUndoController().undo();
			assertDates(List.of(first, second), time(19, 17));
			first.project().getUndoController().redo();
			assertDates(List.of(first, second), time(17, 17));
			Reference.reachabilityFence(first);
			Reference.reachabilityFence(second);
		} finally {
			try {
				if (first != null) first.project().dispose();
			} finally {
				try {
					if (second != null) second.project().dispose();
				} finally {
					poolField.set(null, previousPool);
				}
			}
		}
	}

	@Test void anonymousCalendarEditKeepsIdentityAndHistoryLocal() throws Exception {
		var service = CalendarService.getInstance();
		var calendar = WorkingCalendar.getStandardBasedInstance();
		calendar.setName(null);
		calendar.setId(6);
		var controller = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("edit", controller), controller);
		var otherController = new DataFactoryUndoController();
		var other = Project.createProject(ResourcePool.createRourcePool("other", otherController), otherController);
		try {
			project.initialize(false, false);
			project.setWorkCalendar(calendar);
			other.initialize(false, false);
			var dependent = WorkingCalendar.getInstanceBasedOn(calendar);
			var unrelated = WorkingCalendar.getStandardBasedInstance();
			other.setWorkCalendar(unrelated);
			long revision = other.getMutationState().revision();
			var undo = project.getUndoController();
			undo.clear();
			assertMonday(project, calendar, dependent, 8);
			var scratch = service.makeScratchCopy(calendar);
			scratch.setWeekDayNonWorking(Calendar.MONDAY);
			assertTrue(service.commitCalendars(Map.of(calendar, scratch), undo.getEditSupport()));
			assertMonday(project, calendar, dependent, 0);
			undo.undo();
			assertMonday(project, calendar, dependent, 8);
			undo.redo();
			assertMonday(project, calendar, dependent, 0);
			assertEquals(revision, other.getMutationState().revision());
			assertSame(unrelated, other.getWorkCalendar());
			assertEquals(8 * 3_600_000L, unrelated.compare(time(19, 17), time(19, 8), false));
		} finally {
			other.dispose();
			project.dispose();
		}
	}

	private static void assertMonday(Project project, WorkingCalendar calendar,
			WorkingCalendar dependent, int hours) {
		assertSame(calendar, project.getWorkCalendar());
		assertEquals(java.util.Set.of(project), calendar.getObjectsUsing());
		assertNull(calendar.getName());
		assertEquals(6, calendar.getUniqueId());
		assertEquals(6, calendar.getId());
		assertEquals(hours * 3_600_000L, dependent.compare(time(19, 17), time(19, 8), false));
		assertEquals(hours * 3_600_000L, calendar.compare(time(19, 17), time(19, 8), false));
	}

	private static void assertDates(List<Owner> owners, long end) {
		for (Owner owner : owners) {
			assertEquals(end, owner.task().getEnd(), owner.task().getName() + " task");
			assertEquals(end, owner.assignment().getEnd(), owner.task().getName() + " assignment");
		}
	}

	private List<WeakReference<?>> closedOwner(WorkingCalendar base) {
		var closed = owner(base, "closed");
		var refs = List.<WeakReference<?>>of(new WeakReference<>(closed.project()), new WeakReference<>(closed.derived()));
		closed.project().dispose();
		return refs;
	}

	private Owner owner(WorkingCalendar base, String name) {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool(name, undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var derived = WorkingCalendar.getInstanceBasedOn(base);
		project.setWorkCalendar(derived);
		var resource = pool.newResourceInstance();
		resource.setWorkCalendar(base);
		var task = project.createScriptedTask();
		task.setName(name);
		task.setManuallyScheduled(false);
		task.setWorkCalendar(derived);
		var assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		long friday = time(16, 8);
		task.setScheduleConstraint(ConstraintType.Kind.MSO, friday);
		task.getCurrentSchedule().setStart(friday);
		assignment.setWork(16L * 3_600_000L, null);
		task.setDuration(16L * 3_600_000L);
		project.recalculate();
		return new Owner(project, task, assignment, derived);
	}

	private static long time(int day, int hour) {
		// Future dates keep the expected schedule independent of the execution day's wall clock.
		var calendar = DateTime.calendarInstance(2099, Calendar.OCTOBER, day);
		calendar.set(Calendar.HOUR_OF_DAY, hour);
		return calendar.getTimeInMillis();
	}
}
