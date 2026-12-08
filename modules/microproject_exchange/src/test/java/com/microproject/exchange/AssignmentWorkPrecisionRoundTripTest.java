/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.w3c.dom.Element;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.exchange.mpx.converter.MpxAssignmentConverter;
import com.microproject.exchange.mpx.converter.MpxImportState;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class AssignmentWorkPrecisionRoundTripTest {
	private static final long MONDAY = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli();
	private static final String TASK = "Direct planned assignment";
	private static final String RESOURCE = "Direct assignee";

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@ParameterizedTest
	@CsvSource({ "0,0", "30000,0", "59000,0", "60000,0", "7200000,0", "50000,12000", "45000,45000" })
	void storedWorkSurvivesTwoNativeOpensAndStandaloneMspdi(long work, long actual, @TempDir Path directory) throws Exception {
		Project source = project(work, actual);
		AssignmentValues expected = values(source);
		assertEquals(work, expected.work());
		assertEquals(actual, expected.actual());
		assertEquals(work - actual, expected.remaining());
		assertEquals(1.0D, expected.units());
		assertEquals(RESOURCE, expected.resource());
		assertEquals(MONDAY, expected.start());

		Path first = directory.resolve("original.mpo");
		saveMpo(source, first);
		byte[] firstBytes = Files.readAllBytes(first);
		byte[] embedded;
		try (ZipFile archive = new ZipFile(first.toFile());
			var content = archive.getInputStream(archive.getEntry("content.xml"))) {
			embedded = content.readAllBytes();
		}
		Element assignment = (Element) MspdiProjectBoundary.parseSecureDocument(embedded)
			.getElementsByTagNameNS("http://schemas.microsoft.com/project", "Assignment").item(0);
		assertEquals(work, xmlWork(assignment, "Work"), "the archive writer already stored the right quantity");
		assertEquals(actual, xmlWork(assignment, "ActualWork"));
		assertEquals(work - actual, xmlWork(assignment, "RemainingWork"));

		Project restored = openMpo(first);
		assertArrayEquals(firstBytes, Files.readAllBytes(first), "opening an MPO must not rewrite it");
		assertEquals(expected, values(restored), "first native open");
		Path second = directory.resolve("resaved.mpo");
		saveMpo(restored, second);
		byte[] secondBytes = Files.readAllBytes(second);
		assertEquals(expected, values(openMpo(second)), "second native open");
		assertArrayEquals(secondBytes, Files.readAllBytes(second), "opening the resave must not rewrite it");

		Path standalone = directory.resolve("standalone.xml");
		Files.write(standalone, embedded);
		assertEquals(expected, values(openMspdi(standalone)), "ordinary standalone MSPDI open");
		assertArrayEquals(embedded, Files.readAllBytes(standalone));
	}

	@Test
	void missingRemainingDerivesFromTotalButExplicitZeroDoesNot(@TempDir Path directory) throws Exception {
		String original = standaloneXml(project(50_000, 12_000), directory);
		String withoutRemaining = editAssignment(original, "<RemainingWork>PT0H0M38S</RemainingWork>", "");
		String withZero = editAssignment(original, "<RemainingWork>PT0H0M38S</RemainingWork>",
			"<RemainingWork>PT0H0M0S</RemainingWork>");

		Path missing = Files.writeString(directory.resolve("missing.xml"), withoutRemaining);
		AssignmentValues derived = values(openMspdi(missing));
		assertEquals(50_000, derived.work());
		assertEquals(12_000, derived.actual());
		assertEquals(38_000, derived.remaining());

		Path zero = Files.writeString(directory.resolve("zero.xml"), withZero);
		AssignmentValues completed = values(openMspdi(zero));
		assertEquals(12_000, completed.work());
		assertEquals(12_000, completed.actual());
		assertEquals(0, completed.remaining());
	}

	@Test
	void shortCustomProfileRetainsItsWorkingInterval(@TempDir Path directory) throws Exception {
		String original = standaloneXml(project(30_000, 0), directory);
		String custom = editAssignment(original, "<WorkContour>0</WorkContour>", """
			<WorkContour>8</WorkContour>
			<TimephasedData>
			  <Type>1</Type><UID>1</UID>
			  <Start>2026-11-23T08:00:00</Start><Finish>2026-11-23T08:00:30</Finish>
			  <Unit>2</Unit><Value>PT0H0M30S</Value>
			</TimephasedData>
			""");
		Path xml = Files.writeString(directory.resolve("custom.xml"), custom);
		Project source = openMspdi(xml);
		assertShortCustomProfile(source);
		Path mpo = directory.resolve("custom.mpo");
		saveMpo(source, mpo);
		assertShortCustomProfile(openMpo(mpo));
	}

	@Test
	void fieldWorkTextStillInterpretsAnUnqualifiedNumberAsHours() throws Exception {
		Assignment assignment = assignment(project(60_000, 0));
		Configuration.getFieldFromId("Field.work").setText(assignment, "2", null);
		assertEquals(7_200_000L, assignment.getWork(null));
		assignment.setWork(3L, null);
		assertEquals(10_800_000L, assignment.getWork(null), "the legacy setter still accepts naked hours");
		Configuration.getFieldFromId("Field.remainingWork").setText(assignment, "4", null);
		assertEquals(14_400_000L, assignment.getRemainingWork());
	}

	@ParameterizedTest
	@CsvSource({ "MINUTES,0.5,30000", "DAYS,0.00125,27000", "ELAPSED_DAYS,0.000625,54000" })
	void typedMpxjWorkUsesSourceUnitDefaults(String unit, double amount, long expected) {
		var source = new org.mpxj.ProjectFile();
		source.getProjectProperties().setMinutesPerDay(360);
		var sourceResource = source.addResource();
		sourceResource.setUniqueID(19);
		var sourceTask = source.addTask();
		var sourceAssignment = sourceTask.addResourceAssignment(sourceResource);
		LocalDateTime start = LocalDateTime.of(2026, 11, 23, 8, 0);
		sourceAssignment.setStart(start);
		sourceAssignment.setFinish(start.plusSeconds(expected / 1000));
		sourceAssignment.setUnits(100D);
		var duration = org.mpxj.Duration.getInstance(amount, org.mpxj.TimeUnit.valueOf(unit));
		sourceAssignment.setWork(duration);
		sourceAssignment.setRemainingWork(duration);

		Project project = project(60_000, 0);
		Assignment existing = assignment(project);
		Assignment imported = Assignment.getInstance(existing.getTask(), ResourceImpl.getUnassignedInstance(), 0, 0);
		var state = new MpxImportState();
		state.setMpxProjectFile(source);
		state.mapResource(sourceResource, existing.getResource());
		new MpxAssignmentConverter().from(sourceAssignment, imported, state, existing.getTask(), 0);

		assertEquals(existing.getResource(), imported.getResource());
		assertEquals(expected, imported.getWork(null));
		assertEquals(0L, imported.getActualWork(null));
		assertEquals(expected, imported.getRemainingWork());
		assertEquals(MONDAY, imported.getStart());
		assertEquals(MONDAY + expected, imported.getEnd());
		assertEquals(60_000L, existing.getWork(null), "an untouched assignment keeps its existing work");
	}

	private static void assertShortCustomProfile(Project project) {
		Assignment assignment = assignment(project);
		assertTrue(assignment.hasImportedTimephasedWork());
		assertEquals(30_000L, assignment.getWork(null));
		assertEquals(30_000L, assignment.getRemainingWork());
		assertEquals(0L, assignment.getActualWork(null));
		assertEquals(MONDAY, assignment.getStart());
		assertEquals(MONDAY + 30_000, assignment.getEnd());
	}

	private static String standaloneXml(Project project, Path directory) throws Exception {
		Path path = directory.resolve("source.xml");
		var importer = new MicrosoftImporter();
		importer.setFileName(path.toString());
		try (var output = Files.newOutputStream(path)) {
			assertTrue(importer.saveProject(project, output));
		}
		return Files.readString(path, StandardCharsets.UTF_8);
	}

	private static String editAssignment(String xml, String oldField, String newField) {
		int start = xml.indexOf("<Assignment>");
		int end = xml.indexOf("</Assignment>", start);
		String fields = xml.substring(start, end);
		String edited = fields.replace(oldField, newField);
		assertNotEquals(fields, edited, "fixture must alter the assignment field");
		return xml.substring(0, start) + edited + xml.substring(end);
	}

	private Project project(long work, long actual) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Assignment precision", undo), undo);
		project.initialize(false, false);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		opened.open(project);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(TASK);
		task.getCurrentSchedule().setStart(MONDAY);
		var resource = project.getResourcePool().newResourceInstance();
		resource.setName(RESOURCE);
		var assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		assignment.adjustRemainingDuration(work, false);
		project.recalculate();
		if (actual != 0L) {
			assignment.setActualWork(actual, null);
			project.recalculate();
		}
		return project;
	}

	private static long xmlWork(Element assignment, String field) {
		var value = assignment.getElementsByTagNameNS("http://schemas.microsoft.com/project", field).item(0);
		return value == null ? 0L : java.time.Duration.parse(value.getTextContent()).toMillis();
	}

	private void saveMpo(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		assertNotNull(writer.getCommittedNativeArchive(), "save committed the requested file");
	}

	private Project openMpo(Path path) throws Exception {
		var importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(path.toString());
		importer.importFile();
		Project project = importer.getProject();
		opened.open(project);
		return project;
	}

	private Project openMspdi(Path path) throws Exception {
		var importer = new MicrosoftImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(path.toString());
		Project project;
		try (var input = Files.newInputStream(path)) {
			project = importer.loadProject(input);
		}
		opened.open(project);
		return project;
	}

	private static Assignment assignment(Project project) {
		var task = (NormalTask) project.getTasks().stream().filter(candidate -> TASK.equals(candidate.getName()))
			.findFirst().orElseThrow();
		return (Assignment) task.getRealAssignments().getFirst();
	}

	private static AssignmentValues values(Project project) {
		var assignment = assignment(project);
		return new AssignmentValues(assignment.getResource().getName(),
			assignment.getUnits(), assignment.getStart(), assignment.getEnd(), assignment.getStop(),
			assignment.getTask().getStart(), assignment.getTask().getEnd(), Duration.millis(assignment.getWork(null)),
			Duration.millis(assignment.getActualWork(null)), Duration.millis(assignment.getRemainingWork()));
	}

	private record AssignmentValues(String resource, double units, long start, long end,
			long stop, long taskStart, long taskFinish, long work, long actual, long remaining) {}
}
