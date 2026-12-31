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
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkWeek;
import com.microproject.model.calendar.WorkWeekPeriod;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.schedule.SchedulingType;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #4037: a dated work week stays in the assignment and baseline calendars through MPO. */
class MpoDatedWorkWeekIntersectionTest {
	private static final long HOUR = 3_600_000L;
	/** Monday 2030-06-03; both workers take Tuesday off, the second one also the following Monday. */
	private static final long MONDAY = Instant.parse("2030-06-03T00:00:00Z").toEpochMilli();
	private static final long TUESDAY = Instant.parse("2030-06-04T00:00:00Z").toEpochMilli();
	private static final long WEDNESDAY = Instant.parse("2030-06-05T00:00:00Z").toEpochMilli();
	/** After the task, so that the replacement preserves the schedule. */
	private static final long NEXT_MONDAY = Instant.parse("2030-06-10T00:00:00Z").toEpochMilli();

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path directory;

	@Test void replacementUndoRedoAndBaselineKeepTheClosureThroughSaveAndReopen() throws Exception {
		// Creation and loading publish a global resource pool; restore the predecessor.
		var globalPool = ResourcePool.class.getDeclaredField("globalPool");
		globalPool.setAccessible(true);
		var previousPool = globalPool.get(null);
		try {
			exercise();
		} finally {
			globalPool.set(null, previousPool);
		}
	}

	private void exercise() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Resources", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setLocal(true);
		opened.open(project);
		Project restored = null;
		try {
			long start = MONDAY + 8 * HOUR;
			project.setStart(start);
			project.setStartConstraint(start);
			var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName("Span the closure");
			task.setUniqueId(80001L);
			task.setWorkCalendar(WorkingCalendar.getStandardBasedInstance());
			task.setIgnoreResourceCalendar(false);
			task.getCurrentSchedule().setStart(start);
			task.setDuration(16 * HOUR);
			task.setSchedulingType(SchedulingType.Kind.FIXED_UNITS);
			task.setEffortDriven(false);
			var source = worker(pool, 80011L, "First worker", closedOn(TUESDAY));
			var target = worker(pool, 80012L, "Second worker", closedOn(TUESDAY, NEXT_MONDAY));
			var open = worker(pool, 80013L, "Open worker", WorkingCalendar.getStandardBasedInstance());
			var service = AssignmentService.getInstance();
			var booking = service.newAssignment(task, source, 1D, 0L, this);
			project.recalculate();
			assertClosed(booking.getEffectiveWorkCalendar(), 8 * HOUR);
			assertEquals(WEDNESDAY + 17 * HOUR, booking.getFinish());
			// A worker who is available on the closed day would change the working days.
			assertThrows(AssignmentService.ReplacementCannotPreserveException.class,
				() -> service.replaceAssignment(booking, java.util.List.of(open), this, true));
			undo.clear();
			var replacement = service.replaceAssignment(booking, java.util.List.of(target), this, true).getFirst();
			assertClosed(replacement.getEffectiveWorkCalendar(), 0L);
			assertEquals(WEDNESDAY + 17 * HOUR, replacement.getFinish());
			undo.undo();
			assertSame(booking, task.findAssignment(source));
			assertClosed(booking.getEffectiveWorkCalendar(), 8 * HOUR);
			assertEquals(WEDNESDAY + 17 * HOUR, booking.getFinish());
			undo.redo();
			assertSame(replacement, task.findAssignment(target));
			assertClosed(replacement.getEffectiveWorkCalendar(), 0L);
			assertEquals(WEDNESDAY + 17 * HOUR, replacement.getFinish());
			project.saveCurrentToSnapshot(Snapshottable.BASELINE, false, java.util.List.of(task));
			assertClosed(savedCalendar(task), 0L);
			var file = directory.resolve("closure.mpo");
			var writer = new MpoFileImporter();
			writer.setProject(project);
			writer.setFileName(file.toString());
			writer.exportFile();
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.setFileName(file.toString());
			reader.importFile();
			restored = opened.open(reader.getProject());
			var loaded = (NormalTask) restored.findByUniqueId(task.getUniqueId());
			assertNotNull(loaded);
			assertClosed(savedCalendar(loaded), 0L);
			var current = (Assignment) loaded.getAssignments().iterator().next();
			assertClosed(current.getEffectiveWorkCalendar(), 0L);
			assertEquals(WEDNESDAY + 17 * HOUR, current.getFinish());
		} finally {
			if (restored != null) restored.dispose();
			project.dispose();
		}
	}

	private static ResourceImpl worker(ResourcePool pool, long id, String name, WorkingCalendar calendar) {
		var resource = pool.newResourceInstance();
		resource.setUniqueId(id);
		resource.setName(name);
		resource.setWorkCalendar(calendar);
		return resource;
	}

	private static WorkCalendar savedCalendar(NormalTask task) {
		var baseline = (TaskSnapshot) task.getSnapshot(Snapshottable.BASELINE);
		var profiles = baseline.captureBaselineProfiles(task, Snapshottable.BASELINE);
		assertEquals(1, profiles.size());
		return profiles.getFirst().calendarCopy();
	}

	private static WorkingCalendar closedOn(long... days) {
		var calendar = WorkingCalendar.getStandardBasedInstance();
		var off = new WorkDay();
		off.getWorkingHours().setNonWorking();
		for (long day : days) {
			var week = new WorkWeek();
			for (int i = 0; i < WorkWeek.DAYS_IN_WEEK; i++) week.setWeekDay(i, off.clone());
			calendar.addOrReplaceWorkWeekPeriod(new WorkWeekPeriod("Closure " + day, day, day, week));
		}
		return calendar;
	}

	private static void assertClosed(WorkCalendar calendar, long nextMondayDuration) {
		assertEquals(8 * HOUR, duration(calendar, MONDAY));
		assertEquals(0L, duration(calendar, TUESDAY));
		assertEquals(8 * HOUR, duration(calendar, WEDNESDAY));
		assertEquals(nextMondayDuration, duration(calendar, NEXT_MONDAY));
	}

	private static long duration(WorkCalendar calendar, long day) {
		return calendar.getConcreteInstance().getWorkDay(day).getDuration();
	}
}
