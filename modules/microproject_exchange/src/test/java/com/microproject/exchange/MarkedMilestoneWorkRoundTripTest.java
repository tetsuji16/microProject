/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.zip.ZipFile;

import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.EnterpriseResource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class MarkedMilestoneWorkRoundTripTest {
	private static final long HOUR = 3_600_000L;
	private static final long THREE_DAYS = 24L * HOUR;
	private static final long START = Instant.parse("2026-06-08T08:00:00Z").toEpochMilli();
	private static final long FINISH = Instant.parse("2026-06-10T17:00:00Z").toEpochMilli();
	private static final String LABEL = "Three-day acceptance gate";
	private static final String MSPDI = "http://schemas.microsoft.com/project";

	@TempDir Path temp;
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	enum Format { MPO, MSPDI }

	@ParameterizedTest
	@CsvSource({"MPO,0", "MPO,0.5", "MPO,1", "MSPDI,0", "MSPDI,0.5", "MSPDI,1"})
	void markedThreeDayTaskRetainsItsScheduleAndDefaultAssignmentAfterReopen(Format format, double progress)
			throws Exception {
		Project original = project(progress);
		NormalTask before = task(original);
		assertEquals(START, before.getStart());
		assertEquals(FINISH, before.getEnd());
		assertScheduleAndWork(before, before, progress);
		Path first = save(original, format, "first");
		assertSourceFields(first, format, "PT24H0M0S");
		Project restored = reopen(first, format);
		NormalTask after = task(restored);
		assertScheduleAndWork(before, after, progress);
		Path second = save(restored, format, "second");
		assertSourceFields(second, format, "PT24H0M0S");
		assertScheduleAndWork(before, task(reopen(second, format)), progress);
	}

	@ParameterizedTest
	@CsvSource({"MPO,0", "MPO,0.5", "MPO,1", "MSPDI,0", "MSPDI,0.5", "MSPDI,1"})
	void thirtySecondsOfWorkOverFourHoursAcrossLunchKeepsItsActualPrefix(Format format, double progress)
			throws Exception {
		long beforeLunch = Instant.parse("2026-06-08T11:00:00Z").toEpochMilli();
		long afterLunch = Instant.parse("2026-06-08T16:00:00Z").toEpochMilli();
		long duration = 4 * HOUR;
		long work = 30_000L;
		Project source = project(beforeLunch, duration, work, progress);
		NormalTask before = task(source);
		assertEquals(beforeLunch, before.getStart());
		assertEquals(afterLunch, before.getEnd());
		assertEquals(duration, before.getDurationMillis());
		assertEquals(work, before.getWork(null));
		assertEquals(Math.round(work * progress), before.getActualWork(null));
		assertEquals(work - before.getActualWork(null), before.getRemainingWork());
		assertEquals(progress, before.getPercentComplete(), 1e-9);
		var expected = milestoneValues(before);
		Path file = save(source, format, "thirty-seconds");
		var written = readSnapshot(file, format);
		assertEquals("PT0H0M30S", field(taskElement(written), "Work"));
		assertEquals("PT0H0M30S", field(assignmentElement(written), "Work"));
		Project opened = reopen(file, format);
		assertEquals(expected, milestoneValues(task(opened)), "ordinary first open");
		Path second = save(opened, format, "thirty-seconds-resaved");
		assertEquals(expected, milestoneValues(task(reopen(second, format))), "ordinary Save As and reopen");
	}

	@ParameterizedTest
	@CsvSource({"MPO,59000,0.5", "MSPDI,59000,0.5", "MPO,0,0.5", "MSPDI,0,0.5",
		"MPO,0,1", "MSPDI,0,1", "MPO,2,0.5", "MSPDI,2,0.5"})
	void fractionalOrZeroActualWorkRetainsExplicitStopOverWeekend(Format format, long work, double progress)
			throws Exception {
		long friday = Instant.parse("2026-06-05T11:00:00Z").toEpochMilli();
		long monday = Instant.parse("2026-06-08T14:00:00Z").toEpochMilli();
		long expectedStop = progress == 1D ? monday : Instant.parse("2026-06-05T17:00:00Z").toEpochMilli();
		Project source = project(friday, 10 * HOUR, work, progress);
		NormalTask before = task(source);
		assertEquals(friday, before.getStart());
		assertEquals(monday, before.getEnd());
		assertEquals(expectedStop, before.getStop());
		assertEquals(work, before.getWork(null));
		assertEquals(Math.round(work * progress), before.getActualWork(null));
		assertEquals(progress, before.getPercentComplete(), 1e-9);
		var expected = milestoneValues(before);
		Path file = save(source, format, "actual-over-weekend");
		Project reopened = reopen(file, format);
		assertEquals(expected, milestoneValues(task(reopened)), "authority includes the explicit work and stop");
		var doc = readSnapshot(file, format);
		if (work != 0L) {
			for (var row : java.util.List.of(taskElement(doc), assignmentElement(doc))) {
				assertEquals(work == 59_000L ? "PT0H0M59S" : "PT0H0M0.002S", field(row, "Work"));
				String actualHalf = work == 59_000L ? "PT0H0M29.5S" : "PT0H0M0.001S";
				assertEquals(actualHalf, field(row, "ActualWork"));
				assertEquals(actualHalf, field(row, "RemainingWork"));
			}
		} else {
			assertEquals("PT0H0M0S", field(taskElement(doc), "Work"), "explicit zero must survive");
		}
		Path second = save(reopened, format, "actual-over-weekend-resaved");
		assertEquals(expected, milestoneValues(task(reopen(second, format))));
	}

	@Test
	void zeroWorkDoesNotInferAStopFromPercentOrAConflictingAssignmentDate() throws Exception {
		long friday = Instant.parse("2026-06-05T11:00:00Z").toEpochMilli();
		Project source = project(friday, 10 * HOUR, 0L, 0.5D);
		var original = save(source, Format.MSPDI, "zero-with-stop");
		var withoutStop = readSnapshot(original, Format.MSPDI);
		putOrOmit(taskElement(withoutStop), "Stop", "omit");
		NormalTask missingStop = task(reopen(writeXml(withoutStop), Format.MSPDI));
		assertEquals(0L, missingStop.getWork(null));
		assertEquals(0.5D, missingStop.getPercentComplete());
		assertEquals(0L, assignment(missingStop).getStop(), "progress scalar alone does not prove a stop");
		var conflict = readSnapshot(original, Format.MSPDI);
		putOrOmit(assignmentElement(conflict), "ActualStart", "2026-06-05T11:30:00");
		NormalTask conflictingStop = task(reopen(writeXml(conflict), Format.MSPDI));
		assertEquals(0L, conflictingStop.getWork(null));
		assertEquals(0L, assignment(conflictingStop).getStop(), "conflicting actual dates do not prove a stop");
	}

	@ParameterizedTest
	@CsvSource({"MPO,8001", "MSPDI,8001", "MPO,1", "MSPDI,1", "MPO,3", "MSPDI,3"})
	void fractionalWorkKeepsIndependentlyTruncatedActualAndRemainingAtTheDeclaredStop(Format format, long work)
			throws Exception {
		long friday = Instant.parse("2026-06-05T11:00:00Z").toEpochMilli();
		Project source = project(friday, 10 * HOUR, work, 0.5D);
		NormalTask before = task(source);
		assertEquals(work, before.getWork(null));
		assertEquals(work / 2, before.getActualWork(null));
		assertEquals(work / 2, before.getRemainingWork(), "the model truncates both intervals independently");
		assertEquals(Instant.parse("2026-06-05T17:00:00Z").toEpochMilli(), before.getStop());
		var expected = milestoneValues(before);
		var saved = save(source, format, "odd-millisecond-work");
		Project reopened = reopen(saved, format);
		assertEquals(expected, milestoneValues(task(reopened)));
		assertEquals(expected, milestoneValues(task(reopen(save(reopened, format, "odd-millisecond-resaved"), format))));
	}

	@ParameterizedTest
	@CsvSource({"ActualWork,PT0H0M3.999S", "RemainingWork,PT0H0M4.001S"})
	void contradictoryStoredMilestoneAmountsDoNotVerifyAnActualStop(String disputedField, String amount)
			throws Exception {
		long friday = Instant.parse("2026-06-05T11:00:00Z").toEpochMilli();
		var original = save(project(friday, 10 * HOUR, 8001L, 0.5D), Format.MSPDI, "conflicting-work");
		var document = readSnapshot(original, Format.MSPDI);
		putOrOmit(assignmentElement(document), disputedField, amount);
		var reloaded = task(reopen(writeXml(document), Format.MSPDI));
		assertEquals(8_001L, reloaded.getWork(null));
		assertEquals(0L, assignment(reloaded).getStop(), "a contradictory explicit amount does not validate the old stop");
	}

	@Test
	void nativeProjectKeepsItsPreciseFixedMaterialAndItsMarkedWorkInTheSameArchive() throws Exception {
		long friday = Instant.parse("2026-06-05T11:00:00Z").toEpochMilli();
		Project source = project(friday, 10 * HOUR, 8_001L, 0.5D);
		NormalTask staffed = (NormalTask) source.createLocalTaskNode(null).getImpl();
		staffed.setName("Material receiver");
		staffed.setDuration(2 * HOUR);
		var material = source.getResourcePool().newResourceInstance();
		material.setName("Precise consumable");
		material.setResourceTypeKind(com.microproject.model.resource.ResourceType.Kind.MATERIAL);
		material.setMaterialLabel("kg");
		double quantity = 2.123456789D;
		AssignmentService.getInstance().newAssignments(java.util.List.of(staffed), java.util.List.of(material),
			quantity, 0L, this, false);
		var held = assignment(staffed);
		var rate = (com.microproject.model.costing.CostRate)
			material.getCostRateTable(com.microproject.model.costing.CostRateIndex.Kind.B).newValueObject(friday - HOUR);
		double price = 9.7554321D;
		rate.setStandardRate(new com.microproject.datatype.Rate(price, com.microproject.datatype.TimeUnit.NON_TEMPORAL));
		rate.setCostPerUse(1.123456789D);
		held.setCostRateIndex(com.microproject.model.costing.CostRateIndex.Kind.B);
		source.recalculate();

		var expectedMilestone = milestoneValues(task(source));
		assertEquals(8_001L, expectedMilestone.work());
		assertEquals(4_000L, expectedMilestone.actual());
		assertEquals(4_000L, expectedMilestone.remaining());
		var expectedMaterial = materialValues(source, friday - HOUR);
		assertEquals("kg", expectedMaterial.label());
		assertEquals(quantity, expectedMaterial.quantity());
		assertEquals(price, expectedMaterial.standardRate());
		assertEquals(1.123456789D, expectedMaterial.costPerUse());

		var first = save(source, Format.MPO, "marked-and-material");
		Project reopened = reopen(first, Format.MPO);
		assertEquals(expectedMilestone, milestoneValues(task(reopened)));
		assertEquals(expectedMaterial, materialValues(reopened, friday - HOUR));
		Project twice = reopen(save(reopened, Format.MPO, "marked-and-material-resaved"), Format.MPO);
		assertEquals(expectedMilestone, milestoneValues(task(twice)));
		assertEquals(expectedMaterial, materialValues(twice, friday - HOUR));
	}

	private static MaterialValues materialValues(Project project, long effective) {
		NormalTask staffed = project.getTaskList().stream().filter(candidate -> "Material receiver".equals(candidate.getName()))
			.map(NormalTask.class::cast).findFirst().orElseThrow();
		var a = assignment(staffed);
		var owner = a.getResource();
		assertFalse(a.isTemporal());
		assertEquals(com.microproject.model.resource.ResourceType.Kind.MATERIAL, owner.getResourceTypeKind());
		assertEquals(com.microproject.model.costing.CostRateIndex.Kind.B, a.getCostRateIndexKind());
		var dated = (com.microproject.model.costing.CostRate)
			owner.getCostRateTable(com.microproject.model.costing.CostRateIndex.Kind.B).findActive(effective);
		assertEquals(com.microproject.datatype.TimeUnit.NON_TEMPORAL, dated.getStandardRate().getTimeUnit());
		return new MaterialValues(owner.getMaterialLabel(), a.getUnits(), a.getStart(), a.getEnd(),
			dated.getStandardRate().getValue(), dated.getCostPerUse(), a.getCost(null));
	}

	private record MaterialValues(String label, double quantity, long start, long finish, double standardRate,
		double costPerUse, double assignmentCost) { }

	private static MilestoneValues milestoneValues(NormalTask task) {
		Assignment a = assignment(task);
		assertTrue(task.isMarkTaskAsMilestone());
		assertTrue(a.isDefault());
		return new MilestoneValues(task.getStart(), task.getEnd(), task.getDurationMillis(), task.getWork(null),
			task.getActualWork(null), task.getRemainingWork(), task.getPercentComplete(),
			task.getActualStart(), task.getStop(), task.getActualFinish(),
			a.getStart(), a.getEnd(), a.getWork(null), a.getActualWork(null), a.getRemainingWork(),
			a.getActualStart(), a.getStop(), a.getActualFinish());
	}

	private record MilestoneValues(long taskStart, long taskEnd, long duration, long work, long actual, long remaining,
		double progress, long taskActualStart, long taskStop, long taskActualFinish,
		long assignmentStart, long assignmentEnd, long assignmentWork, long assignmentActual,
		long assignmentRemaining, long assignmentActualStart, long assignmentStop, long assignmentActualFinish) { }

	@ParameterizedTest
	@EnumSource(Format.class)
	void durationEditAndResaveBehaveLikeTheOriginal(Format format) throws Exception {
		Project original = project(0);
		NormalTask created = task(original);
		Project restored = reopen(save(original, format, "before-edit"), format);
		NormalTask reloaded = task(restored);
		assertScheduleAndWork(created, reloaded, 0);
		opened.open(original);
		created.setDuration(32L * HOUR);
		original.recalculate();
		opened.open(restored);
		reloaded.setDuration(32L * HOUR);
		restored.recalculate();
		assertEquals(created.getDurationMillis(), reloaded.getDurationMillis());
		assertEquals(created.getEnd(), reloaded.getEnd());
		assertEquals(created.getWork(null), reloaded.getWork(null));
		assertEquals(32L * HOUR, reloaded.getWork(null));
		NormalTask edited = task(reopen(save(restored, format, "after-edit"), format));
		assertEquals(reloaded.getDurationMillis(), edited.getDurationMillis());
		assertEquals(reloaded.getEnd(), edited.getEnd());
		assertEquals(reloaded.getWork(null), edited.getWork(null));
		assertTrue(edited.isMarkTaskAsMilestone());
	}

	@ParameterizedTest
	@CsvSource({"PT18H0M0S,PT24H0M0S,18", "PT0H0M0S,PT24H0M0S,0",
		"omit,PT20H0M0S,20", "omit,PT0H0M0S,0", "omit,omit,8", "omit,no-row,8"})
	void declaredTaskWorkWinsThenTheFlatPlaceholderThenTheLegacyFallback(
			String declaredTask, String declaredAssignment, long expectedHours) throws Exception {
		Path original = save(project(0), Format.MSPDI, "unmodified");
		Document document = readSnapshot(original, Format.MSPDI);
		putOrOmit(taskElement(document), "Work", declaredTask);
		Element placeholder = assignmentElement(document);
		if ("no-row".equals(declaredAssignment)) placeholder.getParentNode().removeChild(placeholder);
		else putOrOmit(placeholder, "Work", declaredAssignment);
		Project restored = reopen(writeXml(document), Format.MSPDI);
		NormalTask after = task(restored);
		assertEquals(THREE_DAYS, after.getDurationMillis());
		assertEquals(expectedHours * HOUR, after.getWork(null));
		assertEquals(expectedHours * HOUR, after.getRemainingWork());
		assertEquals(expectedHours * HOUR, assignment(after).getWork(null));
	}

	@ParameterizedTest
	@EnumSource(Format.class)
	void intentionalZeroWorkIsWrittenAndReopenedAsZero(Format format) throws Exception {
		Project original = project(0);
		assignment(task(original)).forceUnits(0D);
		assertEquals(0L, task(original).getWork(null));
		Path first = save(original, format, "zero");
		Document written = readSnapshot(first, format);
		assertEquals("PT0H0M0S", field(taskElement(written), "Work"));
		Project restored = reopen(first, format);
		NormalTask after = task(restored);
		assertTrue(after.isMarkTaskAsMilestone());
		assertEquals(THREE_DAYS, after.getDurationMillis());
		assertEquals(THREE_DAYS, assignment(after).getDurationMillis());
		assertEquals(0L, after.getWork(null));
		assertEquals(0L, after.getRemainingWork());
		assertEquals(0L, task(reopen(save(restored, format, "zero-resaved"), format)).getWork(null));

		if (format == Format.MPO) {
			try (var zip = new ZipFile(first.toFile());
					var sidecar = zip.getInputStream(zip.getEntry(MpoFileImporter.TASK_SCHEDULES_ENTRY))) {
				assertFalse(new String(sidecar.readAllBytes(), StandardCharsets.UTF_8).contains("\"unassignedWork\""),
					"older readers forbid this key on a marked milestone; the correction uses standard XML");
			}
		}
	}

	@Test
	void realAssignmentStillOwnsItsWorkDespiteConflictingTaskScalar() throws Exception {
		Project original = project(0);
		var resource = original.getResourcePool().newResourceInstance();
		resource.setName("Reviewer");
		Assignment real = AssignmentService.getInstance().newAssignment(task(original), resource, 1D, 0L, original);
		real.setWork(THREE_DAYS, null);
		original.recalculate();
		Document document = readSnapshot(save(original, Format.MSPDI, "staffed"), Format.MSPDI);
		putOrOmit(taskElement(document), "Work", "PT72H0M0S");
		NormalTask after = task(reopen(writeXml(document), Format.MSPDI));
		assertTrue(after.isMarkTaskAsMilestone());
		assertTrue(after.hasRealAssignments());
		assertFalse(assignment(after).isDefault());
		assertEquals(THREE_DAYS, after.getWork(null));
		assertEquals(THREE_DAYS, assignment(after).getWork(null));
	}

	@Test
	void personalUnassignedContourStillOwnsWorkDespiteConflictingTaskScalar() throws Exception {
		Document document = readSnapshot(save(project(0), Format.MSPDI, "contour"), Format.MSPDI);
		putOrOmit(taskElement(document), "Work", "PT72H0M0S");
		Element implicit = assignmentElement(document);
		putOrOmit(implicit, "WorkContour", "8");
		for (int day = 8; day <= 10; day++) {
			Element row = document.createElementNS(MSPDI, "TimephasedData");
			putOrOmit(row, "Type", "1");
			putOrOmit(row, "UID", field(implicit, "UID"));
			putOrOmit(row, "Start", "2026-06-%02dT08:00:00".formatted(day));
			putOrOmit(row, "Finish", "2026-06-%02dT17:00:00".formatted(day));
			putOrOmit(row, "Unit", "2");
			putOrOmit(row, "Value", "PT8H0M0S");
			implicit.appendChild(row);
		}
		NormalTask after = task(reopen(writeXml(document), Format.MSPDI));
		assertTrue(after.isMarkTaskAsMilestone());
		assertTrue(assignment(after).isDefault());
		assertTrue(assignment(after).getWorkContour().isPersonal());
		assertEquals(THREE_DAYS, after.getWork(null));
		assertEquals(THREE_DAYS, assignment(after).getWork(null));
	}

	@Test
	void aDeclaredNonFlatPlaceholderIsNotReinterpretedAsScalarWork() throws Exception {
		Document document = readSnapshot(save(project(0), Format.MSPDI, "front-loaded"), Format.MSPDI);
		putOrOmit(taskElement(document), "Work", "PT72H0M0S");
		putOrOmit(assignmentElement(document), "WorkContour", "2"); // Front Loaded
		NormalTask after = task(reopen(writeXml(document), Format.MSPDI));
		assertTrue(after.isMarkTaskAsMilestone());
		assertEquals(8L * HOUR, after.getWork(null), "retain pre-existing behavior for non-flat placeholders");
	}

	private static Assignment assignment(NormalTask task) {
		assertEquals(1, task.getAssignments().size());
		return (Assignment) task.getAssignments().iterator().next();
	}

	private static void assertScheduleAndWork(NormalTask reference, NormalTask task, double progress) {
		assertTrue(task.isMarkTaskAsMilestone());
		assertTrue(task.isMilestone());
		assertFalse(task.hasRealAssignments());
		Assignment implicit = assignment(task);
		assertTrue(implicit.isDefault());
		assertEquals(reference.getStart(), task.getStart());
		assertEquals(reference.getEnd(), task.getEnd());
		assertEquals(THREE_DAYS, task.getDurationMillis());
		assertEquals(THREE_DAYS, task.getWork(null), "task Work");
		assertEquals(THREE_DAYS, implicit.getWork(null), "implicit assignment Work");
		assertEquals(THREE_DAYS, implicit.getDurationMillis(), "implicit assignment duration");
		assertEquals(task.getStart(), implicit.getStart());
		assertEquals(task.getEnd(), implicit.getEnd());
		long actual = Math.round(progress * THREE_DAYS);
		assertEquals(actual, task.getActualWork(null));
		assertEquals(THREE_DAYS - actual, task.getRemainingWork());
		assertEquals(actual, implicit.getActualWork(null));
		assertEquals(THREE_DAYS - actual, implicit.getRemainingWork());
		assertEquals(progress, task.getPercentComplete(), 1e-9);
		assertEquals(reference.getActualStart(), task.getActualStart());
		assertEquals(reference.getStop(), task.getStop());
	}

	private Project project(double progress) {
		return project(START, THREE_DAYS, THREE_DAYS, progress);
	}

	private Project project(long start, long duration, long work, double progress) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("marked milestones", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		project.setStart(start);
		project.setStartConstraint(start);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(LABEL);
		task.setDuration(duration);
		task.setMarkTaskAsMilestone(true);
		if (work != duration)
			assignment(task).forceUnits((double) work / duration);
		project.recalculate();
		if (progress != 0) {
			task.setPercentComplete(progress);
			project.recalculate();
		}
		return project;
	}

	private Path save(Project project, Format format, String name) throws Exception {
		Path path = temp.resolve(name + (format == Format.MPO ? ".mpo" : ".xml"));
		if (format == Format.MPO) {
			MpoFileImporter writer = new MpoFileImporter();
			writer.setProject(project);
			writer.setFileName(path.toString());
			writer.exportFile();
			assertNotNull(writer.getCommittedNativeArchive(), "normal MPO Save As commits the file");
		} else {
			try (var out = Files.newOutputStream(path)) {
				new MSPDISerializer().saveProjectOrThrow(project, out);
			}
		}
		return path;
	}

	private Project reopen(Path path, Format format) throws Exception {
		byte[] bytes = Files.readAllBytes(path);
		Project loaded;
		if (format == Format.MPO) {
			MpoFileImporter importer = new MpoFileImporter();
			importer.setProjectFactory(ProjectFactory.getInstance());
			importer.setFileName(path.toString());
			importer.importFile();
			loaded = importer.getProject();
		} else {
			MicrosoftImporter importer = new MicrosoftImporter();
			importer.setFileName(path.toString());
			importer.setProjectFactory(ProjectFactory.getInstance());
			try (var input = Files.newInputStream(path)) {
				loaded = importer.loadProject(input);
			}
		}
		assertArrayEquals(bytes, Files.readAllBytes(path), "opening must not rewrite the source");
		return opened.open(loaded);
	}

	private static void assertSourceFields(Path path, Format format, String expectedWork) throws Exception {
		Document document = readSnapshot(path, format);
		Element record = taskElement(document);
		assertEquals("1", field(record, "Milestone"));
		assertEquals("PT24H0M0S", field(record, "Duration"));
		assertEquals("2026-06-08T08:00:00", field(record, "Start"));
		assertEquals("2026-06-10T17:00:00", field(record, "Finish"));
		assertEquals(expectedWork, field(record, "Work"));
		Element placeholder = assignmentElement(document);
		assertEquals(String.valueOf(EnterpriseResource.UNASSIGNED_ID), field(placeholder, "ResourceUID"));
		assertEquals(expectedWork, field(placeholder, "Work"));
	}

	private static Document readSnapshot(Path path, Format format) throws Exception {
		byte[] xml;
		if (format == Format.MPO) {
			try (var zip = new ZipFile(path.toFile()); var in = zip.getInputStream(zip.getEntry("content.xml"))) {
				xml = in.readAllBytes();
			}
		} else {
			xml = Files.readAllBytes(path);
		}
		return MspdiProjectBoundary.parseSecureDocument(xml);
	}

	private static Element taskElement(Document document) {
		var tasks = document.getElementsByTagNameNS(MSPDI, "Task");
		for (int i = 0; i < tasks.getLength(); i++) {
			Element record = (Element) tasks.item(i);
			if (LABEL.equals(field(record, "Name"))) return record;
		}
		throw new AssertionError("Missing declared milestone: " + LABEL);
	}

	private static Element assignmentElement(Document xml) {
		var assignments = xml.getElementsByTagNameNS(MSPDI, "Assignment");
		assertEquals(1, assignments.getLength());
		return (Element) assignments.item(0);
	}

	private static void putOrOmit(Element parent, String name, String value) {
		Element element = null;
		for (var child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (child instanceof Element e && MspdiProjectBoundary.isNamedElement(e, name, MSPDI)) {
				element = e;
				break;
			}
		}
		if ("omit".equals(value)) {
			if (element != null) parent.removeChild(element);
		} else {
			if (element == null) {
				element = parent.getOwnerDocument().createElementNS(MSPDI, name);
				parent.appendChild(element);
			}
			element.setTextContent(value);
		}
	}

	private Path writeXml(Document document) throws Exception {
		Path path = temp.resolve("input.xml");
		TransformerFactory.newInstance().newTransformer().transform(new DOMSource(document), new StreamResult(path.toFile()));
		return path;
	}

	private static String field(Element parent, String name) {
		return MspdiProjectBoundary.childText(parent, name, MSPDI);
	}

	private static NormalTask task(Project project) {
		return project.getTaskList().stream().filter(task -> LABEL.equals(task.getName()))
			.map(NormalTask.class::cast).findFirst().orElseThrow();
	}
}
