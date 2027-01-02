/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.model.calendar.WorkingCalendar;

class MpoHistoricalFixtureTest {
	private static final String FIXTURE = "ccpm-sample-previous-release.mpo";
	private static final String FIXED_FIXTURE = "fixed-schedule-previous-writer.mpo";
	private static final String V024_FIXTURE = "v024-1265-previous-writer.mpo";
	private static final long HOUR = 60L * 60L * 1000L;

	@AfterEach
	void closeOwnedExtractionSessions() {
		MpoExtractionOwnershipRegistry.closeAll();
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({
		"fixed-schedule-previous-writer.mpo, Unassigned, 1",
		"ccpm-sample-previous-release.mpo, 未割り当て, 2",
		"v024-1265-previous-writer.mpo, Unassigned, 0"
	})
	void savedPlaceholderIdentityDoesNotEraseAmbiguousHistoricalRows(String filename, String sameName, int expected)
			throws Exception {
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "mpo", filename);
		if (!Files.isRegularFile(fixture)) fixture = Path.of("testdata", "mpo", filename);
		byte[] originalBytes = Files.readAllBytes(fixture);
		Project imported = load(originalBytes);
		literalResourceRows(imported, sameName, expected);
		var literalCounts = switch (filename) {
			case FIXED_FIXTURE -> Map.of(1L, 0);
			case FIXTURE -> Map.of(1L, 8, 3L, 0);
			case V024_FIXTURE -> Map.<Long, Integer>of();
			default -> throw new AssertionError("unknown historical fixture " + filename);
		};
		var before = historicalRowAssignments(imported, sameName);
		var actualCounts = new LinkedHashMap<Long, Integer>();
		before.forEach((uid, assignments) -> actualCounts.put(uid, assignments.size()));
		assertEquals(literalCounts, actualCounts, "each ambiguous row must keep its own assignments");
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(imported, saved));
		Project reopened = load(saved.toByteArray());
		literalResourceRows(reopened, sameName, expected);
		assertEquals(before, historicalRowAssignments(imported, sameName), "save must not mutate the source row graph");
		assertEquals(before, historicalRowAssignments(reopened, sameName), "each real resource UID retains its assignment UID, task UID and work");
		assertEquals(resourceNames(imported), resourceNames(reopened));
		org.junit.jupiter.api.Assertions.assertArrayEquals(originalBytes, Files.readAllBytes(fixture));
	}

	private record HistoricalAssignment(long uid, long taskUid, long work) { }

	private static Map<Long, List<HistoricalAssignment>> historicalRowAssignments(Project project, String name) {
		var rows = new LinkedHashMap<Long, List<HistoricalAssignment>>();
		for (var resource : project.getResourcePool().getResourceList()) {
			if (!name.equals(resource.getName())) continue;
			var assignments = new java.util.ArrayList<HistoricalAssignment>();
			for (Object value : resource.getAssignments()) {
				Assignment assignment = (Assignment) value;
				assertSame(resource, assignment.getResource(), "resource inverse reference");
				assertSame(project, assignment.getTask().getOwningProject(), "assignment belongs to this open/reopened document");
				assertTrue(assignment.getTask() instanceof NormalTask, "normal resource assignment has a normal task");
				assertTrue(((NormalTask) assignment.getTask()).getAssignments().stream().anyMatch(other -> other == assignment),
					"task's assignment list points to the same instance");
				assignments.add(new HistoricalAssignment(assignment.getUniqueId(), assignment.getTask().getUniqueId(),
					assignment.getWork(null)));
			}
			assignments.sort(java.util.Comparator.comparingLong(HistoricalAssignment::uid)
				.thenComparingLong(HistoricalAssignment::taskUid).thenComparingLong(HistoricalAssignment::work));
			assertEquals(null, rows.put(resource.getUniqueId(), List.copyOf(assignments)), "distinct resource UID");
		}
		return rows;
	}

	private static void literalResourceRows(Project project, String name, int expected) {
		var matching = project.getResourcePool().getResourceList().stream()
			.filter(resource -> name.equals(resource.getName())).toList();
		assertEquals(expected, matching.size());
		for (var resource : matching)
			assertTrue(!com.microproject.model.resource.TeamPlannerService.isUnassignedPlaceholder(resource));
		assertTrue(com.microproject.model.resource.TeamPlannerService.isUnassignedPlaceholder(
			com.microproject.model.resource.ResourceImpl.getUnassignedInstance()));
	}

	@Test
	void priorReleaseMpoFixturePreservesSelectedFieldsAndReopens() throws Exception {
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "mpo", FIXTURE);
		if (!Files.isRegularFile(fixture)) fixture = Path.of("testdata", "mpo", FIXTURE);

		Project imported = load(Files.readAllBytes(fixture));
		assertProjectSemantics(imported);

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(imported, saved));
		assertProjectSemantics(load(saved.toByteArray()));
	}

	@Test
	void fixedSchedulePreviousWriterFixturePreservesLiteralScheduleAndWorkAfterReopen() throws Exception {
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "mpo", FIXED_FIXTURE);
		if (!Files.isRegularFile(fixture)) fixture = Path.of("testdata", "mpo", FIXED_FIXTURE);

		Project imported = load(Files.readAllBytes(fixture));
		assertFixedScheduleSemantics(imported);

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(imported, saved));
		Project reopened = load(saved.toByteArray());
		assertFixedScheduleSemantics(reopened);
		assertEquals(resourceNames(imported), resourceNames(reopened),
			"the previous-writer fixture must preserve every resource name and count");
	}

	@Test
	void v024TaggedWriterFixturePreservesLiteralNativePayloadsAndReopens() throws Exception {
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "mpo", V024_FIXTURE);
		if (!Files.isRegularFile(fixture)) fixture = Path.of("testdata", "mpo", V024_FIXTURE);
		byte[] archive = Files.readAllBytes(fixture);
		assertEquals("0CBB233D8836B472F80FBC8932CAE99CC9858670A61AC1F4DC70E31B7C1DFDD8",
			sha256(archive));
		Map<String, byte[]> entries = readEntries(archive);
		assertEquals(List.of("mimetype", "META-INF/manifest.xml", "meta.xml", "content.xml", "settings.xml",
			"layout.json", "operations/log.jsonl", "changes/task-identities.json", "microproject/visibility.json",
			"microproject/task-splits.json", "microproject/task-leveling-options.json",
			"microproject/task-text-styles.json", "microproject/task-schedules.json",
			"microproject/baseline-profiles.json", "microproject/assignment-leveling-splits.json",
			"ccpm/history.jsonl"), List.copyOf(entries.keySet()));
		assertEquals("DDB6A49BD2F7D5CA2E6432FE29B5711D08E8DA406EDB43664E9E4C29C1E34A7A",
			sha256(entries.get("content.xml")));
		assertTrue(new String(entries.get("meta.xml"), java.nio.charset.StandardCharsets.UTF_8)
			.contains("applicationVersion=\"0.0.24\""));
		var json = new tools.jackson.databind.ObjectMapper();
		var layout = json.readTree(entries.get("layout.json")).path("fields");
		assertEquals(List.of("Field.name", "Field.duration", "Field.percentComplete"),
			java.util.stream.StreamSupport.stream(layout.spliterator(), false)
				.map(field -> field.path("id").textValue()).toList());
		assertEquals(240, layout.get(0).path("width").intValue());
		assertTrue(layout.get(0).path("manual").booleanValue());
		assertEquals(4201L, json.readTree(entries.get("microproject/visibility.json"))
			.path("hiddenTaskUniqueIds").get(0).longValue());
		var split = json.readTree(entries.get("microproject/task-splits.json")).path("tasks").get(0);
		assertEquals(4202L, split.path("taskUid").longValue());
		assertEquals(14_400_000L, split.path("manualIntervals").get(0).path("startOffset").longValue());
		assertEquals(18_000_000L, split.path("manualIntervals").get(0).path("endOffset").longValue());
		var leveling = json.readTree(entries.get("microproject/task-leveling-options.json")).path("tasks").get(0);
		assertEquals(4202L, leveling.path("taskUid").longValue());
		assertFalse(leveling.path("levelingCanSplit").booleanValue());
		assertFalse(leveling.path("levelAssignments").booleanValue());
		var style = json.readTree(entries.get("microproject/task-text-styles.json")).path("tasks").get(0);
		assertEquals("Dialog", style.path("fontFamily").textValue());
		assertEquals(15, style.path("fontSize").intValue());
		assertEquals(0x2457A6, style.path("fontColor").intValue());
		assertTrue(style.path("bold").booleanValue() && style.path("italic").booleanValue()
			&& style.path("strikethrough").booleanValue());
		var baseline = json.readTree(entries.get("microproject/baseline-profiles.json")).path("tasks").get(0);
		assertEquals(4202L, baseline.path("taskUid").longValue());
		assertEquals(0, baseline.path("slot").intValue());
		assertEquals(modelTime("2030-06-04T08:00:00"), baseline.path("profiles").get(0).path("start").longValue());
		assertEquals(modelTime("2030-06-04T17:00:00"), baseline.path("profiles").get(0).path("finish").longValue());
		assertEquals(7L, baseline.path("profiles").get(0).path("resourceUid").longValue());
		assertEquals(28_800_000L, baseline.path("profiles").get(0).path("duration").longValue());
		assertEquals(1.0D, baseline.path("profiles").get(0).path("units").doubleValue(), 0.00001D);
		assertEquals(28_800_000L, baseline.path("profiles").get(0).path("workContour").path("buckets")
			.get(0).path("duration").longValue());
		assertEquals("Fixture Mon-Fri 08:00-12:00 13:00-17:00",
			baseline.path("profiles").get(0).path("calendar").path("name").textValue());
		assertTrue(json.readTree(entries.get("microproject/task-schedules.json")).path("projectCalendar")
			.path("week").get(1).path("ranges").get(0).path("start").longValue() == 28_800_000L);
		assertEquals(2, json.readTree(entries.get("microproject/assignment-leveling-splits.json"))
			.path("version").intValue());

		Project imported = load(archive);
		assertFixedScheduleSemantics(imported);
		assertNativeSemantics(imported);
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(imported, saved));
		Project reopened = load(saved.toByteArray());
		assertFixedScheduleSemantics(reopened);
		assertNativeSemantics(reopened);
	}

	@Test
	void v024TaggedWriterFixtureUsesSourceCalendarWhenGlobalDefaultsChange() throws Exception {
		// Document-derived contract: MSPDI CalendarUID references a valid UID within
		// this project, and UID uniqueness is project-scoped. Resolve this source
		// calendar by identity before consulting process-global defaults.
		// https://learn.microsoft.com/en-us/office-project/xml-data-interchange/calendaruid-element?view=project-client-2016
		// https://learn.microsoft.com/en-us/office-project/xml-data-interchange/uid-element?view=project-client-2016
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "mpo", V024_FIXTURE);
		if (!Files.isRegularFile(fixture)) fixture = Path.of("testdata", "mpo", V024_FIXTURE);
		WorkingCalendar standard = CalendarService.getInstance().getStandardInstance();
		WorkingCalendar defaultCalendar = CalendarService.getInstance().getDefaultInstance();
		WorkingCalendar originalStandard = standard.makeScratchCopy();
		WorkingCalendar originalDefault = defaultCalendar.makeScratchCopy();
		assertNotSame(standard, defaultCalendar,
			"the standard base and named default calendars are separate global objects");
		try {
			setNonWorkingWeek(standard);
			setNonWorkingWeek(defaultCalendar);
			Project imported = load(Files.readAllBytes(fixture));
			assertFixedScheduleSemantics(imported);
			assertNativeSemantics(imported);
		} finally {
			restoreCalendar(standard, originalStandard);
			restoreCalendar(defaultCalendar, originalDefault);
		}
	}

	@Test
	void missingTaskScheduleEntryAndCalendarFieldsFallBackToMspdi() throws Exception {
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "mpo", V024_FIXTURE);
		if (!Files.isRegularFile(fixture)) fixture = Path.of("testdata", "mpo", V024_FIXTURE);
		Map<String, byte[]> original = readEntries(Files.readAllBytes(fixture));
		Map<String, byte[]> missingEntry = new LinkedHashMap<>(original);
		missingEntry.remove("microproject/task-schedules.json");
		String manifest = new String(missingEntry.get("META-INF/manifest.xml"),
			java.nio.charset.StandardCharsets.UTF_8);
		manifest = manifest.replaceAll("(?m)\\s*<entry path=\"microproject/task-schedules\\.json\"[^>]*/>", "");
		missingEntry.put("META-INF/manifest.xml", manifest.getBytes(java.nio.charset.StandardCharsets.UTF_8));

		// Synthetic probes: one removes the optional entry; the other keeps v1
		// schedule values but omits only its calendar definitions/references.
		Project importedWithoutScheduleEntry = load(writeEntries(missingEntry));
		assertFixedScheduleSemantics(importedWithoutScheduleEntry);
		assertNoDurationPins(importedWithoutScheduleEntry);
		Map<String, byte[]> missingCalendarFields = new LinkedHashMap<>(original);
		var json = new tools.jackson.databind.ObjectMapper();
		var schedule = (tools.jackson.databind.node.ObjectNode) json.readTree(
			missingCalendarFields.get("microproject/task-schedules.json"));
		schedule.remove("projectCalendar");
		for (var task : schedule.withArray("tasks")) ((tools.jackson.databind.node.ObjectNode) task).remove("calendar");
		byte[] scheduleBytes = json.writeValueAsBytes(schedule);
		missingCalendarFields.put("microproject/task-schedules.json", scheduleBytes);
		manifest = new String(missingCalendarFields.get("META-INF/manifest.xml"),
			java.nio.charset.StandardCharsets.UTF_8);
		manifest = manifest.replaceAll("(<entry path=\"microproject/task-schedules\\.json\" sha256=\")[^\"]*(\"/>)",
			"$1" + sha256(scheduleBytes).toLowerCase(java.util.Locale.ROOT) + "$2");
		missingCalendarFields.put("META-INF/manifest.xml", manifest.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		Project importedWithoutDurationPinFields = load(writeEntries(missingCalendarFields));
		assertFixedScheduleSemantics(importedWithoutDurationPinFields);
		assertNoDurationPins(importedWithoutDurationPinFields);
	}

	private static void assertNoDurationPins(Project project) {
		assertTrue(project.getTaskList().stream().noneMatch(Task::isDurationPinnedByScheduleEdit),
			"historical MPO tasks without a duration pin field must default to false");
	}

	/** #3148: the earlier version leveled Task 7 and Task 8 to a Saturday; opening the file must not move them. */
	@Test
	void openingAFileKeepsTheDatesThatTheEarlierCalendarCalculationSaved() throws Exception {
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "mpo", "friday-leveling-previous-writer.mpo");
		if (!Files.isRegularFile(fixture)) fixture = Path.of("testdata", "mpo", "friday-leveling-previous-writer.mpo");
		Map<String, String> expected = new LinkedHashMap<>();
		String[][] saved = {{"2026-12-25", "2026-12-25"}, {"2026-12-28", "2026-12-28"}, {"2026-12-29", "2026-12-29"},
			{"2026-12-30", "2026-12-30"}, {"2026-12-31", "2026-12-31"}, {"2027-01-01", "2027-01-01"},
			{"2027-01-02", "2027-01-04"}, {"2027-01-02", "2027-01-04"}};
		for (int index = 0; index < saved.length; index++)
			expected.put("Task " + (index + 1), modelTime(saved[index][0] + "T08:00:00") + " to " + modelTime(saved[index][1] + "T17:00:00"));

		Project opened = load(Files.readAllBytes(fixture));
		assertEquals(expected, datesByName(opened));
		ByteArrayOutputStream again = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(opened, again));
		assertEquals(expected, datesByName(load(again.toByteArray())));
	}

	private static Map<String, String> datesByName(Project project) {
		Map<String, String> dates = new LinkedHashMap<>();
		for (Task task : project.getTaskList()) dates.put(task.getName(), task.getStart() + " to " + task.getEnd());
		return dates;
	}

	private static Project load(byte[] bytes) throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		Project project = importer.loadProject(new ByteArrayInputStream(bytes));
		assertNotNull(project);
		return project;
	}

	private static Map<String, byte[]> readEntries(byte[] archive) throws Exception {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) entries.put(entry.getName(), zip.readAllBytes());
		}
		return entries;
	}

	private static String sha256(byte[] bytes) throws Exception {
		return java.util.HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	private static void setNonWorkingWeek(WorkingCalendar calendar) {
		for (int day = 0; day < 7; day++) {
			WorkDay nonWorking = new WorkDay();
			nonWorking.getWorkingHours().setNonWorking();
			calendar.setWeekDay(day, nonWorking);
		}
	}

	private static void restoreCalendar(WorkingCalendar calendar, WorkingCalendar snapshot) {
		calendar.assignFrom(snapshot);
	}

	private static byte[] writeEntries(Map<String, byte[]> entries) throws Exception {
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(archive, java.nio.charset.StandardCharsets.UTF_8)) {
			for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
				zip.closeEntry();
			}
		}
		return archive.toByteArray();
	}

	private static void assertNativeSemantics(Project project) {
		NormalTask predecessor = (NormalTask) taskByUid(project, 4201L);
		NormalTask successor = (NormalTask) taskByUid(project, 4202L);
		assertTrue(predecessor.isHiddenTask());
		assertEquals("Dialog", successor.getFontFamily());
		assertEquals(15, successor.getFontSize());
		assertEquals(Integer.valueOf(0x2457A6), successor.getFontColor());
		assertTrue(successor.isFontBold() && successor.isFontItalic() && successor.isFontStrikethrough());
		assertFalse(successor.isLevelingCanSplit());
		assertFalse(successor.isLevelAssignments());
		assertEquals(List.of(new com.microproject.model.task.TaskSplitInterval(14_400_000L, 18_000_000L)),
			successor.getManualTaskSplitIntervals());
		com.microproject.model.task.TaskSnapshot snapshot = (com.microproject.model.task.TaskSnapshot) successor
			.getSnapshot(Integer.valueOf(com.microproject.model.snapshot.Snapshottable.BASELINE));
		assertNotNull(snapshot);
		var profiles = snapshot.captureBaselineProfiles(successor, com.microproject.model.snapshot.Snapshottable.BASELINE);
		assertEquals(1, profiles.size());
		var profile = profiles.get(0);
		assertEquals(21L, profile.profileId());
		assertEquals(7L, profile.resourceUniqueId());
		assertEquals(modelTime("2030-06-04T08:00:00"), profile.start());
		assertEquals(modelTime("2030-06-04T17:00:00"), profile.finish());
		assertEquals(28_800_000L, profile.duration());
		assertEquals(1.0D, profile.units(), 0.00001D);
		assertEquals(List.of(new com.microproject.model.assignment.BaselineAssignmentProfile.Bucket(28_800_000L, 1.0D)),
			profile.workContour().buckets());
		var baselineCalendar = (com.microproject.model.calendar.WorkingCalendar) profile.calendarCopy();
		assertEquals("Fixture Mon-Fri 08:00-12:00 13:00-17:00", baselineCalendar.getName());
		assertEquals(com.microproject.model.calendar.WorkingHours.hourTime(8),
			baselineCalendar.getWeekDay(2).getWorkingHours().getInterval(0).getStart());
		assertEquals(com.microproject.model.calendar.WorkingHours.hourTime(17),
			baselineCalendar.getWeekDay(2).getWorkingHours().getInterval(1).getEnd());
	}

	private static void assertProjectSemantics(Project project) {
		assertEquals("CCPM Visualization Sample", project.getName());
		assertEquals(8, project.getTaskList().size());
		List<Task> tasks = project.getTaskList();
		Task phaseTwo = taskNamed(tasks, "Phase 2: Design and Verification");
		NormalTask phaseTwoNormal = (NormalTask) phaseTwo;
		long encodedDuration = phaseTwoNormal.getRawDuration();
		assertEquals(TimeUnit.DAYS, Duration.getType(encodedDuration));
		assertEquals(34L * HOUR, Duration.millis(encodedDuration));
		assertEquals(0.25D, phaseTwo.getPercentComplete(), 0.00001D);

		Assignment assignment = (Assignment) ((NormalTask) phaseTwo).getAssignments().get(0);
		assertEquals(34L * HOUR, assignment.getWork(null));
		assertEquals(32L * HOUR, assignment.getActualWork(null));
		assertEquals(2L * HOUR, assignment.getRemainingWork(null));
		assertEquals(1.0D, assignment.getUnits(), 0.00001D);

		Task phaseFive = taskNamed(tasks, "Phase 5: Design and Verification");
		assertEquals(1, phaseFive.getPredecessorList().size());
		Dependency predecessor = (Dependency) phaseFive.getPredecessorList().iterator().next();
		assertEquals("Phase 4: Design and Verification", ((Task) predecessor.getPredecessor()).getName());
		assertEquals(DependencyType.Kind.FS, predecessor.getDependencyKind());
		assertEquals(0L, predecessor.getLag());
	}

	private static void assertFixedScheduleSemantics(Project project) {
		long monday0800 = modelTime("2030-06-03T08:00:00");
		long monday1700 = modelTime("2030-06-03T17:00:00");
		long tuesday0800 = modelTime("2030-06-04T08:00:00");
		long tuesday1700 = modelTime("2030-06-04T17:00:00");
		long eightHours = 8L * HOUR;
		assertEquals("Fixed schedule native fixture", project.getName());
		assertEquals(monday0800, project.getStart());
		assertEquals(tuesday1700, project.getEnd());
		assertEquals(42L, project.getWorkCalendar().getUniqueId());
		assertEquals(2, project.getTaskList().size());

		NormalTask predecessor = (NormalTask) taskByUid(project, 4201L);
		assertEquals(1, predecessor.getId());
		assertEquals("Predecessor — 8h", predecessor.getName());
		assertEquals(monday0800, predecessor.getStart());
		assertEquals(monday1700, predecessor.getEnd());
		assertEquals(eightHours, predecessor.getDuration());
		assertEquals(eightHours, Duration.millis(predecessor.getRawDuration()));
		assertEquals(0.0D, predecessor.getPercentComplete(), 0.00001D);
		assertEquals(com.microproject.schedule.ConstraintType.SNET, predecessor.getConstraintType());
		assertEquals(monday0800, predecessor.getConstraintDate());
		assertFalse(predecessor.isManuallyScheduled());
		assertEquals(42L, predecessor.getWorkCalendar().getUniqueId());
		assertSame(project.getWorkCalendar(), predecessor.getWorkCalendar(),
			"previous-writer tasks sharing the project calendar must retain one calendar instance");
		assertFixtureAssignment(predecessor, 0L, 8L, 8L);

		NormalTask successor = (NormalTask) taskByUid(project, 4202L);
		assertEquals(2, successor.getId());
		assertEquals("Successor — partial progress", successor.getName());
		assertEquals(tuesday0800, successor.getStart());
		assertEquals(tuesday1700, successor.getEnd());
		assertEquals(eightHours, successor.getDuration());
		assertEquals(eightHours, Duration.millis(successor.getRawDuration()));
		assertEquals(0.25D, successor.getPercentComplete(), 0.00001D);
		assertEquals(com.microproject.schedule.ConstraintType.SNET, successor.getConstraintType());
		assertEquals(tuesday0800, successor.getConstraintDate());
		assertFalse(successor.isManuallyScheduled());
		assertEquals(42L, successor.getWorkCalendar().getUniqueId());
		assertSame(project.getWorkCalendar(), successor.getWorkCalendar(),
			"previous-writer tasks sharing the project calendar must retain one calendar instance");
		assertFixtureAssignment(successor, 2L, 6L, 8L);

		assertEquals(1, successor.getPredecessorList().size());
		Dependency predecessorLink = (Dependency) successor.getPredecessorList().iterator().next();
		assertEquals(4201L, ((Task) predecessorLink.getPredecessor()).getUniqueId());
		assertEquals(DependencyType.Kind.FS, predecessorLink.getDependencyKind());
		assertEquals(0L, predecessorLink.getLag());
	}

	private static List<String> resourceNames(Project project) {
		return project.getResourcePool().getResourceList().stream().map(resource -> resource.getName())
			.sorted(java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())).toList();
	}

	private static long modelTime(String floatingWallTime) {
		// MSPDI dates are floating wall times. The model stores the same wall
		// components in a UTC-like epoch so expectations stay host-zone neutral.
		return LocalDateTime.parse(floatingWallTime).toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	private static Task taskByUid(Project project, long uniqueId) {
		for (Task task : project.getTaskList())
			if (task.getUniqueId() == uniqueId) return task;
		throw new AssertionError("Missing task UID " + uniqueId);
	}

	private static void assertFixtureAssignment(NormalTask task, long actualHours, long remainingHours,
		long workHours) {
		assertEquals(1, task.getAssignments().size());
		Assignment assignment = (Assignment) task.getAssignments().get(0);
		assertEquals(7L, assignment.getResource().getUniqueId());
		assertEquals("Fixture resource", assignment.getResource().getName());
		assertEquals(0.5D, assignment.getResource().getMaximumUnits(), 0.00001D);
		assertEquals(workHours * HOUR, assignment.getWork(null));
		assertEquals(actualHours * HOUR, assignment.getActualWork(null));
		assertEquals(remainingHours * HOUR, assignment.getRemainingWork(null));
		assertEquals(1.0D, assignment.getUnits(), 0.00001D);
	}

	private static Task taskNamed(List<Task> tasks, String name) {
		return tasks.stream().filter(task -> name.equals(task.getName())).findFirst()
			.orElseThrow(() -> new AssertionError("Missing task from historical MPO fixture: " + name));
	}

}
