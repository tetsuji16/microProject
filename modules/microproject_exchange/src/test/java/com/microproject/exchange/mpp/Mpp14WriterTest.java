/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.poifs.filesystem.DirectoryNode;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.ProjectFile;
import org.mpxj.mpp.MPPReader;

class Mpp14WriterTest {
	@Test
	void rejectsLossyTaskDatesBeforePublishing(@TempDir Path directory) {
		for (boolean start : List.of(true, false)) {
			var project = new ProjectFile();
			var task = project.addTask();
			task.setName("Precision");
			task.setStart(LocalDateTime.of(2026, 12, 21, 9, 0, start ? 5 : 0));
			task.setFinish(LocalDateTime.of(2026, 12, 21, 17, 0, 0, start ? 0 : 1));
			var file = directory.resolve("lossy.mpp");
			assertThrows(IOException.class, () -> new Mpp14Writer().write(project, file.toFile()));
			assertFalse(Files.exists(file));
			var bytes = new ByteArrayOutputStream();
			assertThrows(IOException.class, () -> new Mpp14Writer().write(project, bytes));
			assertEquals(0, bytes.size());
		}
	}

	@Test
	void rejectsLossyCustomTextBeforePublishing(@TempDir Path folder) {
		for (String text : List.of("A\0B", "x\ud800")) {
			var project = new ProjectFile();
			var task = project.addTask();
			task.setName("Task");
			task.setText(30, text);
			Path target = folder.resolve("invalid.mpp");
			assertThrows(IOException.class, () -> new Mpp14Writer().write(project, target.toFile()));
			assertFalse(Files.exists(target));
		}
	}

	@Test
	void rejectsNonFiniteValuesBeforePublishing() {
		for (var value : List.of(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
			var project = new ProjectFile();
			var task = project.addTask();
			task.setName("Task");
			task.setNumber(20, value);
			var output = new ByteArrayOutputStream();
			assertThrows(IOException.class, () -> new Mpp14Writer().write(project, output));
			assertEquals(0, output.size());
		}
	}

	@Test
	void rejectsOverflowAfterScalingCurrency() {
		var project = new ProjectFile();
		var task = project.addTask();
		task.setName("Cost");
		task.setFixedCost(Double.MAX_VALUE);
		var output = new ByteArrayOutputStream();
		assertThrows(IOException.class, () -> new Mpp14Writer().write(project, output));
		assertEquals(0, output.size());
	}

	@Test
	void detectsChangedCustomFieldsEvenWhenIdentityIsIntact() throws IOException {
		var project = new ProjectFile();
		var task = project.addTask();
		task.setName("Task");
		task.setText(30, "日本語🌸");
		var output = new ByteArrayOutputStream();
		new Mpp14Writer().write(project, output);
		task.setNumber(20, -12.5);
		assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, output.toByteArray()));
		task.setNumber(20, 0);
		task.setFlag(20, true);
		assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, output.toByteArray()));
		task.setFlag(20, false);
		task.setText(30, "Changed");
		assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, output.toByteArray()));
	}

	@Test
	void rejectsValidContainerWithChangedProgressOrBrokenRowIndex() throws Exception {
		ProjectFile project = new ProjectFile();
		var task = project.addTask();
		task.setName("Progress");
		task.setPercentageComplete(25);
		var output = new ByteArrayOutputStream();
		new Mpp14Writer().write(project, output);
		for (String stream : List.of("FixedData", "FixedMeta")) {
			try (var file = new POIFSFileSystem(new ByteArrayInputStream(output.toByteArray()))) {
				var projectDir = (DirectoryNode) file.getRoot().getEntry("   114");
				var table = (DirectoryNode) projectDir.getEntry("TBkndTask");
				byte[] data;
				try (var input = table.createDocumentInputStream(stream)) {
					data = input.readAllBytes();
				}
				data[stream.equals("FixedData") ? 3 * 206 + 90 : 20 + 3 * 47]++;
				table.createOrUpdateDocument(stream, new ByteArrayInputStream(data));
				var changed = new ByteArrayOutputStream();
				file.writeFilesystem(changed);
				IOException failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(project, changed.toByteArray()));
				assertTrue(failure.getMessage().contains(stream.equals("FixedData") ? "binary schedule" : "row offset"));
			}
		}
	}

	@Test
	void invalidProjectLeavesAllDestinationsUntouched(@TempDir Path folder) throws IOException {
		Mpp14Writer writer = new Mpp14Writer();
		ProjectFile project = new ProjectFile();
		project.getProjectProperties().setStartDate(LocalDateTime.of(1980, 1, 1, 0, 0));
		Path existing = folder.resolve("existing.mpp");
		Path absent = folder.resolve("new.mpp");
		byte[] original = { 7, 8, 9 };
		Files.write(existing, original);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		output.write(original);
		assertThrows(IOException.class, () -> writer.write(project, existing.toFile()));
		assertThrows(IOException.class, () -> writer.write(project, absent.toString()));
		assertThrows(IOException.class, () -> writer.write(project, output));
		assertThrows(IOException.class, () -> writer.write(List.of(project), existing.toString()));
		assertThrows(IOException.class, () -> writer.write(List.of(project), absent.toFile()));
		assertThrows(IOException.class, () -> writer.write(List.of(project), output));
		assertArrayEquals(original, Files.readAllBytes(existing));
		assertFalse(Files.exists(absent));
		assertArrayEquals(original, output.toByteArray());
	}

	@Test
	void projectPropertiesSurviveIndependentReader(@TempDir Path folder) throws Exception {
		ProjectFile project = new ProjectFile();
		var properties = project.getProjectProperties();
		properties.setProjectTitle("東京の工程表");
		properties.setStartDate(LocalDateTime.of(2026, 12, 21, 9, 0));
		properties.setFinishDate(LocalDateTime.of(2026, 12, 23, 17, 30));
		properties.setMinutesPerDay(450);
		properties.setMinutesPerWeek(2250);
		Path target = folder.resolve("new.mpp");
		Mpp14Writer writer = new Mpp14Writer();
		writer.write(project, target.toFile());
		assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> writer.write(project, target.toFile()));
		var result = new MPPReader().read(target.toFile());
		var actual = result.getProjectProperties();
		assertEquals(14, actual.getMppFileType());
		assertEquals(properties.getProjectTitle(), actual.getProjectTitle());
		assertEquals(properties.getStartDate(), actual.getStartDate());
		assertEquals(properties.getFinishDate(), actual.getFinishDate());
		assertEquals(450, actual.getMinutesPerDay());
		assertEquals(2250, actual.getMinutesPerWeek());
		assertTrue(result.getIgnoredErrors().isEmpty(), () -> result.getIgnoredErrors().toString());
	}

	@Test
	void sharesStorageHierarchyWithProject2019() throws IOException {
		ProjectFile project = new ProjectFile();
		project.addTask().setName("a".repeat(2200));
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		new Mpp14Writer().write(project, out);
		Path fixture = Path.of("testdata/mpxj/project2019/task-links-project2019-mpp14.mpp");
		try (POIFSFileSystem reference = new POIFSFileSystem(fixture.toFile(), true);
				POIFSFileSystem actual = new POIFSFileSystem(new ByteArrayInputStream(out.toByteArray()))) {
			assertEquals(reference.getRoot().getStorageClsid(), actual.getRoot().getStorageClsid());
			for (POIFSFileSystem file : List.of(reference, actual)) {
				DirectoryNode root = file.getRoot();
				DirectoryNode storage = (DirectoryNode) root.getEntry("   114");
				DirectoryNode tasks = (DirectoryNode) storage.getEntry("TBkndTask");
				assertTrue(root.hasEntry("Props14"));
				assertTrue(storage.hasEntry("Props"));
				for (String stream : List.of("FixedMeta", "FixedData", "Fixed2Meta", "Fixed2Data", "VarMeta", "Var2Data")) {
					assertTrue(tasks.hasEntry(stream), stream);
				}
			}
		}
	}
}
