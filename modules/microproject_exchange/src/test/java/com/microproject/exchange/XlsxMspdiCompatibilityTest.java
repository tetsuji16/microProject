/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mpxj.ProjectFile;
import org.mpxj.TimeUnit;
import org.mpxj.TimephasedWork;
import org.mpxj.mspdi.MSPDIReader;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.exchange.xlsx.MicroProjectXlsxReader;
import com.microproject.exchange.xlsx.MicroProjectXlsxWriter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ScheduleService;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class XlsxMspdiCompatibilityTest {
	private static final long HOUR = 3_600_000L;
	private static final String NATIVE = "_MicroProject_NATIVE";

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void compatibilityPayloadKeepsStandaloneAssignmentAmountsAndTimephasedRows() throws Exception {
		Project source = opened.open(read(personalContourFixture(), "xml"));
		String taskName = "Assignment baseline task";
		Assignment original = assignment(source, taskName);
		assertWork(original, 8, 2, 6);
		assertTrue(original.getWorkContour().isPersonal());

		byte[] canonical = standalone(source);
		byte[] workbook = workbook(source);
		byte[] fallback = withoutNativeSnapshot(workbook);
		var converted = assertInstanceOf(MicroProjectXlsxReader.ConvertedWorkbook.class,
			new MicroProjectXlsxReader().readForImport(fallback));
		assertNotNull(converted.embeddedMspdiXml());
		ProjectFile reference = new MSPDIReader().read(new ByteArrayInputStream(canonical));
		ProjectFile embedded = converted.projectFile();
		var referenceAssignment = reference.getResourceAssignments().get(0);
		var embeddedAssignment = embedded.getResourceAssignments().get(0);
		assertEquals(referenceAssignment.getUnits(), embeddedAssignment.getUnits());
		assertEquals(referenceAssignment.getWork(), embeddedAssignment.getWork());
		assertEquals(referenceAssignment.getActualWork(), embeddedAssignment.getActualWork());
		assertEquals(referenceAssignment.getRemainingWork(), embeddedAssignment.getRemainingWork());
		var actualRows = nonzeroRows(referenceAssignment.getRawTimephasedActualRegularWork(), reference);
		var remainingRows = nonzeroRows(referenceAssignment.getRawTimephasedRemainingRegularWork(), reference);
		assertEquals(List.of(2 * HOUR), actualRows.stream().map(WorkRow::millis).toList());
		assertEquals(List.of(2 * HOUR, 4 * HOUR), remainingRows.stream().map(WorkRow::millis).toList());
		assertEquals(actualRows, nonzeroRows(embeddedAssignment.getRawTimephasedActualRegularWork(), embedded));
		assertEquals(remainingRows, nonzeroRows(embeddedAssignment.getRawTimephasedRemainingRegularWork(), embedded));
		assertWork(assignment(opened.open(read(canonical, "xml")), taskName), 8, 2, 6);
		assertWork(assignment(opened.open(read(fallback, "xlsx")), taskName), 8, 2, 6);
	}

	@Test
	void compatibilityPayloadRecoversBothTaskGapsWithoutNativeSnapshot() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project source = Project.createProject(ResourcePool.createRourcePool("xlsx split", undo), undo);
		source.initialize(false, false);
		opened.open(source);
		long start = Instant.parse("2026-06-08T08:00:00Z").toEpochMilli();
		source.setStart(start);
		source.setStartConstraint(start);
		NormalTask task = (NormalTask) source.createLocalTaskNode(null).getImpl();
		task.setName("XLSX split");
		task.setDuration(40 * HOUR);
		source.recalculate();
		var calendar = task.getEffectiveWorkCalendar();
		long gap1 = calendar.add(task.getStart(), 8 * HOUR, false);
		long resume1 = calendar.add(gap1, 8 * HOUR, false);
		long gap2 = calendar.add(resume1, 8 * HOUR, false);
		long resume2 = calendar.add(gap2, 8 * HOUR, false);
		assertTrue(ScheduleService.getInstance().split(this, task, gap1, resume1, undo.getEditSupport()));
		assertTrue(ScheduleService.getInstance().split(this, task, gap2, resume2, undo.getEditSupport()));
		assertFalse(task.hasRealAssignments());
		assertEquals(2, task.getManualTaskSplitIntervals().size());

		NormalTask standalone = task(opened.open(read(standalone(source), "xml")), task.getName());
		assertEquals(2, standalone.getImportedTaskSplitIntervals().size());
		byte[] workbook = workbook(source);
		// The full workbook still chooses its native snapshot. The fallback is tested separately.
		var nativeResult = assertInstanceOf(MicroProjectXlsxReader.NativeWorkbook.class,
			new MicroProjectXlsxReader().readForImport(workbook));
		assertEquals(source.getDocumentId(), nativeResult.project().getDocumentId());
		assertEquals(source.getDocumentId(), read(workbook, "xlsx").getDocumentId());
		assertEquals(task.getName(), task(nativeResult.project(), task.getName()).getName());

		var fallback = opened.open(read(withoutNativeSnapshot(workbook), "xlsx"));
		NormalTask restored = task(fallback, task.getName());
		assertEquals(standalone.getImportedTaskSplitIntervals(), restored.getImportedTaskSplitIntervals(),
			"the compatibility-only workbook must recover both standard MSPDI assignment-work gaps");
		assertEquals(task.getEnd(), standalone.getEnd());
		assertEquals(task.getDurationMillis(), standalone.getDurationMillis());
		assertEquals(40 * HOUR, standalone.getRemainingWork());
		assertEquals(standalone.getEnd(), restored.getEnd());
		assertEquals(standalone.getDurationMillis(), restored.getDurationMillis());
		assertEquals(standalone.getRemainingWork(), restored.getRemainingWork());
		assertEquals(2, task.getManualTaskSplitIntervals().size(), "export must not mutate split provenance");
	}

	private static Project read(byte[] bytes, String extension) throws Exception {
		return new MspImporter().importProject(new ByteArrayInputStream(bytes), extension, (progress, label) -> {});
	}

	private static byte[] standalone(Project source) throws Exception {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		new MSPDISerializer().saveProjectOrThrow(source, result);
		return result.toByteArray();
	}

	private static byte[] workbook(Project source) throws Exception {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		new MicroProjectXlsxWriter().writeMicroProjectProject(source, result);
		return result.toByteArray();
	}

	private static byte[] withoutNativeSnapshot(byte[] workbook) throws Exception {
		try (XSSFWorkbook xlsx = new XSSFWorkbook(new ByteArrayInputStream(workbook))) {
			int nativeIndex = xlsx.getSheetIndex(NATIVE);
			assertTrue(nativeIndex >= 0);
			xlsx.removeSheetAt(nativeIndex);
			ByteArrayOutputStream result = new ByteArrayOutputStream();
			xlsx.write(result);
			return result.toByteArray();
		}
	}

	private static NormalTask task(Project source, String name) {
		return source.getTaskList().stream().filter(t -> name.equals(t.getName()))
			.map(NormalTask.class::cast).findFirst().orElseThrow();
	}

	private static Assignment assignment(Project source, String name) {
		var assignments = task(source, name).getAssignments();
		assertEquals(1, assignments.size());
		return (Assignment) assignments.iterator().next();
	}

	private static void assertWork(Assignment assignment, long total, long actual, long remaining) {
		assertEquals(total * HOUR, assignment.getWork(null));
		assertEquals(actual * HOUR, assignment.getActualWork(null));
		assertEquals(remaining * HOUR, assignment.getRemainingWork());
	}

	private static List<WorkRow> nonzeroRows(List<TimephasedWork> rows, ProjectFile source) {
		return rows.stream().map(row -> new WorkRow(row.getStart(), row.getFinish(),
			Math.round(row.getTotalAmount().convertUnits(TimeUnit.HOURS, source.getProjectProperties()).getDuration() * HOUR)))
			.filter(row -> row.millis() != 0L).toList();
	}

	private record WorkRow(LocalDateTime start, LocalDateTime finish, long millis) {}

	private static byte[] personalContourFixture() throws Exception {
		Path template = Path.of("testdata", "Assignment Baseline Scalars.xml");
		String xml = Files.readString(template)
			.replace("2026-10-12T17:00:00", "2026-10-13T17:00:00")
			.replace("<Duration>PT8H0M0S</Duration><DurationFormat>7",
				"<Duration>PT16H0M0S</Duration><DurationFormat>7");
		return xml.replace("<Work>PT8H0M0S</Work><Units>1</Units>",
			"<ActualWork>PT2H0M0S</ActualWork><RemainingWork>PT6H0M0S</RemainingWork>"
				+ "<PercentWorkComplete>25</PercentWorkComplete><Work>PT8H0M0S</Work>"
				+ "<Units>1</Units><WorkContour>8</WorkContour>"
				+ interval(2, "2026-10-12T08:00:00", "2026-10-12T12:00:00", 2)
				+ interval(1, "2026-10-12T12:00:00", "2026-10-12T17:00:00", 2)
				+ interval(1, "2026-10-13T08:00:00", "2026-10-13T17:00:00", 4))
			.getBytes(StandardCharsets.UTF_8);
	}

	private static String interval(int type, String start, String finish, int hours) {
		return "<TimephasedData><Type>" + type + "</Type><UID>1</UID>"
			+ "<Start>" + start + "</Start><Finish>" + finish + "</Finish><Unit>2</Unit>"
			+ "<Value>PT" + hours + "H0M0S</Value></TimephasedData>";
	}
}
