/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.task.Project;

/**
 * For a project scheduled from its start, the MSPDI StartDate is the user-set project start: only a
 * task that starts before it moves the project start earlier, a later task never does.
 */
class MspdiProjectStartImportTest {
	private static final String FIXTURE_START = "<StartDate>2026-10-12T08:00:00</StartDate>";

	@Test
	void headerStartEarlierThanEveryTaskIsKept() throws Exception {
		Project project = importWithHeaderStart("2026-10-05T08:00:00");
		assertEquals(Instant.parse("2026-10-05T08:00:00Z"), Instant.ofEpochMilli(project.getStart()));
	}

	@Test
	void taskStartingBeforeHeaderStartMovesProjectStartEarlier() throws Exception {
		Project project = importWithHeaderStart("2026-10-14T08:00:00");
		assertEquals(Instant.parse("2026-10-12T08:00:00Z"), Instant.ofEpochMilli(project.getStart()));
	}

	private static Project importWithHeaderStart(String start) throws Exception {
		Path fixture = Path.of("testdata", "Assignment Baseline Scalars.xml");
		if (!Files.isRegularFile(fixture))
			fixture = Path.of("modules", "microproject_exchange", "testdata", "Assignment Baseline Scalars.xml");
		String source = Files.readString(fixture, StandardCharsets.UTF_8)
			.replace(FIXTURE_START, "<StartDate>" + start + "</StartDate>");
		return new MspImporter().importProject(
			new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "xml", (progress, label) -> { });
	}
}
