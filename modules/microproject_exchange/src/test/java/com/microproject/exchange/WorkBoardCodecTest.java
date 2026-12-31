/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.datatype.Duration;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.workboard.WorkBoardData;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;


import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Codec and MPO round-trip coverage for daily-management data (#4060). */
class WorkBoardCodecTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path directory;

	private static WorkBoardData sample(long projectId) {
		return new WorkBoardData(projectId,
				List.of(new WorkBoardData.Column("col-todo", "未着手", true, 2),
						new WorkBoardData.Column("col-doing", "進行中", true, 0),
						new WorkBoardData.Column("col-empty", "", false, null)),
				List.of(11L, 12L),
				List.of("name", "finish", "進捗", "labels", "assignee"),
				List.of(new WorkBoardData.TodayList(7L, 20_640L, List.of(12L, 11L)),
						new WorkBoardData.TodayList(8L, 20_641L, List.of())),
				List.of(new WorkBoardData.TaskDetails(11L, "col-doing", List.of("label-1", "label-2"),
						List.of(new WorkBoardData.ChecklistItem("check-1", "設計レビュー", true),
								new WorkBoardData.ChecklistItem("check-2", "", false))),
						new WorkBoardData.TaskDetails(12L, "", List.of(), List.of())),
				List.of(new WorkBoardData.Label("label-1", "重要", "#ff0000"),
						new WorkBoardData.Label("label-2", "", "#000000")),
				List.of(new WorkBoardData.Sprint("sprint-1", "第1スプリント", MONDAY, MONDAY + 14L * 24L * HOUR,
						List.of(11L, 12L))),
				List.of(new WorkBoardData.Actual(11L, "sprint-1", 8L * HOUR, 4L * HOUR, false, 0L),
						new WorkBoardData.Actual(12L, "", 0L, 0L, true, MONDAY + 2L * HOUR)),
				List.of(new WorkBoardData.Goal("goal-1", "リリース準備", List.of(11L))),
				List.of(new WorkBoardData.Comment("comment-1", 11L, 7L, "確認をお願いします", MONDAY,
						List.of(7L, 8L), List.of("attachment-1")),
						new WorkBoardData.Comment("comment-2", 12L, 8L, "", MONDAY + HOUR, List.of(), List.of())),
				List.of(new WorkBoardData.Attachment("attachment-1", "仕様書.pdf", "docs/仕様書.pdf"),
						new WorkBoardData.Attachment("attachment-2", "", "")),
				List.of(new WorkBoardData.HistoryEntry("history-1", 11L, MONDAY, "名前", "旧名称", "設計レビュー")));
	}

	@Test
	void roundTripsIdsOrderJapaneseAndEmptyValuesDeterministically() throws Exception {
		WorkBoardData source = sample(741852963L);
		byte[] encoded = WorkBoardCodec.write(source);
		assertArrayEquals(encoded, WorkBoardCodec.write(source));
		String text = new String(encoded, StandardCharsets.UTF_8);
		assertTrue(text.contains("設計レビュー"), "Japanese text is stored without replacement");
		assertTrue(text.contains("\"name\":\"\""), "empty strings stay empty");
		assertFalse(text.contains("\\u"), "Japanese is not escaped");
		assertEquals(source, WorkBoardCodec.read(encoded));
	}

	@Test
	void rejectsUnsupportedOrDanglingData() throws Exception {
		WorkBoardData source = sample(1L);
		byte[] encoded = WorkBoardCodec.write(source);
		ObjectMapper mapper = new ObjectMapper();

		ObjectNode wrongVersion = (ObjectNode) mapper.readTree(encoded);
		wrongVersion.put("version", 2);
		assertThrows(IOException.class, () -> WorkBoardCodec.read(mapper.writeValueAsBytes(wrongVersion)));

		ObjectNode danglingLabel = (ObjectNode) mapper.readTree(encoded);
		((ObjectNode) danglingLabel.get("tasks").get(0)).putArray("labelIds").add("missing");
		assertThrows(IOException.class, () -> WorkBoardCodec.read(mapper.writeValueAsBytes(danglingLabel)));

		ObjectNode danglingAttachment = (ObjectNode) mapper.readTree(encoded);
		((ObjectNode) danglingAttachment.get("comments").get(0)).putArray("attachmentIds").add("missing");
		assertThrows(IOException.class, () -> WorkBoardCodec.read(mapper.writeValueAsBytes(danglingAttachment)));

		ObjectNode danglingSprint = (ObjectNode) mapper.readTree(encoded);
		((ObjectNode) danglingSprint.get("actuals").get(0)).put("sprintId", "missing");
		assertThrows(IOException.class, () -> WorkBoardCodec.read(mapper.writeValueAsBytes(danglingSprint)));

		ObjectNode duplicateId = (ObjectNode) mapper.readTree(encoded);
		((ObjectNode) duplicateId.get("columns").get(1)).put("id", "col-todo");
		assertThrows(IOException.class, () -> WorkBoardCodec.read(mapper.writeValueAsBytes(duplicateId)));

		ObjectNode zeroTask = (ObjectNode) mapper.readTree(encoded);
		((ObjectNode) zeroTask.get("comments").get(0)).put("taskId", 0);
		assertThrows(IOException.class, () -> WorkBoardCodec.read(mapper.writeValueAsBytes(zeroTask)));

		ObjectNode unknownField = (ObjectNode) mapper.readTree(encoded);
		unknownField.put("extra", true);
		assertThrows(IOException.class, () -> WorkBoardCodec.read(mapper.writeValueAsBytes(unknownField)));

		assertThrows(IOException.class, () -> WorkBoardCodec.read(new byte[0]));
		assertThrows(IOException.class, () -> WorkBoardCodec.write(null));
	}

	@Test
	void oldFixtureWithoutWorkBoardEntryOpensWithDefaults() throws Exception {
		Path fixture = Path.of("testdata", "mpo", "v024-1265-previous-writer.mpo");
		byte[] original = Files.readAllBytes(fixture);
		assertNull(archiveEntry(fixture, WorkBoardCodec.ENTRY), "old fixture has no work board entry");
		Project project = open(fixture);
		assertNull(project.findWorkBoardData(), "no entry keeps the defaults without a model state");
		WorkBoardData defaults = project.getWorkBoardData();
		assertTrue(defaults.isEmpty());
		assertEquals(project.getUniqueId(), defaults.projectId());
		Path copy = directory.resolve("old-defaults.mpo");
		save(project, copy);
		assertNull(archiveEntry(copy, WorkBoardCodec.ENTRY), "defaults do not create an entry");
		assertArrayEquals(original, Files.readAllBytes(fixture), "opening an old fixture leaves it unchanged");
	}

	@Test
	void saveAsReloadKeepsWorkBoardDataAndSchedule() throws Exception {
		Project project = boardProject();
		List<String> scheduleBefore = schedule(project);
		assertNull(project.findWorkBoardData());
		Path oldFile = directory.resolve("without-board.mpo");
		save(project, oldFile);
		assertNull(archiveEntry(oldFile, WorkBoardCodec.ENTRY));
		byte[] oldBytes = Files.readAllBytes(oldFile);

		WorkBoardData data = sample(project.getUniqueId());
		project.setWorkBoardData(data);
		assertEquals(scheduleBefore, schedule(project), "setting board data does not edit the plan");
		Path newFile = directory.resolve("with-board.mpo");
		save(project, newFile);
		assertNotNull(archiveEntry(newFile, WorkBoardCodec.ENTRY), "new save writes the work board entry");
		String manifest = new String(archiveEntry(newFile, MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		assertTrue(manifest.contains("path=\"" + WorkBoardCodec.ENTRY + "\""), manifest);

		Project reopened = open(newFile);
		assertEquals(data, reopened.getWorkBoardData());
		assertEquals(scheduleBefore, schedule(reopened), "reopening the board data does not change the schedule");
		assertEquals(data.columns().stream().map(WorkBoardData.Column::id).toList(),
				reopened.getWorkBoardData().columns().stream().map(WorkBoardData.Column::id).toList());
		assertEquals("未着手", reopened.getWorkBoardData().columns().getFirst().name());
		assertEquals("", reopened.getWorkBoardData().columns().get(2).name());
		assertEquals("", reopened.getWorkBoardData().comments().get(1).text());
		assertEquals("", reopened.getWorkBoardData().attachments().get(1).path());

		Path savedAgain = directory.resolve("with-board-again.mpo");
		save(reopened, savedAgain);
		assertEquals(data, open(savedAgain).getWorkBoardData());
		assertArrayEquals(oldBytes, Files.readAllBytes(oldFile), "the earlier file stays unchanged");
		assertNull(open(oldFile).findWorkBoardData(), "the old file without the entry opens with defaults");
	}

	@Test
	void mismatchedProjectIdAndWrongArchiveStayRejected() throws Exception {
		Project project = boardProject();
		project.setWorkBoardData(sample(project.getUniqueId()));
		Path file = directory.resolve("board.mpo");
		save(project, file);
		byte[] before = Files.readAllBytes(file);
		byte[] entry = archiveEntry(file, WorkBoardCodec.ENTRY);
		ObjectNode root = (ObjectNode) new ObjectMapper().readTree(entry);
		root.put("projectId", root.get("projectId").longValue() + 1L);
		Path mismatch = directory.resolve("mismatch.mpo");
		writeArchiveWithEntry(file, mismatch, new ObjectMapper().writeValueAsBytes(root));
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(mismatch.toString());
		assertThrows(IOException.class, reader::importFile);
		assertArrayEquals(before, Files.readAllBytes(file), "a rejected archive leaves sources unchanged");
	}

	private Project boardProject() throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("work-board-round-trip", undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		NormalTask first = (NormalTask) project.createLocalTaskNode(null).getImpl();
		first.setName("設計");
		first.setUniqueId(11L);
		first.getCurrentSchedule().setStart(MONDAY);
		first.setDuration(Duration.millis(8L * HOUR));
		NormalTask second = (NormalTask) project.createLocalTaskNode(null).getImpl();
		second.setName("レビュー");
		second.setUniqueId(12L);
		second.getCurrentSchedule().setStart(MONDAY + 8L * HOUR);
		second.setDuration(Duration.millis(8L * HOUR));
		project.recalculate();
		project.setUniqueId(-741852963L);
		return opened.open(project);
	}

	private static List<String> schedule(Project project) {
		return project.getTaskList().stream()
				.map(task -> task.getUniqueId() + ":" + task.getName() + ":" + task.getStart() + ":"
						+ task.getEnd() + ":" + task.getDuration() + ":" + task.getPercentComplete())
				.toList();
	}

	private static byte[] archiveEntry(Path file, String name) throws IOException {
		try (ZipFile archive = new ZipFile(file.toFile(), StandardCharsets.UTF_8)) {
			var entry = archive.getEntry(name);
			if (entry == null) return null;
			try (var input = archive.getInputStream(entry)) { return input.readAllBytes(); }
		}
	}

	private static void writeArchiveWithEntry(Path source, Path target, byte[] body) throws Exception {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		try (ZipFile archive = new ZipFile(source.toFile(), StandardCharsets.UTF_8)) {
			var names = archive.entries();
			while (names.hasMoreElements()) {
				var entry = names.nextElement();
				try (var input = archive.getInputStream(entry)) { entries.put(entry.getName(), input.readAllBytes()); }
			}
		}
		entries.put(WorkBoardCodec.ENTRY, body);
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		java.util.regex.Pattern checksum = java.util.regex.Pattern.compile(
				"(<entry\\s+path=\"" + java.util.regex.Pattern.quote(WorkBoardCodec.ENTRY)
						+ "\"\\s+sha256=\")[0-9a-f]+(\"\\s*/>)");
		java.util.regex.Matcher match = checksum.matcher(manifest);
		assertTrue(match.find(), "manifest contains the work board checksum");
		entries.put(MpoFileImporter.MANIFEST_ENTRY,
				match.replaceFirst("$1" + MpoFileImporter.sha256(body) + "$2").getBytes(StandardCharsets.UTF_8));
		try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(target), StandardCharsets.UTF_8)) {
			for (var entry : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
				zip.closeEntry();
			}
		}
	}

	private static void save(Project project, Path file) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		assertNotNull(writer.getCommittedNativeArchive());
		assertTrue(writer.markSavedAfterConfirmation(project));
	}

	private Project open(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		return opened.open(reader.getProject());
	}
}
