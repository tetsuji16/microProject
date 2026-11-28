/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.FileOutputStream;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;

class MpoProjectDatesRoundTripTest {
	@TempDir
	Path temp;

	@Test
	void ccpmSampleKeepsProjectStartAndEndAcrossSaveAndReload() throws Exception {
		Project project = load(Path.of("..", "..", "samples", "CCPM sample English.mpo"));
		Path out = temp.resolve("roundtrip.mpo");
		try (FileOutputStream output = new FileOutputStream(out.toFile())) {
			new MpoFileImporter().saveProject(project, output);
		}
		Project reloaded = load(out);
		assertEquals(Instant.ofEpochMilli(project.getStart()), Instant.ofEpochMilli(reloaded.getStart()), "project start");
		assertEquals(Instant.ofEpochMilli(project.getEnd()), Instant.ofEpochMilli(reloaded.getEnd()), "project end");
	}

	private static Project load(Path file) throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(file.toString());
		importer.importFile();
		return importer.getProject();
	}
}
