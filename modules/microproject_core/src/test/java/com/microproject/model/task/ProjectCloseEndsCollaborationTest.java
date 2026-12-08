/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.EventQueue;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.collaboration.CollaborationMetadataStore;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.job.JobRunnable;
import com.microproject.model.resource.ResourcePool;
import com.microproject.session.SessionFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;

/** Issue #967: every route that closes a project ends its collaboration session once the close is certain. */
class ProjectCloseEndsCollaborationTest {
	private final boolean originalClientSide = Environment.isClientSide();
	private final boolean originalBatchMode = Environment.isBatchMode();
	private final JobQueue originalQueue = SessionFactory.getInstance().getJobQueue();

	@TempDir
	Path folder;

	@BeforeEach
	void useTestQueue() {
		SessionFactory.getInstance().setJobQueue(new JobQueue("close-test", false));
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
	void quittingWithAnEmptyPortfolioWaitsForAnAlreadyDetachedFirstWorkspace() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		var publication = new CompletableFuture<Void>();
		var exited = new CountDownLatch(1);
		var closeStatus = new boolean[1];
		var pendingField = LocalProjectClose.class.getDeclaredField("FIRST_NATIVE_WORKSPACES");
		pendingField.setAccessible(true);
		@SuppressWarnings("unchecked")
		var pending = (Map<String, CompletableFuture<Void>>) pendingField.get(null);
		String key = folder.resolve("already-detached.mpo").toString();
		pending.put(key, publication);
		try {
			Job job = factory.getPortfolio().getRemoveAllProjectsJob(new JobRunnable("test exit") {
				@Override public Object run() {
					exited.countDown();
					return null;
				}
			}, true, closeStatus);
			SessionFactory.getInstance().getLocalSession().schedule(job);
			assertFalse(exited.await(250, TimeUnit.MILLISECONDS),
				"Quit must not exit while an accepted first native workspace is still pending");
			publication.complete(null);
			assertTrue(exited.await(5, TimeUnit.SECONDS), "Quit did not resume after workspace completion");
			assertTrue(closeStatus[0]);
		} finally {
			publication.complete(null);
			pending.remove(key, publication);
		}
	}

	@Test
	void quittingFromTheWindowLeavesOnlyTheProjectFile() throws Exception {
		assertQuitRemovesCollaborationFiles(true);
	}

	@Test
	void quittingFromTheDesktopLeavesOnlyTheProjectFile() throws Exception {
		assertQuitRemovesCollaborationFiles(false);
	}

	private void assertQuitRemovesCollaborationFiles(boolean calledFromSwing) throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Project project = openProject(factory);
		CollaborationSession session = startSession(project);
		assertEquals(List.of("plan.microproject-sync.json", "plan.microproject-sync.lock", "plan.mpo"), fileNames());

		assertEquals(List.of("plan.mpo"), quit(factory, calledFromSwing), "collaboration files must be gone before the process exits");
		assertNull(project.getCollaborationSession());
		session.stop(); // a second stop has nothing left to do
		assertEquals(List.of("plan.mpo"), fileNames());
	}

	private List<String> quit(ProjectFactory factory, boolean calledFromSwing) throws Exception {
		CountDownLatch exited = new CountDownLatch(1);
		AtomicReference<List<String>> filesAtExit = new AtomicReference<>();
		JobRunnable exit = new JobRunnable("exit") {
			@Override public Object run() throws Exception {
				filesAtExit.set(fileNames());
				exited.countDown();
				return null;
			}
		};
		Job job = factory.getPortfolio().getRemoveAllProjectsJob(exit, calledFromSwing, null);
		SessionFactory.getInstance().getLocalSession().schedule(job);

		assertTrue(exited.await(30, TimeUnit.SECONDS), "the quit job did not reach the exit step");
		return filesAtExit.get();
	}

	@Test
	void aLockBusyForLongerThanTheWindowThreadMayWaitIsStillWaitedFor() throws Exception {
		useWindowThread();
		ProjectFactory factory = ProjectFactory.createInstance();
		Project project = openProject(factory);
		startSession(project);
		CountDownLatch release = new CountDownLatch(1);
		Thread holder = holdCollaborationLock(project, release);
		Thread releaser = new Thread(() -> {
			try {
				// Fixed sleep kept: the lock must stay held for a real time span before it is released.
				Thread.sleep(1000L);
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
			}
			release.countDown();
		});
		releaser.start();

		try {
			assertEquals(List.of("plan.mpo"), quit(factory, true), "a poll or another copy holding the lock must only delay the removal");
		} finally {
			release.countDown();
			releaser.join();
			holder.join();
		}
	}

	@Test
	void aLockThatIsNeverReleasedCannotStopTheApplicationFromExiting() throws Exception {
		useWindowThread();
		ProjectFactory factory = ProjectFactory.createInstance();
		Project project = openProject(factory);
		startSession(project);
		CountDownLatch release = new CountDownLatch(1);
		Thread holder = holdCollaborationLock(project, release);

		try {
			assertEquals(List.of("plan.microproject-sync.json", "plan.microproject-sync.lock", "plan.mpo"), quit(factory, true));
			assertNull(project.getCollaborationSession());
		} finally {
			release.countDown();
			holder.join();
		}
	}

	@Test
	void quittingWithSeveralProjectsOpenLeavesOnlyTheProjectFiles() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Project first = openProject(factory, "first.mpo");
		Project second = openProject(factory, "second.mpo");
		startSession(first);
		startSession(second);

		assertEquals(List.of("first.mpo", "second.mpo"), quit(factory, false));
		assertNull(first.getCollaborationSession());
		assertNull(second.getCollaborationSession());
	}

	private static void useWindowThread() {
		UiDispatch.setDispatcher(new UiDispatcher() {
			@Override public void invokeLater(Runnable task) { EventQueue.invokeLater(task); }
			@Override public boolean isDispatchThread() { return EventQueue.isDispatchThread(); }
		});
	}

	/** Stands in for a poll or another running copy; returns once the lock is held. */
	private static Thread holdCollaborationLock(Project project, CountDownLatch release) throws Exception {
		CountDownLatch held = new CountDownLatch(1);
		CollaborationMetadataStore store = new CollaborationMetadataStore(new File(project.getFileName()));
		Thread holder = new Thread(() -> store.withLockedMetadata(metadata -> {
			held.countDown();
			try {
				release.await();
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
			}
			return null;
		}));
		holder.start();
		assertTrue(held.await(10, TimeUnit.SECONDS), "the lock was not taken");
		return holder;
	}

	@Test
	void cancellingTheSavePromptKeepsTheSessionWorking() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		Project project = openProject(factory);
		project.createScriptedTask().setManuallyScheduled(true);
		project.setGroupDirty(true);
		assertTrue(project.needsSaving(), "fixture must prompt before closing");
		CollaborationSession session = startSession(project);
		List<Integer> prompts = new ArrayList<>();
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new CancellingPresenter(prompts));
		boolean[] closeStatus = {true};

		try {
			factory.getPortfolio().getRemoveAllProjectsJob(new JobRunnable("exit") {
				@Override public Object run() {
					throw new AssertionError("a cancelled close must not exit");
				}
			}, true, closeStatus);

			assertEquals(1, prompts.size(), "the user must have been asked");
			assertFalse(closeStatus[0]);
			assertSame(session, project.getCollaborationSession(), "the open document must keep collaborating");
			assertEquals(List.of("plan.microproject-sync.json", "plan.microproject-sync.lock", "plan.mpo"), fileNames());
		} finally {
			session.stop();
		}
	}

	@Test
	void aSessionThatNeverStartedStillRemovesWhatItCreated() throws Exception {
		Path projectFile = Files.writeString(folder.resolve("plan.mpo"), "saved project data");
		Project project = newProject(projectFile);
		CollaborationSession session = CollaborationSession.create(project, projectFile.toString(), "alice");
		session.loadWorkspace();
		assertTrue(Files.exists(CollaborationMetadataStore.buildSidecarFile(new File(projectFile.toString())).toPath()),
			"loading the workspace is what creates the sidecar");

		session.stop();

		assertEquals(List.of("plan.mpo"), fileNames());
	}

	private Project openProject(ProjectFactory factory) throws Exception {
		return openProject(factory, "plan.mpo");
	}

	private Project openProject(ProjectFactory factory, String fileName) throws Exception {
		Path projectFile = Files.writeString(folder.resolve(fileName), "saved project data");
		Project project = newProject(projectFile);
		factory.addProject(project, false, false);
		return project;
	}

	private static Project newProject(Path projectFile) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("close test", undo), undo);
		project.setLocal(true);
		project.setFileName(projectFile.toString());
		return project;
	}

	private static CollaborationSession startSession(Project project) {
		CollaborationSession session = CollaborationSession.create(project, project.getFileName(), "alice");
		project.setCollaborationSession(session);
		session.start();
		return session;
	}

	private List<String> fileNames() throws Exception {
		try (var files = Files.list(folder)) {
			return files.map(file -> file.getFileName().toString()).sorted().toList();
		}
	}

	private static final class CancellingPresenter implements AlertPresenter {
		private final List<Integer> prompts;

		CancellingPresenter(List<Integer> prompts) {
			this.prompts = prompts;
		}

		@Override public void warn(Object message, Object parent) { }
		@Override public void error(Object message, Object parent) { }
		@Override public int confirmYesNo(Object message) { return Alert.NO_OPTION; }
		@Override public int confirm(Object message) {
			prompts.add(Alert.CANCEL_OPTION);
			return Alert.CANCEL_OPTION;
		}
		@Override public boolean okCancel(Object message) { return false; }
		@Override public String renameProject(String name, Set<String> projectNames, boolean saveAs) { return name; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}
