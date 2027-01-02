/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectStreamClass;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import com.microproject.model.task.Project;
import com.microproject.model.task.ProgressLineSettings;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.OperationLog;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.BaselineRollupOptions;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.model.task.Task;
import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.gantt.GanttDrawings;
import com.microproject.view.network.PertManualPositions;
import com.microproject.model.task.TaskSplitInterval;
import com.microproject.model.task.TaskModeService;
import com.microproject.model.task.TaskProgressService;
import com.microproject.model.task.RespectLinksService;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.ScheduleDiagnosticsService;
import com.microproject.model.task.UpdateProjectRequest;
import com.microproject.command.UpdateProjectCommand;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.resource.TeamPlannerService;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.testsupport.ProjectInvariants;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.node.NodeFactory;
import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.model.format.SheetColumnWraps;
import com.microproject.model.format.SheetTextFormat;
import com.microproject.model.format.SheetTextStyleCategory;
import com.microproject.model.format.SheetTextStyles;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class MpoFileImporterTest {
	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void nativeExternalPredecessorRemainsExternalThroughOrdinarySave(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		verifyNativeExternalPredecessor(dir, null);
	}

	@Test
	void nativeExternalPredecessorKeepsUnopenedFileAfterSaveAs(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		verifyNativeExternalPredecessor(dir, "C:/missing/peer.mpo");
	}

	private void verifyNativeExternalPredecessor(Path dir, String reference) throws Exception {
		Project a = projectForRoundTrip(), b = projectForRoundTrip();
		a.setUniqueId(321);
		b.setUniqueId(888);
		a.setMaster(true);
		b.setMaster(true); // ordinary File/Open sets this on both standalone documents
		Task foreign = firstTask(a), local = firstTask(b), target = b.createScriptedTask();
		foreign.setUniqueId(917);
		foreign.setProjectId(321);
		foreign.setId(87); // the imported placeholder's local row is not 87
		foreign.setExternalProjectFile(reference);
		local.setName("Local");
		local.setUniqueId(5);
		target.setName("Target");
		target.setUniqueId(29);
		target.setMarked(true);
		Path file = dir.resolve("B.mpo");
		DependencyService service = DependencyService.getInstance();
		service.newDependency(local, target, DependencyType.Kind.SS, 0L, this);
		if (reference == null) saveExternalModel(b, file); // the first linked save overwrites an existing MPO
		service.newDependency(foreign, target, DependencyType.Kind.FS, 3_600_000L, this);
		assertSame(foreign, ((Dependency) target.getPredecessorList().findLeft(foreign)).getPredecessor());
		long placeholder = 0;
		for (int pass = 0; pass < 3; pass++) {
			saveExternalModel(b, file);
			String xml = new String(readEntries(Files.readAllBytes(file)).get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
			assertTrue(xml.contains("<CrossProject>1</CrossProject>"));
			assertTrue(xml.contains("<CrossProjectName>" + (reference == null ? "321" : reference) + "\\87</CrossProjectName>"));
			b = load(file.toFile());
			b.setMaster(true);
			Task reloaded = findByName(b, "Target");
			assertTrue(reloaded.isMarked());
			assertFalse(findByName(b, "Local").isMarked());
			assertEquals(2, reloaded.getPredecessorList().size());
			var external = b.getTaskList().stream().filter(Task::isExternal).toList();
			assertEquals(1, external.size());
			Task unresolved = external.getFirst();
			if (pass == 0) placeholder = unresolved.getUniqueId();
			assertEquals(placeholder, unresolved.getUniqueId());
			assertTrue(unresolved.isReadOnly());
			assertEquals(reference, unresolved.getExternalProjectFile());
			if (pass == 0) {
				Task unrelated = a.createScriptedTask();
				unrelated.setName("Wrong endpoint");
				unrelated.setUniqueId(placeholder); // synthetic UID collides with an unrelated real row
				unrelated.setProjectId(a.getUniqueId());
				if (reference != null) a.setFileName(reference);
			}
			if (pass == 1) b.handleExternalTasks(a, true, false);
			else a.handleExternalTasks(b, true, false);
			assertSame(unresolved, ((Dependency) reloaded.getPredecessorList().findLeft(unresolved)).getPredecessor());
			assertEquals(reference == null ? 321L : 0L, unresolved.getProjectId());
			var incoming = (Dependency) reloaded.getPredecessorList().findLeft(unresolved);
			assertSame(incoming, unresolved.getSuccessorList().findRight(reloaded));
			assertEquals(DependencyType.Kind.FS, incoming.getDependencyKind());
			assertEquals(3_600_000L, incoming.getLag());
			var sameFile = (Dependency) reloaded.getPredecessorList().findLeft(findByName(b, "Local"));
			assertEquals(DependencyType.Kind.SS, sameFile.getDependencyKind());
			assertEquals(2, b.getTaskList().stream().filter(task -> !task.isExternal()).count());
			if (reference != null && pass == 0) file = dir.resolve("B copy.mpo");
		}

		b.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow().setProjectId(123456);
		assertUntouchedOnRefusal(b, file);
	}

	/** Issue #2374: a reloaded FS link to an unopened document keeps the successor where the link put it. */
	@Test
	void externalFinishToStartLinkKeepsItsSuccessorThroughReloadAndRecalculate(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		long projectStart = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		Project a = projectForRoundTrip(), b = projectForRoundTrip();
		a.setStartDate(projectStart);
		b.setStartDate(projectStart);
		a.setUniqueId(321);
		b.setUniqueId(888);
		a.setMaster(true);
		b.setMaster(true);
		NormalTask foreign = (NormalTask) firstTask(a);
		NormalTask target = (NormalTask) firstTask(b);
		foreign.setUniqueId(917);
		foreign.setProjectId(321);
		foreign.setId(1);
		foreign.setDuration(day);
		target.setName("Target");
		target.setUniqueId(29);
		target.setDuration(day);
		a.recalculate();
		DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, 3_600_000L, this);
		b.recalculate();
		long foreignStart = foreign.getStart(), foreignFinish = foreign.getEnd();
		long targetStart = target.getStart(), targetFinish = target.getEnd();
		assertTrue(targetStart > foreignFinish, "the link must place the target after the foreign finish");
		Path file = dir.resolve("B.mpo");
		for (int pass = 0; pass < 2; pass++) {
			saveExternalModel(b, file);
			b = load(file.toFile());
			b.setMaster(true);
			Task reloaded = findByName(b, "Target");
			Task placeholder = b.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow();
			String evidence = "pass " + pass + ": placeholder " + java.time.Instant.ofEpochMilli(placeholder.getStart())
				+ ".." + java.time.Instant.ofEpochMilli(placeholder.getEnd()) + ", target "
				+ java.time.Instant.ofEpochMilli(reloaded.getStart()) + ".." + java.time.Instant.ofEpochMilli(reloaded.getEnd());
			assertEquals(targetStart, reloaded.getStart(), "reload keeps the saved schedule; " + evidence);
			b.recalculate();
			evidence += " -> after recalculate target " + java.time.Instant.ofEpochMilli(reloaded.getStart());
			assertEquals(foreignStart, placeholder.getStart(), evidence);
			assertEquals(foreignFinish, placeholder.getEnd(), evidence);
			assertEquals(targetStart, reloaded.getStart(), "recalculation may not move the FS successor earlier; " + evidence);
			assertEquals(targetFinish, reloaded.getEnd(), evidence);
		}
	}

	/** A native file must not be written with more cross-document dates than its reader accepts. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = { -1, 0, 1 })
	void externalPredecessorDatesByteBoundary(int extra, @org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		final int limit = 1024 * 1024;
		final long start = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		final long foreignStart = java.time.Instant.parse("2030-06-10T08:00:00Z").toEpochMilli();
		final long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		Project a = projectForRoundTrip(), b = projectForRoundTrip();
		a.setUniqueId(321); b.setUniqueId(888);
		a.setStartDate(foreignStart); b.setStartDate(start);
		a.setMaster(true); b.setMaster(true);
		NormalTask target = (NormalTask) firstTask(b);
		target.setName("Target"); target.setUniqueId(29); target.setDuration(day);
		Path file = dir.resolve("B.mpo");
		saveExternalModel(b, file);
		// Many links to unopened document rows; path components contain Japanese text
		// and stay within 255 characters. Byte count, not UTF-16 length, controls the entry.
		String pathPrefix = "C:/" + ("界".repeat(80) + "/").repeat(105);
		NormalTask last = null;
		for (int row = 1; row <= 41; row++) {
			NormalTask foreign = row == 1 ? (NormalTask) firstTask(a) : (NormalTask) a.createScriptedTask();
			foreign.setName("Foreign " + row);
			foreign.setUniqueId(917 + row);
			foreign.setProjectId(321);
			foreign.setId(row);
			foreign.setExternalProjectFile(pathPrefix + "peer.mpo");
			foreign.setDuration(day);
			DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, 0L, this);
			last = foreign;
		}
		a.recalculate(); b.recalculate();
		byte[] initial = MpoExternalPredecessors.captureDates(b);
		int padding = limit + extra - initial.length;
		assertTrue(padding > 0 && padding < 20000, "fixture must start just below the entry limit: " + initial.length);
		String extraPath = ("a".repeat(120) + "/").repeat(padding / 121) + "a".repeat(padding % 121);
		last.setExternalProjectFile(pathPrefix + extraPath + "peer.mpo");
		long savedStart = last.getStart(), savedFinish = last.getEnd();
		if (extra > 0) {
			assertUntouchedOnRefusal(b, file);
			IOException refusal = assertThrows(IOException.class, () -> MpoExternalPredecessors.captureDates(b));
			assertEquals("MPO external predecessor dates exceed " + limit + " bytes: " + (limit + extra),
				refusal.getMessage());
			return;
		}
		long targetStart = target.getStart(), targetFinish = target.getEnd();
		assertEquals(limit + extra, MpoExternalPredecessors.captureDates(b).length);
		saveExternalModel(b, file);
		assertEquals(limit + extra, readEntries(Files.readAllBytes(file)).get(MpoExternalPredecessors.DATES_ENTRY).length);
		Project reloaded = load(file.toFile());
		reloaded.recalculate();
		Task reopenedTarget = findByName(reloaded, "Target");
		assertEquals(targetStart, reopenedTarget.getStart());
		assertEquals(targetFinish, reopenedTarget.getEnd());
		var predecessors = reloaded.getTaskList().stream().filter(Task::isExternal).toList();
		assertEquals(41, predecessors.size());
		for (Task placeholder : predecessors) {
			assertEquals(savedStart, placeholder.getStart());
			assertEquals(savedFinish, placeholder.getEnd());
		}
	}

	/** Issue #3345: saved dates that cannot be read must stop the opening, not move the successors. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = { -1, 0, 1 })
	void openingRefusesExternalPredecessorDatesBeyondTheByteLimit(int extra,
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		long projectStart = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		long foreignStart = java.time.Instant.parse("2030-06-10T08:00:00Z").toEpochMilli();
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		Project a = projectForRoundTrip(), b = projectForRoundTrip();
		a.setUniqueId(321); b.setUniqueId(888);
		a.setStartDate(foreignStart); b.setStartDate(projectStart);
		a.setMaster(true); b.setMaster(true);
		NormalTask foreign = (NormalTask) firstTask(a), target = (NormalTask) firstTask(b);
		foreign.setUniqueId(918); foreign.setProjectId(321); foreign.setId(1);
		foreign.setExternalProjectFile("C:/peer.mpo");
		foreign.setDuration(day); target.setName("Target"); target.setDuration(day);
		DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, 0L, this);
		a.recalculate(); b.recalculate();
		long targetStart = target.getStart(), targetFinish = target.getEnd();
		long savedForeignStart = foreign.getStart(), savedForeignFinish = foreign.getEnd();
		Path saved = dir.resolve("B.mpo"), padded = dir.resolve("padded.mpo");
		saveExternalModel(b, saved);
		byte[] dates = readEntries(Files.readAllBytes(saved)).get(MpoExternalPredecessors.DATES_ENTRY);
		byte[] spaces = java.util.Arrays.copyOf(dates, 1024 * 1024 + extra);
		java.util.Arrays.fill(spaces, dates.length, spaces.length, (byte) ' ');
		MpoArchives.rewrite(saved, padded, MpoExternalPredecessors.DATES_ENTRY, spaces);
		if (extra == 0) {
			Path legacy = dir.resolve("legacy.mpo");
			MpoArchives.rewrite(saved, legacy, MpoExternalPredecessors.DATES_ENTRY, null);
			Project legacyProject = load(legacy.toFile());
			assertEquals(1, findByName(legacyProject, "Target").getPredecessorList().size());
		}
		if (extra > 0) {
			byte[] original = Files.readAllBytes(padded);
			Project other = opened.open(projectForRoundTrip());
			Task otherTask = firstTask(other);
			otherTask.setName("Keep this document");
			long otherStart = otherTask.getStart(), otherFinish = otherTask.getEnd();
			Exception refusal = assertThrows(Exception.class, () -> load(padded.toFile()));
			Throwable cause = refusal;
			while (cause.getCause() != null) cause = cause.getCause();
			assertEquals(com.microproject.i18n.Messages.getString("Message.openExternalDates"), cause.getMessage());
			assertArrayEquals(original, Files.readAllBytes(padded));
			assertEquals("Keep this document", otherTask.getName());
			assertEquals(otherStart, otherTask.getStart());
			assertEquals(otherFinish, otherTask.getEnd());
			return;
		}
		Project reloaded = load(padded.toFile());
		for (int pass = 0; pass < 2; pass++) {
			if (pass == 1) reloaded.recalculate();
			Task reopenedTarget = findByName(reloaded, "Target");
			var external = reloaded.getTaskList().stream().filter(Task::isExternal).toList();
			assertEquals(1, external.size());
			Task predecessor = external.getFirst();
			assertEquals(savedForeignStart, predecessor.getStart());
			assertEquals(savedForeignFinish, predecessor.getEnd());
			assertEquals(targetStart, reopenedTarget.getStart());
			assertEquals(targetFinish, reopenedTarget.getEnd());
			assertEquals(1, reopenedTarget.getPredecessorList().size());
			assertNotNull(reopenedTarget.getPredecessorList().findLeft(predecessor));
		}
	}

	/** Issue #3345: a link without saved dates opens with a warning that names it, and saving does not hide the gap. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = { "nothing", "one link", "every link", "one finish", "whole entry" })
	void openingReportsExternalPredecessorsWithoutSavedDates(String missing, @org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		Project a = projectForRoundTrip(), b = projectForRoundTrip();
		a.setUniqueId(321); b.setUniqueId(888);
		a.setStartDate(java.time.Instant.parse("2030-06-10T08:00:00Z").toEpochMilli());
		b.setStartDate(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
		a.setMaster(true); b.setMaster(true);
		for (int row = 1; row <= 2; row++) {
			NormalTask foreign = (NormalTask) (row == 1 ? firstTask(a) : a.createScriptedTask());
			NormalTask target = (NormalTask) (row == 1 ? firstTask(b) : b.createScriptedTask());
			foreign.setUniqueId(917 + row); foreign.setProjectId(321); foreign.setId(row);
			foreign.setExternalProjectFile("C:/peer.mpo");
			foreign.setDuration(day);
			target.setName(row == 1 ? "First" : "Second");
			target.setDuration(day);
			DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, 0L, this);
		}
		a.recalculate(); b.recalculate();
		long firstStart = findByName(b, "First").getStart(), secondStart = findByName(b, "Second").getStart();
		Path saved = dir.resolve("B.mpo"), altered = dir.resolve("altered.mpo"), copy = dir.resolve("copy.mpo");
		saveExternalModel(b, saved);
		var dates = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(
			readEntries(Files.readAllBytes(saved)).get(MpoExternalPredecessors.DATES_ENTRY));
		var links = (tools.jackson.databind.node.ArrayNode) dates.path("links");
		assertEquals(2, links.size());
		assertEquals("C:/peer.mpo\\2", links.get(1).path("reference").asText());
		List<String> expected = switch (missing) {
			case "one link" -> { links.remove(1); yield List.of("Second"); }
			case "every link" -> { links.removeAll(); yield List.of("First", "Second"); }
			case "whole entry" -> List.of("First", "Second"); // an older file, written before the entry existed (#3529)
			case "one finish" -> { ((tools.jackson.databind.node.ObjectNode) links.get(1)).remove("finish"); yield List.of(); }
			default -> List.of();
		};
		MpoArchives.rewrite(saved, altered, MpoExternalPredecessors.DATES_ENTRY,
			"whole entry".equals(missing) ? null : MpoFileImporter.jsonBytes(dates));
		byte[] original = Files.readAllBytes(altered);
		if ("one finish".equals(missing)) {
			Throwable cause = assertThrows(Exception.class, () -> load(altered.toFile()));
			while (cause.getCause() != null) cause = cause.getCause();
			assertEquals(com.microproject.i18n.Messages.getString("Message.openExternalDates"), cause.getMessage());
			assertArrayEquals(original, Files.readAllBytes(altered));
			return;
		}

		Project reloaded = load(altered.toFile());
		assertMissingDatesWarning(expected, reloaded);
		assertArrayEquals(original, Files.readAllBytes(altered));
		assertEquals(firstStart, findByName(reloaded, "First").getStart(), "opening keeps the saved schedule");
		assertEquals(secondStart, findByName(reloaded, "Second").getStart(), "opening keeps the saved schedule");
		reloaded.setMaster(true);
		saveExternalModel(reloaded, copy);
		Project again = load(copy.toFile());
		assertMissingDatesWarning(expected, again);
		assertEquals(2 - expected.size(), MpoFileImporter.readTree(readEntries(Files.readAllBytes(copy))
			.get(MpoExternalPredecessors.DATES_ENTRY)).path("links").size(), "a made-up position is not saved as a date");
		again.recalculate();
		// Only the successor of a predecessor without dates moves, which is what the warning says.
		for (String name : List.of("First", "Second")) {
			long before = "First".equals(name) ? firstStart : secondStart, after = findByName(again, name).getStart();
			assertEquals(1, findByName(again, name).getPredecessorList().size());
			if (expected.contains(name)) assertTrue(after < before, name + " moved to " + java.time.Instant.ofEpochMilli(after));
			else assertEquals(before, after, name);
		}
	}

	private static void assertMissingDatesWarning(List<String> successors, Project opened) {
		var warnings = opened.takeLoadWarnings();
		if (successors.isEmpty()) {
			assertEquals(List.of(), warnings);
			return;
		}
		assertEquals(1, warnings.size(), warnings::toString);
		String heading = com.microproject.i18n.Messages.format("Message.externalDatesMissing", successors.size()) + "\n";
		assertTrue(warnings.getFirst().startsWith(heading), warnings::toString);
		List<String> lines = warnings.getFirst().substring(heading.length()).lines().toList();
		assertEquals(successors.size(), lines.size(), warnings::toString);
		for (int i = 0; i < successors.size(); i++) {
			String row = "First".equals(successors.get(i)) ? "C:/peer.mpo\\1" : "C:/peer.mpo\\2";
			assertTrue(lines.get(i).contains(successors.get(i)) && lines.get(i).contains(row), lines.get(i));
		}
	}

	/** Issue #3345: a document saved after a reopening also has the dates in its task schedules, so nothing is missing. */
	@Test
	void savedTaskScheduleFillsAMissingExternalPredecessorDate(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		Project a = projectForRoundTrip(), b = projectForRoundTrip();
		a.setUniqueId(321); b.setUniqueId(888);
		a.setStartDate(java.time.Instant.parse("2030-06-10T08:00:00Z").toEpochMilli());
		b.setStartDate(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
		a.setMaster(true); b.setMaster(true);
		NormalTask foreign = (NormalTask) firstTask(a), target = (NormalTask) firstTask(b);
		foreign.setUniqueId(918); foreign.setProjectId(321); foreign.setId(1);
		foreign.setExternalProjectFile("C:/peer.mpo");
		foreign.setDuration(day); target.setName("Target"); target.setDuration(day);
		DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, 0L, this);
		a.recalculate(); b.recalculate();
		long foreignStart = foreign.getStart(), foreignFinish = foreign.getEnd(), targetStart = target.getStart();
		Path first = dir.resolve("first.mpo"), second = dir.resolve("second.mpo"), altered = dir.resolve("altered.mpo"),
			copy = dir.resolve("copy.mpo");
		saveExternalModel(b, first);
		Project reopened = load(first.toFile());
		reopened.setMaster(true);
		saveExternalModel(reopened, second);
		MpoArchives.rewrite(second, altered, MpoExternalPredecessors.DATES_ENTRY,
			"{\"version\":1,\"links\":[]}".getBytes(StandardCharsets.UTF_8));

		Project repaired = load(altered.toFile());
		assertEquals(List.of(), repaired.takeLoadWarnings());
		repaired.setMaster(true);
		saveExternalModel(repaired, copy);
		assertTrue(new String(readEntries(Files.readAllBytes(copy)).get(MpoExternalPredecessors.DATES_ENTRY),
			StandardCharsets.UTF_8).contains(Long.toString(foreignFinish)), "the next save writes the dates again");
		repaired.recalculate();
		Task placeholder = repaired.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow();
		assertEquals(foreignStart, placeholder.getStart());
		assertEquals(foreignFinish, placeholder.getEnd());
		assertEquals(targetStart, findByName(repaired, "Target").getStart());
	}

	/** Issue #3529: a file that an older version reopened and saved has the placeholder at the project start in its
	 * task schedules. That position is made up as well, so it must not pass for a saved date. */
	@Test
	void olderFileSavedAfterAReopeningStillReportsItsExternalPredecessor(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		Project peer = externalPeer(dir.resolve("peer.mpo")), host = externalHost();
		linkToPeer(peer, host);
		long targetStart = findByName(host, "Target").getStart();
		Path first = dir.resolve("first.mpo"), second = dir.resolve("second.mpo"), undated = dir.resolve("undated.mpo"),
			older = dir.resolve("older.mpo"), copy = dir.resolve("copy.mpo");
		saveExternalModel(host, first);
		Project reopened = load(first.toFile());
		reopened.setMaster(true);
		long placeholder = onlyExternal(reopened).getUniqueId();
		saveExternalModel(reopened, second);
		var schedules = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(
			readEntries(Files.readAllBytes(second)).get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		int moved = 0;
		for (var row : schedules.path("tasks")) {
			if (row.path("taskUid").longValue() != placeholder) continue;
			((tools.jackson.databind.node.ObjectNode) row).put("start", HOST_START).put("finish", HOST_START);
			moved++;
		}
		assertEquals(1, moved);
		MpoArchives.rewrite(second, undated, MpoExternalPredecessors.DATES_ENTRY, null);
		MpoArchives.rewrite(undated, older, MpoFileImporter.TASK_SCHEDULES_ENTRY, MpoFileImporter.jsonBytes(schedules));

		for (Path file : List.of(older, copy)) {
			Project opened = load(file.toFile());
			var warnings = opened.takeLoadWarnings();
			assertEquals(1, warnings.size(), warnings::toString);
			assertTrue(warnings.getFirst().contains("Target"), warnings::toString);
			assertEquals(targetStart, findByName(opened, "Target").getStart(), "opening keeps the saved schedule");
			opened.setMaster(true);
			if (file == older) saveExternalModel(opened, copy);
		}
		assertEquals("{\"version\":1,\"links\":[]}", new String(readEntries(Files.readAllBytes(copy))
			.get(MpoExternalPredecessors.DATES_ENTRY), StandardCharsets.UTF_8).replaceAll("\\s", ""));
	}

	/** Issue #3530: masters and files with shared resources keep the link and its dates over every kind of save. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = { "master", "master of the peer", "pool file", "pool id",
		"master, link by project ID", "pool file, link by project ID" })
	void linkedFileKeepsItsExternalPredecessorDatesThroughSaves(String scope,
			@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		Path dir = temporary.toRealPath();
		Project peer = externalPeer(dir.resolve("peer.mpo")), host = linkedHost(scope.split(",")[0], dir);
		// A link made between two open documents names the other project by its ID, not by its file.
		if (scope.endsWith("ID")) firstTask(peer).setExternalProjectFile(null);
		Path file = dir.resolve("host.mpo");
		saveExternalModel(host, file); // the save that adds the link then goes over an existing file, as with Ctrl+S
		linkToPeer(peer, host);
		Task foreign = firstTask(peer);
		long start = foreign.getStart(), finish = foreign.getEnd();
		long targetStart = findByName(host, "Target").getStart(), targetFinish = findByName(host, "Target").getEnd();
		int rows = host.getTaskList().size();
		assertTrue(targetStart >= finish, "the predecessor delays the target");
		saveExternalModel(host, file);
		for (int pass = 0; pass < 3; pass++) {
			String xml = new String(readEntries(Files.readAllBytes(file)).get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
			assertTrue(xml.contains((scope.endsWith("ID") ? "<CrossProjectName>321" : "") + "\\1</CrossProjectName>"),
				"pass " + pass + " keeps the link to the other project");
			Project reopened = load(file.toFile());
			assertEquals(List.of(), reopened.takeLoadWarnings());
			assertEquals(rows, reopened.getTaskList().stream().filter(task -> !task.isExternal()).count(), "pass " + pass);
			assertFalse(MpoExternalPredecessors.preventsAttachment(reopened), "subprojects can still be added to a master");
			for (int recalculation = 0; recalculation < 2; recalculation++) {
				if (recalculation == 1) reopened.recalculate();
				String evidence = "pass " + pass + ", recalculation " + recalculation;
				assertEquals(start, onlyExternal(reopened).getStart(), evidence);
				assertEquals(finish, onlyExternal(reopened).getEnd(), evidence);
				assertEquals(targetStart, findByName(reopened, "Target").getStart(), evidence);
				assertEquals(targetFinish, findByName(reopened, "Target").getEnd(), evidence);
				assertEquals(1, findByName(reopened, "Target").getPredecessorList().size(), evidence);
			}
			reopened.setMaster(true);
			if (pass == 1) file = dir.resolve("copy.mpo");
			saveExternalModel(reopened, file);
		}
	}

	/** Issue #3530: missing dates are reported and unreadable ones refused, as in a standalone file. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({ "master,link", "master,entry", "master,finish",
		"pool file,link", "pool file,entry", "pool file,finish" })
	void linkedFileReportsExternalPredecessorsWithoutSavedDates(String scope, String missing,
			@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		Path dir = temporary.toRealPath();
		Project peer = externalPeer(dir.resolve("peer.mpo")), host = linkedHost(scope, dir);
		linkToPeer(peer, host);
		long targetStart = findByName(host, "Target").getStart();
		Path saved = dir.resolve("host.mpo"), altered = dir.resolve("altered.mpo"), copy = dir.resolve("copy.mpo");
		saveExternalModel(host, saved);
		var dates = (tools.jackson.databind.node.ObjectNode) MpoFileImporter.readTree(
			readEntries(Files.readAllBytes(saved)).get(MpoExternalPredecessors.DATES_ENTRY));
		var links = (tools.jackson.databind.node.ArrayNode) dates.path("links");
		assertEquals(1, links.size());
		if ("link".equals(missing)) links.removeAll();
		if ("finish".equals(missing)) ((tools.jackson.databind.node.ObjectNode) links.get(0)).remove("finish");
		MpoArchives.rewrite(saved, altered, MpoExternalPredecessors.DATES_ENTRY,
			"entry".equals(missing) ? null : MpoFileImporter.jsonBytes(dates));
		if ("finish".equals(missing)) {
			byte[] original = Files.readAllBytes(altered);
			Throwable cause = assertThrows(Exception.class, () -> load(altered.toFile()));
			while (cause.getCause() != null) cause = cause.getCause();
			assertEquals(com.microproject.i18n.Messages.getString("Message.openExternalDates"), cause.getMessage());
			assertArrayEquals(original, Files.readAllBytes(altered));
			return;
		}
		for (Path file : List.of(altered, copy)) {
			Project opened = load(file.toFile());
			var warnings = opened.takeLoadWarnings();
			assertEquals(1, warnings.size(), warnings::toString);
			assertTrue(warnings.getFirst().contains("Target") && warnings.getFirst().contains("peer.mpo\\1"), warnings::toString);
			assertEquals(targetStart, findByName(opened, "Target").getStart(), "opening keeps the saved schedule");
			opened.setMaster(true);
			if (file == altered) saveExternalModel(opened, copy);
			opened.recalculate();
			assertTrue(findByName(opened, "Target").getStart() < targetStart, "this is the move that the warning announces");
		}
	}

	/** Issue #3530: a document that loses its last subproject or its shared pool, or gains one again, can go on
	 * saving over its own file, with its link. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = { "master", "pool file" })
	void linkedFileKeepsSavingWhenItsScopeChanges(String scope, @org.junit.jupiter.api.io.TempDir Path temporary)
			throws Exception {
		Path dir = temporary.toRealPath();
		Path file = dir.resolve("host.mpo");
		Project peer = externalPeer(dir.resolve("peer.mpo")), host = linkedHost(scope, dir);
		linkToPeer(peer, host);
		long targetStart = findByName(host, "Target").getStart();
		saveExternalModel(host, file);
		Project reopened = load(file.toFile());
		reopened.setMaster(true);
		if ("master".equals(scope)) {
			var model = reopened.getTaskModel();
			model.remove(model.search(findSubproject(reopened)), com.microproject.node.model.NodeModel.NORMAL);
		} else {
			reopened.setSharedResourcePoolFile(null);
			reopened.setSharedResourcePoolProjectId(0L);
		}
		assertTrue(MpoExternalPredecessors.isStandalone(reopened));
		for (int save = 0; save < 4; save++) {
			if (save == 2) addLinkedScope(scope, reopened, dir);
			reopened.setNotes("Save " + save);
			saveExternalModel(reopened, file);
			assertEquals(save >= 2, MpoFileImporter.readExternalArchive(file.toFile()).externalLinks() == null);
		}
		Project again = load(file.toFile());
		assertEquals(List.of(), again.takeLoadWarnings());
		assertEquals("Save 3", again.getNotes());
		again.recalculate();
		assertEquals(firstTask(peer).getEnd(), onlyExternal(again).getEnd());
		assertEquals(targetStart, findByName(again, "Target").getStart());
	}

	/** Issue #3530: a blank row below a linked task does not take the UID of the external predecessor, and
	 * a task of this project may have the UID that the predecessor has in the other project. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({ "standalone, true", "master, true", "pool file, true",
		"standalone, false", "master, false", "pool file, false" })
	void externalPredecessorsKeepTheirLinksWhenUidsCompete(String scope, boolean sameUid,
			@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		Path dir = temporary.toRealPath();
		Project host = "standalone".equals(scope) ? externalHost() : linkedHost(scope, dir);
		NormalTask after = (NormalTask) host.createLocalTaskNode(null).getImpl();
		after.setName("After");
		var model = host.getTaskModel();
		var root = model.getHierarchy().getRoot();
		model.add((com.microproject.node.Node) root, NodeFactory.getInstance().createVoidNode(),
			model.getIndexOfChild(root, model.search(after)), com.microproject.node.model.NodeModel.SILENT);
		assignPositiveUniqueIds(host);
		long foreignUid = sameUid ? 1L : taskCount(host) + 1L;
		Project peer = externalPeer(dir.resolve("peer.mpo"));
		firstTask(peer).setUniqueId(foreignUid);
		linkToPeer(peer, host);
		saveExternalModel(host, dir.resolve("first.mpo"));
		assertTrue(new String(readEntries(Files.readAllBytes(dir.resolve("first.mpo"))).get(MpoFileImporter.PROJECT_ENTRY),
			StandardCharsets.UTF_8).contains("<IsNull>1</IsNull>"), "the file has the blank row");

		Project reopened = load(dir.resolve("first.mpo").toFile());
		reopened.setMaster(true);
		assertTrue(onlyExternal(reopened).isExternal());
		Project second = externalPeer(dir.resolve("second.mpo"));
		second.setUniqueId(322);
		firstTask(second).setProjectId(322);
		firstTask(second).setUniqueId(foreignUid);
		linkToPeer(second, reopened);
		saveExternalModel(reopened, dir.resolve("both.mpo"));
		Project both = load(dir.resolve("both.mpo").toFile());
		assertEquals(List.of(), both.takeLoadWarnings());
		assertEquals(2, findByName(both, "Target").getPredecessorList().size());
		var files = new java.util.HashSet<String>();
		for (Object link : findByName(both, "Target").getPredecessorList()) {
			Task predecessor = (Task) ((Dependency) link).getPredecessor();
			files.add(Path.of(predecessor.getExternalProjectFile()).getFileName().toString());
			assertTrue(predecessor.isExternal());
			assertEquals(firstTask(second).getEnd(), predecessor.getEnd());
		}
		assertEquals(java.util.Set.of("peer.mpo", "second.mpo"), files);
	}

	/** Issue #3530: a row whose link was deleted leaves the file, unless the user formatted it. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = { "nothing", "bar", "timeline" })
	void linkedFileCanBeSavedAfterItsExternalLinkIsDeleted(String formatted,
			@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		Path dir = temporary.toRealPath();
		Path file = dir.resolve("host.mpo");
		Project host = linkedHost("pool file", dir);
		linkToPeer(externalPeer(dir.resolve("peer.mpo")), host);
		saveExternalModel(host, file);
		Project reopened = load(file.toFile());
		reopened.setMaster(true);
		Task placeholder = onlyExternal(reopened);
		if ("bar".equals(formatted)) reopened.getGanttBarFormatOverrides().set(
			com.microproject.view.configuration.GanttBarFormatOverrides.STANDARD_VIEW, placeholder.getUniqueId(),
			com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat.automatic().withFillRgb(0x336699));
		if ("timeline".equals(formatted)) placeholder.setDisplayOnTimeline(true);
		DependencyService.getInstance().remove(
			(Dependency) findByName(reopened, "Target").getPredecessorList().iterator().next(), reopened, true);
		saveExternalModel(reopened, file);
		Project again = load(file.toFile());
		assertEquals(0, findByName(again, "Target").getPredecessorList().size());
		assertEquals("nothing".equals(formatted) ? 1 : 2, again.getTaskList().size());
		Task row = again.getTaskList().stream().map(Task.class::cast).filter(task -> !"Target".equals(task.getName())).findFirst().orElse(null);
		if ("timeline".equals(formatted)) assertTrue(row.isDisplayOnTimeline());
		if ("bar".equals(formatted)) assertEquals(0x336699, again.getGanttBarFormatOverrides().get(
			com.microproject.view.configuration.GanttBarFormatOverrides.STANDARD_VIEW, row.getUniqueId()).getMiddleRgb());
	}

	/** Issue #3556: the UID of a placeholder is made up by this document. When the other project opens, a task that
	 * happens to have the same UID must not take over the link, and a save in that state must keep it. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = { "master", "master of the peer", "pool file" })
	void linkedFileKeepsItsExternalPredecessorWhenTheOtherProjectOpens(String scope,
			@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		Path dir = temporary.toRealPath();
		Path file = dir.resolve("host.mpo");
		Project peer = externalPeer(dir.resolve("peer.mpo"));
		firstTask(peer).setUniqueId(1);
		for (int row = 2; row <= 6; row++) {
			Task unrelated = peer.createScriptedTask();
			unrelated.setName("Unrelated " + row);
			unrelated.setUniqueId(row);
		}
		saveExternalModel(peer, dir.resolve("peer.mpo"));
		Project host = linkedHost(scope, dir);
		// The placeholder gets the next UID, which the peer uses for an unrelated task.
		long uid = 1;
		for (Task task : host.getTaskList()) task.setUniqueId(uid++);
		linkToPeer(peer, host);
		long start = firstTask(peer).getStart(), finish = firstTask(peer).getEnd();
		long targetStart = findByName(host, "Target").getStart();
		saveExternalModel(host, file);
		for (int pass = 0; pass < 2; pass++) {
			Project reopened = load(file.toFile());
			Task placeholder = onlyExternal(reopened);
			File other = new File(placeholder.getExternalProjectFile());
			Project openedPeer = load(other);
			openedPeer.setFileName(other.getAbsolutePath());
			Task sameUid = openedPeer.findByUniqueId(placeholder.getUniqueId());
			assertNotNull(sameUid, "the other project has a task with the made-up UID");
			assertNotEquals("Foreign", sameUid.getName());
			reopened.handleExternalTasks(openedPeer, true, false);
			openedPeer.handleExternalTasks(reopened, true, false);
			reopened.recalculate();
			assertSame(placeholder, onlyExternal(reopened));
			assertSame(placeholder, ((Dependency) findByName(reopened, "Target").getPredecessorList().iterator().next()).getPredecessor());
			assertEquals(start, placeholder.getStart());
			assertEquals(finish, placeholder.getEnd());
			assertEquals(targetStart, findByName(reopened, "Target").getStart());
			reopened.setMaster(true);
			file = dir.resolve("copy" + pass + ".mpo");
			saveExternalModel(reopened, file);
			assertTrue(new String(readEntries(Files.readAllBytes(file)).get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8)
				.contains("\\1</CrossProjectName>"), "the link still names the row it was made to");
		}
	}

	private static final long HOST_START = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();

	/** Issue #3566: the rows of an opened subproject are not written to content.xml of the master, so they may not
	 * take the task identities of the rows below the subproject. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({ "false,false,false", "false,false,true", "true,false,true", "false,true,false",
		"false,true,true", "true,true,true" })
	void savingWithAnOpenedSubprojectKeepsTheRowsBelowIt(boolean sameUids, boolean sharedPool, boolean decorated,
			@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		Path dir = temporary.toRealPath();
		var singleton = ProjectFactory.class.getDeclaredField("projectFactory");
		singleton.setAccessible(true);
		Object previousFactory = singleton.get(null);
		var factory = ProjectFactory.createInstance();
		singleton.set(null, factory);
		try {
			long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
			Project child = projectForRoundTrip();
			child.setUniqueId(4201L);
			child.setStartDate(HOST_START);
			NormalTask childFirst = (NormalTask) firstTask(child);
			childFirst.setName("Child first");
			childFirst.setUniqueId(101);
			NormalTask childSecond = (NormalTask) child.createScriptedTask();
			childSecond.setName("Child second");
			childSecond.setUniqueId(102);
			childSecond.setMarked(true);
			child.getGanttBarFormatOverrides().set(
				com.microproject.view.configuration.GanttBarFormatOverrides.STANDARD_VIEW, childSecond.getUniqueId(),
				com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat.automatic().withFillRgb(0xCC6633));
			DependencyService.getInstance().newDependency(childFirst, childSecond, DependencyType.Kind.SS, 0L, this);
			child.recalculate();
			Path childFile = dir.resolve("child.mpo");
			child.setFileName(childFile.toString());
			saveExternalModel(child, childFile);
			byte[] originalChildBytes = Files.readAllBytes(childFile);
			factory.addProject(child, false, false);

			Project master = projectForRoundTrip();
			master.setUniqueId(888L);
			master.setStartDate(HOST_START);
			master.setMaster(true);
			master.setFileName(dir.resolve("master.mpo").toString());
			factory.addProject(master, false, false);
			firstTask(master).setName("Above");
			firstTask(master).setUniqueId(100);
			DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
			reference.setSubprojectFile(childFile.toString());
			master.connectTask(reference);
			var referenceNode = NodeFactory.getInstance().createNode(reference);
			master.addToDefaultOutline(null, referenceNode);
			NormalTask one = (NormalTask) master.createScriptedTask();
			one.setName("Below one");
			one.setUniqueId(sameUids ? 101 : 201);
			one.setDuration(2 * day);
			NormalTask two = (NormalTask) master.createScriptedTask();
			two.setName("Below two");
			two.setUniqueId(sameUids ? 102 : 202);
			two.setDuration(3 * day);
			two.setMarked(decorated);
			two.setFontBold(decorated);
			if (decorated) master.getGanttBarFormatOverrides().set(
				com.microproject.view.configuration.GanttBarFormatOverrides.STANDARD_VIEW, two.getUniqueId(),
				com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat.automatic().withFillRgb(0x336699));
			DependencyService.getInstance().newDependency(one, two, DependencyType.Kind.FS, 0L, this);
			var split = java.util.List.of(new TaskSplitInterval(14_400_000L, 18_000_000L));
			if (decorated) two.restoreTaskSplitIntervals(this, split);
			if (sharedPool) {
				Path poolFile = dir.resolve("pool.mpo");
				saveExternalModel(projectForRoundTrip(), poolFile);
				master.setSharedResourcePoolFile(poolFile.toString());
			}
			master.recalculate();

			Path closed = dir.resolve("closed.mpo");
			saveExternalModel(master, closed);
			var expected = ownRows(load(closed.toFile()));
			assertEquals(3, expected.size());
			byte[] closedBytes = Files.readAllBytes(closed);
			var closedIdentities = MpoSidecarJson.readTaskIdentities(readEntries(closedBytes)
				.get(MpoFileImporter.TASK_IDENTITIES_ENTRY));
			assertSame(child, factory.openSubproject(master, referenceNode, false));
			assertTrue(childFirst.isInSubproject() || firstTask(child).isInSubproject());
			Path opened = dir.resolve("opened.mpo");
			saveExternalModel(master, opened);
			assertArrayEquals(originalChildBytes, Files.readAllBytes(childFile), "saving the master snapshot must not write the child");
			assertArrayEquals(closedBytes, Files.readAllBytes(closed), "saving the open projection must not rewrite the closed snapshot");
			var openedIdentities = MpoSidecarJson.readTaskIdentities(readEntries(Files.readAllBytes(opened))
				.get(MpoFileImporter.TASK_IDENTITIES_ENTRY));
			assertEquals(closedIdentities, openedIdentities, "the persisted local identity table is independent of the open child");
			Project reopened = load(opened.toFile());
			assertEquals(expected, ownRows(reopened));
			Task belowTwo = findByName(reopened, "Below two");
			assertEquals(decorated, belowTwo.isMarked());
			assertEquals(decorated, belowTwo.isFontBold());
			assertEquals(decorated ? split : java.util.List.of(), ((NormalTask) belowTwo).getTaskSplitIntervals());
			assertEquals(1, belowTwo.getPredecessorList().size());
			var link = (Dependency) belowTwo.getPredecessorList().iterator().next();
			assertSame(findByName(reopened, "Below one"), link.getPredecessor());
			assertEquals(DependencyType.Kind.FS, link.getDependencyKind());
			assertEquals(decorated ? Integer.valueOf(0x336699) : null, reopened.getGanttBarFormatOverrides().get(
				com.microproject.view.configuration.GanttBarFormatOverrides.STANDARD_VIEW, belowTwo.getUniqueId()).getMiddleRgb());
			assertFalse(findByName(reopened, "Below one").isMarked());
			assertEquals(0, findByName(reopened, "Below one").getPredecessorList().size());

			// The opened child saves its own rows, not those of the master around it.
			Path childCopy = dir.resolve("child copy.mpo");
			saveExternalModel(child, childCopy);
			Project savedChild = load(childCopy.toFile());
			assertEquals(java.util.List.of("Child first", "Child second"),
				savedChild.getTaskList().stream().map(Task::getName).toList());
			assertTrue(findByName(savedChild, "Child second").isMarked());
			Task savedSecond = findByName(savedChild, "Child second");
			assertEquals(1, savedSecond.getPredecessorList().size());
			var childLink = (Dependency) savedSecond.getPredecessorList().iterator().next();
			assertSame(findByName(savedChild, "Child first"), childLink.getPredecessor());
			assertEquals(DependencyType.Kind.SS, childLink.getDependencyKind());
			assertEquals(0xCC6633, savedChild.getGanttBarFormatOverrides().get(
				com.microproject.view.configuration.GanttBarFormatOverrides.STANDARD_VIEW, savedSecond.getUniqueId()).getMiddleRgb());
		} finally {
			singleton.set(null, previousFactory);
		}
	}

	private static java.util.List<String> ownRows(Project project) {
		var rows = new java.util.ArrayList<String>();
		project.getTaskOutlineIterator().forEachRemaining(task -> {
			if (!task.isInSubproject() && !(task instanceof DefaultSubProj))
				rows.add(task.getName() + " " + task.getStart() + ".." + task.getEnd() + " " + task.isMarked());
		});
		return rows;
	}

	/** Issue #3583: a second window that saves may not turn a link to another project, known to the merge only by
	 * a UID, into a link to the own task with that UID. Links between own tasks are still merged. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({ "standalone,1", "standalone,2", "master,1", "master,2",
		"pool file,1", "pool file,2" })
	void secondSaveDoesNotReplayALinkToAnotherProjectOnOwnTasks(String scope, int peerTaskUid,
			@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		Path dir = temporary.toRealPath();
		Path file = dir.resolve("a.mpo");
		Project a = projectForRoundTrip();
		a.setUniqueId(321);
		a.setStartDate(HOST_START);
		NormalTask one = (NormalTask) firstTask(a);
		one.setName("One");
		one.setUniqueId(1);
		java.util.List<Task> own = new java.util.ArrayList<>(java.util.List.of(one));
		for (int i = 2; i <= 6; i++) {
			Task task = a.createScriptedTask();
			task.setName("Task " + i);
			task.setUniqueId(i);
			own.add(task);
		}
		for (Task task : own) ((NormalTask) task).setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		DependencyService service = DependencyService.getInstance();
		service.newDependency(own.get(4), own.get(5), DependencyType.Kind.FS, 0L, this);
		// A constraint keeps the file without a saved project start input, which a link to another project drops.
		NormalTask constrained = (NormalTask) own.get(1);
		constrained.setConstraintType(com.microproject.schedule.ConstraintType.SNET);
		constrained.setConstraintDate(HOST_START);
		if (!"standalone".equals(scope)) addLinkedScope(scope, a, dir);
		a.recalculate();
		saveExternalModel(a, file);

		Project first = load(file.toFile()), second = load(file.toFile());
		Project peer = projectForRoundTrip();
		peer.setUniqueId(888);
		Task foreign = firstTask(peer);
		foreign.setUniqueId(peerTaskUid);
		service.newDependency(findByName(first, "One"), foreign, DependencyType.Kind.FS, 0L, this);
		first.recalculate();
		saveExternalModel(first, file);
		var expected = ownRows(load(file.toFile()));

		second.findByUniqueId(2).setName("Renamed in the second window");
		saveExternalModel(second, file);

		Project reopened = load(file.toFile());
		for (String name : java.util.List.of("One", "Renamed in the second window", "Task 3", "Task 4", "Task 5"))
			assertEquals(0, findByName(reopened, name).getPredecessorList().size(), name);
		assertEquals(1, findByName(reopened, "Task 6").getPredecessorList().size());
		assertEquals(expected.stream().map(row -> row.replace("Task 2", "Renamed in the second window")).toList(),
			ownRows(reopened));

		// A link between own tasks is still recorded and can be replayed on the
		// earlier model. The current file merge separately guards exact-lag sidecars.
		Project stale = load(file.toFile());
		var previouslyApplied = MpoExternalMerge.externalOperations(file.toFile()).document().appliedOperationIds();
		service.newDependency(findByName(reopened, "Task 3"), findByName(reopened, "Task 4"), DependencyType.Kind.FS, 0L, this);
		findByName(reopened, "Task 6").getPredecessorList().stream().toList().forEach(
			link -> service.remove((Dependency) link, this, false));
		saveExternalModel(reopened, file);
		var operations = MpoExternalMerge.externalOperations(file.toFile()).document().operations();
		var recorded = operations.stream()
			.filter(operation -> operation.kind().startsWith("dependency."))
			.map(operation -> operation.kind() + " " + operation.payload().get("predecessorLegacyUniqueId") + "-"
				+ operation.payload().get("successorLegacyUniqueId"))
			.toList();
		assertTrue(recorded.contains("dependency.add 3-4"), recorded.toString());
		assertTrue(recorded.contains("dependency.delete 5-6"), recorded.toString());
		assertFalse(recorded.stream().anyMatch(row -> row.endsWith(" 1-1") || row.endsWith(" 1-2")), recorded.toString());
		var expectedAfterLocalLinks = ownRows(load(file.toFile()));
		byte[] latestArchive = Files.readAllBytes(file);
		findByName(stale, "Task 5").setNotes("A separate edit after the local links changed");
		var conflict = assertThrows(MpoConflictRecoveryException.class, () -> saveExternalModel(stale, file));
		assertTrue(conflict.conflicts().stream().anyMatch(value ->
			value.entityId().equals("mpo-sidecar:" + MpoDependencyLags.ENTRY)), conflict.conflicts().toString());
		assertArrayEquals(latestArchive, Files.readAllBytes(file), "the exact-lag conflict must leave the file untouched");
		assertTrue(Files.isRegularFile(conflict.recoveryCopy()));
		assertEquals("A separate edit after the local links changed", findByName(load(conflict.recoveryCopy().toFile()), "Task 5").getNotes());

		// Test the normal replay scope with no file-policy bypass: an independently
		// loaded prior model accepts precisely the own dependency operation records.
		new com.microproject.collaboration.MpoTaskOperationService().apply(stale, operations, previouslyApplied);
		assertEquals(expectedAfterLocalLinks, ownRows(stale));
		assertEquals("A separate edit after the local links changed", findByName(stale, "Task 5").getNotes());
		var newLinks = findByName(stale, "Task 4").getPredecessorList();
		assertEquals(1, newLinks.size());
		var mergedLink = (Dependency) newLinks.iterator().next();
		assertSame(findByName(stale, "Task 3"), mergedLink.getPredecessor());
		assertEquals(DependencyType.Kind.FS, mergedLink.getDependencyKind());
		assertEquals(0, findByName(stale, "Task 6").getPredecessorList().size());
	}

	/** Issue #3567: a link made anew to the opened other project carries newer dates than an old link to the same
	 * task, which still has the dates saved with it. Both successors must follow the newer ones. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({ "standalone,Second,path", "standalone,Target,path",
		"master,Second,path", "master,Target,path", "pool file,Second,path", "pool file,Target,path",
		"standalone,Second,id", "master,Target,id" })
	void aRenewedExternalLinkBringsTheOldOneToItsDates(String scope, String relinked, String reference,
			@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		Path dir = temporary.toRealPath();
		Path file = dir.resolve("host.mpo"), peerFile = dir.resolve("peer.mpo");
		boolean byPath = "path".equals(reference);
		Project peer = externalPeer(peerFile);
		if (!byPath) firstTask(peer).setExternalProjectFile(null);
		Project host = externalHost();
		if (!"standalone".equals(scope)) addLinkedScope(scope, host, dir);
		NormalTask second = (NormalTask) host.createScriptedTask();
		second.setName("Second");
		second.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		linkToPeer(peer, host);
		DependencyService.getInstance().newDependency(firstTask(peer), second, DependencyType.Kind.FS, 0L, this);
		host.recalculate();
		long oldStart = findByName(host, "Target").getStart();
		saveExternalModel(host, file);

		// One date per external task: nothing changes.
		Project reopened = load(file.toFile());
		// File/Open makes independently opened local projects masters. Preserve
		// that desktop mode for the raw exchange test helper.
		reopened.setMaster(true);
		saveExternalModel(reopened, file);
		reopened = load(file.toFile());
		reopened.setMaster(true);
		assertEquals(oldStart, findByName(reopened, "Target").getStart());
		assertEquals(oldStart, findByName(reopened, "Second").getStart());

		peer.setStartDate(java.time.Instant.parse("2030-06-17T08:00:00Z").toEpochMilli());
		peer.recalculate();
		NormalTask foreign = (NormalTask) firstTask(peer);
		foreign.setId(1);
		assertTrue(foreign.getStart() > oldStart);
		Task successor = findByName(reopened, relinked);
		var old = (Dependency) successor.getPredecessorList().iterator().next();
		Task oldPlaceholder = (Task) old.getPredecessor();
		Task unchangedSuccessor = findByName(reopened, "Target".equals(relinked) ? "Second" : "Target");
		var unchangedLink = (Dependency) unchangedSuccessor.getPredecessorList().iterator().next();
		assertSame(oldPlaceholder, unchangedLink.getPredecessor(), "the other existing link still names its old placeholder");
		byte[] peerBytes = Files.readAllBytes(peerFile);
		DependencyService.getInstance().remove(old, this, false);
		DependencyService.getInstance().newDependency(foreign, successor, DependencyType.Kind.FS, 0L, this);
		reopened.recalculate();
		saveExternalModel(reopened, file);
		long inMemory = findByName(reopened, relinked).getStart();
		assertTrue(inMemory > foreign.getEnd() - 1);
		assertEquals(inMemory, unchangedSuccessor.getStart(), "the saved older link also reschedules in memory");
		assertSame(oldPlaceholder, unchangedLink.getPredecessor(), "refresh dates, not the original link object");
		assertSame(foreign, ((Dependency) successor.getPredecessorList().iterator().next()).getPredecessor());
		assertEquals(foreign.getStart(), oldPlaceholder.getStart());
		assertEquals(foreign.getEnd(), oldPlaceholder.getEnd());
		assertArrayEquals(peerBytes, Files.readAllBytes(peerFile), "saving a host must not write its external peer");
		var savedEntries = readEntries(Files.readAllBytes(file));
		var dates = MpoFileImporter.readTree(savedEntries.get(MpoExternalPredecessors.DATES_ENTRY)).path("links");
		assertEquals(1, dates.size(), "one date entry for the shared external reference");
		assertEquals(foreign.getStart(), dates.get(0).path("start").longValue());
		assertEquals(foreign.getEnd(), dates.get(0).path("finish").longValue());
		String expectedReference = (byPath ? peerFile.toString() : "321") + "\\1";
		assertEquals(expectedReference, dates.get(0).path("reference").asText());
		var snapshot = MspdiProjectBoundary.parseSecureDocument(savedEntries.get(MpoFileImporter.PROJECT_ENTRY));
		var xmlLinks = snapshot.getElementsByTagName("CrossProjectName");
		assertEquals(2, xmlLinks.getLength(), "both links remain cross-project in the saved archive");
		for (int i = 0; i < xmlLinks.getLength(); i++)
			assertEquals(expectedReference, xmlLinks.item(i).getTextContent());
		if (!"standalone".equals(scope)) {
			var embedded = savedEntries.entrySet().stream().filter(entry -> entry.getKey().startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX)).toList();
			assertEquals(1, embedded.size(), "the existing embedded linked document must not disappear");
			assertArrayEquals(Files.readAllBytes(dir.resolve("other.mpo")), embedded.getFirst().getValue());
		}
		Project result = load(file.toFile());
		for (int pass = 0; pass < 2; pass++) {
			assertEquals(inMemory, findByName(result, "Target").getStart(), "pass " + pass);
			assertEquals(inMemory, findByName(result, "Second").getStart(), "pass " + pass);
			for (Task placeholder : result.getTaskList().stream().filter(Task::isExternal).toList())
				assertEquals(foreign.getEnd(), placeholder.getEnd(), "pass " + pass);
			result.recalculate();
			if (pass == 0) {
				result.setMaster(true);
				Path copy = dir.resolve("copy.mpo");
				saveExternalModel(result, copy);
				result = load(copy.toFile());
				assertArrayEquals(peerBytes, Files.readAllBytes(peerFile));
			}
		}
	}

	/** A reference has only one wire date entry: different live versions do not identify a unique newer date. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"standalone", "master"})
	void conflictingLiveVersionsOfOneExternalReferenceRefuseBeforeChangingOldDates(String scope,
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Path peerFile = dir.resolve("peer.mpo"), hostFile = dir.resolve("host.mpo");
		Project peerA = externalPeer(peerFile);
		Project host = externalHost();
		if ("master".equals(scope)) addLinkedScope(scope, host, dir);
		for (String name : List.of("Second", "Third")) {
			NormalTask task = (NormalTask) host.createScriptedTask();
			task.setName(name);
			task.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		}
		var service = DependencyService.getInstance();
		linkToPeer(peerA, host);
		service.newDependency(firstTask(peerA), findByName(host, "Second"), DependencyType.Kind.FS, 0L, this);
		service.newDependency(firstTask(peerA), findByName(host, "Third"), DependencyType.Kind.FS, 0L, this);
		host.recalculate();
		saveExternalModel(host, hostFile);

		Project peerB = load(peerFile.toFile());
		Task foreignA = firstTask(peerA), foreignB = firstTask(peerB);
		foreignB.setProjectId(321);
		foreignB.setExternalProjectFile(peerFile.toString());
		peerA.setStartDate(java.time.Instant.parse("2030-06-17T08:00:00Z").toEpochMilli());
		peerB.setStartDate(java.time.Instant.parse("2030-06-24T08:00:00Z").toEpochMilli());
		peerA.recalculate(); peerB.recalculate();
		foreignA.setId(1); foreignB.setId(1);
		assertNotEquals(foreignA.getStart(), foreignB.getStart());

		Project reopened = load(hostFile.toFile());
		reopened.setMaster(true);
		for (var entry : Map.of("Second", foreignA, "Third", foreignB).entrySet()) {
			Task target = findByName(reopened, entry.getKey());
			service.remove((Dependency) target.getPredecessorList().iterator().next(), this, false);
			service.newDependency(entry.getValue(), target, DependencyType.Kind.FS, 0L, this);
		}
		reopened.recalculate();
		Task old = (Task) ((Dependency) findByName(reopened, "Target").getPredecessorList().iterator().next()).getPredecessor();
		long oldStart = old.getStart(), oldFinish = old.getEnd();
		var oldRows = ownRows(reopened);
		byte[] hostBytes = Files.readAllBytes(hostFile), peerBytes = Files.readAllBytes(peerFile);
		var failure = assertThrows(IOException.class, () -> saveExternalModel(reopened, hostFile));
		assertTrue(failure.toString().contains("Message.saveExternalDatesConflict"), failure.toString());
		assertTrue(failure instanceof MpoExternalPredecessors.Refusal);
		String feedback = ((MpoExternalPredecessors.Refusal) failure).userFacingMessage();
		assertEquals(com.microproject.i18n.Messages.getString("Message.saveExternalDatesConflict"), feedback);
		assertNotEquals("Message.saveExternalDatesConflict", feedback);
		assertArrayEquals(hostBytes, Files.readAllBytes(hostFile));
		assertArrayEquals(peerBytes, Files.readAllBytes(peerFile));
		assertEquals(oldRows, ownRows(reopened));
		assertEquals(oldStart, old.getStart());
		assertEquals(oldFinish, old.getEnd());
	}


	/** The initial archive capture cannot choose between two open versions of the same reference either. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void initialCaptureOfTwoLiveVersionsRequiresMatchingDates(boolean matching,
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Path peerFile = dir.resolve("peer.mpo"), hostFile = dir.resolve("host.mpo");
		Project peerA = externalPeer(peerFile), peerB = load(peerFile.toFile());
		Task foreignA = firstTask(peerA), foreignB = firstTask(peerB);
		foreignB.setProjectId(321);
		foreignB.setExternalProjectFile(peerFile.toString());
		peerA.setStartDate(java.time.Instant.parse("2030-06-17T08:00:00Z").toEpochMilli());
		peerB.setStartDate(java.time.Instant.parse(matching ? "2030-06-17T08:00:00Z" : "2030-06-24T08:00:00Z").toEpochMilli());
		peerA.recalculate(); peerB.recalculate();
		foreignA.setId(1); foreignB.setId(1);
		assertEquals(matching, foreignA.getStart() == foreignB.getStart());
		Project host = externalHost();
		NormalTask second = (NormalTask) host.createScriptedTask();
		second.setName("Second");
		second.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		saveExternalModel(host, hostFile);
		byte[] original = Files.readAllBytes(hostFile), peerBytes = Files.readAllBytes(peerFile);
		linkToPeer(peerA, host);
		DependencyService.getInstance().newDependency(foreignB, second, DependencyType.Kind.FS, 0L, this);
		host.recalculate();
		if (matching) {
			saveExternalModel(host, hostFile);
			var dates = MpoFileImporter.readTree(readEntries(Files.readAllBytes(hostFile))
				.get(MpoExternalPredecessors.DATES_ENTRY)).path("links");
			assertEquals(1, dates.size());
			assertEquals(foreignA.getStart(), dates.get(0).path("start").longValue());
			assertEquals(foreignB.getEnd(), dates.get(0).path("finish").longValue());
			Project result = load(hostFile.toFile());
			assertEquals(findByName(result, "Target").getStart(), findByName(result, "Second").getStart());
		} else {
			var failure = assertThrows(IOException.class, () -> saveExternalModel(host, hostFile));
			assertTrue(failure.toString().contains("Message.saveExternalDatesConflict"), failure.toString());
			assertArrayEquals(original, Files.readAllBytes(hostFile));
		}
		assertArrayEquals(peerBytes, Files.readAllBytes(peerFile));
	}


	/** Another project whose only task runs a week after the host starts, saved to {@code file}. */
	private static Project externalPeer(Path file) throws Exception {
		Project peer = projectForRoundTrip();
		peer.setUniqueId(321);
		peer.setMaster(true);
		peer.setStartDate(java.time.Instant.parse("2030-06-10T08:00:00Z").toEpochMilli());
		NormalTask foreign = (NormalTask) firstTask(peer);
		foreign.setName("Foreign");
		foreign.setProjectId(321);
		foreign.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		peer.recalculate();
		saveExternalModel(peer, file);
		foreign.setId(1);
		foreign.setExternalProjectFile(file.toString());
		peer.setFileName(file.toString());
		return peer;
	}

	private static Project externalHost() {
		Project host = projectForRoundTrip();
		host.setUniqueId(888);
		host.setMaster(true);
		host.setStartDate(HOST_START);
		firstTask(host).setName("Target");
		((NormalTask) firstTask(host)).setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		return host;
	}

	private static Project linkedHost(String scope, Path dir) throws Exception {
		Project host = externalHost();
		addLinkedScope(scope, host, dir);
		return host;
	}

	/** Makes {@code host} a master or a user of a shared resource pool. The other files are in {@code dir}. */
	private static void addLinkedScope(String scope, Project host, Path dir) throws Exception {
		Project other = projectForRoundTrip();
		other.setUniqueId("master of the peer".equals(scope) ? 321 : 700);
		Path otherFile = dir.resolve("other.mpo");
		Files.deleteIfExists(otherFile);
		saveExternalModel(other, otherFile);
		switch (scope) {
			case "master" -> addEmbeddedReference(host, other, otherFile.toFile());
			case "master of the peer" -> addEmbeddedReference(host, other, dir.resolve("peer.mpo").toFile());
			case "pool file" -> host.setSharedResourcePoolFile(otherFile.toString());
			case "pool id" -> host.setSharedResourcePoolProjectId(700);
			default -> throw new IllegalArgumentException(scope);
		}
	}

	private void linkToPeer(Project peer, Project host) throws Exception {
		DependencyService.getInstance().newDependency(firstTask(peer), findByName(host, "Target"), DependencyType.Kind.FS, 0L, this);
		host.recalculate();
	}

	private static Task onlyExternal(Project project) {
		var external = project.getTaskList().stream().filter(Task::isExternal).toList();
		assertEquals(1, external.size());
		return external.getFirst();
	}

	/** Issue #3345: a long list of links without saved dates is cut, and the warning says how many are left out. */
	@Test
	void warningAboutMissingExternalDatesListsTenLinks(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project a = projectForRoundTrip(), b = projectForRoundTrip();
		a.setUniqueId(321); b.setUniqueId(888);
		a.setMaster(true); b.setMaster(true);
		Task foreign = firstTask(a);
		foreign.setUniqueId(918); foreign.setProjectId(321); foreign.setId(1);
		for (int i = 1; i <= 12; i++) {
			Task target = i == 1 ? firstTask(b) : b.createScriptedTask();
			target.setName("Target " + i);
			DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, 0L, this);
		}
		Path saved = dir.resolve("B.mpo"), altered = dir.resolve("altered.mpo");
		saveExternalModel(b, saved);
		MpoArchives.rewrite(saved, altered, MpoExternalPredecessors.DATES_ENTRY,
			"{\"version\":1,\"links\":[]}".getBytes(StandardCharsets.UTF_8));
		var warnings = load(altered.toFile()).takeLoadWarnings();
		assertEquals(1, warnings.size(), warnings::toString);
		String heading = com.microproject.i18n.Messages.format("Message.externalDatesMissing", 12) + "\n";
		assertTrue(warnings.getFirst().startsWith(heading), warnings::toString);
		List<String> lines = warnings.getFirst().substring(heading.length()).lines().toList();
		assertEquals(11, lines.size(), warnings::toString);
		assertEquals(com.microproject.i18n.Messages.format("Message.assignmentsNotRestoredMore", 2), lines.getLast());
	}

	/** Issue #3345: a complete child opened from its master file keeps its dates although its links are rewritten. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void rawResavePortableMasterKeepsDatedExternalLink(boolean fileRoute, @org.junit.jupiter.api.io.TempDir Path temporary)
			throws Exception {
		verifyDatedExternalLinkResave(fileRoute, temporary, null);
	}

	@org.junit.jupiter.api.condition.EnabledOnOs({org.junit.jupiter.api.condition.OS.LINUX, org.junit.jupiter.api.condition.OS.MAC})
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void redirectedExtractionResaveKeepsDatedExternalAndNestedSharedPoolLinks(boolean fileRoute,
			@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		try (var redirect = new DisappearingExtractionAlias(temporary)) {
			verifyDatedExternalLinkResave(fileRoute, temporary, redirect);
		}
	}

	private void verifyDatedExternalLinkResave(boolean fileRoute, Path temporary, DisappearingExtractionAlias redirect)
			throws Exception {
		Path dir = temporary.toRealPath();
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		Project peer = projectForRoundTrip(), child = projectForRoundTrip();
		peer.setUniqueId(9202); child.setUniqueId(9201);
		peer.setStartDate(java.time.Instant.parse("2030-06-10T08:00:00Z").toEpochMilli());
		child.setStartDate(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
		peer.setMaster(true); child.setMaster(true);
		Path peerFile = dir.resolve("peer.mpo"), childFile = dir.resolve("child.mpo");
		NormalTask foreign = (NormalTask) firstTask(peer), target = (NormalTask) firstTask(child);
		foreign.setUniqueId(918); foreign.setProjectId(9202); foreign.setId(1);
		foreign.setDuration(day); target.setName("Target"); target.setDuration(day);
		peer.recalculate();
		saveExternalModel(peer, peerFile);
		foreign.setExternalProjectFile(peerFile.toString());
		DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, 0L, this);
		child.recalculate();
		long foreignStart = foreign.getStart(), foreignFinish = foreign.getEnd(), targetStart = target.getStart();
		if (redirect != null) {
			// The child carries a nested copy of its shared pool, also present in the
			// outer master. The second load must still use the outer peer archive.
			child.setSharedResourcePoolFile(peerFile.toString());
			child.setSharedResourcePoolProjectId(peer.getUniqueId());
		}
		saveExternalModel(child, childFile);
		Project master = projectForRoundTrip();
		master.setUniqueId(9200);
		master.setMaster(true);
		addEmbeddedReference(master, child, childFile.toFile());
		addEmbeddedReference(master, peer, peerFile.toFile());
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(master, archive);

		Path masterFile = dir.resolve("initial.mpo");
		Files.write(masterFile, archive.toByteArray());
		Project raw = fileRoute ? load(masterFile.toFile()) : loadFromBytes(archive.toByteArray());
		assertFalse(raw.isMaster());
		var initialChild = findSubprojectForId(raw, 9201);
		var initialPeer = findSubprojectForId(raw, 9202);
		byte[] saved;
		if (fileRoute) {
			Path resaved = dir.resolve("resaved.mpo");
			saveExternalModel(raw, resaved);
			saved = Files.readAllBytes(resaved);
		} else saved = saveProjectBytes(raw);
		assertEquals(2, readEntries(saved).keySet().stream().filter(k -> k.startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX)).count());
		if (redirect != null) redirect.assertArchiveKeys(saved,
			List.of(initialChild.getSubprojectFile(), initialPeer.getSubprojectFile()));
		Files.delete(peerFile); Files.delete(childFile);
		assertTrue(MpoExtractionOwnershipRegistry.close(raw));
		if (redirect != null) redirect.disappear();
		Project reopened = loadFromBytes(saved);
		assertEquals(initialChild.getReferenceId(), findSubprojectForId(reopened, 9201).getReferenceId());
		assertEquals(initialPeer.getReferenceId(), findSubprojectForId(reopened, 9202).getReferenceId());
		Project extracted = load(new File(findSubprojectForId(reopened, 9201).getSubprojectFile()));
		Task placeholder = extracted.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow();
		assertEquals(Path.of(findSubprojectForId(reopened, 9202).getSubprojectFile()).toRealPath(),
			Path.of(placeholder.getExternalProjectFile()).toRealPath(), "the link follows the second extracted peer");
		assertEquals(1, findByName(extracted, "Target").getPredecessorList().size());
		assertEquals(List.of(), extracted.takeLoadWarnings());
		extracted.recalculate();
		assertEquals(foreignStart, placeholder.getStart());
		assertEquals(foreignFinish, placeholder.getEnd());
		assertEquals(targetStart, findByName(extracted, "Target").getStart());
		if (redirect != null) {
			Path restoredPeer = Path.of(findSubprojectForId(reopened, 9202).getSubprojectFile());
			assertEquals(restoredPeer.toRealPath(), Path.of(extracted.getSharedResourcePoolFile()).toRealPath(),
				"the child's shared pool resolves to the same second extracted archive");
			assertEquals(9202L, extracted.getSharedResourcePoolProjectId());
		}
	}

	@Test
	void childOfAPortableMasterKeepsItsExternalPredecessorDates(@org.junit.jupiter.api.io.TempDir Path temporary)
			throws Exception {
		Path dir = temporary.toRealPath();
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		Project peer = projectForRoundTrip(), child = projectForRoundTrip();
		peer.setUniqueId(9202); child.setUniqueId(9201);
		peer.setStartDate(java.time.Instant.parse("2030-06-10T08:00:00Z").toEpochMilli());
		child.setStartDate(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
		peer.setMaster(true); child.setMaster(true);
		Path peerFile = dir.resolve("peer.mpo"), childFile = dir.resolve("child.mpo");
		NormalTask foreign = (NormalTask) firstTask(peer), target = (NormalTask) firstTask(child);
		foreign.setUniqueId(918); foreign.setProjectId(9202); foreign.setId(1);
		foreign.setDuration(day); target.setName("Target"); target.setDuration(day);
		peer.recalculate();
		saveExternalModel(peer, peerFile);
		foreign.setExternalProjectFile(peerFile.toString());
		DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, 0L, this);
		child.recalculate();
		long foreignStart = foreign.getStart(), foreignFinish = foreign.getEnd(), targetStart = target.getStart();
		saveExternalModel(child, childFile);
		Project master = projectForRoundTrip();
		master.setUniqueId(9200);
		master.setMaster(true);
		addEmbeddedReference(master, child, childFile.toFile());
		addEmbeddedReference(master, peer, peerFile.toFile());
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(master, archive);

		Project reopened = loadFromBytes(archive.toByteArray());
		Project extracted = load(new File(findSubprojectForId(reopened, 9201).getSubprojectFile()));
		Task placeholder = extracted.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow();
		assertFalse(peerFile.toString().equals(placeholder.getExternalProjectFile()), "the link follows the extracted peer");
		assertEquals(List.of(), extracted.takeLoadWarnings());
		extracted.recalculate();
		assertEquals(foreignStart, placeholder.getStart());
		assertEquals(foreignFinish, placeholder.getEnd());
		assertEquals(targetStart, findByName(extracted, "Target").getStart());
	}

	/** Issue #2454: an external predecessor that finishes before this project's start cannot pull the successor before it. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(longs = { 0L, 3_600_000L, -3_600_000L })
	void externalPredecessorBeforeTheProjectStartKeepsTheSuccessorAtTheStartThroughReload(long lag,
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		long foreignProjectStart = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		long projectStart = java.time.Instant.parse("2030-07-01T08:00:00Z").toEpochMilli();
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		Project a = projectForRoundTrip(), b = projectForRoundTrip();
		a.setStartDate(foreignProjectStart);
		b.setStartDate(projectStart);
		a.setUniqueId(321);
		b.setUniqueId(888);
		a.setMaster(true);
		b.setMaster(true);
		NormalTask foreign = (NormalTask) firstTask(a);
		NormalTask target = (NormalTask) firstTask(b);
		foreign.setUniqueId(917);
		foreign.setProjectId(321);
		foreign.setId(1);
		foreign.setDuration(2 * day);
		target.setName("Target");
		target.setUniqueId(29);
		target.setDuration(3 * day);
		a.recalculate();
		b.recalculate();
		DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, lag, this);
		b.recalculate();
		long foreignStart = foreign.getStart(), foreignFinish = foreign.getEnd();
		long targetStart = target.getStart(), targetFinish = target.getEnd();
		assertTrue(foreignFinish < projectStart, "the predecessor finishes before the successor's project starts");
		assertEquals(projectStart, targetStart, "the project start bounds the successor before saving");
		Path file = dir.resolve("B.mpo");
		for (int pass = 0; pass < 2; pass++) {
			saveExternalModel(b, file);
			b = load(file.toFile());
			b.setMaster(true);
			Task reloaded = findByName(b, "Target");
			Task placeholder = b.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow();
			assertEquals(projectStart, b.getStartDate(), "pass " + pass);
			for (int recalculation = 1; recalculation <= 2; recalculation++) {
				b.recalculate();
				String evidence = "pass " + pass + ", recalculation " + recalculation + ": target "
					+ java.time.Instant.ofEpochMilli(reloaded.getStart()) + ".." + java.time.Instant.ofEpochMilli(reloaded.getEnd());
				assertEquals(foreignStart, placeholder.getStart(), evidence);
				assertEquals(foreignFinish, placeholder.getEnd(), evidence);
				assertEquals(targetStart, reloaded.getStart(), "the successor may not move before the project start; " + evidence);
				assertEquals(targetFinish, reloaded.getEnd(), evidence);
				assertEquals(1, reloaded.getPredecessorList().size(), "the external link is kept; " + evidence);
				Dependency link = (Dependency) reloaded.getPredecessorList().iterator().next();
				assertEquals(DependencyType.Kind.FS, link.getDependencyKind(), evidence);
				assertEquals(lag, link.getLag(), evidence);
			}
		}
	}

	/** Issue #2454 control: an external predecessor finishing after the project start still moves the successor later. */
	@Test
	void externalPredecessorAfterTheProjectStartStillDelaysTheSuccessorThroughReload(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		long projectStart = java.time.Instant.parse("2030-07-01T08:00:00Z").toEpochMilli();
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		Project a = projectForRoundTrip(), b = projectForRoundTrip();
		a.setStartDate(java.time.Instant.parse("2030-07-08T08:00:00Z").toEpochMilli());
		b.setStartDate(projectStart);
		a.setUniqueId(321);
		b.setUniqueId(888);
		a.setMaster(true);
		b.setMaster(true);
		NormalTask foreign = (NormalTask) firstTask(a);
		NormalTask target = (NormalTask) firstTask(b);
		foreign.setUniqueId(917);
		foreign.setProjectId(321);
		foreign.setId(1);
		foreign.setDuration(day);
		target.setName("Target");
		target.setUniqueId(29);
		target.setDuration(day);
		a.recalculate();
		DependencyService.getInstance().newDependency(foreign, target, DependencyType.Kind.FS, 0L, this);
		b.recalculate();
		long targetStart = target.getStart();
		assertTrue(targetStart >= foreign.getEnd(), "the successor waits for the later predecessor");
		Path file = dir.resolve("B.mpo");
		saveExternalModel(b, file);
		b = load(file.toFile());
		b.recalculate();
		b.recalculate();
		assertEquals(targetStart, findByName(b, "Target").getStart());
	}

	@Test
	void savingAfterALocaleChangeMatchesTheUnchangedSave(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		java.util.Locale previousLocale = java.util.Locale.getDefault();
		try {
			java.util.Locale.setDefault(java.util.Locale.ENGLISH);
			com.microproject.i18n.Messages.reset();
			Project project = projectForRoundTrip();
			NormalTask task = (NormalTask) firstTask(project);
			task.setName("固定 3 日");
			task.setDuration(com.microproject.datatype.Duration.getInstance(3D,
					com.microproject.datatype.TimeUnit.DAYS));
			project.recalculate();
			Path unchanged = dir.resolve("unchanged.mpo");
			saveExternalModel(project, unchanged);
			java.util.Locale.setDefault(java.util.Locale.JAPAN);
			com.microproject.i18n.Messages.reset();
			Path changed = dir.resolve("changed.mpo");
			saveExternalModel(project, changed);
			var expected = readEntries(Files.readAllBytes(unchanged));
			var actual = readEntries(Files.readAllBytes(changed));
			assertEquals(expected.keySet(), actual.keySet());
			for (String name : expected.keySet())
				assertArrayEquals(withoutExportClock(expected.get(name)), withoutExportClock(actual.get(name)), name);
		} finally {
			java.util.Locale.setDefault(previousLocale);
			com.microproject.i18n.Messages.reset();
		}
	}

	private static byte[] withoutExportClock(byte[] bytes) {
		return new String(bytes, StandardCharsets.UTF_8).replaceAll("<CurrentDate>[^<]*</CurrentDate>", "")
			.replace("\r\n", "\n")
			.replaceAll("\"profileUid\":-?\\d+", "\"profileUid\":0")
			.replaceAll("projectUniqueId=\"-?[0-9]+\"", "projectUniqueId=\"0\"")
			.replaceAll(" applicationVersion=\"[^\"]*\"", "")
			.replaceAll("projectSha256=\"[0-9a-f]+\"", "projectSha256=\"\"")
			.replaceAll("\"projectionSha256\":\"[0-9a-f]+\"", "\"projectionSha256\":\"\"")
			.replaceAll("sha256=\"[0-9a-f]+\"", "sha256=\"\"")
			.getBytes(StandardCharsets.UTF_8);
	}

	private void assertUntouchedOnRefusal(Project changed, Path file) throws Exception {
		var dir = file.getParent();
		byte[] before = Files.readAllBytes(file);
		var modified = Files.getLastModifiedTime(file);
		List<Path> contents;
		try (var files = Files.list(dir)) { contents = files.sorted().toList(); }
		assertThrows(IOException.class, () -> saveExternalModel(changed, file));
		assertArrayEquals(before, Files.readAllBytes(file));
		assertEquals(modified, Files.getLastModifiedTime(file));
		try (var files = Files.list(dir)) { assertEquals(contents, files.sorted().toList()); }
	}

	private static void saveExternalModel(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setFileName(path.toString());
		writer.setProject(project);
		writer.exportFile();
	}

	@Test
	void nativeRepeatedExternalReferencesKeepIndependentPeersAndLocalSidecars(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		Project b = projectForRoundTrip();
		Task local = firstTask(b), one = b.createScriptedTask(), two = b.createScriptedTask();
		local.setName("Local");
		local.setMarked(true);
		one.setName("One");
		two.setName("Two");
		two.setMarked(true);
		Task a = firstTask(projectForRoundTrip()), c = firstTask(projectForRoundTrip());
		a.setExternalProjectFile("a.mpo");
		c.setExternalProjectFile("c.mpo");
		a.setUniqueId(917);
		c.setUniqueId(717);
		a.setId(87);
		c.setId(45);
		var service = DependencyService.getInstance();
		service.newDependency(a, one, DependencyType.Kind.FS, 0L, this);
		service.newDependency(c, two, DependencyType.Kind.SS, 0L, this);
		service.newDependency(a, two, DependencyType.Kind.FF, 0L, this);

		Path file = dir.resolve("B.mpo");
		for (int pass = 0; pass < 3; pass++) {
			saveExternalModel(b, file);
			var entries = readEntries(Files.readAllBytes(file));
			String xml = new String(entries.get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
			String key = "a.mpo\\87";
			int first = xml.indexOf(key);
			assertTrue(first >= 0 && xml.lastIndexOf(key) > first);
			assertTrue(xml.contains("c.mpo\\45"));
			if (pass == 0) {
				// A second successor may reuse one UID, but not with a different peer.
				String conflict = xml.substring(0, first) + "d.mpo\\87" + xml.substring(first + key.length());
				byte[] ambiguous = nativeFixtureWithContent(entries, conflict);
				assertThrows(IOException.class, () -> readFromBytes(ambiguous));
			}
			b = load(file.toFile());
			assertTrue(findByName(b, "Local").isMarked());
			assertFalse(findByName(b, "One").isMarked());
			assertTrue(findByName(b, "Two").isMarked());
			var peers = b.getTaskList().stream().filter(Task::isExternal).toList();
			assertEquals(2, peers.size());
			var fromA = peers.stream().filter(t -> "a.mpo".equals(t.getExternalProjectFile())).findFirst().orElseThrow();
			var fromC = peers.stream().filter(t -> "c.mpo".equals(t.getExternalProjectFile())).findFirst().orElseThrow();
			var toOne = findByName(b, "One").getPredecessorList();
			var toTwo = findByName(b, "Two").getPredecessorList();
			assertEquals(1, toOne.size());
			assertEquals(2, toTwo.size());
			assertEquals(DependencyType.Kind.FS, ((Dependency) toOne.findLeft(fromA)).getDependencyKind());
			assertEquals(DependencyType.Kind.FF, ((Dependency) toTwo.findLeft(fromA)).getDependencyKind());
			assertEquals(DependencyType.Kind.SS, ((Dependency) toTwo.findLeft(fromC)).getDependencyKind());
		}
	}
	@Test
	void nativeLinkOnlyOmissionNeverDiscardsLocalData(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project b = projectForRoundTrip();
		Task local = firstTask(b), target = b.createScriptedTask(), foreign = firstTask(projectForRoundTrip());
		local.setUniqueId(5);
		local.setName("Local");
		target.setUniqueId(29);
		target.setName("Target");
		target.setMarked(true);
		foreign.setUniqueId(12);
		foreign.setId(1);
		foreign.setProjectId(321);
		var service = DependencyService.getInstance();
		service.newDependency(foreign, target, DependencyType.Kind.FS, 0L, this);
		Path file = dir.resolve("B.mpo");
		saveExternalModel(b, file);
		var entries = readEntries(Files.readAllBytes(file));
		String xml = new String(entries.get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		String conflict = xml.replaceFirst("<PredecessorUID>\\d+</PredecessorUID>", "<PredecessorUID>5</PredecessorUID>");
		assertThrows(IOException.class, () -> readFromBytes(nativeFixtureWithContent(entries, conflict)));
		for (String edit : List.of("note", "mark", "field", "drawing", "assignment", "clean")) {
			Project copy = load(file.toFile());
			NormalTask stub = (NormalTask) copy.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow();
			Task successor = findByName(copy, "Target");
			service.remove((Dependency) successor.getPredecessorList().findLeft(stub), copy, true);
			assertTrue(stub.getSuccessorList().isEmpty());
			long uid = stub.getUniqueId();
			switch (edit) {
				case "note" -> stub.setNotes("Keep this");
				case "mark" -> stub.setMarked(true);
				case "field" -> stub.setCustomText(0, "Keep this");
				case "drawing" -> copy.getGanttDrawings().add(copy, GanttDrawing.Kind.TEXT_BOX, uid,
					GanttDrawing.AnchorSide.START, 4, 5, 60, 14, 0xFF445566, 0, "Keep this");
				case "assignment" -> {
					Resource resource = copy.getResourcePool().newResourceInstance();
					resource.setName("Person");
					assertNull(AssignmentService.getInstance().newAssignment(stub, resource, 1D, 0L, this));
					// Even a directly hydrated assignment bypassing the read-only command must not vanish.
					stub.addAssignment(Assignment.getInstance(stub, resource, 1D, 0L));
					assertTrue(stub.hasRealAssignments());
				}
			}
			if (!"clean".equals(edit)) {
				assertUntouchedOnRefusal(copy, file);
				continue;
			}
			findByName(copy, "Local").setNotes("Local change");
			saveExternalModel(copy, file);
			assertSame(stub, copy.findByUniqueId(uid)); // projection only, never delete a live row
			assertTrue(stub.isReadOnly());
			for (int pass = 0; pass < 2; pass++) {
				Project result = load(file.toFile());
				assertEquals(2, result.getTaskList().size());
				assertNull(result.findByUniqueId(uid));
				assertTrue(findByName(result, "Target").getPredecessorList().isEmpty());
				assertTrue(findByName(result, "Target").isMarked());
				assertEquals("Local change", findByName(result, "Local").getNotes());
				saveExternalModel(result, file);
			}
		}
	}

	@Test
	void nativeStaleSaveCannotReverseAnExternalChange(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project original = projectForRoundTrip();
		firstTask(original).setName("Local");
		firstTask(original).setUniqueId(5);
		Task target = original.createScriptedTask();
		target.setName("Target");
		target.setUniqueId(29);
		Path file = dir.resolve("B.mpo");
		saveExternalModel(original, file);
		var service = DependencyService.getInstance();
		Project editor = load(file.toFile());
		editor.setMaster(true);
		Task real = firstTask(projectForRoundTrip());
		real.setUniqueId(12);
		real.setId(1);
		real.setProjectId(321);
		Dependency edge = service.newDependency(real, findByName(editor, "Target"), DependencyType.Kind.FS, 0L, this);
		saveExternalModel(editor, file);
		for (String change : List.of("project", "row", "type", "lag", "remove")) {
			Project stale = load(file.toFile());
			stale.setMaster(true);
			findByName(stale, "Local").setNotes("Stale change");
			service.remove(edge, editor, true);
			if (!"remove".equals(change)) {
				if ("project".equals(change)) real.setExternalProjectFile("C.mpo");
				if ("row".equals(change)) real.setId(2);
				int lag = "lag".equals(change) ? 3_600_000 : 0;
				var kind = "type".equals(change) || "lag".equals(change) ? DependencyType.Kind.SS : DependencyType.Kind.FS;
				edge = service.newDependency(real, findByName(editor, "Target"), kind, lag, this);
			}
			saveExternalModel(editor, file);
			assertUntouchedOnRefusal(stale, file);
			assertEquals("Stale change", findByName(stale, "Local").getNotes());
			// A separate copy is safe: the failed destination did not consume the local edit.
			Path rescue = dir.resolve(change + ".mpo");
			saveExternalModel(stale, rescue);
			assertEquals("Stale change", findByName(load(rescue.toFile()), "Local").getNotes());
		}
		Project fresh = load(file.toFile());
		findByName(fresh, "Local").setNotes("Fresh change");
		saveExternalModel(fresh, file);
		assertEquals("Fresh change", findByName(load(file.toFile()), "Local").getNotes());
	}

	@Test
	void nativeLinkOnlyIgnoresExtensionsDeclaredRowsAndLinkedArchives(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		String link = "<PredecessorLink><PredecessorUID>30</PredecessorUID><CrossProject>1</CrossProject>"
			+ "<CrossProjectName>321\\87</CrossProjectName></PredecessorLink>";
		String xml = "<Project xmlns=\"http://schemas.microsoft.com/project\"><Tasks>"
			+ "<Task><UID>29</UID>" + link + "<Extension>" + link.replace("321", "999") + "</Extension></Task>"
			+ "</Tasks><Extension><Task><UID>30</UID></Task></Extension></Project>";
		assertEquals(Map.of(30L, "321\\87"), MpoExternalPredecessors.linkOnlyReferences(
			MspdiProjectBoundary.parseSecureDocument(xml.getBytes(StandardCharsets.UTF_8))));
		String declared = xml.replace("</Tasks>", "<Task><UID>30</UID><ExternalTask>1</ExternalTask></Task></Tasks>");
		assertTrue(MpoExternalPredecessors.linkOnlyReferences(
			MspdiProjectBoundary.parseSecureDocument(declared.getBytes(StandardCharsets.UTF_8))).isEmpty());

		Project child = projectForRoundTrip();
		child.setUniqueId(321);
		Task source = firstTask(child);
		source.setUniqueId(917);
		source.setId(1);
		Path peer = dir.resolve("peer.mpo");
		saveExternalModel(child, peer);
		source.setExternalProjectFile(peer.toString());
		for (String mode : List.of("master", "pool", "poolId")) {
			Project host = projectForRoundTrip();
			host.setUniqueId(888);
			Task local = firstTask(host);
			local.setUniqueId(29);
			local.setName("Local");
			if ("master".equals(mode)) {
				host.setMaster(true);
				addEmbeddedReference(host, child, peer.toFile());
			} else if ("pool".equals(mode)) host.setSharedResourcePoolFile(peer.toString());
			else host.setSharedResourcePoolProjectId(321);
			DependencyService.getInstance().newDependency(source, local, DependencyType.Kind.FS, 0L, this);
			Path file = dir.resolve(mode + ".mpo");
			saveExternalModel(host, file);
			assertNull(MpoFileImporter.readExternalArchive(file.toFile()).externalLinks());
			Project reloaded = load(file.toFile());
			assertFalse(MpoExternalPredecessors.preventsAttachment(reloaded));
			assertTrue(reloaded.getTaskList().stream().anyMatch(Task::isExternal));
			saveExternalModel(reloaded, dir.resolve(mode + " copy.mpo"));
			if (!"master".equals(mode)) saveExternalModel(reloaded, file);
		}
	}

	@Test
	void externalScopeChangeRequiresStandaloneDetachSaveAndReopen(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		Project b = projectForRoundTrip();
		firstTask(b).setName("Local");
		Task foreign = firstTask(projectForRoundTrip());
		foreign.setProjectId(321);
		foreign.setUniqueId(12);
		foreign.setId(1);
		var service = DependencyService.getInstance();
		service.newDependency(foreign, firstTask(b), DependencyType.Kind.FS, 0L, this);
		Path file = dir.resolve("B.mpo");
		saveExternalModel(b, file);
		Project active = load(file.toFile());
		Task local = findByName(active, "Local");
		Task stub = active.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow();
		Dependency edge = (Dependency) local.getPredecessorList().findLeft(stub);
		local.setNotes("Keep this edit");
		var admission = active.findTransientDocumentState(com.microproject.model.task.ProjectFactory.SubprojectAdmission.class);
		assertNotNull(admission);
		assertTrue(admission.requiresStandalone(active));
		assertTrue(MpoExternalPredecessors.preventsAttachment(active));
		active.setSharedResourcePoolProjectId(222);
		active.setGroupDirty(true);
		long revision = active.getMutationState().revision();
		assertUntouchedOnRefusal(active, file);
		Path attempted = dir.resolve("copy.mpo");
		Throwable cause = assertThrows(IOException.class, () -> saveExternalModel(active, attempted));
		while (cause != null && !(cause instanceof com.microproject.port.SaveFailureFeedback)) cause = cause.getCause();
		var feedback = org.junit.jupiter.api.Assertions.assertInstanceOf(com.microproject.port.SaveFailureFeedback.class, cause);
		assertEquals(com.microproject.i18n.Messages.getString("Message.saveExternalScope"), feedback.userFacingMessage());
		assertFalse(feedback.userFacingMessage().contains("Message.saveExternalScope"));
		assertFalse(Files.exists(attempted));
		assertEquals(revision, active.getMutationState().revision());
		assertTrue(active.needsSaving());
		assertSame(edge, stub.getSuccessorList().findRight(local));
		assertSame(edge, local.getPredecessorList().findLeft(stub));
		assertEquals("Keep this edit", local.getNotes());

		active.setSharedResourcePoolProjectId(0L);
		service.remove(edge, active, true);
		assertTrue(MpoExternalPredecessors.preventsAttachment(active)); // orphan still in the live outline
		saveExternalModel(active, file);
		Project reopened = load(file.toFile());
		assertFalse(reopened.getTaskList().stream().anyMatch(Task::isExternal));
		assertFalse(MpoExternalPredecessors.preventsAttachment(reopened));
		assertNull(reopened.findTransientDocumentState(com.microproject.model.task.ProjectFactory.SubprojectAdmission.class));
		reopened.setSharedResourcePoolProjectId(222);
		saveExternalModel(reopened, file);
		Project linked = load(file.toFile());
		assertEquals(222, linked.getSharedResourcePoolProjectId());
		assertEquals("Keep this edit", findByName(linked, "Local").getNotes());
	}

	@Test
	void masterResourcePoolWithoutExternalLinksCanRepeatSave(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		for (boolean withTask : List.of(false, true)) {
			var undo = new DataFactoryUndoController();
			var pool = Project.createProject(ResourcePool.createRourcePool("Pool", undo), undo);
			pool.initialize(false, false);
			pool.setMaster(true);
			pool.setLocal(true);
			pool.setResourcePoolProject(true);
			pool.getResourcePool().setMaster(true);
			if (withTask) pool.createScriptedTask().setName("Local");
			Path file = dir.resolve(withTask ? "one.mpo" : "empty.mpo");
			for (int pass = 0; pass < 3; pass++) {
				String notes = "Pool note " + pass;
				pool.setNotes(notes);
				pool.setGroupDirty(true);
				saveExternalModel(pool, file);
				Project result = load(file.toFile());
				assertEquals(notes, result.getNotes());
				assertEquals(withTask ? 1 : 0, result.getTaskList().size());
				if (withTask) assertEquals("Local", firstTask(result).getName());
			}
		}
	}


	@Test
	void authoredFlatUnassignedActualsSurviveNativeOpenAndTwoResaves(@org.junit.jupiter.api.io.TempDir Path directory)
			throws Exception {
		// Captured from the unmodified native writer (feca38abb5b0) after entering
		// 50% in the actual Task Sheet. The implicit assignment's 8h is deliberately
		// different from the task's independent displayed/planned Work of 32h.
		byte[] original = authoredImplicitActualsFixture();
		OperationLog log = new OperationLog();
		OperationLog.DocumentLog previousLog = log.readJsonl(readEntries(original).get("operations/log.jsonl"));
		assertNativeFlatActuals(loadFromBytes(original)); // stream/typed archive path
		Path oldest = Files.write(directory.resolve("oldest.mpo"), original);
		Project model = load(oldest.toFile()); // ordinary file-backed archive path
		assertNativeFlatActuals(model);
		assertArrayEquals(original, Files.readAllBytes(oldest), "opening the old file must not rewrite it");

		// Existing-destination saves exercise the detached transaction capture as well as reopen.
		for (int cycle = 0; cycle < 2; cycle++) {
			MpoFileImporter writer = new MpoFileImporter();
			writer.setFileName(oldest.toString());
			writer.setProject(model);
			writer.exportFile();
			model = load(oldest.toFile());
			assertNativeFlatActuals(model);
			assertEquals(previousLog, log.readJsonl(readEntries(Files.readAllBytes(oldest)).get("operations/log.jsonl")),
				"restoring already persisted actuals must not author a new operation");
		}
	}

	@Test
	void absentOrConflictingNativeAssignmentActualsAreNotInferredFromTaskPercent() throws Exception {
		byte[] original = authoredImplicitActualsFixture();
		Map<String, byte[]> entries = readEntries(original);
		String xml = new String(entries.get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		java.util.regex.Matcher assignment = java.util.regex.Pattern.compile(
			"<Assignment>\\s*<UID>1</UID>\\s*<TaskUID>14</TaskUID>.*?</Assignment>",
			java.util.regex.Pattern.DOTALL).matcher(xml);
		assertTrue(assignment.find(), "old fixture must contain the exact authored implicit row");
		String row = assignment.group();
		String declaration = "<ActualWork>PT4H0M0S</ActualWork>";
		assertTrue(row.contains(declaration));
		for (String changed : List.of("", "<ActualWork>PT0H0M0S</ActualWork>", "<ActualWork>PT3H0M0S</ActualWork>")) {
			String changedXml = xml.substring(0, assignment.start()) + row.replace(declaration, changed)
				+ xml.substring(assignment.end());
			NormalTask task = (NormalTask) loadFromBytes(nativeFixtureWithContent(entries, changedXml)).findByUniqueId(14L);
			assertEquals(0.5D, task.getPercentComplete(), 1e-9);
			assertEquals(32L * 3_600_000L, task.getWork(null));
			assertEquals(0L, ((Assignment) task.getAssignments().get(0)).getActualWork(null),
				"do not synthesize an actual prefix for an unproven assignment: " + changed);
		}
	}

	@Test
	void nativeFullRateActualPrefixCrossesAWeekendWithADstTransition() throws Exception {
		long hour = 3_600_000L;
		Project original = projectForRoundTrip();
		long friday = java.time.Instant.parse("2030-03-08T08:00:00Z").toEpochMilli();
		original.setStartDate(friday);
		NormalTask task = (NormalTask) firstTask(original);
		task.setDuration(32L * hour);
		original.recalculate();
		assignPositiveUniqueIds(original);
		task.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		long baselineStart = task.getBaselineStart(Snapshottable.BASELINE);
		long baselineFinish = task.getBaselineFinish(Snapshottable.BASELINE);
		long baselineDuration = task.getBaselineDuration(Snapshottable.BASELINE);
		assertEquals(32L * hour, com.microproject.datatype.Duration.millis(baselineDuration));
		task.setPercentComplete(0.5D);
		Assignment authored = (Assignment) task.getAssignments().get(0);
		long monday = java.time.Instant.parse("2030-03-11T17:00:00Z").toEpochMilli();
		assertEquals(1D, authored.getUnits());
		assertEquals(32L * hour, authored.getWork(null));
		assertEquals(16L * hour, authored.getActualWork(null));
		assertEquals(monday, authored.getStop());
		task.setImportedPercentComplete(0.625D);
		task.setImportedPercentWorkComplete(0.37D);

		Project loaded = loadFromBytes(saveProjectBytes(original));
		NormalTask reopened = (NormalTask) loaded.findByUniqueId(task.getUniqueId());
		Assignment restored = (Assignment) reopened.getAssignments().get(0);
		assertEquals(1D, restored.getUnits());
		assertEquals(32L * hour, restored.getWork(null));
		assertEquals(16L * hour, restored.getActualWork(null));
		assertEquals(16L * hour, restored.getRemainingWork(null));
		assertEquals(monday, restored.getStop());
		assertEquals(32L * hour, reopened.getWork(null));
		assertEquals(0.625D, reopened.getImportedPercentCompleteOverride(), 1e-9);
		assertEquals(0.37D, reopened.getPercentWorkComplete(), 1e-9);
		assertEquals(baselineStart, reopened.getBaselineStart(Snapshottable.BASELINE));
		assertEquals(baselineFinish, reopened.getBaselineFinish(Snapshottable.BASELINE));
		assertEquals(com.microproject.datatype.Duration.millis(baselineDuration),
			com.microproject.datatype.Duration.millis(reopened.getBaselineDuration(Snapshottable.BASELINE)));
	}

	@Test
	void nativeImplicitActualsRemainCompleteAtOneHundredPercent() throws Exception {
		long hour = 3_600_000L;
		Project original = projectForRoundTrip();
		original.setStartDate(java.time.Instant.parse("2030-03-08T08:00:00Z").toEpochMilli());
		NormalTask task = (NormalTask) firstTask(original);
		task.setDuration(32L * hour);
		original.recalculate();
		assignPositiveUniqueIds(original);
		task.setPercentComplete(1D);
		Assignment authored = (Assignment) task.getAssignments().get(0);
		assertEquals(32L * hour, authored.getActualWork(null));
		assertEquals(0L, authored.getRemainingWork(null));
		long finish = authored.getActualFinish();
		assertEquals(task.getEnd(), finish);

		byte[] archived = saveProjectBytes(original);
		Project reopened = loadFromBytes(archived);
		NormalTask restoredTask = (NormalTask) reopened.findByUniqueId(task.getUniqueId());
		Assignment restored = (Assignment) restoredTask.getAssignments().get(0);
		assertEquals(32L * hour, restored.getActualWork(null));
		assertEquals(0L, restored.getRemainingWork(null));
		assertEquals(1D, restored.getPercentComplete());
		assertEquals(finish, restored.getActualFinish());
		assertEquals(finish, restored.getStop());

		Map<String, byte[]> entries = readEntries(archived);
		String xml = new String(entries.get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		java.util.regex.Matcher assignment = java.util.regex.Pattern.compile(
			"<Assignment>.*?</Assignment>", java.util.regex.Pattern.DOTALL).matcher(xml);
		assertTrue(assignment.find());
		String row = assignment.group();
		assertTrue(row.contains("<ActualFinish>"));
		String noAssignmentFinish = xml.substring(0, assignment.start())
			+ row.replaceFirst("<ActualFinish>[^<]+</ActualFinish>", "") + xml.substring(assignment.end());
		NormalTask unproven = (NormalTask) loadFromBytes(nativeFixtureWithContent(entries, noAssignmentFinish))
			.findByUniqueId(task.getUniqueId());
		assertEquals(1D, unproven.getPercentComplete());
		assertEquals(0L, ((Assignment) unproven.getAssignments().get(0)).getActualWork(null),
			"a 100% display and Work == ActualWork do not alone prove the assignment's actual finish");

		String onlyMatchingActualFinishes = xml.replaceFirst("<Stop>[^<]+</Stop>", "");
		assertNotEquals(xml, onlyMatchingActualFinishes);
		NormalTask proven = (NormalTask) loadFromBytes(nativeFixtureWithContent(entries, onlyMatchingActualFinishes))
			.findByUniqueId(task.getUniqueId());
		assertEquals(32L * hour, ((Assignment) proven.getAssignments().get(0)).getActualWork(null));
	}

	@Test
	void manualUnassignedCompletedTaskPreservesActualWorkAndDatesAcrossMpoReload(
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		long hour = 3_600_000L;
		Project original = projectForRoundTrip();
		original.setStartDate(java.time.Instant.parse("2030-03-04T08:00:00Z").toEpochMilli());
		NormalTask task = (NormalTask) firstTask(original);
		task.setManuallyScheduled(true);
		task.setDuration(8L * hour);
		original.recalculate();
		assignPositiveUniqueIds(original);

		var percentField = com.microproject.configuration.Configuration.getFieldFromId("Field.percentComplete");
		var context = new com.microproject.field.FieldContext();
		context.setTaskSheetUpdate(true);
		var model = original.getTaskModel();
		model.setFieldValue(percentField, model.search(task), this, "100", context,
			com.microproject.node.model.NodeModel.NORMAL);

		Assignment authored = (Assignment) task.getAssignments().get(0);
		long expectedStart = task.getStart();
		long expectedEnd = task.getEnd();
		long expectedActualStart = task.getActualStart();
		long expectedActualFinish = task.getActualFinish();
		long expectedDuration = task.getDurationMillis();
		long expectedWork = task.getWork(null);
		long expectedActualWork = task.getActualWork(null);
		assertEquals(8L * hour, expectedWork);
		assertEquals(8L * hour, expectedActualWork);
		assertEquals(8L * hour, authored.getActualWork(null));
		assertFalse(task.hasRealAssignments());
		assertTrue(task.isManuallyScheduled());

		Path file = dir.resolve("manual-unassigned-complete.mpo");
		saveToPath(original, file);
		Project reopened = load(file.toFile());
		assertManualUnassignedCompleted(reopened, task.getUniqueId(), expectedStart, expectedEnd,
			expectedActualStart, expectedActualFinish, expectedDuration, expectedWork, expectedActualWork);

		// Re-saving over the existing file must preserve the exact same state.
		saveToPath(reopened, file);
		assertManualUnassignedCompleted(load(file.toFile()), task.getUniqueId(), expectedStart, expectedEnd,
			expectedActualStart, expectedActualFinish, expectedDuration, expectedWork, expectedActualWork);
	}

	private static void assertManualUnassignedCompleted(Project project, long taskUid, long expectedStart,
			long expectedEnd, long expectedActualStart, long expectedActualFinish, long expectedDuration,
			long expectedWork, long expectedActualWork) {
		NormalTask restoredTask = (NormalTask) project.findByUniqueId(taskUid);
		Assignment restored = (Assignment) restoredTask.getAssignments().get(0);
		assertTrue(restoredTask.isManuallyScheduled());
		assertFalse(restoredTask.hasRealAssignments());
		assertEquals(expectedDuration, restoredTask.getDurationMillis());
		assertEquals(expectedStart, restoredTask.getStart());
		assertEquals(expectedEnd, restoredTask.getEnd());
		assertEquals(expectedActualStart, restoredTask.getActualStart());
		assertEquals(expectedActualFinish, restoredTask.getActualFinish());
		assertEquals(expectedWork, restoredTask.getWork(null));
		assertEquals(expectedActualWork, restoredTask.getActualWork(null));
		assertEquals(0L, restoredTask.getRemainingWork());
		assertEquals(1D, restoredTask.getPercentComplete());
		assertEquals(expectedWork, restored.getWork(null));
		assertEquals(expectedActualWork, restored.getActualWork(null));
		assertEquals(0L, restored.getRemainingWork(null));
		assertEquals(1D, restored.getPercentComplete());
		assertEquals(expectedActualFinish, restored.getActualFinish());
		assertEquals(expectedActualFinish, restored.getStop());
	}

	@Test
	void detachedNativeMergeKeepsActualPrefixWhenAnotherEditorRenamesATask(
			@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
		Path shared = Files.write(directory.resolve("shared.mpo"), authoredImplicitActualsFixture());
		Project local = load(shared.toFile());
		Project remote = load(shared.toFile());
		String remoteName = "Updated in a second editor";
		String localNote = "Independent local note";
		remote.findByUniqueId(22L).setName(remoteName);
		local.findByUniqueId(14L).setNotes(localNote);

		MpoFileImporter remoteWriter = new MpoFileImporter();
		remoteWriter.setFileName(shared.toString());
		remoteWriter.setProject(remote);
		remoteWriter.exportFile();
		MpoFileImporter localWriter = new MpoFileImporter();
		localWriter.setFileName(shared.toString());
		localWriter.setProject(local);
		localWriter.exportFile();

		Project merged = load(shared.toFile());
		assertNativeFlatActuals(merged);
		assertEquals(remoteName, merged.findByUniqueId(22L).getName());
		assertEquals(localNote, merged.findByUniqueId(14L).getNotes());
		assertNativeFlatActuals(local);
	}

	private static byte[] nativeFixtureWithContent(Map<String, byte[]> entries, String xml) throws IOException {
		byte[] content = xml.getBytes(StandardCharsets.UTF_8);
		entries.put(MpoFileImporter.PROJECT_ENTRY, content);
		updateManifestChecksum(entries, MpoFileImporter.PROJECT_ENTRY, content);
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8)
			.replaceFirst("projectSha256=\"[0-9a-f]+\"", "projectSha256=\"" + sha256(content) + "\"");
		entries.put(MpoFileImporter.MANIFEST_ENTRY, manifest.getBytes(StandardCharsets.UTF_8));
		return zip(entries).toByteArray();
	}

	private byte[] authoredImplicitActualsFixture() throws IOException {
		try (InputStream input = getClass().getResourceAsStream("legacy/native-unassigned-actuals-before-2230.mpo")) {
			assertNotNull(input);
			return input.readAllBytes();
		}
	}

	private static void assertNativeFlatActuals(Project model) {
		long hour = 3_600_000L;
		NormalTask implicit = (NormalTask) model.findByUniqueId(14L);
		Assignment defaultAssignment = (Assignment) implicit.getAssignments().get(0);
		assertFalse(implicit.hasRealAssignments());
		assertEquals(32L * hour, implicit.getWork(null));
		assertEquals(0.5D, implicit.getImportedPercentCompleteOverride(), 1e-9);
		assertEquals(0.13D, implicit.getPercentWorkComplete(), 1e-9);
		assertEquals(java.time.Instant.parse("2030-03-04T08:00:00Z").toEpochMilli(), implicit.getActualStart());
		assertEquals(8L * hour, defaultAssignment.getWork(null));
		assertEquals(4L * hour, defaultAssignment.getActualWork(null));
		assertEquals(4L * hour, defaultAssignment.getRemainingWork(null));
		assertEquals(0.5D, defaultAssignment.getPercentComplete(), 1e-9);
		assertEquals(java.time.Instant.parse("2030-03-05T17:00:00Z").toEpochMilli(), defaultAssignment.getStop());

		NormalTask importedDisplayOnly = (NormalTask) model.findByUniqueId(18L);
		assertEquals(0.5D, importedDisplayOnly.getPercentComplete(), 1e-9);
		assertEquals(0L, ((Assignment) importedDisplayOnly.getAssignments().get(0)).getActualWork(null));
		NormalTask assigned = (NormalTask) model.findByUniqueId(22L);
		assertTrue(assigned.hasRealAssignments());
		assertEquals(16L * hour, assigned.getActualWork(null));
		assertEquals(16L * hour, assigned.getRemainingWork(null));
	}

	@Test
	void mpoRoundTripPreservesSubSecondDependencyLagAndRecalculatedStart(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project project = projectForRoundTrip();
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		project.setStartDate(mondayEight);
		NormalTask predecessor = (NormalTask) firstTask(project);
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		predecessor.setName("Subsecond lag predecessor");
		successor.setName("Subsecond lag successor");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		long exactLag = 3_600_420L;
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FS, exactLag, this);
		assertEquals(exactLag, dependency.getLag());
		project.recalculate();
		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		long expectedSuccessorStart = successor.getStart();

		Path original = dir.resolve("dependency-lag.mpo");
		saveToPath(project, original);
		Project reopened = load(original.toFile());
		reopened.recalculate();
		assertExactLagAndSuccessorStart(reopened, predecessorId, successorId, exactLag, expectedSuccessorStart);

		long overwrittenLag = 3_605_580L;
		changeDependencyLag(reopened, predecessorId, successorId, overwrittenLag);
		reopened.recalculate();
		long overwrittenStart = ((Task) reopened.findByUniqueId(successorId)).getStart();
		saveToPath(reopened, original);
		Project overwritten = load(original.toFile());
		overwritten.recalculate();
		assertExactLagAndSuccessorStart(overwritten, predecessorId, successorId, overwrittenLag, overwrittenStart);

		Path saveAs = dir.resolve("dependency-lag-save-as.mpo");
		saveToPath(overwritten, saveAs);
		Project copied = load(saveAs.toFile());
		copied.recalculate();
		assertExactLagAndSuccessorStart(copied, predecessorId, successorId, overwrittenLag, overwrittenStart);
	}

	private static void saveToPath(Project project, Path path) throws Exception {
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(path.toString());
		writer.setProject(project);
		writer.exportFile();
	}

	private static void assertExactLagAndSuccessorStart(Project project, long predecessorId, long successorId,
			long expectedLag, long expectedSuccessorStart) {
		NormalTask predecessor = (NormalTask) project.findByUniqueId(predecessorId);
		NormalTask successor = (NormalTask) project.findByUniqueId(successorId);
		assertNotNull(predecessor);
		assertNotNull(successor);
		Dependency dependency = (Dependency) predecessor.getSuccessorList().iterator().next();
		assertEquals(expectedLag, dependency.getLag());
		assertEquals(expectedSuccessorStart, successor.getStart());
	}

	@Test
	void mpoRoundTripPreservesNegativeAndElapsedSubsecondDependencyLags(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		long[] lags = {-3_600_420L, com.microproject.datatype.Duration.setAsElapsed(3_600_420L)};
		for (int index = 0; index < lags.length; index++) {
			Project project = projectForRoundTrip();
			project.setStartDate(mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8));
			NormalTask predecessor = (NormalTask) firstTask(project);
			NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
			long duration = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
			predecessor.setDuration(duration);
			successor.setDuration(duration);
			Dependency dependency = DependencyService.getInstance().newDependency(
				predecessor, successor, DependencyType.FS, lags[index], this);
			project.recalculate();
			assignPositiveUniqueIds(project);
			long predecessorId = predecessor.getUniqueId();
			long successorId = successor.getUniqueId();
			long expectedStart = successor.getStart();
			Path file = dir.resolve("lag-case-" + index + ".mpo");
			saveToPath(project, file);
			Project reopened = load(file.toFile());
			try {
				reopened.recalculate();
				assertExactLagAndSuccessorStart(reopened, predecessorId, successorId, lags[index], expectedStart);
			} finally {
				project.dispose();
				reopened.dispose();
			}
		}
	}

	@Test
	void taskSheetDurationEditSurvivesMpoSaveReloadAndRecalculate() throws Exception {
		Project project = projectForRoundTrip();
		project.setStartDate(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
		NormalTask predecessor = (NormalTask) firstTask(project);
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		predecessor.setName("Task Sheet duration predecessor");
		successor.setName("Task Sheet duration successor");
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(day);
		successor.setDuration(day);
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		long start = predecessor.getStart();
		long newDuration = 2L * day;
		com.microproject.field.FieldContext context = new com.microproject.field.FieldContext();
		context.setTaskSheetUpdate(true);
		predecessor.setDuration(newDuration, context);
		long finish = predecessor.getEnd();
		long successorStart = successor.getStart();

		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) reopened.findByUniqueId(predecessorId);
		NormalTask restoredSuccessor = (NormalTask) reopened.findByUniqueId(successorId);
		assertNotNull(restoredPredecessor, "predecessor ID " + predecessorId + " missing after MPO reload; outline="
			+ taskOutlineIdentitySummary(reopened));
		assertNotNull(restoredSuccessor, "successor ID " + successorId + " missing after MPO reload; outline="
			+ taskOutlineIdentitySummary(reopened));
		assertEquals(newDuration, restoredPredecessor.getDuration());
		assertEquals(start, restoredPredecessor.getStart());
		assertEquals(finish, restoredPredecessor.getEnd());
		assertEquals(successorStart, restoredSuccessor.getStart());
		assertTrue(restoredSuccessor.getStart() >= restoredPredecessor.getEnd());
		assertEquals(List.of(restoredSuccessor), restoredPredecessor.getSuccessorList().stream()
			.map(association -> (Task) ((Dependency) association).getSuccessor()).toList());
	}

	/**
	 * Issue #887: MSP Estimated is a stored task field (MSPDI {@code Estimated}).
	 * A default "1 day?" task must stay estimated after MPO reload and a no-op
	 * resave, and an explicit firm duration must stay firm.
	 */
	@Test
	void mpoRoundTripPreservesEstimatedAndFirmDurations() throws Exception {
		Project project = projectForRoundTrip();
		project.setStartDate(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
		NormalTask estimated = (NormalTask) firstTask(project);
		NormalTask firm = (NormalTask) project.createLocalTaskNode(null).getImpl();
		estimated.setName("Estimated default duration");
		firm.setName("Firm explicit duration");
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		firm.setDuration(2L * day);
		project.recalculate();
		assignPositiveUniqueIds(project);
		long estimatedDuration = estimated.getDuration();
		long firmDuration = firm.getDuration();
		assertTrue(estimated.isEstimated());
		assertTrue(com.microproject.datatype.Duration.isEstimated(estimatedDuration));
		assertFalse(firm.isEstimated());

		Project reopened = loadFromBytes(saveProjectBytes(project));
		Project resaved = loadFromBytes(saveProjectBytes(reopened));
		for (Project restored : List.of(reopened, resaved)) {
			NormalTask restoredEstimated = (NormalTask) restored.findByUniqueId(estimated.getUniqueId());
			NormalTask restoredFirm = (NormalTask) restored.findByUniqueId(firm.getUniqueId());
			assertTrue(restoredEstimated.isEstimated());
			assertEquals(estimatedDuration, restoredEstimated.getDuration());
			assertFalse(restoredFirm.isEstimated());
			assertEquals(firmDuration, restoredFirm.getDuration());
		}
	}

	@Test
	void mpoRoundTripPreservesFixedDateSsFiftyPercentDurationLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long mondayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 13);
		long tuesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 13);
		long tuesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 12);
		long halfDurationPercent = com.microproject.datatype.Duration.setAsPercent(
			com.microproject.datatype.Duration.setPercentAsDecimal(0L, 0.5F));
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO percent SS predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO percent SS successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO percent SS unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(mondayEight, mondaySeventeen);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SS, halfDurationPercent, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(mondayThirteen, successor.getStart());
		assertEquals(tuesdayTwelve, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO percent SS predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO percent SS successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO percent SS unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(mondayEight, restoredPredecessor.getStart());
		assertEquals(mondaySeventeen, restoredPredecessor.getEnd());
		assertEquals(mondayThirteen, restoredSuccessor.getStart());
		assertEquals(tuesdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SS, restoredDependency.getDependencyType());
		assertEquals(halfDurationPercent, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isPercent(restoredDependency.getLag()));
		assertEquals(0.5F, com.microproject.datatype.Duration.getPercentAsDecimal(restoredDependency.getLag()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateSsNegativeFiftyPercentDurationLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 12);
		long mondayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 13);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8);
		long tuesdaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 17);
		long tuesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 13);
		long tuesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 12);
		long negativeHalfDurationPercent = com.microproject.datatype.Duration.setAsPercent(
			com.microproject.datatype.Duration.setPercentAsDecimal(0L, -0.5F));
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO negative percent SS predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO negative percent SS successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO negative percent SS unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(tuesdayEight, tuesdaySeventeen);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SS, negativeHalfDurationPercent, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(mondayThirteen, successor.getStart());
		assertEquals(tuesdayTwelve, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO negative percent SS predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO negative percent SS successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO negative percent SS unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(tuesdayEight, restoredPredecessor.getStart());
		assertEquals(tuesdaySeventeen, restoredPredecessor.getEnd());
		assertEquals(mondayThirteen, restoredSuccessor.getStart());
		assertEquals(tuesdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SS, restoredDependency.getDependencyType());
		assertEquals(negativeHalfDurationPercent, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isPercent(restoredDependency.getLag()));
		assertEquals(-0.5F, com.microproject.datatype.Duration.getPercentAsDecimal(restoredDependency.getLag()));
		assertEquals(-oneDay / 2, com.microproject.datatype.Duration.millis(restoredDependency.getLeadValue()));
		assertEquals(mondayThirteen, restoredDependency.calcForwardDependencyDate(
			restoredPredecessor.getStart(), restoredPredecessor.getEnd(), true));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateFsFiftyPercentDurationLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 13);
		long wednesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 13);
		long wednesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 12);
		long halfDurationPercent = com.microproject.datatype.Duration.setAsPercent(
			com.microproject.datatype.Duration.setPercentAsDecimal(0L, 0.5F));
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO percent FS predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO percent FS successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO percent FS unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(mondayEight, mondaySeventeen);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FS, halfDurationPercent, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(tuesdayThirteen, successor.getStart());
		assertEquals(wednesdayTwelve, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO percent FS predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO percent FS successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO percent FS unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(mondayEight, restoredPredecessor.getStart());
		assertEquals(mondaySeventeen, restoredPredecessor.getEnd());
		assertEquals(tuesdayThirteen, restoredSuccessor.getStart());
		assertEquals(wednesdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FS, restoredDependency.getDependencyType());
		assertEquals(halfDurationPercent, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isPercent(restoredDependency.getLag()));
		assertEquals(0.5F, com.microproject.datatype.Duration.getPercentAsDecimal(restoredDependency.getLag()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateFfFiftyPercentDurationLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 13);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 13);
		long tuesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 12);
		long halfDurationPercent = com.microproject.datatype.Duration.setAsPercent(
			com.microproject.datatype.Duration.setPercentAsDecimal(0L, 0.5F));
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO percent FF predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO percent FF successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO percent FF unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(mondayEight, mondaySeventeen);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FF, halfDurationPercent, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(mondayThirteen, successor.getStart());
		assertEquals(tuesdayTwelve, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO percent FF predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO percent FF successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO percent FF unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(mondayEight, restoredPredecessor.getStart());
		assertEquals(mondaySeventeen, restoredPredecessor.getEnd());
		assertEquals(mondayThirteen, restoredSuccessor.getStart());
		assertEquals(tuesdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FF, restoredDependency.getDependencyType());
		assertEquals(halfDurationPercent, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isPercent(restoredDependency.getLag()));
		assertEquals(0.5F, com.microproject.datatype.Duration.getPercentAsDecimal(restoredDependency.getLag()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateFfNegativeFiftyPercentDurationLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 13);
		long wednesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 8);
		long wednesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 12);
		long wednesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 13);
		long wednesdaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 17);
		long negativeHalfDurationPercent = com.microproject.datatype.Duration.setAsPercent(
			com.microproject.datatype.Duration.setPercentAsDecimal(0L, -0.5F));
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO negative percent FF predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO negative percent FF successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO negative percent FF unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(wednesdayEight, wednesdaySeventeen);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FF, negativeHalfDurationPercent, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(wednesdayTwelve, predecessor.getEffectiveWorkCalendar().add(
			predecessor.getEnd(), dependency.getLeadValue(), true));
		assertEquals(tuesdayThirteen, successor.getStart());
		assertEquals(wednesdayTwelve, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO negative percent FF predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO negative percent FF successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO negative percent FF unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(wednesdayEight, restoredPredecessor.getStart());
		assertEquals(wednesdaySeventeen, restoredPredecessor.getEnd());
		assertEquals(tuesdayThirteen, restoredSuccessor.getStart());
		assertEquals(wednesdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FF, restoredDependency.getDependencyType());
		assertEquals(negativeHalfDurationPercent, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isPercent(restoredDependency.getLag()));
		assertEquals(-0.5F, com.microproject.datatype.Duration.getPercentAsDecimal(restoredDependency.getLag()));
		assertEquals(-oneDay / 2, com.microproject.datatype.Duration.millis(restoredDependency.getLeadValue()));
		assertEquals(wednesdayTwelve, restoredPredecessor.getEffectiveWorkCalendar().add(
			restoredPredecessor.getEnd(), restoredDependency.getLeadValue(), true));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateFsNegativeFiftyPercentDurationLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 12);
		long mondayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 13);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 13);
		long tuesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 12);
		long negativeHalfDurationPercent = com.microproject.datatype.Duration.setAsPercent(
			com.microproject.datatype.Duration.setPercentAsDecimal(0L, -0.5F));
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO negative percent FS predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO negative percent FS successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO negative percent FS unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(mondayEight, mondaySeventeen);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FS, negativeHalfDurationPercent, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(mondayThirteen, successor.getStart());
		assertEquals(tuesdayTwelve, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO negative percent FS predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO negative percent FS successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO negative percent FS unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(mondayEight, restoredPredecessor.getStart());
		assertEquals(mondaySeventeen, restoredPredecessor.getEnd());
		assertEquals(mondayThirteen, restoredSuccessor.getStart());
		assertEquals(tuesdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FS, restoredDependency.getDependencyType());
		assertEquals(negativeHalfDurationPercent, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isPercent(restoredDependency.getLag()));
		assertEquals(-0.5F, com.microproject.datatype.Duration.getPercentAsDecimal(restoredDependency.getLag()));
		assertEquals(-oneDay / 2, com.microproject.datatype.Duration.millis(restoredDependency.getLeadValue()));
		assertEquals(mondayThirteen, restoredDependency.calcForwardDependencyDate(
			restoredPredecessor.getStart(), restoredPredecessor.getEnd(), true));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateSfFiftyPercentDurationLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 13);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8);
		long tuesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 13);
		long tuesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 12);
		long tuesdaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 17);
		long halfDurationPercent = com.microproject.datatype.Duration.setAsPercent(
			com.microproject.datatype.Duration.setPercentAsDecimal(0L, 0.5F));
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO percent SF predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO percent SF successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO percent SF unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(tuesdayEight, tuesdaySeventeen);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SF, halfDurationPercent, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(tuesdayTwelve, predecessor.getEffectiveWorkCalendar().add(
			predecessor.getStart(), dependency.getLeadValue(), true));
		assertEquals(mondayThirteen, successor.getStart());
		assertEquals(tuesdayTwelve, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO percent SF predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO percent SF successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO percent SF unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(tuesdayEight, restoredPredecessor.getStart());
		assertEquals(tuesdaySeventeen, restoredPredecessor.getEnd());
		assertEquals(mondayThirteen, restoredSuccessor.getStart());
		assertEquals(tuesdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SF, restoredDependency.getDependencyType());
		assertEquals(halfDurationPercent, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isPercent(restoredDependency.getLag()));
		assertEquals(0.5F, com.microproject.datatype.Duration.getPercentAsDecimal(restoredDependency.getLag()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateSfNegativeFiftyPercentDurationLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 13);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 12);
		long tuesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 13);
		long wednesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 8);
		long wednesdaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 17);
		long negativeHalfDurationPercent = com.microproject.datatype.Duration.setAsPercent(
			com.microproject.datatype.Duration.setPercentAsDecimal(0L, -0.5F));
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO negative percent SF predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO negative percent SF successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO negative percent SF unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(wednesdayEight, wednesdaySeventeen);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SF, negativeHalfDurationPercent, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(-oneDay / 2, com.microproject.datatype.Duration.millis(dependency.getLeadValue()));
		assertEquals(tuesdayTwelve, predecessor.getEffectiveWorkCalendar().add(
			predecessor.getStart(), dependency.getLeadValue(), true));
		assertEquals(mondayThirteen, successor.getStart());
		assertEquals(tuesdayTwelve, successor.getEnd());
		assertEquals(mondayEight, unrelated.getStart());
		assertEquals(mondaySeventeen, unrelated.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO negative percent SF predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO negative percent SF successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO negative percent SF unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(wednesdayEight, restoredPredecessor.getStart());
		assertEquals(wednesdaySeventeen, restoredPredecessor.getEnd());
		assertEquals(mondayThirteen, restoredSuccessor.getStart());
		assertEquals(tuesdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SF, restoredDependency.getDependencyType());
		assertEquals(negativeHalfDurationPercent, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isPercent(restoredDependency.getLag()));
		assertEquals(-0.5F, com.microproject.datatype.Duration.getPercentAsDecimal(restoredDependency.getLag()));
		assertEquals(-oneDay / 2, com.microproject.datatype.Duration.millis(restoredDependency.getLeadValue()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateFsFourElapsedHourLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 12);
		long mondaySixteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 16);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdaySixteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 16);
		long fourElapsedHours = com.microproject.datatype.Duration.setAsElapsed(4L * 60L * 60L * 1000L);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO elapsed FS predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO elapsed FS successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO elapsed FS unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(mondayEight, mondayTwelve);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FS, fourElapsedHours, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(mondaySixteen, successor.getStart());
		assertEquals(tuesdaySixteen, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO elapsed FS predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO elapsed FS successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO elapsed FS unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(mondayEight, restoredPredecessor.getStart());
		assertEquals(mondayTwelve, restoredPredecessor.getEnd());
		assertEquals(mondaySixteen, restoredSuccessor.getStart());
		assertEquals(tuesdaySixteen, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FS, restoredDependency.getDependencyType());
		assertEquals(fourElapsedHours, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isElapsed(restoredDependency.getLag()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateFsNegativeFourElapsedHourLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayFourteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 14);
		long mondayTen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 10);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long fourElapsedHours = com.microproject.datatype.Duration.setAsElapsed(4L * 60L * 60L * 1000L);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO negative elapsed FS predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO negative elapsed FS successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO negative elapsed FS unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(3L * 60L * 60L * 1000L);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(mondayEight, mondayFourteen);
		predecessor.setDuration(5L * 60L * 60L * 1000L);
		successor.setManualDates(mondayEight, mondaySeventeen);
		successor.setDuration(3L * 60L * 60L * 1000L);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FS, -fourElapsedHours, this);
		successor.setManuallyScheduled(false);
		project.recalculate();
		long successorFinish = mondayFourteen;
		assertEquals(mondayTen, predecessor.getEnd() + com.microproject.datatype.Duration.millis(dependency.getLag()));
		assertEquals(mondayTen, successor.getStart());
		assertEquals(successorFinish, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO negative elapsed FS predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO negative elapsed FS successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO negative elapsed FS unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(mondayEight, restoredPredecessor.getStart());
		assertEquals(mondayFourteen, restoredPredecessor.getEnd());
		assertEquals(mondayTen, restoredSuccessor.getStart());
		assertEquals(successorFinish, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FS, restoredDependency.getDependencyType());
		assertEquals(-fourElapsedHours, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isElapsed(restoredDependency.getLag()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateSsNegativeFourElapsedHourLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayFour = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 4);
		long tuesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8);
		long tuesdayEleven = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 11);
		long tuesdayFourteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 14);
		long fourElapsedHours = com.microproject.datatype.Duration.setAsElapsed(4L * 60L * 60L * 1000L);
		// Document-derived: Microsoft defines SS endpoints and negative lag as lead/overlap.
		// Exact subtraction and standard-calendar normalization are inferred, not measured.
		// https://support.microsoft.com/en-us/project/link-tasks-in-a-project
		// https://support.microsoft.com/en-us/project/add-lead-or-lag-time-to-a-task
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO negative elapsed SS predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO negative elapsed SS successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO negative elapsed SS unrelated");
		predecessor.setDuration(5L * 60L * 60L * 1000L);
		successor.setDuration(3L * 60L * 60L * 1000L);
		unrelated.setDuration(3L * 60L * 60L * 1000L);
		predecessor.setManualDates(tuesdayEight, tuesdayFourteen);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SS, -fourElapsedHours, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(tuesdayFour, predecessor.getStart() + com.microproject.datatype.Duration.millis(dependency.getLag()));
		assertEquals(tuesdayEight, successor.getStart());
		assertEquals(tuesdayEleven, successor.getEnd());
		assertTrue(successor.getStart() > mondayEight);
		assertEquals(tuesdayEight, predecessor.getStart());
		assertEquals(tuesdayFourteen, predecessor.getEnd());
		assertEquals(mondayEight, unrelated.getStart());
		assertEquals(mondaySeventeen, unrelated.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO negative elapsed SS predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO negative elapsed SS successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO negative elapsed SS unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(tuesdayEight, restoredPredecessor.getStart());
		assertEquals(tuesdayFourteen, restoredPredecessor.getEnd());
		assertEquals(tuesdayEight, restoredSuccessor.getStart());
		assertEquals(tuesdayEleven, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SS, restoredDependency.getDependencyType());
		assertEquals(-fourElapsedHours, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isElapsed(restoredDependency.getLag()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateFfNegativeFourElapsedHourLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayFour = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 4);
		long tuesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8);
		long tuesdayTen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 10);
		long tuesdayFourteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 14);
		long fourElapsedHours = com.microproject.datatype.Duration.setAsElapsed(4L * 60L * 60L * 1000L);
		// Document-derived: Microsoft defines FF endpoint ordering and negative lag as lead.
		// The precise wall-clock boundary and calendar normalization here are inferred.
		// https://support.microsoft.com/en-us/project/link-tasks-in-a-project
		// https://support.microsoft.com/en-us/project/add-lead-or-lag-time-to-a-task
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO negative elapsed FF predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO negative elapsed FF successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO negative elapsed FF unrelated");
		predecessor.setDuration(5L * 60L * 60L * 1000L);
		successor.setDuration(2L * 60L * 60L * 1000L);
		unrelated.setDuration(3L * 60L * 60L * 1000L);
		predecessor.setManualDates(tuesdayEight, tuesdayFourteen);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FF, -fourElapsedHours, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(tuesdayTen, predecessor.getEnd() + com.microproject.datatype.Duration.millis(dependency.getLag()));
		assertEquals(tuesdayEight, successor.getStart());
		assertEquals(tuesdayTen, successor.getEnd());
		assertTrue(successor.getStart() > mondayEight);
		assertEquals(tuesdayEight, predecessor.getStart());
		assertEquals(tuesdayFourteen, predecessor.getEnd());
		assertEquals(mondayEight, unrelated.getStart());
		assertEquals(mondaySeventeen, unrelated.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO negative elapsed FF predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO negative elapsed FF successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO negative elapsed FF unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(tuesdayEight, restoredPredecessor.getStart());
		assertEquals(tuesdayFourteen, restoredPredecessor.getEnd());
		assertEquals(tuesdayEight, restoredSuccessor.getStart());
		assertEquals(tuesdayTen, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FF, restoredDependency.getDependencyType());
		assertEquals(-fourElapsedHours, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isElapsed(restoredDependency.getLag()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateSfNegativeFourElapsedHourLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayFour = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 4);
		long tuesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8);
		long tuesdayEleven = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 11);
		long tuesdayFourteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 14);
		long fourElapsedHours = com.microproject.datatype.Duration.setAsElapsed(4L * 60L * 60L * 1000L);
		// Document-derived: Microsoft defines SF endpoint ordering and negative lag as lead/overlap.
		// The exact wall-clock boundary and standard-calendar normalization below are inferred.
		// https://support.microsoft.com/en-us/project/link-tasks-in-a-project
		// https://support.microsoft.com/en-us/project/add-lead-or-lag-time-to-a-task
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO negative elapsed SF predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO negative elapsed SF successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO negative elapsed SF unrelated");
		predecessor.setDuration(5L * 60L * 60L * 1000L);
		successor.setDuration(3L * 60L * 60L * 1000L);
		unrelated.setDuration(3L * 60L * 60L * 1000L);
		predecessor.setManualDates(tuesdayEight, tuesdayFourteen);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SF, -fourElapsedHours, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(tuesdayFour, predecessor.getStart() + com.microproject.datatype.Duration.millis(dependency.getLag()));
		assertEquals(tuesdayEight, successor.getStart());
		assertEquals(tuesdayEleven, successor.getEnd());
		assertEquals(tuesdayEight, predecessor.getStart());
		assertEquals(tuesdayFourteen, predecessor.getEnd());
		assertEquals(mondayEight, unrelated.getStart());
		assertEquals(mondaySeventeen, unrelated.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO negative elapsed SF predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO negative elapsed SF successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO negative elapsed SF unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(tuesdayEight, restoredPredecessor.getStart());
		assertEquals(tuesdayFourteen, restoredPredecessor.getEnd());
		assertEquals(tuesdayEight, restoredSuccessor.getStart());
		assertEquals(tuesdayEleven, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SF, restoredDependency.getDependencyType());
		assertEquals(-fourElapsedHours, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isElapsed(restoredDependency.getLag()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateSsFourElapsedHourLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 12);
		long mondayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 13);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 13);
		long tuesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 12);
		long fourElapsedHours = com.microproject.datatype.Duration.setAsElapsed(4L * 60L * 60L * 1000L);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO elapsed SS predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO elapsed SS successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO elapsed SS unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(mondayEight, mondayTwelve);
		successor.setManualDates(mondayEight, mondaySeventeen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SS, fourElapsedHours, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(mondayThirteen, successor.getStart());
		assertEquals(tuesdayTwelve, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO elapsed SS predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO elapsed SS successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO elapsed SS unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(mondayEight, restoredPredecessor.getStart());
		assertEquals(mondayTwelve, restoredPredecessor.getEnd());
		assertEquals(mondayThirteen, restoredSuccessor.getStart());
		assertEquals(tuesdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SS, restoredDependency.getDependencyType());
		assertEquals(fourElapsedHours, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isElapsed(restoredDependency.getLag()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateFfFourElapsedHourLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 12);
		long mondayFourteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 14);
		long mondaySixteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 16);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long fourElapsedHours = com.microproject.datatype.Duration.setAsElapsed(4L * 60L * 60L * 1000L);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO elapsed FF predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO elapsed FF successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO elapsed FF unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		long twoHours = oneDay / 4;
		predecessor.setDuration(oneDay);
		successor.setDuration(twoHours);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(mondayEight, mondayTwelve);
		successor.setManualDates(mondayEight, mondayTwelve);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FF, fourElapsedHours, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(mondayFourteen, successor.getStart());
		assertEquals(mondaySixteen, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO elapsed FF predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO elapsed FF successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO elapsed FF unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(mondayEight, restoredPredecessor.getStart());
		assertEquals(mondayTwelve, restoredPredecessor.getEnd());
		assertEquals(mondayFourteen, restoredSuccessor.getStart());
		assertEquals(mondaySixteen, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FF, restoredDependency.getDependencyType());
		assertEquals(fourElapsedHours, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isElapsed(restoredDependency.getLag()));
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFixedDateSfFourElapsedHourLag() throws Exception {
		Project project = projectForRoundTrip();
		project.setWorkCalendar(com.microproject.model.calendar.CalendarService.getInstance().getStandardInstance()
			.copyForBaselineSnapshot());
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayTen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 10);
		long mondayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 12);
		long mondayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 13);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long fourElapsedHours = com.microproject.datatype.Duration.setAsElapsed(4L * 60L * 60L * 1000L);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO elapsed SF predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO elapsed SF successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO elapsed SF unrelated");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		long twoHours = oneDay / 4;
		predecessor.setDuration(oneDay);
		successor.setDuration(twoHours);
		unrelated.setDuration(oneDay);
		predecessor.setManualDates(mondayEight, mondayTwelve);
		successor.setManualDates(mondayEight, mondayTen);
		unrelated.setManualDates(mondayEight, mondaySeventeen);
		DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SF, fourElapsedHours, this);
		successor.setManuallyScheduled(false);
		setProjectStart(project, mondayEight);
		project.recalculate();
		assertEquals(mondayTen, successor.getStart());
		assertEquals(mondayTwelve, successor.getEnd());

		assignPositiveUniqueIds(project);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO elapsed SF predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO elapsed SF successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO elapsed SF unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(predecessorId, restoredPredecessor.getUniqueId());
		assertEquals(successorId, restoredSuccessor.getUniqueId());
		assertEquals(mondayEight, restoredPredecessor.getStart());
		assertEquals(mondayTwelve, restoredPredecessor.getEnd());
		assertEquals(mondayTen, restoredSuccessor.getStart());
		assertEquals(mondayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SF, restoredDependency.getDependencyType());
		assertEquals(fourElapsedHours, restoredDependency.getLag());
		assertTrue(com.microproject.datatype.Duration.isElapsed(restoredDependency.getLag()));
		assertEquals(mondayTwelve, restoredPredecessor.getStart()
			+ com.microproject.datatype.Duration.millis(restoredDependency.getLag()),
			"reloaded SF boundary is predecessor start plus the persisted elapsed lag");
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void successfulRespectLinksManualFsWorkingLagSurvivesMpoRoundTrip() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask predecessor = (NormalTask) firstTask(original);
		predecessor.setName("Respect Links predecessor");
		NormalTask successor = (NormalTask) original.createLocalTaskNode(null).getImpl();
		successor.setName("Respect Links successor");
		long projectStart = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long staleFinish = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long predecessorFinish = staleFinish;
		long predecessorStart = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long successorStart = predecessorStart;
		long successorFinish = staleFinish;
		long eightHours = 8L * 60L * 60L * 1000L;
		original.setStartDate(projectStart);
		predecessor.setDuration(eightHours);
		predecessor.setManualDates(predecessorStart, predecessorFinish);
		predecessor.setManuallyScheduled(true);
		successor.setDuration(eightHours);
		successor.setManualDates(successorStart, successorFinish);
		successor.setManuallyScheduled(true);
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, eightHours, this);

		RespectLinksService.Result result = new RespectLinksService().apply(original, List.of(successor));

		assertEquals(1, result.movedCount());
		assertTrue(successor.isManuallyScheduled(), "Respect Links preserves manual scheduling mode");
		long expectedStart = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 8);
		long expectedFinish = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 17);
		assertEquals(expectedStart, successor.getStart());
		assertEquals(expectedFinish, successor.getEnd());

		Project reopened = loadFromBytes(saveProjectBytes(original));
		NormalTask restoredPredecessor = null;
		NormalTask restoredSuccessor = null;
		for (java.util.Iterator<?> tasks = reopened.getTaskOutlineIterator(); tasks.hasNext();) {
			Task candidate = (Task) tasks.next();
			if ("Respect Links predecessor".equals(candidate.getName())) restoredPredecessor = (NormalTask) candidate;
			if ("Respect Links successor".equals(candidate.getName())) restoredSuccessor = (NormalTask) candidate;
		}
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertTrue(restoredSuccessor.isManuallyScheduled());
		assertEquals(expectedStart, restoredSuccessor.getStart());
		assertEquals(expectedFinish, restoredSuccessor.getEnd());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		Dependency restoredDependency = (Dependency) restoredSuccessor.getPredecessorList().iterator().next();
		assertEquals(DependencyType.Kind.FS, restoredDependency.getDependencyKind());
		assertEquals(eightHours, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
	}

	@Test
	void mpoRoundTripPreservesSfDependencyAndSuccessorStartConstraint() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask predecessor = (NormalTask) firstTask(original);
		predecessor.setName("SF predecessor");
		NormalTask successor = (NormalTask) original.createLocalTaskNode(null).getImpl();
		successor.setName("SNET successor");
		long start = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		long successorStart = java.time.Instant.parse("2030-06-04T08:00:00Z").toEpochMilli();
		long eightHours = 8L * 60L * 60L * 1000L;
		long fourHours = 4L * 60L * 60L * 1000L;
		original.setStartDate(start);
		predecessor.setDuration(eightHours);
		successor.setDuration(fourHours);
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, start);
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.SF, 0L, this);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, successorStart);
		original.recalculate();
		long predecessorEnd = java.time.Instant.parse("2030-06-03T17:00:00Z").toEpochMilli();
		long successorEnd = java.time.Instant.parse("2030-06-04T12:00:00Z").toEpochMilli();
		assertEquals(start, predecessor.getStart());
		assertEquals(predecessorEnd, predecessor.getEnd());
		assertEquals(successorStart, successor.getStart());
		assertEquals(successorEnd, successor.getEnd());

		byte[] archive = saveProjectBytes(original);
		Project reopened = loadFromBytes(archive);
		reopened.recalculate();
		NormalTask restoredPredecessor = null;
		NormalTask restoredSuccessor = null;
		for (java.util.Iterator<?> tasks = reopened.getTaskOutlineIterator(); tasks.hasNext();) {
			Task candidate = (Task) tasks.next();
			if ("SF predecessor".equals(candidate.getName())) restoredPredecessor = (NormalTask) candidate;
			if ("SNET successor".equals(candidate.getName())) restoredSuccessor = (NormalTask) candidate;
		}
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, restoredSuccessor.getConstraintTypeKind());
		assertEquals(successorStart, restoredSuccessor.getConstraintDate());
		assertEquals(start, restoredPredecessor.getStart());
		assertEquals(predecessorEnd, restoredPredecessor.getEnd());
		assertEquals(successorStart, restoredSuccessor.getStart());
		assertEquals(successorEnd, restoredSuccessor.getEnd());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.Kind.SF, restoredDependency.getDependencyKind());
		assertEquals(0L, restoredDependency.getLag());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		assertSame(restoredPredecessor, ((Dependency) restoredSuccessor.getPredecessorList().iterator().next()).getPredecessor());
	}

	@Test
	void mpoRoundTripPreservesSnetAndPositiveSfLagAcrossProjectCalendarException() throws Exception {
		Project project = projectWithIsolatedCalendar();
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 13);
		long mondayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 12);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayMidnight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 0);
		long wednesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 8);
		long wednesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 13);
		long wednesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 12);
		long fourHours = 4L * 60L * 60L * 1000L;
		long eightHours = 8L * 60L * 60L * 1000L;
		project.setStartDate(mondayEight);
		var calendar = (com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar();
		calendar.addOrReplaceException(new com.microproject.model.calendar.WorkDay(tuesdayMidnight));
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO SF lag predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO SF lag successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO SF lag unrelated");
		predecessor.setDuration(fourHours);
		successor.setDuration(fourHours);
		unrelated.setDuration(fourHours);
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayThirteen);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		unrelated.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SF, eightHours, this);
		project.recalculate();
		assertEquals(mondayThirteen, predecessor.getStart());
		assertEquals(mondaySeventeen, predecessor.getEnd());
		assertEquals(wednesdayEight, successor.getStart());
		assertEquals(wednesdayTwelve, successor.getEnd());
		assertEquals(mondayEight, unrelated.getStart());
		assertEquals(mondayTwelve, unrelated.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, successor.getConstraintTypeKind());
		assertEquals(mondayEight, successor.getConstraintDate());
		assertEquals(DependencyType.SF, dependency.getDependencyType());
		assertEquals(eightHours, dependency.getLag());
		assertFalse(calendar.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking());

		assignPositiveUniqueIds(project);
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO SF lag predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO SF lag successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO SF lag unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(mondayThirteen, restoredPredecessor.getStart());
		assertEquals(mondaySeventeen, restoredPredecessor.getEnd());
		assertEquals(wednesdayEight, restoredSuccessor.getStart());
		assertEquals(wednesdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondayTwelve, restoredUnrelated.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, restoredSuccessor.getConstraintTypeKind());
		assertEquals(mondayEight, restoredSuccessor.getConstraintDate());
		assertFalse(((com.microproject.model.calendar.WorkingCalendar) reopened.getWorkCalendar())
			.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SF, restoredDependency.getDependencyType());
		assertEquals(eightHours, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesSnetAndFinishToFinishBoundary() throws Exception {
		verifySnetFfMpoRoundTrip(1,
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17),
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8),
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 17));
		verifySnetFfMpoRoundTrip(2,
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 17),
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8),
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 17));
	}

	@Test
	void mpoRoundTripPreservesSnetAndStartToStartBoundary() throws Exception {
		verifySnetSsMpoRoundTrip(mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8),
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8),
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17));
		verifySnetSsMpoRoundTrip(mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8),
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8),
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 17));
	}

	@Test
	void mpoRoundTripPreservesSnetAndPositiveFsLagAcrossProjectCalendarException() throws Exception {
		long tuesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8);
		long thursdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 6, 8);
		long thursdaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 6, 17);
		long fridayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 7, 8);
		long fridaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 7, 17);
		verifySnetFsLagAcrossProjectException(tuesdayEight,
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 8),
			mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 17), thursdayEight, thursdaySeventeen);
		verifySnetFsLagAcrossProjectException(fridayEight, fridayEight, fridaySeventeen, fridayEight, fridaySeventeen);
	}

	@Test
	void mpoRoundTripPreservesFinishToStartLeadAndSnetAcrossProjectCalendarException() throws Exception {
		Project project = projectForRoundTrip();
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayMidnight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 0);
		long thursdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 6, 12);
		long thursdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 6, 13);
		long fridayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 7, 13);
		long fridayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 7, 12);
		long fridayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 7, 8);
		long fridaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 7, 17);
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		long twelveHourLead = -12L * 60L * 60L * 1000L;
		project.setWorkCalendar(((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).makeScratchCopy());
		var calendar = (com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar();
		calendar.setName("MPO project FS Tuesday exception");
		calendar.addOrReplaceException(new com.microproject.model.calendar.WorkDay(tuesdayMidnight));
		setProjectStart(project, mondayEight);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO FS lead predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO FS lead successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO FS lead unrelated");
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, fridayEight);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		unrelated.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FS, twelveHourLead, this);
		project.recalculate();
		assertEquals(fridayEight, predecessor.getStart());
		assertEquals(fridaySeventeen, predecessor.getEnd());
		assertEquals(thursdayThirteen,
			dependency.getEffectiveWorkCalendar().add(fridaySeventeen, dependency.getLeadValue(), false));
		assertEquals(thursdayThirteen, successor.getStart());
		assertEquals(fridayTwelve, successor.getEnd());
		assertEquals(mondayEight, unrelated.getStart());
		assertEquals(mondaySeventeen, unrelated.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, successor.getConstraintTypeKind());
		assertEquals(mondayEight, successor.getConstraintDate());
		assertEquals(DependencyType.FS, dependency.getDependencyType());
		assertEquals(twelveHourLead, dependency.getLag());
		assertFalse(calendar.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking());

		assignPositiveUniqueIds(project);
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO FS lead predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO FS lead successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO FS lead unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(fridayEight, restoredPredecessor.getStart());
		assertEquals(fridaySeventeen, restoredPredecessor.getEnd());
		assertEquals(thursdayThirteen, restoredSuccessor.getStart());
		assertEquals(fridayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, restoredSuccessor.getConstraintTypeKind());
		assertEquals(mondayEight, restoredSuccessor.getConstraintDate());
		assertFalse(((com.microproject.model.calendar.WorkingCalendar) reopened.getWorkCalendar())
			.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FS, restoredDependency.getDependencyType());
		assertEquals(twelveHourLead, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFinishToFinishLeadAcrossProjectCalendarException() throws Exception {
		Project project = projectWithIsolatedCalendar();
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayMidnight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 0);
		long wednesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 8);
		long wednesdaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 17);
		long eightHours = 8L * 60L * 60L * 1000L;
		long twelveHourLead = -12L * 60L * 60L * 1000L;
		var calendar = (com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar();
		calendar.addOrReplaceException(new com.microproject.model.calendar.WorkDay(tuesdayMidnight));
		setProjectStart(project, mondayEight);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO FF lead predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO FF lead successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO FF lead unrelated");
		predecessor.setDuration(eightHours);
		successor.setDuration(eightHours);
		unrelated.setDuration(eightHours);
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, wednesdayEight);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		unrelated.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FF, twelveHourLead, this);
		project.recalculate();
		assertEquals(wednesdayEight, predecessor.getStart());
		assertEquals(wednesdaySeventeen, predecessor.getEnd());
		assertEquals(mondayEight, successor.getStart());
		assertEquals(mondaySeventeen, successor.getEnd());
		assertEquals(mondayEight, unrelated.getStart());
		assertEquals(mondaySeventeen, unrelated.getEnd());
		assertEquals(DependencyType.FF, dependency.getDependencyType());
		assertEquals(twelveHourLead, dependency.getLag());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, successor.getConstraintTypeKind());
		assertEquals(mondayEight, successor.getConstraintDate());
		assertFalse(calendar.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking(),
			"Tuesday remains a nonworking project-calendar exception");

		assignPositiveUniqueIds(project);
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO FF lead predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO FF lead successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO FF lead unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(wednesdayEight, restoredPredecessor.getStart());
		assertEquals(wednesdaySeventeen, restoredPredecessor.getEnd());
		assertEquals(mondayEight, restoredSuccessor.getStart());
		assertEquals(mondaySeventeen, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, restoredSuccessor.getConstraintTypeKind());
		assertEquals(mondayEight, restoredSuccessor.getConstraintDate());
		assertFalse(((com.microproject.model.calendar.WorkingCalendar) reopened.getWorkCalendar())
			.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking(),
			"MPO reload preserves the Tuesday nonworking exception");
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FF, restoredDependency.getDependencyType());
		assertEquals(twelveHourLead, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesFinishToFinishLeadAndSnetAcrossProjectCalendarException() throws Exception {
		Project project = projectForRoundTrip();
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayTen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 10);
		long mondayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 12);
		long mondayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 13);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayMidnight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 0);
		long wednesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 8);
		long wednesdaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 17);
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		long twelveHourLead = -12L * 60L * 60L * 1000L;
		long twoHours = 2L * 60L * 60L * 1000L;
		project.setWorkCalendar(((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).makeScratchCopy());
		var calendar = (com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar();
		calendar.setName("MPO project FF Tuesday exception with SNET");
		calendar.addOrReplaceException(new com.microproject.model.calendar.WorkDay(tuesdayMidnight));
		setProjectStart(project, mondayEight);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO FF lead SNET predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO FF lead SNET successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO FF lead SNET unrelated");
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, wednesdayEight);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		unrelated.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		successor.setDuration(twoHours);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FF, twelveHourLead, this);
		project.recalculate();
		assertEquals(wednesdayEight, predecessor.getStart());
		assertEquals(wednesdaySeventeen, predecessor.getEnd());
		assertEquals(mondayTwelve,
			dependency.getEffectiveWorkCalendar().add(wednesdaySeventeen, dependency.getLeadValue(), true));
		assertEquals(mondayTen, successor.getStart());
		assertEquals(mondayTwelve, successor.getEnd());
		assertTrue(successor.getEnd() >= mondayTwelve, "FF successor finish meets the required Monday 12:00 boundary");
		assertEquals(mondayEight, unrelated.getStart());
		assertEquals(mondaySeventeen, unrelated.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, successor.getConstraintTypeKind());
		assertEquals(mondayEight, successor.getConstraintDate());
		assertEquals(DependencyType.FF, dependency.getDependencyType());
		assertEquals(twelveHourLead, dependency.getLag());
		assertFalse(calendar.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking());

		assignPositiveUniqueIds(project);
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO FF lead SNET predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO FF lead SNET successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO FF lead SNET unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(wednesdayEight, restoredPredecessor.getStart());
		assertEquals(wednesdaySeventeen, restoredPredecessor.getEnd());
		assertEquals(mondayTen, restoredSuccessor.getStart());
		assertEquals(mondayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, restoredSuccessor.getConstraintTypeKind());
		assertEquals(mondayEight, restoredSuccessor.getConstraintDate());
		assertFalse(((com.microproject.model.calendar.WorkingCalendar) reopened.getWorkCalendar())
			.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FF, restoredDependency.getDependencyType());
		assertEquals(twelveHourLead, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesStartToFinishLeadAndSnetAcrossProjectCalendarException() throws Exception {
		Project project = projectForRoundTrip();
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 13);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayMidnight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 0);
		long wednesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 12);
		long wednesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 13);
		long fridayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 7, 8);
		long fridaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 7, 17);
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		long twelveHourLead = -12L * 60L * 60L * 1000L;
		project.setWorkCalendar(((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).makeScratchCopy());
		var calendar = (com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar();
		calendar.setName("MPO project SF Tuesday exception");
		calendar.addOrReplaceException(new com.microproject.model.calendar.WorkDay(tuesdayMidnight));
		setProjectStart(project, mondayEight);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO SF lead predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO SF lead successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO SF lead unrelated");
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, fridayEight);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		unrelated.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SF, twelveHourLead, this);
		project.recalculate();
		assertEquals(fridayEight, predecessor.getStart());
		assertEquals(fridaySeventeen, predecessor.getEnd());
		assertEquals(wednesdayTwelve,
			dependency.getEffectiveWorkCalendar().add(fridayEight, dependency.getLeadValue(), true));
		assertEquals(mondayThirteen, successor.getStart());
		assertEquals(wednesdayTwelve, successor.getEnd());
		assertEquals(mondayEight, unrelated.getStart());
		assertEquals(mondaySeventeen, unrelated.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, successor.getConstraintTypeKind());
		assertEquals(mondayEight, successor.getConstraintDate());
		assertEquals(DependencyType.SF, dependency.getDependencyType());
		assertEquals(twelveHourLead, dependency.getLag());
		assertFalse(calendar.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking());

		assignPositiveUniqueIds(project);
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO SF lead predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO SF lead successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO SF lead unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(fridayEight, restoredPredecessor.getStart());
		assertEquals(fridaySeventeen, restoredPredecessor.getEnd());
		assertEquals(mondayThirteen, restoredSuccessor.getStart());
		assertEquals(wednesdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, restoredSuccessor.getConstraintTypeKind());
		assertEquals(mondayEight, restoredSuccessor.getConstraintDate());
		assertFalse(((com.microproject.model.calendar.WorkingCalendar) reopened.getWorkCalendar())
			.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SF, restoredDependency.getDependencyType());
		assertEquals(twelveHourLead, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesStartToStartLeadAndSnetAcrossProjectCalendarException() throws Exception {
		Project project = projectWithIsolatedCalendar();
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayMidnight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 0);
		long wednesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 8);
		long wednesdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 12);
		long wednesdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 13);
		long wednesdaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 17);
		long thursdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 6, 13);
		long thursdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 6, 12);
		long fridayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 7, 8);
		long fridaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 7, 17);
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		long twelveHourLead = -12L * 60L * 60L * 1000L;
		var calendar = (com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar();
		calendar.addOrReplaceException(new com.microproject.model.calendar.WorkDay(tuesdayMidnight));
		setProjectStart(project, mondayEight);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO SS lead predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO SS lead successor");
		NormalTask unrelated = (NormalTask) project.createLocalTaskNode(null).getImpl();
		unrelated.setName("MPO SS lead unrelated");
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		unrelated.setDuration(oneDay);
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, fridayEight);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		unrelated.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SS, twelveHourLead, this);
		project.recalculate();
		assertEquals(fridayEight, predecessor.getStart());
		assertEquals(fridaySeventeen, predecessor.getEnd());
		assertEquals(wednesdayThirteen,
			dependency.getEffectiveWorkCalendar().add(fridayEight, dependency.getLeadValue(), false));
		assertEquals(wednesdayThirteen, successor.getStart());
		assertEquals(thursdayTwelve, successor.getEnd());
		assertEquals(mondayEight, unrelated.getStart());
		assertEquals(mondaySeventeen, unrelated.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, successor.getConstraintTypeKind());
		assertEquals(mondayEight, successor.getConstraintDate());
		assertEquals(DependencyType.SS, dependency.getDependencyType());
		assertEquals(twelveHourLead, dependency.getLag());
		assertFalse(calendar.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking());

		assignPositiveUniqueIds(project);
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO SS lead predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO SS lead successor");
		NormalTask restoredUnrelated = (NormalTask) findByName(reopened, "MPO SS lead unrelated");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertNotNull(restoredUnrelated);
		assertEquals(fridayEight, restoredPredecessor.getStart());
		assertEquals(fridaySeventeen, restoredPredecessor.getEnd());
		assertEquals(wednesdayThirteen, restoredSuccessor.getStart());
		assertEquals(thursdayTwelve, restoredSuccessor.getEnd());
		assertEquals(mondayEight, restoredUnrelated.getStart());
		assertEquals(mondaySeventeen, restoredUnrelated.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, restoredSuccessor.getConstraintTypeKind());
		assertEquals(mondayEight, restoredSuccessor.getConstraintDate());
		assertFalse(((com.microproject.model.calendar.WorkingCalendar) reopened.getWorkCalendar())
			.getConcreteInstance().getWorkDay(tuesdayMidnight).isWorking());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SS, restoredDependency.getDependencyType());
		assertEquals(twelveHourLead, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	private void verifySnetFsLagAcrossProjectException(long snet, long expectedInitialSuccessorStart, long expectedInitialSuccessorFinish,
		long expectedSuccessorStart, long expectedSuccessorFinish) throws Exception {
		Project project = projectForRoundTrip();
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayMidnight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 0);
		project.setWorkCalendar(((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).makeScratchCopy());
		((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).setName(
			"MPO project Tuesday exception");
		((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).addOrReplaceException(
			new com.microproject.model.calendar.WorkDay(tuesdayMidnight));
		setProjectStart(project, mondayEight);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO SNET lag predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO SNET lag successor");
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, snet);
		project.recalculate();
		assertEquals(mondayEight, predecessor.getStart());
		assertEquals(mondaySeventeen, predecessor.getEnd());
		assertEquals(snet, successor.getConstraintDate(), "retain the authored SNET even on a calendar exception");
		assertEquals(expectedInitialSuccessorStart, successor.getStart(), "work starts on the next feasible working period");
		assertEquals(expectedInitialSuccessorFinish, successor.getEnd());
		var originalEffectiveCalendar = predecessor.getEffectiveWorkCalendar();
		String originalTuesdayWorkDay = originalEffectiveCalendar.getConcreteInstance().getWorkDay(tuesdayMidnight).toString();
		long originalLagBoundary = originalEffectiveCalendar.add(mondaySeventeen, oneDay, true);

		long positiveLag = oneDay;
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FS, positiveLag, this);
		project.recalculate();
		assertEquals(DependencyType.FS, dependency.getDependencyType());
		assertEquals(positiveLag, dependency.getLag());
		assertEquals(mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 6, 8), dependency.getDate(true));
		assertEquals(mondayEight, predecessor.getStart());
		assertEquals(mondaySeventeen, predecessor.getEnd());
		assertEquals(expectedSuccessorStart, successor.getStart());
		assertEquals(expectedSuccessorFinish, successor.getEnd());
		assertNull(predecessor.getWorkCalendar(), "source predecessor inherits the project calendar");
		assertNull(successor.getWorkCalendar(), "source successor inherits the project calendar");

		assignPositiveUniqueIds(project);
		Project reopened = loadFromBytes(saveProjectBytes(project));
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO SNET lag predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO SNET lag successor");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		long restoredDependencyBoundaryBeforeRecalculation = restoredDependency.getDate(true);
		org.junit.jupiter.api.Assertions.assertAll("restored calendar and dependency diagnostics before recalculation",
			() -> assertNull(restoredPredecessor.getWorkCalendar(), "restored predecessor inherits project calendar"),
			() -> assertNull(restoredSuccessor.getWorkCalendar(), "restored successor inherits project calendar"),
			() -> assertEquals(originalEffectiveCalendar.getName(),
				restoredPredecessor.getEffectiveWorkCalendar().getName(), "effective calendar owner/name"),
			() -> assertEquals(originalTuesdayWorkDay, restoredPredecessor.getEffectiveWorkCalendar()
				.getConcreteInstance().getWorkDay(tuesdayMidnight).toString(), "date-specific Tuesday lookup"),
			() -> assertEquals(originalLagBoundary, restoredPredecessor.getEffectiveWorkCalendar()
				.add(mondaySeventeen, oneDay, true), "positive-lag add result"),
			() -> assertEquals("MPO project Tuesday exception", reopened.getWorkCalendar().getName()));
		reopened.recalculate();
		assertEquals(mondayEight, restoredPredecessor.getStart());
		assertEquals(mondaySeventeen, restoredPredecessor.getEnd());
		assertEquals(expectedSuccessorStart, restoredSuccessor.getStart(),
			"recalculated schedule after pre-recalculation dependency boundary "
				+ restoredDependencyBoundaryBeforeRecalculation);
		assertEquals(expectedSuccessorFinish, restoredSuccessor.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET,
			restoredSuccessor.getConstraintTypeKind());
		assertEquals(snet, restoredSuccessor.getConstraintDate());
		assertEquals("MPO project Tuesday exception", reopened.getWorkCalendar().getName());
		assertTrue(java.util.Arrays.stream(((com.microproject.model.calendar.WorkingCalendar)
			reopened.getWorkCalendar()).getExceptionDays())
			.anyMatch(exception -> exception.getStart() == tuesdayMidnight));
		assertEquals(DependencyType.FS, restoredDependency.getDependencyType());
		assertEquals(positiveLag, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	private void verifySnetSsMpoRoundTrip(long predecessorStart, long snet, long expectedPredecessorFinish)
		throws Exception {
		Project project = projectForRoundTrip();
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long mondaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 17);
		long tuesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8);
		long tuesdaySeventeen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 17);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO SNET SS predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO SNET SS successor");
		setProjectStart(project, mondayEight);
		long oneDay = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		predecessor.setDuration(oneDay);
		successor.setDuration(oneDay);
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, predecessorStart);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, snet);
		project.recalculate();
		assertEquals(predecessorStart, predecessor.getStart());
		assertEquals(expectedPredecessorFinish, predecessor.getEnd());
		assertEquals(snet, successor.getStart());
		assertEquals(snet == mondayEight ? mondaySeventeen : tuesdaySeventeen, successor.getEnd());

		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.SS, 0L, this);
		project.recalculate();
		assertEquals(predecessorStart, dependency.getDate(true));
		long expectedSuccessorFinish = tuesdaySeventeen;
		assertEquals(predecessorStart, predecessor.getStart());
		assertEquals(expectedPredecessorFinish, predecessor.getEnd());
		assertEquals(tuesdayEight, successor.getStart());
		assertEquals(expectedSuccessorFinish, successor.getEnd());

		assignPositiveUniqueIds(project);
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO SNET SS predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO SNET SS successor");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertEquals(predecessorStart, restoredPredecessor.getStart());
		assertEquals(expectedPredecessorFinish, restoredPredecessor.getEnd());
		assertEquals(tuesdayEight, restoredSuccessor.getStart());
		assertEquals(expectedSuccessorFinish, restoredSuccessor.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET,
			restoredSuccessor.getConstraintTypeKind());
		assertEquals(snet, restoredSuccessor.getConstraintDate());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SS, restoredDependency.getDependencyType());
		assertEquals(0L, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	private void verifySnetFfMpoRoundTrip(int predecessorDurationDays, long expectedPredecessorFinish,
		long expectedSuccessorStart, long expectedSuccessorFinish) throws Exception {
		Project project = projectForRoundTrip();
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long tuesdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 8);
		NormalTask predecessor = (NormalTask) firstTask(project);
		predecessor.setName("MPO SNET FF predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("MPO SNET FF successor");
		setProjectStart(project, mondayEight);
		predecessor.setDuration(predecessorDurationDays
			* com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		successor.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, tuesdayEight);
		project.recalculate();
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FF, 0L, this);
		project.recalculate();
		assertEquals(mondayEight, predecessor.getStart());
		assertEquals(expectedPredecessorFinish, predecessor.getEnd());
		assertEquals(expectedSuccessorStart, successor.getStart());
		assertEquals(expectedSuccessorFinish, successor.getEnd());
		assertEquals(DependencyType.FF, dependency.getDependencyType());
		assertEquals(0L, dependency.getLag());

		assignPositiveUniqueIds(project);
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "MPO SNET FF predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "MPO SNET FF successor");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertEquals(mondayEight, restoredPredecessor.getStart());
		assertEquals(expectedPredecessorFinish, restoredPredecessor.getEnd());
		assertEquals(expectedSuccessorStart, restoredSuccessor.getStart());
		assertEquals(expectedSuccessorFinish, restoredSuccessor.getEnd());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET,
			restoredSuccessor.getConstraintTypeKind());
		assertEquals(tuesdayEight, restoredSuccessor.getConstraintDate());
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.FF, restoredDependency.getDependencyType());
		assertEquals(0L, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
	}

	@Test
	void mpoRoundTripPreservesSetFieldsSsWorkingLagAndRecalculatedSchedule() throws Exception {
		long mondayEight = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		long tuesdayEight = java.time.Instant.parse("2030-06-04T08:00:00Z").toEpochMilli();
		long tuesdayThirteen = java.time.Instant.parse("2030-06-04T13:00:00Z").toEpochMilli();
		long tuesdayTwelve = java.time.Instant.parse("2030-06-04T12:00:00Z").toEpochMilli();
		long fourWorkingHours = 4L * 60L * 60L * 1000L;
		long workingDayLag = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("set-fields-mpo", undo), undo);
		project.initialize(false, false);
		setProjectStart(project, mondayEight);

		NormalTask predecessor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		predecessor.setName("SetFields SS predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("SetFields SS successor");
		predecessor.setDuration(fourWorkingHours);
		successor.setDuration(fourWorkingHours);
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		predecessor.getCurrentSchedule().setStart(mondayEight);
		successor.getCurrentSchedule().setStart(mondayEight);
		project.recalculate();
		Dependency dependency = DependencyService.getInstance().newDependency(
			predecessor, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		DependencyService.getInstance().setFields(
			dependency, workingDayLag, DependencyType.Kind.SS, this);
		assertEquals(DependencyType.SS, dependency.getDependencyType());
		assertEquals(workingDayLag, dependency.getLag());
		assertEquals(tuesdayEight, dependency.getDate(true), "the converted SS link's standard-calendar date");
		project.recalculate();
		assertEquals(tuesdayEight, successor.getStart());
		assertEquals(tuesdayTwelve, successor.getEnd());

		assignPositiveUniqueIds(project);
		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		Task restoredPredecessor = findByName(reopened, "SetFields SS predecessor");
		Task restoredSuccessor = findByName(reopened, "SetFields SS successor");
		assertNotNull(restoredPredecessor);
		assertNotNull(restoredSuccessor);
		assertEquals(1, restoredPredecessor.getSuccessorList().size());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SS, restoredDependency.getDependencyType());
		assertEquals(workingDayLag, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		assertEquals(1, restoredSuccessor.getPredecessorList().size());
		assertSame(restoredDependency, restoredSuccessor.getPredecessorList().iterator().next());
		assertEquals(tuesdayEight, restoredSuccessor.getStart());
		assertEquals(tuesdayTwelve, restoredSuccessor.getEnd());
	}

	@Test
	void mpoRoundTripPreservesProjectAndExplicitTaskCalendarsForSetFieldsSsLag() throws Exception {
		// Match TaskLinkAndBarScheduleTransitionsTest's document-derived predecessor-calendar contract;
		// Microsoft defines dependency endpoints and documents calendars/lag, but not which calendar owns lag.
		// https://support.microsoft.com/en-us/project/link-tasks-in-a-project
		// https://support.microsoft.com/en-us/project/how-project-schedules-tasks-behind-the-scenes
		// https://support.microsoft.com/en-us/project/add-lead-or-lag-time-to-a-task
		long mondayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 3, 8);
		long tuesday = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 4, 0);
		long wednesday = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 5, 0);
		long thursdayEight = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 6, 8);
		long thursdayThirteen = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 6, 13);
		long thursdayTwelve = mpoCalendarTimestamp(2030, java.util.Calendar.JUNE, 6, 12);
		long fourHours = 4L * 60L * 60L * 1000L;
		long eightHours = 8L * 60L * 60L * 1000L;
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("calendar-mpo", undo), undo);
		project.initialize(false, false);
		project.setWorkCalendar(((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).makeScratchCopy());
		((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).setName("MPO project Tuesday exception");
		((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).addOrReplaceException(
			new com.microproject.model.calendar.WorkDay(tuesday));
		setProjectStart(project, mondayEight);
		NormalTask predecessor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		predecessor.setName("Calendar SS predecessor");
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		successor.setName("Calendar SS successor");
		var predecessorCalendar = com.microproject.model.calendar.WorkingCalendar.getInstanceBasedOn(project.getWorkCalendar());
		predecessorCalendar.setName("MPO predecessor Wednesday exception");
		predecessorCalendar.addOrReplaceException(new com.microproject.model.calendar.WorkDay(wednesday));
		predecessor.setWorkCalendar(predecessorCalendar);
		predecessor.setDuration(fourHours);
		successor.setDuration(fourHours);
		predecessor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		successor.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, mondayEight);
		assertNull(successor.getWorkCalendar(), "source successor inherits the project calendar");
		predecessor.getCurrentSchedule().setStart(mondayEight);
		successor.getCurrentSchedule().setStart(mondayEight);
		Dependency dependency = DependencyService.getInstance().newDependency(predecessor, successor,
			DependencyType.FS, 0L, this);
		DependencyService.getInstance().setFields(dependency, eightHours, DependencyType.Kind.SS, this);
		project.recalculate();
		assertEquals(thursdayEight, successor.getStart());
		assertEquals(thursdayTwelve, successor.getEnd());

		assignPositiveUniqueIds(project);
		Map<String, byte[]> saved = readEntries(saveProjectBytes(project));
		tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
		var metadata = mapper.readTree(saved.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		assertEquals("MPO project Tuesday exception", metadata.path("projectCalendar").path("name").asText());
		var serializedTaskCalendar = metadata.path("tasks").findValues("calendar").stream()
			.filter(value -> value.path("name").asText().equals("MPO predecessor Wednesday exception"))
			.findFirst().orElseThrow();
		assertTrue(serializedTaskCalendar.path("baseProjectCalendar").asBoolean(),
			"explicit task calendar must retain its project-calendar base reference");
		assertMalformedTaskCalendarInheritanceRejected(saved, mapper,
			"MPO predecessor Wednesday exception");
		Map<String, byte[]> lateMalformed = new LinkedHashMap<>(saved);
		var lateRoot = (tools.jackson.databind.node.ObjectNode) mapper.readTree(
			lateMalformed.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		((tools.jackson.databind.node.ObjectNode) lateRoot.path("tasks")
			.get(lateRoot.path("tasks").size() - 1)).put("constraintType", Integer.MAX_VALUE);
		lateMalformed.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(lateRoot));
		updateEntryChecksum(lateMalformed, MpoFileImporter.TASK_SCHEDULES_ENTRY);
		Map<String, byte[]> noScheduleSidecar = new LinkedHashMap<>(lateMalformed);
		var emptySchedule = mapper.createObjectNode();
		emptySchedule.put("version", 1);
		emptySchedule.putArray("tasks");
		noScheduleSidecar.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(emptySchedule));
		updateEntryChecksum(noScheduleSidecar, MpoFileImporter.TASK_SCHEDULES_ENTRY);
		var calendarService = com.microproject.model.calendar.CalendarService.getInstance();
		var calendarsBefore = calendarService.getDerivedCalendars();
		long registrationsBefore = com.microproject.model.calendar.CalendarRegistryTestProbe.derivedRegistrations();
		Project ordinary = loadFromBytes(zip(noScheduleSidecar).toByteArray());
		var calendarsAfterWithoutSidecar = calendarService.getDerivedCalendars();
		long registrationsAfterWithoutSidecar = com.microproject.model.calendar.CalendarRegistryTestProbe.derivedRegistrations();
		assertTrue(calendarsAfterWithoutSidecar.containsAll(calendarsBefore),
			"ordinary load must preserve the existing live calendar identities");
		assertThrows(IOException.class, () -> readFromBytes(zip(lateMalformed).toByteArray()),
			"a late malformed task must reject the complete schedule sidecar");
		var calendarsAfterMalformed = calendarService.getDerivedCalendars();
		long registrationsAfterMalformed = com.microproject.model.calendar.CalendarRegistryTestProbe.derivedRegistrations();
		assertTrue(calendarsAfterMalformed.containsAll(calendarsAfterWithoutSidecar),
			"rejected load must preserve the prior live calendar identities");
		assertEquals(registrationsAfterWithoutSidecar - registrationsBefore,
			registrationsAfterMalformed - registrationsAfterWithoutSidecar,
			"malformed schedule metadata must not register calendars beyond ordinary MPO loading");
		java.lang.ref.Reference.reachabilityFence(ordinary);
		Project reopened = loadFromBytes(zip(saved).toByteArray());
		reopened.recalculate();
		NormalTask restoredPredecessor = (NormalTask) findByName(reopened, "Calendar SS predecessor");
		NormalTask restoredSuccessor = (NormalTask) findByName(reopened, "Calendar SS successor");
		assertEquals("MPO project Tuesday exception", reopened.getWorkCalendar().getName());
		assertEquals("MPO predecessor Wednesday exception", restoredPredecessor.getWorkCalendar().getName());
		assertNull(restoredSuccessor.getWorkCalendar(), "restored successor inherits the project calendar");
		assertSame(reopened.getWorkCalendar(), restoredPredecessor.getWorkCalendar().getBaseCalendar(),
			"explicit task calendar must inherit from the restored project calendar instance");
		assertTrue(java.util.Arrays.stream(((com.microproject.model.calendar.WorkingCalendar)
			reopened.getWorkCalendar()).getExceptionDays()).anyMatch(day -> day.getStart() == tuesday));
		assertTrue(java.util.Arrays.stream(((com.microproject.model.calendar.WorkingCalendar)
			restoredPredecessor.getWorkCalendar()).getExceptionDays()).anyMatch(day -> day.getStart() == wednesday));
		assertFalse(metadata.path("tasks").findValues("taskUid").isEmpty());
		assertFalse(metadata.path("tasks").findParents("calendar").stream()
			.anyMatch(taskNode -> taskNode.path("taskUid").asLong() == successor.getUniqueId()),
			"an inherited task must not acquire explicit calendar metadata");
		assertEquals(thursdayEight, restoredSuccessor.getStart());
		assertEquals(thursdayTwelve, restoredSuccessor.getEnd());
		Dependency restoredDependency = (Dependency) restoredPredecessor.getSuccessorList().iterator().next();
		assertEquals(DependencyType.SS, restoredDependency.getDependencyType());
		assertEquals(eightHours, restoredDependency.getLag());
		assertSame(restoredPredecessor, restoredDependency.getPredecessor());
		assertSame(restoredSuccessor, restoredDependency.getSuccessor());
		Map<String, byte[]> legacy = new LinkedHashMap<>(saved);
		var legacyMetadata = (tools.jackson.databind.node.ObjectNode) mapper.readTree(
			legacy.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		legacyMetadata.remove("projectCalendar");
		for (var taskNode : legacyMetadata.path("tasks"))
			((tools.jackson.databind.node.ObjectNode) taskNode).remove("calendar");
		legacy.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(legacyMetadata));
		updateEntryChecksum(legacy, MpoFileImporter.TASK_SCHEDULES_ENTRY);
		assertDoesNotThrow(() -> loadFromBytes(zip(legacy).toByteArray()),
			"old MPO without optional calendar metadata must retain content.xml-derived calendars");
	}

	@Test
	void releasedMpoWriterBaselineCostFixtureKeepsItsModelCurrencyAndUpgradesOnSave() throws Exception {
		Path fixture = Path.of("modules", "microproject_exchange", "testdata", "mpo",
			"legacy-assignment-baseline-cost-probe.mpo");
		if (!Files.isRegularFile(fixture))
			fixture = Path.of("testdata", "mpo", "legacy-assignment-baseline-cost-probe.mpo");
		byte[] archive = Files.readAllBytes(fixture);
		assertEquals("f13568bbcae62cfa4973d3bf471c1c5a0a2eff6be2dec24fc4e122369d95d3ad", sha256(archive));
		Map<String, byte[]> entries = readEntries(archive);
		byte[] oldSchedules = entries.get(MpoFileImporter.TASK_SCHEDULES_ENTRY);
		if (oldSchedules != null) {
			var oldMetadata = new tools.jackson.databind.ObjectMapper().readTree(oldSchedules);
			assertFalse(oldMetadata.has("projectCalendar"), "released fixture predates optional project calendar data");
			assertTrue(oldMetadata.path("tasks").findValues("calendar").isEmpty(),
				"released fixture predates optional task calendar data");
		}
		String meta = new String(entries.get(MpoFileImporter.META_ENTRY), StandardCharsets.UTF_8);
		assertTrue(meta.contains("applicationVersion=\"0.0.24\""));
		assertFalse(meta.contains("assignmentBaselineCostUnit"), "Released archive predates the unit marker");
		String projectXml = new String(entries.get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		assertTrue(projectXml.contains("<Type>5</Type><UID>1</UID>"));
		assertTrue(projectXml.contains("<Value>125</Value>"), "Released writer stored model currency directly");
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		assertEquals(sha256(entries.get(MpoFileImporter.PROJECT_ENTRY)),
			manifest.replaceFirst("(?s).*projectSha256=\"([^\"]+)\".*", "$1"));
		assertEquals(sha256(entries.get(MpoFileImporter.PROJECT_ENTRY)),
			manifest.replaceFirst("(?s).*path=\"content.xml\" sha256=\"([^\"]+)\".*", "$1"));

		Project reopened = loadFromBytes(archive);
		assertEquals(125.0d, ((NormalTask) firstTask(reopened)).getBaselineCost(0), 0.00001d,
			"MPO migration restores the released writer's model-currency baseline contour");
		NormalTask nativeTask = (NormalTask) firstTask(reopened);
		com.microproject.model.assignment.Assignment nativeAssignment =
			(com.microproject.model.assignment.Assignment) nativeTask.getAssignments().iterator().next();
		assertEquals(7.5d, nativeAssignment.getResource().getCostPerUse(), 0.00001d,
			"The released standard MSPDI resource writer already stored CostPerUse in hundredths");
		Project external = checkOpened(new com.microproject.exchange.mpx.MspImporter().importProject(
			new ByteArrayInputStream(entries.get(MpoFileImporter.PROJECT_ENTRY)), "xml", (progress, label) -> { }));
		assertEquals(1.25d, ((NormalTask) firstTask(external)).getBaselineCost(0), 0.00001d,
			"The same literal 125 in ordinary MSPDI means 1.25 normalized currency units");
		assertEquals(7.5d, ((com.microproject.model.assignment.Assignment) ((NormalTask) firstTask(external))
			.getAssignments().iterator().next()).getResource().getCostPerUse(), 0.00001d,
			"Ordinary MSPDI resource CostPerUse keeps the standard hundredths conversion");
		ByteArrayOutputStream upgraded = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(reopened, upgraded));
		Map<String, byte[]> upgradedEntries = readEntries(upgraded.toByteArray());
		assertTrue(new String(upgradedEntries.get(MpoFileImporter.META_ENTRY), StandardCharsets.UTF_8)
			.contains("assignmentBaselineCostUnit=\"mspdi-hundredths\""));
		Project upgradedReload = loadFromBytes(upgraded.toByteArray());
		assertEquals(125.0d, ((NormalTask) firstTask(upgradedReload)).getBaselineCost(0), 0.00001d,
			"Resaving marks converted rows, preventing a second 100x conversion");
	}

	@Test
	void legacyMpoAssignmentBaselineCostRowsUpgradeToMspdiCurrencyUnits() throws Exception {
		String xml = "<Project><Assignment>"
			+ "<TimephasedData><Type>5</Type><Value>0.001</Value></TimephasedData>"
			+ "<TimephasedData><Type>4</Type><Value>8</Value></TimephasedData>"
			+ "<TimephasedData><Type>23</Type><Value>1.25</Value></TimephasedData>"
			+ "</Assignment><Task><TimephasedData><Type>5</Type><Value>0.001</Value></TimephasedData></Task></Project>";
		String migrated = new String(MpoManifest.migrateLegacyAssignmentBaselineCosts(
			xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)), java.nio.charset.StandardCharsets.UTF_8);
		assertTrue(migrated.contains("<Type>5</Type><Value>0.1</Value>"),
			"Legacy slot-zero baseline currency rows gain MSPDI hundredths while preserving sub-cent value");
		assertTrue(migrated.contains("<Type>4</Type><Value>8</Value>"),
			"Baseline work rows remain unchanged");
		assertTrue(migrated.contains("<Type>23</Type><Value>125</Value>"),
			"Numbered baseline currency rows use the same conversion");
		assertTrue(migrated.contains("<Task><TimephasedData><Type>5</Type><Value>0.001</Value></TimephasedData></Task>"),
			"Type 5 rows outside Assignment elements are not migrated");
	}

	@Test
	void saveFailureFeedbackDistinguishesConflictFromLockFailureAndNamesRecoveryCopy() {
		Path recoveryCopy = Path.of("C:/projects/recovery.mpo");
		MpoConflictRecoveryException conflict = new MpoConflictRecoveryException(recoveryCopy, List.of());
		MpoConflictRecoveryException lockFailure = MpoConflictRecoveryException.lockUnavailable(
			recoveryCopy, new IOException("locked"));

		assertTrue(conflict.userFacingMessage().contains(recoveryCopy.toString()));
		assertTrue(lockFailure.userFacingMessage().contains(recoveryCopy.toString()));
		assertNotEquals(conflict.userFacingMessage(), lockFailure.userFacingMessage());
	}

	@AfterEach
	void closeOwnedExtractionSessions() {
		MpoExtractionOwnershipRegistry.closeAll();
		MpoFileImporter.setExtractionWorkspaceRoot(null);
	}

	@Test
	void mpoRoundTripPreservesPerTaskTextStyle() throws Exception {
		Project project = projectForRoundTrip();
		Task styled = firstTask(project);
		styled.setFontFamily("Dialog");
		styled.setFontSize(15);
		styled.setFontColor(Integer.valueOf(0x2457A6));
		styled.setFontBold(true);
		styled.setFontItalic(true);
		styled.setFontStrikethrough(true);
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive));

		Task reopened = firstTask(load(new MpoFileImporter(), new ByteArrayInputStream(archive.toByteArray())));
		assertEquals("Dialog", reopened.getFontFamily());
		assertEquals(15, reopened.getFontSize());
		assertEquals(Integer.valueOf(0x2457A6), reopened.getFontColor());
		assertTrue(reopened.isFontBold() && reopened.isFontItalic() && reopened.isFontStrikethrough(),
			"MPO must keep the task text style that Format Painter and Text Styles write");
	}

	@Test
	void mpoTextStyleUnderlineAndFillColorRoundTripAndOlderFilesDefault() throws Exception {
		Project project = projectForRoundTrip();
		Task styled = firstTask(project);
		styled.setFontUnderline(true);
		styled.setFontBackground(Integer.valueOf(0xFFE699));
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive));
		Task reopened = firstTask(loadFromBytes(archive.toByteArray()));
		assertTrue(reopened.isFontUnderline(), "underline must round-trip");
		assertEquals(Integer.valueOf(0xFFE699), reopened.getFontBackground(), "cell fill color must round-trip");

		// A file written before underline and fill existed has neither key: it must load as defaults,
		// and a task that uses neither must not write them.
		Project legacy = projectForRoundTrip();
		firstTask(legacy).setFontBold(true);
		ByteArrayOutputStream legacyArchive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(legacy, legacyArchive));
		String styles = new String(readEntries(legacyArchive.toByteArray()).get(MpoFileImporter.TASK_TEXT_STYLES_ENTRY),
			StandardCharsets.UTF_8);
		assertFalse(styles.contains("underline") || styles.contains("fillColor"), styles);
		Task older = firstTask(loadFromBytes(legacyArchive.toByteArray()));
		assertTrue(older.isFontBold());
		assertFalse(older.isFontUnderline());
		assertNull(older.getFontBackground());
	}

	@Test
	void mpoDisplayOnTimelineRoundTripsAndOlderFilesDefaultToFalse() throws Exception {
		Project project = projectForRoundTrip();
		firstTask(project).setDisplayOnTimeline(true);
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive));
		assertTrue(firstTask(loadFromBytes(archive.toByteArray())).isDisplayOnTimeline(), "timeline flag must round-trip");

		Project plain = projectForRoundTrip();
		firstTask(plain).setFontBold(true);
		ByteArrayOutputStream plainArchive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(plain, plainArchive));
		String styles = new String(readEntries(plainArchive.toByteArray()).get(MpoFileImporter.TASK_TEXT_STYLES_ENTRY),
			StandardCharsets.UTF_8);
		assertFalse(styles.contains("displayOnTimeline"), styles);
		assertFalse(firstTask(loadFromBytes(plainArchive.toByteArray())).isDisplayOnTimeline());
	}

	@Test
	void ganttDrawingsSurviveMpoSaveAndReload() throws Exception {
		Project project = projectForRoundTrip();
		Task task = firstTask(project);
		GanttDrawings drawings = project.getGanttDrawings();
		GanttDrawing rectangle = drawings.add(project, GanttDrawing.Kind.RECTANGLE, task.getUniqueId(),
				GanttDrawing.AnchorSide.END, 12.5, 3.25, 40, 12, 0xFF102030, 0xFFFFFF00, "note");
		GanttDrawing text = drawings.add(project, GanttDrawing.Kind.TEXT_BOX, task.getUniqueId(),
				GanttDrawing.AnchorSide.START, 4, 5, 60, 14, 0xFF445566, 0, "label");

		byte[] bytes = saveProjectBytes(project);
		Project reopened = loadFromBytes(bytes);
		GanttDrawings restored = reopened.findTransientDocumentState(GanttDrawings.class);
		assertNotNull(restored);
		assertEquals(2, restored.size());
		GanttDrawing restoredRectangle = restored.find(rectangle.id());
		assertNotNull(restoredRectangle);
		assertEquals(GanttDrawing.Kind.RECTANGLE, restoredRectangle.kind());
		assertEquals(firstTask(reopened).getUniqueId(), restoredRectangle.anchorTaskUniqueId());
		assertEquals(GanttDrawing.AnchorSide.END, restoredRectangle.anchorSide());
		assertEquals(12.5, restoredRectangle.x(), 1e-9);
		assertEquals(3.25, restoredRectangle.y(), 1e-9);
		assertEquals(40, restoredRectangle.width(), 1e-9);
		assertEquals(12, restoredRectangle.height(), 1e-9);
		assertEquals(0xFF102030, restoredRectangle.lineColor());
		assertEquals(0xFFFFFF00, restoredRectangle.fillColor());
		assertEquals("note", restoredRectangle.text());
		GanttDrawing restoredText = restored.find(text.id());
		assertNotNull(restoredText);
		assertEquals(GanttDrawing.Kind.TEXT_BOX, restoredText.kind());
		assertEquals(GanttDrawing.AnchorSide.START, restoredText.anchorSide());
		assertEquals(0, restoredText.fillColor());
		assertEquals("label", restoredText.text());
		assertEquals(List.of(rectangle.id(), text.id()),
				restored.getDrawings().stream().map(GanttDrawing::id).toList(),
				"the painting order is preserved");
	}

	@Test
	void mpoWithoutGanttDrawingsRestoresNoDrawings() throws Exception {
		Project reopened = loadFromBytes(saveProjectBytes(projectForRoundTrip()));
		GanttDrawings restored = reopened.findTransientDocumentState(GanttDrawings.class);
		assertTrue(restored == null || restored.isEmpty(), "a document without the entry has no drawings");
	}

	@Test
	void pertManualPositionsSurviveRepeatedMpoSaveAndReload() throws Exception {
		Project project = projectForRoundTrip();
		Task originalTask = firstTask(project);
		originalTask.setUniqueId(-1L);
		long originalUid = originalTask.getUniqueId();
		PertManualPositions positions = project.getOrCreateTransientDocumentState(
			PertManualPositions.class, PertManualPositions::new);
		positions.putPosition(originalUid, new PertManualPositions.Position(432.5, 217.25));

		byte[] firstSave = saveProjectBytes(project);
		Map<Long, Long> taskIdentities = MpoSidecarJson.readTaskIdentities(readEntries(firstSave)
			.get(MpoFileImporter.TASK_IDENTITIES_ENTRY));
		long serializedUid = taskIdentities.get(originalUid);
		assertNotEquals(originalUid, serializedUid, "fixture must exercise model-to-MSPDI UID remapping");
		Project reopened = loadFromBytes(firstSave);
		Task reopenedTask = firstTask(reopened);
		PertManualPositions restored = reopened.findTransientDocumentState(PertManualPositions.class);
		assertNotNull(restored);
		assertEquals(serializedUid, reopenedTask.getUniqueId());
		assertEquals(new PertManualPositions.Position(432.5, 217.25), restored.getPosition(reopenedTask.getUniqueId()));

		Project resaved = loadFromBytes(saveProjectBytes(reopened));
		PertManualPositions restoredAgain = resaved.findTransientDocumentState(PertManualPositions.class);
		assertNotNull(restoredAgain);
		assertEquals(new PertManualPositions.Position(432.5, 217.25),
			restoredAgain.getPosition(firstTask(resaved).getUniqueId()),
			"a reload must retain the identity used by the next save");
	}

	@Test
	void loadedPertManualPositionsFollowMovesAndClearsOnSubsequentMpoSaves() throws Exception {
		Project original = projectForRoundTrip();
		Task originalTask = firstTask(original);
		PertManualPositions initialPositions = original.getOrCreateTransientDocumentState(
			PertManualPositions.class, PertManualPositions::new);
		initialPositions.putPosition(originalTask.getUniqueId(), new PertManualPositions.Position(100, 200));

		Project opened = loadFromBytes(saveProjectBytes(original));
		Task openedTask = firstTask(opened);
		PertManualPositions openedPositions = opened.findTransientDocumentState(PertManualPositions.class);
		assertNotNull(openedPositions);
		openedPositions.putPosition(openedTask.getUniqueId(), new PertManualPositions.Position(350, 475));

		byte[] movedArchive = saveProjectBytes(opened);
		Project movedReload = loadFromBytes(movedArchive);
		Task movedTask = firstTask(movedReload);
		PertManualPositions movedPositions = movedReload.findTransientDocumentState(PertManualPositions.class);
		assertNotNull(movedPositions);
		assertEquals(new PertManualPositions.Position(350, 475), movedPositions.getPosition(movedTask.getUniqueId()),
			"a save after moving a restored box must use its current position, not the loaded sidecar bytes");

		movedPositions.clear();
		byte[] clearedArchive = saveProjectBytes(movedReload);
		assertFalse(readEntries(clearedArchive).containsKey(MpoFileImporter.PERT_MANUAL_POSITIONS_ENTRY),
			"clearing manual positions must remove the preserved PERT sidecar entry");
		Project clearedReload = loadFromBytes(clearedArchive);
		PertManualPositions clearedPositions = clearedReload.findTransientDocumentState(PertManualPositions.class);
		assertTrue(clearedPositions == null || clearedPositions.isEmpty(),
			"cleared manual positions must remain cleared after MPO reload");
	}

	@Test
	void mpoRejectsCorruptedTaskTextStyleInsteadOfClampingIt() throws Exception {
		Project project = projectForRoundTrip();
		firstTask(project).setFontBold(true);
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive));
		Map<String, byte[]> entries = readEntries(archive.toByteArray());
		String styles = new String(entries.get(MpoFileImporter.TASK_TEXT_STYLES_ENTRY), StandardCharsets.UTF_8);
		assertTrue(styles.contains("\"fontSize\":0"), styles);
		for (String corrupted : List.of("\"fontSize\":99", "\"fontSize\":1.5")) {
			byte[] tampered = styles.replace("\"fontSize\":0", corrupted).getBytes(StandardCharsets.UTF_8);
			entries.put(MpoFileImporter.TASK_TEXT_STYLES_ENTRY, tampered);
			updateManifestChecksum(entries, MpoFileImporter.TASK_TEXT_STYLES_ENTRY, tampered);
			byte[] mpo = zip(entries).toByteArray();
			assertThrows(Exception.class, () -> readFromBytes(mpo),
				"MPO must reject a task text style outside the model's 0..72 point range: " + corrupted);
		}
	}

	@Test
	void loadProjectDoesNotCloseCallerOwnedInputStream() throws Exception {
		Project project = projectForRoundTrip();
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive));
		class CloseTrackingInputStream extends ByteArrayInputStream {
			boolean closed;
			CloseTrackingInputStream(byte[] data) { super(data); }
			@Override public void close() { closed = true; }
		}
		CloseTrackingInputStream input = new CloseTrackingInputStream(archive.toByteArray());
		assertTrue(load(new MpoFileImporter(), input) != null);
		assertFalse(input.closed, "MPO loader must not close a caller-owned stream");
	}

	@Test
	void mpoSnapshotSerializationRetainsTheUnderlyingFailureCause() {
		IOException failure = assertThrows(IOException.class,
				() -> new MpoFileImporter().saveProject(null, new ByteArrayOutputStream()));
		assertTrue(failure.getCause() != null,
				"MPO snapshot serialization must retain the MSPDI failure cause");
	}

	@Test
	void operationLogSemanticLimitsAreRejectedBeforeProjectImport() throws Exception {
		Project project = projectForRoundTrip();
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive));
		Map<String, byte[]> entries = readEntries(archive.toByteArray());
		String documentId = manifestDocumentId(entries);
		String parent = "00000000-0000-0000-0000-000000000001";
		StringBuilder parents = new StringBuilder("[");
		for (int i = 0; i < MpoFileImporter.MAX_OPERATION_PARENTS + 1; i++) {
			if (i > 0) parents.append(',');
			parents.append('"').append(parent).append('"');
		}
		parents.append(']');
		String operation = "{\"id\":\"00000000-0000-0000-0000-000000000002\","
			+ "\"actorId\":\"00000000-0000-0000-0000-000000000003\",\"sequence\":1,"
			+ "\"parents\":" + parents + ",\"kind\":\"task.update\","
			+ "\"entityId\":\"00000000-0000-0000-0000-000000000004\",\"payload\":{}}\n";
		entries.put(MpoFileImporter.OPERATIONS_ENTRY,
			("{\"type\":\"header\",\"schemaVersion\":1,\"documentId\":\"" + documentId + "\"}\n" + operation)
				.getBytes(StandardCharsets.UTF_8));
		updateManifestChecksum(entries, MpoFileImporter.OPERATIONS_ENTRY, entries.get(MpoFileImporter.OPERATIONS_ENTRY));
		assertThrows(IOException.class, () -> new MpoFileImporter().loadProject(new ByteArrayInputStream(zip(entries).toByteArray())));
	}

	@Test
	void ccpmHistorySemanticLimitIsRejectedBeforeProjectImport() throws Exception {
		Project project = projectForRoundTrip();
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive));
		Map<String, byte[]> entries = readEntries(archive.toByteArray());
		StringBuilder history = new StringBuilder();
		for (int i = 0; i < MpoFileImporter.MAX_CCPM_HISTORY_ENTRIES + 1; i++) history.append("{}\n");
		byte[] historyBytes = history.toString().getBytes(StandardCharsets.UTF_8);
		entries.put(MpoFileImporter.CCPM_HISTORY_ENTRY, historyBytes);
		updateManifestChecksum(entries, MpoFileImporter.CCPM_HISTORY_ENTRY, historyBytes);
		assertThrows(IOException.class, () -> new MpoFileImporter().loadProject(new ByteArrayInputStream(zip(entries).toByteArray())));
	}

	@Test
	void mpoSaveCreatesANewDestinationDirectory() throws Exception {
		Project project = projectForRoundTrip();
		File root = java.nio.file.Files.createTempDirectory("mpo-new-folder-").toFile();
		root.deleteOnExit();
		File destination = new File(root, "nested" + File.separator + "plan.mpo");
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(destination.getAbsolutePath());
		writer.setProject(project);

		writer.exportFile();

		assertTrue(destination.isFile(), "MPO save must create a missing destination directory");
		MpoFileImporter reader = new MpoFileImporter();
		reader.setFileName(destination.getAbsolutePath());
		try (java.io.FileInputStream input = new java.io.FileInputStream(destination)) {
			assertTrue(load(reader, input) != null, "newly saved MPO must be readable");
		}
	}

	@Test
	void hiddenTaskVisibilitySurvivesMpoSaveAndReload() throws Exception {
		Project original = projectForRoundTrip();
		Task task = firstTask(original);
		task.setHiddenTask(true);

		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		Project reopened = loadFromBytes(archive.toByteArray());

		Task restored = firstTask(reopened);
		assertTrue(restored.isHiddenTask(), "MPO reload must preserve hidden task visibility");
	}

	@Test
	void taskColumnLayoutSurvivesMpoSaveAndReload() throws Exception {
		Project original = projectForRoundTrip();
		FieldDictionary dictionary = FieldDictionary.getInstance();
		SpreadSheetFieldArray layout = new SpreadSheetFieldArray();
		layout.add(dictionary.getFieldFromId("Field.name"));
		layout.add(dictionary.getFieldFromId("Field.duration"));
		layout.add(dictionary.getFieldFromId("Field.percentComplete"));
		layout.setWidths(new ArrayList<>(List.of(240, 88, 72)));
		layout.setManualWidths(new ArrayList<>(List.of(true, false, true)));
		original.setFieldArray(layout);

		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		Project reopened = loadFromBytes(archive.toByteArray());
		SpreadSheetFieldArray restored = reopened.getFieldArray();

		assertEquals(List.of("Field.name", "Field.duration", "Field.percentComplete"),
			restored.stream().map(Field::getId).toList());
		assertEquals(240, restored.getWidth(0));
		assertEquals(88, restored.getWidth(1));
		assertEquals(72, restored.getWidth(2));
		assertTrue(restored.isManualWidth(0));
		assertFalse(restored.isManualWidth(1));
		assertTrue(restored.isManualWidth(2));
	}

	@Test
	void mpoSidecarAndManifestBytesStayIdenticalToTheJackson2Writer() throws Exception {
		byte[] projectXml = "<Project/>".getBytes(StandardCharsets.UTF_8);
		assertEquals("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
			+ "<manifest format=\"mpof\" formatVersion=\"2.0\" projectEntry=\"content.xml\""
			+ " projectSha256=\"4fd24be83f7dd636f6e2e8f456dfa559f1ca9c7346e1d10a5358db346b1300b9\"/>\n",
			MpoManifest.manifestFor(projectXml));

		Project original = projectForRoundTrip();
		FieldDictionary dictionary = FieldDictionary.getInstance();
		SpreadSheetFieldArray layout = new SpreadSheetFieldArray();
		layout.add(dictionary.getFieldFromId("Field.name"));
		layout.add(dictionary.getFieldFromId("Field.duration"));
		layout.setWidths(new ArrayList<>(List.of(240, 88)));
		layout.setManualWidths(new ArrayList<>(List.of(true, false)));
		original.setFieldArray(layout);
		assertEquals("{\"fields\":[{\"id\":\"Field.name\",\"width\":240,\"manual\":true},"
			+ "{\"id\":\"Field.duration\",\"width\":88,\"manual\":false}]}",
			new String(MpoViewStateJson.layoutJson(original), StandardCharsets.UTF_8));

		Task task = firstTask(original);
		task.setHiddenTask(true);
		String identities = "{\"" + task.getUniqueId() + "\":101}";
		assertEquals("{\"version\":1,\"hiddenTaskUniqueIds\":[101]}",
			new String(MpoViewStateJson.visibilityJson(original, identities), StandardCharsets.UTF_8));
	}

	@Test
	void malformedSidecarJsonStillFailsWithIOException() {
		Project project = projectForRoundTrip();
		assertThrows(IOException.class,
			() -> MpoViewStateJson.restoreLayout(project, "{\"fields\":[".getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	void headerWrapOffSurvivesMpoSaveAndReloadWhileDefaultLayoutsStayUnchanged() throws Exception {
		FieldDictionary dictionary = FieldDictionary.getInstance();
		Project defaults = projectForRoundTrip();
		SpreadSheetFieldArray plain = new SpreadSheetFieldArray();
		plain.add(dictionary.getFieldFromId("Field.name"));
		plain.add(dictionary.getFieldFromId("Field.duration"));
		defaults.setFieldArray(plain);
		ByteArrayOutputStream defaultArchive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(defaults, defaultArchive));
		String defaultLayout = new String(readEntries(defaultArchive.toByteArray()).get(MpoFileImporter.LAYOUT_ENTRY),
			StandardCharsets.UTF_8);
		assertFalse(defaultLayout.contains("wrapHeader"), "default layouts keep the previous bytes");
		assertTrue(loadFromBytes(defaultArchive.toByteArray()).getFieldArray().isHeaderWrap(1),
			"a layout without the key loads with wrapping on");

		Project original = projectForRoundTrip();
		SpreadSheetFieldArray layout = new SpreadSheetFieldArray();
		layout.add(dictionary.getFieldFromId("Field.name"));
		layout.add(dictionary.getFieldFromId("Field.duration"));
		layout.add(dictionary.getFieldFromId("Field.percentComplete"));
		layout.setWidths(new ArrayList<>(List.of(240, 88, 72)));
		layout.setHeaderWraps(new ArrayList<>(List.of(true, false, true)));
		original.setFieldArray(layout);
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		SpreadSheetFieldArray restored = loadFromBytes(archive.toByteArray()).getFieldArray();
		assertTrue(restored.isHeaderWrap(0));
		assertFalse(restored.isHeaderWrap(1));
		assertTrue(restored.isHeaderWrap(2));
	}

	@Test
	void columnCellWrapsRemainNativeAndKeepViewScopesSeparate() throws Exception {
		FieldDictionary dictionary = FieldDictionary.getInstance();
		Project original = projectForRoundTrip();
		SpreadSheetFieldArray layout = new SpreadSheetFieldArray();
		layout.add(dictionary.getFieldFromId("Field.name"));
		layout.add(dictionary.getFieldFromId("Field.duration"));
		original.setFieldArray(layout);

		ByteArrayOutputStream legacyArchive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, legacyArchive));
		var legacyEntries = readEntries(legacyArchive.toByteArray());
		assertFalse(new String(legacyEntries.get(MpoFileImporter.LAYOUT_ENTRY), StandardCharsets.UTF_8)
				.contains("wrapCell"));
		assertFalse(legacyEntries.containsKey(MpoFileImporter.SHEET_COLUMN_WRAPS_ENTRY));
		Project legacy = loadFromBytes(legacyArchive.toByteArray());
		assertFalse(legacy.getFieldArray().isCellWrap(0));
		assertFalse(legacy.getFieldArray().isCellWrap(1));

		setColumnWrapTestState(original, layout);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, output));
		Project loaded = loadFromBytes(output.toByteArray());
		assertTrue(loaded.getFieldArray().isCellWrap(0));
		assertFalse(loaded.getFieldArray().isCellWrap(1));
		assertTrue(loaded.getFieldArray().isHeaderWrap(0));
		assertEquals(java.util.Set.of("Field.name"), SheetColumnWraps.get(
				loaded, SheetColumnWraps.View.TASK_USAGE));
		assertEquals(java.util.Set.of("Field.name", "Field.notes"), SheetColumnWraps.get(
				loaded, SheetColumnWraps.View.RESOURCE_SHEET));
		assertEquals(java.util.Set.of("Field.notes"), SheetColumnWraps.get(
				loaded, SheetColumnWraps.View.RESOURCE_USAGE));
		assertTrue(SheetColumnWraps.get(legacy,
				SheetColumnWraps.View.TASK_USAGE).isEmpty());
	}

	@Test
	void staleSaveProtectsBothSharedTaskAndScopedCellWraps() throws Exception {
		FieldDictionary dictionary = FieldDictionary.getInstance();
		Project initial = projectForRoundTrip();
		SpreadSheetFieldArray layout = new SpreadSheetFieldArray();
		layout.add(dictionary.getFieldFromId("Field.name"));
		layout.add(dictionary.getFieldFromId("Field.duration"));
		initial.setFieldArray(layout);
		File shared = File.createTempFile("mpo-cell-wrap-conflict", ".mpo");
		shared.deleteOnExit();
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();

		Project local = load(shared);
		Project remote = load(shared);
		setColumnWrapTestState(remote, remote.getFieldArray());
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(shared.getAbsolutePath());
		writer.setProject(remote);
		writer.exportFile();
		byte[] remoteBytes = Files.readAllBytes(shared.toPath());

		firstTask(local).setName("stale editor task edit");
		writer.setProject(local);
		var conflict = assertThrows(MpoConflictRecoveryException.class, writer::exportFile);
		assertTrue(conflict.conflicts().stream().anyMatch(value -> value.entityId().endsWith("layout.json#wrapCell")));
		assertTrue(conflict.conflicts().stream().anyMatch(value -> value.entityId().endsWith(MpoFileImporter.SHEET_COLUMN_WRAPS_ENTRY)));
		org.junit.jupiter.api.Assertions.assertArrayEquals(remoteBytes, Files.readAllBytes(shared.toPath()));
		assertEquals("stale editor task edit", firstTask(local).getName());
		setColumnWrapTestState(local, local.getFieldArray());
		assertDoesNotThrow(writer::exportFile, "matching wraps resolve the save issue");
		assertTrue(load(shared).getFieldArray().isCellWrap(0));
	}

	private static void setColumnWrapTestState(Project project, SpreadSheetFieldArray layout) {
		layout.setCellWraps(new ArrayList<>(List.of(true, false)));
		SheetColumnWraps.set(project,
				SheetColumnWraps.View.TASK_USAGE, java.util.Set.of("Field.name"));
		SheetColumnWraps.set(project,
				SheetColumnWraps.View.RESOURCE_SHEET, java.util.Set.of("Field.name", "Field.notes"));
		SheetColumnWraps.set(project,
				SheetColumnWraps.View.RESOURCE_USAGE, java.util.Set.of("Field.notes"));
	}

	@Test
	void columnAlignmentSurvivesMpoSaveAndReloadWhileDefaultLayoutsStayUnchanged() throws Exception {
		FieldDictionary dictionary = FieldDictionary.getInstance();
		Project defaults = projectForRoundTrip();
		SpreadSheetFieldArray plain = new SpreadSheetFieldArray();
		plain.add(dictionary.getFieldFromId("Field.name"));
		plain.add(dictionary.getFieldFromId("Field.duration"));
		defaults.setFieldArray(plain);
		ByteArrayOutputStream defaultArchive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(defaults, defaultArchive));
		String defaultLayout = new String(readEntries(defaultArchive.toByteArray()).get(MpoFileImporter.LAYOUT_ENTRY),
			StandardCharsets.UTF_8);
		assertFalse(defaultLayout.contains("align"), "default layouts keep the previous bytes");

		Project original = projectForRoundTrip();
		SpreadSheetFieldArray layout = new SpreadSheetFieldArray();
		layout.add(dictionary.getFieldFromId("Field.name"));
		layout.add(dictionary.getFieldFromId("Field.duration"));
		layout.add(dictionary.getFieldFromId("Field.percentComplete"));
		layout.setAlignments(new ArrayList<>(List.of(SpreadSheetFieldArray.ALIGN_RIGHT,
			SpreadSheetFieldArray.ALIGN_DEFAULT, SpreadSheetFieldArray.ALIGN_CENTER)));
		original.setFieldArray(layout);
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		SpreadSheetFieldArray restored = loadFromBytes(archive.toByteArray()).getFieldArray();
		assertEquals(SpreadSheetFieldArray.ALIGN_RIGHT, restored.getAlignment(0));
		assertEquals(SpreadSheetFieldArray.ALIGN_DEFAULT, restored.getAlignment(1));
		assertEquals(SpreadSheetFieldArray.ALIGN_CENTER, restored.getAlignment(2));
	}

	@Test
	void mpoPreservesUnknownExtensionBytesAcrossLoadAndSave() throws Exception {
		Project project = projectForRoundTrip();
		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		String extensionPath = "future/vendor-state.bin";
		byte[] extension = new byte[] { 0, 1, 2, (byte) 0xFE, (byte) 0xFF };
		entries.put(extensionPath, extension);
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		manifest = manifest.replace("</manifest>", "<entry path=\"" + extensionPath + "\" sha256=\""
			+ sha256(extension) + "\"/></manifest>");
		entries.put(MpoFileImporter.MANIFEST_ENTRY, manifest.getBytes(StandardCharsets.UTF_8));

		Project reopened = loadFromBytes(zip(entries).toByteArray());
		ByteArrayOutputStream resaved = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(reopened, resaved);

		assertArrayEquals(extension, readEntries(resaved.toByteArray()).get(extensionPath));
	}

	@Test
	void taskOwnedSplitIntervalsSurviveMpoSaveAndReload() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(3L * day);
		long splitFrom = task.getStart() + 4L * 60L * 60L * 1000L;
		long splitTo = splitFrom + 60L * 60L * 1000L;
		List<TaskSplitInterval> expected = List.of(new TaskSplitInterval(
			splitFrom - task.getStart(), splitTo - task.getStart()));
		task.restoreTaskSplitIntervals(this, expected);

		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		Project reopened = loadFromBytes(archive.toByteArray());
		NormalTask restored = (NormalTask) firstTask(reopened);

		assertEquals(expected, restored.getTaskSplitIntervals());
		List<String> projected = new ArrayList<>();
		restored.consumeIntervals(interval -> projected.add(interval.getStart() + ":" + interval.getEnd()));
		assertTrue(projected.size() > 1, "reloaded task projection must render the split gap: " + projected
			+ " / " + restored.getStart() + ".." + restored.getEnd() + " / " + expected);
	}

	@Test
	void mpoRoundTripPreservesImportedAndLevelingSplitOriginsIndependently() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		TaskSplitInterval leveling = new TaskSplitInterval(4L * 60L * 60L * 1000L,
			5L * 60L * 60L * 1000L);
		TaskSplitInterval imported = new TaskSplitInterval(8L * 60L * 60L * 1000L,
			9L * 60L * 60L * 1000L);
		task.restoreTaskSplitProvenance(List.of(), List.of(leveling), List.of(imported));

		Project reopened = loadFromBytes(saveProjectBytes(original));
		NormalTask restored = (NormalTask) firstTask(reopened);
		assertTrue(restored.getManualTaskSplitIntervals().isEmpty());
		assertEquals(List.of(leveling), restored.getLevelingTaskSplitIntervals());
		assertEquals(List.of(imported), restored.getImportedTaskSplitIntervals());
		assertEquals(List.of(leveling, imported), restored.getTaskSplitIntervals());

		assertTrue(restored.clearLevelingGeneratedSplits(this));
		assertTrue(restored.getLevelingTaskSplitIntervals().isEmpty());
		assertEquals(List.of(imported), restored.getImportedTaskSplitIntervals());
		assertEquals(List.of(imported), restored.getTaskSplitIntervals());
	}

	@Test
	void savingOverAnExistingFileKeepsTheTaskDataMspdiCannotHold(@org.junit.jupiter.api.io.TempDir Path folder) throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(3L * day);
		List<TaskSplitInterval> split = List.of(new TaskSplitInterval(4L * 60L * 60L * 1000L, 5L * 60L * 60L * 1000L));
		task.restoreTaskSplitIntervals(this, split);
		task.setFontBold(true);
		task.setHiddenTask(true);
		long start = task.getStart();
		long finish = task.getEnd();

		Path file = folder.resolve("saved twice.mpo");
		for (int save = 0; save < 2; save++) {
			MpoFileImporter writer = new MpoFileImporter();
			writer.setFileName(file.toString());
			writer.setProject(original);
			writer.exportFile();
		}

		NormalTask reopened = (NormalTask) firstTask(loadFromBytes(Files.readAllBytes(file)));
		org.junit.jupiter.api.Assertions.assertAll(
			() -> assertEquals(split, reopened.getTaskSplitIntervals()),
			() -> assertTrue(reopened.isFontBold(), "text style"),
			() -> assertTrue(reopened.isHiddenTask(), "hidden flag"),
			() -> assertEquals(start, reopened.getStart()),
			() -> assertEquals(finish, reopened.getEnd()));
	}

	@Test
	void assignmentNotesSurviveMpoRoundTripWithoutChangingOtherAssignments() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		task.setUniqueId(780101L);
		Resource resource = original.getResourcePool().newResourceInstance();
		resource.setName("Notes resource");
		((com.microproject.model.resource.ResourceImpl) resource).setUniqueId(780102L);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		assignment.setNotes("割り当てメモ\nSecond line & details");
		Object savedDetail = assignment.backupDetail();
		assignment.setNotes("Changed");
		assignment.restoreDetail(savedDetail);
		assertEquals("割り当てメモ\nSecond line & details", assignment.getNotes());
		Resource other = original.getResourcePool().newResourceInstance();
		other.setName("Other resource");
		((com.microproject.model.resource.ResourceImpl) other).setUniqueId(780103L);
		AssignmentService.getInstance().newAssignment(task, other, 1D, 0L, this);
		long resourceId = resource.getUniqueId();
		long otherId = other.getUniqueId();
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		NormalTask reopened = (NormalTask) firstTask(loadFromBytes(archive.toByteArray()));
		assertEquals(task.getUniqueId(), reopened.getUniqueId());
		Assignment restored = null;
		Assignment restoredOther = null;
		for (Object value : reopened.getAssignments()) {
			Assignment candidate = (Assignment) value;
			if (candidate.getResource() != null && resourceId == candidate.getResource().getUniqueId())
				restored = candidate;
			if (candidate.getResource() != null && otherId == candidate.getResource().getUniqueId())
				restoredOther = candidate;
		}
		assertNotNull(restored);
		assertEquals("割り当てメモ\nSecond line & details", restored.getNotes());
		assertNotNull(restoredOther);
		assertTrue(restoredOther.getNotes() == null || restoredOther.getNotes().isEmpty());
	}

	@Test
	void assignmentLevelingSplitStateSurvivesMpoSaveReloadAndClear() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		boolean manuallyScheduled = task.isManuallyScheduled();
		Resource resource = original.getResourcePool().newResourceInstance();
		resource.setName("Leveling resource");
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		long manualFrom = assignment.getEffectiveWorkCalendar().add(assignment.getStart(),
			com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR, false);
		long manualTo = assignment.getEffectiveWorkCalendar().add(manualFrom,
			com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR, false);
		assertTrue(com.microproject.schedule.ScheduleService.getInstance().split(this, assignment, manualFrom,
			manualTo, null));
		assertEquals(assignment.getWork(null), assignment.getWorkContour().calcTotalWork(assignment.getDurationMillis()),
			"manual assignment contour must match scalar work before leveling");
		long beforeDuration = assignment.getDurationMillis();
		String beforeContour = assignment.getWorkContour().toString(beforeDuration);
		long beforeStart = assignment.getStart();
		long beforeEnd = assignment.getEnd();
		List<com.microproject.model.task.TaskSplitInterval> manualTaskSplits = task.getManualTaskSplitIntervals();
		long from = assignment.getEffectiveWorkCalendar().add(assignment.getStart(),
			5L * com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR, false);
		long to = assignment.getEffectiveWorkCalendar().add(from,
			com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR, false);
		assertTrue(com.microproject.schedule.ScheduleService.getInstance().splitForLeveling(this, assignment, from, to));
		assertEquals(assignment.getWork(null), assignment.getWorkContour().calcTotalWork(assignment.getDurationMillis()),
			"manual and generated split contours must match scalar work before MPO export");
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		Map<String, byte[]> entries = readEntries(archive.toByteArray());
		tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
		tools.jackson.databind.JsonNode sidecar = mapper.readTree(entries.get(MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY));
		assertEquals(1, sidecar.path("assignments").size());
		long serializedAssignmentUid = sidecar.path("assignments").get(0).path("assignmentUid").longValue();
		assertTrue(serializedAssignmentUid > 0L);
		Map<String, byte[]> legacyEntries = new LinkedHashMap<>(entries);
		tools.jackson.databind.node.ObjectNode legacySidecar = (tools.jackson.databind.node.ObjectNode)
			mapper.readTree(entries.get(MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY));
		legacySidecar.put("version", 1);
		for (tools.jackson.databind.JsonNode record : legacySidecar.path("assignments"))
			((tools.jackson.databind.node.ObjectNode) record).remove("sourceContourMatchesGenerated");
		byte[] legacySidecarBytes = mapper.writeValueAsBytes(legacySidecar);
		legacyEntries.put(MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY, legacySidecarBytes);
		updateManifestChecksum(legacyEntries, MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY, legacySidecarBytes);
		Project legacyReopened = loadFromBytes(zip(legacyEntries).toByteArray());
		NormalTask legacyTask = (NormalTask) firstTask(legacyReopened);
		Assignment legacyAssignment = null;
		for (Object value : legacyTask.getAssignments()) {
			Assignment candidate = (Assignment) value;
			if (candidate.getUniqueId() == serializedAssignmentUid) legacyAssignment = candidate;
		}
		assertNotNull(legacyAssignment, "v1 sidecar must still load and restore assignment provenance");
		assertNotNull(legacyAssignment.getLevelingSplitState(), "v1 provenance must remain available for Clear");
		// Prove the wire boundary through an actual checksum-valid archive, not a JSON helper.
		// Disable the v2 contour remap: both saved values should be observable verbatim here.
		long maxPlainMillis = 144_115_188_075_855_871L; // 2^57 - 1, independent of the reader
		var record = (tools.jackson.databind.node.ObjectNode) legacySidecar.path("assignments").get(0);
		record.put("beforeDuration", maxPlainMillis);
		record.put("generatedDuration", maxPlainMillis);
		legacyEntries.put(MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY, mapper.writeValueAsBytes(legacySidecar));
		updateEntryChecksum(legacyEntries, MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY);
		Project atLimit = loadFromBytes(zip(legacyEntries).toByteArray());
		var limitState = MpoTaskExtensionsJson.findAssignmentByUniqueId(atLimit, serializedAssignmentUid).getLevelingSplitState();
		assertEquals(maxPlainMillis, limitState.beforeDuration());
		assertEquals(maxPlainMillis, limitState.generatedDuration());
		for (String field : List.of("beforeDuration", "generatedDuration")) {
			record.put(field, maxPlainMillis + 1);
			legacyEntries.put(MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY, mapper.writeValueAsBytes(legacySidecar));
			updateEntryChecksum(legacyEntries, MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY);
			assertEquals("Invalid or duplicate MPO assignment leveling identity",
				assertThrows(IOException.class, () -> readFromBytes(zip(legacyEntries).toByteArray())).getMessage(), field);
			record.put(field, maxPlainMillis);
		}
		legacyAssignment.extend(legacyAssignment.getStart(), legacyAssignment.getEnd(),
			com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR);
		assertThrows(IllegalStateException.class,
			() -> new ResourceLevelingService().clear(legacyReopened, null, null),
			"v1 sidecars without the normalization marker must retain strict contour-edit rejection");

		Project reopened = loadFromBytes(archive.toByteArray());
		NormalTask restoredTask = (NormalTask) firstTask(reopened);
		Assignment restored = null;
		for (Object value : restoredTask.getAssignments()) {
			Assignment candidate = (Assignment) value;
			if (candidate.getUniqueId() == serializedAssignmentUid) restored = candidate;
		}
		assertNotNull(restored, "the sidecar must follow the serializer's native assignment UID mapping");
		assertNotNull(restored.getLevelingSplitState());
		assertTrue(restored.hasImportedTimephasedWork(), "MPO reload must exercise imported split work profiles");
		assertEquals(manuallyScheduled, restoredTask.isManuallyScheduled(), "MPO reload must preserve task scheduling mode");
		assertEquals(manualTaskSplits, restoredTask.getManualTaskSplitIntervals(),
			"MPO reload must preserve task-owned manual split state");
		new ResourceLevelingService().clear(reopened, reopened.getUndoController().getEditSupport());
		assertNull(restored.getLevelingSplitState());
		assertFalse(restored.hasImportedTimephasedWork(),
			"clearing generated splits must discard stale imported profiles when no actual work exists");
		assertEquals(beforeDuration, restored.getDurationMillis());
		assertEquals(beforeContour, restored.getWorkContour().toString(beforeDuration));
		assertEquals(beforeStart, restored.getStart(), "clear must retain the pre-leveling assignment start");
		assertEquals(beforeEnd, restored.getEnd(), "clear must retain the pre-leveling assignment finish");
		assertEquals(manuallyScheduled, restoredTask.isManuallyScheduled(), "clear must retain the task scheduling mode");
		assertEquals(manualTaskSplits, restoredTask.getManualTaskSplitIntervals(),
			"clear must retain task-owned manual split state");

		reopened.getUndoController().undo();
		assertNotNull(restored.getLevelingSplitState(), "Undo Clear Leveling must restore generated split provenance");
		assertEquals(beforeContour, restored.getLevelingSplitState().beforeContourCopy()
			.toString(restored.getLevelingSplitState().beforeDuration()),
			"Undo must retain the manual assignment contour as the generated split's baseline");
		reopened.getUndoController().redo();
		assertNull(restored.getLevelingSplitState(), "Redo Clear Leveling must remove generated provenance again");
		assertEquals(beforeContour, restored.getWorkContour().toString(restored.getDurationMillis()),
			"Redo must preserve the user-created assignment split");

		ByteArrayOutputStream clearedArchive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(reopened, clearedArchive));
		Project clearedReload = loadFromBytes(clearedArchive.toByteArray());
		NormalTask clearedTask = (NormalTask) firstTask(clearedReload);
		Assignment clearedAssignment = null;
		for (Object value : clearedTask.getAssignments()) {
			Assignment candidate = (Assignment) value;
			if (candidate.getUniqueId() == serializedAssignmentUid) clearedAssignment = candidate;
		}
		assertNotNull(clearedAssignment, "cleared MPO must preserve the native assignment identity");
		assertNull(clearedAssignment.getLevelingSplitState(), "cleared MPO must not restore generated provenance");
		assertEquals(beforeDuration, clearedAssignment.getDurationMillis());
		assertEquals(beforeContour, clearedAssignment.getWorkContour().toString(beforeDuration),
			"cleared MPO must preserve the manual assignment contour");
		assertEquals(manuallyScheduled, clearedTask.isManuallyScheduled());
		assertEquals(manualTaskSplits, clearedTask.getManualTaskSplitIntervals());

		Map<String, byte[]> malformed = new LinkedHashMap<>(entries);
		tools.jackson.databind.node.ObjectNode malformedSidecar = (tools.jackson.databind.node.ObjectNode)
			mapper.readTree(entries.get(MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY));
		((tools.jackson.databind.node.ObjectNode) malformedSidecar.path("assignments").get(0))
			.put("assignmentUid", Long.MAX_VALUE);
		byte[] malformedBytes = mapper.writeValueAsBytes(malformedSidecar);
		malformed.put(MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY, malformedBytes);
		updateManifestChecksum(malformed, MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY, malformedBytes);
		assertThrows(IOException.class, () -> readFromBytes(zip(malformed).toByteArray()),
			"unknown assignment identities are rejected before split ownership is restored");
	}

	@Test
	void clearingAppliedLevelingAfterImportedActualWorkPreservesMpoState() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask targetTask = (NormalTask) firstTask(original);
		targetTask.setManuallyScheduled(false);
		targetTask.setDuration(5L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		Resource resource = original.getResourcePool().newResourceInstance();
		resource.setName("Selected leveling resource");
		Assignment target = AssignmentService.getInstance().newAssignment(targetTask, resource, 1D, 0L, this);
		NormalTask blockerTask = (NormalTask) original.createLocalTaskNode(null).getImpl();
		blockerTask.setName("Unselected blocker");
		blockerTask.setManuallyScheduled(false);
		blockerTask.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		blockerTask.setPriority(900);
		blockerTask.setStart(original.getEffectiveWorkCalendar().add(original.getStartDate(),
			com.microproject.options.CalendarOption.getInstance().getMillisPerDay(), false));
		Assignment blocker = AssignmentService.getInstance().newAssignment(blockerTask, resource, 1D, 0L, this);
		String beforeContour = target.getWorkContour().toString(target.getDurationMillis());
		long blockerStart = blocker.getStart();
		long blockerEnd = blocker.getEnd();
		long blockerDelay = blocker.getLevelingDelay();
		long actualWork = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		long totalWork = target.getWork(null);
		long remainingWork = totalWork - actualWork;
		ResourceLevelingService service = new ResourceLevelingService();
		var undo = original.getUndoController();
		ResourceLevelingService.Plan plan = service.previewSelectedTasks(original, List.of(resource),
			new ResourceLevelingService.Options(ResourceLevelingService.Order.PRIORITY_STANDARD, false, true,
				Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.HOUR, true, false),
			List.of(targetTask));
		assertEquals(1, plan.assignmentSplits().size(), "Apply must split the selected assignment around the fixed blocker");
		plan.apply(undo.getEditSupport());
		assertNotNull(target.getLevelingSplitState());
		var actualProfile = com.microproject.model.assignment.contour.PersonalContour.getInstance(
			new com.microproject.model.assignment.contour.AbstractContourBucket[] {
				com.microproject.model.assignment.contour.PersonalContourBucket.getInstance(actualWork, 1.0D) });
		var remainingProfile = com.microproject.model.assignment.contour.PersonalContour.getInstance(
			new com.microproject.model.assignment.contour.AbstractContourBucket[] {
				com.microproject.model.assignment.contour.PersonalContourBucket.getInstance(remainingWork, 1.0D) });
		target.setImportedTimephasedWork(actualProfile, remainingProfile);
		long statusDate = targetTask.getEnd();
		original.setStatusDate(statusDate);
		long expectedStatusDate = original.getStatusDate();

		byte[] appliedArchive = saveProjectBytes(original);
		tools.jackson.databind.JsonNode appliedSplit = new tools.jackson.databind.ObjectMapper()
			.readTree(readEntries(appliedArchive).get(MpoFileImporter.ASSIGNMENT_LEVELING_SPLITS_ENTRY))
			.path("assignments").get(0);
		assertTrue(appliedSplit.path("sourceContourMatchesGenerated").booleanValue());
		Project reopened = loadFromBytes(appliedArchive);
		NormalTask restoredTask = (NormalTask) findByName(reopened, targetTask.getName());
		assertEquals(1, restoredTask.getAssignments().size());
		Assignment restored = (Assignment) restoredTask.getAssignments().iterator().next();
		assertNotNull(restored.getLevelingSplitState(), "MPO reload must retain generated split ownership");
		assertTrue(restored.hasImportedTimephasedWork());
		assertEquals(actualWork, restored.getActualWork(null));
		assertEquals(remainingWork, restored.getRemainingWork());
		assertEquals(totalWork, restored.getWork(null));
		assertTrue(reopened.isStatusDateSet());
		assertEquals(expectedStatusDate, reopened.getStatusDate());
		assertTrue(restored.importedProfilesMatchWorkTotal(restored.getLevelingSplitState().generatedContourCopy(),
			restored.getLevelingSplitState().generatedDuration()),
			"imported profiles, persisted leveling contour, and current work must agree on the exact total");
		String generatedContour = restored.getWorkContour().toString(restored.getDurationMillis());
		var restoredUndo = reopened.getUndoController();
		Project editedContourProject = loadFromBytes(appliedArchive);
		NormalTask editedContourTask = (NormalTask) findByName(editedContourProject, targetTask.getName());
		Assignment editedContourAssignment = (Assignment) editedContourTask.getAssignments().iterator().next();
		var editedBuckets = editedContourAssignment.getWorkContour().getContourBuckets();
		assertEquals(2, editedBuckets.length);
		var firstBucket = (com.microproject.model.assignment.contour.PersonalContourBucket) editedBuckets[0];
		var lastBucket = (com.microproject.model.assignment.contour.PersonalContourBucket) editedBuckets[1];
		long redistributedWork = firstBucket.calcWork() - firstBucket.getDuration();
		editedBuckets[0] = com.microproject.model.assignment.contour.PersonalContourBucket.getInstance(
			firstBucket.getDuration(), 1.0D);
		editedBuckets[1] = com.microproject.model.assignment.contour.PersonalContourBucket.getInstance(
			lastBucket.getDuration(), lastBucket.getUnits() + (double) redistributedWork / lastBucket.getDuration());
		assertNotEquals(restored.getWorkContour().toString(restored.getDurationMillis()),
			editedContourAssignment.getWorkContour().toString(editedContourAssignment.getDurationMillis()));
		assertEquals(restored.getLevelingSplitState().generatedContourCopy().calcTotalWork(
			restored.getLevelingSplitState().generatedDuration()),
			editedContourAssignment.getWorkContour().calcTotalWork(editedContourAssignment.getDurationMillis()),
			"the rejection regression must change contour shape without changing total work");
		assertThrows(IllegalStateException.class,
			() -> service.clear(editedContourProject, List.of(editedContourTask), null),
			"a same-total contour shape edit after MPO reload must still reject Clear");

		service.clear(reopened, List.of(restoredTask), restoredUndo.getEditSupport());
		assertNull(restored.getLevelingSplitState());
		assertTrue(restored.hasImportedTimephasedWork(), "Clear retains imported actual and remaining profiles");
		assertEquals(actualWork, restored.getActualWork(null));
		assertEquals(remainingWork, restored.getRemainingWork());
		assertEquals(totalWork, restored.getWork(null));
		assertEquals(beforeContour, restored.getWorkContour().toString(restored.getDurationMillis()));
		assertEquals(expectedStatusDate, reopened.getStatusDate());
		NormalTask restoredBlockerTask = (NormalTask) findByName(reopened, blockerTask.getName());
		Assignment restoredBlocker = (Assignment) restoredBlockerTask.getAssignments().iterator().next();
		assertEquals(blockerStart, restoredBlocker.getStart());
		assertEquals(blockerEnd, restoredBlocker.getEnd());
		assertEquals(blockerDelay, restoredBlocker.getLevelingDelay());

		restoredUndo.undo();
		assertNotNull(restored.getLevelingSplitState(), "Undo Clear restores generated split provenance");
		assertEquals(generatedContour, restored.getWorkContour().toString(restored.getDurationMillis()));
		assertEquals(actualWork, restored.getActualWork(null));
		assertEquals(remainingWork, restored.getRemainingWork());
		assertEquals(expectedStatusDate, reopened.getStatusDate());
		restoredUndo.redo();
		assertNull(restored.getLevelingSplitState(), "Redo Clear removes generated split provenance");
		assertEquals(actualWork, restored.getActualWork(null));
		assertEquals(remainingWork, restored.getRemainingWork());
		assertEquals(totalWork, restored.getWork(null));
		assertEquals(beforeContour, restored.getWorkContour().toString(restored.getDurationMillis()));
		assertEquals(expectedStatusDate, reopened.getStatusDate());

		Project clearedReload = loadFromBytes(saveProjectBytes(reopened));
		NormalTask clearedTask = (NormalTask) findByName(clearedReload, targetTask.getName());
		assertEquals(1, clearedTask.getAssignments().size());
		Assignment cleared = (Assignment) clearedTask.getAssignments().iterator().next();
		assertNull(cleared.getLevelingSplitState());
		assertEquals(actualWork, cleared.getActualWork(null));
		assertEquals(remainingWork, cleared.getRemainingWork());
		assertEquals(totalWork, cleared.getWork(null));
		assertEquals(expectedStatusDate, clearedReload.getStatusDate());
	}

	@Test
	void manualAssignmentSplitSurvivesMpoSaveAndReloadWithExactWorkAndGap() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("manual-assignment-split-mpo", undo);
		pool.setLocal(true);
		Project original = Project.createProject(pool, undo);
		original.initialize(false, false);
		NormalTask task = (NormalTask) original.createLocalTaskNode(null).getImpl();
		task.setName("Manual split target");
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		task.getCurrentSchedule().setStart(original.getStart());
		task.setDuration(5L * day);
		NormalTask blockerTask = (NormalTask) original.createLocalTaskNode(null).getImpl();
		blockerTask.setName("Higher priority blocker");
		blockerTask.setDuration(day);
		blockerTask.setPriority(900);
		blockerTask.setStart(original.getEffectiveWorkCalendar().add(original.getStart(), day, false));
		Resource resource = pool.newResourceInstance();
		resource.setName("Manual split resource");
		((com.microproject.model.resource.ResourceImpl) resource).setBookingTypeKind(
			com.microproject.model.resource.BookingType.Kind.COMMITTED);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		long durationBefore = assignment.getDurationMillis();
		long from = assignment.getStart() + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		long to = from + com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		Resource other = pool.newResourceInstance();
		other.setName("Other resource");
		AssignmentService.getInstance().newAssignment(task, other, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(blockerTask, resource, 1D, 0L, this);
		original.recalculate();
		assignment.split(this, from, to);
		String expectedContour = assignment.getWorkContour().toString(assignment.getDurationMillis());
		long expectedWork = assignment.getWork(null);
		long contourWork = assignment.getWorkContour().calcTotalWork(assignment.getDurationMillis());
		assertNotEquals(durationBefore, assignment.getDurationMillis(), "manual split must create a work contour gap");
		assertEquals(expectedWork, contourWork,
			"manual split contour work must equal assignment work before MPO export; contour=" + expectedContour);

		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		Project reopened = loadFromBytes(archive.toByteArray());
		NormalTask restoredTask = (NormalTask) firstTask(reopened);
		Assignment restored = (Assignment) restoredTask.getAssignments().iterator().next();
		assertEquals(expectedWork, restored.getWork(null), "MPO reload changed scalar assignment work");
		assertEquals(expectedContour, restored.getWorkContour().toString(restored.getDurationMillis()),
			"MPO reload must preserve the exact user-created assignment contour and gap");
	}

	@Test
	void assignmentLevelingTaskDatesSurviveMpoReloadAndClear() throws Exception {
		// Issue #2352: after assignment leveling, task start/finish/duration match the assignments and
		// stay the same after MPO save and reload; clear after reload restores the pre-leveling dates.
		Project project = projectForRoundTrip();
		project.setStartDate(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		NormalTask design = (NormalTask) firstTask(project);
		NormalTask build = (NormalTask) project.createLocalTaskNode(null).getImpl();
		NormalTask testing = (NormalTask) project.createLocalTaskNode(null).getImpl();
		design.setName("Design");
		build.setName("Build");
		testing.setName("Testing");
		design.setDuration(5L * day);
		build.setDuration(4L * day);
		testing.setDuration(3L * day);
		DependencyService.getInstance().newDependency(design, build, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(design, testing, DependencyType.FS, 0L, this);
		Resource dev = project.getResourcePool().newResourceInstance();
		dev.setName("Dev");
		AssignmentService.getInstance().newAssignment(build, dev, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(testing, dev, 1D, 0L, this);
		project.recalculate();
		assignPositiveUniqueIds(project);
		long testingId = testing.getUniqueId();
		long[] beforeLeveling = {testing.getStart(), testing.getEnd(), testing.getDuration()};
		new ResourceLevelingService().preview(project, List.of(dev), ResourceLevelingService.Options.defaults()).apply();
		Assignment leveled = (Assignment) testing.getAssignments().iterator().next();
		assertEquals(leveled.getStart(), testing.getStart(), "leveled task starts with its assignment");
		assertEquals(leveled.getEnd(), testing.getEnd(), "leveled task finishes with its assignment");
		assertEquals(3L * day, com.microproject.datatype.Duration.millis(testing.getDuration()));
		long[] leveledDates = {testing.getStart(), testing.getEnd(), testing.getDuration()};
		assertNotEquals(beforeLeveling[0], leveledDates[0], "leveling must move Testing");

		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restored = (NormalTask) reopened.findByUniqueId(testingId);
		assertNotNull(restored);
		assertArrayEquals(leveledDates, new long[] {restored.getStart(), restored.getEnd(), restored.getDuration()},
			"MPO reload must keep the leveled task dates");
		Assignment restoredAssignment = (Assignment) restored.getAssignments().iterator().next();
		assertEquals(restoredAssignment.getStart(), restored.getStart());

		new ResourceLevelingService().clear(reopened);
		assertArrayEquals(beforeLeveling, new long[] {restored.getStart(), restored.getEnd(), restored.getDuration()},
			"clear after MPO reload restores the pre-leveling dates");
	}

	@Test
	void fixedDurationAssignmentWorkEditSurvivesMpoReload() throws Exception {
		// Issue #2487: revised work on a fixed-duration assignment without actuals changes its units,
		// keeps the task dates, and stays after MPO save and reload.
		Project project = projectForRoundTrip();
		long hour = 60L * 60L * 1000L;
		NormalTask task = (NormalTask) firstTask(project);
		task.setSchedulingType(com.microproject.schedule.SchedulingType.Kind.FIXED_DURATION.code());
		task.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		Resource resource = project.getResourcePool().newResourceInstance();
		resource.setName("Dev");
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		project.recalculate();
		assertEquals(8L * hour, assignment.getWork(null));
		long start = task.getStart();
		long end = task.getEnd();

		assignment.setWork(3L * hour, null);
		project.recalculate();
		assertEquals(3L * hour, assignment.getWork(null), "the edit must change the assignment work");
		assertEquals(start, task.getStart());
		assertEquals(end, task.getEnd());
		assignPositiveUniqueIds(project);
		long taskId = task.getUniqueId();

		Project reopened = loadFromBytes(saveProjectBytes(project));
		reopened.recalculate();
		NormalTask restored = (NormalTask) reopened.findByUniqueId(taskId);
		assertNotNull(restored);
		Assignment restoredAssignment = (Assignment) restored.getAssignments().iterator().next();
		assertEquals(3L * hour, restoredAssignment.getWork(null), "MPO reload must keep the revised work");
		assertEquals(start, restored.getStart());
		assertEquals(end, restored.getEnd());
	}

	@Test
	void mpoPreservesManualAndLevelingSplitProvenanceForClearLeveling() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(5L * day);
		long start = task.getStart();
		long manualFrom = task.getEffectiveWorkCalendar().add(start, day, false);
		long manualTo = task.getEffectiveWorkCalendar().add(manualFrom, day, false);
		long levelingFrom = task.getEffectiveWorkCalendar().add(start, 3L * day, false);
		long levelingTo = task.getEffectiveWorkCalendar().add(levelingFrom, day, false);
		assertTrue(com.microproject.schedule.ScheduleService.getInstance().split(this, task, manualFrom, manualTo, null));
		assertTrue(com.microproject.schedule.ScheduleService.getInstance().splitForLeveling(this, task, levelingFrom, levelingTo));

		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		Project reopened = loadFromBytes(archive.toByteArray());
		NormalTask restored = (NormalTask) firstTask(reopened);
		assertEquals(task.getManualTaskSplitIntervals(), restored.getManualTaskSplitIntervals());
		assertEquals(task.getLevelingTaskSplitIntervals(), restored.getLevelingTaskSplitIntervals());

		new com.microproject.model.resource.ResourceLevelingService().clear(reopened);
		assertEquals(task.getManualTaskSplitIntervals(), restored.getTaskSplitIntervals(),
			"clear after MPO reload must retain manual gaps and remove only generated leveling gaps");
		assertTrue(restored.getLevelingTaskSplitIntervals().isEmpty());
	}

	@Test
	void mpoClearRestoresOptInLevelingManualDatesAfterReload() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		long start = task.getStart();
		long finish = task.getEnd();
		long shift = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		task.setManuallyScheduled(true);
		task.setManualDates(start + shift, finish + shift);
		task.setLevelingDelay(com.microproject.datatype.Duration.millis(shift));
		task.setLevelingManualDateState(new Task.LevelingManualDateState(start, finish, start + shift, finish + shift));

		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		Project reopened = loadFromBytes(archive.toByteArray());
		NormalTask restored = (NormalTask) firstTask(reopened);
		assertEquals(start + shift, restored.getManualStart());
		assertEquals(start, restored.getLevelingManualDateState().originalStart());

		new com.microproject.model.resource.ResourceLevelingService().clear(reopened);

		assertEquals(start, restored.getManualStart(), "Clear after MPO reload restores the pre-leveling date");
		assertEquals(finish, restored.getManualFinish());
		org.junit.jupiter.api.Assertions.assertNull(restored.getLevelingManualDateState());
	}

	@Test
	void mpoTaskSplitMetadataWithoutProvenanceKeepsGapsManualAndDropsManualDateState() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(4L * day);
		long start = task.getStart();
		long finish = task.getEnd();
		long shift = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		task.setManuallyScheduled(true);
		task.setManualDates(start + shift, finish + shift);
		task.setLevelingManualDateState(new Task.LevelingManualDateState(start, finish, start + shift, finish + shift));
		long manualFrom = task.getEffectiveWorkCalendar().add(start, day, false);
		long manualTo = task.getEffectiveWorkCalendar().add(manualFrom, day, false);
		assertTrue(com.microproject.schedule.ScheduleService.getInstance().split(this, task, manualFrom, manualTo, null));
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		Map<String, byte[]> entries = readEntries(archive.toByteArray());
		tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
		tools.jackson.databind.node.ObjectNode root = (tools.jackson.databind.node.ObjectNode)
			mapper.readTree(entries.get(MpoFileImporter.TASK_SPLITS_ENTRY));
		for (tools.jackson.databind.JsonNode node : root.path("tasks")) {
			((tools.jackson.databind.node.ObjectNode) node).remove(
				List.of("manualIntervals", "levelingIntervals", "importedIntervals", "manualLevelingDates"));
		}
		byte[] legacySplits = mapper.writeValueAsBytes(root);
		entries.put(MpoFileImporter.TASK_SPLITS_ENTRY, legacySplits);
		updateManifestChecksum(entries, MpoFileImporter.TASK_SPLITS_ENTRY, legacySplits);
		Project reopened = loadFromBytes(zip(entries).toByteArray());
		NormalTask restored = (NormalTask) firstTask(reopened);
		assertEquals(task.getTaskSplitIntervals(), restored.getManualTaskSplitIntervals());
		assertTrue(restored.getLevelingTaskSplitIntervals().isEmpty(),
			"version-1 MPO task split records without provenance are treated as user-owned splits");
		assertNull(restored.getLevelingManualDateState(),
			"the absent manualLevelingDates record must not invent task-owned leveling provenance");
	}

	@Test
	void levelingSplitProvenanceDoesNotChangeLegacyTaskSerializationDescriptor() {
		ObjectStreamClass taskDescriptor = ObjectStreamClass.lookup(com.microproject.model.task.Task.class);
		assertEquals(786665335611L, taskDescriptor.getSerialVersionUID());
		assertTrue(java.util.Arrays.stream(taskDescriptor.getFields())
			.noneMatch(field -> field.getName().equals("levelingCanSplit")
				|| field.getName().equals("levelAssignments")),
			"legacy Task descriptors must not acquire POD fields for transient leveling defaults");
		ObjectStreamClass descriptor = ObjectStreamClass.lookup(NormalTask.class);
		assertEquals(273898992929L, descriptor.getSerialVersionUID());
		assertTrue(java.util.Arrays.stream(descriptor.getFields())
			.noneMatch(field -> field.getName().equals("manualTaskSplitIntervals")
				|| field.getName().equals("levelingTaskSplitIntervals")
				|| field.getName().equals("levelingCanSplit")
				|| field.getName().equals("levelAssignments")
				|| field.getName().equals("recurringTask")),
			"transient split and task-leveling options remain outside the immutable POD object descriptor");
		assertTrue(java.util.Arrays.stream(ObjectStreamClass.lookup(Task.class).getFields())
			.noneMatch(field -> field.getName().equals("levelingManualDateState")),
			"manual-date provenance must stay outside the immutable POD task descriptor");
	}

	@Test
	void summaryBaselineRollupPreservesSameResourceProfilesAcrossMpoAndUndoRedo() throws Exception {
		Project project = projectForRoundTrip();
		NormalTask summary = (NormalTask) firstTask(project);
		NormalTask first = project.createScriptedTask();
		NormalTask second = project.createScriptedTask();
		first.setName("Contributor one");
		second.setName("Contributor two");
		var model = project.getTaskModel();
		var summaryNode = model.search(summary);
		assertTrue(model.relocate(List.of(model.search(first), model.search(second)), summaryNode, 0,
			com.microproject.node.model.NodeModel.SILENT));
		summary.setWbsChildrenNodes(model.getHierarchy().getChildren(summaryNode));
		first.setWbsParent(summary);
		second.setWbsParent(summary);

		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		long start = project.getStartDate();
		first.getCurrentSchedule().setStart(start);
		first.getCurrentSchedule().setFinish(start + day);
		first.getCurrentSchedule().setRawDuration(day);
		second.getCurrentSchedule().setStart(start + 2L * day);
		second.getCurrentSchedule().setFinish(start + 4L * day);
		second.getCurrentSchedule().setRawDuration(2L * day);
		first.setFixedCost(11.0d);
		second.setFixedCost(22.0d);
		first.setIgnoreResourceCalendar(false);
		second.setIgnoreResourceCalendar(false);
		summary.setFixedCost(7.0d);
		summary.setFixedCostAccrual(com.microproject.model.costing.Accrual.Kind.START.code());
		Resource resource = project.getResourcePool().newResourceInstance();
		long firstCalendarException = start + 10L * day;
		long secondCalendarException = start + 20L * day;
		com.microproject.model.calendar.WorkingCalendar firstCalendar =
			com.microproject.model.calendar.WorkingCalendar.getInstanceBasedOn(project.getWorkCalendar());
		firstCalendar.setName("Baseline profile calendar one");
		firstCalendar.addOrReplaceException(new com.microproject.model.calendar.WorkDay(firstCalendarException,
			firstCalendarException + day, "First profile exception"));
		((com.microproject.model.resource.ResourceImpl) resource).setWorkCalendar(firstCalendar);
		Assignment firstAssignment = AssignmentService.getInstance().newAssignment(first, resource, 1D, 0L,
			MpoFileImporterTest.class);
		assertTrue(java.util.Arrays.stream(((com.microproject.model.calendar.WorkingCalendar)
			firstAssignment.getEffectiveWorkCalendar()).getConcreteInstance().getExceptionDays())
			.anyMatch(exception -> exception.getStart() == firstCalendarException),
			"Fixture assignment must resolve the first resource-calendar exception");
		firstAssignment.setWork(8L * 60L * 60L * 1000L, null);
		firstAssignment.setRate(new com.microproject.datatype.Rate(5.0D, com.microproject.datatype.TimeUnit.HOURS));
		firstAssignment.setOvertimeWork(60L * 60L * 1000L);
		first.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		TaskSnapshot firstBaseline = (TaskSnapshot) first.getSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		firstAssignment.setInterval(Assignment.BASELINE_COST, firstAssignment.getStart(), firstAssignment.getFinish(), 125.0D);
		var firstProfile = firstBaseline.captureBaselineProfiles(first, Snapshottable.BASELINE).get(0);
		firstAssignment.setRate(new com.microproject.datatype.Rate(9.0D, com.microproject.datatype.TimeUnit.HOURS));
		assertTrue(java.util.Arrays.stream(firstProfile.calendarCopy().getExceptionDays())
			.anyMatch(value -> value.getStart() == firstCalendarException),
			"The first saved profile lost its exception: profile=" + firstProfile.profileId() + " resource="
				+ firstProfile.resourceUniqueId() + " calendar=" + firstProfile.calendarCopy().getName() + " exceptions="
				+ java.util.Arrays.toString(java.util.Arrays.stream(firstProfile.calendarCopy().getExceptionDays())
					.mapToLong(com.microproject.model.calendar.WorkDay::getStart).toArray()));
		com.microproject.model.calendar.WorkingCalendar secondCalendar =
			com.microproject.model.calendar.WorkingCalendar.getInstanceBasedOn(project.getWorkCalendar());
		secondCalendar.setName("Baseline profile calendar two");
		secondCalendar.addOrReplaceException(new com.microproject.model.calendar.WorkDay(secondCalendarException,
			secondCalendarException + day, "Second profile exception"));
		((com.microproject.model.resource.ResourceImpl) resource).setWorkCalendar(secondCalendar);
		Assignment secondAssignment = AssignmentService.getInstance().newAssignment(second, resource, 1D, 0L,
			MpoFileImporterTest.class);
		secondAssignment.setWork(16L * 60L * 60L * 1000L, null);
		secondAssignment.setRate(new com.microproject.datatype.Rate(3.0D, com.microproject.datatype.TimeUnit.HOURS));
		secondAssignment.setOvertimeWork(2L * 60L * 60L * 1000L);
		second.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		TaskSnapshot secondBaseline = (TaskSnapshot) second.getSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		secondAssignment.setInterval(Assignment.BASELINE_COST, secondAssignment.getStart(), secondAssignment.getFinish(), 375.0D);
		var secondProfile = secondBaseline.captureBaselineProfiles(second, Snapshottable.BASELINE).get(0);
		assertTrue(java.util.Arrays.stream(secondProfile.calendarCopy().getExceptionDays())
			.anyMatch(value -> value.getStart() == secondCalendarException),
			"The second saved profile must contain its explicit exception");
		var firstProfileAfterSecondCalendarChange = firstBaseline.captureBaselineProfiles(first,
			Snapshottable.BASELINE).get(0);
		assertEquals(firstProfile.profileId(), firstProfileAfterSecondCalendarChange.profileId());
		assertTrue(java.util.Arrays.stream(firstProfileAfterSecondCalendarChange.calendarCopy().getExceptionDays())
			.anyMatch(value -> value.getStart() == firstCalendarException),
			"Changing the shared resource calendar must not alter the first saved profile");
		assertEquals(5.0D, firstProfile.rate(), "Saved profile rate must not follow a later live rate change");
		assertEquals(3.0D, secondProfile.rate());
		assertEquals(60L * 60L * 1000L, firstProfile.overtimeWork());
		assertEquals(2L * 60L * 60L * 1000L, secondProfile.overtimeWork());
		Assignment firstSavedBaseline = (Assignment) firstBaseline.getAssignments().iterator().next();
		Assignment secondSavedBaseline = (Assignment) secondBaseline.getAssignments().iterator().next();
		assertEquals(9L * 60L * 60L * 1000L, firstSavedBaseline.getWork(null),
			"The first saved baseline total includes eight regular hours and one overtime hour");
		assertEquals(18L * 60L * 60L * 1000L, secondSavedBaseline.getWork(null),
			"The second saved baseline total includes sixteen regular hours and two overtime hours");
		assertEquals(60L * 60L * 1000L, firstSavedBaseline.getDetail().getOvertimeWork());
		assertEquals(2L * 60L * 60L * 1000L, secondSavedBaseline.getDetail().getOvertimeWork());
		assertEquals(27L * 60L * 60L * 1000L,
			firstSavedBaseline.calcAll(Assignment.WORK) + secondSavedBaseline.calcAll(Assignment.WORK),
			"Expected baseline total is regular work plus the separately preserved overtime values");
		assertEquals(125.0D, firstSavedBaseline.calcAll(Assignment.COST), 0.00001D,
			"The first saved baseline must retain its explicit cost contour before roll-up: profile="
				+ firstProfile.costContour() + " duration=" + firstProfile.duration() + " start=" + firstProfile.start()
				+ " finish=" + firstProfile.finish());
		assertEquals(375.0D, secondSavedBaseline.calcAll(Assignment.COST), 0.00001D,
			"The second saved baseline must retain its explicit cost contour before roll-up");
		assertNotEquals(firstProfile.costContour(), secondProfile.costContour(),
			"Same-resource contributors retain distinct saved cost contours");
		summary.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		TaskSnapshot originalSummaryBaseline = (TaskSnapshot) summary
			.getSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		int originalSummaryBaselineAssignmentCount = originalSummaryBaseline.getAssignments().size();
		originalSummaryBaseline.setImportedBaselineCost(Double.valueOf(1.0d));
		assertEquals(1.0d, summary.getBaselineCost(Snapshottable.BASELINE),
			"The imported whole-task aggregate is authoritative before roll-up");

		var change = project.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE), false,
			List.of(summary), new BaselineRollupOptions(false, true));
		TaskSnapshot rolled = (TaskSnapshot) summary.getSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		assertTrue(rolled.getImportedBaselineCost() == null,
			"A recomputed summary must clear the previous imported aggregate override");
		assertEquals(2, rolled.getAssignments().size());
		assertEquals(540.0d, summary.getBaselineCost(Snapshottable.BASELINE), 0.001d,
			"The recomputed roll-up replaces the imported scalar with its derived total");
		assertEquals(7.0d, rolled.getFixedCost(), "The summary retains its own Fixed Cost field value");
		assertTrue(rolled.captureBaselineProfiles(summary, Snapshottable.BASELINE).stream()
			.anyMatch(profile -> java.util.Arrays.stream(profile.calendarCopy().getExceptionDays())
				.anyMatch(value -> value.getStart() == firstCalendarException)),
			"Initial roll-up preserves the first contributor calendar");
		change.undo();
		TaskSnapshot restoredSummaryBaseline = (TaskSnapshot) summary
			.getSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		assertEquals(originalSummaryBaselineAssignmentCount, restoredSummaryBaseline.getAssignments().size());
		assertEquals(1.0d, summary.getBaselineCost(Snapshottable.BASELINE),
			"Undo restores the imported aggregate that preceded roll-up");
		change.redo();
		rolled = (TaskSnapshot) summary.getSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		assertTrue(rolled.getImportedBaselineCost() == null, "Redo restores the recomputed summary authority");
		assertEquals(540.0d, summary.getBaselineCost(Snapshottable.BASELINE), 0.001d,
			"Redo recomputes the aggregate from the rolled profiles");
		assertEquals(2, rolled.getAssignments().size(), "Redo restores each contributor profile");
		var rolledProfiles = rolled.captureBaselineProfiles(summary, Snapshottable.BASELINE);
		assertTrue(rolledProfiles.stream().anyMatch(profile -> java.util.Arrays.stream(profile.calendarCopy()
			.getExceptionDays()).anyMatch(value -> value.getStart() == firstCalendarException)),
			"Roll-up preserves the first contributor calendar before serialization");
		assertTrue(rolledProfiles.stream().anyMatch(profile -> java.util.Arrays.stream(profile.calendarCopy()
			.getExceptionDays()).anyMatch(value -> value.getStart() == secondCalendarException)),
			"Roll-up preserves the second contributor calendar before serialization");
		assertTrue(summary.isDirty(), "A summary whose baseline profiles changed must be serialized");
		java.util.ArrayList<Integer> serializedSnapshotSlots = new java.util.ArrayList<>();
		com.microproject.exchange.serialize.Serializer.forAssignments(summary,
			(assignment, snapshotId) -> serializedSnapshotSlots.add(snapshotId));
		assertEquals(2, serializedSnapshotSlots.stream().filter(slot -> slot == Snapshottable.BASELINE).count(),
			"The baseline assignment walker must see both summary profiles");
		assertEquals(27L * 60L * 60L * 1000L, rolled.work(0L, Long.MAX_VALUE));
		assertEquals(500.0D, rolled.getAssignments().stream().map(Assignment.class::cast)
			.mapToDouble(value -> value.calcAll(Assignment.COST)).sum(), 0.00001D,
			"The rolled baseline preserves both independent assignment cost contours");
		assertEquals(7.0d, rolled.getFixedCost());
		long baselineWindowStart = start - day;
		long baselineWindowEnd = start + 5L * day;
		java.util.List<Double> rolledAssignmentIntervalCosts = rolled.getAssignments().stream().map(Assignment.class::cast)
			.map(value -> value.baselineCost(baselineWindowStart, baselineWindowEnd)).sorted().toList();
		assertEquals(List.of(125.0d, 375.0d), rolledAssignmentIntervalCosts,
			"Each rolled same-resource baseline profile must query its own saved contour");
		double rolledAssignmentIntervalCost = rolledAssignmentIntervalCosts.stream().mapToDouble(Double::doubleValue).sum();
		assertEquals(40.0d, summary.getBaselineCost(Snapshottable.BASELINE,
			baselineWindowStart, baselineWindowEnd) - rolledAssignmentIntervalCost, 0.001d,
			"The rolled summary interval adds both frozen descendant fixed costs and its own once; "
				+ "independent child calcAll contours remain 125+375="
				+ (firstSavedBaseline.calcAll(Assignment.COST) + secondSavedBaseline.calcAll(Assignment.COST))
				+ ", rolled assignment intervals=" + rolled.getAssignments().stream().map(Assignment.class::cast)
					.map(value -> value.baselineCost(baselineWindowStart, baselineWindowEnd) + "/"
						+ value.calcAll(Assignment.COST)).toList());
		assertEquals(540.0d, summary.getBaselineCost(Snapshottable.BASELINE,
			baselineWindowStart, baselineWindowEnd), 0.001d,
			"All-time summary baseline cost must equal 500 in child assignment contours plus 40 fixed costs; "
				+ "rolled assignment intervals=" + rolled.getAssignments().stream().map(Assignment.class::cast)
					.map(value -> value.baselineCost(baselineWindowStart, baselineWindowEnd) + "/"
						+ value.calcAll(Assignment.COST)).toList());
		assertEquals(0, summary.getAssignments().stream()
			.filter(value -> !((Assignment) value).isDefault()).count(),
			"Baseline roll-up must not create current summary assignments");

		byte[] savedArchive = saveProjectBytes(project);
		java.util.Map<String, byte[]> savedEntries = readEntries(savedArchive);
		String currentMeta = new String(savedEntries.get(MpoFileImporter.META_ENTRY), StandardCharsets.UTF_8);
		assertTrue(currentMeta.contains("assignmentBaselineCostUnit=\"mspdi-hundredths\""),
			"New MPO output declares the standard currency unit so legacy migration cannot apply twice");
		java.util.Map<String, byte[]> unknownCostUnitEntries = new java.util.HashMap<>(savedEntries);
		byte[] unknownCostMeta = currentMeta.replace("mspdi-hundredths", "unknown-units")
			.getBytes(StandardCharsets.UTF_8);
		unknownCostUnitEntries.put(MpoFileImporter.META_ENTRY, unknownCostMeta);
		updateManifestChecksum(unknownCostUnitEntries, MpoFileImporter.META_ENTRY, unknownCostMeta);
		assertThrows(java.io.IOException.class, () -> readFromBytes(zip(unknownCostUnitEntries).toByteArray()),
			"Unknown MPO currency-unit markers fail clearly before project import");
		java.util.Map<String, byte[]> legacyCostEntries = new java.util.HashMap<>(savedEntries);
		byte[] legacyProjectXml = legacyAssignmentCostXml(savedEntries.get(MpoFileImporter.PROJECT_ENTRY));
		legacyCostEntries.put(MpoFileImporter.PROJECT_ENTRY, legacyProjectXml);
		String legacyMeta = currentMeta.replace(" assignmentBaselineCostUnit=\"mspdi-hundredths\"", "");
		byte[] legacyMetaBytes = legacyMeta.getBytes(StandardCharsets.UTF_8);
		legacyCostEntries.put(MpoFileImporter.META_ENTRY, legacyMetaBytes);
		updateManifestChecksum(legacyCostEntries, MpoFileImporter.PROJECT_ENTRY, legacyProjectXml);
		updateManifestChecksum(legacyCostEntries, MpoFileImporter.META_ENTRY, legacyMetaBytes);
		String legacyManifest = new String(legacyCostEntries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8)
			.replaceFirst("(?s)(projectSha256=\")[^\"]*(\")", "$1" + sha256(legacyProjectXml) + "$2");
		legacyCostEntries.put(MpoFileImporter.MANIFEST_ENTRY, legacyManifest.getBytes(StandardCharsets.UTF_8));
		Project legacyCostReload = loadFromBytes(zip(legacyCostEntries).toByteArray());
		assertEquals(540.0d, ((NormalTask) findByName(legacyCostReload, "Mpo task"))
			.getBaselineCost(Snapshottable.BASELINE),
			0.001d, "A checksum-valid archive made with the released raw-row writer retains assignment baseline cost");
		tools.jackson.databind.ObjectMapper baselineMapper = new tools.jackson.databind.ObjectMapper();
		tools.jackson.databind.JsonNode baselineMetadata = baselineMapper
			.readTree(savedEntries.get(MpoFileImporter.BASELINE_PROFILES_ENTRY));
		java.util.Map<String, byte[]> invalidSlotEntries = new java.util.HashMap<>(savedEntries);
		tools.jackson.databind.node.ObjectNode invalidSlotMetadata = (tools.jackson.databind.node.ObjectNode)
			baselineMetadata.deepCopy();
		((tools.jackson.databind.node.ObjectNode) invalidSlotMetadata.path("tasks").get(0)).put("slot", 11);
		invalidSlotEntries.put(MpoFileImporter.BASELINE_PROFILES_ENTRY,
			baselineMapper.writeValueAsBytes(invalidSlotMetadata));
		assertThrows(java.io.IOException.class,
			() -> readFromBytes(zip(invalidSlotEntries).toByteArray()),
			"The native baseline-profile codec must reject slots outside 0..10");
		java.util.Map<String, byte[]> invalidProfileEntries = new java.util.HashMap<>(savedEntries);
		tools.jackson.databind.node.ObjectNode invalidProfileMetadata = (tools.jackson.databind.node.ObjectNode)
			baselineMetadata.deepCopy();
		tools.jackson.databind.node.ObjectNode profileRecord =
			(tools.jackson.databind.node.ObjectNode) java.util.stream.StreamSupport
				.stream(invalidProfileMetadata.path("tasks").spliterator(), false)
				.filter(value -> value.path("profiles").size() == 2).findFirst().orElseThrow();
		((tools.jackson.databind.node.ObjectNode) profileRecord.path("profiles").get(0)).put("profileUid", 0L);
		invalidProfileEntries.put(MpoFileImporter.BASELINE_PROFILES_ENTRY,
			baselineMapper.writeValueAsBytes(invalidProfileMetadata));
		assertThrows(java.io.IOException.class,
			() -> readFromBytes(zip(invalidProfileEntries).toByteArray()),
			"The native baseline-profile codec must reject a zero profile identity");
		Project validationTarget = loadFromBytes(savedArchive);
		tools.jackson.databind.node.ObjectNode fractionalUidMetadata = (tools.jackson.databind.node.ObjectNode)
			baselineMetadata.deepCopy();
		tools.jackson.databind.node.ObjectNode fractionalUidRecord =
			(tools.jackson.databind.node.ObjectNode) java.util.stream.StreamSupport
				.stream(fractionalUidMetadata.path("tasks").spliterator(), false)
				.filter(value -> value.path("profiles").size() > 0).findFirst().orElseThrow();
		((tools.jackson.databind.node.ObjectNode) fractionalUidRecord.path("profiles").get(0))
			.put("profileUid", 1.5d);
		assertMalformedBaselineMetadataPreservesTarget(validationTarget, baselineMapper, fractionalUidMetadata);
		tools.jackson.databind.node.ObjectNode fractionalSlotMetadata = (tools.jackson.databind.node.ObjectNode)
			baselineMetadata.deepCopy();
		((tools.jackson.databind.node.ObjectNode) fractionalSlotMetadata.path("tasks").get(0)).put("slot", 0.5d);
		assertMalformedBaselineMetadataPreservesTarget(validationTarget, baselineMapper, fractionalSlotMetadata);
		tools.jackson.databind.node.ObjectNode invalidCalendarMetadata =
			(tools.jackson.databind.node.ObjectNode) baselineMetadata.deepCopy();
		((tools.jackson.databind.node.ObjectNode) invalidCalendarMetadata.path("calendars").get(0).path("calendar")
			.path("week").get(0)).remove("defined");
		assertMalformedBaselineMetadataPreservesTarget(validationTarget, baselineMapper, invalidCalendarMetadata);
		org.mpxj.ProjectFile mspdi = new org.mpxj.mspdi.MSPDIReader()
			.read(new ByteArrayInputStream(savedEntries.get(MpoFileImporter.PROJECT_ENTRY)));
		assertEquals(700.0d, Double.parseDouble(taskBaselineXmlField(
			savedEntries.get(MpoFileImporter.PROJECT_ENTRY), "Mpo task", 0, "FixedCost")),
			"Summary fixed cost uses the standard MSPDI Baseline.FixedCost field");
		long profileResourceUid = baselineMetadata.path("tasks").findValues("resourceUid").stream()
			.filter(tools.jackson.databind.JsonNode::isNumber).findFirst().orElseThrow().longValue();
		assertTrue(mspdi.getResources().stream().anyMatch(resourceData -> resourceData.getUniqueID() != null
			&& resourceData.getUniqueID().longValue() == profileResourceUid),
			"MPO baseline resource IDs must use the same canonical traversal and MSPDI mapping as XML export");
		assertTrue(mspdi.getTasks().stream().filter(task -> "Mpo task".equals(task.getName())
				&& task.getResourceAssignments() != null).findFirst().orElseThrow().getResourceAssignments().stream()
			.noneMatch(assignment -> assignment.getResource() != null
				&& assignment.getResource().getUniqueID().longValue() == profileResourceUid),
			"Detached baseline profiles must stay out of MSPDI current assignments");
		tools.jackson.databind.JsonNode summaryRecord = null;
		for (tools.jackson.databind.JsonNode record : baselineMetadata.path("tasks")) {
			if (record.path("slot").asInt(-1) == Snapshottable.BASELINE
					&& record.path("profiles").size() == 2) summaryRecord = record;
		}
		assertNotNull(summaryRecord, "The MPO sidecar must contain both detached summary profiles");
		var savedProfiles = summaryRecord.path("profiles");
		assertEquals(savedProfiles.get(0).path("resourceUid").longValue(),
			savedProfiles.get(1).path("resourceUid").longValue(), "The child profiles share one resource");
		assertNotEquals(savedProfiles.get(0).path("profileUid").longValue(),
			savedProfiles.get(1).path("profileUid").longValue(), "Contributor profiles retain independent IDs");
		var firstRolledProfile = rolledProfiles.stream().filter(profile -> java.util.Arrays.stream(profile.calendarCopy()
			.getExceptionDays()).anyMatch(value -> value.getStart() == firstCalendarException)).findFirst().orElseThrow();
		var secondRolledProfile = rolledProfiles.stream().filter(profile -> java.util.Arrays.stream(profile.calendarCopy()
			.getExceptionDays()).anyMatch(value -> value.getStart() == secondCalendarException)).findFirst().orElseThrow();
		tools.jackson.databind.JsonNode savedFirstProfile = java.util.stream.StreamSupport
			.stream(savedProfiles.spliterator(), false)
			.filter(value -> value.path("profileUid").asLong(-1L) == firstRolledProfile.profileId())
			.findFirst().orElseThrow();
		tools.jackson.databind.JsonNode savedSecondProfile = java.util.stream.StreamSupport
			.stream(savedProfiles.spliterator(), false)
			.filter(value -> value.path("profileUid").asLong(-1L) == secondRolledProfile.profileId())
			.findFirst().orElseThrow();
		assertTrue(baselineMetadata.path("calendars").get(savedFirstProfile.path("calendarRef").intValue())
			.path("calendar").path("exceptions").findValues("start").stream()
			.anyMatch(value -> value.longValue() == firstCalendarException),
			"The first contributor keeps its captured calendar exception");
		assertTrue(baselineMetadata.path("calendars").get(savedSecondProfile.path("calendarRef").intValue())
			.path("calendar").path("exceptions").findValues("start").stream()
			.anyMatch(value -> value.longValue() == secondCalendarException),
			"The second contributor keeps its captured calendar exception");
		Project reopened = loadFromBytes(savedArchive);
		NormalTask restored = (NormalTask) findByName(reopened, "Mpo task");
		TaskSnapshot restoredBaseline = (TaskSnapshot) restored.getSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		assertNotNull(restoredBaseline);
		assertEquals(2, restoredBaseline.getAssignments().size(),
			"MPO reload must preserve both same-resource contributor rows as baseline-only profiles");
		assertEquals(27L * 60L * 60L * 1000L, restoredBaseline.work(0L, Long.MAX_VALUE),
			"MPO reload preserves the contributors' regular and overtime baseline work");
		assertEquals(7.0d, restoredBaseline.getFixedCost());
		double restoredAssignmentIntervalCost = restoredBaseline.getAssignments().stream().map(Assignment.class::cast)
			.mapToDouble(value -> value.baselineCost(baselineWindowStart, baselineWindowEnd)).sum();
		assertEquals(40.0d, restored.getBaselineCost(Snapshottable.BASELINE,
			baselineWindowStart, baselineWindowEnd) - restoredAssignmentIntervalCost, 0.001d,
			"MPO reload preserves the rolled-up total fixed-cost contribution profiles");
		assertEquals(540.0d, restored.getBaselineCost(Snapshottable.BASELINE,
			baselineWindowStart, baselineWindowEnd), 0.001d,
			"MPO reload preserves the 500 assignment plus 40 fixed-cost summary baseline total");
		assertEquals(com.microproject.model.costing.Accrual.Kind.START.code(), restoredBaseline.getFixedCostAccrual());
		assertEquals(0, restored.getAssignments().stream()
			.filter(value -> !((Assignment) value).isDefault()).count(),
			"Saved baseline profiles must not become current assignments");
		assertEquals(500.0D, restoredBaseline.getAssignments().stream().map(Assignment.class::cast)
			.mapToDouble(value -> value.calcAll(Assignment.COST)).sum(), 0.00001D,
			"MPO reload retains both contributors' absolute baseline cost contours");
		java.util.Set<Long> restoredCalendarExceptions = new java.util.HashSet<>();
		for (Object value : restoredBaseline.getAssignments()) {
			Assignment profile = (Assignment) value;
			com.microproject.model.calendar.WorkingCalendar profileCalendar =
				(com.microproject.model.calendar.WorkingCalendar) profile.getEffectiveWorkCalendar();
			for (com.microproject.model.calendar.WorkDay exception : profileCalendar.getConcreteInstance().getExceptionDays()) {
				restoredCalendarExceptions.add(Long.valueOf(exception.getStart()));
				if (exception.getStart() == firstCalendarException) {
					assertEquals(5.0D, profile.getRate().getValue(),
						"MPO must retain the first saved rate after its live assignment rate changed");
					assertEquals(60L * 60L * 1000L, profile.getDetail().getOvertimeWork());
				} else if (exception.getStart() == secondCalendarException) {
					assertEquals(3.0D, profile.getRate().getValue());
					assertEquals(2L * 60L * 60L * 1000L, profile.getDetail().getOvertimeWork());
				}
			}
		}
		assertTrue(restoredCalendarExceptions.contains(Long.valueOf(firstCalendarException)));
		assertTrue(restoredCalendarExceptions.contains(Long.valueOf(secondCalendarException)));
	}

	@Test
	void fixedCostOnlyBaselineSlotsRoundTripThroughMspdiAndMpo() throws Exception {
		Project project = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(project);
		task.setFixedCost(99.0d);
		int[] accruals = {
			com.microproject.model.costing.Accrual.Kind.START.code(),
			com.microproject.model.costing.Accrual.Kind.PRORATED.code(),
			com.microproject.model.costing.Accrual.Kind.END.code(),
			com.microproject.model.costing.Accrual.Kind.START.code(),
			com.microproject.model.costing.Accrual.Kind.PRORATED.code(),
			com.microproject.model.costing.Accrual.Kind.END.code(),
			com.microproject.model.costing.Accrual.Kind.START.code(),
			com.microproject.model.costing.Accrual.Kind.PRORATED.code(),
			com.microproject.model.costing.Accrual.Kind.END.code(),
			com.microproject.model.costing.Accrual.Kind.START.code(),
			com.microproject.model.costing.Accrual.Kind.END.code()
		};
		for (int slot = 0; slot <= 10; slot++) {
			TaskSnapshot snapshot = new TaskSnapshot();
			snapshot.getHasAssignments();
			com.microproject.schedule.criticalpath.TaskSchedule schedule = new com.microproject.schedule.criticalpath.TaskSchedule(
				task, com.microproject.schedule.criticalpath.TaskSchedule.Kind.CURRENT);
			schedule.setStart(0L);
			schedule.setFinish(0L);
			schedule.setRawDuration(0L);
			snapshot.setCurrentSchedule(schedule);
			snapshot.setFixedCost(slot == 0 ? 0.0d : slot * 10.0d);
			snapshot.setFixedCostAccrual(accruals[slot]);
			task.setSnapshot(Integer.valueOf(slot), snapshot);
		}

		byte[] archive = saveProjectBytes(project);
		byte[] projectXml = readEntries(archive).get(MpoFileImporter.PROJECT_ENTRY);
		org.mpxj.ProjectFile mspdi = new org.mpxj.mspdi.MSPDIReader()
			.read(new ByteArrayInputStream(projectXml));
		org.mpxj.Task xmlTask = mspdi.getTasks().stream()
			.filter(candidate -> "Mpo task".equals(candidate.getName())).findFirst().orElseThrow();
		for (int slot = 0; slot <= 10; slot++) {
			assertEquals(slot == 0 ? 0.0d : slot * 1000.0d,
				Double.parseDouble(taskBaselineXmlField(projectXml, "Mpo task", slot, "FixedCost")));
			assertTrue((slot == 0 ? xmlTask.getBaselineStart() : xmlTask.getBaselineStart(slot)) == null,
				"Cost-only snapshots must not gain a baseline start date");
			assertTrue((slot == 0 ? xmlTask.getBaselineFinish() : xmlTask.getBaselineFinish(slot)) == null,
				"Cost-only snapshots must not gain a baseline finish date");
		}

		Project reopened = loadFromBytes(archive);
		NormalTask restored = (NormalTask) findByName(reopened, "Mpo task");
		for (int slot = 0; slot <= 10; slot++) {
			TaskSnapshot snapshot = (TaskSnapshot) restored.getSnapshot(Integer.valueOf(slot));
			assertNotNull(snapshot, "Cost-only baseline slot must import: " + slot);
			assertEquals(slot == 0 ? 0.0d : slot * 10.0d, snapshot.getFixedCost());
			assertEquals(accruals[slot], snapshot.getFixedCostAccrual());
			assertEquals(0L, snapshot.getCurrentSchedule().getStart());
			assertEquals(0L, snapshot.getCurrentSchedule().getFinish());
		}
	}

	@Test
	void baselineProratedFixedCostCalendarSurvivesCalendarChangeAndMpoRoundTrip() throws Exception {
		Project project = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(project);
		long start = project.getStartDate();
		long hour = 60L * 60L * 1000L;
		task.getCurrentSchedule().setStart(start);
		task.getCurrentSchedule().setFinish(start + 8L * hour);
		task.getCurrentSchedule().setRawDuration(8L * hour);
		task.setFixedCost(240.0d);
		task.setFixedCostAccrual(com.microproject.model.costing.Accrual.Kind.PRORATED);
		int slot = com.microproject.model.snapshot.Snapshottable.BASELINE_1;
		task.saveCurrentToSnapshot(Integer.valueOf(slot));
		double expectedFirstHalf = task.getBaselineCost(slot, start, start + 4L * hour);
		assertEquals(120.0d, expectedFirstHalf, 0.001d);

		com.microproject.model.calendar.WorkingCalendar changed =
			((com.microproject.model.calendar.WorkingCalendar) task.getEffectiveWorkCalendar()).copyForBaselineSnapshot();
		for (int day = 0; day < com.microproject.model.calendar.WorkWeek.DAYS_IN_WEEK; day++)
			changed.setWeekDay(day, null);
		task.setWorkCalendar(changed);
		assertEquals(expectedFirstHalf, task.getBaselineCost(slot, start, start + 4L * hour), 0.001d,
			"Live calendar changes must not alter a saved baseline's fixed-cost profile");

		Project reopened = loadFromBytes(saveProjectBytes(project));
		NormalTask restored = (NormalTask) firstTask(reopened);
		assertEquals(expectedFirstHalf, restored.getBaselineCost(slot, start, start + 4L * hour), 0.001d,
			"MPO must restore the captured baseline fixed-cost calendar and accrual");
		assertEquals(240.0d, restored.getBaselineCost(slot, start - 1L, start + 8L * hour + 1L), 0.001d,
			"The complete baseline interval must retain the full prorated fixed cost");
	}

	private static String taskBaselineXmlField(byte[] xml, String taskName, int slot, String field)
		throws Exception {
		javax.xml.parsers.DocumentBuilderFactory factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
		factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
		org.w3c.dom.Document document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
		String namespace = document.getDocumentElement().getNamespaceURI();
		org.w3c.dom.NodeList tasks = document.getElementsByTagNameNS(namespace, "Task");
		for (int index = 0; index < tasks.getLength(); index++) {
			org.w3c.dom.Element task = (org.w3c.dom.Element) tasks.item(index);
			if (!taskName.equals(xmlDirectChildText(task, "Name", namespace))) continue;
			org.w3c.dom.NodeList children = task.getElementsByTagNameNS(namespace, "Baseline");
			for (int childIndex = 0; childIndex < children.getLength(); childIndex++) {
				org.w3c.dom.Element baseline = (org.w3c.dom.Element) children.item(childIndex);
				if (!Integer.toString(slot).equals(xmlDirectChildText(baseline, "Number", namespace))) continue;
				return xmlDirectChildText(baseline, field, namespace);
			}
			return null;
		}
		throw new AssertionError("MSPDI task not found: " + taskName);
	}

	private static String xmlDirectChildText(org.w3c.dom.Element parent, String name, String namespace) {
		for (org.w3c.dom.Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (child instanceof org.w3c.dom.Element element
					&& name.equals(element.getLocalName())
					&& java.util.Objects.equals(namespace, element.getNamespaceURI()))
				return element.getTextContent();
		}
		return null;
	}

	@Test
	void nativeMpoPreservesExactTaskScheduleSnapshot() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		NormalTask secondTask = (NormalTask) original.createLocalTaskNode(null).getImpl();
		secondTask.setName("Materialized after blank row");
		secondTask.setUniqueId(9_823_471L);
		com.microproject.node.model.NodeModel taskModel = original.getTaskModel();
		com.microproject.node.Node secondNode = taskModel.search(secondTask);
		com.microproject.node.Node blankRow = NodeFactory.getInstance().createVoidNode();
		Object outlineRoot = taskModel.getHierarchy().getRoot();
		taskModel.add((com.microproject.node.Node) outlineRoot, blankRow,
			taskModel.getIndexOfChild(outlineRoot, secondNode),
			com.microproject.node.model.NodeModel.SILENT);
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(3L * day);
		secondTask.setDuration(2L * day);
		Resource resource = original.getResourcePool().newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L,
			MpoFileImporterTest.class);
		assignment.setWork(3L * day, null);
		long start = task.getStart() - day;
		long finish = start + 4L * day;
		long secondStart = secondTask.getStart() - 2L * day;
		long secondFinish = secondStart + 5L * day;
		long constraintDate = start + 30L * 60L * 1000L;
		task.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, constraintDate);
		task.getCurrentSchedule().setStart(start);
		task.getCurrentSchedule().setFinish(finish);
		task.setActualStartNoEvent(start);
		secondTask.getCurrentSchedule().setStart(secondStart);
		secondTask.getCurrentSchedule().setFinish(secondFinish);

		byte[] archive = saveProjectBytes(original);
		String projectXml = new String(readEntries(archive).get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		assertTrue(projectXml.contains("<IsNull>1</IsNull>"), "the test fixture must export its interleaved blank row");
		Project reopened = loadFromBytes(archive);
		NormalTask restored = (NormalTask) firstTask(reopened);
		NormalTask restoredSecond = null;
		for (java.util.Iterator<?> tasks = reopened.getTaskOutlineIterator(); tasks.hasNext();) {
			Task candidate = (Task) tasks.next();
			if ("Materialized after blank row".equals(candidate.getName())) restoredSecond = (NormalTask) candidate;
		}
		assertEquals(start, restored.getStart());
		assertEquals(finish, restored.getEnd());
		assertEquals(start, restored.getActualStart());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET, restored.getConstraintTypeKind());
		assertEquals(constraintDate, restored.getConstraintDate());
		assertNotNull(restoredSecond, "the high-runtime-UID task after a blank row must be restored");
		com.microproject.node.Node previousRow = null;
		Object reopenedRoot = reopened.getTaskOutline().getHierarchy().getRoot();
		for (java.util.Iterator<?> rows = reopened.getTaskOutline().iterator(); rows.hasNext();) {
			com.microproject.node.Node row = (com.microproject.node.Node) rows.next();
			if (row.getImpl() == restoredSecond) break;
			if (row != reopenedRoot) previousRow = row;
		}
		assertTrue(previousRow != null && previousRow.isVoid(), "the blank row must stay directly before the next task");
		assertEquals(secondStart, restoredSecond.getStart());
		assertEquals(secondFinish, restoredSecond.getEnd());
	}

	@Test
	void mpoTaskCreateOperationCanBeReplayedWithoutChangingTheResult() throws Exception {
		Project project = projectForRoundTrip();
		String operationId = java.util.UUID.randomUUID().toString();
		OperationLog.Operation operation = new OperationLog.Operation(operationId,
			java.util.UUID.randomUUID().toString(), 1L, java.util.Set.of(), "task.create",
			java.util.UUID.randomUUID().toString(), Map.of("legacyUniqueId", 987654321L,
				"name", "Idempotent task", "notes", "", "percentComplete", 0D));
		com.microproject.collaboration.MpoTaskOperationService service = new com.microproject.collaboration.MpoTaskOperationService();
		int taskCountBefore = project.getTaskList().size();

		service.apply(project, List.of(operation));
		Task created = project.findByUniqueId(987654321L);
		service.apply(project, List.of(operation));

		assertEquals(taskCountBefore + 1, project.getTaskList().size());
		assertSame(created, project.findByUniqueId(987654321L));
		assertEquals("Idempotent task", created.getName());
	}

	@Test
	void loglessV1WithDocumentIdRejectsInPlaceThenSavesAs(@org.junit.jupiter.api.io.TempDir Path directory)
			throws Exception {
		checkLoglessV1Migration(directory, "81ac0b3d-ed3d-40cd-a92d-067c1a022c58");
	}

	@Test
	void loglessV1WithoutDocumentIdRejectsInPlaceThenSavesAs(@org.junit.jupiter.api.io.TempDir Path directory)
			throws Exception {
		checkLoglessV1Migration(directory, null);
	}

	private void checkLoglessV1Migration(Path directory, String legacyId) throws Exception {
		byte[] original = loglessV1Archive(legacyId);
		Path source = Files.write(directory.resolve("legacy.mpo"), original);
		Files.setLastModifiedTime(source, java.nio.file.attribute.FileTime.fromMillis(1_600_000_000_000L));
		var modified = Files.getLastModifiedTime(source);

		Project model = load(source.toFile());
		assertArrayEquals(original, Files.readAllBytes(source));
		assertEquals(modified, Files.getLastModifiedTime(source));
		String id = model.getDocumentId();
		if (legacyId != null) assertEquals(legacyId, id);
		assertEquals(java.util.UUID.fromString(id).toString(), id);
		assertMigrationTasks(model, "Successor — partial progress");

		model.findByUniqueId(4202L).setName("Unsaved edit");
		model.setDirty(true);
		var dirty = model.captureDirtyState();
		MpoFileImporter sameFile = new MpoFileImporter();
		sameFile.setProject(model);
		sameFile.setFileName(source.toString());
		IOException refusal = assertThrows(IOException.class, sameFile::exportFile);
		assertEquals("Cannot merge MPOF without an operation log", refusal.getMessage());
		// A transaction lock may stay live if retirement fails. Only archive stages matter here.
		try (var stages = Files.newDirectoryStream(directory, "legacy.mpo.*.tmp")) {
			assertFalse(stages.iterator().hasNext(), "refusal must not leave an archive stage");
		}
		assertFalse(sameFile.confirmSavedState());
		assertEquals(dirty, model.captureDirtyState());
		assertEquals(id, model.getDocumentId());
		assertMigrationTasks(model, "Unsaved edit");
		assertArrayEquals(original, Files.readAllBytes(source));
		assertEquals(modified, Files.getLastModifiedTime(source));

		Path destination = directory.resolve("migrated.mpo");
		assertTrue(Files.notExists(destination));
		for (int pass = 0; pass < 2; pass++) {
			// Only the first export is Save As. Change the successor again so a no-op save cannot pass.
			if (pass == 1) {
				model.findByUniqueId(4202L).setName("Second edit");
				model.setDirty(true);
			}
			MpoFileImporter writer = new MpoFileImporter();
			writer.setProject(model);
			writer.setFileName(destination.toString());
			writer.setReplaceDifferentDocument(pass == 0);
			writer.exportFile();
			assertTrue(writer.markSavedAfterConfirmation(model));
			Map<String, byte[]> entries = readEntries(Files.readAllBytes(destination));
			var manifest = MpoFileImporter.secureDocumentBuilderFactory().newDocumentBuilder()
				.parse(new ByteArrayInputStream(entries.get(MpoFileImporter.MANIFEST_ENTRY))).getDocumentElement();
			assertEquals(MpoFormatVersion.CURRENT.toString(), manifest.getAttribute("formatVersion"));
			assertEquals(id, manifest.getAttribute("documentId"));
			assertEquals(id, new OperationLog().readJsonl(entries.get(MpoFileImporter.OPERATIONS_ENTRY)).documentId());
			model = load(destination.toFile());
			assertEquals(id, model.getDocumentId());
			assertMigrationTasks(model, pass == 0 ? "Unsaved edit" : "Second edit");
			assertArrayEquals(original, Files.readAllBytes(source));
			assertEquals(modified, Files.getLastModifiedTime(source));
		}
		if (legacyId == null) {
			// A fresh import of the untouched source has no stored identity to share with the copy.
			String freshId = load(source.toFile()).getDocumentId();
			assertEquals(java.util.UUID.fromString(freshId).toString(), freshId);
			assertNotEquals(id, freshId);
			assertArrayEquals(original, Files.readAllBytes(source));
			assertEquals(modified, Files.getLastModifiedTime(source));
		}
	}

	private static byte[] loglessV1Archive(String documentId) throws IOException {
		// Keep the input independent of CURRENT: real historical MSPDI plus a fixed 1.0 manifest,
		// no journal or identity sidecar. 600 tenths of a minute is one representable working hour.
		Path fixture = Path.of("testdata", "mpo", "fixed-schedule-previous-writer.mpo");
		Map<String, byte[]> historical = readEntries(Files.readAllBytes(fixture));
		byte[] content = new String(historical.get("content.xml"), StandardCharsets.UTF_8)
			.replace("<LinkLag>0</LinkLag>", "<LinkLag>600</LinkLag>").getBytes(StandardCharsets.UTF_8);
		assertEquals("17705347c5ed304c8741b3a51039761c8afc3c24755182ce8a2bb148a3128852", sha256(content));
		String manifest = "<manifest format=\"mpof\" formatVersion=\"1.0\" projectEntry=\"content.xml\""
			+ " projectSha256=\"" + sha256(content) + "\""
			+ (documentId == null ? "" : " documentId=\"" + documentId + "\"") + "/>";
		Map<String, byte[]> entries = new LinkedHashMap<>();
		entries.put("mimetype", historical.get("mimetype"));
		entries.put("META-INF/manifest.xml", manifest.getBytes(StandardCharsets.UTF_8));
		entries.put("content.xml", content);
		return zip(entries).toByteArray();
	}

	private static void assertMigrationTasks(Project project, String successorName) {
		assertEquals(2, project.getTaskList().size());
		Task predecessor = project.findByUniqueId(4201L);
		Task successor = project.findByUniqueId(4202L);
		assertNotNull(predecessor);
		assertNotNull(successor);
		assertEquals("Predecessor — 8h", predecessor.getName());
		assertEquals(successorName, successor.getName());
		assertEquals(1, successor.getPredecessorList().size());
		Dependency link = (Dependency) successor.getPredecessorList().iterator().next();
		assertSame(predecessor, link.getPredecessor());
		assertSame(successor, link.getSuccessor());
		assertEquals(DependencyType.Kind.FS, link.getDependencyKind());
		assertEquals(3_600_000L, link.getLag());
	}

	@Test
	void mpoDocumentIdentitySurvivesSaveReloadSave() throws Exception {
		Project original = projectForRoundTrip();
		ByteArrayOutputStream first = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(original, first);
		String firstManifest = new String(readEntries(first.toByteArray()).get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		String firstDocumentId = firstManifest.replaceFirst("(?s).*documentId=\\\"([0-9a-f-]{36})\\\".*", "$1");
		org.junit.jupiter.api.Assertions.assertNotEquals(firstManifest, firstDocumentId, "MPO must contain a UUID document identity");

		Project reopened = loadFromBytes(first.toByteArray());
		org.junit.jupiter.api.Assertions.assertEquals(firstDocumentId, reopened.getDocumentId());
		ByteArrayOutputStream second = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(reopened, second);
		String secondManifest = new String(readEntries(second.toByteArray()).get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		String secondDocumentId = secondManifest.replaceFirst("(?s).*documentId=\\\"([0-9a-f-]{36})\\\".*", "$1");
		org.junit.jupiter.api.Assertions.assertEquals(firstDocumentId, secondDocumentId);
	}

	@Test
	void repeatedMpoSaveUsesDeterministicArchiveEntryOrder() throws Exception {
		Project project = projectForRoundTrip();
		ByteArrayOutputStream first = new ByteArrayOutputStream();
		ByteArrayOutputStream second = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, first);
		new MpoFileImporter().saveProject(project, second);
		Map<String, byte[]> firstEntries = readEntries(first.toByteArray());
		Map<String, byte[]> secondEntries = readEntries(second.toByteArray());
		assertEquals(firstEntries.keySet(), secondEntries.keySet());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"false, false", "false, true", "true, false", "true, true"})
	void resavingPortableMasterPreservesOwnedEmbeddedArchivesWithoutDesktopFlags(boolean desktop,
			boolean fileRoute, @org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		verifyPortableMasterResave(desktop, fileRoute, dir, null);
	}

	@org.junit.jupiter.api.condition.EnabledOnOs({org.junit.jupiter.api.condition.OS.LINUX, org.junit.jupiter.api.condition.OS.MAC})
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"false, false", "false, true", "true, false", "true, true"})
	void redirectedExtractionResavePreservesOwnedEmbeddedArchives(boolean desktop, boolean fileRoute,
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		try (var redirect = new DisappearingExtractionAlias(dir)) {
			verifyPortableMasterResave(desktop, fileRoute, dir, redirect);
		}
	}

	private void verifyPortableMasterResave(boolean desktop, boolean fileRoute, Path dir,
			DisappearingExtractionAlias redirect) throws Exception {
		Project master = projectForRoundTrip();
		master.setUniqueId(9500L);
		master.setMaster(true);
		var expected = new java.util.LinkedHashMap<String, byte[]>();
		for (long id : new long[] {9501L, 9502L}) {
			Project child = projectForRoundTrip();
			child.setUniqueId(id);
			firstTask(child).setName("Portable child " + id);
			Path file = dir.resolve("child-" + id + ".mpo");
			saveExternalModel(child, file);
			addEmbeddedReference(master, child, file.toFile());
			expected.put(file.getFileName().toString(), Files.readAllBytes(file));
		}
		Path input = dir.resolve("master.mpo");
		saveExternalModel(master, input);
		Project loaded = fileRoute ? load(input.toFile()) : loadFromBytes(Files.readAllBytes(input));
		assertFalse(loaded.isMaster(), "raw importer does not set a desktop view flag");
		if (desktop) loaded.setMaster(true);
		var ownedRefs = new java.util.LinkedHashMap<Long, String>();
		var extracted = new java.util.LinkedHashMap<Long, byte[]>();
		for (long id : new long[] {9501L, 9502L}) {
			DefaultSubProj reference = findSubprojectForId(loaded, id);
			ownedRefs.put(id, reference.getReferenceId());
			extracted.put(id, Files.readAllBytes(Path.of(reference.getSubprojectFile())));
			assertArrayEquals(expected.get("child-" + id + ".mpo"), extracted.get(id));
		}
		Path output = dir.resolve("resaved.mpo");
		byte[] saved;
		if (fileRoute) {
			saveExternalModel(loaded, output);
			saved = Files.readAllBytes(output);
		} else {
			saved = saveProjectBytes(loaded);
		}
		var entries = readEntries(saved);
		var embedded = entries.entrySet().stream()
			.filter(entry -> entry.getKey().startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX)).toList();
		assertEquals(2, embedded.size(), "the saved master must remain a self-contained two-child bundle");
		for (long id : new long[] {9501L, 9502L}) {
			assertTrue(embedded.stream().anyMatch(entry -> java.util.Arrays.equals(extracted.get(id), entry.getValue())),
				"missing exact archive of owned child " + id);
			Path original = dir.resolve("child-" + id + ".mpo");
			assertArrayEquals(expected.get(original.getFileName().toString()), Files.readAllBytes(original));
			Files.delete(original);
		}
		if (redirect != null) redirect.assertArchiveKeys(saved,
			List.of(findSubprojectForId(loaded, 9501).getSubprojectFile(), findSubprojectForId(loaded, 9502).getSubprojectFile()));
		assertTrue(MpoExtractionOwnershipRegistry.close(loaded));
		if (redirect != null) redirect.disappear();
		Project reopened = loadFromBytes(saved);
		for (long id : new long[] {9501L, 9502L}) {
			DefaultSubProj reference = findSubprojectForId(reopened, id);
			assertEquals(ownedRefs.get(id), reference.getReferenceId());
			Path restoredFile = Path.of(reference.getSubprojectFile());
			assertArrayEquals(extracted.get(id), Files.readAllBytes(restoredFile));
			Project child = load(restoredFile.toFile());
			assertEquals("Portable child " + id, firstTask(child).getName());
		}
	}

	/** A local, deterministic model of a filesystem alias whose canonical result is lost after close.
	 * This is not a native Windows/MSIX redirection test. The actual extracted files and MPO archives
	 * are used, and the original owner closes its own session before the alias disappears. */
	private static final class DisappearingExtractionAlias implements AutoCloseable {
		private final Path previousRoot = MpoFileImporter.extractionWorkspaceRoot;
		private final Path alias, nextRoot;
		private final java.util.List<String> observedReferences = new java.util.ArrayList<>();

		DisappearingExtractionAlias(Path directory) throws IOException {
			Path canonicalDirectory = directory.toRealPath();
			Path real = Files.createDirectory(canonicalDirectory.resolve("physical-workspace"));
			alias = Files.createSymbolicLink(canonicalDirectory.resolve("redirected-localappdata"), real);
			nextRoot = canonicalDirectory.resolve("next-workspace");
			MpoFileImporter.setExtractionWorkspaceRoot(alias);
		}

		void assertArchiveKeys(byte[] saved, List<String> references) throws Exception {
			var entries = readEntries(saved);
			var manifest = MpoManifest.readManifest(entries.get(MpoFileImporter.MANIFEST_ENTRY),
				entries.get(MpoFileImporter.PROJECT_ENTRY));
			var archived = manifest.embeddedProjects().stream().map(EmbeddedProjectReference::sourcePath).toList();
			for (String reference : references) {
				assertTrue(Path.of(reference).startsWith(alias), "the extracted reference uses the actual alias");
				assertNotEquals(reference, new File(reference).getCanonicalPath(), "the live canonical path differs");
				assertTrue(Files.isRegularFile(Path.of(reference)));
				assertTrue(archived.contains(reference), "the archive must retain the captured reference, not its transient alias target");
				assertTrue(com.microproject.model.task.LinkedSubprojectPathPolicy.isExtractionPath(reference));
				observedReferences.add(reference);
			}
		}

		void disappear() throws IOException {
			for (String reference : observedReferences) {
				assertFalse(Files.exists(Path.of(reference)), "closing the owner deletes its extracted file");
				assertFalse(com.microproject.model.task.LinkedSubprojectPathPolicy.isExtractionPath(reference), "and retires trust");
			}
			Files.delete(alias);
			for (String reference : observedReferences)
				assertEquals(reference, new File(reference).getCanonicalPath(), "the canonical result changed when the alias vanished");
			MpoFileImporter.setExtractionWorkspaceRoot(nextRoot);
		}

		@Override public void close() { MpoFileImporter.setExtractionWorkspaceRoot(previousRoot); }
	}

	@Test
	@org.junit.jupiter.api.condition.EnabledOnOs({org.junit.jupiter.api.condition.OS.LINUX, org.junit.jupiter.api.condition.OS.MAC})
	void redirectedExtractionResaveKeepsRootSharedPoolWithoutSubproject(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project pool = projectForRoundTrip(), owner = projectForRoundTrip();
		pool.setUniqueId(9521L); owner.setUniqueId(9520L);
		Path originalPool = dir.resolve("original-pool.mpo");
		saveExternalModel(pool, originalPool);
		byte[] originalBytes = Files.readAllBytes(originalPool);
		owner.setSharedResourcePoolFile(originalPool.toString());
		owner.setSharedResourcePoolProjectId(pool.getUniqueId());
		byte[] input = saveProjectBytes(owner);
		try (var redirect = new DisappearingExtractionAlias(dir)) {
			Project loaded = loadFromBytes(input);
			String originalReference = loaded.getSharedResourcePoolFile();
			byte[] saved = saveProjectBytes(loaded);
			redirect.assertArchiveKeys(saved, List.of(originalReference));
			assertArrayEquals(originalBytes, Files.readAllBytes(originalPool));
			Files.delete(originalPool);
			assertTrue(MpoExtractionOwnershipRegistry.close(loaded));
			redirect.disappear();
			Project reopened = loadFromBytes(saved);
			assertEquals(9521L, reopened.getSharedResourcePoolProjectId());
			assertArrayEquals(originalBytes, Files.readAllBytes(Path.of(reopened.getSharedResourcePoolFile())));
			assertTrue(com.microproject.model.task.LinkedSubprojectPathPolicy.isExtractionPath(reopened.getSharedResourcePoolFile()));
		}
	}


	@Test
	@org.junit.jupiter.api.condition.EnabledOnOs({org.junit.jupiter.api.condition.OS.LINUX, org.junit.jupiter.api.condition.OS.MAC})
	void ordinaryLinkedFileAliasesRetainCanonicalIdentityAndDeduplication(
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project child = projectForRoundTrip();
		Path real = dir.resolve("normal-linked-child.mpo");
		saveExternalModel(child, real);
		Path alias = Files.createSymbolicLink(dir.resolve("normal-linked-alias.mpo"), real);
		assertFalse(com.microproject.model.task.LinkedSubprojectPathPolicy.isExtractionPath(alias.toString()));
		assertTrue(MpoEmbeddedProjects.sameCanonicalPath(alias.toString(), real.toString()));
		var captured = new java.util.LinkedHashMap<String, String>();
		captured.put(alias.toString(), null);
		captured.put(real.toString(), null);
		var archives = MpoEmbeddedProjects.readEmbeddedProjects(captured);
		assertEquals(1, archives.size());
		assertEquals(real.toFile().getCanonicalPath(), archives.getFirst().sourcePath());
		assertArrayEquals(Files.readAllBytes(real), archives.getFirst().contents());
	}


	@Test
	@org.junit.jupiter.api.condition.EnabledOnOs({org.junit.jupiter.api.condition.OS.LINUX, org.junit.jupiter.api.condition.OS.MAC})
	void distinctAuthoredExtractionAliasesMustNotSilentlyDropSecondReference(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project originalChild = projectForRoundTrip(), master = projectForRoundTrip();
		originalChild.setUniqueId(9561L); master.setUniqueId(9560L); master.setMaster(true);
		Path original = dir.resolve("child.mpo"); saveExternalModel(originalChild, original);
		addEmbeddedReference(master, originalChild, original.toFile()); byte[] input = saveProjectBytes(master);
		try (var redirect = new DisappearingExtractionAlias(dir)) {
			Project loaded = loadFromBytes(input);
			DefaultSubProj first = findSubprojectForId(loaded, 9561L);
			Path realReference = Path.of(first.getSubprojectFile());
			Path alternate = Files.createSymbolicLink(realReference.resolveSibling("alternate-child.mpo"), realReference.getFileName());
			assertTrue(Files.isSameFile(realReference, alternate));
			assertTrue(com.microproject.model.task.LinkedSubprojectPathPolicy.isExtractionPath(alternate.toString()));
			DefaultSubProj second = new DefaultSubProj(loaded, 9561L);
			second.setSubprojectFile(alternate.toString()); loaded.connectTask(second);
			loaded.addToDefaultOutline(null, NodeFactory.getInstance().createNode(second));
			assertNotEquals(first.getReferenceId(), second.getReferenceId());
			assertTrue(MpoEmbeddedProjects.embeddedSourcesFor(loaded).containsKey(alternate.toString()));
			byte[] originalBytes = Files.readAllBytes(original);
			byte[] extractedBytes = Files.readAllBytes(realReference);
			Path destination = dir.resolve("existing-master.mpo");
			Files.write(destination, input);
			long revision = loaded.getMutationState().revision();
			boolean dirty = loaded.needsSaving();
			var undo = loaded.getUndoController().getUndoNames(100);
			var redo = loaded.getUndoController().getRedoNames(100);
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			IOException ex = assertThrows(IOException.class, () -> new MpoFileImporter().saveProject(loaded, output));
			assertTrue(ex.getMessage().contains("multiple reference paths"));
			assertEquals(0, output.size(), "no partial archive is exposed");
			MpoFileImporter writer = new MpoFileImporter();
			writer.setFileName(destination.toString()); writer.setProject(loaded);
			assertThrows(IOException.class, writer::exportFile);
			assertArrayEquals(input, Files.readAllBytes(destination));
			assertEquals(revision, loaded.getMutationState().revision());
			assertEquals(dirty, loaded.needsSaving());
			assertEquals(undo, loaded.getUndoController().getUndoNames(100));
			assertEquals(redo, loaded.getUndoController().getRedoNames(100));
			assertArrayEquals(originalBytes, Files.readAllBytes(original));
			assertArrayEquals(extractedBytes, Files.readAllBytes(realReference));
			assertTrue(Files.isSameFile(realReference, alternate));
			assertTrue(com.microproject.model.task.LinkedSubprojectPathPolicy.isExtractionPath(realReference.toString()));
			assertEquals(realReference.toString(), first.getSubprojectFile());
			assertEquals(alternate.toString(), second.getSubprojectFile());
			assertTrue(MpoExtractionOwnershipRegistry.close(loaded));
			redirect.disappear();
		}
	}

	@Test
	void savingAnOpenedChildEmbedsItsOwnNestedReferenceButNotItsParentOrSibling(
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		var singleton = ProjectFactory.class.getDeclaredField("projectFactory");
		singleton.setAccessible(true);
		Object previousFactory = singleton.get(null);
		var factory = ProjectFactory.createInstance();
		singleton.set(null, factory);
		try {
			Project grandchild = projectForRoundTrip();
			grandchild.setUniqueId(9602L);
			Path grandchildFile = dir.resolve("grandchild.mpo");
			saveExternalModel(grandchild, grandchildFile);
			Project child = projectForRoundTrip();
			child.setUniqueId(9601L);
			child.setMaster(true);
			Path childFile = dir.resolve("child.mpo");
			child.setFileName(childFile.toString());
			addEmbeddedReference(child, grandchild, grandchildFile.toFile());
			saveExternalModel(child, childFile);
			child.setMaster(false); // Mode observed when a linked document is imported, not a top-level File/Open.
			factory.addProject(child, false, false);
			Project sibling = projectForRoundTrip();
			sibling.setUniqueId(9603L);
			Path siblingFile = dir.resolve("sibling.mpo");
			saveExternalModel(sibling, siblingFile);

			Project master = projectForRoundTrip();
			master.setUniqueId(9600L);
			master.setFileName(dir.resolve("master.mpo").toString());
			master.setMaster(true);
			factory.addProject(master, false, false);
			DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
			reference.setSubprojectFile(childFile.toString());
			master.connectTask(reference);
			var referenceNode = NodeFactory.getInstance().createNode(reference);
			master.addToDefaultOutline(null, referenceNode);
			addEmbeddedReference(master, sibling, siblingFile.toFile());
			assertSame(child, factory.openSubproject(master, referenceNode, false));
			assertTrue(child.isOpenedAsSubproject());
			assertSame(child, findSubprojectForId(child, 9602L).getOwningProject());
			assertFalse(child.isMaster(), "the opened child is not the top-level desktop master");
			assertEquals(java.util.Set.of(childFile.toString(), grandchildFile.toString(), siblingFile.toString()),
				MpoEmbeddedProjects.embeddedSourcesFor(master).keySet());
			assertEquals(java.util.Set.of(grandchildFile.toString()), MpoEmbeddedProjects.embeddedSourcesFor(child).keySet());
			var savedChild = readEntries(saveProjectBytes(child));
			var embedded = savedChild.entrySet().stream()
				.filter(entry -> entry.getKey().startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX)).toList();
			assertEquals(1, embedded.size());
			assertArrayEquals(Files.readAllBytes(grandchildFile), embedded.getFirst().getValue());
		} finally {
			singleton.set(null, previousFactory);
		}
	}

	@Test
	void resourcePoolWithoutSubprojectOrDesktopFlagRemainsEmbedded(
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project pool = projectForRoundTrip();
		Path poolFile = dir.resolve("pool.mpo");
		saveExternalModel(pool, poolFile);
		Project owner = projectForRoundTrip();
		assertFalse(owner.isMaster());
		owner.setSharedResourcePoolFile(poolFile.toString());
		Project loaded = loadFromBytes(saveProjectBytes(owner));
		assertFalse(loaded.isMaster());
		var embedded = readEntries(saveProjectBytes(loaded)).entrySet().stream()
			.filter(entry -> entry.getKey().startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX)).toList();
		assertEquals(1, embedded.size());
		assertArrayEquals(Files.readAllBytes(poolFile), embedded.getFirst().getValue());
	}

	@Test
	void masterMpoEmbedsLinkedProjectAndRestoresAUsableReference() throws Exception {
		Project child = projectForRoundTrip();
		File childFile = File.createTempFile("mpo-linked-child-", ".mpo");
		childFile.deleteOnExit();
		child.setFileName(childFile.getAbsolutePath());
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(childFile)) {
			new MpoFileImporter().saveProject(child, output);
		}

		Project master = projectForRoundTrip();
		master.setMaster(true);
		DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
		reference.setReferenceId("00000000-0000-0000-0000-000000000081");
		reference.setName("Embedded child");
		reference.setSubprojectFile(childFile.getAbsolutePath());
		master.connectTask(reference);
		master.addToDefaultOutline(null, NodeFactory.getInstance().createNode(reference));

		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(master, archive);
		Map<String, byte[]> entries = readEntries(archive.toByteArray());
		String embeddedEntry = entries.keySet().stream()
				.filter(name -> name.startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX)).findFirst().orElseThrow();
		org.junit.jupiter.api.Assertions.assertArrayEquals(java.nio.file.Files.readAllBytes(childFile.toPath()), entries.get(embeddedEntry));

		Project reopened = loadFromBytes(archive.toByteArray());
		DefaultSubProj restored = null;
		for (java.util.Iterator<?> tasks = reopened.getTaskOutlineIterator(); tasks.hasNext();) {
			Object task = tasks.next();
			if (task instanceof DefaultSubProj value) { restored = value; break; }
		}
		org.junit.jupiter.api.Assertions.assertNotNull(restored);
		org.junit.jupiter.api.Assertions.assertEquals(reference.getReferenceId(), restored.getReferenceId());
		org.junit.jupiter.api.Assertions.assertTrue(new File(restored.getSubprojectFile()).isFile());
		org.junit.jupiter.api.Assertions.assertArrayEquals(java.nio.file.Files.readAllBytes(childFile.toPath()),
				java.nio.file.Files.readAllBytes(new File(restored.getSubprojectFile()).toPath()));
	}

	@Test
	void openingAMasterKeepsAChildPathTypedInsideTaskTextOfTheEmbeddedChild() throws Exception {
		File childFile = File.createTempFile("mpo-text-child-", ".mpo");
		childFile.deleteOnExit();
		String childPath = childFile.getAbsolutePath();
		String name = "Verify archive " + childPath + " (release note)";
		String notes = "See " + childPath.replace('\\', '/') + " before release";
		String text1 = "[" + new File(childPath).toURI() + "]";
		Project child = projectForRoundTrip();
		child.setFileName(childPath);
		com.microproject.model.task.Task childTask = firstTask(child);
		childTask.setName(name);
		childTask.setNotes(notes);
		childTask.setCustomText(0, text1);
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(childFile)) {
			new MpoFileImporter().saveProject(child, output);
		}
		byte[] childBytes = java.nio.file.Files.readAllBytes(childFile.toPath());

		Project master = projectForRoundTrip();
		master.setMaster(true);
		DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
		reference.setReferenceId("00000000-0000-0000-0000-000000002448");
		reference.setName("Embedded child");
		reference.setSubprojectFile(childPath);
		master.connectTask(reference);
		master.addToDefaultOutline(null, NodeFactory.getInstance().createNode(reference));
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(master, archive);
		byte[] masterBytes = archive.toByteArray();

		Project reopened = loadFromBytes(masterBytes);
		DefaultSubProj restored = null;
		for (java.util.Iterator<?> tasks = reopened.getTaskOutlineIterator(); tasks.hasNext();) {
			Object task = tasks.next();
			if (task instanceof DefaultSubProj value) { restored = value; break; }
		}
		org.junit.jupiter.api.Assertions.assertNotNull(restored);
		File extracted = new File(restored.getSubprojectFile());
		assertTrue(extracted.isFile());
		org.junit.jupiter.api.Assertions.assertNotEquals(childFile.getCanonicalPath(), extracted.getCanonicalPath(),
				"the reference itself still resolves to the extracted archive member");
		Project extractedChild = load(extracted);
		com.microproject.model.task.Task restoredTask = firstTask(extractedChild);
		assertEquals(name, restoredTask.getName());
		assertEquals(notes, restoredTask.getNotes());
		assertEquals(text1, restoredTask.getCustomText(0));
		org.junit.jupiter.api.Assertions.assertArrayEquals(childBytes, java.nio.file.Files.readAllBytes(childFile.toPath()));
		org.junit.jupiter.api.Assertions.assertArrayEquals(masterBytes, archive.toByteArray());
	}

	@Test
	void masterMpoPersistsLinkedChildReplacementFromUpdatedChildFile() throws Exception {
		File childFile = File.createTempFile("mpo-replaced-child-", ".mpo");
		childFile.deleteOnExit();
		ProjectFactory factory = ProjectFactory.getInstance();
		java.lang.reflect.Field portfolioField = ProjectFactory.class.getDeclaredField("portfolio");
		portfolioField.setAccessible(true);
		Object originalPortfolio = portfolioField.get(factory);
		com.microproject.model.resource.ResourcePoolFactory resourcePoolFactory = com.microproject.model.resource.ResourcePoolFactory.getInstance();
		List<com.microproject.model.resource.ResourcePool> originalPools = new ArrayList<>(resourcePoolFactory.getResourcePools());
		Project originalChild = null;
		Project master = null;
		Project replacement = null;
		try {
			portfolioField.set(factory, new com.microproject.model.task.Portfolio(factory));
			originalChild = projectForRoundTrip();
			master = projectForRoundTrip();
			originalChild.setUniqueId(java.util.UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE);
			master.setUniqueId(java.util.UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE);
			originalChild.setFileName(childFile.getAbsolutePath());
			NormalTask staleTask = (NormalTask) originalChild.createLocalTaskNode(null).getImpl();
			staleTask.setName("Stale child task");
			try (java.io.FileOutputStream output = new java.io.FileOutputStream(childFile)) {
				new MpoFileImporter().saveProject(originalChild, output);
			}

			master.setMaster(true);
			DefaultSubProj reference = new DefaultSubProj(master, originalChild.getUniqueId());
			reference.setReferenceId("00000000-0000-0000-0000-000000000082");
			reference.setLoadStatus(com.microproject.model.task.SubProj.LoadStatus.INVALID);
			reference.setSubprojectFile(childFile.getAbsolutePath());
			master.connectTask(reference);
			com.microproject.node.Node referenceNode = NodeFactory.getInstance().createNode(reference);
			master.addToDefaultOutline(null, referenceNode);
			factory.addProject(master, false, false);
			factory.addProject(originalChild, false, false);
			master.getSubprojectHandler().addSubproject(originalChild, referenceNode, true, false);
			reference.setLoadStatus(com.microproject.model.task.SubProj.LoadStatus.INVALID);

			Project diskChild = projectForRoundTrip();
			diskChild.setFileName(childFile.getAbsolutePath());
			NormalTask replacementTask = (NormalTask) diskChild.createLocalTaskNode(null).getImpl();
			replacementTask.setName("Replacement child task");
			try (java.io.FileOutputStream output = new java.io.FileOutputStream(childFile)) {
				new MpoFileImporter().saveProject(diskChild, output);
			}
			byte[] updatedChildBytes = Files.readAllBytes(childFile.toPath());
			replacement = loadFromBytes(updatedChildBytes);

			assertSame(originalChild, factory.getPortfolio().findByUniqueId(originalChild.getUniqueId()));
			assertTrue(factory.replaceOpenSubproject(master, reference, replacement));
			assertSame(replacement, reference.getSubproject());
			Task loadedReplacementTask = findByName(replacement, "Replacement child task");
			assertNotNull(loadedReplacementTask);
			assertFalse(master.getTasks().stream().anyMatch(task -> "Stale child task".equals(task.getName())));

			ByteArrayOutputStream savedMaster = new ByteArrayOutputStream();
			new MpoFileImporter().saveProject(master, savedMaster);
			Project restoredMaster = loadFromBytes(savedMaster.toByteArray());
			DefaultSubProj restoredReference = findSubproject(restoredMaster);
			assertEquals(reference.getReferenceId(), restoredReference.getReferenceId());
			File extractedChild = new File(restoredReference.getSubprojectFile());
			assertTrue(extractedChild.isFile());
			assertArrayEquals(updatedChildBytes, Files.readAllBytes(extractedChild.toPath()),
					"master MPO embeds the child MPO already written to the linked file");
			Project restoredChild = loadFromBytes(Files.readAllBytes(extractedChild.toPath()));
			Task restoredReplacementTask = findByName(restoredChild, "Replacement child task");
			assertNotNull(restoredReplacementTask);
			assertEquals(loadedReplacementTask.getUniqueId(), restoredReplacementTask.getUniqueId());
			assertFalse(restoredChild.getTasks().stream().anyMatch(task -> "Stale child task".equals(task.getName())));
		} finally {
			MpoExtractionOwnershipRegistry.closeAll();
			if (originalChild != null) originalChild.getResourcePool().removeProject(originalChild);
			if (master != null) master.getResourcePool().removeProject(master);
			if (replacement != null) replacement.getResourcePool().removeProject(replacement);
			portfolioField.set(factory, originalPortfolio);
			resourcePoolFactory.getResourcePools().removeIf(pool -> !originalPools.contains(pool));
			Files.deleteIfExists(childFile.toPath());
		}
	}

	@Test
	void fileImportOwnsExtractionUntilTheLoadedProjectIsClosed() throws Exception {
		File childFile = File.createTempFile("mpo-lifecycle-child-", ".mpo");
		File masterFile = File.createTempFile("mpo-lifecycle-master-", ".mpo");
		java.nio.file.Path extractionRoot = java.nio.file.Files.createTempDirectory("mpo-lifecycle-workspace-");
		try {
			Project child = projectForRoundTrip();
			child.setFileName(childFile.getAbsolutePath());
			MpoFileImporter childWriter = new MpoFileImporter();
			childWriter.setFileName(childFile.getAbsolutePath());
			childWriter.setProject(child);
			childWriter.exportFile();

			Project master = projectForRoundTrip();
			master.setMaster(true);
			addEmbeddedReference(master, child, childFile);
			MpoFileImporter masterWriter = new MpoFileImporter();
			masterWriter.setFileName(masterFile.getAbsolutePath());
			masterWriter.setProject(master);
			masterWriter.exportFile();

			MpoFileImporter.setExtractionWorkspaceRoot(extractionRoot);
			MpoFileImporter reader = new MpoFileImporter();
			reader.setFileName(masterFile.getAbsolutePath());
			reader.setProjectFactory(ProjectFactory.getInstance());
			Project loaded = importAndCheck(reader);
			DefaultSubProj restored = findSubproject(loaded);
			File extracted = new File(restored.getSubprojectFile());
			assertTrue(extracted.isFile(), "real file import must materialize the embedded child");
			assertEquals(1, MpoExtractionOwnershipRegistry.size());

			// This is the same ownership boundary used by DocumentFrame/GraphicManager
			// when the loaded project document is closed.
			assertTrue(MpoExtractionOwnershipRegistry.close(loaded));
			assertTrue(!extracted.exists(), "closing the project must remove extracted children");
			assertEquals(0, MpoExtractionOwnershipRegistry.size());
		} finally {
			MpoExtractionOwnershipRegistry.closeAll();
			MpoFileImporter.setExtractionWorkspaceRoot(null);
			try (java.util.stream.Stream<java.nio.file.Path> paths = java.nio.file.Files.walk(extractionRoot)) {
				paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
					try { java.nio.file.Files.deleteIfExists(path); } catch (IOException ignored) { }
				});
			}
			java.nio.file.Files.deleteIfExists(childFile.toPath());
			java.nio.file.Files.deleteIfExists(masterFile.toPath());
		}
	}

	@Test
	void masterMpoKeepsTheMasterOpenWhenAnEmbeddedProjectIsTampered() throws Exception {
		Project child = projectForRoundTrip();
		File childFile = File.createTempFile("mpo-linked-child-", ".mpo");
		childFile.deleteOnExit();
		child.setFileName(childFile.getAbsolutePath());
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(childFile)) {
			new MpoFileImporter().saveProject(child, output);
		}
		Project master = projectForRoundTrip();
		master.setMaster(true);
		DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
		reference.setSubprojectFile(childFile.getAbsolutePath());
		master.connectTask(reference);
		master.addToDefaultOutline(null, NodeFactory.getInstance().createNode(reference));
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(master, archive);
		Map<String, byte[]> entries = readEntries(archive.toByteArray());
		String embeddedEntry = entries.keySet().stream()
				.filter(name -> name.startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX)).findFirst().orElseThrow();
		entries.put(embeddedEntry, new byte[] { 1, 2, 3 });
		Project reopened = loadFromBytes(zip(entries).toByteArray());
		DefaultSubProj restored = findSubproject(reopened);
		org.junit.jupiter.api.Assertions.assertNotNull(restored);
		assertEquals(com.microproject.model.task.SubProj.LoadStatus.INVALID, restored.getLoadStatus());
	}

	@Test
	void masterMpoKeepsTheMasterOpenWhenAnEmbeddedProjectEntryIsMissing() throws Exception {
		Project child = projectForRoundTrip();
		File childFile = File.createTempFile("mpo-missing-child-", ".mpo");
		childFile.deleteOnExit();
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(childFile)) {
			new MpoFileImporter().saveProject(child, output);
		}
		Project master = projectForRoundTrip();
		master.setMaster(true);
		addEmbeddedReference(master, child, childFile);
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(master, archive);
		Map<String, byte[]> entries = readEntries(archive.toByteArray());
		entries.keySet().removeIf(name -> name.startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX));
		Project reopened = loadFromBytes(zip(entries).toByteArray());
		assertEquals(com.microproject.model.task.SubProj.LoadStatus.MISSING, findSubproject(reopened).getLoadStatus());
	}

	@Test
	void masterMpoRestoresAValidChildWhenAnotherEmbeddedChildIsTampered() throws Exception {
		Project validChild = projectForRoundTrip();
		File validChildFile = File.createTempFile("mpo-valid-child-", ".mpo");
		validChildFile.deleteOnExit();
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(validChildFile)) {
			new MpoFileImporter().saveProject(validChild, output);
		}
		Project invalidChild = projectForRoundTrip();
		File invalidChildFile = File.createTempFile("mpo-invalid-child-", ".mpo");
		invalidChildFile.deleteOnExit();
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(invalidChildFile)) {
			new MpoFileImporter().saveProject(invalidChild, output);
		}
		Project master = projectForRoundTrip();
		master.setMaster(true);
		addEmbeddedReference(master, validChild, validChildFile);
		addEmbeddedReference(master, invalidChild, invalidChildFile);
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(master, archive);
		Map<String, byte[]> entries = readEntries(archive.toByteArray());
		String invalidEntry = entries.keySet().stream()
				.filter(name -> name.startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX + "2-")).findFirst().orElseThrow();
		entries.put(invalidEntry, new byte[] { 1, 2, 3 });
		Project reopened = loadFromBytes(zip(entries).toByteArray());
		java.util.List<DefaultSubProj> references = new java.util.ArrayList<>();
		for (java.util.Iterator<?> tasks = reopened.getTaskOutlineIterator(); tasks.hasNext();) {
			Object task = tasks.next();
			if (task instanceof DefaultSubProj reference) references.add(reference);
		}
		assertEquals(2, references.size());
		org.junit.jupiter.api.Assertions.assertTrue(references.stream().anyMatch(reference -> reference.getLoadStatus() == com.microproject.model.task.SubProj.LoadStatus.INVALID));
		org.junit.jupiter.api.Assertions.assertTrue(references.stream().anyMatch(reference -> reference.getLoadStatus() == com.microproject.model.task.SubProj.LoadStatus.NOT_LOADED
				&& new File(reference.getSubprojectFile()).isFile()));
	}

	@Test
	void masterMpoMarksAWellChecksummedButMalformedChildInvalid() throws Exception {
		Project child = projectForRoundTrip();
		File childFile = File.createTempFile("mpo-malformed-child-", ".mpo");
		childFile.deleteOnExit();
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(childFile)) {
			new MpoFileImporter().saveProject(child, output);
		}
		Project master = projectForRoundTrip();
		master.setMaster(true);
		addEmbeddedReference(master, child, childFile);
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(master, archive);
		Map<String, byte[]> entries = readEntries(archive.toByteArray());
		String embeddedEntry = entries.keySet().stream()
				.filter(name -> name.startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX)).findFirst().orElseThrow();
		Map<String, byte[]> malformed = readEntries(entries.get(embeddedEntry));
		byte[] malformedXml = "<Project>".getBytes(StandardCharsets.UTF_8);
		malformed.put(MpoFileImporter.PROJECT_ENTRY, malformedXml);
		malformed.put(MpoFileImporter.MANIFEST_ENTRY,
				MpoManifest.manifestFor(malformedXml).getBytes(StandardCharsets.UTF_8));
		byte[] malformedArchive = zip(malformed).toByteArray();
		String outerManifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		outerManifest = outerManifest.replace(sha256(childFile), sha256(malformedArchive));
		entries.put(MpoFileImporter.MANIFEST_ENTRY, outerManifest.getBytes(StandardCharsets.UTF_8));
		entries.put(embeddedEntry, malformedArchive);

		Project reopened = loadFromBytes(zip(entries).toByteArray());
		assertEquals(com.microproject.model.task.SubProj.LoadStatus.INVALID, findSubproject(reopened).getLoadStatus());
	}

	@Test
	void masterMpoMarksAChildWithTamperedStandardMetadataInvalid() throws Exception {
		Project child = projectForRoundTrip();
		File childFile = File.createTempFile("mpo-child-metadata-", ".mpo");
		childFile.deleteOnExit();
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(childFile)) {
			new MpoFileImporter().saveProject(child, output);
		}
		Project master = projectForRoundTrip();
		master.setMaster(true);
		addEmbeddedReference(master, child, childFile);
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(master, archive);
		Map<String, byte[]> entries = readEntries(archive.toByteArray());
		String embeddedEntry = entries.keySet().stream()
				.filter(name -> name.startsWith(MpoFileImporter.EMBEDDED_PROJECT_PREFIX)).findFirst().orElseThrow();
		Map<String, byte[]> altered = readEntries(entries.get(embeddedEntry));
		altered.put("meta.xml", "<meta formatVersion=\"1.0\" tampered=\"true\"/>".getBytes(StandardCharsets.UTF_8));
		byte[] alteredArchive = zip(altered).toByteArray();
		String outerManifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8)
				.replace(sha256(childFile), sha256(alteredArchive));
		entries.put(MpoFileImporter.MANIFEST_ENTRY, outerManifest.getBytes(StandardCharsets.UTF_8));
		entries.put(embeddedEntry, alteredArchive);

		Project reopened = loadFromBytes(zip(entries).toByteArray());
		assertEquals(com.microproject.model.task.SubProj.LoadStatus.INVALID, findSubproject(reopened).getLoadStatus());
	}

	@Test
	void mpoEmbedsAndRestoresTheReferencedSharedResourcePoolFile() throws Exception {
		Project pool = projectForRoundTrip();
		File poolFile = File.createTempFile("mpo-resource-pool-", ".mpo");
		poolFile.deleteOnExit();
		pool.setFileName(poolFile.getAbsolutePath());
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(poolFile)) {
			new MpoFileImporter().saveProject(pool, output);
		}
		Project sharer = projectForRoundTrip();
		sharer.setSharedResourcePoolFile(poolFile.getAbsolutePath());
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(sharer, archive);

		Project reopened = loadFromBytes(archive.toByteArray());
		org.junit.jupiter.api.Assertions.assertTrue(new File(reopened.getSharedResourcePoolFile()).isFile());
		org.junit.jupiter.api.Assertions.assertArrayEquals(java.nio.file.Files.readAllBytes(poolFile.toPath()),
				java.nio.file.Files.readAllBytes(new File(reopened.getSharedResourcePoolFile()).toPath()));
	}

	@Test
	void sharedPoolSharerRoundTripPreservesResourceIdentityAndAssignmentUnits() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("shared-pool", undo);
		Resource resource = pool.createScriptedResource();
		resource.setResourceTypeKind(ResourceType.Kind.WORK);
		((com.microproject.model.resource.ResourceImpl) resource).setUniqueId(88001L);
		Project poolProject = Project.createProject(pool, undo);
		File poolFile = File.createTempFile("mpo-shared-pool-", ".mpo");
		poolFile.deleteOnExit();
		poolProject.setFileName(poolFile.getAbsolutePath());
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(poolFile)) {
			new MpoFileImporter().saveProject(poolProject, output);
		}
		Project first = sharedSharer(pool, poolFile, resource, "First sharer task");
		Project second = sharedSharer(pool, poolFile, resource, "Second sharer task");
		SharedResourcePoolService.getInstance().share(first, poolProject,
				SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		SharedResourcePoolService.getInstance().share(second, poolProject,
				SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
		File firstFile = File.createTempFile("mpo-shared-first-", ".mpo");
		File secondFile = File.createTempFile("mpo-shared-second-", ".mpo");
		firstFile.deleteOnExit();
		secondFile.deleteOnExit();
		first.setFileName(firstFile.getAbsolutePath());
		second.setFileName(secondFile.getAbsolutePath());
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(firstFile)) {
			new MpoFileImporter().saveProject(first, output);
		}
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(secondFile)) {
			new MpoFileImporter().saveProject(second, output);
		}
		Project reopenedPool = load(poolFile);
		reopenedPool.setFileName(poolFile.getAbsolutePath());
		Project reopenedFirst = load(firstFile);
		Project reopenedSecond = load(secondFile);
		Assignment firstAssignment = firstRealAssignment(reopenedFirst);
		Assignment secondAssignment = firstRealAssignment(reopenedSecond);
		assertEquals(88001L, firstAssignment.getResource().getUniqueId());
		assertEquals(firstAssignment.getResource().getUniqueId(), secondAssignment.getResource().getUniqueId());
		assertEquals(1D, firstAssignment.getUnits(), 0.0001D);
		assertEquals(1D, secondAssignment.getUnits(), 0.0001D);
		assertTrue(new File(reopenedFirst.getSharedResourcePoolFile()).isFile());
		assertTrue(new File(reopenedSecond.getSharedResourcePoolFile()).isFile());
		assertEquals(reopenedPool.getUniqueId(), reopenedFirst.getSharedResourcePoolProjectId());
		assertEquals(reopenedPool.getUniqueId(), reopenedSecond.getSharedResourcePoolProjectId());
		assertTrue(SharedResourcePoolService.getInstance().resolve(reopenedFirst,
				List.of(reopenedPool, reopenedSecond)));
		assertTrue(SharedResourcePoolService.getInstance().resolve(reopenedSecond,
				List.of(reopenedPool, reopenedFirst)));
		List<TeamPlannerService.Slot> slots = new TeamPlannerService().slots(reopenedPool);
		assertEquals(2, slots.size(), "restarted pool must aggregate both sharer assignments");
	}

	private static Project sharedSharer(ResourcePool pool, File poolFile, Resource resource, String taskName) {
		Project project = Project.createProject(pool, new DataFactoryUndoController());
		project.initialize(false, false);
		project.setSharedResourcePoolFile(poolFile.getAbsolutePath());
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(taskName);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, MpoFileImporterTest.class);
		return project;
	}

	private static byte[] saveProjectBytes(Project project) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, output);
		return output.toByteArray();
	}

	private static void assertMalformedBaselineMetadataPreservesTarget(Project target,
		tools.jackson.databind.ObjectMapper mapper, tools.jackson.databind.JsonNode malformed) throws Exception {
		java.util.Map<String, java.util.List<Long>> originalProfileIds = new java.util.LinkedHashMap<>();
		java.util.Map<String, com.microproject.model.calendar.WorkCalendar> originalFixedCostCalendars =
			new java.util.LinkedHashMap<>();
		for (tools.jackson.databind.JsonNode taskNode : malformed.path("tasks")) {
			long taskUid = taskNode.path("taskUid").longValue();
			int slot = taskNode.path("slot").asInt();
			Task task = target.findByUniqueId(taskUid);
			if (!(task instanceof NormalTask normalTask)
					|| !(normalTask.getSnapshot(Integer.valueOf(slot)) instanceof TaskSnapshot snapshot)) continue;
			originalProfileIds.put(taskUid + ":" + slot, snapshot.captureBaselineProfiles(normalTask, slot).stream()
				.map(profile -> Long.valueOf(profile.profileId())).toList());
			if (snapshot.getFixedCostCalendar() != null)
				originalFixedCostCalendars.put(taskUid + ":" + slot, snapshot.getFixedCostCalendar());
		}
		java.lang.reflect.Method restore = MpoBaselineProfilesJson.class.getDeclaredMethod("restoreBaselineProfiles",
			Project.class, byte[].class);
		restore.setAccessible(true);
		assertThrows(java.io.IOException.class, () -> {
			try {
				restore.invoke(null, target, mapper.writeValueAsBytes(malformed));
			} catch (java.lang.reflect.InvocationTargetException exception) {
				if (exception.getCause() instanceof java.io.IOException ioException) throw ioException;
				throw new RuntimeException(exception.getCause());
			}
		});
		for (tools.jackson.databind.JsonNode taskNode : malformed.path("tasks")) {
			long taskUid = taskNode.path("taskUid").longValue();
			int slot = taskNode.path("slot").asInt();
			String key = taskUid + ":" + slot;
			if (!originalProfileIds.containsKey(key)) continue;
			NormalTask task = (NormalTask) target.findByUniqueId(taskUid);
			TaskSnapshot snapshot = (TaskSnapshot) task.getSnapshot(Integer.valueOf(slot));
			assertEquals(originalProfileIds.get(key), snapshot.captureBaselineProfiles(task, slot).stream()
				.map(profile -> Long.valueOf(profile.profileId())).toList(),
				"Malformed MPO sidecar data must not partially replace target baseline profiles");
			if (originalFixedCostCalendars.containsKey(key))
				assertSame(originalFixedCostCalendars.get(key), snapshot.getFixedCostCalendar(),
					"Malformed MPO sidecar data must not replace a saved baseline fixed-cost calendar");
		}
	}

	private static Assignment firstRealAssignment(Project project) {
		for (java.util.Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Object value = iterator.next();
			if (value instanceof NormalTask task)
				for (Object candidate : task.getAssignments()) {
					Assignment assignment = (Assignment) candidate;
					if (!assignment.isDefault()) return assignment;
				}
		}
		throw new AssertionError("No real assignment was restored");
	}

	@Test
	void portableMasterPreservesChildCrossProjectAndSharedPoolReferencesAfterReopen() throws Exception {
		Project target = projectForRoundTrip();
		target.setUniqueId(9102L);
		File targetFile = File.createTempFile("mpo-portable-target-", ".mpo");
		targetFile.deleteOnExit();
		target.setFileName(targetFile.getAbsolutePath());
		NormalTask targetTask = (NormalTask) target.createLocalTaskNode(null).getImpl();
		targetTask.setName("External dependency endpoint");
		targetTask.setExternalProjectFile(targetFile.getAbsolutePath());
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(targetFile)) {
			new MpoFileImporter().saveProject(target, output);
		}

		Project source = projectForRoundTrip();
		source.setUniqueId(9101L);
		NormalTask sourceTask = (NormalTask) source.createLocalTaskNode(null).getImpl();
		sourceTask.setName("Local cross-project successor");
		DependencyService.getInstance().newDependency(targetTask, sourceTask,
				com.microproject.model.dependency.DependencyType.Kind.FS.code(), 0L, this);
		source.setSharedResourcePoolFile(targetFile.getAbsolutePath());
		File sourceFile = File.createTempFile("mpo-portable-source-", ".mpo");
		sourceFile.deleteOnExit();
		try (java.io.FileOutputStream output = new java.io.FileOutputStream(sourceFile)) {
			new MpoFileImporter().saveProject(source, output);
		}

		Project master = projectForRoundTrip();
		master.setUniqueId(9100L);
		master.setMaster(true);
		addEmbeddedReference(master, source, sourceFile);
		addEmbeddedReference(master, target, targetFile);
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(master, archive);
		Project reopened = loadFromBytes(archive.toByteArray());
		DefaultSubProj extractedSource = findSubprojectForId(reopened, source.getUniqueId());
		DefaultSubProj extractedTarget = findSubprojectForId(reopened, target.getUniqueId());
		Project reopenedSource;
		try (java.io.FileInputStream input = new java.io.FileInputStream(extractedSource.getSubprojectFile())) {
			reopenedSource = load(new MpoFileImporter(), input);
		}
		NormalTask restoredTask = null;
		for (java.util.Iterator<?> tasks = reopenedSource.getTaskOutlineIterator(); tasks.hasNext();) {
			Object value = tasks.next();
			if (value instanceof NormalTask task && "Local cross-project successor".equals(task.getName())) {
				restoredTask = task;
				break;
			}
		}
		org.junit.jupiter.api.Assertions.assertNotNull(restoredTask);
		org.junit.jupiter.api.Assertions.assertEquals(1, restoredTask.getPredecessorList().size());
		Task restoredExternal = (Task) ((com.microproject.model.dependency.Dependency)
				restoredTask.getPredecessorList().iterator().next()).getPredecessor();
		org.junit.jupiter.api.Assertions.assertNotNull(restoredExternal.getExternalProjectFile(),
				() -> "restored external task=" + restoredExternal.getName() + ", external="
						+ restoredExternal.isExternal() + ", projectId=" + restoredExternal.getProjectId());
		File restoredExternalProject = new File(restoredExternal.getExternalProjectFile());
		org.junit.jupiter.api.Assertions.assertTrue(restoredExternalProject.isFile());
		org.junit.jupiter.api.Assertions.assertArrayEquals(java.nio.file.Files.readAllBytes(targetFile.toPath()),
				java.nio.file.Files.readAllBytes(restoredExternalProject.toPath()));
		File restoredPool = new File(reopenedSource.getSharedResourcePoolFile());
		org.junit.jupiter.api.Assertions.assertTrue(restoredPool.isFile());
		org.junit.jupiter.api.Assertions.assertArrayEquals(java.nio.file.Files.readAllBytes(targetFile.toPath()),
				java.nio.file.Files.readAllBytes(restoredPool.toPath()));
	}
	@Test
	void manifestValidatesTheExactProjectPayload() {
		byte[] projectXml = "<Project/>".getBytes(StandardCharsets.UTF_8);
		assertDoesNotThrow(() -> MpoManifest.validateManifest(MpoManifest.manifestFor(projectXml), projectXml));
	}

	@Test
	void manifestRejectsChangedProjectPayload() {
		byte[] projectXml = "<Project/>".getBytes(StandardCharsets.UTF_8);
		byte[] changedXml = "<Project><Name>changed</Name></Project>".getBytes(StandardCharsets.UTF_8);
		assertThrows(IOException.class, () -> MpoManifest.validateManifest(MpoManifest.manifestFor(projectXml), changedXml));
	}

	@Test
	void mpoRejectsTamperedStandardArchiveEntry() throws Exception {
		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(projectForRoundTrip(), generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		entries.put("meta.xml", "<meta formatVersion=\"1.0\" tampered=\"true\"/>".getBytes(StandardCharsets.UTF_8));
		assertThrows(IOException.class, () -> readFromBytes(zip(entries).toByteArray()));
	}

	@Test
	void manifestRejectsUnsupportedVersion() {
		byte[] projectXml = "<Project/>".getBytes(StandardCharsets.UTF_8);
		String unsupported = MpoManifest.manifestFor(projectXml).replace("formatVersion=\"2.0\"", "formatVersion=\"3.0\"");
		assertThrows(IOException.class, () -> MpoManifest.validateManifest(unsupported, projectXml));
	}

	@Test
	void manifestReportsAnUnsupportedMajorVersionExplicitly() {
		byte[] projectXml = "<Project/>".getBytes(StandardCharsets.UTF_8);
		String newerMajor = MpoManifest.manifestFor(projectXml).replace("formatVersion=\"2.0\"", "formatVersion=\"3.0\"");
		IOException failure = assertThrows(IOException.class, () -> MpoManifest.validateManifest(newerMajor, projectXml));
		org.junit.jupiter.api.Assertions.assertTrue(failure.getMessage().contains("Unsupported MPOF format version 3.0"), failure.getMessage());
	}

	@Test
	void manifestRejectsMissingOrMalformedFormatVersion() {
		byte[] projectXml = "<Project/>".getBytes(StandardCharsets.UTF_8);
		String missing = MpoManifest.manifestFor(projectXml).replace(" formatVersion=\"2.0\"", "");
		assertThrows(IOException.class, () -> MpoManifest.validateManifest(missing, projectXml));
		String malformed = MpoManifest.manifestFor(projectXml).replace("formatVersion=\"2.0\"", "formatVersion=\"1\"");
		assertThrows(IOException.class, () -> MpoManifest.validateManifest(malformed, projectXml));
	}

	/** Issue #356: an mpo written by a different minor revision of the same major still opens,
	 * and saving rewrites its manifest to the current format version. */
	@Test
	void mpoOpensAnOtherMinorRevisionAndRewritesItToTheCurrentVersionOnSave() throws Exception {
		Project project = projectForRoundTrip();
		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		org.junit.jupiter.api.Assertions.assertTrue(manifest.contains("formatVersion=\"2.0\""), manifest);
		entries.put(MpoFileImporter.MANIFEST_ENTRY, manifest.replace("formatVersion=\"2.0\"", "formatVersion=\"2.7\"").getBytes(StandardCharsets.UTF_8));

		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project reopened = load(reader, new ByteArrayInputStream(zip(entries).toByteArray()));
		org.junit.jupiter.api.Assertions.assertNotNull(reopened);

		ByteArrayOutputStream resaved = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(reopened, resaved);
		String upgraded = new String(readEntries(resaved.toByteArray()).get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		org.junit.jupiter.api.Assertions.assertTrue(upgraded.contains("formatVersion=\"2.0\""), upgraded);
		org.junit.jupiter.api.Assertions.assertFalse(upgraded.contains("formatVersion=\"2.7\""), upgraded);
	}

	@Test
	void mpoOpensAnOtherMinorMetaRevisionButRejectsAnotherMajor() throws Exception {
		Project project = projectForRoundTrip();
		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		String meta = new String(entries.get("meta.xml"), StandardCharsets.UTF_8);
		byte[] minorMeta = meta.replace("formatVersion=\"2.0\"", "formatVersion=\"2.4\"").getBytes(StandardCharsets.UTF_8);
		entries.put("meta.xml", minorMeta);
		updateManifestChecksum(entries, "meta.xml", minorMeta);
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		org.junit.jupiter.api.Assertions.assertNotNull(load(reader, new ByteArrayInputStream(zip(entries).toByteArray())));

		byte[] majorMeta = meta.replace("formatVersion=\"2.0\"", "formatVersion=\"9.0\"").getBytes(StandardCharsets.UTF_8);
		entries.put("meta.xml", majorMeta);
		updateManifestChecksum(entries, "meta.xml", majorMeta);
		MpoFileImporter rejecting = new MpoFileImporter();
		rejecting.setProjectFactory(ProjectFactory.getInstance());
		assertThrows(IOException.class, () -> rejecting.loadProject(new ByteArrayInputStream(zip(entries).toByteArray())));
	}

	@Test
	void legacyMicroprojectMpoMigratesMillisecondLevelingDelayBeforeScheduling() throws Exception {
		Project project = projectForRoundTrip();
		long delay = 3L * 60L * 60L * 1000L;
		((NormalTask) firstTask(project)).setLevelingDelay(delay);
		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		String currentXml = new String(entries.get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		org.junit.jupiter.api.Assertions.assertTrue(currentXml.contains("<LevelingDelay>"), currentXml);
		String legacyXml = currentXml.replaceFirst("<LevelingDelay>\\d+</LevelingDelay>", "<LevelingDelay>10800000</LevelingDelay>");
		entries.put(MpoFileImporter.PROJECT_ENTRY, legacyXml.getBytes(StandardCharsets.UTF_8));
		entries.put(MpoFileImporter.MANIFEST_ENTRY, MpoManifest.manifestFor(entries.get(MpoFileImporter.PROJECT_ENTRY)).replace("formatVersion=\"2.0\"", "formatVersion=\"1.0\"").getBytes(StandardCharsets.UTF_8));
		String legacyMeta = new String(entries.get(MpoFileImporter.META_ENTRY), StandardCharsets.UTF_8)
				.replace(" levelingDelayUnit=\"minutes\"", "");
		entries.put(MpoFileImporter.META_ENTRY, legacyMeta.getBytes(StandardCharsets.UTF_8));

		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project loaded = load(reader, new ByteArrayInputStream(zip(entries).toByteArray()));
		org.junit.jupiter.api.Assertions.assertEquals(delay, firstTask(loaded).getLevelingDelay());

		ByteArrayOutputStream resaved = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(loaded, resaved);
		String migratedMeta = new String(readEntries(resaved.toByteArray()).get(MpoFileImporter.META_ENTRY), StandardCharsets.UTF_8);
		org.junit.jupiter.api.Assertions.assertTrue(migratedMeta.contains("levelingDelayUnit=\"minutes\""), migratedMeta);
	}

	@Test
	void legacyMicroprojectMpoMigratesAssignmentLevelingDelay() throws Exception {
		Project project = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(project);
		Resource resource = project.getResourcePool().newResourceInstance();
		resource.setName("Legacy assignment resource");
		com.microproject.model.assignment.Assignment assignment =
			AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, null, false);
		long delay = 2L * 60L * 60L * 1000L;
		assignment.setLevelingDelay(delay);

		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		String currentXml = new String(entries.get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		org.junit.jupiter.api.Assertions.assertTrue(currentXml.contains("<LevelingDelay>1200</LevelingDelay>"), currentXml);
		String legacyXml = currentXml.replace("<LevelingDelay>1200</LevelingDelay>", "<LevelingDelay>7200000</LevelingDelay>");
		entries.put(MpoFileImporter.PROJECT_ENTRY, legacyXml.getBytes(StandardCharsets.UTF_8));
		entries.put(MpoFileImporter.MANIFEST_ENTRY, MpoManifest.manifestFor(entries.get(MpoFileImporter.PROJECT_ENTRY)).replace("formatVersion=\"2.0\"", "formatVersion=\"1.0\"").getBytes(StandardCharsets.UTF_8));
		String legacyMeta = new String(entries.get(MpoFileImporter.META_ENTRY), StandardCharsets.UTF_8)
			.replace(" levelingDelayUnit=\"minutes\"", "");
		entries.put(MpoFileImporter.META_ENTRY, legacyMeta.getBytes(StandardCharsets.UTF_8));

		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project loaded = load(reader, new ByteArrayInputStream(zip(entries).toByteArray()));
		NormalTask loadedTask = (NormalTask) firstTask(loaded);
		com.microproject.model.assignment.Assignment loadedAssignment =
			(com.microproject.model.assignment.Assignment) loadedTask.getAssignments().iterator().next();
		org.junit.jupiter.api.Assertions.assertEquals("Legacy assignment resource", loadedAssignment.getResource().getName());
		org.junit.jupiter.api.Assertions.assertEquals(delay, loadedAssignment.getLevelingDelay());
	}

	@Test
	void manifestRejectsDuplicateRequiredFields() {
		byte[] projectXml = "<Project/>".getBytes(StandardCharsets.UTF_8);
		String duplicate = MpoManifest.manifestFor(projectXml).replace("format=\"mpof\"", "format=\"mpof\" format=\"mpof\"");
		assertThrows(IOException.class, () -> MpoManifest.validateManifest(duplicate, projectXml));
	}

	@Test
	void mpoRejectsMalformedOperationLogsBeforeLoadingTheSnapshot() throws Exception {
		Project project = projectForRoundTrip();
		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		entries.put("operations/log.jsonl", "{\"type\":\"header\",\"schemaVersion\":1,\"documentId\":\"not-a-uuid\"}\n".getBytes(StandardCharsets.UTF_8));
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		assertThrows(IOException.class, () -> reader.loadProject(new ByteArrayInputStream(zip(entries).toByteArray())));
	}

	@Test
	void mpoDoesNotReplayTaskUpdatesOverItsMaterializedSnapshot() throws Exception {
		Project project = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(project);
		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		OperationLog.Operation update = new OperationLog.Operation("00000000-0000-0000-0000-000000000011", "00000000-0000-0000-0000-000000000012", 1, java.util.Set.of(), "task.update", "00000000-0000-0000-0000-000000000013", Map.of("legacyUniqueId", Long.valueOf(task.getUniqueId()), "name", "Merged task"));
		byte[] operations = new OperationLog().writeJsonl(manifestDocumentId(entries), java.util.List.of(update));
		entries.put("operations/log.jsonl", operations);
		updateManifestChecksum(entries, "operations/log.jsonl", operations);
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project loaded = load(reader, new ByteArrayInputStream(zip(entries).toByteArray()));
		org.junit.jupiter.api.Assertions.assertEquals(task.getName(), firstTask(loaded).getName());
		ByteArrayOutputStream resaved = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(loaded, resaved);
		java.util.List<OperationLog.Operation> retained = new OperationLog().readJsonl(
				readEntries(resaved.toByteArray()).get("operations/log.jsonl")).operations();
		org.junit.jupiter.api.Assertions.assertEquals(1, retained.size());
		org.junit.jupiter.api.Assertions.assertEquals("task.update", retained.get(0).kind());
	}

	@Test
	void mpoDoesNotReplayTaskCreatesOverItsMaterializedSnapshot() throws Exception {
		Project project = projectForRoundTrip();
		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		OperationLog.Operation create = new OperationLog.Operation("00000000-0000-0000-0000-000000000021", "00000000-0000-0000-0000-000000000022", 1, java.util.Set.of(), "task.create", "00000000-0000-0000-0000-000000000023", Map.of("legacyUniqueId", Long.valueOf(9001L), "name", "Created task"));
		byte[] operations = new OperationLog().writeJsonl(manifestDocumentId(entries), java.util.List.of(create, create));
		entries.put("operations/log.jsonl", operations);
		updateManifestChecksum(entries, "operations/log.jsonl", operations);
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project loaded = load(reader, new ByteArrayInputStream(zip(entries).toByteArray()));
		org.junit.jupiter.api.Assertions.assertNull(loaded.findByUniqueId(9001L));
		org.junit.jupiter.api.Assertions.assertEquals(taskCount(project), taskCount(loaded));
	}

	@Test
	void mpoDoesNotReplayTaskDeletesOverItsMaterializedSnapshot() throws Exception {
		Project project = projectForRoundTrip();
		long taskId = firstTask(project).getUniqueId();
		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		OperationLog.Operation delete = new OperationLog.Operation("00000000-0000-0000-0000-000000000031", "00000000-0000-0000-0000-000000000032", 1, java.util.Set.of(), "task.delete", "00000000-0000-0000-0000-000000000033", Map.of("legacyUniqueId", Long.valueOf(taskId)));
		byte[] operations = new OperationLog().writeJsonl(manifestDocumentId(entries), java.util.List.of(delete, delete));
		entries.put("operations/log.jsonl", operations);
		updateManifestChecksum(entries, "operations/log.jsonl", operations);
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project loaded = load(reader, new ByteArrayInputStream(zip(entries).toByteArray()));
		org.junit.jupiter.api.Assertions.assertEquals(taskCount(project), taskCount(loaded));
	}

	@Test
	void mpoSaveAppendsTaskUpdatesAfterTheInitialSnapshot() throws Exception {
		Project project = projectForRoundTrip();
		MpoFileImporter writer = new MpoFileImporter();
		ByteArrayOutputStream first = new ByteArrayOutputStream(); writer.saveProject(project, first);
		((NormalTask) firstTask(project)).setName("Edited after save");
		ByteArrayOutputStream second = new ByteArrayOutputStream(); writer.saveProject(project, second);
		byte[] operations = readEntries(second.toByteArray()).get("operations/log.jsonl");
		org.junit.jupiter.api.Assertions.assertEquals(1, new OperationLog().readJsonl(operations).operations().size());
	}

	@Test
	void mpoSaveAppendsTaskCreatesAfterTheInitialSnapshot() throws Exception {
		Project project = projectForRoundTrip();
		MpoFileImporter writer = new MpoFileImporter();
		ByteArrayOutputStream first = new ByteArrayOutputStream(); writer.saveProject(project, first);
		((NormalTask) project.createLocalTaskNode(null).getImpl()).setName("Added after save");
		ByteArrayOutputStream second = new ByteArrayOutputStream(); writer.saveProject(project, second);
		byte[] operations = readEntries(second.toByteArray()).get("operations/log.jsonl");
		org.junit.jupiter.api.Assertions.assertEquals("task.create", new OperationLog().readJsonl(operations).operations().get(0).kind());
	}

	@Test
	void mpoDoesNotReplayTaskMovesOverItsMaterializedSnapshot() throws Exception {
		Project project = projectForRoundTrip();
		NormalTask child = (NormalTask) firstTask(project);
		NormalTask parent = (NormalTask) project.createLocalTaskNode(null).getImpl(); parent.setName("Parent");
		assignPositiveUniqueIds(project);
		ByteArrayOutputStream generated = new ByteArrayOutputStream(); new MpoFileImporter().saveProject(project, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		OperationLog.Operation move = new OperationLog.Operation("00000000-0000-0000-0000-000000000041", "00000000-0000-0000-0000-000000000042", 1, java.util.Set.of(), "task.move", "00000000-0000-0000-0000-000000000043", Map.of("legacyUniqueId", Long.valueOf(child.getUniqueId()), "parentLegacyUniqueId", Long.valueOf(parent.getUniqueId())));
		byte[] operations = new OperationLog().writeJsonl(manifestDocumentId(entries), java.util.List.of(move));
		entries.put("operations/log.jsonl", operations);
		updateManifestChecksum(entries, "operations/log.jsonl", operations);
		MpoFileImporter reader = new MpoFileImporter(); reader.setProjectFactory(ProjectFactory.getInstance());
		Project loaded = load(reader, new ByteArrayInputStream(zip(entries).toByteArray()));
		org.junit.jupiter.api.Assertions.assertNotSame(loaded.findByUniqueId(parent.getUniqueId()),
				loaded.findByUniqueId(child.getUniqueId()).getWbsParentTask());
	}

	@Test
	void mpoSaveAppendsTaskMovesAfterTheInitialSnapshot() throws Exception {
		Project project = projectForRoundTrip();
		NormalTask child = (NormalTask) firstTask(project);
		NormalTask parent = (NormalTask) project.createLocalTaskNode(null).getImpl(); parent.setName("Parent");
		assignPositiveUniqueIds(project);
		MpoFileImporter writer = new MpoFileImporter();
		ByteArrayOutputStream first = new ByteArrayOutputStream(); writer.saveProject(project, first);
		project.setLocalParent(child, parent);
		ByteArrayOutputStream second = new ByteArrayOutputStream(); writer.saveProject(project, second);
		java.util.List<OperationLog.Operation> operations = new OperationLog().readJsonl(readEntries(second.toByteArray()).get("operations/log.jsonl")).operations();
		org.junit.jupiter.api.Assertions.assertEquals("task.move", operations.get(0).kind());
		org.junit.jupiter.api.Assertions.assertEquals(parent.getUniqueId(), ((Number) operations.get(0).payload().get("parentLegacyUniqueId")).longValue());
	}

	@Test
	void mpoSavesAndReplaysDependencyOperations() throws Exception {
		Project project = projectForRoundTrip();
		NormalTask predecessor = (NormalTask) firstTask(project);
		NormalTask successor = (NormalTask) project.createLocalTaskNode(null).getImpl(); successor.setName("Successor");
		MpoFileImporter writer = new MpoFileImporter();
		ByteArrayOutputStream first = new ByteArrayOutputStream(); writer.saveProject(project, first);
		Dependency dependency = DependencyService.getInstance().newDependency(predecessor, successor,
			DependencyType.FS, 0L, null);
		assertEquals(DependencyType.FS, dependency.getDependencyType());
		assertEquals(0L, dependency.getLag());
		ByteArrayOutputStream fsZeroLag = new ByteArrayOutputStream(); writer.saveProject(project, fsZeroLag);
		MpoFileImporter fsReader = new MpoFileImporter(); fsReader.setProjectFactory(ProjectFactory.getInstance());
		Project fsLoaded = load(fsReader, new ByteArrayInputStream(fsZeroLag.toByteArray()));
		Task fsPredecessor = findByName(fsLoaded, predecessor.getName());
		Task fsSuccessor = findByName(fsLoaded, successor.getName());
		Dependency fsDependency = (Dependency) fsPredecessor.getSuccessorList().iterator().next();
		assertEquals(fsSuccessor, fsDependency.getSuccessor());
		assertEquals(DependencyType.FS, fsDependency.getDependencyType());
		assertEquals(0L, fsDependency.getLag());
		long workingLag = 8L * 60L * 60L * 1000L;
		DependencyService.getInstance().setFields(dependency, workingLag, DependencyType.Kind.SS, new Object());
		project.getUndoController().undo();
		assertEquals(DependencyType.FS, dependency.getDependencyType());
		assertEquals(0L, dependency.getLag());
		project.getUndoController().redo();
		assertEquals(DependencyType.SS, dependency.getDependencyType());
		assertEquals(workingLag, dependency.getLag());
		project.recalculate();
		long savedSuccessorStart = successor.getStart();
		long savedSuccessorFinish = successor.getEnd();
		ByteArrayOutputStream second = new ByteArrayOutputStream(); writer.saveProject(project, second);
		java.util.List<OperationLog.Operation> operations = new OperationLog().readJsonl(readEntries(second.toByteArray()).get("operations/log.jsonl")).operations();
		org.junit.jupiter.api.Assertions.assertEquals("dependency.add", operations.get(0).kind());
		MpoFileImporter reader = new MpoFileImporter(); reader.setProjectFactory(ProjectFactory.getInstance());
		Project loaded = load(reader, new ByteArrayInputStream(second.toByteArray()));
		Task loadedPredecessor = findByName(loaded, predecessor.getName());
		Task loadedSuccessor = findByName(loaded, successor.getName());
		Dependency loadedDependency = null;
		for (java.util.Iterator<?> links = loadedPredecessor.getSuccessorList().iterator(); links.hasNext();) {
			Dependency candidate = (Dependency) links.next();
			if (candidate.getSuccessor() == loadedSuccessor) loadedDependency = candidate;
		}
		org.junit.jupiter.api.Assertions.assertNotNull(loadedDependency);
		assertEquals(loadedSuccessor, loadedDependency.getSuccessor());
		assertEquals(loadedPredecessor, loadedDependency.getPredecessor());
		org.junit.jupiter.api.Assertions.assertTrue(loadedSuccessor.getPredecessorList().contains(loadedDependency));
		assertEquals(DependencyType.SS, loadedDependency.getDependencyType());
		assertEquals(workingLag, loadedDependency.getLag());
		loaded.recalculate();
		assertEquals(savedSuccessorStart, loadedSuccessor.getStart());
		assertEquals(savedSuccessorFinish, loadedSuccessor.getEnd());
		Dependency loadedLink = loadedDependency;
		DependencyService.getInstance().remove(loadedLink, this, true);
		org.junit.jupiter.api.Assertions.assertFalse(loadedPredecessor.getSuccessorList().contains(loadedLink));
		org.junit.jupiter.api.Assertions.assertFalse(loadedSuccessor.getPredecessorList().contains(loadedLink));
		loaded.getUndoController().undo();
		org.junit.jupiter.api.Assertions.assertTrue(loadedPredecessor.getSuccessorList().contains(loadedLink));
		org.junit.jupiter.api.Assertions.assertTrue(loadedSuccessor.getPredecessorList().contains(loadedLink));
		loaded.getUndoController().redo();
		org.junit.jupiter.api.Assertions.assertFalse(loadedPredecessor.getSuccessorList().contains(loadedLink));
		org.junit.jupiter.api.Assertions.assertFalse(loadedSuccessor.getPredecessorList().contains(loadedLink));
		loaded.recalculate();
		long deletedSuccessorStart = loadedSuccessor.getStart();
		long deletedSuccessorFinish = loadedSuccessor.getEnd();
		ByteArrayOutputStream deleted = new ByteArrayOutputStream(); reader.saveProject(loaded, deleted);
		java.util.List<OperationLog.Operation> deletedOperations = new OperationLog().readJsonl(readEntries(deleted.toByteArray()).get("operations/log.jsonl")).operations();
		org.junit.jupiter.api.Assertions.assertTrue(deletedOperations.stream().anyMatch(operation -> operation.kind().equals("dependency.delete")));
		MpoFileImporter deletedReader = new MpoFileImporter(); deletedReader.setProjectFactory(ProjectFactory.getInstance());
		Project deletedLoaded = load(deletedReader, new ByteArrayInputStream(deleted.toByteArray()));
		Task deletedPredecessor = findByName(deletedLoaded, predecessor.getName());
		Task deletedSuccessor = findByName(deletedLoaded, successor.getName());
		org.junit.jupiter.api.Assertions.assertTrue(deletedPredecessor.getSuccessorList().isEmpty());
		org.junit.jupiter.api.Assertions.assertTrue(deletedSuccessor.getPredecessorList().isEmpty());
		deletedLoaded.recalculate();
		assertEquals(deletedSuccessorStart, deletedSuccessor.getStart());
		assertEquals(deletedSuccessorFinish, deletedSuccessor.getEnd());
	}

	@Test
	void mpoSavesAndReplaysAssignmentOperations() throws Exception {
		Project project = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(project);
		Resource resource = project.getResourcePool().newResourceInstance(); resource.setName("Engineer");
		assignPositiveUniqueIds(project);
		MpoFileImporter writer = new MpoFileImporter();
		ByteArrayOutputStream first = new ByteArrayOutputStream(); writer.saveProject(project, first);
		AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, null, false);
		ByteArrayOutputStream second = new ByteArrayOutputStream(); writer.saveProject(project, second);
		java.util.List<OperationLog.Operation> operations = new OperationLog().readJsonl(readEntries(second.toByteArray()).get("operations/log.jsonl")).operations();
		org.junit.jupiter.api.Assertions.assertEquals("assignment.add", operations.get(0).kind());
		MpoFileImporter reader = new MpoFileImporter(); reader.setProjectFactory(ProjectFactory.getInstance());
		Project loaded = load(reader, new ByteArrayInputStream(second.toByteArray()));
		org.junit.jupiter.api.Assertions.assertTrue(((NormalTask) loaded.findByUniqueId(task.getUniqueId())).getAssignments().iterator().hasNext());
	}

	@Test
	void mpoSequentialSharedFolderSavesMergeIndependentTaskEdits() throws Exception {
		Project initial = projectForRoundTrip();
		NormalTask second = (NormalTask) initial.createLocalTaskNode(null).getImpl(); second.setName("Second");
		assignPositiveUniqueIds(initial);
		File shared = File.createTempFile("mpo-shared", ".mpo"); shared.deleteOnExit();
		MpoFileImporter initialWriter = new MpoFileImporter(); initialWriter.setFileName(shared.getAbsolutePath()); initialWriter.setProject(initial); initialWriter.exportFile();
		org.junit.jupiter.api.Assertions.assertFalse(new File(shared.getAbsolutePath() + ".lock").exists(), "a finished save leaves no transaction lock");
		Project firstEditor = load(shared); Project secondEditor = load(shared);
		firstTask(firstEditor).setName("First editor");
		secondEditor.findByUniqueId(second.getUniqueId()).setName("Second editor");
		MpoFileImporter firstWriter = new MpoFileImporter(); firstWriter.setFileName(shared.getAbsolutePath()); firstWriter.setProject(firstEditor); firstWriter.exportFile();
		MpoFileImporter secondWriter = new MpoFileImporter(); secondWriter.setFileName(shared.getAbsolutePath()); secondWriter.setProject(secondEditor); secondWriter.exportFile();
		Project merged = load(shared);
		org.junit.jupiter.api.Assertions.assertEquals("First editor", firstTask(merged).getName());
		org.junit.jupiter.api.Assertions.assertEquals("Second editor", merged.findByUniqueId(second.getUniqueId()).getName());
	}

	@Test
	void mpoSaveAfterHierarchyChangeAcceptsAnEquivalentArchiveOperationWithDifferentNumberTypes() throws Exception {
		Project initial = projectForRoundTrip();
		File shared = File.createTempFile("mpo-number-normalization", ".mpo");
		shared.deleteOnExit();
		MpoFileImporter initialWriter = new MpoFileImporter();
		initialWriter.setFileName(shared.getAbsolutePath());
		initialWriter.setProject(initial);
		initialWriter.exportFile();

		Map<String, byte[]> entries = readEntries(java.nio.file.Files.readAllBytes(shared.toPath()));
		OperationLog.Operation archiveOperation = new OperationLog.Operation(
				"00000000-0000-0000-0000-000000000081", "00000000-0000-0000-0000-000000000082", 1,
				java.util.Set.of(), "assignment.delete", "00000000-0000-0000-0000-000000000083",
				Map.of("taskLegacyUniqueId", Integer.valueOf(1), "resourceUniqueId", Integer.valueOf(1)));
		byte[] archiveLog = new OperationLog().writeJsonl(manifestDocumentId(entries), java.util.List.of(archiveOperation));
		entries.put(MpoFileImporter.OPERATIONS_ENTRY, archiveLog);
		updateManifestChecksum(entries, MpoFileImporter.OPERATIONS_ENTRY, archiveLog);
		java.nio.file.Files.write(shared.toPath(), zip(entries).toByteArray());

		Project editor = load(shared);
		NormalTask child = (NormalTask) firstTask(editor);
		NormalTask parent = (NormalTask) editor.createLocalTaskNode(null).getImpl();
		parent.setName("New parent");
		parent.setUniqueId(-91001L);
		editor.setLocalParent(child, parent);
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(shared.getAbsolutePath());
		writer.setProject(editor);

		assertDoesNotThrow(writer::exportFile);
		Project reloaded = load(shared);
		Task reloadedChild = reloaded.findByUniqueId(child.getUniqueId());
		assertNotNull(reloadedChild, "persisted child UID must survive a hierarchy change");
		assertEquals("New parent", reloadedChild.getWbsParentTask().getName());
	}

	@Test
	void mpoConcurrentSharedFolderSavesSerializeAndMergeBothEditors() throws Exception {
		Project initial = projectForRoundTrip();
		NormalTask second = (NormalTask) initial.createLocalTaskNode(null).getImpl(); second.setName("Second");
		assignPositiveUniqueIds(initial);
		File shared = File.createTempFile("mpo-concurrent", ".mpo"); shared.deleteOnExit();
		MpoFileImporter initialWriter = new MpoFileImporter(); initialWriter.setFileName(shared.getAbsolutePath()); initialWriter.setProject(initial); initialWriter.exportFile();
		Project firstEditor = load(shared); Project secondEditor = load(shared);
		firstTask(firstEditor).setName("Concurrent first");
		secondEditor.findByUniqueId(second.getUniqueId()).setName("Concurrent second");
		java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newFixedThreadPool(2);
		try {
			java.util.concurrent.Future<?> first = executor.submit(() -> saveAfter(start, shared, firstEditor));
			java.util.concurrent.Future<?> secondSave = executor.submit(() -> saveAfter(start, shared, secondEditor));
			start.countDown();
			first.get(); secondSave.get();
		} finally {
			executor.shutdownNow();
		}
		Project merged = load(shared);
		org.junit.jupiter.api.Assertions.assertEquals("Concurrent first", firstTask(merged).getName());
		org.junit.jupiter.api.Assertions.assertEquals("Concurrent second", merged.findByUniqueId(second.getUniqueId()).getName());
	}

	@Test
	void mpoSameFieldConflictKeepsSharedFileAndWritesReloadableRecoveryCopy() throws Exception {
		Project initial = projectForRoundTrip();
		assignPositiveUniqueIds(initial);
		File shared = File.createTempFile("mpo-conflict-recovery", ".mpo");
		shared.deleteOnExit();
		new File(shared.getAbsolutePath() + ".lock").deleteOnExit();
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();

		Project firstEditor = load(shared);
		Project secondEditor = load(shared);
		firstTask(firstEditor).setName("First committed value");
		firstTask(secondEditor).setName("Second recoverable value");
		MpoFileImporter firstWriter = new MpoFileImporter();
		firstWriter.setFileName(shared.getAbsolutePath());
		firstWriter.setProject(firstEditor);
		firstWriter.exportFile();
		byte[] committedArchive = Files.readAllBytes(shared.toPath());

		MpoFileImporter secondWriter = new MpoFileImporter();
		secondWriter.setFileName(shared.getAbsolutePath());
		secondWriter.setProject(secondEditor);
		MpoConflictRecoveryException conflict = assertThrows(MpoConflictRecoveryException.class, secondWriter::exportFile);
		Path recoveryCopy = conflict.recoveryCopy();
		Path repeatedRecoveryCopy = null;
		try {
			assertEquals(1, conflict.conflicts().size());
			assertTrue(conflict.getMessage().contains(recoveryCopy.toString()));
			org.junit.jupiter.api.Assertions.assertArrayEquals(committedArchive, Files.readAllBytes(shared.toPath()),
				"the shared archive must remain unchanged when same-field edits conflict");
			assertEquals("Second recoverable value", firstTask(secondEditor).getName(),
				"the losing editor's in-memory value must remain available");
			assertTrue(Files.isRegularFile(recoveryCopy));
			Project recovered = load(recoveryCopy.toFile());
			assertEquals("Second recoverable value", firstTask(recovered).getName());
			OperationLog.DocumentLog recoveryLog = new OperationLog().readJsonl(
				readEntries(Files.readAllBytes(recoveryCopy)).get(MpoFileImporter.OPERATIONS_ENTRY));
			assertEquals(2, recoveryLog.operations().size(), "the recovery journal must retain both concurrent operations");
			assertEquals(1, new OperationLog().merge(recoveryLog.operations()).conflicts().size());
			assertEquals(1, recoveryLog.appliedOperationIds().size(),
				"the recovery snapshot may advertise only the losing editor's materialized branch");
			MpoConflictRecoveryException retryConflict = assertThrows(MpoConflictRecoveryException.class, secondWriter::exportFile);
			repeatedRecoveryCopy = retryConflict.recoveryCopy();
			OperationLog.DocumentLog retryLog = new OperationLog().readJsonl(
				readEntries(Files.readAllBytes(repeatedRecoveryCopy)).get(MpoFileImporter.OPERATIONS_ENTRY));
			assertEquals(recoveryLog.operations().stream().map(OperationLog.Operation::id).collect(java.util.stream.Collectors.toSet()),
				retryLog.operations().stream().map(OperationLog.Operation::id).collect(java.util.stream.Collectors.toSet()),
				"a retry must reuse the same operation IDs instead of appending duplicate edits");
		} finally {
			Files.deleteIfExists(recoveryCopy);
			if (repeatedRecoveryCopy != null) Files.deleteIfExists(repeatedRecoveryCopy);
		}
	}

	@Test
	void concurrentDependencyLagChangesShareRelationshipIdentityAndConflict() throws Exception {
		Project initial = projectForRoundTrip();
		NormalTask predecessor = (NormalTask) firstTask(initial);
		NormalTask successor = (NormalTask) initial.createLocalTaskNode(null).getImpl();
		successor.setName("Successor");
		assignPositiveUniqueIds(initial);
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, null);
		File shared = File.createTempFile("mpo-dependency-conflict", ".mpo");
		Path lockPath = Path.of(shared.getAbsolutePath() + ".lock");
		try {
			MpoFileImporter seed = new MpoFileImporter();
			seed.setFileName(shared.getAbsolutePath());
			seed.setProject(initial);
			seed.exportFile();
			Project left = load(shared);
			Project right = load(shared);
			changeDependencyLag(left, predecessor.getUniqueId(), successor.getUniqueId(), 1000L);
			changeDependencyLag(right, predecessor.getUniqueId(), successor.getUniqueId(), 2000L);
			byte[] leftArchive = saveMpo(left);
			byte[] rightArchive = saveMpo(right);
			List<OperationLog.Operation> concurrent = new ArrayList<>(new OperationLog().readJsonl(
					readEntries(leftArchive).get(MpoFileImporter.OPERATIONS_ENTRY)).operations());
			concurrent.addAll(new OperationLog().readJsonl(
					readEntries(rightArchive).get(MpoFileImporter.OPERATIONS_ENTRY)).operations());
			OperationLog.MergeResult merged = new OperationLog().merge(concurrent);
			List<OperationLog.Operation> additions = concurrent.stream().filter(operation ->
					"dependency.add".equals(operation.kind())).toList();
			assertEquals(2, additions.size());
			assertEquals(additions.get(0).entityId(), additions.get(1).entityId(),
				"lag is mutable relationship data and must not split the entity identity");
			assertFalse(merged.conflicts().isEmpty(), "concurrent edits to one dependency must not both merge");
		} finally {
			Files.deleteIfExists(lockPath);
			Files.deleteIfExists(shared.toPath());
		}
	}

	@Test
	void mpoLockOpenFailurePreservesLocalEditsInReloadableRecoveryCopy() throws Exception {
		Project initial = projectForRoundTrip();
		assignPositiveUniqueIds(initial);
		File shared = File.createTempFile("mpo-lock-recovery", ".mpo");
		Path lockPath = Path.of(shared.getAbsolutePath() + ".lock");
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();
		byte[] sharedArchive = Files.readAllBytes(shared.toPath());
		Project editor = load(shared);
		firstTask(editor).setName("Recover after lock failure");
		Files.deleteIfExists(lockPath);
		Files.createDirectory(lockPath);
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(shared.getAbsolutePath());
		writer.setProject(editor);
		try {
			MpoConflictRecoveryException failure = assertThrows(MpoConflictRecoveryException.class, writer::exportFile);
			assertTrue(failure.conflicts().isEmpty(), "a lock failure is not an operation conflict");
			assertTrue(failure.getMessage().contains("transaction lock"));
			Path recoveryCopy = failure.recoveryCopy();
			try {
				assertTrue(Files.isRegularFile(recoveryCopy));
				org.junit.jupiter.api.Assertions.assertArrayEquals(sharedArchive, Files.readAllBytes(shared.toPath()));
				assertEquals("Recover after lock failure", firstTask(load(recoveryCopy.toFile())).getName());
				OperationLog.DocumentLog recoveryLog = new OperationLog().readJsonl(
						readEntries(Files.readAllBytes(recoveryCopy)).get(MpoFileImporter.OPERATIONS_ENTRY));
				assertEquals(1, recoveryLog.operations().size(), "the local edit must be recoverable as an operation");
				assertEquals(1, recoveryLog.appliedOperationIds().size());
			} finally {
				Files.deleteIfExists(recoveryCopy);
			}
		} finally {
			Files.deleteIfExists(lockPath);
			Files.deleteIfExists(shared.toPath());
		}
	}

	@Test
	void separateJvmSavesMergeIndependentTaskEdits() throws Exception {
		Project initial = projectForRoundTrip();
		NormalTask second = (NormalTask) initial.createLocalTaskNode(null).getImpl();
		second.setName("Second");
		assignPositiveUniqueIds(initial);
		long firstId = firstTask(initial).getUniqueId();
		long secondId = second.getUniqueId();
		File shared = File.createTempFile("mpo-process-concurrent", ".mpo");
		shared.deleteOnExit();
		new File(shared.getAbsolutePath() + ".lock").deleteOnExit();
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();

		Path tempDirectory = Files.createTempDirectory("mpo-process-" + System.nanoTime());
		Path release = tempDirectory.resolve("release.flag");
		Path firstReady = release.resolveSibling("first-ready.flag");
		Path secondReady = release.resolveSibling("second-ready.flag");
		Path firstLog = release.resolveSibling("first-worker.log");
		Path secondLog = release.resolveSibling("second-worker.log");
		Process first = null;
		Process secondProcess = null;
		try {
			first = startMpoSaveWorker(shared, firstId, "Process first", firstReady, release, firstLog);
			secondProcess = startMpoSaveWorker(shared, secondId, "Process second", secondReady, release, secondLog);
			awaitWorkerReady(first, firstReady, firstLog);
			awaitWorkerReady(secondProcess, secondReady, secondLog);
			Files.createFile(release);
			assertWorkerSucceeded(first, firstLog);
			assertWorkerSucceeded(secondProcess, secondLog);
			Project merged = load(shared);
			assertEquals("Process first", merged.findByUniqueId(firstId).getName());
			assertEquals("Process second", merged.findByUniqueId(secondId).getName());
		} finally {
			stopWorker(first);
			stopWorker(secondProcess);
			Files.deleteIfExists(release);
			Files.deleteIfExists(firstReady);
			Files.deleteIfExists(secondReady);
			Files.deleteIfExists(firstLog);
			Files.deleteIfExists(secondLog);
			Files.deleteIfExists(tempDirectory);
		}
	}

	@Test
	void mpoRoundTripPreservesReadyButUnappliedOperationGeneration() throws Exception {
		Project source = projectForRoundTrip();
		ByteArrayOutputStream initial = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(source, initial));
		Map<String, byte[]> entries = readEntries(initial.toByteArray());
		String documentId = source.getDocumentId();
		String actorId = java.util.UUID.randomUUID().toString();
		String operationId = java.util.UUID.randomUUID().toString();
		String entityId = java.util.UUID.randomUUID().toString();
		OperationLog.Operation unapplied = new OperationLog.Operation(operationId, actorId, 1L, java.util.Set.of(),
			"task.update", entityId, Map.of("legacyUniqueId", firstTask(source).getUniqueId(), "name", "Held conflict value"));
		byte[] operationLog = new OperationLog().writeJsonl(documentId, List.of(unapplied), java.util.Set.of());
		entries.put(MpoFileImporter.OPERATIONS_ENTRY, operationLog);
		updateManifestChecksum(entries, MpoFileImporter.OPERATIONS_ENTRY, operationLog);

		File target = File.createTempFile("mpo-unapplied-generation", ".mpo");
		target.deleteOnExit();
		Files.write(target.toPath(), zip(entries).toByteArray());
		Project loaded = load(target);
		assertEquals(java.util.Set.of(), new OperationLog().readJsonl(
			readEntries(Files.readAllBytes(target.toPath())).get(MpoFileImporter.OPERATIONS_ENTRY)).appliedOperationIds());
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(target.getAbsolutePath());
		writer.setProject(loaded);
		writer.exportFile();

		OperationLog.DocumentLog persisted = new OperationLog().readJsonl(
			readEntries(Files.readAllBytes(target.toPath())).get(MpoFileImporter.OPERATIONS_ENTRY));
		assertEquals(java.util.Set.of(operationId), persisted.operations().stream().map(OperationLog.Operation::id)
			.collect(java.util.stream.Collectors.toSet()));
		assertEquals(java.util.Set.of(), persisted.appliedOperationIds());
		assertEquals("Mpo task", firstTask(load(target)).getName());
	}

	@Test
	void mpoTaskPercentCompleteOperationReplayPreservesFractionalPrecision() throws Exception {
		Project project = projectForRoundTrip();
		assignPositiveUniqueIds(project);
		MpoFileImporter writer = new MpoFileImporter();
		ByteArrayOutputStream initial = new ByteArrayOutputStream();
		writer.saveProject(project, initial);
		Project base = load(new MpoFileImporter(), new ByteArrayInputStream(initial.toByteArray()));

		Task source = firstTask(project);
		((NormalTask) source).setImportedPercentComplete(2D / 3D);
		ByteArrayOutputStream changed = new ByteArrayOutputStream();
		writer.saveProject(project, changed);
		java.util.List<OperationLog.Operation> operations = new OperationLog().readJsonl(
				readEntries(changed.toByteArray()).get(MpoFileImporter.OPERATIONS_ENTRY)).operations();

		new com.microproject.collaboration.MpoTaskOperationService().apply(base, operations);

		Task replayed = base.findByUniqueId(source.getUniqueId());
		assertEquals(2D / 3D, replayed.getPercentComplete(), 0D,
			"MPO operation replay must preserve the explicit task percentage without duration rounding");
		assertEquals(2D / 3D, ((NormalTask) replayed).getImportedPercentCompleteOverride(), 0D);
	}

	@Test
	void mpoTaskCreateOperationRetainsItsParentWhenReplayed() throws Exception {
		Project project = projectForRoundTrip();
		assignPositiveUniqueIds(project);
		MpoFileImporter writer = new MpoFileImporter();
		ByteArrayOutputStream initial = new ByteArrayOutputStream();
		writer.saveProject(project, initial);
		Project base = load(new MpoFileImporter(), new ByteArrayInputStream(initial.toByteArray()));

		NormalTask parent = (NormalTask) project.createLocalTaskNode(null).getImpl();
		parent.setName("Created parent");
		parent.setUniqueId(-91002L);
		NormalTask child = (NormalTask) project.createLocalTaskNode(null).getImpl();
		child.setName("Created child");
		child.setUniqueId(-91003L);
		project.setLocalParent(child, parent);
		ByteArrayOutputStream changed = new ByteArrayOutputStream();
		writer.saveProject(project, changed);

		java.util.List<OperationLog.Operation> operations = new OperationLog().readJsonl(
				readEntries(changed.toByteArray()).get(MpoFileImporter.OPERATIONS_ENTRY)).operations();
		new com.microproject.collaboration.MpoTaskOperationService().apply(base, operations);
		Task replayedChild = base.getTaskList().stream()
			.filter(task -> "Created child".equals(task.getName())).findFirst().orElseThrow();
		assertEquals("Created parent", replayedChild.getWbsParentTask().getName());
		assertEquals(3, base.getTaskList().size(), "replay must retain the original task and both new tasks");
	}

	@Test
	void mpoReplayUsesAlreadyAppliedParentsAsCausalContextWithoutApplyingThemTwice() throws Exception {
		Project project = projectForRoundTrip();
		OperationLog.Operation parent = new OperationLog.Operation(java.util.UUID.randomUUID().toString(),
			java.util.UUID.randomUUID().toString(), 1L, java.util.Set.of(), "task.create",
			java.util.UUID.randomUUID().toString(), Map.of("legacyUniqueId", 1001L, "name", "Parent",
				"notes", "", "percentComplete", 0D));
		OperationLog.Operation child = new OperationLog.Operation(java.util.UUID.randomUUID().toString(),
			java.util.UUID.randomUUID().toString(), 1L, java.util.Set.of(parent.id()), "task.create",
			java.util.UUID.randomUUID().toString(), Map.of("legacyUniqueId", 1002L, "name", "Child",
				"notes", "", "percentComplete", 0D, "parentLegacyUniqueId", 1001L));
		com.microproject.collaboration.MpoTaskOperationService service = new com.microproject.collaboration.MpoTaskOperationService();
		service.apply(project, List.of(parent));
		Task existingParent = project.findByUniqueId(1001L);

		service.apply(project, List.of(parent, child), java.util.Set.of(parent.id()));

		assertEquals(existingParent, project.findByUniqueId(1001L));
		assertEquals(1001L, project.findByUniqueId(1002L).getWbsParentTask().getUniqueId());
	}

	@Test
	void separateJvmSavesMergeDifferentFieldsOnTheSameTask() throws Exception {
		Project initial = projectForRoundTrip();
		assignPositiveUniqueIds(initial);
		long taskId = firstTask(initial).getUniqueId();
		File shared = File.createTempFile("mpo-process-field-merge", ".mpo");
		shared.deleteOnExit();
		new File(shared.getAbsolutePath() + ".lock").deleteOnExit();
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();

		Path tempDirectory = Files.createTempDirectory("mpo-process-fields-" + System.nanoTime());
		Path release = tempDirectory.resolve("release.flag");
		Path firstReady = release.resolveSibling("first-ready.flag");
		Path secondReady = release.resolveSibling("second-ready.flag");
		Path firstLog = release.resolveSibling("first-worker.log");
		Path secondLog = release.resolveSibling("second-worker.log");
		Process first = null;
		Process second = null;
		try {
			first = startMpoSaveWorker(shared, taskId, "name", "Process name", firstReady, release, firstLog);
			second = startMpoSaveWorker(shared, taskId, "notes", "Process notes", secondReady, release, secondLog);
			awaitWorkerReady(first, firstReady, firstLog);
			awaitWorkerReady(second, secondReady, secondLog);
			Files.createFile(release);
			assertWorkerSucceeded(first, firstLog);
			assertWorkerSucceeded(second, secondLog);

			Task mergedTask = load(shared).findByUniqueId(taskId);
			assertEquals("Process name", mergedTask.getName());
			assertEquals("Process notes", mergedTask.getNotes());
		} finally {
			stopWorker(first);
			stopWorker(second);
			Files.deleteIfExists(release);
			Files.deleteIfExists(firstReady);
			Files.deleteIfExists(secondReady);
			Files.deleteIfExists(firstLog);
			Files.deleteIfExists(secondLog);
			Files.deleteIfExists(tempDirectory);
		}
	}

	@Test
	void separateJvmSameFieldConflictReturnsDurableRecoveryCopy() throws Exception {
		Project initial = projectForRoundTrip();
		assignPositiveUniqueIds(initial);
		long taskId = firstTask(initial).getUniqueId();
		File shared = File.createTempFile("mpo-process-conflict", ".mpo");
		shared.deleteOnExit();
		new File(shared.getAbsolutePath() + ".lock").deleteOnExit();
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();

		Path tempDirectory = Files.createTempDirectory("mpo-process-conflict-" + System.nanoTime());
		Path release = tempDirectory.resolve("release.flag");
		Path firstReady = tempDirectory.resolve("first-ready.flag");
		Path secondReady = tempDirectory.resolve("second-ready.flag");
		Path firstLog = tempDirectory.resolve("first-worker.log");
		Path secondLog = tempDirectory.resolve("second-worker.log");
		Process first = null;
		Process second = null;
		Path recoveryCopy = null;
		try {
			first = startMpoSaveWorker(shared, taskId, "name", "Process winner A", firstReady, release, firstLog);
			second = startMpoSaveWorker(shared, taskId, "name", "Process winner B", secondReady, release, secondLog);
			awaitWorkerReady(first, firstReady, firstLog);
			awaitWorkerReady(second, secondReady, secondLog);
			Files.createFile(release);
			assertWorkerSucceeded(first, firstLog);
			assertWorkerSucceeded(second, secondLog);

			String firstOutput = readWorkerLog(firstLog);
			String secondOutput = readWorkerLog(secondLog);
			List<String> recoveryMarkers = java.util.stream.Stream.of(firstOutput, secondOutput)
				.flatMap(value -> value.lines()).filter(value -> value.startsWith("MPO_CONFLICT_RECOVERY="))
				.toList();
			assertEquals(1, recoveryMarkers.size(), "exactly one process should produce a conflict recovery copy");
			recoveryCopy = Path.of(recoveryMarkers.getFirst().substring("MPO_CONFLICT_RECOVERY=".length()));
			assertTrue(Files.isRegularFile(recoveryCopy));
			String sharedValue = firstTask(load(shared)).getName();
			String recoveredValue = firstTask(load(recoveryCopy.toFile())).getName();
			assertTrue(java.util.Set.of("Process winner A", "Process winner B").contains(sharedValue));
			assertTrue(java.util.Set.of("Process winner A", "Process winner B").contains(recoveredValue));
			org.junit.jupiter.api.Assertions.assertNotEquals(sharedValue, recoveredValue);
			OperationLog.DocumentLog recoveryLog = new OperationLog().readJsonl(
				readEntries(Files.readAllBytes(recoveryCopy)).get(MpoFileImporter.OPERATIONS_ENTRY));
			assertEquals(2, recoveryLog.operations().size());
			assertEquals(1, new OperationLog().merge(recoveryLog.operations()).conflicts().size());
		} finally {
			stopWorker(first);
			stopWorker(second);
			if (recoveryCopy != null) Files.deleteIfExists(recoveryCopy);
			Files.deleteIfExists(release);
			Files.deleteIfExists(firstReady);
			Files.deleteIfExists(secondReady);
			Files.deleteIfExists(firstLog);
			Files.deleteIfExists(secondLog);
			Files.deleteIfExists(tempDirectory);
		}
	}

	private static Process startMpoSaveWorker(File shared, long taskId, String name, Path ready,
			Path release, Path log) throws Exception {
		return startMpoSaveWorker(shared, taskId, "name", name, ready, release, log);
	}

	private static Process startMpoSaveWorker(File shared, long taskId, String field, String value,
			Path ready, Path release, Path log) throws Exception {
		return startMpoSaveWorker(shared, taskId, field, value, ready, release, log, "");
	}

	private static Process startMpoSaveWorker(File shared, long taskId, String field, String value,
			Path ready, Path release, Path log, String crashPoint) throws Exception {
		String javaExecutable = Path.of(System.getProperty("java.home"), "bin",
				System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win") ? "java.exe" : "java")
			.toString();
		List<String> command = new ArrayList<>(List.of(javaExecutable, "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8", "-cp",
				processTestClasspath(), MpoConcurrentSaveProcess.class.getName(), shared.getAbsolutePath(),
				Long.toString(taskId), field, value, ready.toString(), release.toString()));
		if (!crashPoint.isEmpty()) command.add(crashPoint);
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.redirectErrorStream(true);
		builder.redirectOutput(log.toFile());
		return builder.start();
	}

	private static String processTestClasspath() throws Exception {
		java.util.LinkedHashSet<String> entries = new java.util.LinkedHashSet<>();
		String systemClasspath = System.getProperty("java.class.path", "");
		for (String entry : systemClasspath.split(java.util.regex.Pattern.quote(File.pathSeparator)))
			if (!entry.isBlank()) entries.add(entry);
		for (ClassLoader loader = MpoFileImporterTest.class.getClassLoader(); loader != null; loader = loader.getParent()) {
			if (loader instanceof java.net.URLClassLoader urlClassLoader) {
				for (java.net.URL url : urlClassLoader.getURLs()) {
					if ("file".equalsIgnoreCase(url.getProtocol()))
						entries.add(Path.of(url.toURI()).toString());
				}
			}
		}
		return String.join(File.pathSeparator, entries);
	}

	private static void awaitWorkerReady(Process worker, Path ready, Path log) throws Exception {
		try {
			com.microproject.testsupport.TestAwait.awaitTrue(() -> Files.exists(ready) || !worker.isAlive(), java.time.Duration.ofSeconds(30),
				"the MPO worker's editor snapshot");
		} catch (AssertionError timedOut) {
			throw new AssertionError("MPO worker did not load its editor snapshot in time: " + readWorkerLog(log));
		}
		if (!Files.exists(ready))
			throw new AssertionError("MPO worker exited before loading its editor snapshot: " + readWorkerLog(log));
	}

	private static void assertWorkerSucceeded(Process worker, Path log) throws Exception {
		org.junit.jupiter.api.Assertions.assertTrue(worker.waitFor(30, java.util.concurrent.TimeUnit.SECONDS),
				"MPO worker did not finish: " + readWorkerLog(log));
		assertEquals(0, worker.exitValue(), "MPO worker failed: " + readWorkerLog(log));
	}

	private static void stopWorker(Process worker) throws InterruptedException {
		if (worker == null || !worker.isAlive())
			return;
		worker.destroyForcibly();
		worker.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
	}

	private static boolean workerLogContains(Path log, String marker) {
		try {
			return readWorkerLog(log).contains(marker);
		} catch (IOException unreadable) {
			return false;
		}
	}

	private static String readWorkerLog(Path log) throws IOException {
		return new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
	}

	private static void saveAfter(java.util.concurrent.CountDownLatch start, File shared, Project editor) {
		try {
			start.await();
			MpoFileImporter writer = new MpoFileImporter(); writer.setFileName(shared.getAbsolutePath()); writer.setProject(editor); writer.exportFile();
		} catch (Exception error) {
			throw new RuntimeException(error);
		}
	}

	@Test
	void mpoSharedFolderSavePreservesExtensionAddedAfterEditorOpened() throws Exception {
		Project initial = projectForRoundTrip();
		File shared = File.createTempFile("mpo-extension-merge", ".mpo"); shared.deleteOnExit();
		MpoFileImporter initialWriter = new MpoFileImporter(); initialWriter.setFileName(shared.getAbsolutePath()); initialWriter.setProject(initial); initialWriter.exportFile();
		Project editor = load(shared);
		Map<String, byte[]> entries = readEntries(java.nio.file.Files.readAllBytes(shared.toPath()));
		entries.put("vendor/remote.bin", new byte[] { 7, 8, 9 });
		java.nio.file.Files.write(shared.toPath(), zip(entries).toByteArray());
		firstTask(editor).setName("Edited locally");
		MpoFileImporter writer = new MpoFileImporter(); writer.setFileName(shared.getAbsolutePath()); writer.setProject(editor); writer.exportFile();
		org.junit.jupiter.api.Assertions.assertArrayEquals(new byte[] { 7, 8, 9 }, readEntries(java.nio.file.Files.readAllBytes(shared.toPath())).get("vendor/remote.bin"));
	}

	@Test
	void mpoSharedFolderSaveRejectsATamperedExistingArchiveBeforeReplacingIt() throws Exception {
		Project initial = projectForRoundTrip();
		File shared = File.createTempFile("mpo-checksum-merge", ".mpo"); shared.deleteOnExit();
		MpoFileImporter initialWriter = new MpoFileImporter(); initialWriter.setFileName(shared.getAbsolutePath()); initialWriter.setProject(initial); initialWriter.exportFile();
		Project editor = load(shared);
		Map<String, byte[]> entries = readEntries(java.nio.file.Files.readAllBytes(shared.toPath()));
		entries.put("meta.xml", "<meta formatVersion=\"1.0\" tampered=\"true\"/>".getBytes(StandardCharsets.UTF_8));
		byte[] tampered = zip(entries).toByteArray();
		java.nio.file.Files.write(shared.toPath(), tampered);
		MpoFileImporter writer = new MpoFileImporter(); writer.setFileName(shared.getAbsolutePath()); writer.setProject(editor);
		assertThrows(IOException.class, writer::exportFile);
		org.junit.jupiter.api.Assertions.assertArrayEquals(tampered, java.nio.file.Files.readAllBytes(shared.toPath()));
	}

	@Test
	void mpoAtomicMoveFailureKeepsOriginalArchiveAndInMemoryProject() throws Exception {
		Project initial = projectForRoundTrip();
		File target = File.createTempFile("mpo-atomic-failure-", ".mpo");
		target.deleteOnExit();
		MpoFileImporter initialWriter = new MpoFileImporter();
		initialWriter.setFileName(target.getAbsolutePath());
		initialWriter.setProject(initial);
		initialWriter.exportFile();
		byte[] originalBytes = java.nio.file.Files.readAllBytes(target.toPath());
		Project edited = load(target);
		firstTask(edited).setName("Edit retained after failed replacement");
		assertTrue(edited.needsSaving(), "fixture edit must remain dirty before the injected move failure");

		MpoFileImporter failingWriter = new MpoFileImporter() {
			@Override
			protected void moveTemporary(java.nio.file.Path temporary, java.nio.file.Path destination) throws IOException {
				throw new IOException("injected atomic move failure");
			}
		};
		failingWriter.setFileName(target.getAbsolutePath());
		failingWriter.setProject(edited);
		assertThrows(IOException.class, failingWriter::exportFile);
		org.junit.jupiter.api.Assertions.assertArrayEquals(originalBytes,
				java.nio.file.Files.readAllBytes(target.toPath()), "failed replacement must preserve original MPO bytes");
		assertTrue(edited.needsSaving(), "failed replacement must retain the dirty in-memory project");
		assertEquals("Edit retained after failed replacement", firstTask(edited).getName());
	}

	@Test
	void mpoSaveCleansOnlyStaleStagesForItsOwnTarget() throws Exception {
		Project initial = projectForRoundTrip();
		File target = File.createTempFile("mpo-stale-stage-cleanup-", ".mpo");
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(target.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();

		Path parent = target.toPath().toAbsolutePath().getParent();
		Path staleStage = parent.resolve(target.getName() + ".abc123.tmp");
		Path recentStage = parent.resolve(target.getName() + ".def456.tmp");
		Path otherTargetStage = parent.resolve(target.getName() + ".other.ghi789.tmp");
		Files.write(staleStage, new byte[] { 1 });
		Files.write(recentStage, new byte[] { 2 });
		Files.write(otherTargetStage, new byte[] { 3 });
		Files.setLastModifiedTime(staleStage, java.nio.file.attribute.FileTime.fromMillis(
				System.currentTimeMillis() - java.util.concurrent.TimeUnit.DAYS.toMillis(2)));

		try {
			Project edited = load(target);
			firstTask(edited).setName("Save after abandoned stage cleanup");
			MpoFileImporter writer = new MpoFileImporter();
			writer.setFileName(target.getAbsolutePath());
			writer.setProject(edited);
			writer.exportFile();
			assertFalse(Files.exists(staleStage), "old stage for this target should be removed under its lock");
			assertTrue(Files.exists(recentStage), "a fresh stage must not be mistaken for a crashed writer artifact");
			assertTrue(Files.exists(otherTargetStage), "a stage belonging to a different target must be preserved");
			assertEquals("Save after abandoned stage cleanup", firstTask(load(target)).getName());
		} finally {
			Files.deleteIfExists(staleStage);
			Files.deleteIfExists(recentStage);
			Files.deleteIfExists(otherTargetStage);
			Files.deleteIfExists(Path.of(target.getAbsolutePath() + ".lock"));
			Files.deleteIfExists(target.toPath());
		}
	}

	@Test
	void mpoSharedFolderRejectsManifestDocumentMismatchBeforeMerge() throws Exception {
		Project initial = projectForRoundTrip();
		File shared = File.createTempFile("mpo-manifest-mismatch", ".mpo"); shared.deleteOnExit();
		MpoFileImporter initialWriter = new MpoFileImporter(); initialWriter.setFileName(shared.getAbsolutePath()); initialWriter.setProject(initial); initialWriter.exportFile();
		Project editor = load(shared);
		Map<String, byte[]> entries = readEntries(java.nio.file.Files.readAllBytes(shared.toPath()));
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8)
			.replaceFirst("documentId=\\\"[^\\\"]+\\\"", "documentId=\\\"00000000-0000-0000-0000-000000000099\\\"");
		entries.put(MpoFileImporter.MANIFEST_ENTRY, manifest.getBytes(StandardCharsets.UTF_8));
		java.nio.file.Files.write(shared.toPath(), zip(entries).toByteArray());
		firstTask(editor).setName("edited");
		MpoFileImporter writer = new MpoFileImporter(); writer.setFileName(shared.getAbsolutePath()); writer.setProject(editor);
		assertThrows(IOException.class, writer::exportFile);
	}

	@Test
	void mpoContainerUsesOdfStyleLayout() throws Exception {
		Project original = projectForRoundTrip();
		File mpo = File.createTempFile("mpo-layout", ".mpo"); mpo.deleteOnExit();
		MpoFileImporter writer = new MpoFileImporter(); writer.setFileName(mpo.getAbsolutePath()); writer.setProject(original); writer.exportFile();
		Map<String, byte[]> entries = readEntries(java.nio.file.Files.readAllBytes(mpo.toPath()));
		org.junit.jupiter.api.Assertions.assertEquals("application/vnd.microproject.openproject",
			new String(entries.get("mimetype"), StandardCharsets.UTF_8).trim());
		org.junit.jupiter.api.Assertions.assertTrue(entries.containsKey("META-INF/manifest.xml"));
		org.junit.jupiter.api.Assertions.assertTrue(entries.containsKey("meta.xml"));
		org.junit.jupiter.api.Assertions.assertTrue(entries.containsKey("content.xml"));
		org.junit.jupiter.api.Assertions.assertTrue(entries.containsKey("settings.xml"));
		org.junit.jupiter.api.Assertions.assertTrue(entries.containsKey("ccpm/history.jsonl"));
		org.junit.jupiter.api.Assertions.assertTrue(entries.containsKey("operations/log.jsonl"));
		org.junit.jupiter.api.Assertions.assertTrue(new String(entries.get("meta.xml"), StandardCharsets.UTF_8).contains("<meta "));
		String manifest = new String(entries.get("META-INF/manifest.xml"), StandardCharsets.UTF_8);
		org.junit.jupiter.api.Assertions.assertTrue(manifest.contains("format=\"mpof\""));
		org.junit.jupiter.api.Assertions.assertTrue(manifest.contains("formatVersion=\"2.0\""));
	}

	@Test
	void mpoReadsEarlierDraftLayoutAndWritesCurrentLayout() throws Exception {
		Project original = projectForRoundTrip();
		ByteArrayOutputStream current = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(original, current);
		Map<String, byte[]> entries = readEntries(current.toByteArray());
		String xmlManifest = new String(entries.remove(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		String sha256 = xmlManifest.replaceFirst("(?s).*projectSha256=\"([^\"]+)\".*", "$1");
		String documentId = xmlManifest.replaceFirst("(?s).*documentId=\"([0-9a-f-]{36})\".*", "$1");
		entries.remove("meta.xml"); entries.remove("settings.xml");
		byte[] jsonl = entries.remove("operations/log.jsonl");
		entries.put(MpoFileImporter.MANIFEST_ENTRY, ("{\"format\":\"mpof\",\"formatVersion\":\"1.0\",\"projectEntry\":\"content.xml\",\"projectSha256\":\"" + sha256 + "\",\"documentId\":\"" + documentId + "\"}\n").getBytes(StandardCharsets.UTF_8));
		entries.put("changes/operations.json", new OperationLog().write(documentId, new OperationLog().readJsonl(jsonl).operations()));
		// Draft ccpm.json and the current settings.xml must enforce the same length limit.
		long max = 144_115_188_075_855_871L;
		String ccpm = """
			{"schemaVersion":1,"enabled":true,"bufferFraction":0.5,"levelingOrder":"PRIORITY_STANDARD",
			 "onlyWithinAvailableSlack":false,"allowTaskSplits":false,
			 "baseline":{"projectFinishMillis":%d,"projectBufferMillis":%d,"bufferFraction":0.5,
			 "criticalTaskIds":[],"feedingTaskStartMillis":{"1":%d},"feedingBufferMillis":{"1":%d}}}
			""";
		entries.put("ccpm.json", ccpm.formatted(max + 1, max, max + 1, max).getBytes(StandardCharsets.UTF_8));
		Project loaded = loadFromBytes(zip(entries).toByteArray());
		var baseline = new CriticalChainService().findBaseline(loaded);
		assertEquals(max, baseline.projectBufferMillis());
		assertEquals(max, baseline.feedingBufferMillis().get(1L));
		assertEquals(max + 1, baseline.projectFinishMillis());
		assertEquals(max + 1, baseline.feedingTaskStartMillis().get(1L));
		for (long[] invalid : new long[][] {{max + 1, max}, {max, max + 1}}) {
			entries.put("ccpm.json", ccpm.formatted(max + 1, invalid[0], max + 1, invalid[1]).getBytes(StandardCharsets.UTF_8));
			assertEquals("Invalid ccpm.json", assertThrows(IOException.class, () -> readFromBytes(zip(entries).toByteArray())).getMessage());
		}
		org.junit.jupiter.api.Assertions.assertEquals(taskCount(original), taskCount(loaded));
		ByteArrayOutputStream rewritten = new ByteArrayOutputStream(); new MpoFileImporter().saveProject(loaded, rewritten);
		Map<String, byte[]> rewrittenEntries = readEntries(rewritten.toByteArray());
		org.junit.jupiter.api.Assertions.assertTrue(rewrittenEntries.containsKey("meta.xml"));
		org.junit.jupiter.api.Assertions.assertTrue(rewrittenEntries.containsKey("operations/log.jsonl"));
	}

	@Test
	void mpoTaskLevelingOptionsRoundTripAndOlderFilesKeepDefaults() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		task.setLevelingCanSplit(false);
		task.setLevelAssignments(false);
		com.microproject.model.resource.Resource resource = original.getResourcePool().newResourceInstance();
		resource.setName("Leveling resource");
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		assignment.setLevelingDelay(8L * 60L * 60L * 1000L);
		ByteArrayOutputStream current = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(original, current);
		Map<String, byte[]> entries = readEntries(current.toByteArray());
		assertTrue(entries.containsKey(MpoFileImporter.TASK_LEVELING_OPTIONS_ENTRY));
		Project loaded = loadFromBytes(current.toByteArray());
		assertFalse(firstTask(loaded).isLevelingCanSplit());
		assertFalse(firstTask(loaded).isLevelAssignments());
		Assignment loadedAssignment = (Assignment) ((NormalTask) firstTask(loaded)).getAssignments().iterator().next();
		assertEquals(8L * 60L * 60L * 1000L,
			com.microproject.datatype.Duration.millis(loadedAssignment.getLevelingDelay()));
		new com.microproject.model.resource.ResourceLevelingService().clear(loaded);
		assertEquals(0L, com.microproject.datatype.Duration.millis(loadedAssignment.getLevelingDelay()),
			"Clear after native reload removes generated assignment leveling delay");

		entries.remove(MpoFileImporter.TASK_LEVELING_OPTIONS_ENTRY);
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		manifest = manifest.replaceAll("(?m)^\\s*<entry\\s+path=\\\""
			+ java.util.regex.Pattern.quote(MpoFileImporter.TASK_LEVELING_OPTIONS_ENTRY)
			+ "\\\" sha256=\\\"[^\\\"]*\\\"\\s*/>\\R?", "");
		entries.put(MpoFileImporter.MANIFEST_ENTRY, manifest.getBytes(StandardCharsets.UTF_8));
		Project older = loadFromBytes(zip(entries).toByteArray());
		assertTrue(firstTask(older).isLevelingCanSplit(), "older MPO defaults to the documented Yes value");
		assertTrue(firstTask(older).isLevelAssignments(), "older MPO defaults to the documented Yes value");
	}

	@Test
	void mpoIgnoreWarningsRoundTripsAndOlderFilesDefaultToFalse() throws Exception {
		Project original = projectForRoundTrip();
		firstTask(original).setIgnoreWarnings(true);
		ByteArrayOutputStream current = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(original, current);
		Map<String, byte[]> entries = readEntries(current.toByteArray());
		assertTrue(entries.containsKey(MpoFileImporter.TASK_LEVELING_OPTIONS_ENTRY));
		assertTrue(firstTask(loadFromBytes(current.toByteArray())).isIgnoreWarnings());

		Project defaults = projectForRoundTrip();
		ByteArrayOutputStream plain = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(defaults, plain);
		assertFalse(firstTask(loadFromBytes(plain.toByteArray())).isIgnoreWarnings());

		entries.remove(MpoFileImporter.TASK_LEVELING_OPTIONS_ENTRY);
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		manifest = manifest.replaceAll("(?m)^\\s*<entry\\s+path=\\\""
			+ java.util.regex.Pattern.quote(MpoFileImporter.TASK_LEVELING_OPTIONS_ENTRY)
			+ "\\\" sha256=\\\"[^\\\"]*\\\"\\s*/>\\R?", "");
		entries.put(MpoFileImporter.MANIFEST_ENTRY, manifest.getBytes(StandardCharsets.UTF_8));
		assertFalse(firstTask(loadFromBytes(zip(entries).toByteArray())).isIgnoreWarnings(),
			"older MPO without the sidecar defaults to No");
	}

	@Test
	void draftManifestMustIdentifyTheProjectSnapshotEntry() throws Exception {
		Project original = projectForRoundTrip();
		ByteArrayOutputStream current = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(original, current);
		Map<String, byte[]> entries = readEntries(current.toByteArray());
		String xmlManifest = new String(entries.remove(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		String sha256 = xmlManifest.replaceFirst("(?s).*projectSha256=\\\"([^\\\"]+)\\\".*", "$1");
		String documentId = xmlManifest.replaceFirst("(?s).*documentId=\\\"([0-9a-f-]{36})\\\".*", "$1");
		entries.remove("meta.xml"); entries.remove("settings.xml"); entries.remove("operations/log.jsonl");
		entries.put(MpoFileImporter.MANIFEST_ENTRY, ("{\"format\":\"mpof\",\"formatVersion\":\"1.0\",\"projectEntry\":\"wrong.xml\",\"projectSha256\":\"" + sha256 + "\",\"documentId\":\"" + documentId + "\"}\n").getBytes(StandardCharsets.UTF_8));
		org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> readFromBytes(zip(entries).toByteArray()));
	}

	/** Real Apply and record operations retain both plan memberships through an MPO round trip (#3353). */
	@Test
	void ccpmRecordedObservationsKeepAppliedPlansAcrossMpoReload() throws Exception {
		Project project = projectForRoundTrip();
		long start = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(start);
		project.setStartConstraint(start);
		NormalTask task = (NormalTask) firstTask(project);
		task.setDuration(8L * 60 * 60 * 1000);
		assignPositiveUniqueIds(project);
		Resource resource = project.getResourcePool().newResourceInstance();
		resource.setName("Engineer");
		AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, null, false);
		project.recalculate();
		CriticalChainService service = new CriticalChainService();
		var history = new com.microproject.schedule.ccpm.CriticalChainBufferHistoryService();
		service.settings(project).setEnabled(true);
		service.settings(project).setBufferFraction(0.5D);
		service.apply(project, List.of(resource));
		String firstId = service.findBaseline(project).id();
		var first = new CriticalChainBufferHistory.Point(java.time.Instant.parse("2030-06-03T08:00:00Z"),
			"planner", "Planner", 0D, 0D, "GREEN", firstId);
		assertTrue(history.record(project, first).changed());
		service.settings(project).setBufferFraction(0.25D);
		service.apply(project, List.of(resource));
		String secondId = service.findBaseline(project).id();
		assertNotEquals(firstId, secondId);
		var second = new CriticalChainBufferHistory.Point(java.time.Instant.parse("2030-06-03T09:00:00Z"),
			"planner", "Planner", 0D, 0D, "GREEN", secondId);
		assertTrue(history.record(project, second).changed());

		var appliedBaseline = service.findBaseline(project);
		assertEquals(List.of(task.getUniqueId()), appliedBaseline.criticalTaskIds());
		assertEquals(List.of(resource.getUniqueId()), appliedBaseline.resourceIds());
		Project loaded = loadFromBytes(saveProjectBytes(project));
		var reloadedBaseline = service.findBaseline(loaded);
		assertEquals(secondId, reloadedBaseline.id());
		assertEquals(appliedBaseline.criticalTaskIds(), reloadedBaseline.criticalTaskIds());
		assertEquals(loaded.getResourcePool().getResourceList().stream()
			.filter(candidate -> "Engineer".equals(candidate.getName())).map(Resource::getUniqueId).toList(),
			reloadedBaseline.resourceIds());
		assertEquals(1, reloadedBaseline.resourceIds().size());
		var restored = loaded.findTransientDocumentState(CriticalChainBufferHistory.class).points();
		assertEquals(2, restored.size());
		assertEquals(firstId, restored.get(0).baselineId());
		assertEquals(secondId, restored.get(1).baselineId());
		assertFalse(history.record(loaded, second).changed(), "same plan and values remain a duplicate after reload");
	}
	/** Observations name their plan by an id that the reloaded document has to reproduce (#3353). */
	@Test
	void ccpmAppliedPlanKeepsItsIdAcrossSaveAndReload() throws Exception {
		Project original = projectForRoundTrip();
		CriticalChainService service = new CriticalChainService();
		service.settings(original).setEnabled(true);
		var baseline = new CriticalChainService.Baseline(100L, 40L, 0.25D, List.of(3L, 1L, 2L),
			Map.of(1L, 10L, 2L, 20L, 3L, 30L), Map.of(1L, 4L, 2L, 5L, 3L, 6L), false, List.of(7L, 5L));
		service.restoreBaseline(original, baseline);

		var reloaded = service.findBaseline(loadFromBytes(saveProjectBytes(original)));

		assertEquals(baseline, reloaded);
		assertEquals(baseline.id(), reloaded.id());
	}

	@Test
	void ccpmBufferUsesExactPlainMillisWithoutCappingTimestampFields() throws Exception {
		long max = 144_115_188_075_855_871L;
		Project original = projectForRoundTrip();
		CriticalChainService service = new CriticalChainService();
		service.settings(original).setEnabled(true);
		service.restoreBaseline(original, new CriticalChainService.Baseline(max + 1, max, 0.5D,
			List.of(), Map.of(1L, max + 1), Map.of(1L, max)));
		Map<String, byte[]> saved = readEntries(saveProjectBytes(original));
		var baseline = service.findBaseline(loadFromBytes(zip(saved).toByteArray()));
		assertEquals(max + 1, baseline.projectFinishMillis());
		assertEquals(max + 1, baseline.feedingTaskStartMillis().get(1L));
		assertEquals(max, baseline.projectBufferMillis());
		assertEquals(max, baseline.feedingBufferMillis().get(1L));

		// Edit only a duration, then rehash so it's the range check (not checksum) that rejects the archive.
		String settings = new String(saved.get("settings.xml"), StandardCharsets.UTF_8);
		for (String prefix : List.of("projectBufferMillis=\"", "<feedingBufferMillis><value taskId=\"1\">")) {
			Map<String, byte[]> changed = new LinkedHashMap<>(saved);
			String invalid = settings.replace(prefix + max, prefix + (max + 1));
			assertNotEquals(settings, invalid);
			changed.put("settings.xml", invalid.getBytes(StandardCharsets.UTF_8));
			updateEntryChecksum(changed, "settings.xml");
			assertEquals("Invalid settings.xml", assertThrows(IOException.class,
				() -> readFromBytes(zip(changed).toByteArray())).getMessage());
		}
	}

	@Test
	void currentAndDraftCcpmSettingsCannotBeMixed() throws Exception {
		Project original = projectForRoundTrip();
		ByteArrayOutputStream current = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(original, current);
		Map<String, byte[]> entries = readEntries(current.toByteArray());
		entries.put("ccpm.json", "{\"schemaVersion\":1,\"enabled\":false,\"bufferFraction\":0.2,\"levelingOrder\":\"MIN_SLACK\",\"onlyWithinAvailableSlack\":false,\"allowTaskSplits\":false}\n".getBytes(StandardCharsets.UTF_8));
		org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> readFromBytes(zip(entries).toByteArray()));
	}

	@Test
	void mpoRoundTripLoadsItsMspdiSnapshot() throws Exception {
		Project original = projectForRoundTrip();
		CriticalChainService.Settings ccpm = new CriticalChainService().settings(original);
		ccpm.setEnabled(true);
		ccpm.setBufferFraction(0.4D);
		ccpm.setIncludeProposedResources(true);
		ccpm.setLevelManuallyScheduledTasks(true);
		ccpm.setLevelAssignments(false);
		ccpm.setSensitivity(com.microproject.model.resource.ResourceLevelingService.Sensitivity.HOUR);
		new CriticalChainService().restoreBaseline(original, new CriticalChainService.Baseline(1L, 2L, 0.4D,
			java.util.List.of(), java.util.Map.of(), java.util.Map.of()));
		File mpo = File.createTempFile("mpo-roundtrip", ".mpo");
		mpo.deleteOnExit();
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(mpo.getAbsolutePath());
		writer.setProject(original);
		writer.exportFile();
		org.junit.jupiter.api.Assertions.assertTrue(readEntries(java.nio.file.Files.readAllBytes(mpo.toPath())).containsKey("operations/log.jsonl"));

		MpoFileImporter reader = new MpoFileImporter();
		reader.setFileName(mpo.getAbsolutePath());
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project loaded = importAndCheck(reader);
		org.junit.jupiter.api.Assertions.assertFalse(loaded.isReadOnly(),
				"a locally opened MPOF project must remain editable");
		org.junit.jupiter.api.Assertions.assertEquals(taskCount(original), taskCount(loaded));
		CriticalChainService.Settings restored = new CriticalChainService().settings(loaded);
		org.junit.jupiter.api.Assertions.assertTrue(restored.isEnabled());
		org.junit.jupiter.api.Assertions.assertEquals(0.4D, restored.getBufferFraction());
		org.junit.jupiter.api.Assertions.assertTrue(restored.isIncludeProposedResources());
		org.junit.jupiter.api.Assertions.assertTrue(restored.isLevelManuallyScheduledTasks());
		org.junit.jupiter.api.Assertions.assertFalse(restored.isLevelAssignments());
		org.junit.jupiter.api.Assertions.assertEquals(com.microproject.model.resource.ResourceLevelingService.Sensitivity.HOUR,
			restored.getSensitivity());
		org.junit.jupiter.api.Assertions.assertEquals(2L, new CriticalChainService().findBaseline(loaded).projectBufferMillis());
		byte[] operations = readEntries(java.nio.file.Files.readAllBytes(mpo.toPath())).get("operations/log.jsonl");
		ByteArrayOutputStream roundTrip = new ByteArrayOutputStream();
		writer.saveProject(loaded, roundTrip);
		org.junit.jupiter.api.Assertions.assertArrayEquals(operations, readEntries(roundTrip.toByteArray()).get("operations/log.jsonl"));
	}

	@Test
	void olderMpoCcpmSettingsWithoutProposedResourceOptionDefaultToExcluded() throws Exception {
		Project original = projectForRoundTrip();
		CriticalChainService.Settings settings = new CriticalChainService().settings(original);
		settings.setEnabled(true);
		settings.setIncludeProposedResources(true);
		settings.setLevelManuallyScheduledTasks(true);
		File mpo = File.createTempFile("mpo-old-ccpm-options", ".mpo");
		mpo.deleteOnExit();
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(mpo.getAbsolutePath());
		writer.setProject(original);
		writer.exportFile();
		Map<String, byte[]> entries = readEntries(java.nio.file.Files.readAllBytes(mpo.toPath()));
		String xml = new String(entries.get("settings.xml"), StandardCharsets.UTF_8);
		String oldXml = xml.replace(" includeProposedResources=\"true\"", "")
			.replace(" levelManuallyScheduledTasks=\"true\"", "")
			.replace(" levelAssignments=\"true\"", "")
			.replace(" sensitivity=\"DAY\"", "");
		org.junit.jupiter.api.Assertions.assertNotEquals(xml, oldXml, "fixture must contain the new XML setting");
		entries.put("settings.xml", oldXml.getBytes(StandardCharsets.UTF_8));
		updateManifestChecksum(entries, "settings.xml", entries.get("settings.xml"));

		Project reopened = loadFromBytes(zip(entries).toByteArray());
		org.junit.jupiter.api.Assertions.assertFalse(new CriticalChainService().settings(reopened).isIncludeProposedResources(),
			"MPO files written before the option existed must retain the safe excluded default");
		org.junit.jupiter.api.Assertions.assertFalse(new CriticalChainService().settings(reopened).isLevelManuallyScheduledTasks(),
			"MPO files written before the option existed must keep manual tasks fixed by default");
		org.junit.jupiter.api.Assertions.assertTrue(new CriticalChainService().settings(reopened).isLevelAssignments(),
			"MPO files written before the option existed default to individual assignment leveling");
		org.junit.jupiter.api.Assertions.assertEquals(com.microproject.model.resource.ResourceLevelingService.Sensitivity.DAY,
			new CriticalChainService().settings(reopened).getSensitivity(),
			"MPO settings written before sensitivity must retain the day product default");
	}

	@Test
	void mpoRoundTripPreservesAppliedCcpmAndCanReanalyzeTheChain() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask first = (NormalTask) firstTask(original);
		NormalTask second = (NormalTask) original.createLocalTaskNode(null).getImpl();
		second.setName("Second mpo task");
		assignPositiveUniqueIds(original);
		Resource resource = original.getResourcePool().newResourceInstance();
		resource.setName("Shared engineer");
		MpoFileImporter writer = new MpoFileImporter();
		File mpo = File.createTempFile("mpo-ccpm-applied", ".mpo");
		mpo.deleteOnExit();
		writer.setFileName(mpo.getAbsolutePath());
		writer.setProject(original);
		writer.exportFile();
		AssignmentService.getInstance().newAssignment(first, resource, 1D, 0L, null, false);
		AssignmentService.getInstance().newAssignment(second, resource, 1D, 0L, null, false);

		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.settings(original);
		settings.setEnabled(true);
		settings.setBufferFraction(0.5D);
		CriticalChainService.Analysis applied = service.apply(original, java.util.List.of(resource), settings);
		org.junit.jupiter.api.Assertions.assertTrue(applied.criticalTaskIds().contains(Long.valueOf(second.getUniqueId())));

		writer.exportFile();

		Project loaded = load(mpo);
		CriticalChainService loadedService = new CriticalChainService();
		CriticalChainService.Settings restored = loadedService.findSettings(loaded);
		org.junit.jupiter.api.Assertions.assertNotNull(restored);
		org.junit.jupiter.api.Assertions.assertTrue(restored.isEnabled());
		org.junit.jupiter.api.Assertions.assertEquals(0.5D, restored.getBufferFraction());
		org.junit.jupiter.api.Assertions.assertNotNull(loadedService.findBaseline(loaded));
		// The importer rebuilds task-side assignments first; resource-side
		// assignment indexes are populated lazily for some MPO snapshots.  Use
		// the authoritative assignment reference from the restored task rather
		// than requiring that optional reverse index to be eagerly populated.
		Resource loadedResource = null;
		for (java.util.Iterator<?> tasks = loaded.getTaskOutlineIterator(); tasks.hasNext() && loadedResource == null;) {
			Object value = tasks.next();
			if (value instanceof NormalTask task && !task.getAssignments().isEmpty()) {
				Object assignment = task.getAssignments().get(0);
				if (assignment instanceof com.microproject.model.assignment.Assignment a)
					loadedResource = a.getResource();
			}
		}
		org.junit.jupiter.api.Assertions.assertNotNull(loadedResource, "restored task assignment must reference a resource");
		CriticalChainService.Analysis reanalyzed = loadedService.preview(loaded, java.util.List.of(loadedResource), restored);
		org.junit.jupiter.api.Assertions.assertFalse(reanalyzed.criticalTaskIds().isEmpty());
		org.junit.jupiter.api.Assertions.assertTrue(reanalyzed.projectBuffer().plannedMillis() >= 0L);
		// CCPM Apply -> Save -> Reload -> Clear must remove only the document-scoped
		// CCPM projection and restore the ordinary schedule state.
		loadedService.clear(loaded);
		org.junit.jupiter.api.Assertions.assertNull(loadedService.findSettings(loaded));
		org.junit.jupiter.api.Assertions.assertNull(loadedService.findBaseline(loaded));
		org.junit.jupiter.api.Assertions.assertNull(loadedService.findAnalysis(loaded));
		org.junit.jupiter.api.Assertions.assertTrue(loaded.getTaskOutlineIterator().hasNext(),
			"clearing CCPM must retain the reloaded task document");
	}

	@Test
	void mpoRoundTripKeepsTheAllResourceScopeOfAnEmptyCcpmSelection() throws Exception {
		// #2344: the CCPM dialog previews an empty resource selection as all
		// resources; Apply, Undo/Redo and the saved baseline must keep that scope.
		Project original = projectForRoundTrip();
		NormalTask first = (NormalTask) firstTask(original);
		NormalTask second = (NormalTask) original.createLocalTaskNode(null).getImpl();
		second.setName("Second mpo task");
		assignPositiveUniqueIds(original);
		Resource resource = original.getResourcePool().newResourceInstance();
		resource.setName("Shared engineer");
		AssignmentService.getInstance().newAssignment(first, resource, 1D, 0L, null, false);
		AssignmentService.getInstance().newAssignment(second, resource, 1D, 0L, null, false);
		original.recalculate();
		long firstStart = first.getStart();
		long secondStart = second.getStart();
		org.junit.jupiter.api.Assertions.assertEquals(firstStart, secondStart, "fixture tasks must start together");

		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.settings(original);
		settings.setEnabled(true);
		settings.setLevelAssignments(false);
		CriticalChainService.Analysis preview = service.preview(original, null, settings);
		org.junit.jupiter.api.Assertions.assertFalse(preview.levelingPlan().changes().isEmpty(), "preview must level the overallocation");
		CriticalChainService.Analysis applied = service.apply(original, java.util.List.of(), settings);
		long leveledSecond = second.getStart();
		org.junit.jupiter.api.Assertions.assertTrue(leveledSecond > firstStart, "apply must move the overlapping task");
		org.junit.jupiter.api.Assertions.assertEquals(preview.resourcePredecessors(), applied.resourcePredecessors());
		CriticalChainService.Baseline baseline = service.findBaseline(original);
		org.junit.jupiter.api.Assertions.assertTrue(baseline.allResources());
		org.junit.jupiter.api.Assertions.assertTrue(baseline.resourceIds().isEmpty());
		original.getUndoController().undo();
		org.junit.jupiter.api.Assertions.assertEquals(secondStart, second.getStart());
		org.junit.jupiter.api.Assertions.assertNull(service.findBaseline(original));
		original.getUndoController().redo();
		org.junit.jupiter.api.Assertions.assertEquals(leveledSecond, second.getStart());
		org.junit.jupiter.api.Assertions.assertEquals(baseline, service.findBaseline(original));

		File mpo = File.createTempFile("mpo-ccpm-empty-scope", ".mpo");
		mpo.deleteOnExit();
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(mpo.getAbsolutePath());
		writer.setProject(original);
		writer.exportFile();

		Project loaded = load(mpo);
		CriticalChainService loadedService = new CriticalChainService();
		CriticalChainService.Baseline restored = loadedService.findBaseline(loaded);
		org.junit.jupiter.api.Assertions.assertNotNull(restored);
		org.junit.jupiter.api.Assertions.assertTrue(restored.allResources(), "reload must keep the all-resource scope");
		org.junit.jupiter.api.Assertions.assertTrue(restored.resourceIds().isEmpty());
		org.junit.jupiter.api.Assertions.assertEquals(baseline.criticalTaskIds(), restored.criticalTaskIds());
		java.util.Map<Long, Long> starts = new java.util.HashMap<>();
		for (java.util.Iterator<?> tasks = loaded.getTaskOutlineIterator(); tasks.hasNext();) {
			if (tasks.next() instanceof NormalTask task) starts.put(Long.valueOf(task.getUniqueId()), Long.valueOf(task.getStart()));
		}
		org.junit.jupiter.api.Assertions.assertEquals(Long.valueOf(firstStart), starts.get(Long.valueOf(first.getUniqueId())));
		org.junit.jupiter.api.Assertions.assertEquals(Long.valueOf(leveledSecond), starts.get(Long.valueOf(second.getUniqueId())));
		// The read-only CCPM surfaces re-analyze the baseline's scope; the reloaded
		// document must see the same leveled schedule as before saving.
		CriticalChainService.Analysis saved = service.analysis(original);
		CriticalChainService.Analysis reanalyzed = loadedService.analysis(loaded);
		org.junit.jupiter.api.Assertions.assertNotNull(reanalyzed);
		org.junit.jupiter.api.Assertions.assertTrue(reanalyzed.levelingPlan().changes().isEmpty(), "reloaded schedule is already leveled");
		org.junit.jupiter.api.Assertions.assertEquals(saved.resourcePredecessors(), reanalyzed.resourcePredecessors());
		org.junit.jupiter.api.Assertions.assertEquals(saved.criticalTaskIds(), reanalyzed.criticalTaskIds());
		org.junit.jupiter.api.Assertions.assertEquals(saved.projectBufferMillis(), reanalyzed.projectBufferMillis());
	}

	/**
	 * Exercises the complete user-facing path on a real legacy ProjectLibre sample:
	 * load POD, apply CCPM, save as MPO, reload, and preview the restored chain.
	 * This guards against the synthetic fixture hiding importer/exporter differences
	 * in task hierarchies, calendars, and resource assignments.
	 */
	@Test
	void realPodSampleCanBeConvertedToMpoAndReanalyzedWithCcpm() throws Exception {
		File source = findSample("June_1_sample.pod");
		Project original = loadPod(source);
		List<Resource> selected = new ArrayList<>();
		selected.addAll(original.getResourcePool().getResourceList());
		org.junit.jupiter.api.Assertions.assertFalse(selected.isEmpty(), "sample must contain resources");

		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.settings(original);
		settings.setEnabled(true);
		settings.setBufferFraction(0.25D);
		CriticalChainService.Analysis applied = service.apply(original, selected, settings);
		org.junit.jupiter.api.Assertions.assertFalse(applied.criticalTaskIds().isEmpty(), "sample CCPM chain must not be empty");

		File mpo = File.createTempFile("sample-ccpm", ".mpo");
		mpo.deleteOnExit();
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(mpo.getAbsolutePath());
		writer.setProject(original);
		writer.exportFile();

		Project restored = load(mpo);
		CriticalChainService.Settings restoredSettings = service.findSettings(restored);
		org.junit.jupiter.api.Assertions.assertNotNull(restoredSettings);
		org.junit.jupiter.api.Assertions.assertTrue(restoredSettings.isEnabled());
		org.junit.jupiter.api.Assertions.assertNotNull(service.findBaseline(restored));
		List<Resource> restoredResources = new ArrayList<>();
		restoredResources.addAll(restored.getResourcePool().getResourceList());
		CriticalChainService.Analysis reanalyzed = service.preview(restored, restoredResources, restoredSettings);
		org.junit.jupiter.api.Assertions.assertFalse(reanalyzed.criticalTaskIds().isEmpty());
	}

	@Test
	void mpoPreservesUnknownExtensionsOnRoundTrip() throws Exception {
		Project project = projectForRoundTrip();
		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		MpoFileImporter writer = new MpoFileImporter();
		writer.saveProject(project, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		byte[] extension = "opaque extension".getBytes(StandardCharsets.UTF_8);
		entries.put("vendor/example.json", extension);
		ByteArrayOutputStream input = zip(entries);

		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project loaded = load(reader, new ByteArrayInputStream(input.toByteArray()));
		ByteArrayOutputStream roundTrip = new ByteArrayOutputStream();
		writer.saveProject(loaded, roundTrip);

		org.junit.jupiter.api.Assertions.assertArrayEquals(extension, readEntries(roundTrip.toByteArray()).get("vendor/example.json"));
	}

	@Test
	void mpoSessionsCoordinateTaskLocksThroughTheSharedSidecar() throws Exception {
		Project original = projectForRoundTrip();
		File mpo = File.createTempFile("mpo-collaboration", ".mpo");
		mpo.deleteOnExit();
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(mpo.getAbsolutePath());
		writer.setProject(original);
		writer.exportFile();
		Project first = load(mpo);
		Project second = load(mpo);
		CollaborationSession alice = CollaborationSession.create(first, mpo.getAbsolutePath(), "alice");
		CollaborationSession bob = CollaborationSession.create(second, mpo.getAbsolutePath(), "bob");
		org.junit.jupiter.api.Assertions.assertNotNull(alice);
		org.junit.jupiter.api.Assertions.assertNotNull(bob);
		alice.start();
		bob.start();
		try {
			org.junit.jupiter.api.Assertions.assertTrue(alice.tryAcquireTaskLock(firstTask(first)));
			org.junit.jupiter.api.Assertions.assertFalse(bob.tryAcquireTaskLock(firstTask(second)));
			alice.stop();
			org.junit.jupiter.api.Assertions.assertTrue(bob.tryAcquireTaskLock(firstTask(second)));
		} finally {
			alice.stop();
			bob.stop();
		}
	}

	@Test
	void mpoRoundTripPreservesTaskAndBaselineDurationMillisUnitAndText() throws Exception {
		// A baseline saved while the unit is the project default is re-imported through MSPDI with that
		// default made explicit in the unit bits. The encoded long may differ, but the milliseconds, the
		// effective unit, the formatted text and the exported MSPDI/MPP duration must not.
		for (int enteredIn : new int[] { com.microproject.datatype.TimeUnit.DAYS, com.microproject.datatype.TimeUnit.HOURS }) {
			Project original = projectForRoundTrip();
			com.microproject.datatype.DurationDefaults defaults = new com.microproject.datatype.DurationDefaults(480.0D,
				2400.0D, 20.0D, enteredIn, com.microproject.datatype.TimeUnit.HOURS);
			original.setDurationDefaults(defaults);
			NormalTask task = (NormalTask) firstTask(original);
			task.setDuration(8L * 60L * 60L * 1000L);
			original.recalculate();
			task.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE));
			task.saveCurrentToSnapshot(Integer.valueOf(10));
			Project reopened = loadFromBytes(saveProjectBytes(original));
			NormalTask restored = (NormalTask) firstTask(reopened);
			assertEquals(defaults, reopened.getDurationDefaults());

			com.microproject.field.FieldContext liveContext = new com.microproject.field.FieldContext();
			liveContext.setDurationDefaultsResolver(original::getDurationDefaults);
			com.microproject.field.FieldContext restoredContext = new com.microproject.field.FieldContext();
			restoredContext.setDurationDefaultsResolver(reopened::getDurationDefaults);
			assertEquals(task.getDuration(), restored.getDuration(), "current encoded duration");
			com.microproject.field.Field duration = com.microproject.configuration.Configuration.getFieldFromId("Field.duration");
			assertEquals(duration.getText(task, liveContext), duration.getText(restored, restoredContext));
			for (int slot : new int[] { 0, 10 }) {
				String id = "Field.baseline" + (slot == 0 ? "" : Integer.toString(slot)) + "Duration";
				com.microproject.field.Field field = com.microproject.configuration.Configuration.getFieldFromId(id);
				long live = task.getBaselineDuration(slot);
				long back = restored.getBaselineDuration(slot);
				String label = " slot " + slot + " entered-in " + enteredIn;
				assertEquals(com.microproject.datatype.Duration.millis(live), com.microproject.datatype.Duration.millis(back),
					"baseline milliseconds" + label);
				assertEquals(com.microproject.datatype.Duration.getType(live) == com.microproject.datatype.TimeUnit.NONE
					? enteredIn : com.microproject.datatype.Duration.getType(live),
					com.microproject.datatype.Duration.getType(back), "baseline effective unit" + label);
				assertEquals(field.getText(task, liveContext), field.getText(restored, restoredContext),
					"formatted baseline duration" + label);
				org.mpxj.Duration liveExport = com.microproject.exchange.serialize.MPXConverter.toMPXDuration(live, defaults);
				org.mpxj.Duration backExport = com.microproject.exchange.serialize.MPXConverter.toMPXDuration(back, defaults);
				assertEquals(liveExport, backExport, "exported baseline duration" + label);
			}
		}
	}

	/** Sets the schedule origin used by MPO round-trip date assertions. */
	private static void setProjectStart(Project project, long start) {
		project.setStart(start);
		project.setStartConstraint(start);
	}

	private static Project projectWithIsolatedCalendar() {
		Project project = projectForRoundTrip();
		var shared = (com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar();
		project.setWorkCalendar(shared.makeScratchCopy());
		return project;
	}

	private static Project projectForRoundTrip() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("mpo-test", undo), undo);
		project.initialize(false, false);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Mpo task");
		return project;
	}

	@Test
	void civilFinishMpoPreservesChosenDayWithoutChangingTheExclusiveMidnight() throws Exception {
		var original = projectForRoundTrip();
		var marker = midnightFinish(original);
		var reopened = load(writeTempMpo(original));
		assertEquals(marker.anchor(), reopened.getFinishDate());
		assertEquals(marker, reopened.getCivilFinishDay());
		reopened.setFinishDate(marker.anchor());
		var explicit = load(writeTempMpo(reopened));
		assertEquals(marker.anchor(), explicit.getFinishDate());
		assertNull(explicit.getCivilFinishDay());
	}

	@Test
	void civilFinishMpoPreservesIndependentEditsAndRefusesPeerFinishChange(
			@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
		var initial = projectForRoundTrip();
		var marker = midnightFinish(initial);
		firstTask(initial).setUniqueId(41L);
		Task second = initial.createScriptedTask();
		second.setName("Independent");
		second.setUniqueId(43L);
		var path = directory.resolve("civil-finish.mpo");
		saveExternalModel(initial, path);
		var local = load(path.toFile());
		var remote = load(path.toFile());
		local.findByUniqueId(41L).setNotes("local note");
		remote.findByUniqueId(43L).setName("remote rename");
		saveExternalModel(remote, path);
		saveExternalModel(local, path);
		var merged = load(path.toFile());
		assertEquals(marker, merged.getCivilFinishDay());
		assertEquals("local note", merged.findByUniqueId(41L).getNotes());
		assertEquals("remote rename", merged.findByUniqueId(43L).getName());
		var stale = load(path.toFile());
		merged.setFinishDate(marker.anchor() + 24L * 3_600_000);
		saveExternalModel(merged, path);
		stale.findByUniqueId(41L).setNotes("late local note");
		byte[] canonical = Files.readAllBytes(path);
		long canonicalAnchor = merged.getFinishDate();
		var conflict = assertThrows(MpoConflictRecoveryException.class, () -> saveExternalModel(stale, path));
		assertFalse(conflict.conflicts().isEmpty(), "a competing finish is a named data conflict");
		var recovery = conflict.recoveryCopy();
		assertNotEquals(path.toAbsolutePath(), recovery.toAbsolutePath());
		assertEquals(path.toAbsolutePath().getParent(), recovery.toAbsolutePath().getParent());
		assertTrue(Files.isRegularFile(recovery), "the refused local edit must be recoverable");
		assertArrayEquals(canonical, Files.readAllBytes(path), "canonical archive must be untouched");
		var canonicalProject = load(path.toFile());
		assertEquals(canonicalAnchor, canonicalProject.getFinishDate());
		assertNull(canonicalProject.getCivilFinishDay());
		var recovered = load(recovery.toFile());
		assertEquals("late local note", recovered.findByUniqueId(41L).getNotes());
		assertEquals(marker.anchor(), recovered.getFinishDate());
		assertEquals(marker, recovered.getCivilFinishDay());
	}

	@Test
	void civilFinishFingerprintIgnoresSerializerClockButNotAnActualEdit() throws Exception {
		Project original = projectForRoundTrip();
		var marker = midnightFinish(original);
		var meta = new MpoDocumentMetadata("civil-clock-test", 1L, "clock", null, 0L, 0L, Map.of(),
			original.getProgressLineSettings());
		var first = "<Project><CurrentDate>2030-08-01T09:00:00</CurrentDate><Name>A</Name></Project>"
			.getBytes(StandardCharsets.UTF_8);
		var later = "<Project><CurrentDate>2030-08-01T09:00:01</CurrentDate><Name>A</Name></Project>"
			.getBytes(StandardCharsets.UTF_8);
		var renamed = "<Project><CurrentDate>2030-08-01T09:00:01</CurrentDate><Name>B</Name></Project>"
			.getBytes(StandardCharsets.UTF_8);
		byte[] firstMarker = MpoCivilFinishDay.capture(original, first);
		byte[] laterMarker = MpoCivilFinishDay.capture(original, later);
		assertFalse(java.util.Arrays.equals(firstMarker, laterMarker), "archive witnesses must reflect exact XML");
		byte[] settings = new byte[0];
		String capture = MpoFileImporter.fingerprint(first, Map.of(MpoCivilFinishDay.ENTRY, firstMarker), meta, settings);
		assertEquals(capture, MpoFileImporter.fingerprint(later, Map.of(MpoCivilFinishDay.ENTRY, laterMarker), meta, settings));
		assertNotEquals(capture, MpoFileImporter.fingerprint(renamed,
			Map.of(MpoCivilFinishDay.ENTRY, MpoCivilFinishDay.capture(original, renamed)), meta, settings));
		original.setFinishDate(marker.anchor());
		assertEquals(marker.anchor(), original.getFinishDate());
		assertNull(original.getCivilFinishDay());
		assertNotEquals(capture, MpoFileImporter.fingerprint(later, Map.of(), meta, settings),
			"changing a date-only midnight to explicit midnight is a real edit");
	}

	@Test
	void civilFinishSidecarDiscardsLegacyWriterWitnessAfterContentChanges() throws Exception {
		var original = projectForRoundTrip();
		midnightFinish(original);
		var before = "<untouched/>".getBytes(StandardCharsets.UTF_8);
		var bytes = MpoCivilFinishDay.capture(original, before);
		assertTrue(MpoCivilFinishDay.matchesProjection(bytes, before));
		var changed = "<rewritten/>".getBytes(StandardCharsets.UTF_8);
		assertFalse(MpoCivilFinishDay.matchesProjection(bytes, changed));
		MpoCivilFinishDay.restore(original, bytes, changed);
		assertNull(original.getCivilFinishDay());
	}

	private static Project.CivilFinishDay midnightFinish(Project project) throws Exception {
		var zone = java.time.ZoneOffset.UTC; // project-model wall time, not the JVM zone
		var day = java.time.LocalDate.parse("2030-08-07");
		var anchor = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
		var calendar = ((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).makeScratchCopy();
		var exception = new com.microproject.model.calendar.WorkDay(day.atStartOfDay(zone).toInstant().toEpochMilli());
		var hours = new com.microproject.model.calendar.WorkingHours();
		hours.setInterval(0, 18 * 3_600_000, 0);
		exception.setWorkingHours(hours);
		calendar.addOrReplaceException(exception);
		project.setWorkCalendar(calendar);
		project.setForward(false);
		var marker = new Project.CivilFinishDay(day, zone, anchor);
		project.setFinishDate(anchor, marker);
		assertEquals(anchor, project.getFinishDate());
		assertEquals(marker, project.getCivilFinishDay());
		return marker;
	}

	@Test
	void taskSchedulingModeSurvivesMpoRoundTrip() throws Exception {
		Project original = projectForRoundTrip();
		com.microproject.model.task.Task task = firstTask(original);
		task.setManuallyScheduled(true);
		Project restored = load(writeTempMpo(original));
		assertTrue(firstTask(restored).isManuallyScheduled(),
				"MPO reload must preserve the task scheduling mode");
	}

	@Test
	void successfulManualModeChangeSurvivesUndoRedoAndMpoRecalculation() throws Exception {
		Project original = projectForRoundTrip();
		Task task = firstTask(original);
		long projectStart = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		original.setStartDate(projectStart);
		((NormalTask) task).setDuration(8L * 60L * 60L * 1000L);
		original.recalculate();
		long expectedStart = task.getStart();
		long expectedFinish = task.getEnd();

		TaskModeService.Result result = new TaskModeService().apply(
				List.of(task), TaskModeService.Mode.MANUAL);
		assertTrue(result.manual());
		assertTrue(task.isManuallyScheduled());
		assertEquals(expectedStart, task.getManualStart());
		assertEquals(expectedFinish, task.getManualFinish());
		result.change().undo();
		assertFalse(task.isManuallyScheduled());
		result.change().redo();
		assertTrue(task.isManuallyScheduled());
		assertEquals(expectedStart, task.getManualStart());
		assertEquals(expectedFinish, task.getManualFinish());

		Project reopened = loadFromBytes(saveProjectBytes(original));
		reopened.recalculate();
		Task restored = firstTask(reopened);
		assertTrue(restored.isManuallyScheduled());
		assertEquals(expectedStart, restored.getManualStart());
		assertEquals(expectedFinish, restored.getManualFinish());
		assertEquals(expectedStart, restored.getStart());
		assertEquals(expectedFinish, restored.getEnd());
	}

	@Test
	void selectedBaseline10OverwriteSurvivesMpoRoundTripWithoutChangingOtherSlotsOrTasks() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask selected = (NormalTask) firstTask(original);
		selected.setName("Selected Baseline 10 task");
		NormalTask outside = new NormalTask(original);
		outside.setName("Outside selection");
		original.connectTask(outside);
		original.addToDefaultOutline(null, NodeFactory.getInstance().createNode(outside));
		long start = original.getStartDate();
		selected.setStart(start);
		selected.setDuration(8L * 60L * 60L * 1000L);
		outside.setStart(start + 2L * 24L * 60L * 60L * 1000L);
		outside.setDuration(8L * 60L * 60L * 1000L);
		Integer baseline0 = Integer.valueOf(Snapshottable.BASELINE);
		Integer baseline1 = Integer.valueOf(Snapshottable.BASELINE_1);
		Integer baseline10 = Integer.valueOf(Snapshottable.BASELINE_10);
		selected.saveCurrentToSnapshot(baseline0);
		selected.saveCurrentToSnapshot(baseline1);
		selected.saveCurrentToSnapshot(baseline10);
		outside.saveCurrentToSnapshot(baseline10);
		long baseline0Start = selected.getBaselineStart(Snapshottable.BASELINE);
		long baseline1Start = selected.getBaselineStart(Snapshottable.BASELINE_1);
		long replacementStart = start + 4L * 24L * 60L * 60L * 1000L;
		selected.setStart(replacementStart);
		selected.setDuration(16L * 60L * 60L * 1000L);
		selected.setFixedCost(125.0d);
		long outsideBaseline10Start = outside.getBaselineStart(Snapshottable.BASELINE_10);
		long outsideCurrentStart = outside.getStart();

		original.saveCurrentToSnapshot(baseline10, false, List.of(selected));
		long selectedBaseline10Start = selected.getBaselineStart(Snapshottable.BASELINE_10);
		double selectedBaseline10Cost = selected.getBaselineCost(Snapshottable.BASELINE_10);
		Project reopened = loadFromBytes(saveProjectBytes(original));
		NormalTask restoredSelected = (NormalTask) findByName(reopened, "Selected Baseline 10 task");
		NormalTask restoredOutside = (NormalTask) findByName(reopened, "Outside selection");
		assertEquals(selectedBaseline10Start, restoredSelected.getBaselineStart(Snapshottable.BASELINE_10));
		assertEquals(selectedBaseline10Cost, restoredSelected.getBaselineCost(Snapshottable.BASELINE_10), 0.00001d);
		assertEquals(baseline0Start, restoredSelected.getBaselineStart(Snapshottable.BASELINE));
		assertEquals(baseline1Start, restoredSelected.getBaselineStart(Snapshottable.BASELINE_1));
		assertEquals(outsideBaseline10Start, restoredOutside.getBaselineStart(Snapshottable.BASELINE_10));
		assertEquals(outsideCurrentStart, restoredOutside.getStart());
	}

	@Test
	void failedBaselineOverwriteRollbackSurvivesMpoRoundTrip() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask existing = (NormalTask) firstTask(original);
		existing.setName("Existing baseline");
		java.util.concurrent.atomic.AtomicBoolean failOnce = new java.util.concurrent.atomic.AtomicBoolean();
		RuntimeException injected = new IllegalStateException("injected baseline overwrite failure");
		NormalTask failing = new NormalTask(original) {
			@Override public void saveCurrentToSnapshot(Object snapshotId) {
				super.saveCurrentToSnapshot(snapshotId);
				if (failOnce.compareAndSet(true, false)) throw injected;
			}
		};
		failing.setName("Previously unbaselined task");
		original.connectTask(failing);
		original.addToDefaultOutline(null, NodeFactory.getInstance().createNode(failing));
		Resource resource = original.getResourcePool().newResourceInstance();
		resource.getStandardRate().setValue(10.0d);
		Assignment assignment = AssignmentService.getInstance()
			.newAssignment(existing, resource, 1.0d, 0L, this);
		Integer slot = Integer.valueOf(Snapshottable.BASELINE_1);
		existing.saveCurrentToSnapshot(slot);
		long priorStart = existing.getBaselineStart(Snapshottable.BASELINE_1);
		Assignment.BaselineValues imported = new Assignment.BaselineValues(priorStart,
			Long.valueOf(existing.getBaselineFinish(Snapshottable.BASELINE_1)), Long.valueOf(1_800_000L));
		assignment.importBaselineValues(Snapshottable.BASELINE_1,
			imported.start(), imported.finish(), imported.work());
		double priorCost = assignment.getBaselineCost(Snapshottable.BASELINE_1, null);
		double priorTaskCost = existing.getBaselineCost(Snapshottable.BASELINE_1);
		failOnce.set(true);

		assertSame(injected, assertThrows(RuntimeException.class,
			() -> original.saveCurrentToSnapshot(slot, false, List.of(existing, failing))));
		assertNull(failing.getSnapshot(slot));
		assertEquals(imported, assignment.getBaselineValues(Snapshottable.BASELINE_1));
		assertEquals(imported, assignment.getImportedBaselineValues(Snapshottable.BASELINE_1));
		assertEquals(priorCost, assignment.getBaselineCost(Snapshottable.BASELINE_1, null));

		Project reopened = loadFromBytes(saveProjectBytes(original));
		NormalTask restoredExisting = (NormalTask) findByName(reopened, "Existing baseline");
		NormalTask restoredFailing = (NormalTask) findByName(reopened, "Previously unbaselined task");
		Assignment restoredAssignment = (Assignment) restoredExisting.getAssignments().iterator().next();
		assertNotNull(restoredExisting.getSnapshot(slot), "the pre-failure baseline slot must survive reload");
		assertEquals(priorStart, restoredExisting.getBaselineStart(Snapshottable.BASELINE_1));
		assertEquals(priorTaskCost, restoredExisting.getBaselineCost(Snapshottable.BASELINE_1), 0.00001d);
		assertEquals(imported, restoredAssignment.getBaselineValues(Snapshottable.BASELINE_1));
		assertEquals(priorCost, restoredAssignment.getBaselineCost(Snapshottable.BASELINE_1, null), 0.00001d);
		assertNull(restoredFailing.getSnapshot(slot));
	}

	@Test
	void clearingAssignmentLevelingAfterMpoReloadPreservesManualAssignmentDelay() throws Exception {
		// Document-derived MSPDI contract: Assignment Delay is waiting time after the
		// task start, while Assignment LevelingDelay is the leveler-imposed offset.
		// Both are independent fields and must not be folded together on import.
		// https://learn.microsoft.com/en-us/office-project/xml-data-interchange/delay-element?view=project-client-2016
		// https://learn.microsoft.com/en-us/office-project/xml-data-interchange/levelingdelay-element?view=project-client-2016
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		long fixtureStart = java.time.Instant.parse("2025-01-06T08:00:00Z").toEpochMilli();
		original.setStartDate(fixtureStart);
		task.getCurrentSchedule().setStart(fixtureStart);
		task.getCurrentSchedule().setFinish(fixtureStart + 2L * 24L * 60L * 60L * 1000L);
		task.getCurrentSchedule().setRawDuration(8L * 60L * 60L * 1000L);
		Resource resource = original.getResourcePool().newResourceInstance();
		resource.setStandardRate(new com.microproject.datatype.Rate(
			80D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
			com.microproject.datatype.TimeUnit.HOURS));
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		assignment.setWork(8L * 60L * 60L * 1000L, null);
		long manualDelay = com.microproject.datatype.Duration.millis(3L * 60L * 60L * 1000L);
		long levelingDelay = com.microproject.datatype.Duration.millis(60L * 60L * 1000L);
		assignment.setDelay(manualDelay);
		assignment.setLevelingDelay(levelingDelay);
		original.recalculate();
		long expectedTaskStart = task.getStart();
		long expectedTaskFinish = task.getEnd();
		long expectedAssignmentStart = assignment.getStart();
		long expectedAssignmentFinish = assignment.getFinish();
		long expectedAssignmentWork = assignment.getWork(null);
		double expectedAssignmentCost = assignment.getCost(null);
		assertEquals(fixtureStart, expectedTaskStart,
			"the deterministic fixture starts at its explicit task date");
		assertEquals(expectedAssignmentFinish, expectedTaskFinish,
			"the deterministic task finish follows its sole assignment's work projection");
		assertEquals(8L * 60L * 60L * 1000L, expectedAssignmentWork,
			"the source fixture contributes eight hours of work");
		assertEquals(640D, expectedAssignmentCost, 0.0001D,
			"the source fixture contributes eight hours at the configured rate");
		assertEquals(assignment.getEffectiveWorkCalendar().add(expectedTaskStart,
			4L * 60L * 60L * 1000L, false), expectedAssignmentStart,
			"the assignment starts after the independent three-hour manual plus one-hour leveling delay");
		assertEquals(assignment.getEffectiveWorkCalendar().add(expectedAssignmentStart, expectedAssignmentWork, true),
			expectedAssignmentFinish, "the assignment finish follows its eight-hour work projection");
		assertEquals(3L * 60L * 60L * 1000L, com.microproject.datatype.Duration.millis(assignment.getDelay()),
			"the source assignment must keep manual delay independent from leveling delay");

		File initialMpo = writeTempMpo(original);
		byte[] mspdi = readEntries(Files.readAllBytes(initialMpo.toPath())).get(MpoFileImporter.PROJECT_ENTRY);
		String mspdiXml = new String(mspdi, StandardCharsets.UTF_8);
		assertTrue(mspdiXml.contains("<Delay>1800</Delay>"),
			"the MSPDI fixture must carry its independent 1800-tenths-of-a-minute manual Delay");
		assertTrue(mspdiXml.contains("<LevelingDelay>600</LevelingDelay>"),
			"the MSPDI fixture must carry its independent 600-tenths-of-a-minute LevelingDelay");
		Project externalMspdi = checkOpened(new com.microproject.exchange.mpx.MspImporter().importProject(
			new ByteArrayInputStream(mspdi), "xml", (progress, label) -> { }));
		Assignment externalAssignment = firstRealAssignment(externalMspdi);
		assertEquals(3L * 60L * 60L * 1000L,
			com.microproject.datatype.Duration.millis(externalAssignment.getDelay()),
			"ordinary MSPDI import must restore the published manual Delay field");
		assertEquals(60L * 60L * 1000L,
			com.microproject.datatype.Duration.millis(externalAssignment.getLevelingDelay()));
		assertEquals(expectedTaskStart, firstTask(externalMspdi).getStart(),
			"restoring independent delay fields must not shift the imported task start");
		assertEquals(expectedTaskFinish, firstTask(externalMspdi).getEnd(),
			"restoring independent delay fields must not shift the imported task finish");
		assertEquals(expectedAssignmentStart, externalAssignment.getStart(),
			"the imported assignment must retain its independently calculated start projection");
		assertEquals(expectedAssignmentFinish, externalAssignment.getFinish(),
			"the imported assignment must retain its independently calculated finish projection");
		assertEquals(expectedAssignmentWork, externalAssignment.getWork(null),
			"restoring delay fields must preserve the imported work projection");
		assertEquals(expectedAssignmentCost, externalAssignment.getCost(null), 0.0001D,
			"restoring delay fields must preserve the imported cost projection");

		Project restored = load(initialMpo);
		Assignment restoredAssignment = firstRealAssignment(restored);
		long manualDelayAfterReload = restoredAssignment.getDelay();
		assertEquals(3L * 60L * 60L * 1000L,
			com.microproject.datatype.Duration.millis(manualDelayAfterReload),
			"MPO reload must preserve the MSPDI manual Delay independently of LevelingDelay");
		assertEquals(60L * 60L * 1000L,
			com.microproject.datatype.Duration.millis(restoredAssignment.getLevelingDelay()));
		assertEquals(expectedTaskStart, firstTask(restored).getStart());
		assertEquals(expectedTaskFinish, firstTask(restored).getEnd());
		assertEquals(expectedAssignmentStart, restoredAssignment.getStart());
		assertEquals(expectedAssignmentFinish, restoredAssignment.getFinish());
		assertEquals(expectedAssignmentWork, restoredAssignment.getWork(null));
		assertEquals(expectedAssignmentCost, restoredAssignment.getCost(null), 0.0001D);

		new ResourceLevelingService().clear(restored);
		assertEquals(manualDelayAfterReload, restoredAssignment.getDelay(),
			"Clear removes generated leveling delay but preserves independent manual assignment delay");
		assertEquals(0L, com.microproject.datatype.Duration.millis(restoredAssignment.getLevelingDelay()));
		assertEquals(restoredAssignment.getEffectiveWorkCalendar().add(expectedTaskStart,
			3L * 60L * 60L * 1000L, false), restoredAssignment.getStart(),
			"Clear retains the three-hour manual assignment start offset");

		Project clearedReload = load(writeTempMpo(restored));
		Assignment reloadedAssignment = firstRealAssignment(clearedReload);
		NormalTask clearedTask = (NormalTask) firstTask(clearedReload);
		assertEquals(manualDelayAfterReload, reloadedAssignment.getDelay(),
			"MPO save/reload after Clear retains the saved manual assignment delay");
		assertEquals(0L, com.microproject.datatype.Duration.millis(reloadedAssignment.getLevelingDelay()));
		assertEquals(expectedTaskStart, clearedTask.getStart());
		assertEquals(reloadedAssignment.getEffectiveWorkCalendar().add(expectedTaskStart,
			3L * 60L * 60L * 1000L, false), reloadedAssignment.getStart());
		assertEquals(reloadedAssignment.getEffectiveWorkCalendar().add(reloadedAssignment.getStart(),
			expectedAssignmentWork, false), reloadedAssignment.getFinish());
		assertEquals(expectedAssignmentWork, reloadedAssignment.getWork(null));
		assertEquals(expectedAssignmentCost, reloadedAssignment.getCost(null), 0.0001D);
	}

	@Test
	void mpoRoundTripDoesNotDoubleCountAssignmentLevelingDelayWhenManualDelayIsAbsent() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		long fixtureStart = java.time.Instant.parse("2025-01-06T08:00:00Z").toEpochMilli();
		original.setStartDate(fixtureStart);
		task.getCurrentSchedule().setStart(fixtureStart);
		task.getCurrentSchedule().setFinish(fixtureStart + 2L * 24L * 60L * 60L * 1000L);
		task.getCurrentSchedule().setRawDuration(8L * 60L * 60L * 1000L);
		Resource resource = original.getResourcePool().newResourceInstance();
		resource.setName("Leveling-only resource");
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		assignment.setWork(8L * 60L * 60L * 1000L, null);
		assignment.setDelay(0L);
		assignment.setLevelingDelay(8L * 60L * 60L * 1000L);
		original.recalculate();
		long expectedTaskStart = task.getStart();
		long expectedAssignmentStart = assignment.getStart();
		assertEquals(fixtureStart, expectedTaskStart);
		assertEquals(assignment.getEffectiveWorkCalendar().add(expectedTaskStart,
			8L * 60L * 60L * 1000L, false), expectedAssignmentStart);

		File saved = writeTempMpo(original);
		String mspdiXml = new String(readEntries(Files.readAllBytes(saved.toPath()))
			.get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		assertTrue(mspdiXml.contains("<LevelingDelay>4800</LevelingDelay>"),
			"the fixture must serialize its eight-hour assignment LevelingDelay");
		assertFalse(mspdiXml.contains("<Delay>"), "the fixture must omit an independent manual assignment Delay");

		Project restoredProject = load(saved);
		Assignment restored = firstRealAssignment(restoredProject);
		assertEquals(0L, restored.getDelay(),
			"MPO import must not infer a manual delay from a start already explained by LevelingDelay");
		assertEquals(8L * 60L * 60L * 1000L, restored.getLevelingDelay());
		assertEquals(expectedTaskStart, firstTask(restoredProject).getStart());
		assertEquals(expectedAssignmentStart, restored.getStart(),
			"MPO reopen must not apply the leveling offset twice to the assignment start");
	}

	@Test
	void resourceSpreadsheetNameAndRateFieldsSurviveMpoRoundTrip() throws Exception {
		// Document-derived interoperability rule: the Resource scalar StandardRate is the
		// current-date rate when a rate table exists; RatesFrom/To delimit entries in
		// tables A-E, and StandardRateFormat 2 means per hour. Keep the raw scalar and
		// table values consistent. This follows Microsoft's XML schema documentation,
		// not an empirical MSP run:
		// https://learn.microsoft.com/en-us/office-project/xml-data-interchange/rate-element?view=project-client-2016
		// https://learn.microsoft.com/en-us/office-project/xml-data-interchange/standardrateformat-element?view=project-client-2016
		// https://learn.microsoft.com/en-us/office-project/xml-data-interchange/xml-schema-for-the-resources-element?view=project-client-2016
		Project original = projectForRoundTrip();
		ResourcePool pool = original.getResourcePool();
		pool.setLocal(true);
		pool.addProject(original);
		com.microproject.node.model.NodeModel resourceModel = pool.getResourceOutline();
		resourceModel.setUndoController(pool.getUndoController());
		Resource resource = pool.createScriptedResource();
		resource.setName("Initial Resource");
		AssignmentService.getInstance().newAssignment((NormalTask) firstTask(original), resource, 1.0D, 0L, this);
		com.microproject.node.Node resourceNode = resourceModel.search(resource);
		resourceModel.setFieldValue(com.microproject.configuration.Configuration.getFieldFromId("Field.name"),
			resourceNode, this, "Published Resource", null, com.microproject.node.model.NodeModel.NORMAL);
		resourceModel.setFieldValue(com.microproject.configuration.Configuration.getFieldFromId("Field.standardRate"),
			resourceNode, this, new com.microproject.datatype.Rate(
				137.5D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
				com.microproject.datatype.TimeUnit.HOURS), null,
			com.microproject.node.model.NodeModel.NORMAL);
		long futureEffectiveDate = Math.max(com.microproject.util.DateTime.midnightToday(), com.microproject.util.DateTime.dayFloor(original.getFinishDate()))
			+ java.time.Duration.ofDays(365).toMillis();
		com.microproject.model.costing.CostRate futureDefaultRate = (com.microproject.model.costing.CostRate)
			resource.getCostRateTable(0).newValueObject(futureEffectiveDate);
		futureDefaultRate.setStandardRate(new com.microproject.datatype.Rate(
			150.0D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
			com.microproject.datatype.TimeUnit.HOURS));
		com.microproject.model.costing.CostRate alternateTableDefault = (com.microproject.model.costing.CostRate)
			resource.getCostRateTable(1).getList().getFirst();
		alternateTableDefault.setStandardRate(new com.microproject.datatype.Rate(
			25.0D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
			com.microproject.datatype.TimeUnit.HOURS));
		alternateTableDefault.setOvertimeRate(new com.microproject.datatype.Rate(
			40.0D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
			com.microproject.datatype.TimeUnit.HOURS));
		alternateTableDefault.setCostPerUse(7.5D);
		com.microproject.model.costing.CostRate futureRate = (com.microproject.model.costing.CostRate)
			resource.getCostRateTable(1).newValueObject(futureEffectiveDate);
		futureRate.setStandardRate(new com.microproject.datatype.Rate(
			30.0D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
			com.microproject.datatype.TimeUnit.HOURS));
		futureRate.setOvertimeRate(new com.microproject.datatype.Rate(
			45.0D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
			com.microproject.datatype.TimeUnit.HOURS));
		futureRate.setCostPerUse(9.0D);
		assertEquals("Published Resource", resource.getName());
		double expectedInternalRate = 137.5D
			/ com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS);
		assertEquals(expectedInternalRate, resource.getStandardRate().getValue(), 0.0000001D);
		String displayedRate = com.microproject.datatype.RateFormat.getInstance(null, false, false, true)
			.format(resource.getStandardRate()).toString();
		assertTrue(displayedRate.contains("137.5"), displayedRate);

		byte[] bytes = saveMpo(original);
		String projectXml = new String(readEntries(bytes).get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		org.mpxj.Resource mpxResource = new org.mpxj.ProjectFile().addResource();
		com.microproject.exchange.serialize.MPXConverter.toMPXResource((com.microproject.model.resource.ResourceImpl) resource,
			mpxResource);
		assertEquals(com.microproject.exchange.serialize.MPXConverter.toMPXRate(resource.getStandardRate()),
			mpxResource.getStandardRate());
		assertTrue(projectXml.contains("<StandardRate>137.5</StandardRate>"), projectXml);
		assertTrue(projectXml.contains("<StandardRateFormat>2</StandardRateFormat>"), projectXml);
		assertTrue(projectXml.contains("<RateTable>0</RateTable>"), projectXml);
		assertTrue(projectXml.contains("<RateTable>1</RateTable>"), projectXml);
		Project restored = loadFromBytes(bytes);
		com.microproject.model.assignment.Assignment restoredAssignment =
			(com.microproject.model.assignment.Assignment) ((NormalTask) firstTask(restored)).getAssignments().iterator().next();
		Resource restoredResource = restoredAssignment.getResource();
		assertEquals("Published Resource", restoredResource.getName());
		assertEquals(expectedInternalRate, restoredResource.getStandardRate().getValue(), 0.0000001D,
			"MPO reload must restore the current-date A-table scalar from the source XML");
		assertEquals(displayedRate, com.microproject.datatype.RateFormat.getInstance(null, false, false, true)
			.format(restoredResource.getStandardRate()).toString());
		com.microproject.model.costing.CostRate restoredFutureDefault = (com.microproject.model.costing.CostRate)
			restoredResource.getCostRateTable(0).findActive(futureEffectiveDate);
		assertEquals(futureEffectiveDate, restoredFutureDefault.getEffectiveDate());
		assertEquals(150.0D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
			restoredFutureDefault.getStandardRate().getValue(), 0.0000001D,
			"applying the current-date scalar must preserve the future A-table interval");
		com.microproject.model.costing.CostRate restoredAlternateDefault = (com.microproject.model.costing.CostRate)
			restoredResource.getCostRateTable(1).getList().getFirst();
		assertEquals(25.0D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
			restoredAlternateDefault.getStandardRate().getValue(), 0.0000001D);
		assertEquals(40.0D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
			restoredAlternateDefault.getOvertimeRate().getValue(), 0.0000001D);
		assertEquals(7.5D, restoredAlternateDefault.getCostPerUse(), 0.0000001D);
		com.microproject.model.costing.CostRate restoredFutureRate = (com.microproject.model.costing.CostRate)
			restoredResource.getCostRateTable(1).findActive(futureEffectiveDate);
		assertEquals(futureEffectiveDate, restoredFutureRate.getEffectiveDate());
		assertEquals(30.0D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
			restoredFutureRate.getStandardRate().getValue(), 0.0000001D);
		assertEquals(45.0D / com.microproject.datatype.Duration.timeUnitFactor(com.microproject.datatype.TimeUnit.HOURS),
			restoredFutureRate.getOvertimeRate().getValue(), 0.0000001D);
		assertEquals(9.0D, restoredFutureRate.getCostPerUse(), 0.0000001D);
	}

	@Test
	void unassignedLeafTaskWorkAndScheduleSurviveMpoSaveReloadAndNoOpSave() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask unassigned = (NormalTask) firstTask(original);
		unassigned.setName("Unassigned leaf");
		long expectedUnassignedWork = 57_600_000L;
		long start = original.getStartDate();
		long finish = unassigned.getEffectiveWorkCalendar().add(start, expectedUnassignedWork, false);
		unassigned.getCurrentSchedule().setStart(start);
		unassigned.getCurrentSchedule().setFinish(finish);
		unassigned.getCurrentSchedule().setRawDuration(expectedUnassignedWork);
		unassigned.setFixedCost(17.5d);
		unassigned.restoreMpoUnassignedWork(expectedUnassignedWork);

		NormalTask assigned = (NormalTask) original.createLocalTaskNode(null).getImpl();
		assigned.setName("Assigned control");
		assigned.setDuration(2L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		Resource resource = original.getResourcePool().newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(assigned, resource, 1D, 0L, this);

		assertEquals(57_600_000L, unassigned.getWork(null), "fixture must reproduce the reported pre-save Work");
		long expectedUnassignedStart = unassigned.getStart();
		long expectedUnassignedFinish = unassigned.getEnd();
		long expectedUnassignedDuration = unassigned.getDurationMillis();
		long expectedAssignedWork = assigned.getWork(null);
		long expectedAssignmentWork = assignment.getWork(null);
		long expectedAssignedStart = assigned.getStart();
		long expectedAssignedFinish = assigned.getEnd();

		byte[] firstSave = saveProjectBytes(original);
		String exportedMspdi = new String(readEntries(firstSave).get(MpoFileImporter.PROJECT_ENTRY),
			StandardCharsets.UTF_8);
		int taskName = exportedMspdi.indexOf("<Name>Unassigned leaf</Name>");
		int taskStart = exportedMspdi.lastIndexOf("<Task>", taskName);
		int taskFinish = exportedMspdi.indexOf("</Task>", taskName) + "</Task>".length();
		String exportedTask = exportedMspdi.substring(taskStart, taskFinish);
		java.util.regex.Matcher values = java.util.regex.Pattern
			.compile("<(Work|Duration|Start|Finish|ResourceUID)>(.*?)</\\1>").matcher(exportedTask);
		List<String> exportedValues = new ArrayList<>();
		while (values.find()) exportedValues.add(values.group(1) + "=" + values.group(2));
		int assignmentStart = exportedMspdi.indexOf("<Assignment>");
		int assignmentFinish = exportedMspdi.indexOf("</Assignment>", assignmentStart) + "</Assignment>".length();
		String exportedAssignment = exportedMspdi.substring(assignmentStart, assignmentFinish);
		java.util.regex.Matcher assignmentValues = java.util.regex.Pattern
			.compile("<(Work|Start|Finish|ResourceUID)>(.*?)</\\1>").matcher(exportedAssignment);
		List<String> exportedAssignmentValues = new ArrayList<>();
		while (assignmentValues.find())
			exportedAssignmentValues.add(assignmentValues.group(1) + "=" + assignmentValues.group(2));
		Project restored = loadFromBytes(firstSave);
		NormalTask restoredUnassigned = (NormalTask) findByName(restored, "Unassigned leaf");
		NormalTask restoredAssigned = (NormalTask) findByName(restored, "Assigned control");
		assertEquals(expectedUnassignedWork, restoredUnassigned.getWork(null),
			"MPO reload must preserve implicit Work for an unassigned normal leaf; exported fields=" + exportedValues
				+ ", assigned control export=" + exportedAssignmentValues
				+ ", before Work/Duration/Start/Finish=" + expectedUnassignedWork + "/" + expectedUnassignedDuration
				+ "/" + expectedUnassignedStart + "/" + expectedUnassignedFinish + ", after Work/Duration/Start/Finish="
				+ restoredUnassigned.getWork(null) + "/" + restoredUnassigned.getDurationMillis() + "/"
				+ restoredUnassigned.getStart() + "/" + restoredUnassigned.getEnd()
				+ "; assigned control before Work/Duration/Start/Finish=" + expectedAssignedWork + "/"
				+ assigned.getDurationMillis() + "/" + expectedAssignedStart + "/" + expectedAssignedFinish
				+ ", after=" + restoredAssigned.getWork(null) + "/" + restoredAssigned.getDurationMillis() + "/"
				+ restoredAssigned.getStart() + "/" + restoredAssigned.getEnd());
		assertEquals(expectedUnassignedStart, restoredUnassigned.getStart());
		assertEquals(expectedUnassignedFinish, restoredUnassigned.getEnd());
		assertEquals(expectedUnassignedDuration, restoredUnassigned.getDurationMillis());
		assertEquals(expectedAssignedWork, restoredAssigned.getWork(null));
		assertEquals(expectedAssignmentWork,
			((Assignment) restoredAssigned.getAssignments().iterator().next()).getWork(null));
		assertEquals(expectedAssignedStart, restoredAssigned.getStart());
		assertEquals(expectedAssignedFinish, restoredAssigned.getEnd());

		Project noOpReload = loadFromBytes(saveProjectBytes(restored));
		NormalTask noOpUnassigned = (NormalTask) findByName(noOpReload, "Unassigned leaf");
		NormalTask noOpAssigned = (NormalTask) findByName(noOpReload, "Assigned control");
		assertEquals(expectedUnassignedWork, noOpUnassigned.getWork(null),
			"a no-op MPO resave must not drift implicit Work for an unassigned normal leaf");
		assertEquals(expectedUnassignedStart, noOpUnassigned.getStart());
		assertEquals(expectedUnassignedFinish, noOpUnassigned.getEnd());
		assertEquals(expectedUnassignedDuration, noOpUnassigned.getDurationMillis());
		assertEquals(expectedAssignedWork, noOpAssigned.getWork(null));
		assertEquals(expectedAssignmentWork,
			((Assignment) noOpAssigned.getAssignments().iterator().next()).getWork(null));
		assertEquals(expectedAssignedStart, noOpAssigned.getStart());
		assertEquals(expectedAssignedFinish, noOpAssigned.getEnd());
	}

	/**
	 * Provenance for #868 (document-derived compatibility decision, see
	 * https://support.microsoft.com/en-us/project/work-task-field): the Work field of a
	 * task is user-editable; MPXJ/MSPDI/MPP task Work is not imported (task Work derives
	 * from assignments), so the only production route producing an unassigned leaf whose
	 * Work differs from its duration-derived default is editing Work on the task itself
	 * (NormalTask.setWork). The value reached through that route must survive MPO
	 * save, reload and a no-op resave together with Duration, Start and Finish.
	 */
	@Test
	void unassignedLeafWorkEditedThroughTaskFieldSurvivesMpoRoundTrip() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		task.setName("Edited unassigned leaf");
		long defaultWork = task.getWork(null);
		long editedWork = defaultWork + 4L * 3_600_000L;
		task.setWork(editedWork);
		long work = task.getWork(null);
		long start = task.getStart();
		long finish = task.getEnd();
		long duration = task.getDurationMillis();
		assertNotEquals(defaultWork, work, "editing Work on an unassigned leaf must diverge from the default");

		Project restored = loadFromBytes(saveProjectBytes(original));
		NormalTask reloaded = (NormalTask) findByName(restored, "Edited unassigned leaf");
		assertEquals(work, reloaded.getWork(null));
		assertEquals(start, reloaded.getStart());
		assertEquals(finish, reloaded.getEnd());
		assertEquals(duration, reloaded.getDurationMillis());

		Project resaved = loadFromBytes(saveProjectBytes(restored));
		NormalTask again = (NormalTask) findByName(resaved, "Edited unassigned leaf");
		assertEquals(work, again.getWork(null));
		assertEquals(start, again.getStart());
		assertEquals(finish, again.getEnd());
		assertEquals(duration, again.getDurationMillis());
	}

	@Test
	void mpoTaskScheduleRejectsInvalidUnassignedWorkMetadata() throws Exception {
		Project original = projectForRoundTrip();
		Map<String, byte[]> saved = readEntries(saveProjectBytes(original));
		tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
		tools.jackson.databind.JsonNode source = mapper.readTree(saved.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		assertTrue(source.path("tasks").get(0).has("unassignedWork"),
			"unassigned normal leaf must serialize its MPO work extension");

		for (String invalid : List.of("-1", "1.5", "\"invalid\"", "null")) {
			Map<String, byte[]> malformed = new LinkedHashMap<>(saved);
			tools.jackson.databind.node.ObjectNode root = (tools.jackson.databind.node.ObjectNode)
				mapper.readTree(malformed.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
			((tools.jackson.databind.node.ObjectNode) root.path("tasks").get(0))
				.set("unassignedWork", mapper.readTree(invalid));
			malformed.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(root));
			updateEntryChecksum(malformed, MpoFileImporter.TASK_SCHEDULES_ENTRY);
			assertThrows(IOException.class, () -> readFromBytes(zip(malformed).toByteArray()),
				"invalid MPO unassigned work must fail to load: " + invalid);
		}

		NormalTask assigned = (NormalTask) original.createLocalTaskNode(null).getImpl();
		Resource resource = original.getResourcePool().newResourceInstance();
		AssignmentService.getInstance().newAssignment(assigned, resource, 1D, 0L, this);
		Map<String, byte[]> assignedMetadata = readEntries(saveProjectBytes(original));
		tools.jackson.databind.node.ObjectNode assignedRoot = (tools.jackson.databind.node.ObjectNode)
			mapper.readTree(assignedMetadata.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		for (tools.jackson.databind.JsonNode taskNode : assignedRoot.path("tasks"))
			((tools.jackson.databind.node.ObjectNode) taskNode).put("unassignedWork", 1L);
		assignedMetadata.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(assignedRoot));
		updateEntryChecksum(assignedMetadata, MpoFileImporter.TASK_SCHEDULES_ENTRY);
		assertThrows(IOException.class, () -> readFromBytes(zip(assignedMetadata).toByteArray()),
			"MPO unassigned work must not be applied to a task with a real assignment");

		Project hierarchy = projectForRoundTrip();
		NormalTask summary = (NormalTask) firstTask(hierarchy);
		NormalTask child = hierarchy.createScriptedTask();
		var model = hierarchy.getTaskModel();
		var summaryNode = model.search(summary);
		assertTrue(model.relocate(List.of(model.search(child)), summaryNode, 0,
			com.microproject.node.model.NodeModel.SILENT));
		summary.setWbsChildrenNodes(model.getHierarchy().getChildren(summaryNode));
		child.setWbsParent(summary);
		Map<String, byte[]> parentMetadata = readEntries(saveProjectBytes(hierarchy));
		tools.jackson.databind.node.ObjectNode parentRoot = (tools.jackson.databind.node.ObjectNode)
			mapper.readTree(parentMetadata.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		for (tools.jackson.databind.JsonNode taskNode : parentRoot.path("tasks"))
			((tools.jackson.databind.node.ObjectNode) taskNode).put("unassignedWork", 1L);
		parentMetadata.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(parentRoot));
		updateEntryChecksum(parentMetadata, MpoFileImporter.TASK_SCHEDULES_ENTRY);
		assertThrows(IOException.class, () -> readFromBytes(zip(parentMetadata).toByteArray()),
			"MPO unassigned work must not be applied to a WBS parent");
	}

	@Test
	void mpoWithoutUnassignedWorkExtensionLoadsWithLegacyComputedWork() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		task.setDuration(3L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		Map<String, byte[]> legacy = readEntries(saveProjectBytes(original));
		tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
		tools.jackson.databind.node.ObjectNode root = (tools.jackson.databind.node.ObjectNode)
			mapper.readTree(legacy.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		for (tools.jackson.databind.JsonNode taskNode : root.path("tasks"))
			((tools.jackson.databind.node.ObjectNode) taskNode).remove("unassignedWork");
		legacy.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(root));
		updateEntryChecksum(legacy, MpoFileImporter.TASK_SCHEDULES_ENTRY);

		Project restored = loadFromBytes(zip(legacy).toByteArray());
		assertEquals(28_800_000L, ((NormalTask) firstTask(restored)).getWork(null),
			"an older MPO without the additive field must keep the MSPDI task Work value it was saved with");
	}

	@Test
	void changingDurationClearsExplicitMpoWorkOverride() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(3L * day);
		long explicitWork = 6L * 3_600_000L;
		task.restoreMpoUnassignedWork(explicitWork);
		assertNotEquals(task.getDurationMillis(), explicitWork, "an unequal scalar must not be inferred as full-rate work");
		byte[] saved = saveProjectBytes(original);
		Project withOverride = loadFromBytes(saved);
		NormalTask restored = (NormalTask) firstTask(withOverride);
		long importedWork = restored.getWork(null);
		assertEquals(explicitWork, importedWork);

		Map<String, byte[]> legacy = readEntries(saved);
		tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
		tools.jackson.databind.node.ObjectNode root = (tools.jackson.databind.node.ObjectNode)
			mapper.readTree(legacy.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		for (tools.jackson.databind.JsonNode taskNode : root.path("tasks"))
			((tools.jackson.databind.node.ObjectNode) taskNode).remove("unassignedWork");
		legacy.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(root));
		updateEntryChecksum(legacy, MpoFileImporter.TASK_SCHEDULES_ENTRY);
		Project withoutOverride = loadFromBytes(zip(legacy).toByteArray());
		NormalTask legacyTask = (NormalTask) firstTask(withoutOverride);

		long newDuration = 2L * day;
		restored.setDuration(newDuration);
		legacyTask.setDuration(newDuration);
		assertEquals(legacyTask.getWork(null), restored.getWork(null),
			"an unequal scalar must keep the existing duration-edit behavior without changing legacy calculation");
		assertNotEquals(importedWork, restored.getWork(null),
			"a duration edit must clear the imported scalar Work override");
	}

	@Test
	void addingAndRemovingRealAssignmentClearsImportedUnassignedWorkOverride() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		task.setDuration(3L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		byte[] saved = saveProjectBytes(original);
		NormalTask restored = (NormalTask) firstTask(loadFromBytes(saved));

		Map<String, byte[]> legacy = readEntries(saved);
		tools.jackson.databind.ObjectMapper mapper = new tools.jackson.databind.ObjectMapper();
		tools.jackson.databind.node.ObjectNode root = (tools.jackson.databind.node.ObjectNode)
			mapper.readTree(legacy.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		for (tools.jackson.databind.JsonNode taskNode : root.path("tasks"))
			((tools.jackson.databind.node.ObjectNode) taskNode).remove("unassignedWork");
		legacy.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(root));
		updateEntryChecksum(legacy, MpoFileImporter.TASK_SCHEDULES_ENTRY);
		NormalTask legacyTask = (NormalTask) firstTask(loadFromBytes(zip(legacy).toByteArray()));

		Assignment added = AssignmentService.getInstance().newAssignment(restored,
			restored.getProject().getResourcePool().newResourceInstance(), 1D, 0L, this);
		added.setWork(28_800_000L, null);
		AssignmentService.getInstance().remove(added, this, true);
		Assignment legacyAdded = AssignmentService.getInstance().newAssignment(legacyTask,
			legacyTask.getProject().getResourcePool().newResourceInstance(), 1D, 0L, this);
		legacyAdded.setWork(28_800_000L, null);
		AssignmentService.getInstance().remove(legacyAdded, this, true);

		assertEquals(legacyTask.getWork(null), restored.getWork(null),
			"after a real assignment is added and removed, Work must match the legacy model without an MPO override");
		java.lang.reflect.Field importedWorkField = NormalTask.class.getDeclaredField("importedUnassignedWork");
		importedWorkField.setAccessible(true);
		assertNull(importedWorkField.get(restored),
			"adding and removing a real assignment must discard the imported scalar, even if its current value matches");
	}

	@Test
	void leafTaskPercentCompleteSurvivesMpoSaveReloadAndNoOpSave() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		task.setImportedPercentComplete(2D / 3D);

		Project restored = loadFromBytes(saveProjectBytes(original));
		assertEquals(2D / 3D, firstTask(restored).getPercentComplete(), 0D,
			"native MPO schedule metadata must retain fractional progress beyond MSPDI's integer percentage");

		Project noOpReload = loadFromBytes(saveProjectBytes(restored));
		assertEquals(2D / 3D, firstTask(noOpReload).getPercentComplete(), 0D,
			"a no-op MPO save must preserve the exact task percentage on the next reload");
	}

	@Test
	void mpoTaskScheduleWithoutPercentCompleteRetainsLegacyLoadBehavior() throws Exception {
		Project original = projectForRoundTrip();
		((NormalTask) firstTask(original)).setImportedPercentComplete(2D / 3D);
		Map<String, byte[]> legacy = readEntries(saveProjectBytes(original));
		String taskSchedules = new String(legacy.get(MpoFileImporter.TASK_SCHEDULES_ENTRY), StandardCharsets.UTF_8);
		String withoutPercent = taskSchedules.replaceAll(",\\\"percentComplete\\\":[^,}]+", "");
		assertNotEquals(taskSchedules, withoutPercent, "fixture must remove the additive native percent field");
		legacy.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, withoutPercent.getBytes(StandardCharsets.UTF_8));
		updateEntryChecksum(legacy, MpoFileImporter.TASK_SCHEDULES_ENTRY);

		Project restored = loadFromBytes(zip(legacy).toByteArray());
		assertTrue(Double.isFinite(firstTask(restored).getPercentComplete()),
			"archives written before native exact percentages must continue to load");
	}

	@Test
	void mpoTaskScheduleRejectsInvalidLeafPercentCompleteMetadata() throws Exception {
		Project original = projectForRoundTrip();
		((NormalTask) firstTask(original)).setImportedPercentComplete(2D / 3D);
		Map<String, byte[]> saved = readEntries(saveProjectBytes(original));
		String taskSchedules = new String(saved.get(MpoFileImporter.TASK_SCHEDULES_ENTRY), StandardCharsets.UTF_8);
		assertTrue(taskSchedules.contains("\"percentComplete\":"), "fixture must contain native precision metadata");

		for (String invalid : List.of("null", "\"invalid\"", "-0.01", "1.01")) {
			Map<String, byte[]> malformed = new LinkedHashMap<>(saved);
			String corrupted = taskSchedules.replaceFirst("\\\"percentComplete\\\":[^,}]+",
				java.util.regex.Matcher.quoteReplacement("\"percentComplete\":" + invalid));
			malformed.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, corrupted.getBytes(StandardCharsets.UTF_8));
			updateEntryChecksum(malformed, MpoFileImporter.TASK_SCHEDULES_ENTRY);
			assertThrows(IOException.class, () -> readFromBytes(zip(malformed).toByteArray()),
				"invalid native task percentage must fail to load: " + invalid);
		}
	}

	@Test
	void statusDateSurvivesMpoRoundTrip() throws Exception {
		Project original = projectForRoundTrip();
		long expected = firstTask(original).getEnd();
		original.setStatusDate(expected);
		Project restored = load(writeTempMpo(original));
		assertTrue(restored.isStatusDateSet());
		assertEquals(original.getStatusDate(), restored.getStatusDate());
	}

	@Test
	void statusDateMillisecondsSurviveRepeatedSaveToTheSamePath(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		long subSecond = 1906736400999L;
		long wholeSecond = 1906736400000L;
		// New file, then the same path again: both manifest and reload keep the explicit instant.
		Project original = projectForRoundTrip();
		original.restoreStatusDate(subSecond);
		Path same = dir.resolve("same.mpo");
		saveExternalModel(original, same);
		assertEquals(subSecond, manifestStatusDate(same));
		saveExternalModel(original, same);
		assertEquals(subSecond, manifestStatusDate(same));
		Project reopened = load(same.toFile());
		assertTrue(reopened.isStatusDateSet());
		assertEquals(subSecond, reopened.getStatusDate());
		saveExternalModel(reopened, same);
		assertEquals(subSecond, load(same.toFile()).getStatusDate());

		// Unset, then first set on an existing file.
		Project unset = projectForRoundTrip();
		Path later = dir.resolve("later.mpo");
		saveExternalModel(unset, later);
		assertNull(manifestStatusDate(later));
		saveExternalModel(unset, later);
		assertNull(manifestStatusDate(later));
		assertFalse(load(later.toFile()).isStatusDateSet());
		unset.restoreStatusDate(subSecond);
		saveExternalModel(unset, later);
		assertEquals(subSecond, manifestStatusDate(later));
		assertEquals(subSecond, load(later.toFile()).getStatusDate());

		// An explicit clear on the same path still clears.
		unset.restoreStatusDate(0L);
		saveExternalModel(unset, later);
		assertNull(manifestStatusDate(later));
		assertFalse(load(later.toFile()).isStatusDateSet());

		// Whole seconds and Save As are unchanged.
		Project seconds = projectForRoundTrip();
		seconds.restoreStatusDate(wholeSecond);
		Path whole = dir.resolve("whole.mpo");
		saveExternalModel(seconds, whole);
		saveExternalModel(seconds, whole);
		assertEquals(wholeSecond, manifestStatusDate(whole));
		assertEquals(wholeSecond, load(whole.toFile()).getStatusDate());
		Path saveAs = dir.resolve("save-as.mpo");
		saveExternalModel(reopened, saveAs);
		assertEquals(subSecond, manifestStatusDate(saveAs));
		assertEquals(subSecond, load(saveAs.toFile()).getStatusDate());
	}

	private static Long manifestStatusDate(Path mpo) throws Exception {
		String manifest = new String(readEntries(Files.readAllBytes(mpo)).get(MpoFileImporter.MANIFEST_ENTRY),
			StandardCharsets.UTF_8);
		java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("statusDate=\"(\\d+)\"").matcher(manifest);
		return matcher.find() ? Long.valueOf(matcher.group(1)) : null;
	}

	@Test
	void projectInformationFieldsSurviveNewSameAndSaveAsMpoSaves(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project original = projectForRoundTrip();
		original.setManager("Manager A");
		original.setNotes("Project note");
		firstTask(original).setPriority(800);
		FieldDictionary dictionary = FieldDictionary.getInstance();
		java.util.Map<String, Object> edited = new java.util.LinkedHashMap<>();
		edited.put("Field.priority", 900);
		edited.put("Field.projectStatus", 2);
		edited.put("Field.projectType", 3);
		edited.put("Field.expenseType", 2);
		edited.put("Field.projectDivision", "Design");
		edited.put("Field.projectGroup", "Group B");
		edited.put("Field.netPresentValue", 1234.56D);
		edited.put("Field.benefit", 6);
		edited.put("Field.risk", 0.125D);
		java.util.Map<String, Object> expected = new java.util.LinkedHashMap<>();
		for (java.util.Map.Entry<String, Object> entry : edited.entrySet()) {
			Field field = dictionary.getFieldFromId(entry.getKey());
			assertNotNull(field, entry.getKey());
			field.setValue(original, this, entry.getValue(), null);
			expected.put(entry.getKey(), field.getValue(original, null));
		}
		assertEquals(900, original.getPriority());
		assertEquals("Design", original.getDivision());
		assertEquals(0.125D, original.getRisk());

		Path file = dir.resolve("project-info.mpo");
		saveExternalModel(original, file);
		assertTrue(readEntries(Files.readAllBytes(file)).containsKey(MpoProjectFields.ENTRY));
		Project reopened = load(file.toFile());
		assertProjectFields(expected, reopened);
		// Same path twice, then a save of the reopened document, then Save As.
		saveExternalModel(original, file);
		assertProjectFields(expected, load(file.toFile()));
		saveExternalModel(reopened, file);
		assertProjectFields(expected, load(file.toFile()));
		Path saveAs = dir.resolve("project-info-copy.mpo");
		saveExternalModel(reopened, saveAs);
		Project copied = load(saveAs.toFile());
		assertProjectFields(expected, copied);
		assertEquals("Manager A", copied.getManager());
		assertEquals("Project note", copied.getNotes());
		assertEquals(800, firstTask(copied).getPriority());
		assertEquals(900, copied.getPriority());

		// Returning every value to its default is saved too.
		dictionary.getFieldFromId("Field.priority").setValue(reopened, this, 500, null);
		reopened.setProjectStatusKind(com.microproject.model.task.ProjectStatus.Kind.PLANNING);
		reopened.setProjectTypeKind(com.microproject.model.task.ProjectType.Kind.OTHER);
		reopened.setExpenseKind(com.microproject.model.costing.ExpenseType.Kind.NONE);
		reopened.setDivision(null);
		reopened.setGroup(null);
		reopened.setNetPresentValue(0.0D);
		reopened.setBenefit(0);
		reopened.setRisk(0.0D);
		saveExternalModel(reopened, file);
		Project cleared = load(file.toFile());
		assertEquals(500, cleared.getPriority());
		assertNull(cleared.getDivision());
		assertEquals(0.0D, cleared.getRisk());
		assertEquals(com.microproject.model.task.ProjectStatus.Kind.PLANNING, cleared.getProjectStatusKind());
	}

	@Test
	void olderMpoWithoutProjectFieldsKeepsDefaultsAndOpeningDoesNotRewriteIt(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project plain = projectForRoundTrip();
		Path file = dir.resolve("older.mpo");
		saveExternalModel(plain, file);
		assertFalse(readEntries(Files.readAllBytes(file)).containsKey(MpoProjectFields.ENTRY),
			"default values add no entry, so ordinary files look like older ones");
		byte[] before = Files.readAllBytes(file);
		var modified = Files.getLastModifiedTime(file);
		Project reopened = load(file.toFile());
		assertArrayEquals(before, Files.readAllBytes(file));
		assertEquals(modified, Files.getLastModifiedTime(file));
		assertEquals(500, reopened.getPriority());
		assertNull(reopened.getDivision());
		assertEquals(0.0D, reopened.getNetPresentValue());
		assertEquals(com.microproject.model.costing.ExpenseType.Kind.NONE, reopened.getExpenseKind());
		saveExternalModel(reopened, file);
		assertFalse(readEntries(Files.readAllBytes(file)).containsKey(MpoProjectFields.ENTRY));
	}

	private static void assertProjectFields(java.util.Map<String, Object> expected, Project project) {
		FieldDictionary dictionary = FieldDictionary.getInstance();
		for (java.util.Map.Entry<String, Object> entry : expected.entrySet())
			assertEquals(entry.getValue(), dictionary.getFieldFromId(entry.getKey()).getValue(project, null), entry.getKey());
	}

	@Test
	void taskExpenseTypeAndExactCustomValuesSurviveMpoSaves(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project original = projectForRoundTrip();
		original.setManager("Manager A");
		original.setNotes("Project note");
		Task explicit = firstTask(original);
		explicit.setName("Explicit");
		explicit.setPriority(800);
		explicit.setExpenseKind(com.microproject.model.costing.ExpenseType.Kind.DIRECT);
		explicit.setCustomNumber(0, 0.125D);
		explicit.setCustomNumber(1, 2.5D);
		explicit.setCustomDuration(0, 3600420L);
		explicit.setCustomDuration(1, 3605580L);
		Task inherited = original.createScriptedTask();
		inherited.setName("Inherited");
		assertEquals(com.microproject.model.costing.ExpenseType.Kind.NONE, inherited.getExpenseKind());
		long exactDuration = explicit.getCustomDuration(0);

		Path file = dir.resolve("task-values.mpo");
		saveExternalModel(original, file);
		assertTrue(readEntries(Files.readAllBytes(file)).containsKey(MpoFileImporter.TASK_EXACT_VALUES_ENTRY));
		Project reopened = load(file.toFile());
		assertTaskValues(reopened, exactDuration);
		saveExternalModel(original, file);
		assertTaskValues(load(file.toFile()), exactDuration);
		saveExternalModel(reopened, file);
		Project again = load(file.toFile());
		assertTaskValues(again, exactDuration);
		Path saveAs = dir.resolve("task-values-copy.mpo");
		saveExternalModel(again, saveAs);
		Project copied = load(saveAs.toFile());
		assertTaskValues(copied, exactDuration);
		assertEquals("Manager A", copied.getManager());
		assertEquals("Project note", copied.getNotes());
		assertEquals(800, findByName(copied, "Explicit").getPriority());

		// Clearing the explicit type and the values is saved as well.
		Task clearedTask = findByName(again, "Explicit");
		clearedTask.setExpenseKind(com.microproject.model.costing.ExpenseType.Kind.NONE);
		for (int i = 0; i < 2; i++) {
			clearedTask.setCustomNumber(i, 0.0D);
			clearedTask.setCustomDuration(i, 0L);
		}
		saveExternalModel(again, file);
		assertFalse(readEntries(Files.readAllBytes(file)).containsKey(MpoFileImporter.TASK_EXACT_VALUES_ENTRY));
		Task cleared = findByName(load(file.toFile()), "Explicit");
		assertEquals(com.microproject.model.costing.ExpenseType.Kind.NONE, cleared.getExpenseKind());
		assertEquals(com.microproject.model.costing.ExpenseType.Kind.NONE, cleared.getEffectiveExpenseKind());
		assertEquals(0.0D, cleared.getCustomNumber(0));
		assertEquals(0L, com.microproject.datatype.Duration.millis(cleared.getCustomDuration(0)));
	}

	@Test
	void taskSheetCostSurvivesNativeSaveAndReopen(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		var project = projectForRoundTrip();
		var task = firstTask(project);
		var context = new com.microproject.field.FieldContext();
		context.setTaskSheetUpdate(true);
		var cost = com.microproject.configuration.FieldDictionary.getInstance().getFieldFromId("Field.customCost1");
		cost.setText(task, "1234.50001", context);
		assertEquals(1234.50001D, task.getCustomCost(0));
		String displayed = cost.getText(task, context);
		task.setCustomCost(9, -0.00001D);
		Path file = dir.resolve("cost.mpo");
		for (int i = 0; i < 2; i++) {
			saveExternalModel(project, file);
			project = load(file.toFile());
			task = firstTask(project);
			assertEquals(displayed, cost.getText(task, context));
			assertEquals(1234.50001D, task.getCustomCost(0));
			assertEquals(-0.00001D, task.getCustomCost(9));
		}
		task.setCustomCost(0, 0.0D);
		task.setCustomCost(9, 0.0D);
		saveExternalModel(project, file);
		assertFalse(readEntries(Files.readAllBytes(file)).containsKey(MpoFileImporter.TASK_EXACT_VALUES_ENTRY));
		assertEquals(0.0D, firstTask(load(file.toFile())).getCustomCost(0));
	}

	@Test
	void exactCustomValuesYieldToAnEditedSnapshotValue() throws Exception {
		Project original = projectForRoundTrip();
		Task task = firstTask(original);
		task.setCustomNumber(0, 0.125D);
		task.setCustomCost(0, 1234.50001D);
		task.setCustomDuration(0, 3600420L);
		Map<String, byte[]> entries = readEntries(saveProjectBytes(original));
		String xml = new String(entries.get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		assertTrue(xml.contains("<Value>0.12</Value>"), "the snapshot keeps its rounded MSPDI form");
		assertTrue(xml.contains("<Value>123450</Value>"), "the snapshot keeps the rounded cost in cents");
		// Another program changed Number1 and Cost1 in content.xml and kept the exact-values entry unread.
		Task reloaded = firstTask(loadFromBytes(nativeFixtureWithContent(entries,
			xml.replace("<Value>0.12</Value>", "<Value>7.5</Value>")
				.replace("<Value>123450</Value>", "<Value>123450.01</Value>"))));
		assertEquals(1234.5001D, reloaded.getCustomCost(0));
		assertEquals(7.5D, reloaded.getCustomNumber(0));
		assertEquals(3600420L, com.microproject.datatype.Duration.millis(reloaded.getCustomDuration(0)));
	}

	private static void assertTaskValues(Project project, long exactDuration) {
		Task explicit = findByName(project, "Explicit");
		Task inherited = findByName(project, "Inherited");
		assertEquals(com.microproject.model.costing.ExpenseType.Kind.DIRECT, explicit.getExpenseKind());
		assertEquals(com.microproject.model.costing.ExpenseType.Kind.NONE, inherited.getExpenseKind());
		assertEquals(com.microproject.model.costing.ExpenseType.Kind.DIRECT, explicit.getEffectiveExpenseKind());
		assertEquals(0.125D, explicit.getCustomNumber(0));
		assertEquals(2.5D, explicit.getCustomNumber(1));
		assertEquals(exactDuration, explicit.getCustomDuration(0));
		assertEquals(3600420L, com.microproject.datatype.Duration.millis(explicit.getCustomDuration(0)));
		assertEquals(3605580L, com.microproject.datatype.Duration.millis(explicit.getCustomDuration(1)));
	}

	@Test
	void explicitGanttAnnotationRoundTripsWithoutChangingTheMpoVersionOrTaskModel() throws Exception {
		Project project = projectForRoundTrip();
		project.markSaved();
		var before = project.captureDirtyState();
		var undo = project.getUndoController().getUndoNames(100);
		byte[] old = saveProjectBytes(project);
		assertNull(loadFromBytes(old).getGanttAnnotationState().current());
		assertFalse(new String(readEntries(old).get(MpoFileImporter.SETTINGS_ENTRY),
			StandardCharsets.UTF_8).contains("ganttAnnotation"),
			"legacy/default display preferences are not copied into the archive");

		for (var annotation : Project.GanttAnnotation.values()) {
			project.chooseGanttAnnotation(annotation);
			assertTrue(project.getGanttAnnotationState().pending());
			byte[] archive = saveProjectBytes(project);
			String settings = new String(readEntries(archive).get(MpoFileImporter.SETTINGS_ENTRY),
				StandardCharsets.UTF_8);
			assertTrue(settings.contains("schemaVersion=\"1\""));
			assertTrue(settings.contains("<ganttAnnotation value=\"" + annotation.name() + "\"/>"));
			Project reopened = loadFromBytes(archive);
			assertEquals(annotation, reopened.getGanttAnnotationState().current());
			assertFalse(reopened.getGanttAnnotationState().pending());
		}
		assertEquals(before, project.captureDirtyState());
		assertEquals(undo, project.getUndoController().getUndoNames(100));
	}

	@Test
	void mergingAnUnrelatedTaskEditRetainsLocalAnnotationAndAdoptsRemoteOnlyChanges() throws Exception {
		Project initial = projectForRoundTrip();
		assignPositiveUniqueIds(initial);
		File shared = writeTempMpo(initial);
		Project local = load(shared);
		Project remote = load(shared);
		firstTask(remote).setName("Unrelated task edit");
		saveAndAcknowledgeAnnotation(shared, remote);

		local.chooseGanttAnnotation(Project.GanttAnnotation.HIDDEN);
		saveAndAcknowledgeAnnotation(shared, local);
		Project reopened = load(shared);
		assertEquals("Unrelated task edit", firstTask(reopened).getName());
		assertEquals(Project.GanttAnnotation.HIDDEN, reopened.getGanttAnnotationState().current());
		assertFalse(local.getGanttAnnotationState().pending());

		reopened.chooseGanttAnnotation(Project.GanttAnnotation.TASK_NAME);
		saveAndAcknowledgeAnnotation(shared, reopened);
		saveAndAcknowledgeAnnotation(shared, local);
		assertEquals(Project.GanttAnnotation.TASK_NAME, load(shared).getGanttAnnotationState().current());
		assertEquals(Project.GanttAnnotation.TASK_NAME, local.getGanttAnnotationState().current());
		assertFalse(local.getGanttAnnotationState().pending());
	}

	@Test
	void conflictingAnnotationChangesPreserveEachEditorsChoiceInTheirOwnArchive() throws Exception {
		Project initial = projectForRoundTrip();
		initial.chooseGanttAnnotation(Project.GanttAnnotation.RESOURCE_NAMES);
		File shared = writeTempMpo(initial);
		Project oldEditor = load(shared);
		Project newEditor = load(shared);
		newEditor.chooseGanttAnnotation(Project.GanttAnnotation.TASK_NAME);
		saveAndAcknowledgeAnnotation(shared, newEditor);
		oldEditor.chooseGanttAnnotation(Project.GanttAnnotation.HIDDEN);
		byte[] unchanged = Files.readAllBytes(shared.toPath());

		var failure = assertThrows(MpoConflictRecoveryException.class,
			() -> saveAndAcknowledgeAnnotation(shared, oldEditor));
		assertArrayEquals(unchanged, Files.readAllBytes(shared.toPath()));
		assertEquals(Project.GanttAnnotation.TASK_NAME, load(shared).getGanttAnnotationState().current());
		try {
			assertEquals(Project.GanttAnnotation.HIDDEN, load(failure.recoveryCopy().toFile()).getGanttAnnotationState().current());
		} finally {
			Files.deleteIfExists(failure.recoveryCopy());
		}
		assertTrue(oldEditor.getGanttAnnotationState().pending());
	}

	@Test
	void annotationEditedAfterWriteStaysPendingWithoutDirtyingTasks() throws Exception {
		File target = writeTempMpo(projectForRoundTrip());
		Project local = load(target);
		local.markSaved();
		local.chooseGanttAnnotation(Project.GanttAnnotation.HIDDEN);
		var writer = new MpoFileImporter();
		writer.setFileName(target.getAbsolutePath());
		writer.setProject(local);
		writer.exportFile();
		local.chooseGanttAnnotation(Project.GanttAnnotation.TASK_NAME);
		assertTrue(writer.markSavedAfterConfirmation(local));
		assertEquals(Project.GanttAnnotation.HIDDEN, load(target).getGanttAnnotationState().current());
		assertEquals(Project.GanttAnnotation.TASK_NAME, local.getGanttAnnotationState().current());
		assertTrue(local.getGanttAnnotationState().pending());
		assertFalse(local.needsSaving(), "newer annotation is not a task/group dirty state");
	}

	private static void saveAndAcknowledgeAnnotation(File target, Project owner) throws Exception {
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(target.getAbsolutePath());
		writer.setProject(owner);
		writer.exportFile();
		assertTrue(writer.markSavedAfterConfirmation(owner));
	}

	@Test
	void progressLineSettingsSurviveMpoRoundTrip() throws Exception {
		Project original = projectForRoundTrip();
		var expected = new com.microproject.model.task.ProgressLineSettings(true,
			com.microproject.model.task.ProgressLineSettings.ReferenceDate.CURRENT_DATE,
			true, 3, com.microproject.model.task.ProgressLineSettings.IntervalUnit.MONTH);
		original.setProgressLineSettings(expected);
		Project restored = load(writeTempMpo(original));
		assertEquals(expected, restored.getProgressLineSettings());
	}

	@Test
	void pausedProgressLineModesSurviveNativeSaveAndReopen() throws Exception {
		for (boolean showReference : List.of(false, true)) {
			Project project = projectForRoundTrip();
			var visible = new ProgressLineSettings(showReference, ProgressLineSettings.ReferenceDate.CURRENT_DATE,
				true, 3, ProgressLineSettings.IntervalUnit.MONTH);
			var paused = visible.withVisibility(false);
			project.setProgressLineSettings(paused);
			File archive = writeTempMpo(project);
			byte[] beforeOpen = Files.readAllBytes(archive.toPath());
			var beforeTime = Files.getLastModifiedTime(archive.toPath());
			String settings = new String(readEntries(beforeOpen).get(MpoFileImporter.SETTINGS_ENTRY), StandardCharsets.UTF_8);
			assertTrue(settings.contains("resumeMode=\"" + (showReference ? "BOTH" : "RECURRING") + "\""));
			Project reopened = load(archive);
			assertEquals(paused, reopened.getProgressLineSettings());
			assertFalse(reopened.getProgressLineSettings().isVisible());
			assertEquals(visible, reopened.getProgressLineSettings().withVisibility(true));
			assertArrayEquals(beforeOpen, Files.readAllBytes(archive.toPath()));
			assertEquals(beforeTime, Files.getLastModifiedTime(archive.toPath()));
		}
	}

	@Test
	void olderMpoWithExplicitOffProgressLinesDefaultsToReferenceOnlyWhenEnabled() throws Exception {
		Project project = projectForRoundTrip();
		var legacyOff = new ProgressLineSettings(false, ProgressLineSettings.ReferenceDate.CURRENT_DATE,
			false, 3, ProgressLineSettings.IntervalUnit.MONTH);
		project.setProgressLineSettings(legacyOff);
		byte[] archive = saveProjectBytes(project);
		String settings = new String(readEntries(archive).get(MpoFileImporter.SETTINGS_ENTRY), StandardCharsets.UTF_8);
		assertFalse(settings.contains("resumeMode"), "old off settings do not gain an invented resume mode on save");
		var restored = loadFromBytes(archive).getProgressLineSettings();
		assertEquals(legacyOff, restored);
		assertEquals(new ProgressLineSettings(true, ProgressLineSettings.ReferenceDate.CURRENT_DATE,
			false, 3, ProgressLineSettings.IntervalUnit.MONTH), restored.withVisibility(true));
	}

	@Test
	void olderMpoWithoutProgressLineSettingsRetainsLegacyDefault() throws Exception {
		Project restored = load(writeTempMpo(projectForRoundTrip()));
		assertNull(restored.getProgressLineSettings(),
			"older documents without the optional progressLines setting must retain the renderer's legacy default");
	}

	@Test
	void markOnTrackPreservesIndependentAssignmentProgressAndWorkAcrossMpoRoundTrip() throws Exception {
		Project original = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(original);
		var resource = original.getResourcePool().newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		long totalWork = assignment.getWork(null);
		assignment.setActualWork(totalWork / 4L, null);
		assignment.setRemainingWork(totalWork * 3L / 4L, null);
		assignment.setPercentComplete(0.37D);
		task.setImportedPercentComplete(0.10D);
		long statusDate = task.getStart() + (task.getEnd() - task.getStart()) / 2L;
		original.setStatusDate(statusDate);
		long expectedStatusDate = original.getStatusDate();
		double assignmentPercent = assignment.getPercentComplete();
		long actualWork = assignment.getActualWork(null);
		long remainingWork = assignment.getRemainingWork();
		long assignmentWork = assignment.getWork(null);
		long taskWork = task.getWork(null);

		new TaskProgressService().markOnTrack(original, List.of(task));
		double markedTaskPercent = task.getPercentComplete();
		assertNotEquals(0.10D, markedTaskPercent, 0.00001D);
		assertEquals(assignmentPercent, assignment.getPercentComplete(), 0.00001D);
		assertEquals(actualWork, assignment.getActualWork(null));
		assertEquals(remainingWork, assignment.getRemainingWork());

		Project reopened = loadFromBytes(saveProjectBytes(original));
		NormalTask reopenedTask = (NormalTask) firstTask(reopened);
		Assignment reopenedAssignment = (Assignment) reopenedTask.getAssignments().iterator().next();
		assertTrue(reopened.isStatusDateSet());
		assertEquals(expectedStatusDate, reopened.getStatusDate());
		assertEquals(markedTaskPercent, reopenedTask.getPercentComplete(), 0.00001D);
		assertEquals(assignmentPercent, reopenedAssignment.getPercentComplete(), 0.00001D);
		assertEquals(actualWork, reopenedAssignment.getActualWork(null));
		assertEquals(remainingWork, reopenedAssignment.getRemainingWork());
		assertEquals(assignmentWork, reopenedAssignment.getWork(null));
		assertEquals(taskWork, reopenedTask.getWork(null));
	}

	@Test
	void updateProjectRequestStateSurvivesMpoRoundTrip() throws Exception {
		Project original = projectForRoundTrip();
		Task task = firstTask(original);
		original.setStatusDate(task.getStart());
		boolean statusDateWasSet = original.isStatusDateSet();
		assertTrue(statusDateWasSet, "the explicit Status Date must be set so the check below always runs");
		long originalStatusDate = original.getStatusDate();
		long statusDate = task.getEnd() + 86_400_000L;
		UpdateProjectRequest request = new UpdateProjectRequest(statusDate, true, false, true);
		new UpdateProjectCommand(original, request).accept(task);
		assertEquals(1D, task.getPercentComplete(), 0.00001D,
			"Update Project must complete the source task before export");

		Project restored = load(writeTempMpo(original));
		assertEquals(statusDateWasSet, original.isStatusDateSet(),
			"Update Project uses its target date without changing the project Status Date setting");
		assertEquals(statusDateWasSet, restored.isStatusDateSet(),
			"MPO reload must preserve the unchanged Status Date setting");
		assertEquals(originalStatusDate, original.getStatusDate(),
			"Update Project must not move the project Status Date");
		assertEquals(originalStatusDate, restored.getStatusDate());
		assertEquals(1D, firstTask(restored).getPercentComplete(), 0.00001D,
			"Update Project actual progress must survive MPO reload");
	}

	@Test
	void mpoManifestStatusDatePreservesExplicitUnsetAndRejectsInvalidTimestamps() throws Exception {
		Project original = projectForRoundTrip();
		ByteArrayOutputStream generated = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(original, generated);
		Map<String, byte[]> entries = readEntries(generated.toByteArray());
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		String withExplicitUnset = manifest.replace("projectSha256=\"", "statusDate=\"0\" projectSha256=\"");
		entries.put(MpoFileImporter.MANIFEST_ENTRY, withExplicitUnset.getBytes(StandardCharsets.UTF_8));
		Project restored = loadFromBytes(zip(entries).toByteArray());
		assertFalse(restored.isStatusDateSet(), "zero in the MPO manifest means the explicit setting is unset");

		for (String invalid : java.util.List.of("-1", Long.toString(Long.MAX_VALUE))) {
			String invalidManifest = manifest.replace("projectSha256=\"", "statusDate=\"" + invalid + "\" projectSha256=\"");
			entries.put(MpoFileImporter.MANIFEST_ENTRY, invalidManifest.getBytes(StandardCharsets.UTF_8));
			assertThrows(IOException.class, () -> readFromBytes(zip(entries).toByteArray()),
				"out-of-range persisted status date must fail before model restore: " + invalid);
		}
	}

	private static File writeTempMpo(Project project) throws Exception {
		File output = File.createTempFile("task-mode-roundtrip-", ".mpo");
		output.deleteOnExit();
		try (java.io.OutputStream stream = java.nio.file.Files.newOutputStream(output.toPath())) {
			new MpoFileImporter().saveProject(project, stream);
		}
		return output;
	}

	/** MSPDI export preserves unique ids only when they are positive (see MPXConverter.exportId). */
	private static void assignPositiveUniqueIds(Project project) {
		long next = 1L;
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext(); next++) {
			((com.microproject.model.task.Task) tasks.next()).setUniqueId(next);
		}
	}

	private static int taskCount(Project project) {
		int count = 0;
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			tasks.next();
			count++;
		}
		return count;
	}

	private static String taskOutlineIdentitySummary(Project project) {
		List<String> identities = new ArrayList<>();
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			Task task = (Task) tasks.next();
			identities.add(task.getUniqueId() + ":" + task.getName());
		}
		return identities.toString();
	}

	private Project load(File mpo) throws Exception {
		MpoFileImporter reader = new MpoFileImporter();
		reader.setFileName(mpo.getAbsolutePath());
		reader.setProjectFactory(ProjectFactory.getInstance());
		return importAndCheck(reader);
	}

	@Test
	void separateJvmDependencyLagConflictReturnsDurableRecoveryCopy() throws Exception {
		Project initial = projectForRoundTrip();
		NormalTask predecessor = (NormalTask) firstTask(initial);
		NormalTask successor = (NormalTask) initial.createLocalTaskNode(null).getImpl();
		successor.setName("Dependency successor");
		assignPositiveUniqueIds(initial);
		long predecessorId = predecessor.getUniqueId();
		long successorId = successor.getUniqueId();
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, null);
		File shared = File.createTempFile("mpo-process-dependency-conflict", ".mpo");
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();

		Path tempDirectory = Files.createTempDirectory("mpo-process-dependency-" + System.nanoTime());
		Path release = tempDirectory.resolve("release.flag");
		Path firstReady = tempDirectory.resolve("first-ready.flag");
		Path secondReady = tempDirectory.resolve("second-ready.flag");
		Path firstLog = tempDirectory.resolve("first-worker.log");
		Path secondLog = tempDirectory.resolve("second-worker.log");
		Process first = null;
		Process second = null;
		Path recoveryCopy = null;
		try {
			String field = "dependencyLag:" + successorId;
			first = startMpoSaveWorker(shared, predecessorId, field, "3600000", firstReady, release, firstLog);
			second = startMpoSaveWorker(shared, predecessorId, field, "7200000", secondReady, release, secondLog);
			awaitWorkerReady(first, firstReady, firstLog);
			awaitWorkerReady(second, secondReady, secondLog);
			Files.createFile(release);
			assertWorkerSucceeded(first, firstLog);
			assertWorkerSucceeded(second, secondLog);

			List<String> recoveryMarkers = java.util.stream.Stream.of(readWorkerLog(firstLog), readWorkerLog(secondLog))
					.flatMap(value -> value.lines()).filter(value -> value.startsWith("MPO_CONFLICT_RECOVERY=")).toList();
			assertEquals(1, recoveryMarkers.size(), "exactly one process should preserve its dependency branch");
			recoveryCopy = Path.of(recoveryMarkers.getFirst().substring("MPO_CONFLICT_RECOVERY=".length()));
			assertTrue(Files.isRegularFile(recoveryCopy));
			long sharedLag = dependencyLag(load(shared), predecessorId, successorId);
			long recoveredLag = dependencyLag(load(recoveryCopy.toFile()), predecessorId, successorId);
			assertTrue(sharedLag > 0L, "the winning dependency edit must survive reload");
			assertTrue(recoveredLag > 0L, "the recovery dependency edit must survive reload");
			org.junit.jupiter.api.Assertions.assertNotEquals(sharedLag, recoveredLag);
			OperationLog.DocumentLog recoveryLog = new OperationLog().readJsonl(
					readEntries(Files.readAllBytes(recoveryCopy)).get(MpoFileImporter.OPERATIONS_ENTRY));
			assertFalse(new OperationLog().merge(recoveryLog.operations()).conflicts().isEmpty());
		} finally {
			stopWorker(first);
			stopWorker(second);
			if (recoveryCopy != null) Files.deleteIfExists(recoveryCopy);
			Files.deleteIfExists(release);
			Files.deleteIfExists(firstReady);
			Files.deleteIfExists(secondReady);
			Files.deleteIfExists(firstLog);
			Files.deleteIfExists(secondLog);
			Files.deleteIfExists(tempDirectory);
			Files.deleteIfExists(Path.of(shared.getAbsolutePath() + ".lock"));
			Files.deleteIfExists(shared.toPath());
		}
	}

	@Test
	void separateJvmSaveWaitsForProcessHoldingTransactionLock() throws Exception {
		Project initial = projectForRoundTrip();
		assignPositiveUniqueIds(initial);
		long taskId = firstTask(initial).getUniqueId();
		File shared = File.createTempFile("mpo-process-lock-wait", ".mpo");
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();
		byte[] originalArchive = Files.readAllBytes(shared.toPath());

		Path lockPath = Path.of(shared.getAbsolutePath() + ".lock");
		Path tempDirectory = Files.createTempDirectory("mpo-process-lock-wait-" + System.nanoTime());
		Path release = tempDirectory.resolve("release.flag");
		Path ready = tempDirectory.resolve("worker-ready.flag");
		Path log = tempDirectory.resolve("worker.log");
		Process worker = null;
		try (java.nio.channels.FileChannel lockChannel = java.nio.channels.FileChannel.open(lockPath,
				java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE);
				java.nio.channels.FileLock heldLock = lockChannel.lock()) {
			worker = startMpoSaveWorker(shared, taskId, "name", "Saved after lock release", ready, release, log);
			awaitWorkerReady(worker, ready, log);
			Files.createFile(release);
			Process savingWorker = worker;
			try {
				com.microproject.testsupport.TestAwait.awaitTrue(() -> workerLogContains(log, "MPO_SAVE_ATTEMPT=") || !savingWorker.isAlive(),
					java.time.Duration.ofSeconds(10), "the MPO worker's save attempt");
			} catch (AssertionError timedOut) {
				throw new AssertionError("MPO worker did not attempt save in time: " + readWorkerLog(log));
			}
			if (!readWorkerLog(log).contains("MPO_SAVE_ATTEMPT="))
				throw new AssertionError("MPO worker exited before attempting its save: " + readWorkerLog(log));
			assertTrue(worker.isAlive(), "save must wait while another process owns the transaction lock");
			org.junit.jupiter.api.Assertions.assertArrayEquals(originalArchive, Files.readAllBytes(shared.toPath()),
					"the shared archive must remain unchanged while the lock is held");
			heldLock.release();
			assertWorkerSucceeded(worker, log);
			assertEquals("Saved after lock release", firstTask(load(shared)).getName());
		} finally {
			stopWorker(worker);
			Files.deleteIfExists(ready);
			Files.deleteIfExists(release);
			Files.deleteIfExists(log);
			Files.deleteIfExists(tempDirectory);
			Files.deleteIfExists(lockPath);
			Files.deleteIfExists(shared.toPath());
		}
	}

	@Test
	void separateJvmTaskDeleteConflictsWithConcurrentUpdate() throws Exception {
		Project initial = projectForRoundTrip();
		assignPositiveUniqueIds(initial);
		long taskId = firstTask(initial).getUniqueId();
		File shared = File.createTempFile("mpo-process-delete-conflict", ".mpo");
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();

		Path tempDirectory = Files.createTempDirectory("mpo-process-delete-conflict-" + System.nanoTime());
		Path release = tempDirectory.resolve("release.flag");
		Path deleteReady = tempDirectory.resolve("delete-ready.flag");
		Path updateReady = tempDirectory.resolve("update-ready.flag");
		Path deleteLog = tempDirectory.resolve("delete-worker.log");
		Path updateLog = tempDirectory.resolve("update-worker.log");
		Process deleteWorker = null;
		Process updateWorker = null;
		Path recoveryCopy = null;
		try {
			deleteWorker = startMpoSaveWorker(shared, taskId, "delete", "", deleteReady, release, deleteLog);
			updateWorker = startMpoSaveWorker(shared, taskId, "name", "Updated concurrently", updateReady, release,
					updateLog);
			awaitWorkerReady(deleteWorker, deleteReady, deleteLog);
			awaitWorkerReady(updateWorker, updateReady, updateLog);
			Files.createFile(release);
			assertWorkerSucceeded(deleteWorker, deleteLog);
			assertWorkerSucceeded(updateWorker, updateLog);

			List<String> recoveryMarkers = java.util.stream.Stream.of(readWorkerLog(deleteLog), readWorkerLog(updateLog))
					.flatMap(value -> value.lines()).filter(value -> value.startsWith("MPO_CONFLICT_RECOVERY=")).toList();
			assertEquals(1, recoveryMarkers.size(), "one process must preserve its delete/update branch");
			recoveryCopy = Path.of(recoveryMarkers.getFirst().substring("MPO_CONFLICT_RECOVERY=".length()));
			assertTrue(Files.isRegularFile(recoveryCopy));
			Project sharedProject = load(shared);
			Project recoveredProject = load(recoveryCopy.toFile());
			assertTrue((sharedProject.findByUniqueId(taskId) == null)
					!= (recoveredProject.findByUniqueId(taskId) == null),
					"shared and recovery archives must preserve opposite delete/update outcomes");
			Project updateBranch = sharedProject.findByUniqueId(taskId) == null ? recoveredProject : sharedProject;
			assertEquals("Updated concurrently", updateBranch.findByUniqueId(taskId).getName(),
					"the surviving task branch must retain the concurrent update");
			OperationLog.DocumentLog recoveryLog = new OperationLog().readJsonl(
					readEntries(Files.readAllBytes(recoveryCopy)).get(MpoFileImporter.OPERATIONS_ENTRY));
			assertTrue(recoveryLog.operations().size() >= 2,
					"the recovery journal must retain both competing branches");
			assertTrue(recoveryLog.operations().stream().anyMatch(operation -> operation.kind().equals("task.delete")));
			assertTrue(recoveryLog.operations().stream().anyMatch(operation -> operation.kind().equals("task.update")));
			assertEquals(1, new OperationLog().merge(recoveryLog.operations()).conflicts().size());
		} finally {
			stopWorker(deleteWorker);
			stopWorker(updateWorker);
			if (recoveryCopy != null) Files.deleteIfExists(recoveryCopy);
			Files.deleteIfExists(release);
			Files.deleteIfExists(deleteReady);
			Files.deleteIfExists(updateReady);
			Files.deleteIfExists(deleteLog);
			Files.deleteIfExists(updateLog);
			Files.deleteIfExists(tempDirectory);
			Files.deleteIfExists(Path.of(shared.getAbsolutePath() + ".lock"));
			Files.deleteIfExists(shared.toPath());
		}
	}

	@Test
	void separateJvmAssignmentAddsWithDifferentUnitsConflict() throws Exception {
		Project initial = projectForRoundTrip();
		NormalTask task = (NormalTask) firstTask(initial);
		Resource resource = initial.getResourcePool().newResourceInstance();
		resource.setName("Concurrent assignment resource");
		NormalTask resourceAnchor = (NormalTask) initial.createLocalTaskNode(null).getImpl();
		resourceAnchor.setName("Resource identity anchor");
		AssignmentService.getInstance().newAssignment(resourceAnchor, resource, 1D, 0L, null, false);
		String resourceName = resource.getName();
		assignPositiveUniqueIds(initial);
		long taskId = task.getUniqueId();
		File shared = File.createTempFile("mpo-process-assignment-conflict", ".mpo");
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();

		Path tempDirectory = Files.createTempDirectory("mpo-process-assignment-conflict-" + System.nanoTime());
		Path release = tempDirectory.resolve("release.flag");
		Path firstReady = tempDirectory.resolve("first-ready.flag");
		Path secondReady = tempDirectory.resolve("second-ready.flag");
		Path firstLog = tempDirectory.resolve("first-worker.log");
		Path secondLog = tempDirectory.resolve("second-worker.log");
		Process first = null;
		Process second = null;
		Path recoveryCopy = null;
		try {
			String field = "assignmentUnits:" + resourceName;
			first = startMpoSaveWorker(shared, taskId, field, "0.5", firstReady, release, firstLog);
			second = startMpoSaveWorker(shared, taskId, field, "1.0", secondReady, release, secondLog);
			awaitWorkerReady(first, firstReady, firstLog);
			awaitWorkerReady(second, secondReady, secondLog);
			Files.createFile(release);
			assertWorkerSucceeded(first, firstLog);
			assertWorkerSucceeded(second, secondLog);

			List<String> recoveryMarkers = java.util.stream.Stream.of(readWorkerLog(firstLog), readWorkerLog(secondLog))
					.flatMap(value -> value.lines()).filter(value -> value.startsWith("MPO_CONFLICT_RECOVERY=")).toList();
			assertEquals(1, recoveryMarkers.size(), "one process must preserve its assignment branch");
			recoveryCopy = Path.of(recoveryMarkers.getFirst().substring("MPO_CONFLICT_RECOVERY=".length()));
			assertTrue(Files.isRegularFile(recoveryCopy));
			double sharedUnits = assignmentUnits(load(shared), taskId, resourceName);
			double recoveredUnits = assignmentUnits(load(recoveryCopy.toFile()), taskId, resourceName);
			OperationLog.DocumentLog recoveryLog = new OperationLog().readJsonl(
					readEntries(Files.readAllBytes(recoveryCopy)).get(MpoFileImporter.OPERATIONS_ENTRY));
			org.junit.jupiter.api.Assertions.assertNotEquals(sharedUnits, recoveredUnits,
					"the shared and recovery archives must preserve different assignment units; shared=" + sharedUnits
						+ ", recovery=" + recoveredUnits + ", operations=" + recoveryLog.operations());
			assertTrue(java.util.Set.of(0.5D, 1D).contains(sharedUnits));
			assertTrue(java.util.Set.of(0.5D, 1D).contains(recoveredUnits));
			assertTrue(recoveryLog.operations().stream().anyMatch(operation -> operation.kind().equals("assignment.add")));
			assertEquals(1, new OperationLog().merge(recoveryLog.operations()).conflicts().size());
		} finally {
			stopWorker(first);
			stopWorker(second);
			if (recoveryCopy != null) Files.deleteIfExists(recoveryCopy);
			Files.deleteIfExists(release);
			Files.deleteIfExists(firstReady);
			Files.deleteIfExists(secondReady);
			Files.deleteIfExists(firstLog);
			Files.deleteIfExists(secondLog);
			Files.deleteIfExists(tempDirectory);
			Files.deleteIfExists(Path.of(shared.getAbsolutePath() + ".lock"));
			Files.deleteIfExists(shared.toPath());
		}
	}

	@Test
	void separateJvmCrashAroundAtomicReplaceLeavesReloadableArchive() throws Exception {
		for (String crashPoint : List.of("before-replace", "after-replace")) {
			Project initial = projectForRoundTrip();
			assignPositiveUniqueIds(initial);
			long taskId = firstTask(initial).getUniqueId();
			String originalName = firstTask(initial).getName();
			File shared = File.createTempFile("mpo-process-crash-" + crashPoint, ".mpo");
			MpoFileImporter seed = new MpoFileImporter();
			seed.setFileName(shared.getAbsolutePath());
			seed.setProject(initial);
			seed.exportFile();
			byte[] originalArchive = Files.readAllBytes(shared.toPath());

			Path tempDirectory = Files.createTempDirectory("mpo-process-crash-" + crashPoint + "-" + System.nanoTime());
			Path release = tempDirectory.resolve("release.flag");
			Path ready = tempDirectory.resolve("worker-ready.flag");
			Path log = tempDirectory.resolve("worker.log");
			Process worker = null;
			try {
				worker = startMpoSaveWorker(shared, taskId, "name", "Crash edit " + crashPoint, ready, release, log,
						crashPoint);
				awaitWorkerReady(worker, ready, log);
				Files.createFile(release);
				assertTrue(worker.waitFor(30, java.util.concurrent.TimeUnit.SECONDS),
						"crash-injected worker did not terminate: " + readWorkerLog(log));
				assertEquals(crashPoint.equals("before-replace") ? 71 : 72, worker.exitValue());
				Project reopened = load(shared);
				assertEquals(crashPoint.equals("before-replace") ? originalName : "Crash edit " + crashPoint,
						firstTask(reopened).getName(), "destination must be a complete old or new archive");
				if (crashPoint.equals("before-replace")) {
					org.junit.jupiter.api.Assertions.assertArrayEquals(originalArchive, Files.readAllBytes(shared.toPath()),
							"crash before replacement must preserve the original archive byte-for-byte");
				} else {
					OperationLog.DocumentLog logAfterCrash = new OperationLog().readJsonl(
							readEntries(Files.readAllBytes(shared.toPath())).get(MpoFileImporter.OPERATIONS_ENTRY));
					String updateId = logAfterCrash.operations().stream()
							.filter(operation -> operation.kind().equals("task.update"))
							.map(OperationLog.Operation::id).findFirst()
							.orElseThrow(() -> new AssertionError("atomic replacement archive is missing its task.update"));
					assertTrue(logAfterCrash.appliedOperationIds().contains(updateId),
							"the post-crash snapshot must mark its task.update as applied");
				}
			} finally {
				stopWorker(worker);
				Files.deleteIfExists(ready);
				Files.deleteIfExists(release);
				Files.deleteIfExists(log);
				Files.deleteIfExists(tempDirectory);
				Path targetPath = shared.toPath().toAbsolutePath();
				try (java.util.stream.Stream<Path> siblings = Files.list(targetPath.getParent())) {
					for (Path sibling : siblings.filter(path -> path.getFileName().toString().startsWith(shared.getName() + ".")
							&& path.getFileName().toString().endsWith(".tmp")).toList())
						Files.deleteIfExists(sibling);
				}
				Files.deleteIfExists(Path.of(shared.getAbsolutePath() + ".lock"));
				Files.deleteIfExists(shared.toPath());
			}
		}
	}

	private static byte[] saveMpo(Project project) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		new MpoFileImporter().saveProject(project, output);
		return output.toByteArray();
	}

	private static long mpoCalendarTimestamp(int year, int month, int dayOfMonth, int hourOfDay) {
		java.util.Calendar calendar = com.microproject.util.DateTime.calendarInstance(year, month, dayOfMonth);
		calendar.set(java.util.Calendar.HOUR_OF_DAY, hourOfDay);
		return calendar.getTimeInMillis();
	}

	private void assertMalformedTaskCalendarInheritanceRejected(Map<String, byte[]> saved,
		tools.jackson.databind.ObjectMapper mapper, String calendarName) throws Exception {
		for (String invalidMarker : List.of("\"true\"", "1", "null", "false")) {
			Map<String, byte[]> malformed = new LinkedHashMap<>(saved);
			tools.jackson.databind.node.ObjectNode root = (tools.jackson.databind.node.ObjectNode)
				mapper.readTree(malformed.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
			tools.jackson.databind.node.ObjectNode taskCalendar = findScheduleCalendar(root, calendarName);
			taskCalendar.set("baseProjectCalendar", mapper.readTree(invalidMarker));
			malformed.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(root));
			updateEntryChecksum(malformed, MpoFileImporter.TASK_SCHEDULES_ENTRY);
			assertThrows(IOException.class, () -> readFromBytes(zip(malformed).toByteArray()),
				"invalid task calendar project-base marker must be rejected: " + invalidMarker);
		}

		Map<String, byte[]> malformed = new LinkedHashMap<>(saved);
		tools.jackson.databind.node.ObjectNode root = (tools.jackson.databind.node.ObjectNode)
			mapper.readTree(malformed.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		tools.jackson.databind.node.ObjectNode taskCalendar = findScheduleCalendar(root, calendarName);
		taskCalendar.set("baseCalendar", root.path("projectCalendar").deepCopy());
		malformed.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(root));
		updateEntryChecksum(malformed, MpoFileImporter.TASK_SCHEDULES_ENTRY);
		assertThrows(IOException.class, () -> readFromBytes(zip(malformed).toByteArray()),
			"task calendar must not declare both project and nested base calendars");

		Map<String, byte[]> conflictingIdentity = new LinkedHashMap<>(saved);
		tools.jackson.databind.node.ObjectNode conflictRoot = (tools.jackson.databind.node.ObjectNode)
			mapper.readTree(conflictingIdentity.get(MpoFileImporter.TASK_SCHEDULES_ENTRY));
		tools.jackson.databind.node.ObjectNode conflictCalendar = findScheduleCalendar(conflictRoot, calendarName);
		conflictCalendar.set("baseCalendar", conflictCalendar.deepCopy());
		conflictingIdentity.put(MpoFileImporter.TASK_SCHEDULES_ENTRY, mapper.writeValueAsBytes(conflictRoot));
		updateEntryChecksum(conflictingIdentity, MpoFileImporter.TASK_SCHEDULES_ENTRY);
		assertThrows(IOException.class, () -> readFromBytes(zip(conflictingIdentity).toByteArray()),
			"a nested calendar must not redefine an ancestor uniqueId");
	}

	private static tools.jackson.databind.node.ObjectNode findScheduleCalendar(
		tools.jackson.databind.JsonNode root, String name) {
		for (tools.jackson.databind.JsonNode taskNode : root.path("tasks")) {
			if (name.equals(taskNode.path("calendar").path("name").asText()))
				return (tools.jackson.databind.node.ObjectNode) taskNode.path("calendar");
		}
		throw new AssertionError("No task schedule calendar named " + name);
	}

	private static void changeDependencyLag(Project project, long predecessorId, long successorId, long lag)
			throws Exception {
		Task predecessor = project.findByUniqueId(predecessorId);
		Task successor = project.findByUniqueId(successorId);
		for (java.util.Iterator<?> links = predecessor.getSuccessorList().iterator(); links.hasNext();) {
			Dependency dependency = (Dependency) links.next();
			if (dependency.getSuccessor() == successor) {
				DependencyService.getInstance().setFields(dependency, lag, dependency.getDependencyKind(), null);
				return;
			}
		}
		throw new AssertionError("Expected dependency between tasks " + predecessorId + " and " + successorId);
	}

	private static long dependencyLag(Project project, long predecessorId, long successorId) {
		Task predecessor = project.findByUniqueId(predecessorId);
		Task successor = project.findByUniqueId(successorId);
		for (java.util.Iterator<?> links = predecessor.getSuccessorList().iterator(); links.hasNext();) {
			Dependency dependency = (Dependency) links.next();
			if (dependency.getSuccessor() == successor) return dependency.getLag();
		}
		throw new AssertionError("Expected dependency between tasks " + predecessorId + " and " + successorId);
	}

	private static double assignmentUnits(Project project, long taskId, String resourceName) {
		NormalTask task = (NormalTask) project.findByUniqueId(taskId);
		Resource resource = project.getResourcePool().getResourceList().stream()
				.filter(candidate -> candidate.getName().equals(resourceName)).findFirst()
				.orElseThrow(() -> new AssertionError("Expected resource " + resourceName));
		for (java.util.Iterator<?> assignments = task.getAssignments().iterator(); assignments.hasNext();) {
			Assignment assignment = (Assignment) assignments.next();
			if (assignment.getResource() == resource) return assignment.getUnits();
		}
		throw new AssertionError("Expected assignment for task " + taskId + " and resource " + resourceName);
	}

	@Test
	void checkedInEnglishAndJapaneseCcpmSamplesLoadForVisualization() throws Exception {
		CriticalChainService service = new CriticalChainService();
		for (String name : new String[] { "CCPM path comparison English.mpo", "CCPM path comparison 日本語.mpo" }) {
			Project loaded = load(findSample(name));
			CriticalChainService.Settings settings = service.findSettings(loaded);
			org.junit.jupiter.api.Assertions.assertNotNull(settings, name);
			org.junit.jupiter.api.Assertions.assertTrue(settings.isEnabled(), name);
			// The comparison samples are a clean pre-CCPM plan. Applying CCPM is
			// part of the walkthrough, so no stale baseline may be embedded.
			org.junit.jupiter.api.Assertions.assertNull(service.findBaseline(loaded), name);
			List<Resource> resources = new ArrayList<>(loaded.getResourcePool().getResourceList());
			CriticalChainService.Analysis analysis = service.preview(loaded, resources, settings);
			org.junit.jupiter.api.Assertions.assertFalse(analysis.criticalTaskIds().isEmpty(), name);
			org.junit.jupiter.api.Assertions.assertFalse(analysis.graphEdges().isEmpty(), name);
			org.junit.jupiter.api.Assertions.assertEquals(0D, loaded.getPercentComplete(), 0.00001D, name);
			org.junit.jupiter.api.Assertions.assertTrue(analysis.criticalTaskIds().size() < taskCount(loaded), name);
		}
	}

	@Test
	void checkedInDataDescriptorMpoLoadsThroughTheFileImportPath() throws Exception {
		Project loaded = load(findSample("CCPM sample English.mpo"));
		org.junit.jupiter.api.Assertions.assertTrue(taskCount(loaded) > 0);
		org.junit.jupiter.api.Assertions.assertTrue(new CriticalChainService().findSettings(loaded).isEnabled());
	}

	@Test
	void checkedInTwentyTaskJapaneseCcpmSampleLoadsForVisualization() throws Exception {
		Project loaded = load(findSample("CCPM 標準システム導入 20タスク.mpo"));
		CriticalChainService service = new CriticalChainService();
		CriticalChainService.Settings settings = service.findSettings(loaded);
		org.junit.jupiter.api.Assertions.assertNotNull(settings);
		org.junit.jupiter.api.Assertions.assertTrue(settings.isEnabled());
		org.junit.jupiter.api.Assertions.assertNull(service.findBaseline(loaded));
		org.junit.jupiter.api.Assertions.assertEquals(20, taskCount(loaded));
		org.junit.jupiter.api.Assertions.assertEquals(0D, loaded.getPercentComplete(), 0.00001D,
			"the walkthrough must begin at the 0% / 0% fever-chart checkpoint");
		org.junit.jupiter.api.Assertions.assertEquals(0D, findByName(loaded, "要件定義").getPercentComplete(), 0.00001D);
		org.junit.jupiter.api.Assertions.assertEquals(0D, findByName(loaded, "基幹機能の実装").getPercentComplete(), 0.00001D);
		org.junit.jupiter.api.Assertions.assertEquals(0D, findByName(loaded, "結合テスト").getPercentComplete(), 0.00001D);
		for (java.util.Iterator<?> tasks = loaded.getTaskOutlineIterator(); tasks.hasNext();) {
			com.microproject.model.task.Task task = (com.microproject.model.task.Task) tasks.next();
			org.junit.jupiter.api.Assertions.assertFalse(task.isManuallyScheduled(), task.getName());
			org.junit.jupiter.api.Assertions.assertFalse(ScheduleDiagnosticsService.hasDependencyConflict(task), task.getName());
		}
		CriticalChainService.Analysis analysis = service.preview(loaded,
			new ArrayList<>(loaded.getResourcePool().getResourceList()), settings);
		org.junit.jupiter.api.Assertions.assertFalse(analysis.criticalTaskIds().isEmpty());
		org.junit.jupiter.api.Assertions.assertFalse(analysis.graphEdges().isEmpty());
	}

	@Test
	void checkedInCcpmPathSamplesAreAutomaticallyScheduledAndHonorPredecessors() throws Exception {
		for (String name : new String[] { "CCPM path comparison English.mpo", "CCPM path comparison 日本語.mpo" }) {
			Project loaded = load(findSample(name));
			for (java.util.Iterator<?> tasks = loaded.getTaskOutlineIterator(); tasks.hasNext();) {
				com.microproject.model.task.Task task = (com.microproject.model.task.Task) tasks.next();
				org.junit.jupiter.api.Assertions.assertFalse(task.isManuallyScheduled(), name + ": " + task.getName());
				org.junit.jupiter.api.Assertions.assertFalse(ScheduleDiagnosticsService.hasDependencyConflict(task),
					name + ": " + task.getName());
			}
		}
	}

	@Test
	void japaneseCcpmSampleStartsWithoutImportedCompletion() throws Exception {
		Project loaded = load(findSample("CCPM path comparison 日本語.mpo"));
		com.microproject.model.task.Task completedTask = findByName(loaded, "操作手順書");
		org.junit.jupiter.api.Assertions.assertNotNull(completedTask);
		org.junit.jupiter.api.Assertions.assertEquals(0D, completedTask.getPercentComplete(), 0.00001D);
		org.junit.jupiter.api.Assertions.assertEquals(0D, ((NormalTask) completedTask).getPercentWorkComplete(), 0.00001D);
	}

	@Test
	void historySampleRestoresFourCcpmObservations() throws Exception {
		Project loaded = load(findSample("CCPM 標準システム導入 20タスク（履歴付き）.mpo"));
		CriticalChainBufferHistory history = loaded.findTransientDocumentState(CriticalChainBufferHistory.class);
		org.junit.jupiter.api.Assertions.assertNotNull(history);
		org.junit.jupiter.api.Assertions.assertEquals(4, history.points().size());
		org.junit.jupiter.api.Assertions.assertEquals(50D, history.points().get(2).progressPercent(), 0.00001D);
		org.junit.jupiter.api.Assertions.assertEquals(55D, history.points().get(2).consumptionPercent(), 0.00001D);
	}

	@Test
	void retractedCcpmObservationSurvivesMpoSaveAndReloadAsAuditOnly() throws Exception {
		Project original = projectForRoundTrip();
		CriticalChainBufferHistory history = original.getOrCreateTransientDocumentState(
			CriticalChainBufferHistory.class, CriticalChainBufferHistory::new);
		CriticalChainBufferHistory.Point point = new CriticalChainBufferHistory.Point(
			java.time.Instant.parse("2026-09-11T00:00:00Z"), "planner", "Planner", 40D, 70D, "RED", "baseline-1");
		history.add(point);
		assertTrue(new com.microproject.schedule.ccpm.CriticalChainBufferHistoryService()
			.retract(original, point.observationId(), "Accidental status refresh", "planner", "Planner").changed());

		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(original, archive));
		Project loaded = loadFromBytes(archive.toByteArray());
		CriticalChainBufferHistory restored = loaded.findTransientDocumentState(CriticalChainBufferHistory.class);

		org.junit.jupiter.api.Assertions.assertNotNull(restored);
		assertTrue(restored.points().isEmpty(), "retracted point must not return to the visible chart after reload");
		assertEquals(1, restored.retractions().size());
		assertEquals(point.observationId(), restored.retractions().getFirst().observationId());
		assertEquals("Accidental status refresh", restored.retractions().getFirst().reason());
	}

	@Test
	void mpoRoundTripPreservesSheetTextStylesAndMarkedTasks() throws Exception {
		Project project = projectForRoundTrip();
		SheetTextStyles styles = SheetTextStyles.empty();
		styles.set(SheetTextStyleCategory.ALL,
			new SheetTextFormat("Arial", 12, 0x112233, true, false, false, false, null));
		styles.set(SheetTextStyleCategory.CRITICAL_TASKS,
			new SheetTextFormat("CriticalFont", 14, 0xFF0000, true, true, false, true, 0xFFFF00));
		firstTask(project).setMarked(true);
		project.setSheetTextStyles(styles);

		byte[] archive = saveProjectBytes(project);
		Map<String, byte[]> entries = readEntries(archive);
		assertTrue(entries.containsKey(MpoFileImporter.SHEET_TEXT_STYLES_ENTRY));
		assertTrue(entries.containsKey(MpoFileImporter.TASK_MARKED_ENTRY));

		Project reopened = loadFromBytes(archive);
		assertEquals(styles, reopened.getSheetTextStyles());
		assertTrue(firstTask(reopened).isMarked());
		assertFalse(reopened.isDirty(), "restoring persisted sheet styles must not dirty the project");
		Project.DirtyState beforeMarkedRestore = reopened.captureDirtyState();
		MpoTaskExtensionsJson.restoreTaskMarked(reopened, entries.get(MpoFileImporter.TASK_MARKED_ENTRY));
		assertEquals(beforeMarkedRestore, reopened.captureDirtyState(),
			"restoring the marked sidecar must preserve dirty and group-dirty state");
	}

	@Test
	void concurrentSidecarChangeIsRejectedWithoutLosingEitherEditorsState() throws Exception {
		Project initial = projectForRoundTrip();
		File shared = File.createTempFile("mpo-sidecar-conflict", ".mpo");
		shared.deleteOnExit();
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();

		Project local = load(shared);
		Project remote = load(shared);
		SheetTextStyles remoteStyles = SheetTextStyles.empty();
		remoteStyles.set(SheetTextStyleCategory.ALL,
			new SheetTextFormat("RemoteFont", 13, 0x123456, true, false, false, false, null));
		remote.setSheetTextStyles(remoteStyles);
		firstTask(remote).setMarked(true);
		MpoFileImporter remoteWriter = new MpoFileImporter();
		remoteWriter.setFileName(shared.getAbsolutePath());
		remoteWriter.setProject(remote);
		remoteWriter.exportFile();
		byte[] remoteArchive = Files.readAllBytes(shared.toPath());

		firstTask(local).setName("Local task edit");
		MpoFileImporter localWriter = new MpoFileImporter();
		localWriter.setFileName(shared.getAbsolutePath());
		localWriter.setProject(local);
		MpoConflictRecoveryException conflict = assertThrows(MpoConflictRecoveryException.class, localWriter::exportFile);
		assertTrue(conflict.conflicts().stream().anyMatch(value -> value.entityId().contains(MpoFileImporter.SHEET_TEXT_STYLES_ENTRY)));
		assertTrue(conflict.conflicts().stream().anyMatch(value -> value.entityId().contains(MpoFileImporter.TASK_MARKED_ENTRY)));
		org.junit.jupiter.api.Assertions.assertArrayEquals(remoteArchive, Files.readAllBytes(shared.toPath()),
			"the remote archive remains untouched when sidecar merge cannot be represented safely");
		assertEquals("Local task edit", firstTask(local).getName(), "the local in-memory task edit remains available");
		assertTrue(SheetTextStyles.resolve(firstTask(local)) == null,
			"the failed save must not mutate local sheet styles from the remote archive");

		local.setSheetTextStyles(remoteStyles);
		firstTask(local).setMarked(true);
		assertDoesNotThrow(localWriter::exportFile, "identical sidecar values may be saved after explicit resolution");
		Project merged = load(shared);
		assertEquals(remoteStyles, merged.getSheetTextStyles());
		assertTrue(firstTask(merged).isMarked());
		assertEquals("Local task edit", firstTask(merged).getName());
	}

	@Test
	void localOnlySidecarEditMergesWithRemoteTaskEdit() throws Exception {
		Project initial = projectForRoundTrip();
		File shared = File.createTempFile("mpo-local-sidecar", ".mpo");
		shared.deleteOnExit();
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(initial);
		seed.exportFile();

		Project local = load(shared);
		Project remote = load(shared);
		SheetTextStyles styles = SheetTextStyles.empty();
		styles.set(SheetTextStyleCategory.ALL,
			new SheetTextFormat("LocalFont", 12, 0x654321, false, true, false, false, null));
		local.setSheetTextStyles(styles);
		firstTask(remote).setName("Remote task edit");
		MpoFileImporter remoteWriter = new MpoFileImporter();
		remoteWriter.setFileName(shared.getAbsolutePath());
		remoteWriter.setProject(remote);
		remoteWriter.exportFile();

		MpoFileImporter localWriter = new MpoFileImporter();
		localWriter.setFileName(shared.getAbsolutePath());
		localWriter.setProject(local);
		assertDoesNotThrow(localWriter::exportFile, "an unchanged remote sidecar must not conflict with local-only style edits");
		Project merged = load(shared);
		assertEquals(styles, merged.getSheetTextStyles());
		assertEquals("Remote task edit", firstTask(merged).getName());
	}

	@Test
	void olderMpoFixtureWithoutSheetTextStylesLoadsWithAnEmptyStyleSet() throws Exception {
		Path fixture = Path.of("testdata", "mpo", "v024-1265-previous-writer.mpo");
		assertTrue(Files.isRegularFile(fixture), "legacy MPO fixture must be present");
		Project reopened = loadFromBytes(Files.readAllBytes(fixture));
		assertNotNull(reopened.getSheetTextStyles());
		assertTrue(reopened.getSheetTextStyles().isEmpty());
	}

	private Project loadFromBytes(byte[] mpo) throws Exception {
		return checkOpened(readFromBytes(mpo));
	}

	/** Raw stream load for rejection tests; a successful test must use a checked helper. */
	private static Project readFromBytes(byte[] mpo) throws Exception {
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		return reader.loadProject(new ByteArrayInputStream(mpo));
	}

	private Project load(MpoFileImporter reader, InputStream input) throws Exception {
		return checkOpened(reader.loadProject(input));
	}

	private Project importAndCheck(MpoFileImporter reader) throws Exception {
		reader.importFile();
		return checkOpened(reader.getProject());
	}

	private Project checkOpened(Project project) {
		assertNotNull(project, "a successful load must return a project");
		Project loaded = opened.open(project);
		ProjectInvariants.assertConsistent(loaded);
		return loaded;
	}

	private static DefaultSubProj findSubproject(Project project) {
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			Object task = tasks.next();
			if (task instanceof DefaultSubProj reference) return reference;
		}
		throw new AssertionError("Expected a subproject reference");
	}

	private static DefaultSubProj findSubprojectForId(Project project, long projectId) {
		java.util.List<Long> availableIds = new java.util.ArrayList<>();
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			Object task = tasks.next();
			if (task instanceof DefaultSubProj reference) {
				availableIds.add(reference.getSubprojectUniqueId());
				if (reference.getSubprojectUniqueId() == projectId)
					return reference;
			}
		}
		throw new AssertionError("Expected extracted subproject " + projectId + "; found " + availableIds);
	}

	private static void addEmbeddedReference(Project master, Project child, File childFile) {
		DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
		reference.setSubprojectFile(childFile.getAbsolutePath());
		master.connectTask(reference);
		master.addToDefaultOutline(null, NodeFactory.getInstance().createNode(reference));
	}

	private Project loadPod(File pod) throws Exception {
		LocalFileImporter reader = new LocalFileImporter();
		reader.setFileName(pod.getAbsolutePath());
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.importFile();
		return checkOpened(reader.getProject());
	}

	private static File findSample(String name) {
		for (String prefix : new String[] { "samples/", "../samples/", "../../samples/" }) {
			File sample = new File(prefix + name);
			if (sample.isFile()) return sample;
		}
		throw new AssertionError("Missing POD sample: " + name);
	}

	private static com.microproject.model.task.Task firstTask(Project project) {
		java.util.Iterator<?> tasks = project.getTaskOutlineIterator();
		if (!tasks.hasNext()) throw new AssertionError("Expected a task");
		return (com.microproject.model.task.Task) tasks.next();
	}

	private static com.microproject.model.task.Task findByName(Project project, String name) {
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			com.microproject.model.task.Task task = (com.microproject.model.task.Task) tasks.next();
			if (java.util.Objects.equals(name, task.getName())) return task;
		}
		throw new AssertionError("Expected task: " + name);
	}

	private static void write(ZipOutputStream zip, String name, byte[] content) throws IOException {
		zip.putNextEntry(new ZipEntry(name));
		zip.write(content);
		zip.closeEntry();
	}

	private static Map<String, byte[]> readEntries(byte[] archive) throws IOException {
		Map<String, byte[]> entries = new LinkedHashMap<String, byte[]>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				ByteArrayOutputStream content = new ByteArrayOutputStream();
				zip.transferTo(content);
				entries.put(entry.getName(), content.toByteArray());
			}
		}
		return entries;
	}

	private static ByteArrayOutputStream zip(Map<String, byte[]> entries) throws IOException {
		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(archive, StandardCharsets.UTF_8)) {
			for (Map.Entry<String, byte[]> entry : entries.entrySet()) write(zip, entry.getKey(), entry.getValue());
		}
		return archive;
	}

	private static void updateEntryChecksum(Map<String, byte[]> entries, String path) {
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		String marker = "path=\"" + path + "\" sha256=\"";
		int valueStart = manifest.indexOf(marker);
		if (valueStart < 0) throw new AssertionError("Missing manifest checksum for " + path);
		valueStart += marker.length();
		int valueEnd = manifest.indexOf('"', valueStart);
		manifest = manifest.substring(0, valueStart) + sha256(entries.get(path)) + manifest.substring(valueEnd);
		entries.put(MpoFileImporter.MANIFEST_ENTRY, manifest.getBytes(StandardCharsets.UTF_8));
	}

	private static String sha256(File file) throws IOException {
		try {
			byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
					.digest(java.nio.file.Files.readAllBytes(file.toPath()));
			return java.util.HexFormat.of().formatHex(digest);
		} catch (java.security.NoSuchAlgorithmException impossible) {
			throw new AssertionError(impossible);
		}
	}

	private static String sha256(byte[] bytes) {
		try {
			return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (java.security.NoSuchAlgorithmException impossible) {
			throw new AssertionError(impossible);
		}
	}

	private static byte[] legacyAssignmentCostXml(byte[] currentXml) throws IOException {
		String xml = new String(currentXml, StandardCharsets.UTF_8);
		java.util.regex.Pattern row = java.util.regex.Pattern.compile(
			"(<TimephasedData(?:\\s[^>]*)?>[\\s\\S]*?<Type>)(\\d+)(</Type>[\\s\\S]*?<Value>)([^<]+)(</Value>[\\s\\S]*?</TimephasedData>)");
		java.util.regex.Matcher matcher = row.matcher(xml);
		StringBuffer legacy = new StringBuffer(xml.length());
		while (matcher.find()) {
			int type = Integer.parseInt(matcher.group(2));
			boolean cost = false;
			for (int slot = 0; slot <= 10; slot++)
				if (type == com.microproject.exchange.mpx.converter.MpxImportState
						.assignmentBaselineCostType(slot)) { cost = true; break; }
			if (!cost) continue;
			String raw = new java.math.BigDecimal(matcher.group(4)).movePointLeft(2).stripTrailingZeros().toPlainString();
			matcher.appendReplacement(legacy, java.util.regex.Matcher.quoteReplacement(matcher.group(1)
				+ matcher.group(2) + matcher.group(3) + raw + matcher.group(5)));
		}
		matcher.appendTail(legacy);
		return legacy.toString().getBytes(StandardCharsets.UTF_8);
	}

	private static void updateManifestChecksum(Map<String, byte[]> entries, String path, byte[] content) {
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		String pattern = "(path=\\\"" + java.util.regex.Pattern.quote(path) + "\\\" sha256=\\\")[^\\\"]*(\\\")";
		manifest = manifest.replaceFirst(pattern, "$1" + sha256(content) + "$2");
		entries.put(MpoFileImporter.MANIFEST_ENTRY, manifest.getBytes(StandardCharsets.UTF_8));
	}

	private static String manifestDocumentId(Map<String, byte[]> entries) {
		return new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8)
				.replaceFirst("(?s).*documentId=\\\"([0-9a-f-]{36})\\\".*", "$1");
	}

	@Test
	void manualCostNativeProfileProtectsBothArchivePartsAndEmbeddedChildren(
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project child = projectForRoundTrip();
		child.setManualActualCostMode(true);
		File childFile = dir.resolve("manual-child.mpo").toFile();
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(child, out));
		byte[] childBytes = out.toByteArray();
		Files.write(childFile.toPath(), childBytes);
		Map<String, byte[]> parts = readEntries(childBytes);
		ManifestData manifest = MpoManifest.readManifest(parts.get(MpoFileImporter.MANIFEST_ENTRY),
			parts.get(MpoFileImporter.PROJECT_ENTRY));
		assertEquals("4.0", manifest.formatVersion());
		assertEquals("4.0", MpoManifest.validateMeta(parts.get(MpoFileImporter.META_ENTRY)));
		assertEquals(MpoFileImporter.sha256(parts.get(MpoFormatVersion.MANUAL_COST_ENTRY)),
			manifest.checksums().get(MpoFormatVersion.MANUAL_COST_ENTRY));
		assertTrue(loadFromBytes(childBytes).isManualActualCostMode());
		parts.put(MpoFormatVersion.MANUAL_COST_ENTRY, new byte[] { 42 });
		updateEntryChecksum(parts, MpoFormatVersion.MANUAL_COST_ENTRY);
		byte[] tampered = zip(parts).toByteArray();
		assertThrows(IOException.class, () -> readFromBytes(tampered));

		Project master = projectForRoundTrip();
		master.setMaster(true);
		addEmbeddedReference(master, child, childFile);
		out.reset();
		assertTrue(new MpoFileImporter().saveProject(master, out));
		parts = readEntries(out.toByteArray());
		manifest = MpoManifest.readManifest(parts.get(MpoFileImporter.MANIFEST_ENTRY),
			parts.get(MpoFileImporter.PROJECT_ENTRY));
		assertEquals("4.0", manifest.formatVersion());
		assertEquals("4.0", MpoManifest.validateMeta(parts.get(MpoFileImporter.META_ENTRY)));
		Project reopenedMaster = loadFromBytes(out.toByteArray());
		assertFalse(reopenedMaster.isManualActualCostMode());
		File extracted = new File(findSubproject(reopenedMaster).getSubprojectFile());
		assertTrue(extracted.isFile());
		assertTrue(loadFromBytes(Files.readAllBytes(extracted.toPath())).isManualActualCostMode());
	}

	@Test
	void manuallyEnabledDocumentCanReturnToOrdinaryNativeProfile() throws Exception {
		Project project = projectForRoundTrip();
		project.setManualActualCostMode(true);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, out));
		Project reopened = loadFromBytes(out.toByteArray());
		assertTrue(reopened.isManualActualCostMode());
		reopened.setManualActualCostMode(false);
		out.reset();
		assertTrue(new MpoFileImporter().saveProject(reopened, out));
		Map<String, byte[]> parts = readEntries(out.toByteArray());
		assertFalse(parts.containsKey(MpoFormatVersion.MANUAL_COST_ENTRY));
		assertEquals("2.0", MpoManifest.readManifest(parts.get(MpoFileImporter.MANIFEST_ENTRY),
			parts.get(MpoFileImporter.PROJECT_ENTRY)).formatVersion());
		assertEquals("2.0", MpoManifest.validateMeta(parts.get(MpoFileImporter.META_ENTRY)));
		assertFalse(loadFromBytes(out.toByteArray()).isManualActualCostMode());
	}

	@Test
	void legacyEmbeddedManualHeaderAlsoPromotesParentWithoutChangingChild(
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project child = projectForRoundTrip();
		child.setManualActualCostMode(true);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(child, out));
		Map<String, byte[]> parts = readEntries(out.toByteArray());
		parts.remove(MpoFormatVersion.MANUAL_COST_ENTRY);
		var manifest = MpoXmlRewriter.parse(parts.get(MpoFileImporter.MANIFEST_ENTRY));
		manifest.getDocumentElement().setAttribute("formatVersion", "2.0");
		var entries = manifest.getElementsByTagName("entry");
		for (int index = entries.getLength() - 1; index >= 0; index--) {
			var entry = (org.w3c.dom.Element) entries.item(index);
			if (MpoFormatVersion.MANUAL_COST_ENTRY.equals(entry.getAttribute("path")))
				entry.getParentNode().removeChild(entry);
		}
		parts.put(MpoFileImporter.MANIFEST_ENTRY, MpoXmlRewriter.serialize(manifest));
		parts.put(MpoFileImporter.META_ENTRY, MpoManifest.metaXml(parts).getBytes(StandardCharsets.UTF_8));
		updateEntryChecksum(parts, MpoFileImporter.META_ENTRY);
		byte[] legacy = zip(parts).toByteArray();
		assertTrue(loadFromBytes(legacy).isManualActualCostMode());
		File childFile = dir.resolve("legacy-manual.mpo").toFile();
		Files.write(childFile.toPath(), legacy);
		Project master = projectForRoundTrip();
		master.setMaster(true);
		addEmbeddedReference(master, child, childFile);
		out.reset();
		assertTrue(new MpoFileImporter().saveProject(master, out));
		parts = readEntries(out.toByteArray());
		assertEquals("4.0", MpoManifest.readManifest(parts.get(MpoFileImporter.MANIFEST_ENTRY),
			parts.get(MpoFileImporter.PROJECT_ENTRY)).formatVersion());
		assertArrayEquals(legacy, Files.readAllBytes(childFile.toPath()));
	}

}
