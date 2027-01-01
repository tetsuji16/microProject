/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package test.com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.mpxj.MPXJException;
import org.mpxj.ProjectFile;
import org.mpxj.ProjectCalendar;
import org.mpxj.Task;
import org.mpxj.mspdi.MSPDIWriter;
import org.mpxj.writer.ProjectWriter;
import com.microproject.exchange.ProjectWriterFactory;
import com.microproject.exchange.xlsx.MicroProjectXlsxReader;

import com.microproject.collaboration.ProjectMergeService;
import com.microproject.exchange.MicrosoftImporter;
import com.microproject.exchange.BoundedInput;
import com.microproject.exchange.DefaultFileImporterProvider;
import com.microproject.exchange.FileImporterPortAdapter;
import com.microproject.exchange.LocalFileImporter;
import com.microproject.exchange.xlsx.MicroProjectXlsxWriter;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.ProjectFactory;
import com.microproject.port.ImportPort;
import com.microproject.port.PortDiagnostic;
import com.microproject.port.PortRegistry;
import com.microproject.port.PortResult;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.collaboration.CollaborationMetadataStore;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.session.FileHelper;
import com.microproject.session.LocalSession;
import com.microproject.session.SessionFactory;
import com.microproject.session.LoadOptions;
import com.microproject.undo.DataFactoryUndoController;

public class XlsxSupportTest {
	@Test
	void xlsxInputReaderAcceptsExactLimitAndRejectsTheNextByte() throws Exception {
		String property = BoundedInput.XLSX_MAX_IMPORT_BYTES_PROPERTY;
		String previous = System.getProperty(property);
		try {
			System.setProperty(property, "4");
			assertEquals(4, BoundedInput.readXlsxImport(new ByteArrayInputStream(new byte[] {1, 2, 3, 4})).length);
			try {
				BoundedInput.readXlsxImport(new ByteArrayInputStream(new byte[] {1, 2, 3, 4, 5}));
				fail("Input over the configured limit must be rejected");
			} catch (java.io.IOException expected) {
				assertTrue(expected.getMessage().contains("4 bytes"));
			}
		} finally {
			if (previous == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, previous);
			}
		}
	}

	@Test
	void bothXlsxImportersRejectOverLimitBeforeParsing() throws Exception {
		String property = BoundedInput.XLSX_MAX_IMPORT_BYTES_PROPERTY;
		String previous = System.getProperty(property);
		try {
			System.setProperty(property, "4");
			try {
				new MspImporter().importProject(new ByteArrayInputStream(new byte[5]), "xlsx",
					(progress, label) -> {});
				fail("Direct importer must reject over-limit XLSX input");
			} catch (java.io.IOException expected) {
				assertTrue(expected.getMessage().contains("configured limit"));
			}

			MicrosoftImporter importer = new MicrosoftImporter();
			importer.setFileName("oversized.xlsx");
			final boolean[] streamClosed = {false};
			try {
				importer.loadProject(new ByteArrayInputStream(new byte[5]) {
					@Override
					public void close() throws java.io.IOException {
						streamClosed[0] = true;
						super.close();
					}
				});
				fail("Microsoft importer must reject over-limit XLSX input");
			} catch (java.io.IOException expected) {
				assertTrue(expected.getMessage().contains("configured limit"));
			}
			assertFalse(com.microproject.util.Environment.isImporting());
			assertTrue(streamClosed[0], "rejected input must release the caller's stream");

			System.setProperty(property, "invalid");
			final boolean[] invalidConfigStreamClosed = {false};
			try {
				new MicrosoftImporter().parse(new ByteArrayInputStream(new byte[1]) {
					@Override
					public void close() throws java.io.IOException {
						invalidConfigStreamClosed[0] = true;
						super.close();
					}
				}, "xlsx");
				fail("Invalid byte-limit configuration must be reported");
			} catch (IllegalArgumentException expected) {
				assertTrue(expected.getMessage().contains("microproject.xlsx.maxImportBytes"));
			}
			assertFalse(com.microproject.util.Environment.isImporting());
			assertTrue(invalidConfigStreamClosed[0], "invalid configuration must release the caller's stream");
			System.setProperty(property, "4");

			File oversizedFile = File.createTempFile("oversized-xlsx", ".xlsx");
			oversizedFile.deleteOnExit();
			try (FileOutputStream output = new FileOutputStream(oversizedFile)) {
				output.write(new byte[5]);
			}
			MicrosoftImporter fileImporter = new MicrosoftImporter();
			fileImporter.setFileName(oversizedFile.getAbsolutePath());
			try {
				fileImporter.importFile();
				fail("File-based Microsoft importer must reject over-limit XLSX input");
			} catch (java.io.IOException expected) {
				assertTrue(expected.getMessage().contains("configured limit"));
			}
			assertFalse(com.microproject.util.Environment.isImporting());
		} finally {
			if (previous == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, previous);
			}
		}
	}

	@Test
	void malformedXlsxResetsImportingStateAndClosesInput() throws Exception {
		String property = BoundedInput.XLSX_MAX_IMPORT_BYTES_PROPERTY;
		String previous = System.getProperty(property);
		try {
			System.setProperty(property, "1024");
			MicrosoftImporter importer = new MicrosoftImporter();
			importer.setFileName("malformed.xlsx");
			final boolean[] streamClosed = {false};
			try {
				importer.loadProject(new ByteArrayInputStream(new byte[] {1, 2, 3, 4}) {
					@Override
					public void close() throws java.io.IOException {
						streamClosed[0] = true;
						super.close();
					}
				});
				fail("Malformed XLSX must fail import");
			} catch (Exception expected) {
				assertFalse(importer.getProject() != null, "failure must occur before domain conversion");
			}
			assertTrue(streamClosed[0], "import must close the caller's stream");
			assertFalse(com.microproject.util.Environment.isImporting(),
				"failed parsing must not leave the global importing flag set");
		} finally {
			if (previous == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, previous);
			}
		}
	}

	@Test
	void fileHelperAcceptsMppForImportAndCopyExport() {
		assertTrue(FileHelper.isFileNameAllowed("plan.mpp", false));
		assertTrue(FileHelper.isFileNameAllowed("plan.mpp", true));
		assertTrue(FileHelper.isExportOnlyFile("plan.mpp"));
		assertEquals(FileHelper.MSP_FILE_TYPE, FileHelper.getFileType("plan.mpp"));
	}

	@Test
	void collaborationDoesNotRecognizeMpp() {
		assertFalse(CollaborationMetadataStore.isMpoCollaborationCandidate("plan.mpp"));
	}

	@Test
	void mspImporterCanReadMpp() throws Exception {
		File sample = new File("modules/microproject_exchange/testdata/New Product.mpp");
		if (!sample.exists()) {
			sample = new File("testdata/New Product.mpp");
		}
		assertTrue(sample.exists());

		MspImporter importer = new MspImporter();
		com.microproject.model.task.Project imported = importer.importProject(sample.getAbsolutePath(), new MspImporter.ProgressClosure() {
			@Override
			public void updateProgress(float progress, String label) {
			}
		});

		assertNotNull(imported);
		assertTrue(imported.getTasks().size() > 0);
		assertTrue(imported.getTasks().stream()
			.anyMatch(task -> task instanceof com.microproject.model.task.NormalTask normalTask
				&& !normalTask.getAssignments().isEmpty()));
	}

	@Test
	void fileHelperAcceptsXlsx() {
		assertTrue(FileHelper.isFileNameAllowed("plan.xlsx", true));
		assertTrue(FileHelper.isFileNameAllowed("plan.xlsx", false));
		assertEquals(FileHelper.MSP_FILE_TYPE, FileHelper.getFileType("plan.xlsx"));
	}

	@Test
	void collaborationDoesNotRecognizeXlsx() {
		assertFalse(CollaborationMetadataStore.isMpoCollaborationCandidate("plan.xlsx"));
	}

	@Test
	void projectWriterFactorySupportsXlsx() throws Exception {
		ProjectWriter writer = ProjectWriterFactory.forFile("plan.xlsx");
		assertNotNull(writer);
	}

	/** #3016: what the application holds after opening a summary-sheets-only workbook with encoded lags. */
	@Test
	void oldEncodedLagReachesTheApplicationProjectAsTheSameSpan() throws Exception {
		var defaults = com.microproject.datatype.DurationDefaults.PRODUCT_DEFAULTS;
		int days = com.microproject.datatype.TimeUnit.DAYS;
		long twoDays = com.microproject.datatype.Duration.getInstance(2, days, defaults);
		Object[] cells = { (double) twoDays, String.valueOf(twoDays),
				(double) com.microproject.datatype.Duration.getInstance(-2, days, defaults),
				(double) com.microproject.datatype.Duration.getInstance(2, com.microproject.datatype.TimeUnit.WEEKS, defaults),
				(double) com.microproject.datatype.Duration.getInstance(2, com.microproject.datatype.TimeUnit.ELAPSED_DAYS, defaults) };
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (XSSFWorkbook workbook = new XSSFWorkbook()) {
			org.apache.poi.ss.usermodel.Sheet tasks = workbook.createSheet("Tasks");
			writeRow(tasks, 0, "UID", "ID", "ParentUID", "Name", "Notes");
			writeRow(tasks, 1, 1.0, 1.0, null, "Pred", null);
			writeRow(workbook.createSheet("Resources"), 0, "UID", "ID", "Name", "Notes", "Group", "Email", "MaxUnits");
			writeRow(workbook.createSheet("Assignments"), 0, "TaskUID", "ResourceUID", "Units", "Delay", "LevelingDelay",
					"WorkContour");
			org.apache.poi.ss.usermodel.Sheet deps = workbook.createSheet("Dependencies");
			writeRow(deps, 0, "SuccessorUniqueID", "PredecessorUniqueID", "Type", "Lag");
			for (int i = 0; i < cells.length; i++) {
				writeRow(tasks, i + 2, i + 2.0, i + 2.0, null, "Succ" + i, null);
				writeRow(deps, i + 1, i + 2.0, 1.0, 1.0, cells[i]);
			}
			workbook.write(out);
		}

		var project = new com.microproject.exchange.mpx.MspImporter()
				.importProject(new ByteArrayInputStream(out.toByteArray()), "xlsx", (progress, label) -> { });
		Map<String, Long> lags = new java.util.TreeMap<>();
		for (var task : project.getTaskList()) {
			for (Object edge : ((com.microproject.model.task.Task) task).getPredecessorList()) {
				lags.put(((com.microproject.model.task.Task) task).getName(),
						((com.microproject.model.dependency.Dependency) edge).getLag());
			}
		}

		long workingDay = 480L * 60_000L;
		assertEquals(Map.of("Succ0", 2 * workingDay, "Succ1", 2 * workingDay, "Succ2", -2 * workingDay,
				"Succ3", 10 * workingDay,
				"Succ4", com.microproject.datatype.Duration.setAsElapsed(2L * 24L * 60L * 60_000L)), lags);
	}

	@Test
	void xlsxDependencyLagRoundTrip() throws Exception {
		// Issue #162: the Dependencies sheet Lag column was written but never read,
		// silently dropping every dependency lag on the summary-sheet fallback path.
		// Build a workbook containing only the summary sheets (no MSPDI payload)
		// so the reader must use readDependencies().
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (XSSFWorkbook workbook = new XSSFWorkbook()) {
			org.apache.poi.ss.usermodel.Sheet tasks = workbook.createSheet("Tasks");
			writeRow(tasks, 0, "UID", "ID", "ParentUID", "Name", "Notes");
			writeRow(tasks, 1, 1.0, 1.0, null, "Pred", null);
			writeRow(tasks, 2, 2.0, 2.0, null, "Succ", null);
			writeRow(tasks, 3, 3.0, 3.0, null, "OtherSucc", null);
			writeRow(tasks, 4, 4.0, 4.0, null, "PercentSucc", null);
			writeRow(tasks, 5, 5.0, 5.0, null, "ElapsedSucc", null);
			writeRow(tasks, 6, 6.0, 6.0, null, "TextMillisSucc", null);
			writeRow(tasks, 7, 7.0, 7.0, null, "ElapsedYearSucc", null);
			writeRow(tasks, 8, 8.0, 8.0, null, "EncodedTextSucc", null);
			org.apache.poi.ss.usermodel.Sheet resources = workbook.createSheet("Resources");
			writeRow(resources, 0, "UID", "ID", "Name", "Notes", "Group", "Email", "MaxUnits");
			org.apache.poi.ss.usermodel.Sheet assignments = workbook.createSheet("Assignments");
			writeRow(assignments, 0, "TaskUID", "ResourceUID", "Units", "Delay", "LevelingDelay", "WorkContour");
			org.apache.poi.ss.usermodel.Sheet deps = workbook.createSheet("Dependencies");
			writeRow(deps, 0, "SuccessorUniqueID", "PredecessorUniqueID", "Type", "Lag");
			writeRow(deps, 1, 2.0, 1.0, 0.0, "2.0d");            // MPXJ toString form
			writeRow(deps, 2, 3.0, 1.0, 0.0, "-1.0h");           // negative lead
			writeRow(deps, 3, 4.0, 1.0, 0.0, "50.0%");           // MPXJ percent form
			writeRow(deps, 4, 5.0, 1.0, 0.0, "2.0ed");           // elapsed
			writeRow(deps, 5, 6.0, 1.0, 0.0, "-3600250");       // summary writer uses text cells
			writeRow(deps, 6, 7.0, 1.0, 0.0, "1ey");
			// older writers stored the encoded long (unit flags in bits 57+) as a text cell
			writeRow(deps, 7, 8.0, 1.0, 0.0, String.valueOf(com.microproject.datatype.Duration.getInstance(2,
					com.microproject.datatype.TimeUnit.DAYS, com.microproject.datatype.DurationDefaults.PRODUCT_DEFAULTS)));
			workbook.write(out);
		}

		ProjectFile reloaded = new MicroProjectXlsxReader().read(new ByteArrayInputStream(out.toByteArray()));
		Map<String, Task> byName = new HashMap<String, Task>();
		for (Task task : reloaded.getTasks()) {
			if (task.getName() != null) {
				byName.put(task.getName(), task);
			}
		}

		assertEquals(2L * 24L * 60L * 60L * 1000L,
				com.microproject.exchange.mpx.converter.MpxUtils.toMillis(byName.get("Succ").getPredecessors().get(0).getLag(), null));
		assertEquals(-1L * 60L * 60L * 1000L,
				com.microproject.exchange.mpx.converter.MpxUtils.toMillis(byName.get("OtherSucc").getPredecessors().get(0).getLag(), null));
		org.mpxj.Duration percentLag = byName.get("PercentSucc").getPredecessors().get(0).getLag();
		assertEquals(org.mpxj.TimeUnit.PERCENT, percentLag.getUnits());
		assertEquals(50.0, percentLag.getDuration(), 0.0001);
		var textLag = byName.get("TextMillisSucc").getPredecessors().get(0).getLag();
		assertEquals(-3_600_250L, com.microproject.exchange.normalize.ExternalDuration.toMillis(textLag, null));
		org.mpxj.Duration encodedTextLag = byName.get("EncodedTextSucc").getPredecessors().get(0).getLag();
		assertEquals(org.mpxj.TimeUnit.DAYS, encodedTextLag.getUnits());
		// Same decoding as a numeric cell holding the encoded long: two working days, not about 2^57 ms.
		assertEquals(2.0, encodedTextLag.getDuration(), 0.0001);
		var yearLag = byName.get("ElapsedYearSucc").getPredecessors().get(0).getLag();
		long yearMillis = com.microproject.datatype.Duration.millis(
				com.microproject.exchange.normalize.ExternalDuration.toMillis(yearLag, null));
		assertEquals(31_536_000_000L, yearMillis);
		assertEquals(com.microproject.exchange.normalize.ExternalDuration.parseMspdiMillis("P1Y").longValue(), yearMillis);
		org.mpxj.Duration elapsedLag = byName.get("ElapsedSucc").getPredecessors().get(0).getLag();
		assertEquals(2L * 24L * 60L * 60L * 1000L,
				com.microproject.datatype.Duration.millis(com.microproject.exchange.mpx.converter.MpxUtils.toMillis(elapsedLag, null)));
	}

	@Test
	void externalXlsxSummaryFallbackPreservesHierarchyUnitsAndProgress() throws Exception {
		// Hand-authored summary sheets exercise the advertised external-workbook
		// fallback without the native payload or embedded MSPDI XML. The literal
		// rows define the expected parent, assignment percent, and task progress.
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (XSSFWorkbook workbook = new XSSFWorkbook()) {
			org.apache.poi.ss.usermodel.Sheet tasks = workbook.createSheet("Tasks");
			writeRow(tasks, 0, "UniqueID", "ID", "ParentUniqueID", "Name", "Notes", "Start", "Finish", "PercentComplete", "WBS");
			writeRow(tasks, 1, 10.0, 1.0, null, "Release", null, null, null, null, "1");
			writeRow(tasks, 2, 11.0, 2.0, 10.0, "Deploy", null, null, null, 40.0, "1.1");
			writeRow(tasks, 3, 12.0, 3.0, 10.0, "Audit", null, null, null, 0.0, "1.2");
			writeRow(tasks, 4, 13.0, 4.0, 10.0, "Review", null, null, null, 0.0, "1.3");
			org.apache.poi.ss.usermodel.Sheet resources = workbook.createSheet("Resources");
			writeRow(resources, 0, "UniqueID", "ID", "Name", "Notes", "Group", "Email", "MaxUnits");
			writeRow(resources, 1, 7.0, 1.0, "Engineer", null, null, null, 50.0);
			org.apache.poi.ss.usermodel.Sheet assignments = workbook.createSheet("Assignments");
			writeRow(assignments, 0, "TaskUniqueID", "ResourceUniqueID", "Units", "Delay", "LevelingDelay", "WorkContour");
			writeRow(assignments, 1, 11.0, 7.0, 50.0);
			writeRow(assignments, 2, 12.0, 7.0, 0.0);
			writeRow(assignments, 3, 13.0, 7.0);
			workbook.write(out);
		}

		ProjectFile externalRead = new MicroProjectXlsxReader().read(new ByteArrayInputStream(out.toByteArray()));
		assertEquals(1, externalRead.getChildTasks().size());
		assertEquals(4, externalRead.getTasks().size());
		com.microproject.model.task.Project imported = new MspImporter().importProject(
			new ByteArrayInputStream(out.toByteArray()), "xlsx", (progress, label) -> {});
		com.microproject.model.task.Task parent = imported.getTaskList().stream()
			.filter(task -> "Release".equals(task.getName())).findFirst().orElseThrow();
		NormalTask child = (NormalTask) imported.getTaskList().stream()
			.filter(task -> "Deploy".equals(task.getName())).findFirst().orElseThrow();
		NormalTask zeroUnitTask = (NormalTask) imported.getTaskList().stream()
			.filter(task -> "Audit".equals(task.getName())).findFirst().orElseThrow();
		NormalTask missingUnitsTask = (NormalTask) imported.getTaskList().stream()
			.filter(task -> "Review".equals(task.getName())).findFirst().orElseThrow();

		assertEquals("Release", child.getWbsParentTask().getName());
		assertEquals(0.4D, child.getPercentComplete(), 0.0001D);
		assertEquals(1, child.getAssignments().size());
		assertEquals(0.5D, ((com.microproject.model.assignment.Assignment) child.getAssignments().get(0)).getUnits(), 0.0001D);
		assertEquals(0.0D, ((com.microproject.model.assignment.Assignment) zeroUnitTask.getAssignments().get(0)).getUnits(), 0.0001D);
		assertEquals(1.0D, ((com.microproject.model.assignment.Assignment) missingUnitsTask.getAssignments().get(0)).getUnits(), 0.0001D);
		assertEquals(0.5D, ((com.microproject.model.assignment.Assignment) child.getAssignments().get(0))
			.getResource().getMaximumUnits(), 0.0001D);
		assertEquals(3, parent.getWbsChildrenNodes().size());

		ByteArrayOutputStream exported = new ByteArrayOutputStream();
		new MicroProjectXlsxWriter().writeMicroProjectProject(imported, exported);
		String resourceUid = Long.toString(((com.microproject.model.assignment.Assignment) child.getAssignments().get(0))
			.getResource().getUniqueId());
		try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(exported.toByteArray()))) {
			org.apache.poi.ss.usermodel.Sheet exportedResources = workbook.getSheet("Resources");
			boolean wroteExpectedResourceCapacity = false;
			for (int rowIndex = 1; rowIndex <= exportedResources.getLastRowNum(); rowIndex++) {
				Row row = exportedResources.getRow(rowIndex);
				if (row != null && row.getCell(0) != null && row.getCell(6) != null
						&& resourceUid.equals(row.getCell(0).getStringCellValue())
						&& Math.abs(Double.parseDouble(row.getCell(6).getStringCellValue()) - 50.0D) < 0.0001D) {
					wroteExpectedResourceCapacity = true;
					break;
				}
			}
			assertTrue(wroteExpectedResourceCapacity, "50% resource capacity must use the summary sheet percent scale");

			org.apache.poi.ss.usermodel.Sheet exportedAssignments = workbook.getSheet("Assignments");
			String taskUid = Long.toString(child.getUniqueId());
			boolean wroteExpectedAssignmentAsPercent = false;
			for (int rowIndex = 1; rowIndex <= exportedAssignments.getLastRowNum(); rowIndex++) {
				Row row = exportedAssignments.getRow(rowIndex);
				if (row != null && row.getCell(0) != null && row.getCell(1) != null && row.getCell(2) != null
						&& taskUid.equals(row.getCell(0).getStringCellValue())
						&& resourceUid.equals(row.getCell(1).getStringCellValue())
						&& Math.abs(Double.parseDouble(row.getCell(2).getStringCellValue()) - 50.0D) < 0.0001D) {
					wroteExpectedAssignmentAsPercent = true;
					break;
				}
			}
			assertTrue(wroteExpectedAssignmentAsPercent, "50% assignment must use the summary sheet percent scale");
		}

		ByteArrayOutputStream summaryOnly = new ByteArrayOutputStream();
		try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(exported.toByteArray()))) {
			int payloadIndex = workbook.getSheetIndex("_MicroProject_MSPDI");
			assertTrue(payloadIndex >= 0, "writer output contains its higher-priority MSPDI payload");
			workbook.removeSheetAt(payloadIndex);
			int nativePayloadIndex = workbook.getSheetIndex("_MicroProject_NATIVE");
			assertTrue(nativePayloadIndex >= 0, "writer output contains its native project payload");
			workbook.removeSheetAt(nativePayloadIndex);
			workbook.write(summaryOnly);
		}
		com.microproject.model.task.Project summaryImported = new MspImporter().importProject(
			new ByteArrayInputStream(summaryOnly.toByteArray()), "xlsx", (progress, label) -> {});
		NormalTask summaryChild = (NormalTask) summaryImported.getTaskList().stream()
			.filter(task -> "Deploy".equals(task.getName())).findFirst().orElseThrow();
		com.microproject.model.task.Task summaryParent = summaryImported.getTaskList().stream()
			.filter(task -> "Release".equals(task.getName())).findFirst().orElseThrow();
		NormalTask summaryZeroUnit = (NormalTask) summaryImported.getTaskList().stream()
			.filter(task -> "Audit".equals(task.getName())).findFirst().orElseThrow();
		NormalTask summaryMissingUnits = (NormalTask) summaryImported.getTaskList().stream()
			.filter(task -> "Review".equals(task.getName())).findFirst().orElseThrow();
		assertEquals("Release", summaryChild.getWbsParentTask().getName());
		assertEquals(3, summaryParent.getWbsChildrenNodes().size());
		assertEquals(0.4D, summaryChild.getPercentComplete(), 0.0001D);
		assertEquals(0.0D, ((com.microproject.model.assignment.Assignment) summaryZeroUnit.getAssignments().get(0)).getUnits(), 0.0001D);
		assertEquals(1.0D, ((com.microproject.model.assignment.Assignment) summaryMissingUnits.getAssignments().get(0)).getUnits(), 0.0001D);
		assertEquals(0.5D, ((com.microproject.model.assignment.Assignment) summaryChild.getAssignments().get(0))
			.getResource().getMaximumUnits(), 0.0001D);
		com.microproject.model.task.Project mpoReloaded = mpoRoundTrip(summaryImported);
		assertSummarySemantics(mpoReloaded);
	}

	private static void assertSummarySemantics(com.microproject.model.task.Project project) {
		com.microproject.model.task.Task parent = project.getTaskList().stream()
			.filter(task -> "Release".equals(task.getName())).findFirst().orElseThrow();
		NormalTask deploy = (NormalTask) project.getTaskList().stream()
			.filter(task -> "Deploy".equals(task.getName())).findFirst().orElseThrow();
		NormalTask audit = (NormalTask) project.getTaskList().stream()
			.filter(task -> "Audit".equals(task.getName())).findFirst().orElseThrow();
		NormalTask review = (NormalTask) project.getTaskList().stream()
			.filter(task -> "Review".equals(task.getName())).findFirst().orElseThrow();
		assertEquals(4, project.getTaskList().size());
		assertEquals("Release", deploy.getWbsParentTask().getName());
		assertEquals(3, parent.getWbsChildrenNodes().size());
		assertEquals(0.4D, deploy.getPercentComplete(), 0.0001D);
		assertEquals(0.0D, ((com.microproject.model.assignment.Assignment) audit.getAssignments().get(0)).getUnits(), 0.0001D);
		assertEquals(1.0D, ((com.microproject.model.assignment.Assignment) review.getAssignments().get(0)).getUnits(), 0.0001D);
		assertEquals(0.5D, ((com.microproject.model.assignment.Assignment) deploy.getAssignments().get(0))
			.getResource().getMaximumUnits(), 0.0001D);
	}

	private static com.microproject.model.task.Project mpoRoundTrip(com.microproject.model.task.Project project) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		com.microproject.exchange.MpoFileImporter writer = new com.microproject.exchange.MpoFileImporter();
		assertTrue(writer.saveProject(project, output));
		return new com.microproject.exchange.MpoFileImporter().loadProject(new ByteArrayInputStream(output.toByteArray()));
	}

	@Test
	void externalXlsxSummaryRejectsMalformedParentReferences() throws Exception {
		assertInvalidParentLinks(new Object[][] {
			{1.0, 1.0, 1.0, "Self parent"}
		}, "cannot be its own parent");
		assertInvalidParentLinks(new Object[][] {
			{1.0, 1.0, 9.0, "Dangling child"}
		}, "references no task");
		assertInvalidParentLinks(new Object[][] {
			{1.0, 1.0, 2.0, "Cycle A"},
			{2.0, 2.0, 1.0, "Cycle B"}
		}, "contain a cycle");
	}

	private static void assertInvalidParentLinks(Object[][] taskRows, String expectedMessage) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (XSSFWorkbook workbook = new XSSFWorkbook()) {
			org.apache.poi.ss.usermodel.Sheet tasks = workbook.createSheet("Tasks");
			writeRow(tasks, 0, "UniqueID", "ID", "ParentUniqueID", "Name", "Notes", "Start", "Finish", "PercentComplete", "WBS");
			for (int i = 0; i < taskRows.length; i++) {
				Object[] taskRow = taskRows[i];
				writeRow(tasks, i + 1, taskRow[0], taskRow[1], taskRow[2], taskRow[3], null, null, null, null, null);
			}
			workbook.write(out);
		}
		try {
			new MicroProjectXlsxReader().read(new ByteArrayInputStream(out.toByteArray()));
			fail("Malformed ParentUniqueID references must be rejected");
		} catch (org.mpxj.MPXJException expected) {
			assertTrue(expected.getCause() instanceof IllegalArgumentException);
			assertTrue(expected.getCause().getMessage().contains(expectedMessage));
		}
	}

	private static void writeRow(org.apache.poi.ss.usermodel.Sheet sheet, int rowIndex, Object... values) {
		Row row = sheet.createRow(rowIndex);
		for (int i = 0; i < values.length; i++) {
			if (values[i] == null) {
				continue;
			}
			if (values[i] instanceof Number) {
				row.createCell(i).setCellValue(((Number) values[i]).doubleValue());
			} else {
				row.createCell(i).setCellValue(String.valueOf(values[i]));
			}
		}
	}

	private static byte[] writeNativeWorkbook(String taskName) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		com.microproject.model.task.Project project = com.microproject.model.task.Project.createProject(
			ResourcePool.createRourcePool("native-xlsx", undo), undo);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(taskName);
		project.initialize(false, false);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		new MicroProjectXlsxWriter().writeMicroProjectProject(project, output);
		return output.toByteArray();
	}

	private static byte[] toLegacyNativeWorkbook(byte[] canonicalBytes) throws Exception {
		return rewriteWorkbook(canonicalBytes, workbook -> {
			workbook.setSheetName(workbook.getSheetIndex("_MicroProject_META"), "_PL_META");
			workbook.setSheetName(workbook.getSheetIndex("_MicroProject_MSPDI"), "_PL_DATA");
			workbook.setSheetName(workbook.getSheetIndex("_MicroProject_NATIVE"), "_PL_NATIVE");
			Row kindRow = workbook.getSheet("_PL_META").getRow(0);
			kindRow.removeCell(kindRow.getCell(0));
			kindRow.getCell(1).setCellValue("projectlibre");
			Row versionRow = workbook.getSheet("_PL_META").getRow(1);
			versionRow.removeCell(versionRow.getCell(0));
			workbook.getSheet("_PL_DATA").getRow(0).getCell(1).setCellValue("projectlibre");
			workbook.getSheet("_PL_NATIVE").getRow(0).getCell(0).setCellValue("ProjectLibreNativeData");
		});
	}

	private static byte[] addLegacyPayload(byte[] canonicalBytes, byte[] legacyBytes) throws Exception {
		return rewriteWorkbook(canonicalBytes, canonical -> {
			try (XSSFWorkbook legacy = new XSSFWorkbook(new ByteArrayInputStream(legacyBytes))) {
				copySheet(legacy.getSheet("_PL_META"), canonical, "_PL_META");
				copySheet(legacy.getSheet("_PL_DATA"), canonical, "_PL_DATA");
				copySheet(legacy.getSheet("_PL_NATIVE"), canonical, "_PL_NATIVE");
			} catch (Exception error) {
				throw new RuntimeException(error);
			}
		});
	}

	private static void copySheet(org.apache.poi.ss.usermodel.Sheet source,
			XSSFWorkbook destination, String name) {
		org.apache.poi.ss.usermodel.Sheet copy = destination.createSheet(name);
		for (int rowIndex = 0; rowIndex <= source.getLastRowNum(); rowIndex++) {
			Row sourceRow = source.getRow(rowIndex);
			if (sourceRow == null) continue;
			Row targetRow = copy.createRow(rowIndex);
			for (int column = 0; column < sourceRow.getLastCellNum(); column++) {
				org.apache.poi.ss.usermodel.Cell sourceCell = sourceRow.getCell(column);
				if (sourceCell == null) continue;
				org.apache.poi.ss.usermodel.Cell targetCell = targetRow.createCell(column);
				switch (sourceCell.getCellType()) {
				case STRING -> targetCell.setCellValue(sourceCell.getStringCellValue());
				case NUMERIC -> targetCell.setCellValue(sourceCell.getNumericCellValue());
				case BOOLEAN -> targetCell.setCellValue(sourceCell.getBooleanCellValue());
				default -> { }
				}
			}
		}
	}

	private static byte[] rewriteWorkbook(byte[] source, Consumer<XSSFWorkbook> edit) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(source))) {
			edit.accept(workbook);
			workbook.write(output);
		}
		return output.toByteArray();
	}

	private static void assertNativeReadFails(byte[] workbook) throws Exception {
		try {
			MicroProjectXlsxReader.readMicroProjectProject(new ByteArrayInputStream(workbook));
			fail("Corrupt canonical XLSX metadata or payload must not fall back to a legacy payload");
		} catch (org.mpxj.MPXJException expected) {
			// The canonical workbook metadata or payload is corrupt.
		}
	}

	private static void assertProjectFileReadFails(byte[] workbook) throws Exception {
		try {
			new MicroProjectXlsxReader().read(new ByteArrayInputStream(workbook));
			fail("Corrupt canonical MSPDI payload must not fall back to a legacy payload");
		} catch (org.mpxj.MPXJException expected) {
			// The canonical MSPDI payload is corrupt.
		}
	}

	@Test
	void mspImporterCanReadGeneratedXlsx() throws Exception {
		File tempFile = File.createTempFile("projectlibre-xlsx-import", ".xlsx");
		tempFile.deleteOnExit();

		ProjectFile file = new ProjectFile();
		file.addDefaultBaseCalendar();
		Task task = file.addTask();
		task.setName("Imported Task");

		ProjectWriter writer = ProjectWriterFactory.forFile(tempFile.getAbsolutePath());
		writer.write(file, tempFile);

		MspImporter importer = new MspImporter();
		com.microproject.model.task.Project imported = importer.importProject(tempFile.getAbsolutePath(), new MspImporter.ProgressClosure() {
			@Override
			public void updateProgress(float progress, String label) {
			}
		});

		assertNotNull(imported);
	}

	@Test
	void microsoftAndDirectMspImportUseTheSameNativeXlsxPayload() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		com.microproject.model.task.Project source = com.microproject.model.task.Project.createProject(
			ResourcePool.createRourcePool("native-xlsx", undo), undo);
		NormalTask first = (NormalTask) source.createLocalTaskNode(null).getImpl();
		first.setName("Native first task");
		NormalTask second = (NormalTask) source.createLocalTaskNode(null).getImpl();
		second.setName("Native second task");
		source.initialize(false, false);

		File tempFile = File.createTempFile("projectlibre-native-xlsx", ".xlsx");
		tempFile.deleteOnExit();
		MicrosoftImporter exporter = new MicrosoftImporter();
		exporter.setFileName(tempFile.getAbsolutePath());
		try (FileOutputStream out = new FileOutputStream(tempFile)) {
			assertTrue(exporter.saveProject(source, out));
		}
		try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(
				java.nio.file.Files.readAllBytes(tempFile.toPath())))) {
			org.apache.poi.ss.usermodel.Sheet metadata = workbook.getSheet("_MicroProject_META");
			assertNotNull(metadata);
			assertEquals("WorkbookKind", metadata.getRow(0).getCell(0).getStringCellValue());
			assertEquals("microproject", metadata.getRow(0).getCell(1).getStringCellValue());
			assertEquals("SchemaVersion", metadata.getRow(1).getCell(0).getStringCellValue());
			assertEquals("3", metadata.getRow(1).getCell(1).getStringCellValue());
			org.apache.poi.ss.usermodel.Sheet mspdi = workbook.getSheet("_MicroProject_MSPDI");
			assertNotNull(mspdi);
			assertEquals("microproject", mspdi.getRow(0).getCell(1).getStringCellValue());
			org.apache.poi.ss.usermodel.Sheet nativeData = workbook.getSheet("_MicroProject_NATIVE");
			assertNotNull(nativeData);
			assertEquals("MicroProjectNativeData", nativeData.getRow(0).getCell(0).getStringCellValue());
		}

		MicrosoftImporter microsoftImporter = new MicrosoftImporter();
		microsoftImporter.setFileName(tempFile.getAbsolutePath());
		com.microproject.model.task.Project microsoftProject;
		byte[] nativeWorkbook = java.nio.file.Files.readAllBytes(tempFile.toPath());
		final boolean[] streamClosed = {false};
		InputStream in = new ByteArrayInputStream(nativeWorkbook) {
			@Override
			public void close() throws java.io.IOException {
				streamClosed[0] = true;
				super.close();
			}
		};
		microsoftProject = microsoftImporter.loadProject(in);
		assertTrue(streamClosed[0], "native XLSX import must release its source stream");
		MspImporter directImporter = new MspImporter();
		com.microproject.model.task.Project directProject = directImporter.importProject(tempFile.getAbsolutePath(),
			new MspImporter.ProgressClosure() {
				@Override
				public void updateProgress(float progress, String label) {
				}
			});

		assertEquals(microsoftProject.getDocumentId(), directProject.getDocumentId());
		assertEquals(microsoftProject.getTasks().size(), directProject.getTasks().size());
		com.microproject.model.task.Project directNative = MicroProjectXlsxReader.readMicroProjectProject(
			new ByteArrayInputStream(nativeWorkbook));
		assertEquals(source.getDocumentId(), directNative.getDocumentId());
		assertEquals(java.util.Set.of("Native first task", "Native second task"), directNative.getTaskList().stream()
			.map(com.microproject.model.task.Task::getName).collect(java.util.stream.Collectors.toSet()));
		for (int i = 0; i < microsoftProject.getTasks().size(); i++) {
			com.microproject.model.task.Task microsoftTask =
				(com.microproject.model.task.Task) microsoftProject.getTasks().get(i);
			com.microproject.model.task.Task directTask =
				(com.microproject.model.task.Task) directProject.getTasks().get(i);
			assertEquals(microsoftTask.getUniqueId(), directTask.getUniqueId());
			assertEquals(microsoftTask.getName(), directTask.getName());
		}
		com.microproject.model.task.Project nativeMpoReloaded = mpoRoundTrip(directProject);
		assertEquals(java.util.Set.of("Native first task", "Native second task"), nativeMpoReloaded.getTaskList().stream()
			.map(com.microproject.model.task.Task::getName).collect(java.util.stream.Collectors.toSet()));
	}

	@Test
	void legacyNativeXlsxNamesReadAndCanonicalPayloadWinsOrFailsClosed() throws Exception {
		byte[] legacyBytes = toLegacyNativeWorkbook(writeNativeWorkbook("Legacy task"));
		com.microproject.model.task.Project legacy = MicroProjectXlsxReader.readMicroProjectProject(
			new ByteArrayInputStream(legacyBytes));
		assertTrue(legacy.getTaskList().stream().anyMatch(task -> "Legacy task".equals(task.getName())));
		ProjectFile legacyMspdi = new MicroProjectXlsxReader().read(new ByteArrayInputStream(legacyBytes));
		assertEquals("Legacy task", legacyMspdi.getTasks().stream()
			.filter(task -> "Legacy task".equals(task.getName())).findFirst().orElseThrow().getName());

		byte[] canonicalBytes = writeNativeWorkbook("Canonical task");
		byte[] bothNames = addLegacyPayload(canonicalBytes, legacyBytes);
		com.microproject.model.task.Project preferred = MicroProjectXlsxReader.readMicroProjectProject(
			new ByteArrayInputStream(bothNames));
		assertEquals("Canonical task", ((com.microproject.model.task.Task) preferred.getTaskList().get(0)).getName());

		assertNativeReadFails(rewriteWorkbook(bothNames, workbook ->
			workbook.getSheet("_MicroProject_META").getRow(1).getCell(1).setCellValue("999")));
		assertNativeReadFails(rewriteWorkbook(bothNames, workbook ->
			workbook.getSheet("_MicroProject_NATIVE").getRow(1).getCell(0).setCellValue("!")));
		assertProjectFileReadFails(rewriteWorkbook(bothNames, workbook ->
			workbook.getSheet("_MicroProject_MSPDI").getRow(2).getCell(0).setCellValue("not XML")));
	}

	@Test
	void mspImporterUsesDeclaredBoundaryFromEmbeddedMspdiFallback() throws Exception {
		byte[] canonical = writeNativeWorkbook("Embedded MSPDI fallback task");
		byte[] embeddedOnly = rewriteWorkbook(canonical, workbook -> {
			int nativeIndex = workbook.getSheetIndex("_MicroProject_NATIVE");
			assertTrue(nativeIndex >= 0);
			workbook.removeSheetAt(nativeIndex);
		});
		byte[] summaryOnly = rewriteWorkbook(embeddedOnly, workbook -> {
			int mspdiIndex = workbook.getSheetIndex("_MicroProject_MSPDI");
			assertTrue(mspdiIndex >= 0);
			workbook.removeSheetAt(mspdiIndex);
		});

		MicroProjectXlsxReader reader = new MicroProjectXlsxReader();
		reader.read(new ByteArrayInputStream(embeddedOnly));
		assertNotNull(reader.consumeEmbeddedMspdiXml());
		assertNull(reader.consumeEmbeddedMspdiXml(), "consuming the payload clears reader state");
		reader.read(new ByteArrayInputStream(summaryOnly));
		assertNull(reader.consumeEmbeddedMspdiXml(), "a subsequent summary-only read has no stale payload");

		HeaderTrackingMspImporter importer = new HeaderTrackingMspImporter();
		com.microproject.model.task.Project project = importer.importProject(new ByteArrayInputStream(embeddedOnly), "xlsx",
			(progress, label) -> {});
		assertTrue(project.getTaskList().stream().anyMatch(task -> "Embedded MSPDI fallback task".equals(task.getName())));
		assertEquals(1, importer.earlyHeaderPasses, "embedded declared project boundary is applied before tasks");
		com.microproject.model.task.Project embeddedMpoReloaded = mpoRoundTrip(project);
		assertTrue(embeddedMpoReloaded.getTaskList().stream()
			.anyMatch(task -> "Embedded MSPDI fallback task".equals(task.getName())));
	}

	@Test
	void xlsxRoutesAgreeForNativeEmbeddedSummaryAndMislabeledMspdi(@TempDir Path folder) throws Exception {
		// Visible summary content must not override either saved representation.
		byte[] nativeSnapshot = rewriteWorkbook(writeNativeWorkbook("Native precedence"), workbook ->
			workbook.getSheet("Tasks").getRow(1).getCell(3).setCellValue("Summary choice"));
		var nativeResult = assertInstanceOf(MicroProjectXlsxReader.NativeWorkbook.class,
			new MicroProjectXlsxReader().readForImport(nativeSnapshot));
		byte[] embeddedOnly = rewriteWorkbook(nativeSnapshot, workbook ->
			workbook.removeSheetAt(workbook.getSheetIndex("_MicroProject_NATIVE")));
		byte[] summaryOnly = rewriteWorkbook(embeddedOnly, workbook ->
			workbook.removeSheetAt(workbook.getSheetIndex("_MicroProject_MSPDI")));
		var embedded = assertInstanceOf(MicroProjectXlsxReader.ConvertedWorkbook.class,
			new MicroProjectXlsxReader().readForImport(embeddedOnly));
		assertNotNull(embedded.embeddedMspdiXml());
		var summary = assertInstanceOf(MicroProjectXlsxReader.ConvertedWorkbook.class,
			new MicroProjectXlsxReader().readForImport(summaryOnly));
		assertNull(summary.embeddedMspdiXml());
		byte[] xml = plainMspdi("Plain MSPDI choice");
		byte[] legacy = toLegacyNativeWorkbook(writeNativeWorkbook("Legacy choice"));
		var legacyNative = assertInstanceOf(MicroProjectXlsxReader.NativeWorkbook.class,
			new MicroProjectXlsxReader().readForImport(legacy));
		// A workbook from an unsupported older writer revision keeps its valid embedded MSPDI fallback.
		byte[] legacyFallback = rewriteWorkbook(legacy, workbook ->
			workbook.getSheet("_PL_NATIVE").getRow(0).getCell(0).setCellValue("RetiredLegacyNativeMarker"));
		var legacyConverted = assertInstanceOf(MicroProjectXlsxReader.ConvertedWorkbook.class,
			new MicroProjectXlsxReader().readForImport(legacyFallback));
		assertNotNull(legacyConverted.embeddedMspdiXml());

		assertXlsxRoutes(folder.resolve("native.XLSX"), nativeSnapshot, "Native precedence", nativeResult.project());
		assertXlsxRoutes(folder.resolve("embedded.xlsx"), embeddedOnly, "Native precedence", null);
		assertXlsxRoutes(folder.resolve("summary.xlsx"), summaryOnly, "Summary choice", null);
		assertXlsxRoutes(folder.resolve("plain-msproject.xlsx"), xml, "Plain MSPDI choice", null);
		assertXlsxRoutes(folder.resolve("legacy.xlsx"), legacy, "Legacy choice", legacyNative.project());
		assertXlsxRoutes(folder.resolve("legacy-fallback.xlsx"), legacyFallback, "Legacy choice", null);
	}

	@Test
	void unsupportedCanonicalWorkbookFailsBeforeFallbackAndClosesAllSuppliedStreams(@TempDir Path folder)
			throws Exception {
		byte[] valid = writeNativeWorkbook("Valid embedded and summary are still available");
		byte[] version = rewriteWorkbook(valid, workbook ->
			workbook.getSheet("_MicroProject_META").getRow(1).getCell(1).setCellValue("999"));
		byte[] marker = rewriteWorkbook(valid, workbook ->
			workbook.getSheet("_MicroProject_NATIVE").getRow(0).getCell(0).setCellValue("UnknownNativeVersion"));
		var reused = new MspImporter();
		assertNotNull(reused.importProject(new TrackedWorkbookStream(valid), "xlsx", (progress, label) -> {}));
		assertTrue(reused.hasNativeXlsxProject());
		for (byte[] unsupported : List.of(version, marker)) {
			Path target = Files.write(folder.resolve(unsupported == version ? "version.xlsx" : "marker.xlsx"), unsupported);
			var mspStream = new TrackedWorkbookStream(unsupported);
			assertThrows(MPXJException.class, () -> reused.importProject(mspStream, "XLSX", (p, l) -> {}));
			assertFalse(reused.hasNativeXlsxProject(), "failed read must not expose a previous native result");
			assertConsumedAndClosed(mspStream, unsupported);
			assertThrows(MPXJException.class, () -> reused.importProject(target.toString(), (p, l) -> {}));
			assertThrows(MPXJException.class, () -> microsoft(target).importFile());
			var microsoftStream = new TrackedWorkbookStream(unsupported);
			assertThrows(MPXJException.class, () -> microsoft(target).loadProject(microsoftStream));
			assertConsumedAndClosed(microsoftStream, unsupported);
			var sessionFile = loadThroughLocalSession(target, null);
			assertInstanceOf(MPXJException.class, sessionFile.getFailureException());
			assertNull(sessionFile.getCompletionResult(), "invalid file must not publish a project");
			var sessionInput = new TrackedWorkbookStream(unsupported);
			var sessionStream = loadThroughLocalSession(target, sessionInput);
			assertInstanceOf(MPXJException.class, sessionStream.getFailureException());
			assertNull(sessionStream.getCompletionResult(), "invalid stream must not publish a project");
			assertConsumedAndClosed(sessionInput, unsupported);
			var typed = importThroughTypedPort(target);
			assertFalse(typed.succeeded());
			assertNull(typed.value(), "invalid workbook must not return a typed project");
			assertEquals(1, typed.diagnostics().size());
			var diagnostic = typed.diagnostics().get(0);
			assertEquals(PortDiagnostic.Severity.ERROR, diagnostic.severity());
			assertEquals("IMPORT_FAILED", diagnostic.code());
			assertEquals(target.toAbsolutePath().normalize().toString(), diagnostic.location());
			var merge = new ProjectMergeService().loadExternalProjectResult(target.toString());
			assertEquals(ProjectMergeService.LoadStatus.INVALID_FILE, merge.getStatus());
			assertNull(merge.getProject());
			assertInstanceOf(MPXJException.class, merge.getCause());
			assertArrayEquals(unsupported, Files.readAllBytes(target));
			assertFalse(com.microproject.util.Environment.isImporting());
		}
	}

	@Test
	void plainMspdiWithXlsxSuffixUsesTheXlsxLimitWithoutReapplyingTheMspLimit(@TempDir Path folder)
			throws Exception {
		byte[] xml = plainMspdi("Preserve the workbook input limit");
		String xlsx = BoundedInput.XLSX_MAX_IMPORT_BYTES_PROPERTY;
		String msp = BoundedInput.MSP_MAX_IMPORT_BYTES_PROPERTY;
		String previousXlsx = System.getProperty(xlsx);
		String previousMsp = System.getProperty(msp);
		try {
			System.setProperty(xlsx, String.valueOf(xml.length));
			System.setProperty(msp, "1");
			assertXlsxRoutes(folder.resolve("input-cap.xlsx"), xml, "Preserve the workbook input limit", null);
			var source = new TrackedWorkbookStream(xml);
			assertThrows(IOException.class, () -> new MspImporter().importProject(source, "xml", (p, l) -> {}));
			assertEquals(1, source.closes);
		} finally {
			restoreProperty(xlsx, previousXlsx);
			restoreProperty(msp, previousMsp);
		}
	}

	private static byte[] plainMspdi(String taskName) throws Exception {
		var source = new ProjectFile();
		source.addDefaultBaseCalendar();
		source.addTask().setName(taskName);
		var output = new ByteArrayOutputStream();
		new MSPDIWriter().write(source, output);
		return output.toByteArray();
	}

	private static void restoreProperty(String name, String previous) {
		if (previous == null) System.clearProperty(name);
		else System.setProperty(name, previous);
	}

	private static void assertXlsxRoutes(Path path, byte[] data, String taskName,
			com.microproject.model.task.Project nativeReference) throws Exception {
		Files.write(path, data);
		var mtime = Files.getLastModifiedTime(path);
		var directFileImporter = new MspImporter();
		var directFile = directFileImporter.importProject(path.toString(), (p, l) -> {});
		assertEquals(nativeReference != null, directFileImporter.hasNativeXlsxProject());
		var directInput = new TrackedWorkbookStream(data);
		var directStreamImporter = new MspImporter();
		var directStream = directStreamImporter.importProject(directInput, "XLSX", (p, l) -> {});
		assertEquals(nativeReference != null, directStreamImporter.hasNativeXlsxProject());
		assertConsumedAndClosed(directInput, data);
		var microsoftFile = microsoft(path);
		microsoftFile.importFile();
		var microsoftInput = new TrackedWorkbookStream(data);
		var microsoftStream = microsoft(path).loadProject(microsoftInput);
		assertConsumedAndClosed(microsoftInput, data);
		var sessionFile = successfulSessionProject(loadThroughLocalSession(path, null));
		var sessionInput = new TrackedWorkbookStream(data);
		var sessionStream = successfulSessionProject(loadThroughLocalSession(path, sessionInput));
		assertConsumedAndClosed(sessionInput, data);
		var typed = importThroughTypedPort(path);
		assertTrue(typed.succeeded(), () -> typed.diagnostics().toString());
		assertNotNull(typed.value());
		var merge = new ProjectMergeService().loadExternalProjectResult(path.toString());
		assertEquals(ProjectMergeService.LoadStatus.SUCCESS, merge.getStatus(), () -> String.valueOf(merge.getCause()));
		assertNotNull(merge.getProject());
		var expected = directFile.getTaskList().stream().filter(task -> taskName.equals(task.getName()))
			.map(XlsxSupportTest::importedTask).toList();
		assertEquals(1, expected.size(), "the expected representation must be selected");
		for (var project : List.of(directFile, directStream, microsoftFile.getProject(), microsoftStream,
				sessionFile, sessionStream, typed.value(), merge.getProject())) {
			assertEquals(List.of(taskName), project.getTaskList().stream().map(com.microproject.model.task.Task::getName).toList());
			assertEquals(expected, project.getTaskList().stream().map(XlsxSupportTest::importedTask).toList());
			if (nativeReference != null) {
				assertEquals(nativeReference.getDocumentId(), project.getDocumentId());
				assertEquals(nativeReference.getTaskList().get(0).getUniqueId(), project.getTaskList().get(0).getUniqueId());
			}
		}
		assertArrayEquals(data, Files.readAllBytes(path));
		assertEquals(mtime, Files.getLastModifiedTime(path));
		assertFalse(com.microproject.util.Environment.isImporting());
	}

	private record ImportedTask(String name, long start, long finish, long duration) { }

	private static ImportedTask importedTask(com.microproject.model.task.Task task) {
		return new ImportedTask(task.getName(), task.getStart(), task.getEnd(), task.getDuration());
	}

	private static MicrosoftImporter microsoft(Path file) {
		var importer = new MicrosoftImporter();
		importer.setFileName(file.toString());
		return importer;
	}

	private static PortResult<com.microproject.model.task.Project> importThroughTypedPort(Path file) {
		var registry = new PortRegistry();
		new DefaultFileImporterProvider().registerPorts(registry);
		var port = assertInstanceOf(FileImporterPortAdapter.class,
			registry.importPort(LocalSession.MICROSOFT_PROJECT_IMPORTER));
		return port.importProject(new ImportPort.ImportRequest(file, ProjectFactory.getInstance()));
	}

	private static Job loadThroughLocalSession(Path file, InputStream input) throws Exception {
		var session = SessionFactory.getInstance().getLocalSession();
		JobQueue previous = session.getJobQueue();
		session.setJobQueue(new JobQueue("xlsx-import-path-parity", false));
		try {
			var options = new LoadOptions();
			options.setLocal(true);
			options.setFileName(file.toString());
			options.setFileInputStream(input);
			Job job = session.getLoadProjectJob(options);
			var complete = new CountDownLatch(1);
			job.addCompletionRunnable(complete::countDown);
			job.execute();
			assertTrue(complete.await(15, TimeUnit.SECONDS), "the LocalSession load job did not complete");
			return job;
		} finally {
			session.setJobQueue(previous);
		}
	}

	private static com.microproject.model.task.Project successfulSessionProject(Job job) {
		assertNull(job.getFailureException(), () -> String.valueOf(job.getFailureException()));
		var project = assertInstanceOf(com.microproject.model.task.Project.class, job.getCompletionResult());
		assertFalse(project.needsSaving(), "opening workbook data creates a clean local document");
		return project;
	}

	private static void assertConsumedAndClosed(TrackedWorkbookStream stream, byte[] expected) {
		assertEquals(expected.length, stream.readBytes, "the supplied source is consumed exactly once");
		assertEquals(1, stream.closes, "the supplied source is closed once");
	}

	private static final class TrackedWorkbookStream extends ByteArrayInputStream {
		private int readBytes;
		private int closes;

		private TrackedWorkbookStream(byte[] data) {
			super(data);
		}

		@Override
		public synchronized int read(byte[] buffer, int offset, int length) {
			int count = super.read(buffer, offset, length);
			if (count > 0) readBytes += count;
			return count;
		}

		@Override
		public synchronized int read() {
			int result = super.read();
			if (result != -1) readBytes++;
			return result;
		}

		@Override
		public void close() throws IOException {
			closes++;
			super.close();
		}
	}

	private static final class HeaderTrackingMspImporter extends MspImporter {
		private int earlyHeaderPasses;

		@Override protected void importProjectHeader(com.microproject.model.task.Project project) {
			if (project.getTaskList().isEmpty()) earlyHeaderPasses++;
			super.importProjectHeader(project);
		}
	}

	@Test
	void mspImporterUsesMspdiProjectDefaultCalendar() throws Exception {
		ProjectFile file = new ProjectFile();
		file.addDefaultBaseCalendar();
		ProjectCalendar nightShift = file.addCalendar();
		nightShift.setName("Night Shift");
		file.getProjectProperties().setDefaultCalendar(nightShift);
		Task task = file.addTask();
		task.setName("Uses project calendar");
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		new MSPDIWriter().write(file, output);

		MspImporter importer = new MspImporter();
		com.microproject.model.task.Project imported = importer.importProject(
				new ByteArrayInputStream(output.toByteArray()), "xml", new MspImporter.ProgressClosure() {
					@Override
					public void updateProgress(float progress, String label) {
					}
				});

		assertNotNull(imported);
		assertNotNull(imported.getBaseCalendar());
		assertEquals("Night Shift", imported.getBaseCalendar().getName());
	}

	@Test
	void mspdiRoundTripPreservesProjectDefaultCalendar() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		com.microproject.model.task.Project source = com.microproject.model.task.Project.createProject(
				ResourcePool.createRourcePool("calendar-round-trip", undo), undo);
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		calendar.setName("MSP custom project calendar");
		CalendarService.getInstance().add(calendar);
		source.setBaseCalendar(calendar);
		org.mpxj.ProjectFile exported = new MSPDISerializer().serializeProject(source);
		assertNotNull(exported.getProjectProperties().getDefaultCalendar());
		assertEquals("MSP custom project calendar", exported.getProjectProperties().getDefaultCalendar().getName());
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		new MSPDIWriter().write(exported, output);

		MspImporter importer = new MspImporter();
		com.microproject.model.task.Project imported = importer.importProject(
				new ByteArrayInputStream(output.toByteArray()), "xml", new MspImporter.ProgressClosure() {
					@Override
					public void updateProgress(float progress, String label) {
					}
				});

		assertEquals("MSP custom project calendar", imported.getBaseCalendar().getName());
	}

	@Test
	void fixedConstructionXlsxCanBeReadSavedAndReadAgain() throws Exception {
		File fixture = findSample("Commercial construction project plan.xlsx");
		ProjectFile original = new MicroProjectXlsxReader().read(fixture);
		assertConstructionContractTask(original);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		new MicroProjectXlsxWriter().write(original, output);
		ProjectFile reopened = new MicroProjectXlsxReader().read(new ByteArrayInputStream(output.toByteArray()));
		assertEquals(original.getTasks().size(), reopened.getTasks().size());
		assertEquals(original.getTasks().stream().map(Task::getName).toList(),
			reopened.getTasks().stream().map(Task::getName).toList());
		assertEquals(original.getResources().size(), reopened.getResources().size());
		assertConstructionContractTask(reopened);
	}

	private static void assertConstructionContractTask(ProjectFile file) {
		// Ground truth from the tracked fixture, not a value inferred from either reader.
		Task contract = file.getTaskByUniqueID(3);
		assertNotNull(contract, "the file must retain the contract task by its stable UID");
		assertEquals("Receive notice to proceed and sign contract", contract.getName());
		assertEquals(LocalDateTime.of(2000, 1, 3, 8, 0), contract.getStart());
		assertEquals(LocalDateTime.of(2000, 1, 5, 17, 0), contract.getFinish());
		assertEquals(100.0, contract.getPercentageComplete().doubleValue(), 0.0);
		assertNotNull(contract.getParentTask());
		assertEquals(Integer.valueOf(2), contract.getParentTask().getUniqueID());
		assertEquals(List.of(1), contract.getResourceAssignments().stream()
			.map(assignment -> assignment.getResourceUniqueID()).toList());
	}

	@Test
	void commercialConstructionPodExportsAndReloadsAsXlsx() throws Exception {
		File sample = findSample("Commercial construction project plan.pod");

		LocalFileImporter sourceImporter = new LocalFileImporter();
		sourceImporter.setFileName(sample.getAbsolutePath());
		sourceImporter.setProjectFactory(com.microproject.model.task.ProjectFactory.getInstance());
		sourceImporter.importFile();
		com.microproject.model.task.Project project = sourceImporter.getProject();
		assertNotNull(project);
		int taskCount = project.getTasks().size();
		assertTrue(taskCount > 0);
		Map<Long, TaskSnapshot> originalTasks = snapshotsById(project);

		File tempFile = File.createTempFile("commercial-construction", ".xlsx");
		tempFile.deleteOnExit();

		MicrosoftImporter exporter = new MicrosoftImporter();
		exporter.setFileName(tempFile.getAbsolutePath());
		FileOutputStream out = new FileOutputStream(tempFile);
		try {
			assertTrue(exporter.saveProject(project, out));
		} finally {
			out.close();
		}
		assertTrue(tempFile.length() > 0);
		assertNotNull(MicroProjectXlsxReader.readMicroProjectProject(tempFile));
		ProjectMergeService mergeService = new ProjectMergeService();
		com.microproject.model.task.Project reloaded = mergeService.loadExternalProject(tempFile.getAbsolutePath());
		assertNotNull(reloaded);
		assertEquals(taskCount, reloaded.getTasks().size());

		Map<Long, TaskSnapshot> reloadedTasks = snapshotsById(reloaded);
		assertEquals(originalTasks.size(), reloadedTasks.size());
		boolean checkedProgress = false;
		boolean checkedMultiDayDuration = false;
		for (Map.Entry<Long, TaskSnapshot> entry : originalTasks.entrySet()) {
			TaskSnapshot original = entry.getValue();
			TaskSnapshot imported = reloadedTasks.get(entry.getKey());
			assertNotNull(imported);
			assertEquals(original.name, imported.name);
			if (!original.summary) {
				assertEquals(original.duration, imported.duration);
				assertEquals(original.work, imported.work, 0.0001);
				assertEquals(original.actualWork, imported.actualWork);
				assertEquals(original.remainingWork, imported.remainingWork);
				assertEquals(original.percentComplete, imported.percentComplete, 0.0001);
			}
			if (original.percentComplete > 0.0D) {
				checkedProgress = true;
			}
			if (original.duration > 8L * 60L * 60L * 1000L) {
				checkedMultiDayDuration = true;
			}
		}
		assertTrue(checkedProgress);
		assertTrue(checkedMultiDayDuration);
	}

	@Test
	void xlsxSummaryImportSkipsNonNumericTextInNumericColumns() throws Exception {
		// Issue #186: a non-numeric text cell in a numeric column (e.g. "50%" typed
		// into % Complete, or a hand-edited UID) used to abort the entire import
		// with NumberFormatException instead of being skipped.
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (XSSFWorkbook workbook = new XSSFWorkbook()) {
			org.apache.poi.ss.usermodel.Sheet tasks = workbook.createSheet("Tasks");
			writeRow(tasks, 0, "UID", "ID", "ParentUID", "Name", "Notes", "Start", "Finish", "% Complete");
			writeRow(tasks, 1, "abc", 1.0, null, "Bad UID", null, null, null, "50%");
			writeRow(tasks, 2, 2.0, 2.0, null, "Good", null, null, null, "75%");
			workbook.write(out);
		}

		ProjectFile reloaded = new MicroProjectXlsxReader().read(new ByteArrayInputStream(out.toByteArray()));
		assertNotNull(reloaded);
		assertEquals(java.util.List.of("Bad UID", "Good"),
			reloaded.getTasks().stream().map(org.mpxj.Task::getName).toList(),
			"the rows with non-numeric cells must still import after the bad cells are skipped");
		assertTrue(reloaded.getTasks().stream().allMatch(task -> task.getPercentageComplete() == null),
			"non-numeric % Complete text must be skipped rather than imported");
	}

	private static File findSample(String name) {
		for (String prefix : new String[] { "samples/", "../samples/", "../../samples/" }) {
			File sample = new File(prefix + name);
			if (sample.isFile()) {
				return sample;
			}
		}
		throw new AssertionError("Missing sample: " + name);
	}

	private Map<Long, TaskSnapshot> snapshotsById(com.microproject.model.task.Project project) {
		Map<Long, TaskSnapshot> tasks = new HashMap<Long, TaskSnapshot>();
		for (Object value : project.getTasks()) {
			if (!(value instanceof NormalTask)) {
				continue;
			}
			NormalTask task = (NormalTask) value;
			tasks.put(Long.valueOf(task.getId()), new TaskSnapshot(task.getName(), task.getDurationMillis(),
				task.getWork(), task.getActualWork(null), task.getRemainingWork(), task.getPercentComplete(),
				task.isSummary()));
		}
		return tasks;
	}

	private static class TaskSnapshot {
		private final String name;
		private final long duration;
		private final double work;
		private final long actualWork;
		private final long remainingWork;
		private final double percentComplete;
		private final boolean summary;

		private TaskSnapshot(String name, long duration, double work, long actualWork, long remainingWork,
				double percentComplete, boolean summary) {
			this.name = name;
			this.duration = duration;
			this.work = work;
			this.actualWork = actualWork;
			this.remainingWork = remainingWork;
			this.percentComplete = percentComplete;
			this.summary = summary;
		}
	}

	@Test
	void mspImporterSkipsRootSummaryTaskFromXml() throws Exception {
		String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
			+ "<Project xmlns=\"http://schemas.microsoft.com/project\">"
			+ "<Name>Hierarchy</Name>"
			+ "<Tasks>"
			+ "<Task><UID>0</UID><ID>0</ID><Name>Project Summary</Name><OutlineLevel>0</OutlineLevel><OutlineNumber>0</OutlineNumber><Summary>1</Summary></Task>"
			+ "<Task><UID>1</UID><ID>1</ID><Name>Child Task</Name><OutlineLevel>1</OutlineLevel><OutlineNumber>1</OutlineNumber></Task>"
			+ "</Tasks>"
			+ "</Project>";

		MspImporter importer = new MspImporter();
		InputStream in = new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
		com.microproject.model.task.Project imported = importer.importProject(in, "xlsx", new MspImporter.ProgressClosure() {
			@Override
			public void updateProgress(float progress, String label) {
			}
		});

		assertNotNull(imported);
		assertEquals(1, imported.getTasks().size());
		assertEquals("Child Task", imported.getTasks().get(0).getName());
	}

	@Test
	void mspImporterAcceptsInputStreamWithoutMarkSupport() throws Exception {
		String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
			+ "<Project xmlns=\"http://schemas.microsoft.com/project\">"
			+ "<Name>Unmarked input</Name>"
			+ "<Tasks><Task><UID>1</UID><ID>1</ID><Name>Stream task</Name></Task></Tasks>"
			+ "</Project>";
		InputStream unmarked = new FilterInputStream(
			new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))) {
			@Override
			public boolean markSupported() {
				return false;
			}
		};

		com.microproject.model.task.Project imported = new MspImporter().importProject(unmarked, "xml",
			(progress, label) -> {});

		assertNotNull(imported);
		assertEquals(1, imported.getTasks().size());
		assertEquals("Stream task", imported.getTasks().get(0).getName());
	}
}
