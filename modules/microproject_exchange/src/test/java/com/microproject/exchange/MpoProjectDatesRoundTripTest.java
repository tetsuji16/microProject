/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;

class MpoProjectDatesRoundTripTest {
	private static final Path SAMPLE = Path.of("..", "..", "samples", "CCPM sample English.mpo");

	@TempDir
	Path temp;

	@Test
	void ccpmSampleKeepsProjectStartAcrossSaveAndReload() throws Exception {
		Project project = load(SAMPLE);
		Instant openedStart = Instant.ofEpochMilli(project.getStart());
		Instant openedEnd = Instant.ofEpochMilli(project.getEnd());
		Project reloaded = saveAndReload(project);
		assertAll(
			() -> assertEquals(openedStart, Instant.ofEpochMilli(project.getStart()), "source project start after save"),
			() -> assertEquals(openedEnd, Instant.ofEpochMilli(project.getEnd()), "source project end after save"),
			() -> assertEquals(openedStart, Instant.ofEpochMilli(reloaded.getStart()), "project start"));
		// The reloaded project end is not compared yet: issue #1564.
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

	private static Project load(Path file) throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(file.toString());
		importer.importFile();
		return importer.getProject();
	}
}
