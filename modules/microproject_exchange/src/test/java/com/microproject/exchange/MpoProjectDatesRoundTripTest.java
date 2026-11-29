/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.FileOutputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Iterator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;

class MpoProjectDatesRoundTripTest {
	@TempDir
	Path temp;

	@Test
	void ccpmSampleKeepsProjectStartAndEndAcrossSaveAndReload() throws Exception {
		Project project = load(Path.of("..", "..", "samples", "CCPM sample English.mpo"));
		Instant openedStart = Instant.ofEpochMilli(project.getStart());
		Instant openedEnd = Instant.ofEpochMilli(project.getEnd());
		Path out = temp.resolve("roundtrip.mpo");
		try (FileOutputStream output = new FileOutputStream(out.toFile())) {
			new MpoFileImporter().saveProject(project, output);
		}
		Project reloaded = load(out);
		assertAll(
			() -> assertEquals(openedStart, Instant.ofEpochMilli(project.getStart()), "source project start after save"),
			() -> assertEquals(openedEnd, Instant.ofEpochMilli(project.getEnd()), "source project end after save"),
			() -> assertEquals(openedStart, Instant.ofEpochMilli(reloaded.getStart()), "project start"),
			() -> assertEquals(openedEnd, Instant.ofEpochMilli(reloaded.getEnd()), "project end"));
	}

	@Test
	void ccpmSampleProjectDatesSpanLeafTasksOnFirstOpen() throws Exception {
		Project project = load(Path.of("..", "..", "samples", "CCPM sample English.mpo"));
		long earliestStart = Long.MAX_VALUE;
		long latestFinish = Long.MIN_VALUE;
		for (Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Task task = (Task) iterator.next();
			if (task.isWbsParent())
				continue;
			earliestStart = Math.min(earliestStart, task.getStart());
			latestFinish = Math.max(latestFinish, task.getEnd());
		}
		long expectedStart = earliestStart;
		long expectedEnd = latestFinish;
		assertAll(
			() -> assertEquals(Instant.ofEpochMilli(expectedStart), Instant.ofEpochMilli(project.getStart()), "project start"),
			() -> assertEquals(Instant.ofEpochMilli(expectedEnd), Instant.ofEpochMilli(project.getEnd()), "project end"));
	}

	private static Project load(Path file) throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(file.toString());
		importer.importFile();
		return importer.getProject();
	}
}
