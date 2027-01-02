/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.model.workboard.WorkBoardData;
import com.microproject.session.LocalSession;
import com.microproject.session.SessionFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Work board data across save, reload, dirty state and concurrent edits (#4060). */
class WorkBoardPersistenceTest {
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path directory;
	private long previousSeed;

	@BeforeEach
	void rememberSessionSeed() throws ReflectiveOperationException {
		previousSeed = localSeed().getLong(SessionFactory.getInstance().getLocalSession());
	}

	@AfterEach
	void restoreSessionSeed() throws ReflectiveOperationException {
		localSeed().setLong(SessionFactory.getInstance().getLocalSession(), previousSeed);
	}

	/** These tests use negative IDs, as the objects of an old document can have them. */
	private static Field localSeed() throws ReflectiveOperationException {
		Field seed = LocalSession.class.getDeclaredField("localSeed");
		seed.setAccessible(true);
		return seed;
	}

	@Test
	void applicationAssignedIdsAreWrittenAsSerializedIds() throws Exception {
		Project project = created();
		long taskId = task(project, "First").getUniqueId();
		long secondId = task(project, "Second").getUniqueId();
		long personId = resource(project, "Worker").getUniqueId();
		assertTrue(taskId < 0L && personId < 0L, "the ids under test are application assigned");
		WorkBoardData board = board(project, taskId, secondId, personId, "note");
		project.setWorkBoardData(board);
		Path file = directory.resolve("ids.mpo");
		save(project, file);

		assertEquals(board, project.findWorkBoardData().withProjectId(project.getUniqueId()), "saving keeps the live data");
		assertEquals(taskId, task(project, "First").getUniqueId());
		Project reopened = open(file);
		assertReferences(reopened);
		Path again = directory.resolve("ids-again.mpo");
		save(reopened, again);
		assertReferences(open(again));
	}

	@Test
	void aStaleReferenceDoesNotMoveToANewTask() throws Exception {
		Path file = savedBoard("stale.mpo");
		Project project = open(file);
		// A reference left over from a removed task, with the number the next export hands out.
		long staleId = 3L;
		project.setWorkBoardData(board(project, task(project, "First").getUniqueId(), staleId,
				resource(project, "Worker").getUniqueId(), "note"));
		project.remove(task(project, "Second"), project.getTaskOutline(), true, false, true);
		((NormalTask) project.createLocalTaskNode(null).getImpl()).setName("Third");
		save(project, file);

		Project reopened = open(file);
		long third = task(reopened, "Third").getUniqueId();
		assertEquals(staleId, third, "the new task takes the referenced serialized id");
		assertFalse(reopened.findWorkBoardData().visibleTaskIds().contains(third));
		assertEquals(2, reopened.findWorkBoardData().visibleTaskIds().size(), "the old reference is retained");
	}

	@Test
	void aConcurrentWorkBoardChangeIsReportedAndKept() throws Exception {
		Path file = savedBoard("shared.mpo");
		Project first = open(file);
		Project second = open(file);
		changeText(second, "from second");
		save(second, file);
		byte[] kept = Files.readAllBytes(file);

		changeText(first, "from first");
		MpoConflictRecoveryException conflict = assertThrows(MpoConflictRecoveryException.class,
				() -> save(first, file));
		assertTrue(conflict.conflicts().stream().anyMatch(c -> c.entityId().contains(WorkBoardCodec.ENTRY)));
		assertTrue(java.util.Arrays.equals(kept, Files.readAllBytes(file)), "the other user's file is untouched");
		assertEquals("from second", text(open(file)));
		assertEquals("from first", text(open(conflict.recoveryCopy())));
	}

	@Test
	void anUnchangedBoardElsewhereDoesNotConflict() throws Exception {
		Path file = savedBoard("quiet.mpo");
		Project first = open(file);
		Project second = open(file);
		save(second, file);
		changeText(first, "one");
		save(first, file);
		changeText(first, "two");
		save(first, file);
		assertEquals("two", text(open(file)));
	}

	@Test
	void onlyARealChangeMakesTheProjectDirty() throws Exception {
		Project project = open(savedBoard("dirty.mpo"));
		project.setGroupDirty(false);
		WorkBoardCodec.restore(project, WorkBoardCodec.write(project.findWorkBoardData()));
		assertFalse(project.isGroupDirty(), "loading leaves the project clean");
		WorkBoardData current = project.getWorkBoardData();
		project.setWorkBoardData(new WorkBoardData(current.projectId(), current.columns(), current.visibleTaskIds(),
				current.cardFields(), current.todayLists(), current.tasks(), current.labels(), current.sprints(),
				current.actuals(), current.goals(), current.comments(), current.attachments(), current.history()));
		assertFalse(project.isGroupDirty(), "an equal value changes nothing");
		changeText(project, "changed");
		assertTrue(project.isGroupDirty());
	}

	@Test
	void anUnreadableEntryDoesNotBlockThePlanAndIsKept() throws Exception {
		Path file = savedBoard("good.mpo");
		for (byte[] body : List.of("not json".getBytes(StandardCharsets.UTF_8),
				new String(entry(file), StandardCharsets.UTF_8).replace("\"attachments\"", "\"unknown\"")
						.getBytes(StandardCharsets.UTF_8))) {
			Path broken = directory.resolve("broken.mpo");
			WorkBoardCodecTest.writeArchiveWithEntry(file, broken, body);
			Project project = open(broken);
			assertNull(project.findWorkBoardData());
			assertThrows(IllegalStateException.class, () -> project.setWorkBoardData(open(file).getWorkBoardData()));
			assertThrows(IllegalStateException.class, () -> project.setWorkBoardData(null));
			assertThrows(java.io.IOException.class,
					() -> WorkBoardCodec.capture(project, java.util.Map.of(), java.util.Map.of(), null));
			assertThrows(IllegalStateException.class, () -> WorkBoardCodec.restore(project, null));
			assertThrows(IllegalStateException.class, () -> WorkBoardCodec.restore(project, entry(file)));
			assertNull(project.findWorkBoardData());
			task(project, "First").setName("Renamed");
			save(project, broken);
			Project reopened = open(broken);
			task(reopened, "Renamed");
			assertThrows(IllegalStateException.class, reopened::getWorkBoardData);
			assertTrue(java.util.Arrays.equals(body, entry(broken)), "unread bytes stay in the archive");
		}
	}

	@Test
	void commentAttachmentsKeepTheirOrder() throws Exception {
		List<String> order = List.of("z", "a", "m", "b");
		var attachments = order.stream().map(id -> new WorkBoardData.Attachment(id, id + ".txt", "text/plain")).toList();
		var data = new WorkBoardData(1L, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
			List.of(), List.of(), List.of(new WorkBoardData.Comment("c", 1L, 2L, "text", 0L, List.of(), order)),
			attachments, List.of());
		assertEquals(order, WorkBoardCodec.read(WorkBoardCodec.write(data)).comments().getFirst().attachmentIds());
	}

	@Test
	void theBoardOfAnotherProjectIsRefusedBeforeAnythingChanges() throws Exception {
		Project project = open(savedBoard("owner.mpo"));
		WorkBoardData own = project.getWorkBoardData();
		project.setGroupDirty(false);
		assertThrows(IllegalArgumentException.class,
			() -> project.setWorkBoardData(own.withProjectId(project.getUniqueId() - 1L)));
		assertEquals(own, project.findWorkBoardData());
		assertFalse(project.isGroupDirty());

		// The normal open replaces the saved UID of the project; its own board must still be editable and undoable.
		project.setSavedUniqueId(project.getUniqueId());
		project.setUniqueId(987654321L);
		project.setWorkBoardData(null);
		project.setWorkBoardData(own);
		assertEquals(own.comments(), project.findWorkBoardData().comments());
	}

	@Test
	void committedFixtureIsReadable() throws Exception {
		Project project = open(Path.of("testdata", "mpo", "work-board-v1.mpo"));
		assertReferences(project);
	}

	private static void assertReferences(Project project) {
		long first = task(project, "First").getUniqueId();
		long second = task(project, "Second").getUniqueId();
		long person = resource(project, "Worker").getUniqueId();
		assertEquals(board(project, first, second, person, "note"), project.findWorkBoardData());
	}

	private static WorkBoardData board(Project project, long first, long second, long person, String text) {
		return new WorkBoardData(project.getUniqueId(), List.of(), List.of(first, second), List.of(),
				List.of(new WorkBoardData.TodayList(person, 20_640L, List.of(second, first))),
				List.of(new WorkBoardData.TaskDetails(first, "", List.of(),
						List.of(new WorkBoardData.ChecklistItem("check", "item", false)))),
				List.of(), List.of(new WorkBoardData.Sprint("sprint", "One", MONDAY, MONDAY, List.of(second))),
				List.of(new WorkBoardData.Actual(second, "sprint", 1L, 0L, false, 0L)),
				List.of(new WorkBoardData.Goal("goal", "Goal", List.of(first))),
				List.of(new WorkBoardData.Comment("comment", first, person, text, MONDAY, List.of(person), List.of())),
				List.of(), List.of(new WorkBoardData.HistoryEntry("history", second, MONDAY, "name", "a", "b")));
	}

	private static void changeText(Project project, String text) {
		long first = task(project, "First").getUniqueId();
		long second = task(project, "Second").getUniqueId();
		project.setWorkBoardData(board(project, first, second, resource(project, "Worker").getUniqueId(), text));
	}

	private static String text(Project project) {
		return project.findWorkBoardData().comments().get(0).text();
	}

	private Path savedBoard(String name) throws Exception {
		Project project = created();
		changeText(project, "note");
		Path file = directory.resolve(name);
		save(project, file);
		return file;
	}

	private Project created() throws Exception {
		var undo = new DataFactoryUndoController();
		localSeed().setLong(SessionFactory.getInstance().getLocalSession(), -1_000_000_000L);
		ResourcePool pool = ResourcePool.createRourcePool("work-board-ids", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setLocal(true);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		for (String name : List.of("First", "Second")) {
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName(name);
		}
		project.getResourcePool().newResourceInstance().setName("Worker");
		project.recalculate();
		return opened.open(project);
	}

	private static Task task(Project project, String name) {
		return project.getTaskList().stream().filter(task -> name.equals(task.getName())).findFirst().orElseThrow();
	}

	private static ResourceImpl resource(Project project, String name) {
		return project.getResourcePool().getResourceList().stream().map(ResourceImpl.class::cast)
				.filter(resource -> name.equals(resource.getName())).findFirst().orElseThrow();
	}

	private static byte[] entry(Path file) throws Exception {
		try (ZipFile archive = new ZipFile(file.toFile(), StandardCharsets.UTF_8);
				var input = archive.getInputStream(archive.getEntry(WorkBoardCodec.ENTRY))) {
			return input.readAllBytes();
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
