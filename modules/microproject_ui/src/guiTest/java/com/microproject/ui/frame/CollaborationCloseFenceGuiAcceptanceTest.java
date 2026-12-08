/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.Toolkit;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.node.NodeFactory;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.TestAwait;
import com.microproject.ui.util.SwingAlertPresenter;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.UiServices;

class CollaborationCloseFenceGuiAcceptanceTest {
	private static final String ORIGINAL = "Original task";
	private static final String FIRST = "First edit during this session";
	private static final String LATE = "Accepted edit during the close wait";

	private final ProjectFactory previousFactory = ProjectFactory.getInstance();
	private final boolean previousClientSide = Environment.isClientSide();
	private Field factoryField;

	@BeforeEach
	void useIndependentPortfolio() throws Exception {
		factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		factoryField.set(null, ProjectFactory.createInstance());
		Environment.setClientSide(true);
	}

	@AfterEach
	void restorePortfolio() throws Exception {
		Alert.setPresenter(new SwingAlertPresenter());
		Environment.setClientSide(previousClientSide);
		factoryField.set(null, previousFactory);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void lateRealGridEditVetoesBothConfirmedSaveAndExplicitDiscard(boolean discard, @TempDir Path folder)
			throws Exception {
		ProjectFactory factory = ProjectFactory.getInstance();
		Project master = project("Master");
		Project child = project("Shared child");
		Path masterFile = folder.resolve("master.mpo");
		Path childFile = folder.resolve("child.mpo");
		write(child, childFile);
		link(factory, master, child);
		write(master, masterFile);
		byte[] original = Files.readAllBytes(masterFile);
		Project unrelated = project("Other open tab");
		factory.addProject(unrelated, false, false);
		long editableTask = firstTask(master).getUniqueId();
		CollaborationSession session = attachSession(child);
		try (GuiProjectWindow app = GuiProjectWindow.open(master)) {
			GraphicManager manager = app.manager();
			RecordingAlerts alerts = new RecordingAlerts(discard ? Alert.NO_OPTION : Alert.YES_OPTION);
			Alert.setPresenter(alerts);
			DocumentFrame masterFrame = onEdt(() -> manager.getFrameForProject(master));
			assertNotNull(masterFrame);
			SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(unrelated));
			DocumentFrame unrelatedFrame = onEdt(() -> manager.getFrameForProject(unrelated));
			assertNotNull(unrelatedFrame);
			assertTrue(session.tryAcquireTaskLock(firstTask(child)));
			Set<Long> oldLocks = Set.copyOf(session.getLocalLocks());
			assertFalse(oldLocks.isEmpty());

			try (var held = session.beginExternalProjectRefresh()) {
				SwingUtilities.invokeAndWait(() -> {
					manager.activateDocumentWindow(masterFrame);
					editThroughVisibleGrid(masterFrame, master.findByUniqueId(editableTask), FIRST);
					assertTrue(master.needsSaving());
					manager.closeProject(master);
				});
				TestAwait.awaitTrue(() -> holdsCloseAtCollaboration(child, session), Duration.ofSeconds(12),
					"actual close operation to reach the held collaboration barrier");
				SwingUtilities.invokeAndWait(() -> {
					assertSame(masterFrame, manager.getFrameForProject(master));
					assertEquals(discard, master.needsSaving(),
						"Save has confirmed the first edit; Discard consent has not saved it");
					editThroughVisibleGrid(masterFrame, master.findByUniqueId(editableTask), LATE);
					assertTrue(master.needsSaving(), "a late authorized task edit must remain dirty");
				});
			}

			awaitIdle(manager, master);
			assertSame(master, factory.findFromId(master.getUniqueId()));
			assertSame(masterFrame, onEdt(() -> manager.getFrameForProject(master)));
			assertSame(child, factory.findFromId(child.getUniqueId()));
			assertSame(session, child.getCollaborationSession(), "must retain the original session after a veto");
			assertEquals(oldLocks, session.getLocalLocks());
			assertSame(unrelatedFrame, onEdt(() -> manager.getFrameForProject(unrelated)));
			assertEquals(LATE, master.findByUniqueId(editableTask).getName());
			assertEquals(Messages.getString("Message.closeDocumentChangedWhileWaiting"), alerts.warning.get());
			assertNull(alerts.error.get());
			if (discard) assertArrayEquals(original, Files.readAllBytes(masterFile), "Discard must not write before consent succeeds");
			else assertEquals(FIRST, read(masterFile).findByUniqueId(editableTask).getName());

			alerts.choice = Alert.YES_OPTION;
			SwingUtilities.invokeAndWait(() -> manager.closeProject(master));
			awaitIdle(manager, master);
			assertNull(onEdt(() -> manager.getFrameForProject(master)));
			assertNull(factory.findFromId(child.getUniqueId()));
			assertTrue(session.getLocalLocks().isEmpty());
			assertSame(unrelatedFrame, onEdt(() -> manager.getFrameForProject(unrelated)));

			SwingUtilities.invokeAndWait(() -> manager.openLocalProjectsSequentially(new String[] {masterFile.toString()}));
			TestAwait.awaitTrue(() -> onEdt(() -> {
				DocumentFrame reopened = manager.findFrameForProjectFile(masterFile.toString());
				return reopened != null && reopened.getProject() != master
					&& LATE.equals(reopened.getProject().findByUniqueId(editableTask).getName());
			}), Duration.ofSeconds(12), "real desktop reopen to read back the late edit after explicit Save");
		} finally {
			session.stop();
		}
	}

	@Test
	void busyTimeoutLeavesTheOriginalSessionAndLockUsableForRetry(@TempDir Path folder) throws Exception {
		ProjectFactory factory = ProjectFactory.getInstance();
		Project project = project("Open on timeout");
		Project independent = project("Independent close request");
		factory.addProject(project, false, false);
		factory.addProject(independent, false, false);
		write(project, folder.resolve("busy.mpo"));
		write(independent, folder.resolve("independent.mpo"));
		CollaborationSession session = attachSession(project);
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			GraphicManager manager = app.manager();
			RecordingAlerts alerts = new RecordingAlerts(Alert.YES_OPTION);
			Alert.setPresenter(alerts);
			DocumentFrame frame = onEdt(() -> manager.getFrameForProject(project));
			SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(independent));
			assertNotNull(onEdt(() -> manager.getFrameForProject(independent)));
			assertTrue(session.tryAcquireTaskLock(firstTask(project)));
			Set<Long> heldBefore = Set.copyOf(session.getLocalLocks());
			try (var held = session.beginExternalProjectRefresh()) {
				var callbackSawReleasedAdmission = new CompletableFuture<Boolean>();
				SwingUtilities.invokeAndWait(() -> {
					manager.closeProject(project);
					factory.runAfterProjectClosed(project.getUniqueId(), () ->
						callbackSawReleasedAdmission.complete(canReserveCloseAdmission(session)));
				});
				TestAwait.awaitTrue(() -> holdsCloseAtCollaboration(project, session), Duration.ofSeconds(8),
					"the first close to own the collaboration wait");
				SwingUtilities.invokeAndWait(() -> manager.closeProject(independent));
				awaitIdle(manager, project);
				assertNull(onEdt(() -> manager.getFrameForProject(independent)));
				assertFalse(factory.isProjectClosing(independent.getUniqueId()), "independent Close must not leak its queue reservation");
				assertSame(frame, onEdt(() -> manager.getFrameForProject(project)));
				assertSame(session, project.getCollaborationSession());
				assertEquals(heldBefore, session.getLocalLocks());
				assertEquals(Messages.getString("Message.closeCollaborationBusy"), alerts.warning.get());
				assertTrue(callbackSawReleasedAdmission.get(5, TimeUnit.SECONDS),
					"reentry callbacks must see restored admission immediately, even before the old operation returns");
			}
			assertTrue(session.tryAcquireTaskLock(firstTask(project)), "reversible timeout must re-open admission");
			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			awaitIdle(manager, project);
			assertNull(onEdt(() -> manager.getFrameForProject(project)));
			assertTrue(session.getLocalLocks().isEmpty());
		} finally {
			session.stop();
		}
	}

	@Test
	void unfinishedCellEditorRemainsUsableWhenCloseWaitEnds(@TempDir Path folder) throws Exception {
		ProjectFactory factory = ProjectFactory.getInstance();
		Project master = project("Editable linked master");
		Project child = project("Busy linked child");
		write(child, folder.resolve("busy-child.mpo"));
		link(factory, master, child);
		Path file = folder.resolve("editable-master.mpo");
		write(master, file);
		byte[] original = Files.readAllBytes(file);
		CollaborationSession session = attachSession(child);
		try (GuiProjectWindow app = GuiProjectWindow.open(master)) {
			GraphicManager manager = app.manager();
			RecordingAlerts alerts = new RecordingAlerts(Alert.YES_OPTION);
			Alert.setPresenter(alerts);
			DocumentFrame frame = onEdt(() -> manager.getFrameForProject(master));
			Task edited = firstTask(master);
			var sheet = onEdt(frame::getTopSpreadSheet);
			try (var operation = session.beginExternalProjectRefresh()) {
				SwingUtilities.invokeAndWait(() -> manager.closeProject(master));
				TestAwait.awaitTrue(() -> holdsCloseAtCollaboration(child, session), Duration.ofSeconds(12),
					"the close to wait for a real linked-child operation");
				SwingUtilities.invokeAndWait(() -> {
					int row = sheet.taskNodeToViewRow(master.getTaskModel().search(edited));
					assertTrue(sheet.editCellAt(row, viewNameColumn(sheet)));
					var nameCell = assertInstanceOf(NameCellComponent.class, sheet.getEditorComponent());
					JTextComponent editor = assertInstanceOf(JTextComponent.class, nameCell.getTextComponent());
					editor.setText(LATE);
					assertEquals(ORIGINAL, edited.getName(), "typing has not yet committed the cell");
					assertFalse(master.needsSaving());
				});
			}
			awaitIdle(manager, master);
			assertSame(frame, onEdt(() -> manager.getFrameForProject(master)));
			assertSame(session, child.getCollaborationSession());
			assertArrayEquals(original, Files.readAllBytes(file));
			SwingUtilities.invokeAndWait(() -> {
				assertTrue(sheet.isEditing(), "close must not discard uncommitted field input");
				assertEquals(LATE, ((NameCellComponent) sheet.getEditorComponent()).getText());
				assertTrue(sheet.getCellEditor().stopCellEditing());
				assertEquals(LATE, edited.getName());
				manager.closeProject(master);
			});
			awaitIdle(manager, master);
			assertNull(onEdt(() -> manager.getFrameForProject(master)));
			assertEquals(LATE, read(file).findByUniqueId(edited.getUniqueId()).getName());
		} finally {
			session.stop();
		}
	}

	@Test
	void sameBranchSaveAsDoesNotQueueAnOutputForAnAcceptedClose(@TempDir Path folder) throws Exception {
		ProjectFactory factory = ProjectFactory.getInstance();
		Project master = project("Master saved and closing");
		Project child = project("Busy linked child");
		write(child, folder.resolve("shared-child.mpo"));
		link(factory, master, child);
		Path file = folder.resolve("original.mpo");
		write(master, file);
		Path other = folder.resolve("competing-save-as.mpo");
		CollaborationSession session = attachSession(child);
		var previousChooser = UiServices.getFileChooserProvider();
		var chooserVisits = new AtomicInteger();
		try (GuiProjectWindow app = GuiProjectWindow.open(master)) {
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String suggested, Object parent) {
					chooserVisits.incrementAndGet();
					return other.toString();
				}
			});
			GraphicManager manager = app.manager();
			var alerts = new RecordingAlerts(Alert.YES_OPTION);
			Alert.setPresenter(alerts);
			DocumentFrame frame = onEdt(() -> manager.getFrameForProject(master));
			boolean submitted;
			try (var operation = session.beginExternalProjectRefresh()) {
				SwingUtilities.invokeAndWait(() -> {
					editThroughVisibleGrid(frame, firstTask(master), FIRST);
					manager.closeProject(master);
				});
				TestAwait.awaitTrue(() -> holdsCloseAtCollaboration(child, session), Duration.ofSeconds(12),
					"the actual close to wait after Save confirmation");
				assertFalse(onEdt(master::needsSaving));
				submitted = onEdt(() -> manager.saveLocalProject(true));
			}
			awaitIdle(manager, master);
			System.out.println("CLOSE_SAVE_AS_PROBE submitted=" + submitted + " written=" + Files.exists(other)
				+ " stillOpen=" + (onEdt(() -> manager.getFrameForProject(master)) != null));
			assertFalse(submitted);
			assertEquals(0, chooserVisits.get(), "do not ask for a destination that cannot be used");
			assertFalse(Files.exists(other), "no separate writer may recreate a just-accepted document");
			assertEquals(Messages.getString("Message.saveBlockedByClose"), alerts.warning.get());
			assertNull(onEdt(() -> manager.getFrameForProject(master)));
			assertEquals(FIRST, read(file).getTaskOutlineIterator().next().getName());
		} finally {
			UiServices.setFileChooserProvider(previousChooser);
			session.stop();
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void saveAsReentryCannotWriteAnotherDocumentAfterTheChooserOwnerCloses(boolean masterCommand, @TempDir Path folder)
			throws Exception {
		ProjectFactory factory = ProjectFactory.getInstance();
		Project first = project("Original chooser owner");
		first.setMaster(true);
		Project second = project("Different open document");
		factory.addProject(first, false, false);
		factory.addProject(second, false, false);
		write(first, folder.resolve("first.mpo"));
		Path secondFile = folder.resolve("second.mpo");
		write(second, secondFile);
		Path chosen = folder.resolve("selected-for-first.mpo");
		var chooserFailure = new AtomicReference<Throwable>();
		try (GuiProjectWindow app = GuiProjectWindow.open(first)) {
			GraphicManager manager = app.manager();
			Alert.setPresenter(new RecordingAlerts(Alert.YES_OPTION));
			DocumentFrame firstFrame = onEdt(() -> manager.getFrameForProject(first));
			DocumentFrame secondFrame = onEdt(() -> manager.addProjectFrame(second));
			SwingUtilities.invokeAndWait(() -> {
				manager.activateDocumentWindow(secondFrame);
				editThroughVisibleGrid(secondFrame, firstTask(second), "Only the second document contains this");
				manager.activateDocumentWindow(firstFrame);
			});
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String suggested, Object parent) {
					// The secondary event loop is what a real application-modal file
					// chooser uses. Let the user's other close route finish before returning.
					var loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
					SwingUtilities.invokeLater(() -> manager.closeProject(first));
					Thread.ofPlatform().daemon(true).start(() -> {
						try {
							TestAwait.awaitTrue(() -> onEdt(() -> manager.getFrameForProject(first) == null
								&& manager.getCurrentFrame() == secondFrame && !factory.isProjectClosing(first.getUniqueId())),
								Duration.ofSeconds(12), "the chooser owner to close and leave the other frame active");
						} catch (Throwable failure) {
							chooserFailure.set(failure);
						} finally {
							SwingUtilities.invokeLater(loop::exit);
						}
					});
					assertTrue(loop.enter());
					return chosen.toString();
				}
			});
			boolean submitted = onEdt(() -> masterCommand ? manager.saveMasterAsMpo() : manager.saveLocalProject(true));
			assertNull(chooserFailure.get());
			awaitIdle(manager, first);
			System.out.println("CHOOSER_OWNER_PROBE master=" + masterCommand + " submitted=" + submitted
				+ " output=" + Files.exists(chosen) + " otherRetargeted=" + !secondFile.toString().equals(second.getFileName()));
			assertFalse(submitted);
			assertFalse(Files.exists(chosen), "a path chosen for one document cannot save the other");
			assertEquals(secondFile.toString(), second.getFileName());
			assertTrue(second.needsSaving());
			assertSame(secondFrame, onEdt(manager::getCurrentFrame));
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void stableChooserOwnerSupportsBothCancelAndNormalSaveAs(boolean masterCommand, @TempDir Path folder)
			throws Exception {
		ProjectFactory factory = ProjectFactory.getInstance();
		Project owner = project("Stable chooser owner");
		owner.setMaster(true);
		factory.addProject(owner, false, false);
		Path source = folder.resolve("original.mpo");
		Path chosen = folder.resolve("new.mpo");
		write(owner, source);
		byte[] original = Files.readAllBytes(source);
		var chosenPath = new AtomicReference<String>();
		var chooserVisits = new AtomicInteger();
		try (GuiProjectWindow app = GuiProjectWindow.open(owner)) {
			GraphicManager manager = app.manager();
			var alerts = new RecordingAlerts(Alert.YES_OPTION);
			Alert.setPresenter(alerts);
			DocumentFrame frame = onEdt(() -> manager.getFrameForProject(owner));
			SwingUtilities.invokeAndWait(() -> editThroughVisibleGrid(frame, firstTask(owner), FIRST));
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String suggested, Object parent) {
					assertTrue(save);
					chooserVisits.incrementAndGet();
					return chosenPath.get();
				}
			});
			assertFalse(onEdt(() -> masterCommand ? manager.saveMasterAsMpo() : manager.saveLocalProject(true)));
			awaitIdle(manager, owner);
			assertFalse(Files.exists(chosen));
			assertArrayEquals(original, Files.readAllBytes(source));
			assertEquals(source.toString(), owner.getFileName());
			assertTrue(owner.needsSaving());

			chosenPath.set(chosen.toString());
			assertTrue(onEdt(() -> masterCommand ? manager.saveMasterAsMpo() : manager.saveLocalProject(true)));
			awaitIdle(manager, owner);
			assertEquals(2, chooserVisits.get());
			assertSame(frame, onEdt(manager::getCurrentFrame));
			assertEquals(chosen.toString(), owner.getFileName());
			assertFalse(owner.needsSaving());
			assertArrayEquals(original, Files.readAllBytes(source));
			assertEquals(FIRST, firstTask(read(chosen)).getName());
			assertNull(alerts.warning.get());
			assertNull(alerts.error.get());
		}
	}

	private static boolean canReserveCloseAdmission(CollaborationSession session) {
		try {
			var method = CollaborationSession.class.getMethod("beginClosePreparation");
			try (var admission = (AutoCloseable) method.invoke(session)) {
				return admission != null;
			}
		} catch (NoSuchMethodException beforeFix) {
			return false;
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
	}

	private static boolean holdsCloseAtCollaboration(Project project, CollaborationSession session) {
		// The old implementation is also observable at the same deterministic
		// barrier: it already detached the session while the real operation is held.
		if (project.getCollaborationSession() == null) return true;
		try {
			Field ticket = CollaborationSession.class.getDeclaredField("closePreparation");
			ticket.setAccessible(true);
			return ticket.get(session) instanceof AtomicReference<?> reference && reference.get() != null;
		} catch (NoSuchFieldException beforeFix) {
			return false;
		} catch (ReflectiveOperationException failure) {
			throw new AssertionError(failure);
		}
	}

	private static void awaitIdle(GraphicManager manager, Project project) throws InterruptedException {
		TestAwait.awaitTrue(() -> onEdt(() -> !manager.getJobQueue().hasExecutingJobs()
			&& !ProjectFactory.getInstance().isProjectClosing(project.getUniqueId())),
			Duration.ofSeconds(14), "close and its EDT callbacks to settle");
		onEdt(() -> Boolean.TRUE);
	}

	private static void editThroughVisibleGrid(DocumentFrame frame, Task task, String name) {
		var sheet = frame.getTopSpreadSheet();
		int row = sheet.taskNodeToViewRow(task.getOwningProject().getTaskModel().search(task));
		int column = viewNameColumn(sheet);
		assertTrue(row >= 0 && sheet.isCellEditable(row, column), "the task must be editable on the actual grid");
		sheet.setValueAt(name, row, column);
		assertEquals(name, task.getName());
	}

	private static int viewNameColumn(com.microproject.ui.view.spreadsheet.SpreadSheet sheet) {
		var model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < model.getColumnCount(); column++) {
			var field = model.getFieldInColumn(column);
			if (field != null && "Field.name".equals(field.getId())) {
				int viewColumn = sheet.convertColumnIndexToView(column);
				assertTrue(viewColumn >= 0, "task name field is hidden");
				return viewColumn;
			}
		}
		return fail("missing visible task name field");
	}

	private static Task firstTask(Project project) {
		return project.getTaskOutlineIterator().next();
	}

	private static Project project(String name) {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool(name, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setLocal(true);
		project.setName(name);
		project.initialize(false, false);
		Task task = project.createScriptedTask();
		task.setName(ORIGINAL);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return project;
	}

	private static void link(ProjectFactory factory, Project master, Project child) {
		master.setMaster(true);
		var subproject = new DefaultSubProj(master, child.getUniqueId());
		var reference = NodeFactory.getInstance().createNode(subproject);
		master.addToDefaultOutline(null, reference);
		factory.addProject(master, false, false);
		factory.addProject(child, false, false);
		factory.getPortfolio().addSubproject(child, master, master);
		master.getSubprojectHandler().addSubproject(child, reference, true, false);
	}

	private static void write(Project project, Path path) throws Exception {
		project.setFileName(path.toString());
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		project.markSaved();
	}

	private static Project read(Path path) throws Exception {
		var reader = new MpoFileImporter();
		reader.setFileName(path.toString());
		reader.importFile();
		return reader.getProject();
	}

	private static CollaborationSession attachSession(Project project) {
		var session = CollaborationSession.create(project, project.getFileName(), "close-fence-test");
		assertNotNull(session);
		project.setCollaborationSession(session);
		session.start();
		return session;
	}

	private static final class RecordingAlerts implements AlertPresenter {
		private final AtomicReference<Object> warning = new AtomicReference<>();
		private final AtomicReference<Object> error = new AtomicReference<>();
		private volatile int choice;
		private RecordingAlerts(int choice) { this.choice = choice; }
		@Override public int confirm(Object message) { return choice; }
		@Override public int confirmYesNo(Object message) { return choice; }
		@Override public boolean okCancel(Object message) { return true; }
		@Override public void warn(Object message, Object parent) { warning.set(message); }
		@Override public void error(Object message, Object parent) { error.set(message); }
		@Override public void warnWithOnceOption(Object message, String key, Object parent) { warn(message, parent); }
		@Override public String renameProject(String name, Set<String> names, boolean saveAs) { return name; }
	}
}
