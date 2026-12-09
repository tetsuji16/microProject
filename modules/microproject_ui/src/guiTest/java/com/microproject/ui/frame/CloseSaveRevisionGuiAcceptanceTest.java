/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Window;
import java.awt.event.WindowEvent;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.application.ProjectDocumentWorkflow;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.field.FieldContext;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.TaskSheetScheduleWorkflow;
import com.microproject.node.NodeFactory;
import com.microproject.options.CalendarOption;
import com.microproject.port.SessionImporter;
import com.microproject.port.SessionImporterRegistry;
import com.microproject.session.LocalSession;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.TestAwait;
import com.microproject.ui.util.SwingAlertPresenter;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.UiServices;

/** The native writer commits a revision before the close workflow may discard the live model (#2189). */
class CloseSaveRevisionGuiAcceptanceTest {
	private static final String BEFORE = "Before native write";
	private static final String AFTER = "Edit after native write";
	private final ProjectFactory originalFactory = ProjectFactory.getInstance();
	private Field factoryField;

	@BeforeEach
	void isolatePortfolio() throws Exception {
		// Desktop Quit operates on the entire app portfolio. Keep the fixture's
		// registered windows separate from projects left by other GUI tests.
		factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		factoryField.set(null, ProjectFactory.createInstance());
	}

	@AfterEach
	void restorePortfolio() throws Exception {
		if (factoryField != null) factoryField.set(null, originalFactory);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void editAfterCommitKeepsTheWindowAndIsSavedOnRetry(boolean quit, @TempDir Path folder) throws Exception {
		Path file = folder.resolve("late.mpo");
		Project project = project("late");
		ProjectFactory factory = ProjectFactory.getInstance();
		factory.addProject(project, false, false);
		boolean clientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		var confirmed = new AtomicReference<Boolean>();
		var firstWrite = new AtomicBoolean(true);
		try (GuiProjectWindow app = GuiProjectWindow.open(project);
				AutoCloseable writer = replaceMpoWriter(() -> new MpoFileImporter() {
					@Override public void exportFile() throws Exception {
						super.exportFile();
						if (getProject() == project && firstWrite.getAndSet(false))
							SwingUiDispatcher.runAndWait(() -> editFirstTask(project, AFTER));
					}
					@Override public boolean confirmSavedState() {
						boolean result = super.confirmSavedState();
						if (getProject() == project) confirmed.set(result);
						return result;
					}
				})) {
			GraphicManager manager = app.manager();
			DocumentFrame original = onEdt(() -> manager.getFrameForProject(project));
			RecordingAlerts alerts = new RecordingAlerts();
			Alert.setPresenter(alerts);
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String suggestion, Object parent) {
					return save ? file.toString() : null;
				}
			});
			SwingUtilities.invokeAndWait(() -> editFirstTask(project, BEFORE));

			if (quit) {
				var outcome = CompletableFuture.supplyAsync(() -> {
					try { return manager.quitApplication(); }
					catch (Exception e) { throw new java.util.concurrent.CompletionException(e); }
				});
				assertFalse(outcome.get(12, TimeUnit.SECONDS), "unconfirmed save must refuse desktop quit promptly");
			} else {
				SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
				awaitIdle(manager, project);
			}
			assertEquals(Boolean.FALSE, confirmed.get(), "real MPO writer did not confirm the late revision");
			assertTrue(Files.isRegularFile(file), "the original revision has already been written");
			assertEquals(BEFORE, firstTaskName(readMpo(file)), "the archive currently holds just the first revision");
			assertSame(original, onEdt(() -> manager.getFrameForProject(project)), "the dirty document must remain open");
			assertSame(project, factory.findFromId(project.getUniqueId()));
			assertTrue(onEdt(project::needsSaving));
			assertEquals(AFTER, onEdt(() -> firstTaskName(project)));
			assertEquals(Messages.getString("Message.closeSaveRevisionNotConfirmed"), alerts.warning.get());

			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			awaitIdle(manager, project);
			assertEquals(Boolean.TRUE, confirmed.get(), "the exact retry revision must be confirmed");
			assertNull(onEdt(() -> manager.getFrameForProject(project)));
			reopenAndCheck(manager, project, file, AFTER);
		} finally {
			Alert.setPresenter(new SwingAlertPresenter());
			Environment.setClientSide(clientSide);
		}
	}


	@Test
	void actualProgressWithTheSameDisplayedPercentStaysOpenAndSurvivesRetry(@TempDir Path folder)
			throws Exception {
		Path file = folder.resolve("actual-only-late.mpo");
		Project project = project("actual-only late");
		var task = (NormalTask) project.getTaskOutlineIterator().next();
		long day = CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(4L * day);
		var assignment = AssignmentService.getInstance()
			.newAssignment(task, project.getResourcePool().createScriptedResource(), 1.0D, 0L, this);
		assignment.setWork(4L * day, null);
		project.recalculate();
		task.setImportedPercentComplete(0.5D);
		ProjectFactory.getInstance().addProject(project, false, false);
		boolean clientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		var chooser = UiServices.getFileChooserProvider();
		var firstWrite = new AtomicBoolean(true);
		var confirmed = new AtomicReference<Boolean>();
		try (GuiProjectWindow app = GuiProjectWindow.open(project);
				AutoCloseable writer = replaceMpoWriter(() -> new MpoFileImporter() {
					@Override public void exportFile() throws Exception {
						super.exportFile();
						if (getProject() == project && firstWrite.getAndSet(false)) {
							SwingUiDispatcher.runAndWait(() -> {
								// Deterministic late domain edit in the real close/save job,
								// bypassing the same-display-value shortcut of the current cell editor.
								var context = new FieldContext();
								context.setTaskSheetUpdate(true);
								TaskSheetScheduleWorkflow.applyTaskPercentComplete(task,
									TaskSheetScheduleWorkflow.PERCENT_COMPLETE_FIELD_ID,
									context, 0.5D);
								task.setDirty(true);
							});
						}
					}
					@Override public boolean confirmSavedState() {
						boolean result = super.confirmSavedState();
						if (getProject() == project) confirmed.set(result);
						return result;
					}
				})) {
			GraphicManager manager = app.manager();
			DocumentFrame original = onEdt(() -> manager.getFrameForProject(project));
			RecordingAlerts alerts = new RecordingAlerts();
			Alert.setPresenter(alerts);
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String suggestion, Object parent) {
					return save ? file.toString() : null;
				}
			});
			SwingUtilities.invokeAndWait(() -> {
				task.setDirty(true);
				alerts.choice = Alert.CANCEL_OPTION;
				manager.closeProject(project);
			});
			assertSame(original, onEdt(() -> manager.getFrameForProject(project)));
			assertFalse(Files.exists(file), "a cancelled Close must not invoke the native writer");
			assertNull(confirmed.get());

			alerts.choice = Alert.YES_OPTION;
			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			awaitIdle(manager, project);
			assertEquals(Boolean.FALSE, confirmed.get());
			assertSame(original, onEdt(() -> manager.getFrameForProject(project)));
			assertTrue(onEdt(project::needsSaving));
			assertEquals(0.5D, onEdt(task::getPercentComplete));
			assertEquals(2L * day, onEdt(() -> assignment.getActualWork(null)));
			NormalTask archivedTask = (NormalTask) readMpo(file).getTaskOutlineIterator().next();
			assertEquals(0.5D, archivedTask.getPercentComplete());
			assertEquals(0L, archivedTask.getActualWork(null), "the first archive predates the live actual work");
			assertEquals(Messages.getString("Message.closeSaveRevisionNotConfirmed"), alerts.warning.get());

			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			awaitIdle(manager, project);
			assertEquals(Boolean.TRUE, confirmed.get(), "retry must save the live actuals");
			assertNull(onEdt(() -> manager.getFrameForProject(project)));
			NormalTask reopened = (NormalTask) readMpo(file).getTaskOutlineIterator().next();
			assertEquals(0.5D, reopened.getPercentComplete());
			assertEquals(2L * day, reopened.getActualWork(null));
			assertEquals(2L * day, reopened.getRemainingWork());
		} finally {
			UiServices.setFileChooserProvider(chooser);
			Alert.setPresenter(new SwingAlertPresenter());
			Environment.setClientSide(clientSide);
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void nativeSaveRefusesLateActualsWithoutRebindingOrCallingSuccess(boolean saveAs, @TempDir Path folder)
			throws Exception {
		Project project = project("late progress acknowledgment");
		var task = (NormalTask) project.getTaskOutlineIterator().next();
		long day = CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(4L * day);
		var assignment = AssignmentService.getInstance()
			.newAssignment(task, project.getResourcePool().createScriptedResource(), 1.0D, 0L, this);
		assignment.setWork(4L * day, null);
		project.recalculate();
		task.setImportedPercentComplete(0.5D);
		Path original = folder.resolve("original.mpo");
		writeNative(project, original);
		Path target = saveAs ? folder.resolve("copy.mpo") : original;
		var factory = ProjectFactory.getInstance();
		factory.addProject(project, false, false);
		boolean clientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		var injectOnce = new AtomicBoolean(true);
		var success = new AtomicInteger();
		var refused = new AtomicInteger();
		var alerts = new RecordingAlerts();
		try (GuiProjectWindow app = GuiProjectWindow.open(project);
				AutoCloseable writer = replaceMpoWriter(() -> new MpoFileImporter() {
					@Override public boolean confirmSavedState() {
						boolean result = super.confirmSavedState();
						if (getProject() == project && injectOnce.getAndSet(false)) {
							assertTrue(result, "the edit must occur after successful preliminary confirmation");
							var context = new FieldContext();
							context.setTaskSheetUpdate(true);
							TaskSheetScheduleWorkflow.applyTaskPercentComplete(task,
								TaskSheetScheduleWorkflow.PERCENT_COMPLETE_FIELD_ID, context, 0.5D);
							task.setDirty(true);
						}
						return result;
					}
				})) {
			Alert.setPresenter(alerts);
			var callbacks = new ProjectDocumentWorkflow.SaveCallbacks() {
				@Override public void persistWorkspace(Project saved) {}
				@Override public int resolveSaveDecision(Project saved, CollaborationSession session) {
					throw new AssertionError("fixture is not a collaboration workspace");
				}
				@Override public String chooseSaveAsCopyFileName(Project saved) {
					throw new AssertionError("fixture supplied the target path");
				}
				@Override public void afterSave(Project saved, boolean as, boolean changed, boolean collaboration) {
					success.incrementAndGet();
				}
				@Override public void afterUnconfirmedSave(Project unsaved) {
					refused.incrementAndGet();
				}
				@Override public void afterExport(Project exported, String fileName) {
					throw new AssertionError("fixture is a native save");
				}
			};
			var manager = app.manager();
			Runnable submit = () -> factory.saveProject(project, ProjectDocumentWorkflow.prepareSaveOptions(
				project, target.toString(), saveAs, true, null, null, null, callbacks));
			SwingUtilities.invokeAndWait(() -> {
				task.setDirty(true);
				submit.run();
			});
			awaitIdle(manager, project);
			assertEquals(1, refused.get());
			assertEquals(0, success.get(), "must not run success effects such as discarding recovery");
			assertEquals(original.toString(), onEdt(project::getFileName));
			assertTrue(onEdt(project::needsSaving));
			assertEquals(2L * day, onEdt(() -> assignment.getActualWork(null)));
			assertEquals(0L, ((NormalTask) readMpo(target).getTaskOutlineIterator().next()).getActualWork(null));
			assertEquals(Messages.getString("Message.saveRevisionNotConfirmed"), alerts.warning.get());

			SwingUtilities.invokeAndWait(submit);
			awaitIdle(manager, project);
			assertEquals(1, refused.get());
			assertEquals(1, success.get(), "a confirmed retry should run the ordinary success effects once");
			assertEquals(target.toString(), onEdt(project::getFileName));
			assertFalse(onEdt(project::needsSaving));
			assertEquals(2L * day, ((NormalTask) readMpo(target).getTaskOutlineIterator().next()).getActualWork(null));
			if (saveAs) assertEquals(0L, ((NormalTask) readMpo(original).getTaskOutlineIterator().next()).getActualWork(null));
		} finally {
			Alert.setPresenter(new SwingAlertPresenter());
			Environment.setClientSide(clientSide);
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void unconfirmedNativeSaveClearsOnlyItsOwnNewProjectContinuation(boolean laterRequest, @TempDir Path folder)
			throws Exception {
		Project project = project("late edit followed by new project");
		Path file = folder.resolve("project.mpo");
		writeNative(project, file);
		ProjectFactory.getInstance().addProject(project, false, false);
		boolean clientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Field continuation = GraphicManager.class.getDeclaredField("afterSaveNewProject");
		continuation.setAccessible(true);
		var originalCalls = new AtomicInteger();
		var laterCalls = new AtomicInteger();
		Runnable original = originalCalls::incrementAndGet;
		Runnable later = laterCalls::incrementAndGet;
		var manager = new AtomicReference<GraphicManager>();
		var alerts = new RecordingAlerts();
		try (GuiProjectWindow app = GuiProjectWindow.open(project);
				AutoCloseable writer = replaceMpoWriter(() -> new MpoFileImporter() {
					@Override public boolean confirmSavedState() {
						boolean confirmed = super.confirmSavedState();
						if (getProject() == project && laterRequest) {
							// An independent New Project flow can stage its own continuation.
							setContinuation(continuation, manager.get(), later);
						}
						return confirmed;
					}

					@Override public void exportFile() throws Exception {
						super.exportFile();
						if (getProject() == project)
							SwingUiDispatcher.runAndWait(() -> editFirstTask(project, AFTER));
					}
				})) {
			Alert.setPresenter(alerts);
			manager.set(app.manager());
			onEdt(() -> {
				setContinuation(continuation, app.manager(), original);
				editFirstTask(project, "Pending");
				app.manager().saveLocalDocument(file.toString(), false);
				return null;
			});
			awaitIdle(app.manager(), project);
			assertEquals(Messages.getString("Message.saveRevisionNotConfirmed"), alerts.warning.get());
			assertEquals(0, originalCalls.get());
			assertEquals(0, laterCalls.get());
			assertSame(laterRequest ? later : null, onEdt(() -> getContinuation(continuation, app.manager())));
			assertEquals("Pending", firstTaskName(readMpo(file)));
			assertEquals(AFTER, onEdt(() -> firstTaskName(project)));
			assertTrue(onEdt(project::needsSaving));
			onEdt(() -> {
				setContinuation(continuation, app.manager(), null);
				return null;
			});
		} finally {
			Alert.setPresenter(new SwingAlertPresenter());
			Environment.setClientSide(clientSide);
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void lateEditInLinkedBranchKeepsAllItsDocumentsOpen(boolean editChild, @TempDir Path folder) throws Exception {
		Project master = project("linked master");
		Project child = project("linked child");
		Path masterFile = folder.resolve("master.mpo");
		Path childFile = folder.resolve("child.mpo");
		ProjectFactory factory = ProjectFactory.getInstance();
		child.setFileName(childFile.toString());
		link(factory, master, child);
		writeNative(child, childFile);
		writeNative(master, masterFile);
		boolean clientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		var first = new AtomicBoolean(true);
		var childConfirmed = new AtomicReference<Boolean>();
		try (GuiProjectWindow app = GuiProjectWindow.open(master);
				AutoCloseable writer = replaceMpoWriter(() -> new MpoFileImporter() {
					@Override public void exportFile() throws Exception {
						super.exportFile();
						if (getProject() == child && first.getAndSet(false))
							SwingUiDispatcher.runAndWait(() -> editFirstTask(editChild ? child : master, AFTER));
					}
					@Override public boolean confirmSavedState() {
						boolean result = super.confirmSavedState();
						if (getProject() == child) childConfirmed.set(result);
						return result;
					}
				})) {
			GraphicManager manager = app.manager();
			RecordingAlerts alerts = new RecordingAlerts();
			Alert.setPresenter(alerts);
			SwingUtilities.invokeAndWait(() -> {
				assertFalse(master.needsSaving(), "only the child is dirty when Close starts");
				editFirstTask(child, "Child revision");
				assertFalse(master.needsSaving());
				manager.closeProject(master);
			});
			awaitIdle(manager, master);
			assertEquals(Boolean.valueOf(!editChild), childConfirmed.get());
			assertEquals("Child revision", firstTaskName(readMpo(childFile)));
			assertEquals(BEFORE, firstTaskName(readMpo(masterFile)));
			assertNotNull(onEdt(() -> manager.getFrameForProject(master)));
			assertSame(child, factory.findFromId(child.getUniqueId()));
			assertEquals(!editChild, onEdt(master::needsSaving));
			assertEquals(editChild, onEdt(child::needsSaving));
			assertEquals(AFTER, onEdt(() -> firstTaskName(editChild ? child : master)));
			assertEquals(Messages.getString("Message.closeSaveRevisionNotConfirmed"), alerts.warning.get());

			SwingUtilities.invokeAndWait(() -> manager.closeProject(master));
			awaitIdle(manager, master);
			assertNull(onEdt(() -> manager.getFrameForProject(master)));
			assertEquals(editChild ? BEFORE : AFTER, firstTaskName(readMpo(masterFile)));
			assertEquals(editChild ? AFTER : "Child revision", firstTaskName(readMpo(childFile)));
		} finally {
			Alert.setPresenter(new SwingAlertPresenter());
			Environment.setClientSide(clientSide);
		}
	}

	@Test
	void cancelledOrFailedRegisteredSecondaryTitleCloseKeepsCleanMasterWithDirtyChild(@TempDir Path folder)
			throws Exception {
		Project anchor = project("anchor");
		Project master = project("independent master");
		Project child = project("linked dirty child");
		ProjectFactory factory = ProjectFactory.getInstance();
		factory.addProject(anchor, false, false);
		Path blocked = Files.writeString(folder.resolve("not-a-directory"), "regular file").resolve("child.mpo");
		child.setFileName(blocked.toString());
		boolean clientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		try (GuiProjectWindow app = GuiProjectWindow.open(anchor)) {
			GraphicManager manager = app.manager();
			var alerts = new RecordingAlerts();
			alerts.choice = Alert.CANCEL_OPTION;
			Alert.setPresenter(alerts);
			var secondaryWindow = new AtomicReference<Window>();
			var originalFrame = new AtomicReference<DocumentFrame>();
			SwingUtilities.invokeAndWait(() -> {
				link(factory, master, child);
				master.markSaved();
				editFirstTask(child, AFTER);
				assertFalse(master.needsSaving(), "only the linked child will trigger the close prompt");
				DocumentFrame original = manager.addProjectFrame(master);
				manager.activateDocumentWindow(original);
				Window window = SwingUtilities.getWindowAncestor(original);
				assertNotNull(window);
				assertNotSame(app.window(), window);
				secondaryWindow.set(window);
				originalFrame.set(original);
				window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING));
				assertEquals(1, alerts.prompts.get());
				assertSame(original, manager.getFrameForProject(master),
					"cancelling the prompt must not detach the registered master window");
				assertTrue(window.isDisplayable());
				assertSame(master, factory.findFromId(master.getUniqueId()));
				assertSame(child, factory.findFromId(child.getUniqueId()));
				assertTrue(child.needsSaving());
				assertEquals(AFTER, firstTaskName(child));
			});
			alerts.choice = Alert.YES_OPTION;
			SwingUtilities.invokeAndWait(() -> secondaryWindow.get().dispatchEvent(
				new WindowEvent(secondaryWindow.get(), WindowEvent.WINDOW_CLOSING)));
			awaitIdle(manager, master);
			assertEquals(2, alerts.prompts.get());
			assertEquals(1, alerts.errors.get(), "the real exporter did not report the I/O failure");
			assertFalse(Files.exists(blocked));
			assertSame(originalFrame.get(), onEdt(() -> manager.getFrameForProject(master)));
			assertTrue(onEdt(child::needsSaving));

			alerts.choice = Alert.NO_OPTION;
			SwingUtilities.invokeAndWait(() -> secondaryWindow.get().dispatchEvent(
				new WindowEvent(secondaryWindow.get(), WindowEvent.WINDOW_CLOSING)));
			awaitIdle(manager, master);
			assertNull(onEdt(() -> manager.getFrameForProject(master)));
			assertNotNull(onEdt(() -> manager.getFrameForProject(anchor)));
		} finally {
			Alert.setPresenter(new SwingAlertPresenter());
			Environment.setClientSide(clientSide);
		}
	}

	private static void reopenAndCheck(GraphicManager manager, Project previous, Path file, String taskName)
			throws Exception {
		SwingUtilities.invokeAndWait(() -> manager.openLocalProjectsSequentially(new String[] {file.toString()}));
		TestAwait.awaitTrue(() -> onEdt(() -> {
			DocumentFrame reopened = manager.findFrameForProjectFile(file.toString());
			return reopened != null && reopened.getProject() != previous;
		}), Duration.ofSeconds(15), "the project reopened from its native file");
		Project reopened = onEdt(() -> manager.findFrameForProjectFile(file.toString()).getProject());
		assertEquals(taskName, onEdt(() -> firstTaskName(reopened)));
		SwingUtilities.invokeAndWait(() -> manager.closeProject(reopened));
		awaitIdle(manager, reopened);
	}

	private static void setContinuation(Field field, GraphicManager manager, Runnable value) {
		try {
			field.set(manager, value);
		} catch (IllegalAccessException failure) {
			throw new AssertionError(failure);
		}
	}

	private static Runnable getContinuation(Field field, GraphicManager manager) {
		try {
			return (Runnable) field.get(manager);
		} catch (IllegalAccessException failure) {
			throw new AssertionError(failure);
		}
	}

	private static void awaitIdle(GraphicManager manager, Project project) throws Exception {
		TestAwait.awaitTrue(() -> onEdt(() -> !manager.getJobQueue().hasExecutingJobs()
			&& !ProjectFactory.getInstance().isProjectClosing(project.getUniqueId())),
			Duration.ofSeconds(15), "the close job and its frame callbacks to settle");
	}

	private static String firstTaskName(Project project) {
		return project.getTaskOutlineIterator().next().getName();
	}

	private static void editFirstTask(Project project, String name) {
		project.getTaskOutlineIterator().next().setName(name);
		project.setDirty(true);
	}

	private static Project project(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool(name, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName(name);
		project.setLocal(true);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		task.setName(BEFORE);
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

	private static void writeNative(Project project, Path destination) throws Exception {
		MpoFileImporter writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(destination.toString());
		writer.exportFile();
		project.setFileName(destination.toString());
		project.markSaved();
	}

	private static Project readMpo(Path file) throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(file.toString());
		importer.importFile();
		return importer.getProject();
	}

	/** Keep the application writer, installing only a deterministic post-commit edit in this process. */
	@SuppressWarnings("unchecked")
	private static AutoCloseable replaceMpoWriter(Supplier<? extends SessionImporter> factory) throws Exception {
		var registry = LocalSession.class.getDeclaredField("IMPORTER_REGISTRY");
		registry.setAccessible(true);
		var factoriesField = SessionImporterRegistry.class.getDeclaredField("factories");
		factoriesField.setAccessible(true);
		var factories = (Map<String, Supplier<? extends SessionImporter>>) factoriesField.get(registry.get(null));
		var previous = factories.put(LocalSession.MPO_PROJECT_IMPORTER, factory);
		assertNotNull(previous);
		return () -> factories.put(LocalSession.MPO_PROJECT_IMPORTER, previous);
	}

	private static final class RecordingAlerts implements AlertPresenter {
		final AtomicInteger prompts = new AtomicInteger();
		final AtomicInteger errors = new AtomicInteger();
		final AtomicReference<Object> warning = new AtomicReference<>();
		volatile int choice = Alert.YES_OPTION;
		@Override public void warn(Object message, Object parent) { warning.set(message); }
		@Override public void error(Object message, Object parent) { errors.incrementAndGet(); }
		@Override public int confirmYesNo(Object message) { return confirm(message); }
		@Override public int confirm(Object message) { prompts.incrementAndGet(); return choice; }
		@Override public boolean okCancel(Object message) { return true; }
		@Override public String renameProject(String name, Set<String> projectNames, boolean saveAs) { return name; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}
