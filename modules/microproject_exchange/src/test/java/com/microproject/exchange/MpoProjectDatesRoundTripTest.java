/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;

class MpoProjectDatesRoundTripTest {
	private static final Path SAMPLE = Path.of("..", "..", "samples", "CCPM sample English.mpo");

	@TempDir
	Path temp;

	@Test
	void durationPinIsStoredPerSerializedTaskUidAndRestored() throws Exception {
		Project project = load(SAMPLE);
		java.util.List<Task> tasks = java.util.stream.StreamSupport.stream(
			java.util.Spliterators.spliteratorUnknownSize(project.getTaskOutlineIterator(), 0), false)
			.filter(task -> task instanceof NormalTask).limit(2).toList();
		assertEquals(2, tasks.size());
		setDurationPin(tasks.get(0), true);
		setDurationPin(tasks.get(1), false);

		Path out = temp.resolve("duration-pin.mpo");
		try (FileOutputStream output = new FileOutputStream(out.toFile())) {
			assertTrue(new MpoFileImporter().saveProject(project, output));
		}
		try (ZipFile archive = new ZipFile(out.toFile())) {
			var mapper = new tools.jackson.databind.ObjectMapper();
			var json = mapper.readTree(
				archive.getInputStream(archive.getEntry("microproject/task-schedules.json")));
			var identities = mapper.readTree(
				archive.getInputStream(archive.getEntry("changes/task-identities.json")));
			var records = json.path("tasks");
			long firstSerializedUid = identities.path(Long.toString(tasks.get(0).getUniqueId())).longValue();
			long secondSerializedUid = identities.path(Long.toString(tasks.get(1).getUniqueId())).longValue();
			var firstRecord = findScheduleRecord(records, firstSerializedUid);
			var secondRecord = findScheduleRecord(records, secondSerializedUid);
			assertTrue(firstRecord.has("durationPinnedByScheduleEdit"));
			assertTrue(firstRecord.path("durationPinnedByScheduleEdit").asBoolean());
			assertTrue(secondRecord.has("durationPinnedByScheduleEdit"));
			assertFalse(secondRecord.path("durationPinnedByScheduleEdit").asBoolean());
		}
		Project reopened = load(out);
		assertTrue(durationPin(reopened.findByUniqueId(tasks.get(0).getUniqueId())));
		assertFalse(durationPin(reopened.findByUniqueId(tasks.get(1).getUniqueId())));
	}

	@Test
	void ccpmSampleKeepsProjectDatesAcrossSaveAndReload() throws Exception {
		Project project = load(SAMPLE);
		Instant openedStart = Instant.ofEpochMilli(project.getStart());
		Instant openedEnd = Instant.ofEpochMilli(project.getEnd());
		Project reloaded = saveAndReload(project);
		assertAll(
			() -> assertEquals(openedStart, Instant.ofEpochMilli(project.getStart()), "source project start after save"),
			() -> assertEquals(openedEnd, Instant.ofEpochMilli(project.getEnd()), "source project end after save"),
			() -> assertEquals(openedStart, Instant.ofEpochMilli(reloaded.getStart()), "project start after save/reload"),
			() -> assertEquals(openedEnd, Instant.ofEpochMilli(reloaded.getEnd()), "project end after save/reload"));
	}

	@Test
	void ccpmSampleOpenStartIsHeaderStartOrEarlierTaskStart() throws Exception {
		// The sample's MSPDI header StartDate is 2026-06-05T17:00 (rounded into the calendar to
		// 2026-06-08T06:00Z); its earliest task starts on 2026-05-28T11:00Z, which moves the start earlier.
		Project project = load(SAMPLE);
		assertEquals(Instant.parse("2026-05-28T11:00:00Z"), Instant.ofEpochMilli(project.getStart()), "project start");
	}

	@Test
	void ccpmSampleKeepsProjectStartAfterRecalculationThenSaveAndReload() throws Exception {
		Project project = load(SAMPLE);
		Task first = (Task) project.getTaskOutlineIterator().next();
		// Reading late dates and recalculating is what an outline edit triggers: the scheduler then
		// schedules from the project start, which must still be the opened start.
		first.getLateStart();
		project.recalculate();
		Instant start = Instant.ofEpochMilli(project.getStart());
		Project reloaded = saveAndReload(project);
		assertAll(
			() -> assertEquals(Instant.parse("2026-05-28T11:00:00Z"), start, "start after recalculation"),
			() -> assertEquals(start, Instant.ofEpochMilli(reloaded.getStart()), "project start"));
		Task reloadedFirst = (Task) reloaded.getTaskOutlineIterator().next();
		reloadedFirst.getLateStart();
		reloaded.recalculate();
		assertAll(
			() -> assertEquals(start, Instant.ofEpochMilli(reloaded.getStart()), "start after recalculating reloaded"));
	}

	/**
	 * After recalculating, saving, and reloading, the project end should match
	 * the post-recalculation project end.
	 */
	@Test
	void ccpmSampleKeepsProjectEndAfterRecalculationThenSaveAndReload() throws Exception {
		Project project = load(SAMPLE);
		project.recalculate();
		Instant afterRecalcEnd = Instant.ofEpochMilli(project.getEnd());
		Project reloaded = saveAndReload(project);
		assertEquals(afterRecalcEnd, Instant.ofEpochMilli(reloaded.getEnd()), "project end after recalc+save/reload");
	}

	@Test
	void finishScheduledProjectEndSurvivesMpoSaveAndReload() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("finish scheduled round trip", undo), undo);
		project.initialize(false, false);
		project.setForward(false);
		long day = CalendarOption.getInstance().getMillisPerDay();
		NormalTask first = (NormalTask) project.createLocalTaskNode(null).getImpl();
		NormalTask second = (NormalTask) project.createLocalTaskNode(null).getImpl();
		first.setUniqueId(101L);
		second.setUniqueId(102L);
		first.setDuration(day);
		second.setDuration(2L * day);
		first.setForward(false);
		second.setForward(false);
		DependencyService.getInstance().newDependency(first, second, DependencyType.FS, 0L, this);
		project.recalculate();
		assertFalse(project.isForward(), "the source project must be scheduled from its finish date");
		assertFalse(first.getCurrentSchedule().isForward(), "the predecessor must use backward scheduling");
		long sourceEndBeforeSave = project.getEnd();
		long sourceFirstStart = first.getStart();
		long sourceFirstFinish = first.getEnd();
		long sourceSecondStart = second.getStart();
		long sourceSecondFinish = second.getEnd();
		Project reloaded = saveAndReload(project);
		Task reloadedFirst = reloaded.findByUniqueId(first.getUniqueId());
		Task reloadedSecond = reloaded.findByUniqueId(second.getUniqueId());
		assertAll(
			() -> assertFalse(reloaded.isForward(), "the reloaded project must remain finish-scheduled"),
			() -> assertEquals(sourceEndBeforeSave, project.getEnd(), "source project end after save"),
			() -> assertEquals(sourceEndBeforeSave, reloaded.getEnd(), "project end after reload"),
			() -> assertEquals(sourceFirstStart, reloadedFirst.getStart(), "first task start after reload"),
			() -> assertEquals(sourceFirstFinish, reloadedFirst.getEnd(), "first task finish after reload"),
			() -> assertEquals(sourceSecondStart, reloadedSecond.getStart(), "second task start after reload"),
			() -> assertEquals(sourceSecondFinish, reloadedSecond.getEnd(), "second task finish after reload"));
	}

	@Test
	void nonWorkingHeaderStartSurvivesRecalculationAndMpoRoundTrip() throws Exception {
		Path fixture = Path.of("testdata", "Assignment Baseline Scalars.xml");
		if (!Files.isRegularFile(fixture))
			fixture = Path.of("modules", "microproject_exchange", "testdata", "Assignment Baseline Scalars.xml");
		String source = Files.readString(fixture, StandardCharsets.UTF_8)
			.replace("<StartDate>2026-10-12T08:00:00</StartDate>", "<StartDate>2026-10-11T18:00:00</StartDate>");
		Project project = new MspImporter().importProject(
			new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "xml", (progress, label) -> { });
		Task task = project.getTaskOutlineIterator().next();
		long openedStart = project.getStart();
		long openedTaskStart = task.getStart();
		long openedTaskEnd = task.getEnd();
		assertEquals(Instant.parse("2026-10-11T18:00:00Z"), Instant.ofEpochMilli(openedStart), "header start as written");
		project.recalculate();
		assertAll(
			() -> assertEquals(openedStart, project.getStart(), "project start after recalculation"),
			() -> assertEquals(openedTaskStart, task.getStart(), "task start after recalculation"),
			() -> assertEquals(openedTaskEnd, task.getEnd(), "task end after recalculation"));
		Project reloaded = saveAndReload(project);
		Task reloadedTask = reloaded.getTaskOutlineIterator().next();
		assertAll(
			() -> assertEquals(openedStart, reloaded.getStart(), "project start after MPO reload"),
			() -> assertEquals(openedTaskStart, reloadedTask.getStart(), "task start after MPO reload"),
			() -> assertEquals(openedTaskEnd, reloadedTask.getEnd(), "task end after MPO reload"));
		reloaded.recalculate();
		assertAll(
			() -> assertEquals(openedStart, reloaded.getStart(), "project start after recalculating MPO reload"),
			() -> assertEquals(openedTaskStart, reloadedTask.getStart(), "task start after recalculating MPO reload"),
			() -> assertEquals(openedTaskEnd, reloadedTask.getEnd(), "task end after recalculating MPO reload"));
	}

	private Project saveAndReload(Project project) throws Exception {
		Path out = temp.resolve("roundtrip.mpo");
		try (FileOutputStream output = new FileOutputStream(out.toFile())) {
			new MpoFileImporter().saveProject(project, output);
		}
		return load(out);
	}

	private static void setDurationPin(Task task, boolean value) throws Exception {
		var field = Task.class.getDeclaredField("durationPinnedByScheduleEdit");
		field.setAccessible(true);
		field.setBoolean(task, value);
	}

	private static boolean durationPin(Task task) throws Exception {
		var field = Task.class.getDeclaredField("durationPinnedByScheduleEdit");
		field.setAccessible(true);
		return field.getBoolean(task);
	}

	private static tools.jackson.databind.JsonNode findScheduleRecord(
		tools.jackson.databind.JsonNode records, long serializedUid) {
		for (tools.jackson.databind.JsonNode record : records) {
			if (record.path("taskUid").longValue() == serializedUid) return record;
		}
		throw new AssertionError("No task schedule record for serialized uid=" + serializedUid);
	}

	private static Project load(Path file) throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(file.toString());
		importer.importFile();
		return importer.getProject();
	}
}
