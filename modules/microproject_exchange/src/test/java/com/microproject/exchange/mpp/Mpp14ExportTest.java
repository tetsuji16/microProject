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
import java.time.LocalDateTime;
import java.util.HashMap;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.mpp.MPPReader;

import com.microproject.exchange.mpx.MspImporter;

class Mpp14ExportTest {
	private static final Path FIXTURES = Path.of("testdata/mpxj/project2019");

	@Test
	void editedProjectReopensWithAssignmentsInMicroProject(@TempDir Path directory) throws Exception {
		Path source = FIXTURES.resolve("assignment-assignments-project2019-mpp14.mpp");
		var project = new MspImporter().importProject(source.toAbsolutePath().toString(), (progress, label) -> {});
		project.findByUniqueId(2).setName("設計レビュー");
		Path output = directory.resolve("edited.mpp");
		var exporter = new com.microproject.exchange.MicrosoftImporter();
		exporter.setProject(project);
		exporter.setFileName(output.toString());
		exporter.exportFile();
		byte[] original = Files.readAllBytes(output);
		assertThrows(java.nio.file.FileAlreadyExistsException.class, exporter::exportFile);
		org.junit.jupiter.api.Assertions.assertArrayEquals(original, Files.readAllBytes(output));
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
	void exportsNestedConstructionAndNewProductPlans(@TempDir Path directory) throws Exception {
		for (Path source : new Path[] { Path.of("../../samples/Commercial construction project plan.mpp"),
				Path.of("testdata/New Product.mpp") }) {
			byte[] originalBytes = Files.readAllBytes(source);
			var original = new MPPReader().read(source.toFile());
			Path output = directory.resolve(source.getFileName());
			Mpp14Export.export(source, output);
			var saved = new MPPReader().read(output.toFile());
			org.junit.jupiter.api.Assertions.assertArrayEquals(originalBytes, Files.readAllBytes(source));
			assertEquals(original.getRelations().size(), saved.getRelations().size());
			for (var task : original.getTasks()) {
				if (task.getUniqueID() <= 0 || task.getNull()) continue;
				var copy = saved.getTaskByUniqueID(task.getUniqueID());
				assertEquals(task.getName(), copy.getName());
				if (task.getParentTaskUniqueID() != null && task.getParentTaskUniqueID() > 0) {
					assertEquals(task.getParentTaskUniqueID(), copy.getParentTaskUniqueID());
				}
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

	// Microsoft defines LinkLag in tenths of a minute:
	// https://learn.microsoft.com/en-us/office-project/xml-data-interchange/linklag-element
	@Test
	void tenGenerationsMatchProjectXmlWithoutMpxjDecodingTheOracle(@TempDir Path directory) throws Exception {
		var factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		var document = factory.newDocumentBuilder().parse(FIXTURES.resolve("task-links-project2019-mspdi.xml").toFile());
		var rows = document.getElementsByTagName("Task");
		var schedules = new HashMap<Integer, Mpp14Audit.Schedule>();
		var links = new HashMap<Mpp14Audit.Link, Integer>();
		for (int i = 0; i < rows.getLength(); i++) {
			Element row = (Element) rows.item(i);
			int uid = Integer.parseInt(value(row, "UID"));
			if (uid == 0) {
				continue; // Project summary is not a user task.
			}
			schedules.put(uid, new Mpp14Audit.Schedule(LocalDateTime.parse(value(row, "Start")),
				LocalDateTime.parse(value(row, "Finish")), Integer.parseInt(value(row, "PercentComplete"))));
			var predecessors = row.getElementsByTagName("PredecessorLink");
			for (int j = 0; j < predecessors.getLength(); j++) {
				Element edge = (Element) predecessors.item(j);
				links.merge(new Mpp14Audit.Link(Integer.parseInt(value(edge, "PredecessorUID")), uid,
					Integer.parseInt(value(edge, "Type")), Integer.parseInt(value(edge, "LinkLag"))), 1, Integer::sum);
			}
		}
		assertEquals(16, schedules.size());
		assertEquals(8, links.size());
		Path source = FIXTURES.resolve("task-links-project2019-mpp14.mpp");
		for (int generation = 1; generation <= 10; generation++) {
			Path next = directory.resolve(generation + ".mpp");
			Mpp14Export.export(source, next);
			var audit = Mpp14Audit.inspect(Files.readAllBytes(next));
			var userTasks = new HashMap<>(audit.tasks());
			userTasks.remove(0);
			assertEquals(schedules, userTasks, "schedule generation " + generation);
			assertEquals(links, audit.links(), "links generation " + generation);
			source = next;
		}
	}

	private static String value(Element row, String field) {
		return row.getElementsByTagName(field).item(0).getTextContent();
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
