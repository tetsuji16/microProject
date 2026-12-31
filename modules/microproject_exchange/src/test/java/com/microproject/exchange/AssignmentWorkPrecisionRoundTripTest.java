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
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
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
import com.microproject.field.FieldContext;
import com.microproject.node.model.NodeModel;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.SchedulingType;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class AssignmentWorkPrecisionRoundTripTest {
	private static final long MONDAY = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli();
	private static final String TASK = "Direct planned assignment";
	private static final String RESOURCE = "Direct assignee";

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@ParameterizedTest
	@CsvSource({ "50,NEW,0", "50,EDIT,0", "100,NEW,0", "200,EDIT,0", "50,OPEN,0", "50,EDIT,8", "200,EDIT,8",
		"50,STARTED,53", "50,STARTED,54", "50,STARTED,72",
			"50,FIRST,8", "100,FIRST,8", "200,FIRST,8", "33,FIRST,14", "50,FIRST,54", "50,FIRST,72" })
	void fixedWorkUsesSavedUnitsOnlyOnceAcrossTwoNativeOpens(int percent, String route, int actualHours,
			@TempDir Path directory) throws Exception {
		long work = 80L * 3_600_000;
		long duration = work * 100 / percent;
		Project project = newFixedWorkProject(work);
		var task = (NormalTask) project.getTaskOutlineIterator().next();
		// Editing an existing 100% allocation isolates import from first assignment.
		boolean started = "STARTED".equals(route);
		long recordedStop = 0L;
		if ("EDIT".equals(route) || started) {
			task.setResourceNames(RESOURCE);
			project.recalculate();
			if (started) {
				// Only the remaining work uses the new rate. A provisional flat
				// profile must not stretch the recorded 100% prefix on import.
				long actual = actualHours * 3_600_000L;
				assignment(project).setActualWork(actual, null);
				project.recalculate();
				recordedStop = assignment(project).getStop();
				duration = actual + (work - actual) * 100 / percent;
			}
		} else if ("OPEN".equals(route)) {
			Path blank = directory.resolve("unassigned.mpo");
			saveMpo(project, blank);
			project = openMpo(blank);
			task = (NormalTask) project.getTaskOutlineIterator().next();
			assertEquals(work, task.getWork(null));
		}
		boolean recordedBeforeFirstResource = "FIRST".equals(route);
		if (recordedBeforeFirstResource) {
			long actual = actualHours * 3_600_000L;
			task.setActualWork(actual, null);
			project.recalculate();
			recordedStop = task.getStop();
			duration = actual + (work - actual) * 100 / percent;
		}
		long oldRemaining = task.getRemainingWork(null);
		project.getUndoController().clear();
		writeResourceName(task, RESOURCE + "[" + percent + "%]");
		project.recalculate();
		if (recordedBeforeFirstResource || "OPEN".equals(route)) {
			assertEquals(work, task.getWork(null));
			assertEquals(actualHours * 3_600_000L, task.getActualWork(null));
			project.getUndoController().undo();
			project.recalculate();
			assertEquals("", task.getResourceNames());
			assertEquals(work, task.getWork(null));
			assertEquals(oldRemaining, task.getRemainingWork(null));
			project.getUndoController().redo();
			project.recalculate();
		}
		if (started || recordedBeforeFirstResource) {
			assertEquals(recordedStop, assignment(project).getStop());
		} else if (actualHours > 0) {
			assignment(project).setActualWork(actualHours * 3_600_000L, null);
			project.recalculate();
		}
		var expected = values(project);
		assertEquals(work, expected.work());
		assertEquals(actualHours * 3_600_000L, expected.actual());
		assertEquals(work - expected.actual(), expected.remaining());
		assertEquals(percent / 100D, expected.units());
		assertEquals(duration, Duration.millis(task.getDuration()));
		for (int generation = 1; generation <= 2; generation++) {
			Path path = directory.resolve("fixed-" + generation + ".mpo");
			var writer = new MpoFileImporter();
			writer.setFileName(path.toString());
			writer.setProject(project);
			writer.exportFile();
			assertTrue(writer.confirmSavedState());
			assertTrue(writer.markSavedAfterConfirmation(project));
			byte[] beforeOpen = Files.readAllBytes(path);
			try (ZipFile archive = new ZipFile(path.toFile());
					var content = archive.getInputStream(archive.getEntry("content.xml"))) {
				var document = MspdiProjectBoundary.parseSecureDocument(content.readAllBytes());
				var assignment = (Element) document.getElementsByTagNameNS(
					"http://schemas.microsoft.com/project", "Assignment").item(0);
				assertEquals(work, xmlWork(assignment, "Work"));
				assertEquals(expected.actual(), xmlWork(assignment, "ActualWork"));
				if (started)
					assertEquals("8", MspdiProjectBoundary.childText(assignment, "WorkContour", assignment.getNamespaceURI()));
				assertEquals(expected.remaining(), xmlWork(assignment, "RemainingWork"));
				assertEquals(expected.units(), Double.parseDouble(assignment.getElementsByTagNameNS(
					"http://schemas.microsoft.com/project", "Units").item(0).getTextContent()));
			}
			project = openMpo(path);
			assertArrayEquals(beforeOpen, Files.readAllBytes(path));
			assertEquals(expected, values(project), "native open " + generation);
			project.recalculate();
			assertEquals(expected, values(project), "recalculation " + generation);
			var restored = (NormalTask) assignment(project).getTask();
			assertEquals(SchedulingType.Kind.FIXED_WORK.code(), restored.getSchedulingType());
			assertTrue(restored.isEffortDriven());
			assertEquals(work, restored.getWork(null));
			assertEquals(duration, Duration.millis(restored.getDuration()));
		}
	}

	private Project newFixedWorkProject(long work) {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Fixed work", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		opened.open(project);
		var resource = pool.newResourceInstance();
		resource.setName(RESOURCE);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(TASK);
		task.getCurrentSchedule().setStart(MONDAY);
		task.setSchedulingType(SchedulingType.Kind.FIXED_WORK);
		task.setEffortDriven(true);
		task.setDuration(Duration.setAsDays(work));
		task.setWork(work);
		project.recalculate();
		return project;
	}

	// #2402: compare against the distribution after the field edit. This is a
	// persistence contract, not a rule about how changing the contour sizes Work.
	@ParameterizedTest
	@CsvSource({ "FLAT,80,0", "BACK_LOADED,48,0", "BACK_LOADED,48,8", "BACK_LOADED,48,48",
		"FRONT_LOADED,48,8", "DOUBLE_PEAK,40,0", "EARLY_PEAK,40,0", "LATE_PEAK,40,0",
		"BELL,40,0", "PLATEAU,56,0" })
	void fixedWorkKeepsItsStandardDistributionAcrossNativeAndXmlOpens(ContourTypes.Kind contour,
			int workHours, int actualHours, @TempDir Path directory) throws Exception {
		long hour = 3_600_000L;
		Project project = newFixedWorkProject(80 * hour);
		writeResourceName((NormalTask) project.getTaskOutlineIterator().next(), RESOURCE);
		project.recalculate();
		Assignment original = assignment(project);
		Configuration.getFieldFromId("Field.workContour").setValue(original, this, contour.code(), new FieldContext());
		project.recalculate();
		if (actualHours > 0) {
			original.setActualWork(actualHours * hour, null);
			project.recalculate();
		}
		AssignmentValues expected = values(project);
		assertEquals(1D, expected.units());
		assertEquals(workHours * hour, expected.work());
		assertEquals(actualHours * hour, expected.actual());
		assertEquals(expected.work() - expected.actual(), expected.remaining());
		long[] days = dailyWork(original);
		if (contour == ContourTypes.Kind.BACK_LOADED)
			assertArrayEquals(new long[] { 2_880_000, 4_320_000, 7_200_000, 14_400_000, 14_400_000,
				21_600_000, 21_600_000, 28_800_000, 28_800_000, 28_800_000 }, days);
		assertDistribution(project, contour, expected, days);

		standaloneXml(project, directory);
		Path path = directory.resolve("distribution.mpo");
		for (int generation = 1; generation <= 2; generation++) {
			saveMpo(project, path);
			byte[] saved = Files.readAllBytes(path);
			try (ZipFile archive = new ZipFile(path.toFile());
					var content = archive.getInputStream(archive.getEntry("content.xml"))) {
				var document = MspdiProjectBoundary.parseSecureDocument(content.readAllBytes());
				var row = (Element) document.getElementsByTagNameNS(
					"http://schemas.microsoft.com/project", "Assignment").item(0);
				assertEquals(expected.work(), xmlWork(row, "Work"));
				assertEquals(expected.actual(), xmlWork(row, "ActualWork"));
				assertEquals(expected.remaining(), xmlWork(row, "RemainingWork"));
			}
			project = openMpo(path);
			assertArrayEquals(saved, Files.readAllBytes(path));
			assertDistribution(project, contour, expected, days);
			project.recalculate();
			assertDistribution(project, contour, expected, days);
		}
		Project xml = openMspdi(directory.resolve("source.xml"));
		assertDistribution(xml, contour, expected, days);
		xml.recalculate();
		assertDistribution(xml, contour, expected, days);
	}

	// #2406: a fractional rate with a standard contour must not lose work on every native open.
	@ParameterizedTest
	@CsvSource({ "33,BACK_LOADED,0", "50,BACK_LOADED,8", "37,BACK_LOADED,0", "33,BELL,0", "50,BACK_LOADED,0",
		"100,BACK_LOADED,0", "33,FLAT,0", "33,FLAT,8", "33,BACK_LOADED,1", "33,BACK_LOADED,8",
		"33,BELL,8", "37,BACK_LOADED,8" })
	void fractionalRateWithAStandardContourKeepsWorkAcrossNativeOpens(int percent, ContourTypes.Kind contour, int actualHours,
			@TempDir Path directory) throws Exception {
		Project project = fractionalStartedProject(percent, contour, actualHours);
		AssignmentValues expected = values(project);
		// A shaped or fractional allocation records the actual it can place, not always the typed hours.
		assertEquals(actualHours > 0, expected.actual() > 0L);
		long duration = assignment(project).getDurationMillis();
		AssignmentValues previous = expected;
		Path path = directory.resolve("fraction.mpo");
		for (int generation = 1; generation <= 2; generation++) {
			saveMpo(project, path);
			byte[] saved = Files.readAllBytes(path);
			if (actualHours > 0 && contour != ContourTypes.Kind.FLAT)
				assertStartedNativeAssignment(path, expected, contour);
			project = openMpo(path);
			assertArrayEquals(saved, Files.readAllBytes(path));
			if (actualHours > 0 && contour != ContourTypes.Kind.FLAT)
				assertMpoValuesWithinStoragePrecision(expected, values(project), "immediate native open " + generation);
			project.recalculate();
			AssignmentValues actual = values(project);
			assertEquals(contour, assignment(project).getWorkContourTypeKind());
			assertEquals(expected.units(), actual.units());
			assertEquals(expected.start(), actual.start());
			if (actualHours > 0 && contour != ContourTypes.Kind.FLAT) {
				assertMpoValuesWithinStoragePrecision(previous, actual, "recalculation generation " + generation);
				assertMpoValuesWithinStoragePrecision(expected, actual, "source generation " + generation);
				assertTrue(Math.abs(duration - assignment(project).getDurationMillis()) <= 2_000L,
					"duration generation " + generation);
			} else {
				assertEquals(expected.actual(), actual.actual());
				assertTrue(Math.abs(expected.work() - actual.work()) < 1_000L, "work generation " + generation
					+ ": " + expected.work() + " -> " + actual.work());
				assertTrue(Math.abs(duration - assignment(project).getDurationMillis()) < 1_000L * 100 / percent,
					"duration generation " + generation);
			}
			previous = actual;
		}
	}

	@Test
	void legacyStartedShapedMpoWithoutStopKeepsItsWorkAfterTheFirstOpen(@TempDir Path directory) throws Exception {
		Project project = fractionalStartedProject(33, ContourTypes.Kind.BACK_LOADED, 1);
		AssignmentValues expected = values(project);
		Path path = directory.resolve("legacy-without-stop.mpo");
		saveMpo(project, path);
		removeAssignmentStops(path);
		byte[] beforeOpen = Files.readAllBytes(path);
		project = openMpo(path);
		assertArrayEquals(beforeOpen, Files.readAllBytes(path));
		assertMpoValuesWithinStoragePrecision(expected, values(project), "legacy immediate open");
		project.recalculate();
		AssignmentValues first = values(project);
		assertMpoValuesWithinStoragePrecision(expected, first, "legacy recalculation");

		saveMpo(project, path);
		assertStartedNativeAssignment(path, first, ContourTypes.Kind.BACK_LOADED);
		byte[] restored = Files.readAllBytes(path);
		project = openMpo(path);
		assertArrayEquals(restored, Files.readAllBytes(path));
		assertMpoValuesWithinStoragePrecision(first, values(project), "second open");
		project.recalculate();
		assertMpoValuesWithinStoragePrecision(first, values(project), "second recalculation");
	}

	private Project fractionalStartedProject(int percent, ContourTypes.Kind contour, int actualHours) throws Exception {
		long hour = 3_600_000L;
		Project project = newFixedWorkProject(80 * hour);
		var task = (NormalTask) project.getTaskOutlineIterator().next();
		writeResourceName(task, RESOURCE);
		project.recalculate();
		writeResourceName(task, RESOURCE + "[" + percent + "%]");
		project.recalculate();
		Configuration.getFieldFromId("Field.workContour").setValue(assignment(project), this, contour.code(),
			new FieldContext());
		project.recalculate();
		if (actualHours > 0) {
			assignment(project).setActualWork(actualHours * hour, null);
			project.recalculate();
		}
		return project;
	}

	private static void assertMpoValuesWithinStoragePrecision(AssignmentValues expected, AssignmentValues actual,
		String message) {
		assertEquals(expected.resource(), actual.resource(), message + " resource");
		assertEquals(expected.units(), actual.units(), message + " units");
		assertWithinOneSecond(expected.start(), actual.start(), message + " assignment start");
		assertWithinOneSecond(expected.end(), actual.end(), message + " assignment finish");
		assertWithinOneSecond(expected.stop(), actual.stop(), message + " assignment stop");
		assertWithinOneSecond(expected.taskStart(), actual.taskStart(), message + " task start");
		assertWithinOneSecond(expected.taskFinish(), actual.taskFinish(), message + " task finish");
		assertWithinOneSecond(expected.work(), actual.work(), message + " work");
		assertWithinOneSecond(expected.actual(), actual.actual(), message + " actual work");
		assertWithinOneSecond(expected.remaining(), actual.remaining(), message + " remaining work");
	}

	private static void assertWithinOneSecond(long expected, long actual, String message) {
		assertTrue(Math.abs(expected - actual) <= 1_000L, message + ": " + expected + " -> " + actual);
	}

	private static void assertStartedNativeAssignment(Path path, AssignmentValues expected,
		ContourTypes.Kind contour) throws Exception {
		try (ZipFile archive = new ZipFile(path.toFile());
				var content = archive.getInputStream(archive.getEntry("content.xml"))) {
			var document = MspdiProjectBoundary.parseSecureDocument(content.readAllBytes());
			var row = (Element) document.getElementsByTagNameNS(
				"http://schemas.microsoft.com/project", "Assignment").item(0);
			String namespace = row.getNamespaceURI();
			assertEquals(toWholeSecond(expected.work()), xmlWork(row, "Work"));
			assertEquals(toWholeSecond(expected.actual()), xmlWork(row, "ActualWork"));
			assertEquals(toWholeSecond(expected.remaining()), xmlWork(row, "RemainingWork"));
			assertEquals(expected.units(), Double.parseDouble(
				MspdiProjectBoundary.childText(row, "Units", namespace)));
			assertEquals(Integer.toString(contour.code()), MspdiProjectBoundary.childText(row, "WorkContour", namespace));
			assertEquals(toWholeSecond(expected.start()), toWholeSecond(MspdiProjectBoundary.parseWallTime(
				MspdiProjectBoundary.childText(row, "Start", namespace))));
			assertEquals(toWholeSecond(expected.end()), toWholeSecond(MspdiProjectBoundary.parseWallTime(
				MspdiProjectBoundary.childText(row, "Finish", namespace))));
			String stop = MspdiProjectBoundary.childText(row, "Stop", namespace);
			assertNotNull(stop, "a started native assignment must persist its Stop");
			assertEquals(toWholeSecond(expected.stop()), toWholeSecond(MspdiProjectBoundary.parseWallTime(stop)));
		}
	}

	private static long toWholeSecond(long millis) {
		return Math.round(millis / 1_000D) * 1_000L;
	}

	private static void removeAssignmentStops(Path path) throws Exception {
		Path replacement = path.resolveSibling(path.getFileName() + ".without-stop");
		Map<String, byte[]> entries = new LinkedHashMap<>();
		try (ZipFile archive = new ZipFile(path.toFile())) {
			Enumeration<? extends ZipEntry> zipEntries = archive.entries();
			while (zipEntries.hasMoreElements()) {
				ZipEntry entry = zipEntries.nextElement();
				try (var input = archive.getInputStream(entry)) {
					entries.put(entry.getName(), input.readAllBytes());
				}
			}
		}
		byte[] originalContent = entries.get("content.xml");
		byte[] legacyContent = removeAssignmentStops(originalContent);
		entries.put("content.xml", legacyContent);
		String oldSha = MpoFileImporter.sha256(originalContent);
		String newSha = MpoFileImporter.sha256(legacyContent);
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8)
			.replace("projectSha256=\"" + oldSha + "\"", "projectSha256=\"" + newSha + "\"")
			.replace("path=\"content.xml\" sha256=\"" + oldSha + "\"",
				"path=\"content.xml\" sha256=\"" + newSha + "\"");
		entries.put(MpoFileImporter.MANIFEST_ENTRY, manifest.getBytes(StandardCharsets.UTF_8));
		try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(replacement))) {
			for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
				output.putNextEntry(new ZipEntry(entry.getKey()));
				output.write(entry.getValue());
				output.closeEntry();
			}
		}
		Files.move(replacement, path, StandardCopyOption.REPLACE_EXISTING);
	}

	private static byte[] removeAssignmentStops(byte[] content) throws Exception {
		var document = MspdiProjectBoundary.parseSecureDocument(content);
		var assignments = document.getElementsByTagNameNS(
			"http://schemas.microsoft.com/project", "Assignment");
		for (int i = 0; i < assignments.getLength(); i++) {
			Element assignment = (Element) assignments.item(i);
			for (var child = assignment.getFirstChild(); child != null;) {
				var next = child.getNextSibling();
				if (child instanceof Element element && MspdiProjectBoundary.isNamedElement(
					element, "Stop", assignment.getNamespaceURI())) assignment.removeChild(child);
				child = next;
			}
		}
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		var transformer = javax.xml.transform.TransformerFactory.newInstance().newTransformer();
		transformer.setOutputProperty(javax.xml.transform.OutputKeys.ENCODING, StandardCharsets.UTF_8.name());
		transformer.transform(new javax.xml.transform.dom.DOMSource(document),
			new javax.xml.transform.stream.StreamResult(output));
		return output.toByteArray();
	}

	private static long[] dailyWork(Assignment row) {
		long[] result = new long[10];
		long from = row.getStart();
		for (int i = 0; i < result.length; i++) {
			long to = row.getEffectiveWorkCalendar().add(row.getStart(), (i + 1) * 8L * 3_600_000, true);
			result[i] = row.work(from, to);
			from = to;
		}
		return result;
	}

	private static void assertDistribution(Project project, ContourTypes.Kind contour, AssignmentValues expected,
			long[] days) {
		Assignment row = assignment(project);
		assertEquals(expected, values(project));
		assertEquals(contour, row.getWorkContourTypeKind());
		assertEquals(80L * 3_600_000, row.getDurationMillis());
		NormalTask task = (NormalTask) row.getTask();
		assertEquals(SchedulingType.Kind.FIXED_WORK.code(), task.getSchedulingType());
		assertEquals(row.getDurationMillis(), Duration.millis(task.getDuration()));
		assertEquals(expected.work(), task.getWork(null));
		assertEquals(expected.actual(), task.getActualWork(null));
		assertEquals(expected.remaining(), task.getRemainingWork(null));
		assertArrayEquals(days, dailyWork(row));
	}

	private void writeResourceName(NormalTask task, String value) throws Exception {
		var project = task.getProject();
		var model = project.getTaskModel();
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		project.runModelCommand(mark -> {
			mark.run();
			model.setFieldValue(Configuration.getFieldFromId("Field.resourceNames"), model.search(task),
				this, value, context, NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, result -> true);
	}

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

	@ParameterizedTest
	@CsvSource({ "1", "01", "+0001", "' 1 '" })
	void customProfileTypeIsReadByNumber(String type, @TempDir Path directory) throws Exception {
		String original = standaloneXml(project(30_000, 0), directory);
		// The assignment holds only the profile, so a skipped row leaves it incomplete.
		String custom = editAssignment(original, "<WorkContour>0</WorkContour>", """
			<WorkContour>8</WorkContour>
			<TimephasedData>
			  <Type>%s</Type><UID>1</UID>
			  <Start>2026-11-23T08:00:00</Start><Finish>2026-11-23T08:00:10</Finish>
			  <Unit>2</Unit><Value>PT0H0M10S</Value>
			</TimephasedData>
			<TimephasedData>
			  <Type>%s</Type><UID>1</UID>
			  <Start>2026-11-23T08:00:10</Start><Finish>2026-11-23T08:00:30</Finish>
			  <Unit>2</Unit><Value>PT0H0M20S</Value>
			</TimephasedData>
			""".formatted(type, type));
		Project source = openMspdi(Files.writeString(directory.resolve("custom.xml"), custom));
		assertShortCustomProfile(source);
	}

	@Test
	void fieldWorkTextStillInterpretsAnUnqualifiedNumberAsHours() throws Exception {
		Assignment assignment = assignment(project(60_000, 0));
		Configuration.getFieldFromId("Field.work").setText(assignment, "2", null);
		assertEquals(7_200_000L, assignment.getWork(null));
		assignment.setWork(3L, null);
		assertEquals(3L, assignment.getWork(null), "the setter takes milliseconds; only typed text is read as hours");
		Configuration.getFieldFromId("Field.remainingWork").setText(assignment, "4", null);
		assertEquals(14_400_000L, assignment.getRemainingWork());
	}

	@Test
	void fractionalRemainingWorkPreservesActualsThroughNativeSave(@TempDir Path directory) throws Exception {
		var remaining = Configuration.getFieldFromId("Field.remainingWork");
		for (long actual : new long[] {0L, 12_000L}) {
			Project p = project(60_000, actual);
			Assignment a = assignment(p);
			remaining.setText(a, "0.5m", null);
			assertEquals(actual, a.getActualWork(null));
			assertEquals(30_000L, a.getRemainingWork());
			assertEquals(actual + 30_000L, a.getWork(null));
			Path file = directory.resolve("remaining-" + actual + ".mpo");
			saveMpo(p, file);
			var reopened = assignment(openMpo(file));
			assertEquals(actual, reopened.getActualWork(null));
			assertEquals(30_000L, reopened.getRemainingWork());
			assertEquals(actual + 30_000L, reopened.getWork(null));
		}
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

	/** Overtime that contradicts the totals is dropped with a warning; the file still opens. */
	@ParameterizedTest
	@CsvSource({ "2,0,6,0,2", "9,0,8,1,0", "2,3,8,1,0", "-1,0,8,1,0" })
	void mppOvertimeIsSeparatedOnlyWhenItFitsTheTotals(double overtime, double actualOvertime, long expectedRegular,
			int warnings, long expectedOvertime) {
		var source = new org.mpxj.ProjectFile();
		source.getProjectProperties().setMppFileType(14);
		var sourceResource = source.addResource();
		sourceResource.setUniqueID(19);
		var sourceAssignment = source.addTask().addResourceAssignment(sourceResource);
		LocalDateTime start = LocalDateTime.of(2026, 11, 23, 8, 0);
		sourceAssignment.setStart(start);
		sourceAssignment.setFinish(start.plusHours(9));
		sourceAssignment.setUnits(100D);
		sourceAssignment.setWork(org.mpxj.Duration.getInstance(8, org.mpxj.TimeUnit.HOURS));
		sourceAssignment.setRemainingWork(org.mpxj.Duration.getInstance(8, org.mpxj.TimeUnit.HOURS));
		sourceAssignment.setOvertimeWork(org.mpxj.Duration.getInstance(overtime, org.mpxj.TimeUnit.HOURS));
		sourceAssignment.setActualOvertimeWork(org.mpxj.Duration.getInstance(actualOvertime, org.mpxj.TimeUnit.HOURS));

		Project project = project(60_000, 0);
		Assignment existing = assignment(project);
		Assignment imported = Assignment.getInstance(existing.getTask(), ResourceImpl.getUnassignedInstance(), 0, 0);
		var state = new MpxImportState();
		state.setMpxProjectFile(source);
		state.mapResource(sourceResource, existing.getResource());
		new MpxAssignmentConverter().from(sourceAssignment, imported, state, existing.getTask(), 0);

		assertEquals(warnings, state.drainImportWarnings().size());
		assertEquals(expectedOvertime * 3_600_000L, imported.getDetail().getOvertimeWork());
		assertEquals((expectedRegular + expectedOvertime) * 3_600_000L, imported.getWork(null));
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
