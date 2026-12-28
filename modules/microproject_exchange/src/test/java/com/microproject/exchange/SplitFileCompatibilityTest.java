/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;

/**
 * Files with split tasks written before timephased work followed the task gaps (#3366). The MPO files in
 * testdata/split were saved by version c133f22e0; split-contoured.xml states the gap in the work rows.
 */
class SplitFileCompatibilityTest {
	private static final double HOUR = 3_600_000d;

	@Test
	void splitsMadeHereKeepTheirDatesAndWork() throws Exception {
		assertFile("split-here.mpo", new Row(6, 80, 0, 80), new Row(7, 40, 16, 24), new Row(9, 80, 20, 60),
			new Row(17, 55, 0, 55));
	}

	@Test
	void aStartedContouredSplitKeepsItsDatesAndWork() throws Exception {
		assertFile("split-contour-progress.mpo", new Row(17, 55, 15, 40));
	}

	@Test
	void contoursThatContainTheGapKeepTheirDatesAndWork() throws Exception {
		assertFile("split-in-contour.mpo", new Row(17, 55, 0, 55));
		assertFile("split-in-contour-progress.mpo", new Row(17, 55, 12.5, 42.5));
		assertFile("split-xml.mpo", new Row(1, 80, 0, 80));
		assertProject(new MspImporter().importProject(
			Path.of("testdata/split/split-contoured.xml").toAbsolutePath().toString(), (v, l) -> {}),
			new Row(1, 80, 0, 80));
	}

	private record Row(int task, double work, double actual, double remaining) {
	}

	private static void assertFile(String name, Row... rows) throws Exception {
		Project project = new MpoFileImporter().loadProject(
			new ByteArrayInputStream(Files.readAllBytes(Path.of("testdata/split", name))));
		assertProject(project, rows);
		project.recalculate();
		assertProject(project, rows);
		var out = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, out);
		assertProject(new MpoFileImporter().loadProject(new ByteArrayInputStream(out.toByteArray())), rows);
	}

	private static void assertProject(Project project, Row... rows) {
		for (Row row : rows) {
			var task = (NormalTask) project.findByUniqueId(row.task());
			var assignment = (Assignment) task.getAssignments().getFirst();
			assertEquals(wall("2011-02-07T08:00"), task.getStart(), "start of " + row.task());
			assertEquals(wall("2011-02-21T17:00"), task.getEnd(), "finish of " + row.task());
			assertEquals(row.work(), assignment.getWork(null) / HOUR, 0.001, "work of " + row.task());
			assertEquals(row.actual(), assignment.getActualWork(null) / HOUR, 0.001, "actual work of " + row.task());
			assertEquals(row.remaining(), assignment.getRemainingWork() / HOUR, 0.001, "remaining work of " + row.task());
		}
	}

	private static long wall(String date) {
		return MpxDates.toModelWallTime(LocalDateTime.parse(date));
	}
}
