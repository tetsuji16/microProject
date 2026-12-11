/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.application.AutoRecoveryStore;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.port.SessionImporter;
import com.microproject.port.SessionImporterRegistry;
import com.microproject.session.LocalSession;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.TestAwait;
import com.microproject.ui.util.SwingAlertPresenter;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.Environment;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.util.UiServices;

class SaveAsFileBindingGuiAcceptanceTest {
	@Test
	void staleSaveAsKeepsRecoveryAndBothUsersLocksUntilAConfirmedSave(@TempDir Path folder) throws Exception {
		var factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		var previousFactory = ProjectFactory.getInstance();
		var factory = ProjectFactory.createInstance();
		factoryField.set(null, factory);
		boolean wasClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		try {
			Path original = folder.resolve("original.mpo");
			Path alternate = folder.resolve("older-copy.mpo");
			Path export = folder.resolve("data-only.xlsx");
			Project live = createProject();
			writeMpo(live, original);
			live.setFileName(original.toString());
			var originalIdentity = OpenProjectFileIdentity.capture(original.toString());
			assertNotNull(originalIdentity);
			live.setOpenedFileIdentity(originalIdentity);
			live.markSaved();
			factory.addProject(live, false, false);
			byte[] originalBytes = Files.readAllBytes(original);

			try (GuiProjectWindow app = GuiProjectWindow.open(live)) {
				Alert.setPresenter(new SwingAlertPresenter());
				GraphicManager manager = app.manager();
				var initialize = GraphicManager.class.getDeclaredMethod("initializeCollaboration", Project.class);
				initialize.setAccessible(true);
				SwingUtilities.invokeAndWait(() -> {
					try { initialize.invoke(manager, live); }
					catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
				});
				CollaborationSession originalSession = live.getCollaborationSession();
				assertNotNull(originalSession);
				Project peerModel = readMpo(original);
				CollaborationSession peer = new CollaborationSession(peerModel, original.toString(), "distinct-test-user");
				peerModel.setOpenedFileIdentity(originalIdentity);
				peer.start();
				var localTask = live.getTaskOutlineIterator().next();
				var peerTasks = peerModel.getTaskOutlineIterator();
				var peerTask = peerTasks.next();
				var externalTask = peerTasks.next();
				try {
					assertTrue(originalSession.tryAcquireTaskLock(localTask));
					assertTrue(peer.tryAcquireTaskLock(externalTask));
					assertFalse(peer.tryAcquireTaskLock(peerTask), "a separate session observes the editor's real lease");

					var recoveryField = GraphicManager.class.getDeclaredField("autoRecoveryManager");
					recoveryField.setAccessible(true);
					AutoRecoveryManager recovery = (AutoRecoveryManager) recoveryField.get(manager);
					AutoRecoveryStore store = AutoRecoveryStore.forCurrentUser();
					Path snapshot = store.newSnapshotPath(live.getUniqueId(), true);
					Files.copy(original, snapshot);
					var published = new CountDownLatch(1);
					recovery.recordSnapshotAsync(recovery.captureClaim(live), live.getName(), original.toString(), snapshot, published::countDown);
					assertTrue(published.await(5, TimeUnit.SECONDS), "publish an actual owned recovery generation");
					assertTrue(store.listRecoverable().stream().anyMatch(entry -> snapshot.equals(entry.snapshot())));

					var selected = new AtomicReference<>(alternate);
					UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
						@Override public String chooseFileName(boolean save, String hint, Object parent) {
							return save ? selected.get().toString() : null;
						}
					});
					var confirmed = new AtomicReference<Boolean>();
					SwingUtilities.invokeAndWait(() -> rename(live, "Edited before Save As"));
					try (AutoCloseable writer = replaceMpoWriter(() -> new MpoFileImporter() {
						@Override public void exportFile() throws Exception {
							super.exportFile();
							if (getProject() == live)
								SwingUtilities.invokeAndWait(() -> rename(live, "Latest unsaved task"));
						}
						@Override public boolean confirmSavedState() {
							boolean result = super.confirmSavedState();
							if (getProject() == live) confirmed.set(result);
							return result;
						}
					})) {
						assertTrue(onEdt(() -> manager.saveLocalProject(true)));
						acknowledgeUnconfirmedSaveWarning();
						awaitDone(manager, alternate);
					}
					assertEquals(Boolean.FALSE, confirmed.get());
					assertSame(originalSession, live.getCollaborationSession(), "stale Save As cannot stop or rebind collaboration");
					assertTrue(originalSession.getLocalLocks().contains(localTask.getUniqueId()));
					assertFalse(peer.tryAcquireTaskLock(peerTask), "editor lease must still be active in the shared sidecar");
					assertTrue(peer.getLocalLocks().contains(externalTask.getUniqueId()), "the peer lease remains untouched");
					assertTrue(Files.isRegularFile(snapshot), "stale Save As cannot discard the recovery snapshot");
					assertTrue(store.listRecoverable().stream().anyMatch(entry -> snapshot.equals(entry.snapshot())));
					assertTrue(live.needsSaving());
					assertEquals(original.toString(), live.getFileName());
					assertEquals(originalIdentity, live.getOpenedFileIdentity());
					assertArrayEquals(originalBytes, Files.readAllBytes(original));
					assertEquals("Edited before Save As", readMpo(alternate).getTaskOutlineIterator().next().getName());
					assertEquals("Latest unsaved task", localTask.getName());

					selected.set(export);
					assertTrue(onEdt(() -> manager.saveLocalProject(true)));
					awaitDone(manager, export);
					assertSame(originalSession, live.getCollaborationSession(), "data-only export never binds a file");
					assertEquals(originalIdentity, live.getOpenedFileIdentity());
					assertTrue(live.needsSaving() && Files.exists(snapshot));
					assertArrayEquals(originalBytes, Files.readAllBytes(original));

					selected.set(original);
					assertTrue(onEdt(() -> manager.saveLocalProject(true)));
					TestAwait.awaitTrue(() -> onEdt(() -> !live.needsSaving()), Duration.ofSeconds(15), "the same-path save confirms the current revision");
					awaitDone(manager, original);
					assertFalse(live.needsSaving());
					assertSame(originalSession, live.getCollaborationSession(), "confirmed same-path Save As keeps its session");
					assertEquals(originalIdentity, live.getOpenedFileIdentity());
					assertEquals("Latest unsaved task", readMpo(original).getTaskOutlineIterator().next().getName());
					TestAwait.awaitTrue(() -> !Files.exists(snapshot), Duration.ofSeconds(6), "confirmed save removes its recovery generation");
				} finally {
					var current = live.getCollaborationSession();
					if (current != null) current.stop();
					if (current != originalSession) originalSession.stop();
					peer.stop();
				}
			}
		} finally {
			Environment.setClientSide(wasClientSide);
			factoryField.set(null, previousFactory);
		}
	}

	private static void acknowledgeUnconfirmedSaveWarning() throws Exception {
		String warning = Messages.getString("Message.saveRevisionNotConfirmed");
		var notice = new AtomicReference<JDialog>();
		TestAwait.awaitTrue(() -> onEdt(() -> {
			for (Window candidate : Window.getWindows()) {
				if (candidate instanceof JDialog dialog && dialog.isShowing()
						&& containsWarning(dialog.getContentPane(), warning)) {
					notice.set(dialog);
					return true;
				}
			}
			return false;
		}), Duration.ofSeconds(10), "the native writer's existing unconfirmed-revision warning");
		SwingUtilities.invokeAndWait(() -> notice.get().getRootPane().getDefaultButton().doClick());
	}

	private static boolean containsWarning(Component component, String warning) {
		if (component instanceof JOptionPane pane && warning.equals(pane.getMessage())) return true;
		if (component instanceof Container container)
			for (Component child : container.getComponents())
				if (containsWarning(child, warning)) return true;
		return false;
	}

	private static void awaitDone(GraphicManager manager, Path file) throws Exception {
		TestAwait.awaitTrue(() -> Files.isRegularFile(file)
			&& onEdt(() -> !manager.getJobQueue().hasExecutingJobs()), Duration.ofSeconds(15),
			"the writer and document callbacks to finish for " + file.getFileName());
	}

	private static void rename(Project project, String name) {
		project.getTaskOutlineIterator().next().setName(name);
		project.setDirty(true);
	}

	private static Project createProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("Save As fixture", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Save As fixture");
		project.setLocal(true);
		project.initialize(false, false);
		for (String name : new String[] { "Local task", "Peer task" }) {
			var task = project.createScriptedTask();
			task.setName(name);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
		}
		return project;
	}

	private static void writeMpo(Project project, Path file) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
	}

	private static Project readMpo(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		return reader.getProject();
	}

	@SuppressWarnings("unchecked")
	private static AutoCloseable replaceMpoWriter(Supplier<? extends SessionImporter> replacement) throws Exception {
		var registry = LocalSession.class.getDeclaredField("IMPORTER_REGISTRY");
		registry.setAccessible(true);
		var factoriesField = SessionImporterRegistry.class.getDeclaredField("factories");
		factoriesField.setAccessible(true);
		var factories = (Map<String, Supplier<? extends SessionImporter>>) factoriesField.get(registry.get(null));
		var old = factories.put(LocalSession.MPO_PROJECT_IMPORTER, replacement);
		return () -> factories.put(LocalSession.MPO_PROJECT_IMPORTER, old);
	}
}
