/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.Component;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.JList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.application.RecentProjectStore;
import com.microproject.ui.frame.workspace.FrameManager;
import com.microproject.ui.frame.workspace.FrameManager.WindowArrangement;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.job.JobQueue;
import com.microproject.session.SessionFactory;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;
import com.microproject.util.FilePathUtils;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiServices;
import com.microproject.ui.util.SwingFileChooserProvider;
import com.formdev.flatlaf.ui.FlatNativeWindowsLibrary;
import com.microproject.ui.util.SwingUiDispatcher;

/** GUI-MSP-OPEN-01: one Open command expands a multiple-file selection into independent project documents. */
class MultipleLocalProjectOpenGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private Path firstFile;
	private Path secondFile;
	private Path existingFile;
	private Path fixtureDirectory;
	private UiServices.FileChooserProvider previousChooser;
	private boolean previousClientSide;
	private boolean previousRibbonUi;
	private boolean previousNewLook;
	private String previousSystemChooserProperty;
	private Robot nativeChooserRobot;
	private AtomicBoolean nativeChooserReturned;
	private JobQueue previousJobQueue;
	private boolean previousJobQueueCaptured;

	@AfterEach
	void cleanUp() throws Exception {
		UiServices.setFileChooserProvider(previousChooser);
		if (nativeChooserRobot != null && nativeChooserReturned != null && !nativeChooserReturned.get()) {
			nativeChooserRobot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
			nativeChooserRobot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
			nativeChooserRobot.waitForIdle();
		}
		if (previousSystemChooserProperty == null) System.clearProperty("flatlaf.useSystemFileChooser");
		else System.setProperty("flatlaf.useSystemFileChooser", previousSystemChooserProperty);
		if (window != null)
			GuiAcceptanceSupport.runOnEdtWithTimeout(window::dispose, "Multiple-project main window disposal");
		if (manager != null)
			GuiAcceptanceSupport.runOnEdtWithTimeout(manager::cleanUp, "Multiple-project manager cleanup");
		deleteMpoSidecars(firstFile);
		deleteMpoSidecars(secondFile);
		if (firstFile != null) Files.deleteIfExists(firstFile);
		if (secondFile != null) Files.deleteIfExists(secondFile);
		deleteMpoSidecars(existingFile);
		if (existingFile != null) Files.deleteIfExists(existingFile);
		if (fixtureDirectory != null) {
			try {
				com.microproject.ui.testsupport.TestAwait.awaitTrue(() -> {
					try {
						try (var children = Files.list(fixtureDirectory)) {
							for (Path child : children.toList()) Files.deleteIfExists(child);
						}
						Files.deleteIfExists(fixtureDirectory);
						return true;
					} catch (java.nio.file.DirectoryNotEmptyException lateSidecar) {
						return false;
					} catch (java.io.IOException unreadable) {
						throw new java.io.UncheckedIOException(unreadable);
					}
				}, java.time.Duration.ofMillis(500), "the fixture directory to empty");
			} catch (AssertionError lateSidecars) {
				// best-effort cleanup, as before
			}
		}
		if (previousJobQueueCaptured) SessionFactory.getInstance().setJobQueue(previousJobQueue);
		Environment.setClientSide(previousClientSide);
		Environment.setRibbonUI(previousRibbonUi);
		Environment.setNewLook(previousNewLook);
	}

	/** GUI-MSP-OPEN-05: the real Windows native chooser returns both selected MPO files without replacing an open project. */
	@Test
	void nativeFileOpenChooserSelectsTwoProjectsAndKeepsExistingProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Assumptions.assumeTrue(FlatNativeWindowsLibrary.isLoaded(), "The real Windows native chooser requires FlatLaf's Windows native library.");
		previousChooser = UiServices.getFileChooserProvider();
		previousSystemChooserProperty = System.getProperty("flatlaf.useSystemFileChooser");
		previousClientSide = Environment.isClientSide();
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		System.clearProperty("flatlaf.useSystemFileChooser");
		Environment.setClientSide(true);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		previousJobQueue = SessionFactory.getInstance().getJobQueue();
		previousJobQueueCaptured = true;
		fixtureDirectory = Files.createTempDirectory("msp-native-multi-open-");
		firstFile = fixtureDirectory.resolve("Native Alpha.mpo");
		secondFile = fixtureDirectory.resolve("Native Beta.mpo");
		existingFile = fixtureDirectory.resolve("Native Existing.mpo");
		writeProjectWithTask(firstFile, "Native Multi Alpha");
		writeProjectWithTask(secondFile, "Native Multi Beta");
		writeProject(existingFile, "Native Existing Project");
		AtomicBoolean chooserStarted = new AtomicBoolean();
		nativeChooserReturned = new AtomicBoolean();
		AtomicBoolean chooserReturned = nativeChooserReturned;
		AtomicReference<List<String>> nativeSelection = new AtomicReference<>(List.of());
		SwingFileChooserProvider nativeProvider = new SwingFileChooserProvider();
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — native multi-file Open GUI acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			window.setSize(1020, 620);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
			manager.openLocalProjectsSequentially(new String[] { existingFile.toString() });
		});
		DocumentFrame existing = manager.findFrameForProjectFile(existingFile.toString());
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(existingFile.toString()) != null,
			"the existing project did not open before native File/Open");
		existing = manager.findFrameForProjectFile(existingFile.toString());
		Project existingProject = existing.getProject();
		existingProject.setDirty(true);
		AtomicBoolean chooserCancelled = new AtomicBoolean();
		AtomicReference<Throwable> chooserFailure = new AtomicReference<>();
		AtomicReference<Instant> providerStartedAt = new AtomicReference<>();
		AtomicReference<Instant> providerReturnedAt = new AtomicReference<>();
		AtomicReference<String> ownerAtProviderEntry = new AtomicReference<>("not-entered");
		AtomicReference<Window> ownerWindowAtProviderEntry = new AtomicReference<>();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) { return null; }
			@Override public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
				chooserStarted.set(true);
				providerStartedAt.set(Instant.now());
				ownerAtProviderEntry.set(parent == null ? "null" : parent.getClass().getName() + "@"
					+ Integer.toHexString(System.identityHashCode(parent)));
				ownerWindowAtProviderEntry.set(parent instanceof Window owner ? owner : null);
				try {
					List<String> selected = nativeProvider.chooseFileNames(save, selectedFileName, parent);
					nativeSelection.set(selected == null ? List.of() : List.copyOf(selected));
					return selected;
				} catch (RuntimeException | Error failure) {
					chooserFailure.set(failure);
					throw failure;
				} finally {
					providerReturnedAt.set(Instant.now());
					chooserReturned.set(true);
				}
			}
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		nativeChooserRobot = robot;
		robot.setAutoDelay(45);
		RibbonExternalCommandGuiAcceptanceTest.PreparedNativeChooserProbe probe = null;
		Instant chooserInvokedAt = null;
		BufferedImage beforeOpen = robot.createScreenCapture(new Rectangle(Toolkit.getDefaultToolkit().getScreenSize()));
		String windowsBeforeOpen = RibbonExternalCommandGuiAcceptanceTest.snapshotNativeChooserWindows();
		try {
			probe = RibbonExternalCommandGuiAcceptanceTest.PreparedNativeChooserProbe.start("multi-file-open");
			probe.awaitPrepared();
			activateMainWindow(robot);
			clickFileOpen(robot);
			GuiAcceptanceSupport.await(chooserStarted::get, "the native File/Open chooser was not invoked");
			chooserInvokedAt = probe.startReadinessDeadline();
			RibbonExternalCommandGuiAcceptanceTest.requireNativeCancelControl(
				RibbonExternalCommandGuiAcceptanceTest.awaitNativeChooserSnapshot(probe, "multi-file-open"), "multi-file-open");
			pasteNativeChooserText(robot, "\"" + firstFile + "\" \"" + secondFile + "\"");
			robot.keyPress(java.awt.event.KeyEvent.VK_ENTER);
			robot.keyRelease(java.awt.event.KeyEvent.VK_ENTER);
			robot.waitForIdle();
			GuiAcceptanceSupport.await(chooserReturned::get, "the native multi-file chooser did not return");
		} catch (Exception | Error failure) {
			RibbonExternalCommandGuiAcceptanceTest.captureNativeChooserFailureDiagnostics("multi-file-open", robot,
				beforeOpen, chooserStarted, chooserReturned, chooserCancelled, chooserFailure, windowsBeforeOpen,
				chooserInvokedAt == null ? Instant.now() : chooserInvokedAt, failure, providerStartedAt,
				providerReturnedAt, ownerAtProviderEntry, ownerWindowAtProviderEntry.get(), probe);
			throw failure;
		} finally {
			if (probe != null) probe.close();
		}
		List<String> selectedPaths = nativeSelection.get();
		assertEquals(2, selectedPaths.size(), "the native chooser must return a two-file selection");
		assertTrue(selectedPaths.stream().anyMatch(path -> FilePathUtils.sameFileIdentity(path, firstFile.toString())),
			"native chooser selection omitted Alpha; expected " + firstFile + ", actual " + selectedPaths);
		assertTrue(selectedPaths.stream().anyMatch(path -> FilePathUtils.sameFileIdentity(path, secondFile.toString())),
			"native chooser selection omitted Beta; expected " + secondFile + ", actual " + selectedPaths);
		FrameManager frames = manager.getFrameManager();
		GuiAcceptanceSupport.await(() -> frames.getAllFrames().size() == 3,
			"native multi-file Open did not add two independent projects");
		assertTrue(manager.findFrameForProjectFile(existingFile.toString()) != null, "native multi-file Open replaced the existing project");
		assertTrue(existingProject.needsSaving(), "native multi-file Open changed the existing project's dirty state");
		assertProjectTitleAndTask(firstFile, "Native Multi Alpha");
		assertProjectTitleAndTask(secondFile, "Native Multi Beta");
		GuiAcceptanceSupport.await(this::usesSeparateDesktopWindows,
			"the two selected projects were not presented in separate desktop windows");
		assertEquals(3, frames.getAllFrames().size(), "the existing project must remain open alongside both selected projects");
	}

	private void activateMainWindow(Robot robot) throws Exception {
		java.awt.Point point = window.getLocationOnScreen();
		robot.mouseMove(point.x + window.getWidth() / 2, point.y + 30);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private void clickFileOpen(Robot robot) throws Exception {
		Component fileTab = findByTextOnEdt(window.getRibbonPanel(), "File", "ファイル");
		click(robot, fileTab);
		Component openPage = awaitNamed(window, "officeBackstageNav-open", "File tab did not expose Backstage Open");
		click(robot, openPage);
		Component openTile = awaitNamed(window, "officeBackstageCommand-RibbonOpenProject",
			"Backstage Open page did not expose the Open tile");
		click(robot, openTile);
	}

	private static void pasteNativeChooserText(Robot robot, String value) throws Exception {
		Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(value), null);
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_ALT);
		robot.keyPress(java.awt.event.KeyEvent.VK_N);
		robot.keyRelease(java.awt.event.KeyEvent.VK_N);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ALT);
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_V);
		robot.keyRelease(java.awt.event.KeyEvent.VK_V);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
	}

	private static Component findByName(Component root, String name) {
		if (name.equals(root.getName())) return root;
		if (root instanceof java.awt.Container container) for (Component child : container.getComponents()) {
			Component result = findByName(child, name);
			if (result != null) return result;
		}
		return null;
	}

	private static Component findByNameOnEdt(Component root, String name) throws Exception {
		Component[] result = new Component[1];
		SwingUtilities.invokeAndWait(() -> result[0] = findByName(root, name));
		return result[0];
	}

	private static Component awaitNamed(Component root, String name, String message) throws Exception {
		Component[] found = new Component[1];
		try {
			com.microproject.ui.testsupport.TestAwait.awaitTrue(() -> {
				try {
					Component component = findByNameOnEdt(root, name);
					if (component == null || !component.isShowing()) return false;
					found[0] = component;
					return true;
				} catch (Exception lookupFailed) {
					throw new AssertionError(lookupFailed);
				}
			}, java.time.Duration.ofSeconds(10), name);
		} catch (AssertionError timedOut) {
			throw new AssertionError(message);
		}
		return found[0];
	}

	private static Component findByTextOnEdt(Component root, String... labels) throws Exception {
		Component[] result = new Component[1];
		SwingUtilities.invokeAndWait(() -> result[0] = findByText(root, labels));
		return result[0];
	}

	private static Component findByText(Component root, String... labels) {
		if (root instanceof javax.swing.AbstractButton button)
			for (String label : labels) if (label.equals(button.getText())) return button;
		if (root instanceof java.awt.Container container) for (Component child : container.getComponents()) {
			Component result = findByText(child, labels);
			if (result != null) return result;
		}
		return null;
	}

	private static void click(Robot robot, Component component) throws Exception {
		if (component == null) throw new AssertionError("Required visible Open control was not found");
		java.awt.Point location = component.getLocationOnScreen();
		robot.mouseMove(location.x + component.getWidth() / 2, location.y + component.getHeight() / 2);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private void assertProjectTitleAndTask(Path file, String expectedName) {
		DocumentFrame frame = manager.findFrameForProjectFile(file.toString());
		assertTrue(frame != null, "project file was not registered: " + file);
		assertEquals(expectedName, frame.getProject().getName());
		assertTrue(frame.getProject().getTaskList().stream().anyMatch(task -> expectedName.equals(task.getName())),
			"loaded project does not contain its fixture task: " + expectedName);
	}

	@Test
	void oneGuiOpenSelectionCreatesTwoIndependentMpoDocuments() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousChooser = UiServices.getFileChooserProvider();
		previousClientSide = Environment.isClientSide();
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		Environment.setClientSide(true);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		firstFile = Files.createTempFile("msp-open-alpha-", ".mpo");
		secondFile = Files.createTempFile("msp-open-beta-", ".mpo");
		writeProject(firstFile, "Multiple Open Alpha");
		writeProject(secondFile, "Multiple Open Beta");
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — Multiple local project Open GUI acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			// FlatLafSupport installs the native chooser during initView(). Install
			// the deterministic provider afterwards, otherwise the Robot test opens
			// a real Windows file dialog and blocks the EDT indefinitely.
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) { return null; }
				@Override public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
					return save ? List.of() : List.of(firstFile.toString(), secondFile.toString());
				}
			});
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			window.setSize(1020, 620);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
			manager.openLocalProject();
		});
		FrameManager frames = manager.getFrameManager();
		GuiAcceptanceSupport.await(() -> frames.getAllFrames().size() == 2,
				"a single multiple-file Open selection did not create two project documents");
		assertTrue(manager.findFrameForProjectFile(firstFile.toString()) != null, () -> "opened files: " + openedFileNames(frames));
		assertTrue(manager.findFrameForProjectFile(secondFile.toString()) != null, () -> "opened files: " + openedFileNames(frames));
		GuiAcceptanceSupport.await(() -> usesSeparateDesktopWindows(),
				"two selected projects were not presented as separate desktop windows");
		SwingUtilities.invokeAndWait(() -> frames.arrangeAll(WindowArrangement.TILE));
		capture(new com.microproject.ui.testsupport.GuiRobot(), "msp-multiple-local-project-open.png");
	}

	/** GUI-MSP-OPEN-02: command-line startup must register every supplied project, not just argv[0]. */
	@Test
	void commandLineProjectListCreatesTwoIndependentMpoDocuments() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousChooser = UiServices.getFileChooserProvider();
		previousClientSide = Environment.isClientSide();
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		Environment.setClientSide(true);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		firstFile = Files.createTempFile("msp-command-line-alpha-", ".mpo");
		secondFile = Files.createTempFile("msp-command-line-beta-", ".mpo");
		writeProject(firstFile, "Command line Alpha");
		writeProject(secondFile, "Command line Beta");

		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — command-line project Open GUI acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			window.setSize(1020, 620);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
			ApplicationStartupFactory startup = new ApplicationStartupFactory(new String[] {
				"--fileNames", firstFile.toString(), secondFile.toString() });
			startup.doStartupAction(manager, startup.projectUrls, false);
		});
		FrameManager frames = manager.getFrameManager();
		GuiAcceptanceSupport.await(() -> frames.getAllFrames().size() == 2,
				"a command-line project list did not create two project documents");
		assertTrue(manager.findFrameForProjectFile(firstFile.toString()) != null, () -> "opened files: " + openedFileNames(frames));
		assertTrue(manager.findFrameForProjectFile(secondFile.toString()) != null, () -> "opened files: " + openedFileNames(frames));
		GuiAcceptanceSupport.await(() -> usesSeparateDesktopWindows(),
				"command-line projects were not presented as separate desktop windows");
		SwingUtilities.invokeAndWait(() -> frames.arrangeAll(WindowArrangement.TILE));
		capture(new com.microproject.ui.testsupport.GuiRobot(), "msp-command-line-multiple-project-open.png");
	}

	/** The OS handler's file lists and command-line arguments share one pending/draining queue. */
	@Test
	void desktopFileEventsBeforeAndAfterStartupShareTheCommandLineQueue() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI acceptance coverage.");
		previousChooser = UiServices.getFileChooserProvider();
		previousClientSide = Environment.isClientSide();
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		Environment.setClientSide(true);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		fixtureDirectory = Files.createTempDirectory("msp-startup-desktop-open-");
		firstFile = fixtureDirectory.resolve("early-a.mpo");
		secondFile = fixtureDirectory.resolve("early-b.mpo");
		Path commandLine = fixtureDirectory.resolve("cli.mpo");
		Path warmA = fixtureDirectory.resolve("late-a.mpo");
		Path warmB = fixtureDirectory.resolve("late-b.mpo");
		List<Path> order = List.of(firstFile, secondFile, commandLine, warmA, warmB);
		for (Path path : order) writeProject(path, path.getFileName().toString());
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — desktop and command-line open", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			window.setSize(1020, 620);
			manager.openDesktopFiles(List.of(firstFile.toFile(), secondFile.toFile()));
			manager.openDesktopFiles(List.of(fixtureDirectory.resolve("./early-b.mpo").toFile()));
			manager.beginInitialization();
			manager.initView();
			previousJobQueue = SessionFactory.getInstance().getLocalSession().getJobQueue();
			previousJobQueueCaptured = true;
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			ApplicationStartupFactory startup = new ApplicationStartupFactory(new String[] {
				"--fileNames", commandLine.toString(), firstFile.toString()});
			startup.doStartupAction(manager, startup.projectUrls, false);
			assertTrue(manager.getFrameManager().getAllFrames().isEmpty());
			manager.finishInitialization();
			manager.openDesktopFiles(List.of(warmA.toFile(), warmB.toFile()));
			manager.openDesktopFiles(List.of(secondFile.toFile(), warmB.toFile()));
		});
		com.microproject.ui.testsupport.TestAwait.awaitTrue(
			() -> SwingUiDispatcher.callAndWait(() -> manager.findFrameForProjectFile(warmB.toString()) != null),
			java.time.Duration.ofSeconds(30), "the desktop to drain all five initial and later documents");
		SwingUtilities.invokeAndWait(() -> {
			List<String> opened = openedFileNames(manager.getFrameManager());
			assertEquals(order.size(), opened.size(), "every distinct requested document opens once");
			for (int i = 0; i < order.size(); i++) {
				assertTrue(com.microproject.util.FilePathUtils.sameFileIdentity(order.get(i).toString(), opened.get(i)),
					"documents open in Finder/CLI arrival order: " + opened);
			}
		});
	}

	/** A rejected request and a job-time failure both leave the remaining open requests intact. */
	@Test
	void multiFileOpenContinuesAfterPreflightAndImportFailures() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI acceptance coverage.");
		previousChooser = UiServices.getFileChooserProvider();
		previousClientSide = Environment.isClientSide();
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		boolean previousBatchMode = Environment.isBatchMode();
		Environment.setClientSide(true);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		Environment.setBatchMode(false);
		fixtureDirectory = Files.createTempDirectory("msp-multiple-open-errors-");
		firstFile = fixtureDirectory.resolve("alpha.mpo");
		secondFile = fixtureDirectory.resolve("beta.mpo");
		Path missing = fixtureDirectory.resolve("missing.mpo");
		String malformedPath = fixtureDirectory.resolve("invalid-path") + "\0.mpo";
		Path invalid = fixtureDirectory.resolve("cannot-import.xml");
		Files.writeString(invalid, "not project XML");
		writeProject(firstFile, "Alpha before errors");
		writeProject(secondFile, "Beta after errors");
		List<String> errors = new java.util.concurrent.CopyOnWriteArrayList<>();
		com.microproject.util.Alert.setPresenter(new com.microproject.util.AlertPresenter() {
			@Override public void error(Object message, Object parent) { errors.add(String.valueOf(message)); }
			@Override public void warn(Object message, Object parent) { }
			@Override public int confirmYesNo(Object message) { return com.microproject.util.Alert.NO_OPTION; }
			@Override public int confirm(Object message) { return com.microproject.util.Alert.CANCEL_OPTION; }
			@Override public boolean okCancel(Object message) { return false; }
			@Override public String renameProject(String name, java.util.Set<String> names, boolean saveAs) { return null; }
			@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
		});
		try {
			SwingUtilities.invokeAndWait(() -> {
				window = new MainRibbonFrame("microProject — Multiple open failures", null);
				manager = new GraphicManager(window);
				window.setGraphicManager(manager);
				manager.initView();
				previousJobQueue = SessionFactory.getInstance().getLocalSession().getJobQueue();
				previousJobQueueCaptured = true;
				SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
				window.setSize(1020, 620);
				window.setVisible(true);
				manager.openLocalProjectsSequentially(new String[] {firstFile.toString(), missing.toString(),
					malformedPath, invalid.toString(), secondFile.toString()});
			});
			GuiAcceptanceSupport.await(() -> errors.size() >= 3 && manager.findFrameForProjectFile(secondFile.toString()) != null,
				"the queue did not open the last valid file after the failed requests");
			SwingUtilities.invokeAndWait(() -> {
				assertEquals(3, errors.size(), errors.toString());
				assertTrue(errors.get(0).contains(missing.toString()), errors.toString());
				assertTrue(errors.get(1).contains(malformedPath), errors.toString());
				assertTrue(errors.get(2).contains(invalid.toString()), errors.toString());
				assertEquals(List.of(firstFile.toString(), secondFile.toString()), openedFileNames(manager.getFrameManager()));
			});
		} finally {
			com.microproject.util.Alert.setPresenter(new com.microproject.ui.util.SwingAlertPresenter());
			Environment.setBatchMode(previousBatchMode);
		}
	}

	/** GUI-MSP-OPEN-04: selecting a recent project adds it without replacing a dirty document. */
	@Test
	void recentProjectSelectionKeepsExistingDirtyDocumentOpen() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousChooser = UiServices.getFileChooserProvider();
		previousClientSide = Environment.isClientSide();
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		Environment.setClientSide(true);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		firstFile = Files.createTempFile("msp-recent-existing-", ".mpo");
		secondFile = Files.createTempFile("msp-recent-selected-", ".mpo");
		writeProject(firstFile, "Recent Existing A");
		writeProject(secondFile, "Recent Selected B");
		new RecentProjectStore().recordOpened(secondFile.toString());

		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — Recent project GUI acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			window.setSize(1020, 620);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
			manager.openLocalProjectsSequentially(new String[] { firstFile.toString() });
		});
		FrameManager frames = manager.getFrameManager();
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(firstFile.toString()) != null,
				"the existing project did not open before Recent selection");
		DocumentFrame existing = manager.findFrameForProjectFile(firstFile.toString());
		Project existingProject = existing.getProject();
		existingProject.setDirty(true);

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		Component fileTab = findNamedComponent(window.getRootPane(), "microProjectRibbonTab-FileRibbonTask");
		click(robot, fileTab);
		GuiAcceptanceSupport.await(() -> findNamedComponent(window.getRootPane(), "officeBackstageHomeRecentList") != null,
				"File > Home did not show its recent projects list");
		JList<?> homeRecentList = findVisibleListForPath(secondFile);
		clickRecentRow(robot, homeRecentList, secondFile);
		try {
			com.microproject.ui.testsupport.TestAwait.awaitTrue(
					() -> manager.findFrameForProjectFile(secondFile.toString()) != null,
					java.time.Duration.ofSeconds(20), "Home recent row did not open the selected project");
		} catch (AssertionError failure) {
			String[] frameFiles = manager.getFrameManager().getDocumentFrames().stream()
					.map(frame -> frame.getProject() == null ? "null-project" : frame.getProject().getFileName())
					.toArray(String[]::new);
			throw new AssertionError(failure.getMessage() + "; expected=" + secondFile + "; opened=" + java.util.Arrays.toString(frameFiles), failure);
		}
		assertTrue(manager.findFrameForProjectFile(firstFile.toString()) != null,
				"Home recent selection must not close the existing project");
		assertTrue(existingProject.needsSaving(), "Recent selection must preserve the existing dirty state");
		assertEquals(2, frames.getAllFrames().size(), "Recent selection must add a document frame");

		click(robot, fileTab);
		GuiAcceptanceSupport.await(() -> findNamedComponent(window.getRootPane(), "officeBackstageOverlay") != null,
				"File tab did not reopen Backstage");
		click(robot, findNamedComponent(window.getRootPane(), "officeBackstageNav-open"));
		Component recentLocation = findNamedComponent(window.getRootPane(), "officeBackstageCommand-RibbonRecentProjects");
		click(robot, recentLocation);
		GuiAcceptanceSupport.await(() -> findNamedComponent(window.getRootPane(), "officeBackstageOverlay") != null
				&& findNamedComponent(window.getRootPane(), "officeBackstageOpenRecentList") != null,
				"Recent Projects location opened another dialog instead of focusing the Open list");
		JList<?> openRecentList = findVisibleListForPath(secondFile);
		GuiAcceptanceSupport.await(openRecentList::isFocusOwner, "Recent Projects did not focus the Open list");
		clickRecentRow(robot, openRecentList, secondFile);
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(secondFile.toString()) != null,
				"Open recent row did not select the existing project");
		assertEquals(2, frames.getAllFrames().size(), "Open recent row must not duplicate the already open document");
		assertSame(manager.findFrameForProjectFile(secondFile.toString()), manager.getCurrentFrame(),
			"Open recent row must activate the already open document");
		assertTrue(existingProject.needsSaving(), "Open recent selection must preserve the other dirty document");
		SwingUtilities.invokeAndWait(() -> frames.arrangeAll(WindowArrangement.TILE));
		capture(robot, "msp-recent-project-keeps-existing-document.png");
	}

	private static JList<?> findVisibleListForPath(Path path) {
		for (Window window : Window.getWindows()) {
			if (!window.isShowing()) continue;
			JList<?> list = findList(window);
			if (list != null) for (int i = 0; i < list.getModel().getSize(); i++) {
				Object value = list.getModel().getElementAt(i);
				if (value instanceof RecentProjectStore.Entry entry && entry.path().equals(path.toAbsolutePath())) return list;
			}
		}
		return null;
	}

	private static Component findNamedComponent(java.awt.Container container, String name) {
		for (Component component : container.getComponents()) {
			if (name.equals(component.getName())) return component;
			if (component instanceof java.awt.Container child) {
				Component found = findNamedComponent(child, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static void clickRecentRow(Robot robot, JList<?> list, Path path) throws Exception {
		java.awt.Point[] point = new java.awt.Point[1];
		SwingUtilities.invokeAndWait(() -> {
			int index = -1;
			for (int candidate = 0; candidate < list.getModel().getSize(); candidate++) {
				Object value = list.getModel().getElementAt(candidate);
				if (value instanceof RecentProjectStore.Entry entry && entry.path().equals(path.toAbsolutePath())) {
					index = candidate;
					break;
				}
			}
			if (index < 0) throw new AssertionError("recent row not found: " + path);
			list.ensureIndexIsVisible(index);
			java.awt.Rectangle bounds = list.getCellBounds(index, index);
			if (bounds == null) throw new AssertionError("recent row has no bounds: " + path);
			java.awt.Point location = list.getLocationOnScreen();
			point[0] = new java.awt.Point(location.x + bounds.x + bounds.width / 2,
					location.y + bounds.y + bounds.height / 2);
		});
		robot.mouseMove(point[0].x, point[0].y);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static JList<?> findList(java.awt.Container container) {
		for (Component component : container.getComponents()) {
			if (component instanceof JList<?> list) return list;
			if (component instanceof java.awt.Container child) {
				JList<?> list = findList(child);
				if (list != null) return list;
			}
		}
		return null;
	}

	/** GUI-MSP-OPEN-03: desktop file drops use the same independent-document registration route. */
	@Test
	void fileDropCreatesTwoIndependentMpoDocuments() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousChooser = UiServices.getFileChooserProvider();
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		firstFile = Files.createTempFile("msp-file-drop-alpha-", ".mpo");
		secondFile = Files.createTempFile("msp-file-drop-beta-", ".mpo");
		writeProject(firstFile, "File drop Alpha");
		writeProject(secondFile, "File drop Beta");
		boolean[] accepted = new boolean[1];

		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — file-drop project Open GUI acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			window.setSize(1020, 620);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
			TransferHandler handler = window.getRootPane().getTransferHandler();
			accepted[0] = handler != null && handler.importData(window.getRootPane(), fileListTransferable(firstFile, secondFile));
		});
		assertTrue(accepted[0], "the main desktop window did not accept the file-list drop");
		FrameManager frames = manager.getFrameManager();
		GuiAcceptanceSupport.await(() -> frames.getAllFrames().size() == 2,
				"a two-file desktop drop did not create two project documents");
		assertTrue(manager.findFrameForProjectFile(firstFile.toString()) != null, () -> "opened files: " + openedFileNames(frames));
		assertTrue(manager.findFrameForProjectFile(secondFile.toString()) != null, () -> "opened files: " + openedFileNames(frames));
		GuiAcceptanceSupport.await(() -> usesSeparateDesktopWindows(),
				"file-drop projects were not presented as separate desktop windows");
		SwingUtilities.invokeAndWait(() -> frames.arrangeAll(WindowArrangement.TILE));
		capture(new com.microproject.ui.testsupport.GuiRobot(), "msp-file-drop-multiple-project-open.png");
	}

	private static List<String> openedFileNames(FrameManager frames) {
		List<String> names = new ArrayList<>();
		for (Object value : frames.getAllFrames()) {
			if (value instanceof DocumentFrame frame)
				names.add(frame.getProject().getFileName());
		}
		return names;
	}

	private static Transferable fileListTransferable(Path... files) {
		List<java.io.File> values = new ArrayList<>();
		for (Path file : files)
			values.add(file.toFile());
		return new Transferable() {
			@Override public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[] { DataFlavor.javaFileListFlavor }; }
			@Override public boolean isDataFlavorSupported(DataFlavor flavor) { return DataFlavor.javaFileListFlavor.equals(flavor); }
			@Override public Object getTransferData(DataFlavor flavor) {
				if (!isDataFlavorSupported(flavor)) throw new IllegalArgumentException("Unsupported flavor: " + flavor);
				return values;
			}
		};
	}

	private void capture(Robot robot, String artifactName) throws Exception {
		robot.waitForIdle();
		robot.delay(750);
		Path artifactDirectory = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		Files.createDirectories(artifactDirectory);
		Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
		BufferedImage image = robot.createScreenCapture(bounds);
		for (Path projectFile : List.of(firstFile, secondFile)) {
			DocumentFrame frame = manager.findFrameForProjectFile(projectFile.toString());
			Window documentWindow = SwingUtilities.getWindowAncestor(frame);
			assertTrue(documentWindow != null && hasRenderedWorkAreaPixels(image, bounds, documentWindow),
				"A tiled document window must have a rendered work area: " + projectFile.getFileName());
		}
		Path artifact = artifactDirectory.resolve(artifactName);
		Files.createDirectories(artifact.getParent());
		ImageIO.write(image, "png", artifact.toFile());
	}

	private static boolean hasRenderedWorkAreaPixels(BufferedImage image, Rectangle captureBounds, Window window) {
		java.awt.Point location = window.getLocationOnScreen();
		int x0 = Math.max(0, location.x - captureBounds.x + 12);
		int y0 = Math.max(0, location.y - captureBounds.y + 170);
		int x1 = Math.min(image.getWidth(), location.x - captureBounds.x + window.getWidth() - 12);
		int y1 = Math.min(image.getHeight(), location.y - captureBounds.y + window.getHeight() - 20);
		int renderedPixels = 0;
		for (int y = y0; y < y1; y += 3) for (int x = x0; x < x1; x += 3) {
			int rgb = image.getRGB(x, y);
			if (((rgb >>> 16) & 0xff) < 220 || ((rgb >>> 8) & 0xff) < 220 || (rgb & 0xff) < 220)
				renderedPixels++;
		}
		return renderedPixels > 100;
	}

	private boolean usesSeparateDesktopWindows() {
		DocumentFrame first = manager.findFrameForProjectFile(firstFile.toString());
		DocumentFrame second = manager.findFrameForProjectFile(secondFile.toString());
		Window firstWindow = first == null ? null : SwingUtilities.getWindowAncestor(first);
		Window secondWindow = second == null ? null : SwingUtilities.getWindowAncestor(second);
		return firstWindow != null && secondWindow != null && firstWindow != secondWindow
				&& firstWindow.isVisible() && secondWindow.isVisible();
	}

	private static void writeProject(Path target, String name) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name + " pool", undo), undo);
		project.initialize(false, false);
		project.setName(name);
		MpoFileImporter exporter = new MpoFileImporter();
		exporter.setProject(project);
		exporter.setFileName(target.toString());
		exporter.exportFile();
	}

	private static void writeProjectWithTask(Path target, String name) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name + " pool", undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.createScriptedTask().setName(name);
		MpoFileImporter exporter = new MpoFileImporter();
		exporter.setProject(project);
		exporter.setFileName(target.toString());
		exporter.exportFile();
	}

	private static void deleteMpoSidecars(Path file) throws Exception {
		if (file == null) return;
		Files.deleteIfExists(Path.of(file + ".lock"));
		String filename = file.getFileName().toString();
		int extension = filename.lastIndexOf('.');
		Path syncMetadata = file.resolveSibling(filename.substring(0, extension) + ".microproject-sync.json");
		Files.deleteIfExists(syncMetadata);
		Files.deleteIfExists(Path.of(syncMetadata + ".lock"));
		Path legacySyncMetadata = file.resolveSibling(filename.substring(0, extension) + ".projectlibre-sync.json");
		Files.deleteIfExists(legacySyncMetadata);
		Files.deleteIfExists(Path.of(legacySyncMetadata + ".lock"));
	}
}
