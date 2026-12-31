/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.mpx.converter;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

import com.microproject.exchange.MicrosoftImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ReversibleModelChange;

/**
 * Baseline TimephasedData rows stated under a Task or a Resource stay on their owner through native saves.
 * https://learn.microsoft.com/en-us/office-project/xml-data-interchange/type-element-multiple-parents?view=project-client-2016
 */
class MspdiOwnerBaselineRowTest {
	private static final String START = "2026-10-12T08:00:00";
	private static final String FINISH = "2026-10-12T17:00:00";
	private static final int[] TASK_TYPES = { 9, 10, 18, 19, 72, 73 };
	private static final int[] RESOURCE_TYPES = { 7, 8, 20, 21, 74, 75 };

	@Test
	void taskAndResourceRowsSurviveMpoSaveAndReloadOnTheirOwner() throws Exception {
		Project imported = importMspdi(xml(rows(TASK_TYPES), rows(RESOURCE_TYPES), ""));
		Project reopened = reload(imported);
		byte[] exported = export(reopened);
		assertEquals(expected("Task", TASK_TYPES, "Resource", RESOURCE_TYPES), ownerRows(exported));
		assertEquals(List.of(), assignmentBaselineRows(exported));
		assertNull(task(reopened).getSnapshot(Integer.valueOf(1)), "no baseline is made up from the rows");
		assertEquals(expected("Task", TASK_TYPES, "Resource", RESOURCE_TYPES), ownerRows(export(imported)),
			"XML export of the imported project");
	}

	@Test
	void assignmentBaselineRowsAreNotCountedTwice() throws Exception {
		String assignmentRow = row("16", START, FINISH, "2", "PT1H0M0S");
		Project reopened = reload(importMspdi(xml(rows(TASK_TYPES), rows(RESOURCE_TYPES), assignmentRow)));
		byte[] exported = export(reopened);
		assertEquals(expected("Task", TASK_TYPES, "Resource", RESOURCE_TYPES), ownerRows(exported));
		assertEquals(List.of("16=PT1H0M0S"), assignmentBaselineRows(exported));
	}

	@Test
	void savingAndClearingABaselineDropsOnlyItsRowsAndUndoRestoresThem() throws Exception {
		Integer slot = Integer.valueOf(1);
		for (boolean entireProject : new boolean[] { true, false }) {
			for (boolean clear : new boolean[] { true, false }) {
				Project project = importMspdi(xml(rows(TASK_TYPES), rows(RESOURCE_TYPES), ""));
				assertTrue(project.hasBaselineData(1, true, null));
				int[] otherTasks = { 9, 10, 72, 73 };
				int[] otherResources = { 7, 8, 74, 75 };
				List<NormalTask> selection = List.of(task(project));
				ReversibleModelChange change = clear
					? project.clearSnapshot(slot, entireProject, selection)
					: project.saveCurrentToSnapshot(slot, entireProject, selection);
				assertTrue(change.hasChanged());
				assertEquals(expected("Task", otherTasks, "Resource", otherResources), ownerRows(export(project)));
				change.undo();
				assertEquals(expected("Task", TASK_TYPES, "Resource", RESOURCE_TYPES), ownerRows(export(project)));
				change.redo();
				assertEquals(expected("Task", otherTasks, "Resource", otherResources), ownerRows(export(project)));
			}
		}
	}

	@Test
	void aTaskCopyKeepsItsRows() throws Exception {
		NormalTask task = task(importMspdi(xml(rows(TASK_TYPES), "", "")));
		assertEquals(TASK_TYPES.length, task.getImportedBaselinePeriods().size());
		assertEquals(task.getImportedBaselinePeriods(),
			((NormalTask) task.clone()).getImportedBaselinePeriods());
		assertFalse(task.getImportedBaselinePeriods().isEmpty());
	}

	@Test
	void theStatedValuesAreKeptExactly() throws Exception {
		NormalTask task = task(importMspdi(xml(row("19", START, FINISH, null, "725.5"), "", "")));
		var period = task.getImportedBaselinePeriods().getFirst();
		assertEquals(0, new BigDecimal("7.255").compareTo(period.value()));
		assertNull(period.unit());
		assertTrue(period.cost());
		assertEquals(1, period.slot());
	}

	/** A milestone with a fixed cost has a row that starts and finishes together. */
	@Test
	void rowsAtOneInstantAreKept() throws Exception {
		Project reopened = reload(importMspdi(xml(row("10", START, START, "2", "725"),
			row("7", START, START, "2", "PT0H0M0S"), "")));
		assertEquals(List.of(new Row("Resource", 7, START, START, "2", "PT0H0M0S"),
			new Row("Task", 10, START, START, "2", "725")), ownerRows(export(reopened)));
	}

	@Test
	void rowsOfAnotherOwnerKindAreNotMoved() throws Exception {
		Project project = importMspdi(xml(rows(RESOURCE_TYPES), rows(TASK_TYPES), ""));
		assertEquals(List.of(), task(project).getImportedBaselinePeriods());
		assertEquals(List.of(), resource(project).getImportedBaselinePeriods());
		assertEquals(List.of(lost("Assignment baseline task, Baseline test resource")),
			warnings(xml(rows(RESOURCE_TYPES), rows(TASK_TYPES), "")));
	}

	/** The model has no project summary task, so its rows cannot be kept; the user is told. */
	@Test
	void projectSummaryRowsAreReported() throws Exception {
		String summary = "<Tasks><Task><UID>0</UID><ID>0</ID><Name>Whole project</Name><OutlineNumber>0</OutlineNumber><OutlineLevel>0</OutlineLevel>%s</Task>";
		String kept = xml(rows(TASK_TYPES), rows(RESOURCE_TYPES), "");
		assertEquals(List.of(lost("Whole project")), warnings(kept.replace("<Tasks>",
			summary.formatted(row("18", START, FINISH, "2", "PT1H0M0S")))));
		assertEquals(List.of(), warnings(kept.replace("<Tasks>",
			summary.formatted(row("18", START, FINISH, "2", "PT0H0M0S")))));
	}

	private static String lost(String names) {
		return java.text.MessageFormat.format(
			com.microproject.i18n.Messages.getString("Message.baselinePeriodsNotImported"), names);
	}

	private static List<String> warnings(String xml) throws Exception {
		var importer = new com.microproject.exchange.mpx.MspImporter();
		importer.importProject(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "xml",
			(progress, label) -> {});
		return importer.getImportWarnings();
	}

	@Test
	void invalidRowsAreRefusedAndFilesStayUnchanged(@TempDir Path directory) throws Exception {
		List<String> invalid = List.of(
			row("18", null, FINISH, "2", "PT1H0M0S"),
			row("18", FINISH, START, "2", "PT1H0M0S"),
			row("18", START, FINISH, "4", "PT1H0M0S"),
			row("18", START, FINISH, "2", "-PT1H0M0S"),
			row("18", START, FINISH, "2", "many"),
			row("19", START, FINISH, "2", "-1"));
		Path source = directory.resolve("source.xml");
		Path target = directory.resolve("target.mpo");
		byte[] saved = "existing".getBytes(StandardCharsets.UTF_8);
		Files.write(target, saved);
		for (String bad : invalid) {
			for (String xml : List.of(xml(bad, "", ""), xml("", bad.replace("<Type>1", "<Type>2"), ""))) {
				if (xml.contains("<Type>28") || xml.contains("<Type>29")) continue;
				byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
				Files.write(source, bytes);
				assertThrows(Exception.class, () -> {
					Project project = importMspdi(Files.readString(source));
					try (var output = Files.newOutputStream(target)) {
						new MpoFileImporter().saveProject(project, output);
					}
				}, bad);
				assertArrayEquals(bytes, Files.readAllBytes(source), bad);
				assertArrayEquals(saved, Files.readAllBytes(target), bad);
			}
		}
		for (String bad : List.of(row("20", FINISH, START, "2", "PT1H0M0S"), row("21", START, FINISH, "2", "-1")))
			assertThrows(Exception.class, () -> importMspdi(xml("", bad, "")), bad);
	}

	private record Row(String owner, int type, String start, String finish, String unit, String value) { }

	private static String row(String type, String start, String finish, String unit, String value) {
		return "<TimephasedData><Type>" + type + "</Type><UID>1</UID>"
			+ (start == null ? "" : "<Start>" + start + "</Start>")
			+ (finish == null ? "" : "<Finish>" + finish + "</Finish>")
			+ (unit == null ? "" : "<Unit>" + unit + "</Unit>")
			+ "<Value>" + value + "</Value></TimephasedData>";
	}

	private static boolean isCost(int type) {
		return type == 8 || type == 10 || type == 19 || type == 21 || type == 73 || type == 75;
	}

	private static String rows(int[] types) {
		StringBuilder result = new StringBuilder();
		for (int type : types)
			result.append(row(Integer.toString(type), START, FINISH, "2", isCost(type) ? "725" : "PT1H0M0S"));
		return result.toString();
	}

	private static List<Row> expected(String task, int[] taskTypes, String resource, int[] resourceTypes) {
		List<Row> result = new ArrayList<>();
		for (int type : taskTypes)
			result.add(new Row(task, type, START, FINISH, "2", isCost(type) ? "725" : "PT1H0M0S"));
		for (int type : resourceTypes)
			result.add(new Row(resource, type, START, FINISH, "2", isCost(type) ? "725" : "PT1H0M0S"));
		return sorted(result);
	}

	private static List<Row> sorted(List<Row> rows) {
		rows.sort(Comparator.comparing(Row::owner).thenComparingInt(Row::type));
		return rows;
	}

	private static String xml(String taskContent, String resourceContent, String assignmentContent) throws Exception {
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "Assignment Baseline Scalars.xml");
		if (!Files.isRegularFile(fixture)) fixture = Path.of("testdata", "Assignment Baseline Scalars.xml");
		String xml = Files.readString(fixture).replaceAll("(?s)<Baseline>.*?</Baseline>", "");
		return xml.replace("</Task>", taskContent + "</Task>")
			.replace("</Resource>", resourceContent + "</Resource>")
			.replace("</Assignment>", assignmentContent + "</Assignment>");
	}

	private static Project importMspdi(String xml) throws Exception {
		return new com.microproject.exchange.mpx.MspImporter().importProject(
			new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "xml", (progress, label) -> {});
	}

	private static Project reload(Project project) throws Exception {
		ByteArrayOutputStream mpo = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, mpo));
		return new MpoFileImporter().loadProject(new ByteArrayInputStream(mpo.toByteArray()));
	}

	private static byte[] export(Project project) throws Exception {
		ByteArrayOutputStream exported = new ByteArrayOutputStream();
		assertTrue(new MicrosoftImporter().saveProject(project, exported));
		return exported.toByteArray();
	}

	private static NormalTask task(Project project) {
		return (NormalTask) project.getTaskList().stream()
			.filter(candidate -> "Assignment baseline task".equals(candidate.getName())).findFirst().orElseThrow();
	}

	private static ResourceImpl resource(Project project) {
		return (ResourceImpl) ResourcePool.findResourceByName("Baseline test resource", project.getResourcePool());
	}

	private static org.w3c.dom.Document parse(byte[] xml) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
	}

	private static List<Row> ownerRows(byte[] xml) throws Exception {
		var document = parse(xml);
		List<Row> result = new ArrayList<>();
		for (String owner : new String[] { "Task", "Resource" }) {
			var rows = document.getElementsByTagNameNS("*", "TimephasedData");
			for (int index = 0; index < rows.getLength(); index++) {
				Element row = (Element) rows.item(index);
				Element parent = (Element) row.getParentNode();
				if (!owner.equals(parent.getLocalName())) continue;
				assertEquals(text(parent, "UID"), text(row, "UID"), owner + " row identity");
				String value = text(row, "Value");
				if (!value.startsWith("P")) value = new BigDecimal(value).stripTrailingZeros().toPlainString();
				result.add(new Row(owner, Integer.parseInt(text(row, "Type")), text(row, "Start"),
					text(row, "Finish"), text(row, "Unit"), value));
			}
		}
		return sorted(result);
	}

	private static List<String> assignmentBaselineRows(byte[] xml) throws Exception {
		var rows = parse(xml).getElementsByTagNameNS("*", "TimephasedData");
		List<String> result = new ArrayList<>();
		for (int index = 0; index < rows.getLength(); index++) {
			Element row = (Element) rows.item(index);
			Element parent = (Element) row.getParentNode();
			if ("Baseline".equals(parent.getLocalName())
					&& "Assignment".equals(parent.getParentNode().getLocalName()))
				result.add(text(row, "Type") + "=" + text(row, "Value"));
		}
		return result;
	}

	private static String text(Element parent, String name) {
		for (var child = parent.getFirstChild(); child != null; child = child.getNextSibling())
			if (name.equals(child.getLocalName())) return child.getTextContent();
		return null;
	}
}
