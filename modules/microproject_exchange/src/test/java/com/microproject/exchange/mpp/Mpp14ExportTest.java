/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.mpp.MPPReader;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;

class Mpp14ExportTest {
	private static final Path FIXTURES = Path.of("testdata/mpxj/project2019");

	@Test
	void editedProjectReopensWithAssignmentsInMicroProject(@TempDir Path directory) throws Exception {
		Path source = FIXTURES.resolve("assignment-assignments-project2019-mpp14.mpp");
		var project = new MspImporter().importProject(source.toAbsolutePath().toString(), (progress, label) -> {});
		project.findByUniqueId(2).setName("設計レビュー");
		Path output = directory.resolve("edited.mpp");
		new Mpp14Writer().write(new MSPDISerializer().serializeProject(project), output.toFile());
		var reopened = new MspImporter().importProject(output.toString(), (progress, label) -> {});
		var task = (com.microproject.model.task.NormalTask) reopened.findByUniqueId(2);
		assertEquals("設計レビュー", task.getName());
		assertEquals(0.25, task.getPercentComplete(), 0.00001);
		assertEquals(1, task.getAssignments().size());
		var assignment = (com.microproject.model.assignment.Assignment) task.getAssignments().iterator().next();
		assertEquals("Resource 2", assignment.getResource().getName());
		assertEquals(80L * 3600000, assignment.getWork(null));
		assertEquals(20L * 3600000, assignment.getActualWork(null));
	}

	@Test
	void exportsCalendarAndBaselineFixtures(@TempDir Path directory) throws Exception {
		for (String stem : new String[] { "calendar-calendars", "task-baselines" }) {
			Path source = FIXTURES.resolve(stem + "-project2019-mpp14.mpp");
			Path output = directory.resolve(stem + ".mpp");
			Mpp14Export.export(source, output);
			var result = new MPPReader().read(output.toFile());
			if (stem.equals("task-baselines")) {
				var baseline = result.getTasks().stream().filter(task -> "Baseline10 Duration - Task".equals(task.getName()))
					.findFirst().orElseThrow();
				assertEquals(21, baseline.getBaselineDuration(10)
					.convertUnits(org.mpxj.TimeUnit.DAYS, result.getProjectProperties()).getDuration(), 0.001);
			} else {
				var monday = result.getDefaultCalendar().getHours(java.time.DayOfWeek.MONDAY);
				assertEquals(2, monday.size());
				assertEquals(java.time.LocalTime.of(8, 0), monday.getFirst().getStart());
				assertEquals(java.time.LocalTime.of(17, 0), monday.getLast().getEnd());
			}
		}
	}

	@Test
	void exportsNativeSampleAndReopensIt(@TempDir Path directory) throws Exception {
		Path output = directory.resolve("sample.mpp");
		Mpp14Export.export(Path.of("../../samples/CCPM sample English.mpo"), output);
		var result = new MPPReader().read(output.toFile());
		assertFalse(result.getTasks().isEmpty());
		assertFalse(result.getRelations().isEmpty());
	}

	@Test
	void exportsProject2019LinksFromMppAndXml(@TempDir Path directory) throws Exception {
		for (String suffix : new String[] { "mpp14.mpp", "mspdi.xml" }) {
			Path input = FIXTURES.resolve("task-links-project2019-" + suffix);
			Path output = directory.resolve(suffix + ".mpp");
			Mpp14Export.export(input, output);
			var result = new MPPReader().read(output.toFile());
			var link = result.getTaskByUniqueID(4).getPredecessors().getFirst();
			assertEquals(480, link.getLag().convertUnits(org.mpxj.TimeUnit.MINUTES,
				result.getProjectProperties()).getDuration(), 0.001);
		}
	}

	@Test
	void rejectsExistingOutputWithoutReadingInput(@TempDir Path directory) throws IOException {
		Path output = directory.resolve("existing.mpp");
		Files.writeString(output, "original");
		assertThrows(IOException.class, () -> Mpp14Export.export(directory.resolve("missing.mpo"), output));
		assertEquals("original", Files.readString(output));
	}

	@Test
	void rejectsUnsupportedExtensionsWithoutCreatingOutput(@TempDir Path directory) {
		Path output = directory.resolve("new.mpp");
		assertThrows(IOException.class, () -> Mpp14Export.export(directory.resolve("input.pod"), output));
		assertFalse(Files.exists(output));
		Path invalidOutput = directory.resolve("new.xml");
		assertThrows(IOException.class, () -> Mpp14Export.export(directory.resolve("input.mpo"), invalidOutput));
		assertFalse(Files.exists(invalidOutput));
	}
}
