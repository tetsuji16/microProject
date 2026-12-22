/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;

import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.EnterpriseResource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.undo.DataFactoryUndoController;

class MspdiUnassignedWorkTest {
	private static final long HOUR = 3_600_000L;
	private static final long DURATION = 24L * HOUR;
	private static final long MONDAY = Instant.parse("2026-06-08T08:00:00Z").toEpochMilli();
	private static final String TASK = "Three-day example";
	private static final String MSPDI = "http://schemas.microsoft.com/project";

	@Test
	void workFieldEditsRealManualZeroWorkWithoutMovingItsSchedule(
			@org.junit.jupiter.api.io.TempDir java.nio.file.Path temp) throws Exception {
		var source = java.nio.file.Path.of("testdata/mpxj/project2019/task-links-project2019-mpp14.mpp");
		Project project = new MspImporter().importProject(source.toAbsolutePath().toString(), (v, label) -> {});
		NormalTask task = (NormalTask) project.findByUniqueId(1);
		NormalTask sibling = (NormalTask) project.findByUniqueId(2);
		long start = task.getStart();
		long finish = task.getEnd();
		long siblingWork = sibling.getWork(null);
		long siblingStart = sibling.getStart();
		var assignment = (Assignment) task.getAssignments().getFirst();
		assertTrue(task.isManuallyScheduled());
		assertTrue(assignment.isDefault());
		assertEquals(0L, task.getWork(null));
		assertEquals(0D, assignment.getUnits());
		assertEquals(8L * HOUR, task.getDurationMillis());

		var field = com.microproject.configuration.Configuration.getFieldFromId("Field.work");
		var context = new com.microproject.field.FieldContext();
		context.setTaskSheetUpdate(true);
		var model = project.getTaskModel();
		model.setFieldValue(field, model.search(task), this, "0h", context, com.microproject.node.model.NodeModel.NORMAL);
		assertEquals(0L, task.getWork(null));
		assertEquals(finish, assignment.getEnd(), "entering zero must not collapse the original work window");
		model.setFieldValue(field, model.search(task), this, "16h", context, com.microproject.node.model.NodeModel.NORMAL);
		assertEquals("16 hours", field.getText(task, new com.microproject.field.FieldContext()), "displayed Work after the edit");

		assertEquals(16L * HOUR, task.getWork(null));
		assertEquals(16L * HOUR, task.getRemainingWork());
		assertEquals(16L * HOUR, assignment.getWork(null));
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
		assertEquals(start, assignment.getStart());
		assertEquals(finish, assignment.getEnd());
		assertEquals(8L * HOUR, task.getDurationMillis());
		assertEquals(siblingWork, sibling.getWork(null));
		assertEquals(siblingStart, sibling.getStart());
		assertFalse(task.hasRealAssignments());
		// Work is measured in whole milliseconds. Re-entering the same scalar
		// must not rewrite a rate that already produces that scalar.
		double storedRate = Math.nextUp(assignment.getUnits());
		assignment.forceUnits(storedRate);
		assertEquals(16L * HOUR, assignment.getRemainingWork(null));
		field.setText(task, "16h", context);
		assertEquals(storedRate, assignment.getUnits());
		assertEquals(finish, assignment.getEnd());
		project.getUndoController().undo();
		assertEquals(0L, task.getWork(null));
		assertEquals(finish, task.getEnd());
		project.getUndoController().redo();
		assertEquals(16L * HOUR, task.getWork(null));
		assertEquals(finish, task.getEnd());


		long exact = 65L * 60_000L;
		model.setFieldValue(field, model.search(task), this, "65m", context, com.microproject.node.model.NodeModel.NORMAL);
		assertEquals(exact, task.getWork(null));
		assertEquals(exact, task.getRemainingWork());
		assertEquals(exact, assignment.getWork(null));
		assertEquals(exact, assignment.getRemainingWork(null));
		assertEquals(0L, task.getActualWork(null));
		assertEquals(start, assignment.getStart());
		assertEquals(finish, assignment.getEnd());
		project.getUndoController().undo();
		assertEquals(16L * HOUR, task.getWork(null));
		project.getUndoController().redo();
		assertEquals(exact, task.getWork(null));

		var nativeFile = temp.resolve("manual-work.mpo");
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(nativeFile.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setFileName(nativeFile.toString());
		reader.setProjectFactory(ProjectFactory.getInstance());
		try (var input = java.nio.file.Files.newInputStream(nativeFile)) {
			NormalTask reopened = (NormalTask) reader.loadProject(input).findByUniqueId(1);
			assertTrue(reopened.isManuallyScheduled());
			assertFalse(reopened.hasRealAssignments());
			assertEquals(start, reopened.getStart());
			assertEquals(finish, reopened.getEnd());
			assertEquals(exact, reopened.getWork(null));
			assertEquals(exact, reopened.getRemainingWork());
			var reopenedAssignment = (Assignment) reopened.getAssignments().getFirst();
			assertEquals(exact, reopenedAssignment.getRemainingWork(null));
			assertEquals(start, reopenedAssignment.getStart());
			assertEquals(finish, reopenedAssignment.getEnd());
		}
		String[] edits = {"0.5m", "1m", "16", "1.001h", "1.0001h", "0h"};
		long[] amounts = {30_000L, 60_000L, 16 * HOUR, 3_603_600L, 3_600_360L, 0L};
		for (int i = 0; i < edits.length; i++) {
			model.setFieldValue(field, model.search(task), this, edits[i], context, com.microproject.node.model.NodeModel.NORMAL);
			assertEquals(amounts[i], task.getRemainingWork(), edits[i]);
			assertEquals(finish, assignment.getEnd(), edits[i]);
			var snapshot = new ByteArrayOutputStream();
			assertTrue(new MpoFileImporter().saveProject(project, snapshot), edits[i]);
			NormalTask restored = (NormalTask) new MpoFileImporter()
				.loadProject(new ByteArrayInputStream(snapshot.toByteArray())).findByUniqueId(1);
			assertEquals(amounts[i], restored.getWork(null), edits[i]);
			assertEquals(amounts[i], restored.getRemainingWork(), edits[i]);
			assertEquals(amounts[i], ((Assignment) restored.getAssignments().getFirst()).getRemainingWork(null), edits[i]);
			assertEquals(start, restored.getStart(), edits[i]);
			assertEquals(finish, restored.getEnd(), edits[i]);
		}
	}

	@Test
	void awkwardWorkAndZeroPreserveAMultidayManualWindow() throws Exception {
		Project project = project(false);
		NormalTask task = task(project);
		task.setManuallyScheduled(true);
		var assignment = (Assignment) task.getAssignments().getFirst();
		long start = task.getStart();
		long finish = task.getEnd();
		assertEquals(DURATION, assignment.getDurationMillis());
		assertTrue(finish - start > 48L * HOUR, "fixture spans multiple working days");

		var field = com.microproject.configuration.Configuration.getFieldFromId("Field.work");
		var context = new com.microproject.field.FieldContext();
		context.setTaskSheetUpdate(true);
		var model = project.getTaskModel();
		for (int minutes : new int[] {13, 65, 0}) {
			model.setFieldValue(field, model.search(task), this, minutes + "m", context, com.microproject.node.model.NodeModel.NORMAL);
			assertEquals(minutes * 60_000L, task.getWork(null));
			assertEquals(minutes * 60_000L, assignment.getRemainingWork(null));
			assertEquals(start, task.getStart());
			assertEquals(finish, task.getEnd());
			assertEquals(start, assignment.getStart());
			assertEquals(finish, assignment.getEnd());
			assertEquals(DURATION, task.getDurationMillis());
			assertFalse(task.hasRealAssignments());
		}
	}

	@Test
	void exportedUnassignedWorkSurvivesReloadAndFurtherDurationEdit() throws Exception {
		Project original = project(false);
		NormalTask before = task(original);
		assertUnassigned(before, 24L);
		byte[] xml = export(original);
		Document document = MspdiProjectBoundary.parseSecureDocument(xml);
		assertEquals("PT24H0M0S", field(taskElement(document), "Work").getTextContent());
		Element placeholder = assignmentElement(document);
		assertEquals(String.valueOf(EnterpriseResource.UNASSIGNED_ID), field(placeholder, "ResourceUID").getTextContent());
		assertEquals("PT24H0M0S", field(placeholder, "Work").getTextContent());

		MicrosoftImporter importer = new MicrosoftImporter();
		importer.setFileName("three-day.xml");
		importer.setProjectFactory(ProjectFactory.getInstance());
		Project reloaded = importer.loadProject(new ByteArrayInputStream(xml));
		NormalTask after = task(reloaded);
		assertUnassigned(after, 24L);
		assertEquals(before.getStart(), after.getStart());
		assertEquals(before.getEnd(), after.getEnd());
		NormalTask resaved = task(importXml(export(reloaded)));
		assertUnassigned(resaved, 24L);
		before.setDuration(32L * HOUR);
		after.setDuration(32L * HOUR);
		assertEquals(before.getWork(null), after.getWork(null), "same edit on created and reloaded tasks");
		assertEquals(before.getRemainingWork(), after.getRemainingWork());
		assertEquals(before.getEnd(), after.getEnd());
	}

	@ParameterizedTest
	@CsvSource({
		"PT19H0M0S, PT24H0M0S, 19", // explicit Task Work takes precedence
		"PT0H0M0S, PT24H0M0S, 0", // a written zero isn't a missing field
		"PT19H0M0S, no-row, 19", // an unassigned task need not have a placeholder row
		"omit, PT24H0M0S, 24", // fall back to the default-assignment Work if declared
		"omit, PT0H0M0S, 0",
		"omit, omit, 8", // neither field is declared: retain the legacy fallback
		"omit, no-row, 8",
		"-PT1H0M0S, omit, 8" // invalid negative Work does not turn into 24 implicit hours
	})
	void scalarWorkIsUsedOnlyWhenPresent(String taskWork, String assignmentWork, long expectedHours) throws Exception {
		Document document = MspdiProjectBoundary.parseSecureDocument(export(project(false)));
		setOrOmit(taskElement(document), "Work", taskWork);
		Element placeholder = assignmentElement(document);
		if ("no-row".equals(assignmentWork)) placeholder.getParentNode().removeChild(placeholder);
		else setOrOmit(placeholder, "Work", assignmentWork);
		assertUnassigned(task(importXml(bytes(document))), expectedHours);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void sourceHierarchyDoesNotWriteSummaryWorkIntoItsImplicitAssignment(boolean keepSummaryFlag) throws Exception {
		Project original = project(false);
		var parentNode = original.createLocalTaskNode(null);
		NormalTask parent = (NormalTask) parentNode.getImpl();
		parent.setName("Summary control");
		NormalTask child = (NormalTask) original.createLocalTaskNode(parentNode).getImpl();
		child.setName("Child control");
		child.setDuration(16L * HOUR);
		original.recalculate();

		Document document = MspdiProjectBoundary.parseSecureDocument(export(original));
		Element summary = taskElement(document, "Summary control");
		if (!keepSummaryFlag) setOrOmit(summary, "Summary", "omit");
		setOrOmit(summary, "Work", "omit");
		NormalTask control = task(importXml(bytes(document)), "Summary control");
		assertTrue(control.isWbsParent(), "fixture contains a real WBS parent even without the Summary flag");
		Element declaredWork = document.createElementNS(MSPDI, "Work");
		declaredWork.setTextContent("PT91H0M0S");
		Element durationFormat = field(summary, "DurationFormat");
		summary.insertBefore(declaredWork, durationFormat.getNextSibling());
		Project reloaded = importXml(bytes(document));
		NormalTask restored = task(reloaded, "Summary control");
		assertEquals(task(reloaded, "Child control").getWork(null), restored.getWork(null));
		assertEquals(explicitAssignmentWork(control), explicitAssignmentWork(restored),
			"summary Work must not mutate its unused constructor assignment");
	}

	private static java.util.List<Long> explicitAssignmentWork(NormalTask task) {
		return task.getAssignments().stream().map(Assignment.class::cast).map(a -> a.getWork(null)).toList();
	}

	@ParameterizedTest
	@ValueSource(doubles = {0.5, 1.0})
	void recordedActualAndRemainingWorkSurviveWithoutChangingSchedule(double progress) throws Exception {
		Project original = project(false);
		NormalTask before = task(original);
		before.setPercentComplete(progress);
		original.recalculate();
		byte[] xml = export(original);
		Element saved = taskElement(MspdiProjectBoundary.parseSecureDocument(xml));
		long actual = Math.round(progress * DURATION);
		assertEquals("PT" + (actual / HOUR) + "H0M0S", field(saved, "ActualWork").getTextContent());

		Project restored = importXml(xml);
		for (NormalTask after : java.util.List.of(task(restored), task(importXml(export(restored))))) {
			assertFalse(after.hasRealAssignments());
			assertEquals(before.getStart(), after.getStart());
			assertEquals(before.getEnd(), after.getEnd());
			assertEquals(before.getStop(), after.getStop());
			assertEquals(DURATION, after.getWork(null));
			assertEquals(actual, after.getActualWork(null));
			assertEquals(DURATION - actual, after.getRemainingWork());
			assertEquals(progress, after.getPercentComplete(), 1e-9);
		}
	}

	@Test
	void incompatibleWorkProgressDoesNotInventAnEarlierStop() throws Exception {
		Project original = project(false);
		NormalTask before = task(original);
		before.setPercentComplete(0.5D);
		original.recalculate();
		Document input = MspdiProjectBoundary.parseSecureDocument(export(original));
		Element saved = taskElement(input);
		setOrOmit(saved, "ActualWork", "PT6H0M0S");
		setOrOmit(saved, "RemainingWork", "PT18H0M0S");
		setOrOmit(saved, "PercentWorkComplete", "25");
		// The declared 50%-duration Stop cannot represent 25% of Work on a
		// flat default assignment. Do not synthesize a different completion date.
		NormalTask after = task(importXml(bytes(input)));
		assertEquals(DURATION, after.getWork(null));
		assertEquals(before.getStart(), after.getStart());
		assertEquals(before.getEnd(), after.getEnd());
		assertEquals(0.5D, after.getPercentComplete(), 1e-9);
		assertEquals(0L, after.getStop());
	}

	@Test
	void explicitZeroWorkSurvivesNoOpMspdiResaveWithoutChangingEmbeddedMpoXml() throws Exception {
		Document input = MspdiProjectBoundary.parseSecureDocument(export(project(false)));
		setOrOmit(taskElement(input), "Work", "PT0H0M0S");
		Project restored = importXml(bytes(input));
		assertUnassigned(task(restored), 0L);

		byte[] secondExport = export(restored);
		Element saved = taskElement(MspdiProjectBoundary.parseSecureDocument(secondExport));
		assertEquals("PT0H0M0S", field(saved, "Work").getTextContent());
		assertUnassigned(task(importXml(secondExport)), 0L);

		Element nativeXml = taskElement(MspdiProjectBoundary.parseSecureDocument(MpoSidecarJson.serializeProjectXml(restored)));
		assertNull(MspdiProjectBoundary.childText(nativeXml, "Work", MSPDI),
			"the embedded snapshot still delegates unassigned Work to the native sidecar");
	}

	@Test
	void explicitTaskWorkDoesNotOverwriteARealAssignment() throws Exception {
		Document document = MspdiProjectBoundary.parseSecureDocument(export(project(true)));
		setOrOmit(taskElement(document), "Work", "PT91H0M0S");
		NormalTask restored = task(importXml(bytes(document)));
		assertTrue(restored.hasRealAssignments());
		assertEquals(1, restored.getAssignments().size());
		Assignment real = (Assignment) restored.getAssignments().iterator().next();
		assertFalse(real.isDefault());
		assertEquals(DURATION, real.getWork(null));
		assertEquals(DURATION, restored.getWork(null));
	}

	private static void assertUnassigned(NormalTask task, long expectedHours) {
		assertFalse(task.hasRealAssignments());
		assertEquals(1, task.getAssignments().size());
		Assignment implicit = (Assignment) task.getAssignments().iterator().next();
		assertTrue(implicit.isDefault());
		assertEquals(DURATION, task.getDurationMillis());
		assertEquals(DURATION, implicit.getDurationMillis());
		assertEquals(expectedHours * HOUR, task.getWork(null), "task Work");
		assertEquals(expectedHours * HOUR, implicit.getWork(null), "default assignment Work");
		assertEquals(0L, task.getActualWork(null));
		assertEquals(expectedHours * HOUR, task.getRemainingWork());
	}

	private static Project project(boolean staffed) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("unassigned-work", undo), undo);
		project.initialize(false, false);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(TASK);
		task.setDuration(DURATION);
		if (staffed) {
			var resource = project.getResourcePool().newResourceInstance();
			resource.setName("Worker");
			Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, project);
			assignment.setWork(DURATION, null);
		}
		project.recalculate();
		return project;
	}

	private static NormalTask task(Project project) {
		return task(project, TASK);
	}

	private static NormalTask task(Project project, String name) {
		return project.getTaskList().stream().filter(task -> name.equals(task.getName()))
			.map(NormalTask.class::cast).findFirst().orElseThrow();
	}

	private static byte[] export(Project project) throws Exception {
		ByteArrayOutputStream xml = new ByteArrayOutputStream();
		new MSPDISerializer().saveProjectOrThrow(project, xml);
		return xml.toByteArray();
	}

	private static Project importXml(byte[] xml) throws Exception {
		return new MspImporter().importProject(new ByteArrayInputStream(xml), "xml", (progress, label) -> {});
	}

	private static Element taskElement(Document document) {
		return taskElement(document, TASK);
	}

	private static Element taskElement(Document document, String name) {
		var tasks = document.getElementsByTagNameNS(MSPDI, "Task");
		for (int index = 0; index < tasks.getLength(); index++) {
			Element element = (Element) tasks.item(index);
			if (name.equals(MspdiProjectBoundary.childText(element, "Name", MSPDI))) return element;
		}
		throw new AssertionError("No exported fixture task");
	}

	private static Element assignmentElement(Document document) {
		var assignments = document.getElementsByTagNameNS(MSPDI, "Assignment");
		assertEquals(1, assignments.getLength());
		return (Element) assignments.item(0);
	}

	private static Element field(Element parent, String name) {
		for (var child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (child instanceof Element element && MspdiProjectBoundary.isNamedElement(element, name, MSPDI)) return element;
		}
		throw new AssertionError("No exported " + name + " in " + parent.getLocalName());
	}

	private static void setOrOmit(Element parent, String name, String value) {
		Element element = field(parent, name);
		if ("omit".equals(value)) parent.removeChild(element);
		else element.setTextContent(value);
	}

	private static byte[] bytes(Document document) throws Exception {
		ByteArrayOutputStream xml = new ByteArrayOutputStream();
		TransformerFactory.newInstance().newTransformer().transform(new DOMSource(document), new StreamResult(xml));
		return xml.toByteArray();
	}
}
