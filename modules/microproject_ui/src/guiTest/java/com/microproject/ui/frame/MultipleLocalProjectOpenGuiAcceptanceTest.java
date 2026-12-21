/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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
	private java.lang.reflect.Field isolatedPortfolioField;
	private com.microproject.model.task.ProjectFactory previousProjectFactory;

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
		if (isolatedPortfolioField != null && manager != null)
			GuiAcceptanceSupport.runOnEdtWithTimeout(() -> {
				for (DocumentFrame frame : manager.getFrameManager().getDocumentFrames()) {
					var session = frame.getProject().getCollaborationSession();
					if (session != null) session.stop();
				}
			}, "Stop isolated document collaboration");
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
		if (isolatedPortfolioField != null) isolatedPortfolioField.set(null, previousProjectFactory);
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
		SwingUtilities.invokeAndWait(() -> {
			DocumentFrame first = manager.findFrameForProjectFile(firstFile.toString());
			DocumentFrame second = manager.findFrameForProjectFile(secondFile.toString());
			DocumentFrame primary = SwingUtilities.getWindowAncestor(first) == window ? first : second;
			DocumentFrame secondaryDocument = primary == first ? second : first;
			Window secondaryOwner = SwingUtilities.getWindowAncestor(secondaryDocument);
			assertTrue(secondaryOwner != null && secondaryOwner != window && secondaryOwner.isShowing());
			var seenOwners = new java.util.ArrayList<Object>();
			var oldChooser = UiServices.getFileChooserProvider();
			var oldQueueUi = com.microproject.job.JobQueueUiServices.getProvider();
			boolean oldVisible = Environment.isVisible();
			try {
				Environment.setVisible(true);
				com.microproject.job.JobQueueUiServices.setProvider(new com.microproject.ui.util.SwingJobQueueUiProvider());
				UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
					@Override public String chooseFileName(boolean save, String hint, Object parent) {
						throw new AssertionError("Open should use the multi-selection chooser");
					}
					@Override public List<String> chooseFileNames(boolean save, String hint, Object parent) {
						assertTrue(!save);
						seenOwners.add(parent);
						return List.of();
					}
				});
				for (DocumentFrame document : List.of(primary, secondaryDocument)) {
					frames.activateFrame(document);
					assertEquals(document, manager.getCurrentFrame());
					manager.openLocalProject();
				}
				assertEquals(List.of(window, secondaryOwner), seenOwners);
				assertEquals(2, frames.getAllFrames().size(), "Cancelling Open must preserve both documents");
			} finally {
				UiServices.setFileChooserProvider(oldChooser);
				com.microproject.job.JobQueueUiServices.setProvider(oldQueueUi);
				Environment.setVisible(oldVisible);
			}
		});
		capture(new com.microproject.ui.testsupport.GuiRobot(), "msp-multiple-local-project-open.png");
		verifyInsertChooserAndConfirmation(frames);
	}

	private static javax.swing.JOptionPane findInsertOptionPane(java.awt.Component component) {
		if (component instanceof javax.swing.JOptionPane pane) return pane;
		if (component instanceof java.awt.Container container) {
			for (java.awt.Component child : container.getComponents()) {
				javax.swing.JOptionPane pane = findInsertOptionPane(child);
				if (pane != null) return pane;
			}
		}
		return null;
	}
	private void verifyInsertChooserAndConfirmation(FrameManager frames) throws Exception {
		Path child = Files.createTempFile("msp-insert-child-", ".mpo");
		try {
			writeProject(child, "Insert Child");
			byte[] firstBytes = Files.readAllBytes(firstFile);
			byte[] secondBytes = Files.readAllBytes(secondFile);
			byte[] childBytes = Files.readAllBytes(child);
			SwingUtilities.invokeAndWait(() -> {
				DocumentFrame a = manager.findFrameForProjectFile(firstFile.toString());
				DocumentFrame b = manager.findFrameForProjectFile(secondFile.toString());
				DocumentFrame primary = SwingUtilities.getWindowAncestor(a) == window ? a : b;
				DocumentFrame secondary = primary == a ? b : a;
				Window secondaryOwner = SwingUtilities.getWindowAncestor(secondary);
				assertTrue(secondaryOwner != null && secondaryOwner != window && secondaryOwner.isShowing());
				frames.activateFrame(secondary);
				var chooserBefore = UiServices.getFileChooserProvider();
				var picked = new AtomicReference<List<String>>(List.of());
				var pickedOwner = new AtomicReference<Object>();
				var dialogOwner = new AtomicReference<Window>();
				var decision = new java.util.concurrent.atomic.AtomicInteger(javax.swing.JOptionPane.CANCEL_OPTION);
				var timer = new javax.swing.Timer(20, event -> {
					for (Window owned : Window.getWindows()) {
						if (owned instanceof javax.swing.JDialog dialog && dialog.isShowing()
								&& com.microproject.i18n.Messages.getString("Text.insertProject").equals(dialog.getTitle())) {
							dialogOwner.set(dialog.getOwner());
							javax.swing.JOptionPane pane = findInsertOptionPane(dialog.getContentPane());
						if (pane != null) {
								pane.setValue(decision.get());
							} else {
								dialog.dispatchEvent(new java.awt.event.WindowEvent(dialog, java.awt.event.WindowEvent.WINDOW_CLOSING));
							}
						}
					}
				});
				UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
					@Override public String chooseFileName(boolean save, String hint, Object parent) {
						throw new AssertionError("Insert should keep multiple file selection");
					}
					@Override public List<String> chooseFileNames(boolean save, String hint, Object parent) {
						assertTrue(!save);
						assertEquals(secondary.getProject().getFileName(), hint);
						pickedOwner.set(parent);
						return picked.get();
					}
				});
				timer.start();
				try {
					var action = manager.new InsertProjectAction();
					var event = new java.awt.event.ActionEvent(secondaryOwner, java.awt.event.ActionEvent.ACTION_PERFORMED, "insertProject");
					action.actionPerformed(event);
					assertEquals(secondaryOwner, pickedOwner.get());
					assertEquals(null, dialogOwner.get(), "no confirmation after empty selection");
					picked.set(List.of(child.toString()));
					action.actionPerformed(event);
					assertEquals(secondaryOwner, dialogOwner.get(), "selected-file confirmation must have the document owner");
					assertTrue(!secondary.getProject().getSubprojectHandler().hasSubprojectReference(child.toString()), "cancel must not insert");
					dialogOwner.set(null);
					decision.set(javax.swing.JOptionPane.OK_OPTION);
					action.actionPerformed(event);
					assertEquals(secondaryOwner, dialogOwner.get());
					assertTrue(secondary.getProject().getSubprojectHandler().hasSubprojectReference(child.toString()), "confirm must insert selected child into its secondary master");
					assertTrue(!primary.getProject().getSubprojectHandler().hasSubprojectReference(child.toString()), "primary master must not be changed");
				} finally {
					timer.stop();
					UiServices.setFileChooserProvider(chooserBefore);
				}
			});
			assertTrue(java.util.Arrays.equals(firstBytes, Files.readAllBytes(firstFile)));
			assertTrue(java.util.Arrays.equals(secondBytes, Files.readAllBytes(secondFile)));
			assertTrue(java.util.Arrays.equals(childBytes, Files.readAllBytes(child)));
		} finally {
			Files.deleteIfExists(child);
		}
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

	/** A changed link must not cause File/Open to activate a different live document. */
	@Test
	void robotRetargetedAliasOpensBetaRealPathWithoutReplacingDirtyAlpha() throws Exception {
		robotRetargetedAliasOpensBetaWithoutReplacingDirtyAlpha(false, false);
	}

	@Test
	void robotRetargetedAliasRefusesSharedSidecarThenSelectsAlreadyOpenBeta() throws Exception {
		robotRetargetedAliasOpensBetaWithoutReplacingDirtyAlpha(true, false);
	}

	@Test
	void robotRetargetedAliasRefusesSameSidecarThroughADifferentParentSpelling() throws Exception {
		robotRetargetedAliasOpensBetaWithoutReplacingDirtyAlpha(true, true);
	}

	private void robotRetargetedAliasOpensBetaWithoutReplacingDirtyAlpha(boolean openThroughAlias,
			boolean spellOriginalViaLinkedDirectory) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance.");
		previousChooser = UiServices.getFileChooserProvider();
		previousClientSide = Environment.isClientSide();
		previousRibbonUi = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		Environment.setClientSide(true);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		new ApplicationStartupFactory(new String[0]); // install production Swing dispatch and chooser services
		// A disposed window does not itself remove projects from the process portfolio.
		// Keep these physical alias cases independent of previous acceptance windows.
		previousProjectFactory = com.microproject.model.task.ProjectFactory.getInstance();
		isolatedPortfolioField = com.microproject.model.task.ProjectFactory.class.getDeclaredField("projectFactory");
		isolatedPortfolioField.setAccessible(true);
		isolatedPortfolioField.set(null, com.microproject.model.task.ProjectFactory.createInstance());
		fixtureDirectory = Files.createTempDirectory("msp-open-retargeted-alias-");
		firstFile = fixtureDirectory.resolve("alpha.mpo");
		secondFile = fixtureDirectory.resolve("beta.mpo");
		writeProjectWithTask(firstFile, "Alpha Source", 887431L);
		writeProjectWithTask(secondFile, "Beta Source", 887431L);
		byte[] originalAlpha = Files.readAllBytes(firstFile);
		byte[] originalBeta = Files.readAllBytes(secondFile);
		Path alias = fixtureDirectory.resolve("link.mpo");
		try {
			Files.createSymbolicLink(alias, firstFile);
		} catch (java.io.IOException | UnsupportedOperationException | SecurityException unavailable) {
			Assumptions.assumeTrue(false, "Symbolic links are unavailable: " + unavailable);
		}
		Path linkedDirectory = fixtureDirectory.resolve("alternate-parent");
		if (spellOriginalViaLinkedDirectory)
			Files.createSymbolicLink(linkedDirectory, fixtureDirectory);
		Path firstAlias = spellOriginalViaLinkedDirectory ? linkedDirectory.resolve("link.mpo") : alias;
		var requested = new AtomicReference<>(firstAlias);
		var accepted = new java.util.concurrent.atomic.AtomicInteger();
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — Open retargeted alias", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			previousJobQueue = SessionFactory.getInstance().getLocalSession().getJobQueue();
			previousJobQueueCaptured = true;
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String selected, Object parent) { return null; }
				@Override public List<String> chooseFileNames(boolean save, String selected, Object parent) {
					if (save) return List.of();
					accepted.incrementAndGet();
					return List.of(requested.get().toString());
				}
			});
			window.setSize(1020, 620);
			window.setLocationByPlatform(true);
			window.setVisible(true);
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateMainWindow(robot);
		clickFileOpen(robot);
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(firstFile.toString()) != null,
			"File/Open of the original link did not load Alpha");
		DocumentFrame alpha = manager.findFrameForProjectFile(firstFile.toString());
		Project alphaProject = alpha.getProject();
		GuiAcceptanceSupport.await(() -> alphaProject.getCollaborationSession() != null, "Alpha collaboration must be attached");
		var alphaSession = alphaProject.getCollaborationSession();
		var alphaTask = alphaProject.getTaskOutlineIterator().next();
		assertTrue(alphaSession.tryAcquireTaskLock(alphaTask));
		if (spellOriginalViaLinkedDirectory) {
			Path alphaSidecar = Path.of(alphaSession.getSidecarFileName());
			Path realSpelling = fixtureDirectory.resolve("link.microproject-sync.json");
			org.junit.jupiter.api.Assertions.assertNotEquals(alphaSidecar, realSpelling);
			assertTrue(Files.isSameFile(alphaSidecar, realSpelling), "both parent spellings reach the same metadata file");
		}
		SwingUtilities.invokeAndWait(() -> {
			alphaTask.setName("Alpha unsaved edit");
			alphaProject.setDirty(true);
		});
		requested.set(firstFile);
		clickFileOpen(robot);
		assertEquals(2, accepted.get(), "the physical File/Open route did not select the original real path");
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(List.of(alpha), manager.getFrameManager().getDocumentFrames(),
				"the real path must reuse the already-open document for an unchanged link");
			assertEquals(alpha, manager.getCurrentFrame());
		});
		Files.delete(alias);
		Files.createSymbolicLink(alias, secondFile);
		if (openThroughAlias) {
			requested.set(alias);
			clickFileOpen(robot);
			assertEquals(3, accepted.get());
			String reason = com.microproject.i18n.Messages.getString("Message.openLocalProjectSidecarConflict");
			var notice = new AtomicReference<javax.swing.JDialog>();
			GuiAcceptanceSupport.await(() -> {
				for (java.awt.Window candidate : java.awt.Window.getWindows()) {
					if (candidate instanceof javax.swing.JDialog dialog && dialog.isShowing()
							&& containsOptionPaneMessage(dialog.getContentPane(), reason)) {
						notice.set(dialog);
						return true;
					}
				}
				return false;
			}, "the occupied alias must offer opening the physical file or closing the original");
			assertEquals(List.of(alpha), manager.getFrameManager().getDocumentFrames());
			assertEquals(alpha, manager.getCurrentFrame());
			assertTrue(alphaSession.getLocalLocks().contains(alphaTask.getUniqueId()));
			assertEquals(firstAlias.toString(), alphaProject.getFileName());
			click(robot, notice.get().getRootPane().getDefaultButton());
			GuiAcceptanceSupport.await(() -> !notice.get().isShowing(), "the occupied alias notice to close");
		}
		requested.set(secondFile);
		clickFileOpen(robot);
		assertEquals(openThroughAlias ? 4 : 3, accepted.get(), "the physical File/Open route did not select Beta");
		try {
			GuiAcceptanceSupport.await(() -> manager.getFrameManager().getDocumentFrames().size() == 2,
				"opening Beta after the symlink changes must open a second document");
		} catch (AssertionError absent) {
			SwingUtilities.invokeAndWait(() -> System.out.printf(
				"retarget open via %s; accepted=%s frames=%s active=%s Alpha dirty=%s%n",
				requested.get(), accepted.get(), manager.getFrameManager().getDocumentFrames().stream()
					.map(frame -> frame.getProject().getName()).toList(),
				manager.getCurrentFrame().getProject().getName(), alphaProject.needsSaving()));
			throw absent;
		}
		GuiAcceptanceSupport.await(() -> {
			var beta = manager.findFrameForProjectFile(secondFile.toString());
			return beta != null && beta.getProject().getCollaborationSession() != null;
		}, "Beta collaboration must have a separate session");
		var betaFrame = manager.findFrameForProjectFile(secondFile.toString());
		var betaProject = betaFrame.getProject();
		var betaTask = betaProject.getTaskOutlineIterator().next();
		var betaSession = betaProject.getCollaborationSession();
		assertEquals(alphaTask.getUniqueId(), betaTask.getUniqueId());
		org.junit.jupiter.api.Assertions.assertNotEquals(alphaProject.getDocumentId(), betaProject.getDocumentId());
		org.junit.jupiter.api.Assertions.assertNotEquals(alphaSession.getSidecarFileName(), betaSession.getSidecarFileName());
		assertTrue(betaSession.tryAcquireTaskLock(betaTask), "direct Beta opens with its own lease namespace");
		assertTrue(alphaSession.getLocalLocks().contains(alphaTask.getUniqueId()), "the original lease remains held");
		if (openThroughAlias) {
			SwingUtilities.invokeAndWait(() -> {
				manager.setCurrentFrame(alpha);
				// Exercise the exact File/Open callback without a fifth compositor-dependent click.
				manager.openLocalProjectsSequentially(new String[] { alias.toString() });
				assertEquals(betaFrame, manager.getCurrentFrame(),
					"an already-open physical Beta can be activated without joining the occupied sidecar");
				assertEquals(betaSession, betaProject.getCollaborationSession());
			});
		}
		SwingUtilities.invokeAndWait(() -> {
			var beta = manager.findFrameForProjectFile(secondFile.toString());
			assertEquals(2, manager.getFrameManager().getDocumentFrames().size());
			assertEquals(alpha, manager.findFrameForProjectFile(firstFile.toString()));
			assertEquals(beta, manager.findFrameForProjectFile(alias.toString()));
			assertEquals("Beta Source", beta.getProject().getName());
			assertEquals(beta, manager.getCurrentFrame());
			assertEquals("Alpha unsaved edit", alphaProject.getTasks().iterator().next().getName());
			assertTrue(alphaProject.needsSaving(), "opening the other document must not discard Alpha's unsaved edit");
		});
		org.junit.jupiter.api.Assertions.assertArrayEquals(originalAlpha, Files.readAllBytes(firstFile));
		org.junit.jupiter.api.Assertions.assertArrayEquals(originalBeta, Files.readAllBytes(secondFile));
	}

	private static boolean containsOptionPaneMessage(Component component, String message) {
		if (component instanceof javax.swing.JOptionPane pane && message.equals(pane.getMessage())) return true;
		if (component instanceof java.awt.Container container)
			for (Component child : container.getComponents())
				if (containsOptionPaneMessage(child, message)) return true;
		return false;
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
		fixtureDirectory = Files.createTempDirectory("msp-recent-alias-");
		Path alias = fixtureDirectory.resolve("recent-link.mpo");
		Path recentSelection;
		try {
			recentSelection = Files.createSymbolicLink(alias, secondFile);
		} catch (java.io.IOException | UnsupportedOperationException | SecurityException unavailable) {
			// Windows hosts without symlink privileges still run the existing direct-file journey.
			recentSelection = secondFile;
		}
		new RecentProjectStore().recordOpened(recentSelection.toString());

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
		JList<?> homeRecentList = awaitRecentListWithRow("officeBackstageHomeRecentList", recentSelection);
		if (recentSelection.equals(alias)) {
			// The Home list has already captured the other project under this alias.
			Files.delete(alias);
			Files.createSymbolicLink(alias, firstFile);
		}
		clickRecentRow(robot, homeRecentList, recentSelection);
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

		// The opened document has its own window. Tile them so the Robot hits the
		// intended File tab even when both windows initially occupy the same origin.
		SwingUtilities.invokeAndWait(() -> frames.arrangeAll(WindowArrangement.TILE));
		robot.waitForIdle();
		click(robot, fileTab);
		GuiAcceptanceSupport.await(() -> findNamedComponent(window.getRootPane(), "officeBackstageOverlay") != null,
				"File tab did not reopen Backstage");
		click(robot, findNamedComponent(window.getRootPane(), "officeBackstageNav-open"));
		Component recentLocation = findNamedComponent(window.getRootPane(), "officeBackstageCommand-RibbonRecentProjects");
		click(robot, recentLocation);
		GuiAcceptanceSupport.await(() -> findNamedComponent(window.getRootPane(), "officeBackstageOverlay") != null
				&& findNamedComponent(window.getRootPane(), "officeBackstageOpenRecentList") != null,
				"Recent Projects location opened another dialog instead of focusing the Open list");
		JList<?> openRecentList = awaitRecentListWithRow("officeBackstageOpenRecentList", secondFile);
		GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(openRecentList::isFocusOwner),
				"Recent Projects did not focus the Open list");
		clickRecentRow(robot, openRecentList, secondFile);
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(secondFile.toString()) != null,
				"Open recent row did not select the existing project");
		assertEquals(2, frames.getAllFrames().size(), "Open recent row must not duplicate the already open document");
		assertSame(manager.findFrameForProjectFile(secondFile.toString()), manager.getCurrentFrame(),
			"Open recent row must activate the already open document");
		assertTrue(existingProject.needsSaving(), "Open recent selection must preserve the other dirty document");
		capture(robot, "msp-recent-project-keeps-existing-document.png");
	}

	private JList<?> awaitRecentListWithRow(String listName, Path path) throws Exception {
		var selected = new AtomicReference<JList<?>>();
		GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> {
			Component candidate = findNamedComponent(window.getRootPane(), listName);
			if (!(candidate instanceof JList<?> list) || !list.isShowing()) return false;
			for (int i = 0; i < list.getModel().getSize(); i++) {
				Object value = list.getModel().getElementAt(i);
				if (value instanceof RecentProjectStore.Entry entry && sameRecentFile(entry.path(), path)) {
					selected.set(list);
					return true;
				}
			}
			return false;
		}), listName + " did not display the required recent row " + path);
		return selected.get();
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

	/**
	 * Windows temp paths can use 8.3 short names (RUNNER~1) while an opened project records its long real path.
	 * Resolve only the parent directory: following the row's own file would let a retargeted alias match the
	 * row of the document it now points to.
	 */
	private static boolean sameRecentFile(Path recorded, Path expected) {
		if (recorded.equals(expected.toAbsolutePath())) return true;
		Path recordedName = recorded.getFileName();
		Path expectedName = expected.toAbsolutePath().getFileName();
		Path recordedParent = recorded.toAbsolutePath().getParent();
		Path expectedParent = expected.toAbsolutePath().getParent();
		if (recordedName == null || expectedName == null || recordedParent == null || expectedParent == null) return false;
		if (!recordedName.toString().equalsIgnoreCase(expectedName.toString())) return false;
		try {
			return recordedParent.toRealPath().equals(expectedParent.toRealPath());
		} catch (java.io.IOException unavailable) {
			return false;
		}
	}

	private static void clickRecentRow(Robot robot, JList<?> list, Path path) throws Exception {
		java.awt.Point[] point = new java.awt.Point[1];
		SwingUtilities.invokeAndWait(() -> {
			int index = -1;
			for (int candidate = 0; candidate < list.getModel().getSize(); candidate++) {
				Object value = list.getModel().getElementAt(candidate);
				if (value instanceof RecentProjectStore.Entry entry && sameRecentFile(entry.path(), path)) {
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
		Rectangle bounds = com.microproject.ui.testsupport.GuiEnvironmentExtension.showingWindowsBounds();
		assertTrue(bounds != null, "An application window must be showing to capture evidence");
		BufferedImage image = com.microproject.ui.testsupport.GuiEnvironmentExtension.captureShowingWindowsOnly(robot, bounds);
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

	/** Issue #2226: Open, edit, Save As, then reopen the original while the copy stays open. */
	@Test
	void originalReopensBesideItsSaveAsCopyAndBothWindowsAreReused() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI acceptance coverage.");
		var factoryField = com.microproject.model.task.ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		var previousFactory = com.microproject.model.task.ProjectFactory.getInstance();
		var factory = com.microproject.model.task.ProjectFactory.createInstance();
		factoryField.set(null, factory);
		boolean wasClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Path folder = Files.createTempDirectory("msp-save-as-original-");
		fixtureDirectory = folder;
		Path original = folder.resolve("original.mpo");
		Path copy = folder.resolve("copy.mpo");
		try {
			writeProjectWithTask(original, "Original task");
			byte[] originalBytes = Files.readAllBytes(original);
			DataFactoryUndoController undo = new DataFactoryUndoController();
			Project placeholder = Project.createProject(ResourcePool.createRourcePool("Placeholder pool", undo), undo);
			placeholder.initialize(false, false);
			placeholder.setName("Placeholder");
			placeholder.setLocal(true);
			factory.addProject(placeholder, false, false);
			try (var app = com.microproject.ui.testsupport.GuiProjectWindow.open(placeholder)) {
				GraphicManager gm = app.manager();
				UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
					@Override public String chooseFileName(boolean save, String hint, Object parent) {
						return save ? copy.toString() : null;
					}
				});
				SwingUtilities.invokeAndWait(() -> gm.openRecentProject(original.toString()));
				GuiAcceptanceSupport.await(() -> onEdt(() -> gm.findFrameForProjectFile(original.toString()) != null),
					"the original did not open");
				DocumentFrame editedFrame = onEdt(() -> gm.findFrameForProjectFile(original.toString()));
				Project edited = onEdt(editedFrame::getProject);
				SwingUtilities.invokeAndWait(() -> {
					edited.getTaskOutlineIterator().next().setName("Copy-only edit");
					edited.setDirty(true);
					gm.activateDocumentWindow(editedFrame);
				});
				onEdt(() -> gm.saveLocalProject(true, null));
				GuiAcceptanceSupport.await(() -> Files.isRegularFile(copy) && onEdt(() -> !edited.needsSaving()
					&& !gm.getJobQueue().hasExecutingJobs()), "Save As to copy.mpo did not finish");
				assertEquals(copy.toString(), onEdt(edited::getFileName));
				assertArrayEquals(originalBytes, Files.readAllBytes(original), "Save As must not touch the original");
				int framesAfterSaveAs = onEdt(() -> gm.getFrameManager().getDocumentFrames().size());

				SwingUtilities.invokeAndWait(() -> gm.openRecentProject(original.toString()));
				GuiAcceptanceSupport.await(() -> onEdt(() -> gm.getFrameManager().getDocumentFrames().size() == framesAfterSaveAs + 1
					&& !gm.getJobQueue().hasExecutingJobs()), "the original did not open beside its copy");
				DocumentFrame originalFrame = onEdt(() -> gm.findFrameForProjectFile(original.toString()));
				assertTrue(originalFrame != null && originalFrame != editedFrame, "the original needs its own window");
				Project reopened = onEdt(originalFrame::getProject);
				assertTrue(reopened != edited, "the original may not show the copy's document");
				assertEquals("Original task", onEdt(() -> reopened.getTaskOutlineIterator().next().getName()));
				assertTrue(onEdt(() -> !reopened.needsSaving()), "opening the original must not dirty it");
				assertEquals("Copy-only edit", onEdt(() -> edited.getTaskOutlineIterator().next().getName()));
				assertEquals(copy.toString(), onEdt(edited::getFileName));
				assertTrue(onEdt(() -> !edited.needsSaving()), "the copy's saved state must not change");
				assertSame(editedFrame, onEdt(() -> gm.findFrameForProjectFile(copy.toString())));
				byte[] copyBytes = Files.readAllBytes(copy);

				SwingUtilities.invokeAndWait(() -> gm.openRecentProject(original.toString()));
				SwingUtilities.invokeAndWait(() -> gm.openRecentProject(copy.toString()));
				GuiAcceptanceSupport.await(() -> onEdt(() -> !gm.getJobQueue().hasExecutingJobs()), "reopen requests did not settle");
				assertEquals(framesAfterSaveAs + 1, (int) onEdt(() -> gm.getFrameManager().getDocumentFrames().size()),
					"reopening may not add windows");
				assertSame(originalFrame, onEdt(() -> gm.findFrameForProjectFile(original.toString())));
				assertSame(editedFrame, onEdt(() -> gm.findFrameForProjectFile(copy.toString())));
				assertArrayEquals(originalBytes, Files.readAllBytes(original), "reopening may not rewrite the original");
				assertArrayEquals(copyBytes, Files.readAllBytes(copy), "reopening may not rewrite the copy");
			}
		} finally {
			Environment.setClientSide(wasClientSide);
			factoryField.set(null, previousFactory);
		}
	}

	private static <T> T onEdt(java.util.function.Supplier<T> action) {
		return com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(action);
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
		writeProjectWithTask(target, name, 0L);
	}

	private static void writeProjectWithTask(Path target, String name, long taskUid) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name + " pool", undo), undo);
		project.initialize(false, false);
		project.setName(name);
		var task = project.createScriptedTask();
		task.setName(name);
		if (taskUid > 0L) task.setUniqueId(taskUid);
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
