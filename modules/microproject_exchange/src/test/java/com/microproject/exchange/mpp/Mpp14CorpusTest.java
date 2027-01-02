/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.ProjectFile;
import org.mpxj.TimeUnit;
import org.mpxj.mpp.MPPReader;
import org.w3c.dom.Element;

import com.microproject.exchange.mpx.MspImporter;

class Mpp14CorpusTest {
	@org.junit.jupiter.api.Test
	void preservesDocumentPropertiesAndCurrency(@TempDir Path dir) throws Exception {
		Path source = Path.of("testdata/mpxj/project2019/project-properties-project2019-mpp14.mpp");
		var input = new MPPReader().read(source.toFile()).getProjectProperties();
		var model = new MspImporter().importProject(source.toAbsolutePath().toString(), (v, label) -> {});
		model.setManager("変更後");
		Path target = dir.resolve("properties.mpp");
		new Mpp14Writer().write(Mpp14Export.snapshot(model), target.toFile());
		var output = new MPPReader().read(target.toFile()).getProjectProperties();
		assertEquals("変更後", output.getManager());
		org.junit.jupiter.api.Assertions.assertAll(
			() -> assertEquals(input.getProjectTitle(), output.getProjectTitle(), "title"),
			() -> assertEquals(input.getWork(), output.getWork(), "empty project work"),
			() -> assertEquals(input.getAuthor(), output.getAuthor(), "Author"),
			() -> assertEquals(input.getSubject(), output.getSubject(), "Subject"),
			() -> assertEquals(input.getCompany(), output.getCompany(), "Company"),
			() -> assertEquals(input.getKeywords(), output.getKeywords(), "Keywords"),
			() -> assertEquals(input.getCategory(), output.getCategory(), "Category"),
			() -> assertEquals(input.getTemplate(), output.getTemplate(), "Template"),
			() -> assertEquals(input.getPresentationFormat(), output.getPresentationFormat(), "PresentationFormat"),
			() -> assertEquals(input.getLanguage(), output.getLanguage(), "Language"),
			() -> assertEquals(input.getContentType(), output.getContentType(), "ContentType"),
			() -> assertEquals(input.getContentStatus(), output.getContentStatus(), "ContentStatus"),
			() -> assertEquals(input.getDocumentVersion(), output.getDocumentVersion(), "DocumentVersion"),
			() -> assertEquals(input.getCurrencyCode(), output.getCurrencyCode(), "CurrencyCode"),
			() -> assertEquals(input.getCurrencySymbol(), output.getCurrencySymbol(), "CurrencySymbol"),
			() -> assertEquals(input.getCurrencyDigits(), output.getCurrencyDigits(), "CurrencyDigits"),
			() -> assertEquals(input.getGUID(), output.getGUID(), "GUID"),
			() -> assertEquals(input.getSplitInProgressTasks(), output.getSplitInProgressTasks(), "SplitInProgressTasks"),
			() -> assertEquals(input.getHonorConstraints(), output.getHonorConstraints(), "HonorConstraints"));
	}

	@TestFactory
	List<DynamicTest> editAndReopenProject2019Corpus(@TempDir Path dir) throws Exception {
		try (var files = Files.list(Path.of("testdata/mpxj/project2019"))) {
			var fixtures = files.filter(path -> path.toString().endsWith(".mpp")).sorted().toList();
			assertEquals(21, fixtures.size());
			return fixtures.stream().map(path -> DynamicTest.dynamicTest(path.getFileName().toString(),
				() -> roundTrip(path, dir.resolve(path.getFileName())))).toList();
		}
	}

	private void roundTrip(Path path, Path output) throws Exception {
		var before = new MPPReader().read(path.toFile());
		var model = new MspImporter().importProject(path.toAbsolutePath().toString(), (v, l) -> {});
		var edited = before.getTasks().stream().filter(t -> t.getUniqueID() > 0 && t.getName() != null).findFirst().orElse(null);
		if (edited != null) {
			model.findByUniqueId(edited.getUniqueID()).setName("変更済み " + edited.getName());
		}

		new Mpp14Writer().write(Mpp14Export.snapshot(model), output.toFile());
		var after = new MPPReader().read(output.toFile());
		assertTrue(after.getIgnoredErrors().isEmpty());
		compareCompanionXml(path, after);
		assertEquals(before.getProjectProperties().getStartDate(), after.getProjectProperties().getStartDate(), "project start");
		assertEquals(before.getProjectProperties().getFiscalYearStartMonth(), after.getProjectProperties().getFiscalYearStartMonth());
		var originalSummary = before.getTaskByUniqueID(0);
		var summary = after.getTaskByUniqueID(0);
		assertNotNull(summary, "project summary");
		org.junit.jupiter.api.Assertions.assertAll("project summary",
			() -> assertEquals(originalSummary.getActualStart(), summary.getActualStart(), "ActualStart"),
			() -> assertEquals(originalSummary.getStart(), summary.getStart(), "Start"),
			() -> assertEquals(originalSummary.getFinish(), summary.getFinish(), "Finish"),
			() -> assertEquals(originalSummary.getWork(), summary.getWork(), "Work"),
			() -> assertEquals(originalSummary.getActualWork(), summary.getActualWork(), "ActualWork"),
			() -> assertEquals(originalSummary.getRemainingWork(), summary.getRemainingWork(), "RemainingWork"),
			() -> assertEquals(originalSummary.getDuration(), summary.getDuration(), "Duration"),
			() -> assertEquals(originalSummary.getPercentageComplete(), summary.getPercentageComplete(), "PercentageComplete"),
			() -> assertEquals(originalSummary.getCost(), summary.getCost(), "Cost"),
			() -> assertEquals(originalSummary.getActualCost(), summary.getActualCost(), "ActualCost"));
		assertEquals(before.getTasks().stream().filter(t -> t.getUniqueID() > 0 && !t.getNull()).count(),
			after.getTasks().stream().filter(t -> t.getUniqueID() > 0 && !t.getNull()).count(), () -> before.getTasks() + " -> " + after.getTasks());
		for (var task : before.getTasks()) {
			if (task.getUniqueID() <= 0 || task.getNull()) continue;
			var other = after.getTaskByUniqueID(task.getUniqueID());
			assertNotNull(other, "task " + task.getUniqueID());
			assertEquals(task == edited ? "変更済み " + task.getName() : task.getName(), other.getName());
			assertEquals(task.getStart(), other.getStart(), "start " + task.getUniqueID());
			assertEquals(task.getFinish(), other.getFinish(), "finish " + task.getUniqueID());
			assertEquals(task.getStartText(), other.getStartText(), "start text " + task.getUniqueID());
			assertEquals(task.getFinishText(), other.getFinishText(), "finish text " + task.getUniqueID());
			assertEquals(task.getDurationText(), other.getDurationText(), "duration text " + task.getUniqueID());
			for (int i = 1; i <= 30; i++) {
				assertEquals(task.getText(i), other.getText(i), "text " + i);
				if (i <= 20) {
					assertEquals(task.getFlag(i), other.getFlag(i), "flag " + i);
					assertEquals(task.getNumber(i), other.getNumber(i), "number " + i);
				}
				if (i <= 10) {
					assertEquals(task.getStart(i), other.getStart(i), "start " + i);
					assertEquals(task.getFinish(i), other.getFinish(i), "finish " + i);
					assertEquals(task.getCost(i), other.getCost(i), "cost " + i);
					assertEquals(task.getDate(i), other.getDate(i), "date " + i);
					assertEquals(task.getDuration(i), other.getDuration(i), "duration " + i);
				}
			}
			assertEquals(task.getPercentageComplete(), other.getPercentageComplete());
			org.junit.jupiter.api.Assertions.assertAll("task " + task.getUniqueID(),
				() -> assertEquals(task.getActualStart(), other.getActualStart(), "ActualStart"),
				() -> assertEquals(task.getActualFinish(), other.getActualFinish(), "ActualFinish"),
				() -> assertEquals(task.getWork(), other.getWork(), "Work"),
				() -> assertEquals(task.getActualWork(), other.getActualWork(), "ActualWork"),
				() -> assertEquals(task.getRemainingWork(), other.getRemainingWork(), "RemainingWork"),
				() -> assertEquals(task.getCost(), other.getCost(), "Cost"),
				() -> assertEquals(task.getActualCost(), other.getActualCost(), "ActualCost"),
				() -> assertEquals(task.getRemainingCost(), other.getRemainingCost(), "RemainingCost"),
				() -> assertEquals(task.getDuration(), other.getDuration(), "Duration"),
				() -> assertEquals(task.getMilestone(), other.getMilestone(), "Milestone"));
		}
		assertEquals(before.getResourceAssignments().size(), after.getResourceAssignments().size(), "assignment count");
		for (var r : before.getResources()) {
			if (r.getUniqueID() <= 0) continue;
			var copy = after.getResourceByUniqueID(r.getUniqueID());
			assertNotNull(copy, "resource " + r.getUniqueID());
			assertEquals(r.getName(), copy.getName());
			org.junit.jupiter.api.Assertions.assertAll(r.getName(),
				() -> assertEquals(r.getType(), copy.getType(), "Type"),
				() -> assertEquals(r.getInitials(), copy.getInitials(), "Initials"),
				() -> assertEquals(r.getCode(), copy.getCode(), "Code"),
				() -> assertEquals(Objects.toString(r.getGroup(), ""), Objects.toString(copy.getGroup(), ""), "Group"),
				() -> assertEquals(Objects.toString(r.getEmailAddress(), ""), Objects.toString(copy.getEmailAddress(), ""), "EmailAddress"),
				() -> assertEquals(r.getMaterialLabel(), copy.getMaterialLabel(), "MaterialLabel"),
				() -> assertEquals(r.getMaxUnits(), copy.getMaxUnits(), "MaxUnits"));
			for (int i = 1; i <= 30; i++) {
				assertEquals(r.getText(i), copy.getText(i), "resource text " + i);
				if (i <= 20) {
					assertEquals(r.getFlag(i), copy.getFlag(i), "resource flag " + i);
					assertEquals(r.getNumber(i), copy.getNumber(i), "resource number " + i);
				}
			}
		}
		for (var a : before.getResourceAssignments()) {
			if (a.getResourceUniqueID() == null || a.getResourceUniqueID() <= 0) continue;
			var copy = after.getTaskByUniqueID(a.getTaskUniqueID()).getResourceAssignments().stream()
				.filter(b -> Objects.equals(a.getResourceUniqueID(), b.getResourceUniqueID())).findFirst().orElseThrow();
			assertEquals(a.getResume(), copy.getResume());
			comparePeriods(a.getRawTimephasedActualRegularWork(), copy.getRawTimephasedActualRegularWork());
			comparePeriods(a.getRawTimephasedRemainingRegularWork(), copy.getRawTimephasedRemainingRegularWork());
			org.junit.jupiter.api.Assertions.assertAll("assignment " + a.getUniqueID(),
				() -> assertEquals(a.getStart(), copy.getStart(), "Start"),
				() -> assertEquals(a.getFinish(), copy.getFinish(), "Finish"),
				() -> assertEquals(a.getUnits(), copy.getUnits(), "Units"),
				() -> assertEquals(a.getWork(), copy.getWork(), "Work"),
				() -> assertEquals(a.getActualWork(), copy.getActualWork(), "ActualWork"),
				() -> assertEquals(a.getRemainingWork(), copy.getRemainingWork(), "RemainingWork"),
				() -> assertEquals(a.getCost(), copy.getCost(), "Cost"));
			for (int i = 1; i <= 30; i++) {
				assertEquals(a.getText(i), copy.getText(i), "assignment text " + i);
				if (i <= 20) assertEquals(a.getFlag(i), copy.getFlag(i), "assignment flag " + i);
			}
		}
	}
	static void comparePeriods(List<org.mpxj.TimephasedWork> expected, List<org.mpxj.TimephasedWork> actual) {
		assertEquals(expected.size(), actual.size());
		for (int i = 0; i < expected.size(); i++) {
			assertEquals(expected.get(i).getStart(), actual.get(i).getStart());
			assertEquals(expected.get(i).getFinish(), actual.get(i).getFinish());
			assertEquals(expected.get(i).getTotalAmount(), actual.get(i).getTotalAmount());
		}
	}

	/** Check the independent Project XML without passing it through either project's importer. */
	private static void compareCompanionXml(Path path, ProjectFile project) throws Exception {
		String name = path.getFileName().toString();
		if (name.startsWith("project-properties-") || name.startsWith("project-valuelists-")) return;
		var xml = path.resolveSibling(name.replace("-mpp14.mpp", "-mspdi.xml"));
		var factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		var rows = factory.newDocumentBuilder().parse(xml.toFile()).getElementsByTagName("Task");
		assertEquals(rows.getLength(), project.getTasks().size(), name);
		for (int i = 0; i < rows.getLength(); i++) {
			var row = (Element) rows.item(i);
			int uid = Integer.parseInt(value(row, "UID"));
			var task = project.getTaskByUniqueID(uid);
			String key = name + " UID " + uid;
			assertNotNull(task, key);
			assertEquals(java.time.LocalDateTime.parse(value(row, "Start")), task.getStart(), key + " start");
			assertEquals(java.time.LocalDateTime.parse(value(row, "Finish")), task.getFinish(), key + " finish");
			assertEquals(Double.parseDouble(value(row, "PercentComplete")), task.getPercentageComplete().doubleValue(), key + " progress");
			assertEquals(Double.parseDouble(value(row, "Cost")), task.getCost().doubleValue(), key + " cost");
			var properties = project.getProjectProperties();
			assertEquals(hours(row, "Work"), task.getWork().convertUnits(TimeUnit.HOURS, properties).getDuration(), 0.0001, key + " work");
			assertEquals(hours(row, "ActualWork"), task.getActualWork().convertUnits(TimeUnit.HOURS, properties).getDuration(), 0.0001, key + " actual");
			assertEquals(hours(row, "RemainingWork"), task.getRemainingWork().convertUnits(TimeUnit.HOURS, properties).getDuration(), 0.0001, key + " remaining");
		}
	}

	private static double hours(Element row, String field) {
		return java.time.Duration.parse(value(row, field)).toMillis() / 3600000d;
	}

	private static String value(Element row, String field) {
		for (var node = row.getFirstChild(); node != null; node = node.getNextSibling()) {
			if (field.equals(node.getNodeName())) return node.getTextContent();
		}
		throw new AssertionError("Missing XML task field " + field);
	}
}
