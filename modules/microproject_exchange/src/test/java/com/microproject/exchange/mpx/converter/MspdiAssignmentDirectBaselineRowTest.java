/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.mpx.converter;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

import com.microproject.exchange.MicrosoftImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;

/**
 * Assignment baseline TimephasedData rows stated directly under Assignment survive native saves.
 * https://learn.microsoft.com/en-us/office-project/xml-data-interchange/type-element-multiple-parents?view=project-client-2016
 */
class MspdiAssignmentDirectBaselineRowTest {
	private static final String START = "2026-10-12T08:00:00";
	private static final String FINISH = "2026-10-12T09:00:00";

	@Test
	void directHourSurvivesMpoSaveAndReload() throws Exception {
		List<Row> rows = roundTrip(xml(row("16", START, FINISH, "2", "PT1H0M0S")));
		assertEquals(List.of(new Row(1, 16, START, FINISH, "PT1H0M0S")), rows);
	}

	@Test
	void directWorkAndCostOfFirstAndLastSlotsSurvive() throws Exception {
		StringBuilder direct = new StringBuilder();
		List<Row> expected = new ArrayList<>();
		for (int[] slot : new int[][] { { 0, 4 }, { 1, 16 }, { 10, 70 } }) {
			direct.append(row(Integer.toString(slot[1]), START, FINISH, "2", "PT1H0M0S"));
			direct.append(row(Integer.toString(slot[1] + 1), START, FINISH, "2", "725"));
			expected.add(new Row(slot[0], slot[1], START, FINISH, "PT1H0M0S"));
			expected.add(new Row(slot[0], slot[1] + 1, START, FINISH, "725"));
		}
		assertEquals(expected, roundTrip(xml(direct.toString())));
	}

	@Test
	void typeIsReadAsAnXmlIntegerAndTheUnitIsOnlyTheGranularity() throws Exception {
		for (String type : List.of("016", "+16", " 16 "))
			for (String unit : new String[] { null, "0", "1", "2", "3", "5", "8" })
				assertEquals(List.of(new Row(1, 16, START, FINISH, "PT1H0M0S")),
					roundTrip(xml(row(type, START, FINISH, unit, "PT1H0M0S"))), type + " / " + unit);
	}

	@Test
	void identicalNestedAndDirectRowsCountOnce() throws Exception {
		String nested = "<Baseline><Number>1</Number>" + row("16", START, FINISH, "2", "PT1H0M0S") + "</Baseline>";
		assertEquals(List.of(new Row(1, 16, START, FINISH, "PT1H0M0S")),
			roundTrip(xml(nested + row("16", START, FINISH, "1", "PT1H0M0S"))));
	}

	@Test
	void conflictingNestedAndDirectRowsAreRefused() throws Exception {
		for (String[] values : new String[][] { { "16", "PT1H0M0S", "PT2H0M0S" }, { "17", "725", "726" } }) {
			String nested = "<Baseline><Number>1</Number>" + row(values[0], START, FINISH, "2", values[1])
				+ "</Baseline>";
			assertThrows(IllegalArgumentException.class,
				() -> importMspdi(xml(nested + row(values[0], START, FINISH, "2", values[2]))));
		}
	}

	@Test
	void zeroRowsAcrossNightsAndAWeekendOpenAndDoNotAddWork() throws Exception {
		String direct = row("16", "2026-10-09T17:00:00", "2026-10-12T08:00:00", "3", "PT0H0M0S")
			+ row("17", "2026-10-09T17:00:00", "2026-10-12T08:00:00", "3", "0")
			+ row("16", START, FINISH, "2", "PT1H0M0S")
			+ row("22", "2026-10-10T00:00:00", "2026-10-11T00:00:00", "3", "PT0H0M0S")
			+ "<TimephasedData><Type>16</Type><UID>1</UID><Unit>2</Unit></TimephasedData>";
		Project project = importMspdi(xml(direct));
		assertEquals(3_600_000L, baselineWork(project, 1));
		assertEquals(0L, baselineWork(project, 2));
		ByteArrayOutputStream mpo = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, mpo));
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(mpo.toByteArray()));
		assertEquals(3_600_000L, baselineWork(reopened, 1));
		assertEquals(0L, baselineWork(reopened, 2));
	}

	/** As a milestone has: refusing them would stop a file that opened before. */
	@Test
	void zeroRowsAtOneInstantOpen() throws Exception {
		assertEquals(List.of(new Row(1, 16, START, FINISH, "PT1H0M0S")), roundTrip(xml(
			row("16", START, START, "2", "PT0H0M0S") + row("17", START, START, "2", "0")
				+ row("16", START, FINISH, "2", "PT1H0M0S"))));
	}

	@Test
	void rowsSpanningAWeekendKeepTheirTotal() throws Exception {
		Project project = importMspdi(xml(row("16", "2026-10-09T08:00:00", "2026-10-12T17:00:00", "3", "PT16H0M0S")));
		ByteArrayOutputStream mpo = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, mpo));
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(mpo.toByteArray()));
		assertEquals(16 * 3_600_000L, baselineWork(reopened, 1));
	}

	@Test
	void invalidDirectRowsAreRefusedAndFilesStayUnchanged(@TempDir Path directory) throws Exception {
		List<String> invalid = List.of(
			row("16", null, FINISH, "2", "PT1H0M0S"),
			row("16", START, "not-a-date", "2", "PT1H0M0S"),
			row("16", START, START, "2", "PT1H0M0S"),
			row("16", FINISH, START, "2", "PT1H0M0S"),
			row("16", START, FINISH, "4", "PT1H0M0S"),
			row("16", START, FINISH, "2", "-PT1H0M0S"),
			row("16", START, FINISH, "2", "many"),
			row("16", START, FINISH, "2", ""),
			row("17", START, FINISH, "2", "-1"),
			row("17", START, FINISH, "2", "NaN"));
		Path source = directory.resolve("source.xml");
		Path target = directory.resolve("target.mpo");
		byte[] saved = "existing".getBytes(StandardCharsets.UTF_8);
		Files.write(target, saved);
		for (String direct : invalid) {
			byte[] bytes = xml(direct).getBytes(StandardCharsets.UTF_8);
			Files.write(source, bytes);
			assertThrows(Exception.class, () -> {
				Project project = importMspdi(Files.readString(source));
				try (var output = Files.newOutputStream(target)) {
					new MpoFileImporter().saveProject(project, output);
				}
			}, direct);
			assertArrayEquals(bytes, Files.readAllBytes(source), direct);
			assertArrayEquals(saved, Files.readAllBytes(target), direct);
		}
	}

	private record Row(int slot, int type, String start, String finish, String value) { }

	private static String row(String type, String start, String finish, String unit, String value) {
		return "<TimephasedData><Type>" + type + "</Type><UID>1</UID>"
			+ (start == null ? "" : "<Start>" + start + "</Start>")
			+ (finish == null ? "" : "<Finish>" + finish + "</Finish>")
			+ (unit == null ? "" : "<Unit>" + unit + "</Unit>")
			+ "<Value>" + value + "</Value></TimephasedData>";
	}

	/** The fixed scalar fixture with its own baselines replaced by the given assignment content. */
	private static String xml(String assignmentContent) throws Exception {
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "Assignment Baseline Scalars.xml");
		if (!Files.isRegularFile(fixture)) fixture = Path.of("testdata", "Assignment Baseline Scalars.xml");
		String xml = Files.readString(fixture).replaceAll("(?s)<Baseline>.*?</Baseline>", "");
		return xml.replace("</Assignment>", assignmentContent + "</Assignment>");
	}

	private static Project importMspdi(String xml) throws Exception {
		return new com.microproject.exchange.mpx.MspImporter().importProject(
			new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "xml", (progress, label) -> {});
	}

	private static long baselineWork(Project project, int slot) {
		NormalTask task = (NormalTask) project.getTaskList().stream()
			.filter(candidate -> "Assignment baseline task".equals(candidate.getName())).findFirst().orElseThrow();
		Assignment assignment = (Assignment) task.getAssignments().iterator().next();
		var snapshot = (com.microproject.model.task.TaskSnapshot) task.getSnapshot(Integer.valueOf(slot));
		if (snapshot == null) return 0L;
		for (Object candidate : snapshot.getHasAssignments().getAssignments()) {
			Assignment baseline = (Assignment) candidate;
			if (baseline.getResource() == assignment.getResource()) return Math.round(baseline.getWork(null));
		}
		return 0L;
	}

	/** XML, MPO save, reload, XML: the exported assignment baseline rows. */
	private static List<Row> roundTrip(String xml) throws Exception {
		ByteArrayOutputStream mpo = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(importMspdi(xml), mpo));
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(mpo.toByteArray()));
		ByteArrayOutputStream exported = new ByteArrayOutputStream();
		assertTrue(new MicrosoftImporter().saveProject(reopened, exported));
		return baselineRows(exported.toByteArray());
	}

	private static List<Row> baselineRows(byte[] xml) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		var document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
		var assignments = document.getElementsByTagNameNS("*", "Assignment");
		List<Row> result = new ArrayList<>();
		for (int index = 0; index < assignments.getLength(); index++) {
			var baselines = ((Element) assignments.item(index)).getElementsByTagNameNS("*", "Baseline");
			for (int b = 0; b < baselines.getLength(); b++) {
				Element baseline = (Element) baselines.item(b);
				var rows = baseline.getElementsByTagNameNS("*", "TimephasedData");
				for (int r = 0; r < rows.getLength(); r++) {
					Element row = (Element) rows.item(r);
					int type = Integer.parseInt(text(row, "Type"));
					String value = text(row, "Value");
					if (!value.startsWith("P")) value = new BigDecimal(value).stripTrailingZeros().toPlainString();
					result.add(new Row(Integer.parseInt(text(baseline, "Number")), type,
						text(row, "Start"), text(row, "Finish"), value));
				}
			}
		}
		result.sort(java.util.Comparator.comparingInt(Row::type).thenComparing(Row::start));
		return result;
	}

	private static String text(Element parent, String name) {
		return parent.getElementsByTagNameNS("*", name).item(0).getTextContent();
	}
}
