/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mpxj.ProjectFile;
import org.mpxj.TaskMode;
import org.mpxj.mspdi.MSPDIReader;
import org.mpxj.reader.UniversalProjectReader;

import com.microproject.exchange.mpp.Mpp14Export;
import com.microproject.exchange.mpp.Mpp14Writer;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.ManualScheduleText;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Text typed into Start, Finish and Duration of a manually scheduled task (#4211), from the Project 2019 corpus. */
class ManualScheduleTextRoundTripTest {
	private static final Path CORPUS = Path.of("testdata/mpxj/project2019");
	private static final Path FIXTURE = Path.of("testdata/mpo/manual-schedule-text-v1.mpo");
	private static final String ENTRY = MpoManualScheduleText.ENTRY;
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	private static final ManualScheduleText PHASE = ManualScheduleText.of("  設計後  ", "nach \"Freigabe\" <b>", "");

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@ParameterizedTest
	@ValueSource(strings = { "task-textvalues-project2019-mpp14.mpp", "task-textvalues-project2019-mspdi.xml" })
	void typedTextSurvivesImportMpoAndXml(String name, @TempDir Path directory) throws Exception {
		Path source = CORPUS.resolve(name);
		byte[] original = Files.readAllBytes(source);
		Map<Integer, List<String>> expected = texts(new UniversalProjectReader().read(source.toFile()));
		assertEquals("AAA", expected.get(1).get(0));
		assertEquals("BBB", expected.get(2).get(1));
		assertEquals("CCC", expected.get(3).get(2));

		Project imported = importMicrosoft(source);
		assertEquals(expected, texts(exportXml(imported)), "import, XML");
		Path first = directory.resolve("first.mpo");
		save(imported, first);
		Project reopened = open(first);
		assertEquals(expected, texts(exportXml(reopened)), "import, MPO, XML");
		Path second = directory.resolve("second.mpo");
		save(reopened, second);
		assertEquals(expected, texts(exportXml(open(second))), "import, MPO, MPO, XML");
		assertArrayEquals(original, Files.readAllBytes(source));
	}

	@Test
	void mppExportKeepsTheText() throws Exception {
		Path source = CORPUS.resolve("task-textvalues-project2019-mpp14.mpp");
		ByteArrayOutputStream mpp = new ByteArrayOutputStream();
		new Mpp14Writer().write(Mpp14Export.snapshot(importMicrosoft(source)), mpp);
		assertEquals(texts(new UniversalProjectReader().read(source.toFile())),
			texts(new UniversalProjectReader().read(new ByteArrayInputStream(mpp.toByteArray()))));
	}

	/** Manual tasks with real dates, automatic tasks and the schedule stay as they were. */
	@ParameterizedTest
	@ValueSource(strings = { "task-links-project2019-mspdi.xml", "task-textvalues-project2019-mspdi.xml" })
	void theScheduleAndTasksWithoutTextDoNotChange(String name, @TempDir Path directory) throws Exception {
		Path source = CORPUS.resolve(name);
		ProjectFile original = new UniversalProjectReader().read(source.toFile());
		boolean typed = name.startsWith("task-textvalues");
		Path file = directory.resolve("plain.mpo");
		save(importMicrosoft(source), file);
		assertEquals(typed, entries(file).containsKey(ENTRY));
		String content = new String(entries(file).get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		for (String element : List.of("<StartText", "<FinishText", "<DurationText"))
			assertFalse(content.contains(element), element);
		ProjectFile saved = exportXml(open(file));
		assertEquals(texts(original), texts(saved));
		for (org.mpxj.Task task : original.getTasks()) {
			if (task.getUniqueID() == 0) continue;
			org.mpxj.Task copy = saved.getTaskByUniqueID(task.getUniqueID());
			assertEquals(task.getTaskMode(), copy.getTaskMode());
			assertEquals(task.getStart(), copy.getStart());
			assertEquals(task.getFinish(), copy.getFinish());
			assertEquals(task.getDuration().getDuration(), copy.getDuration().convertUnits(task.getDuration().getUnits(),
				saved.getProjectProperties()).getDuration());
		}
	}

	@Test
	void editsAreSavedAndTheLastOneRemovesTheEntry(@TempDir Path directory) throws Exception {
		Project project = project();
		Path file = directory.resolve("edited.mpo");
		save(project, file);
		Project reopened = open(file);
		NormalTask task = task(reopened, "Phase");
		assertEquals(PHASE, task.getManualScheduleText());
		assertEquals(task(project, "Phase").getStart(), task.getStart());
		assertTrue(task(reopened, "Manual").getManualScheduleText().isNone());
		assertTrue(task(reopened, "Automatic").getManualScheduleText().isNone());
		// Saving to the same file must not bring the replaced text back from it.
		task.setManualDates(task.getStart(), task.getEnd() + 24 * HOUR);
		save(reopened, file);
		Project again = open(file);
		assertEquals(ManualScheduleText.of("  設計後  ", null, ""), task(again, "Phase").getManualScheduleText());
		task(again, "Phase").setManuallyScheduled(false);
		save(again, file);
		assertFalse(entries(file).containsKey(ENTRY));
		assertTrue(task(open(file), "Phase").getManualScheduleText().isNone());
	}

	/** Two open documents can use the same task UIDs. */
	@Test
	void textStaysInItsDocument(@TempDir Path directory) throws Exception {
		Project typed = importMicrosoft(CORPUS.resolve("task-textvalues-project2019-mspdi.xml"));
		Project plain = importMicrosoft(CORPUS.resolve("task-links-project2019-mspdi.xml"));
		assertEquals("AAA", typed.findByUniqueId(1L).getManualScheduleText().start());
		assertTrue(plain.findByUniqueId(1L).getManualScheduleText().isNone());
		save(plain, directory.resolve("plain.mpo"));
		assertFalse(entries(directory.resolve("plain.mpo")).containsKey(ENTRY));
	}

	@Test
	void anEditMadeElsewhereWinsAndRecordsOfMissingTasksAreIgnored(@TempDir Path directory) throws Exception {
		Path file = directory.resolve("source.mpo");
		save(project(), file);
		String entry = new String(entries(file).get(ENTRY), StandardCharsets.UTF_8);
		Path changed = directory.resolve("changed.mpo");
		rewrite(file, changed, entry.replaceFirst("T17:00:00", "T16:00:00"));
		assertTrue(task(open(changed), "Phase").getManualScheduleText().isNone());
		rewrite(file, changed, entry.replaceFirst("\"taskUid\":\\d+", "\"taskUid\":999999"));
		assertTrue(task(open(changed), "Phase").getManualScheduleText().isNone());
		// A file without the entry, such as an older one, opens with the dates of content.xml.
		rewrite(file, changed, null);
		assertEquals(MONDAY, task(open(changed), "Phase").getStart());
		assertTrue(task(open(changed), "Phase").getManualScheduleText().isNone());
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"version\":2,\"tasks\":[]}", "{\"version\":1}", "{\"version\":1,\"tasks\":[{}]}",
		"{\"version\":1,\"tasks\":[{\"taskUid\":1,\"xml\":\"\"}]}",
		"{\"version\":1,\"tasks\":[{\"taskUid\":1,\"xml\":\"\",\"start\":5}]}",
		"{\"version\":1,\"tasks\":[{\"taskUid\":1,\"xml\":\"\",\"start\":\"a\"},{\"taskUid\":1,\"xml\":\"\",\"start\":\"a\"}]}" })
	void aDamagedEntryIsRefused(String entry, @TempDir Path directory) throws Exception {
		Path file = directory.resolve("source.mpo");
		save(project(), file);
		Path damaged = directory.resolve("damaged.mpo");
		rewrite(file, damaged, entry);
		assertThrows(IOException.class, () -> open(damaged));
	}

	@Test
	void committedFixtureIsReadable() throws Exception {
		Project project = open(FIXTURE);
		assertEquals(PHASE, task(project, "Phase").getManualScheduleText());
		assertEquals(MONDAY, task(project, "Phase").getStart());
		assertTrue(task(project, "Manual").getManualScheduleText().isNone());
		assertTrue(task(project, "Automatic").getManualScheduleText().isNone());
	}

	private Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("manual text", undo), undo);
		project.initialize(false, false);
		project.setName("Manual schedule text");
		project.setStartDate(MONDAY);
		for (String name : List.of("Phase", "Manual", "Automatic")) {
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName(name);
			task.setDuration(8 * HOUR);
		}
		project.recalculate();
		task(project, "Phase").setManuallyScheduled(true);
		task(project, "Phase").setManualScheduleText(PHASE);
		task(project, "Manual").setManuallyScheduled(true);
		return track(project);
	}

	private static NormalTask task(Project project, String name) {
		for (com.microproject.model.task.Task task : project.getTaskList())
			if (name.equals(task.getName())) return (NormalTask) task;
		throw new AssertionError(name);
	}

	private static Map<String, byte[]> entries(Path file) throws Exception {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		try (var zip = new ZipInputStream(Files.newInputStream(file))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				entries.put(entry.getName(), zip.readAllBytes());
		}
		return entries;
	}

	/** Copies an archive with the text entry replaced, or removed when {@code content} is null. */
	private static void rewrite(Path source, Path target, String content) throws Exception {
		Map<String, byte[]> entries = entries(source);
		assertNotNull(entries.remove(ENTRY));
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		String updated = content == null
			? manifest.replaceFirst("<[^<>]*path=\"" + Pattern.quote(ENTRY) + "\"[^<>]*/>", "")
			: manifest.replaceFirst("(path=\"" + Pattern.quote(ENTRY) + "\" sha256=\")[^\"]*",
				"$1" + MpoFileImporter.sha256(content.getBytes(StandardCharsets.UTF_8)));
		assertFalse(updated.equals(manifest));
		if (content != null) entries.put(ENTRY, content.getBytes(StandardCharsets.UTF_8));
		entries.put(MpoFileImporter.MANIFEST_ENTRY, updated.getBytes(StandardCharsets.UTF_8));
		try (var zip = new ZipOutputStream(Files.newOutputStream(target))) {
			for (var entry : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
				zip.closeEntry();
			}
		}
	}

	private static Map<Integer, List<String>> texts(ProjectFile file) {
		Map<Integer, List<String>> result = new TreeMap<>();
		for (org.mpxj.Task task : file.getTasks()) {
			if (task.getTaskMode() != TaskMode.MANUALLY_SCHEDULED) continue;
			result.put(task.getUniqueID(), Arrays.asList(task.getStartText(), task.getFinishText(), task.getDurationText()));
		}
		return result;
	}

	private static ProjectFile exportXml(Project project) throws Exception {
		MicrosoftImporter writer = new MicrosoftImporter();
		writer.setFileName("out.xml");
		ByteArrayOutputStream xml = new ByteArrayOutputStream();
		writer.saveProjectOrThrow(project, xml);
		return new MSPDIReader().read(new ByteArrayInputStream(xml.toByteArray()));
	}

	private Project importMicrosoft(Path path) throws Exception {
		MicrosoftImporter reader = new MicrosoftImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		return track(reader.getProject());
	}

	private static void save(Project project, Path path) throws Exception {
		MpoFileImporter writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
	}

	private Project open(Path path) throws Exception {
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		return track(reader.getProject());
	}

	private Project track(Project project) {
		opened.open(project);
		return project;
	}
}
