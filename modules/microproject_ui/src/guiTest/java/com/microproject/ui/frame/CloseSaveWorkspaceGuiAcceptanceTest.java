/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.collaboration.CollaborationMetadataStore;
import com.microproject.collaboration.CollaborationUserIdentity;
import com.microproject.exchange.MicrosoftImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.port.SessionImporter;
import com.microproject.port.SessionImporterRegistry;
import com.microproject.preference.GlobalPreferences;
import com.microproject.session.LocalSession;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.TestAwait;
import com.microproject.ui.util.SwingAlertPresenter;
import com.microproject.ui.util.SwingFileChooserProvider;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.UiServices;

class CloseSaveWorkspaceGuiAcceptanceTest {
	private static final String EDITED_TASK = "First close native file proof";

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void firstCloseSavePreservesUsageGridlines(boolean imported, @TempDir Path temp) throws Exception {
		Path target = temp.resolve("first-close.mpo");
		Path source = imported ? importedFixture(temp) : null;
		byte[] sourceBytes = source == null ? null : Files.readAllBytes(source);
		Project project = source == null ? newProject() : importProject(source);
		ProjectFactory.getInstance().addProject(project, false, false);
		boolean oldClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			GraphicManager manager = app.manager();
			Alert.setPresenter(new SwingAlertPresenter());
			setGridlinesAndEdit(manager, project, false);
			clickCloseAndSave(app, target);
			TestAwait.awaitTrue(() -> Files.isRegularFile(target), java.time.Duration.ofSeconds(10),
				"the real Save As chooser to commit the selected MPO");
			awaitClosed(manager, project);
			assertTrue(Files.isRegularFile(target));
			byte[] savedMpo = Files.readAllBytes(target);
			SwingUtilities.invokeAndWait(() -> manager.openLocalProjectsSequentially(new String[] {target.toString()}));
			GuiAcceptanceSupport.await(() -> onEdt(() -> {
				DocumentFrame reopened = manager.findFrameForProjectFile(target.toString());
				return reopened != null && reopened.getProject() != project
					&& reopened.getProject().getCollaborationSession() != null;
			}), "the valid saved MPO did not reopen");
			SwingUtilities.invokeAndWait(() -> {
				DocumentFrame reopened = manager.findFrameForProjectFile(target.toString());
				assertEquals(EDITED_TASK, reopened.getProject().getTaskOutlineIterator().next().getName());
				assertFalse(reopened.getTaskUsageDetailView().getSpreadSheet().isGridVisible(),
					"first Close -> Yes -> MPO save must persist hidden Usage gridlines");
			});
			assertArrayEquals(savedMpo, Files.readAllBytes(target), "opening must not rewrite the MPO");
			if (source != null) assertArrayEquals(sourceBytes, Files.readAllBytes(source), "import remains unchanged");
			Project reopened = onEdt(() -> manager.findFrameForProjectFile(target.toString()).getProject());
			Alert.setPresenter(new RecordingAlerts());
			SwingUtilities.invokeAndWait(() -> manager.closeProject(reopened));
			awaitClosed(manager, reopened);
		} finally {
			Alert.setPresenter(new SwingAlertPresenter());
			Environment.setClientSide(oldClientSide);
		}
	}

	@Test
	void cancelledExportOnlyAndFailedCloseDoNotPublishWorkspace(@TempDir Path temp) throws Exception {
		Project project = newProject();
		ProjectFactory.getInstance().addProject(project, false, false);
		boolean oldClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			GraphicManager manager = app.manager();
			var alerts = new RecordingAlerts();
			Alert.setPresenter(alerts);
			Path unused = temp.resolve("unused.mpo");
			Path export = temp.resolve("not-a-native-save.xlsx");
			Path blockedParent = Files.writeString(temp.resolve("not-a-directory"), "regular file");
			Path fails = blockedParent.resolve("failing.mpo");
			var target = new AtomicReference<Path>(unused);
			setSaveTarget(target);
			setGridlinesAndEdit(manager, project, false);
			DocumentFrame original = onEdt(() -> manager.getFrameForProject(project));

			alerts.choice = Alert.CANCEL_OPTION;
			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			assertRemainsUnsaved(manager, original, project, unused);

			alerts.choice = Alert.YES_OPTION;
			target.set(null); // save chooser cancelled
			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			assertRemainsUnsaved(manager, original, project, unused);

			target.set(export);
			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			assertEquals(1, alerts.warnings.get(), "export-only selection is rejected before submission");
			assertRemainsUnsaved(manager, original, project, export);

			target.set(fails);
			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			GuiAcceptanceSupport.await(() -> alerts.errors.get() == 1
				&& onEdt(() -> !manager.getJobQueue().hasExecutingJobs()), "failed save did not finish reporting");
			assertRemainsUnsaved(manager, original, project, fails);

			alerts.choice = Alert.NO_OPTION;
			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			awaitClosed(manager, project);
		} finally {
			Alert.setPresenter(new SwingAlertPresenter());
			Environment.setClientSide(oldClientSide);
		}
	}

	@Test
	void cancellingAnExistingMpoCloseDoesNotReplaceItsWorkspace(@TempDir Path temp) throws Exception {
		Path target = temp.resolve("existing.mpo");
		Project project = newProject();
		ProjectFactory.getInstance().addProject(project, false, false);
		boolean oldClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			GraphicManager manager = app.manager();
			var alerts = new RecordingAlerts();
			Alert.setPresenter(alerts);
			setSaveTarget(new AtomicReference<>(target));
			setGridlinesAndEdit(manager, project, true);
			SwingUtilities.invokeAndWait(() -> assertTrue(manager.saveLocalProject(true)));
			GuiAcceptanceSupport.await(() -> onEdt(() -> !project.needsSaving()
				&& project.getCollaborationSession() != null && !manager.getJobQueue().hasExecutingJobs()),
				"ordinary native save did not finish");
			var metadata = new CollaborationMetadataStore(target.toFile());
			String userKey = CollaborationUserIdentity.currentUserKey();
			var original = metadata.load().getPerUserWorkspace().get(userKey);
			assertNotNull(original);

			setGridlinesAndEdit(manager, project, false);
			alerts.choice = Alert.CANCEL_OPTION;
			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			assertNotNull(onEdt(() -> manager.getFrameForProject(project)));
			assertTrue(project.needsSaving());
			assertEquals(original.getWorkspacePayload(), metadata.load().getPerUserWorkspace().get(userKey).getWorkspacePayload(),
				"opening and cancelling Close must not publish new view settings for an existing MPO");

			alerts.choice = Alert.NO_OPTION;
			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			awaitClosed(manager, project);
		} finally {
			Alert.setPresenter(new SwingAlertPresenter());
			Environment.setClientSide(oldClientSide);
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void immediateReopenWaitsOnlyForItsOwnWorkspaceAndRejectsAReplacement(boolean replace, @TempDir Path temp)
			throws Exception {
		Path target = temp.resolve("pending-workspace.mpo");
		Path other = temp.resolve("unrelated.mpo");
		Project project = newProject();
		ProjectFactory.getInstance().addProject(project, false, false);
		boolean oldClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			GraphicManager manager = app.manager();
			var alerts = new RecordingAlerts();
			alerts.choice = Alert.YES_OPTION;
			Alert.setPresenter(alerts);
			setSaveTarget(new AtomicReference<>(target));
			setGridlinesAndEdit(manager, project, false);
			Project second = newProject();
			second.getTaskOutlineIterator().next().setName("A different native archive");
			var writer = new MpoFileImporter();
			writer.setProject(second);
			writer.setFileName(other.toString());
			writer.exportFile();
			var held = new CountDownLatch(1);
			var release = new CountDownLatch(1);
			var lockFailure = new AtomicReference<Throwable>();
			var firstImport = new CountDownLatch(1);
			try (AutoCloseable importer = replaceMpoWriter(() -> new MpoFileImporter() {
				@Override public void importFile() throws Exception {
					if (target.toString().equals(getFileName())) firstImport.countDown();
					super.importFile();
				}
			})) {
				Thread holder = Thread.ofPlatform().daemon(true).start(() -> {
					try {
						new CollaborationMetadataStore(target.toFile()).mutateAndAfterCommit(metadata -> { }, metadata -> {
							held.countDown();
							try {
								if (!release.await(10, TimeUnit.SECONDS)) throw new AssertionError("sidecar not released");
							} catch (InterruptedException interrupted) {
								Thread.currentThread().interrupt();
								throw new AssertionError(interrupted);
							}
						});
					} catch (Throwable failure) {
						lockFailure.set(failure);
					}
				});
				try {
					assertTrue(held.await(5, TimeUnit.SECONDS), "metadata lock was not acquired");
					SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
					awaitClosed(manager, project);
					assertNull(project.getCollaborationSession(), "close must not start the discarded project's session");
					if (replace) Files.move(other, target, StandardCopyOption.REPLACE_EXISTING);
					var uiProbe = new CountDownLatch(1);
					SwingUtilities.invokeLater(() -> {
						manager.openLocalProjectsSequentially(new String[] {target.toString()});
						if (!replace) manager.openLocalProjectsSequentially(new String[] {other.toString()});
						uiProbe.countDown();
					});
					assertTrue(uiProbe.await(1, TimeUnit.SECONDS), "same-path reopen blocked the EDT");
					if (!replace) TestAwait.awaitTrue(
						() -> onEdt(() -> manager.findFrameForProjectFile(other.toString()) != null),
						java.time.Duration.ofSeconds(2), "the unrelated MPO to open with the sidecar held");
					if (!replace) assertEquals(1L, firstImport.getCount(), "same-file import must await publication");
				} finally {
					release.countDown();
					holder.join(3000L);
				}
				assertNull(lockFailure.get());
				assertTrue(firstImport.await(5, TimeUnit.SECONDS), "same-file reopen did not resume");
				GuiAcceptanceSupport.await(() -> onEdt(() -> {
					DocumentFrame frame = manager.findFrameForProjectFile(target.toString());
					return frame != null && frame.getProject().getCollaborationSession() != null;
				}), "the reopened project did not register");
				assertEquals(replace, onEdt(() -> manager.findFrameForProjectFile(target.toString())
					.getTaskUsageDetailView().getSpreadSheet().isGridVisible()),
					"a different native archive must not inherit the pending workspace");
				Project reopened = onEdt(() -> manager.findFrameForProjectFile(target.toString()).getProject());
				assertEquals(replace ? "A different native archive" : EDITED_TASK,
					reopened.getTaskOutlineIterator().next().getName());
				if (replace) assertNull(new CollaborationMetadataStore(target.toFile()).load().getPerUserWorkspace()
					.get(CollaborationUserIdentity.currentUserKey()), "no workspace belongs to the replacement file");
				SwingUtilities.invokeAndWait(() -> manager.closeProject(reopened));
				awaitClosed(manager, reopened);
				DocumentFrame unrelated = onEdt(() -> manager.findFrameForProjectFile(other.toString()));
				if (unrelated != null) {
					SwingUtilities.invokeAndWait(() -> manager.closeProject(unrelated.getProject()));
					awaitClosed(manager, unrelated.getProject());
				}
			}
		} finally {
			Alert.setPresenter(new SwingAlertPresenter());
			Environment.setClientSide(oldClientSide);
		}
	}

	@Test
	void unconfirmedNativeSaveDoesNotStageAWorkspace(@TempDir Path temp) throws Exception {
		Path target = temp.resolve("unconfirmed.mpo");
		Project project = newProject();
		ProjectFactory.getInstance().addProject(project, false, false);
		AtomicReference<Boolean> confirmed = new AtomicReference<>();
		boolean oldClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		try (GuiProjectWindow app = GuiProjectWindow.open(project);
				AutoCloseable writer = replaceMpoWriter(() -> new MpoFileImporter() {
					@Override public void exportFile() throws Exception {
						super.exportFile();
						// The archive is durable but the actual writer has not yet confirmed
						// the model. Make the late edit deterministic rather than sleep/race.
						SwingUiDispatcher.runAndWait(() -> {
							project.getTaskOutlineIterator().next().setName("Edited after archive commit");
							project.setDirty(true);
						});
					}
					@Override public boolean confirmSavedState() {
						boolean saved = super.confirmSavedState();
						confirmed.set(saved);
						return saved;
					}
				})) {
			GraphicManager manager = app.manager();
			var alerts = new RecordingAlerts();
			alerts.choice = Alert.YES_OPTION;
			Alert.setPresenter(alerts);
			setSaveTarget(new AtomicReference<>(target));
			setGridlinesAndEdit(manager, project, false);
			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));

			TestAwait.awaitTrue(() -> confirmed.get() != null && onEdt(() -> !manager.getJobQueue().hasExecutingJobs()),
				java.time.Duration.ofSeconds(15), "the close-save writer to confirm the saved revision");
			assertEquals(Boolean.FALSE, confirmed.get());
			assertTrue(Files.isRegularFile(target), "the write itself was already committed");
			assertNull(project.getCollaborationWorkspace(), "an unconfirmed save must not stage a new workspace");
			assertFalse(CollaborationMetadataStore.buildSidecarFile(target.toFile()).exists(),
				"an unconfirmed save must not create collaboration/workspace metadata");
			assertTrue(project.needsSaving());
			assertNotNull(onEdt(() -> manager.getFrameForProject(project)));
			alerts.choice = Alert.NO_OPTION;
			SwingUtilities.invokeAndWait(() -> manager.closeProject(project));
			awaitClosed(manager, project);
		} finally {
			Alert.setPresenter(new SwingAlertPresenter());
			Environment.setClientSide(oldClientSide);
		}
	}

	/** LocalSession's registry is process-scoped; this isolated GUI class restores it after the real-writer probe. */
	@SuppressWarnings("unchecked")
	private static AutoCloseable replaceMpoWriter(Supplier<? extends SessionImporter> factory) throws Exception {
		var registry = LocalSession.class.getDeclaredField("IMPORTER_REGISTRY");
		registry.setAccessible(true);
		var factoriesField = SessionImporterRegistry.class.getDeclaredField("factories");
		factoriesField.setAccessible(true);
		var factories = (Map<String, Supplier<? extends SessionImporter>>) factoriesField.get(registry.get(null));
		var previous = factories.put(LocalSession.MPO_PROJECT_IMPORTER, factory);
		assertNotNull(previous, "the distribution must register its real MPO writer");
		return () -> factories.put(LocalSession.MPO_PROJECT_IMPORTER, previous);
	}

	private static Project newProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("usage-first-close", undo);
		resourcePool.setLocal(true);
		Project project = Project.createProject(resourcePool, undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		task.setName("Unsaved task");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		assertNull(project.getFileName());
		return project;
	}

	private static Path importedFixture(Path directory) throws Exception {
		Path sample = Path.of(System.getProperty("microproject.project.dir", "."), "samples", "sampledata.mpp");
		return Files.copy(sample, directory.resolve("imported.mpp"));
	}

	private static Project importProject(Path file) throws Exception {
		MicrosoftImporter importer = new MicrosoftImporter();
		importer.setFileName(file.toString());
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.importFile();
		Project result = importer.getProject();
		result.setFileName(file.toString());
		result.setLocal(true);
		return result;
	}

	private static void setGridlinesAndEdit(GraphicManager manager, Project project, boolean visible) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			manager.preferences = new GlobalPreferences() {
				@Override public boolean isShowRowLines() { return true; }
			};
			DocumentFrame frame = manager.getFrameForProject(project);
			frame.activateView(MenuActionConstants.ACTION_TASK_USAGE_DETAIL);
			var view = (UsageDetailView) frame.getActiveTopView();
			GraphicManager.applySheetGridVisibility(view, visible);
			assertEquals(visible, view.getSpreadSheet().isGridVisible());
			frame.activateGanttView(); // only Gantt is active on reopening
			project.getTaskOutlineIterator().next().setName(EDITED_TASK);
			project.setDirty(true);
		});
	}

	private static void setSaveTarget(AtomicReference<Path> target) {
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String suggestion, Object parent) {
				Path path = target.get();
				return save && path != null ? path.toString() : null;
			}
		});
	}

	private static void assertRemainsUnsaved(GraphicManager manager, DocumentFrame original,
			Project project, Path target) throws Exception {
		assertSame(original, onEdt(() -> manager.getFrameForProject(project)));
		assertTrue(project.needsSaving());
		assertNull(project.getFileName());
		assertEquals(EDITED_TASK, project.getTaskOutlineIterator().next().getName());
		assertFalse(Files.exists(target));
		assertFalse(CollaborationMetadataStore.buildSidecarFile(target.toFile()).exists());
		assertNull(project.getCollaborationWorkspace());
	}

	private static void awaitClosed(GraphicManager manager, Project project) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getFrameForProject(project) == null),
			"the saved or discarded project did not close");
	}

	private static void clickCloseAndSave(GuiProjectWindow app, Path target) throws Exception {
		// Supply a test destination, but show and physically approve the real chooser.
		var provider = new SwingFileChooserProvider();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String suggestion, Object parent) {
				assertTrue(save, "Close must request the native Save As chooser");
				return provider.chooseFileName(true, target.toString(), parent);
			}
		});
		AbstractButton file = onEdt(() -> components(app.window().getRibbonPanel(), AbstractButton.class).stream()
			.filter(button -> button.isShowing() && ("File".equals(button.getText()) || "ファイル".equals(button.getText())))
			.findFirst().orElseThrow());
		click(app.robot(), screenBounds(file));
		GuiAcceptanceSupport.await(() -> onEdt(() -> components(app.window(), AbstractButton.class).stream()
			.anyMatch(button -> button.isShowing() && "officeBackstageNav-close".equals(button.getName()))),
			"the File menu did not show Close");
		AbstractButton close = onEdt(() -> components(app.window(), AbstractButton.class).stream()
			.filter(button -> button.isShowing() && "officeBackstageNav-close".equals(button.getName()))
			.findFirst().orElseThrow());
		click(app.robot(), screenBounds(close));
		GuiAcceptanceSupport.await(() -> onEdt(() -> optionDialog() != null), "Close did not prompt to save");
		AbstractButton yes = GuiAcceptanceSupport.findShowingButtonByText(onEdt(CloseSaveWorkspaceGuiAcceptanceTest::optionDialog),
			UsabilityStrings.text("dialog.yes", "Yes (Y)"));
		click(app.robot(), screenBounds(yes));
		GuiAcceptanceSupport.await(() -> onEdt(() -> saveChooser() != null), "Close did not open the Save As chooser");
		AbstractButton save = onEdt(() -> {
			JFileChooser chooser = saveChooser();
			assertEquals(target.toFile(), chooser.getSelectedFile(), "the chooser must show the intended native MPO");
			String saveLabel = javax.swing.UIManager.getString("FileChooser.saveButtonText");
			return components(chooser, AbstractButton.class).stream()
				.filter(button -> button.isShowing() && ("ApproveSelection".equals(button.getActionCommand())
					|| (saveLabel != null && saveLabel.equals(button.getText()))))
				.findFirst().orElseThrow();
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> save.isShowing() && save.isEnabled()
			&& SwingUtilities.getWindowAncestor(save).isActive()), "the Save As chooser did not acquire focus");
		// WMs and Windows place the native chooser differently. Focus its
		// real Save control and use the same Space action offered to keyboard users.
		SwingUtilities.invokeAndWait(save::requestFocusInWindow);
		GuiAcceptanceSupport.await(() -> onEdt(save::isFocusOwner), "the Save control did not receive keyboard focus");
		app.robot().keyPress(KeyEvent.VK_SPACE);
		app.robot().keyRelease(KeyEvent.VK_SPACE);
		GuiAcceptanceSupport.await(() -> onEdt(() -> saveChooser() == null), "the Save As chooser did not approve");
	}

	private static JFileChooser saveChooser() {
		return Arrays.stream(Window.getWindows()).filter(Window::isShowing)
			.flatMap(window -> components(window, JFileChooser.class).stream()).filter(Component::isShowing)
			.findFirst().orElse(null);
	}

	private static <T extends Component> List<T> components(Component root, Class<T> kind) {
		var matched = new java.util.ArrayList<T>();
		if (kind.isInstance(root)) matched.add(kind.cast(root));
		if (root instanceof Container container)
			for (Component child : container.getComponents()) matched.addAll(components(child, kind));
		return matched;
	}

	private static JDialog optionDialog() {
		for (Window window : Window.getWindows())
			if (window instanceof JDialog dialog && dialog.isShowing() && containsOptionPane(dialog))
				return dialog;
		return null;
	}

	private static boolean containsOptionPane(Component item) {
		if (item instanceof JOptionPane) return true;
		if (item instanceof Container container)
			for (Component child : container.getComponents())
				if (containsOptionPane(child)) return true;
		return false;
	}

	private static final class RecordingAlerts implements AlertPresenter {
		private volatile int choice = Alert.CANCEL_OPTION;
		private final AtomicInteger warnings = new AtomicInteger();
		private final AtomicInteger errors = new AtomicInteger();
		@Override public void error(Object message, Object parent) { errors.incrementAndGet(); }
		@Override public void warn(Object message, Object parent) { warnings.incrementAndGet(); }
		@Override public int confirmYesNo(Object message) { return choice; }
		@Override public int confirm(Object message) { return choice; }
		@Override public boolean okCancel(Object message) { return false; }
		@Override public String renameProject(String name, Set<String> names, boolean saveAs) { return null; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}
