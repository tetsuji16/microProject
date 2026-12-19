/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #2719: a recovery snapshot written to another file is not a baseline for the open file. */
class MpoRecoverySnapshotBaselineTest {
	private static final long PROJECT_START = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	private static final long ONE_DAY_LAG = Duration.getInstance(1d, TimeUnit.DAYS);
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path dir;

	@Test void snapshotBetweenLagEditAndSaveDoesNotTurnTheSaveIntoAConflict() throws Exception {
		Path source = dir.resolve("repro.mpo");
		save(created(), source);

		Project reopened = open(source);
		link(reopened, 0L);
		save(reopened, source);

		Project edited = open(source);
		setLag(edited, ONE_DAY_LAG);
		// The automatic recovery snapshot writes the unsaved lag to its own file.
		write(edited, dir.resolve("autosave.mpo"));
		task(edited, "Planning").setPercentWorkComplete(0.5d);
		edited.setDirty(true);
		save(edited, source);

		try (var files = Files.list(dir)) {
			assertTrue(files.noneMatch(path -> path.getFileName().toString().contains(".conflict-")));
		}
		Project result = open(source);
		assertEquals(ONE_DAY_LAG, edge(result).getLag());
		assertEquals(0.5d, task(result, "Planning").getPercentWorkComplete(), 1e-9);
	}

	@Test void snapshotDoesNotAuthorizeOverwritingAPeerLagChange() throws Exception {
		Path source = dir.resolve("shared.mpo");
		Project p = created();
		link(p, 0L);
		save(p, source);
		Project peer = open(source);
		setLag(p, ONE_DAY_LAG);
		write(p, dir.resolve("autosave.mpo"));
		setLag(peer, 2L * ONE_DAY_LAG);
		save(peer, source);
		byte[] preserved = Files.readAllBytes(source);

		var writer = new MpoFileImporter();
		writer.setProject(p);
		writer.setFileName(source.toString());
		assertThrows(MpoConflictRecoveryException.class, writer::exportFile);
		assertArrayEquals(preserved, Files.readAllBytes(source));
	}

	@Test void snapshotAndUnrelatedPeerTaskEditPreserveLagAndCivilMidnight() throws Exception {
		Path source = dir.resolve("combined.mpo");
		var authored = created();
		link(authored, 0L);
		var marker = useMidnightFinish(authored);
		save(authored, source);
		var local = open(source);
		var peer = open(source);
		assertEquals(marker, local.getCivilFinishDay());
		setLag(local, ONE_DAY_LAG);
		write(local, dir.resolve("autosave.mpo"));
		task(peer, "Implementation").setNotes("peer note after recovery snapshot");
		save(peer, source);
		// A merged write can intentionally withhold clean-save ACK until the live model refreshes.
		write(local, source);

		var result = open(source);
		assertEquals(ONE_DAY_LAG, edge(result).getLag());
		assertEquals("peer note after recovery snapshot", task(result, "Implementation").getNotes());
		assertEquals(marker.anchor(), result.getFinishDate());
		assertEquals(marker, result.getCivilFinishDay());
		try (var files = Files.list(dir)) {
			assertTrue(files.noneMatch(path -> path.getFileName().toString().contains(".conflict-")));
		}
	}

	@Test void snapshotCannotAuthorizeOverwritingPeerFinishOrLag() throws Exception {
		Path source = dir.resolve("combined-conflict.mpo");
		var authored = created();
		link(authored, 0L);
		var marker = useMidnightFinish(authored);
		save(authored, source);
		var local = open(source);
		var peer = open(source);
		setLag(local, ONE_DAY_LAG);
		var recoverySnapshot = dir.resolve("combined-autosave.mpo");
		write(local, recoverySnapshot);
		assertEquals(marker, open(recoverySnapshot).getCivilFinishDay());
		setLag(peer, 2L * ONE_DAY_LAG);
		long peerFinish = marker.anchor() + 17L * 3_600_000;
		peer.setFinishDate(peerFinish);
		assertEquals(peerFinish, peer.getFinishDate());
		save(peer, source);
		byte[] canonical = Files.readAllBytes(source);

		var failure = assertThrows(MpoConflictRecoveryException.class, () -> save(local, source));
		assertTrue(Files.isRegularFile(failure.recoveryCopy()));
		assertTrue(failure.conflicts().stream().anyMatch(conflict ->
			("mpo-sidecar:" + MpoCivilFinishDay.ENTRY).equals(conflict.entityId())));
		assertArrayEquals(canonical, Files.readAllBytes(source));
		var shared = open(source);
		assertEquals(2L * ONE_DAY_LAG, edge(shared).getLag());
		assertEquals(peerFinish, shared.getFinishDate());
		assertEquals(null, shared.getCivilFinishDay());
		var recovered = open(failure.recoveryCopy());
		assertEquals(ONE_DAY_LAG, edge(recovered).getLag());
		assertEquals(marker.anchor(), recovered.getFinishDate());
		assertEquals(marker, recovered.getCivilFinishDay());
	}

	private static Project.CivilFinishDay useMidnightFinish(Project project) throws Exception {
		var day = java.time.LocalDate.parse("2030-08-07");
		var zone = java.time.ZoneOffset.UTC; // Project schedule encodes its wall clock in UTC millis.
		var calendar = ((com.microproject.model.calendar.WorkingCalendar) project.getWorkCalendar()).makeScratchCopy();
		var exception = new com.microproject.model.calendar.WorkDay(day.atStartOfDay(zone).toInstant().toEpochMilli());
		var lateShift = new com.microproject.model.calendar.WorkingHours();
		lateShift.setInterval(0, 18 * 3_600_000, 0);
		exception.setWorkingHours(lateShift);
		calendar.addOrReplaceException(exception);
		project.setWorkCalendar(calendar);
		project.setForward(false);
		var marker = new Project.CivilFinishDay(day, zone, day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli());
		project.setFinishDate(marker.anchor(), marker);
		assertEquals(marker.anchor(), project.getFinishDate());
		return marker;
	}

	private Project created() throws Exception {
		var history = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("repro", history), history);
		project.initialize(false, false);
		project.setLocal(true);
		project.setName("repro");
		opened.open(project);
		project.setStart(PROJECT_START);
		var first = (NormalTask) project.createLocalTaskNode(null).getImpl();
		var second = (NormalTask) project.createLocalTaskNode(null).getImpl();
		first.setName("Planning");
		second.setName("Implementation");
		first.setDuration(3L * 8 * 3_600_000);
		second.setDuration(8L * 3_600_000);
		project.recalculate();
		return project;
	}

	private static NormalTask task(Project project, String name) {
		for (Object value : project.getTaskList())
			if (value instanceof NormalTask task && name.equals(task.getName())) return task;
		throw new AssertionError(name);
	}

	private static void link(Project project, long lag) throws Exception {
		DependencyService.getInstance().newDependency(task(project, "Planning"), task(project, "Implementation"),
			DependencyType.Kind.FS, lag, MpoRecoverySnapshotBaselineTest.class);
		project.recalculate();
		project.setDirty(true);
	}

	private static void setLag(Project project, long lag) throws Exception {
		DependencyService.getInstance().setFields(edge(project), lag, DependencyType.Kind.FS,
			MpoRecoverySnapshotBaselineTest.class);
		project.recalculate();
		project.setDirty(true);
	}

	private static Dependency edge(Project project) {
		var successor = task(project, "Implementation");
		assertEquals(1, successor.getPredecessorList().size());
		return (Dependency) successor.getPredecessorList().iterator().next();
	}

	private static MpoFileImporter write(Project p, Path file) throws Exception {
		var w = new MpoFileImporter();
		w.setProject(p);
		w.setFileName(file.toString());
		w.exportFile();
		return w;
	}

	private static void save(Project p, Path file) throws Exception {
		assertTrue(write(p, file).markSavedAfterConfirmation(p));
	}

	private Project open(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		return opened.open(reader.getProject());
	}
}
