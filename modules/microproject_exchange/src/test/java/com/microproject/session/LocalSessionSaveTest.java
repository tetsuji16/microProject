/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.collaboration.CollaborationMetadataStore;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectEvent;
import com.microproject.model.task.ProjectFactory;
import com.microproject.port.SessionImporter;
import com.microproject.port.SessionImporterRegistry;
import com.microproject.model.task.ProjectListener;
import com.microproject.testsupport.TestAwait;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;
import com.microproject.util.UiServices;

/**
 * Integration coverage for LocalSession MPO persistence.  This test belongs to
 * exchange because MPO serialization requires Serializer and MicrosoftImporter,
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
		var origin = OpenProjectFileIdentity.capture(original.toString());
		assertNotNull(origin);
		assertEquals(origin, project.getOpenedFileIdentity());

		saveAndAwait(session, project, original, true);
		assertEquals(origin, project.getOpenedFileIdentity(), "same-file Save As does not retarget the document");
		saveAndAwait(session, project, original, false);
		assertEquals(origin, project.getOpenedFileIdentity(), "ordinary Save does not retarget the document");

		Path copy = tempDirectory.resolve("another.mpo");
		saveAndAwait(session, project, copy, true);
		assertEquals(copy.toString(), project.getFileName());
		assertEquals(OpenProjectFileIdentity.capture(copy.toString()), project.getOpenedFileIdentity());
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

	/** A copy export must never become the active document. */
	@Test
	void exportOnlySaveKeepsFileNameAndUnsavedState() throws Exception {
		for (String extension : java.util.List.of("xlsx", "mpp")) {
			checkCopyExport(extension);
		}
	}

	private void checkCopyExport(String extension) throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("export-save", undoController), undoController);
		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("export-save", false));
		Path original = tempDirectory.resolve(extension + "-source.mpo");
		saveAndAwait(session, project, original, false);
		var origin = project.getOpenedFileIdentity();
		assertNotNull(origin);
		project.setGroupDirty(true);
		Path destination = tempDirectory.resolve("table." + extension);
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
		assertEquals(original.toString(), project.getFileName());
		assertEquals(origin, project.getOpenedFileIdentity());
		assertTrue(project.isGroupDirty());
	}

	@Test
	void failedSaveAsDoesNotRebindFileOrIdentity() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("failed-save-as", undo), undo);
		var session = new LocalSession();
		session.setJobQueue(new JobQueue("failed-save-as", false));
		Path original = tempDirectory.resolve("original.mpo");
		saveAndAwait(session, project, original, false);
		var origin = project.getOpenedFileIdentity();
		assertNotNull(origin);
		project.setGroupDirty(true);
		var blockingFile = Files.createFile(tempDirectory.resolve("not-a-directory"));
		Path impossible = blockingFile.resolve("other.mpo");
		var options = new SaveOptions();
		options.setLocal(true);
		options.setSaveAs(true);
		options.setFileName(impossible.toString());
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		Job job = session.getSaveProjectJob(Collections.singletonList(project), options);
		CountDownLatch finished = new CountDownLatch(1);
		job.addCompletionRunnable(finished::countDown);
		job.execute();

		assertTrue(finished.await(15, TimeUnit.SECONDS));
		assertNotNull(job.getFailureException(), "the intended impossible Save As must fail");
		assertFalse(Files.exists(impossible));
		assertEquals(original.toString(), project.getFileName());
		assertEquals(origin, project.getOpenedFileIdentity());
		assertTrue(project.needsSaving());
	}

	@Test
	void staleSaveAsDoesNotRebindDespiteHavingWrittenAnOlderRevision() throws Exception {
		var session = new LocalSession();
		session.setJobQueue(new JobQueue("stale-save-as", false));
		Project project = namedProject("Original before latest edit");
		project.createScriptedTask().setName("Earlier task revision");
		Path original = tempDirectory.resolve("before.mpo");
		var initialJobDone = new CountDownLatch(1);
		saveAndAwait(session, project, original, false, initialJobDone);
		assertTrue(initialJobDone.await(15, TimeUnit.SECONDS), "the initial writer must release its reservation");
		var identity = project.getOpenedFileIdentity();
		assertNotNull(identity);
		var confirmed = new AtomicReference<Boolean>();
		var success = new AtomicBoolean();
		var rejection = new AtomicBoolean();
		var rejectionDelivered = new CountDownLatch(1);
		Path alternate = tempDirectory.resolve("different.mpo");
		try (AutoCloseable writer = replaceMpoImporter(() -> new MpoFileImporter() {
			@Override
			public void exportFile() throws Exception {
				super.exportFile();
				SwingUtilities.invokeAndWait(() -> {
					project.getTaskOutlineIterator().next().setName("Latest unsaved revision");
					project.setDirty(true);
				});
			}

			@Override
			public boolean confirmSavedState() {
				boolean result = super.confirmSavedState();
				confirmed.set(result);
				return result;
			}
		})) {
			var jobDone = new CountDownLatch(1);
			var options = new SaveOptions();
			options.setLocal(true);
			options.setSaveAs(true);
			options.setFileName(alternate.toString());
			options.setPostSaving(ignored -> success.set(true));
			options.setUnconfirmedSave(value -> {
				rejection.set(value == project && SwingUtilities.isEventDispatchThread());
				rejectionDelivered.countDown();
			});
			Job save = session.getSaveProjectJob(Collections.singletonList(project), options);
			save.addCompletionRunnable(jobDone::countDown);
			save.execute();
			assertTrue(jobDone.await(15, TimeUnit.SECONDS), "the save job must complete even when binding is not confirmed");
			assertTrue(rejectionDelivered.await(15, TimeUnit.SECONDS), "the unconfirmed-save callback must actually run");
		}
		assertFalse(success.get(), "an unconfirmed file binding must not run post-save success actions");
		assertTrue(rejection.get(), "the exact project receives terminal binding rejection on EDT");
		assertEquals(Boolean.FALSE, confirmed.get());
		assertTrue(Files.isRegularFile(alternate), "the writer really committed the older revision");
		assertEquals(original.toString(), project.getFileName());
		assertEquals(identity, project.getOpenedFileIdentity());
		assertEquals("Latest unsaved revision", project.getTaskOutlineIterator().next().getName());
		var reader = new MpoFileImporter();
		reader.setFileName(alternate.toString());
		reader.importFile();
		assertEquals("Earlier task revision", reader.getProject().getTaskOutlineIterator().next().getName());
		assertTrue(project.needsSaving());
	}

	@Test
	void missingCommittedSaveAsDestinationDoesNotDiscardTheCurrentBinding() throws Exception {
		var local = new LocalSession();
		local.setJobQueue(new JobQueue("missing-save-as-target", false));
		Project project = namedProject("Original native project");
		var task = project.createScriptedTask();
		task.setName("Original data");
		Path original = tempDirectory.resolve("original.mpo");
		Path alternate = tempDirectory.resolve("removed-at-acknowledgment.mpo");
		saveAndAwait(local, project, original, false);
		var originalIdentity = project.getOpenedFileIdentity();
		task.setName("Only the live model has this revision after the new path disappears");
		project.setDirty(true);
		var committedThenRemoved = new AtomicBoolean();
		var preliminarilyConfirmed = new AtomicBoolean();
		var accepted = new AtomicBoolean();
		var refused = new AtomicBoolean();
		try (AutoCloseable writer = replaceMpoImporter(() -> new MpoFileImporter() {
			@Override public void exportFile() throws Exception {
				super.exportFile();
				committedThenRemoved.set(Files.deleteIfExists(alternate));
			}

			@Override public boolean confirmSavedState() {
				boolean current = super.confirmSavedState();
				preliminarilyConfirmed.set(current);
				return current;
			}
		})) {
			var opt = new SaveOptions();
			opt.setLocal(true);
			opt.setSaveAs(true);
			opt.setFileName(alternate.toString());
			opt.setPostSaving(ignored -> accepted.set(true));
			opt.setUnconfirmedSave(value -> refused.set(value == project));
			var ended = new CountDownLatch(1);
			Job save = local.getSaveProjectJob(Collections.singletonList(project), opt);
			save.addCompletionRunnable(ended::countDown);
			save.execute();
			assertTrue(ended.await(15, TimeUnit.SECONDS));
			SwingUtilities.invokeAndWait(() -> { });
		}
		assertTrue(committedThenRemoved.get(), "an actual writer briefly created the alternate file");
		assertTrue(preliminarilyConfirmed.get(), "the in-memory revision survived; the path alone is unavailable");
		assertFalse(accepted.get(), "cannot acknowledge a new native file binding with an unavailable destination");
		assertTrue(refused.get());
		assertEquals(original.toString(), project.getFileName());
		assertEquals(originalIdentity, project.getOpenedFileIdentity());
		assertTrue(project.needsSaving());
	}

	@Test
	void changingAliasDuringTheFileBackedReadDoesNotPublishEitherModel() throws Exception {
		var session = new LocalSession();
		session.setJobQueue(new JobQueue("delayed-open", false));
		Path first = tempDirectory.resolve("alpha.mpo");
		Path second = tempDirectory.resolve("beta.mpo");
		saveAndAwait(session, namedProject("Alpha verified target"), first, false);
		saveAndAwait(session, namedProject("Beta changed target"), second, false);
		Path alias = tempDirectory.resolve("alias.mpo");
		try {
			Files.createSymbolicLink(alias, first);
		} catch (java.io.IOException | UnsupportedOperationException | SecurityException unavailable) {
			assumeTrue(false, "Symbolic links are unavailable: " + unavailable);
		}
		var options = new LoadOptions();
		options.setLocal(true);
		options.setFileName(alias.toString());
		options.setRequestedFileIdentity(OpenProjectFileIdentity.capture(alias.toString()));
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		var beganReading = new CountDownLatch(1);
		var resume = new CountDownLatch(1);
		var readName = new AtomicReference<String>();
		try (AutoCloseable reader = replaceMpoImporter(() -> new MpoFileImporter() {
			@Override
			public void importFile() throws Exception {
				beganReading.countDown();
				assertTrue(resume.await(15, TimeUnit.SECONDS));
				super.importFile();
				readName.set(getProject().getName());
			}
		})) {
			Job job = session.getLoadProjectJob(options);
			var completed = new CountDownLatch(1);
			job.addCompletionRunnable(completed::countDown);
			job.execute();
			try {
				assertTrue(beganReading.await(15, TimeUnit.SECONDS));
				Files.delete(alias);
				Files.createSymbolicLink(alias, second);
			} finally {
				resume.countDown();
			}
			assertTrue(completed.await(15, TimeUnit.SECONDS));
			assertEquals("Alpha verified target", readName.get(), "the MPO file-backed reader must stay on the captured source");
			assertNotNull(job.getFailureException());
			assertEquals(Messages.getString("Message.openLocalProjectPathChanged"), job.getFailureException().getMessage());
			assertNull(job.getCompletionResult(), "the mismatched live alias must not publish a model");
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void reopeningVerifiedSaveAsDestinationThroughFactoryKeepsTheDirtyOwner(boolean viaAlias) throws Exception {
		var local = SessionFactory.getInstance().getLocalSession();
		JobQueue previous = local.getJobQueue();
		local.setJobQueue(new JobQueue("reopen-existing-save-as-file", false));
		try {
			Path original = tempDirectory.resolve("original.mpo");
			Path copy = tempDirectory.resolve("copy.mpo");
			var seed = namedProject("Project retaining its document name");
			seed.createScriptedTask().setName("Original archive task");
			saveAndAwait(local, seed, original, false);
			byte[] originalBytes = Files.readAllBytes(original);
			var factory = ProjectFactory.createInstance();
			var initial = explicitOpenRequest(local, original);
			Project model = openAndAwait(factory, initial);
			assertNotNull(model);
			var task = model.getTaskOutlineIterator().next();
			task.setName("Saved copy content");
			saveAndAwait(local, model, copy, true);
			byte[] copiedBytes = Files.readAllBytes(copy);
			task.setName("Unsaved copy edit");
			task.setDirty(true);
			assertTrue(model.needsSaving());
			assertEquals(initial.getId(), model.getUniqueId(), "Save As keeps the live model's legacy numeric association");

			var sidecar = CollaborationMetadataStore.buildSidecarFile(copy.toFile());
			var owner = new CollaborationSession(model, copy.toString(), "copy-owner");
			owner.start();
			model.setCollaborationSession(owner);
			try {
				assertTrue(owner.tryAcquireTaskLock(task));
				Path selected = copy;
				if (viaAlias) {
					try {
						selected = Files.createSymbolicLink(tempDirectory.resolve("same-data-alias.mpo"), copy);
					} catch (java.io.IOException | UnsupportedOperationException | SecurityException unavailable) {
						assumeTrue(false, "Symbolic links are unavailable: " + unavailable);
					}
				}
				var request = explicitOpenRequest(local, selected);
				assertTrue(request.getId() != initial.getId(), "destination absent from original numeric alias");
				request.setCollaborationEnabled(true);
				var selectedSidecar = CollaborationMetadataStore.buildSidecarFile(selected.toFile());
				request.setSidecarFileName(selectedSidecar.getAbsolutePath());
				Project live;
				try (var importerSpy = replaceMpoImporter(() -> {
					throw new AssertionError("the verified current owner must be found before importer creation");
				})) {
					live = openAndAwait(factory, request);
				}
				assertSame(model, live);
				assertEquals(copy.toString(), live.getFileName());
				assertEquals(OpenProjectFileIdentity.capture(copy.toString()), live.getOpenedFileIdentity());
				assertEquals("Unsaved copy edit", task.getName());
				assertTrue(live.needsSaving());
				assertSame(owner, live.getCollaborationSession());
				assertTrue(owner.getLocalLocks().contains(task.getUniqueId()));
				assertTrue(sidecar.isFile());

				if (viaAlias) {
					assertFalse(selectedSidecar.isFile(), "reuse must not start a new collaboration sidecar for an alias");
					var stale = explicitOpenRequest(local, selected);
					Files.delete(selected);
					Files.createSymbolicLink(selected, original);
					try (var importerSpy = replaceMpoImporter(() -> {
						throw new AssertionError("a stale captured owner must not import the retargeted file");
					})) {
						assertNull(openAndAwait(factory, stale), "reuse must still verify the captured selected path");
					}
					assertTrue(model.needsSaving());
					assertSame(owner, model.getCollaborationSession());
					assertTrue(owner.getLocalLocks().contains(task.getUniqueId()));
					assertEquals(OpenProjectFileIdentity.capture(copy.toString()), model.getOpenedFileIdentity());
				}
				var owners = new java.util.concurrent.atomic.AtomicInteger();
				factory.getPortfolio().forProjects(project -> {
					assertSame(model, project, "only the already-open model may be registered");
					owners.incrementAndGet();
				});
				assertEquals(1, owners.get());
				assertArrayEquals(originalBytes, Files.readAllBytes(original));
				assertArrayEquals(copiedBytes, Files.readAllBytes(copy));
			} finally {
				model.setCollaborationSession(null);
				owner.stop();
			}
		} finally {
			local.setJobQueue(previous);
		}
	}

	@Test
	void queuedOpenAdoptsTheSaveAsOwnerWhichWasBoundAfterFileSelection() throws Exception {
		var local = SessionFactory.getInstance().getLocalSession();
		JobQueue previous = local.getJobQueue();
		local.setJobQueue(new JobQueue("open-selected-while-saving-as", false));
		var writing = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		try {
			Path original = tempDirectory.resolve("opened-original.mpo");
			Path destination = tempDirectory.resolve("already-existing-save-as.mpo");
			var seed = namedProject("Native source");
			seed.createScriptedTask().setName("Persisted in original");
			saveAndAwait(local, seed, original, false);
			saveAndAwait(local, namedProject("Pre-existing destination file"), destination, false);
			byte[] originalBytes = Files.readAllBytes(original);
			var factory = ProjectFactory.createInstance();
			Project model = openAndAwait(factory, explicitOpenRequest(local, original));
			assertNotNull(model);
			var task = model.getTaskOutlineIterator().next();
			task.setName("New saved content");
			var detached = new AtomicReference<Project>();
			try (var importerSpy = replaceMpoImporter(() -> new MpoFileImporter() {
				@Override public void exportFile() throws Exception {
					writing.countDown();
					assertTrue(release.await(15, TimeUnit.SECONDS));
					super.exportFile();
				}
				@Override public void importFile() throws Exception {
					super.importFile();
					detached.set(getProject());
				}
			})) {
				var save = new SaveOptions();
				save.setLocal(true);
				save.setSaveAs(true);
				save.setFileName(destination.toString());
				save.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
				var savedBytes = new AtomicReference<byte[]>();
				save.setPostSaving(ignored -> {
					task.setName("Unsaved new edit");
					task.setDirty(true);
					try {
						savedBytes.set(Files.readAllBytes(destination));
					} catch (java.io.IOException error) {
						throw new java.io.UncheckedIOException(error);
					}
				});
				Job saving = local.getSaveProjectJob(Collections.singletonList(model), save);
				Thread exporter = new Thread(saving::execute, "save-as-to-existing");
				exporter.start();
				assertTrue(writing.await(10, TimeUnit.SECONDS));
				assertEquals(original.toString(), model.getFileName(), "Save As has not bound the destination yet");

				var request = explicitOpenRequest(local, destination);
				var openDone = new CountDownLatch(1);
				var openResult = new AtomicReference<Object>();
				request.setEndSwingClosure(result -> {
					openResult.set(result);
					openDone.countDown();
				});
				try {
					// File/Open has selected a real file while Save As owns the queue.
					// Its canonical file already exists; there is not yet a frame for it.
					SwingUtilities.invokeAndWait(() -> factory.openProject(request));
				} finally {
					release.countDown();
				}
				assertTrue(openDone.await(15, TimeUnit.SECONDS));
				assertNotNull(savedBytes.get(), "actual confirmed native Save As must have rebound the project");
				assertNotNull(detached.get(), "late case must reach a genuine detached native import");
				assertTrue(detached.get() != model);
				assertSame(model, openResult.get());
				assertEquals(destination.toString(), model.getFileName());
				assertTrue(model.needsSaving());
				assertEquals("Unsaved new edit", task.getName());
				factory.getPortfolio().forProjects(open -> assertTrue(open != detached.get(), "never publish the detached model"));
				assertArrayEquals(originalBytes, Files.readAllBytes(original));
				assertArrayEquals(savedBytes.get(), Files.readAllBytes(destination));
				exporter.join(5000L);
			}
		} finally {
			release.countDown();
			local.setJobQueue(previous);
		}
	}

	@Test
	void admittedSameFileOpenDoesNotReuseAnOwnerWithAQueuedClose() throws Exception {
		var local = SessionFactory.getInstance().getLocalSession();
		JobQueue previous = local.getJobQueue();
		var pauseOpen = new AtomicBoolean();
		var openAdmitted = new CountDownLatch(1);
		var releaseOpen = new CountDownLatch(1);
		var queuedClose = new AtomicReference<Job>();
		JobQueue queue = new JobQueue("verified-open-with-owner-closing", false) {
			@Override
			public void scheduleOrJoinRetained(Job job, Supplier<String> resolver,
					Consumer<AdmissionTicket> admitted, BiConsumer<Job, AdmissionTicket> coalesced) {
				boolean pause = pauseOpen.getAndSet(false);
				super.scheduleOrJoinRetained(job, resolver, ticket -> {
					admitted.accept(ticket);
					if (!pause) return;
					openAdmitted.countDown();
					try {
						assertTrue(releaseOpen.await(15, TimeUnit.SECONDS));
					} catch (InterruptedException failure) {
						Thread.currentThread().interrupt();
						throw new AssertionError(failure);
					}
				}, coalesced);
			}

			@Override public boolean trySchedule(Job job) {
				if (!job.getQueueAdmissionKey().startsWith("close-local-project:"))
					return super.trySchedule(job);
				// The public close command has reserved the owner. Delay only
				// the execution of the real close job until Open has published.
				assertTrue(queuedClose.compareAndSet(null, job));
				return true;
			}
		};
		local.setJobQueue(queue);
		try {
			Path file = tempDirectory.resolve("pending-close.mpo");
			var seed = namedProject("Existing close owner");
			seed.createScriptedTask().setName("Saved task");
			saveAndAwait(local, seed, file, false);
			byte[] archive = Files.readAllBytes(file);
			var factory = ProjectFactory.createInstance();
			var owner = openAndAwait(factory, explicitOpenRequest(local, file));
			assertNotNull(owner);
			// Open publishes its callback before the queue releases the retained file key.
			// This test needs a new admission, not a request joined to the setup Open.
			TestAwait.awaitTrue(() -> !queue.hasExecutingJobs(), Duration.ofSeconds(10),
					"setup Open to release its file admission");
			var task = owner.getTaskOutlineIterator().next();
			task.setName("Unsaved edit stays on owner");
			task.setDirty(true);

			var sameFile = explicitOpenRequest(local, file);
			var outcome = new AtomicReference<Object>(new Object());
			var completed = new CountDownLatch(1);
			sameFile.setEndSwingClosure(value -> {
				outcome.set(value);
				completed.countDown();
			});
			try (var importerSpy = replaceMpoImporter(() -> {
				throw new AssertionError("the captured same-file owner is a reuse request, not a second import");
			})) {
				pauseOpen.set(true);
				SwingUtilities.invokeAndWait(() -> factory.openProject(sameFile));
				try {
					assertTrue(openAdmitted.await(10, TimeUnit.SECONDS));
					assertFalse(factory.hasPendingClose(owner));
					SwingUtilities.invokeAndWait(() -> factory.removeProject(owner, true, false, true));
					assertNotNull(queuedClose.get());
					assertTrue(factory.hasPendingClose(owner));
				} finally {
					releaseOpen.countDown();
				}
				assertTrue(completed.await(15, TimeUnit.SECONDS));
			}
			assertNull(outcome.get(), "Open must reject the owner that acquired a pending Close after Open admission");
			assertTrue(factory.hasPendingClose(owner), "the Open refusal must not cancel the separate Close");
			assertSame(owner, factory.findFromId(owner.getUniqueId()));
			assertEquals(OpenProjectFileIdentity.capture(file.toString()), owner.getOpenedFileIdentity());
			assertEquals(file.toString(), owner.getFileName());
			assertTrue(owner.needsSaving());
			assertEquals("Unsaved edit stays on owner", task.getName());
			assertArrayEquals(archive, Files.readAllBytes(file));
		} finally {
			releaseOpen.countDown();
			Job unfinishedClose = queuedClose.get();
			if (unfinishedClose != null) {
				unfinishedClose.cancel();
				unfinishedClose.execute();
			}
			local.setJobQueue(previous);
		}
	}

	private static Project openAndAwait(ProjectFactory factory, LoadOptions request) throws Exception {
		var result = new AtomicReference<Object>();
		var completed = new CountDownLatch(1);
		request.setEndSwingClosure(value -> {
			result.set(value);
			completed.countDown();
		});
		SwingUtilities.invokeAndWait(() -> factory.openProject(request));
		assertTrue(completed.await(15, TimeUnit.SECONDS));
		return (Project) result.get();
	}

	@Test
	void conflictingLocalDescriptorDoesNotRecoverDifferentOpenProject() throws Exception {
		var session = SessionFactory.getInstance().getLocalSession();
		JobQueue previous = session.getJobQueue();
		session.setJobQueue(new JobQueue("local-id-recovery", false));
		try {
			Path first = tempDirectory.resolve("Aa.mpo");
			Path second = tempDirectory.resolve("BB.mpo");
			Project project = namedProject("Alpha already open");
			saveAndAwait(session, project, first, false);
			saveAndAwait(session, namedProject("Beta not opened yet"), second, false);
			long id = session.registerProjectFile(first.toString());
			assertTrue(id > 0);
			assertEquals(id, session.registerProjectFile(second.toString()), "fixture must hit the actual descriptor ID collision");
			project.setUniqueId(id);
			ProjectFactory factory = ProjectFactory.createInstance();
			factory.addProject(project, false, false);
			var options = new LoadOptions();
			options.setLocal(true);
			options.setId(id);
			options.setFileName(second.toString());
			options.setRequestedFileIdentity(OpenProjectFileIdentity.capture(second.toString()));
			options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
			var result = new AtomicReference<Object>();
			var completed = new CountDownLatch(1);
			options.setEndSwingClosure(value -> {
				result.set(value);
				completed.countDown();
			});
			factory.openProject(options);

			assertTrue(completed.await(15, TimeUnit.SECONDS));
			Project beta = assertInstanceOf(Project.class, result.get(), "Beta must open as its own document");
			assertNotSame(project, beta, "an open of Beta may not recover the unrelated Alpha model");
			assertNotEquals(id, beta.getUniqueId(), "Beta gets a runtime ID that Alpha does not carry");
			assertSame(beta, factory.findFromId(beta.getUniqueId()));
			assertEquals(OpenProjectFileIdentity.capture(second.toString()), beta.getOpenedFileIdentity());
			assertEquals("Alpha already open", factory.findFromId(id).getName());
			assertEquals(OpenProjectFileIdentity.capture(first.toString()), project.getOpenedFileIdentity());
			assertEquals(first.toString(), project.getFileName());
		} finally {
			session.setJobQueue(previous);
		}
	}

	/** Issue #2226: Save As leaves the original's runtime ID on the copy; reopening the original must not show the copy. */
	@Test
	void originalOpensAsItsOwnDocumentWhileTheSaveAsCopyStaysOpen() throws Exception {
		var session = SessionFactory.getInstance().getLocalSession();
		JobQueue previous = session.getJobQueue();
		session.setJobQueue(new JobQueue("save-as-then-open-original", false));
		try {
			Path original = tempDirectory.resolve("original.mpo");
			Path copy = tempDirectory.resolve("copy.mpo");
			Project seed = namedProject("Plan");
			seed.createScriptedTask().setName("Original task");
			saveAndAwait(session, seed, original, false);
			byte[] originalBytes = Files.readAllBytes(original);
			ProjectFactory factory = ProjectFactory.createInstance();

			Project edited = openAndAwait(factory, localOpen(session, original));
			assertNotNull(edited, "the original must open");
			long originalRuntimeId = edited.getUniqueId();
			String originalDocumentId = edited.getDocumentId();
			assertNotNull(originalDocumentId);
			edited.createScriptedTask().setName("Copy-only edit");
			edited.setDirty(true);
			SaveOptions saveAs = new SaveOptions();
			saveAs.setLocal(true);
			saveAs.setSaveAs(true);
			saveAs.setFileName(copy.toString());
			saveAs.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
			CountDownLatch saved = new CountDownLatch(1);
			saveAs.setPostSaving(value -> saved.countDown());
			Job saveAsJob = factory.getSaveProjectJob(edited, saveAs);
			assertNotNull(saveAsJob, "Save As to an unused path must be admitted");
			saveAsJob.execute();
			assertTrue(saved.await(15, TimeUnit.SECONDS), "Save As did not finish");
			SwingUtilities.invokeAndWait(() -> { });
			assertEquals(OpenProjectFileIdentity.capture(copy.toString()), edited.getOpenedFileIdentity());
			assertEquals(originalRuntimeId, edited.getUniqueId(), "the copy keeps its runtime ID");
			assertArrayEquals(originalBytes, Files.readAllBytes(original), "Save As must not touch the original");

			settle(session);
			Project reopened = openAndAwait(factory, localOpen(session, original));
			assertNotNull(reopened, "the original must open while the copy stays open");
			assertNotSame(edited, reopened, "the original may not show the copy");
			assertNotEquals(originalRuntimeId, reopened.getUniqueId());
			assertEquals(OpenProjectFileIdentity.capture(original.toString()), reopened.getOpenedFileIdentity());
			assertEquals(List.of("Original task"), taskNames(reopened));
			assertEquals(originalDocumentId, reopened.getDocumentId(), "the persisted document ID is read unchanged");
			assertFalse(reopened.needsSaving(), "opening the original must not dirty it");
			assertEquals(List.of("Original task", "Copy-only edit"), taskNames(edited));
			assertEquals(OpenProjectFileIdentity.capture(copy.toString()), edited.getOpenedFileIdentity());
			assertFalse(edited.needsSaving(), "the copy's saved state must not change");
			byte[] copyBytes = Files.readAllBytes(copy);

			settle(session);
			assertSame(reopened, openAndAwait(factory, localOpen(session, original)), "the original window is reused");
			settle(session);
			assertSame(edited, openAndAwait(factory, localOpen(session, copy)), "the copy window is reused");
			assertArrayEquals(originalBytes, Files.readAllBytes(original), "opening may not rewrite the original");
			assertArrayEquals(copyBytes, Files.readAllBytes(copy), "opening may not rewrite the copy");
		} finally {
			session.setJobQueue(previous);
		}
	}

	/** An open reports its result before it releases the file's open admission; let it finish. */
	private static void settle(LocalSession session) throws Exception {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
		do {
			SwingUtilities.invokeAndWait(() -> { });
			if (!session.getJobQueue().hasExecutingJobs()) return;
			Thread.sleep(20);
		} while (System.nanoTime() < deadline);
		throw new AssertionError("the open jobs did not finish");
	}

	private static LoadOptions localOpen(LocalSession session, Path file) {
		var options = new LoadOptions();
		options.setLocal(true);
		options.setFileName(file.toString());
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		OpenProjectFileIdentity identity = OpenProjectFileIdentity.capture(file.toString());
		options.setRequestedFileIdentity(identity);
		options.setId(session.registerProjectFile(file.toString(), identity));
		return options;
	}

	private static List<String> taskNames(Project project) {
		List<String> names = new ArrayList<>();
		project.getTaskOutlineIterator().forEachRemaining(task -> names.add(task.getName()));
		return names;
	}

	@Test
	void staleAliasRequestCannotCoalesceIndependentOpenOfNewTarget() throws Exception {
		var session = SessionFactory.getInstance().getLocalSession();
		JobQueue previous = session.getJobQueue();
		var firstAdmission = new AtomicBoolean(true);
		var staleAdmitted = new CountDownLatch(1);
		var releaseStale = new CountDownLatch(1);
		session.setJobQueue(new JobQueue("stable-open-admission", false) {
			@Override
			public void scheduleOrJoinRetained(Job job, Supplier<String> resolver,
					Consumer<AdmissionTicket> admitted, BiConsumer<Job, AdmissionTicket> coalesced) {
				boolean first = firstAdmission.getAndSet(false);
				super.scheduleOrJoinRetained(job, resolver, ticket -> {
					admitted.accept(ticket);
					if (first) {
						staleAdmitted.countDown();
						try {
							assertTrue(releaseStale.await(20, TimeUnit.SECONDS));
						} catch (InterruptedException interrupted) {
							Thread.currentThread().interrupt();
							throw new AssertionError(interrupted);
						}
					}
				}, coalesced);
			}
		});
		try {
			Path alpha = tempDirectory.resolve("alpha.mpo");
			Path beta = tempDirectory.resolve("beta.mpo");
			saveAndAwait(session, namedProject("Alpha source"), alpha, false);
			saveAndAwait(session, namedProject("Beta independent"), beta, false);
			Path alias = tempDirectory.resolve("alias.mpo");
			try {
				Files.createSymbolicLink(alias, alpha);
			} catch (java.io.IOException | UnsupportedOperationException | SecurityException unavailable) {
				assumeTrue(false, "Symbolic links are unavailable: " + unavailable);
			}
			var stale = explicitOpenRequest(session, alias);
			long originalId = stale.getId();
			Files.delete(alias);
			Files.createSymbolicLink(alias, beta);
			var independentBeta = explicitOpenRequest(session, beta);
			assertTrue(originalId > 0 && independentBeta.getId() != originalId);
			var staleResult = new AtomicReference<>();
			var betaResult = new AtomicReference<>();
			var staleDone = new CountDownLatch(1);
			var betaDone = new CountDownLatch(1);
			stale.setEndSwingClosure(value -> { staleResult.set(value); staleDone.countDown(); });
			independentBeta.setEndSwingClosure(value -> { betaResult.set(value); betaDone.countDown(); });
			var factory = ProjectFactory.createInstance();
			SwingUtilities.invokeAndWait(() -> factory.openProject(stale));
			boolean independent;
			try {
				assertTrue(staleAdmitted.await(10, TimeUnit.SECONDS));
				SwingUtilities.invokeAndWait(() -> factory.openProject(independentBeta));
				independent = betaDone.await(8, TimeUnit.SECONDS);
			} finally {
				releaseStale.countDown();
			}
			assertTrue(staleDone.await(15, TimeUnit.SECONDS));
			assertTrue(betaDone.await(15, TimeUnit.SECONDS));
			assertNull(staleResult.get(), "the changed alias must not publish the originally selected document");
			assertTrue(independent, "valid Beta must finish without joining or waiting on the stale alias request");
			Project opened = (Project) betaResult.get();
			assertNotNull(opened, "valid Beta did not open");
			assertEquals("Beta independent", opened.getName());
			assertEquals(OpenProjectFileIdentity.capture(beta.toString()), opened.getOpenedFileIdentity());
			assertEquals(beta.toString(), opened.getFileName());
			assertEquals(opened, factory.findFromId(independentBeta.getId()));
			assertNull(factory.findFromId(originalId));
		} finally {
			releaseStale.countDown();
			session.setJobQueue(previous);
		}
	}

	@Test
	void occupiedAliasCannotPublishADelayedOpenOrRetireTheOriginalSession() throws Exception {
		var local = SessionFactory.getInstance().getLocalSession();
		JobQueue previous = local.getJobQueue();
		local.setJobQueue(new JobQueue("open-sidecar-publication", false));
		try {
			Path alphaFile = tempDirectory.resolve("alpha.mpo");
			Path betaFile = tempDirectory.resolve("beta.mpo");
			Project alpha = namedProject("Alpha original");
			var task = alpha.createScriptedTask();
			task.setName("Alpha task");
			saveAndAwait(local, alpha, alphaFile, false);
			saveAndAwait(local, namedProject("Beta independent"), betaFile, false);
			byte[] alphaBytes = Files.readAllBytes(alphaFile);
			byte[] betaBytes = Files.readAllBytes(betaFile);
			Path alias = tempDirectory.resolve("selected.mpo");
			try {
				Files.createSymbolicLink(alias, alphaFile);
			} catch (java.io.IOException | UnsupportedOperationException | SecurityException unavailable) {
				assumeTrue(false, "Symbolic links are unavailable: " + unavailable);
			}
			long alphaId = local.registerProjectFile(alias.toString());
			alpha.setUniqueId(alphaId);
			alpha.setFileName(alias.toString());
			alpha.setLocal(true);
			alpha.setMaster(true);
			var factory = ProjectFactory.createInstance();
			factory.addProject(alpha, false, false);
			var owner = new CollaborationSession(alpha, alias.toString(), "original-user");
			owner.start();
			alpha.setCollaborationSession(owner);
			try {
				assertTrue(owner.tryAcquireTaskLock(task));
				Files.delete(alias);
				Files.createSymbolicLink(alias, betaFile);
				var request = explicitOpenRequest(local, alias);
				request.setCollaborationEnabled(true);
				request.setSidecarFileName(CollaborationMetadataStore.buildSidecarFile(alias.toFile()).getAbsolutePath());
				var result = new AtomicReference<Object>(new Object());
				var finished = new CountDownLatch(1);
				request.setEndSwingClosure(value -> { result.set(value); finished.countDown(); });
				var detachedRead = new AtomicBoolean();
				try (AutoCloseable reader = replaceMpoImporter(() -> new MpoFileImporter() {
					@Override public void importFile() throws Exception {
						super.importFile();
						detachedRead.set(true);
					}
				})) {
					// This submits off the dispatcher: the race must be refused at final EDT admission.
					factory.openProject(request);
					assertTrue(finished.await(15, TimeUnit.SECONDS));
				}
				assertTrue(detachedRead.get(), "exercise the late checked route, not just fast refusal");
				assertNull(result.get());
				assertNull(factory.findFromId(request.getId()));
				assertEquals(alpha, factory.findFromId(alphaId));
				assertEquals(owner, alpha.getCollaborationSession());
				assertTrue(owner.getLocalLocks().contains(task.getUniqueId()));
				assertTrue(java.util.Arrays.equals(alphaBytes, Files.readAllBytes(alphaFile)));
				assertTrue(java.util.Arrays.equals(betaBytes, Files.readAllBytes(betaFile)));

				var fastAdmissionKey = new AtomicReference<java.util.Optional<String>>();
				local.setJobQueue(new JobQueue("known-occupied-open-sidecar", false) {
					@Override public void scheduleOrJoinRetained(Job job, Supplier<String> resolver,
							Consumer<AdmissionTicket> admitted, BiConsumer<Job, AdmissionTicket> coalesced) {
						super.scheduleOrJoinRetained(job, () -> {
							String key = resolver.get();
							fastAdmissionKey.compareAndSet(null, java.util.Optional.ofNullable(key));
							return key;
						}, admitted, coalesced);
					}
				});
				var knownOccupied = explicitOpenRequest(local, alias);
				knownOccupied.setCollaborationEnabled(true);
				knownOccupied.setSidecarFileName(request.getSidecarFileName());
				var refused = new CountDownLatch(1);
				knownOccupied.setEndSwingClosure(value -> refused.countDown());
				try (AutoCloseable reader = replaceMpoImporter(() -> {
					throw new AssertionError("a known occupied alias must not construct an importer");
				})) {
					SwingUtilities.invokeAndWait(() -> factory.openProject(knownOccupied));
					assertTrue(refused.await(15, TimeUnit.SECONDS));
				}
				assertEquals(java.util.Optional.empty(), fastAdmissionKey.get(),
					"the refused alias cannot occupy the canonical key for a concurrent real Beta open");

				SwingUtilities.invokeAndWait(() -> factory.removeProject(alpha, false, false, true));
				// B must open from the same alias once the actual desktop close finishes both stages.
				var reopened = explicitOpenRequest(local, alias);
				reopened.setCollaborationEnabled(true);
				reopened.setSidecarFileName(request.getSidecarFileName());
				var opened = new AtomicReference<Object>();
				var reopenedDone = new CountDownLatch(1);
				reopened.setEndSwingClosure(value -> { opened.set(value); reopenedDone.countDown(); });
				var selectedSidecar = request.getSelectedSidecarIdentity();
				for (int attempt = 0; attempt < 250 && (factory.isProjectClosing(alphaId)
						|| CollaborationSession.sidecarReservedByAnotherOpenFile(selectedSidecar, reopened.getRequestedFileIdentity())); attempt++)
					Thread.sleep(20);
				assertNull(factory.findFromId(alphaId), "the real close removes Alpha from the portfolio");
				assertFalse(factory.isProjectClosing(alphaId));
				assertFalse(CollaborationSession.sidecarReservedByAnotherOpenFile(selectedSidecar, reopened.getRequestedFileIdentity()));
				SwingUtilities.invokeAndWait(() -> factory.openProject(reopened));
				assertTrue(reopenedDone.await(15, TimeUnit.SECONDS));
				assertTrue(opened.get() instanceof Project);
				assertEquals("Beta independent", ((Project) opened.get()).getName());
			} finally {
				owner.stop();
			}
		} finally {
			local.setJobQueue(previous);
		}
	}

	private static LoadOptions explicitOpenRequest(LocalSession session, Path selected) {
		var request = new LoadOptions();
		request.setLocal(true);
		request.setFileName(selected.toString());
		request.setId(session.registerProjectFile(selected.toString()));
		request.setRequestedFileIdentity(OpenProjectFileIdentity.capture(selected.toString()));
		request.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		return request;
	}

	private static Project namedProject(String name) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		return project;
	}

	@Test
	void onlyAMatchingProjectHeaderCanClearDirtyAfterPreliminaryConfirmation() throws Exception {
		var project = namedProject("Current plan"); project.setLocal(true);
		Path file = tempDirectory.resolve("header.mpo"), alternate = tempDirectory.resolve("next.mpo");
		var pending = new MpoFileImporter(); pending.setProject(project); pending.setFileName(file.toString()); pending.exportFile();
		assertTrue(pending.confirmSavedState());
		project.setName("Rename after first check"); project.setDirty(true);
		assertFalse(pending.markSavedAfterConfirmation(project)); assertTrue(project.needsSaving());
		var latest = new MpoFileImporter(); latest.setProject(project); latest.setFileName(alternate.toString()); latest.exportFile();
		assertTrue(latest.markSavedAfterConfirmation(project));
		// The old receipt describes the former name; completing another save did not repair that receipt.
		assertFalse(pending.markSavedAfterConfirmation(project));
		project.setName("Rename after first check"); project.setDirty(true);
		assertTrue(latest.markSavedAfterConfirmation(project), "a setter with the same header values is not an edit");
		project.setManager("Changed project manager"); project.setDirty(true);
		assertFalse(latest.markSavedAfterConfirmation(project)); assertTrue(project.needsSaving());
	}

	@ParameterizedTest
	@ValueSource(strings = {"manager", "statusDate", "finish", "sameEffectiveStatus"})
	void receiptProtectsTheRepresentedProjectHeader(String field) throws Exception {
		var p = namedProject("Header"); p.setLocal(true); p.setManager("Original manager");
		long monday = java.time.Instant.parse("2026-12-14T08:00:00Z").toEpochMilli(), tuesday = monday + 86_400_000L;
		p.setStatusDate(monday);
		if (field.equals("finish")) {p.setForward(false); p.setFinishDate(monday + 9*3_600_000L);}
		else p.setStartDate(monday);
		var writer = new MpoFileImporter(); var a = tempDirectory.resolve("header-values.mpo");
		writer.setProject(p); writer.setFileName(a.toString()); writer.exportFile();
		assertTrue(writer.confirmSavedState());
		switch (field) {
			case "manager" -> p.setManager("Later manager");
			case "statusDate" -> p.setStatusDate(tuesday);
			case "finish" -> p.setFinishDate(tuesday + 9*3_600_000L);
			case "sameEffectiveStatus" -> p.setStatusDate(monday + 3_600_000L); // same calendar-normalized day
			default -> throw new AssertionError(field);
		}
		p.setDirty(true);
		boolean same = field.startsWith("sameEffective");
		assertEquals(same, writer.markSavedAfterConfirmation(p)); assertEquals(!same, p.needsSaving());
		var effective = new MpoFileImporter(); effective.setProjectFactory(ProjectFactory.getInstance());
		effective.setFileName(a.toString()); effective.importFile();
		assertEquals("Original manager", effective.getProject().getManager());
		if (!same) {
			var second = tempDirectory.resolve("later-header.mpo"); writer.setFileName(second.toString()); writer.exportFile();
			assertTrue(writer.markSavedAfterConfirmation(p));
			effective.setFileName(second.toString()); effective.importFile();
			var r = effective.getProject();
			assertEquals(p.getManager(), r.getManager());
			assertEquals(p.getStatusDate(), r.getStatusDate()); assertEquals(p.isForward(), r.isForward());
			if(field.equals("finish")) assertEquals(p.getFinishDate(), r.getFinishDate());
		}
	}

	static AutoCloseable replaceMpoImporter(Supplier<? extends SessionImporter> replacement) throws Exception {
		var registryField = LocalSession.class.getDeclaredField("IMPORTER_REGISTRY");
		registryField.setAccessible(true);
		var factoryField = SessionImporterRegistry.class.getDeclaredField("factories");
		factoryField.setAccessible(true);
		@SuppressWarnings("unchecked")
		var factories = (Map<String, Supplier<? extends SessionImporter>>) factoryField.get(registryField.get(null));
		var old = factories.put(LocalSession.MPO_PROJECT_IMPORTER, replacement);
		return () -> factories.put(LocalSession.MPO_PROJECT_IMPORTER, old);
	}

	private static void saveAndAwait(LocalSession session, Project project, Path destination, boolean saveAs)
			throws Exception {
		saveAndAwait(session, project, destination, saveAs, null);
	}

	private static void saveAndAwait(LocalSession session, Project project, Path destination, boolean saveAs,
			CountDownLatch terminal) throws Exception {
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
		// Post-saving acknowledges the file on the EDT, but the write lease is
		// released in an earlier terminal action. Wait for that release before
		// callers submit their next save, even when it targets another file.
		CountDownLatch jobTerminated = terminal == null ? new CountDownLatch(1) : terminal;
		job.addCompletionRunnable(jobTerminated::countDown);
		job.execute();

		// The EDT callback and terminal action can be observed in either order.
		// Keep one timeout budget and require both before submitting another save.
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
		assertTrue(completed.await(15, TimeUnit.SECONDS), "save completion callback did not run");
		assertTrue(jobTerminated.await(Math.max(0L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS),
			"save job did not terminate");
		assertTrue(callbackOnEdt.get(), "save completion must run on the event dispatch thread");
		assertTrue(fileVisibleToCallback.get(), "saved file must exist before completion is reported");
	}
}
