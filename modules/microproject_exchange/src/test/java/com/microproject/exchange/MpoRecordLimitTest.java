/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.List;
import java.util.function.IntFunction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.availability.Availability;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.TaskSplitInterval;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #3249: what an MPO writer can write, the reader can open, whatever the number of records. */
class MpoRecordLimitTest {
	/** One more than the count the readers used to refuse. */
	private static final int LARGE = 100_001;
	/** One more than any entry within the byte limit can hold as real records. */
	private static final int TOO_MANY = 64 * 1024 * 1024 / 16 + 1;

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path dir;

	/**
	 * 10,000 tasks with eleven baselines are 110,000 records. They are generated here because building and saving
	 * such a project takes minutes; the reader has to get past the count and reach the first record.
	 */
	@Test void baselinesOfTenThousandTasksWithElevenSlotsPassTheCount() throws Exception {
		Project project = project(0);
		byte[] bytes = entry("tasks", array(110_000, i -> "{\"taskUid\":" + (i / 11 + 1) + ",\"slot\":" + i % 11
				+ ",\"fixedCostAccrual\":1,\"profiles\":[]}"));

		IOException failure = assertThrows(IOException.class,
				() -> MpoBaselineProfilesJson.restoreBaselineProfiles(project, bytes));

		assertTrue(failure.getMessage().contains("missing task snapshot"), failure.getMessage());
	}

	@Test void baselineContourAcceptsMoreThanTheOldCount() {
		assertDoesNotThrow(() -> MpoBaselineProfilesJson.readContour(MpoFileImporter.readTree(
				"{\"type\":" + ContourTypes.Kind.CONTOURED.code() + ",\"buckets\":" + array(LARGE, i -> "{\"duration\":0,\"units\":0.0}") + "}")));
	}

	@Test void calendarAcceptsMoreExceptionsThanTheOldCount() {
		String day = "{\"start\":0,\"end\":0,\"defined\":true,\"description\":\"\",\"ranges\":[]}";
		String week = array(7, i -> day);
		assertDoesNotThrow(() -> MpoCalendarJson.readCalendar(MpoFileImporter.readTree(
				"{\"name\":\"c\",\"week\":" + week + ",\"exceptions\":" + array(LARGE, i -> day)
						+ ",\"workWeeks\":[],\"recurringExceptions\":[]}")));
	}

	@Test void resourceExactValuesAcceptMoreRecordsThanTheOldCount() throws Exception {
		Project project = project(0);
		assertDoesNotThrow(() -> MpoTaskExtensionsJson.restoreResourceExactValues(project,
				entry("resources", array(LARGE, i -> "{\"resourceUid\":" + (i + 1000) + "}"))));
	}

	@Test void assignmentExactValuesAcceptMoreRecordsThanTheOldCount() throws Exception {
		Project project = project(0);
		assertDoesNotThrow(() -> MpoAssignmentExactValues.restore(project,
				entry("assignments", array(LARGE, i -> "{\"assignmentUid\":" + (i + 1) + ",\"requestDemandType\":0}")),
				"<Project/>".getBytes(StandardCharsets.UTF_8)));
	}

	@Test void assignmentLevelingSplitsAcceptMoreRecordsThanTheOldCount() throws Exception {
		Project project = project(0);
		IOException failure = assertThrows(IOException.class, () -> MpoTaskExtensionsJson.restoreAssignmentLevelingSplits(
				project, entry("assignments", array(LARGE, i -> "{\"assignmentUid\":" + (i + 1)
						+ ",\"beforeDuration\":1,\"generatedDuration\":1,\"sourceContourMatchesGenerated\":true}"))));
		assertTrue(failure.getMessage().contains("unknown assignment"), failure.getMessage());
	}

	@Test void taskSplitsAcceptMoreIntervalsThanTheOldCount() throws Exception {
		Project project = project(1);
		NormalTask task = (NormalTask) project.getTaskList().iterator().next();
		long uid = task.getUniqueId();
		byte[] bytes = entry("tasks", "[{\"taskUid\":" + uid + ",\"intervals\":"
				+ array(LARGE, i -> "{\"startOffset\":" + (i * 2L + 1) + ",\"endOffset\":" + (i * 2L + 2) + "}") + "}]");
		MpoTaskExtensionsJson.restoreTaskSplits(project, bytes);
		assertEquals(LARGE, task.getTaskSplitIntervals().size());
		assertEquals(new TaskSplitInterval(1L, 2L), task.getTaskSplitIntervals().getFirst());
		assertEquals(new TaskSplitInterval(200_001L, 200_002L), task.getTaskSplitIntervals().getLast());
	}

	/** A single otherwise ordinary task stores many small distinct gaps, avoiding a huge task graph. */
	@Test void savedTaskSplitsBeyondOldLimitReopenExactlyAndCorruptCopyFails() throws Exception {
		Project project = project(1);
		NormalTask task = (NormalTask) project.getTaskList().iterator().next();
		task.setName("100001 gaps");
		task.setDuration(120L * 3_600_000L);
		List<TaskSplitInterval> expected = java.util.stream.IntStream.range(0, LARGE)
			.mapToObj(i -> new TaskSplitInterval((2L * i + 1L) * 1000L, (2L * i + 2L) * 1000L)).toList();
		task.restoreTaskSplitIntervals(this, expected);
		Path original = dir.resolve("large-splits.mpo");
		write(project, original);
		byte[] previous = Files.readAllBytes(original);
		var sidecar = MpoFileImporter.readTree(MpoArchives.entries(original).get(MpoFileImporter.TASK_SPLITS_ENTRY));
		var record = sidecar.path("tasks").get(0);
		assertEquals(LARGE, record.path("intervals").size());
		assertEquals(LARGE, record.path("manualIntervals").size());
		NormalTask reopened = (NormalTask) read(original).getTaskOutlineIterator().next();
		assertEquals("100001 gaps", reopened.getName());
		assertEquals(expected, reopened.getTaskSplitIntervals());
		assertEquals(expected, reopened.getManualTaskSplitIntervals());
		assertEquals(List.of(), reopened.getImportedTaskSplitIntervals());
		assertEquals(List.of(), reopened.getLevelingTaskSplitIntervals());
		// Change only the final interval so that a large valid prefix is followed by an overlap.
		// Repair the archive checksums, and require the semantic error rather than any load failure.
		var finalInterval = (tools.jackson.databind.node.ObjectNode) record.path("intervals").get(LARGE - 1);
		finalInterval.put("startOffset", 199_999_500L);
		Path corrupt = dir.resolve("overlap.mpo");
		MpoArchives.rewrite(original, corrupt, MpoFileImporter.TASK_SPLITS_ENTRY,
			MpoFileImporter.jsonBytes((tools.jackson.databind.node.ObjectNode) sidecar));
		IOException failure = assertThrows(IOException.class, () -> read(corrupt));
		assertTrue(failure.getMessage().contains("overlap or are unsorted"), failure.getMessage());
		assertArrayEquals(previous, Files.readAllBytes(original));
	}

	@Test void entriesBeyondWhatAFileCanHoldAreStillRefused() throws Exception {
		Project project = project(0);
		String records = array(TOO_MANY, i -> "0");
		byte[] tasks = entry("tasks", records);
		byte[] assignments = entry("assignments", records);
		byte[] resources = entry("resources", records);
		assertThrows(IOException.class, () -> MpoBaselineProfilesJson.restoreBaselineProfiles(project, tasks));
		assertThrows(IOException.class, () -> MpoAssignmentExactValues.restore(project, assignments, new byte[0]));
		IOException splits = assertThrows(IOException.class,
				() -> MpoTaskExtensionsJson.restoreAssignmentLevelingSplits(project, assignments));
		assertEquals("Invalid mpo assignment leveling split data", splits.getMessage());
		IOException exact = assertThrows(IOException.class,
				() -> MpoTaskExtensionsJson.restoreResourceExactValues(project, resources));
		assertEquals("Invalid MPO exact resource values", exact.getMessage());
		IOException calendar = assertThrows(IOException.class, () -> MpoCalendarJson.readCalendar(
				MpoFileImporter.readTree("{\"name\":\"c\",\"week\":[0,0,0,0,0,0,0],\"exceptions\":" + records
						+ ",\"workWeeks\":[],\"recurringExceptions\":[]}")));
		assertTrue(calendar.getMessage().endsWith("calendar"), calendar.getMessage());
	}

	@Test void savingAnOverlongBufferHistoryEntryFailsAndKeepsThePreviousFile() throws Exception {
		Project project = project(1);
		Path file = dir.resolve("history.mpo");
		write(project, file);
		byte[] previous = Files.readAllBytes(file);
		history(project).add(point("x".repeat(70_000)));

		IOException failure = assertThrows(IOException.class, () -> write(project, file));

		assertTrue(failure.getMessage().contains("CCPM history entry is too large"), failure.getMessage());
		assertArrayEquals(previous, Files.readAllBytes(file));
	}

	@Test void savingMoreAvailabilityRowsThanCanBeReadFails() throws Exception {
		Project project = project(0);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName("Crane");
		long day = 24L * 3_600_000;
		long first = Instant.parse("2030-06-03T00:00:00Z").toEpochMilli();
		for (int row = 0; row < 10_001; row++)
			((Availability) resource.getAvailabilityTable().newValueObject(first + row * day)).setMaximumUnits(1d / 3d);

		IOException failure = assertThrows(IOException.class, () -> MpoTaskExtensionsJson
				.resourceExactValuesJson(project, java.util.Map.of(resource.getUniqueId(), 1L)));

		assertTrue(failure.getMessage().contains("availability rows"), failure.getMessage());
	}

	private static CriticalChainBufferHistory history(Project project) {
		return project.getOrCreateTransientDocumentState(CriticalChainBufferHistory.class, CriticalChainBufferHistory::new);
	}

	private static CriticalChainBufferHistory.Point point(String actorName) {
		return new CriticalChainBufferHistory.Point(UUID.randomUUID(), Instant.parse("2030-06-03T08:00:00Z"),
				"actor", actorName, 0d, 0d, "GREEN", "");
	}

	private Project project(int tasks) throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("limits", undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		project.setName("limits");
		opened.open(project);
		for (int i = 0; i < tasks; i++) project.createScriptedTask().setName("T" + i);
		return project;
	}

	private static void write(Project project, Path file) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
	}

	private Project read(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		return opened.open(reader.getProject());
	}

	private static String array(int count, IntFunction<String> record) {
		StringBuilder result = new StringBuilder("[");
		for (int i = 0; i < count; i++) result.append(i == 0 ? "" : ",").append(record.apply(i));
		return result.append(']').toString();
	}

	private static byte[] entry(String name, String records) {
		return ("{\"version\":1,\"" + name + "\":" + records + "}").getBytes(StandardCharsets.UTF_8);
	}
}
