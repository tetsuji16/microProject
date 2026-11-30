/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectEvent;
import com.microproject.model.task.ProjectListener;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;
import com.microproject.util.UiServices;

/**
 * Integration coverage for LocalSession POD persistence.  This test belongs to
 * exchange because POD serialization requires Serializer and MicrosoftImporter,
 * both of which are supplied by that module through its provider service.
 */
class LocalSessionSaveTest {
	@BeforeEach
	void installSwingDispatcher() {
		UiDispatch.setDispatcher(new UiDispatcher() {
			@Override
			public void invokeLater(Runnable task) {
				SwingUtilities.invokeLater(task);
			}

			@Override
			public boolean isDispatchThread() {
				return SwingUtilities.isEventDispatchThread();
			}
		});
	}

	@AfterEach
	void restoreDispatcher() {
		UiDispatch.setDispatcher(null);
	}

	@TempDir
	Path tempDirectory;

	@Test
	void saveAsCompletesOnEventDispatchThreadAfterEachFileIsCommitted() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("save-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("save-test", false));

		Path original = tempDirectory.resolve("original.mpo");
		saveAndAwait(session, project, original, false);
		assertEquals(original.toString(), project.getFileName());

		Path copy = tempDirectory.resolve("another.mpo");
		saveAndAwait(session, project, copy, true);
		assertEquals(copy.toString(), project.getFileName());
		assertTrue(Files.size(original) > 0L);
		assertTrue(Files.size(copy) > 0L);
	}

	@Test
	void saveClearsDirtyAndNotifiesListenersOnEventDispatchThread() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("save-dirty-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.setGroupDirty(true);
		assertTrue(project.isGroupDirty(), "project must be dirty before save");

		CountDownLatch notified = new CountDownLatch(1);
		AtomicBoolean notifiedOnEdt = new AtomicBoolean();
		AtomicBoolean notifiedClean = new AtomicBoolean();
		project.addProjectListener(new ProjectListener() {
			@Override
			public void nameChanged(ProjectEvent e) {
			}

			@Override
			public void groupDirtyChanged(ProjectEvent e) {
				notifiedOnEdt.set(SwingUtilities.isEventDispatchThread());
				notifiedClean.set(!e.getProject().isGroupDirty());
				notified.countDown();
			}
		});

		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("save-dirty-test", false));
		Path destination = tempDirectory.resolve("dirty-cleared.mpo");
		saveAndAwait(session, project, destination, false);

		assertTrue(notified.await(15, TimeUnit.SECONDS), "groupDirtyChanged was not fired after save");
		assertTrue(notifiedOnEdt.get(), "groupDirtyChanged must be delivered on the event dispatch thread");
		assertTrue(notifiedClean.get(), "groupDirtyChanged must report a clean project");
		assertFalse(project.isGroupDirty(), "groupDirty must be cleared after save");
		assertFalse(project.needsSaving(), "needsSaving() must be false after save");
		assertTrue(Files.size(destination) > 0L, "saved file must exist");
	}

	@Test
	void recoverySnapshotDoesNotRenameOrMarkProjectClean() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("recovery-save", undoController), undoController);
		project.setGroupDirty(true);
		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("recovery-save", false));
		Path destination = tempDirectory.resolve("snapshot.recovery.pod");
		CountDownLatch completed = new CountDownLatch(1);
		SaveOptions options = new SaveOptions();
		options.setLocal(true);
		options.setFileName(destination.toString());
		options.setImporter(LocalSession.LOCAL_PROJECT_IMPORTER);
		options.setRecoverySnapshot(true);
		options.setPostSaving(value -> completed.countDown());

		session.getSaveProjectJob(Collections.singletonList(project), options).execute();

		assertTrue(completed.await(15, TimeUnit.SECONDS));
		assertTrue(Files.isRegularFile(destination));
		assertTrue(project.isGroupDirty());
		assertEquals(null, project.getFileName());
	}

	@Test
	void ordinaryPodSaveOptionsFailBeforeChooserOrWriter() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("ordinary-pod-save", undoController), undoController);
		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("ordinary-pod-save", false));
		Path destination = tempDirectory.resolve("ordinary.pod");
		AtomicBoolean chooserCalled = new AtomicBoolean();
		UiServices.FileChooserProvider previousChooser = UiServices.getFileChooserProvider();
		UiServices.setFileChooserProvider((save, selectedFileName, parent) -> {
			chooserCalled.set(true);
			return null;
		});
		try {
			SaveOptions options = new SaveOptions();
			options.setLocal(true);
			options.setFileName(destination.toString());
			options.setImporter(LocalSession.LOCAL_PROJECT_IMPORTER);
			assertThrows(IllegalArgumentException.class,
				() -> session.getSaveProjectJob(Collections.singletonList(project), options));
			SaveOptions mismatchedImporter = new SaveOptions();
			mismatchedImporter.setLocal(true);
			mismatchedImporter.setFileName(tempDirectory.resolve("wrong-importer.pod").toString());
			mismatchedImporter.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
			assertThrows(IllegalArgumentException.class,
				() -> session.getSaveProjectJob(Collections.singletonList(project), mismatchedImporter));
			assertFalse(chooserCalled.get(), "ordinary POD dispatch must fail before showing a chooser");
			assertFalse(Files.exists(destination), "ordinary POD dispatch must fail before invoking the writer");
			assertFalse(Files.exists(tempDirectory.resolve("wrong-importer.pod")),
				"MPO importer dispatch must not write to a POD-named target");
		} finally {
			UiServices.setFileChooserProvider(previousChooser);
		}
	}

	/** Issue #967: Save As over a remnant of another document replaces it and clears dirty. */
	@Test
	void saveAsReplacesFileHoldingAnotherDocument() throws Exception {
		Path destination = tempDirectory.resolve("remnant.mpo");
		DataFactoryUndoController firstUndo = new DataFactoryUndoController();
		Project remnant = Project.createProject(ResourcePool.createRourcePool("remnant", firstUndo), firstUndo);
		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("save-as-remnant", false));
		saveAndAwait(session, remnant, destination, true);

		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("replacement", undoController), undoController);
		project.setGroupDirty(true);
		saveAndAwait(session, project, destination, true);

		assertFalse(project.isGroupDirty(), "a confirmed save must clear the unsaved state");
		assertEquals(destination.toString(), project.getFileName());
	}

	/** Issue #1664: an Excel workbook is a data export and never becomes the document. */
	@Test
	void exportOnlySaveKeepsFileNameAndUnsavedState() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("export-save", undoController), undoController);
		project.setFileName("plan.mpo");
		project.setGroupDirty(true);
		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("export-save", false));
		Path destination = tempDirectory.resolve("table.xlsx");
		CountDownLatch completed = new CountDownLatch(1);
		SaveOptions options = new SaveOptions();
		options.setLocal(true);
		options.setSaveAs(true);
		options.setFileName(destination.toString());
		options.setImporter(LocalSession.MICROSOFT_PROJECT_IMPORTER);
		options.setExportOnly(true);
		options.setPostSaving(value -> completed.countDown());

		session.getSaveProjectJob(Collections.singletonList(project), options).execute();

		assertTrue(completed.await(15, TimeUnit.SECONDS));
		assertTrue(Files.size(destination) > 0L);
		assertEquals("plan.mpo", project.getFileName());
		assertTrue(project.isGroupDirty());
	}

	private static void saveAndAwait(LocalSession session, Project project, Path destination, boolean saveAs)
			throws Exception {
		CountDownLatch completed = new CountDownLatch(1);
		AtomicBoolean callbackOnEdt = new AtomicBoolean();
		AtomicBoolean fileVisibleToCallback = new AtomicBoolean();

		SaveOptions options = new SaveOptions();
		options.setLocal(true);
		options.setSaveAs(saveAs);
		options.setFileName(destination.toString());
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		options.setPostSaving(value -> {
			callbackOnEdt.set(SwingUtilities.isEventDispatchThread());
			fileVisibleToCallback.set(Files.isRegularFile(destination));
			completed.countDown();
		});

		Job job = session.getSaveProjectJob(Collections.singletonList(project), options);
		job.execute();

		assertTrue(completed.await(15, TimeUnit.SECONDS), "save completion callback did not run");
		assertTrue(callbackOnEdt.get(), "save completion must run on the event dispatch thread");
		assertTrue(fileVisibleToCallback.get(), "saved file must exist before completion is reported");
	}
}
