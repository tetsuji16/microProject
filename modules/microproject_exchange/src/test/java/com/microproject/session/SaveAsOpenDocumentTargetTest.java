/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.EventQueue;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.i18n.Messages;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.port.SessionImporter;
import com.microproject.port.SessionImporterRegistry;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;

/** Issue #2300: Save As must not replace the file of another open document. */
class SaveAsOpenDocumentTargetTest {
	private final boolean originalClientSide = Environment.isClientSide();
	private final boolean originalBatchMode = Environment.isBatchMode();
	private final JobQueue originalQueue = SessionFactory.getInstance().getJobQueue();
	private final List<Object> warnings = Collections.synchronizedList(new ArrayList<>());

	@TempDir
	Path folder;

	@BeforeEach
	void useWindowThreadAndTestQueue() {
		UiDispatch.setDispatcher(new UiDispatcher() {
			@Override public void invokeLater(Runnable task) { EventQueue.invokeLater(task); }
			@Override public boolean isDispatchThread() { return EventQueue.isDispatchThread(); }
		});
		SessionFactory.getInstance().setJobQueue(new JobQueue("save-as-open-target-test", false));
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new RecordingPresenter(warnings));
	}

	@AfterEach
	void restoreEnvironment() {
		SessionFactory.getInstance().setJobQueue(originalQueue);
		UiDispatch.setDispatcher(null);
		Alert.setPresenter(null);
		Environment.setClientSide(originalClientSide);
		Environment.setBatchMode(originalBatchMode);
	}

	@ParameterizedTest
	@ValueSource(strings = {"exact", "alias", "export"})
	void saveAsOntoAnotherOpenDocumentStopsBeforeWriting(String targetKind) throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Path aFile = folder.resolve("a.mpo");
		Path bFile = folder.resolve("b.mpo");
		Project a = openSaved(factory, "a", aFile);
		Project b = openSaved(factory, "b", bFile);
		byte[] aBefore = Files.readAllBytes(aFile);
		byte[] bBefore = Files.readAllBytes(bFile);
		a.createScriptedTask().setName("unsaved A edit");
		a.setDirty(true);
		b.createScriptedTask().setName("unsaved B edit");
		b.setDirty(true);
		Path target = switch (targetKind) {
			case "alias" -> Files.createDirectory(folder.resolve("alias")).resolve("../b.mpo");
			default -> bFile;
		};
		assertTrue(Files.isSameFile(bFile, target));

		SaveOptions options = saveAs(target);
		if ("export".equals(targetKind)) options.setExportOnly(true);
		assertNull(factory.getSaveProjectJob(a, options), "no save job may be created for another open document's file");
		EventQueue.invokeAndWait(() -> { });

		assertEquals(List.of(Messages.format("Message.saveTargetOpenInAnotherWindow", "b.mpo")), warnings);
		assertArrayEquals(aBefore, Files.readAllBytes(aFile));
		assertArrayEquals(bBefore, Files.readAllBytes(bFile));
		assertEquals(aFile.toString(), a.getFileName());
		assertEquals(bFile.toString(), b.getFileName());
		assertTrue(a.needsSaving());
		assertTrue(b.needsSaving());
		assertTrue(taskNames(a).contains("unsaved A edit"));
		assertTrue(taskNames(b).contains("unsaved B edit"));
	}

	@Test
	void saveAsOntoALinkedSubprojectFileStopsBeforeWriting() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Project master = namedLocalProject("master");
		master.setMaster(true);
		Path masterFile = folder.resolve("master.mpo");
		save(master, masterFile);
		master.setFileName(masterFile.toString());
		Project child = namedLocalProject("child");
		Path childFile = folder.resolve("child.mpo");
		save(child, childFile);
		child.setFileName(childFile.toString());
		byte[] childBefore = Files.readAllBytes(childFile);
		DefaultSubProj subproject = new DefaultSubProj(master, child.getUniqueId());
		Node reference = NodeFactory.getInstance().createNode(subproject);
		master.addToDefaultOutline(null, reference);
		factory.addProject(master, false, false);
		factory.addProject(child, false, false);
		factory.getPortfolio().addSubproject(child, master, master);
		master.getSubprojectHandler().addSubproject(child, reference, true, false);

		assertNull(factory.getSaveProjectJob(master, saveAs(childFile)));
		EventQueue.invokeAndWait(() -> { });

		assertEquals(List.of(Messages.format("Message.saveTargetOpenInAnotherWindow", "child.mpo")), warnings);
		assertArrayEquals(childBefore, Files.readAllBytes(childFile));
		assertEquals(masterFile.toString(), master.getFileName());
	}

	@Test
	void ordinarySaveToItsOwnFileStillWrites() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Path aFile = folder.resolve("a.mpo");
		Path bFile = folder.resolve("b.mpo");
		Project a = openSaved(factory, "a", aFile);
		Project b = openSaved(factory, "b", bFile);
		byte[] aBefore = Files.readAllBytes(aFile);
		byte[] bBefore = Files.readAllBytes(bFile);
		a.createScriptedTask().setName("saved A edit");
		a.setDirty(true);

		SaveOptions options = saveAs(aFile);
		options.setSaveAs(false);
		run(factory.getSaveProjectJob(a, options), options);

		assertTrue(warnings.isEmpty(), warnings::toString);
		assertFalse(java.util.Arrays.equals(aBefore, Files.readAllBytes(aFile)), "the own file must be rewritten");
		assertArrayEquals(bBefore, Files.readAllBytes(bFile));
		assertEquals(aFile.toString(), a.getFileName());
		assertEquals(bFile.toString(), b.getFileName());
	}

	@Test
	void saveAsToAPathNoOpenDocumentUsesStillWrites() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Path aFile = folder.resolve("a.mpo");
		Path bFile = folder.resolve("b.mpo");
		Path cFile = folder.resolve("c.mpo");
		Project a = openSaved(factory, "a", aFile);
		openSaved(factory, "b", bFile);
		byte[] aBefore = Files.readAllBytes(aFile);
		byte[] bBefore = Files.readAllBytes(bFile);

		SaveOptions options = saveAs(cFile);
		run(factory.getSaveProjectJob(a, options), options);

		assertTrue(warnings.isEmpty(), warnings::toString);
		assertTrue(Files.size(cFile) > 0);
		assertArrayEquals(aBefore, Files.readAllBytes(aFile));
		assertArrayEquals(bBefore, Files.readAllBytes(bFile));
		assertTrue(Files.isSameFile(cFile, Path.of(a.getFileName())), "Save As binds the document to the new file");
	}

	@Test
	void saveAsTargetOpenedAfterJobAdmissionDoesNotOverwriteTheNewDocument() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Path aFile = folder.resolve("a.mpo");
		Path bFile = folder.resolve("b.mpo");
		Project a = openSaved(factory, "a", aFile);
		Project b = namedLocalProject("b");
		b.createScriptedTask().setName("original B data");
		save(b, bFile);
		b.setFileName(bFile.toString());
		b.setDirty(false);
		byte[] bBefore = Files.readAllBytes(bFile);
		a.createScriptedTask().setName("unsaved A edit");
		a.setDirty(true);

		SaveOptions options = saveAs(bFile);
		var admittedBeforeTargetOpened = factory.getSaveProjectJob(a, options);
		assertNotNull(admittedBeforeTargetOpened, "target is not yet an open document when checked");
		factory.addProject(b, false, false); // Another window opens the file after admission, before writer execution.
		runExpectingAdmissionRejection(admittedBeforeTargetOpened);
		var reopenedTarget = new com.microproject.exchange.MpoFileImporter();
		reopenedTarget.setFileName(bFile.toString());
		reopenedTarget.importFile();
		String persistedFirstTask = reopenedTarget.getProject().getTaskOutlineIterator().next().getName();

		String evidence = "targetBytesChanged=" + !java.util.Arrays.equals(bBefore, Files.readAllBytes(bFile))
			+ ", A.fileName=" + a.getFileName() + ", A.dirty=" + a.needsSaving()
			+ ", B.fileName=" + b.getFileName() + ", B.dirty=" + b.needsSaving()
			+ ", B.modelTasks=" + taskNames(b) + ", persistedFirstTask=" + persistedFirstTask + ", warnings=" + warnings;
		System.out.println("SAVE_AS_OPEN_TARGET_RACE " + evidence);
		assertArrayEquals(bBefore, Files.readAllBytes(bFile), evidence);
		assertEquals(aFile.toString(), a.getFileName(), evidence);
		assertTrue(a.needsSaving(), evidence);
		assertEquals(bFile.toString(), b.getFileName(), evidence);
		assertFalse(b.needsSaving(), evidence);
	}

	@Test
	void failedWriterReleasesItsTargetReservation() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Path source = folder.resolve("source.mpo");
		Project project = openSaved(factory, "source", source);
		Path target = folder.resolve("failed.mpo");
		SaveOptions options = saveAs(target);
		try (AutoCloseable replacement = replaceMpoImporter(() -> new MpoFileImporter() {
			@Override public void exportFile() throws Exception { throw new java.io.IOException("intentional writer failure"); }
		})) {
			assertNotNull(replacement);
			var job = factory.getSaveProjectJob(project, options);
			CountDownLatch completed = new CountDownLatch(1);
			job.addCompletionRunnable(completed::countDown);
			job.execute();
			assertTrue(completed.await(15, TimeUnit.SECONDS), "failed writer job must reach terminal cleanup");
			assertNotNull(job.getFailureException(), "the injected writer failure must be visible");
		}
		var open = factory.requestOpenPath(target.toString());
		assertTrue(open.ready().isDone(), "writer failure must release its reservation for a later open");
		open.close();
	}

	@Test
	void openAsWithoutDocumentIdentityWaitsForTheActiveWriterBeforeReading() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Path source = folder.resolve("source.mpo");
		Path target = folder.resolve("target.mpo");
		Project sourceProject = openSaved(factory, "source", source);
		Project targetContents = namedLocalProject("valid target before write");
		targetContents.createScriptedTask().setName("before write");
		save(targetContents, target);

		CountDownLatch writerStarted = new CountDownLatch(1);
		CountDownLatch allowWriterToCommit = new CountDownLatch(1);
		CountDownLatch importStarted = new CountDownLatch(1);
		CountDownLatch importCompleted = new CountDownLatch(1);
		try (AutoCloseable replacement = replaceMpoImporter(() -> new MpoFileImporter() {
			@Override public void exportFile() throws Exception {
				writerStarted.countDown();
				if (!allowWriterToCommit.await(15, TimeUnit.SECONDS))
					throw new java.io.IOException("test writer release timed out");
				super.exportFile();
			}
			@Override public void importFile() throws Exception {
				importStarted.countDown();
				try { super.importFile(); }
				finally { importCompleted.countDown(); }
			}
		})) {
			assertNotNull(replacement);
			SaveOptions saveOptions = saveAs(target);
			var writer = factory.getSaveProjectJob(sourceProject, saveOptions);
			CountDownLatch writerCompleted = new CountDownLatch(1);
			writer.addCompletionRunnable(writerCompleted::countDown);
			writer.execute();
			assertTrue(writerStarted.await(15, TimeUnit.SECONDS), "the real MPO writer must hold the target lease");

			LoadOptions openAs = new LoadOptions();
			openAs.setLocal(true);
			openAs.setOpenAs(true); // intentionally has no requested document identity
			openAs.setFileName(target.toString());
			openAs.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
			assertNull(factory.openProject(openAs), "file opens are asynchronous");
			assertFalse(importStarted.await(1, TimeUnit.SECONDS),
				"a file-backed openAs import must not read while the writer owns the target");

			allowWriterToCommit.countDown();
			assertTrue(writerCompleted.await(15, TimeUnit.SECONDS), "the writer must finish and release its path lease");
			assertTrue(importStarted.await(15, TimeUnit.SECONDS), "the queued open must start after writer release");
			assertTrue(importCompleted.await(15, TimeUnit.SECONDS), "the queued importer must finish");
			EventQueue.invokeAndWait(() -> { });
		}
	}

	private static AutoCloseable replaceMpoImporter(Supplier<? extends SessionImporter> replacement) throws Exception {
		var registryField = LocalSession.class.getDeclaredField("IMPORTER_REGISTRY");
		registryField.setAccessible(true);
		var factoryField = SessionImporterRegistry.class.getDeclaredField("factories");
		factoryField.setAccessible(true);
		@SuppressWarnings("unchecked")
		var factories = (Map<String, Supplier<? extends SessionImporter>>) factoryField.get(registryField.get(null));
		var old = factories.put(LocalSession.MPO_PROJECT_IMPORTER, replacement);
		return () -> factories.put(LocalSession.MPO_PROJECT_IMPORTER, old);
	}

	private static Project openSaved(ProjectFactory factory, String name, Path file) throws Exception {
		Project project = namedLocalProject(name);
		save(project, file);
		project.setFileName(file.toString());
		project.setDirty(false);
		factory.addProject(project, false, false);
		return project;
	}

	private static SaveOptions saveAs(Path target) {
		SaveOptions options = new SaveOptions();
		options.setLocal(true);
		options.setSaveAs(true);
		options.setFileName(target.toString());
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		return options;
	}

	private static void run(Job job, SaveOptions options) throws Exception {
		assertNotNull(job, "the save must be admitted");
		CountDownLatch saved = new CountDownLatch(1);
		options.setPostSaving(value -> saved.countDown());
		// The next save or open needs the reservation of the files, which the job releases after the acknowledgment.
		CountDownLatch released = new CountDownLatch(1);
		job.addCompletionRunnable(released::countDown);
		job.execute();
		assertTrue(released.await(15, TimeUnit.SECONDS), "the save did not finish");
		assertTrue(saved.await(15, TimeUnit.SECONDS), "the project was not saved");
		EventQueue.invokeAndWait(() -> { });
	}

	private static void runExpectingAdmissionRejection(Job job) throws Exception {
		assertNotNull(job, "the save job itself must be constructible before the competing open");
		CountDownLatch completed = new CountDownLatch(1);
		job.addCompletionRunnable(completed::countDown);
		job.execute();
		assertTrue(completed.await(15, TimeUnit.SECONDS), "the canceled save job did not complete");
		assertTrue(job.isCanceled(), "a target opened after job construction must cancel before any writer runs");
		EventQueue.invokeAndWait(() -> { });
	}

	private static List<String> taskNames(Project project) {
		List<String> names = new ArrayList<>();
		project.getTaskOutlineIterator().forEachRemaining(task -> names.add(task.getName()));
		return names;
	}

	private static Project namedLocalProject(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.setName(name);
		project.setLocal(true);
		return project;
	}

	private static void save(Project project, Path destination) throws Exception {
		CountDownLatch saved = new CountDownLatch(1);
		SaveOptions options = new SaveOptions();
		options.setLocal(true);
		options.setFileName(destination.toString());
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		options.setPostSaving(value -> saved.countDown());
		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("save-as-open-target-fixture", false));
		Job job = session.getSaveProjectJob(Collections.singletonList(project), options);
		CountDownLatch released = new CountDownLatch(1);
		job.addCompletionRunnable(released::countDown);
		job.execute();
		assertTrue(released.await(15, TimeUnit.SECONDS), "the fixture save did not finish");
		assertTrue(saved.await(15, TimeUnit.SECONDS), "the fixture project was not saved");
	}

	private static final class RecordingPresenter implements AlertPresenter {
		private final List<Object> warnings;

		RecordingPresenter(List<Object> warnings) {
			this.warnings = warnings;
		}

		@Override public void warn(Object message, Object parent) { warnings.add(message); }
		@Override public void error(Object message, Object parent) { }
		@Override public int confirmYesNo(Object message) { return Alert.YES_OPTION; }
		@Override public int confirm(Object message) { return Alert.YES_OPTION; }
		@Override public boolean okCancel(Object message) { return true; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}
