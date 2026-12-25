// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;

/** Published editions whose every time is nine hours late, each with its own corrected archive (#2168). */
class LegacyCcpmShiftedEditionSampleTest {
	@TempDir Path directory;
	private CalendarOption previous;

	@BeforeEach void rememberOptions() { previous = CalendarOption.getInstance(); }
	@AfterEach void restoreOptions() { CalendarOption.setInstance(previous); }

	@ParameterizedTest
	@CsvSource({
		"path-en-ef4cde38e, 11",
		"path-ja-ef4cde38e, 11",
		"path-en-77835ec9b, 11",
		"path-ja-77835ec9b, 11",
		"standard-ja-838763ca1, 20",
		"standard-ja-d0f17a65b, 20"
	})
	void correctedCopyChangesOnlyTheTimesByNineHours(String edition, int taskCount) throws Exception {
		byte[] raw = fixture(edition);
		Path original = Files.write(directory.resolve("renamed-download.mpo"), raw);
		var modified = Files.getLastModifiedTime(original);
		var correction = LegacyCcpmSampleCatalog.detect(original).orElseThrow();

		byte[] corrected;
		try (var input = correction.openCorrected()) {
			corrected = input.readAllBytes();
		}
		var before = entries(raw);
		var after = entries(corrected);
		assertEquals(List.copyOf(before.keySet()), List.copyOf(after.keySet()));
		before.forEach((name, bytes) -> {
			if (!name.equals("content.xml") && !name.equals("META-INF/manifest.xml"))
				assertArrayEquals(bytes, after.get(name), name);
		});
		// The corrected archive also drops the unused placeholder resource (#3153), except in the
		// 77835ec9b editions, where that resource carries assignments.
		boolean placeholderDropped = !edition.endsWith("77835ec9b");
		var originalContent = xml(before.get("content.xml"));
		if (placeholderDropped)
			removeOnlyResource(originalContent);
		assertNineHoursEarlier(originalContent, xml(after.get("content.xml")));

		// Without the correction the original still opens shifted and is still warned about.
		assertTrue(MidnightCrossingCalendars.isPresentIn(original.toString()));
		Project shifted = open(original);
		Project fixed;
		try (var input = correction.openCorrected()) {
			fixed = new MpoFileImporter().loadProject(input);
		}
		assertEquals(LocalTime.of(8, 0), fixed.getDefaultStartTime());
		assertEquals(LocalTime.of(17, 0), fixed.getDefaultFinishTime());
		var calendar = fixed.getWorkCalendar();
		assertEquals(4 * 3_600_000L, calendar.compare(at(12), at(8), false));
		assertEquals(0, calendar.compare(at(13), at(12), false));
		assertEquals(4 * 3_600_000L, calendar.compare(at(17), at(13), false));

		assertEquals(shifted.getName(), fixed.getName());
		assertEquals(taskCount, tasks(fixed).size());
		var expectedTasks = tasks(shifted);
		var expectedAssignments = assignments(shifted);
		if (edition.endsWith("77835ec9b"))
			acceptStoredDurationOfTaskEight(before, after, shifted, fixed, expectedTasks, expectedAssignments);
		assertEquals(expectedTasks, tasks(fixed), "names, IDs, outline, durations and progress");
		assertEquals(links(shifted), links(fixed));
		assertFalse(links(fixed).isEmpty());
		var expectedResources = resources(shifted);
		if (placeholderDropped)
			assertTrue(expectedResources.removeIf(row -> row.endsWith(":未割り当て")));
		assertEquals(expectedResources, resources(fixed));
		assertEquals(expectedAssignments, assignments(fixed));
		assertEquals(observations(shifted), observations(fixed));

		Path copy = directory.resolve("copy.mpo");
		LegacyCcpmSampleRepair.saveNewCopy(original, original.toRealPath(), correction, copy);
		assertTrue(LegacyCcpmSampleCatalog.detect(copy).isEmpty(), "do not offer the copy again");
		assertFalse(MidnightCrossingCalendars.isPresentIn(copy.toString()));
		Project reopened = open(copy);
		assertEquals(times(fixed), times(reopened), "save and reload keeps the loaded times");
		assertEquals(tasks(fixed), tasks(reopened));
		assertEquals(links(fixed), links(reopened));
		assertEquals(assignments(fixed), assignments(reopened));

		assertArrayEquals(raw, Files.readAllBytes(original));
		assertEquals(modified, Files.getLastModifiedTime(original));
	}

	/**
	 * The one known difference of the 77835ec9b editions. Both files store PT8H for task 8, but the
	 * original's shifted calendar loads it as zero duration and work. Checks exactly that, then
	 * replaces the two expected rows so that every other value is still compared with the original.
	 */
	private static void acceptStoredDurationOfTaskEight(Map<String, byte[]> before, Map<String, byte[]> after,
			Project shifted, Project fixed, Map<Long, TaskState> expectedTasks,
			List<String> expectedAssignments) throws Exception {
		for (var archive : List.of(before, after))
			assertEquals("PT8H0M0S", storedDuration(xml(archive.get("content.xml")), "8"));
		long eightHours = 8 * 3_600_000L;
		var old = tasks(shifted).get(8L);
		var now = tasks(fixed).get(8L);
		assertEquals(0, com.microproject.datatype.Duration.millis(old.duration()));
		assertEquals(eightHours, com.microproject.datatype.Duration.millis(now.duration()));
		expectedTasks.put(8L, new TaskState(old.id(), old.outlineLevel(), old.name(), now.duration(), old.progress()));
		var rows = expectedAssignments.stream().filter(row -> row.startsWith("8:")).toList();
		assertEquals(1, rows.size());
		String row = rows.getFirst();
		assertTrue(row.endsWith(":0"), row);
		expectedAssignments.set(expectedAssignments.indexOf(row), row.substring(0, row.length() - 1) + eightHours);
	}

	private static String storedDuration(Element project, String uid) {
		var tasks = project.getElementsByTagName("Task");
		for (int i = 0; i < tasks.getLength(); i++) {
			var task = (Element) tasks.item(i);
			if (uid.equals(task.getElementsByTagName("UID").item(0).getTextContent()))
				return task.getElementsByTagName("Duration").item(0).getTextContent();
		}
		return null;
	}

	/** An identical content.xml is not authorization: every other entry must be the published one too. */
	@Test void anAlteredSidecarBesideTheSameContentIsNotOffered() throws Exception {
		byte[] raw = fixture("path-en-ef4cde38e");
		var altered = entries(raw);
		String settings = new String(altered.get("settings.xml"), StandardCharsets.UTF_8);
		assertTrue(settings.contains("bufferFraction=\"0.25\""));
		altered.put("settings.xml", settings.replace("bufferFraction=\"0.25\"", "bufferFraction=\"0.35\"")
			.getBytes(StandardCharsets.UTF_8));
		var output = new ByteArrayOutputStream();
		try (var zip = new ZipOutputStream(output)) {
			for (var entry : altered.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
			}
		}
		assertArrayEquals(entries(raw).get("content.xml"), entries(output.toByteArray()).get("content.xml"));
		Path selected = Files.write(directory.resolve("CCPM path comparison English.mpo"), output.toByteArray());
		assertTrue(LegacyCcpmSampleCatalog.detect(selected).isEmpty());
		// Also when the altered archive happens to have an accepted size.
		Files.write(selected, java.util.Arrays.copyOf(output.toByteArray(), raw.length));
		assertTrue(LegacyCcpmSampleCatalog.detect(selected).isEmpty());
	}

	private static Element xml(byte[] bytes) throws Exception {
		return DocumentBuilderFactory.newInstance().newDocumentBuilder()
			.parse(new ByteArrayInputStream(bytes)).getDocumentElement();
	}

	private static void removeOnlyResource(Element project) {
		var resources = project.getElementsByTagName("Resource");
		assertEquals(1, resources.getLength());
		var resource = resources.item(0);
		var indentation = resource.getPreviousSibling();
		resource.getParentNode().removeChild(indentation);
		resource.getParentNode().removeChild(resource);
	}

	/** Same elements, attributes and text everywhere, except dates and times of day, nine hours apart. */
	private static void assertNineHoursEarlier(Node before, Node after) {
		assertEquals(before.getNodeName(), after.getNodeName());
		var attributes = before.getAttributes();
		if (attributes != null) {
			assertEquals(attributes.getLength(), after.getAttributes().getLength());
			for (int i = 0; i < attributes.getLength(); i++)
				assertEquals(attributes.item(i).getNodeValue(),
					after.getAttributes().getNamedItem(attributes.item(i).getNodeName()).getNodeValue());
		}
		var children = before.getChildNodes();
		assertEquals(children.getLength(), after.getChildNodes().getLength(), before.getNodeName());
		for (int i = 0; i < children.getLength(); i++)
			assertNineHoursEarlier(children.item(i), after.getChildNodes().item(i));
		String old = before.getNodeValue();
		if (old == null)
			return;
		String expected = old;
		if (old.matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d"))
			expected = LocalDateTime.parse(old).minusHours(9).toString();
		else if (old.matches("\\d\\d:\\d\\d:\\d\\d"))
			expected = LocalTime.parse(old).minusHours(9).toString();
		String actual = after.getNodeValue();
		if (!expected.equals(old)) {
			// java.time omits zero seconds.
			actual = actual.replaceFirst(":00$", "");
		}
		assertEquals(expected, actual, before.getParentNode().getNodeName());
	}

	private record TaskState(long id, int outlineLevel, String name, long duration, double progress) {}

	private static Map<Long, TaskState> tasks(Project project) {
		Map<Long, TaskState> result = new LinkedHashMap<>();
		for (var iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Task task = iterator.next();
			assertNull(result.put(task.getUniqueId(), new TaskState(task.getId(), task.getOutlineLevel(), task.getName(),
				task.getDuration(), task.getPercentComplete())), "duplicate task ID");
		}
		return result;
	}

	private static List<String> times(Project project) {
		List<String> result = new ArrayList<>();
		for (var iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Task task = iterator.next();
			result.add(task.getUniqueId() + ":" + task.getStart() + ":" + task.getEnd());
		}
		return result;
	}

	private static List<String> links(Project project) {
		List<String> result = new ArrayList<>();
		for (var iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Task task = iterator.next();
			for (Object item : task.getPredecessorList()) {
				Dependency link = (Dependency) item;
				result.add(((Task) link.getPredecessor()).getUniqueId() + ">" + task.getUniqueId()
					+ ":" + link.getDependencyType() + ":" + link.getLag());
			}
		}
		return result;
	}

	private static List<String> resources(Project project) {
		List<String> result = new ArrayList<>();
		for (Object item : project.getResourcePool().getResourceList()) {
			Resource resource = (Resource) item;
			result.add(resource.getUniqueId() + ":" + resource.getName());
		}
		return result;
	}

	private static List<String> assignments(Project project) {
		List<String> result = new ArrayList<>();
		for (var iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			var task = (com.microproject.model.task.NormalTask) iterator.next();
			for (Object item : task.getAssignments()) {
				Assignment assignment = (Assignment) item;
				result.add(task.getUniqueId() + ":" + assignment.getResource().getUniqueId() + ":" + assignment.getUnits()
					+ ":" + assignment.getWork(null));
			}
		}
		return result;
	}

	private static List<Object> observations(Project project) {
		var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		return history == null ? List.of() : new ArrayList<>(history.points());
	}

	private static long at(int hour) {
		return LocalDate.of(2026, 8, 26).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	private static Project open(Path path) throws Exception {
		var importer = new MpoFileImporter();
		importer.setFileName(path.toString());
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.importFile();
		return importer.getProject();
	}

	private static byte[] fixture(String edition) throws IOException {
		try (var input = LegacyCcpmShiftedEditionSampleTest.class
				.getResourceAsStream("/old-ccpm-samples/shifted-" + edition + ".mpo")) {
			assertNotNull(input, edition);
			return input.readAllBytes();
		}
	}

	private static Map<String, byte[]> entries(byte[] bytes) throws IOException {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		try (var input = new ZipInputStream(new ByteArrayInputStream(bytes))) {
			for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry())
				assertNull(entries.put(entry.getName(), input.readAllBytes()), entry.getName());
		}
		return entries;
	}
}
