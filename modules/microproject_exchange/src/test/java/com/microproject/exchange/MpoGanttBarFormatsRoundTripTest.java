/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.Task;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.GanttBarFormatOverrides;
import com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat;
import static org.junit.jupiter.api.Assertions.*;

class MpoGanttBarFormatsRoundTripTest {
	@TempDir Path temp;

	@Test
	void profileWithoutIndividualTaskFormatsSurvivesSaveReopenAndReset() throws Exception {
		Project first = newProject();
		Project second = newProject();
		formats(first).setTrackingProfile(false, true);
		formats(first).setTrackingProfile(true, false);
		Path path = temp.resolve("profiles.mpo");
		save(first, path);
		var reopened = open(path);
		assertTrue(formats(reopened).usesTracking(false));
		assertFalse(formats(reopened).usesTracking(true));
		assertFalse(formats(second).usesTracking(false));
		assertTrue(formats(second).usesTracking(true));
		formats(reopened).setTrackingProfile(false, false);
		formats(reopened).setTrackingProfile(true, true);
		save(reopened, path);
		assertTrue(formats(open(path)).isEmpty());
	}

	@Test
	void currentArchiveRetainsBothViewsByTaskUidAndClearingRemovesTheSidecar() throws Exception {
		Project project = newProject();
		var task = project.getTaskList().getFirst();
		var other = project.getTaskList().getLast();
		task.setUniqueId(-91001L);
		other.setUniqueId(-91002L);
		other.setName(task.getName()); // Names cannot identify which row owns the format.
		long uid = task.getUniqueId();
		long otherUid = other.getUniqueId();
		long start = task.getStart();
		long finish = task.getEnd();
		var standard = new BarFormat(0x123456, 0x654321, null, "TRIANGLE_UP");
		var tracking = new BarFormat(null, 0, 0xFFFFFF, "SQUARE");
		set(project, GanttBarFormatOverrides.STANDARD_VIEW, uid, standard);
		set(project, GanttBarFormatOverrides.TRACKING_VIEW, uid, tracking);
		set(project, GanttBarFormatOverrides.STANDARD_VIEW, Long.MAX_VALUE, standard);

		Path file = temp.resolve("formatted.mpo");
		save(project, file);
		try (ZipFile archive = new ZipFile(file.toFile())) {
			assertNotNull(archive.getEntry(MpoGanttBarFormats.ENTRY));
		}
		long storedUid = archivedTaskUid(file, uid);
		long storedOtherUid = archivedTaskUid(file, otherUid);
		assertNotEquals(storedUid, storedOtherUid);
		Project reloaded = open(file);
		Task same = taskByUid(reloaded, storedUid);
		Task sameNameNeighbor = taskByUid(reloaded, storedOtherUid);
		assertEquals(task.getName(), same.getName());
		assertEquals(same.getName(), sameNameNeighbor.getName());
		assertEquals(start, same.getStart());
		assertEquals(finish, same.getEnd());
		assertEquals(standard, formats(reloaded).get(GanttBarFormatOverrides.STANDARD_VIEW, storedUid));
		assertEquals(tracking, formats(reloaded).get(GanttBarFormatOverrides.TRACKING_VIEW, storedUid));
		assertEquals(BarFormat.automatic(), formats(reloaded).get(GanttBarFormatOverrides.STANDARD_VIEW, storedOtherUid));
		assertEquals(BarFormat.automatic(), formats(reloaded).get(GanttBarFormatOverrides.TRACKING_VIEW, storedOtherUid));
		assertEquals(BarFormat.automatic(), formats(reloaded).get(GanttBarFormatOverrides.STANDARD_VIEW, Long.MAX_VALUE));

		set(reloaded, GanttBarFormatOverrides.STANDARD_VIEW, storedUid, BarFormat.automatic());
		set(reloaded, GanttBarFormatOverrides.TRACKING_VIEW, storedUid, BarFormat.automatic());
		save(reloaded, file);
		try (ZipFile archive = new ZipFile(file.toFile())) {
			assertNull(archive.getEntry(MpoGanttBarFormats.ENTRY), "the retained old payload must not revive a clear");
		}
		assertTrue(formats(open(file)).isEmpty());
		assertEquals(storedUid, archivedTaskUid(file, storedUid));
	}

	@Test
	void lateLocalFormatEditIsNotAcknowledgedByAnOlderCommittedArchive() throws Exception {
		Project project = newProject();
		project.getTaskList().getFirst().setUniqueId(-91003L);
		long uid = project.getTaskList().getFirst().getUniqueId();
		var old = new BarFormat(null, 0x123456, null);
		set(project, GanttBarFormatOverrides.STANDARD_VIEW, uid, old);
		Path file = temp.resolve("receipt.mpo");
		MpoFileImporter writer = write(project, file);
		assertTrue(writer.confirmSavedState());
		set(project, GanttBarFormatOverrides.STANDARD_VIEW, uid, new BarFormat(null, 0xFEDCBA, null));
		assertFalse(writer.confirmSavedState());
		assertFalse(writer.markSavedAfterConfirmation(project));
		assertTrue(project.isDirty());
		assertEquals(Integer.valueOf(0xFEDCBA),
			formats(project).get(GanttBarFormatOverrides.STANDARD_VIEW, uid).getMiddleRgb());
		long storedUid = archivedTaskUid(file, uid);
		assertEquals(old, formats(open(file)).get(GanttBarFormatOverrides.STANDARD_VIEW, storedUid));
		save(project, file);
		// Overwrite serializes the isolated merged copy, whose task IDs were read
		// from the first archive and already use the canonical positive UID.
		assertEquals(storedUid, archivedTaskUid(file, storedUid));
		Project reopened = open(file);
		assertEquals(project.getTaskList().getFirst().getName(), taskByUid(reopened, storedUid).getName());
		assertEquals(Integer.valueOf(0xFEDCBA),
			formats(reopened).get(GanttBarFormatOverrides.STANDARD_VIEW, storedUid).getMiddleRgb());
	}

	@Test
	void authenticPreviousWriterFileWithoutFormatsKeepsAutomaticAndIsNotRewrittenOnOpen() throws Exception {
		Path fixture = Path.of("testdata", "mpo", "v024-1265-previous-writer.mpo");
		if (!Files.isRegularFile(fixture)) fixture = Path.of("modules", "microproject_exchange").resolve(fixture);
		byte[] original = Files.readAllBytes(fixture);
		Project legacy = open(fixture);
		assertTrue(formats(legacy).isEmpty());
		save(legacy, temp.resolve("upgraded.mpo"));
		assertTrue(formats(open(temp.resolve("upgraded.mpo"))).isEmpty());
		assertArrayEquals(original, Files.readAllBytes(fixture));
	}

	@Test
	void existingExternalPredecessorKeepsItsLocalShapeAndRemainsAReadOnlyReference() throws Exception {
		Project remote = newProject();
		Project local = newProject();
		remote.setUniqueId(321);
		local.setUniqueId(888);
		remote.setMaster(true);
		local.setMaster(true);
		Task foreign = remote.getTaskList().getFirst();
		foreign.setUniqueId(917);
		foreign.setProjectId(321);
		foreign.setId(87);
		foreign.setExternalProjectFile("missing-peer.mpo");
		var successor = local.getTaskList().getLast();
		successor.setName("Local successor");
		DependencyService.getInstance().newDependency(foreign, successor, DependencyType.Kind.FS, 0L, this);

		Path initial = temp.resolve("linked.mpo"), copy = temp.resolve("linked-copy.mpo");
		write(local, initial);
		byte[] original = Files.readAllBytes(initial);
		local = open(initial);
		var placeholder = local.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow();
		assertTrue(placeholder.isReadOnly());
		long uid = placeholder.getUniqueId();
		var shapeOnly = new BarFormat(null, null, null, "DIAMOND");
		set(local, GanttBarFormatOverrides.STANDARD_VIEW, uid, shapeOnly);
		save(local, copy);

		Project reloaded = open(copy);
		var referenced = reloaded.getTaskList().stream().filter(Task::isExternal).findFirst().orElseThrow();
		assertEquals(uid, referenced.getUniqueId());
		assertTrue(referenced.isReadOnly());
		assertEquals(placeholder.getExternalProjectFile(), referenced.getExternalProjectFile());
		var localSuccessor = reloaded.getTaskList().stream().filter(t -> "Local successor".equals(t.getName()))
			.findFirst().orElseThrow();
		var dependency = (Dependency) localSuccessor.getPredecessorList().findLeft(referenced);
		assertNotNull(dependency);
		assertSame(referenced, dependency.getPredecessor());
		assertEquals(shapeOnly, formats(reloaded).get(GanttBarFormatOverrides.STANDARD_VIEW, uid));
		assertEquals(BarFormat.automatic(), formats(reloaded).get(GanttBarFormatOverrides.STANDARD_VIEW,
			localSuccessor.getUniqueId()));
		assertArrayEquals(original, Files.readAllBytes(initial));
		assertFalse(Files.exists(temp.resolve("missing-peer.mpo")));
	}

	@Test
	void anAuthoredLiveFormatWithoutAWireIdentityCannotBeAcknowledged() throws Exception {
		Project project = newProject();
		long uid = project.getTaskList().getFirst().getUniqueId();
		var original = new BarFormat(null, 0x123456, null);
		set(project, GanttBarFormatOverrides.STANDARD_VIEW, uid, original);
		assertThrows(IOException.class, () -> MpoGanttBarFormats.capture(project, formats(project).snapshot(), "{}"));
		assertEquals(original, formats(project).get(GanttBarFormatOverrides.STANDARD_VIEW, uid));
		assertTrue(project.isDirty());
	}

	@Test
	void malformedColorsCannotPartiallyReplaceLiveStateAndNullMeansAutomatic() throws Exception {
		Project project = newProject();
		long uid = project.getTaskList().getFirst().getUniqueId();
		var original = new BarFormat(null, 0x123456, null);
		set(project, GanttBarFormatOverrides.STANDARD_VIEW, uid, original);
		String identities = "{\"" + uid + "\":" + uid + "}";
		String format = "{\"version\":1,\"barFormats\":[{\"taskUid\":" + uid
			+ ",\"view\":\"Gantt\",\"middleRgb\":";
		byte[] invalid = (format + "16777216}]}").getBytes(StandardCharsets.UTF_8);
		assertThrows(IOException.class, () -> MpoGanttBarFormats.restore(project, invalid, identities));
		assertEquals(original, formats(project).get(GanttBarFormatOverrides.STANDARD_VIEW, uid));
		MpoGanttBarFormats.restore(project, (format + "null}]}").getBytes(StandardCharsets.UTF_8), identities);
		assertEquals(BarFormat.automatic(), formats(project).get(GanttBarFormatOverrides.STANDARD_VIEW, uid));
	}

	private static long archivedTaskUid(Path file, long sourceUid) throws Exception {
		try (ZipFile archive = new ZipFile(file.toFile())) {
			var entry = archive.getEntry(MpoFileImporter.TASK_IDENTITIES_ENTRY);
			assertNotNull(entry);
			try (var in = archive.getInputStream(entry)) {
				Long stored = MpoSidecarJson.readTaskIdentities(in.readAllBytes()).get(sourceUid);
				assertNotNull(stored, "the source UID must have a canonical archive identity");
				assertTrue(stored > 0, "ordinary native task rows use positive MSPDI UIDs");
				return stored;
			}
		}
	}

	private static Task taskByUid(Project project, long canonicalUid) {
		return project.getTaskList().stream().filter(task -> task.getUniqueId() == canonicalUid)
			.findFirst().orElseThrow();
	}

	private static Project newProject() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("bar-format", undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		var milestone = project.createScriptedTask();
		milestone.setName("Milestone");
		milestone.setDuration(0);
		project.createScriptedTask().setName("Unformatted");
		project.recalculate();
		return project;
	}

	private static GanttBarFormatOverrides formats(Project project) {
		return project.getGanttBarFormatOverrides();
	}

	private static void set(Project project, String view, long id, BarFormat format) {
		formats(project).set(view, id, format);
		project.setDirty(true);
	}

	private static MpoFileImporter write(Project project, Path file) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		assertNotNull(writer.getCommittedNativeArchive());
		return writer;
	}

	private static void save(Project project, Path file) throws Exception {
		assertTrue(write(project, file).markSavedAfterConfirmation(project));
	}

	private static Project open(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setFileName(file.toString());
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.importFile();
		return reader.getProject();
	}
}
