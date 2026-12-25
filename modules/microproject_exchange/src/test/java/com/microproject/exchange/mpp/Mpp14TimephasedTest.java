/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDateTime;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.Duration;
import org.mpxj.ProjectFile;
import org.mpxj.TimeUnit;
import org.mpxj.TimephasedWork;
import org.mpxj.WorkContour;
import org.mpxj.mpp.MPPReader;

class Mpp14TimephasedTest {
	@Test
	void roundTripsSplitRemainingWork() throws Exception {
		var assignment = assignment();
		assignment.getTask().setDuration(Duration.getInstance(2, TimeUnit.DAYS));
		assignment.setWork(Duration.getInstance(8, TimeUnit.HOURS));
		assignment.setRemainingWork(Duration.getInstance(8, TimeUnit.HOURS));
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 4));
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-07T08:00", "2025-01-07T12:00", 4));
		var output = new java.io.ByteArrayOutputStream();
		new Mpp14Writer().write(assignment.getParentFile(), output);
		var read = new org.mpxj.mpp.MPPReader().read(new java.io.ByteArrayInputStream(output.toByteArray()));
		var periods = read.getResourceAssignments().getFirst().getRawTimephasedRemainingRegularWork();
		assertEquals(3, periods.size());
		assertEquals(0, periods.get(1).getTotalAmount().getDuration(), 0.001);
		assertEquals(LocalDateTime.parse("2025-01-07T08:00"), periods.get(2).getStart());
	}
	@Test
	void encodesActualWorkPeriods() throws Exception {
		var assignment = assignment();
		assignment.getRawTimephasedActualRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 4));
		assignment.getRawTimephasedActualRegularWork().add(item("2025-01-07T08:00", "2025-01-07T12:00", 4));
		var data = java.nio.ByteBuffer.wrap(Mpp14Timephased.actual(assignment)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		assertEquals(3, data.getShort(0));
		assertEquals(240000.0, data.getDouble(36));
		assertEquals(240000.0, data.getDouble(56));
		assertEquals(480000.0, data.getDouble(76));
	}
	@Test
	void rejectsOverlappingWork() throws Exception {
		var assignment = assignment();
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 4));
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T11:00", "2025-01-06T17:00", 5));
		assertThrows(java.io.IOException.class, () -> Mpp14Timephased.remaining(assignment));
	}
	@Test
	void preservesGapAsZeroWorkBlock() throws Exception {
		var assignment = assignment();
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 4));
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-07T08:00", "2025-01-07T12:00", 4));
		var bytes = java.nio.ByteBuffer.wrap(Mpp14Timephased.remaining(assignment)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		assertEquals(3, bytes.getShort(0));
		assertEquals(bytes.getDouble(44), bytes.getDouble(72));
		assertEquals(480000.0, bytes.getDouble(100), 0.001);
	}

	@Test
	void namedAndCustomPlannedContoursSurviveIndependentReader() throws Exception {
		var contours = List.of(WorkContour.FLAT, WorkContour.BACK_LOADED, WorkContour.FRONT_LOADED,
			WorkContour.DOUBLE_PEAK, WorkContour.EARLY_PEAK, WorkContour.LATE_PEAK,
			WorkContour.BELL, WorkContour.TURTLE, WorkContour.CONTOURED);
		for (var contour : contours) {
			var assignment = assignment();
			assignment.getTask().setDuration(Duration.getInstance(2, TimeUnit.DAYS));
			assignment.setWork(Duration.getInstance(6, TimeUnit.HOURS));
			assignment.setRemainingWork(Duration.getInstance(6, TimeUnit.HOURS));
			assignment.setWorkContour(contour);
			assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 2));
			assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-07T08:00", "2025-01-07T12:00", 4));
			var bytes = new ByteArrayOutputStream();
			new Mpp14Writer().write(assignment.getParentFile(), bytes);
			var saved = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray())).getResourceAssignments().getFirst();
			assertEquals(contour, saved.getWorkContour(), contour.toString());
			var rows = saved.getRawTimephasedRemainingRegularWork();
			assertEquals(3, rows.size());
			assertEquals(List.of(120.0, 0.0, 240.0), rows.stream()
				.map(row -> row.getTotalAmount().convertUnits(TimeUnit.MINUTES,
					saved.getParentFile().getProjectProperties()).getDuration()).toList());
			assertEquals(LocalDateTime.parse("2025-01-07T08:00"), rows.getLast().getStart());
			// Corruption of only the intended contour must also be refused by the strict reader.
			assignment.setWorkContour(contour == WorkContour.FLAT ? WorkContour.CONTOURED : WorkContour.FLAT);
			var mismatch = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(assignment.getParentFile(), bytes.toByteArray()));
			assertTrue(mismatch.getMessage().contains("work contour"), mismatch.getMessage());
		}
	}

	@Test
	void importedSplitRetainsItsCustomContourIdentityAndWorkThroughBinaryReopen() throws Exception {
		Path path = Path.of("testdata/mpxj/mpp9timephasedsegments.mpp").toAbsolutePath();
		var importer = new com.microproject.exchange.mpx.MspImporter();
		var project = importer.importProject(path.toString(), (v, l) -> {});
		var task = (com.microproject.model.task.NormalTask) project.findByUniqueId(17);
		assertEquals(288_000_000L, task.getDurationMillis());
		long day = 86_400_000L;
		task.split(this, task.getStart() + day, task.getStart() + 2 * day);
		var out = new ByteArrayOutputStream();
		new Mpp14Writer().write(Mpp14Export.snapshot(project), out);
		var independent = new MPPReader().read(new ByteArrayInputStream(out.toByteArray()));
		var saved = independent.getTaskByUniqueID(17).getResourceAssignments().getFirst();
		assertEquals(WorkContour.CONTOURED, saved.getWorkContour());
		assertEquals(LocalDateTime.parse("2011-02-07T08:00"), saved.getStart());
		assertEquals(LocalDateTime.parse("2011-02-21T17:00"), saved.getFinish());
		assertEquals(List.of(60.0,120.0,180.0,240.0,300.0,360.0,420.0,480.0,540.0,600.0),
			saved.getRawTimephasedRemainingRegularWork().stream().map(row -> row.getTotalAmount()
				.convertUnits(TimeUnit.MINUTES, independent.getProjectProperties()).getDuration()).filter(v -> v > 0).toList());
		var reopened = importer.importProject(new ByteArrayInputStream(out.toByteArray()), "mpp", (v, l) -> {});
		var reopenedTask = (com.microproject.model.task.NormalTask) reopened.findByUniqueId(17);
		var reopenedAssignment = (com.microproject.model.assignment.Assignment) reopenedTask.getAssignments().iterator().next();
		// #3338 separately tracks the reimported split duration being 88h rather than 80h.
		// This writer regression checks contour identity and quantities, not a claim
		// that the reopened schedule duration is already repaired.
		assertEquals(198_000_000L, reopenedAssignment.getWork(null));
		assertEquals(0L, reopenedAssignment.getActualWork(null));
		assertEquals(198_000_000L, reopenedAssignment.getRemainingWork());
		assertTrue(reopenedAssignment.hasImportedTimephasedWork());
		assertEquals(com.microproject.model.assignment.contour.ContourTypes.Kind.CONTOURED, reopenedAssignment.getWorkContourTypeKind());
		assertEquals(task.getStart(), reopenedTask.getStart());
		assertEquals(task.getEnd(), reopenedTask.getEnd());
		assertEquals(task.getTaskSplitIntervals(), reopenedTask.getTaskSplitIntervals());
		assertEquals(task.getStart(), reopenedAssignment.getStart());
		assertEquals(task.getEnd(), reopenedAssignment.getEnd());
		assertEquals(1.25, reopenedAssignment.getUnits());
	}

	@Test
	void namedContourWithoutRawRowsCarriesOnlyMetadata() throws Exception {
		for (boolean completed : List.of(false, true)) {
			var assignment = assignment();
			assignment.getTask().setDuration(Duration.getInstance(2, TimeUnit.DAYS));
			assignment.setWork(Duration.getInstance(6, TimeUnit.HOURS));
			assignment.setActualWork(Duration.getInstance(completed ? 6 : 0, TimeUnit.HOURS));
			assignment.setRemainingWork(Duration.getInstance(completed ? 0 : 6, TimeUnit.HOURS));
			assertTrue(assignment.getRawTimephasedRemainingRegularWork().isEmpty());
			// MPXJ synthesizes fallback rows from scalar Work when raw periods are absent.
			// Capture its ordinary absent-contour behavior as a control.
			var controlOutput = new ByteArrayOutputStream();
			new Mpp14Writer().write(assignment.getParentFile(), controlOutput);
			var control = new MPPReader().read(new ByteArrayInputStream(controlOutput.toByteArray())).getResourceAssignments().getFirst();
			assertEquals(WorkContour.FLAT, control.getWorkContour());
			assignment.setWorkContour(WorkContour.TURTLE);
			var header = java.nio.ByteBuffer.wrap(Mpp14Timephased.remaining(assignment)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
			assertEquals(44, header.capacity());
			assertEquals(0, header.getShort(0));
			assertEquals(0.0, header.getDouble(16));
			assertEquals(7, header.getShort(28));
			var output = new ByteArrayOutputStream();
			new Mpp14Writer().write(assignment.getParentFile(), output);
			var saved = new MPPReader().read(new ByteArrayInputStream(output.toByteArray())).getResourceAssignments().getFirst();
			assertEquals(WorkContour.TURTLE, saved.getWorkContour());
			assertEquals(360.0, saved.getWork().convertUnits(TimeUnit.MINUTES,
				saved.getParentFile().getProjectProperties()).getDuration());
			assertEquals(completed ? 360.0 : 0.0, saved.getActualWork().convertUnits(TimeUnit.MINUTES,
				saved.getParentFile().getProjectProperties()).getDuration());
			assertEquals(completed ? 0.0 : 360.0, saved.getRemainingWork().convertUnits(TimeUnit.MINUTES,
				saved.getParentFile().getProjectProperties()).getDuration());
			assertEquals(control.getRawTimephasedRemainingRegularWork().stream().map(Mpp14TimephasedTest::period).toList(),
				saved.getRawTimephasedRemainingRegularWork().stream().map(Mpp14TimephasedTest::period).toList());
		}
	}

	@Test
	void corruptedContourMarkerIsNotAcceptedWithUnchangedWorkRows() throws Exception {
		checkCorruptedContour(WorkContour.CONTOURED, 8, List.of(0, 65535));
		// MPXJ decodes code 65535 as FLAT; strict logical label equality alone
		// therefore cannot reject this corruption for explicit or default FLAT.
		checkCorruptedContour(WorkContour.FLAT, 0, List.of(65535));
		checkCorruptedContour(null, 0, List.of(65535));
	}

	private static void checkCorruptedContour(WorkContour contour, int expectedCode, List<Integer> replacements)
			throws Exception {
		var assignment = assignment();
		assignment.getTask().setDuration(Duration.getInstance(2, TimeUnit.DAYS));
		assignment.setWork(Duration.getInstance(6, TimeUnit.HOURS));
		assignment.setRemainingWork(Duration.getInstance(6, TimeUnit.HOURS));
		assignment.setWorkContour(contour);
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 2));
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-07T08:00", "2025-01-07T12:00", 4));
		var bytes = new ByteArrayOutputStream();
		new Mpp14Writer().write(assignment.getParentFile(), bytes);
		var valid = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray())).getResourceAssignments().getFirst();
		for (int replacement : replacements) {
			try (var file = new org.apache.poi.poifs.filesystem.POIFSFileSystem(new ByteArrayInputStream(bytes.toByteArray()))) {
				var project = (org.apache.poi.poifs.filesystem.DirectoryNode) file.getRoot().getEntry("   114");
				var table = (org.apache.poi.poifs.filesystem.DirectoryNode) project.getEntry("TBkndAssn");
				byte[] index;
				byte[] data;
				try (var in = table.createDocumentInputStream("VarMeta")) { index = in.readAllBytes(); }
				try (var in = table.createDocumentInputStream("Var2Data")) { data = in.readAllBytes(); }
				var records = java.nio.ByteBuffer.wrap(index).order(java.nio.ByteOrder.LITTLE_ENDIAN);
				var work = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
				int matched = 0;
				for (int i = 0; i < records.getInt(8); i++) {
					int pos = 24 + 12 * i;
					if (records.getInt(pos) == assignment.getUniqueID() && records.getInt(pos + 8) == 49) {
						int offset = records.getInt(pos + 4);
						assertTrue(work.getInt(offset) >= 30);
						assertEquals(expectedCode, work.getShort(offset + 4 + 28));
						work.putShort(offset + 4 + 28, (short) replacement);
						matched++;
					}
				}
				assertEquals(1, matched);
				table.createOrUpdateDocument("Var2Data", new ByteArrayInputStream(data));
				var changed = new ByteArrayOutputStream();
				file.writeFilesystem(changed);
				var read = new MPPReader().read(new ByteArrayInputStream(changed.toByteArray())).getResourceAssignments().getFirst();
				assertEquals(WorkContour.FLAT, read.getWorkContour());
				assertEquals(valid.getRawTimephasedRemainingRegularWork().stream().map(Mpp14TimephasedTest::period).toList(),
					read.getRawTimephasedRemainingRegularWork().stream().map(Mpp14TimephasedTest::period).toList());
				var failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(assignment.getParentFile(), changed.toByteArray()));
				assertTrue(failure.getMessage().contains("work contour"), failure.getMessage());
			}
		}
	}

	@Test
	void highWordContourDecoyCannotHideDuplicateFromBinaryAudit() throws Exception {
		var assignment = assignment();
		assignment.getTask().setDuration(Duration.getInstance(2, TimeUnit.DAYS));
		assignment.setWork(Duration.getInstance(6, TimeUnit.HOURS));
		assignment.setRemainingWork(Duration.getInstance(6, TimeUnit.HOURS));
		assignment.setWorkContour(WorkContour.FLAT);
		assignment.setText(1, "Other assignment field");
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 2));
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-07T08:00", "2025-01-07T12:00", 4));
		var bytes = new ByteArrayOutputStream();
		new Mpp14Writer().write(assignment.getParentFile(), bytes);
		var valid = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray())).getResourceAssignments().getFirst();
		try (var file = new org.apache.poi.poifs.filesystem.POIFSFileSystem(new ByteArrayInputStream(bytes.toByteArray()))) {
			var project = (org.apache.poi.poifs.filesystem.DirectoryNode) file.getRoot().getEntry("   114");
			var table = (org.apache.poi.poifs.filesystem.DirectoryNode) project.getEntry("TBkndAssn");
			byte[] index;
			byte[] data;
			try (var in = table.createDocumentInputStream("VarMeta")) { index = in.readAllBytes(); }
			try (var in = table.createDocumentInputStream("Var2Data")) { data = in.readAllBytes(); }
			var records = java.nio.ByteBuffer.wrap(index).order(java.nio.ByteOrder.LITTLE_ENDIAN);
			var work = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
			int marker = -1;
			for (int i = 0; i < records.getInt(8); i++) {
				int pos = 24 + 12 * i;
				if (records.getInt(pos) == assignment.getUniqueID() && records.getInt(pos + 8) == 49) {
					assertEquals(-1, marker);
					marker = records.getInt(pos + 4);
				}
			}
			assertTrue(marker >= 0);
			int length = work.getInt(marker);
			assertEquals(0, work.getShort(marker + 4 + 28));
			byte[] copy = java.util.Arrays.copyOfRange(data, marker, marker + 4 + length);
			java.nio.ByteBuffer.wrap(copy).order(java.nio.ByteOrder.LITTLE_ENDIAN).putShort(4 + 28, (short) 65535);
			byte[] newIndex = java.util.Arrays.copyOf(index, index.length + 12);
			java.nio.ByteBuffer.wrap(newIndex).order(java.nio.ByteOrder.LITTLE_ENDIAN)
				.putInt(8, records.getInt(8) + 1).putInt(20, data.length + copy.length)
				.putInt(index.length, assignment.getUniqueID()).putInt(index.length + 4, data.length)
				.putInt(index.length + 8, 0x00010031);
			byte[] newData = java.util.Arrays.copyOf(data, data.length + copy.length);
			System.arraycopy(copy, 0, newData, data.length, copy.length);
			table.createOrUpdateDocument("VarMeta", new ByteArrayInputStream(newIndex));
			table.createOrUpdateDocument("Var2Data", new ByteArrayInputStream(newData));
			var changed = new ByteArrayOutputStream();
			file.writeFilesystem(changed);
			var read = new MPPReader().read(new ByteArrayInputStream(changed.toByteArray())).getResourceAssignments().getFirst();
			assertEquals(WorkContour.FLAT, read.getWorkContour());
			assertEquals("Other assignment field", read.getText(1));
			assertEquals(valid.getRawTimephasedRemainingRegularWork().stream().map(Mpp14TimephasedTest::period).toList(),
				read.getRawTimephasedRemainingRegularWork().stream().map(Mpp14TimephasedTest::period).toList());
			var failure = assertThrows(IOException.class, () -> Mpp14ReadBack.verify(assignment.getParentFile(), changed.toByteArray()));
			assertTrue(failure.getMessage().contains("work contour field ID"), failure.getMessage());
		}
	}

	@Test
	void unsupportedNamedContourNeverPublishes(@TempDir Path directory) throws Exception {
		var assignment = assignment();
		assignment.getTask().setDuration(Duration.getInstance(2, TimeUnit.DAYS));
		assignment.setWorkContour(new WorkContour(99, "Unknown", false, 0.25, 0.75));
		assignment.getRawTimephasedRemainingRegularWork().add(item("2025-01-06T08:00", "2025-01-06T12:00", 2));
		var path = directory.resolve("missing.mpp");
		var existing = directory.resolve("existing.mpp");
		byte[] original = {1, 2, 3};
		Files.write(existing, original);
		var writer = new Mpp14Writer();
		var failure = assertThrows(IOException.class, () -> writer.write(assignment.getParentFile(), path.toFile()));
		assertTrue(failure.getMessage().contains("work contour"), failure.getMessage());
		assertFalse(Files.exists(path));
		var bytes = new ByteArrayOutputStream();
		bytes.write(original);
		assertThrows(IOException.class, () -> writer.write(assignment.getParentFile(), bytes));
		assertArrayEquals(original, bytes.toByteArray());
		assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> writer.write(assignment.getParentFile(), existing.toFile()));
		assertArrayEquals(original, Files.readAllBytes(existing));
	}

	private static List<?> period(TimephasedWork row) {
		return List.of(row.getStart(), row.getFinish(), row.getTotalAmount().getUnits(), row.getTotalAmount().getDuration());
	}

	private static org.mpxj.ResourceAssignment assignment() {
		var project = new ProjectFile();
		project.setDefaultCalendar(project.addDefaultBaseCalendar());
		var task = project.addTask();
		task.setName("Split");
		task.setStart(LocalDateTime.parse("2025-01-06T08:00"));
		task.setFinish(LocalDateTime.parse("2025-01-07T17:00"));
		var resource = project.addResource();
		resource.setName("Operator");
		var assignment = task.addResourceAssignment(resource);
		assignment.setUnits(100);
		assignment.setStart(task.getStart());
		assignment.setFinish(task.getFinish());
		assignment.setResume(task.getStart());
		return assignment;
	}

	private static TimephasedWork item(String start, String finish, double hours) {
		var item = new TimephasedWork();
		item.setStart(LocalDateTime.parse(start));
		item.setFinish(LocalDateTime.parse(finish));
		item.setTotalAmount(Duration.getInstance(hours, TimeUnit.HOURS));
		return item;
	}
}
