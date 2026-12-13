/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.ProgressLineSettings;
import com.microproject.model.task.ProgressLineSettings.IntervalUnit;
import com.microproject.model.task.ProgressLineSettings.ReferenceDate;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class MpoProgressLinePersistenceTest {
	private static final ProgressLineSettings BOTH = new ProgressLineSettings(true, ReferenceDate.CURRENT_DATE,
		true, 2, IntervalUnit.DAY);
	private static final ProgressLineSettings RECURRING = new ProgressLineSettings(false, ReferenceDate.STATUS_DATE,
		true, 3, IntervalUnit.MONTH);

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path dir;

	@Test void unchangedProgressSurvivesNotesEditSamePathRepeatAndSaveAs() throws Exception {
		Path file = dir.resolve("same.mpo");
		save(create(BOTH), file);
		byte[] initial = settings(file);
		Project project = open(file);
		assertEquals(BOTH, project.getProgressLineSettings());
		project.setNotes("備考のみ");
		save(project, file);
		assertArrayEquals(initial, settings(file));
		Project reopened = open(file);
		assertEquals(BOTH, reopened.getProgressLineSettings());
		assertEquals("備考のみ", reopened.getNotes());
		save(reopened, file);
		assertArrayEquals(initial, settings(file));
		byte[] before = Files.readAllBytes(file);
		Path copy = dir.resolve("fresh.mpo");
		save(reopened, copy);
		assertArrayEquals(initial, settings(copy));
		assertEquals(BOTH, open(copy).getProgressLineSettings());
		assertArrayEquals(before, Files.readAllBytes(file));
	}

	@Test void hideResumeEditExplicitOffAndClearRemainDistinctWithoutReopeningOwner() throws Exception {
		Project owner = create(null);
		Path file = dir.resolve("changes.mpo");
		save(owner, file);
		byte[] absent = settings(file);
		save(owner, file);
		assertArrayEquals(absent, settings(file));
		assertNull(open(file).getProgressLineSettings());
		for (var visible : new ProgressLineSettings[] { BOTH, RECURRING }) {
			change(owner, file, visible);
			Project paused = change(owner, file, visible.withVisibility(false));
			change(owner, file, paused.getProgressLineSettings().withVisibility(true));
			assertEquals(visible, owner.getProgressLineSettings());
		}
		change(owner, file, ProgressLineSettings.defaults());
		change(owner, file, null);
		assertArrayEquals(absent, settings(file));
	}

	@Test void progressIsIndependentOfAnnotationAndCcpmInTheSameEntry() throws Exception {
		Project owner = create(BOTH);
		owner.chooseGanttAnnotation(Project.GanttAnnotation.TASK_NAME);
		new CriticalChainService().settings(owner).setBufferFraction(0.375);
		Path file = dir.resolve("mixed.mpo");
		save(owner, file);
		byte[] initial = settings(file);
		Project first = open(file);
		save(first, file);
		assertArrayEquals(initial, settings(file));
		Project second = change(first, file, RECURRING);
		assertEquals(Project.GanttAnnotation.TASK_NAME, second.getGanttAnnotationState().current());
		assertEquals(0.375, new CriticalChainService().settings(second).getBufferFraction());
	}

	@Test void remoteTaskAndAnnotationMergeWithoutTakingOverLocalProgress() throws Exception {
		Path file = dir.resolve("merge.mpo");
		save(create(BOTH), file);
		Project local = open(file);
		Project peer = open(file);
		peer.getTaskOutlineIterator().next().setName("Remote task");
		peer.chooseGanttAnnotation(Project.GanttAnnotation.HIDDEN);
		save(peer, file);
		Project merged = change(local, file, RECURRING);
		assertEquals("Remote task", merged.getTaskOutlineIterator().next().getName());
		assertEquals(Project.GanttAnnotation.HIDDEN, merged.getGanttAnnotationState().current());
		assertEquals(Project.GanttAnnotation.HIDDEN, local.getGanttAnnotationState().current());
		save(local, file);
		assertEquals(RECURRING, open(file).getProgressLineSettings());
	}

	@Test void receiptDescribesReplacedBytesEvenWhenTheLiveProjectHasChanged() throws Exception {
		Path file = dir.resolve("partial.mpo");
		Project owner = create(BOTH);
		save(owner, file);
		owner.setProgressLineSettings(RECURRING);
		owner.setDirty(true);
		var hidden = RECURRING.withVisibility(false);
		var writer = new MpoFileImporter() {
			@Override protected void moveTemporary(Path staged, Path target) throws IOException {
				super.moveTemporary(staged, target);
				owner.setProgressLineSettings(hidden);
			}
		};
		writer.setProject(owner);
		writer.setFileName(file.toString());
		assertThrows(MpoPartialApplyException.class, writer::exportFile);
		assertTrue(owner.needsSaving());
		assertEquals(hidden, owner.getProgressLineSettings());
		assertEquals(RECURRING, open(file).getProgressLineSettings());
		save(owner, file);
		assertEquals(hidden, open(file).getProgressLineSettings());
	}

	@Test void divergentAndRemoteOnlyChangesProtectTheDiskAndRecoverLocalProgress() throws Exception {
		Path file = dir.resolve("shared.mpo");
		save(create(BOTH), file);
		Project local = open(file);
		Project remote = open(file);
		change(remote, file, RECURRING);
		local.setNotes("not a progress edit");
		assertConflict(local, file, BOTH);
		local.setProgressLineSettings(BOTH.withVisibility(false));
		assertConflict(local, file, BOTH.withVisibility(false));
		assertEquals(RECURRING, open(file).getProgressLineSettings());
		// The independent writers have converged. Do not prompt or resurrect a prior value.
		change(local, file, RECURRING);
	}

	@Test void otherPathReceiptCannotAuthorizeOverwritingAnExternalClear() throws Exception {
		Path source = dir.resolve("original.mpo");
		Path other = dir.resolve("autosave.mpo");
		save(create(BOTH), source);
		Project local = open(source);
		change(open(source), source, null);
		change(local, other, null);
		local.setProgressLineSettings(RECURRING);
		assertConflict(local, source, RECURRING);
		assertNull(open(source).getProgressLineSettings());
		change(local, other, RECURRING);
	}

	@Test void unknownOwnerOrStreamCannotBorrowAnOpenDocumentsReceipt() throws Exception {
		Path file = dir.resolve("owned.mpo");
		Project owner = create(BOTH);
		save(owner, file);
		byte[] before = Files.readAllBytes(file);
		assertThrows(IOException.class, () -> save(create(RECURRING), file));
		assertArrayEquals(before, Files.readAllBytes(file));
		Project stream = opened.open(new MpoFileImporter().loadProject(new ByteArrayInputStream(before)));
		stream.setProgressLineSettings(RECURRING);
		assertConflict(stream, file, RECURRING);
		change(owner, file, RECURRING);
	}

	private void assertConflict(Project local, Path file, ProgressLineSettings expected) throws Exception {
		byte[] before = Files.readAllBytes(file);
		var modified = Files.getLastModifiedTime(file);
		local.setDirty(true);
		var conflict = assertThrows(MpoConflictRecoveryException.class, () -> save(local, file));
		assertTrue(conflict.conflicts().stream().anyMatch(c -> c.entityId().equals("mpo-sidecar:settings.xml#progressLines")));
		assertArrayEquals(before, Files.readAllBytes(file));
		assertEquals(modified, Files.getLastModifiedTime(file));
		assertTrue(local.needsSaving());
		assertEquals(expected, local.getProgressLineSettings());
		assertEquals(expected, open(conflict.recoveryCopy()).getProgressLineSettings());
	}

	private Project change(Project owner, Path file, ProgressLineSettings expected) throws Exception {
		owner.setProgressLineSettings(expected);
		owner.setDirty(true);
		save(owner, file);
		Project reopened = open(file);
		assertEquals(expected, reopened.getProgressLineSettings());
		assertEquals(expected, owner.getProgressLineSettings());
		return reopened;
	}

	private Project create(ProgressLineSettings progress) {
		var undo = new DataFactoryUndoController();
		Project p = Project.createProject(ResourcePool.createRourcePool("Progress", undo), undo);
		p.initialize(false, false);
		p.setLocal(true);
		p.setName("Progress lines");
		p.createScriptedTask().setName("Task");
		p.setProgressLineSettings(progress);
		return opened.open(p);
	}

	private static void save(Project p, Path file) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(p);
		writer.setFileName(file.toString());
		writer.exportFile();
		assertTrue(writer.confirmSavedState());
		assertTrue(writer.markSavedAfterConfirmation(p));
	}

	private Project open(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		return opened.open(reader.getProject());
	}

	private static byte[] settings(Path file) throws Exception {
		try (ZipFile zip = new ZipFile(file.toFile())) {
			return zip.getInputStream(zip.getEntry("settings.xml")).readAllBytes();
		}
	}
}
