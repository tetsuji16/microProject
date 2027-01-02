/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mpxj.Duration;
import org.mpxj.ProjectCalendar;
import org.mpxj.ProjectFile;
import org.mpxj.Resource;
import org.mpxj.TimeUnit;
import org.mpxj.mpp.MPPReader;

/** Resource IDs that an MPP file cannot hold are renumbered in the export only. */
class Mpp14ResourceIdsTest {
	private static final LocalDateTime MONDAY = LocalDateTime.of(2026, 11, 23, 8, 0);
	private static final LocalDate HOLIDAY = LocalDate.of(2026, 12, 24);

	@ParameterizedTest
	@CsvSource({ "1,1", "7,7", "32768,32768", "65535,65535", "65536,1", "65537,1", "176564,1", "2147483647,1" })
	void resourceIdBoundaryKeepsCalendarAndAssignment(int uid, int saved) throws Exception {
		var project = project();
		var resource = resource(project, uid, 1, "Worker");
		resource.setCalendar(holidays(project, null));
		assign(project, resource, 50);

		for (int pass = 0; pass < 2; pass++) {
			var read = read(write(project));
			assertEquals(1, read.getResources().size());
			var actual = read.getResourceByUniqueID(saved);
			assertEquals("Worker", actual.getName());
			assertEquals(1, actual.getID());
			assertHolidays(resource, actual);
			assertEquals(List.of(actual), read.getResourceAssignments().stream().map(row -> row.getResource()).toList());
		}
		assertEquals(uid, resource.getUniqueID(), "the source keeps its ID");
		assertEquals(uid, project.getResourceAssignments().getFirst().getResourceUniqueID());
	}

	/** The IDs collide with each other in 16 bits, and the names are equal. */
	@Test
	void everyAssignmentKeepsItsResource() throws Exception {
		var project = project();
		int[] ids = { 65537, 1, 131073, 65536, 3, Integer.MAX_VALUE, 65535 };
		int[] progress = { 0, 50, 100 };
		for (int i = 0; i < ids.length; i++) {
			var resource = resource(project, ids[i], i + 1, "Crew");
			resource.setText(1, "source " + ids[i]);
			resource.setCalendar(holidays(project, null));
			for (int percent : progress) assign(project, resource, percent);
		}
		var read = read(write(project));

		assertEquals(ids.length, read.getResources().size());
		assertEquals(ids.length * progress.length, read.getResourceAssignments().size());
		for (var source : project.getResourceAssignments()) {
			var actual = read.getResourceAssignments().getByUniqueID(source.getUniqueID());
			assertEquals(source.getTaskUniqueID(), actual.getTaskUniqueID());
			assertEquals(source.getTask().getPercentageComplete().intValue(), actual.getTask().getPercentageComplete().intValue());
			assertEquals(source.getResource().getText(1), actual.getResource().getText(1));
			assertEquals(source.getResource().getID(), actual.getResource().getID());
			assertHolidays(source.getResource(), actual.getResource());
			assertEquals(source.getActualWork().getDuration(),
				actual.getActualWork().convertUnits(TimeUnit.HOURS, read.getProjectProperties()).getDuration(), 0.001);
		}
		for (int kept : new int[] { 1, 3, 65535 })
			assertEquals("source " + kept, read.getResourceByUniqueID(kept).getText(1));
		assertArrayEquals(ids, project.getResources().stream().mapToInt(Resource::getUniqueID).toArray());
	}

	@Test
	void anAssignmentWithoutResourceGetsNoRenumberedOne() throws Exception {
		var project = project();
		var resource = resource(project, 65536, 1, "Worker");
		assign(project, resource, 0);
		assign(project, resource, 0).setResourceUniqueID(1);
		var read = read(write(project));
		assertEquals("Worker", read.getResourceByUniqueID(2).getName());
		assertEquals(List.of("Worker", "none"), read.getResourceAssignments().stream()
			.map(row -> row.getResource() == null ? "none" : row.getResource().getName()).toList());
	}

	@Test
	void ambiguousOrTooManyIdsAreRefusedBeforeWriting(@TempDir Path folder) throws Exception {
		var duplicate = project();
		resource(duplicate, 5, 1, "Same");
		resource(duplicate, 5, 2, "Same");
		assertRefused(duplicate, "Duplicate", folder);

		var full = project();
		for (int i = 1; i <= 65535; i++) resource(full, i, i, "R");
		resource(full, 65536, 65536, "R");
		assertRefused(full, "Too many", folder);
	}

	@ParameterizedTest
	@CsvSource({ "0", "7", "65537", "176564" })
	void exportCommandLeavesTheInputAndAnExistingOutputAlone(int uid, @TempDir Path folder) throws Exception {
		Path input = folder.resolve("input.xml");
		Files.writeString(input, xml(uid));
		byte[] original = Files.readAllBytes(input);
		Path output = folder.resolve("output.mpp");
		Mpp14Export.export(input, output);
		assertArrayEquals(original, Files.readAllBytes(input));

		var read = new MPPReader().read(output.toFile());
		var worker = read.getResources().stream().filter(row -> "Worker".equals(row.getName())).findFirst().orElseThrow();
		assertTrue(worker.getUniqueID() > 0 && worker.getUniqueID() <= 65535);
		assertFalse(worker.getCalendar().isWorkingDate(HOLIDAY));
		var assigned = read.getResourceAssignments().stream().filter(row -> row.getResource() != null).toList();
		assertEquals(List.of(worker), assigned.stream().map(row -> row.getResource()).toList());

		byte[] saved = Files.readAllBytes(output);
		assertThrows(IOException.class, () -> Mpp14Export.export(input, output));
		assertArrayEquals(saved, Files.readAllBytes(output));
	}

	@ParameterizedTest
	@CsvSource({ "base,0", "base,50", "base,100", "derived,50", "none,50" })
	void realResourceZeroKeepsItsCalendarAndAssignment(String kind, int percent) throws Exception {
		var project = project();
		var standard = project.getDefaultCalendar();
		var zero = resource(project, 0, 1, "Zero");
		if (!"none".equals(kind)) zero.setCalendar(holidays(project, "derived".equals(kind) ? standard : null));
		var other = resource(project, 1, 2, "One");
		other.setCalendar(holidays(project, standard));
		var high = resource(project, 176564, 3, "High");
		high.setCalendar(holidays(project, null));
		// Nobody owns this calendar. It must not become the one of resource 0.
		holidays(project, standard).setName("Spare");
		for (var resource : List.of(zero, other, high)) assign(project, resource, percent);

		var read = read(write(project));
		for (var source : project.getResources())
			assertHolidays(source, read.getResourceByID(source.getID()));
		assertEquals(List.of("2 Zero", "1 One", "3 High"), List.of(1, 2, 3).stream().map(read::getResourceByID)
			.map(row -> row.getUniqueID() + " " + row.getName()).toList());
		assertEquals(List.of("Zero", "One", "High"), read.getResourceAssignments().stream()
			.map(row -> row.getResource().getName()).toList());
		assertEquals(0, zero.getUniqueID(), "the source keeps its ID");
		assertEquals(0, project.getResourceAssignments().getFirst().getResourceUniqueID());
	}

	/** The first resource of a file written by Project 2019 is its unnamed row 0. */
	@Test
	void blankRowOfAProjectFileStaysZero() throws Exception {
		var project = new MPPReader().read(Path.of("testdata/mpxj/project2019/calendar-calendars-project2019-mpp14.mpp").toFile());
		var blank = project.getResourceByUniqueID(0);
		assertNull(blank.getName());
		assertEquals(0, blank.getID());
		holidays(project, project.getDefaultCalendar()).setName("Spare");
		var real = resource(project, 65536, 9, "Worker");
		real.setCalendar(holidays(project, null));

		var read = read(write(project));
		assertEquals(blank.getCalendar().getUniqueID(), read.getResourceByUniqueID(0).getCalendar().getUniqueID());
		assertEquals(List.of("0 null", "1 Resource One", "2 Resource Two", "3 Worker"),
			read.getResources().stream().map(row -> row.getUniqueID() + " " + row.getName()).toList());
		assertHolidays(real, read.getResourceByUniqueID(3));
	}

	@Test
	void aCalendarSharedWithResourceZeroIsRefused(@TempDir Path folder) throws Exception {
		var project = project();
		var calendar = holidays(project, null);
		resource(project, 0, 1, "Zero").setCalendar(calendar);
		resource(project, 1, 2, "One").setCalendar(calendar);
		assertRefused(project, "calendar resource association", folder);
	}

	@Test
	void readBackDetectsALostResourceCalendar() throws Exception {
		var project = project();
		var worker = resource(project, 7, 1, "Worker");
		var calendar = holidays(project, null);
		byte[] bytes = write(project);
		worker.setCalendar(calendar);
		var failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, bytes));
		assertTrue(failure.getMessage().contains("resource 7 calendar"), failure.getMessage());
	}

	private static void assertRefused(ProjectFile project, String reason, Path folder) throws Exception {
		Path existing = folder.resolve("existing.mpp");
		byte[] original = { 7, 8, 9 };
		Files.write(existing, original);
		Path absent = folder.resolve("absent.mpp");
		var stream = new ByteArrayOutputStream();
		var writer = new Mpp14Writer();
		assertThrows(FileAlreadyExistsException.class, () -> writer.write(project, existing.toFile()));
		assertThrows(IOException.class, () -> writer.write(project, absent.toFile()));
		var failure = assertThrows(IOException.class, () -> writer.write(project, stream));
		assertTrue(failure.getMessage().contains(reason), failure.getMessage());
		assertArrayEquals(original, Files.readAllBytes(existing));
		assertEquals(0, stream.size());
		try (var files = Files.list(folder)) {
			assertEquals(List.of(existing), files.toList());
		}
	}

	private static void assertHolidays(Resource source, Resource actual) {
		if (source.getCalendar() == null) {
			assertNull(actual.getCalendar());
			return;
		}
		assertNotNull(actual.getCalendar(), () -> "calendar of " + source.getName());
		assertEquals(source.getCalendar().getUniqueID(), actual.getCalendar().getUniqueID());
		assertFalse(actual.getCalendar().isWorkingDate(HOLIDAY));
		assertTrue(actual.getCalendar().isWorkingDate(MONDAY.toLocalDate()));
	}

	private static ProjectFile project() {
		var project = new ProjectFile();
		var standard = project.addDefaultBaseCalendar();
		standard.setName("Standard");
		project.setDefaultCalendar(standard);
		return project;
	}

	private static Resource resource(ProjectFile project, int uid, int id, String name) {
		var resource = project.addResource();
		resource.setUniqueID(uid);
		resource.setID(id);
		resource.setName(name);
		return resource;
	}

	private static ProjectCalendar holidays(ProjectFile project, ProjectCalendar parent) {
		var calendar = parent == null ? project.addDefaultBaseCalendar() : project.addDefaultDerivedCalendar();
		// A project that was read from a file does not number its new calendars.
		if (calendar.getUniqueID() == null) calendar.setUniqueID(100 + project.getCalendars().size());
		calendar.setName("Holidays " + calendar.getUniqueID());
		calendar.setParent(parent);
		calendar.addCalendarException(HOLIDAY).setName("Holiday");
		return calendar;
	}

	private static org.mpxj.ResourceAssignment assign(ProjectFile project, Resource resource, int percent) {
		var task = project.addTask();
		task.setName("Task " + task.getUniqueID());
		task.setStart(MONDAY);
		task.setFinish(MONDAY.plusHours(9));
		task.setDuration(Duration.getInstance(1, TimeUnit.DAYS));
		task.setPercentageComplete(percent);
		var assignment = task.addResourceAssignment(resource);
		assignment.setStart(task.getStart());
		assignment.setFinish(task.getFinish());
		assignment.setUnits(100);
		assignment.setWork(Duration.getInstance(8, TimeUnit.HOURS));
		assignment.setActualWork(Duration.getInstance(percent * 8 / 100.0, TimeUnit.HOURS));
		assignment.setRemainingWork(Duration.getInstance(8 - percent * 8 / 100.0, TimeUnit.HOURS));
		return assignment;
	}

	private static byte[] write(ProjectFile project) throws IOException {
		var output = new ByteArrayOutputStream();
		new Mpp14Writer().write(project, output);
		return output.toByteArray();
	}

	private static ProjectFile read(byte[] bytes) throws Exception {
		var read = new MPPReader().read(new ByteArrayInputStream(bytes));
		assertEquals(List.of(), read.getIgnoredErrors());
		return read;
	}

	private static String xml(int uid) {
		StringBuilder days = new StringBuilder();
		for (int day = 1; day <= 7; day++)
			days.append("<WeekDay><DayType>").append(day).append("</DayType><DayWorking>").append(day > 1 && day < 7 ? 1 : 0)
				.append("</DayWorking>").append(day > 1 && day < 7 ? "<WorkingTimes><WorkingTime><FromTime>08:00:00</FromTime>"
					+ "<ToTime>16:00:00</ToTime></WorkingTime></WorkingTimes>" : "").append("</WeekDay>");
		return """
			<?xml version="1.0" encoding="UTF-8"?>
			<Project xmlns="http://schemas.microsoft.com/project">
			<SaveVersion>14</SaveVersion><StartDate>2026-11-23T08:00:00</StartDate><CalendarUID>1</CalendarUID>
			<MinutesPerDay>480</MinutesPerDay><MinutesPerWeek>2400</MinutesPerWeek>
			<Calendars><Calendar><UID>1</UID><Name>Standard</Name><IsBaseCalendar>1</IsBaseCalendar><WeekDays>%2$s</WeekDays></Calendar>
			<Calendar><UID>2</UID><Name>Worker</Name><IsBaseCalendar>0</IsBaseCalendar><BaseCalendarUID>1</BaseCalendarUID>
			<WeekDays><WeekDay><DayType>0</DayType><DayWorking>0</DayWorking><TimePeriod><FromDate>2026-12-24T00:00:00</FromDate>
			<ToDate>2026-12-24T23:59:00</ToDate></TimePeriod></WeekDay></WeekDays></Calendar></Calendars>
			<Tasks><Task><UID>1</UID><ID>1</ID><Name>Task</Name><OutlineLevel>1</OutlineLevel>
			<Start>2026-11-23T08:00:00</Start><Finish>2026-11-23T16:00:00</Finish><Duration>PT8H0M0S</Duration></Task></Tasks>
			<Resources><Resource><UID>%1$d</UID><ID>1</ID><Name>Worker</Name><Type>1</Type><MaxUnits>1</MaxUnits>
			<CalendarUID>2</CalendarUID></Resource></Resources>
			<Assignments><Assignment><UID>1</UID><TaskUID>1</TaskUID><ResourceUID>%1$d</ResourceUID>
			<Start>2026-11-23T08:00:00</Start><Finish>2026-11-23T16:00:00</Finish><Units>1</Units>
			<Work>PT8H0M0S</Work></Assignment></Assignments>
			</Project>
			""".formatted(uid, days);
	}
}
