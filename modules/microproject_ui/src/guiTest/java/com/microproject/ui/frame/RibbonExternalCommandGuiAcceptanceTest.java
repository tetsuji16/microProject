/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiJourney.InputMechanism;
import java.awt.Component;
import java.awt.Container;
import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.GraphicsConfiguration;
import java.awt.IllegalComponentStateException;
import java.awt.AWTEvent;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.prefs.Preferences;
import java.time.Duration;
import java.time.Instant;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.util.function.BooleanSupplier;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.formdev.flatlaf.ui.FlatNativeWindowsLibrary;
import com.microproject.ui.dialog.AbstractDialog;
import com.microproject.ui.dialog.AboutDialog;
import com.microproject.ui.dialog.HelpDialog;
import com.microproject.ui.dialog.LocaleDialog;
import com.microproject.ui.dialog.LicenseDialog;
import com.microproject.ui.dialog.ProjectDialog;
import com.microproject.ui.dialog.ProjectInformationDialog;
import com.microproject.ui.dialog.PreferencesDialogBox;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.print.PrintPreviewFrame;
import com.microproject.job.JobQueue;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.view.configuration.CellStyles;
import com.microproject.configuration.Init;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.MenuManager;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.ui.frame.workspace.NamedFrame;
import com.microproject.preference.ConfigurationFile;
import com.microproject.session.SessionFactory;
import com.microproject.i18n.Messages;
import com.microproject.ui.testsupport.EdtSamples;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.NativeChooserProbeCompletion;
import com.microproject.ui.testsupport.RibbonGuiButton;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.StandaloneDesktopTestSupport;
import com.microproject.ui.testsupport.DialogLayoutAssertions;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.util.Environment;
import com.microproject.util.Alert;
import com.microproject.util.UiDispatch;
import com.microproject.ui.util.SwingFileChooserProvider;
import com.microproject.util.UiServices;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Verifies the real File-ribbon command pipeline rather than a recording
 * ActionMap.  A dispatch-only test can pass while the production action is
 * disabled, throws, or returns before showing its dialog.
 */
class RibbonExternalCommandGuiAcceptanceTest {
	private static final Duration NATIVE_CHOOSER_READINESS_BUDGET = Duration.ofSeconds(30);
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousNewLook;
	private boolean previousClientSide;
	private UiServices.FileChooserProvider previousChooser;
	private String previousSystemChooserProperty;
	private WindowTrace saveWindowTrace;
	private JobQueue previousJobQueue;
	private Path importedMpp;
	private Path mpoSaveTarget;
	private Path mpoSavedCopy;
	private Path mppSaveDirectory;
	private Path restartFirstProject;
	private Path restartSecondProject;
	private Preferences localePreferences;
	private String previousLocalePreference;
	private Locale previousDefaultLocale;
	private Locale previousFormatLocale;
	private Locale previousDisplayLocale;
	private RibbonDisplayMode previousRibbonDisplayMode;
	private boolean fixtureSwingDispatcherInstalled;


	private void installFixtureSwingDispatcher() {
		// Directly-constructed windows do not pass through StartupFactory. Do
		// not replace or later reset the service if startup already installed it.
		if (!SwingUiDispatcher.callAndWait(UiDispatch::isDispatchThread)) {
			UiDispatch.setDispatcher(new SwingUiDispatcher());
			fixtureSwingDispatcherInstalled = true;
		}
	}

	@BeforeEach
	void showRibbonCommandsForAcceptance() {
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
	}

	@AfterEach
	void closeWindow() throws Exception {
		if (saveWindowTrace != null) saveWindowTrace.close();
		try {
			if (manager != null) SwingUtilities.invokeAndWait(manager::cleanUp);
			if (window != null) SwingUtilities.invokeAndWait(window::dispose);
		} finally {
			if (fixtureSwingDispatcherInstalled) UiDispatch.setDispatcher(null);
		}
		Alert.setPresenter(null);
		Environment.setNewLook(previousNewLook);
		Environment.setClientSide(previousClientSide);
		UiServices.setFileChooserProvider(previousChooser);
		if (previousSystemChooserProperty == null)
			System.clearProperty("flatlaf.useSystemFileChooser");
		else
			System.setProperty("flatlaf.useSystemFileChooser", previousSystemChooserProperty);
		if (previousJobQueue != null || manager != null)
			SessionFactory.getInstance().setJobQueue(previousJobQueue);
		if (mppSaveDirectory != null && Files.exists(mppSaveDirectory)) {
			// The projects saved here may still be finishing their close work on another thread.
			com.microproject.ui.testsupport.GuiEnvironmentExtension.awaitClosedProjectFilesReleased();
			List<Path> cleanupPaths;
			// This directory belongs only to this fixture; do not follow symlinks.
			try (var paths = Files.walk(mppSaveDirectory)) {
				cleanupPaths = paths.sorted(java.util.Comparator.reverseOrder()).toList();
			}
			// Close the directory stream before deleting files on Windows.
			for (Path path : cleanupPaths) Files.deleteIfExists(path);
		}
		if (restartFirstProject != null) Files.deleteIfExists(restartFirstProject);
		if (restartSecondProject != null) Files.deleteIfExists(restartSecondProject);
		if (localePreferences != null) {
			if (previousLocalePreference == null) localePreferences.remove("locale");
			else localePreferences.put("locale", previousLocalePreference);
			localePreferences.flush();
			Locale.setDefault(previousDefaultLocale);
			Locale.setDefault(Locale.Category.FORMAT, previousFormatLocale);
			Locale.setDefault(Locale.Category.DISPLAY, previousDisplayLocale);
			Messages.reset();
		}
		for (Window open : Window.getWindows()) {
			if (open instanceof ProjectDialog || open instanceof PreferencesDialogBox || open instanceof LocaleDialog
				|| open instanceof HelpDialog || open instanceof AboutDialog) {
				open.dispose();
			}
		}
		if (previousRibbonDisplayMode != null) {
			RibbonDisplayPreferences.save(previousRibbonDisplayMode);
			previousRibbonDisplayMode = null;
		}
	}

	/** GUI-RIBBON-FILE-02: Open each legacy POD shape once, edit it, then Save As and reopen native MPO. */
	@Test
	void robotOpensPodEmbeddedAndPlainXmlRecoveryFromTheFileRibbon(
			@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		Path sample = Path.of(System.getProperty("microproject.project.dir"), "samples", "June_1_sample.pod");
		byte[] sampleBytes = Files.readAllBytes(sample);
		byte[] separator = com.microproject.persistence.PodFormatIdentifiers.EMBEDDED_XML_SEPARATOR
			.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
		int separatorOffset = indexOf(sampleBytes, separator);
		assertTrue(separatorOffset >= 0, "fixed POD fixture must contain embedded MSPDI XML");
		byte[] plainXml = java.util.Arrays.copyOfRange(sampleBytes, separatorOffset + separator.length, sampleBytes.length);
		byte[] envelope = "Legacy POD envelope\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
		byte[] embeddedRecovery = new byte[envelope.length + separator.length + plainXml.length];
		System.arraycopy(envelope, 0, embeddedRecovery, 0, envelope.length);
		System.arraycopy(separator, 0, embeddedRecovery, envelope.length, separator.length);
		System.arraycopy(plainXml, 0, embeddedRecovery, envelope.length + separator.length, plainXml.length);
		Path nativePod = Files.write(directory.resolve("native.pod"), sampleBytes);
		Path embeddedPod = Files.write(directory.resolve("embedded.pod"), embeddedRecovery);
		Path plainPod = Files.write(directory.resolve("plain.pod"), plainXml);
		installFixtureSwingDispatcher();
		PodSaveQueueTrace saveQueue = new PodSaveQueueTrace();
		createWindow("microProject — Legacy sample File/Open acceptance", saveQueue);
		AtomicReference<Path> openPath = new AtomicReference<>();
		AtomicReference<Path> savePath = new AtomicReference<>();
		var chooserCalls = new java.util.concurrent.CopyOnWriteArrayList<String>();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				Path destination = (save ? savePath : openPath).get();
				if (save) {
					DocumentFrame current = SwingUtilities.isEventDispatchThread() ? manager.getCurrentFrame() : null;
					chooserCalls.add("target=" + destination + " suggested=" + selectedFileName
						+ " edt=" + SwingUtilities.isEventDispatchThread()
						+ " owner=" + (parent == window) + " project=" + podIdentity(current == null ? null : current.getProject()));
				}
				return destination == null ? null : destination.toString();
			}
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		// getAllFrames() may initialize the Swing project selector on its first call.
		int unrelatedFrames = SwingUiDispatcher.callAndWait(() -> manager.getFrameManager().getAllFrames().size());
		for (Path source : List.of(nativePod, embeddedPod, plainPod)) {
			byte[] original = Files.readAllBytes(source);
			var originalTime = Files.getLastModifiedTime(source);
			openPath.set(source);
			activateWindowForRobot(robot);
			clickBackstageOpenTile(robot);
			GuiAcceptanceSupport.await(() -> podJourneyFrameSettled(source),
				"File/Open did not finish the project load from " + source.getFileName());
			DocumentFrame recoveredFrame = SwingUiDispatcher.callAndWait(() -> {
				assertEquals(unrelatedFrames + 1, manager.getFrameManager().getAllFrames().size(),
					"one open action must publish exactly one POD frame");
				return manager.findFrameForProjectFile(source.toString());
			});
			Project recovered = recoveredFrame.getProject();
			assertNotNull(recovered, "File/Open must publish a project model for " + source.getFileName());
			assertRecoveredJuneProject(recovered, source);
			assertFalse(recovered.needsSaving(), "opening a legacy project must not mark it dirty");
			assertArrayEquals(original, Files.readAllBytes(source), "opening must not mutate source bytes");
			assertEquals(originalTime, Files.getLastModifiedTime(source));

			String editedName = "Edited " + source.getFileName();
			SwingUtilities.invokeAndWait(() -> editRecoveredPodTask(recoveredFrame, editedName));
			assertTrue(recovered.needsSaving(), "the open model must now contain a real unsaved edit");
			Path target = directory.resolve(source.getFileName() + ".mpo");
			savePath.set(target);
			int callsBefore = chooserCalls.size();
			int requestsBefore = saveQueue.requests.size();
			int routesBefore = saveQueue.routes.size();
			AbstractButton button = findCommandButton(window.getRibbonPanel(), "RibbonSaveProjectAs", robot);
			var clickReceipt = new java.util.concurrent.CopyOnWriteArrayList<String>();
			String geometry = SwingUiDispatcher.callAndWait(() -> {
				button.addActionListener(event -> clickReceipt.add("action edt=" + SwingUtilities.isEventDispatchThread()));
				button.addMouseListener(new java.awt.event.MouseAdapter() {
					@Override public void mousePressed(MouseEvent event) { clickReceipt.add("pressed " + event.getPoint()); }
					@Override public void mouseReleased(MouseEvent event) { clickReceipt.add("released " + event.getPoint()); }
				});
				return "button=" + button.getName() + " bounds=" + button.getBounds()
					+ " screen=" + button.getLocationOnScreen() + " visibleRect=" + button.getVisibleRect()
					+ " window=" + window.getBounds() + " beforeRoute=" + manager.getLastRibbonCommandResult();
			});
			click(robot, button);
			try {
				GuiAcceptanceSupport.await(() -> Files.isRegularFile(target) && podJourneyFrameSettled(target)
					&& !recovered.needsSaving(), "Save As did not commit the edited project as a native file");
			} catch (AssertionError failure) {
				String receipt = SwingUiDispatcher.callAndWait(() -> {
					DocumentFrame current = manager.getCurrentFrame();
					DocumentFrame found = manager.findFrameForProjectFile(target.toString());
					return geometry + " source=" + source + " target=" + target
						+ " gestures=" + clickReceipt + " chooserCalls=" + chooserCalls.stream().skip(callsBefore).toList()
						+ " jobs=" + saveQueue.describeSince(requestsBefore)
						+ " dispatches=" + saveQueue.routes.stream().skip(routesBefore).toList()
						+ " route=" + manager.getLastRibbonCommandResult()
						+ " expectedProject=" + podIdentity(recovered) + " modelFile=" + recovered.getFileName()
						+ " currentProject=" + podIdentity(current == null ? null : current.getProject())
						+ " targetFrame=" + podIdentity(found) + " expectedFrame=" + podIdentity(recoveredFrame)
						+ " registered=" + (ProjectFactory.getInstance().findFromId(recovered.getUniqueId()) == recovered)
						+ " managerQueue=" + podIdentity(manager.getJobQueue())
						+ " factoryQueue=" + podIdentity(SessionFactory.getInstance().getJobQueue())
						+ " sessionQueue=" + podIdentity(SessionFactory.getInstance().getLocalSession().getJobQueue())
						+ " executing=" + manager.getJobQueue().hasExecutingJobs()
						+ " dirty=" + recovered.needsSaving() + " regularFile=" + Files.isRegularFile(target)
						+ " backstage=" + (findNamedShowing(window, "officeBackstageOverlay") != null);
				});
				throw new AssertionError("POD Save As receipt: " + receipt, failure);
			}
			System.out.println("POD Save As succeeded source=" + source + " gestures=" + clickReceipt
				+ " chooserCalls=" + chooserCalls.stream().skip(callsBefore).toList()
				+ " dispatches=" + saveQueue.routes.stream().skip(routesBefore).toList()
				+ " jobs=" + saveQueue.describeSince(requestsBefore));
			try (var archive = new java.util.zip.ZipFile(target.toFile())) {
				assertNotNull(archive.getEntry("META-INF/manifest.xml"), "Save As must produce a native MPO container");
			}

			click(robot, findCommandButton(window.getRibbonPanel(), "RibbonCloseProject", robot));
			GuiAcceptanceSupport.await(() -> podJourneyCloseSettled(recovered, target, unrelatedFrames),
				"the saved model and its close transport did not settle before reopening");
			openPath.set(target);
			activateWindowForRobot(robot);
			clickBackstageOpenTile(robot);
			GuiAcceptanceSupport.await(() -> podJourneyFrameSettled(target), "the native MPO did not reopen");
			Project reopened = SwingUiDispatcher.callAndWait(() -> {
				assertEquals(unrelatedFrames + 1, manager.getFrameManager().getAllFrames().size());
				return manager.findFrameForProjectFile(target.toString()).getProject();
			});
			assertFalse(reopened == recovered, "reopen must load a fresh model");
			assertTrue(reopened.getTaskList().stream().anyMatch(task -> editedName.equals(task.getName())),
				"the edit must persist in the current native format");
			assertFalse(reopened.needsSaving(), "opening the converted file must not mark it dirty");
			assertArrayEquals(original, Files.readAllBytes(source), "Save As and reopen must leave the POD intact");
			assertEquals(originalTime, Files.getLastModifiedTime(source));
			click(robot, findCommandButton(window.getRibbonPanel(), "RibbonCloseProject", robot));
			GuiAcceptanceSupport.await(() -> podJourneyCloseSettled(reopened, target, unrelatedFrames),
				"each reopened model and its close transport must settle before continuing");
		}
		var recorder = com.microproject.ui.testsupport.GuiRunRecorder.current();
		assertEquals(0, recorder.countOnThread("edt-violation", "microproject-callback-dispatch-"),
			"document callbacks must not mutate Swing from the fallback dispatcher");
		assertEquals(0, recorder.countOnThread("edt-violation", Thread.currentThread().getName()),
			"the test worker must not initialize or mutate Swing components");
	}

	private static String podIdentity(Object value) {
		return value == null ? "null" : value.getClass().getSimpleName() + "@"
			+ Integer.toHexString(System.identityHashCode(value));
	}

	/** Test-only, observational wrapper of the real queue admission path. */
	private static final class PodSaveQueueTrace extends JobQueue {
		private record Request(com.microproject.job.Job job, boolean edt,
				java.util.concurrent.atomic.AtomicReference<Boolean> admitted) {}
		private final java.util.concurrent.CopyOnWriteArrayList<Request> requests =
			new java.util.concurrent.CopyOnWriteArrayList<>();
		private final java.util.concurrent.CopyOnWriteArrayList<String> routes =
			new java.util.concurrent.CopyOnWriteArrayList<>();

		PodSaveQueueTrace() { super("GraphicManager", false); }

		@Override public boolean tryScheduleOrCoalesce(com.microproject.job.Job job,
				java.util.function.Consumer<com.microproject.job.Job> completion) {
			if (!"saveProject".equals(job.getName())) return super.tryScheduleOrCoalesce(job, completion);
			Request request = new Request(job, SwingUtilities.isEventDispatchThread(), new AtomicReference<>());
			requests.add(request);
			boolean accepted = super.tryScheduleOrCoalesce(job, completion);
			request.admitted().set(accepted);
			return accepted;
		}

		String describeSince(int index) {
			return requests.stream().skip(index).map(request -> "name=" + request.job().getName()
				+ " key=" + request.job().getQueueAdmissionKey() + " identity=" + podIdentity(request.job())
				+ " edt=" + request.edt() + " admitted=" + request.admitted().get()
				+ " state=" + request.job().getState() + " failure=" + request.job().getFailureException())
				.toList().toString();
		}
	}

	private static void editRecoveredPodTask(DocumentFrame frame, String editedName) {
		Project project = frame.getProject();
		Task task = project.getTaskList().stream().filter(candidate -> "Kickoff".equals(candidate.getName()))
			.findFirst().orElseThrow();
		var sheet = frame.getTopSpreadSheet();
		int row = sheet.taskNodeToViewRow(project.getTaskModel().search(task));
		int column = -1;
		for (int candidate = 0; candidate < sheet.getColumnCount(); candidate++) {
			if (sheet.isNameFieldColumn(candidate)) {
				column = candidate;
				break;
			}
		}
		assertTrue(row >= 0 && column >= 0 && sheet.isCellEditable(row, column),
			"the recovered task must be editable in the visible task table");
		assertTrue(sheet.editCellAt(row, column), "the real task cell editor did not open");
		var nameCell = org.junit.jupiter.api.Assertions.assertInstanceOf(
			com.microproject.ui.view.spreadsheet.renderer.NameCellComponent.class, sheet.getEditorComponent());
		var text = org.junit.jupiter.api.Assertions.assertInstanceOf(
			javax.swing.text.JTextComponent.class, nameCell.getTextComponent());
		text.setText(editedName);
		assertEquals("Kickoff", task.getName(), "typing must not change the task before the cell commits");
		assertTrue(sheet.getCellEditor().stopCellEditing(), "the actual cell editor did not commit");
		assertEquals(editedName, task.getName(), "the table edit must change the recovered task");
	}

	private boolean podJourneyFrameSettled(Path path) {
		return SwingUiDispatcher.callAndWait(() -> {
			DocumentFrame frame = manager.findFrameForProjectFile(path.toString());
			return frame != null && frame == manager.getCurrentFrame() && !manager.getJobQueue().hasExecutingJobs();
		});
	}

	private boolean podJourneyCloseSettled(Project closedProject, Path target, int remainingFrames) {
		// The frame detaches before the close worker finishes writing/removing workspace metadata.
		// Wait for the exact document's close reservation before reusing or deleting its directory.
		return SwingUiDispatcher.callAndWait(() -> manager.findFrameForProjectFile(target.toString()) == null
			&& manager.getFrameManager().getAllFrames().size() == remainingFrames
			&& !ProjectFactory.getInstance().hasPendingClose(closedProject)
			&& !manager.getJobQueue().hasExecutingJobs());
	}

	private static void assertRecoveredJuneProject(Project project, Path source) {
		assertEquals("June 1 Sample Project", project.getName(), source.getFileName() + " recovered project name");
		assertTrue(project.getTaskList().stream().anyMatch(task -> "Kickoff".equals(task.getName())),
			source.getFileName() + " must publish MSPDI tasks, not a partial serialized project");
		assertTrue(project.getTaskList().stream().anyMatch(task -> "Scope check".equals(task.getName())),
			source.getFileName() + " must include sibling MSPDI task state");
	}

	private static int indexOf(byte[] bytes, byte[] sequence) {
		outer: for (int offset = 0; offset <= bytes.length - sequence.length; offset++) {
			for (int index = 0; index < sequence.length; index++)
				if (bytes[offset + index] != sequence[index]) continue outer;
			return offset;
		}
		return -1;
	}

	@Test
	void robotCloseSaveDeclinesXlsxThenSavesNewAndImportedProjectsAsMpo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Robot requires a desktop session");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		previousSystemChooserProperty = System.getProperty("flatlaf.useSystemFileChooser");
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		mppSaveDirectory = Files.createTempDirectory("close-save-mpo-");
		Path mpp = mppSaveDirectory.resolve("import.mpp");
		Files.copy(Path.of(System.getProperty("microproject.project.dir"), "modules",
			"microproject_exchange", "testdata", "New Product.mpp"), mpp);
		byte[] original = Files.readAllBytes(mpp);
		createWindow("microProject — close Save native file acceptance");
		Alert.setPresenter(new SwingAlertPresenter());
		AtomicReference<Path> openPath = new AtomicReference<>(mpp);
		AtomicReference<Path> savePath = new AtomicReference<>();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String suggested, Object parent) {
				return (save ? savePath : openPath).get().toString();
			}
			@Override public List<String> chooseFileNames(boolean save, String suggested, Object parent) {
				return List.of(chooseFileName(save, suggested, parent));
			}
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		AtomicReference<Project> created = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> created.set(
			com.microproject.model.task.ProjectFactory.getInstance().createProject()));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getProject() == created.get(), "new project did not register a document frame");
		for (boolean imported : new boolean[] {false, true}) {
			if (imported) {
				openPath.set(mpp);
				activateWindowForRobot(robot);
				clickBackstageOpenTile(robot);
				GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(mpp.toString()) != null,
					"File > Open did not load MPP fixture");
			}
			DocumentFrame frame = imported ? manager.findFrameForProjectFile(mpp.toString()) : manager.getCurrentFrame();
			Project project = frame.getProject();
			String originalPath = project.getFileName();
			String changedName = imported ? "Edited imported task" : "Edited new task";
			SwingUtilities.invokeAndWait(() -> {
				Task task = imported ? project.getTaskOutlineIterator().next() : project.createScriptedTask();
				task.setName(changedName);
				if (imported) task.setManuallyScheduled(!task.isManuallyScheduled());
			});
			assertTrue(project.needsSaving());
			List<String> expectedRows = outlineRows(project);
			List<String> expectedTasks = taskNames(project);
			Path xlsx = mppSaveDirectory.resolve((imported ? "imported" : "new") + ".xlsx");
			Path mpo = mppSaveDirectory.resolve((imported ? "imported" : "new") + ".mpo");
			savePath.set(xlsx);
			confirmSaveFromClose(robot);
			GuiAcceptanceSupport.await(() -> visibleOptionDialog() != null
				&& flatten(visibleOptionDialog()).stream().anyMatch(component ->
					component instanceof javax.swing.JOptionPane pane && Messages.getString("Message.closeSaveExportOnly")
						.equals(pane.getMessage())), "XLSX close-save must explain that an MPO save is needed");
			robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
			robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> visibleOptionDialog() == null, "warning did not dismiss");
			assertEquals(frame, manager.getCurrentFrame());
			assertEquals(originalPath, project.getFileName());
			assertTrue(project.needsSaving());
			assertEquals(expectedRows, outlineRows(project));
			assertFalse(Files.exists(xlsx), "closing is not an explicit Excel export");

			savePath.set(mpo);
			confirmSaveFromClose(robot);
			GuiAcceptanceSupport.await(() -> Files.isRegularFile(mpo) && manager.getCurrentFrame() != frame,
				"MPO save must finish and close the original frame");
			openPath.set(mpo);
			activateWindowForRobot(robot);
			clickBackstageOpenTile(robot);
			GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(mpo.toString()) != null,
				"File > Open did not reopen the saved MPO");
			Project reopened = manager.findFrameForProjectFile(mpo.toString()).getProject();
			// The grid's initially generated void rows are not project data.
			assertEquals(expectedTasks, taskNames(reopened));
			assertTrue(taskNames(reopened).contains(changedName));
			click(robot, findCommandButton(window.getRibbonPanel(), "RibbonCloseProject", robot));
			GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(mpo.toString()) == null,
				"reopened clean project did not close");
		}
		assertArrayEquals(original, Files.readAllBytes(mpp));
	}

	private static List<String> taskNames(Project project) {
		List<String> names = new ArrayList<>();
		project.getTaskOutlineIterator().forEachRemaining(task -> names.add(task.getName()));
		return names;
	}

	private void confirmSaveFromClose(Robot robot) throws Exception {
		activateWindowForRobot(robot);
		click(robot, findCommandButton(window.getRibbonPanel(), "RibbonCloseProject", robot));
		GuiAcceptanceSupport.await(() -> visibleOptionDialog() != null, "File > Close did not prompt to save");
		click(robot, findButton(visibleOptionDialog(), UsabilityStrings.text("dialog.yes", "Yes")));
	}

	/** GUI-MPO-SAVE-01: ordinary Save of imported MPP and POD sources asks for MPO and preserves each source. */
	@Test
	void robotSavesImportedMppAsMpoAndCancellationOrOverwriteRefusalKeepsSource() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		previousSystemChooserProperty = System.getProperty("flatlaf.useSystemFileChooser");
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		com.microproject.ui.testsupport.SwingFileChooser.select();
		Alert.setPresenter(new SwingAlertPresenter());
		SwingFileChooserProvider swingChooser = new SwingFileChooserProvider();
		mppSaveDirectory = Files.createTempDirectory("mpp-save-as-mpo-");
		importedMpp = mppSaveDirectory.resolve("Imported sample.mpp");
		mpoSaveTarget = mppSaveDirectory.resolve("Imported sample.mpo");
		mpoSavedCopy = mppSaveDirectory.resolve("Saved MPP project.mpo");
		Path mppFixture = Path.of(System.getProperty("microproject.project.dir"), "modules", "microproject_exchange", "testdata", "New Product.mpp");
		Files.copy(mppFixture, importedMpp);
		Path podSource = mppSaveDirectory.resolve("June_1_sample.pod");
		Path podFixture = Path.of(System.getProperty("microproject.project.dir"), "samples", "June_1_sample.pod");
		Files.copy(podFixture, podSource);
		Path podOverwriteTarget = mppSaveDirectory.resolve("June_1_sample.mpo");
		Path podSavedCopy = mppSaveDirectory.resolve("Saved POD project.mpo");
		AtomicReference<Path> openPath = new AtomicReference<>(importedMpp);
		createWindow("microProject — imported project Save acceptance");
		saveWindowTrace = new WindowTrace();
		saveWindowTrace.open();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				return swingChooser.chooseFileName(save, selectedFileName, parent);
			}
			@Override public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
				return save ? List.of() : List.of(openPath.get().toString());
			}
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindowForRobot(robot);
		exerciseOrdinarySaveAsToMpo(robot, openPath, importedMpp, mpoSaveTarget, mpoSavedCopy,
			Files.readAllBytes(importedMpp));
		click(robot, findCommandButton(window.getRibbonPanel(), "RibbonCloseProject", robot));
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(mpoSavedCopy.toString()) == null,
			"saved MPP import did not close before the POD Save As route");
		openPath.set(podSource);
		exerciseOrdinarySaveAsToMpo(robot, openPath, podSource, podOverwriteTarget, podSavedCopy,
			Files.readAllBytes(podSource));
		exerciseInsertedRowSurvivesSaveCloseAndReopen(robot, openPath, podSavedCopy);
		Path scalarXmlFixture = Path.of(System.getProperty("microproject.project.dir"), "modules",
			"microproject_exchange", "testdata", "Assignment Baseline Scalars.xml");
		Path scalarXml = mppSaveDirectory.resolve("assignment-baseline-scalars.xml");
		Path scalarMpo = mppSaveDirectory.resolve("assignment-baseline-scalars.mpo");
		Files.copy(scalarXmlFixture, scalarXml);
		click(robot, findCommandButton(window.getRibbonPanel(), "RibbonCloseProject", robot));
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(podSavedCopy.toString()) == null,
			"POD-saved project did not close before the separate MSPDI fixture route");
		openPath.set(scalarXml);
		activateWindowForRobot(robot);
		clickBackstageOpenTile(robot);
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(scalarXml.toString()) != null,
			"File/Open did not import the fixed MSPDI assignment-baseline fixture");
		Project scalarProject = manager.findFrameForProjectFile(scalarXml.toString()).getProject();
		Task baselineTask = scalarProject.getTaskList().stream()
			.filter(candidate -> "Assignment baseline task".equals(candidate.getName())).findFirst().orElseThrow();
		assertTrue(baselineTask instanceof com.microproject.model.task.NormalTask);
		com.microproject.model.task.NormalTask normalBaselineTask = (com.microproject.model.task.NormalTask) baselineTask;
		assertEquals("Baseline test resource", ((com.microproject.model.assignment.Assignment)
			normalBaselineTask.getAssignments().iterator().next()).getResource().getName());
		assertEquals(null, normalBaselineTask.getSnapshot(Integer.valueOf(0)),
			"assignment-only baseline import must not create a task baseline");
		com.microproject.model.assignment.Assignment scalarAssignment =
			(com.microproject.model.assignment.Assignment) normalBaselineTask.getAssignments().iterator().next();
		assertEquals(Instant.parse("2026-10-05T17:00:00Z").toEpochMilli(),
			scalarAssignment.getBaselineValues(0).start());
		assertEquals(null, scalarAssignment.getBaselineValues(0).finish(), "slot 0 Finish is intentionally missing");
		assertEquals(Long.valueOf(8L * 60L * 60L * 1000L), scalarAssignment.getBaselineValues(0).work());
		assertEquals(Long.valueOf(0L), scalarAssignment.getBaselineValues(9).work());
		assertEquals(Instant.parse("2026-10-07T17:00:00Z").toEpochMilli(),
			scalarAssignment.getBaselineValues(10).start());
		assertEquals(Instant.parse("2026-10-08T17:00:00Z").toEpochMilli(),
			scalarAssignment.getBaselineValues(10).finish());
		assertEquals(Long.valueOf(4L * 60L * 60L * 1000L), scalarAssignment.getBaselineValues(10).work());
		DocumentFrame scalarFrame = manager.findFrameForProjectFile(scalarXml.toString());
		SwingUtilities.invokeAndWait(() -> {
			baselineTask.setName("Edited assignment baseline task");
			baselineTask.setManuallyScheduled(true);
		});
		assertTrue(scalarProject.needsSaving(), "real baseline-project edit must make ordinary Save eligible");
		List<String> expectedScalarBaselines = assignmentBaselineSemantics(scalarProject);
		saveWindowTrace = new WindowTrace();
		saveWindowTrace.open();
		activateWindowForRobot(robot);
		SwingUtilities.invokeAndWait(() -> manager.getFrameManager().activateFrame(scalarFrame));
		try {
			GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() == scalarFrame
					&& scalarFrame.getProject() == scalarProject
					&& manager.getAction("SaveProjectAs").isEnabled(),
				"the scalar XML document did not become active with Save As enabled");
		} catch (AssertionError failure) {
			DocumentFrame activeFrame = manager.getCurrentFrame();
			boolean saveAsEnabled = manager.getAction("SaveProjectAs").isEnabled();
			throw new AssertionError(failure.getMessage() + " (expectedFrame=" + scalarFrame
				+ ", expectedProject=" + (scalarFrame == null ? null : scalarFrame.getProject())
				+ ", registeredFrames=" + manager.getFrameManager().getAllFrames()
				+ ", activeFrame=" + activeFrame + ", activeProject="
				+ (activeFrame == null ? null : activeFrame.getProject()) + ", SaveAsEnabled=" + saveAsEnabled + ")", failure);
		}
		AbstractButton scalarSaveAs = findCommandButton(window.getRibbonPanel(), "RibbonSaveProjectAs", robot);
		assertTrue(scalarSaveAs.isShowing() && scalarSaveAs.isEnabled(),
			"Backstage Save As must be enabled and visible for the active scalar XML project");
		click(robot, scalarSaveAs);
		awaitWithWindowTrace(() -> visibleFileChooserDialog() != null,
			"Save As of an MSPDI import did not open the file chooser");
		Window scalarChooserWindow = visibleFileChooserDialog();
		awaitWithWindowTrace(() -> scalarChooserWindow.isActive()
			&& KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() != null
			&& SwingUtilities.getWindowAncestor(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner())
				== scalarChooserWindow,
			"Save As chooser did not own keyboard focus");
		JFileChooser scalarChooser = findFileChooser(visibleFileChooserDialog());
		assertEquals(scalarMpo.getFileName().toString(), scalarChooser.getSelectedFile().getName(),
			"Save As must default an imported MSPDI XML project to the native MPO format");
		click(robot, selectFileChooserSaveButton(visibleFileChooserDialog()));
		awaitWithWindowTrace(() -> scalarMpo.toFile().isFile()
			&& scalarMpo.toString().equals(scalarProject.getFileName()) && !scalarProject.needsSaving(),
			"MSPDI assignment baseline project was not saved as MPO");
		MpoFileImporter scalarReader = new MpoFileImporter();
		scalarReader.setFileName(scalarMpo.toString());
		Files.createDirectories(guiArtifactDirectory());
		Files.copy(scalarMpo, guiArtifactDirectory().resolve("issue919-scalar-before-reload.mpo"),
			java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		scalarReader.importFile();
		Project scalarReopened = scalarReader.getProject();
		com.microproject.model.task.NormalTask reopenedBaselineTask = (com.microproject.model.task.NormalTask)
			scalarReopened.getTaskList().stream()
				.filter(candidate -> "Edited assignment baseline task".equals(candidate.getName())).findFirst().orElseThrow();
		assertEquals(expectedScalarBaselines, assignmentBaselineSemantics(scalarReopened),
			"MPO reopen must preserve physical MSPDI assignment baseline values");
		com.microproject.model.assignment.Assignment reopenedScalarAssignment =
			(com.microproject.model.assignment.Assignment) reopenedBaselineTask.getAssignments().iterator().next();
		assertEquals(scalarAssignment.getBaselineValues(0), reopenedScalarAssignment.getBaselineValues(0));
		assertEquals(scalarAssignment.getBaselineValues(9), reopenedScalarAssignment.getBaselineValues(9));
		assertEquals(scalarAssignment.getBaselineValues(10), reopenedScalarAssignment.getBaselineValues(10));
	}

	/** GUI-MPO-SAVE-02: Insert, Save over the MPO, close and reopen keeps the rows and leaves only project files. */
	private void exerciseInsertedRowSurvivesSaveCloseAndReopen(Robot robot, AtomicReference<Path> openPath,
		Path savedMpo) throws Exception {
		DocumentFrame frame = manager.findFrameForProjectFile(savedMpo.toString());
		Project project = frame.getProject();
		Point[] firstRow = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			var sheet = frame.getTopSpreadSheet();
			Rectangle cell = sheet.getCellRect(1, 1, true);
			Point origin = sheet.getLocationOnScreen();
			firstRow[0] = new Point(origin.x + cell.x + cell.width / 2, origin.y + cell.y + cell.height / 2);
		});
		activateWindowForRobot(robot);
		robot.mouseMove(firstRow[0].x, firstRow[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "task row below the project summary selection");
		int rowsBefore = outlineRows(project).size();
		robot.keyPress(java.awt.event.KeyEvent.VK_INSERT);
		robot.keyRelease(java.awt.event.KeyEvent.VK_INSERT);
		GuiAcceptanceSupport.await(() -> outlineRows(project).size() == rowsBefore + 1, "Insert did not add a row");
		assertTrue(project.needsSaving(), "an inserted row must make the project ask to be saved");
		List<String> expectedRows = outlineRows(project);

		activateWindowForRobot(robot);
		click(robot, findCommandButton(window.getRibbonPanel(), "RibbonSaveProject", robot));
		GuiAcceptanceSupport.await(() -> !project.needsSaving(), "ordinary Save did not finish over the existing MPO");
		click(robot, findCommandButton(window.getRibbonPanel(), "RibbonCloseProject", robot));
		GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() ->
			manager.findFrameForProjectFile(savedMpo.toString()) == null && !ProjectFactory.getInstance().hasPendingClose(project)),
			"the saved project did not finish closing its workspace");
		// The collaboration session removes its sync files when its close work ends on another thread.
		com.microproject.ui.testsupport.GuiEnvironmentExtension.awaitClosedProjectFilesReleased();
		try (java.util.stream.Stream<Path> files = Files.list(savedMpo.getParent())) {
			assertEquals(List.of(), files.map(file -> file.getFileName().toString())
				.filter(name -> name.endsWith(".lock") || name.contains("-sync.")).toList(),
				"closing a project must leave only project files beside it");
		}

		openPath.set(savedMpo);
		activateWindowForRobot(robot);
		clickBackstageOpenTile(robot);
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(savedMpo.toString()) != null,
			"File/Open did not reopen the saved MPO");
		assertEquals(expectedRows, outlineRows(manager.findFrameForProjectFile(savedMpo.toString()).getProject()),
			"reopening must show the rows that were saved, including the inserted one");
	}

	/** Every outline row in order: the task name, or an empty name for a blank row. */
	private static List<String> outlineRows(Project project) {
		List<String> rows = new ArrayList<>();
		Object root = project.getTaskOutline().getHierarchy().getRoot();
		for (java.util.Iterator<?> nodes = project.getTaskOutline().iterator(); nodes.hasNext();) {
			com.microproject.node.Node row = (com.microproject.node.Node) nodes.next();
			if (row != root) rows.add(row.getImpl() instanceof Task task ? task.getName() : "");
		}
		// Blank rows after the last task are the view's filler, which is not saved.
		while (!rows.isEmpty() && rows.getLast().isEmpty()) rows.removeLast();
		return rows;
	}

	private void exerciseOrdinarySaveAsToMpo(Robot robot, AtomicReference<Path> openPath, Path sourceFile,
		Path overwriteTarget, Path savedCopy, byte[] originalSourceBytes) throws Exception {
		byte[] existingMpoBytes = "existing MPO must survive a declined overwrite".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		Files.write(overwriteTarget, existingMpoBytes);
		clickBackstageOpenTile(robot);
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(sourceFile.toString()) != null,
			"File/Open did not import the source fixture");
		Project project = manager.findFrameForProjectFile(sourceFile.toString()).getProject();
		String originalAssociation = project.getFileName();
		java.util.Iterator<Task> taskIterator = project.getTaskOutlineIterator();
		assertTrue(taskIterator.hasNext(), "source fixture must contain an editable task");
		Task editedTask = taskIterator.next();
		List<String> expectedAssignmentBaselines = assignmentBaselineSemantics(project);
		SwingUtilities.invokeAndWait(() -> {
			editedTask.setManuallyScheduled(true);
		});
		assertTrue(project.needsSaving(), "manual schedule change must make ordinary Save eligible");
		List<String> expectedTaskSemantics = taskSemantics(project);

		activateWindowForRobot(robot);
		click(robot, findCommandButton(window.getRibbonPanel(), "RibbonSaveProject", robot));
		GuiAcceptanceSupport.await(() -> visibleFileChooserDialog() != null,
			"ordinary Save of a source import did not open Save As");
		JFileChooser chooser = findFileChooser(visibleFileChooserDialog());
		assertEquals(overwriteTarget.getFileName().toString(), chooser.getSelectedFile().getName(),
			"Save As must suggest the MPO sibling for an imported source");
		robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> visibleFileChooserDialog() == null, "Save As Escape did not cancel");
		assertEquals(originalAssociation, project.getFileName(), "cancellation must preserve the source association");
		assertTrue(project.needsSaving(), "cancellation must preserve the dirty state");
		assertArrayEquals(originalSourceBytes, Files.readAllBytes(sourceFile), "cancellation must leave source file bytes untouched");
		assertArrayEquals(existingMpoBytes, Files.readAllBytes(overwriteTarget), "cancellation must preserve an existing MPO target");

		if (sourceFile.equals(importedMpp)) {
			Path copy = sourceFile.resolveSibling("Edited copy.mpp");
			activateWindowForRobot(robot);
			click(robot, findCommandButton(window.getRibbonPanel(), "RibbonSaveProject", robot));
			GuiAcceptanceSupport.await(() -> visibleFileChooserDialog() != null, "MPP copy chooser missing");
			JFileChooser exportChooser = findFileChooser(visibleFileChooserDialog());
			SwingUtilities.invokeAndWait(() -> exportChooser.setFileFilter(java.util.Arrays.stream(exportChooser.getChoosableFileFilters())
				.filter(filter -> filter.getDescription().contains("MPP14")).findFirst().orElseThrow()));
			enterChooserPath(robot, copy, true);
			GuiAcceptanceSupport.await(() -> visibleOptionDialog() != null, "MPP copy warning missing");
			AbstractButton approve = flatten(visibleOptionDialog()).stream().filter(AbstractButton.class::isInstance)
				.map(AbstractButton.class::cast).filter(button -> Messages.getString("Text.Yes").equals(button.getText()))
				.findFirst().orElseThrow();
			click(robot, approve);
			GuiAcceptanceSupport.await(() -> Files.isRegularFile(copy), "MPP copy was not written");
			assertTrue(Files.size(copy) > 0);
			assertEquals(originalAssociation, project.getFileName());
			assertTrue(project.needsSaving());
			assertEquals(expectedTaskSemantics, taskSemantics(project));
			assertArrayEquals(originalSourceBytes, Files.readAllBytes(sourceFile));
		}

		activateWindowForRobot(robot);
		click(robot, findCommandButton(window.getRibbonPanel(), "RibbonSaveProject", robot));
		GuiAcceptanceSupport.await(() -> visibleFileChooserDialog() != null,
			"ordinary Save did not reopen Save As after cancellation");
		Window saveDialog = visibleFileChooserDialog();
		JFileChooser saveChooser = findFileChooser(saveDialog);
		assertEquals(overwriteTarget.getFileName().toString(), saveChooser.getSelectedFile().getName(),
			"retry must retain the suggested MPO target");
		assertTrue(selectFileChooserSaveButton(saveDialog) != null, "Save As chooser has no visible Save button");
		click(robot, selectFileChooserSaveButton(saveDialog));
		GuiAcceptanceSupport.await(() -> visibleOptionDialog() != null, "existing MPO target did not trigger overwrite confirmation");
		robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> visibleOptionDialog() == null,
			"overwrite refusal dialog did not close");
		assertArrayEquals(existingMpoBytes, Files.readAllBytes(overwriteTarget), "declined overwrite must preserve the existing MPO");
		assertArrayEquals(originalSourceBytes, Files.readAllBytes(sourceFile), "declined overwrite must leave source bytes untouched");
		assertEquals(originalAssociation, project.getFileName(), "declined overwrite must preserve the source association");
		assertTrue(project.needsSaving(), "declined overwrite must preserve the dirty state");

		GuiAcceptanceSupport.await(() -> visibleFileChooserDialog() != null,
			"declining overwrite must leave Save As open for another target");
		saveDialog = visibleFileChooserDialog();
		JTextField fileNameField = findFileChooserNameField(saveDialog);
		click(robot, fileNameField);
		GuiAcceptanceSupport.await(() -> isFocusOwnerOnEdt(fileNameField),
			"Save As filename field did not acquire keyboard focus after its physical click");
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		type(robot, savedCopy.getFileName().toString());
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "Save As filename entry");
		assertEquals(savedCopy.getFileName().toString(), textOnEdt(fileNameField),
			"physical filename entry must be present in the chooser field before approval");
		AbstractButton finalApproveButton = selectFileChooserSaveButton(saveDialog);
		String preApproveState = saveAsChooserDiagnostics(saveDialog, finalApproveButton);
		java.util.concurrent.atomic.AtomicBoolean approveActionFired = new java.util.concurrent.atomic.AtomicBoolean();
		finalApproveButton.addActionListener(event -> approveActionFired.set(true));
		System.err.println("=== Save As pre-approve diagnostic ===\n" + preApproveState);
		captureNativeChooserScreen(robot, "mpp-save-as-before-final-approve.png");
		click(robot, finalApproveButton);
		try {
			GuiAcceptanceSupport.await(() -> visibleFileChooserDialog() == null && Files.isRegularFile(savedCopy),
				"selected MPO copy was not written");
		} catch (AssertionError failure) {
			throw new AssertionError(failure.getMessage() + "\nPre-approve chooser state:\n" + preApproveState
				+ "\nApprove action fired=" + approveActionFired.get()
				+ "\nPost-approve chooser state:\n" + saveAsChooserDiagnostics(saveDialog, finalApproveButton)
				+ "\n" + saveWindowTrace.snapshot(), failure);
		}
		GuiAcceptanceSupport.await(() -> savedCopy.toString().equals(project.getFileName()) && !project.needsSaving(),
			"successful MPO save did not update association and clear dirty state");
		assertArrayEquals(originalSourceBytes, Files.readAllBytes(sourceFile), "MPO save must leave the source file untouched");
		com.microproject.exchange.MpoFileImporter reader = new com.microproject.exchange.MpoFileImporter();
		reader.setFileName(savedCopy.toString());
		reader.importFile();
		assertEquals(expectedTaskSemantics, taskSemantics(reader.getProject()),
			"MPO reopen must preserve imported task names and schedule dates");
		assertEquals(expectedAssignmentBaselines, assignmentBaselineSemantics(reader.getProject()),
			"MPO reopen must preserve imported assignment baseline scalar values");

	}

	/** Actual File/Open, denial of original overwrite, and a distinct native copy. */
	@Test
	void robotSavesLegacySampleCopyAndOpensItOnlyOnExplicitRequest(@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
		Robot robot = openLegacySampleTestWindow();
		Path original = legacyHistoryFixture(directory);
		Path repaired = directory.resolve("separate-corrected-copy.mpo");
		byte[] untouched = Files.readAllBytes(original);
		int initialFrames = manager.getFrameManager().getAllFrames().size();

		openLegacySampleAndWaitForDecision(robot, original);
		clickLegacyOption(robot, visibleLegacyDialog(), "dialog.yes");
		GuiAcceptanceSupport.await(() -> visibleFileChooserDialog() != null, "Yes must ask for a separate file");
		ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> visibleFileChooserDialog() == null, "cancel corrected Save As");
		assertEquals(initialFrames, manager.getFrameManager().getAllFrames().size());
		assertFalse(Files.exists(repaired), "cancelling the second chooser must not save a file");

		openLegacySampleAndWaitForDecision(robot, original);
		clickLegacyOption(robot, visibleLegacyDialog(), "dialog.yes");
		enterChooserPath(robot, original, true);
		GuiAcceptanceSupport.await(() -> visibleOptionDialog() != null, "overwrite confirmation did not appear");
		clickLegacyOption(robot, visibleOptionDialog(), "dialog.yes");
		GuiAcceptanceSupport.await(() -> optionOwnsKeyboard(legacySampleMessage("destinationRequired")),
			"the repaired copy must refuse the original path even after ordinary overwrite approval");
		assertArrayEquals(untouched, Files.readAllBytes(original));
		assertEquals(initialFrames, manager.getFrameManager().getAllFrames().size(), "do not publish an editable repaired model on refusal");
		ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> visibleOptionDialog() == null, "close the original-path refusal");

		openLegacySampleAndWaitForDecision(robot, original);
		clickLegacyOption(robot, visibleLegacyDialog(), "dialog.yes");
		enterChooserPath(robot, repaired, true);
		String success = java.text.MessageFormat.format(legacySampleMessage("saved"), directory.toRealPath().resolve(repaired.getFileName()).toString());
		GuiAcceptanceSupport.await(() -> Files.isRegularFile(repaired) && optionOwnsKeyboard(success),
			"the new native copy must be saved and the exact path shown");
		assertEquals(initialFrames, manager.getFrameManager().getAllFrames().size(), "save-only must not publish a frame");
		assertFalse(Files.exists(directory.resolve("separate-corrected-copy.microproject-sync.json")),
			"save-only must not start a collaboration session");
		ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> visibleOptionDialog() == null, "dismiss the exact saved path");

		activateWindowForRobot(robot, false);
		clickBackstageOpenTile(robot);
		enterChooserPath(robot, repaired, false);
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(repaired.toString()) != null,
			"explicit normal File/Open must read the newly saved native copy");
		Project fixed = manager.findFrameForProjectFile(repaired.toString()).getProject();
		assertFalse(fixed.needsSaving());
		assertTrue(java.nio.file.Files.isSameFile(repaired, Path.of(fixed.getFileName())));
		assertTrue(manager.findFrameForProjectFile(original.toString()) == null, "the original is not an editable binding");
		assertEquals(java.time.Instant.parse("2026-07-01T08:00:00Z").toEpochMilli(), fixed.getStart());
		var points = fixed.findTransientDocumentState(CriticalChainBufferHistory.class);
		assertNotNull(points);
		assertEquals(List.of(0D, 25D, 50D, 75D), points.points().stream()
			.map(CriticalChainBufferHistory.Point::progressPercent).toList());
		assertArrayEquals(untouched, Files.readAllBytes(original));
		assertFalse(com.microproject.exchange.MidnightCrossingCalendars.isPresentIn(repaired.toString()));
	}

	/** Escape aborts the selected file. No opens the original, with the earlier warning intact. */
	@Test
	void robotCancelsOrOpensOriginalLegacySampleWithoutRepair(@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
		Robot robot = openLegacySampleTestWindow();
		Path original = legacyHistoryFixture(directory);
		byte[] untouched = Files.readAllBytes(original);
		int initialFrames = manager.getFrameManager().getAllFrames().size();
		openLegacySampleAndWaitForDecision(robot, original);
		ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> visibleLegacyDialog() == null, "cancel legacy open");
		assertEquals(initialFrames, manager.getFrameManager().getAllFrames().size());
		assertTrue(manager.findFrameForProjectFile(original.toString()) == null);
		openLegacySampleAndWaitForDecision(robot, original);
		clickLegacyOption(robot, visibleLegacyDialog(), "dialog.no");
		String warning = java.util.ResourceBundle.getBundle("com.microproject.ui.frame.loadwarnings")
			.getString("midnightCalendar.warning");
		GuiAcceptanceSupport.await(() -> legacyOptionWithMessage(warning) != null
			&& manager.findFrameForProjectFile(original.toString()) != null, "No must open unchanged and show the earlier warning");
		Project opened = manager.findFrameForProjectFile(original.toString()).getProject();
		assertEquals(java.time.Instant.parse("2026-07-01T17:00:00Z").toEpochMilli(), opened.getStart());
		assertFalse(opened.needsSaving());
		assertArrayEquals(untouched, Files.readAllBytes(original));
		ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> visibleOptionDialog() == null, "dismiss the earlier calendar warning");

		Path anotherDownload = directory.resolve("another-copy-of-the-same-download.mpo");
		Files.copy(original, anotherDownload);
		Path savedButNotOpened = directory.resolve("new-file-with-a-live-name-conflict.mpo");
		Path existingCompanion = Files.writeString(directory.resolve("new-file-with-a-live-name-conflict.microproject-sync.json"),
			"independently retained current companion");
		Path legacyCompanion = Files.writeString(directory.resolve("new-file-with-a-live-name-conflict.projectlibre-sync.json"),
			"independently retained legacy companion");
		openLegacySampleAndWaitForDecision(robot, anotherDownload);
		clickLegacyOption(robot, visibleLegacyDialog(), "dialog.yes");
		enterChooserPath(robot, savedButNotOpened, true);
		String success = java.text.MessageFormat.format(legacySampleMessage("saved"),
			directory.toRealPath().resolve(savedButNotOpened.getFileName()).toString());
		GuiAcceptanceSupport.await(() -> legacyOptionWithMessage(success) != null,
			"save-only must show the new path without opening or replacing a same-name live owner");
		assertEquals("independently retained current companion", Files.readString(existingCompanion));
		assertEquals("independently retained legacy companion", Files.readString(legacyCompanion));
		assertTrue(Files.isRegularFile(savedButNotOpened), "the already committed separate copy must be kept");
		assertTrue(manager.findFrameForProjectFile(savedButNotOpened.toString()) == null);
		assertTrue(opened == manager.findFrameForProjectFile(original.toString()).getProject(),
			"declining automatic replacement must leave the original live model in place");
		assertArrayEquals(untouched, Files.readAllBytes(original));
		assertArrayEquals(untouched, Files.readAllBytes(anotherDownload));
		ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ENTER);
	}

	/** Physical File/Open, Save As and reopen for both archived publisher samples. */
	@Test
	void fileOpenInspectsIncompleteArchiveWithoutOpeningOrSavingIt(@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
		installFixtureSwingDispatcher();
		Robot robot = openLegacySampleTestWindow();
		String warning = Messages.getString("AggregateOnly.readOnlyWarning");
		for (String language : java.util.List.of("English", "Japanese")) {
			Path fixture = Path.of(System.getProperty("microproject.project.dir", "."), "modules",
				"microproject_exchange", "src", "test", "resources", "legacy-aggregate-work", language + ".mpo");
			Path original = Files.copy(fixture, directory.resolve(language + "-original.mpo")).toAbsolutePath();
			Path copy = directory.resolve(language + "-copy.mpo").toAbsolutePath();
			byte[] before = Files.readAllBytes(original);
			var modified = Files.getLastModifiedTime(original);
			activateWindowForRobot(robot, false);
			clickBackstageOpenTile(robot);
			enterChooserPath(robot, original, false);
			GuiAcceptanceSupport.await(() -> optionOwnsKeyboard(warning), "aggregate warning text missing");
			ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ENTER);
			String midnightWarning = java.util.ResourceBundle.getBundle("com.microproject.ui.frame.loadwarnings")
				.getString("midnightCalendar.warning");
			GuiAcceptanceSupport.await(() -> optionOwnsKeyboard(midnightWarning), "cross-midnight calendar warning missing");
			ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> legacyOptionWithMessage(midnightWarning) == null, "calendar warning did not close");
			GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(original.toString()) != null,
				"File/Open did not install the archived sample");
			Project project = manager.findFrameForProjectFile(original.toString()).getProject();
			assertAggregateUiValues(project, language);
			assertRenderedAggregateCellsAndEditing(robot, manager.findFrameForProjectFile(original.toString()), language);
			assertNotNull(manager.findFrameForProjectFile(original.toString()).getTopSpreadSheet());
			click(robot, findCommandButton(window.getRibbonPanel(), "RibbonSaveProjectAs", robot));
			enterChooserPath(robot, copy, true);
			GuiAcceptanceSupport.await(() -> Files.isRegularFile(copy) && copy.toString().equals(project.getFileName()),
				"Save As did not complete and bind the copy");
			assertArrayEquals(before, Files.readAllBytes(original));
			assertEquals(modified, Files.getLastModifiedTime(original));
			activateWindowForRobot(robot);
			click(robot, findCommandButton(window.getRibbonPanel(), "RibbonCloseProject", robot));
			GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(copy.toString()) == null, "saved copy did not close");
			activateWindowForRobot(robot, false);
			clickBackstageOpenTile(robot);
			enterChooserPath(robot, copy, false);
			GuiAcceptanceSupport.await(() -> optionOwnsKeyboard(warning), "reopen warning text missing");
			ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(copy.toString()) != null, "copy did not reopen");
			Project reloaded = manager.findFrameForProjectFile(copy.toString()).getProject();
			assertAggregateUiValues(reloaded, language);
			assertRenderedAggregateCellsAndEditing(robot, manager.findFrameForProjectFile(copy.toString()), language);
			assertNotNull(manager.findFrameForProjectFile(copy.toString()).getTopSpreadSheet());
			click(robot, findCommandButton(window.getRibbonPanel(), "RibbonCloseProject", robot));
			GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(copy.toString()) == null, "reopened copy did not close");
		}
	}

	/** #3345: opening shows which links have no saved predecessor dates, then keeps the saved schedule. */
	@Test
	void openingWarnsAboutExternalPredecessorsWithoutSavedDates(@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
		installFixtureSwingDispatcher();
		Path file = directory.resolve("missing-external-dates.mpo").toAbsolutePath();
		long savedStart = writePlanWithoutExternalDates(file);
		Robot robot = openLegacySampleTestWindow();
		byte[] before = Files.readAllBytes(file);
		String warning = Messages.format("Message.externalDatesMissing", 1) + "\n"
			+ Messages.format("Message.externalDatesMissingLink", "Install equipment", "C:/plans/supplier.mpo\\1");
		activateWindowForRobot(robot, false);
		// The route File/Open takes once a file is chosen; the chooser has its own tests.
		SwingUtilities.invokeLater(() -> manager.loadLocalDocument(file.toString(), false));
		GuiAcceptanceSupport.await(() -> optionOwnsKeyboard(warning), "missing external dates warning text missing");
		Path picture = guiArtifactDirectory().resolve("external-dates-missing-warning-" + Locale.getDefault().getLanguage() + ".png");
		Files.createDirectories(picture.getParent());
		ImageIO.write(captureScreen(robot), "png", picture.toFile());
		ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> legacyOptionWithMessage(warning) == null, "missing external dates warning did not close");
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(file.toString()) != null, "the file did not open");
		Project opened = manager.findFrameForProjectFile(file.toString()).getProject();
		Task successor = opened.getTaskList().stream().filter(task -> "Install equipment".equals(task.getName())).findFirst().orElseThrow();
		assertEquals(savedStart, successor.getStart());
		assertFalse(opened.needsSaving());
		assertArrayEquals(before, Files.readAllBytes(file));
	}

	/** Saves a plan linked to a task of an unopened project, then empties the saved dates of that task. */
	private static long writePlanWithoutExternalDates(Path file) throws Exception {
		long[] start = new long[1];
		SwingUtilities.invokeAndWait(() -> {
			try {
				var projects = new Project[2];
				var tasks = new com.microproject.model.task.NormalTask[2];
				for (int i = 0; i < 2; i++) {
					DataFactoryUndoController undo = new DataFactoryUndoController();
					projects[i] = Project.createProject(ResourcePool.createRourcePool("external dates " + i, undo), undo);
					projects[i].initialize(false, false);
					projects[i].setStartDate(Instant.parse(i == 0 ? "2030-06-10T08:00:00Z" : "2030-06-03T08:00:00Z").toEpochMilli());
					tasks[i] = projects[i].createScriptedTask();
					tasks[i].setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
				}
				tasks[0].setId(1);
				tasks[0].setExternalProjectFile("C:/plans/supplier.mpo");
				tasks[1].setName("Install equipment");
				com.microproject.model.dependency.DependencyService.getInstance().newDependency(tasks[0], tasks[1],
					com.microproject.model.dependency.DependencyType.Kind.FS, 0L, file);
				projects[0].recalculate();
				projects[1].recalculate();
				start[0] = tasks[1].getStart();
				assertTrue(start[0] > projects[1].getStartDate(), "the link must delay the task");
				MpoFileImporter writer = new MpoFileImporter();
				writer.setFileName(file.toString());
				writer.setProject(projects[1]);
				writer.exportFile();
			} catch (Exception failure) {
				throw new AssertionError("could not write the fixture", failure);
			}
		});
		Map<String, byte[]> entries = new java.util.LinkedHashMap<>();
		try (var zip = new java.util.zip.ZipInputStream(Files.newInputStream(file))) {
			for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				entries.put(entry.getName(), zip.readAllBytes());
		}
		byte[] empty = "{\"version\":1,\"links\":[]}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		byte[] dates = entries.put("microproject/external-predecessor-dates-v1.json", empty);
		assertNotNull(dates, "the fixture must have saved predecessor dates");
		entries.replaceAll((name, content) -> !name.endsWith("manifest.xml") ? content
			: new String(content, java.nio.charset.StandardCharsets.UTF_8).replace(sha256(dates), sha256(empty))
				.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(file))) {
			for (var entry : entries.entrySet()) {
				zip.putNextEntry(new java.util.zip.ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
				zip.closeEntry();
			}
		}
		return start[0];
	}

	private static String sha256(byte[] content) {
		try {
			return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(content));
		} catch (java.security.NoSuchAlgorithmException impossible) {
			throw new AssertionError(impossible);
		}
	}

	private void assertRenderedAggregateCellsAndEditing(Robot robot, DocumentFrame frame, String language) throws Exception {
		var sheet = frame.getTopSpreadSheet();
		var project = frame.getProject();
		var task = (com.microproject.model.task.NormalTask) project.getTaskList().stream().filter(value -> value.getUniqueId() == 4L).findFirst().orElseThrow();
		var first = project.getTaskList().stream().filter(value -> value.getUniqueId() == 1L).findFirst().orElseThrow();
		int[] rows = new int[2];
		Point[] target = new Point[1];
		String[] text = new String[3];
		SwingUtilities.invokeAndWait(() -> {
			var dictionary = com.microproject.configuration.FieldDictionary.getInstance();
			sheet.setFieldArray(new java.util.ArrayList<>(java.util.List.of(dictionary.getFieldFromId("Field.name"),
				dictionary.getFieldFromId("Field.work"), dictionary.getFieldFromId("Field.actualWork"),
				dictionary.getFieldFromId("Field.remainingWork"))));
			rows[0] = sheet.taskNodeToViewRow(project.getTaskModel().search(task));
			rows[1] = sheet.taskNodeToViewRow(project.getTaskModel().search(first));
			assertTrue(rows[0] >= 0 && rows[1] >= 0);
			var model = (com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel();
			int[] columns = new int[] {-1, -1, -1};
			String[] ids = {"Field.work", "Field.actualWork", "Field.remainingWork"};
			for (int column = 0; column < sheet.getColumnCount(); column++) {
				var field = model.getFieldInViewColumn(column);
				for (int index = 0; index < ids.length; index++) if (field != null && ids[index].equals(field.getId())) columns[index] = column;
			}
			for (int index = 0; index < columns.length; index++) {
				int column = columns[index];
				assertTrue(column >= 0, "missing column " + ids[index]);
				var rendered = sheet.prepareRenderer(sheet.getCellRenderer(rows[0], column), rows[0], column);
				text[index] = rendered instanceof javax.swing.JLabel label ? label.getText() : rendered.toString();
				assertNotNull(text[index]);
				assertFalse(text[index].isBlank(), "recorded numeric value must render for " + ids[index]);
			}
			var unknown = sheet.prepareRenderer(sheet.getCellRenderer(rows[1], columns[1]), rows[1], columns[1]);
			String unknownText = unknown instanceof javax.swing.JLabel label ? label.getText() : unknown.toString();
			if ("Japanese".equals(language)) assertTrue(unknownText == null || unknownText.isBlank(), "unknown actual work must render blank: " + unknownText);
			else assertTrue(unknownText != null && unknownText.contains("0"), "resolved actual zero must render as zero: " + unknownText);
			assertFalse(sheet.isCellEditable(rows[0], columns[1]), "aggregate actual work is protected");
			Rectangle rect = sheet.getCellRect(rows[0], columns[1], true);
			Point origin = sheet.getLocationOnScreen();
			target[0] = new Point(origin.x + rect.x + rect.width / 2, origin.y + rect.y + rect.height / 2);		});
		String[] expectedHours = "Japanese".equals(language) ? new String[] {"648", "486", "162"} : new String[] {"216", "162", "54"};
		for (int i = 0; i < text.length; i++)
			assertTrue(text[i].replace(",", "").contains(expectedHours[i]), language + " rendered value: " + text[i]);		long actualBefore = task.getActualWork(null);
		activateWindowForRobot(robot);
		robot.mouseMove(target[0].x, target[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_F2);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "read-only aggregate editing attempt");
		assertFalse(SwingUiDispatcher.callAndWait(sheet::isEditing), "F2 must not attach an editor");
		assertEquals(actualBefore, task.getActualWork(null), language + " actual work after rejected edit");
	}
	private static void assertAggregateUiValues(Project project, String language) {
		assertTrue(project.isReadOnly());
		var task = (com.microproject.model.task.NormalTask) project.getTaskList().stream()
			.filter(value -> value.getUniqueId() == 4L).findFirst().orElseThrow();
		var assignment = (com.microproject.model.assignment.Assignment) task.getAssignments().iterator().next();
		long actualHours = "Japanese".equals(language) ? 486L : 162L;
		assertEquals(actualHours * 3_600_000L, assignment.getActualWork(null));
		assertTrue(assignment.isReadOnly());
	}
	private static Window visibleArchivePreview() {
		for (Window window : Window.getWindows())
			if (window.isShowing() && flatten(window).stream().anyMatch(c -> "legacyCcpmArchivePreview".equals(c.getName())))
				return window;
		return null;
	}

	private Robot openLegacySampleTestWindow() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		previousSystemChooserProperty = System.getProperty("flatlaf.useSystemFileChooser");
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		com.microproject.ui.testsupport.SwingFileChooser.select();
		createWindow("microProject — historical CCPM sample repair");
		Alert.setPresenter(new SwingAlertPresenter());
		UiServices.setFileChooserProvider(new SwingFileChooserProvider());
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		return robot;
	}

	private static Path legacyHistoryFixture(Path dir) throws IOException {
		Path path = dir.resolve("unchanged-1290-sample.mpo");
		try (var in = RibbonExternalCommandGuiAcceptanceTest.class.getResourceAsStream("/fixtures/ccpm-history-v1290.mpo")) {
			assertNotNull(in, "public exact old history archive; Git 0792ef5 distribution source");
			Files.copy(in, path);
		}
		return path;
	}

	private void openLegacySampleAndWaitForDecision(Robot robot, Path source) throws Exception {
		activateWindowForRobot(robot, false);
		clickBackstageOpenTile(robot);
		enterChooserPath(robot, source, false);
		GuiAcceptanceSupport.await(() -> visibleLegacyDialog() != null, "explicit File/Open did not offer the known sample repair");
	}

	private void enterChooserPath(Robot robot, Path path, boolean save) throws Exception {
		GuiAcceptanceSupport.await(() -> visibleFileChooserDialog() != null, "actual Swing file chooser missing");
		Window chooser = visibleFileChooserDialog();
		JTextField field = findFileChooserNameField(chooser);
		click(robot, field);
		GuiAcceptanceSupport.await(() -> isFocusOwnerOnEdt(field), "file entry did not acquire focus");
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		// A real Ctrl+V also handles Windows drive colons and localized folder names.
		var clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
		var previous = clipboard.getContents(null);
		try {
			clipboard.setContents(new java.awt.datatransfer.StringSelection(path.toString()), null);
			robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
			ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_V);
			robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
			GuiAcceptanceSupport.await(() -> path.toString().equals(textOnEdt(field)), "physical file path entry did not commit");
		} finally {
			if (previous != null) clipboard.setContents(previous, null);
		}
		if (save) click(robot, selectFileChooserSaveButton(chooser));
		else ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ENTER);
	}

	private void clickLegacyOption(Robot robot, Window dialog, String key) throws Exception {
		assertNotNull(dialog, "waiting for a real confirmation dialog");
		String label = UsabilityStrings.text(key);
		String standardLabel = UIManager.getString("OptionPane." + key.substring("dialog.".length()) + "ButtonText");
		AbstractButton button = flatten(dialog).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(b -> b.isShowing()
				&& (label.equals(b.getText()) || (standardLabel != null && standardLabel.equals(b.getText()))))
			.findFirst().orElseThrow(() -> new AssertionError("Missing confirmation option: " + label));
		click(robot, button);
	}

	private static Window visibleLegacyDialog() {
		return legacyOptionWithMessage(legacySampleMessage("prompt"));
	}

	private static String legacySampleMessage(String key) {
		return java.util.ResourceBundle.getBundle("com.microproject.ui.frame.loadwarnings").getString("legacyCcpm." + key);
	}

	/** A showing warning is not yet the native keyboard target; Enter must wait for its focus. */
	private static boolean optionOwnsKeyboard(String message) {
		Window option = legacyOptionWithMessage(message);
		return option != null && option.isFocused();
	}

	private static Window legacyOptionWithMessage(String message) {
		for (Window candidate : Window.getWindows()) {
			if (candidate.isShowing() && flatten(candidate).stream().anyMatch(c -> c instanceof javax.swing.JOptionPane pane
					&& message.equals(pane.getMessage())))
				return candidate;
		}
		return null;
	}

	/** Physical history MPO open, CCPM Settings preview/change/Cancel, without applying anything. */
	@Test
	void physicalCcpmSettingsPreviewAndCancelPreserveOpenedHistory(@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		Path sample = Path.of(System.getProperty("microproject.project.dir"), "samples", "CCPM 標準システム導入 20タスク（履歴付き）.mpo");
		Path openedPath = directory.resolve("ccpm-history.mpo");
		Files.copy(sample, openedPath);
		byte[] originalArchive = Files.readAllBytes(openedPath);
		previousSystemChooserProperty = System.getProperty("flatlaf.useSystemFileChooser");
		com.microproject.ui.testsupport.SwingFileChooser.select();
		createWindow("microProject — CCPM existing history");
		UiServices.setFileChooserProvider(new SwingFileChooserProvider());
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);

		activateWindowForRobot(robot, false);
		clickBackstageOpenTile(robot);
		enterChooserPath(robot, openedPath, false);
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(openedPath.toString()) != null,
			"File/Open did not register the history sample");
		Project loaded = manager.findFrameForProjectFile(openedPath.toString()).getProject();
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null && manager.getCurrentFrame().getProject() == loaded,
			"the real opened document did not become active");
		var originalHistory = loaded.findTransientDocumentState(CriticalChainBufferHistory.class);
		assertNotNull(originalHistory);
		var originalPoints = originalHistory.points();
		var originalAudit = originalHistory.retractions();
		assertEquals(4, originalPoints.size(), "use the distributed history sample rather than a generated empty project");
		assertEquals(List.of(0D, 25D, 50D, 75D), originalPoints.stream().map(CriticalChainBufferHistory.Point::progressPercent).toList());
		assertEquals(List.of(0D, 20D, 55D, 30D), originalPoints.stream().map(CriticalChainBufferHistory.Point::consumptionPercent).toList());
		boolean initiallyDirty = loaded.needsSaving();
		boolean canUndoBefore = loaded.getUndoController().canUndo();
		boolean canRedoBefore = loaded.getUndoController().canRedo();
		assertArrayEquals(originalArchive, Files.readAllBytes(openedPath), "Open must not rewrite the existing archive");

		activateWindowForRobot(robot, false);
		click(robot, findRibbonTab(window.getRibbonPanel(), "Project", "プロジェクト"));
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "Project ribbon activation");
		click(robot, RibbonGuiSupport.findVisibleOrExpand(robot, window.getRibbonPanel(), "RibbonCCPMSettings"));
		GuiAcceptanceSupport.await(() -> visibleDialog(com.microproject.ui.dialog.ResourceLevelingDialogBox.class) != null,
			"the actual Project > CCPM Settings dialog did not appear");
		Window settings = visibleDialog(com.microproject.ui.dialog.ResourceLevelingDialogBox.class);
		GuiAcceptanceSupport.await(settings::isActive, "Settings did not become an active modal");
		var afterOpen = ccpmHistoryPoints(loaded);
		AbstractButton apply = findButton(settings, UsabilityStrings.text("leveling.apply"));
		GuiAcceptanceSupport.await(apply::isEnabled, "Settings must finish its initial candidate preview");

		AbstractButton option = findButton(settings, UsabilityStrings.text("leveling.slackOnly"));
		click(robot, option);
		GuiAcceptanceSupport.await(() -> !apply.isEnabled(), "changing a visible option did not invalidate the candidate");
		var afterChangingOption = ccpmHistoryPoints(loaded);
		click(robot, findButton(settings, UsabilityStrings.text("leveling.preview")));
		GuiAcceptanceSupport.await(apply::isEnabled, "clicking Preview did not create another candidate");
		var afterPreview = ccpmHistoryPoints(loaded);
		if ("ja".equals(java.util.Locale.getDefault().getLanguage())) {
			click(robot, findButton(settings, UsabilityStrings.text("common.close")));
		} else {
			ccpmHistoryPress(robot, java.awt.event.KeyEvent.VK_ESCAPE);
		}
		GuiAcceptanceSupport.await(() -> !settings.isShowing(), "Close/Escape did not dismiss CCPM Settings without applying");
		var afterCancel = ccpmHistoryPoints(loaded);
		System.out.println("CCPM preview normal route: opened archive points=" + originalPoints.size() + "; settings-open=" + afterOpen.size()
			+ "; change-option=" + afterChangingOption.size() + "; preview=" + afterPreview.size() + "; cancel=" + afterCancel.size()
			+ "; dirty=" + initiallyDirty + "→" + loaded.needsSaving() + "; input bytes equal=" + java.util.Arrays.equals(originalArchive, Files.readAllBytes(openedPath)));
		org.junit.jupiter.api.Assertions.assertAll(
			() -> assertEquals(originalPoints, afterOpen, "opening Settings must not record a candidate point"),
			() -> assertEquals(originalPoints, afterChangingOption, "invalidating a preview must not erase recorded points"),
			() -> assertEquals(originalPoints, afterPreview, "another Preview must not persist its candidate point"),
			() -> assertEquals(originalPoints, afterCancel, "Cancel must leave all original active observations untouched"),
			() -> assertEquals(originalAudit, loaded.findTransientDocumentState(CriticalChainBufferHistory.class).retractions(), "Cancel must not change retraction audit"),
			() -> assertEquals(initiallyDirty, loaded.needsSaving(), "preview and Cancel must preserve existing dirty state"),
			() -> assertEquals(canUndoBefore, loaded.getUndoController().canUndo(), "preview and Cancel must not create Undo"),
			() -> assertEquals(canRedoBefore, loaded.getUndoController().canRedo(), "preview and Cancel must not discard Redo"),
			() -> assertArrayEquals(originalArchive, Files.readAllBytes(openedPath), "preview and Cancel must not alter the original file"));
	}

	private static void ccpmHistoryPress(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
	}

	private static List<CriticalChainBufferHistory.Point> ccpmHistoryPoints(Project project) {
		var current = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		return current == null ? List.of() : current.points();
	}

	/** GUI-RIBBON-FILE-03: a persisted CCPM fever-chart history survives the physical File/Open route. */
	@Test
	void robotOpensCcpmHistorySampleFromTheFileRibbon() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		Path historySample = Path.of(System.getProperty("microproject.project.dir"), "samples",
			"CCPM 標準システム導入 20タスク（履歴付き）.mpo");
		assertTrue(Files.isRegularFile(historySample), "checked-in CCPM history sample is missing");
		createWindow("microProject — CCPM history File/Open acceptance");
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) { return null; }
			@Override public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
				return save ? List.of() : List.of(historySample.toString());
			}
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		clickBackstageOpenTile(robot);
		GuiAcceptanceSupport.await(() -> manager.findFrameForProjectFile(historySample.toString()) != null,
			"File/Open did not register the selected CCPM history sample");
		Project loaded = manager.findFrameForProjectFile(historySample.toString()).getProject();
		CriticalChainBufferHistory history = loaded.findTransientDocumentState(CriticalChainBufferHistory.class);
		assertTrue(history != null && history.points().size() == 4,
			"File/Open must restore all four persisted CCPM buffer observations");
		assertEquals(50D, history.points().get(2).progressPercent(), 0.00001D,
			"File/Open did not retain the intermediate CCPM history point");
	}

	@Test
	void robotOpensHelpAndAboutWithCurrentArtwork() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		createStartedWindow("microProject — Help and About acceptance");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindowForRobot(robot);
		robot.keyPress(java.awt.event.KeyEvent.VK_F1);
		robot.keyRelease(java.awt.event.KeyEvent.VK_F1);
		verifyAndCloseDialog(robot, "F1", HelpDialog.class);

		click(robot, findRibbonTab(window.getRibbonPanel(), "File", "ファイル"));
		Window owner = SwingUtilities.getWindowAncestor(window.getRibbonPanel());
		GuiAcceptanceSupport.await(() -> findNamedOnEdt(owner, "officeBackstageNav-account") != null,
			"File tab did not expose Account");
		click(robot, findNamedOnEdt(owner, "officeBackstageNav-account"));
		GuiAcceptanceSupport.await(() -> {
			Component about = findNamedOnEdt(owner, "officeBackstageAccountAbout");
			return about != null && isShowingOnEdt(about);
		}, "Account page did not expose About");
		click(robot, findNamedOnEdt(owner, "officeBackstageAccountAbout"));
		verifyAndCloseDialog(robot, "File > Account > About", AboutDialog.class);
	}

	/** The rest of the keyboard-only customization journey is in PreferencesCustomizeGuiAcceptanceTest. */
	@Test
	void keyboardAloneOpensTheCustomizeRibbonOptionsFromTheFileTab() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — keyboard options route", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			manager.setConnected(true);
			window.setSize(1200, 700);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> window.isShowing(), "the project window did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);

		// Only the title bar is clicked, so that the keys reach this window. Everything after it is the keyboard.
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(window, window.getRibbonPanel(), robot, true, "project window");

		List<String> keys = java.util.Collections.synchronizedList(new ArrayList<>());
		java.awt.KeyEventDispatcher recorder = event -> {
			if (event.getID() != java.awt.event.KeyEvent.KEY_TYPED)
				keys.add(event.getID() == java.awt.event.KeyEvent.KEY_PRESSED ? "+" + event.getKeyCode() : "-" + event.getKeyCode());
			return false;
		};
		SwingUtilities.invokeAndWait(() -> java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(recorder));
		// Activating the window sends Alt as well. When that already shows the KeyTips, the next Alt would close them.
		tapKey(robot, java.awt.event.KeyEvent.VK_ESCAPE);
		tapKey(robot, java.awt.event.KeyEvent.VK_ALT);
		tapKey(robot, java.awt.event.KeyEvent.VK_F);
		try {
			GuiAcceptanceSupport.await(() -> {
				Component options = findNamedOnEdt(window, "officeBackstageNav-options");
				return options != null && isShowingOnEdt(options);
			}, "Alt, F did not open the File tab");
		} catch (AssertionError notOpened) {
			throw new AssertionError(notOpened.getMessage() + "; keys=" + keys + " active=" + window.isActive() + " focus="
				+ java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner(), notOpened);
		}
		SwingUtilities.invokeAndWait(() -> java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(recorder));
		tapUntilFocused(robot, java.awt.event.KeyEvent.VK_DOWN, window, "officeBackstageNav-options");
		tapKey(robot, java.awt.event.KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> {
			Component command = findNamedOnEdt(window, "officeBackstageCommand-RibbonBackstageOptions");
			return command != null && isShowingOnEdt(command);
		}, "Enter did not open the Options page");
		Component fileView = findNamedOnEdt(window, "officeBackstageView");
		assertEquals(List.of(), unreachableBackstageCommands(), "commands of the File pages that the keyboard cannot reach");
		// The ribbon stays behind the File view. Go all the way round in both directions.
		for (int step = 0; step < 30; step++) {
			if (step >= 15) robot.keyPress(java.awt.event.KeyEvent.VK_SHIFT);
			tapKey(robot, java.awt.event.KeyEvent.VK_TAB);
			if (step >= 15) robot.keyRelease(java.awt.event.KeyEvent.VK_SHIFT);
			Component focused = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			assertTrue(focused != null && SwingUtilities.isDescendingFrom(focused, fileView),
				"Tab left the File view at step " + step + " for " + (focused == null ? "nothing" : focused.getName()));
		}
		tapUntilFocused(robot, java.awt.event.KeyEvent.VK_TAB, window, "officeBackstageCommand-RibbonBackstageOptions");
		DialogScreenshotArtifacts.captureScreen(window.getBounds(), "backstage-options-keyboard-focus");
		tapKey(robot, java.awt.event.KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> visibleDialog(PreferencesDialogBox.class) != null,
			"the keyboard did not open the Options dialog");

		PreferencesDialogBox dialog = (PreferencesDialogBox) visibleDialog(PreferencesDialogBox.class);
		tapUntilFocused(robot, java.awt.event.KeyEvent.VK_TAB, dialog, "preferencesCategories");
		javax.swing.JList<?> categories = (javax.swing.JList<?>) findNamedOnEdt(dialog, "preferencesCategories");
		String customize = com.microproject.ui.dialog.UsabilityStrings.text("preferences.customizeRibbon");
		for (int step = 0; step < 20 && !customize.equals(categories.getSelectedValue()); step++)
			tapKey(robot, java.awt.event.KeyEvent.VK_DOWN);
		assertEquals(customize, categories.getSelectedValue(), "the arrow keys did not reach Customize Ribbon");
		GuiAcceptanceSupport.await(() -> {
			Component tree = findNamedOnEdt(dialog, "ribbonCustomizeTree");
			return tree != null && isShowingOnEdt(tree);
		}, "the Customize Ribbon page is not shown");
		tapKey(robot, java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> visibleDialog(PreferencesDialogBox.class) == null,
			"Escape did not close the Options dialog");
	}

	/** Shows every File page in turn and ends on Options. */
	private List<String> unreachableBackstageCommands() throws Exception {
		List<String> unreachable = new ArrayList<>();
		SwingUtilities.invokeAndWait(() -> {
			for (String page : List.of("home", "new", "open", "info", "saveAs", "print", "export", "account", "options")) {
				Component nav = flatten(window).stream()
					.filter(component -> ("officeBackstageNav-" + page).equals(component.getName())).findFirst().orElse(null);
				// A destination without a page of its own runs its command at once.
				if (!(nav instanceof AbstractButton button)) continue;
				button.doClick(0);
				Component details = flatten(window).stream()
					.filter(component -> "officeBackstageDetails".equals(component.getName())).findFirst().orElseThrow();
				for (Component component : flatten((java.awt.Container) details))
					if (component instanceof AbstractButton command && component.getName() != null
						&& component.getName().startsWith("officeBackstageCommand-") && !command.isFocusable())
						unreachable.add(page + ": " + component.getName());
			}
		});
		return unreachable;
	}

	private static void tapKey(Robot robot, int keyCode) {
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
		robot.waitForIdle();
	}

	private static void tapUntilFocused(Robot robot, int keyCode, java.awt.Window root, String name) throws Exception {
		for (int step = 0; step < 30; step++) {
			Component target = findNamedOnEdt(root, name);
			if (target != null && target.isFocusOwner()) return;
			tapKey(robot, keyCode);
		}
		Component owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		throw new AssertionError("The keyboard did not reach " + name + "; focus is on "
			+ (owner == null ? "nothing" : owner.getClass().getSimpleName() + " " + owner.getName()));
	}

	@Test
	void robotInvokesRealFileRibbonCommandsAndOpensTheirDialogs() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setNewLook(true);

		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — real ribbon command acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			manager.setConnected(true);
			window.setSize(1200, 700);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> window.isShowing(), "real ribbon window did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		clickAndClose(robot, "RibbonNewProject", ProjectDialog.class);
		clickAndDispose(robot, "RibbonBackstageOptions", PreferencesDialogBox.class);
		AbstractButton localeCommand = findCommandButton(window.getRibbonPanel(), "RibbonLocale", robot);
		click(robot, localeCommand);
		GuiAcceptanceSupport.await(() -> visibleDialog(PreferencesDialogBox.class) != null,
			"RibbonLocale did not open Preferences");
		PreferencesDialogBox localePreferencesDialog = (PreferencesDialogBox) visibleDialog(PreferencesDialogBox.class);
		javax.swing.JList<?> localeCategories = flatten(localePreferencesDialog).stream()
			.filter(javax.swing.JList.class::isInstance).map(javax.swing.JList.class::cast)
			.filter(list -> "preferencesCategories".equals(list.getName())).findFirst()
			.orElseThrow(() -> new AssertionError("Preferences dialog has no category list"));
		assertEquals(UsabilityStrings.text("preferences.language"), localeCategories.getSelectedValue(),
			"RibbonLocale must select the Language category");
		assertNotNull(findButton(localePreferencesDialog, MenuManager.getMenuString("Help.text")),
			"Language and locale tab must expose its Help route");
		click(robot, findButton(localePreferencesDialog, UsabilityStrings.text("preferences.cancel")));
		GuiAcceptanceSupport.await(() -> visibleDialog(PreferencesDialogBox.class) == null,
			"Preferences dialog did not close through Cancel");
		AbstractButton helpTab = findRibbonTab(window.getRibbonPanel(), "Help", "ヘルプ");
		click(robot, helpTab);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(helpTab::isSelected, "Help ribbon tab did not become selected");
		clickAndClose(robot, "RibbonMicroProjectDocumentation", HelpDialog.class);
		clickAndClose(robot, "RibbonAboutMicroProject", AboutDialog.class);
	}

	@Test
	void robotOpensBackstageInfoForAnActiveProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		createStartedWindow("microProject — Backstage Info acceptance");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("backstage-info-gui", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Backstage Info GUI");
		SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(project));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getProject() == project,
			"Backstage Info project was not registered as the active document");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindowForRobot(robot);
		click(robot, findCommandButton(window.getRibbonPanel(), "RibbonBackstageProjectInformation", robot));
		GuiAcceptanceSupport.await(() -> visibleDialog(ProjectInformationDialog.class) != null,
			"File > Info did not open Project Information for the active project");
		Window dialog = visibleDialog(ProjectInformationDialog.class);
		assertDialogBodyIsRendered(dialog, "RibbonBackstageProjectInformation");
		SwingUtilities.invokeAndWait(dialog::dispose);
	}

	/** #1578: document shortcuts must not reach the hidden sheet while Backstage is open. */
	@Test
	void backstageBlocksDocumentShortcutsButKeepsFileWideOnes() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		createStartedWindow("microProject — Backstage shortcuts acceptance");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("backstage-shortcuts-gui", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Backstage shortcuts GUI");
		com.microproject.model.task.NormalTask first = project.createScriptedTask();
		first.setName("Backstage shortcut first");
		com.microproject.model.task.NormalTask second = project.createScriptedTask();
		second.setName("Backstage shortcut second");
		project.recalculate();
		SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(project));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getProject() == project
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"Backstage shortcuts project did not become the visible document");
		com.microproject.ui.view.spreadsheet.SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		int taskCount = countTasks(project);
		assertTrue(taskCount >= 2, "fixture must contain tasks");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindowForRobot(robot);
		int[] selected = new int[1];
		Point[] target = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			com.microproject.ui.view.spreadsheet.SpreadSheetModel model =
				(com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel();
			int viewColumn = -1;
			for (int modelColumn = 0; modelColumn < model.getColumnCount() && viewColumn < 0; modelColumn++) {
				com.microproject.field.Field field = model.getFieldInColumn(modelColumn);
				int candidate = sheet.convertColumnIndexToView(modelColumn);
				if (field != null && !field.isNameField() && candidate >= 0 && sheet.isCellEditable(0, candidate)
					&& sheet.getVisibleRect().contains(new Point(sheet.getCellRect(0, candidate, true).x
						+ sheet.getCellRect(0, candidate, true).width / 2, sheet.getCellRect(0, candidate, true).y + 4)))
					viewColumn = candidate;
			}
			if (viewColumn < 0) throw new AssertionError("no visible non-name column to select");
			selected[0] = viewColumn;
			Rectangle cell = sheet.getCellRect(0, viewColumn, true);
			Point origin = sheet.getLocationOnScreen();
			target[0] = new Point(origin.x + cell.x + cell.width / 2, origin.y + cell.y + cell.height / 2);
		});
		for (int attempt = 0; attempt < 3 && sheet.getCurrentViewColumn() != selected[0]; attempt++) {
			robot.mouseMove(target[0].x, target[0].y);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			robot.waitForIdle();
			robot.delay(200);
		}
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == 0 && sheet.getCurrentViewColumn() == selected[0],
			"a physical click did not select the non-name cell; wanted col " + selected[0] + " at " + target[0]
				+ " got " + sheet.getSelectedRow() + "," + sheet.getCurrentViewColumn() + " sheetOnScreen="
				+ sheet.getLocationOnScreen() + " size=" + sheet.getSize() + " visible=" + sheet.getVisibleRect());
		Window owner = SwingUtilities.getWindowAncestor(window.getRibbonPanel());
		click(robot, findRibbonTab(window.getRibbonPanel(), "File", "ファイル"));
		GuiAcceptanceSupport.await(() -> findNamedOnEdt(owner, "officeBackstageOverlay") != null,
			"File tab did not open Backstage");

		// File-wide actions stay on the root pane and are not swallowed by the Backstage view.
		javax.swing.JRootPane rootPane = ((javax.swing.JFrame) owner).getRootPane();
		javax.swing.InputMap rootMap = rootPane.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
		javax.swing.JComponent backstageView = (javax.swing.JComponent) ((javax.swing.JComponent) findNamedOnEdt(owner,
			"officeBackstageOverlay")).getClientProperty("microproject.backstage.view");
		assertNotNull(backstageView, "Backstage view is not registered on its overlay");
		int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		java.util.Map<javax.swing.KeyStroke, String> fileWide = java.util.Map.of(
			javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_N, menuMask), MenuActionConstants.ACTION_NEW_PROJECT,
			javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_O, menuMask), MenuActionConstants.ACTION_OPEN_PROJECT,
			javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_S, menuMask), MenuActionConstants.ACTION_SAVE_PROJECT,
			javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_P, menuMask), MenuActionConstants.ACTION_PRINT,
			javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F1, 0), MenuActionConstants.ACTION_MICROPROJECT_DOCUMENTATION);
		for (java.util.Map.Entry<javax.swing.KeyStroke, String> entry : fileWide.entrySet()) {
			assertEquals(entry.getValue(), rootMap.get(entry.getKey()),
				"file-wide action stays on the root pane while Backstage is open: " + entry.getKey());
			assertEquals(null, backstageView.getInputMap(javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
				.get(entry.getKey()), "Backstage must not swallow file-wide key " + entry.getKey());
		}
		assertEquals("closeBackstage", backstageView.getInputMap(javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
			.get(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0)),
			"Esc must keep closing Backstage");

		robot.keyPress(java.awt.event.KeyEvent.VK_F2);
		robot.keyRelease(java.awt.event.KeyEvent.VK_F2);
		robot.waitForIdle();
		robot.keyPress(java.awt.event.KeyEvent.VK_INSERT);
		robot.keyRelease(java.awt.event.KeyEvent.VK_INSERT);
		robot.waitForIdle();
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_I);
		robot.keyRelease(java.awt.event.KeyEvent.VK_I);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		robot.waitForIdle();
		robot.delay(300);
		boolean[] editing = new boolean[1];
		SwingUtilities.invokeAndWait(() -> editing[0] = sheet.isEditing());
		assertFalse(editing[0], "F2 under Backstage started editing a cell of the hidden table");
		assertEquals(taskCount, countTasks(project),
			"Insert or Ctrl+I under Backstage changed the number of tasks");
		assertNotNull(findNamedOnEdt(owner, "officeBackstageOverlay"), "Backstage closed unexpectedly");

		robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> findNamedOnEdt(owner, "officeBackstageOverlay") == null,
			"Esc did not close Backstage");
		robot.keyPress(java.awt.event.KeyEvent.VK_F2);
		robot.keyRelease(java.awt.event.KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> {
			boolean[] now = new boolean[1];
			try { SwingUtilities.invokeAndWait(() -> now[0] = sheet.isEditing()); }
			catch (Exception e) { throw new AssertionError(e); }
			return now[0];
		}, "F2 after closing Backstage did not start editing the selected cell");
		SwingUtilities.invokeAndWait(() -> {
			if (sheet.isEditing()) sheet.getCellEditor().cancelCellEditing();
		});
		assertEquals(taskCount, countTasks(project), "the shortcut test changed the number of tasks");
	}

	private static int countTasks(Project project) {
		int count = 0;
		for (java.util.Iterator<Task> tasks = project.getTaskOutlineIterator(); tasks.hasNext(); tasks.next()) count++;
		return count;
	}

	/** #1546: File > Print > Preview keeps the Print page behind the separate preview window. */
	@Test
	void robotPrintPreviewKeepsBackstagePrintPageOpenAndItsSettings() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		createStartedWindow("microProject — Backstage Print Preview acceptance");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("backstage-print-preview-gui", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Backstage Print Preview GUI");
		SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(project));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getProject() == project,
			"Print Preview project was not registered as the active document");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindowForRobot(robot);
		AbstractButton previewButton = findCommandButton(window.getRibbonPanel(), "RibbonPrintPreview", robot);
		Component printPage = findNamedOnEdt(window, "officeBackstagePrintPage");
		assertNotNull(printPage, "File > Print did not show the Backstage Print page");
		GuiAcceptanceSupport.awaitBackstagePrintPreviewReady(robot, window);
		JSpinner copies = (JSpinner) findNamedOnEdt(window, "officeBackstagePrintCopies");
		assertNotNull(copies, "Backstage Print page has no copies field");
		SwingUtilities.invokeAndWait(() -> copies.setValue(3));
		List<String> settingsBefore = new ArrayList<>();
		SwingUtilities.invokeAndWait(() -> settingsBefore.addAll(printPageState(printPage)));

		click(robot, previewButton);
		GuiAcceptanceSupport.await(() -> visibleDialog(PrintPreviewFrame.class) != null,
			"File > Print > Preview did not open the separate preview window");
		Window preview = visibleDialog(PrintPreviewFrame.class);
		assertTrue(isShowingOnEdt(findNamedOnEdt(window, "officeBackstageOverlay")),
			"Backstage closed while the separate preview window was open");
		assertTrue(isShowingOnEdt(printPage),
			"The main window did not keep the Print page behind the preview window");

		SwingUtilities.invokeAndWait(() -> preview.dispatchEvent(
			new WindowEvent(preview, WindowEvent.WINDOW_CLOSING)));
		GuiAcceptanceSupport.await(() -> visibleDialog(PrintPreviewFrame.class) == null,
			"The separate preview window did not close");
		robot.waitForIdle();
		assertTrue(isShowingOnEdt(findNamedOnEdt(window, "officeBackstageOverlay")),
			"Backstage closed after the separate preview window closed");
		assertTrue(isShowingOnEdt(printPage), "Closing the preview did not return to the Print page");
		assertTrue(findNamedOnEdt(window, "officeBackstagePrintPage") == printPage,
			"Closing the preview rebuilt the Print page instead of keeping it");
		List<String> settingsAfter = new ArrayList<>();
		SwingUtilities.invokeAndWait(() -> settingsAfter.addAll(printPageState(printPage)));
		assertEquals(settingsBefore, settingsAfter,
			"Closing the preview changed the Print page's page count or print settings");
		assertEquals(3, copies.getValue(), "Closing the preview reset the copies setting");
	}

	/** Copies, selector values and visible texts (page count included) of the Backstage Print page. */
	private static List<String> printPageState(Component root) {
		List<String> state = new ArrayList<>();
		for (Component component : flatten(root)) {
			if (!component.isShowing()) continue;
			if (component instanceof JSpinner spinner) state.add(component.getName() + "=" + spinner.getValue());
			else if (component instanceof JComboBox<?> combo) state.add(component.getName() + "=" + combo.getSelectedItem());
			else if (component instanceof JLabel label) state.add("label=" + label.getText());
			else if (component instanceof AbstractButton button) state.add("button=" + button.getText());
		}
		return state;
	}

	/** #398: physical File/Open Escape and Cancel both cancel the real chooser without changing documents. */
	@Test
	@GuiJourney(InputMechanism.FILE_CHOOSER)
	void robotEscapeAndCancelCloseTheFileOpenChooserWithoutOpeningAProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		previousSystemChooserProperty = System.getProperty("flatlaf.useSystemFileChooser");
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		com.microproject.ui.testsupport.SwingFileChooser.select();
		createWindow("microProject — File/Open cancellation acceptance (#398)");
		// Application initialization may install its default chooser provider.
		SwingFileChooserProvider swingChooser = new SwingFileChooserProvider();
		AtomicBoolean chooserCallStarted = new AtomicBoolean();
		AtomicBoolean chooserCallReturned = new AtomicBoolean();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				chooserCallStarted.set(true);
				try { return swingChooser.chooseFileName(save, selectedFileName, parent); }
				finally { chooserCallReturned.set(true); }
			}
			@Override public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
				chooserCallStarted.set(true);
				try { return swingChooser.chooseFileNames(save, selectedFileName, parent); }
				finally { chooserCallReturned.set(true); }
			}
		});

		saveWindowTrace = new WindowTrace();
		saveWindowTrace.open();
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindowForRobot(robot);
		var recorder = com.microproject.ui.testsupport.GuiRunRecorder.current();
		int fixtureViolationsBefore = recorder.count("edt-violation");
		int documentsBefore = SwingUiDispatcher.callAndWait(() -> manager.getFrameManager().getAllFrames().size());
		assertEquals(fixtureViolationsBefore, recorder.count("edt-violation"),
			"the File/Open fixture must inspect document frames on the EDT");

		try (EdtSamples opening = EdtSamples.start()) {
			clickBackstageOpenTile(robot);
			awaitWithWindowTrace(() -> visibleFileChooserDialog() != null,
				() -> "File/Open did not show the Swing file chooser; providerStarted=" + chooserCallStarted.get()
					+ ", providerReturned=" + chooserCallReturned.get() + "\n" + opening.summary());
			Window escapeChooser = visibleFileChooserDialog();
			GuiAcceptanceSupport.await(() -> {
				Component owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
				return owner != null && SwingUtilities.getWindowAncestor(owner) == escapeChooser;
			}, "File/Open did not acquire keyboard focus");
			assertFallbackReady(escapeChooser);
			robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
			robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
			awaitWithWindowTrace(() -> chooserCallReturned.get() && visibleFileChooserDialog() == null,
				() -> "Escape did not cancel File/Open\n" + opening.summary());
			assertEquals(documentsBefore, SwingUiDispatcher.callAndWait(() -> manager.getFrameManager().getAllFrames().size()),
				"Escape cancellation must not open a project");

			chooserCallReturned.set(false);
			clickBackstageOpenTile(robot);
			GuiAcceptanceSupport.await(() -> visibleFileChooserDialog() != null,
				"File/Open did not reopen after Escape cancellation");
			Window cancelChooser = visibleFileChooserDialog();
			assertFallbackReady(cancelChooser);
			AbstractButton cancel = findFileChooserCancelButton(cancelChooser);
			assertTrue(cancel != null && cancel.isShowing(), "File/Open chooser has no visible Cancel button");
			click(robot, cancel);
			awaitWithWindowTrace(() -> chooserCallReturned.get() && visibleFileChooserDialog() == null,
				() -> "Physical Cancel did not close File/Open\n" + opening.summary());
			assertEquals(documentsBefore, SwingUiDispatcher.callAndWait(() -> manager.getFrameManager().getAllFrames().size()),
				"Cancel must not open a project");
		}
	}

	private static void assertFallbackReady(Window window) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JFileChooser chooser = findFileChooser(window);
			assertTrue(chooser.isShowing() && chooser.isEnabled(), "Cancel must target the visible chooser");
			if (Environment.isWindows()) {
				assertTrue(chooser.getUI() instanceof com.microproject.ui.util.WindowsSwingFallbackFileChooserUI,
					"The real Open route must use the non-shell icon delegate");
				assertEquals(Boolean.FALSE, chooser.getClientProperty("FileChooser.useShellFolder"),
					"Native shell sorting must stay disabled on reopen");
			}
		});
	}

	/** #398: exercise Escape against the default Windows native chooser, not only FlatLaf's Swing fallback. */
	@Test
	void robotEscapeCancelsDefaultWindowsFileOpenChooserWithoutOpeningAProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for native chooser acceptance coverage.");
		assertTrue(FlatNativeWindowsLibrary.isLoaded(),
			"The Windows native chooser acceptance route requires FlatLaf's loaded Windows native library.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		previousSystemChooserProperty = System.getProperty("flatlaf.useSystemFileChooser");
		System.clearProperty("flatlaf.useSystemFileChooser");
		Environment.setClientSide(true);
		Environment.setNewLook(true);

		createWindow("microProject — native File/Open Escape acceptance (#398)");
		AtomicBoolean chooserCallStarted = new AtomicBoolean();
		AtomicBoolean chooserCallReturned = new AtomicBoolean();
		AtomicBoolean chooserCancelled = new AtomicBoolean();
		AtomicReference<Throwable> chooserFailure = new AtomicReference<>();
		AtomicReference<Instant> chooserProviderStartedAt = new AtomicReference<>();
		AtomicReference<Instant> chooserProviderReturnedAt = new AtomicReference<>();
		AtomicReference<String> chooserOwnerAtProviderEntry = new AtomicReference<>("not-entered");
		AtomicReference<Window> chooserOwnerWindow = new AtomicReference<>();
		SwingFileChooserProvider nativeProvider = new SwingFileChooserProvider();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override
			public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				chooserProviderStartedAt.set(Instant.now());
				chooserOwnerAtProviderEntry.set(describeChooserOwner(parent));
				chooserOwnerWindow.set(resolveChooserOwner(parent));
				chooserCallStarted.set(true);
				try {
					String selected = nativeProvider.chooseFileName(save, selectedFileName, parent);
					chooserCancelled.set(selected == null);
					return selected;
				} catch (RuntimeException | Error failure) {
					chooserFailure.set(failure);
					throw failure;
				} finally {
					chooserProviderReturnedAt.set(Instant.now());
					chooserCallReturned.set(true);
				}
			}

			@Override
			public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
				chooserProviderStartedAt.set(Instant.now());
				chooserOwnerAtProviderEntry.set(describeChooserOwner(parent));
				chooserOwnerWindow.set(resolveChooserOwner(parent));
				chooserCallStarted.set(true);
				try {
					List<String> selected = nativeProvider.chooseFileNames(save, selectedFileName, parent);
					chooserCancelled.set(selected.isEmpty());
					return selected;
				} catch (RuntimeException | Error failure) {
					chooserFailure.set(failure);
					throw failure;
				} finally {
					chooserProviderReturnedAt.set(Instant.now());
					chooserCallReturned.set(true);
				}
			}
		});

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindowForRobot(robot);
		int documentsBefore = manager.getFrameManager().getAllFrames().size();
		verifyNativeChooserEscape(robot, () -> pressCtrlO(robot), chooserCallStarted, chooserCallReturned,
			chooserCancelled, chooserFailure, "Ctrl+O", chooserProviderStartedAt, chooserProviderReturnedAt,
			chooserOwnerAtProviderEntry, chooserOwnerWindow);
		assertEquals(documentsBefore, manager.getFrameManager().getAllFrames().size(),
			"native Ctrl+O cancellation must not open a project");
		verifyNativeChooserEscape(robot,
			() -> clickBackstageOpenTile(robot),
			chooserCallStarted, chooserCallReturned,
			chooserCancelled, chooserFailure, "Ribbon Open", chooserProviderStartedAt, chooserProviderReturnedAt,
			chooserOwnerAtProviderEntry, chooserOwnerWindow);
		assertEquals(documentsBefore, manager.getFrameManager().getAllFrames().size(),
			"native Ribbon Open cancellation must not open a project");
		verifyNativeChooserCancelButton(robot,
			() -> clickBackstageOpenTile(robot), chooserCallStarted,
			chooserCallReturned, chooserCancelled, chooserFailure, "Ribbon Open", chooserProviderStartedAt,
			chooserProviderReturnedAt, chooserOwnerAtProviderEntry, chooserOwnerWindow);
		assertEquals(documentsBefore, manager.getFrameManager().getAllFrames().size(),
			"native Ribbon Open Cancel must not open a project");
	}

	/** #3504: observe the real native chooser's relative-name resolution after selecting each Backstage folder. */
	@Test
	void nativeSaveAsUsesTheSelectedCurrentAndRecentFolders() throws Exception {
		Assumptions.assumeTrue(System.getProperty("os.name", "").startsWith("Windows"), "The native Save As directory journey requires Windows.");
		assertFalse(GraphicsEnvironment.isHeadless(), "Windows desktop required");
		assertTrue(FlatNativeWindowsLibrary.isLoaded(), "Windows native chooser required");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		previousSystemChooserProperty = System.getProperty("flatlaf.useSystemFileChooser");
		System.clearProperty("flatlaf.useSystemFileChooser");
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		mppSaveDirectory = Files.createTempDirectory("native-save-as-folder-");
		Path current = Files.createDirectories(mppSaveDirectory.resolve("current"));
		Path recent = Files.createDirectories(mppSaveDirectory.resolve("recent"));
		Path history = Files.createDirectories(mppSaveDirectory.resolve("history"));
		Path original = current.resolve("project.mpo");
		Path recentFile = recent.resolve("previous.mpo");
		writeMpoProject(original, "Current folder fixture");
		writeMpoProject(recentFile, "Recent folder fixture");
		byte[] originalBytes = Files.readAllBytes(original);
		createWindow("microProject — native Save As folder acceptance (#3504)");
		SwingUtilities.invokeAndWait(() -> {
			manager.recentProjectStore.recordOpened(recentFile.toString());
			manager.openLocalProjectsSequentially(new String[] {original.toString()});
		});
		GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() ->
			manager.getCurrentFrame() != null && manager.findFrameForProjectFile(original.toString()) == manager.getCurrentFrame()),
			"current fixture must be the actual open document");
		SwingFileChooserProvider provider = new SwingFileChooserProvider();
		AtomicBoolean started = new AtomicBoolean();
		AtomicBoolean returned = new AtomicBoolean();
		AtomicReference<String> hint = new AtomicReference<>();
		AtomicReference<String> result = new AtomicReference<>();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				assertTrue(save, "Backstage Save As must invoke the save chooser");
				hint.set(selectedFileName);
				started.set(true);
				try {
					result.set(provider.chooseFileName(true, selectedFileName, parent));
					// Observe the actual approved native result without allowing a document write.
					return null;
				} finally { returned.set(true); }
			}
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		var clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
		var previousClipboard = clipboard.getContents(null);
		try {
			for (Path expected : List.of(current, recent)) {
				// Seed real Windows chooser history with a distinct, genuinely approved absolute path.
				Path seed = history.resolve("seed.mpo");
				started.set(false); returned.set(false); result.set(null);
				observeNativeSaveSelection(robot, () -> SwingUtilities.invokeLater(() -> {
					started.set(true);
					try { result.set(provider.chooseFileName(true, seed.toString(), window)); }
					finally { returned.set(true); }
				}), started, returned, seed.toString(), "seed-history-before-" + expected.getFileName());
				assertNotNull(result.get(), "history seed must be approved");
				assertTrue(Files.isSameFile(history, Path.of(result.get()).getParent()), "seed must establish distinct chooser history");
				started.set(false); returned.set(false); result.set(null); hint.set(null);
				String relative = "relative-" + expected.getFileName() + ".mpo";
				observeNativeSaveSelection(robot, () -> clickBackstageSaveFolder(robot, expected, expected.equals(current)),
					started, returned, relative, "folder-" + expected.getFileName());
				assertNotNull(hint.get(), "the actual selected row must pass a suggested path");
				assertTrue(Files.isSameFile(expected, Path.of(hint.get()).getParent()), "Backstage must pass the selected row's directory\n" + hint.get());
				assertEquals("project.mpo", Path.of(hint.get()).getFileName().toString());
				assertNotNull(result.get(), "the native chooser must approve the typed relative filename");
				Path selected = Path.of(result.get());
				assertEquals(relative, selected.getFileName().toString());
				assertTrue(Files.isSameFile(expected, selected.getParent()),
					"relative name resolves against the actual displayed directory, not history: " + selected);
				assertFalse(Files.exists(selected), "observing approval must not write a file");
				assertArrayEquals(originalBytes, Files.readAllBytes(original));
			}
		} finally {
			if (previousClipboard != null) clipboard.setContents(previousClipboard, null);
		}
	}

	private void clickBackstageSaveFolder(Robot robot, Path folder, boolean current) throws Exception {
		if (findNamedOnEdt(window, "officeBackstageOverlay") == null) {
			click(robot, findRibbonTab(window.getRibbonPanel(), "File", "ファイル"));
			GuiAcceptanceSupport.await(() -> findNamedOnEdt(window, "officeBackstageView") != null, "File Backstage");
		}
		click(robot, findNamedOnEdt(window, "officeBackstageNav-saveAs"));
		AtomicReference<AbstractButton> selected = new AtomicReference<>();
		GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> {
			for (Component component : flatten(window)) {
				if (!(component instanceof AbstractButton button) || !button.isShowing() || !button.isEnabled()) continue;
				String name = button.getName();
				if (name == null || !(current ? name.equals("officeBackstageSaveAsCurrentFolder") : name.startsWith("officeBackstageSaveAsFolder-"))) continue;
				if (folder.toString().equals(button.getToolTipText())) { selected.set(button); return true; }
			}
			return false;
		}), "actual Backstage folder row must be visible: " + folder);
		click(robot, selected.get());
	}

	private void observeNativeSaveSelection(Robot robot, GuiCommand open, AtomicBoolean started,
			AtomicBoolean returned, String enteredName, String route) throws Exception {
		activateWindowForRobot(robot, false);
		try (PreparedNativeChooserProbe probe = PreparedNativeChooserProbe.start(route)) {
			probe.awaitPrepared();
			open.run();
			probe.startReadinessDeadline();
			GuiAcceptanceSupport.await(started::get, route + " native save provider entered");
			requireNativeCancelControl(awaitNativeChooserSnapshot(probe, route), route);
			assertFalse(returned.get(), route + " native chooser must still be modal");
			captureNativeChooserScreen(robot, "issue-3504-" + route + "-before-filename.png");
			Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(enteredName), null);
			robot.keyPress(java.awt.event.KeyEvent.VK_ALT);
			try { robot.keyPress(java.awt.event.KeyEvent.VK_N); robot.keyRelease(java.awt.event.KeyEvent.VK_N); }
			finally { robot.keyRelease(java.awt.event.KeyEvent.VK_ALT); }
			robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
			try {
				robot.keyPress(java.awt.event.KeyEvent.VK_A); robot.keyRelease(java.awt.event.KeyEvent.VK_A);
				robot.keyPress(java.awt.event.KeyEvent.VK_V); robot.keyRelease(java.awt.event.KeyEvent.VK_V);
			} finally { robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL); }
			robot.keyPress(java.awt.event.KeyEvent.VK_ENTER); robot.keyRelease(java.awt.event.KeyEvent.VK_ENTER);
			robot.waitForIdle();
			GuiAcceptanceSupport.await(returned::get, route + " native chooser returned after approving the typed filename");
			SwingUtilities.invokeAndWait(() -> {});
		} finally {
			if (started.get() && !returned.get()) {
				robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE); robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
				robot.waitForIdle();
			}
		}
	}

	@Test
	void nativeChooserOverlayDetectionAcceptsAWhiteDialogWithVisibleChrome() {
		BufferedImage before = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
		BufferedImage after = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < before.getHeight(); y++) {
			for (int x = 0; x < before.getWidth(); x++) {
				before.setRGB(x, y, Color.WHITE.getRGB());
				after.setRGB(x, y, Color.WHITE.getRGB());
			}
		}
		// A native chooser can have a white body over a white application. Its
		// title bar and frame still provide a large, connected desktop overlay.
		for (int x = 30; x < 370; x++) {
			after.setRGB(x, 20, Color.GRAY.getRGB());
			after.setRGB(x, 45, Color.LIGHT_GRAY.getRGB());
			after.setRGB(x, 279, Color.GRAY.getRGB());
		}
		for (int y = 20; y < 280; y++) {
			after.setRGB(30, y, Color.GRAY.getRGB());
			after.setRGB(369, y, Color.GRAY.getRGB());
		}
		assertFalse(visibleDialogOverlayBounds(before, after).isEmpty(),
			"visible native chooser chrome must count even when its white body matches the application");
	}

	@Test
	void preferencesLanguageLocaleTabPersistsLanguageAndCountryAndTheirFormattersFollowSelection() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousLocalePreference = null;
		localePreferences = Preferences.userNodeForPackage(ConfigurationFile.class);
		previousLocalePreference = localePreferences.get("locale", null);
		previousDefaultLocale = Locale.getDefault();
		previousFormatLocale = Locale.getDefault(Locale.Category.FORMAT);
		previousDisplayLocale = Locale.getDefault(Locale.Category.DISPLAY);
		localePreferences.put("locale", "default");
		localePreferences.flush();
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setNewLook(true);

		createWindow("microProject — locale preference acceptance");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		AbstractButton localeCommand = findCommandButton(window.getRibbonPanel(), "RibbonLocale", robot);
		click(robot, localeCommand);
		GuiAcceptanceSupport.await(() -> visibleDialog(PreferencesDialogBox.class) != null,
			"RibbonLocale did not open Preferences");
		PreferencesDialogBox dialog = (PreferencesDialogBox) visibleDialog(PreferencesDialogBox.class);
		javax.swing.JList<?> categories = flatten(dialog).stream().filter(javax.swing.JList.class::isInstance)
			.map(javax.swing.JList.class::cast).filter(list -> "preferencesCategories".equals(list.getName()))
			.findFirst().orElseThrow(() -> new AssertionError("Preferences dialog has no category list"));
		assertEquals(UsabilityStrings.text("preferences.language"), categories.getSelectedValue(),
			"RibbonLocale must select Language and locale");
		DialogLayoutAssertions.assertTextControlsAtPreferredHeight(dialog, "Preferences Language and locale tab");
		selectGermanLocale(robot, dialog);
		click(robot, findButton(dialog, UsabilityStrings.text("preferences.apply")));
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Preferences dialog did not apply the locale");

		assertEquals("de_DE", localePreferences.get("locale", "missing"),
			"Preferences dialog did not persist its selected language and country");
		Locale.setDefault(Locale.GERMANY);
		assertEquals("1234,50 €", com.microproject.datatype.Money.normalCurrencyFormat(1234.5, false));
		assertTrue(com.microproject.util.DateTime.utcDateFormatInstance()
			.format(new java.util.Date(1767312000000L)).startsWith("02.01."));
	}

	/** MSP documents returning from a report by switching back to View > Gantt Chart. */
	@Test
	void robotReturnsFromReportToGanttThroughTheDocumentedViewRoute() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);

		createWindow("microProject — Report to Gantt navigation acceptance");
		SwingUtilities.invokeAndWait(() -> window.setSize(900, 700));
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("report-navigation-gui", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Report navigation GUI");
		SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(project));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getProject() == project, "report navigation project did not open");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindowForRobot(robot);
		AbstractButton reportTab = findRibbonTab(window.getRibbonPanel(), "Report", "レポート");
		assertTrue(reportTab.isShowing(), "Report ribbon tab must be physically visible");
		click(robot, reportTab);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(reportTab::isSelected, "Report ribbon tab did not become selected");
		AbstractButton report = RibbonGuiSupport.findVisibleOrExpand(robot, window.getRibbonPanel(), "RibbonReport");
		assertTrue(report.isShowing() && report.isEnabled(), "RibbonReport must be visible and enabled before its physical click");
		assertEquals(window, SwingUtilities.getWindowAncestor(RibbonGuiButton.component(report)),
			"RibbonReport must belong to the active document shell");
		click(robot, report);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> MenuActionConstants.ACTION_REPORT.equals(manager.getTopViewId()),
			"Report command did not activate the report view");

		AbstractButton viewTab = findRibbonTab(window.getRibbonPanel(), "View", "ビュー");
		click(robot, viewTab);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(viewTab::isSelected, "View ribbon tab did not become selected");
		AbstractButton gantt = RibbonGuiSupport.findVisibleOrExpand(robot, window.getRibbonPanel(), "RibbonGantt");
		assertTrue(gantt.isShowing() && gantt.isEnabled(),
			"View > Gantt Chart must remain an available return route from Report");
		java.util.concurrent.atomic.AtomicBoolean dispatched = new java.util.concurrent.atomic.AtomicBoolean();
		java.awt.event.ActionListener probe = event -> dispatched.set(true);
		SwingUtilities.invokeAndWait(() -> gantt.addActionListener(probe));
		Point primary;
		try {
			primary = RibbonGuiSupport.clickSplitPrimary(robot, gantt);
			GuiAcceptanceSupport.await(dispatched::get, "Gantt primary did not receive a physical click; point=" + primary
				+ " bounds=" + gantt.getBounds() + " showing=" + gantt.isShowing());
		} finally {
			SwingUtilities.invokeAndWait(() -> gantt.removeActionListener(probe));
		}
		try {
			GuiAcceptanceSupport.await(() -> MenuActionConstants.ACTION_GANTT.equals(manager.getTopViewId()),
				"View > Gantt Chart did not return from Report to the task schedule");
		} catch (AssertionError failure) {
			throw new AssertionError("Gantt primary action fired but view did not change: "
				+ manager.getLastRibbonCommandResult() + " action=" + gantt.getAction()
				+ " actionResult=" + (gantt.getAction() == null ? null : gantt.getAction().getValue(com.microproject.ribbon.RibbonCommandResult.RESULT_ACTION_PROPERTY))
				+ " listeners=" + java.util.Arrays.toString(gantt.getActionListeners())
				+ " selected=" + gantt.isSelected() + " topView=" + manager.getTopViewId(), failure);
		}
	}

	/**
	 * GUI-RIBBON-FILE-01: New is not accepted until its physical OK route has
	 * created a visible document with the entered model name.  This catches the
	 * historic EDT failure before the dialog as well as the later silent failure
	 * between dialog submission and document-frame registration.
	 */
	@Test
	void robotCreatesNewLocalProjectFromTheFileRibbon() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setNewLook(true);

		createStartedWindow("microProject — New project creation acceptance");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindowForRobot(robot);
		robot.delay(500);
		// Windows may consume a command click while transferring foreground
		// activation. Repeat the same physical route a bounded number of times;
		// every attempt still requires the real dialog and document registration.
		for (int attempt = 0; attempt < 3 && visibleDialog(ProjectDialog.class) == null; attempt++) {
			if (attempt > 0) activateWindowForRobot(robot);
			AbstractButton newButton = findCommandButton(window.getRibbonPanel(), "RibbonNewProject", robot);
			assertTrue(newButton.isShowing(), "RibbonNewProject must be physically showing on attempt " + (attempt + 1));
			assertTrue(newButton.isEnabled(), "RibbonNewProject must be enabled on attempt " + (attempt + 1));
			click(robot, newButton);
			robot.waitForIdle();
			try {
				GuiAcceptanceSupport.await(() -> visibleDialog(ProjectDialog.class) != null,
					"New did not show the project dialog on attempt " + (attempt + 1));
			} catch (AssertionError ignored) {
				// Keep the retry physical and bounded; the final assertion below
				// remains release-blocking if the command never opens its dialog.
			}
		}
		assertTrue(visibleDialog(ProjectDialog.class) != null,
			"New did not show the project dialog after physical foreground retries");
		ProjectDialog dialog = (ProjectDialog) visibleDialog(ProjectDialog.class);
		JTextField name = findProjectNameField(dialog);
		String expectedName = "Robot File Ribbon New Project";
		SwingUtilities.invokeAndWait(() -> {
			dialog.toFront();
			dialog.requestFocus();
		});
		robot.delay(200);
		click(robot, name);
		robot.waitForIdle();
		// A dialog activated from a foreground-retry can consume the first child
		// click while transferring native focus; repeat the physical field click
		// before sending the transaction keystrokes.
		click(robot, name);
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_A);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		type(robot, expectedName);
		AbstractButton ok = findButton(dialog, Messages.getString("ButtonText.OK"));
		click(robot, ok);
		try {
			GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null,
				"New accepted the dialog but did not register a document frame");
		} catch (AssertionError firstAttempt) {
			SwingUtilities.invokeAndWait(() -> {
				dialog.toFront();
				dialog.requestFocus();
				dialog.setAlwaysOnTop(true);
			});
			Point dialogLocation = dialog.getLocationOnScreen();
			robot.mouseMove(dialogLocation.x + Math.max(8, dialog.getWidth() / 2), dialogLocation.y + 8);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			robot.delay(150);
			click(robot, ok);
			GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null,
				"New did not register a document frame after the physical OK retry");
		}
		Project created = manager.getCurrentFrame().getProject();
		assertEquals(expectedName, created.getName(), "New did not apply the dialog name to the created project");
		assertTrue(manager.getFrameManager().getAllFrames().contains(manager.getCurrentFrame()),
			"New did not expose the created project through the frame manager");
	}

	/** Changing locale through the real ribbon must restart into the same native window. */
	@Test
	void localeChangeRestartsThroughStartupFactoryAndKeepsWindowUsable() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		previousDefaultLocale = Locale.getDefault();
		previousFormatLocale = Locale.getDefault(Locale.Category.FORMAT);
		previousDisplayLocale = Locale.getDefault(Locale.Category.DISPLAY);
		localePreferences = Preferences.userNodeForPackage(ConfigurationFile.class);
		previousLocalePreference = localePreferences.get("locale", null);
		localePreferences.put("locale", "default");
		localePreferences.flush();
		createStartedWindow("microProject — locale restart acceptance");
		GraphicManager initialManager = manager;
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		click(robot, findCommandButton(window.getRibbonPanel(), "RibbonLocale", robot));
		GuiAcceptanceSupport.await(() -> visibleDialog(PreferencesDialogBox.class) != null,
			"RibbonLocale did not open Preferences");
		PreferencesDialogBox dialog = (PreferencesDialogBox) visibleDialog(PreferencesDialogBox.class);
		javax.swing.JList<?> categories = flatten(dialog).stream().filter(javax.swing.JList.class::isInstance)
			.map(javax.swing.JList.class::cast).filter(list -> "preferencesCategories".equals(list.getName()))
			.findFirst().orElseThrow(() -> new AssertionError("Preferences dialog has no category list"));
		assertEquals(UsabilityStrings.text("preferences.language"), categories.getSelectedValue(),
			"RibbonLocale must open Language and locale");
		click(robot, findButton(dialog, UsabilityStrings.text("preferences.cancel")));
		GuiAcceptanceSupport.await(() -> visibleDialog(PreferencesDialogBox.class) == null,
			"Preferences dialog did not close through Cancel");
		assertEquals("default", localePreferences.get("locale", "missing"), "Cancel must leave locale unchanged");
		click(robot, findCommandButton(window.getRibbonPanel(), "RibbonLocale", robot));
		GuiAcceptanceSupport.await(() -> visibleDialog(PreferencesDialogBox.class) != null,
			"RibbonLocale did not reopen Preferences");
		PreferencesDialogBox reopenedDialog = (PreferencesDialogBox) visibleDialog(PreferencesDialogBox.class);
		selectGermanLocale(robot, reopenedDialog);
		click(robot, findButton(reopenedDialog, UsabilityStrings.text("preferences.apply")));
		GuiAcceptanceSupport.await(() -> visibleDialog(PreferencesDialogBox.class) == null,
			"Preferences dialog did not close after applying locale");
		assertEquals("de_DE", localePreferences.get("locale", "missing"), "Apply must persist de_DE before restart");
		GuiAcceptanceSupport.await(() -> window.getGraphicManager() != null
			&& window.getGraphicManager() != initialManager,
			"Locale change did not install a new GraphicManager through StartupFactory");
		manager = window.getGraphicManager();
		AbstractButton[] restoredTaskTab = new AbstractButton[1];
		String taskTabTitle = java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title");
		GuiAcceptanceSupport.await(() -> {
			try {
				restoredTaskTab[0] = findRibbonTab(window.getRibbonPanel(), taskTabTitle);
				return restoredTaskTab[0].isShowing();
			} catch (AssertionError notLaidOutYet) {
				return false;
			}
		}, "Restarted Swing ribbon did not expose its Task tab");
		AbstractButton taskTab = restoredTaskTab[0];
		activateWindowForRobot(robot);
		click(robot, taskTab);
		GuiAcceptanceSupport.await(taskTab::isSelected, "Restarted application did not restore the Task ribbon tab");
		AbstractButton restoredTaskInformation = RibbonGuiSupport.findVisibleOrExpand(robot, window.getRibbonPanel(), "RibbonTaskInformation");
		assertTrue(window.isShowing() && manager.getFrameManager() != null && restoredTaskInformation.isShowing(),
			"Restarted application did not restore an interactive ribbon in the existing visible window");
		assertEquals("de_DE", localePreferences.get("locale", "missing"),
			"Locale restart did not preserve the selected preference");
		assertTrue(manager.getContainer() == window,
			"Restart replaced the native window instead of rebuilding its application UI");
	}

	@Test
	void startupFactoryRestartRestoresBothOpenMpoDocuments() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		restartFirstProject = Files.createTempFile("restart-workspace-alpha-", ".mpo");
		restartSecondProject = Files.createTempFile("restart-workspace-beta-", ".mpo");
		writeMpoProject(restartFirstProject, "Restart workspace Alpha");
		writeMpoProject(restartSecondProject, "Restart workspace Beta");
		createWindow("microProject — workspace restart acceptance");
		SwingUtilities.invokeAndWait(() -> manager.openLocalProjectsSequentially(new String[] {
			restartFirstProject.toString(), restartSecondProject.toString() }));
		GuiAcceptanceSupport.await(() -> manager.getFrameManager().getAllFrames().size() == 2,
			"Workspace fixture did not open two MPO documents");
		DocumentFrame firstFrame = manager.findFrameForProjectFile(restartFirstProject.toString());
		SwingUtilities.invokeAndWait(() -> firstFrame.activateView(MenuActionConstants.ACTION_NETWORK));
		assertEquals(MenuActionConstants.ACTION_NETWORK, firstFrame.getTopViewId(),
			"workspace fixture must start with a non-default view to detect restore being overwritten");

		ApplicationStartupFactory startup = new ApplicationStartupFactory(new HashMap<>());
		SwingUtilities.invokeAndWait(() -> manager = startup.restart(manager));
		GuiAcceptanceSupport.await(() -> manager.getFrameManager() != null
			&& manager.getFrameManager().getAllFrames().size() == 2
			&& manager.findFrameForProjectFile(restartFirstProject.toString()) != null
			&& manager.findFrameForProjectFile(restartSecondProject.toString()) != null
			&& GraphicManager.getLastWorkspace() == null,
			"StartupFactory restart did not restore both open MPO documents");
		assertEquals(MenuActionConstants.ACTION_NETWORK,
			manager.findFrameForProjectFile(restartFirstProject.toString()).getTopViewId(),
			"the restored workspace view must not be overwritten with the initial Gantt view");
		assertTrue(window.isShowing(), "Workspace restart hid or replaced the native window");
		assertTrue(manager.getContainer() == window,
			"Workspace restart attached the restored documents to a different native window");
		SwingUtilities.invokeAndWait(() -> {
			for (Object frame : new ArrayList<>(manager.getFrameManager().getAllFrames()))
				manager.getFrameManager().removeFrame((NamedFrame) frame);
			manager.encodeWorkspace();
		});
	}

	private static void writeMpoProject(Path target, String name) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name + " pool", undo), undo);
		project.initialize(false, false);
		project.setName(name);
		MpoFileImporter exporter = new MpoFileImporter();
		exporter.setProject(project);
		exporter.setFileName(target.toString());
		exporter.exportFile();
	}

	private void createWindow(String title) throws Exception {
		createWindow(title, null);
	}

	private void createWindow(String title, PodSaveQueueTrace saveQueue) throws Exception {
		installFixtureSwingDispatcher();
		Init.initialize();
		assertNotNull(CellStyles.getInstance(), "application cell styles must be initialized before creating the window");
		previousJobQueue = SessionFactory.getInstance().getJobQueue();
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame(title, null);
			manager = saveQueue == null ? new GraphicManager(window) : new GraphicManager(window) {
				@Override public JobQueue getJobQueue() {
					if (jobQueue == null) jobQueue = saveQueue;
					return super.getJobQueue();
				}
				@Override protected boolean beforeExternalRoute(String routeId) {
					if ("saveAsProject".equals(routeId)) {
						DocumentFrame current = SwingUtilities.isEventDispatchThread() ? getCurrentFrame() : null;
						saveQueue.routes.add("route=" + routeId + " edt=" + SwingUtilities.isEventDispatchThread()
							+ " project=" + podIdentity(current == null ? null : current.getProject())
							+ " managerQueue=" + podIdentity(getJobQueue())
							+ " sessionQueue=" + podIdentity(SessionFactory.getInstance().getLocalSession().getJobQueue()));
					}
					return super.beforeExternalRoute(routeId);
				}
			};
			window.setGraphicManager(manager);
			manager.initView();
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			window.setSize(1200, 700);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> window.isShowing(), "real ribbon window did not become visible");
	}

	private void verifyNativeChooserEscape(Robot robot, GuiCommand openCommand, AtomicBoolean chooserCallStarted,
			AtomicBoolean chooserCallReturned, AtomicBoolean chooserCancelled, AtomicReference<Throwable> chooserFailure,
			String route, AtomicReference<Instant> providerStartedAt, AtomicReference<Instant> providerReturnedAt,
			AtomicReference<String> ownerAtProviderEntry, AtomicReference<Window> ownerWindowAtProviderEntry) throws Exception {
		// Native Windows choosers are external top-level windows. Do not place the
		// owner above them in the test window's z-order while exercising this route.
		activateWindowForRobot(robot, false);
		chooserCallStarted.set(false);
		chooserCallReturned.set(false);
		chooserCancelled.set(false);
		chooserFailure.set(null);
		providerStartedAt.set(null);
		providerReturnedAt.set(null);
		ownerAtProviderEntry.set("not-entered");
		ownerWindowAtProviderEntry.set(null);
		BufferedImage beforeOpen = captureScreen(robot);
		String windowsBeforeOpen = snapshotNativeChooserWindows();
		captureNativeChooserScreen(beforeOpen, "issue-398-native-" + route.toLowerCase(Locale.ROOT).replace(' ', '-')
			+ "-before-open.png");
		PreparedNativeChooserProbe probe = null;
		Instant chooserInvokedAt = null;
		try {
			probe = PreparedNativeChooserProbe.start(route);
			probe.awaitPrepared();
			openCommand.run();
			chooserInvokedAt = probe.startReadinessDeadline();
			GuiAcceptanceSupport.await(chooserCallStarted::get,
				route + " did not enter the default Windows native chooser provider");
			requireNativeCancelControl(awaitNativeChooserSnapshot(probe, route), route);
			assertFalse(chooserCallReturned.get(), route + " chooser must remain modal until physical Escape");
			String artifactName = "issue-398-native-" + route.toLowerCase(Locale.ROOT).replace(' ', '-')
				+ "-before-escape.png";
			captureNativeChooserScreen(robot, artifactName);
			logNativeChooserForegroundAtKey(route, captureNativeWindowState(route + "-escape-key"));
			robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
			try {
				robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
			} finally {
				robot.waitForIdle();
			}
			GuiAcceptanceSupport.await(chooserCallReturned::get,
				route + " Escape did not return from the default Windows file chooser");
			assertTrue(chooserCancelled.get(), route + " Escape must cancel the default Windows file chooser");
		} catch (Exception | Error failure) {
			captureNativeChooserFailureDiagnostics(route, robot, beforeOpen, chooserCallStarted, chooserCallReturned,
				chooserCancelled, chooserFailure, windowsBeforeOpen, chooserInvokedAt == null ? Instant.now() : chooserInvokedAt,
				failure, providerStartedAt, providerReturnedAt, ownerAtProviderEntry, ownerWindowAtProviderEntry.get(), probe);
			throw failure;
		} finally {
			if (probe != null) probe.close();
			if (chooserCallStarted.get() && !chooserCallReturned.get()) {
				robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
				try {
					robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
				} finally {
					robot.waitForIdle();
				}
			}
		}
	}

	private void verifyNativeChooserCancelButton(Robot robot, GuiCommand openCommand,
			AtomicBoolean chooserCallStarted, AtomicBoolean chooserCallReturned,
			AtomicBoolean chooserCancelled, AtomicReference<Throwable> chooserFailure, String route,
			AtomicReference<Instant> providerStartedAt, AtomicReference<Instant> providerReturnedAt,
			AtomicReference<String> ownerAtProviderEntry, AtomicReference<Window> ownerWindowAtProviderEntry) throws Exception {
		activateWindowForRobot(robot, false);
		chooserCallStarted.set(false);
		chooserCallReturned.set(false);
		chooserCancelled.set(false);
		chooserFailure.set(null);
		providerStartedAt.set(null);
		providerReturnedAt.set(null);
		ownerAtProviderEntry.set("not-entered");
		ownerWindowAtProviderEntry.set(null);
		BufferedImage beforeOpen = captureScreen(robot);
		String windowsBeforeOpen = snapshotNativeChooserWindows();
		captureNativeChooserScreen(beforeOpen, "issue-398-native-" + route.toLowerCase(Locale.ROOT).replace(' ', '-')
			+ "-before-open.png");
		PreparedNativeChooserProbe probe = null;
		Instant chooserInvokedAt = null;
		try {
			probe = PreparedNativeChooserProbe.start(route + "-cancel");
			probe.awaitPrepared();
			openCommand.run();
			chooserInvokedAt = probe.startReadinessDeadline();
			GuiAcceptanceSupport.await(chooserCallStarted::get,
				route + " did not enter the default Windows native chooser provider for Cancel acceptance");
			NativeCancelControl initialCancel = requireNativeCancelControl(awaitNativeChooserSnapshot(probe, route), route);
			assertFalse(chooserCallReturned.get(), route + " native chooser returned before physical Cancel");
			clickNativePoint(robot, centerX(initialCancel.dialogBounds),
				initialCancel.dialogBounds.y + Math.max(12, Math.min(18, initialCancel.dialogBounds.height / 12)));
			robot.delay(150); // allow foreground activation and native window geometry to settle

			// Re-query the Win32 child control after activation; the overlay-derived
			// bounds may have been stale if activating the title bar moved the dialog.
			NativeCancelControl activeCancel = requireNativeCancelControl(
				captureNativeWindowState(route + "-cancel-activated"), route);
			assertEquals(initialCancel.dialogHandle, activeCancel.dialogHandle,
				route + " native chooser dialog identity must remain stable through activation");
			captureNativeChooserScreen(robot, "issue-398-native-ribbon-open-before-cancel.png");
			java.awt.Point cancelPoint = nativePointToRobot(activeCancel.cancelBounds,
				captureNativeWindowState(route + "-cancel-coordinate-map"));
			clickNativePoint(robot, cancelPoint.x, cancelPoint.y);
			GuiAcceptanceSupport.await(chooserCallReturned::get,
				route + " physical click on Win32 IDCANCEL did not return from the provider");
			assertTrue(chooserCancelled.get(), route + " native chooser Cancel must report cancellation");
			captureNativeChooserScreen(robot, "issue-398-native-ribbon-after-cancel.png");
		} catch (Exception | Error failure) {
			captureNativeChooserFailureDiagnostics(route + "-cancel", robot, beforeOpen, chooserCallStarted,
				chooserCallReturned, chooserCancelled, chooserFailure, windowsBeforeOpen,
				chooserInvokedAt == null ? Instant.now() : chooserInvokedAt, failure, providerStartedAt,
				providerReturnedAt, ownerAtProviderEntry, ownerWindowAtProviderEntry.get(), probe);
			throw failure;
		} finally {
			if (probe != null) probe.close();
			if (chooserCallStarted.get() && !chooserCallReturned.get()) {
				robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
				try {
					robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
				} finally {
					robot.waitForIdle();
				}
			}
		}
	}

	private static void clickNativePoint(Robot robot, int x, int y) {
		robot.mouseMove(x, y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			robot.waitForIdle();
		} finally {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		robot.waitForIdle();
	}

	private static int centerX(Rectangle bounds) {
		return bounds.x + bounds.width / 2;
	}

	private static int centerY(Rectangle bounds) {
		return bounds.y + bounds.height / 2;
	}

	static NativeCancelControl parseNativeCancelControl(String snapshot, String route, long targetPid) {
		return parseNativeCancelControl(snapshot, route, targetPid, null);
	}

	static NativeCancelControl parseNativeCancelControl(String snapshot, String route, long targetPid, Long expectedOwner) {
		List<String> ownedVisibleDialogs = new ArrayList<>();
		List<NativeCancelControl> matching = new ArrayList<>();
		String foregroundLine = null;
		boolean ready = false;
		for (String line : snapshot.split("\\R")) {
			if (line.startsWith("foreground ")) foregroundLine = line;
			if (line.equals("nativeChooserReady=True")) ready = true;
			if (line.startsWith("ownedDialog ")) {
				Map<String, String> dialog = parseFields(line);
				if (Long.toString(targetPid).equals(dialog.get("pid"))
						&& "#32770".equals(dialog.get("class"))
						&& Boolean.parseBoolean(dialog.get("visible")) && Boolean.parseBoolean(dialog.get("enabled"))
						&& Long.toString(targetPid).equals(dialog.get("ownerPid"))
						&& parseBounds(dialog.get("bounds")) != null) ownedVisibleDialogs.add(line);
				continue;
			}
			if (!line.startsWith("cancelControl ")) continue;
			Map<String, String> fields = parseFields(line);
			if (!Long.toString(targetPid).equals(fields.get("pid"))) continue;
			if (!"#32770".equals(fields.get("dialogClass")) || !Boolean.parseBoolean(fields.get("dialogOwnedByTarget"))
					|| !"2".equals(fields.get("controlId")) || !"Button".equals(fields.get("class"))
					|| !Boolean.parseBoolean(fields.get("dialogVisible")) || !Boolean.parseBoolean(fields.get("dialogEnabled"))
					|| !Boolean.parseBoolean(fields.get("visible")) || !Boolean.parseBoolean(fields.get("enabled"))) continue;
			Rectangle controlBounds = parseBounds(fields.get("bounds"));
			Rectangle dialogBounds = parseBounds(fields.get("dialogBounds"));
			if (controlBounds == null || dialogBounds == null || !dialogBounds.contains(controlBounds)) continue;
			matching.add(new NativeCancelControl(fields.get("dialog"), dialogBounds, controlBounds));
		}
		assertEquals(1, ownedVisibleDialogs.size(),
			route + " must expose exactly one visible, enabled, directly owned #32770 file dialog; snapshot=" + snapshot);
		assertEquals(1, matching.size(),
			route + " must expose exactly one visible, enabled direct IDCANCEL (2) Button in the owned #32770 dialog; snapshot="
				+ snapshot);
		NativeCancelControl control = matching.get(0);
		if (expectedOwner != null) {
			// Several document windows may share a PID. Check GW_OWNER on the exact foreground chooser.
			Map<String, String> dialog = parseFields(ownedVisibleDialogs.get(0));
			assertEquals(control.dialogHandle, dialog.get("hwnd"), route + " IDCANCEL must belong to the observed dialog");
			String hwnd = "0x" + Long.toHexString(expectedOwner);
			assertTrue(expectedOwner != 0 && hwnd.equalsIgnoreCase(dialog.get("owner")),
				route + " expected document owner " + hwnd + "; " + ownedVisibleDialogs.get(0));
		}
		Map<String, String> foreground = parseFields(foregroundLine);
		String foregroundPid = foreground.get("pid");
		String foregroundHandle = foreground.get("hwnd");
		boolean foregroundInDialog = control.dialogHandle.equalsIgnoreCase(foregroundHandle)
			|| snapshot.lines().anyMatch(line -> line.startsWith("nativeChild ")
				&& control.dialogHandle.equalsIgnoreCase(parseFields(line).get("dialog"))
				&& Long.toString(targetPid).equals(parseFields(line).get("pid"))
				&& Boolean.parseBoolean(parseFields(line).get("visible"))
				&& Boolean.parseBoolean(parseFields(line).get("enabled"))
				&& foregroundHandle != null
				&& foregroundHandle.equalsIgnoreCase(parseFields(line).get("hwnd")));
		assertTrue(ready && Long.toString(targetPid).equals(foregroundPid) && foregroundInDialog,
			route + " native chooser must be the foreground dialog (or own foreground child); snapshot=" + snapshot);
		return control;
	}

	static Map<String, String> parseFields(String line) {
		Map<String, String> fields = new HashMap<>();
		if (line == null) return fields;
		for (String field : line.split(" ")) {
			int equals = field.indexOf('=');
			if (equals > 0) fields.put(field.substring(0, equals), field.substring(equals + 1));
		}
		return fields;
	}

	private static java.awt.Point nativePointToRobot(Rectangle nativeControlBounds, String nativeSnapshot) {
		String displayLine = nativeSnapshot.lines().filter(line -> line.startsWith("display primaryBounds=") )
			.findFirst().orElseThrow(() -> new AssertionError("Native desktop snapshot omitted primary display bounds"));
		Rectangle nativeScreen = parseBounds(displayLine.substring("display primaryBounds=".length()));
		if (nativeScreen == null) throw new AssertionError("Invalid Win32 primary display bounds: " + displayLine);
		GraphicsConfiguration graphics = GraphicsEnvironment.getLocalGraphicsEnvironment()
			.getDefaultScreenDevice().getDefaultConfiguration();
		Rectangle logicalScreen = graphics.getBounds();
		if (logicalScreen.width <= 0 || logicalScreen.height <= 0 || !nativeScreen.contains(nativeControlBounds))
			throw new AssertionError("Invalid display geometry: AWT logical bounds=" + logicalScreen
				+ "; Win32 primary bounds=" + nativeScreen + "; native control=" + nativeControlBounds);
		double scaleX = (double) nativeScreen.width / logicalScreen.width;
		double scaleY = (double) nativeScreen.height / logicalScreen.height;
		if (!Double.isFinite(scaleX) || !Double.isFinite(scaleY) || scaleX <= 0
				|| Math.abs(scaleX - scaleY) > Math.max(scaleX, scaleY) * 0.01)
			throw new AssertionError("Cannot map Win32 chooser coordinates to AWT Robot coordinates: native="
				+ nativeScreen + ", logical=" + logicalScreen + ", scales=" + scaleX + "," + scaleY);
		int nativeX = nativeControlBounds.x + nativeControlBounds.width / 2;
		int nativeY = nativeControlBounds.y + nativeControlBounds.height / 2;
		int robotX = logicalScreen.x + (int) Math.round((nativeX - nativeScreen.x) / scaleX);
		int robotY = logicalScreen.y + (int) Math.round((nativeY - nativeScreen.y) / scaleY);
		if (!logicalScreen.contains(robotX, robotY))
			throw new AssertionError("Mapped IDCANCEL point is outside AWT screen: point=" + robotX + "," + robotY
				+ ", logical=" + logicalScreen + ", native=" + nativeScreen);
		System.err.println("Native IDCANCEL coordinate map: nativeScreen=" + nativeScreen + " logicalScreen="
			+ logicalScreen + " scale=" + scaleX + "," + scaleY + " nativePoint=" + nativeX + "," + nativeY
			+ " robotPoint=" + robotX + "," + robotY);
		return new java.awt.Point(robotX, robotY);
	}

	private static void logNativeChooserForegroundAtKey(String route, String snapshot) {
		String foregroundLine = snapshot.lines().filter(line -> line.startsWith("foreground ")).findFirst().orElse("foreground unavailable");
		Map<String, String> foreground = parseFields(foregroundLine);
		boolean chooserForeground = snapshot.lines().anyMatch(line -> line.equals("nativeChooserReady=True"));
		System.err.println("Native chooser key-send focus: route=" + route + " chooserForeground=" + chooserForeground
			+ " foregroundHwnd=" + foreground.get("hwnd") + " foregroundPid=" + foreground.get("pid")
			+ " foregroundTitle=" + foreground.get("title") + "; snapshot follows\n" + snapshot);
	}

	static NativeCancelControl requireNativeCancelControl(String snapshot, String route) {
		return parseNativeCancelControl(snapshot, route, ProcessHandle.current().pid());
	}

	static String awaitNativeChooserSnapshot(PreparedNativeChooserProbe probe, String route) throws IOException {
		try {
			NativeChooserProbeCompletion.Result result = probe.awaitReadiness();
			if (result.status() == NativeChooserProbeCompletion.Status.COMPLETE) return result.output();
			if (result.status() == NativeChooserProbeCompletion.Status.PROCESS_FAILED)
				throw new IOException("Native chooser probe exited " + result.exitCode() + "; output=" + result.output());
			if (result.status() == NativeChooserProbeCompletion.Status.READY_BUT_INCOMPLETE)
				throw new IOException(route + " chooser was ready within the " + NATIVE_CHOOSER_READINESS_BUDGET.toSeconds()
					+ "-second native-dialog readiness budget but the probe snapshot did not finish its bounded 2-second serialization drain; output="
					+ result.output());
			throw new IOException(route + " native chooser readiness was not observed within the "
				+ NATIVE_CHOOSER_READINESS_BUDGET.toSeconds() + "-second native-dialog readiness budget; output="
				+ result.output());
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new IOException("Native chooser probe interrupted", interrupted);
		}
	}

	private static String readNativeChooserProbeOutput(Path output) {
		try {
			return Files.exists(output) ? Files.readString(output) : "(no output)";
		} catch (IOException failure) {
			return "(unable to read probe output: " + failure + ")";
		}
	}

	private static Rectangle parseBounds(String value) {
		if (value == null || "unavailable".equals(value)) return null;
		String[] coordinates = value.split(",");
		if (coordinates.length != 4) return null;
		try {
			int x = Integer.parseInt(coordinates[0]);
			int y = Integer.parseInt(coordinates[1]);
			int width = Integer.parseInt(coordinates[2]);
			int height = Integer.parseInt(coordinates[3]);
			if (width <= 0 || height <= 0) return null;
			return new Rectangle(x, y, width, height);
		} catch (NumberFormatException invalidBounds) {
			return null;
		}
	}

	static final class PreparedNativeChooserProbe implements AutoCloseable {
		private final Process process;
		private final Path output;
		private final Path trigger;
		private final Path lifecycleLog;
		private long deadlineNanos;
		private Instant deadlineUtc;
		private boolean triggered;
		private boolean retained;

		private PreparedNativeChooserProbe(Process process, Path output, Path trigger, Path lifecycleLog) {
			this.process = process;
			this.output = output;
			this.trigger = trigger;
			this.lifecycleLog = lifecycleLog;
		}

		static PreparedNativeChooserProbe start(String route) throws IOException {
			Path directory = guiArtifactDirectory();
			Files.createDirectories(directory);
			String name = "issue-398-native-" + route.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "-");
			Path output = directory.resolve(name + "-ready-windows.txt");
			Path trigger = directory.resolve(name + "-trigger.txt");
			Path lifecycleLog = directory.resolve(name + "-window-events.txt");
			Files.deleteIfExists(output);
			Files.deleteIfExists(trigger);
			Files.deleteIfExists(lifecycleLog);
			Path script = Path.of(System.getProperty("microproject.project.dir", ".")).toAbsolutePath()
				.resolve(".github").resolve("scripts").resolve("capture-gui-desktop-state.ps1");
			Process process = new ProcessBuilder("powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive",
				"-WindowStyle", "Hidden", "-ExecutionPolicy", "Bypass", "-File", script.toString(), "-TargetPid",
				Long.toString(ProcessHandle.current().pid()), "-PrepareNativeChooser", "-ProbeTriggerFile", trigger.toString(),
				"-LifecycleLogFile", lifecycleLog.toString()).redirectErrorStream(true).redirectOutput(output.toFile()).start();
			return new PreparedNativeChooserProbe(process, output, trigger, lifecycleLog);
		}

		void awaitPrepared() throws IOException {
			try {
				NativeChooserProbeCompletion.awaitPrepared(process, () -> readNativeChooserProbeOutput(output),
					java.time.Duration.ofSeconds(15));
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				throw new IOException("Interrupted while preparing native chooser observer", interrupted);
			}
		}

		Instant startReadinessDeadline() throws IOException {
			if (triggered) throw new IllegalStateException("Native chooser probe already triggered");
			long deadlineEpochMillis = System.currentTimeMillis() + NATIVE_CHOOSER_READINESS_BUDGET.toMillis();
			deadlineNanos = System.nanoTime() + NATIVE_CHOOSER_READINESS_BUDGET.toNanos();
			deadlineUtc = Instant.ofEpochMilli(deadlineEpochMillis);
			String request = "callId=" + Long.toUnsignedString(System.nanoTime()) + "\ndeadlineUtcTicks="
				+ (621355968000000000L + deadlineEpochMillis * 10_000L) + "\n";
			Path temporary = trigger.resolveSibling(trigger.getFileName() + ".tmp");
			Files.writeString(temporary, request, java.nio.charset.StandardCharsets.UTF_8);
			try {
				Files.move(temporary, trigger, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
			} catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
				Files.move(temporary, trigger);
			}
			triggered = true;
			return Instant.now();
		}

		NativeChooserProbeCompletion.Result awaitReadiness() throws IOException, InterruptedException {
			if (!triggered) throw new IllegalStateException("Native chooser probe has not been triggered");
			return NativeChooserProbeCompletion.await(process, () -> readNativeChooserProbeOutput(output), deadlineNanos,
				deadlineUtc, java.time.Duration.ofSeconds(2), java.time.Duration.ofMillis(250));
		}

		String stopAndRead() throws IOException {
			String events = Files.exists(lifecycleLog) ? Files.readString(lifecycleLog) : "(no event log)";
			if (events.length() > 32 * 1024) events = events.substring(0, 32 * 1024) + "\n[truncated at 32 KiB]";
			retained = true;
			return "path=" + lifecycleLog + " processExit=" + (process.isAlive() ? "running" : process.exitValue())
				+ "\n" + events + "\nobserverOutput=" + readNativeChooserProbeOutput(output);
		}

		@Override
		public void close() {
			try {
				if (process.isAlive()) {
					process.destroyForcibly();
					process.waitFor(1, java.util.concurrent.TimeUnit.SECONDS);
				}
				if (!retained) {
					Files.deleteIfExists(lifecycleLog);
					Files.deleteIfExists(output);
				}
				Files.deleteIfExists(trigger);
			} catch (Exception ignored) {
				process.destroyForcibly();
			}
		}
	}

	static final class NativeCancelControl {
		final String dialogHandle;
		final Rectangle dialogBounds;
		final Rectangle cancelBounds;

		private NativeCancelControl(String dialogHandle, Rectangle dialogBounds, Rectangle cancelBounds) {
			this.dialogHandle = dialogHandle;
			this.dialogBounds = dialogBounds;
			this.cancelBounds = cancelBounds;
		}
	}

	private static Path guiArtifactDirectory() {
		return Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts"));
	}

	static void captureNativeChooserFailureDiagnostics(String route, Robot robot, BufferedImage beforeOpen,
			AtomicBoolean chooserCallStarted, AtomicBoolean chooserCallReturned, AtomicBoolean chooserCancelled,
			AtomicReference<Throwable> chooserFailure, String windowsBeforeOpen, Instant chooserInvokedAt,
			Throwable originalFailure, AtomicReference<Instant> providerStartedAt,
			AtomicReference<Instant> providerReturnedAt, AtomicReference<String> ownerAtProviderEntry, Window owner,
			PreparedNativeChooserProbe probe) {
		Instant capturedAt = Instant.now();
		String diagnostic = "Native chooser failure snapshot route=" + route + " capturedUtc=" + capturedAt
			+ " chooserInvokedUtc=" + chooserInvokedAt
			+ " elapsedMs=" + Duration.between(chooserInvokedAt, capturedAt).toMillis()
			+ " providerStartedUtc=" + providerStartedAt.get()
			+ " providerReturnedUtc=" + providerReturnedAt.get()
			+ " ownerAtProviderEntry=" + ownerAtProviderEntry.get()
			+ " ownerHwndSource=targetPidWin32SnapshotMatchByTitle"
			+ " ownerAfterFailure=" + describeChooserOwner(owner)
			+ " state=" + describeNativeChooserState(chooserCallStarted, chooserCallReturned, chooserCancelled,
				chooserFailure, windowsBeforeOpen);
		System.err.println(diagnostic);
		originalFailure.addSuppressed(new AssertionError(diagnostic));
		try {
			String events = probe == null ? "windowEventStatus=unavailable reason=probe-not-started" : probe.stopAndRead();
			originalFailure.addSuppressed(new AssertionError("Native chooser HWND lifecycle timeline:\n" + events));
		} catch (Exception captureFailure) {
			originalFailure.addSuppressed(captureFailure);
		}
		try {
			String dump = captureNativeChooserThreadDump(route, chooserInvokedAt);
			originalFailure.addSuppressed(new AssertionError("Full JVM thread dump saved and printed: " + dump));
		} catch (Exception captureFailure) {
			originalFailure.addSuppressed(captureFailure);
		}
		try {
			String routeName = route.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "-");
			captureNativeChooserScreen(captureScreen(robot), "issue-398-native-" + routeName + "-failure.png");
		} catch (Exception captureFailure) {
			originalFailure.addSuppressed(captureFailure);
		}
		try {
			String nativeWindows = captureNativeWindowState(route + "-failure");
			originalFailure.addSuppressed(new AssertionError("Native Win32 desktop snapshot:\n" + nativeWindows));
		} catch (Exception captureFailure) {
			originalFailure.addSuppressed(captureFailure);
		}
		try {
			String nativeStack = captureNativeChooserOsThreadStack(chooserCallStarted.get(), chooserCallReturned.get());
			originalFailure.addSuppressed(new AssertionError("Native chooser OS-thread stack:\n" + nativeStack));
		} catch (Exception captureFailure) {
			originalFailure.addSuppressed(captureFailure);
		}
	}

	private static String captureNativeChooserOsThreadStack(boolean chooserStarted, boolean chooserReturned) throws IOException {
		Path output = guiArtifactDirectory().resolve("issue-398-native-os-thread-stack.txt");
		Files.createDirectories(output.getParent());
		if (!chooserStarted || chooserReturned) {
			String skipped = "nativeStackStatus=skipped chooserStarted=" + chooserStarted + " chooserReturned=" + chooserReturned;
			Files.writeString(output, skipped + System.lineSeparator());
			return skipped;
		}
		String cdb = "C:\\Program Files (x86)\\Windows Kits\\10\\Debuggers\\x64\\cdb.exe";
		if (!Files.isRegularFile(Path.of(cdb))) {
			String unavailable = "nativeStackStatus=unavailable reason=cdb-not-installed expected=" + cdb;
			Files.writeString(output, unavailable + System.lineSeparator());
			return unavailable;
		}
		long pid = ProcessHandle.current().pid();
		Path jcmd = Path.of(System.getProperty("java.home"), "bin", "jcmd.exe");
		if (!Files.isRegularFile(jcmd)) {
			String unavailable = "nativeStackStatus=unavailable reason=jcmd-not-found path=" + jcmd;
			Files.writeString(output, unavailable + System.lineSeparator());
			return unavailable;
		}
		Path jcmdOutput = guiArtifactDirectory().resolve("issue-398-native-jcmd-threads.txt");
		Process dumpProcess = new ProcessBuilder(jcmd.toString(), Long.toString(pid), "Thread.print", "-l")
			.redirectErrorStream(true).redirectOutput(jcmdOutput.toFile()).start();
		String javaDump;
		try {
			if (!dumpProcess.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) {
				dumpProcess.destroyForcibly();
				Files.deleteIfExists(jcmdOutput);
				String unavailable = "nativeStackStatus=unavailable reason=jcmd-timeout";
				Files.writeString(output, unavailable + System.lineSeparator());
				return unavailable;
			}
			javaDump = Files.readString(jcmdOutput, java.nio.charset.StandardCharsets.UTF_8);
			Files.deleteIfExists(jcmdOutput);
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			Files.deleteIfExists(jcmdOutput);
			throw new IOException("Interrupted while locating the native chooser thread", interrupted);
		}
		java.util.regex.Matcher match = java.util.regex.Pattern
			.compile("(?m)^\\\"FlatLaf SystemFileChooser\\\"[^\\r\\n]*?\\[(\\d+)\\]").matcher(javaDump);
		if (!match.find()) {
			String unavailable = "nativeStackStatus=unavailable reason=chooser-os-tid-not-reported-by-jcmd";
			Files.writeString(output, unavailable + System.lineSeparator());
			return unavailable;
		}
		long tid = Long.parseLong(match.group(1));
		String command = "~~[0x" + Long.toHexString(tid) + "]s; k 20; qd";
		Process debugger = new ProcessBuilder(cdb, "-p", Long.toString(pid), "-c", command)
			.redirectErrorStream(true).redirectOutput(output.toFile()).start();
		try {
			if (!debugger.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)) {
				debugger.destroyForcibly();
				debugger.waitFor(1, java.util.concurrent.TimeUnit.SECONDS);
				Files.writeString(output, "nativeStackStatus=unavailable reason=cdb-timeout pid=" + pid + " tid=" + tid
					+ System.lineSeparator(), java.nio.charset.StandardCharsets.UTF_8);
			} else if (debugger.exitValue() != 0) {
				Files.writeString(output, "nativeStackStatus=unavailable reason=cdb-exit-" + debugger.exitValue()
					+ " pid=" + pid + " tid=" + tid + System.lineSeparator(), java.nio.charset.StandardCharsets.UTF_8,
					java.nio.file.StandardOpenOption.APPEND);
			}
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			debugger.destroyForcibly();
			throw new IOException("Interrupted while capturing native chooser thread", interrupted);
		}
		String stack = Files.readString(output, java.nio.charset.StandardCharsets.UTF_8);
		if (stack.length() > 64 * 1024) stack = stack.substring(0, 64 * 1024) + "\n[truncated at 64 KiB]";
		Files.writeString(output, stack, java.nio.charset.StandardCharsets.UTF_8);
		return "path=" + output + " pid=" + pid + " tid=" + tid + " bytes=" + stack.length() + "\n" + stack;
	}

	private static Window resolveChooserOwner(Object parent) {
		Component component = parent instanceof Component ? (Component) parent : null;
		return parent instanceof Window ? (Window) parent
			: component == null ? null : SwingUtilities.getWindowAncestor(component);
	}

	private static String describeChooserOwner(Object parent) {
		Window owner = resolveChooserOwner(parent);
		if (owner == null)
			return "parent=" + (parent == null ? "null" : parent.getClass().getName()) + ",window=none";
		return "parent=" + (parent == null ? "null" : parent.getClass().getName())
			+ ",window=" + owner.getClass().getName()
			+ "@" + Integer.toHexString(System.identityHashCode(owner))
			+ ",title=" + (owner instanceof Frame frame ? frame.getTitle() : "")
			+ ",displayable=" + owner.isDisplayable() + ",showing=" + owner.isShowing()
			+ ",active=" + owner.isActive() + ",focused=" + owner.isFocused()
			+ ",bounds=" + owner.getBounds()
			+ ",providerThread=" + Thread.currentThread().getName() + "#" + Thread.currentThread().getId();
	}

	private static String captureNativeChooserThreadDump(String route, Instant chooserInvokedAt) throws IOException {
		String routeName = route.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "-");
		Path output = guiArtifactDirectory().resolve("issue-398-native-" + routeName + "-threads.txt");
		Files.createDirectories(output.getParent());
		ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
		ThreadInfo[] threads = threadBean.dumpAllThreads(true, true);
		Instant capturedAt = Instant.now();
		StringBuilder dump = new StringBuilder("Native chooser failure thread dump; route=")
			.append(route).append("; chooserInvokedUtc=").append(chooserInvokedAt)
			.append("; capturedUtc=").append(capturedAt)
			.append("; elapsedMs=").append(Duration.between(chooserInvokedAt, capturedAt).toMillis())
			.append("; threadCount=").append(threads.length).append(System.lineSeparator());
		for (ThreadInfo thread : threads) {
			dump.append('"').append(thread.getThreadName()).append("\" id=").append(thread.getThreadId())
				.append(" state=").append(thread.getThreadState()).append(" lock=").append(thread.getLockInfo())
				.append(" lockOwner=").append(thread.getLockOwnerName()).append('/')
				.append(thread.getLockOwnerId()).append(System.lineSeparator());
			for (StackTraceElement frame : thread.getStackTrace())
				dump.append("\tat ").append(frame).append(System.lineSeparator());
			dump.append("lockedMonitors=").append(java.util.Arrays.toString(thread.getLockedMonitors()))
				.append(System.lineSeparator()).append("lockedSynchronizers=")
				.append(java.util.Arrays.toString(thread.getLockedSynchronizers())).append(System.lineSeparator());
		}
		Files.writeString(output, dump.toString());
		System.err.println("=== Native chooser thread dump: " + output + " ===");
		System.err.print(dump);
		return output + " (" + threads.length + " threads)";
	}

	static String captureNativeWindowState(String route) throws IOException {
		String routeName = route.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "-");
		Path projectDirectory = Path.of(System.getProperty("microproject.project.dir", ".")).toAbsolutePath();
		Path script = projectDirectory.resolve(".github").resolve("scripts").resolve("capture-gui-desktop-state.ps1");
		Path output = guiArtifactDirectory().resolve("issue-398-native-" + routeName + "-windows.txt");
		Files.createDirectories(output.getParent());
		Process process = new ProcessBuilder("powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive", "-WindowStyle",
			"Hidden", "-ExecutionPolicy", "Bypass", "-File", script.toString(), "-TargetPid",
			Long.toString(ProcessHandle.current().pid()))
			.redirectErrorStream(true).redirectOutput(output.toFile()).start();
		try {
			if (!process.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)) {
				process.destroyForcibly();
				process.waitFor(1, java.util.concurrent.TimeUnit.SECONDS);
				String partial = Files.exists(output) ? Files.readString(output) : "(no output)";
				System.err.println("Native desktop HWND capture timed out after 8s; output=" + output + "\n" + partial);
				throw new IOException("Native desktop HWND capture timed out after 8s; output=" + output);
			}
			String captured = Files.readString(output);
			System.err.println("=== Native desktop HWND capture: " + output + " (exit=" + process.exitValue() + ") ===");
			System.err.print(captured);
			if (process.exitValue() != 0)
				throw new IOException("Native desktop HWND capture exited " + process.exitValue() + "; output=" + output);
			return captured;
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			process.destroyForcibly();
			System.err.println("Native desktop HWND capture interrupted; output=" + output);
			throw new IOException("Native desktop HWND capture interrupted; output=" + output, interrupted);
		}
	}

	private static void captureNativeChooserScreen(Robot robot, String artifactName) throws IOException {
		captureNativeChooserScreen(captureScreen(robot), artifactName);
	}

	private static void captureNativeChooserScreen(BufferedImage image, String artifactName) throws IOException {
		Path output = Path.of("build", "reports", "guiTest-artifacts", artifactName);
		Files.createDirectories(output.getParent());
		ImageIO.write(image, "png", output.toFile());
	}

	private static BufferedImage captureScreen(Robot robot) {
		Rectangle bounds = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
		return robot.createScreenCapture(bounds);
	}

	private static String describeDialogOverlay(BufferedImage before, BufferedImage after) {
		if (before.getWidth() != after.getWidth() || before.getHeight() != after.getHeight())
			return "overlay screenshot dimensions changed from " + before.getWidth() + "x" + before.getHeight()
				+ " to " + after.getWidth() + "x" + after.getHeight();
		int changedSamples = 0;
		int minX = before.getWidth();
		int minY = before.getHeight();
		int maxX = -1;
		int maxY = -1;
		for (int y = 20; y < before.getHeight(); y += 4) {
			for (int x = 20; x < before.getWidth(); x += 4) {
				if (!hasPixelDifferenceInSampleBlock(before, after, x, y, 4)) continue;
				changedSamples++;
				minX = Math.min(minX, x);
				minY = Math.min(minY, y);
				maxX = Math.max(maxX, x);
				maxY = Math.max(maxY, y);
			}
		}
		return "overlay samples=" + changedSamples + ", bounds="
			+ (maxX < 0 ? "none" : minX + "," + minY + " " + (maxX - minX + 1) + "x" + (maxY - minY + 1))
			+ ", minimum=80 samples and " + (before.getWidth() * 0.30) + "x" + (before.getHeight() * 0.20)
			+ " span on " + before.getWidth() + "x" + before.getHeight() + " desktop";
	}

	private static Rectangle visibleDialogOverlayBounds(BufferedImage before, BufferedImage after) {
		if (before.getWidth() != after.getWidth() || before.getHeight() != after.getHeight())
			return new Rectangle();
		int changedSamples = 0;
		int minX = before.getWidth();
		int minY = before.getHeight();
		int maxX = -1;
		int maxY = -1;
		for (int y = 20; y < before.getHeight(); y += 4) {
			for (int x = 20; x < before.getWidth(); x += 4) {
				if (!hasPixelDifferenceInSampleBlock(before, after, x, y, 4))
					continue;
				changedSamples++;
				minX = Math.min(minX, x);
				minY = Math.min(minY, y);
				maxX = Math.max(maxX, x);
				maxY = Math.max(maxY, y);
			}
		}
		if (changedSamples < 80 || maxX - minX < before.getWidth() * 0.30
				|| maxY - minY < before.getHeight() * 0.20)
			return new Rectangle();
		return new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1);
	}

	static String snapshotNativeChooserWindows() throws Exception {
		String[] snapshot = new String[1];
		SwingUtilities.invokeAndWait(() -> snapshot[0] = describeNativeChooserWindows());
		return snapshot[0];
	}

	private static String describeNativeChooserState(AtomicBoolean started, AtomicBoolean returned,
			AtomicBoolean cancelled, AtomicReference<Throwable> failure, String windowsBeforeOpen) {
		String error = failure.get() == null ? "none"
			: failure.get().getClass().getName() + ": " + failure.get().getMessage();
		return "native provider started=" + started.get() + ", returned=" + returned.get()
			+ ", cancelled=" + cancelled.get() + ", error=" + error + "; windows before open="
			+ windowsBeforeOpen + "; windows after failure=" + describeNativeChooserWindows();
	}

	private static String describeNativeChooserWindows() {
		StringBuilder state = new StringBuilder("AWT windows=[");
		boolean first = true;
		// The post-failure snapshot reads AWT window getters directly on the test
		// thread: the native modal chooser may have entered a secondary loop, so
		// invokeAndWait here could block the diagnosis.
		for (Window candidate : Window.getWindows()) {
			if (!candidate.isShowing() && !candidate.isActive() && !candidate.isFocused()) continue;
			if (!first) state.append("; ");
			first = false;
			state.append(candidate.getClass().getSimpleName())
				.append("{showing=").append(candidate.isShowing())
				.append(",active=").append(candidate.isActive())
				.append(",focused=").append(candidate.isFocused())
				.append(",modal=").append(candidate instanceof java.awt.Dialog dialog && dialog.isModal())
				.append(",bounds=").append(candidate.getBounds()).append('}');
		}
		Window activeWindow = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		Window focusedWindow = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow();
		Component focusOwner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		state.append("], activeWindow=").append(activeWindow == null ? "none" : activeWindow.getClass().getName())
			.append(", focusedWindow=").append(focusedWindow == null ? "none" : focusedWindow.getClass().getName())
			.append(", focusOwner=").append(focusOwner == null ? "none" : focusOwner.getClass().getName());
		return state.toString();
	}

			private static boolean hasPixelDifferenceInSampleBlock(BufferedImage before, BufferedImage after,
			int x, int y, int blockSize) {
		for (int sampleY = y; sampleY < Math.min(y + blockSize, before.getHeight()); sampleY++) {
			for (int sampleX = x; sampleX < Math.min(x + blockSize, before.getWidth()); sampleX++) {
				if (before.getRGB(sampleX, sampleY) != after.getRGB(sampleX, sampleY))
					return true;
			}
		}
		return false;
	}

	@Test
	void robotRejectsCyclicTaskTablePasteAndUndoesValidReversal() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Robot requires a desktop session");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		createStartedWindow("microProject - dependency paste acceptance");
		SwingUtilities.invokeAndWait(() -> Alert.setPresenter(new SwingAlertPresenter()));
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("dependency-paste-gui", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.setLocal(true);
		project.setName("Dependency paste GUI");
		var a = project.createScriptedTask();
		a.setName("A");
		var b = project.createScriptedTask();
		b.setName("B");
		project.recalculate();
		SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(project));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getProject() == project
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"Task Entry sheet did not become visible");
		var sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		var robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindowForRobot(robot);
		java.util.function.Supplier<List<?>> state = () -> List.of(a.getName(), b.getName(),
			a.getStart(), a.getEnd(), b.getStart(), b.getEnd(), List.copyOf(a.getPredecessorList()),
			List.copyOf(b.getPredecessorList()), List.copyOf(a.getSuccessorList()), List.copyOf(b.getSuccessorList()));
		var before = new AtomicReference<List<?>>();
		var revision = new java.util.concurrent.atomic.AtomicLong();
		var dirty = new AtomicBoolean();
		var clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
		var previous = clipboard.getContents(null);
		try {
			Runnable select = () -> {
				int first = sheet.taskNodeToViewRow(project.getTaskModel().search(a));
				int second = sheet.taskNodeToViewRow(project.getTaskModel().search(b));
				assertEquals(first + 1, second);
				assertTrue(first >= 0);
				var model = (com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel();
				int name = -1, predecessors = -1;
				for (int col = 0; col < sheet.getColumnCount(); col++) {
					String id = model.getFieldInViewColumn(col).getId();
					if ("Field.name".equals(id)) name = col;
					if ("Field.predecessors".equals(id)) predecessors = col;
				}
				assertTrue(name >= 0 && predecessors >= 0);
				sheet.setRowSelectionInterval(first, second);
				sheet.setColumnSelectionInterval(name, name);
				sheet.addColumnSelectionInterval(predecessors, predecessors);
				sheet.requestFocusInWindow();
				before.set(state.get());
				revision.set(project.getMutationState().revision());
				dirty.set(project.isDirty());
			};
			SwingUtilities.invokeAndWait(() -> { undo.clear(); select.run(); });
			GuiAcceptanceSupport.await(sheet::isFocusOwner, "task sheet did not receive physical keyboard focus");
			clipboard.setContents(new java.awt.datatransfer.StringSelection(
				"First\t" + b.getId() + "\nSecond\t" + a.getId()), null);
			assertEquals(null, visibleOptionDialog(), "No dialog should own focus before Ctrl+V");
			pressDependencyPasteShortcut(robot, java.awt.event.KeyEvent.VK_V, false);
			GuiAcceptanceSupport.await(() -> visibleOptionDialog() != null,
				"Cyclic clipboard input did not reach the real paste rejection alert");
			Window rejection = visibleOptionDialog();
			var dismiss = new AtomicReference<AbstractButton>();
			SwingUtilities.invokeAndWait(() -> {
				var pane = flatten(rejection).stream().filter(javax.swing.JOptionPane.class::isInstance)
					.map(javax.swing.JOptionPane.class::cast).findFirst().orElseThrow();
				assertEquals(Messages.getString("Message.invalidInput"), pane.getMessage());
				dismiss.set(((JDialog) rejection).getRootPane().getDefaultButton());
				assertNotNull(dismiss.get(), "Cyclic paste error has no default dismissal button");
			});
			click(robot, dismiss.get());
			GuiAcceptanceSupport.await(() -> !rejection.isShowing(), "Cyclic paste error did not close");
			activateWindowForRobot(robot);
			SwingUtilities.invokeAndWait(() -> {
				assertEquals(before.get(), state.get());
				assertEquals(revision.get(), project.getMutationState().revision());
				assertEquals(dirty.get(), project.isDirty());
				assertFalse(undo.canUndo());
				assertFalse(undo.canRedo());
				try { b.setPredecessors(Long.toString(a.getId())); }
				catch (com.microproject.field.FieldParseException failure) { throw new AssertionError(failure); }
				project.recalculate();
				undo.clear();
				select.run();
			});
			GuiAcceptanceSupport.await(sheet::isFocusOwner, "task sheet did not regain focus for valid reversal");
			clipboard.setContents(new java.awt.datatransfer.StringSelection(
				"First\t" + b.getId() + "\nSecond\t"), null);
			pressDependencyPasteShortcut(robot, java.awt.event.KeyEvent.VK_V, false);
			var reversed = new AtomicReference<List<?>>();
			SwingUtilities.invokeAndWait(() -> {
				assertEquals("First", a.getName(), () -> "Valid reversal result: " + manager.getLastRibbonCommandResult()
					+ ", focus=" + KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
					+ ", rows=" + java.util.Arrays.toString(sheet.getSelectedRows())
					+ ", columns=" + java.util.Arrays.toString(sheet.getSelectedColumns()));
				assertEquals("Second", b.getName());
				assertNotNull(a.getPredecessorList().findLeft(b));
				assertTrue(b.getPredecessorList().isEmpty());
				assertTrue(a.getStart() >= b.getEnd());
				assertEquals(revision.get() + 1, project.getMutationState().revision());
				assertTrue(undo.canUndo());
				reversed.set(state.get());
			});
			pressDependencyPasteShortcut(robot, java.awt.event.KeyEvent.VK_Z, false);
			SwingUtilities.invokeAndWait(() -> {
				assertEquals(before.get(), state.get());
				assertFalse(undo.canUndo());
				assertTrue(undo.canRedo());
			});
			pressDependencyPasteShortcut(robot, java.awt.event.KeyEvent.VK_Y, false);
			SwingUtilities.invokeAndWait(() -> assertEquals(reversed.get(), state.get()));
		} finally {
			if (previous != null) clipboard.setContents(previous, null);
		}
	}

	private static void pressDependencyPasteShortcut(Robot robot, int key, boolean shift) {
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		if (shift) robot.keyPress(java.awt.event.KeyEvent.VK_SHIFT);
		robot.keyPress(key);
		robot.keyRelease(key);
		if (shift) robot.keyRelease(java.awt.event.KeyEvent.VK_SHIFT);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
		robot.waitForIdle();
	}

	private static void pressCtrlO(Robot robot) {
		robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
		robot.keyPress(java.awt.event.KeyEvent.VK_O);
		robot.keyRelease(java.awt.event.KeyEvent.VK_O);
		robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
	}

	@FunctionalInterface
	private interface GuiCommand {
		void run() throws Exception;
	}

	/**
	 * Starts the same standalone factory path as the desktop launcher.  Building
	 * a GraphicManager directly cannot prove that startup restored the connected
	 * command state before the File ribbon is shown.
	 */
	private void createStartedWindow(String title) throws Exception {
		previousJobQueue = SessionFactory.getInstance().getJobQueue();
		manager = StandaloneDesktopTestSupport.start(() -> window = new MainRibbonFrame(title, null));
		SwingUtilities.invokeAndWait(() -> {
			window.setGraphicManager(manager);
			window.setAlwaysOnTop(true);
			if (!window.isShowing()) {
				window.setSize(1200, 700);
				window.setLocationByPlatform(true);
				window.setAlwaysOnTop(true);
				window.setVisible(true);
			}
		});
		GuiAcceptanceSupport.await(() -> window.isShowing(), "startup ribbon window did not become visible");
	}

	private void clickAndClose(Robot robot, String commandId, Class<? extends Window> dialogType) throws Exception {
		AbstractButton button = findCommandButton(window.getRibbonPanel(), commandId, robot);
		assertTrue(button.isShowing(), commandId + " is not physically visible");
		assertTrue(button.isEnabled(), commandId + " is disabled in the real application state");
		click(robot, button);
		verifyAndCloseDialog(robot, commandId, dialogType);
	}

	private void verifyAndCloseDialog(Robot robot, String commandId, Class<? extends Window> dialogType) throws Exception {
		GuiAcceptanceSupport.await(() -> visibleDialog(dialogType) != null,
			commandId + " did not open " + dialogType.getSimpleName());
		Window dialog = visibleDialog(dialogType);
		if (dialog instanceof HelpDialog || dialog instanceof AboutDialog) {
			javax.swing.Icon expectedLogo = com.microproject.ui.view.IconManager.getIcon("application.icon");
			assertNotNull(expectedLogo);
			assertTrue(flatten(dialog).stream().filter(javax.swing.JLabel.class::isInstance)
				.map(javax.swing.JLabel.class::cast).filter(javax.swing.JLabel::isShowing)
				.anyMatch(label -> label.getIcon() != null
					&& label.getIcon().getIconWidth() == expectedLogo.getIconWidth()
					&& label.getIcon().getIconHeight() == expectedLogo.getIconHeight()),
				commandId + " must show the current application artwork");
			if (dialog instanceof AboutDialog) {
				assertTrue(flatten(dialog).stream().filter(javax.swing.JLabel.class::isInstance)
					.map(javax.swing.JLabel.class::cast).filter(javax.swing.JLabel::isShowing)
					.anyMatch(label -> label.getText() != null && label.getText().startsWith("Version ")),
					"About must display the product version");
			} else {
				assertTrue(findButton(dialog, Messages.getString("HelpDialog.GoToOnlineHelp"), "Help must offer documentation").isShowing());
				assertTrue(findButton(dialog, UsabilityStrings.text("help.support"), "Help must offer support").isShowing());
			}
			String productName = Messages.getContextString("Text.ApplicationTitle");
			String title = ((java.awt.Dialog) dialog).getTitle();
			assertTrue(title.contains(productName), commandId + " dialog title did not render " + productName);
			assertFalse(title.contains("ProjectLibre"), commandId + " dialog title still renders the upstream product name");
		}
		if (dialog instanceof HelpDialog || dialog instanceof AboutDialog) {
			var visibleLabels = flatten(dialog).stream()
				.filter(javax.swing.JLabel.class::isInstance).map(javax.swing.JLabel.class::cast)
				.filter(Component::isShowing).map(javax.swing.JLabel::getText).toList();
			String version = com.microproject.util.VersionUtils.getVersion();
			assertEquals(dialog instanceof AboutDialog,
				visibleLabels.stream().anyMatch(text -> text != null
					&& text.endsWith("Version " + (version == null ? "Unknown" : version))));
			assertEquals(dialog instanceof AboutDialog,
				visibleLabels.contains(Messages.getString("AboutDialog.copyright")));
			if (dialog instanceof HelpDialog) {
				assertTrue(findButton(dialog, Messages.getString("HelpDialog.GoToOnlineHelp")).isShowing());
			}
		}
		assertDialogBodyIsRendered(dialog, commandId);
		if (dialog instanceof HelpDialog)
			DialogLayoutAssertions.assertTextControlsAtPreferredHeight(dialog, "Help dialog (#590 body image 3)");
		if (dialog instanceof HelpDialog)
			DialogScreenshotArtifacts.capture((java.awt.Dialog) dialog, "issue-590-help");
		if (dialog instanceof HelpDialog)
			openAndVerifyLicenseDialog(robot);
		clickCancel(robot, dialog);
		GuiAcceptanceSupport.await(() -> visibleDialog(dialogType) == null,
			commandId + " did not close its dialog through the physical Cancel route");
	}

	private void openAndVerifyLicenseDialog(Robot robot) throws Exception {
		HelpDialog help = (HelpDialog) visibleDialog(HelpDialog.class);
		AbstractButton showLicense = findButton(help, Messages.getString("HelpDialog.ShowLicense"),
			"Help dialog has no visible License button");
		assertTrue(showLicense.isShowing(), "License button is not physically visible in Help");
		click(robot, showLicense);
		GuiAcceptanceSupport.await(() -> visibleDialog(LicenseDialog.class) != null,
			"Help dialog License button did not open LicenseDialog");
		LicenseDialog license = (LicenseDialog) visibleDialog(LicenseDialog.class);
		assertTrue(license.getOwner() == help, "License dialog must belong to the Help dialog");
		String productName = Messages.getContextString("Text.ApplicationTitle");
		String title = ((Dialog) license).getTitle();
		assertTrue(title.contains(productName), "License dialog title did not render " + productName + ": " + title);
		assertFalse(title.contains("ProjectLibre"), "License dialog title still renders the upstream product name");
		assertDialogBodyIsRendered(license, "Help → License");
		DialogLayoutAssertions.assertWindowSizeContract(license, license, "License dialog (#724)");
		DialogScreenshotArtifacts.capture(license, "issue-724-license");
		JTabbedPane tabs = flatten(license).stream().filter(JTabbedPane.class::isInstance)
			.map(JTabbedPane.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("License dialog has no tabbed license content"));
		assertEquals(2, tabs.getTabCount(), "License dialog must show both license tabs");
		assertEquals(Messages.getString("LicenseDialog.License"), tabs.getTitleAt(0));
		assertEquals(Messages.getString("LicenseDialog.ThirdParty"), tabs.getTitleAt(1));
		for (int index = 0; index < tabs.getTabCount(); index++) {
			final int tabIndex = index;
			JScrollPane scrollPane = (JScrollPane) tabs.getComponentAt(index);
			JEditorPane pane = flatten(scrollPane).stream().filter(JEditorPane.class::isInstance)
				.map(JEditorPane.class::cast).findFirst()
				.orElseThrow(() -> new AssertionError("License tab has no readable content: " + tabs.getTitleAt(tabIndex)));
			GuiAcceptanceSupport.await(() -> pane.getPage() != null && pane.getDocument().getLength() > 0,
				"License tab content did not load: " + tabs.getTitleAt(tabIndex));
			clickTab(robot, tabs, tabIndex);
			GuiAcceptanceSupport.await(() -> tabs.getSelectedIndex() == tabIndex,
				"Robot could not select license tab " + tabs.getTitleAt(tabIndex));
			// A license may be longer than its viewport. Check the actual last and first
			// lines, not merely a nonempty document or a scrollbar with a guessed height.
			// Click the page margin: the middle of the page can be a link, which opens the browser.
			clickCorner(robot, scrollPane.getViewport());
			GuiAcceptanceSupport.await(pane::isFocusOwner, "Clicking license tab " + tabIndex + " did not focus its text");
			robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
			robot.keyPress(java.awt.event.KeyEvent.VK_END);
			robot.keyRelease(java.awt.event.KeyEvent.VK_END);
			robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
			awaitLicensePosition(pane, true, "Last license line not reachable on tab " + tabIndex);
			robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
			robot.keyPress(java.awt.event.KeyEvent.VK_HOME);
			robot.keyRelease(java.awt.event.KeyEvent.VK_HOME);
			robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
			awaitLicensePosition(pane, false, "First license line not reachable on tab " + tabIndex);
		}
		AbstractButton close = findButton(license, Messages.getString("ButtonText.Close"),
			"License dialog has no Close button");
		click(robot, close);
		GuiAcceptanceSupport.await(() -> visibleDialog(LicenseDialog.class) == null,
			"Close did not close LicenseDialog");
		GuiAcceptanceSupport.await(help::isActive, "Help dialog did not regain focus after closing LicenseDialog");
		click(robot, findButton(help, Messages.getString("HelpDialog.ShowLicense"),
			"Help dialog License button disappeared after closing LicenseDialog"));
		GuiAcceptanceSupport.await(() -> visibleDialog(LicenseDialog.class) != null,
			"Help dialog License button did not reopen LicenseDialog");
		Window reopenedLicense = visibleDialog(LicenseDialog.class);
		clickCancel(robot, reopenedLicense);
		GuiAcceptanceSupport.await(() -> visibleDialog(LicenseDialog.class) == null,
			"Escape did not close LicenseDialog");
	}

	private static void awaitLicensePosition(JEditorPane pane, boolean last, String message) throws Exception {
		try {
			GuiAcceptanceSupport.await(() -> visibleLicensePosition(pane, last), message);
		} catch (AssertionError unreachable) {
			String[] state = new String[1];
			SwingUtilities.invokeAndWait(() -> state[0] = "caret=" + pane.getCaretPosition() + " of " + pane.getDocument().getLength()
				+ " selection=" + pane.getSelectionStart() + "-" + pane.getSelectionEnd()
				+ " visible=" + pane.getVisibleRect() + " size=" + pane.getSize()
				+ " focusOwner=" + java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
				+ " window=" + SwingUtilities.getWindowAncestor(pane).getBounds()
				+ " screen=" + java.awt.Toolkit.getDefaultToolkit().getScreenSize()
				+ " mouse=" + java.awt.MouseInfo.getPointerInfo().getLocation());
			throw new AssertionError(message + "; " + state[0], unreachable);
		}
	}

	private static boolean visibleLicensePosition(JEditorPane pane, boolean last) {
		boolean[] visible = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> visible[0] = visibleLicensePositionOnEdt(pane, last));
		} catch (Exception error) {
			throw new AssertionError("Could not inspect visible license text on the EDT", error);
		}
		return visible[0];
	}

	private static boolean visibleLicensePositionOnEdt(JEditorPane pane, boolean last) {
		if (!pane.isFocusOwner()) return false;
		try {
			// HTMLDocument position zero may be the nonrendered HEAD/newline.
			// Observe an actual glyph at each end of BODY, not a synthetic caret offset.
			var doc = (javax.swing.text.html.HTMLDocument) pane.getDocument();
			var iter = new javax.swing.text.ElementIterator(doc);
			javax.swing.text.Element body = null;
			for (var e = iter.first(); e != null; e = iter.next()) {
				if ("body".equals(e.getName())) { body = e; break; }
			}
			if (body == null) return false;
			int start = body.getStartOffset(), end = Math.min(body.getEndOffset(), doc.getLength());
			String text = doc.getText(start, end - start);
			int offset = last ? text.length() - 1 : 0;
			while (offset >= 0 && offset < text.length() && Character.isWhitespace(text.charAt(offset)))
				offset += last ? -1 : 1;
			if (offset < 0 || offset >= text.length()) return false;
			java.awt.geom.Rectangle2D line = pane.modelToView2D(start + offset);
			return line != null && pane.getVisibleRect().contains(line.getX(), line.getCenterY());
		} catch (javax.swing.text.BadLocationException invalid) {
			throw new AssertionError(invalid);
		}
	}

	private static AbstractButton findButton(Component root, String text, String failureMessage) {
		return flatten(root).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(button -> text.equals(button.getText()))
			.findFirst().orElseThrow(() -> new AssertionError(failureMessage));
	}

	private static void clickTab(Robot robot, JTabbedPane tabs, int index) throws Exception {
		Point[] screenLocation = new Point[1];
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			screenLocation[0] = tabs.getLocationOnScreen();
			bounds[0] = tabs.getBoundsAt(index);
		});
		robot.mouseMove(screenLocation[0].x + bounds[0].x + bounds[0].width / 2,
			screenLocation[0].y + bounds[0].y + bounds[0].height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static void clickCancel(Robot robot, Window dialog) throws Exception {
		assertTrue(dialog instanceof AbstractDialog, "Expected an AbstractDialog: " + dialog);
		SwingUtilities.invokeAndWait(() -> {
			dialog.toFront();
			dialog.requestFocus();
		});
		robot.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ESCAPE);
	}

	/** Clicks just inside the top left corner of the component. */
	private static void clickCorner(Robot robot, Component component) throws Exception {
		Point[] corner = new Point[1];
		SwingUtilities.invokeAndWait(() -> corner[0] = component.getLocationOnScreen());
		robot.mouseMove(corner[0].x + 4, corner[0].y + 4);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static void click(Robot robot, Component component) throws Exception {
		Point[] screenLocation = new Point[1];
		int[] size = new int[2];
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(component.isShowing(), "Cannot physically click a component that is no longer showing: " + component);
			screenLocation[0] = component.getLocationOnScreen();
			size[0] = component.getWidth();
			size[1] = component.getHeight();
		});
		Point point = screenLocation[0];
		robot.mouseMove(point.x + size[0] / 2, point.y + size[1] / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static void assertDialogBodyIsRendered(Window dialog, String commandId) {
		assertTrue(dialog.getWidth() > 240 && dialog.getHeight() > 120,
			commandId + " opened only a title strip or zero-sized dialog: " + dialog.getSize());
		assertTrue(hasVisibleSizedChild(dialog),
			commandId + " dialog has no visible sized body component: " + dialog.getClass().getName());
	}

	private static boolean hasVisibleSizedChild(Component root) {
		if (!(root instanceof Container container)) return false;
		for (Component child : container.getComponents()) {
			if (!child.isVisible() || child.getWidth() <= 0 || child.getHeight() <= 0) continue;
			if (!(child instanceof javax.swing.JRootPane) && !(child instanceof javax.swing.JMenuBar)) return true;
			if (hasVisibleSizedChild(child)) return true;
		}
		return false;
	}

	/**
	 * Windows may give the first child-control click to an inactive top-level
	 * window merely to activate it.  Physically activate the test window first so
	 * the following assertion exercises the command click itself, not foreground
	 * activation policy of the desktop hosting Gradle.
	 */
	private void activateWindowForRobot(Robot robot) throws Exception {
		activateWindowForRobot(robot, true);
	}

	private void activateWindowForRobot(Robot robot, boolean alwaysOnTop) throws Exception {
		GuiAcceptanceSupport.activateAndAwaitRenderedWindow(window, window.getRibbonPanel(), robot, alwaysOnTop,
			"ribbon application window before the next physical command");
	}

	private static void type(Robot robot, String text) {
		for (char character : text.toCharArray()) {
			int keyCode = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(character);
			if (Character.isUpperCase(character)) robot.keyPress(java.awt.event.KeyEvent.VK_SHIFT);
			robot.keyPress(keyCode);
			robot.keyRelease(keyCode);
			if (Character.isUpperCase(character)) robot.keyRelease(java.awt.event.KeyEvent.VK_SHIFT);
		}
	}

	private static Window visibleDialog(Class<? extends Window> type) {
		for (Window window : Window.getWindows()) {
			if (type.isInstance(window) && window.isShowing()) return window;
		}
		return null;
	}

	private static AbstractButton findCommandButton(Component root, String commandId) {
		AbstractButton match = null;
		for (Component component : flatten(root)) {
			if (component instanceof AbstractButton button
				&& commandId.equals(button.getActionCommand()) && button.isShowing()
				&& isInsideTopLevelContent(component)
				&& (match == null || component.getWidth() * component.getHeight() > match.getWidth() * match.getHeight())) {
				match = button;
			}
		}
		if (match != null) return match;
		throw new AssertionError("Ribbon command is not present: " + commandId);
	}

	/** Follow the user-visible File tab, Open page, and Open tile before waiting for a chooser. */
	private void clickBackstageOpenTile(Robot robot) throws Exception {
		Window owner = SwingUtilities.getWindowAncestor(window.getRibbonPanel());
		if (!(owner instanceof javax.swing.JFrame frame))
			throw new AssertionError("File/Open route has no application frame");
		if (findNamedOnEdt(frame, "officeBackstageOverlay") == null) {
			click(robot, findRibbonTab(window.getRibbonPanel(), "File", "ファイル"));
			GuiAcceptanceSupport.await(() -> findNamedOnEdt(frame, "officeBackstageView") != null,
				"File tab did not open Backstage before File/Open");
		}
		Component openPage = findNamedOnEdt(frame, "officeBackstageNav-open");
		if (!(openPage instanceof AbstractButton button))
			throw new AssertionError("Backstage navigation is missing the Open page");
		click(robot, button);
		String tileName = "officeBackstageCommand-RibbonOpenProject";
		GuiAcceptanceSupport.await(() -> {
			Component tile = findNamedOnEdt(frame, tileName);
			return tile instanceof AbstractButton && isEnabledAndShowingOnEdt(tile);
		}, "Backstage Open page did not expose its enabled Open tile");
		Component tile = findNamedOnEdt(frame, tileName);
		if (!(tile instanceof AbstractButton) || !isShowingOnEdt(tile))
			throw new AssertionError("Backstage Open tile is not physically visible");
		click(robot, tile);
	}

	private AbstractButton findCommandButton(Component root, String commandId, Robot robot) throws Exception {
		if (!Set.of("RibbonNewProject", "RibbonNewMasterProject", "RibbonOpenProject", "RibbonRecentProjects",
			"RibbonSaveProject", "RibbonSaveProjectAs", "RibbonSaveMpoAs", "RibbonCloseProject",
			"RibbonBackstageProjectInformation", "RibbonBackstageOptions",
			"RibbonImportProject", "RibbonExportProject", "RibbonPrint", "RibbonPrintPreview", "RibbonPDF",
			"RibbonLocale").contains(commandId)) {
			return findCommandButton(root, commandId);
		}
		Window owner = SwingUtilities.getWindowAncestor(root);
		if (!(owner instanceof javax.swing.JFrame frame))
			throw new AssertionError("File command route has no application frame: " + commandId);
		String targetName = switch (commandId) {
			case "RibbonSaveProject" -> "officeBackstageNav-save";
			case "RibbonCloseProject" -> "officeBackstageNav-close";
			default -> "officeBackstageCommand-" + commandId;
		};
		if (findNamedOnEdt(frame, "officeBackstageOverlay") == null) {
			click(robot, findRibbonTab(root, "File", "ファイル"));
			GuiAcceptanceSupport.await(() -> findNamedOnEdt(frame, "officeBackstageView") != null,
				"File tab did not open Backstage for command " + commandId);
		}
		String pageId = backstagePageFor(commandId);
		if (pageId != null) {
			Component pageButton = findNamedOnEdt(frame, "officeBackstageNav-" + pageId);
			if (!(pageButton instanceof AbstractButton button))
				throw new AssertionError("Backstage navigation is missing destination " + pageId);
			click(robot, button);
			robot.waitForIdle();
		}
		GuiAcceptanceSupport.await(() -> {
			Component target = findNamedOnEdt(frame, targetName);
			return target instanceof AbstractButton && isEnabledAndShowingOnEdt(target);
		}, "Backstage destination did not expose an enabled, visible command " + commandId);
		Component target = findNamedOnEdt(frame, targetName);
		if (!(target instanceof AbstractButton button) || !isShowingOnEdt(button)) {
			throw new AssertionError("Backstage command is not physically visible: " + commandId);
		}
		return button;
	}

	private void clickAndDispose(Robot robot, String commandId, Class<? extends Window> dialogType) throws Exception {
		AbstractButton button = findCommandButton(window.getRibbonPanel(), commandId, robot);
		assertTrue(isShowingOnEdt(button), commandId + " is not physically visible");
		assertTrue(button.isEnabled(), commandId + " is disabled in the real application state");
		click(robot, button);
		GuiAcceptanceSupport.await(() -> visibleDialog(dialogType) != null,
			commandId + " did not open " + dialogType.getSimpleName());
		Window dialog = visibleDialog(dialogType);
		assertDialogBodyIsRendered(dialog, commandId);
		SwingUtilities.invokeAndWait(dialog::dispose);
		GuiAcceptanceSupport.await(() -> visibleDialog(dialogType) == null,
			commandId + " dialog did not close after the acceptance action");
	}

	private static String backstagePageFor(String commandId) {
		return switch (commandId) {
			case "RibbonNewProject", "RibbonNewMasterProject" -> "new";
			case "RibbonOpenProject", "RibbonRecentProjects" -> "open";
			case "RibbonBackstageProjectInformation" -> "info";
			case "RibbonBackstageOptions", "RibbonLocale" -> "options";
			case "RibbonSaveProject" -> null;
			case "RibbonSaveProjectAs", "RibbonSaveMpoAs" -> "saveAs";
			case "RibbonPrint", "RibbonPrintPreview" -> "print";
			case "RibbonPDF", "RibbonImportProject", "RibbonExportProject" -> "export";
			case "RibbonCloseProject" -> null;
			default -> throw new IllegalArgumentException("Not a Backstage command: " + commandId);
		};
	}

	private static Component findNamed(Component root, String name) {
		if (name.equals(root.getName())) return root;
		if (root instanceof Container container) {
			for (Component child : container.getComponents()) {
				Component found = findNamed(child, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static Component findNamedShowing(Component root, String name) {
		if (name.equals(root.getName()) && root.isShowing()) return root;
		if (root instanceof Container container) {
			for (Component child : container.getComponents()) {
				Component found = findNamedShowing(child, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static Component findNamedOnEdt(Window window, String name) {
		Component[] match = new Component[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
			Component root = SwingUtilities.getRootPane(window);
			Component visible = findNamedShowing(root, name);
			match[0] = visible != null ? visible : findNamed(root, name);
		});
		} catch (Exception exception) {
			throw new AssertionError("Could not inspect Backstage component " + name + " on the EDT", exception);
		}
		return match[0];
	}

	private static boolean isEnabledAndShowingOnEdt(Component component) {
		boolean[] state = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> state[0] = component.isShowing()
				&& (!(component instanceof AbstractButton button) || button.isEnabled()));
		} catch (Exception exception) {
			throw new AssertionError("Could not inspect Backstage command state on the EDT", exception);
		}
		return state[0];
	}

	private static boolean isShowingOnEdt(Component component) {
		boolean[] showing = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> showing[0] = component.isShowing());
		} catch (Exception exception) {
			throw new AssertionError("Could not inspect Backstage visibility on the EDT", exception);
		}
		return showing[0];
	}

	private static boolean isFocusOwnerOnEdt(Component component) {
		boolean[] focused = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> focused[0] = component.isFocusOwner());
		} catch (Exception exception) {
			throw new AssertionError("Could not inspect file chooser focus on the EDT", exception);
		}
		return focused[0];
	}

	private static String textOnEdt(JTextField field) {
		String[] text = new String[1];
		try {
			SwingUtilities.invokeAndWait(() -> text[0] = field.getText());
		} catch (Exception exception) {
			throw new AssertionError("Could not inspect file chooser text on the EDT", exception);
		}
		return text[0];
	}

	private static boolean isInsideTopLevelContent(Component component) {
		Window owner = SwingUtilities.getWindowAncestor(component);
		if (owner == null || !(owner instanceof javax.swing.JFrame frame)) return true;
		try {
			java.awt.Point content = frame.getContentPane().getLocationOnScreen();
			java.awt.Point button = component.getLocationOnScreen();
			return button.x >= content.x && button.y >= content.y
				&& button.x < content.x + frame.getContentPane().getWidth()
				&& button.y < content.y + frame.getContentPane().getHeight();
		} catch (IllegalComponentStateException ignored) {
			return false;
		}
	}

	private static AbstractButton findRibbonTab(Component root, String... titles) {
		for (Component component : flatten(root)) {
			if (component instanceof AbstractButton button && button.isShowing()) {
				for (String title : titles) {
					if (title.equals(button.getText())) return button;
				}
			}
		}
		throw new AssertionError("Requested ribbon tab is not physically visible: " + String.join(", ", titles));
	}

	private static AbstractButton findButton(Component root, String text) {
		for (Component component : flatten(root)) {
			if (component instanceof AbstractButton button && text.equals(button.getText()) && button.isShowing())
				return button;
		}
		throw new AssertionError("Visible dialog button is not present: " + text);
	}

	private static JTextField findProjectNameField(ProjectDialog dialog) {
		for (Component component : flatten(dialog)) {
			if (component instanceof JTextField field && field.isShowing()) return field;
		}
		throw new AssertionError("New Project dialog does not expose a visible project-name field");
	}

	private static Window visibleFileChooserDialog() {
		for (Window candidate : Window.getWindows()) {
			if (candidate.isShowing() && flatten(candidate).stream().anyMatch(JFileChooser.class::isInstance))
				return candidate;
		}
		return null;
	}

	private static Window visibleOptionDialog() {
		for (Window candidate : Window.getWindows()) {
			if (candidate.isShowing() && flatten(candidate).stream().anyMatch(javax.swing.JOptionPane.class::isInstance))
				return candidate;
		}
		return null;
	}

	private static JTextField findFileChooserNameField(Window chooserWindow) {
		for (Component component : flatten(chooserWindow)) {
			if (component instanceof JTextField field && field.isShowing()) return field;
		}
		throw new AssertionError("Visible save dialog has no filename field");
	}

	private static List<String> taskSemantics(Project project) {
		List<String> summary = new ArrayList<>();
		for (java.util.Iterator<Task> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			Task task = tasks.next();
			summary.add(task.getName() + "|" + task.getCurrentSchedule().getStart()
				+ "|" + task.getCurrentSchedule().getFinish());
		}
		return summary;
	}

	private static List<String> assignmentBaselineSemantics(Project project) {
		List<String> summary = new ArrayList<>();
		for (Task task : project.getTaskList()) {
			if (!(task instanceof com.microproject.model.task.NormalTask normalTask)) continue;
			for (Object value : normalTask.getAssignments()) {
				com.microproject.model.assignment.Assignment assignment = (com.microproject.model.assignment.Assignment) value;
				for (int slot = 0; slot <= 10; slot++) {
					com.microproject.model.assignment.Assignment.BaselineValues baseline = assignment.getBaselineValues(slot);
					if (baseline != null && (baseline.start() != null || baseline.finish() != null
							|| (baseline.work() != null && baseline.work().longValue() != 0L)))
						summary.add(task.getName() + "|" + assignment.getResource().getName() + "|" + slot
							+ "|" + baseline.start() + "|" + baseline.finish() + "|" + baseline.work());
				}
			}
		}
		return summary;
	}

	private void awaitWithWindowTrace(BooleanSupplier condition, String message) throws Exception {
		awaitWithWindowTrace(condition, () -> message);
	}

	/** Builds the message at timeout, so diagnostics report the state at the failure. */
	private void awaitWithWindowTrace(BooleanSupplier condition, java.util.function.Supplier<String> message) throws Exception {
		try {
			GuiAcceptanceSupport.await(condition, "condition not met within the timeout");
		} catch (AssertionError failure) {
			throw new AssertionError(message.get() + "\n" + saveWindowTrace.snapshot(), failure);
		}
	}

	/** Captures modal ownership and focus from AWT window events on the EDT for failure diagnostics. */
	private static final class WindowTrace implements AWTEventListener {
		private final List<String> events = java.util.Collections.synchronizedList(new ArrayList<>());

		void open() {
			Toolkit.getDefaultToolkit().addAWTEventListener(this,
				AWTEvent.WINDOW_EVENT_MASK | AWTEvent.WINDOW_FOCUS_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK);
		}

		void close() {
			Toolkit.getDefaultToolkit().removeAWTEventListener(this);
		}

		@Override public void eventDispatched(AWTEvent event) {
			if (event instanceof WindowEvent windowEvent) {
				Window changed = windowEvent.getWindow();
				events.add(windowEvent.getID() + " " + describeWindow(changed) + " | " + describeAllWindows());
			} else if (event instanceof MouseEvent mouseEvent
					&& (mouseEvent.getID() == MouseEvent.MOUSE_PRESSED || mouseEvent.getID() == MouseEvent.MOUSE_RELEASED)) {
				Component source = mouseEvent.getComponent();
				Point screen = new Point(mouseEvent.getX(), mouseEvent.getY());
				try { SwingUtilities.convertPointToScreen(screen, source); }
				catch (IllegalComponentStateException ignored) { }
				String target = source instanceof AbstractButton button ? describeButton(button)
					: source.getClass().getSimpleName() + "[bounds=" + source.getBounds() + "]";
				events.add("mouse " + mouseEvent.getID() + " screen=" + screen + " target=" + target);
			}
		}

		String snapshot() {
			synchronized (events) {
				return "AWT modal/focus trace (last 20 events):\n  "
					+ String.join("\n  ", events.subList(Math.max(0, events.size() - 20), events.size()));
			}
		}

		private static String describeAllWindows() {
			List<String> descriptions = new ArrayList<>();
			for (Window candidate : Window.getWindows())
				descriptions.add(describeWindow(candidate));
			KeyboardFocusManager focus = KeyboardFocusManager.getCurrentKeyboardFocusManager();
			return "windows=" + descriptions + ", active=" + describeWindow(focus.getActiveWindow())
				+ ", focused=" + describeWindow(focus.getFocusedWindow()) + ", focusOwner="
				+ (focus.getFocusOwner() == null ? "none" : focus.getFocusOwner().getClass().getName());
		}

		private static String describeWindow(Window candidate) {
			if (candidate == null) return "none";
			String title = candidate instanceof Frame frame ? frame.getTitle()
				: candidate instanceof Dialog dialog ? dialog.getTitle() : "";
			Window owner = candidate.getOwner();
			String ownerTitle = owner instanceof Frame frame ? frame.getTitle()
				: owner instanceof Dialog dialog ? dialog.getTitle() : "";
			StringBuilder details = new StringBuilder(candidate.getClass().getSimpleName())
				.append("{title='").append(title).append("',visible=").append(candidate.isVisible())
				.append(",showing=").append(candidate.isShowing()).append(",active=").append(candidate.isActive())
				.append(",focused=").append(candidate.isFocused()).append(",modal=")
				.append(candidate instanceof Dialog dialog && dialog.isModal())
				.append(",owner=").append(owner == null ? "none" : owner.getClass().getSimpleName() + "['" + ownerTitle + "']")
				.append(",bounds=").append(candidate.getBounds());
			if (candidate instanceof JDialog dialog) {
				List<String> text = new ArrayList<>();
				for (Component component : flatten(dialog)) {
					if (component instanceof JLabel label && label.getText() != null && !label.getText().isBlank())
						text.add(label.getText().trim());
					if (component instanceof JFileChooser chooser && chooser.getSelectedFile() != null)
						text.add("selectedFile=" + chooser.getSelectedFile());
				}
				details.append(",content=").append(text.stream().limit(12).toList());
			}
			return details.append('}').toString();
		}
	}

	private static JFileChooser findFileChooser(Window chooserWindow) {
		return flatten(chooserWindow).stream().filter(JFileChooser.class::isInstance)
			.map(JFileChooser.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("Visible save dialog has no JFileChooser"));
	}

	private static AbstractButton selectFileChooserSaveButton(Window chooserWindow) {
		JFileChooser chooser = findFileChooser(chooserWindow);
		Set<String> saveLabels = new java.util.HashSet<>();
		if (chooser.getApproveButtonText() != null) saveLabels.add(chooser.getApproveButtonText());
		String swingSaveLabel = UIManager.getString("FileChooser.saveButtonText");
		if (swingSaveLabel != null) saveLabels.add(swingSaveLabel);
		saveLabels.add(Messages.getString("Text.Save"));
		List<AbstractButton> candidates = new ArrayList<>();
		for (Component component : flatten(chooserWindow)) {
			if (component instanceof AbstractButton button && button.isShowing()
					&& ("ApproveSelection".equals(button.getActionCommand())
						|| saveLabels.contains(button.getText())))
				candidates.add(button);
		}
		if (candidates.size() != 1)
			throw new AssertionError("Expected exactly one visible Save As approve button, found " + candidates.size()
				+ "; candidates=" + candidates.stream().map(RibbonExternalCommandGuiAcceptanceTest::describeButton)
					.toList() + "; all buttons=" + flatten(chooserWindow).stream()
					.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
					.map(RibbonExternalCommandGuiAcceptanceTest::describeButton).toList());
		return candidates.get(0);
	}

	private static String saveAsChooserDiagnostics(Window chooserWindow, AbstractButton approveButton) throws Exception {
		AtomicReference<String> snapshot = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			JFileChooser chooser = findFileChooser(chooserWindow);
			JTextField nameField = findFileChooserNameField(chooserWindow);
			java.awt.Container viewport = SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, approveButton);
			String viewportState = viewport instanceof javax.swing.JViewport view
				? "viewportBounds=" + safeScreenBounds(view)
					+ ", viewPosition=" + view.getViewPosition() + ", viewSize=" + view.getViewSize()
				: "viewport=none";
			KeyboardFocusManager focus = KeyboardFocusManager.getCurrentKeyboardFocusManager();
			snapshot.set("dialog=" + WindowTrace.describeWindow(chooserWindow)
				+ "\nchooser.selectedFile=" + chooser.getSelectedFile()
				+ ", currentDirectory=" + chooser.getCurrentDirectory()
				+ ", nameFieldText='" + nameField.getText() + "', nameFieldBounds=" + nameField.getBounds()
				+ ", nameFieldFocus=" + nameField.isFocusOwner()
				+ "\napprove=" + describeButton(approveButton)
				+ ", approveScreenBounds=" + safeScreenBounds(approveButton)
				+ ", " + viewportState
				+ "\nactive=" + WindowTrace.describeWindow(focus.getActiveWindow())
				+ ", focused=" + WindowTrace.describeWindow(focus.getFocusedWindow())
				+ ", focusOwner=" + (focus.getFocusOwner() == null ? "none"
					: focus.getFocusOwner().getClass().getName() + "[" + focus.getFocusOwner().getName() + "]"));
		});
		return snapshot.get();
	}

	private static String safeScreenBounds(Component component) {
		try { return new Rectangle(component.getLocationOnScreen(), component.getSize()).toString(); }
		catch (IllegalComponentStateException notShowing) { return "unavailable(" + notShowing.getMessage() + ")"; }
	}

	private static String describeButton(AbstractButton button) {
		String location;
		try {
			location = button.getLocationOnScreen().toString();
		} catch (IllegalComponentStateException notShowing) {
			location = "unavailable";
		}
		return "{" + button.getClass().getSimpleName() + ",text='" + button.getText()
			+ "',action='" + button.getActionCommand() + "',showing=" + button.isShowing()
			+ ",enabled=" + button.isEnabled() + ",bounds=" + button.getBounds()
			+ ",screenLocation=" + location + "}";
	}

	private static AbstractButton findFileChooserCancelButton(Window chooserWindow) {
		for (Component component : flatten(chooserWindow)) {
			if (!(component instanceof AbstractButton button)) continue;
			String action = button.getActionCommand();
			String text = button.getText();
			if ((action != null && action.toLowerCase(Locale.ROOT).contains("cancel"))
					|| (text != null && List.of("cancel", "キャンセル", "取消", "abbrechen", "annuler", "anuluj")
						.contains(text.trim().toLowerCase(Locale.ROOT))))
				return button;
		}
		return null;
	}


	private static void selectGermanLocale(Robot robot, Component dialog) throws Exception {
		// The renderer translates country names. Keyboard lookup uses the ISO codes in the model.
		JComboBox<?>[] selectors = new JComboBox<?>[2];
		SwingUtilities.invokeAndWait(() -> {
			selectors[0] = findComboWithItem(dialog, "de");
			selectors[1] = findComboWithItem(dialog, "DE");
		});
		click(robot, selectors[0]);
		type(robot, "de");
		robot.keyPress(java.awt.event.KeyEvent.VK_ENTER);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ENTER);
		click(robot, selectors[1]);
		type(robot, "DE");
		robot.keyPress(java.awt.event.KeyEvent.VK_ENTER);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ENTER);
		SwingUtilities.invokeAndWait(() -> {
			assertEquals("de", selectors[0].getSelectedItem());
			assertEquals("DE", selectors[1].getSelectedItem());
		});
	}

	private static JComboBox<?> findComboWithItem(Component root, String item) {
		for (Component component : flatten(root)) {
			if (component instanceof JComboBox<?> combo && findComboItem(combo, item) != null)
				return combo;
		}
		throw new AssertionError("Visible dialog does not expose locale item: " + item);
	}

	private static Object findComboItem(JComboBox<?> combo, String item) {
		for (int index = 0; index < combo.getItemCount(); index++) {
			Object candidate = combo.getItemAt(index);
			if (item.equals(String.valueOf(candidate))) return candidate;
		}
		return null;
	}

	private static List<Component> flatten(Component root) {
		List<Component> result = new ArrayList<>();
		result.add(root);
		if (root instanceof Container container) {
			for (Component child : container.getComponents()) result.addAll(flatten(child));
		}
		return result;
	}
}
