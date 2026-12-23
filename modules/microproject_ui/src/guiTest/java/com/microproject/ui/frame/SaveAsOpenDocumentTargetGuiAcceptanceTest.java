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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.formdev.flatlaf.ui.FlatNativeWindowsLibrary;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.TestAwait;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.util.SwingAlertPresenter;
import com.microproject.ui.util.SwingFileChooserProvider;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.util.UiServices;

/** Save As onto the file of another open document stops before any write, in the real application. */
class SaveAsOpenDocumentTargetGuiAcceptanceTest {
	private static final Duration NATIVE_OVERWRITE_PROMPT_BUDGET = Duration.ofSeconds(30);

	@Test
	void saveAsOntoAnotherOpenDocumentsFileStopsBeforeWritingAndLaterSavesStillWork(@TempDir Path folder) throws Exception {
		var factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		var previousFactory = ProjectFactory.getInstance();
		var factory = ProjectFactory.createInstance();
		factoryField.set(null, factory);
		boolean wasClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		try {
			Path aFile = folder.resolve("a.mpo");
			Path bFile = folder.resolve("b.mpo");
			Path cFile = folder.resolve("c.mpo");
			Project a = createSavedProject(factory, "A", aFile);
			Project b = createSavedProject(factory, "B", bFile);
			byte[] aBytes = Files.readAllBytes(aFile);
			byte[] bBytes = Files.readAllBytes(bFile);

			try (GuiProjectWindow app = GuiProjectWindow.open(a)) {
				RecordingAlerts alerts = new RecordingAlerts();
				Alert.setPresenter(alerts);
				GraphicManager manager = app.manager();
				var selected = new AtomicReference<>(bFile);
				UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
					@Override public String chooseFileName(boolean save, String hint, Object parent) {
						return save ? selected.get().toString() : null;
					}
				});
				var frames = new DocumentFrame[2];
				SwingUtilities.invokeAndWait(() -> {
					frames[0] = manager.getFrameForProject(a);
					frames[1] = manager.addProjectFrame(b);
					rename(a, "Edited A");
					rename(b, "Edited B");
				});
				assertNotNull(frames[0]);
				assertNotNull(frames[1]);
				assertTrue(onEdt(() -> frames[0] != frames[1]));

				// Scenario 1: Save As from A onto B's open file.
				SwingUtilities.invokeAndWait(() -> manager.activateDocumentWindow(frames[0]));
				assertTrue(onEdt(() -> manager.getCurrentFrame().getProject() == a));
				onEdt(() -> manager.saveLocalProject(true, null));
				String expected = Messages.format("Message.saveTargetOpenInAnotherWindow", "b.mpo");
				TestAwait.awaitTrue(() -> alerts.warnings.contains(expected), Duration.ofSeconds(10),
					"the warning that b.mpo is open in another window");
				SwingUtilities.invokeAndWait(() -> { });
				assertEquals(List.of(expected), alerts.warnings);
				assertTrue(onEdt(() -> !manager.getJobQueue().hasExecutingJobs()));
				assertArrayEquals(aBytes, Files.readAllBytes(aFile));
				assertArrayEquals(bBytes, Files.readAllBytes(bFile));
				assertEquals(aFile.toString(), onEdt(a::getFileName));
				assertEquals(bFile.toString(), onEdt(b::getFileName));
				assertTrue(onEdt(a::needsSaving));
				assertTrue(onEdt(b::needsSaving));
				assertEquals("Edited B", onEdt(() -> b.getTaskOutlineIterator().next().getName()));
				assertEquals(2, onEdt(() -> manager.getFrameManager().getDocumentFrames().size()));
				assertTrue(onEdt(() -> manager.getFrameForProject(a) == frames[0] && manager.getFrameForProject(b) == frames[1]));

				// Scenario 2: Save As from A to a file no document has open still works.
				alerts.warnings.clear();
				selected.set(cFile);
				onEdt(() -> manager.saveLocalProject(true, null));
				TestAwait.awaitTrue(() -> Files.isRegularFile(cFile) && onEdt(() -> !manager.getJobQueue().hasExecutingJobs()),
					Duration.ofSeconds(15), "Save As to a file that is not open");
				assertEquals("Edited A", readMpo(cFile).getTaskOutlineIterator().next().getName());
				assertEquals(cFile.toString(), onEdt(a::getFileName));
				assertArrayEquals(bBytes, Files.readAllBytes(bFile));
				assertTrue(alerts.warnings.isEmpty(), "a free target shows no warning: " + alerts.warnings);

				// Scenario 3: an ordinary Save of B writes its own file without a warning.
				SwingUtilities.invokeAndWait(() -> manager.activateDocumentWindow(frames[1]));
				assertTrue(onEdt(() -> manager.getCurrentFrame().getProject() == b));
				onEdt(() -> manager.saveLocalProject(false, null));
				TestAwait.awaitTrue(() -> onEdt(() -> !b.needsSaving() && !manager.getJobQueue().hasExecutingJobs()),
					Duration.ofSeconds(15), "the ordinary Save of b.mpo");
				assertFalse(java.util.Arrays.equals(bBytes, Files.readAllBytes(bFile)), "Save wrote B's edit");
				assertEquals("Edited B", readMpo(bFile).getTaskOutlineIterator().next().getName());
				assertEquals(bFile.toString(), onEdt(b::getFileName));
				assertTrue(alerts.warnings.isEmpty(), "an ordinary Save shows no warning: " + alerts.warnings);
			} finally {
				Alert.setPresenter(new SwingAlertPresenter());
			}
		} finally {
			Environment.setClientSide(wasClientSide);
			factoryField.set(null, previousFactory);
		}
	}

	/** Independent windows share a manager but not a native dialog owner. */
	@Test
	void secondDocumentOwnsBothSettingsDialogs(@TempDir Path folder) throws Exception {
		checkSecondaryWindow(folder, SecondaryRoute.SETTINGS);
	}

	@Test
	void secondDocumentOwnsFirstSaveThroughItsWindowShortcut(@TempDir Path folder) throws Exception {
		checkSecondaryWindow(folder, SecondaryRoute.SWING_SAVE);
	}

	@Test
	void secondDocumentOwnsNativeFirstSaveThroughItsWindowShortcut(@TempDir Path folder) throws Exception {
		Assumptions.assumeTrue(FlatNativeWindowsLibrary.isLoaded(), "The native chooser requires FlatLaf on Windows.");
		checkSecondaryWindow(folder, SecondaryRoute.NATIVE_SAVE);
	}

	private enum SecondaryRoute { SETTINGS, SWING_SAVE, NATIVE_SAVE }

	private static void checkSecondaryWindow(Path folder, SecondaryRoute route) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		var factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		var previous = ProjectFactory.getInstance();
		var factory = ProjectFactory.createInstance();
		factoryField.set(null, factory);
		boolean wasClient = Environment.isClientSide();
		Environment.setClientSide(true);
		var previousQueueProvider = com.microproject.job.JobQueueUiServices.getProvider();
		com.microproject.job.JobQueueUiServices.setProvider(new com.microproject.ui.util.SwingJobQueueUiProvider());
		try {
			Path original = folder.resolve("original-a.mpo");
			Path output = folder.resolve("second-b.mpo");
			Project a = createSavedProject(factory, "A", original);
			byte[] initial = Files.readAllBytes(original);
			a.setReadOnly(true); // B must not change this independently open original.
			try (GuiProjectWindow app = GuiProjectWindow.open(a)) {
				GraphicManager manager = app.manager();
				assertEquals(app.window(), onEdt(() -> SwingUtilities.getWindowAncestor(manager.getCurrentFrame())));
				Project b = createProject("B");
				DocumentFrame second = onEdt(() -> {
					app.window().setAlwaysOnTop(false); // The fixture pins A by default; the product does not.
					factory.addProject(b, false, false);
					DocumentFrame frame = manager.addProjectFrame(b);
					rename(b, "Only in the second document");
					manager.activateDocumentWindow(frame);
					return frame;
				});
				java.awt.Window window = onEdt(() -> SwingUtilities.getWindowAncestor(second));
				assertNotNull(window);
				assertTrue(window != app.window(), "the fixture must have two native windows");
				SwingUtilities.invokeAndWait(() -> {
					// Match the reported flow: the second document is maximized and the user is in it.
					window.setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
					window.toFront();
					window.requestFocus();
				});
				clickVisibleTaskName(app.robot(), second);
				awaitDocumentFocus(window, manager, second);
				if (route == SecondaryRoute.SETTINGS) {
					for (Runnable open : List.<Runnable>of(second::doCriticalChainDialog, second::doLevelResourcesDialog)) {
						SwingUtilities.invokeLater(open);
						GuiAcceptanceSupport.await(() -> onEdt(() -> showingSettings() != null && showingSettings().isFocused()),
							"the leveling dialog did not receive keyboard focus");
						assertEquals(window, onEdt(() -> showingSettings().getOwner()));
						assertEquals(second, onEdt(manager::getCurrentFrame));
						AbstractButton close = GuiAcceptanceSupport.findShowingButtonByText(onEdt(SaveAsOpenDocumentTargetGuiAcceptanceTest::showingSettings),
							com.microproject.ui.dialog.UsabilityStrings.text("common.close"));
						WindowAcceptanceAssertions.clickComponent(app.robot(), close);
						awaitDocumentFocus(window, manager, second);
					}
					assertArrayEquals(initial, Files.readAllBytes(original));
					return;
				}
				if (route == SecondaryRoute.NATIVE_SAVE)
					System.clearProperty("flatlaf.useSystemFileChooser"); // GuiProjectWindow restores it on close.
				for (boolean cancel : List.of(true, false)) {
					if (route == SecondaryRoute.NATIVE_SAVE)
						chooseNativeSaveTarget(app, window, second, output, cancel);
					else
						chooseSwingSaveTarget(app, window, second, output, cancel);
					if (cancel) {
						assertFalse(Files.exists(output));
						assertTrue(onEdt(b::needsSaving));
					}
				}
				TestAwait.awaitTrue(() -> Files.isRegularFile(output) && onEdt(() ->
					!manager.getJobQueue().hasExecutingJobs() && !b.needsSaving()), Duration.ofSeconds(15), "B's save to complete");
				assertEquals("Only in the second document", readMpo(output).getTaskOutlineIterator().next().getName());
				Path recorded = Path.of(onEdt(b::getFileName));
				assertTrue(Files.isSameFile(output, recorded), () -> "Expected B to reference " + output + " but was " + recorded);
				assertArrayEquals(initial, Files.readAllBytes(original));
			}
		} finally {
			com.microproject.job.JobQueueUiServices.setProvider(previousQueueProvider);
			Environment.setClientSide(wasClient);
			factoryField.set(null, previous);
		}
	}

	private static void pressSaveShortcut(Robot robot) {
		int modifier = (Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()
			& java.awt.event.InputEvent.META_DOWN_MASK) != 0 ? KeyEvent.VK_META : KeyEvent.VK_CONTROL;
		robot.keyPress(modifier);
		try {
			robot.keyPress(KeyEvent.VK_S);
			robot.keyRelease(KeyEvent.VK_S);
		} finally {
			robot.keyRelease(modifier);
		}
	}

	private static void chooseSwingSaveTarget(GuiProjectWindow app, java.awt.Window window, DocumentFrame second,
			Path output, boolean cancel) throws Exception {
		pressSaveShortcut(app.robot());
		GuiAcceptanceSupport.await(() -> onEdt(() -> showingSaveChooser() != null), "Ctrl+S did not open Save As");
		SwingUtilities.invokeAndWait(() -> {
			var chooser = showingSaveChooser();
			assertEquals(window, SwingUtilities.getWindowAncestor(chooser).getOwner());
			assertEquals(second, app.manager().getCurrentFrame());
			if (!cancel) chooser.setSelectedFile(output.toFile());
		});
		var chooser = onEdt(SaveAsOpenDocumentTargetGuiAcceptanceTest::showingSaveChooser);
		var button = GuiAcceptanceSupport.findShowingButtonByText(chooser, onEdt(() ->
			javax.swing.UIManager.getString(cancel ? "FileChooser.cancelButtonText" : "FileChooser.saveButtonText", chooser.getLocale())));
		WindowAcceptanceAssertions.clickComponent(app.robot(), button);
		awaitDocumentFocus(window, app.manager(), second);
	}

	private static void chooseNativeSaveTarget(GuiProjectWindow app, java.awt.Window window, DocumentFrame second,
			Path output, boolean cancel) throws Exception {
		long firstHwnd = onEdt(() -> FlatNativeWindowsLibrary.getHWND(app.window()));
		long secondHwnd = onEdt(() -> FlatNativeWindowsLibrary.getHWND(window));
		assertTrue(firstHwnd != 0 && secondHwnd != 0 && firstHwnd != secondHwnd, "two distinct document HWNDs required");
		String route = cancel ? "second-document-first-save-cancel" : "second-document-first-save";
		int calls = app.chooserFileNameCalls().get();
		Robot robot = app.robot();
		var provider = UiServices.getFileChooserProvider();
		var chooserActive = new AtomicBoolean();
		UiServices.setFileChooserProvider((save, suggested, parent) -> {
			chooserActive.set(true);
			try {
				return provider.chooseFileName(save, suggested, parent);
			} finally {
				chooserActive.set(false);
			}
		});
		try (var probe = RibbonExternalCommandGuiAcceptanceTest.PreparedNativeChooserProbe.start(route)) {
			probe.awaitPrepared();
			awaitDocumentFocus(window, app.manager(), second);
			pressSaveShortcut(robot);
			probe.startReadinessDeadline();
			String snapshot = RibbonExternalCommandGuiAcceptanceTest.awaitNativeChooserSnapshot(probe, route);
			RibbonExternalCommandGuiAcceptanceTest.parseNativeCancelControl(
				snapshot, route, ProcessHandle.current().pid(), secondHwnd);
			assertEquals(calls + 1, app.chooserFileNameCalls().get(), "Ctrl+S must enter the default chooser once");
			assertEquals(second, onEdt(app.manager()::getCurrentFrame));
			assertTrue(chooserActive.get(), "the native chooser must still be modal before input");
			if (!cancel) pasteNativeChooserText(robot, output.toString());
			int key = cancel ? KeyEvent.VK_ESCAPE : KeyEvent.VK_ENTER;
			robot.keyPress(key);
			robot.keyRelease(key);
			robot.waitForIdle();
			GuiAcceptanceSupport.await(() -> !chooserActive.get(), "the native chooser did not return");
			awaitDocumentFocus(window, app.manager(), second);
		} finally {
			UiServices.setFileChooserProvider(provider);
			// Lost document focus after the chooser returned must never send Escape to another window.
			if (chooserActive.get()) {
				robot.keyPress(KeyEvent.VK_ESCAPE);
				robot.keyRelease(KeyEvent.VK_ESCAPE);
			}
		}
	}

	/** The center of a full spreadsheet can be below its viewport on the hosted desktop. */
	private static void clickVisibleTaskName(Robot robot, DocumentFrame frame) throws Exception {
		var sheet = onEdt(frame::getActiveSpreadSheet);
		java.util.function.Supplier<java.awt.Rectangle> visibleCell = () -> {
			if (!sheet.isShowing() || !sheet.isEnabled()) return null;
			var project = frame.getProject();
			int row = sheet.taskNodeToViewRow(project.getTaskModel().search(project.getTaskOutlineIterator().next()));
			if (row < 0) return null;
			for (int column = 0; column < sheet.getColumnCount(); column++) {
				if (sheet.isNameFieldColumn(column))
					return sheet.getCellRect(row, column, false).intersection(sheet.getVisibleRect());
			}
			return null;
		};
		TestAwait.awaitTrue(() -> {
			var point = onEdt(() -> {
				var cell = visibleCell.get();
				if (cell == null || cell.width < 5 || cell.height < 5) return null;
				var center = new java.awt.Point(cell.x + cell.width / 2, cell.y + cell.height / 2);
				SwingUtilities.convertPointToScreen(center, sheet);
				return center;
			});
			if (point == null) return false;
			robot.mouseMove(point.x, point.y);
			robot.waitForIdle();
			return onEdt(() -> {
				var cell = visibleCell.get();
				var pointer = sheet.getMousePosition();
				return cell != null && pointer != null && cell.contains(pointer);
			});
		}, Duration.ofSeconds(8), "Robot to enter the visible task name cell of the second document");
		try {
			robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		} finally {
			robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		}
		robot.waitForIdle();
	}

	private static void awaitDocumentFocus(java.awt.Window window, GraphicManager manager, DocumentFrame expected) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> showingSettings() == null && showingSaveChooser() == null),
			"a modal remained open instead of returning to the initiating document");
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == expected),
			"the active project changed to a different document");
		GuiAcceptanceSupport.await(() -> onEdt(window::isFocused), "the initiating document did not receive keyboard focus");
	}

	private static com.microproject.ui.dialog.ResourceLevelingDialogBox showingSettings() {
		return java.util.Arrays.stream(java.awt.Window.getWindows()).filter(java.awt.Window::isShowing)
			.filter(com.microproject.ui.dialog.ResourceLevelingDialogBox.class::isInstance)
			.map(com.microproject.ui.dialog.ResourceLevelingDialogBox.class::cast).findFirst().orElse(null);
	}

	private static javax.swing.JFileChooser showingSaveChooser() {
		return java.util.Arrays.stream(java.awt.Window.getWindows()).filter(java.awt.Window::isShowing)
			.flatMap(w -> UiComponentWalker.flatten(w).stream()).filter(javax.swing.JFileChooser.class::isInstance)
			.map(javax.swing.JFileChooser.class::cast).filter(c -> c.isShowing() && c.getDialogType() == javax.swing.JFileChooser.SAVE_DIALOG)
			.findFirst().orElse(null);
	}

	/** The real Windows Save As route: File > Save As command, the native chooser typed with a Robot, then its overwrite prompt. */
	@Test
	void realNativeChooserSaveAsOntoAnotherOpenDocumentsFileStopsBeforeWriting(@TempDir Path folder) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Assumptions.assumeTrue(FlatNativeWindowsLibrary.isLoaded(), "The real Windows native chooser requires FlatLaf's Windows native library.");
		var factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		var previousFactory = ProjectFactory.getInstance();
		var factory = ProjectFactory.createInstance();
		factoryField.set(null, factory);
		boolean wasClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Robot[] chooserRobot = new Robot[1];
		var chooserReturned = new AtomicBoolean();
		try {
			Path aFile = folder.resolve("a.mpo");
			Path bFile = folder.resolve("b.mpo");
			Project a = createSavedProject(factory, "A", aFile);
			Project b = createSavedProject(factory, "B", bFile);
			byte[] aBytes = Files.readAllBytes(aFile);
			byte[] bBytes = Files.readAllBytes(bFile);

			try (GuiProjectWindow app = GuiProjectWindow.open(a)) {
				RecordingAlerts alerts = new RecordingAlerts();
				Alert.setPresenter(alerts);
				GraphicManager manager = app.manager();
				// GuiProjectWindow forces the Swing chooser; this test needs the real native one.
				System.clearProperty("flatlaf.useSystemFileChooser");
				SwingFileChooserProvider nativeProvider = new SwingFileChooserProvider();
				var chooserStarted = new AtomicBoolean();
				UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
					@Override public String chooseFileName(boolean save, String hint, Object parent) {
						chooserStarted.set(true);
						try { return nativeProvider.chooseFileName(save, hint, parent); }
						finally { chooserReturned.set(true); }
					}
				});
				var frames = new DocumentFrame[2];
				SwingUtilities.invokeAndWait(() -> {
					frames[0] = manager.getFrameForProject(a);
					frames[1] = manager.addProjectFrame(b);
					rename(a, "Edited A");
					rename(b, "Edited B");
				});
				SwingUtilities.invokeAndWait(() -> manager.activateDocumentWindow(frames[0]));
				assertTrue(onEdt(() -> manager.getCurrentFrame().getProject() == a));
				Robot robot = app.robot();
				chooserRobot[0] = robot;
				app.activate();

				AbstractButton fileTab = GuiAcceptanceSupport.findShowingButtonByText(app.window(),
					ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("FileRibbonTask.title"));
				WindowAcceptanceAssertions.clickComponent(robot, fileTab);
				clickNamed(app, "officeBackstageNav-saveAs");
				String chooserHandle;
				var probe = RibbonExternalCommandGuiAcceptanceTest.PreparedNativeChooserProbe.start("save-as-open-document");
				try {
					probe.awaitPrepared();
					clickNamed(app, "officeBackstageCommand-RibbonSaveProjectAs");
					GuiAcceptanceSupport.await(chooserStarted::get, "the native Save As chooser was not invoked");
					probe.startReadinessDeadline();
					chooserHandle = RibbonExternalCommandGuiAcceptanceTest.requireNativeCancelControl(
						RibbonExternalCommandGuiAcceptanceTest.awaitNativeChooserSnapshot(probe, "save-as-open-document"),
						"save-as-open-document").dialogHandle;
				} finally {
					probe.close();
				}
				pasteNativeChooserText(robot, bFile.toString());
				robot.keyPress(KeyEvent.VK_ENTER);
				robot.keyRelease(KeyEvent.VK_ENTER);
				robot.waitForIdle();
				// The chooser asks whether to replace the existing b.mpo: answer Yes, as a user would,
				// but only once that prompt is the foreground native dialog (#2974).
				answerNativeOverwritePromptYes(robot, chooserReturned, chooserHandle);
				GuiAcceptanceSupport.await(chooserReturned::get, "the native Save As chooser did not return");

				String expected = Messages.format("Message.saveTargetOpenInAnotherWindow", "b.mpo");
				TestAwait.awaitTrue(() -> alerts.warnings.contains(expected), Duration.ofSeconds(10),
					"the warning that b.mpo is open in another window");
				SwingUtilities.invokeAndWait(() -> { });
				assertEquals(List.of(expected), alerts.warnings);
				assertTrue(onEdt(() -> !manager.getJobQueue().hasExecutingJobs()));
				assertArrayEquals(aBytes, Files.readAllBytes(aFile));
				assertArrayEquals(bBytes, Files.readAllBytes(bFile));
				assertEquals(aFile.toString(), onEdt(a::getFileName));
				assertEquals(bFile.toString(), onEdt(b::getFileName));
				assertTrue(onEdt(a::needsSaving));
				assertTrue(onEdt(b::needsSaving));
				assertEquals("Edited B", onEdt(() -> b.getTaskOutlineIterator().next().getName()));
				assertEquals(2, onEdt(() -> manager.getFrameManager().getDocumentFrames().size()));
				assertTrue(onEdt(() -> manager.getFrameForProject(a) == frames[0] && manager.getFrameForProject(b) == frames[1]));
			} finally {
				Alert.setPresenter(new SwingAlertPresenter());
			}
		} finally {
			if (chooserRobot[0] != null && !chooserReturned.get()) {
				chooserRobot[0].keyPress(KeyEvent.VK_ESCAPE);
				chooserRobot[0].keyRelease(KeyEvent.VK_ESCAPE);
				chooserRobot[0].waitForIdle();
			}
			Environment.setClientSide(wasClientSide);
			factoryField.set(null, previousFactory);
		}
	}

	/**
	 * Sends Y to the native chooser's overwrite prompt only after a desktop snapshot shows that prompt as the
	 * foreground dialog. A Y sent earlier lands in the chooser and leaves the prompt unanswered (#2974).
	 * Returns without a key when the chooser returns on its own, because then no prompt was shown.
	 */
	private static void answerNativeOverwritePromptYes(Robot robot, AtomicBoolean chooserReturned, String chooserHandle) throws Exception {
		long targetPid = ProcessHandle.current().pid();
		long deadline = System.nanoTime() + NATIVE_OVERWRITE_PROMPT_BUDGET.toNanos();
		String snapshot = "(no snapshot)";
		int snapshots = 0;
		while (!chooserReturned.get() && System.nanoTime() < deadline) {
			snapshot = RibbonExternalCommandGuiAcceptanceTest.captureNativeWindowState("save-as-open-document-overwrite-prompt");
			snapshots++;
			if (chooserReturned.get()) return;
			String prompt = foregroundNativeOverwritePrompt(snapshot, targetPid, chooserHandle);
			if (prompt != null) {
				System.err.println("Native overwrite prompt " + prompt + " is the foreground dialog after " + snapshots
					+ " snapshot(s); sending Y");
				robot.keyPress(KeyEvent.VK_Y);
				robot.keyRelease(KeyEvent.VK_Y);
				robot.waitForIdle();
				return;
			}
			Thread.sleep(250);
		}
		if (!chooserReturned.get())
			throw new AssertionError("the native overwrite prompt did not become the foreground dialog within "
				+ NATIVE_OVERWRITE_PROMPT_BUDGET.toSeconds() + " s (" + snapshots + " snapshots); last snapshot=" + snapshot);
	}

	/**
	 * Returns the handle of the chooser's overwrite prompt when the snapshot shows it as the foreground dialog, or null.
	 * The prompt is a visible, enabled #32770 dialog of this process that is the foreground window (or owns it), while
	 * its exact Save As owner is disabled and it shows its answer controls: either Win32 Yes (6) and No (7) buttons, or,
	 * for the task dialog that Windows 10 and later use for "Confirm Save As", a visible DirectUIHWND content pane, whose
	 * buttons are not separate windows (CI run 51359275176 showed the real prompt with only that pane).
	 */
	static String foregroundNativeOverwritePrompt(String snapshot, long targetPid, String chooserHandle) {
		String pid = Long.toString(targetPid);
		String foregroundHandle = null;
		String foregroundPid = null;
		List<Map<String, String>> dialogs = new ArrayList<>();
		List<Map<String, String>> children = new ArrayList<>();
		for (String line : snapshot.split("\\R")) {
			if (line.startsWith("foreground ")) {
				Map<String, String> foreground = RibbonExternalCommandGuiAcceptanceTest.parseFields(line);
				foregroundHandle = foreground.get("hwnd");
				foregroundPid = foreground.get("pid");
			} else if (line.startsWith("ownedDialog ")) {
				Map<String, String> dialog = RibbonExternalCommandGuiAcceptanceTest.parseFields(line);
				if (pid.equals(dialog.get("pid")) && pid.equals(dialog.get("ownerPid")) && "#32770".equals(dialog.get("class"))
						&& Boolean.parseBoolean(dialog.get("visible"))) dialogs.add(dialog);
			} else if (line.startsWith("nativeChild ")) {
				var child = RibbonExternalCommandGuiAcceptanceTest.parseFields(line);
				if (pid.equals(child.get("pid")) && Boolean.parseBoolean(child.get("visible"))
						&& Boolean.parseBoolean(child.get("enabled"))) children.add(child);
			}
		}
		if (foregroundHandle == null || !pid.equals(foregroundPid)) return null;
		boolean blockedChooser = chooserHandle != null && dialogs.stream().anyMatch(dialog ->
			chooserHandle.equalsIgnoreCase(dialog.get("hwnd")) && "false".equalsIgnoreCase(dialog.get("enabled")));
		if (!blockedChooser) return null;
		String foreground = foregroundHandle;
		List<String> prompts = dialogs.stream().filter(dialog -> Boolean.parseBoolean(dialog.get("enabled")))
			.filter(dialog -> chooserHandle.equalsIgnoreCase(dialog.get("owner")))
			.map(dialog -> dialog.get("hwnd"))
			.filter(handle -> handle != null && (hasWin32YesNoButtons(handle, children) || hasTaskDialogContent(handle, children)))
			.filter(handle -> handle != null && (handle.equalsIgnoreCase(foreground) || children.stream().anyMatch(child ->
				handle.equalsIgnoreCase(child.get("dialog")) && foreground.equalsIgnoreCase(child.get("hwnd")))))
			.toList();
		return prompts.size() == 1 ? prompts.get(0) : null;
	}

	private static boolean hasWin32YesNoButtons(String dialog, List<Map<String, String>> children) {
		return List.of("6", "7").stream().allMatch(id -> children.stream().anyMatch(child ->
			dialog.equalsIgnoreCase(child.get("dialog")) && "Button".equalsIgnoreCase(child.get("class"))
				&& id.equals(child.get("controlId"))));
	}

	private static boolean hasTaskDialogContent(String dialog, List<Map<String, String>> children) {
		return children.stream().anyMatch(child ->
			dialog.equalsIgnoreCase(child.get("dialog")) && "DirectUIHWND".equals(child.get("class")));
	}

	private static void clickNamed(GuiProjectWindow app, String name) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(app.window(), name) != null), "File command did not appear: " + name);
		WindowAcceptanceAssertions.clickComponent(app.robot(), onEdt(() -> named(app.window(), name)));
	}

	private static AbstractButton named(Component root, String name) {
		return UiComponentWalker.flatten(root).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(button -> button.isShowing() && button.isEnabled() && name.equals(button.getName()))
			.findFirst().orElse(null);
	}

	private static void pasteNativeChooserText(Robot robot, String value) {
		Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(value), null);
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_ALT);
		robot.keyPress(KeyEvent.VK_N);
		robot.keyRelease(KeyEvent.VK_N);
		robot.keyRelease(KeyEvent.VK_ALT);
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_V);
		robot.keyRelease(KeyEvent.VK_V);
		robot.keyRelease(KeyEvent.VK_CONTROL);
	}

	private static void rename(Project project, String name) {
		project.getTaskOutlineIterator().next().setName(name);
		project.setDirty(true);
	}

	private static Project createProject(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("Save As " + name, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Save As " + name);
		project.setLocal(true);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		task.setName("Task " + name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return project;
	}

	private static Project createSavedProject(ProjectFactory factory, String name, Path file) throws Exception {
		Project project = createProject(name);
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		project.setFileName(file.toString());
		project.setOpenedFileIdentity(OpenProjectFileIdentity.capture(file.toString()));
		project.markSaved();
		factory.addProject(project, false, false);
		return project;
	}

	private static Project readMpo(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		return reader.getProject();
	}

	private static final class RecordingAlerts implements AlertPresenter {
		final List<Object> warnings = new CopyOnWriteArrayList<>();
		@Override public void warn(Object message, Object parent) { warnings.add(message); }
		@Override public void error(Object message, Object parent) { warnings.add("error: " + message); }
		@Override public int confirmYesNo(Object message) { return Alert.YES_OPTION; }
		@Override public int confirm(Object message) { return Alert.YES_OPTION; }
		@Override public boolean okCancel(Object message) { return true; }
		@Override public String renameProject(String name, Set<String> projectNames, boolean saveAs) { return name; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}
