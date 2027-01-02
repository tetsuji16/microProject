/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import com.microproject.application.AutoRecoveryStore;
import com.microproject.application.RecentProjectStore;
import com.microproject.application.ProjectDocumentWorkflow;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.ProjectMergeService;
import com.microproject.collaboration.CollaborationMetadataStore;
import com.microproject.collaboration.SelectedSidecarIdentity;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.MpoExtractionOwnershipRegistry;
import com.microproject.exchange.MpoExtractionSession;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentCalendarNotifications;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyWarningNotifications;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.job.JobRunnable;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.util.UiDispatcher;
import com.microproject.session.LocalSession;
import com.microproject.session.SaveOptions;
import com.microproject.session.SessionFactory;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.testsupport.InMemoryPreferencesFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiServices;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.io.File;
import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Field;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.prefs.Preferences;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JInternalFrame;
import javax.swing.JLayeredPane;
import javax.swing.JRootPane;
import javax.swing.text.JTextComponent;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.spreadsheet.time.TimeSpreadSheetModel;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import javax.swing.KeyStroke;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Real File/Open chooser routing, native archives and queue without a painted window. */
final class StandaloneMpoChooserReplacementTest {
	@TempDir Path root;

	private static final String CHILD_PASSED = "STANDALONE_MPO_OPEN_CASE_OK ";
	private static final int CHILD_TIMEOUT_SECONDS = 75;
	private static final int LOG_TAIL_BYTES = 32_768;

	private enum Scenario {
		COPY_ID_REFUSAL, COPY_ID_LAUNCH_REFUSAL, COPY_ID_AMBIGUOUS_LABEL, DECLINE, DECLINE_LAUNCH, DISMISS, CANCEL_CLOSE, CANCEL_CLOSE_LAUNCH, ACCEPT, ACCEPT_SAVING, ACCEPT_UNSAVED, LATE_INPUT, LATE_INPUT_LAUNCH, CACHED_FILE, CACHED_SIDECAR, ATTACH_MISS, ISOLATION, TASK_SHEET_SPLIT,
		VISIBLE_GANTT_ESCAPE, DOCUMENT_ESCAPE_OWNER, BOTTOM_USAGE_EDITOR, BOTTOM_TIME_EDITOR,
		DISPOSED_ESCAPE_MANAGER
	}

	// Native open initializes process-wide Swing, calendar and selection state. A real
	// opened document must not change any other Gradle worker test's live globals.
	private void runInOwnJvm(Scenario scenario) throws Exception {
		Path home = Files.createDirectory(root.resolve("home")).toRealPath();
		Path workspace = Files.createDirectory(root.resolve("exercise")).toRealPath();
		Path log = root.resolve("exercise.log");
		var javaBin = Path.of(System.getProperty("java.home"), "bin");
		Path javaExecutable = javaBin.resolve("java");
		if (!Files.isRegularFile(javaExecutable)) javaExecutable = javaBin.resolve("java.exe");
		var command = new ProcessBuilder(javaExecutable.toRealPath().toString(), "-Xmx512m",
			"-Djava.awt.headless=true", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-Duser.home=" + home, "-Djava.io.tmpdir=" + home,
			"-Duser.language=" + Locale.getDefault().getLanguage(),
			"-Duser.country=" + Locale.getDefault().getCountry(),
			"-Duser.timezone=" + java.util.TimeZone.getDefault().getID(),
			"-Djava.util.prefs.PreferencesFactory=" + InMemoryPreferencesFactory.class.getName(),
			"-cp", testClassPath(), StandaloneMpoChooserReplacementTest.class.getName(),
			scenario.name(), workspace.toString());
		command.directory(workspace.toFile());
		for (String key : List.of("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"))
			command.environment().remove(key);
		for (String key : List.of("HOME", "USERPROFILE", "APPDATA", "LOCALAPPDATA",
				"XDG_CONFIG_HOME", "XDG_DATA_HOME", "XDG_CACHE_HOME"))
			command.environment().put(key, home.toString());
		var child = command.redirectErrorStream(true).redirectOutput(log.toFile()).start();
		try (AutoCloseable ownedJvm = () -> stopOwnedJvm(child)) {
			child.getOutputStream().close();
			assertTrue(child.waitFor(CHILD_TIMEOUT_SECONDS, TimeUnit.SECONDS),
				() -> "Isolated " + scenario + " timed out:\n" + logTail(log));
			String output = logTail(log);
			assertEquals(0, child.exitValue(), output);
			String expectedReceipt = childReceipt(scenario, child.pid());
			assertTrue(output.lines().anyMatch(expectedReceipt::equals), output);
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw interrupted;
		}
	}

	private static String childReceipt(Scenario scenario, long pid) {
		return CHILD_PASSED + scenario + " " + pid;
	}

	private static void stopOwnedJvm(Process child) {
		// OS process ancestry is not ownership. Only the Process returned by
		// this test's launch is ours to terminate or wait for.
		if (!child.isAlive()) return;
		child.destroyForcibly();
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		boolean interrupted = false;
		try {
			while (child.isAlive()) {
				long remaining = deadline - System.nanoTime();
				assertTrue(remaining > 0, "Isolated process did not terminate");
				try {
					child.waitFor(remaining, TimeUnit.NANOSECONDS);
				} catch (InterruptedException ignored) {
					interrupted = true;
				}
			}
		} finally {
			if (interrupted) Thread.currentThread().interrupt();
		}
	}

	private static String testClassPath() throws Exception {
		var paths = new LinkedHashSet<String>();
		// Same Gradle worker lookup as the new-project calendar JVM test.
		for (ClassLoader loader = StandaloneMpoChooserReplacementTest.class.getClassLoader();
				loader != null; loader = loader.getParent()) {
			if (loader instanceof URLClassLoader urls)
				for (var url : urls.getURLs())
					if ("file".equals(url.getProtocol())) addClassPath(paths, Path.of(url.toURI()));
		}
		for (String entry : System.getProperty("java.class.path").split(java.util.regex.Pattern.quote(File.pathSeparator)))
			addClassPath(paths, Path.of(entry));
		return String.join(File.pathSeparator, paths);
	}

	private static void addClassPath(Set<String> paths, Path path) throws Exception {
		if (Files.exists(path)) paths.add(path.toRealPath().toString());
	}

	private static String logTail(Path log) {
		try (var input = Files.newInputStream(log)) {
			input.skipNBytes(Math.max(0, Files.size(log) - LOG_TAIL_BYTES));
			return new String(input.readNBytes(LOG_TAIL_BYTES), StandardCharsets.UTF_8);
		} catch (java.io.IOException err) {
			return "Could not read the isolated test log: " + err;
		}
	}

	public static void main(String[] args) {
		int status;
		try {
			assertEquals(2, args.length);
			assertTrue(java.awt.GraphicsEnvironment.isHeadless());
			assertSame(new InMemoryPreferencesFactory().userRoot(), Preferences.userRoot());
			var scenario = Scenario.valueOf(args[0]);
			var test = new StandaloneMpoChooserReplacementTest();
			test.root = Path.of(args[1]).toRealPath();
			assertTrue(Files.isSameFile(test.root, Path.of(".")));
			switch (scenario) {
				case COPY_ID_REFUSAL -> test.exerciseCopyIdRefusal(false, false);
				case COPY_ID_LAUNCH_REFUSAL -> test.exerciseCopyIdRefusal(true, false);
				case COPY_ID_AMBIGUOUS_LABEL -> test.exerciseCopyIdRefusal(false, true);
				case DECLINE -> test.exerciseRefusedReplacement(Alert.NO_OPTION, false);
				case DECLINE_LAUNCH -> test.exerciseRefusedReplacement(Alert.NO_OPTION, true);
				case DISMISS -> test.exerciseRefusedReplacement(Alert.CLOSED_OPTION, false);
				case CANCEL_CLOSE -> test.exerciseRefusedReplacement(Alert.YES_OPTION, false);
				case CANCEL_CLOSE_LAUNCH -> test.exerciseRefusedReplacement(Alert.YES_OPTION, true);
				case ACCEPT -> test.exerciseAcceptedReplacement();
				case ACCEPT_SAVING -> test.exerciseReplacementOfAChangedDocument(Alert.YES_OPTION);
				case ACCEPT_UNSAVED -> test.exerciseReplacementOfAChangedDocument(Alert.NO_OPTION);
				case LATE_INPUT -> test.exerciseLateInput(false);
				case LATE_INPUT_LAUNCH -> test.exerciseLateInput(true);
				case CACHED_FILE -> test.exerciseReentrantOccupancy(true);
				case CACHED_SIDECAR -> test.exerciseReentrantOccupancy(false);
				case ATTACH_MISS -> test.exerciseExactAttachMiss();
				case ISOLATION -> test.exerciseFixtureIsolation();
				case TASK_SHEET_SPLIT -> test.exerciseTaskSheetSplitExit();
				case VISIBLE_GANTT_ESCAPE -> test.exerciseVisibleGanttEscapePriority();
				case DOCUMENT_ESCAPE_OWNER -> test.exerciseDocumentEscapeOwnership();
				case BOTTOM_USAGE_EDITOR -> test.exerciseBottomUsageEditor(false);
				case BOTTOM_TIME_EDITOR -> test.exerciseBottomUsageEditor(true);
				case DISPOSED_ESCAPE_MANAGER -> test.exerciseDisposedEscapeManager();
			}
			System.out.println(childReceipt(scenario, ProcessHandle.current().pid()));
			status = 0;
		} catch (Throwable failure) {
			failure.printStackTrace();
			status = 1;
		}
		// Graphics and recovery have JVM-wide workers; fixture assertions and cleanup
		// have finished when this dedicated process is allowed to exit.
		System.exit(status);
	}

	@Test
	void taskSheetRetiresTheHiddenSplitWithoutConsumingItsFormatPainterEscape() throws Exception {
		runInOwnJvm(Scenario.TASK_SHEET_SPLIT);
	}

	private void exerciseTaskSheetSplitExit() throws Exception {
		try (var fixture = new Fixture(root)) {
			Path source = root.resolve("Switch to Task Sheet.mpo");
			fixture.writeSeed(source, "Ordinary Task Sheet view", "First task");
			var archive = fixture.anchor(source);
			fixture.open(source);
			fixture.settle(() -> fixture.desktop.wasPublished(source));
			var document = fixture.desktop.getCurrentFrame();
			var project = document.getProject();
			SwingUtilities.invokeAndWait(() -> {
				var task = project.getTaskOutlineIterator().next();
				var undo = project.getUndoController();
				var editsBefore = undo.getEditNames();
				var undoBefore = undo.getUndoNames(50);
				var redoBefore = undo.getRedoNames(50);
				boolean dirtyBefore = project.needsSaving();
				document.activateGanttView();
				var view = document.getGanttView();
				var chart = view.getGantt();
				assertTrue(view.getRightScrollPane().isVisible());
				assertTrue(chart.getInteractor().setSplitMode());
				assertTrue(chart.getInteractor().isSplitMode());

				// The view transition must retire Split even before a permanent
				// focus change is delivered (the ribbon button may keep focus).
				document.activateTaskSheetView();
				assertSame(view, document.getActiveTopView());
				assertFalse(view.getRightScrollPane().isVisible());
				assertFalse(chart.getInteractor().isSplitMode(), "a hidden chart must not keep Split armed");
				assertEquals(Cursor.DEFAULT_CURSOR, chart.getCursor().getType());

				var sheet = document.getActiveSpreadSheet();
				int row = -1;
				for (int i = 0; i < sheet.getRowCount(); i++) {
					var node = sheet.getNodeAtViewRow(i);
					if (node != null && node.getImpl() == task) {
						row = i;
						break;
					}
				}
				assertTrue(row >= 0);
				sheet.changeSelection(row, 0, false, false);
				var painter = document.getMenuManager().getActionFromId("RibbonFormatPainter");
				document.startOrPromoteFormatPainter();
				assertEquals(Boolean.TRUE, painter.getValue(Action.SELECTED_KEY));
				var host = escapeHost(fixture, document);
				pressWindowEscape(host);
				assertEquals(Boolean.FALSE, painter.getValue(Action.SELECTED_KEY));

				document.activateGanttView();
				assertSame(chart, view.getGantt());
				assertTrue(view.getRightScrollPane().isVisible());
				assertFalse(chart.getInteractor().isSplitMode(), "returning to the same chart must not rearm Split");
				assertTrue(chart.getInteractor().setSplitMode());
				pressWindowEscape(host);
				assertFalse(chart.getInteractor().isSplitMode(), "the document Escape must still cancel visible Split");
				assertEquals(Cursor.DEFAULT_CURSOR, chart.getCursor().getType());
				assertEquals("First task", task.getName());
				assertEquals(editsBefore, undo.getEditNames());
				assertEquals(undoBefore, undo.getUndoNames(50));
				assertEquals(redoBefore, undo.getRedoNames(50));
				assertEquals(dirtyBefore, project.needsSaving());
			});
			archive.assertUnchanged();
		}
	}

	@Test
	void visibleGanttEscapeCancelsAnExactEditorThenSplitThenPainter() throws Exception {
		runInOwnJvm(Scenario.VISIBLE_GANTT_ESCAPE);
	}

	private void exerciseVisibleGanttEscapePriority() throws Exception {
		try (var fixture = new Fixture(root)) {
			Path source = root.resolve("Gantt Escape priorities.mpo");
			fixture.writeSeed(source, "Escape priorities", "Original task");
			var archive = fixture.anchor(source);
			fixture.open(source);
			fixture.settle(() -> fixture.desktop.wasPublished(source));
			var document = fixture.desktop.getCurrentFrame();
			var project = document.getProject();
			SwingUtilities.invokeAndWait(() -> {
				JRootPane host = escapeHost(fixture, document);
				document.activateGanttView();
				var chart = document.getGanttView().getGantt();
				var split = chart.getInteractor();
				var task = project.getTaskOutlineIterator().next();
				var sheet = document.getActiveSpreadSheet();
				var model = (SpreadSheetModel) sheet.getModel();
				int row = -1, column = -1;
				for (int i = 0; i < sheet.getRowCount(); i++)
					if (sheet.getNodeAtViewRow(i) != null && sheet.getNodeAtViewRow(i).getImpl() == task) row = i;
				for (int i = 0; i < model.getColumnCount(); i++)
					if (model.getFieldInColumn(i) != null && model.getFieldInColumn(i).isNameField())
						column = sheet.convertColumnIndexToView(i);
				assertTrue(row >= 0 && column >= 0);
				sheet.changeSelection(row, column, false, false);
				var painter = document.getMenuManager().getActionFromId("RibbonFormatPainter");
				var undo = project.getUndoController();
				var edits = undo.getEditNames();
				var undoNames = undo.getUndoNames(50);
				var redoNames = undo.getRedoNames(50);
				boolean dirty = project.needsSaving();
				document.startOrPromoteFormatPainter();
				assertEquals(Boolean.TRUE, painter.getValue(Action.SELECTED_KEY));
				assertTrue(sheet.editCellAt(row, column));
				var editor = textEditor(sheet.getEditorComponent());
				assertNotNull(editor, "the actual Name editor must expose its text field");
				editor.setText("Must not persist");
				assertTrue(split.setSplitMode());
				assertTrue(sheet.isEditing() && split.isSplitMode(), "force same EDT turn before any permanent focus change");

				pressWindowEscape(host);
				assertFalse(sheet.isEditing(), "the exact live editor owns the first fallback Escape");
				assertTrue(split.isSplitMode(), "editor cancellation must not also retire Split");
				assertEquals(Boolean.TRUE, painter.getValue(Action.SELECTED_KEY));

				pressWindowEscape(host);
				assertFalse(split.isSplitMode(), "the owning root must cancel the displayed chart before format painter");
				assertEquals(Cursor.DEFAULT_CURSOR, chart.getCursor().getType());
				assertEquals(Boolean.TRUE, painter.getValue(Action.SELECTED_KEY), "one Escape must not cancel two modes");
				pressWindowEscape(host);
				assertEquals(Boolean.FALSE, painter.getValue(Action.SELECTED_KEY));
				assertEquals("Original task", task.getName());
				assertEquals(edits, undo.getEditNames());
				assertEquals(undoNames, undo.getUndoNames(50));
				assertEquals(redoNames, undo.getRedoNames(50));
				assertEquals(dirty, project.needsSaving());

				document.activateTrackingGanttView();
				assertSame(chart, document.getGanttView().getGantt());
				assertTrue(split.setSplitMode());
				pressWindowEscape(host);
				assertFalse(split.isSplitMode(), "Tracking Gantt retains the same chart Escape operation");
				assertTrue(split.setSplitMode());
				document.activateResourceView();
				assertFalse(split.isSplitMode(), "leaving the actual Gantt top view retires its no-longer-visible tool");
				document.activateGanttView();
				assertFalse(split.isSplitMode(), "no stale chart mode may reappear");
			});
			archive.assertUnchanged();
		}
	}

	@Test
	void documentEscapeRejectsOtherRootsAndLeavesAnOwnedOverlayInCharge() throws Exception {
		runInOwnJvm(Scenario.DOCUMENT_ESCAPE_OWNER);
	}

	private void exerciseDocumentEscapeOwnership() throws Exception {
		try (var fixture = new Fixture(root)) {
			Path first = root.resolve("Root A.mpo");
			Path second = root.resolve("Root B.mpo");
			fixture.writeSeed(first, "First root", "First task");
			fixture.writeSeed(second, "Second root", "Second task");
			var archiveA = fixture.anchor(first);
			var archiveB = fixture.anchor(second);
			fixture.open(first);
			fixture.settle(() -> fixture.desktop.wasPublished(first));
			var a = fixture.desktop.getCurrentFrame();
			fixture.open(second);
			fixture.settle(() -> fixture.desktop.wasPublished(second));
			var b = fixture.desktop.getCurrentFrame();
			assertNotSame(a, b);
			SwingUtilities.invokeAndWait(() -> {
				JRootPane rootA = escapeHost(fixture, a);
				JRootPane rootB = escapeHost(fixture, b);
				assertSame(b, fixture.desktop.getCurrentFrame());
				b.activateGanttView();
				var split = b.getGanttView().getGantt().getInteractor();
				assertTrue(split.setSplitMode());
				pressWindowEscape(rootA);
				assertTrue(split.isSplitMode(), "another native root must not drive the active-but-foreign document");

				var overlay = new JPanel();
				rootB.getLayeredPane().add(overlay, JLayeredPane.MODAL_LAYER);
				pressWindowEscape(rootB);
				assertTrue(split.isSplitMode(), "the document fallback is unavailable under a modal-layer overlay");
				rootB.getLayeredPane().remove(overlay);
				pressWindowEscape(rootB);
				assertFalse(split.isSplitMode(), "the exact originating active root owns the displayed chart action");
				assertNotSame(a.getProject(), b.getProject());
			});
			archiveA.assertUnchanged();
			archiveB.assertUnchanged();
		}
	}

	@Test
	void focusedBottomUsageNameEditorCancelsBeforeGanttSplit() throws Exception {
		runInOwnJvm(Scenario.BOTTOM_USAGE_EDITOR);
	}

	@Test
	void focusedBottomTimePhasedWorkEditorCancelsBeforeGanttSplit() throws Exception {
		runInOwnJvm(Scenario.BOTTOM_TIME_EDITOR);
	}

	private void exerciseBottomUsageEditor(boolean timePhased) throws Exception {
		try (var fixture = new Fixture(root)) {
			Path source = root.resolve("Usage editor.mpo");
			fixture.writeSeed(source, "Usage editor", "Original task", project -> {
				var task = assertInstanceOf(NormalTask.class, project.getTaskOutlineIterator().next());
				var resource = project.getResourcePool().createScriptedResource();
				resource.setName("Engineer");
				assertNotNull(AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, project));
			});
			var archive = fixture.anchor(source);
			fixture.open(source);
			fixture.settle(() -> fixture.desktop.wasPublished(source));
			var document = fixture.desktop.getCurrentFrame();
			var project = document.getProject();
			SwingUtilities.invokeAndWait(() -> {
				JRootPane host = escapeHost(fixture, document);
				document.activateGanttView();
				var task = project.getTaskOutlineIterator().next();
				var assignment = assertInstanceOf(Assignment.class, assertInstanceOf(NormalTask.class, task).getAssignments().getFirst());
				var top = document.getTopSpreadSheet();
				for (int row = 0; row < top.getRowCount(); row++)
					if (top.getNodeAtViewRow(row) != null && top.getNodeAtViewRow(row).getImpl() == task) {
						top.setRowSelectionInterval(row, row);
						break;
					}
				var usage = document.getTaskUsageView();
				document.activateBottomView(usage, MenuActionConstants.ACTION_TASK_USAGE);
				assertSame(top, document.getActiveSpreadSheet(), "the older active getter still returns the top Gantt sheet");
				CommonSpreadSheet lower = timePhased ? usage.getTimeSpreadSheet() : usage.getSpreadSheet();
				assertSame(host, SwingUtilities.getRootPane(lower));
				int row = -1, col = -1;
				if (timePhased) {
					var tm = (TimeSpreadSheetModel) lower.getModel();
					for (int i = 0; i < lower.getRowCount() && row < 0; i++) {
						Node node = SpreadSheetUtils.getNodeInRow(i, tm.getRowMultiple(), tm.getCache());
						if (node != null && node.getImpl() == assignment && "Field.work".equals(tm.getFieldInRow(i).getId()))
							for (int j = 1; j < lower.getColumnCount(); j++)
								if (lower.isCellEditable(i, j)) { row = i; col = j; break; }
					}
				} else {
					var model = (SpreadSheetModel) lower.getModel();
					for (int i = 0; i < lower.getRowCount(); i++)
						if (usage.getSpreadSheet().getNodeAtViewRow(i) != null
								&& usage.getSpreadSheet().getNodeAtViewRow(i).getImpl() == task) row = i;
					for (int i = 0; i < model.getColumnCount(); i++)
						if (model.getFieldInColumn(i) != null && model.getFieldInColumn(i).isNameField())
							col = lower.convertColumnIndexToView(i);
				}
				assertTrue(row >= 0 && col >= 0, "fixture requires a real editable task or assignment cell");
				var undo = project.getUndoController();
				var edits = undo.getEditNames();
				var undoNames = undo.getUndoNames(50);
				var redoNames = undo.getRedoNames(50);
				boolean dirty = project.needsSaving();
				long work = assignment.getWork(null);
				var cell = lower.getValueAt(row, col);
				lower.changeSelection(row, col, false, false);
				assertTrue(lower.editCellAt(row, col));
				var editor = textEditor(lower.getEditorComponent());
				assertNotNull(editor, "fixture needs a live text field inside the actual table editor");
				editor.setText(timePhased ? "17" : "Must not persist");
				var split = document.getGanttView().getGantt().getInteractor();
				withCapturedFocus(lookup -> {
					assertTrue(split.setSplitMode());
					lookup.set(editor);
					pressWindowEscape(host);
					assertFalse(lower.isEditing(), "exact focused lower editor owns Escape even with Gantt above");
					assertTrue(split.isSplitMode(), "lower editor cancellation must not also retire the Gantt tool");
					lookup.set(null);
					pressWindowEscape(host);
					assertFalse(split.isSplitMode());
				});
				assertEquals("Original task", task.getName());
				assertEquals(work, assignment.getWork(null));
				assertEquals(cell, lower.getValueAt(row, col));
				assertEquals(edits, undo.getEditNames());
				assertEquals(undoNames, undo.getUndoNames(50));
				assertEquals(redoNames, undo.getRedoNames(50));
				assertEquals(dirty, project.needsSaving());
			});
			archive.assertUnchanged();
		}
	}

	private static void withCapturedFocus(java.util.function.Consumer<AtomicReference<Component>> exercise) {
		// Only this isolated headless JVM's AWT focus lookup is substituted;
		// the exact editor Component and root Action are production Swing objects.
		var previous = KeyboardFocusManager.getCurrentKeyboardFocusManager();
		var lookup = new AtomicReference<Component>();
		var captured = new DefaultKeyboardFocusManager() {
			@Override public Component getFocusOwner() { return lookup.get(); }
		};
		KeyboardFocusManager.setCurrentKeyboardFocusManager(captured);
		try {
			exercise.accept(lookup);
		} finally {
			KeyboardFocusManager.setCurrentKeyboardFocusManager(previous);
		}
	}

	@Test
	void closingOrInactiveManagerCannotRetireSplitThroughARetainedRoot() throws Exception {
		runInOwnJvm(Scenario.DISPOSED_ESCAPE_MANAGER);
	}

	private void exerciseDisposedEscapeManager() throws Exception {
		try (var fixture = new Fixture(root)) {
			Path source = root.resolve("Stale Escape root.mpo");
			fixture.writeSeed(source, "Stale root", "Original task");
			var archive = fixture.anchor(source);
			fixture.open(source);
			fixture.settle(() -> fixture.desktop.wasPublished(source));
			var document = fixture.desktop.getCurrentFrame();
			SwingUtilities.invokeAndWait(() -> {
				var host = escapeHost(fixture, document);
				document.activateGanttView();
				var split = document.getGanttView().getGantt().getInteractor();
				assertTrue(split.setSplitMode());
				try {
					// Hold the owner at cleanup admission, while its old root, active
					// document and registration are still present. No real teardown is interrupted.
					Field closing = field(GraphicManager.class, "cleanedUp");
					closing.setBoolean(fixture.desktop, true);
					try {
						pressWindowEscape(host);
						assertTrue(split.isSplitMode(), "a manager already closing cannot act through the retained root");
					} finally {
						closing.setBoolean(fixture.desktop, false);
					}
					var manager = fixture.desktop.getFrameManager();
					Field container = field(DefaultFrameManager.class, "container");
					Object liveContainer = container.get(manager);
					container.set(manager, null);
					try {
						assertFalse(manager.isActive());
						pressWindowEscape(host);
						assertTrue(split.isSplitMode(), "an inactive workspace cannot act through the retained root");
					} finally {
						container.set(manager, liveContainer);
					}
					pressWindowEscape(host);
					assertFalse(split.isSplitMode(), "the same still-live, eligible root can retire its chart");
				} catch (ReflectiveOperationException failure) {
					throw new AssertionError(failure);
				}
			});
			archive.assertUnchanged();
		}
	}

	private static JTextComponent textEditor(java.awt.Component component) {
		if (component instanceof JTextComponent text) return text;
		if (component instanceof java.awt.Container container)
			for (var child : container.getComponents()) {
				var found = textEditor(child);
				if (found != null) return found;
			}
		return null;
	}

	private static JRootPane escapeHost(Fixture fixture, DocumentFrame document) {
		var host = new JInternalFrame();
		host.getContentPane().add(document);
		fixture.desktop.installDocumentShortcuts(host);
		assertSame(host.getRootPane(), SwingUtilities.getRootPane(document), "fixture must use the document's own root");
		return host.getRootPane();
	}

	private static void pressWindowEscape(JComponent target) {
		var key = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
		Object binding = target.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(key);
		assertNotNull(binding, "the existing physical window-level key map must own Escape");
		assertTrue(SwingUtilities.notifyAction(target.getActionMap().get(binding), key,
			new KeyEvent(target, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_ESCAPE,
				KeyEvent.CHAR_UNDEFINED), target, 0), "Escape must reach an enabled action");
	}

	@Test
	void graphicManagerOriginalOpenRefusesDifferentOwnerAfterActualApplicationSaveAs() throws Exception {
		runInOwnJvm(Scenario.COPY_ID_REFUSAL);
	}

	@Test
	void launchQueueIdentifiesTheBlockingSaveAsCopyAndCanReopenTheOriginalAfterClose() throws Exception {
		runInOwnJvm(Scenario.COPY_ID_LAUNCH_REFUSAL);
	}

	@Test
	void sameFileNamesDoNotExposeTheOtherDirectoryOrMisidentifyTheOpenProject() throws Exception {
		runInOwnJvm(Scenario.COPY_ID_AMBIGUOUS_LABEL);
	}

	private void exerciseCopyIdRefusal(boolean launchQueue, boolean sameLabel) throws Exception {
		try (var fixture = new Fixture(root)) {
			Path original = root.resolve("Original.mpo");
			Path privateFolder = Files.createDirectory(root.resolve("Other document folder"));
			Path copy = privateFolder.resolve(sameLabel ? original.getFileName().toString() : "Copy.mpo");
			Path unrelated = root.resolve("Other.mpo");
			fixture.writeSeed(original, "Same native project", "original in saved archive");
			fixture.writeSeed(unrelated, "Completely different project", "unrelated task");
			byte[] originalBefore = Files.readAllBytes(original);
			var originalTime = Files.getLastModifiedTime(original);
			long originalPathId = fixture.local.registerProjectFile(original.toString());
			assertTrue(originalPathId > 0);

			fixture.request(launchQueue, original);
			fixture.settle(() -> fixture.desktop.frames().size() == 1);
			Project live = fixture.desktop.frames().getFirst().getProject();
			assertEquals(originalPathId, live.getUniqueId());
			assertEquals("original in saved archive", live.getTaskOutlineIterator().next().getName());
			assertSame(live, fixture.factory.findFromId(originalPathId));
			var frame = fixture.desktop.frames().getFirst();

			SwingUtilities.invokeAndWait(() -> {
				var task = live.getTaskOutlineIterator().next();
				task.setName("copy persisted edit");
				task.setDirty(true);
				live.setGroupDirty(true);
			});
			fixture.saveAsWithApplicationWorkflow(live, copy);
			long copyPathId = fixture.local.registerProjectFile(copy.toString());
			assertNotEquals(originalPathId, copyPathId, "distinct paths do not collide in this fixture");
			assertEquals(originalPathId, live.getUniqueId(), "ordinary Save As keeps the loaded model numeric ID");
			assertEquals(OpenProjectFileIdentity.capture(copy.toString()), live.getOpenedFileIdentity());
			assertEquals(copy.toString(), live.getFileName());
			assertFalse(live.needsSaving());
			assertSame(live, fixture.factory.findFromId(originalPathId));
			assertNull(fixture.factory.findFromId(copyPathId));
			byte[] copyBefore = Files.readAllBytes(copy);
			var copyTime = Files.getLastModifiedTime(copy);
			var oldArchive = new ProjectMergeService().loadExternalProjectResult(original.toString());
			var copyArchive = new ProjectMergeService().loadExternalProjectResult(copy.toString());
			assertTrue(oldArchive.isSuccess() && copyArchive.isSuccess());
			assertEquals(originalPathId, oldArchive.getProject().getUniqueId());
			assertEquals(originalPathId, copyArchive.getProject().getUniqueId(),
				"both real MPOs hold the same persisted numeric ID");
			assertEquals("original in saved archive", oldArchive.getProject().getTaskOutlineIterator().next().getName());
			assertEquals("copy persisted edit", copyArchive.getProject().getTaskOutlineIterator().next().getName());

			SwingUtilities.invokeAndWait(() -> {
				var task = live.getTaskOutlineIterator().next();
				var sheet = frame.getTopSpreadSheet();
				var model = (SpreadSheetModel) sheet.getModel();
				int row = sheet.taskNodeToViewRow(live.getTaskModel().search(task));
				int column = -1;
				for (int i = 0; i < model.getColumnCount(); i++) {
					var field = model.getFieldInColumn(i);
					if (field != null && field.isNameField()) column = sheet.convertColumnIndexToView(i);
				}
				assertTrue(row >= 0 && column >= 0 && sheet.isCellEditable(row, column));
				sheet.setValueAt("unsaved copy-only edit", row, column);
				assertEquals("unsaved copy-only edit", task.getName());
				assertFalse(live.getUndoController().getUndoNames(1).isEmpty(), "real grid edit must be undoable");
			});
			int prompts = fixture.alerts.confirmations.get();
			int activates = fixture.desktop.activations.get();
			fixture.request(launchQueue, copy);
			fixture.await(() -> fixture.desktop.activations.get() > activates);
			assertSame(frame, fixture.desktop.getCurrentFrame(), "verified copy file reuses the exact current frame");
			assertEquals(1, fixture.desktop.frames().size());

			if (sameLabel) {
				// Microsoft Project keeps one window per file name: the duplicate-name prompt
				// asks before anything replaces the open copy. Declining keeps the copy.
				fixture.alerts.replies.add(Alert.NO_OPTION);
				fixture.request(launchQueue, original);
				fixture.await(() -> fixture.alerts.confirmations.get() == prompts + 1);
				fixture.settle(() -> fixture.alerts.replies.isEmpty());
				assertEquals(List.of(live), fixture.openProjects());
				assertSame(frame, fixture.desktop.getCurrentFrame());
			} else {
				// Issue #2226: the original is a separate document beside its Save As copy.
				fixture.request(launchQueue, original);
				fixture.settle(() -> fixture.desktop.frames().size() == 2);
				assertEquals(prompts, fixture.alerts.confirmations.get(), "different file names are not the same document");
				Project reopened = fixture.desktop.getCurrentFrame().getProject();
				assertNotSame(live, reopened);
				assertNotEquals(originalPathId, reopened.getUniqueId(), "the copy keeps its runtime ID");
				assertEquals(OpenProjectFileIdentity.capture(original.toString()), reopened.getOpenedFileIdentity());
				assertEquals("original in saved archive", reopened.getTaskOutlineIterator().next().getName());
				assertFalse(reopened.needsSaving());
				var originalFrame = fixture.desktop.getCurrentFrame();
				int beforeReuse = fixture.desktop.activations.get();
				fixture.request(launchQueue, copy);
				fixture.await(() -> fixture.desktop.activations.get() > beforeReuse);
				assertSame(frame, fixture.desktop.getCurrentFrame(), "the copy reuses its own window");
				int beforeOriginal = fixture.desktop.activations.get();
				fixture.request(launchQueue, original);
				fixture.await(() -> fixture.desktop.activations.get() > beforeOriginal);
				assertSame(originalFrame, fixture.desktop.getCurrentFrame(), "the original reuses its own window");
				assertEquals(2, fixture.desktop.frames().size());
			}
			assertTrue(fixture.alerts.lastError.get() == null, () -> "no open error: " + fixture.alerts.lastError.get());
			assertSame(frame, fixture.desktop.getFrameForProject(live));
			assertTrue(live.needsSaving());
			assertEquals("unsaved copy-only edit", live.getTaskOutlineIterator().next().getName());
			assertEquals(copy.toString(), live.getFileName());
			assertEquals(originalPathId, live.getUniqueId());
			assertArrayEquals(originalBefore, Files.readAllBytes(original));
			assertEquals(originalTime, Files.getLastModifiedTime(original));
			assertArrayEquals(copyBefore, Files.readAllBytes(copy));
			assertEquals(copyTime, Files.getLastModifiedTime(copy));
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {Alert.NO_OPTION, Alert.CLOSED_OPTION, Alert.YES_OPTION})
	void declinedReplacementRetainsTheOriginalAndAdvancesTheChooserBatch(int answer) throws Exception {
		runInOwnJvm(switch (answer) {
			case Alert.NO_OPTION -> Scenario.DECLINE;
			case Alert.CLOSED_OPTION -> Scenario.DISMISS;
			case Alert.YES_OPTION -> Scenario.CANCEL_CLOSE;
			default -> throw new AssertionError("unexpected confirmation: " + answer);
		});
	}

	/** Issue #3516: a dropped or launched file followed another path, which showed a document nobody owned. */
	@Test
	void declinedReplacementOfADroppedFileDoesNotShowIt() throws Exception {
		runInOwnJvm(Scenario.DECLINE_LAUNCH);
	}

	/** Issue #3525: "Cancel" at the save prompt has the same result for a dropped or launched file as for File/Open. */
	@Test
	void cancellingTheSavePromptForADroppedFileDoesNotShowIt() throws Exception {
		runInOwnJvm(Scenario.CANCEL_CLOSE_LAUNCH);
	}

	private void exerciseRefusedReplacement(int answer, boolean launchQueue) throws Exception {
		try (var fixture = new Fixture(root)) {
			var pair = fixture.sameNamePair();
			Path other = root.resolve("Unrelated.mpo");
			fixture.writeSeed(other, "Unrelated", "other task");
			var original = fixture.openFirst(pair);
			var frame = fixture.desktop.frames().getFirst();
			var session = original.getCollaborationSession();
			var pool = original.getResourcePool();
			var binding = original.getOpenedFileIdentity();
			SwingUtilities.invokeAndWait(() -> {
				var task = original.getTaskOutlineIterator().next();
				task.setName("unsaved original");
				task.setDirty(true);
				original.setGroupDirty(true);
			});
			fixture.alerts.replies.add(answer);
			if (answer == Alert.YES_OPTION) fixture.alerts.replies.add(Alert.CANCEL_OPTION);
			if (launchQueue) SwingUtilities.invokeAndWait(() -> fixture.desktop.openLocalProjectsSequentially(
				new String[] { pair.right.file.toString(), other.toString() }));
			else fixture.open(pair.right.file, other);
			fixture.settle(() -> fixture.desktop.wasPublished(other));
			assertEquals(answer == Alert.YES_OPTION ? 2 : 1, fixture.alerts.confirmations.get());
			assertTrue(fixture.alerts.replies.isEmpty());
			fixture.assertRefused(pair, original);
			assertSame(frame, fixture.desktop.getFrameForProject(original));
			assertSame(session, original.getCollaborationSession());
			assertSame(pool, original.getResourcePool());
			assertEquals(binding, original.getOpenedFileIdentity());
			assertTrue(original.needsSaving());
			assertEquals("unsaved original", original.getTaskOutlineIterator().next().getName());
			assertEquals("other task", fixture.desktop.getCurrentFrame().getProject().getTaskOutlineIterator().next().getName());
			assertEquals(2, fixture.desktop.frames().size());
			if (answer == Alert.NO_OPTION) fixture.assertOnlyOwnerRecovers(original);
		}
	}

	@Test
	void acceptedReplacementRetainsTheQueuedCloseAndPublishesTheAttachedNewOwner() throws Exception {
		runInOwnJvm(Scenario.ACCEPT);
	}

	private void exerciseAcceptedReplacement() throws Exception {
		try (var fixture = new Fixture(root)) {
			var pair = fixture.sameNamePair();
			var oldOwner = fixture.openFirst(pair);
			fixture.alerts.replies.add(Alert.YES_OPTION);
			fixture.open(pair.right.file);
			fixture.settle(() -> fixture.factory.findFromId(pair.right.id) != null);
			var newOwner = fixture.factory.findFromId(pair.right.id);
			assertNull(fixture.factory.findFromId(pair.left.id));
			assertNotSame(oldOwner, newOwner);
			assertEquals(1, fixture.openProjects().size());
			assertSame(newOwner, fixture.openProjects().getFirst());
			assertSame(newOwner, fixture.desktop.getCurrentFrame().getProject());
			assertEquals("right task", newOwner.getTaskOutlineIterator().next().getName());
			assertEquals(1, fixture.desktop.frames().size());
			assertEquals(1, fixture.alerts.confirmations.get());
			assertNull(fixture.alerts.lastError.get());
			assertTrue(fixture.recentlyOpened(pair.right.file));
			var frame = fixture.desktop.getCurrentFrame();
			int activations = fixture.desktop.activations.get();
			fixture.open(pair.right.file);
			fixture.settle(() -> fixture.desktop.activations.get() > activations);
			assertSame(frame, fixture.desktop.getCurrentFrame());
			assertEquals(1, fixture.desktop.frames().size());
			assertEquals(1, fixture.alerts.confirmations.get());
			pair.assertUnchanged();
		}
	}

	/** Issue #3525: "Yes" and "No" at the save prompt go on with the replacement; only "Yes" writes the changes. */
	@ParameterizedTest
	@ValueSource(ints = {Alert.YES_OPTION, Alert.NO_OPTION})
	void answeringTheSavePromptReplacesTheChangedDocument(int answer) throws Exception {
		runInOwnJvm(answer == Alert.YES_OPTION ? Scenario.ACCEPT_SAVING : Scenario.ACCEPT_UNSAVED);
	}

	private void exerciseReplacementOfAChangedDocument(int answer) throws Exception {
		try (var fixture = new Fixture(root)) {
			var pair = fixture.sameNamePair();
			var original = fixture.openFirst(pair);
			SwingUtilities.invokeAndWait(() -> {
				var task = original.getTaskOutlineIterator().next();
				task.setName("changed original");
				task.setDirty(true);
				original.setGroupDirty(true);
			});
			fixture.alerts.replies.addAll(List.of(Alert.YES_OPTION, answer));
			fixture.request(true, pair.right.file);
			fixture.settle(() -> fixture.factory.findFromId(pair.right.id) != null
				&& fixture.factory.findFromId(pair.left.id) == null);
			assertEquals(2, fixture.alerts.confirmations.get());
			assertNull(fixture.alerts.lastError.get());
			var opened = fixture.factory.findFromId(pair.right.id);
			assertEquals(1, fixture.openProjects().size());
			assertSame(opened, fixture.openProjects().getFirst());
			assertEquals(1, fixture.desktop.frames().size());
			assertSame(opened, fixture.desktop.getCurrentFrame().getProject());
			pair.right.assertUnchanged();
			if (answer == Alert.NO_OPTION) pair.left.assertUnchanged();
			else assertFalse(java.util.Arrays.equals(pair.left.bytes, Files.readAllBytes(pair.left.file)),
				"\"Yes\" must save the replaced document");
		}
	}

	/** Issue #3528: the window of the replaced document takes input until its queued close runs. */
	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void inputTypedBeforeTheQueuedCloseKeepsTheOriginalBesideTheOpenedFile(boolean launchQueue) throws Exception {
		runInOwnJvm(launchQueue ? Scenario.LATE_INPUT_LAUNCH : Scenario.LATE_INPUT);
	}

	private void exerciseLateInput(boolean launchQueue) throws Exception {
		try (var fixture = new Fixture(root)) {
			var pair = fixture.sameNamePair();
			var original = fixture.openFirst(pair);
			var frame = fixture.desktop.frames().getFirst();
			var session = original.getCollaborationSession();
			var name = SwingUiDispatcher.callAndWait(() -> {
				frame.activateGanttView();
				var sheet = frame.getTopSpreadSheet();
				int row = sheet.taskNodeToViewRow(original.getTaskModel().search(original.getTaskOutlineIterator().next()));
				sheet.setRowSelectionInterval(row, row);
				frame.toggleInformationPane();
				return UiComponentWalker.flatten(frame).stream().filter(c -> "informationPane.name".equals(c.getName()))
					.map(JTextComponent.class::cast).findFirst().orElseThrow();
			});
			assertEquals("left task", name.getText());
			// The new document is published after the user agreed and before the close can run.
			fixture.factory.getPortfolio().addObjectListener(event -> {
				if (event.isCreate() && event.getObject() instanceof Project opened && opened != original) name.setText("Late");
			});
			fixture.alerts.replies.add(Alert.YES_OPTION);
			fixture.request(launchQueue, pair.right.file);
			fixture.settle(() -> fixture.desktop.wasPublished(pair.right.file));
			assertEquals(1, fixture.alerts.confirmations.get());
			assertNull(fixture.alerts.lastError.get());
			assertSame(original, fixture.factory.findFromId(pair.left.id), "the late input must keep the original open");
			assertSame(frame, fixture.desktop.getFrameForProject(original));
			assertEquals("Late", name.getText());
			assertSame(session, original.getCollaborationSession());
			fixture.await(() -> !fixture.factory.hasPendingClose(original));
			var opened = fixture.factory.findFromId(pair.right.id);
			assertNotNull(opened);
			assertNotNull(fixture.desktop.getFrameForProject(opened));
			assertEquals(2, fixture.openProjects().size());
			assertEquals(2, fixture.desktop.frames().size());
			pair.assertUnchanged();
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void takingACachedFileOrSidecarBindingDuringReplacementConsentKeepsBothExistingOwners(boolean sameFile)
			throws Exception {
		runInOwnJvm(sameFile ? Scenario.CACHED_FILE : Scenario.CACHED_SIDECAR);
	}

	private void exerciseReentrantOccupancy(boolean sameFile) throws Exception {
		try (var fixture = new Fixture(root)) {
			var pair = fixture.sameNamePair();
			Path peerFile = root.resolve("Already open peer.mpo");
			fixture.writeSeed(peerFile, "Existing differently named peer", "independent peer task");
			var peerAnchor = fixture.anchor(peerFile);
			var original = fixture.openFirst(pair);
			fixture.open(peerFile);
			fixture.settle(() -> fixture.desktop.wasPublished(peerFile));
			var peer = fixture.factory.findFromId(peerAnchor.id);
			assertNotNull(peer);
			var peerFrame = fixture.desktop.getFrameForProject(peer);
			var peerSession = peer.getCollaborationSession();
			assertNotNull(peerFrame);
			assertNotNull(peerSession);
			var oldSession = original.getCollaborationSession();
			var existingIdentity = peer.getOpenedFileIdentity();
			var existingSidecar = peer.getOpenedSelectedSidecarIdentity();
			var incoming = OpenProjectFileIdentity.capture(pair.right.file.toString());
			var incomingSidecar = SelectedSidecarIdentity.capture(
				CollaborationMetadataStore.buildSidecarFile(pair.right.file.toFile()).getAbsolutePath());
			assertNotNull(incoming);
			assertNotNull(incomingSidecar);
			assertNotEquals(incoming, existingIdentity);
			assertFalse(incomingSidecar.matches(existingSidecar));
			fixture.alerts.replies.add(Alert.YES_OPTION);
			// Model reentrant work without another save. No file or sidecar is changed.
			fixture.alerts.onConfirm.set(() -> peer.setOpenedFileIdentity(
				sameFile ? incoming : existingIdentity, sameFile ? existingSidecar : incomingSidecar));
			fixture.open(pair.right.file);
			fixture.settle(() -> fixture.alerts.confirmations.get() == 1);
			assertNull(fixture.alerts.lastError.get());
			assertNull(fixture.factory.findFromId(pair.right.id));
			assertFalse(fixture.desktop.wasPublished(pair.right.file));
			assertFalse(fixture.recentlyOpened(pair.right.file));
			assertEquals(2, fixture.desktop.frames().size());
			assertSame(original, fixture.factory.findFromId(pair.left.id));
			assertSame(oldSession, original.getCollaborationSession());
			assertSame(peer, fixture.factory.findFromId(peerAnchor.id));
			assertSame(peerFrame, fixture.desktop.getFrameForProject(peer));
			assertSame(peerSession, peer.getCollaborationSession());
			assertSame(sameFile ? peerFrame : null, fixture.desktop.findFrameForProjectFile(pair.right.file.toString()));
			pair.assertUnchanged();
			peerAnchor.assertUnchanged();
		}
	}

	@Test
	void failedExactAttachDoesNotPublishOrCloseTheApprovedPeerAndPermitsRetry() throws Exception {
		runInOwnJvm(Scenario.ATTACH_MISS);
	}

	private void exerciseExactAttachMiss() throws Exception {
		try (var fixture = new Fixture(root);
				var candidateArtifact = MpoExtractionSession.open(root.resolve("owned-artifacts"));
				var peerArtifact = MpoExtractionSession.open(root.resolve("owned-artifacts"))) {
			var pair = fixture.sameNamePair();
			var original = fixture.openFirst(pair);
			var originalSession = original.getCollaborationSession();
			// These are test-owned lifecycle markers, not embedded archives. Allocation
			// happens off the EDT before either model is associated with its marker.
			Path pendingMarker = candidateArtifact.extract("candidate marker", new byte[] {7});
			Path peerMarker = peerArtifact.extract("peer marker", new byte[] {4, 2});
			MpoExtractionOwnershipRegistry.attach(original, peerArtifact);
			assertNotNull(originalSession);
			var refused = new AtomicReference<Project>();
			var portfolio = fixture.factory.getPortfolio();
			var actualNodes = portfolio.getNodeModel();
			Field field = field(portfolio.getClass(), "nodeModel");
			var expectedPath = OpenProjectFileIdentity.capture(pair.right.file.toString());
			NodeModel dropping = (NodeModel) Proxy.newProxyInstance(NodeModel.class.getClassLoader(),
				new Class<?>[] {NodeModel.class}, (proxy, method, args) -> {
					if (method.getName().equals("add") && args[0] instanceof Node n
							&& n.getImpl() instanceof Project candidate
							&& expectedPath.equals(candidate.getOpenedFileIdentity())) {
						MpoExtractionOwnershipRegistry.attach(candidate, candidateArtifact);
						refused.set(candidate);
						return null;
					}
					try { return method.invoke(actualNodes, args); }
					catch (InvocationTargetException cause) { throw cause.getCause(); }
				});
			try {
				SwingUtilities.invokeAndWait(() -> set(field, portfolio, dropping));
				fixture.alerts.replies.add(Alert.YES_OPTION);
				fixture.open(pair.right.file);
				fixture.settle(() -> refused.get() != null);
				assertEquals(1, fixture.alerts.confirmations.get());
				fixture.assertRefused(pair, original);
				assertNull(refused.get().getCollaborationSession());
				assertSame(originalSession, original.getCollaborationSession());
				assertSame(original, fixture.desktop.getCurrentFrame().getProject());
				fixture.await(() -> !Files.exists(pendingMarker));
				assertArrayEquals(new byte[] {4, 2}, Files.readAllBytes(peerMarker));
			} finally {
				SwingUtilities.invokeAndWait(() -> set(field, portfolio, actualNodes));
			}
			fixture.alerts.replies.add(Alert.YES_OPTION);
			fixture.open(pair.right.file);
			fixture.settle(() -> fixture.factory.findFromId(pair.right.id) != null);
			Project accepted = fixture.factory.findFromId(pair.right.id);
			assertNotSame(refused.get(), accepted);
			assertNull(fixture.factory.findFromId(pair.left.id));
			assertSame(accepted, fixture.desktop.getCurrentFrame().getProject());
			assertEquals(2, fixture.alerts.confirmations.get(), "retry must release both desktop and native open admission");
			pair.assertUnchanged();
		}
	}

	@Test
	void realOpenAndFailedStartupRestoreThePriorSessionAndPoolsInTheSameJvm() throws Exception {
		runInOwnJvm(Scenario.ISOLATION);
	}

	private void exerciseFixtureIsolation() throws Throwable {
		Field resourceFactory = field(ResourcePoolFactory.class, "instance");
		Object originalFactory = resourceFactory.get(null);
		var inherited = new ResourcePoolFactory();
		ResourcePool first = ResourcePool.createRourcePool("preexisting first pool", new DataFactoryUndoController());
		ResourcePool second = ResourcePool.createRourcePool("preexisting second pool", new DataFactoryUndoController());
		inherited.registerPool(first);
		inherited.registerPool(second);
		var sessions = SessionFactory.getInstance();
		var localField = field(SessionFactory.class, "localSession");
		Object originalLocal = localField.get(sessions);
		var originalFactoryQueue = sessions.getJobQueue();
		var inheritedLocal = new LocalSession();
		var inheritedQueue = new JobQueue("prior local session", false);
		inheritedLocal.setJobQueue(inheritedQueue);
		field(LocalSession.class, "localSeed").setLong(inheritedLocal, -1_000_000_000L);
		inheritedLocal.getId();
		Path descriptor = Files.writeString(root.resolve("prior descriptor.mpo"), "test-owned descriptor");
		long id = inheritedLocal.registerProjectFile(descriptor.toString());
		assertTrue(id > 0);
		var descriptorsField = field(LocalSession.class, "descriptorFiles");
		@SuppressWarnings("unchecked")
		var descriptors = (Map<Long, String>) descriptorsField.get(inheritedLocal);
		var assertPriorSessionUnchanged = inheritedSessionCheck(inheritedLocal, inheritedQueue, descriptorsField, descriptors);
		resourceFactory.set(null, inherited);
		localField.set(sessions, inheritedLocal);
		try {
			Path normal = Files.createDirectories(root.resolve("normal"));
			try (var f = new Fixture(normal)) {
				Path source = normal.resolve("Registered only in owned factory.mpo");
				f.writeSeed(source, "Owned test registration", "visible task");
				f.open(source);
				f.settle(() -> f.desktop.wasPublished(source));
				ResourcePool opened = f.desktop.getCurrentFrame().getProject().getResourcePool();
				assertSame(f.ownedPools, resourceFactory.get(null));
				assertNotSame(inheritedLocal, f.local);
				assertSame(f.local, localField.get(sessions));
				assertTrue(f.ownedPools.getResourcePools().stream().anyMatch(pool -> pool == opened));
				assertExactInheritedPools(inherited, first, second);
				assertPriorSessionUnchanged.execute();
			}
			assertSame(inherited, resourceFactory.get(null));
			assertExactInheritedPools(inherited, first, second);
			assertSame(inheritedLocal, localField.get(sessions));
			assertSame(originalFactoryQueue, sessions.getJobQueue());
			assertPriorSessionUnchanged.execute();

			var registry = GraphicManagerRegistry.getInstance();
			var priorManagers = registry.snapshot();
			var priorActive = registry.getActiveManager();
			Path failureRoot = Files.createDirectories(root.resolve("failed-start"));
			Path occupied = Files.writeString(failureRoot.resolve("workspace"), "test-owned path must survive");
			var failure = assertThrows(InvocationTargetException.class, () -> new Fixture(failureRoot));
			assertInstanceOf(java.io.UncheckedIOException.class, failure.getCause().getCause());
			assertEquals("test-owned path must survive", Files.readString(occupied));
			assertSame(inherited, resourceFactory.get(null));
			assertExactInheritedPools(inherited, first, second);
			assertSame(inheritedLocal, localField.get(sessions));
			assertSame(originalFactoryQueue, sessions.getJobQueue());
			assertPriorSessionUnchanged.execute();
			assertEquals(priorManagers, registry.snapshot());
			assertSame(priorActive, registry.getActiveManager());

			resourceFactory.set(null, null);
			localField.set(sessions, null);
			try (var f = new Fixture(Files.createDirectories(root.resolve("no-prior-factory")))) {
				assertSame(f.ownedPools, resourceFactory.get(null));
				assertSame(f.local, localField.get(sessions));
			}
			assertNull(resourceFactory.get(null));
			assertNull(localField.get(sessions));
		} finally {
			localField.set(sessions, originalLocal);
			resourceFactory.set(null, originalFactory);
		}
	}

	private static org.junit.jupiter.api.function.Executable inheritedSessionCheck(
			LocalSession inherited, JobQueue queue, Field descriptorsField, Map<Long, String> descriptors)
			throws Exception {
		var priorDescriptors = Map.copyOf(descriptors);
		var seedField = field(LocalSession.class, "localSeed");
		long priorSeed = seedField.getLong(inherited);
		return () -> {
			assertSame(descriptors, descriptorsField.get(inherited));
			assertEquals(priorDescriptors, descriptors);
			assertEquals(priorSeed, seedField.getLong(inherited));
			assertSame(queue, inherited.getJobQueue());
		};
	}

	private static void assertExactInheritedPools(ResourcePoolFactory factory, ResourcePool first, ResourcePool second) {
		assertEquals(2, factory.getResourcePools().size());
		assertSame(first, factory.getResourcePools().get(0));
		assertSame(second, factory.getResourcePools().get(1));
	}

	private record FileAnchor(Path file, long id, byte[] bytes, java.nio.file.attribute.FileTime time) {
		void assertUnchanged() throws Exception {
			assertArrayEquals(bytes, Files.readAllBytes(file));
			assertEquals(time, Files.getLastModifiedTime(file));
		}
	}

	private record OpenPair(FileAnchor left, FileAnchor right) {
		void assertUnchanged() throws Exception {
			left.assertUnchanged();
			right.assertUnchanged();
		}
	}

	private static final class Fixture implements AutoCloseable {
		final Field poolFactoryField = field(ResourcePoolFactory.class, "instance");
		final Object previousPoolFactory = poolFactoryField.get(null);
		final ResourcePoolFactory ownedPools = new ResourcePoolFactory();
		ProjectFactory factory;
		final SessionFactory sessions = SessionFactory.getInstance();
		final JobQueue previousFactoryQueue = sessions.getJobQueue();
		final Field localField = field(SessionFactory.class, "localSession");
		final LocalSession previousLocal = (LocalSession) localField.get(sessions);
		boolean isolatedLocal;
		LocalSession local;
		final Field factoryField = field(ProjectFactory.class, "projectFactory");
		final Object previousFactory = factoryField.get(null);
		final UiDispatcher previousDispatcher = (UiDispatcher) field(UiDispatch.class, "dispatcher").get(null);
		final AlertPresenter previousPresenter = (AlertPresenter) field(Alert.class, "presenter").get(null);
		final Path previousExtraction = (Path) field(MpoFileImporter.class, "extractionWorkspaceRoot").get(null);
		final java.util.function.Consumer<com.microproject.model.task.Task> previousAssignmentWarning = warningHandler();
		@SuppressWarnings("unchecked")
		final java.util.function.Consumer<String> previousDependencyWarning =
			(java.util.function.Consumer<String>) field(DependencyWarningNotifications.class, "circularLinkWarningHandler").get(null);
		final JobQueue queue = new JobQueue("private headless open path", false);
		Preferences prefs;
		final AtomicReference<List<String>> selection = new AtomicReference<>(List.of());
		final Path root;
		final Presenter alerts = new Presenter();
		final AutoRecoveryStore recoveryStore;
		HeadlessDesktop desktop;
		RecentProjectStore recent;
		final UiServices.FileChooserProvider priorChooser = UiServices.getFileChooserProvider();
		final boolean originalBatch = Environment.isBatchMode();
		final boolean originalClient = Environment.isClientSide();
		final boolean originalLook = Environment.isNewLook();

		Fixture(Path root) throws Exception {
			this.root = root;
			recoveryStore = new AutoRecoveryStore(root.resolve("recovery"));
			try {
				poolFactoryField.set(null, ownedPools);
				factory = ProjectFactory.createInstance();
				sessions.clearSessions();
				isolatedLocal = true;
				sessions.setJobQueue(queue);
				local = sessions.getLocalSession();
				prefs = Preferences.userRoot().node("private-as-copy/" + UUID.randomUUID());
				UiDispatch.setDispatcher(new SwingUiDispatcher());
				Environment.setClientSide(true);
				Environment.setBatchMode(false);
				Environment.setNewLook(true);
				factoryField.set(null, factory);
				prefs.putBoolean(AutoRecoveryManager.ENABLED_PREFERENCE, false);
				SwingUtilities.invokeAndWait(this::constructDesktop);
				Alert.setPresenter(alerts);
				UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
					@Override public String chooseFileName(boolean save, String hint, Object parent) {
						return selection.get().isEmpty() ? null : selection.get().getFirst();
					}
					@Override public List<String> chooseFileNames(boolean save, String hint, Object parent) { return selection.get(); }
				});
			} catch (Exception | Error failure) {
				try { close(); }
				catch (Exception | Error cleanup) { failure.addSuppressed(cleanup); }
				throw failure;
			}
		}

		private void constructDesktop() {
			var registry = GraphicManagerRegistry.getInstance();
			var previous = registry.snapshot();
			try {
				desktop = new HeadlessDesktop();
				var ctor = RecentProjectStore.class.getDeclaredConstructor(Preferences.class);
				ctor.setAccessible(true);
				recent = ctor.newInstance(prefs.node("owned-recent"));
				field(GraphicManager.class, "recentProjectStore").set(desktop, recent);
				desktop.beginInitialization();
				desktop.setFrameManager(new DefaultFrameManager(desktop.getContainer(), new JPanel(), desktop));
				desktop.finishInitialization();
			} catch (ReflectiveOperationException | RuntimeException | Error failure) {
				if (desktop == null) {
					var partial = registry.snapshot().stream().filter(m -> !previous.contains(m))
						.filter(m -> m instanceof HeadlessDesktop candidate && candidate.belongsTo(this)).toList();
					if (partial.size() == 1) registry.remove(partial.getFirst());
					else assertTrue(partial.isEmpty(), "ambiguous fixture registry; never remove another owner");
				}
				throw new AssertionError(failure);
			}
		}

		boolean recentlyOpened(Path file) throws Exception {
			var canon = file.toRealPath();
			return recent.entries().stream().anyMatch(e -> canon.equals(e.resolvedPath()));
		}

		void assertOnlyOwnerRecovers(Project original) throws Exception {
			var recovery = (AutoRecoveryManager) field(GraphicManager.class, "autoRecoveryManager").get(desktop);
			SwingUtilities.invokeAndWait(() -> recovery.setEnabled(true));
			try {
				await(() -> {
					try { return !recoveryStore.listRecoverable().isEmpty(); }
					catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
				});
				assertEquals(List.of(original.getUniqueId()), recoveryStore.listRecoverable().stream()
					.map(AutoRecoveryStore.Entry::projectId).toList());
			} finally {
				SwingUtilities.invokeAndWait(() -> recovery.setEnabled(false));
			}
		}

		void open(Path... files) throws Exception {
			selection.set(java.util.Arrays.stream(files).map(Path::toString).toList());
			SwingUtilities.invokeAndWait(desktop::openLocalProject);
		}
		void request(boolean launchQueue, Path file) throws Exception {
			if (launchQueue) SwingUtilities.invokeAndWait(() -> desktop.openLocalProjectsSequentially(new String[] { file.toString() }));
			else open(file);
		}

		FileAnchor anchor(Path file) throws Exception {
			return new FileAnchor(file, local.registerProjectFile(file.toString()), Files.readAllBytes(file), Files.getLastModifiedTime(file));
		}
		OpenPair sameNamePair() throws Exception {
			Path left = Files.createDirectories(root.resolve("left")).resolve("Plan.mpo");
			Path right = Files.createDirectories(root.resolve("right")).resolve("Plan.mpo");
			writeSeed(left, "Same plan", "left task");
			writeSeed(right, "Same plan", "right task");
			var pair = new OpenPair(anchor(left), anchor(right));
			assertNotEquals(pair.left.id, pair.right.id);
			return pair;
		}
		Project openFirst(OpenPair pair) throws Exception {
			open(pair.left.file);
			settle(() -> desktop.frames().size() == 1);
			var original = desktop.frames().getFirst().getProject();
			assertSame(original, factory.findFromId(pair.left.id));
			assertEquals("left task", original.getTaskOutlineIterator().next().getName());
			return original;
		}
		void assertRefused(OpenPair pair, Project original) throws Exception {
			assertNull(alerts.lastError.get(), "a refusal is not a damaged MPO");
			assertNull(factory.findFromId(pair.right.id));
			assertFalse(desktop.wasPublished(pair.right.file), "neither registration events nor fallback may publish B");
			assertFalse(recentlyOpened(pair.right.file), "a declined document must not enter the real Recent store");
			assertTrue(recentlyOpened(pair.left.file));
			assertFalse(Files.exists(CollaborationMetadataStore.buildSidecarFile(pair.right.file.toFile()).toPath()),
				"a declined document must not start a collaboration session");
			assertNull(desktop.findFrameForProjectFile(pair.right.file.toString()));
			assertSame(original, factory.findFromId(pair.left.id));
			pair.assertUnchanged();
		}
		void settle(java.util.function.BooleanSupplier state) throws Exception {
			// Chooser attachment and queued local close mutate the portfolio on the EDT.
			// A barrier after an off-EDT read cannot protect the traversal itself.
			await(() -> SwingUiDispatcher.callAndWait(state::getAsBoolean));
			await(() -> !queue.hasExecutingJobs());
		}
		Project writeSeed(Path file, String name, String task) throws Exception {
			return writeSeed(file, name, task, ignored -> {});
		}
		Project writeSeed(Path file, String name, String task, java.util.function.Consumer<Project> configure) throws Exception {
			var undo = new DataFactoryUndoController();
			var seed = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
			seed.setName(name);
			long storedId = Math.abs((long)file.toFile().getCanonicalPath().hashCode());
			seed.setUniqueId(storedId == 0L ? 1L : storedId);
			seed.setLocal(true);
			seed.createScriptedTask().setName(task);
			configure.accept(seed);
			seed.setGroupDirty(true);
			var opt = new SaveOptions();
			opt.setLocal(true);
			opt.setFileName(file.toString());
			opt.setSaveAs(true);
			opt.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
			var job = local.getSaveProjectJob(List.of(seed), opt);
			var done = new CountDownLatch(1);
			job.addCompletionRunnable(done::countDown);
			SwingUtilities.invokeAndWait(() -> assertTrue(queue.trySchedule(job)));
			assertTrue(done.await(10, TimeUnit.SECONDS));
			assertTrue(Files.isRegularFile(file));
			return seed;
		}
		void saveAsWithApplicationWorkflow(Project owner, Path destination) throws Exception {
			var done = new CountDownLatch(1);
			SwingUtilities.invokeAndWait(() -> {
				var session = owner.getCollaborationSession();
				var opt = ProjectDocumentWorkflow.prepareSaveOptions(owner, destination.toString(), true, true,
					session, "private-fixture", session == null ? null : session.getSidecarFileName(),
					new ProjectDocumentWorkflow.SaveCallbacks() {
						@Override public void persistWorkspace(Project exact) { assertSame(owner, exact); }
						@Override public int resolveSaveDecision(Project exact, CollaborationSession old) {
							assertSame(owner, exact);
							return CollaborationSession.SAVE_PROCEED;
						}
						@Override public String chooseSaveAsCopyFileName(Project exact) { return destination.toString(); }
						@Override public void afterSave(Project exact, boolean saveAs, boolean changed, boolean collaboration) {
							assertSame(owner, exact);
							assertTrue(saveAs && changed);
							if (exact.getCollaborationSession() != null) exact.getCollaborationSession().stop();
							exact.setCollaborationSession(null);
							done.countDown();
						}
						@Override public void afterExport(Project exact, String path) { fail("must use native Save As"); }
					});
				assertNotNull(opt);
				factory.saveProject(owner, opt);
			});
			assertTrue(done.await(15, TimeUnit.SECONDS));
		}
		List<Project> openProjects() {
			var projects = new ArrayList<Project>();
			factory.getPortfolio().forProjects(projects::add);
			return projects;
		}
		void await(java.util.function.BooleanSupplier state) throws Exception {
			long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
			while (!state.getAsBoolean() && System.nanoTime() < until) {
				SwingUtilities.invokeAndWait(() -> { });
				Thread.sleep(7);
			}
			SwingUtilities.invokeAndWait(() -> { });
			assertTrue(state.getAsBoolean());
		}
		@Override public void close() throws Exception {
			try (AutoCloseable pools = () -> {
					assertSame(ownedPools, poolFactoryField.get(null), "do not overwrite another fixture's factory");
					poolFactoryField.set(null, previousPoolFactory);
				};
					AutoCloseable globals = this::restoreGlobals;
					AutoCloseable preferences = () -> { if (prefs != null) prefs.removeNode(); }) {
				try {
					await(() -> !queue.hasExecutingJobs());
				} finally {
					if (desktop != null) SwingUtilities.invokeAndWait(() -> {
						var cleanup = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Project, Boolean>());
						cleanup.addAll(openProjects());
						if (desktop.getFrameManager() != null)
							for (var view : desktop.frames()) cleanup.add(view.getProject());
						try {
							for (Project project : cleanup) {
								var session = project.getCollaborationSession();
								if (session != null) session.stop();
								project.setCollaborationSession(null);
							}
						} finally {
							desktop.cleanUpForWorkspaceRebuild();
						}
					});
					// Drain already posted frame work after this owned desktop has been closed;
					// no fixture view can publish when the prior process factories are restored.
					SwingUtilities.invokeAndWait(() -> { });
				}
			}
		}

		private void restoreGlobals() throws ReflectiveOperationException {
			try {
				try {
					if (isolatedLocal) {
						try {
							if (local != null) assertSame(local, localField.get(sessions));
							sessions.setJobQueue(previousFactoryQueue);
						} finally {
							localField.set(sessions, previousLocal);
						}
					}
				} finally {
					factoryField.set(null, previousFactory);
				}
			} finally {
				UiServices.setFileChooserProvider(priorChooser);
				Alert.setPresenter(previousPresenter);
				UiDispatch.setDispatcher(previousDispatcher);
				Environment.setClientSide(originalClient);
				Environment.setBatchMode(originalBatch);
				Environment.setNewLook(originalLook);
				AssignmentCalendarNotifications.setHandler(previousAssignmentWarning);
				DependencyWarningNotifications.setCircularLinkWarningHandler(previousDependencyWarning);
				MpoFileImporter.setExtractionWorkspaceRoot(previousExtraction);
			}
		}
		private final class HeadlessDesktop extends GraphicManager {
			final AtomicInteger activations = new AtomicInteger();
			final List<OpenProjectFileIdentity> publications = new java.util.concurrent.CopyOnWriteArrayList<>();

			HeadlessDesktop() {
				super(new JPanel(), Fixture.this.root.resolve("workspace"), Fixture.this.recoveryStore, Fixture.this.prefs);
			}

			boolean belongsTo(Fixture owner) { return Fixture.this == owner; }

			@Override public JobQueue getJobQueue() { return queue; }

			List<DocumentFrame> frames() {
				return SwingUiDispatcher.callAndWait(() -> getFrameManager().getDocumentFrames());
			}

			@Override public DocumentFrame addProjectFrame(Project owner) {
				var previous = getFrameForProject(owner);
				var frame = super.addProjectFrame(owner);
				if (previous == null && frame != null) publications.add(owner.getOpenedFileIdentity());
				return frame;
			}

			boolean wasPublished(Path file) { return publications.contains(OpenProjectFileIdentity.capture(file.toString())); }

			@Override protected void setCurrentFrame(DocumentFrame frame) {
				super.setCurrentFrame(frame);
				activations.incrementAndGet();
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static java.util.function.Consumer<com.microproject.model.task.Task> warningHandler()
			throws ReflectiveOperationException {
		return ((AtomicReference<java.util.function.Consumer<com.microproject.model.task.Task>>)
			field(AssignmentCalendarNotifications.class, "HANDLER").get(null)).get();
	}

	private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
		var f = owner.getDeclaredField(name);
		f.setAccessible(true);
		return f;
	}

	private static void set(Field field, Object owner, Object value) {
		try { field.set(owner, value); }
		catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
	}


	private static final class Presenter implements AlertPresenter {
		final CountDownLatch error = new CountDownLatch(1);
		final AtomicReference<String> lastError = new AtomicReference<>();
		final AtomicInteger confirmations = new AtomicInteger();
		final java.util.Queue<Integer> replies = new java.util.concurrent.ConcurrentLinkedQueue<>();
		final AtomicReference<Runnable> onConfirm = new AtomicReference<>();
		@Override public void warn(Object message, Object parent) { }
		@Override public void error(Object message, Object parent) { lastError.set(String.valueOf(message)); error.countDown(); }
		@Override public int confirmYesNo(Object message) { return confirm(message); }
		@Override public int confirm(Object message) {
			confirmations.incrementAndGet();
			Runnable hook = onConfirm.getAndSet(null);
			if (hook != null) hook.run();
			Integer reply = replies.poll();
			return reply == null ? Alert.NO_OPTION : reply;
		}
		@Override public boolean okCancel(Object message) { return false; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}
