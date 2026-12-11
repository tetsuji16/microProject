/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JPanel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.application.AutoRecoveryStore;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.SessionFactory;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.ui.testsupport.TestAwait;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

/** Exercises the Java desktop event recipient and launcher on every normal UI test runner.
 * This is not a test of Finder, Launch Services, registration or the packaged application. */
class DesktopOpenDeliveryTest {
	@Test
	void desktopBatchesAndLauncherOpenRealDocumentsInOrderAcrossStartup(@TempDir Path temp) throws Exception {
		Path earlyA = temp.resolve("01 early alpha.mpo");
		Path earlyB = temp.resolve("02 early beta.mpo");
		Path cli = temp.resolve("03 launcher.mpo");
		Path lateA = temp.resolve("04 warm alpha.mpo");
		Path lateB = temp.resolve("05 warm beta.mpo");
		Path missing = temp.resolve("preflight-missing.mpo");
		Path unsupported = Files.createFile(temp.resolve("ordinary-empty-project.xml"));
		List<Path> expected = List.of(earlyA, earlyB, cli, lateA, lateB);
		List<byte[]> originalBytes = new ArrayList<>();
		for (int i = 0; i < expected.size(); i++) {
			writeProject(expected.get(i), taskName(i));
			originalBytes.add(Files.readAllBytes(expected.get(i)));
		}

		// Constructing the first launcher installs the desktop alert presenter.
		// Borrow it only after that initialization, even when this test runs first.
		ApplicationStartupFactory launcher = new ApplicationStartupFactory(
			new String[] {"--fileNames", cli.toString(), earlyA.toString()});

		// Isolate the actual ProjectFactory portfolio and restore the globals the
		// normal test worker shares. No operating-system registration is touched.
		Field factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		Object oldFactory = factoryField.get(null);
		Field presenterField = Alert.class.getDeclaredField("presenter");
		presenterField.setAccessible(true);
		AlertPresenter oldPresenter = (AlertPresenter) presenterField.get(null);
		JobQueue oldJobs = SessionFactory.getInstance().getLocalSession().getJobQueue();
		boolean oldClient = Environment.isClientSide();
		boolean oldLook = Environment.isNewLook();
		boolean oldBatch = Environment.isBatchMode();
		AtomicReference<GraphicManager> managerRef = new AtomicReference<>();
		RecordingAlerts alerts = new RecordingAlerts();
		try {
			factoryField.set(null, ProjectFactory.createInstance());
			Alert.setPresenter(alerts);
			Environment.setClientSide(true);
			Environment.setNewLook(true);
			Environment.setBatchMode(false);
			HeadlessDocumentFixture.onEdt(() -> {
				JPanel host = new JPanel();
				var prefs = java.util.prefs.Preferences.userNodeForPackage(DesktopOpenDeliveryTest.class);
				GraphicManager manager = new GraphicManager(host, temp.resolve("workspace"),
					new AutoRecoveryStore(temp.resolve("recovery")), prefs);
				managerRef.set(manager);
				manager.setFrameManager(new DefaultFrameManager(host, new JPanel(), manager));
				SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			});
			GraphicManager manager = managerRef.get();
			// Like a desktop delivery, call the real Java adapter from outside the EDT.
			manager.openDesktopFiles(List.of(earlyA.toFile(), earlyB.toFile()));
			HeadlessDocumentFixture.onEdt(() -> {
				assertTrue(manager.hasDesktopOpenRequests());
				assertTrue(manager.getFrameManager().getDocumentFrames().isEmpty());
				manager.beginInitialization();
			});
			manager.openDesktopFiles(List.of(alias(earlyA)));
			HeadlessDocumentFixture.onEdt(() -> {
				launcher.doStartupAction(manager, launcher.projectUrls, false);
				assertTrue(manager.getFrameManager().getDocumentFrames().isEmpty(),
					"Neither source may start opening before the desktop is ready");
				manager.finishInitialization();
			});

			awaitOnEdt(() -> isOpened(manager, cli), "the three cold documents to load");
			AtomicReference<DocumentFrame> firstFrame = new AtomicReference<>();
			HeadlessDocumentFixture.onEdt(() -> {
				assertDocuments(manager, expected.subList(0, 3));
				firstFrame.set(manager.findFrameForProjectFile(earlyA.toString()));
			});

			// A previously open path, a preflight rejection, two consecutive
			// batches, a pending duplicate, then an ordinary asynchronous failure.
			manager.openDesktopFiles(List.of(alias(earlyA), missing.toFile(), lateA.toFile()));
			manager.openDesktopFiles(List.of(alias(lateA), unsupported.toFile(), lateB.toFile()));
			awaitOnEdt(() -> isOpened(manager, lateB), "the final warm document after both failures");
			HeadlessDocumentFixture.onEdt(() -> assertSame(
				manager.findFrameForProjectFile(lateB.toString()), manager.getCurrentFrame()));
			// Request only the first file after the queue is drained. A duplicate
			// must select the original frame rather than create a second one.
			manager.openDesktopFiles(List.of(alias(earlyA)));
			awaitOnEdt(() -> manager.getCurrentFrame() == firstFrame.get(), "existing document reactivation");
			HeadlessDocumentFixture.onEdt(() -> {
				assertDocuments(manager, expected);
				assertSame(firstFrame.get(), manager.findFrameForProjectFile(earlyA.toString()));
			});
			assertEquals(2, alerts.errors.size(), alerts.errors.toString());
			assertTrue(alerts.errors.get(0).contains(missing.getFileName().toString()), alerts.errors.toString());
			assertTrue(alerts.errors.get(1).contains(unsupported.getFileName().toString()), alerts.errors.toString());
			for (int i = 0; i < expected.size(); i++)
				assertArrayEquals(originalBytes.get(i), Files.readAllBytes(expected.get(i)),
					"Open must not rewrite " + expected.get(i).getFileName());
		} finally {
			try {
				GraphicManager manager = managerRef.get();
				if (manager != null) HeadlessDocumentFixture.onEdt(() -> {
					for (DocumentFrame frame : manager.getFrameManager().getDocumentFrames()) {
						var session = frame.getProject().getCollaborationSession();
						if (session != null) session.stop();
					}
					manager.cleanUp();
				});
			} finally {
				SessionFactory.getInstance().setJobQueue(oldJobs);
				Alert.setPresenter(oldPresenter);
				factoryField.set(null, oldFactory);
				Environment.setClientSide(oldClient);
				Environment.setNewLook(oldLook);
				Environment.setBatchMode(oldBatch);
			}
		}
	}

	private static String taskName(int index) {
		return "Synthetic task " + (index + 1);
	}

	private static void writeProject(Path path, String taskName) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(taskName, undo), undo);
		project.initialize(false, false);
		project.setName(taskName);
		project.createScriptedTask().setName(taskName);
		try (var output = Files.newOutputStream(path)) {
			assertTrue(new MpoFileImporter().saveProject(project, output), "save a real native fixture");
		}
	}

	private static File alias(Path path) {
		return path.getParent().resolve(".").resolve(path.getFileName()).toFile();
	}

	private static boolean isOpened(GraphicManager manager, Path path) {
		DocumentFrame frame = manager.findFrameForProjectFile(path.toString());
		return frame != null && frame.getProject().getCollaborationSession() != null
			&& !manager.getJobQueue().hasExecutingJobs();
	}

	private static void assertDocuments(GraphicManager manager, List<Path> expected) throws Exception {
		var opened = manager.getFrameManager().getDocumentFrames();
		assertEquals(expected.size(), opened.size(), "each distinct document gets exactly one frame");
		for (int i = 0; i < expected.size(); i++) {
			var project = opened.get(i).getProject();
			assertNotNull(project.getFileName());
			assertTrue(Files.isSameFile(expected.get(i), Path.of(project.getFileName())),
				"document " + i + " must be opened in delivery order");
			assertEquals(List.of(taskName(i)), project.getTaskList().stream().map(task -> task.getName()).toList());
		}
	}

	private static void awaitOnEdt(java.util.function.BooleanSupplier condition, String description)
			throws InterruptedException {
		TestAwait.awaitTrue(() -> {
			try {
				return com.microproject.ui.util.SwingUiDispatcher.callAndWait(condition::getAsBoolean);
			} catch (Exception exception) {
				throw new AssertionError(description, exception);
			}
		}, Duration.ofSeconds(30), description);
	}

	private static final class RecordingAlerts implements AlertPresenter {
		final List<String> errors = new CopyOnWriteArrayList<>();
		@Override public void error(Object message, Object parent) { errors.add(String.valueOf(message)); }
		@Override public void warn(Object message, Object parent) { }
		@Override public int confirmYesNo(Object message) { return Alert.NO_OPTION; }
		@Override public int confirm(Object message) { return Alert.CANCEL_OPTION; }
		@Override public boolean okCancel(Object message) { return false; }
		@Override public String renameProject(String name, Set<String> names, boolean saveAs) { return null; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}
