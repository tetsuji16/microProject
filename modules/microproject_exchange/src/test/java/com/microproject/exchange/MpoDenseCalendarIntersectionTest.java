/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.schedule.SchedulingType;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class MpoDenseCalendarIntersectionTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2026-11-23T00:00:00Z").toEpochMilli();
	private static final int[] STARTS = {1, 4, 6, 8, 10, 12, 14, 16, 18};
	private static final int[] ENDS = {3, 5, 7, 9, 11, 13, 15, 17, 19};
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path directory;

	private static WorkingCalendar taskCalendar() throws Exception {
		return calendar("Task shifts", new int[][]{{0, 3}, {4, 7}, {8, 11}, {12, 15}, {16, 19}});
	}

	private static WorkingCalendar resourceCalendar(int segments) throws Exception {
		var shifts = new int[][]{{1, 5}, {6, 9}, {10, 13}, {14, 17}, {18, 21}};
		if (segments == 7) shifts[3][1] = 15;
		return calendar("Resource shifts", Arrays.copyOf(shifts, (segments + 1) / 2));
	}

	private static WorkingCalendar calendar(String name, int[][] shifts) throws Exception {
		var hours = new WorkingHours();
		for (int i = 0; i < shifts.length; i++) hours.setInterval(i, shifts[i][0] * HOUR, shifts[i][1] * HOUR);
		var day = new WorkDay();
		day.setWorkingHours(hours);
		var calendar = WorkingCalendar.getInstance();
		calendar.setName(name);
		for (int i = 0; i < 7; i++) calendar.setWeekDay(i, day);
		return calendar;
	}

	private static void assertCalendar(WorkCalendar calendar, int segments) {
		var day = calendar.getConcreteInstance().getWorkDay(MONDAY);
		var ranges = day.getWorkingHours().getIntervals();
		assertEquals(segments, ranges.size());
		for (int i = 0; i < segments; i++) {
			assertEquals(STARTS[i] * HOUR, ranges.get(i).getStart(), "start " + i);
			assertEquals(ENDS[i] * HOUR, ranges.get(i).getEnd(), "end " + i);
		}
		assertEquals((segments + 1L) * HOUR, day.getDuration());
		long end = MONDAY + ENDS[segments - 1] * HOUR;
		assertEquals(end, calendar.add(MONDAY + HOUR, (segments + 1L) * HOUR, true));
		assertEquals((segments + 1L) * HOUR, calendar.compare(end, MONDAY + HOUR, false));
	}

	@ParameterizedTest
	@ValueSource(ints = {6, 7, 8, 9})
	void effectiveDaysAndTheirSnapshotsKeepAllOrderedIntersections(int segments) throws Exception {
		var left = taskCalendar();
		var right = resourceCalendar(segments);
		var intersection = left.intersectWith(right);
		assertCalendar(intersection, segments);
		assertCalendar(right.intersectWith(left), segments);
		var snapshot = intersection.copyForBaselineSnapshot();
		assertCalendar(snapshot, segments);
		intersection.getConcreteInstance().getWorkDay(MONDAY).getWorkingHours().getInterval(segments - 1).setOvertime(true);
		assertFalse(snapshot.getConcreteInstance().getWorkDay(MONDAY).getWorkingHours().getInterval(segments - 1).isOvertime());
	}

	@Test void authoredCalendarsAndMalformedExtendedBaselinesRemainBounded() throws Exception {
		var json = MpoFileImporter.JSON.createObjectNode();
		MpoCalendarJson.writeCalendar(json, taskCalendar().intersectWith(resourceCalendar(9)));
		assertCalendar(MpoCalendarJson.readCalendar(json), 9);
		assertThrows(IOException.class, () -> MpoCalendarJson.readCalendarDefinition(json, "schedule"));
		// Exactly 00:00 and next-day 00:00 are canonical, including the last derived slot.
		var fullDay = (ObjectNode) json.deepCopy();
		var boundarySlots = (ArrayNode) fullDay.path("week").get(1).path("ranges");
		((ObjectNode) boundarySlots.get(0)).put("start", 0L);
		((ObjectNode) boundarySlots.get(8)).put("end", 24 * HOUR);
		var atBoundary = MpoCalendarJson.readCalendar(fullDay).getConcreteInstance().getWeekDay(1);
		assertEquals(16 * HOUR, atBoundary.getDuration());
		assertEquals(0L, atBoundary.getWorkingHours().getInterval(0).getStart());
		assertEquals(24 * HOUR, atBoundary.getWorkingHours().getInterval(8).getEnd());
		for (String damage : List.of("tenth", "duplicate", "sparse", "overlap", "missing",
				"backwards", "raw-midnight", "below-day", "above-day", "min-long", "max-long")) {
			var copy = (ObjectNode) json.deepCopy();
			var ranges = (ArrayNode) copy.path("week").get(1).path("ranges");
			var last = (ObjectNode) ranges.get(8);
			switch (damage) {
				case "tenth" -> ranges.add(last.deepCopy());
				case "duplicate" -> last.put("index", 7);
				case "sparse" -> last.put("index", 50);
				case "overlap" -> last.put("start", 16 * HOUR);
				case "missing" -> last.put("start", -1L);
				case "backwards" -> last.put("end", 17 * HOUR);
				case "raw-midnight" -> last.put("end", 0L);
				case "below-day" -> ((ObjectNode) ranges.get(0)).put("start", -HOUR);
				case "above-day" -> last.put("end", 25 * HOUR);
				case "min-long" -> ((ObjectNode) ranges.get(0)).put("start", Long.MIN_VALUE);
				case "max-long" -> last.put("end", Long.MAX_VALUE);
			}
			assertThrows(IOException.class, () -> MpoCalendarJson.readCalendar(copy), damage);
		}
	}

	@Test void replacementUndoRedoAndBaselineSurviveFileSaveAndReopen() throws Exception {
		// Both creation and loading publish a global resource pool. Restore even a null
		// predecessor after disposing the test documents, including on assertions.
		var globalPool = ResourcePool.class.getDeclaredField("globalPool");
		globalPool.setAccessible(true);
		var previousPool = globalPool.get(null);
		try {
			exerciseReplacementAndMpo();
		} finally {
			globalPool.set(null, previousPool);
		}
	}

	private void exerciseReplacementAndMpo() throws Exception {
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
			task.setName("Verify nine time slots");
			task.setUniqueId(79001L);
			task.setWorkCalendar(taskCalendar());
			task.setIgnoreResourceCalendar(false);
			task.getCurrentSchedule().setStart(start);
			task.setDuration(4 * HOUR);
			task.setSchedulingType(SchedulingType.Kind.FIXED_UNITS);
			task.setEffortDriven(false);
			var source = pool.newResourceInstance();
			source.setUniqueId(79011L);
			source.setName("First worker");
			var target = pool.newResourceInstance();
			target.setUniqueId(79012L);
			target.setName("Second worker");
			var shifts = resourceCalendar(9);
			source.setWorkCalendar(shifts);
			target.setWorkCalendar(shifts);
			var service = AssignmentService.getInstance();
			var booking = service.newAssignment(task, source, 1D, 0L, this);
			project.recalculate();
			assertCalendar(booking.getEffectiveWorkCalendar(), 9);
			assertEquals(4 * HOUR, booking.getWork(null));
			assertEquals(start, booking.getStart());
			assertEquals(MONDAY + 15 * HOUR, booking.getFinish());
			undo.clear();
			var replacement = service.replaceAssignment(booking, List.of(target), this, true).getFirst();
			assertNull(task.findAssignment(source));
			assertCalendar(replacement.getEffectiveWorkCalendar(), 9);
			undo.undo();
			assertSame(booking, task.findAssignment(source));
			assertNull(task.findAssignment(target));
			assertEquals(MONDAY + 15 * HOUR, booking.getFinish());
			undo.redo();
			assertSame(replacement, task.findAssignment(target));
			assertNull(task.findAssignment(source));
			assertEquals(4 * HOUR, replacement.getWork(null));
			assertEquals(MONDAY + 15 * HOUR, replacement.getFinish());
			project.saveCurrentToSnapshot(Snapshottable.BASELINE, false, List.of(task));
			assertSavedProfile(task, target.getUniqueId());
			var file = directory.resolve("nine.mpo");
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
			assertSavedProfile(loaded, target.getUniqueId());
			var current = (Assignment) loaded.getAssignments().iterator().next();
			assertEquals(target.getUniqueId(), current.getResource().getUniqueId());
			assertEquals(4 * HOUR, current.getWork(null));
			assertCalendar(current.getEffectiveWorkCalendar(), 9);
			assertEquals(start, current.getStart());
			assertEquals(MONDAY + 15 * HOUR, current.getFinish());
		} finally {
			if (restored != null) restored.dispose();
			project.dispose();
		}
	}

	private static void assertSavedProfile(NormalTask task, long resourceId) {
		var baseline = (TaskSnapshot) task.getSnapshot(Snapshottable.BASELINE);
		var profiles = baseline.captureBaselineProfiles(task, Snapshottable.BASELINE);
		assertEquals(1, profiles.size());
		assertEquals(resourceId, profiles.getFirst().resourceUniqueId());
		assertCalendar(profiles.getFirst().calendarCopy(), 9);
	}
}
