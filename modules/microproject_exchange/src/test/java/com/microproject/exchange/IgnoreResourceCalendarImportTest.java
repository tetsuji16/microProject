/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.persistence.FileImporter;
import com.microproject.schedule.ConstraintType;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class IgnoreResourceCalendarImportTest {
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	private static final long TUESDAY = Instant.parse("2030-06-04T08:00:00Z").toEpochMilli();
	private static final long HOUR = 3_600_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	private enum ResourceSchedule { WEEKLY, EXCEPTION, UNASSIGNED }

	@ParameterizedTest
	@CsvSource({
		"mpo,WEEKLY,true", "mpo,WEEKLY,false", "mpo,WEEKLY,absent",
		"xml,WEEKLY,true", "xml,WEEKLY,false", "xml,WEEKLY,absent",
		"mpo,UNASSIGNED,true", "mpo,UNASSIGNED,false", "mpo,UNASSIGNED,absent",
		"xml,UNASSIGNED,true", "xml,UNASSIGNED,false", "xml,UNASSIGNED,absent",
		"mpo,EXCEPTION,true", "mpo,EXCEPTION,false", "mpo,EXCEPTION,absent",
		"xml,EXCEPTION,true", "xml,EXCEPTION,false", "xml,EXCEPTION,absent"
	})
	void restoresTaskOptionBeforeScheduling(String extension, ResourceSchedule schedule, String option,
			@TempDir Path directory) throws Exception {
		boolean ignore = option.equals("true");
		boolean nativeFile = extension.equals("mpo");
		// The second export of inherited date exceptions is tracked separately in #2386.
		// Weekly calendars exercise two complete save/open cycles without that confounder.
		int cycles = schedule == ResourceSchedule.EXCEPTION ? 1 : 2;
		Project project = fixture(schedule, ignore);
		try {
			assertSchedule(project, schedule, ignore);
			for (int pass = 0; pass < cycles; pass++) {
				Path file = directory.resolve("schedule-" + pass + "." + extension);
				FileImporter writer = nativeFile ? new MpoFileImporter() : new MicrosoftImporter();
				writer.setProject(project);
				writer.setFileName(file.toString());
				writer.exportFile();
				if (writer instanceof MpoFileImporter mpo) assertTrue(mpo.markSavedAfterConfirmation(project));
				checkOutput(file, nativeFile, ignore, pass == 0 && option.equals("absent"));
				byte[] before = Files.readAllBytes(file);
				var modified = Files.getLastModifiedTime(file);
				project.dispose();
				project = null;
				FileImporter reader = nativeFile ? new MpoFileImporter() : new MicrosoftImporter();
				reader.setFileName(file.toString());
				reader.setProjectFactory(ProjectFactory.getInstance());
				reader.importFile();
				project = opened.open(reader.getProject());
				assertSchedule(project, schedule, ignore);
				project.recalculate();
				assertSchedule(project, schedule, ignore);
				assertArrayEquals(before, Files.readAllBytes(file));
				assertEquals(modified, Files.getLastModifiedTime(file));
			}
		} finally {
			if (project != null) project.dispose();
		}
	}

	private static void assertSchedule(Project project, ResourceSchedule schedule, boolean ignore) {
		var task = (NormalTask) project.findByUniqueId(91L);
		assertNotNull(task);
		boolean assigned = schedule != ResourceSchedule.UNASSIGNED;
		assertEquals(ignore, task.isIgnoreResourceCalendar());
		assertEquals(assigned, task.hasRealAssignments());
		assertEquals(MONDAY, task.getStart());
		// A four-hour task starting at 08:00 finishes with the morning.
		assertEquals((assigned && !ignore ? TUESDAY : MONDAY) + 4 * HOUR, task.getEnd());
		if (assigned) {
			var resource = ResourcePool.findResourceByName("Technician", project.getResourcePool());
			assertNotNull(resource);
			assertNotNull(task.findAssignment(resource));
			assertEquals(TUESDAY, resource.getWorkCalendar().adjustInsideCalendar(MONDAY, false));
		}
	}

	private Project fixture(ResourceSchedule schedule, boolean ignore) throws Exception {
		var history = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("calendar", history), history);
		project.initialize(false, false);
		opened.open(project);
		project.setName("Calendar test");
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		var standard = CalendarService.getInstance().getStandardInstance();
		project.setWorkCalendar(standard.copyForBaselineSnapshot());
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Service");
		task.setUniqueId(91L);
		task.setDuration(4 * HOUR);
		task.setScheduleConstraint(ConstraintType.Kind.SNET, MONDAY);
		task.getCurrentSchedule().setStart(MONDAY);
		task.setWorkCalendar(project.getWorkCalendar());
		task.setIgnoreResourceCalendar(ignore);
		if (schedule != ResourceSchedule.UNASSIGNED) {
			var resource = project.getResourcePool().createScriptedResource();
			resource.setName("Technician");
			var closed = standard.copyForBaselineSnapshot();
			closed.setName("Monday off");
			if (schedule == ResourceSchedule.WEEKLY) closed.setWeekDay(1, WorkDay.getNonWorkingDay());
			else closed.addOrReplaceException(new WorkDay(MONDAY - 8 * HOUR));
			resource.setWorkCalendar(closed);
			assertNotNull(AssignmentService.getInstance().newAssignment(task, resource, 1d, 0L, this));
		}
		task.setManuallyScheduled(false);
		task.setDuration(4 * HOUR);
		project.recalculate();
		return project;
	}

	private static void checkOutput(Path file, boolean nativeFile, boolean ignore, boolean omit) throws Exception {
		if (!nativeFile) {
			checkXml(file, ignore, omit);
			return;
		}
		try (var archive = FileSystems.newFileSystem(file)) {
			Path xml = archive.getPath(MpoFileImporter.PROJECT_ENTRY);
			String hash = omit ? MpoFileImporter.sha256(Files.readAllBytes(xml)) : null;
			checkXml(xml, ignore, omit);
			if (omit) {
				Path manifest = archive.getPath(MpoFileImporter.MANIFEST_ENTRY);
				// Keep both content checksums valid in the missing-field fixture.
				String updated = MpoFileImporter.sha256(Files.readAllBytes(xml));
				Files.writeString(manifest, Files.readString(manifest).replace(hash, updated));
			}
		}
	}

	private static void checkXml(Path xml, boolean ignore, boolean omit) throws Exception {
		String content = Files.readString(xml);
		String element = "<IgnoreResourceCalendar>" + (ignore ? 1 : 0) + "</IgnoreResourceCalendar>";
		assertTrue(content.contains(element), element);
		if (omit) Files.writeString(xml, content.replace(element, ""));
	}
}
