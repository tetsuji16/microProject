/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import com.microproject.configuration.Configuration;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.TaskSheetScheduleWorkflow;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ScheduleService;
import com.microproject.undo.DataFactoryUndoController;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BackwardProjectFinishAnchorTest {
	private static final long HOUR = 3_600_000L;
	private static final long FINISH = date("07-31") + 9 * HOUR;
	private static final List<String> DATES = List.of("06-17", "06-24", "07-01");

	private static long date(String day) {
		return Instant.parse("2030-" + day + "T08:00:00Z").toEpochMilli();
	}

	private Project create() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Local", undo);
		pool.setLocal(true);
		var p = Project.createProject(pool, undo);
		p.initialize(false, false);
		p.setStartDate(date("06-03"));
		var base = p.createScriptedTask();
		base.setName("Base");
		base.setDuration(2 * HOUR);
		p.setForward(false);
		p.setFinishDate(FINISH);
		p.recalculate();
		for (int i = 0; i < DATES.size(); i++) {
			var task = p.createScriptedTask();
			task.setName("T" + (i + 1));
			TaskSheetScheduleWorkflow.apply(task, "Field.duration", 2 * HOUR);
			TaskSheetScheduleWorkflow.apply(task, "Field.start", date(DATES.get(i)));
		}
		p.recalculate();
		return p;
	}

	private static void check(Project p) {
		assertFalse(p.isForward());
		assertEquals(FINISH, p.getFinishDate(), "backward planning input");
		assertEquals(FINISH, ((java.util.Date) Configuration.getFieldFromId("Field.finishDate").getValue(p)).getTime(),
			"editable Project Information value");
		for (int i = 0; i < DATES.size(); i++) {
			String name = "T" + (i + 1);
			var task = p.getTaskList().stream().filter(t -> name.equals(t.getName())).findFirst().orElseThrow();
			long start = date(DATES.get(i));
			assertEquals(start, task.getStart(), name + " start");
			assertEquals(start + 2 * HOUR, task.getEnd(), name + " finish");
		}
	}

	private static void write(Project p, Path file) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(p);
		writer.setFileName(file.toString());
		writer.exportFile();
		assertTrue(writer.markSavedAfterConfirmation(p));
	}

	private static String headerFinish(byte[] xml) throws Exception {
		var root = MspdiProjectBoundary.parseSecureDocument(xml).getDocumentElement();
		assertEquals("0", MspdiProjectBoundary.childText(root, "ScheduleFromStart", root.getNamespaceURI()));
		return MspdiProjectBoundary.childText(root, "FinishDate", root.getNamespaceURI());
	}

	@Test void nativeArchivePreservesInputThroughIndependentRestartAndRecalculation(@TempDir Path dir) throws Exception {
		var source = create();
		var file = dir.resolve("plan.mpo");
		try {
			assertNotEquals(FINISH, source.getEnd(), "this case must distinguish the roll-up from the input");
			write(source, file);
			try (var archive = new ZipFile(file.toFile()); var in = archive.getInputStream(archive.getEntry("content.xml"))) {
				assertEquals("2030-07-31T17:00:00", headerFinish(in.readAllBytes()));
			}
			check(source);
		} finally {
			source.dispose();
		}
		byte[] original = Files.readAllBytes(file);
		var log = dir.resolve("reopen.log");
		String binary = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win") ? "java.exe" : "java";
		var javaBin = Path.of(System.getProperty("java.home"), "bin", binary);
		var worker = new ProcessBuilder(javaBin.toString(), "-Djava.awt.headless=true", "-Dfile.encoding=UTF-8",
			"-Duser.timezone=" + java.util.TimeZone.getDefault().getID(), "-Djava.util.prefs.userRoot=" + dir.resolve("prefs"),
			"-cp", System.getProperty("java.class.path"), BackwardProjectFinishAnchorTest.class.getName(), file.toString())
			.redirectErrorStream(true).redirectOutput(log.toFile()).start();
		try {
			assertTrue(worker.waitFor(90, TimeUnit.SECONDS), "fresh process timed out");
			assertEquals(0, worker.exitValue(), () -> log.toFile().isFile() ? readLog(log) : "no worker log");
		} finally {
			if (worker.isAlive()) worker.destroyForcibly();
		}
		assertArrayEquals(original, Files.readAllBytes(file));
	}

	private static String readLog(Path log) {
		try { return Files.readString(log); } catch (java.io.IOException failure) { return failure.toString(); }
	}

	public static void main(String[] args) throws Exception {
		var loader = new MpoFileImporter();
		loader.setFileName(args[0]);
		loader.setProjectFactory(ProjectFactory.getInstance());
		loader.importFile();
		var p = loader.getProject();
		try {
			check(p);
			p.recalculate();
			check(p);
			p.recalculate();
			check(p);
		} finally {
			p.dispose();
		}
	}

	@Test void standardMspdiHeaderWritesTheEnteredFinish() throws Exception {
		var p = create();
		try {
			var bytes = new ByteArrayOutputStream();
			new MSPDISerializer().saveProjectOrThrow(p, bytes);
			assertEquals("2030-07-31T17:00:00", headerFinish(bytes.toByteArray()));
		} finally {
			p.dispose();
		}
	}

	@Test void standardXmlReopensWithTheSameFinishAndTaskDates(@TempDir Path dir) throws Exception {
		var source = create();
		var file = dir.resolve("plan.xml");
		try {
			var writer = new MicrosoftImporter();
			writer.setProject(source);
			writer.setFileName(file.toString());
			writer.exportFile();
		} finally {
			source.dispose();
		}
		var reader = new MicrosoftImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		var reopened = reader.getProject();
		try {
			check(reopened);
			reopened.recalculate();
			check(reopened);
		} finally {
			reopened.dispose();
		}
	}

	@Test void standardXmlOfAForwardProjectKeepsItsCalculatedFinish() throws Exception {
		var p = create();
		try {
			p.setForward(true);
			p.recalculate();
			var bytes = new ByteArrayOutputStream();
			new MSPDISerializer().saveProjectOrThrow(p, bytes);
			var root = MspdiProjectBoundary.parseSecureDocument(bytes.toByteArray()).getDocumentElement();
			assertEquals("1", MspdiProjectBoundary.childText(root, "ScheduleFromStart", root.getNamespaceURI()));
			assertEquals(java.time.LocalDateTime.ofEpochSecond(p.getEnd() / 1000, 0, java.time.ZoneOffset.UTC),
				java.time.LocalDateTime.parse(
					MspdiProjectBoundary.childText(root, "FinishDate", root.getNamespaceURI())));
		} finally {
			p.dispose();
		}
	}

	@Test void editingTheBackwardBoundaryAfterWriteCannotAcknowledgeTheOldFile(@TempDir Path dir) throws Exception {
		var p = create();
		try {
			var writer = new MpoFileImporter();
			var file = dir.resolve("earlier.mpo");
			writer.setProject(p);
			writer.setFileName(file.toString());
			writer.exportFile();
			p.setFinishDate(date("08-07") + 9 * HOUR);
			p.setDirty(true);
			assertFalse(writer.markSavedAfterConfirmation(p));
			assertTrue(p.isDirty());
			try (var archive = new ZipFile(file.toFile()); var in = archive.getInputStream(archive.getEntry("content.xml"))) {
				assertEquals("2030-07-31T17:00:00", headerFinish(in.readAllBytes()));
			}
		} finally {
			p.dispose();
		}
	}

	@Test void projectScheduleUndoRestoresFinishInputIndependentlyOfRollup() {
		var p = create();
		try {
			var undo = p.getUndoController();
			undo.clear();
			long newFinish = date("08-07") + 9 * HOUR;
			assertTrue(ScheduleService.getInstance().setInterval(this, p, p.getStart(), newFinish,
				new ScheduleInterval(p.getStart(), p.getEnd()), undo.getEditSupport()));
			assertEquals(newFinish, p.getFinishDate());
			undo.undo();
			check(p);
			undo.redo();
			assertEquals(newFinish, p.getFinishDate());
		} finally {
			p.dispose();
		}
	}
}
