/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.EventQueue;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.ProjectMergeService;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.job.JobRunnable;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.LinkedSubprojectPathPolicy;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.SubProj;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.i18n.Messages;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;
import com.microproject.util.UiServices;

/** Issue #967: the route the reporter uses, a real save from the close prompt, leaves only the project file. */
class SaveThenCloseCollaborationTest {
	private final boolean originalClientSide = Environment.isClientSide();
	private final boolean originalBatchMode = Environment.isBatchMode();
	private final JobQueue originalQueue = SessionFactory.getInstance().getJobQueue();

	@TempDir
	Path folder;

	@BeforeEach
	void useWindowThreadAndTestQueue() {
		UiDispatch.setDispatcher(new UiDispatcher() {
			@Override public void invokeLater(Runnable task) { EventQueue.invokeLater(task); }
			@Override public boolean isDispatchThread() { return EventQueue.isDispatchThread(); }
		});
		SessionFactory.getInstance().setJobQueue(new JobQueue("save-close-test", false));
	}

	@AfterEach
	void restoreEnvironment() {
		SessionFactory.getInstance().setJobQueue(originalQueue);
		UiDispatch.setDispatcher(null);
		Alert.setPresenter(null);
		Environment.setClientSide(originalClientSide);
		Environment.setBatchMode(originalBatchMode);
	}

	@Test
	void answeringYesSavesTheProjectThenLeavesOnlyItsFile() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("save close test", undo), undo);
		project.setLocal(true);
		Path projectFile = folder.resolve("plan.mpo");
		save(project, projectFile);
		assertNotNull(project.getOpenedFileIdentity(), "the quit fixture must have a verified native binding");
		byte[] before = Files.readAllBytes(projectFile);
		factory.addProject(project, false, false);
		CollaborationSession session = CollaborationSession.create(project, project.getFileName(), "alice");
		project.setCollaborationSession(session);
		session.start();
		project.createScriptedTask().setManuallyScheduled(true);
		project.setGroupDirty(true);
		assertTrue(project.needsSaving(), "fixture must prompt before closing");
		assertTrue(fileNames().contains("plan.microproject-sync.json"), "fixture must collaborate");

		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		AtomicInteger prompts = new AtomicInteger();
		Alert.setPresenter(new AnsweringYes(prompts));
		CountDownLatch exited = new CountDownLatch(1);
		AtomicReference<List<String>> filesAtExit = new AtomicReference<>();
		Job job = factory.getPortfolio().getRemoveAllProjectsJob(new JobRunnable("exit") {
			@Override public Object run() throws Exception {
				filesAtExit.set(fileNames());
				exited.countDown();
				return null;
			}
		}, true, null);
		SessionFactory.getInstance().getLocalSession().schedule(job);

		assertTrue(exited.await(30, TimeUnit.SECONDS), "the quit job did not reach the exit step");
		assertEquals(1, prompts.get(), "the user must have been asked");
		assertFalse(Arrays.equals(before, Files.readAllBytes(projectFile)), "Yes must save the change");
		assertEquals(List.of("plan.mpo"), filesAtExit.get(), "the save must not bring the files back");
		assertNull(project.getCollaborationSession());
	}

	@Test
	void ordinaryCloseSavesTheApprovedVerifiedMpoAndReleasesItsCloseTicket() throws Exception {
		var factory = ProjectFactory.createInstance();
		Project owner = namedLocalProject("verified close");
		Path source = folder.resolve("verified-close.mpo");
		save(owner, source);
		assertNotNull(owner.getOpenedFileIdentity());
		factory.addProject(owner, false, false);
		byte[] original = Files.readAllBytes(source);
		AtomicInteger prompts = new AtomicInteger();
		List<Object> warnings = new java.util.concurrent.CopyOnWriteArrayList<>();
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new AnsweringYes(prompts, warnings));
		CountDownLatch finished = new CountDownLatch(1);
		EventQueue.invokeAndWait(() -> {
			owner.createScriptedTask().setName("approved close edit");
			owner.setGroupDirty(true);
			factory.removeProject(owner, true, true, true);
			factory.runAfterProjectClosed(owner.getUniqueId(), finished::countDown);
		});

		assertTrue(finished.await(15, TimeUnit.SECONDS), "ordinary Close did not finish");
		assertEquals(1, prompts.get());
		assertTrue(warnings.isEmpty(), warnings::toString);
		assertNull(factory.findFromId(owner.getUniqueId()));
		assertFalse(factory.hasPendingClose(owner));
		assertFalse(Arrays.equals(original, Files.readAllBytes(source)));
		var opened = new ProjectMergeService().loadExternalProjectResult(source.toString());
		assertTrue(opened.isSuccess());
		assertEquals("approved close edit", opened.getProject().getTaskOutlineIterator().next().getName());
	}

	@Test
	void changingVerifiedBindingWhileOrdinaryClosePromptIsOpenLeavesTheDocumentOpen() throws Exception {
		var factory = ProjectFactory.createInstance();
		Project owner = namedLocalProject("modal close");
		Path source = folder.resolve("modal-close.mpo");
		save(owner, source);
		assertNotNull(owner.getOpenedFileIdentity());
		factory.addProject(owner, false, false);
		byte[] original = Files.readAllBytes(source);
		var originalTime = Files.getLastModifiedTime(source);
		AtomicInteger prompts = new AtomicInteger();
		List<Object> warnings = new java.util.concurrent.CopyOnWriteArrayList<>();
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new AnsweringYes(prompts, warnings, () -> owner.setOpenedFileIdentity(null)));
		EventQueue.invokeAndWait(() -> {
			owner.createScriptedTask().setName("modal edit stays dirty");
			owner.setGroupDirty(true);
			factory.removeProject(owner, true, true, true);
		});

		assertEquals(1, prompts.get());
		assertEquals(List.of(Messages.getString("Message.closeDocumentChangedWhileWaiting")), warnings);
		assertSame(owner, factory.findFromId(owner.getUniqueId()));
		assertNull(owner.getOpenedFileIdentity());
		assertTrue(owner.needsSaving());
		assertFalse(factory.hasPendingClose(owner));
		assertArrayEquals(original, Files.readAllBytes(source));
		assertEquals(originalTime, Files.getLastModifiedTime(source));
	}

	@Test
	void queuedVerifiedCloseRequiresTheApprovedResourcePoolBeforeNativeWrite() throws Exception {
		var factory = ProjectFactory.createInstance();
		Project owner = namedLocalProject("queued close");
		Path source = folder.resolve("queued-close.mpo");
		save(owner, source);
		var identity = owner.getOpenedFileIdentity();
		assertNotNull(identity);
		factory.addProject(owner, false, false);
		byte[] original = Files.readAllBytes(source);
		var originalTime = Files.getLastModifiedTime(source);
		AtomicInteger prompts = new AtomicInteger();
		List<Object> warnings = new java.util.concurrent.CopyOnWriteArrayList<>();
		AtomicReference<Job> planned = new AtomicReference<>();
		ResourcePool replacement = ResourcePool.createRourcePool("replacement pool", owner.getUndoController());
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new AnsweringYes(prompts, warnings));
		EventQueue.invokeAndWait(() -> {
			owner.createScriptedTask().setName("queued edit stays dirty");
			owner.setGroupDirty(true);
			planned.set(factory.getRemoveProjectJob(owner, true, true, true));
			owner.setResourcePool(replacement);
		});
		Job job = planned.get();
		assertNotNull(job);
		CountDownLatch completed = new CountDownLatch(1);
		job.addCompletionRunnable(completed::countDown);
		assertTrue(job.getJobQueue().trySchedule(job));
		assertTrue(completed.await(15, TimeUnit.SECONDS));
		EventQueue.invokeAndWait(() -> { });

		assertTrue(job.isCanceled());
		assertNull(job.getFailureException());
		assertEquals(1, prompts.get());
		assertEquals(List.of(Messages.getString("Message.closeDocumentChangedWhileWaiting")), warnings);
		assertSame(owner, factory.findFromId(owner.getUniqueId()));
		assertSame(replacement, owner.getResourcePool());
		assertEquals(identity, owner.getOpenedFileIdentity());
		assertTrue(owner.needsSaving());
		assertFalse(factory.hasPendingClose(owner));
		assertArrayEquals(original, Files.readAllBytes(source));
		assertEquals(originalTime, Files.getLastModifiedTime(source));
	}

	@ParameterizedTest
	@CsvSource({"child.xlsx,true,false", "child.xlsx,false,false", "child.mpp,true,false", "child.mpp,false,false",
		"child.mpo,false,true"})
	void nonpersistentDirtyLinkedTargetPreventsClose(String childName, boolean dirtyMaster, boolean extracted) throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Project master = namedLocalProject("master");
		Path masterFile = folder.resolve("master.mpo");
		save(master, masterFile);
		byte[] beforeMaster = Files.readAllBytes(masterFile);
		Project child = namedLocalProject("linked import");
		Path childFolder = extracted ? Files.createDirectory(folder.resolve("embedded")) : folder;
		Path childFile = childFolder.resolve(childName);
		Files.writeString(childFile, "unchanged source bytes");
		child.setFileName(childFile.toString());
		linkInPortfolio(factory, master, child);
		child.createScriptedTask().setManuallyScheduled(true);
		child.setGroupDirty(true);
		master.setDirty(dirtyMaster);
		master.setGroupDirty(dirtyMaster);
		assertEquals(dirtyMaster, master.needsSaving());
		assertTrue(child.needsSaving());

		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		AtomicInteger prompts = new AtomicInteger();
		List<Object> warnings = new ArrayList<>();
		Alert.setPresenter(new AnsweringYes(prompts, warnings));
		UiServices.FileChooserProvider oldChooser = UiServices.getFileChooserProvider();
		AtomicInteger secondaryChoosers = new AtomicInteger();
		if (extracted) LinkedSubprojectPathPolicy.trustExtractionFolder(childFolder.toString());
		try {
			UiServices.setFileChooserProvider((saving, suggested, parent) -> {
				secondaryChoosers.incrementAndGet();
				return null; // Cancelling must not silently skip a member and close the rest.
			});
			assertNull(factory.getRemoveProjectJob(master, true, true, false),
				"an unpersistable dirty linked child must prevent constructing the whole close job");
		} finally {
			UiServices.setFileChooserProvider(oldChooser);
			if (extracted) LinkedSubprojectPathPolicy.forgetExtractionFolder(childFolder.toString());
		}

		assertEquals(1, prompts.get());
		assertEquals(0, secondaryChoosers.get(), "the child needs its own explicit Save As to retarget the link");
		assertEquals(List.of(Messages.format("Message.closeSaveNeedsNativeTarget", childName)), warnings);
		assertEquals(dirtyMaster, master.needsSaving());
		assertTrue(child.needsSaving());
		assertEquals(childFile.toString(), child.getFileName());
		assertEquals(masterFile.toString(), master.getFileName());
		assertTrue(Arrays.equals(beforeMaster, Files.readAllBytes(masterFile)));
		assertEquals("unchanged source bytes", Files.readString(childFile));
	}

	@ParameterizedTest
	@CsvSource({"true,false", "false,true"})
	void closeSaveAsRefusesALinkedChildTarget(boolean dirtyChild, boolean alias) throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Project master = namedLocalProject("master");
		master.setMaster(true);
		Path masterFile = folder.resolve("master.mpp");
		Files.writeString(masterFile, "original master source bytes");
		master.setFileName(masterFile.toString());
		Project child = namedLocalProject("child");
		Path childFile = folder.resolve("child.mpo");
		save(child, childFile);
		byte[] original = Files.readAllBytes(childFile);
		linkInPortfolio(factory, master, child);
		if (dirtyChild) child.createScriptedTask().setName("unsaved child edit");
		child.setDirty(dirtyChild);
		child.setGroupDirty(dirtyChild);
		master.setGroupDirty(true);
		Path chosen = alias ? Files.createDirectory(folder.resolve("alias")).resolve("../child.mpo") : childFile;
		assertTrue(Files.isSameFile(childFile, chosen));

		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		AtomicInteger prompts = new AtomicInteger();
		List<Object> warnings = new ArrayList<>();
		Alert.setPresenter(new AnsweringYes(prompts, warnings));
		UiServices.FileChooserProvider oldChooser = UiServices.getFileChooserProvider();
		try {
			// Equivalent to confirming replacement in the Save As picker.
			UiServices.setFileChooserProvider((saving, suggested, parent) -> chosen.toString());
			assertNull(factory.getRemoveProjectJob(master, true, true, false),
				"the root must not overwrite a linked destination, even after chooser confirmation");
		} finally {
			UiServices.setFileChooserProvider(oldChooser);
		}

		assertEquals(1, prompts.get());
		assertEquals(List.of(Messages.format("Message.closeSaveTargetsLinkedProject", "child.mpo")), warnings);
		assertArrayEquals(original, Files.readAllBytes(childFile));
		assertEquals("original master source bytes", Files.readString(masterFile));
		assertEquals(dirtyChild, child.needsSaving());
		assertTrue(master.needsSaving());
		assertSame(master, factory.findFromId(master.getUniqueId()));
		assertSame(child, factory.findFromId(child.getUniqueId()));
	}

	@ParameterizedTest
	@CsvSource({"direct", "dotted", "existing-other"})
	void closeSaveAsRejectsAnUnloadedMpoLinkBeforeRetryingWithDistinctTarget(String targetKind) throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Project master = namedLocalProject("master");
		master.setMaster(true);
		Path masterSource = folder.resolve("master.mpp");
		Files.writeString(masterSource, "original master source");
		byte[] masterBytes = Files.readAllBytes(masterSource);
		master.setFileName(masterSource.toString());
		Path childFile = folder.resolve("child.mpo");
		Project child = namedLocalProject("child");
		child.createScriptedTask().setName("original linked child");
		save(child, childFile);
		byte[] childBytes = Files.readAllBytes(childFile);
		DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
		reference.setSubprojectFile(childFile.toString());
		master.addToDefaultOutline(null, NodeFactory.getInstance().createNode(reference));
		master.createScriptedTask().setName("unsaved master change");
		factory.addProject(master, false, false);
		master.setGroupDirty(true);
		assertNull(reference.getSubproject(), "the child on disk is intentionally not materialized");
		assertEquals(SubProj.LoadStatus.NOT_LOADED, reference.getLoadStatus());

		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		AtomicInteger prompts = new AtomicInteger();
		List<Object> warnings = new ArrayList<>();
		Alert.setPresenter(new AnsweringYes(prompts, warnings));
		Path selected = switch (targetKind) {
			case "direct" -> childFile;
			case "dotted" -> Files.createDirectory(folder.resolve("other")).resolve("../child.mpo");
			case "existing-other" -> {
				Path other = folder.resolve("other.mpo");
				save(namedLocalProject("unrelated prior file"), other);
				yield other;
			}
			default -> throw new AssertionError(targetKind);
		};
		boolean ambiguous = "existing-other".equals(targetKind);
		assertEquals(!ambiguous, Files.isSameFile(childFile, selected));
		byte[] selectedBytes = Files.readAllBytes(selected);
		AtomicReference<Path> target = new AtomicReference<>(selected);
		UiServices.FileChooserProvider prior = UiServices.getFileChooserProvider();
		try {
			UiServices.setFileChooserProvider((saving, suggested, parent) -> target.get().toString());
			assertNull(factory.getRemoveProjectJob(master, true, true, false),
				"cannot safely replace an existing target while a linked identity is unresolved");
			assertSame(master, factory.findFromId(master.getUniqueId()));
			assertTrue(master.needsSaving());
			assertEquals(masterSource.toString(), master.getFileName());
			assertNull(reference.getSubproject());
			assertEquals(SubProj.LoadStatus.NOT_LOADED, reference.getLoadStatus());
			assertArrayEquals(masterBytes, Files.readAllBytes(masterSource));
			assertArrayEquals(childBytes, Files.readAllBytes(childFile));
			assertArrayEquals(selectedBytes, Files.readAllBytes(selected));

			Path valid = folder.resolve("master-copy.mpo");
			target.set(valid);
			Job close = factory.getRemoveProjectJob(master, true, true, false);
			assertNotNull(close, "an unrelated native target remains valid");
			CountDownLatch completed = new CountDownLatch(1);
			close.addCompletionRunnable(completed::countDown);
			SessionFactory.getInstance().getLocalSession().schedule(close);
			assertTrue(completed.await(15, TimeUnit.SECONDS), "the valid save and close did not finish");
			assertNull(close.getFailureException());
			assertNull(factory.findFromId(master.getUniqueId()));
			assertNull(reference.getSubproject(), "planning did not open or register the persisted child");
			assertArrayEquals(masterBytes, Files.readAllBytes(masterSource));
			assertArrayEquals(childBytes, Files.readAllBytes(childFile));
			assertArrayEquals(selectedBytes, Files.readAllBytes(selected));
			try (ZipFile saved = new ZipFile(valid.toFile()); var xml = saved.getInputStream(saved.getEntry("content.xml"))) {
				assertTrue(new String(xml.readAllBytes(), StandardCharsets.UTF_8).contains("unsaved master change"));
			}
		} finally {
			UiServices.setFileChooserProvider(prior);
		}
		assertEquals(2, prompts.get());
		String expectedWarning = ambiguous ? Messages.getString("Message.closeSaveUnloadedLinkNeedsNewTarget")
			: Messages.format("Message.closeSaveTargetsLinkedProject", "child.mpo");
		assertEquals(List.of(expectedWarning), warnings);
	}

	@Test
	void closingCleanReadOnlyMasterSavesOnlyTheDirtyMpoChild() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Project master = namedLocalProject("master");
		master.setMaster(true);
		Path masterFile = folder.resolve("master.mpo");
		master.setFileName(masterFile.toString());
		Project child = namedLocalProject("child");
		Path childFile = folder.resolve("child.mpo");
		save(child, childFile);
		byte[] beforeChild = Files.readAllBytes(childFile);
		linkInPortfolio(factory, master, child);
		save(master, masterFile);
		byte[] beforeMaster = Files.readAllBytes(masterFile);
		child.createScriptedTask().setName("A child edit must survive the close");
		child.setGroupDirty(true);
		master.setDirty(false);
		master.setGroupDirty(false);
		master.setReadOnly(true);
		assertFalse(master.needsSaving());
		assertTrue(child.needsSaving());

		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		AtomicInteger prompts = new AtomicInteger();
		List<Object> warnings = new ArrayList<>();
		Alert.setPresenter(new AnsweringYes(prompts, warnings));
		Job close = factory.getRemoveProjectJob(master, true, true, false);
		assertNotNull(close, "the dirty child already has its own writable MPO target");
		CountDownLatch completed = new CountDownLatch(1);
		close.addCompletionRunnable(completed::countDown);
		SessionFactory.getInstance().getLocalSession().schedule(close);
		assertTrue(completed.await(15, TimeUnit.SECONDS), "close did not finish");
		assertNull(close.getFailureException());

		assertEquals(1, prompts.get(), "a dirty child still needs a save prompt");
		assertTrue(warnings.isEmpty());
		assertArrayEquals(beforeMaster, Files.readAllBytes(masterFile), "clean read-only master must not be rewritten");
		assertFalse(Arrays.equals(beforeChild, Files.readAllBytes(childFile)));
		assertEquals(childFile.toString(), child.getFileName());
		assertFalse(child.needsSaving());
		assertNull(factory.findFromId(master.getUniqueId()));
		assertNull(factory.findFromId(child.getUniqueId()));
	}

	/**
	 * Issue #3542: the second of two children with one name must not be left out. An opened child is a document
	 * beside its master in the portfolio, so only the reference in the master leads to it.
	 */
	@ParameterizedTest
	@CsvSource({"save,Plan", "save,Master", "close,Plan", "close,Master", "quit,Plan", "quit,Master"})
	void changesOfASecondChildWithATakenNameReachItsFile(String route, String takenName) throws Exception {
		var singleton = ProjectFactory.class.getDeclaredField("projectFactory");
		singleton.setAccessible(true);
		var previousFactory = ProjectFactory.getInstance();
		var factory = ProjectFactory.createInstance();
		singleton.set(null, factory); // a reference finds its child through the application's factory
		try {
			Project first = openedChild(factory, "first", takenName, 42301L);
			Project second = openedChild(factory, "second", takenName, 42302L);
			Project master = namedLocalProject("Master");
			Path masterFile = folder.resolve("master.mpo");
			master.setFileName(masterFile.toString());
			factory.addProject(master, false, false);
			attach(factory, master, first);
			attach(factory, master, second);
			save(master, masterFile);
			first.markSaved();
			second.markSaved();
			Path firstFile = Path.of(first.getFileName()), secondFile = Path.of(second.getFileName());
			second.getTasks().getFirst().setName("Changed in the second child");
			second.setGroupDirty(true);
			assertFalse(master.needsSaving() || first.needsSaving());

			AtomicInteger prompts = new AtomicInteger();
			List<Object> warnings = new java.util.concurrent.CopyOnWriteArrayList<>();
			Environment.setClientSide(true);
			Environment.setBatchMode(false);
			Alert.setPresenter(new AnsweringYes(prompts, warnings));
			Job job;
			if (route.equals("save")) {
				var options = new SaveOptions();
				options.setLocal(true);
				LocalSession.configureUserSaveTarget(options, masterFile.toString());
				job = factory.getSaveProjectJob(master, options);
			} else if (route.equals("close")) {
				job = factory.getRemoveProjectJob(master, true, true, false);
			} else {
				job = factory.getPortfolio().getRemoveAllProjectsJob(new JobRunnable("exit") {
					@Override public Object run() { return null; }
				}, true, null);
			}
			CountDownLatch completed = new CountDownLatch(1);
			job.addCompletionRunnable(completed::countDown);
			SessionFactory.getInstance().getLocalSession().schedule(job);
			assertTrue(completed.await(30, TimeUnit.SECONDS), route + " did not finish");
			assertNull(job.getFailureException());
			EventQueue.invokeAndWait(() -> { }); // flush completion callbacks posted to Swing

			assertEquals(List.of(), warnings);
			assertEquals(List.of("Changed in the second child"), taskNames(secondFile), "the changed child after " + route);
			assertEquals(List.of("first"), taskNames(firstFile), "the other child keeps its own content");
			assertEquals(route.equals("save") ? 0 : 1, prompts.get(), "closing asks once about the unsaved child");
			assertFalse(second.needsSaving());
		} finally {
			singleton.set(null, previousFactory);
		}
	}

	/** Issue #3580: saving a master writes the master and the changed, writable linked projects only. */
	@ParameterizedTest
	@CsvSource({"false", "true"})
	void savingAMasterLeavesUnchangedAndReadOnlyChildFilesAsTheyAre(boolean saveAs) throws Exception {
		var singleton = ProjectFactory.class.getDeclaredField("projectFactory");
		singleton.setAccessible(true);
		var previousFactory = ProjectFactory.getInstance();
		var factory = ProjectFactory.createInstance();
		singleton.set(null, factory);
		try {
			Project unchanged = openedChild(factory, "unchanged", "Unchanged", 42401L);
			Project readOnly = openedChild(factory, "readonly", "Read only", 42402L);
			Project readOnlyChanged = openedChild(factory, "readonly-changed", "Read only changed", 42403L);
			Project changed = openedChild(factory, "changed", "Changed", 42404L);
			Project annotated = openedChild(factory, "annotated", "Annotated", 42405L);
			Project readOnlyAnnotated = openedChild(factory, "readonly-annotated", "Read only annotation", 42406L);
			readOnly.setReadOnly(true);
			readOnlyChanged.setReadOnly(true);
			readOnlyAnnotated.setReadOnly(true);
			Project master = namedLocalProject("Master");
			Path masterFile = folder.resolve("master.mpo");
			master.setFileName(masterFile.toString());
			factory.addProject(master, false, false);
			List<Project> children = List.of(unchanged, readOnly, readOnlyChanged, changed, annotated, readOnlyAnnotated);
			for (Project child : children)
				attach(factory, master, child);
			save(master, masterFile);
			var oldTime = java.nio.file.attribute.FileTime.from(java.time.Instant.parse("2020-04-06T00:00:00Z"));
			java.util.Map<Project, byte[]> bytes = new java.util.IdentityHashMap<>();
			java.util.Map<Project, java.nio.file.attribute.FileTime> times = new java.util.IdentityHashMap<>();
			for (Project child : children) {
				child.markSaved();
				Path file = Path.of(child.getFileName());
				Files.setLastModifiedTime(file, oldTime);
				bytes.put(child, Files.readAllBytes(file));
				times.put(child, Files.getLastModifiedTime(file));
			}
			for (Project child : List.of(readOnlyChanged, changed)) {
				child.getTasks().getFirst().setName("Changed " + child.getName());
				child.setGroupDirty(true);
			}
			annotated.chooseGanttAnnotation(Project.GanttAnnotation.HIDDEN);
			readOnlyAnnotated.chooseGanttAnnotation(Project.GanttAnnotation.HIDDEN);
			assertFalse(readOnlyAnnotated.needsSaving(), "view-only choice is not a dirty task edit");
			assertTrue(readOnlyAnnotated.getGanttAnnotationState().pending());

			List<Object> warnings = new java.util.concurrent.CopyOnWriteArrayList<>();
			Environment.setClientSide(true);
			Environment.setBatchMode(false);
			Alert.setPresenter(new AnsweringYes(new AtomicInteger(), warnings));
			// An excluded linked file is still an owned file. Saving the master to
			// an alias of that path must not replace either document.
			Path childFile = Path.of(readOnly.getFileName());
			SaveOptions collision = new SaveOptions();
			collision.setLocal(true);
			collision.setSaveAs(true);
			LocalSession.configureUserSaveTarget(collision, childFile.getParent().resolve(".").resolve(childFile.getFileName()).toString());
			assertNull(factory.getSaveProjectJob(master, collision));
			EventQueue.invokeAndWait(() -> { });
			assertEquals(List.of(Messages.format("Message.saveTargetOpenInAnotherWindow", childFile.getFileName())), warnings);
			assertArrayEquals(bytes.get(readOnly), Files.readAllBytes(childFile));
			assertEquals(times.get(readOnly), Files.getLastModifiedTime(childFile));
			warnings.clear();
			Path target = saveAs ? folder.resolve("master-copy.mpo") : masterFile;
			var options = new SaveOptions();
			options.setLocal(true);
			options.setSaveAs(saveAs);
			LocalSession.configureUserSaveTarget(options, target.toString());
			Job job = factory.getSaveProjectJob(master, options);
			CountDownLatch completed = new CountDownLatch(1);
			job.addCompletionRunnable(completed::countDown);
			SessionFactory.getInstance().getLocalSession().schedule(job);
			assertTrue(completed.await(30, TimeUnit.SECONDS), "the save did not finish");
			assertNull(job.getFailureException());
			EventQueue.invokeAndWait(() -> { }); // flush completion callbacks posted to Swing

			assertTrue(Files.size(target) > 0);
			// Save As keeps writing the unchanged writable projects; only an ordinary save leaves them out.
			List<Project> untouched = saveAs ? List.of(readOnly, readOnlyChanged, readOnlyAnnotated)
				: List.of(unchanged, readOnly, readOnlyChanged, readOnlyAnnotated);
			for (Project child : untouched) {
				Path file = Path.of(child.getFileName());
				assertArrayEquals(bytes.get(child), Files.readAllBytes(file), child.getName());
				assertEquals(times.get(child), Files.getLastModifiedTime(file), child.getName());
			}
			assertEquals(List.of("Changed Changed"), taskNames(Path.of(changed.getFileName())));
			assertFalse(changed.needsSaving());
			assertFalse(annotated.getGanttAnnotationState().pending(), "the view choice of a child is saved");
			assertTrue(readOnlyChanged.needsSaving(), "its changes are still unsaved");
			assertTrue(readOnlyAnnotated.getGanttAnnotationState().pending(), "read-only view choice remains pending");
			try (var in = Files.newInputStream(Path.of(annotated.getFileName()))) {
				assertEquals(Project.GanttAnnotation.HIDDEN, new com.microproject.exchange.MpoFileImporter()
					.loadProject(in).getGanttAnnotationState().current());
			}
			if (saveAs)
				assertNotEquals(times.get(unchanged), Files.getLastModifiedTime(Path.of(unchanged.getFileName())),
					"Save As retains the existing writable child write policy");
			assertEquals(List.of(Messages.format("Message.linkedNotSavedReadOnly",
				readOnlyChanged.getName() + ", " + readOnlyAnnotated.getName())), warnings);
		} finally {
			singleton.set(null, previousFactory);
		}
	}

	/** A read-only insertion of an independently writable child is not a save delegation. */
	@ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"direct", "transitive", "empty-transitive", "alternate"})
	void savingAMasterRespectsReadOnlyLinkPaths(String route) throws Exception {
		var singleton = ProjectFactory.class.getDeclaredField("projectFactory");
		singleton.setAccessible(true);
		var previousFactory = ProjectFactory.getInstance();
		var factory = ProjectFactory.createInstance();
		singleton.set(null, factory);
		try {
			Project parent = openedChild(factory, "parent", "Parent", 42501L, !route.equals("empty-transitive"));
			Project target = route.equals("direct") ? parent : openedChild(factory, "parent/target", "Target", 42502L);
			if (target != parent) attachWithMode(factory, parent, target, false);
			Project master = namedLocalProject("Master");
			Path masterFile = folder.resolve("master.mpo");
			master.setFileName(masterFile.toString());
			factory.addProject(master, false, false);
			DefaultSubProj readOnly = attachWithMode(factory, master, parent, true);
			assertTrue(readOnly.isSubprojectReadOnly());
			assertSame(parent, readOnly.getSubproject());
			assertFalse(parent.isReadOnly(), "the independently open document stays writable");
			if (route.equals("alternate")) {
				DefaultSubProj alternate = attachWithMode(factory, master, target, false);
				assertFalse(alternate.isSubprojectReadOnly());
				assertSame(target, alternate.getSubproject());
			}
			save(master, masterFile);
			parent.markSaved();
			target.markSaved();
			Path targetFile = Path.of(target.getFileName());
			Files.setLastModifiedTime(targetFile, java.nio.file.attribute.FileTime.from(java.time.Instant.parse("2020-04-06T00:00:00Z")));
			var oldTime = Files.getLastModifiedTime(targetFile);
			byte[] oldBytes = Files.readAllBytes(targetFile);
			target.getTasks().getFirst().setName("Independent edit");
			target.setGroupDirty(true);
			assertTrue(target.needsSaving());
			assertFalse(target.isReadOnly(), "the edit belongs to the independently writable document");

			List<Object> warnings = new java.util.concurrent.CopyOnWriteArrayList<>();
			Environment.setClientSide(true);
			Environment.setBatchMode(false);
			Alert.setPresenter(new AnsweringYes(new AtomicInteger(), warnings));
			runOrdinarySave(factory, master, masterFile);
			if (route.equals("alternate")) {
				assertEquals(List.of("Independent edit"), taskNames(targetFile));
				assertFalse(target.needsSaving(), "a writable path to the same document is sufficient");
				assertEquals(List.of(), warnings);
			} else {
				assertArrayEquals(oldBytes, Files.readAllBytes(targetFile), "read-only link must not delegate writing");
				assertEquals(oldTime, Files.getLastModifiedTime(targetFile));
				assertTrue(target.needsSaving());
				assertEquals(List.of(Messages.format("Message.linkedNotSavedReadOnlyReference", target.getName())), warnings);
				warnings.clear();
				byte[] savedMaster = Files.readAllBytes(masterFile);
				assertNull(factory.getRemoveProjectJob(master, true, true, false),
					"close cannot write a dirty child through a read-only reference");
				EventQueue.invokeAndWait(() -> { });
				assertArrayEquals(savedMaster, Files.readAllBytes(masterFile));
				assertArrayEquals(oldBytes, Files.readAllBytes(targetFile));
				assertEquals(oldTime, Files.getLastModifiedTime(targetFile));
				assertTrue(target.needsSaving());
				assertEquals(List.of(Messages.format("Message.linkedNotSavedReadOnlyReference", target.getName())), warnings);
				warnings.clear();
				// Saving this document itself is still a valid explicit choice.
				runOrdinarySave(factory, target, targetFile);
				assertEquals(List.of("Independent edit"), taskNames(targetFile));
				assertFalse(target.needsSaving());
				assertEquals(List.of(), warnings);
			}
		} finally {
			singleton.set(null, previousFactory);
		}
	}

	private static void runOrdinarySave(ProjectFactory factory, Project project, Path target) throws Exception {
		SaveOptions options = new SaveOptions();
		options.setLocal(true);
		LocalSession.configureUserSaveTarget(options, target.toString());
		Job job = factory.getSaveProjectJob(project, options);
		assertNotNull(job, "explicit save must create a job");
		CountDownLatch completed = new CountDownLatch(1);
		job.addCompletionRunnable(completed::countDown);
		SessionFactory.getInstance().getLocalSession().schedule(job);
		assertTrue(completed.await(30, TimeUnit.SECONDS), "the save did not finish");
		assertNull(job.getFailureException());
		var queue = SessionFactory.getInstance().getLocalSession().getJobQueue();
		long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (queue.hasExecutingJobs() && System.nanoTime() < until) Thread.sleep(20);
		assertFalse(queue.hasExecutingJobs(), "job completion did not drain the queue");
		EventQueue.invokeAndWait(() -> { });
	}

	private static DefaultSubProj attachWithMode(ProjectFactory factory, Project master, Project child, boolean readOnly) {
		DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
		reference.setSubprojectFile(child.getFileName());
		reference.setSubprojectReadOnly(readOnly);
		Node node = NodeFactory.getInstance().createNode(reference);
		master.addToDefaultOutline(null, node);
		assertSame(child, factory.openSubproject(master, node, false));
		assertSame(child, reference.getSubproject());
		return reference;
	}

	private Project openedChild(ProjectFactory factory, String folderName, String name, long id) throws Exception {
		return openedChild(factory, folderName, name, id, true);
	}

	private Project openedChild(ProjectFactory factory, String folderName, String name, long id, boolean withTask) throws Exception {
		Project child = namedLocalProject(name);
		child.setUniqueId(id); // a reference refuses the negative ids that a fixture can get after an import
		child.initialize(false, false);
		if (withTask) child.createScriptedTask().setName(folderName);
		save(child, Files.createDirectory(folder.resolve(folderName)).resolve(name + ".mpo"));
		factory.addProject(child, false, false);
		return child;
	}

	private static void attach(ProjectFactory factory, Project master, Project child) {
		attachWithMode(factory, master, child, false);
	}

	private static List<String> taskNames(Path file) throws Exception {
		var opened = new ProjectMergeService().loadExternalProjectResult(file.toString());
		assertTrue(opened.isSuccess());
		List<String> names = new ArrayList<>();
		opened.getProject().getTaskOutlineIterator().forEachRemaining(task -> names.add(task.getName()));
		return names;
	}

	@ParameterizedTest
	@CsvSource({"false,false", "true,false", "false,true"})
	void cleanMasterAnnotationSaveDoesNotScheduleOrRewriteLinkedChildren(boolean readOnly, boolean childDirty)
			throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Project master = namedLocalProject("master");
		master.setMaster(true);
		Project child = namedLocalProject("child");
		Path childFile = folder.resolve("child.mpo");
		save(child, childFile);
		linkInPortfolio(factory, master, child);
		Path masterFile = folder.resolve("master.mpo");
		save(master, masterFile);
		byte[] originalChild = Files.readAllBytes(childFile);
		var oldTime = java.nio.file.attribute.FileTime.from(java.time.Instant.parse("2020-04-06T00:00:00Z"));
		Files.setLastModifiedTime(childFile, oldTime);
		var stampedChildTime = Files.getLastModifiedTime(childFile);
		child.setReadOnly(readOnly);
		child.setGroupDirty(childDirty);
		assertFalse(master.needsSaving());
		master.chooseGanttAnnotation(Project.GanttAnnotation.HIDDEN);

		var opt = new SaveOptions();
		opt.setLocal(true);
		LocalSession.configureUserSaveTarget(opt, masterFile.toString());
		opt.limitAnnotationOnlyNativeSaveTo(master);
		List<Project> scheduled = new ArrayList<>();
		opt.setPreSaving(document -> scheduled.add((Project) document));
		List<Project> committed = new ArrayList<>();
		CountDownLatch committedMaster = new CountDownLatch(1);
		opt.setPostSaving(document -> {
			committed.add((Project) document);
			if (document == master) committedMaster.countDown();
		});
		Job save = factory.getSaveProjectJob(master, opt);
		assertNotNull(save);
		assertEquals(1, scheduled.size(), "only the explicit MPO owner may have an archive write scheduled");
		assertSame(master, scheduled.getFirst());
		CountDownLatch done = new CountDownLatch(1);
		save.addCompletionRunnable(done::countDown);
		SessionFactory.getInstance().getLocalSession().schedule(save);
		assertTrue(done.await(15, TimeUnit.SECONDS));
		assertNull(save.getFailureException());
		assertTrue(committedMaster.await(15, TimeUnit.SECONDS),
			() -> "master save was not acknowledged: " + master.getGanttAnnotationState());
		EventQueue.invokeAndWait(() -> { }); // flush completion callbacks posted to Swing
		assertEquals(1, committed.size());
		assertSame(master, committed.getFirst());
		assertFalse(master.getGanttAnnotationState().pending());
		assertEquals(childDirty, child.needsSaving());
		assertArrayEquals(originalChild, Files.readAllBytes(childFile));
		assertEquals(stampedChildTime, Files.getLastModifiedTime(childFile));
		try (var zip = new ZipFile(masterFile.toFile()); var in = zip.getInputStream(zip.getEntry("settings.xml"))) {
			assertTrue(new String(in.readAllBytes(), StandardCharsets.UTF_8)
				.contains("<ganttAnnotation value=\"HIDDEN\"/>"));
		}
		assertNull(factory.getSaveProjectJob(child, opt), "a root-only intent cannot retarget another document");
	}

	@Test
	void savingAnOpenedChildDoesNotPersistItsEnclosingMasterRow() throws Exception {
		var singleton = ProjectFactory.class.getDeclaredField("projectFactory");
		singleton.setAccessible(true);
		var previousFactory = ProjectFactory.getInstance();
		var factory = ProjectFactory.createInstance();
		singleton.set(null, factory);
		try {
			Project child = namedLocalProject("Child");
			child.setUniqueId(42301L);
			child.initialize(false, false);
			var summary = child.createScriptedTask();
			summary.setName("Summary");
			var first = child.createScriptedTask();
			first.setName("First child task");
			var second = child.createScriptedTask();
			second.setName("Second child task");
			var model = child.getTaskModel();
			var summaryNode = model.search(summary);
			assertTrue(model.relocate(List.of(model.search(first), model.search(second)), summaryNode, 0,
				com.microproject.node.model.NodeModel.SILENT));
			summary.setWbsChildrenNodes(model.getHierarchy().getChildren(summaryNode));
			first.setWbsParent(summary);
			second.setWbsParent(summary);
			second.setDuration(3L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
			second.setMarked(true);
			second.setFontBold(true);
			var split = List.of(new com.microproject.model.task.TaskSplitInterval(14_400_000L, 18_000_000L));
			second.restoreTaskSplitIntervals(this, split);
			com.microproject.model.dependency.DependencyService.getInstance().newDependency(first, second,
				com.microproject.model.dependency.DependencyType.Kind.FS, 0L, this);
			Path childFile = folder.resolve("child.mpo");
			save(child, childFile);
			factory.addProject(child, false, false);
			Project master = namedLocalProject("Master");
			master.setFileName(folder.resolve("master.mpo").toString());
			factory.addProject(master, false, false);
			DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
			reference.setSubprojectFile(childFile.toString());
			Node node = NodeFactory.getInstance().createNode(reference);
			master.addToDefaultOutline(null, node);
			assertSame(child, factory.openSubproject(master, node, false));
			long firstStart = first.getStart(), secondStart = second.getStart(), secondEnd = second.getEnd();
			for (int attempt = 0; attempt < 5; attempt++) {
				save(child, childFile);
				var opened = new ProjectMergeService().loadExternalProjectResult(childFile.toString());
				assertTrue(opened.isSuccess());
				List<String> names = new ArrayList<>();
				opened.getProject().getTaskOutlineIterator().forEachRemaining(task -> names.add(task.getName()));
				assertEquals(List.of("Summary", "First child task", "Second child task"), names);
				var tasks = opened.getProject().getTaskOutlineIterator();
				var loadedSummary = tasks.next();
				var loadedFirst = tasks.next();
				var loadedSecond = (com.microproject.model.task.NormalTask) tasks.next();
				var loadedModel = opened.getProject().getTaskModel();
				assertSame(loadedModel.search(loadedSummary), loadedModel.search(loadedFirst).getParent());
				assertSame(loadedModel.search(loadedSummary), loadedModel.search(loadedSecond).getParent());
				assertEquals(firstStart, loadedFirst.getStart());
				assertEquals(secondStart, loadedSecond.getStart());
				assertEquals(secondEnd, loadedSecond.getEnd());
				assertFalse(loadedFirst.isMarked());
				assertTrue(loadedSecond.isMarked());
				assertTrue(loadedSecond.isFontBold());
				assertEquals(split, loadedSecond.getTaskSplitIntervals());
				assertNotNull(loadedSecond.getPredecessorList().findLeft(loadedFirst));
				if (attempt >= 1 && attempt < 4) {
					factory = ProjectFactory.createInstance();
					singleton.set(null, factory);
					child = opened.getProject();
					child.setUniqueId(42301L);
					child.setFileName(childFile.toString());
					child.setOpenedFileIdentity(com.microproject.util.OpenProjectFileIdentity.capture(childFile.toString()));
					factory.addProject(child, false, false);
					master = namedLocalProject("Master");
					master.setFileName(folder.resolve("master.mpo").toString());
					factory.addProject(master, false, false);
					reference = new DefaultSubProj(master, child.getUniqueId());
					reference.setSubprojectFile(childFile.toString());
					node = NodeFactory.getInstance().createNode(reference);
					master.addToDefaultOutline(null, node);
					assertSame(child, factory.openSubproject(master, node, false));
				}
			}
		} finally {
			singleton.set(null, previousFactory);
		}
	}

	private static void linkInPortfolio(ProjectFactory factory, Project master, Project child) {
		DefaultSubProj subproject = new DefaultSubProj(master, child.getUniqueId());
		Node reference = NodeFactory.getInstance().createNode(subproject);
		master.addToDefaultOutline(null, reference);
		factory.addProject(master, false, false);
		factory.addProject(child, false, false);
		factory.getPortfolio().addSubproject(child, master, master);
		assertSame(master, ((Node) factory.getPortfolio().getNodeModel().search(child).getParent()).getImpl());
		master.getSubprojectHandler().addSubproject(child, reference, true, false);
	}

	private static Project namedLocalProject(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.setName(name);
		project.setLocal(true);
		return project;
	}

	@ParameterizedTest
	@CsvSource({"projectName,true","projectName,false","projectStart,true","taskName,true","taskNumber,true","taskNumber,false",
		"taskText,true","taskText,false","unchanged,true","afterCompletion,true",
		"taskDate,true","taskDate,false","taskStart,true","taskStart,false","taskFinish,true","taskFinish,false",
		"taskDateExport,true","taskDateExport,false","taskStartExport,true","taskStartExport,false",
		"taskFinishExport,true","taskFinishExport,false"})
	void localEditAcrossMpoSaveAcknowledgmentSurvivesClose(String edit, boolean saveAs) throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project p = Project.createProject(ResourcePool.createRourcePool("Save header", undo), undo);
		p.setLocal(true); p.setMaster(true); p.setName("Original project");
		long monday = java.time.Instant.parse("2026-12-14T08:00:00Z").toEpochMilli();
		long tuesday = monday + 86_400_000L;
		p.setStartDate(monday);
		// Isolate the calendar-input case from the independent historical task-minimum import rule.
		var task = edit.equals("projectStart") ? null : p.createScriptedTask();
		if (task != null) { task.setUniqueId(744001L); task.setName("Original task"); }
		boolean editText = edit.equals("taskText");
		var history = new AtomicReference<List<String>>();
		if (editText) task.setCustomText(0, "first entry");
		// Issue #2407: custom Date1, Start1 and Finish1 edited after the file was written or after the first acknowledgment.
		String dateKind = edit.startsWith("taskDate") ? "Date" : edit.startsWith("taskStart") ? "Start"
			: edit.startsWith("taskFinish") ? "Finish" : null;
		boolean dateAtExport = dateKind != null && edit.endsWith("Export");
		long firstDate = monday + 3_600_000L;
		var lateDate = new java.util.concurrent.atomic.AtomicLong();
		if (dateKind != null) setCustomDate(task, dateKind, firstDate);
		p.recalculate();
		Path a = folder.resolve("A.mpo"), target = saveAs ? folder.resolve("B.mpo") : a;
		save(p, a); factory.addProject(p, false, false);
		byte[] original = Files.readAllBytes(a);
		AtomicInteger prompts = new AtomicInteger();
		Alert.setPresenter(new AnsweringYes(prompts)); Environment.setClientSide(true); Environment.setBatchMode(false);
		boolean raced = !edit.equals("unchanged") && !edit.equals("afterCompletion");
		var refused = new java.util.concurrent.atomic.AtomicBoolean();
		var accepted = new java.util.concurrent.atomic.AtomicBoolean();
		var session = new LocalSession(); session.setJobQueue(new JobQueue("save-header", false));
		try (var registry = LocalSessionSaveTest.replaceMpoImporter(() -> new com.microproject.exchange.MpoFileImporter() {
			@Override public void exportFile() throws Exception {
				super.exportFile();
				if (dateAtExport) EventQueue.invokeAndWait(() -> {
					lateDate.set(editCustomDateInTaskSheet(p, task, dateKind, firstDate + 2L * 86_400_000L));
					history.set(undo.getUndoNames(30));
				});
				if (raced && !editText && dateKind == null) EventQueue.invokeAndWait(() -> {
					switch (edit) {
						case "projectName" -> p.setName("Later project");
						case "projectStart" -> p.setStartDate(tuesday);
						case "taskName" -> task.setName("Later task");
						case "taskNumber" -> {
							var context = new com.microproject.field.FieldContext();
							context.setTaskSheetUpdate(true);
							var field = com.microproject.configuration.FieldDictionary.getInstance().getFieldFromId("Field.customNumber1");
							try {
								field.setValue(task, this, Double.valueOf(0.12), context);
							} catch (Exception error) {
								throw new AssertionError(error);
							}
						}
						default -> throw new AssertionError(edit);
					}
					p.setDirty(true);
				});
			}

			@Override public boolean confirmSavedState() {
				boolean confirmed = super.confirmSavedState();
				if (confirmed && editText) {
					// Publish a real, undoable task-sheet edit between the two acknowledgments.
					assertTrue(EventQueue.isDispatchThread());
					var context = new com.microproject.field.FieldContext();
					context.setTaskSheetUpdate(true);
					var field = com.microproject.configuration.FieldDictionary.getInstance().getFieldFromId("Field.customText1");
					var model = p.getTaskModel();
					try {
						model.setFieldValue(field, model.search(task), this, "late entry", context,
							com.microproject.node.model.NodeModel.NORMAL);
					} catch (Exception error) {
						throw new AssertionError(error);
					}
					history.set(undo.getUndoNames(30));
				}
				if (confirmed && dateKind != null && !dateAtExport) {
					assertTrue(EventQueue.isDispatchThread());
					lateDate.set(editCustomDateInTaskSheet(p, task, dateKind, firstDate + 2L * 86_400_000L));
					history.set(undo.getUndoNames(30));
				}
				return confirmed;
			}
		})) {
			var options = new SaveOptions(); options.setLocal(true); options.setSaveAs(saveAs); options.setFileName(target.toString());
			var notified = new CountDownLatch(1);
			options.setPostSaving(ignored -> { accepted.set(true); notified.countDown(); });
			options.setUnconfirmedSave(ignored -> { refused.set(true); notified.countDown(); });
			var job = session.getSaveProjectJob(List.of(p), options);
			var ended = new CountDownLatch(1); job.addCompletionRunnable(ended::countDown); job.execute();
			assertTrue(notified.await(15, TimeUnit.SECONDS), "wait for the real EDT save result");
			assertTrue(ended.await(15, TimeUnit.SECONDS)); assertNull(job.getFailureException());
		}
		assertEquals(raced, refused.get(), "refusal was not delivered"); assertEquals(!raced, accepted.get(), "success was not delivered");
		assertEquals(raced, p.needsSaving());
		assertEquals((raced ? a : target).toString(), p.getFileName());
		if (saveAs) assertArrayEquals(original, Files.readAllBytes(a));
		var physical = new com.microproject.exchange.MpoFileImporter();
		physical.setProjectFactory(factory); physical.setFileName(target.toString()); physical.importFile();
		assertEquals("Original project", physical.getProject().getName());
		if (task != null) assertEquals("Original task", physical.getProject().findByUniqueId(744001).getName());
		assertEquals(monday, physical.getProject().getStartDate());
		if (edit.equals("afterCompletion")) {p.setName("Later project"); p.setDirty(true);}
		boolean mustSave = raced || edit.equals("afterCompletion");
		Path current = Path.of(p.getFileName());
		if (edit.equals("taskNumber")) {
			assertEquals(0.12, task.getCustomNumber(0));
			assertEquals(0.0, physical.getProject().findByUniqueId(744001).getCustomNumber(0));
		}
		if (editText) {
			assertEquals("late entry", task.getCustomText(0));
			assertEquals("first entry", physical.getProject().findByUniqueId(744001).getCustomText(0));
			assertFalse(history.get().isEmpty());
			assertEquals(history.get(), undo.getUndoNames(30));
		}
		if (dateKind != null) {
			assertNotEquals(firstDate, lateDate.get());
			assertEquals(lateDate.get(), customDate(task, dateKind));
			assertEquals(firstDate, customDate(physical.getProject().findByUniqueId(744001), dateKind));
			assertFalse(history.get().isEmpty());
			assertEquals(history.get(), undo.getUndoNames(30));
		}
		if ((edit.equals("projectName") || edit.equals("taskNumber") || editText || dateKind != null) && saveAs) {
			byte[] beforeCancel = Files.readAllBytes(current);
			Alert.setPresenter(new AnsweringYes(prompts) {
				@Override public int confirm(Object message) { prompts.incrementAndGet(); return Alert.CANCEL_OPTION; }
			});
			assertNull(factory.getRemoveProjectJob(p, true, true, false));
			assertEquals(1, prompts.getAndSet(0)); assertSame(p, factory.findFromId(p.getUniqueId()));
			assertTrue(p.needsSaving()); assertArrayEquals(beforeCancel,Files.readAllBytes(current));
			Alert.setPresenter(new AnsweringYes(prompts));
		}
		Job close = factory.getRemoveProjectJob(p, true, true, false); assertNotNull(close);
		var ended = new CountDownLatch(1); close.addCompletionRunnable(ended::countDown);
		SessionFactory.getInstance().getLocalSession().schedule(close); assertTrue(ended.await(15, TimeUnit.SECONDS));
		assertNull(close.getFailureException()); assertNull(factory.findFromId(p.getUniqueId()));
		assertEquals(mustSave ? 1 : 0, prompts.get());
		var r = new com.microproject.exchange.MpoFileImporter();
		r.setProjectFactory(factory); r.setFileName(current.toString()); r.importFile();
		assertEquals(edit.equals("projectName") || edit.equals("afterCompletion") ? "Later project" : "Original project",r.getProject().getName());
		assertEquals(edit.equals("projectStart") ? tuesday : monday, r.getProject().getStartDate());
		if (edit.equals("taskNumber")) assertEquals(0.12, r.getProject().findByUniqueId(744001).getCustomNumber(0));
		if (editText) assertEquals("late entry", r.getProject().findByUniqueId(744001).getCustomText(0));
		if (dateKind != null) assertEquals(lateDate.get(), customDate(r.getProject().findByUniqueId(744001), dateKind));
		if (task != null) assertEquals(edit.equals("taskName") ? "Later task" : "Original task",r.getProject().findByUniqueId(744001L).getName());
	}

	/** Issue #2447: a Project Information field edited after the archive was written is not acknowledged as saved. */
	@ParameterizedTest
	@CsvSource({"Field.priority,confirm,false","Field.priority,export,true","Field.projectStatus,confirm,true",
		"Field.projectType,confirm,false","Field.expenseType,export,false","Field.projectDivision,confirm,true",
		"Field.projectGroup,export,true","Field.netPresentValue,confirm,false","Field.benefit,export,false",
		"Field.risk,confirm,true","Field.priority,same,false","Field.projectGroup,revert,true","Field.risk,revert,false"})
	void projectInformationEditAcrossMpoSaveAcknowledgmentStaysUnsaved(String fieldId, String when, boolean saveAs)
			throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project p = Project.createProject(ResourcePool.createRourcePool("Save fields", undo), undo);
		p.setLocal(true); p.setMaster(true); p.setName("Fields project");
		p.setStartDate(java.time.Instant.parse("2026-12-14T08:00:00Z").toEpochMilli());
		p.createScriptedTask().setName("Task");
		p.recalculate();
		var field = com.microproject.configuration.FieldDictionary.getInstance().getFieldFromId(fieldId);
		assertNotNull(field, fieldId);
		if (field.getValue(p, null) == null) setProjectField(p, field, "Original text");
		Object original = field.getValue(p, null);
		Object later = laterProjectValue(fieldId);
		boolean same = when.equals("same"), revert = when.equals("revert");
		Object written = original;
		Path a = folder.resolve("A.mpo"), target = saveAs ? folder.resolve("B.mpo") : a;
		save(p, a); factory.addProject(p, false, false);
		byte[] before = Files.readAllBytes(a);
		Alert.setPresenter(new AnsweringYes(new AtomicInteger())); Environment.setClientSide(true); Environment.setBatchMode(false);
		Object edited = same || revert ? original : later;
		boolean raced = !same && !revert;
		var refused = new java.util.concurrent.atomic.AtomicBoolean();
		var accepted = new java.util.concurrent.atomic.AtomicBoolean();
		var session = new LocalSession(); session.setJobQueue(new JobQueue("save-fields", false));
		try (var registry = LocalSessionSaveTest.replaceMpoImporter(() -> new com.microproject.exchange.MpoFileImporter() {
			@Override public void exportFile() throws Exception {
				super.exportFile();
				if (revert) EventQueue.invokeAndWait(() -> setProjectField(p, field, later));
				if (when.equals("export") || same || revert) EventQueue.invokeAndWait(() -> setProjectField(p, field, edited));
			}

			@Override public boolean confirmSavedState() {
				boolean confirmed = super.confirmSavedState();
				if (confirmed && when.equals("confirm")) {
					assertTrue(EventQueue.isDispatchThread());
					setProjectField(p, field, edited);
				}
				return confirmed;
			}
		})) {
			var options = new SaveOptions(); options.setLocal(true); options.setSaveAs(saveAs); options.setFileName(target.toString());
			var notified = new CountDownLatch(1);
			options.setPostSaving(ignored -> { accepted.set(true); notified.countDown(); });
			options.setUnconfirmedSave(ignored -> { refused.set(true); notified.countDown(); });
			var job = session.getSaveProjectJob(List.of(p), options);
			var ended = new CountDownLatch(1); job.addCompletionRunnable(ended::countDown); job.execute();
			assertTrue(notified.await(15, TimeUnit.SECONDS), "wait for the real EDT save result");
			assertTrue(ended.await(15, TimeUnit.SECONDS)); assertNull(job.getFailureException());
		}
		assertEquals(raced, refused.get(), "a late edit must not be acknowledged");
		assertEquals(!raced, accepted.get());
		assertEquals(raced, p.needsSaving());
		assertEquals((raced ? a : target).toString(), p.getFileName());
		if (saveAs) assertArrayEquals(before, Files.readAllBytes(a));
		assertEquals(comparable(edited), comparable(field.getValue(p, null)));
		assertEquals(comparable(written), comparable(field.getValue(reload(factory, target), null)),
			"the file holds the value that was written");
		if (!raced) return;
		save(p, Path.of(p.getFileName()));
		assertEquals(comparable(edited), comparable(field.getValue(reload(factory, Path.of(p.getFileName())), null)),
			"saving again writes the new value");
	}

	private static Object comparable(Object value) {
		return value instanceof Number number && !(value instanceof Integer) ? Double.valueOf(number.doubleValue()) : value;
	}

	private static Object laterProjectValue(String fieldId) {
		return switch (fieldId) {
			case "Field.priority" -> Integer.valueOf(900);
			case "Field.projectStatus", "Field.projectType", "Field.expenseType" -> Integer.valueOf(2);
			case "Field.projectDivision" -> "Later division";
			case "Field.projectGroup" -> "Later group";
			case "Field.netPresentValue" -> Double.valueOf(1234.5);
			case "Field.benefit" -> Integer.valueOf(7);
			case "Field.risk" -> Double.valueOf(0.25);
			default -> throw new AssertionError(fieldId);
		};
	}

	/** The Project Information dialog commits through the same field. */
	private static void setProjectField(Project project, com.microproject.field.Field field, Object value) {
		try {
			field.setValue(project, project, value, null);
		} catch (Exception error) {
			throw new AssertionError(error);
		}
		project.setDirty(true);
	}

	private static Project reload(ProjectFactory factory, Path file) throws Exception {
		var reader = new com.microproject.exchange.MpoFileImporter();
		reader.setProjectFactory(factory); reader.setFileName(file.toString()); reader.importFile();
		return reader.getProject();
	}

	private static void setCustomDate(com.microproject.model.task.Task task, String kind, long value) {
		switch (kind) {
			case "Date" -> task.setCustomDate(0, value);
			case "Start" -> task.setCustomStart(0, value);
			default -> task.setCustomFinish(0, value);
		}
	}

	private static long customDate(com.microproject.model.task.Task task, String kind) {
		return switch (kind) {
			case "Date" -> task.getCustomDate(0);
			case "Start" -> task.getCustomStart(0);
			default -> task.getCustomFinish(0);
		};
	}

	/** A real, undoable task-sheet edit of Date1, Start1 or Finish1; returns the stored value. */
	private static long editCustomDateInTaskSheet(Project project, com.microproject.model.task.Task task, String kind,
			long value) {
		var context = new com.microproject.field.FieldContext();
		context.setTaskSheetUpdate(true);
		var field = com.microproject.configuration.FieldDictionary.getInstance().getFieldFromId("Field.custom" + kind + "1");
		var model = project.getTaskModel();
		try {
			model.setFieldValue(field, model.search(task), project, new java.util.Date(value), context,
				com.microproject.node.model.NodeModel.NORMAL);
		} catch (Exception error) {
			throw new AssertionError(error);
		}
		return customDate(task, kind);
	}

	private static void save(Project project, Path destination) throws Exception {
		CountDownLatch saved = new CountDownLatch(1);
		SaveOptions options = new SaveOptions();
		options.setLocal(true);
		options.setFileName(destination.toString());
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		options.setPostSaving(value -> saved.countDown());
		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("save-close-fixture", false));
		Job job = session.getSaveProjectJob(Collections.singletonList(project), options);
		// Await both the EDT acknowledgment and the job that releases the owner reservation.
		CountDownLatch released = new CountDownLatch(1);
		job.addCompletionRunnable(released::countDown);
		job.execute();
		assertTrue(released.await(15, TimeUnit.SECONDS), "the fixture save did not finish");
		assertNull(job.getFailureException());
		assertTrue(saved.await(15, TimeUnit.SECONDS), "the fixture project was not saved");
	}

	private List<String> fileNames() throws Exception {
		try (var files = Files.list(folder)) {
			return files.map(file -> file.getFileName().toString()).sorted().toList();
		}
	}

	private static class AnsweringYes implements AlertPresenter {
		private final AtomicInteger prompts;
		private final List<Object> warnings;
		private final Runnable whileConfirming;

		AnsweringYes(AtomicInteger prompts) {
			this(prompts, new ArrayList<>());
		}

		AnsweringYes(AtomicInteger prompts, List<Object> warnings) {
			this(prompts, warnings, () -> { });
		}

		AnsweringYes(AtomicInteger prompts, List<Object> warnings, Runnable whileConfirming) {
			this.prompts = prompts;
			this.warnings = warnings;
			this.whileConfirming = whileConfirming;
		}

		@Override public void warn(Object message, Object parent) { warnings.add(message); }
		@Override public void error(Object message, Object parent) { }
		@Override public int confirmYesNo(Object message) { return Alert.YES_OPTION; }
		@Override public int confirm(Object message) {
			prompts.incrementAndGet();
			whileConfirming.run();
			return Alert.YES_OPTION;
		}
		@Override public boolean okCancel(Object message) { return true; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}
