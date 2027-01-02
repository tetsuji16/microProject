/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static com.microproject.ui.testsupport.DialogLayoutAssertions.physicallyScrollIntoView;

import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiJourney.InputMechanism;
import java.awt.GraphicsEnvironment;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.Dialog;
import java.awt.Component;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import javax.swing.LookAndFeel;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ResourceBundle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.Action;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JComboBox;
import javax.swing.JTextField;
import javax.swing.JSpinner;
import javax.swing.UIManager;
import javax.swing.JFrame;
import javax.swing.JTabbedPane;
import javax.swing.JScrollPane;
import javax.swing.JRootPane;
import javax.swing.JSplitPane;
import javax.swing.JMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JPopupMenu;
import javax.swing.JDialog;
import org.jfree.chart.plot.XYPlot;
import org.jfree.data.xy.IntervalXYDataset;
import javax.swing.JToggleButton;
import javax.swing.JColorChooser;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.JTable;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.microproject.ui.dialog.BaselineDialog;
import com.microproject.ui.dialog.TaskInspectorPanel;
import com.microproject.ui.dialog.TaskInformationDialog;
import com.microproject.ui.dialog.UpdateTaskDialog;
import com.microproject.ui.dialog.UpdateProjectDialogBox;
import com.microproject.ui.dialog.StatusDateDialog;
import com.microproject.ui.dialog.CalendarViewDialogBox;
import com.microproject.ui.dialog.calendar.ChangeWorkingTimeDialogBox;
import com.microproject.ui.dialog.options.CalendarDialogBox;
import com.microproject.ui.dialog.DependencyDialog;
import com.microproject.ui.dialog.assignment.TimesheetDialog;
import com.microproject.ui.dialog.assignment.TimesheetEntryPane;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.diagnostics.UiButtonDiagnostics;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.LocalFileImporter;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.field.Field;
import com.microproject.node.Node;
import com.microproject.node.transform.CommonTransformFactory;
import com.microproject.node.transform.sorting.TaskSortSpec;
import com.microproject.node.transform.ViewConfiguration;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.job.JobQueue;
import com.microproject.job.Job;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.availability.Availability;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.network.Network;
import com.microproject.ui.view.network.NetworkRenderer;
import com.microproject.ui.view.network.rendering.FormComponent;
import com.microproject.ui.view.network.rendering.NetworkCellRenderer;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetPopupMenu;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.ChartView;
import com.microproject.ui.view.chart.ResourceGraphSettings.Item;
import com.microproject.ui.view.chart.TimeChartPanel;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.ui.view.views.PertView;
import com.microproject.ui.view.views.TreeView;
import com.microproject.view.configuration.BarFormat;
import com.microproject.view.configuration.TexturedShape;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.TeamPlannerService;
import com.microproject.options.CalendarOption;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.configuration.ReportDefinition;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.MicroProjectThemeTokens;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.print.GraphPageable;
import com.microproject.ui.print.PrintDocumentFactory;
import com.microproject.ui.report.ReportPreview;
import com.microproject.ui.report.ReportView;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectTaskKey;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.i18n.Messages;
import com.microproject.session.SessionFactory;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.testsupport.RibbonGuiButton;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.GuiCommandAcceptanceFixture;
import com.microproject.ui.testsupport.GuiPhysicalRouteAdapter;
import com.microproject.ui.testsupport.DialogLayoutAssertions;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.util.Alert;
import com.microproject.util.UiServices;
import com.microproject.util.UiDispatch;

/**
 * Non-headless regression coverage for issue #330.
 *
 * <p>This deliberately exercises the shipped ribbon route rather than invoking
 * {@code RibbonTaskInformationAction} directly: Robot selects a real task-table
 * cell, opens the Task tab, and clicks the visible Information command. The
 * observable result is the real Task Information dialog.</p>
 */
class TaskInformationRibbonGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousNewLook;
	private boolean previousClientSide;
	private boolean previousBatchMode;
	private String previousUiDebug;
	private static String previousQueueTrace;
	private static final ConcurrentLinkedQueue<String> queueLifecycleMessages = new ConcurrentLinkedQueue<>();
	private static final Logger[] queueLifecycleLoggers = {
		Logger.getLogger(GraphicManager.class.getName()),
		Logger.getLogger(SessionFactory.class.getName())
	};
	private static final Level[] previousQueueLoggerLevels = new Level[queueLifecycleLoggers.length];
	private static final Handler queueLifecycleHandler = new Handler() {
		@Override public void publish(LogRecord record) {
			if (record != null && record.getMessage() != null)
				queueLifecycleMessages.add(record.getMessage());
		}
		@Override public void flush() { }
		@Override public void close() { }
	};
	private JobQueue previousJobQueue;
	private UiServices.FileChooserProvider previousReportChooser;
	private Path reportCsvOutput;
	private Locale previousFormatLocale;
	private RibbonDisplayMode previousShellDisplayMode;
	private Logger diagnosticsLogger;
	private Handler diagnosticsHandler;
	private Level previousDiagnosticsLevel;
	private Logger graphicManagerDiagnosticsLogger;
	private Handler graphicManagerDiagnosticsHandler;
	private Level previousGraphicManagerDiagnosticsLevel;
	private Logger timesheetFieldLogger;
	private Handler timesheetFieldHandler;
	private Level previousTimesheetFieldLoggerLevel;
	private final List<LogRecord> timesheetFieldErrors = new CopyOnWriteArrayList<>();
	private ViewConfiguration taskSortViewToRestore;
	private TaskSortSpec previousTaskSortSpec;
	private ViewConfiguration taskFilterViewToRestore;
	private String previousTaskFilterId;
	private final ConcurrentLinkedQueue<String> diagnosticMessages = new ConcurrentLinkedQueue<>();
	private volatile boolean failUpdateTasksRoute;

	@BeforeAll
	static void enableQueueLifecycleTraceForClass() {
		previousQueueTrace = System.getProperty("microproject.session.traceQueueLifecycle");
		System.setProperty("microproject.session.traceQueueLifecycle", "true");
		queueLifecycleHandler.setLevel(Level.ALL);
		for (int index = 0; index < queueLifecycleLoggers.length; index++) {
			Logger logger = queueLifecycleLoggers[index];
			previousQueueLoggerLevels[index] = logger.getLevel();
			logger.setLevel(Level.ALL);
			logger.addHandler(queueLifecycleHandler);
		}
	}

	@AfterAll
	static void restoreQueueLifecycleTraceForClass() {
		for (int index = 0; index < queueLifecycleLoggers.length; index++) {
			Logger logger = queueLifecycleLoggers[index];
			logger.removeHandler(queueLifecycleHandler);
			logger.setLevel(previousQueueLoggerLevels[index]);
		}
		queueLifecycleMessages.stream()
			.filter(message -> message.startsWith("SESSION_QUEUE_CLEAR") || message.startsWith("EXTERNAL_COMMAND_START"))
			.forEach(message -> System.out.println("QUEUE_LIFECYCLE_TRACE " + message));
		if (previousQueueTrace == null)
			System.clearProperty("microproject.session.traceQueueLifecycle");
		else
			System.setProperty("microproject.session.traceQueueLifecycle", previousQueueTrace);
	}

	@BeforeEach
	void captureClientSide() {
		previousJobQueue = SessionFactory.getInstance().getJobQueue();
		previousClientSide = Environment.isClientSide();
		previousBatchMode = Environment.isBatchMode();
		previousShellDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
	}

	@AfterEach
	void closeWindow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window candidate : Window.getWindows()) {
				if (candidate instanceof TaskInformationDialog || candidate instanceof UpdateTaskDialog || candidate instanceof TimesheetDialog
					|| candidate instanceof CalendarDialogBox)
					candidate.dispose();
			}
			if (taskSortViewToRestore != null && previousTaskSortSpec != null)
				taskSortViewToRestore.getTransform().setTaskSortSpec(previousTaskSortSpec);
			taskSortViewToRestore = null;
			previousTaskSortSpec = null;
			if (taskFilterViewToRestore != null && previousTaskFilterId != null)
				taskFilterViewToRestore.getTransform().setUserFilterId(previousTaskFilterId);
			taskFilterViewToRestore = null;
			previousTaskFilterId = null;
			if (manager != null)
				manager.cleanUp();
			for (Window candidate : Window.getWindows()) {
				if (candidate instanceof MainRibbonFrame)
					candidate.dispose();
			}
		});
		if (previousShellDisplayMode != null)
			RibbonDisplayPreferences.save(previousShellDisplayMode);
		if (diagnosticsLogger != null && diagnosticsHandler != null)
			diagnosticsLogger.removeHandler(diagnosticsHandler);
		if (diagnosticsLogger != null)
			diagnosticsLogger.setLevel(previousDiagnosticsLevel);
		if (graphicManagerDiagnosticsLogger != null && graphicManagerDiagnosticsHandler != null)
			graphicManagerDiagnosticsLogger.removeHandler(graphicManagerDiagnosticsHandler);
		if (graphicManagerDiagnosticsLogger != null)
			graphicManagerDiagnosticsLogger.setLevel(previousGraphicManagerDiagnosticsLevel);
		if (timesheetFieldLogger != null && timesheetFieldHandler != null)
			timesheetFieldLogger.removeHandler(timesheetFieldHandler);
		if (timesheetFieldLogger != null)
			timesheetFieldLogger.setLevel(previousTimesheetFieldLoggerLevel);
		Environment.setNewLook(previousNewLook);
		Environment.setClientSide(previousClientSide);
		Environment.setBatchMode(previousBatchMode);
		Alert.setPresenter(null);
		if (previousUiDebug == null)
			System.clearProperty("microproject.ui.debug");
		else
			System.setProperty("microproject.ui.debug", previousUiDebug);
		SessionFactory.getInstance().setJobQueue(previousJobQueue);
		if (previousReportChooser != null) {
			UiServices.setFileChooserProvider(previousReportChooser);
			previousReportChooser = null;
		}
		if (reportCsvOutput != null) {
			Files.deleteIfExists(reportCsvOutput);
			reportCsvOutput = null;
		}
		if (previousFormatLocale != null)
			Locale.setDefault(Locale.Category.FORMAT, previousFormatLocale);
	}

	/** Leveling that adjusts individual assignments stores its delay on the assignments; the task start moves with it. */
	private static long levelingDelay(com.microproject.model.task.Task task) {
		long total = com.microproject.datatype.Duration.millis(task.getLevelingDelay());
		if (task instanceof NormalTask normal) for (Object value : normal.getAssignments())
			total += com.microproject.datatype.Duration.millis(((com.microproject.model.assignment.Assignment) value).getLevelingDelay());
		return total;
	}

	@Test
	void fontMenusPreserveTaskSelectionThroughCancelAndUndo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Font-menu gestures need a desktop.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("Font selection", undo), undo);
		project.initialize(false, false);
		var first = project.createScriptedTask();
		first.setName("Font first");
		first.setFontSize(14);
		var second = project.createScriptedTask();
		second.setName("Font second");
		second.setFontSize(14);
		var control = project.createScriptedTask();
		control.setName("Font untouched");
		control.setFontSize(10);
		project.recalculate();
		undo.clear();
		showProject(project);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null, "task table did not open");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(55);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		int column = nameColumn(sheet);
		int firstRow = rowForTask(sheet, first);
		int secondRow = rowForTask(sheet, second);
		int controlRow = rowForTask(sheet, control);
		clickUntilSelected(robot, window, sheet, firstRow, column);
		robot.keyPress(KeyEvent.VK_SHIFT);
		try {
			click(robot, cellOnScreen(sheet, secondRow, column));
		} finally {
			robot.keyRelease(KeyEvent.VK_SHIFT);
		}
		var before = fontSelectionState(sheet, firstRow, secondRow, controlRow, column);
		var popup = openTestFontSize(robot);
		assertEquals(before, fontSelectionState(sheet, firstRow, secondRow, controlRow, column),
			"opening the font menu must preserve selection and active cell");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !popup.isShowing(), "Esc must close the font menu");
		assertEquals(before, fontSelectionState(sheet, firstRow, secondRow, controlRow, column),
			"Esc must preserve selection and active cell without reselecting");
		assertFalse(undo.canUndo(), "dismissing the menu must not edit the document");
		var shown = openTestFontSize(robot);
		var size = new java.util.concurrent.atomic.AtomicReference<AbstractButton>();
		SwingUtilities.invokeAndWait(() -> size.set(java.util.Arrays.stream(shown.getComponents())
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> "20".equals(button.getText()) && button.isShowing()).findFirst().orElseThrow()));
		click(robot, size.get());
		assertFontSizes(first, second, control, 20);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		assertFontSizes(first, second, control, 14);
		assertFalse(undo.canUndo(), "one Undo must restore both targets without touching the third");
	}

	@Test
	void consecutiveFontChangesKeepTheSelection() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Font-menu gestures need a desktop.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("Consecutive fonts", undo), undo);
		project.initialize(false, false);
		var first = project.createScriptedTask();
		first.setName("Font first");
		first.setFontSize(14);
		var second = project.createScriptedTask();
		second.setName("Font second");
		second.setFontSize(14);
		var control = project.createScriptedTask();
		control.setName("Font untouched");
		control.setFontSize(10);
		project.recalculate();
		undo.clear();
		showProject(project);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null, "task table did not open");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(55);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		int column = nameColumn(sheet);
		int firstRow = rowForTask(sheet, first);
		int secondRow = rowForTask(sheet, second);

		// One cell. The table is clicked once; every later change must reach the same cell.
		clickUntilSelected(robot, window, sheet, firstRow, column);
		var oneCell = selectionState(sheet);
		chooseFontMenuItem(robot, "RibbonFontSize", "20");
		assertEquals(List.of(20, 14, 10), fontSizes(first, second, control));
		assertEquals(oneCell, selectionState(sheet), "the first size change must keep the selected cell");
		chooseFontMenuItem(robot, "RibbonFontSize", "24");
		assertEquals(List.of(24, 14, 10), fontSizes(first, second, control));
		assertEquals(oneCell, selectionState(sheet), "the second size change must keep the selected cell");
		String family = chooseFontMenuItem(robot, "RibbonFontName", null);
		assertEquals(family, first.getFontFamily());
		assertEquals(oneCell, selectionState(sheet), "the font name change must keep the selected cell");
		chooseFontMenuItem(robot, "RibbonFontSize", "14");
		assertEquals(List.of(14, 14, 10), fontSizes(first, second, control));
		assertEquals(oneCell, selectionState(sheet), "a size change after a font name change must keep the selected cell");

		// Two rows.
		robot.keyPress(KeyEvent.VK_SHIFT);
		try {
			click(robot, cellOnScreen(sheet, secondRow, column));
		} finally {
			robot.keyRelease(KeyEvent.VK_SHIFT);
		}
		var twoRows = selectionState(sheet);
		chooseFontMenuItem(robot, "RibbonFontSize", "20");
		assertEquals(List.of(20, 20, 10), fontSizes(first, second, control));
		assertEquals(twoRows, selectionState(sheet), "the first size change must keep both rows");
		chooseFontMenuItem(robot, "RibbonFontSize", "24");
		assertEquals(List.of(24, 24, 10), fontSizes(first, second, control));
		assertEquals(twoRows, selectionState(sheet), "the second size change must keep both rows");
	}

	/** The selected rows must stay highlighted on the screen after a font change, not only in the selection model. */
	@Test
	void fontChangesKeepTheSelectionVisibleOnTheScreen() throws Exception {
		verifyFontChangesKeepTheSelection(false);
	}

	/** At the minimum width the font menus are submenus of the collapsed Font group. */
	@Test
	void collapsedFontChangesKeepTheSelectionVisibleOnTheScreen() throws Exception {
		verifyFontChangesKeepTheSelection(true);
	}

	private void verifyFontChangesKeepTheSelection(boolean collapsed) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Font-menu gestures need a desktop.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("Visible selection", undo), undo);
		project.initialize(false, false);
		var first = project.createScriptedTask();
		first.setName("設計");
		var second = project.createScriptedTask();
		second.setName("レビュー");
		project.createScriptedTask().setName("対象外");
		project.recalculate();
		undo.clear();
		showProject(project);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null, "task table did not open");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(55);
		activateWindow(robot, window);
		if (collapsed) {
			SwingUtilities.invokeAndWait(() -> window.setSize(MainRibbonFrame.MINIMUM_SIZE));
			GuiAcceptanceSupport.await(() -> window.getWidth() == MainRibbonFrame.MINIMUM_SIZE.width,
				"the window did not narrow to its supported minimum");
			GuiAcceptanceSupport.awaitLaidOut(window, "the minimum-width ribbon did not lay out");
			robot.waitForIdle();
			assertFalse(showingRibbonCommand("RibbonFontSize"), "minimum-width fixture must actually collapse the Font group");
		}
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		int column = nameColumn(sheet);
		int firstRow = rowForTask(sheet, first);
		int secondRow = rowForTask(sheet, second);
		clickUntilSelected(robot, window, sheet, firstRow, column);
		robot.keyPress(KeyEvent.VK_SHIFT);
		try {
			click(robot, cellOnScreen(sheet, secondRow, column));
		} finally {
			robot.keyRelease(KeyEvent.VK_SHIFT);
		}
		List<String> problems = new ArrayList<>();
		checkHighlight(robot, sheet, firstRow, secondRow, column, "0-selected", problems);
		int step = 1;
		for (String[] change : new String[][] { { "RibbonFontSize", "14" }, { "RibbonFontName", null }, { "RibbonFontSize", "20" } }) {
			chooseFontMenuItem(robot, change[0], change[1]);
			checkHighlight(robot, sheet, firstRow, secondRow, column, step++ + "-" + change[0], problems);
		}
		SwingUtilities.invokeAndWait(() -> {
			java.awt.Component owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			if (owner != sheet) problems.add("focus is on " + (owner == null ? null : owner.getClass().getSimpleName() + " " + owner.getName()));
		});
		press(robot, KeyEvent.VK_DOWN);
		robot.waitForIdle();
		robot.delay(300);
		SwingUtilities.invokeAndWait(() -> {
			if (sheet.getSelection().getActiveRow() != secondRow + 1)
				problems.add("Down moved the active cell to row " + sheet.getSelection().getActiveRow() + " instead of " + (secondRow + 1));
		});
		assertEquals(List.of(), problems);
	}

	/** Buttons, galleries and dialogs opened with the mouse end with the focus in the table; the keyboard route stays in the ribbon. */
	@Test
	void ribbonCommandsReturnTheFocusToTheTable() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Ribbon gestures need a desktop.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("Focus return", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		task.setName("Focus task");
		project.createScriptedTask().setName("Next task");
		project.recalculate();
		undo.clear();
		showProject(project);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null, "task table did not open");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(55);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, task), nameColumn(sheet));
		List<String> problems = new ArrayList<>();
		AbstractButton tab = UiComponentWalker.flatten(window).stream()
			.filter(javax.swing.JToggleButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> button.isShowing() && button.isSelected() && button.getName() != null
				&& button.getName().startsWith("microProjectRibbonTab-")).findFirst().orElseThrow();
		click(robot, tab);
		GuiAcceptanceSupport.await(tab::isFocusOwner, "a clicked tab keeps the focus until a command is chosen");
		// A large available work area—not a guessed maximized width—determines
		// whether Bold is directly visible. Keep the native window in NORMAL
		// state so a delayed maximize/restore cannot overwrite the narrow fixture.
		Rectangle normalBounds = boundsOnScreen(window);
		Rectangle workArea = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
		SwingUtilities.invokeAndWait(() -> window.setBounds(workArea));
		GuiAcceptanceSupport.awaitLaidOut(window, "the wide ribbon did not lay out");
		robot.waitForIdle();
		NormalTask companion = taskNamed(project, "Next task");
		String selectedCell = selectionState(sheet);
		assertFalse(task.isFontBold());
		assertFalse(companion.isFontBold());
		AbstractButton bold = findVisibleOrOverflowButton(robot, "RibbonBold");
		boolean direct = SwingUtilities.getAncestorOfClass(JPopupMenu.class, bold) == null;
		verifyPhysicalBold(robot, sheet, task, companion, bold, true, selectedCell, problems);
		System.out.println("RIBBON_BOLD_LAYOUT wide width=" + window.getWidth() + " direct=" + direct);
		assertEquals(java.awt.Frame.NORMAL, window.getExtendedState(), "the wide fixture must remain in normal native state");
		SwingUtilities.invokeAndWait(() -> window.setBounds(workArea.x, workArea.y,
			MainRibbonFrame.MINIMUM_SIZE.width, Math.min(workArea.height, normalBounds.height)));
		GuiAcceptanceSupport.await(() -> window.getWidth() == MainRibbonFrame.MINIMUM_SIZE.width,
			"the window did not narrow to its supported minimum");
		GuiAcceptanceSupport.awaitLaidOut(window, "the minimum-width ribbon did not lay out");
		robot.waitForIdle();
		assertEquals(MainRibbonFrame.MINIMUM_SIZE.width, window.getWidth(), "the narrow fixture width must survive layout");
		assertFalse(showingRibbonCommand("RibbonBold"), "minimum-width fixture must actually collapse the Font group");
		click(robot, tab);
		GuiAcceptanceSupport.await(tab::isFocusOwner, "a clicked tab keeps the focus until a command is chosen");
		bold = findVisibleOrOverflowButton(robot, "RibbonBold");
		assertTrue(SwingUtilities.getAncestorOfClass(JPopupMenu.class, bold) instanceof JPopupMenu popup
			&& popup.isShowing(), "minimum-width Bold must be reached through the showing collapsed group");
		verifyPhysicalBold(robot, sheet, task, companion, bold, false, selectedCell, problems);
		assertEquals(MainRibbonFrame.MINIMUM_SIZE.width, window.getWidth(), "native narrowing must survive the full physical Bold operation");
		System.out.println("RIBBON_BOLD_LAYOUT narrow width=" + window.getWidth() + " direct=false");
		// A command chosen with the mouse inside the collapsed group, then Esc: the menu is gone, so the table gets the focus.
		bold = findVisibleOrOverflowButton(robot, "RibbonBold");
		click(robot, bold);
		GuiAcceptanceSupport.await(() -> task.isFontBold(), "Bold in the collapsed group did not apply");
		click(robot, bold);
		GuiAcceptanceSupport.await(() -> !task.isFontBold(), "Bold in the collapsed group did not switch off");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> MenuSelectionManager.defaultManager().getSelectedPath().length == 0,
			"Esc did not close the collapsed group");
		checkFocus(robot, sheet, "Bold in a collapsed group, then Esc", problems);
		SwingUtilities.invokeAndWait(() -> window.setBounds(normalBounds));
		GuiAcceptanceSupport.await(() -> window.getWidth() == normalBounds.width,
			"the window did not restore its ordinary width");
		robot.waitForIdle();
		applyPhysicalMoreColors(robot, "RibbonFontColor", 0x336699);
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0x336699).equals(task.getFontColor()),
			"More Colors closed without applying the chosen color");
		assertEquals(selectedCell, selectionState(sheet), "More Colors changed the selected cell");
		assertEquals(0, MenuSelectionManager.defaultManager().getSelectedPath().length, "modal color command left an overflow menu open");
		checkFocus(robot, sheet, "More Colors", problems);

		click(robot, findVisibleOrOverflowButton(robot, "RibbonTaskInformation"));
		GuiAcceptanceSupport.await(() -> showingDialog() != null, "Task Information did not open");
		Dialog dialog = showingDialog();
		robot.waitForIdle();
		robot.delay(300);
		SwingUtilities.invokeAndWait(() -> {
			Component owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			if (owner == null || SwingUtilities.getWindowAncestor(owner) != dialog)
				problems.add("Task Information is open, but the focus is on " + owner);
		});
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Esc did not close Task Information");
		checkFocus(robot, sheet, "Task Information", problems);

		// The ordinary width can fit every group. Exercise the keyboard route at the
		// same supported width where the mouse route proved that groups collapse.
		SwingUtilities.invokeAndWait(() -> window.setSize(MainRibbonFrame.MINIMUM_SIZE.width, normalBounds.height));
		GuiAcceptanceSupport.await(() -> window.getWidth() == MainRibbonFrame.MINIMUM_SIZE.width,
			"the keyboard fixture did not narrow to the supported minimum");
		GuiAcceptanceSupport.awaitLaidOut(window, "the keyboard fixture did not lay out");
		robot.waitForIdle();
		AbstractButton group = UiComponentWalker.flatten(window).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> button.isShowing() && Boolean.TRUE.equals(button.getClientProperty(
				com.microproject.ui.ribbon.ModernRibbonPanel.BAND_PROXY_PROPERTY)))
			.findFirst().orElseThrow(() -> new AssertionError("this window width shows no collapsed ribbon group"));
		assertTrue(requestFocus(group), "a collapsed group must take the keyboard focus");
		GuiAcceptanceSupport.await(group::isFocusOwner, "the collapsed group did not get the focus");
		press(robot, KeyEvent.VK_SPACE);
		GuiAcceptanceSupport.await(() -> MenuSelectionManager.defaultManager().getSelectedPath().length > 0,
			"Space did not open the collapsed group");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> MenuSelectionManager.defaultManager().getSelectedPath().length == 0,
			"Esc did not close the collapsed group");
		checkFocus(robot, group, "Collapsed group with the keyboard", problems);
		assertEquals(List.of(), problems);
	}

	/** Verify the live Button, not a guessed screen width or a detached Action. */
	private void verifyPhysicalBold(Robot robot, SpreadSheet sheet, NormalTask task, NormalTask companion,
			AbstractButton bold, boolean expectedBold, String selectedCell, List<String> problems) throws Exception {
		JPopupMenu overflow = (JPopupMenu) SwingUtilities.getAncestorOfClass(JPopupMenu.class, bold);
		AbstractButton opener = overflow == null ? null : (AbstractButton) overflow.getInvoker();
		if (overflow != null) {
			assertTrue(overflow.isShowing() && java.util.Arrays.asList(
				MenuSelectionManager.defaultManager().getSelectedPath()).contains(overflow),
				"the Font popup must genuinely be open before Bold");
		}
		GuiAcceptanceSupport.await(bold::isEnabled, "Bold is disabled for a single selected task");
		click(robot, bold);
		GuiAcceptanceSupport.await(() -> task.isFontBold() == expectedBold,
			"the physical Bold click did not change the selected task");
		assertFalse(companion.isFontBold(), "Bold changed an unselected task");
		assertFalse(renderedTaskNameCell(sheet, companion).getFont().isBold(),
			"Bold leaked into an unselected rendered task name");
		assertEquals(expectedBold, renderedTaskNameCell(sheet, task).getFont().isBold(),
			"the task name renderer did not reflect Bold");
		assertEquals(selectedCell, selectionState(sheet), "Bold changed the selected task-table cell");
		assertEquals(expectedBold, bold.isSelected(), "the live Bold toggle did not reflect its task");
		if (overflow == null) {
			assertEquals(0, MenuSelectionManager.defaultManager().getSelectedPath().length,
				"the direct Bold command must not open a menu");
			checkFocus(robot, sheet, "Direct Bold", problems);
		} else {
			// RibbonBandFactory deliberately keeps toggle controls in the responsive
			// group open so they can be chosen repeatedly. Closing the same opener
			// is a navigation gesture, not another command (DocumentFocusReturn).
			assertTrue(overflow.isShowing() && java.util.Arrays.asList(
				MenuSelectionManager.defaultManager().getSelectedPath()).contains(overflow),
				"the same collapsed Font group must stay open after Bold");
			assertNotNull(opener);
			click(robot, opener);
			GuiAcceptanceSupport.await(() -> !overflow.isShowing()
				&& MenuSelectionManager.defaultManager().getSelectedPath().length == 0,
				"clicking the same Font group twice did not close it");
			assertEquals(expectedBold, task.isFontBold(), "closing the group unexpectedly toggled Bold");
			assertEquals(selectedCell, selectionState(sheet), "closing the group changed the selected task");
			checkFocus(robot, opener, "Collapsed Font group closed by its own opener", problems);
			click(robot, cellOnScreen(sheet, rowForTask(sheet, task), nameColumn(sheet)));
			GuiAcceptanceSupport.await(sheet::isFocusOwner, "physical click did not restore table focus after closing Bold");
			assertEquals(selectedCell, selectionState(sheet), "returning to the selected cell changed the selection");
		}
	}

	private static Dialog showingDialog() {
		return java.util.Arrays.stream(Window.getWindows()).filter(Dialog.class::isInstance).map(Dialog.class::cast)
			.filter(Dialog::isShowing).findFirst().orElse(null);
	}

	private static void checkFocus(Robot robot, Component expected, String step, List<String> problems) throws Exception {
		robot.waitForIdle();
		robot.delay(300);
		SwingUtilities.invokeAndWait(() -> {
			Component owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			if (owner != expected) {
				var ancestors = new java.util.ArrayList<String>();
				for (Component c = owner; c != null; c = c.getParent())
					ancestors.add(c.getClass().getName() + "[name=" + c.getName() + ",showing=" + c.isShowing() + "]"
						+ (c instanceof AbstractButton button ? "[text=" + button.getText() + ",action=" + button.getActionCommand() + "]" : ""));
				var focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager();
				problems.add(step + ": focus chain=" + ancestors + ", focusedWindow=" + focus.getFocusedWindow()
					+ ", menuPath=" + MenuSelectionManager.defaultManager().getSelectedPath().length);
			}
		});
	}

	private void checkHighlight(Robot robot, SpreadSheet sheet, int firstRow, int secondRow, int column, String step,
			List<String> problems) throws Exception {
		robot.waitForIdle();
		robot.delay(300);
		com.microproject.ui.testsupport.DialogScreenshotArtifacts.captureScreen(window.getBounds(), "font-selection-" + step);
		for (int row : new int[] { firstRow, secondRow }) {
			var spot = new java.util.concurrent.atomic.AtomicReference<java.awt.Point>();
			var expected = new java.util.concurrent.atomic.AtomicReference<java.awt.Color>();
			SwingUtilities.invokeAndWait(() -> {
				java.awt.Rectangle cell = sheet.getCellRect(row, column, false);
				java.awt.Point point = new java.awt.Point(cell.x + cell.width - 6, cell.y + cell.height / 2);
				SwingUtilities.convertPointToScreen(point, sheet);
				spot.set(point);
				expected.set(com.microproject.ui.util.FlatUiSupport.spreadsheetRangeSelectionBackground());
			});
			java.awt.Color shown = robot.getPixelColor(spot.get().x, spot.get().y);
			if ((shown.getRGB() & 0xFFFFFF) != (expected.get().getRGB() & 0xFFFFFF))
				problems.add(step + " row " + row + " shows " + shown + " instead of " + expected.get());
		}
	}

	/** Clicks the font menu item with this text, or the first one when the text is null, and returns its text. */
	private String chooseFontMenuItem(Robot robot, String commandId, String text) throws Exception {
		click(robot, findVisibleOrOverflowButton(robot, commandId));
		var item = new java.util.concurrent.atomic.AtomicReference<AbstractButton>();
		GuiAcceptanceSupport.await(() -> {
			for (var element : MenuSelectionManager.defaultManager().getSelectedPath())
				if (element instanceof JPopupMenu popup && popup.isShowing()
						&& ("microproject.ribbon.controlMenu." + commandId).equals(popup.getName()))
					UiComponentWalker.flatten(popup).stream()
						.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
						.filter(button -> button.isShowing() && button.getText() != null && !button.getText().isBlank()
							&& (text == null || text.equals(button.getText())))
						.findFirst().ifPresent(item::set);
			return item.get() != null;
		}, commandId + " menu did not show " + text);
		String chosen = item.get().getText();
		click(robot, item.get());
		GuiAcceptanceSupport.await(() -> MenuSelectionManager.defaultManager().getSelectedPath().length == 0,
			commandId + " menu did not close");
		robot.waitForIdle();
		return chosen;
	}

	private static List<Integer> fontSizes(NormalTask... tasks) throws Exception {
		var result = new java.util.concurrent.atomic.AtomicReference<List<Integer>>();
		SwingUtilities.invokeAndWait(() -> result.set(java.util.Arrays.stream(tasks).map(NormalTask::getFontSize).toList()));
		return result.get();
	}

	private static String selectionState(SpreadSheet sheet) throws Exception {
		var result = new java.util.concurrent.atomic.AtomicReference<String>();
		SwingUtilities.invokeAndWait(() -> {
			var rows = sheet.getSelectionModel();
			result.set("rows=" + java.util.Arrays.toString(sheet.getSelectedRows())
				+ " columns=" + java.util.Arrays.toString(sheet.getSelectedColumns())
				+ " anchor=" + rows.getAnchorSelectionIndex() + " lead=" + rows.getLeadSelectionIndex()
				+ " active=" + sheet.getSelection().getActiveRow() + "," + sheet.getSelection().getActiveColumn());
		});
		return result.get();
	}

	private JPopupMenu openTestFontSize(Robot robot) throws Exception {
		click(robot, findVisibleOrOverflowButton(robot, "RibbonFontSize"));
		var result = new java.util.concurrent.atomic.AtomicReference<JPopupMenu>();
		GuiAcceptanceSupport.await(() -> {
			for (var element : MenuSelectionManager.defaultManager().getSelectedPath())
				if (element instanceof JPopupMenu popup && popup.isShowing()
						&& "microproject.ribbon.controlMenu.RibbonFontSize".equals(popup.getName())) {
					result.set(popup);
					return true;
				}
			return false;
		}, "actual font size menu did not open");
		return result.get();
	}

	private static List<Integer> fontSelectionState(SpreadSheet sheet, int first, int second, int control, int col)
		throws Exception {
		var result = new java.util.concurrent.atomic.AtomicReference<List<Integer>>();
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(sheet.isCellSelected(first, col) && sheet.isCellSelected(second, col) && !sheet.isCellSelected(control, col));
			var rows = sheet.getSelectionModel();
			var cols = sheet.getColumnModel().getSelectionModel();
			result.set(List.of(rows.getAnchorSelectionIndex(), rows.getLeadSelectionIndex(),
				cols.getAnchorSelectionIndex(), cols.getLeadSelectionIndex(),
				sheet.getSelection().getActiveRow(), sheet.getSelection().getActiveColumn()));
		});
		return result.get();
	}

	private static void assertFontSizes(NormalTask first, NormalTask second, NormalTask control, int size) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(Integer.valueOf(size), first.getFontSize());
			assertEquals(Integer.valueOf(size), second.getFontSize());
			assertEquals(Integer.valueOf(10), control.getFontSize());
		});
	}

	// Project's Current Channel control inventory specifies both color controls as galleries.
	// Microsoft documents the Background Color gallery for selected sheet cells; this app retains
	// its persisted selected-task text-style contract and routes each chosen value through the
	// common task-format transaction, Undo stack and MPO serializer.
	@Test
	void taskColorGalleriesApplySelectedTasksWithUndoRedoAndMpoReload() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for color-gallery Robot acceptance.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("task-color-gallery-acceptance", undo), undo);
		project.initialize(false, false);
		NormalTask first = project.createScriptedTask();
		first.setName("Color gallery first");
		first.setFontFamily("Serif");
		first.setFontSize(14);
		first.setFontBold(true);
		first.setFontColor(0x123456);
		first.setFontBackground(0xF0F0F0);
		NormalTask second = project.createScriptedTask();
		second.setName("Color gallery second");
		second.setFontItalic(true);
		second.setFontColor(0x654321);
		second.setFontBackground(0xE0E0E0);
		NormalTask untouched = project.createScriptedTask();
		untouched.setName("Color gallery untouched");
		untouched.setFontColor(0x228844);
		untouched.setFontBackground(0xEEEEEE);
		project.recalculate();
		undo.clear();
		long[] scheduleBefore = { first.getStart(), first.getEnd(), second.getStart(), second.getEnd() };

		showProject(project);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"color-gallery project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, first), nameColumn(sheet));
		robot.keyPress(KeyEvent.VK_SHIFT);
		click(robot, cellOnScreen(sheet, rowForTask(sheet, second), nameColumn(sheet)));
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).size() == 2
			&& manager.getCurrentFrame().getSelectedImpls(false).containsAll(List.of(first, second)),
			"physical Shift-click did not establish the two-task color-format selection");
		assertTrue(undo.canUndo() == false, "selection alone must not create an Undo edit");
		verifyInitialDirectColorGalleryKeyboard(robot, project, undo, first, second);
		ensureCompactColorGalleryMenuRoute(robot);
		verifyColorGalleryKeyboardAndAccessibility(robot, "RibbonFillColor", first, second, sheet);

		applyPhysicalGalleryColor(robot, "RibbonFillColor", "#00B050");
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0x00B050).equals(first.getFontBackground())
			&& Integer.valueOf(0x00B050).equals(second.getFontBackground()),
			"Background Color gallery did not format both selected tasks");
		assertEquals(Integer.valueOf(0x00B050), first.getFontBackground(), "the selected green fill should be committed");
		assertEquals(Integer.valueOf(0x123456), first.getFontColor(), "fill selection must preserve first task font color");
		assertEquals(Integer.valueOf(0x654321), second.getFontColor(), "fill selection must preserve second task font color");
		assertEquals(Integer.valueOf(0x228844), untouched.getFontColor(), "fill selection must preserve an unselected task");
		assertEquals(Integer.valueOf(0xEEEEEE), untouched.getFontBackground(), "fill selection must not format an unselected task");
		assertTrue(undo.canUndo(), "a palette selection must post one undoable formatting mutation");
		assertEquals(new Color(0x00B050), renderedTaskNameCell(sheet, first).getBackground(),
			"the spreadsheet renderer must show the selected fill color");
		click(robot, findVisibleOrOverflowButton(robot, "RibbonTopBarUndo"));
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0xF0F0F0).equals(first.getFontBackground())
			&& Integer.valueOf(0xE0E0E0).equals(second.getFontBackground()),
			"one Undo must restore both selected tasks' distinct original fills");
		click(robot, findVisibleOrOverflowButton(robot, "RibbonTopBarRedo"));
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0x00B050).equals(first.getFontBackground())
			&& Integer.valueOf(0x00B050).equals(second.getFontBackground()),
			"one Redo must reapply both selected-task fills");

		selectColorTasks(robot, sheet, first, second);
		applyPhysicalGalleryColor(robot, "RibbonFontColor", "#5B9BD5");
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0x5B9BD5).equals(first.getFontColor())
			&& Integer.valueOf(0x5B9BD5).equals(second.getFontColor()),
			"Font Color gallery did not format both selected tasks");
		assertEquals(Integer.valueOf(0x00B050), first.getFontBackground(), "font color selection must preserve first task fill");
		assertEquals(Integer.valueOf(0x00B050), second.getFontBackground(), "font color selection must preserve second task fill");
		assertEquals(Integer.valueOf(0x228844), untouched.getFontColor(), "font gallery must preserve unselected task data");
		assertEquals(new Color(0x5B9BD5), renderedTaskNameCell(sheet, first).getForeground(),
			"the spreadsheet renderer must show the selected font color");
		click(robot, findVisibleOrOverflowButton(robot, "RibbonTopBarUndo"));
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0x123456).equals(first.getFontColor())
			&& Integer.valueOf(0x654321).equals(second.getFontColor()),
			"one Undo must restore each selected task's original font color");
		click(robot, findVisibleOrOverflowButton(robot, "RibbonTopBarRedo"));
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0x5B9BD5).equals(first.getFontColor())
			&& Integer.valueOf(0x5B9BD5).equals(second.getFontColor()),
			"one Redo must reapply the selected font color");

		selectColorTasks(robot, sheet, first, second);
		applyPhysicalMoreColors(robot, "RibbonFillColor", 0x123ABC);
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0x123ABC).equals(first.getFontBackground())
			&& Integer.valueOf(0x123ABC).equals(second.getFontBackground()),
			"More Colors chooser selection did not reach the common fill-format command");
		click(robot, findVisibleOrOverflowButton(robot, "RibbonTopBarUndo"));
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0x00B050).equals(first.getFontBackground())
			&& Integer.valueOf(0x00B050).equals(second.getFontBackground()),
			"Undo after More Colors must restore the preceding gallery fill");
		click(robot, findVisibleOrOverflowButton(robot, "RibbonTopBarRedo"));
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0x123ABC).equals(first.getFontBackground())
			&& Integer.valueOf(0x123ABC).equals(second.getFontBackground()),
			"Redo after More Colors must restore its custom fill");
		assertArrayEquals(scheduleBefore, new long[] { first.getStart(), first.getEnd(), second.getStart(), second.getEnd() },
			"task formatting must preserve scheduled dates");

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(project, saved), "MPO save rejected the formatted task-color project");
		Project reloaded = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		Task reloadedFirst = taskNamed(reloaded, "Color gallery first");
		Task reloadedSecond = taskNamed(reloaded, "Color gallery second");
		Task reloadedUntouched = taskNamed(reloaded, "Color gallery untouched");
		assertEquals(Integer.valueOf(0x5B9BD5), reloadedFirst.getFontColor());
		assertEquals(Integer.valueOf(0x5B9BD5), reloadedSecond.getFontColor());
		assertEquals(Integer.valueOf(0x123ABC), reloadedFirst.getFontBackground());
		assertEquals(Integer.valueOf(0x123ABC), reloadedSecond.getFontBackground());
		assertEquals(Integer.valueOf(0x228844), reloadedUntouched.getFontColor());
		assertEquals(Integer.valueOf(0xEEEEEE), reloadedUntouched.getFontBackground());
		selectColorTasks(robot, sheet, first, second);
		verifyColorGalleryEscapeDismissal(robot, "RibbonFillColor");

		SwingUtilities.invokeAndWait(() -> {
			sheet.clearSelection();
			manager.setButtonState(null, project);
		});
		AbstractButton noSelectionButton = findVisibleOrOverflowButton(robot, "RibbonFillColor");
		assertFalse(noSelectionButton.isEnabled(), "color galleries must disable without a selected task");
		clickDisabled(robot, noSelectionButton);
		GuiAcceptanceSupport.await(() -> !galleryPopup(noSelectionButton).isVisible(),
			"an unselected gallery must not open or mutate the project");
		assertEquals(Integer.valueOf(0x123ABC), first.getFontBackground(), "no-selection activation must leave formatting unchanged");

		clickUntilSelected(robot, window, sheet, rowForTask(sheet, first), nameColumn(sheet));
		project.setReadOnly(true);
		SwingUtilities.invokeAndWait(() -> manager.setButtonState(null, project));
		AbstractButton readOnlyButton = findVisibleOrOverflowButton(robot, "RibbonFontColor");
		assertFalse(readOnlyButton.isEnabled(), "color galleries must disable for a read-only project");
		clickDisabled(robot, readOnlyButton);
		GuiAcceptanceSupport.await(() -> !galleryPopup(readOnlyButton).isVisible(),
			"read-only activation must not open the gallery");
		assertEquals(Integer.valueOf(0x5B9BD5), first.getFontColor(), "read-only activation must leave task formatting unchanged");
		project.setReadOnly(false);
	}

	private void applyPhysicalGalleryColor(Robot robot, String commandId, String rgb) throws Exception {
		AbstractButton command = findVisibleOrOverflowButton(robot, commandId);
		JPopupMenu popup = galleryPopup(command);
		click(robot, command);
		GuiAcceptanceSupport.await(popup::isShowing, commandId + " color gallery did not open");
		assertGalleryWithinVisibleDisplay(popup, commandId);
		JToggleButton swatch = UiComponentWalker.flatten(popup).stream()
			.filter(JToggleButton.class::isInstance).map(JToggleButton.class::cast)
			.filter(button -> rgb.equals(button.getActionCommand())).findFirst()
			.orElseThrow(() -> new AssertionError(commandId + " is missing palette color " + rgb));
		click(robot, swatch);
		GuiAcceptanceSupport.await(() -> !popup.isShowing(), commandId + " gallery did not close after selection");
	}

	/** Exercise a fitting direct gallery without sacrificing the separate collapsed-menu route. */
	private void verifyInitialDirectColorGalleryKeyboard(Robot robot, Project project, DataFactoryUndoController undo,
		NormalTask first, NormalTask second) throws Exception {
		boolean strictCompact = "true".equalsIgnoreCase(System.getenv("MICROPROJECT_GUI_REQUIRE_COMPACT_COLOR_GALLERY"));
		Rectangle initialBounds = boundsOnScreen(window);
		for (String commandId : List.of("RibbonFillColor", "RibbonFontColor")) {
			AbstractButton direct = RibbonGuiSupport.findDirectVisibleButton(window.getRibbonPanel(), commandId);
			if (strictCompact) assertNotNull(direct, "dedicated compact diagnostic requires the fitting direct command: "
				+ commandId + " at " + initialBounds);
			com.microproject.ui.testsupport.GuiRunRecorder.step("compact-color-gallery-initial", java.util.Map.of(
				"command", commandId, "windowWidth", initialBounds.width, "windowHeight", initialBounds.height,
				"direct", direct != null, "strictCompact", strictCompact));
			// At other actual desktop widths the same command may already be collapsed.
			// The required collapsed-menu keyboard route below is never skipped.
			if (direct == null) continue;
			Rectangle directBounds = boundsOnScreen(direct);
			Integer firstFill = first.getFontBackground(), secondFill = second.getFontBackground();
			Integer firstColor = first.getFontColor(), secondColor = second.getFontColor();
			boolean dirty = project.isGroupDirty();
			long revision = project.getMutationState().revision();
			int edits = undo.getEditNames().size();
			JPopupMenu popup = galleryPopup(direct);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, commandId + " direct KeyTip readiness");
			// Product KeyTips H BC / H FC, not an asserted Microsoft Project binding.
			// Actual Robot keyboard input must open this exact direct button's gallery.
			press(robot, KeyEvent.VK_ALT);
			press(robot, KeyEvent.VK_H);
			press(robot, "RibbonFillColor".equals(commandId) ? KeyEvent.VK_B : KeyEvent.VK_F);
			press(robot, KeyEvent.VK_C);
			GuiAcceptanceSupport.await(popup::isShowing, commandId + " direct KeyTip did not open its gallery");
			assertTrue(popup.getInvoker() == direct, commandId + " keyboard activated a different gallery host");
			assertGalleryWithinVisibleDisplay(popup, commandId + " direct keyboard gallery");
			JToggleButton swatch = UiComponentWalker.flatten(popup).stream().filter(JToggleButton.class::isInstance)
				.map(JToggleButton.class::cast).findFirst().orElseThrow();
			assertTrue(requestFocus(swatch), commandId + " keyboard swatch did not accept focus");
			GuiAcceptanceSupport.await(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == swatch,
				commandId + " direct keyboard gallery did not focus its swatch");
			press(robot, KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !popup.isShowing()
				&& KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow() == window,
				commandId + " direct keyboard Escape did not close and restore the owner");
			assertEquals(firstFill, first.getFontBackground());
			assertEquals(secondFill, second.getFontBackground());
			assertEquals(firstColor, first.getFontColor());
			assertEquals(secondColor, second.getFontColor());
			assertEquals(dirty, project.isGroupDirty());
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(edits, undo.getEditNames().size());
			assertTrue(manager.getCurrentFrame().getSelectedImpls(false).containsAll(List.of(first, second))
				&& manager.getCurrentFrame().getSelectedImpls(false).size() == 2, "direct Escape changed selected tasks");
			com.microproject.ui.testsupport.GuiRunRecorder.step("compact-color-gallery-direct-keyboard", java.util.Map.of(
				"command", commandId, "width", directBounds.width, "height", directBounds.height,
				"x", directBounds.x, "y", directBounds.y, "popupShowing", popup.isShowing(), "ownerRestored", true));
		}
	}

	/** Choose a supported real frame width where both commands are actual submenu hosts. */
	private void ensureCompactColorGalleryMenuRoute(Robot robot) throws Exception {
		Rectangle initial = boundsOnScreen(window);
		int minimum = MainRibbonFrame.MINIMUM_SIZE.width;
		for (int width = initial.width; ; width = Math.max(minimum, width - 64)) {
			int target = width;
			if (target != initial.width) SwingUtilities.invokeAndWait(() -> window.setSize(target, initial.height));
			GuiAcceptanceSupport.await(() -> com.microproject.ui.util.SwingUiDispatcher.callAndWait(() ->
				window.getWidth() == target && window.getRibbonPanel().getWidth() <= target),
				"compact color-gallery frame did not reach supported width " + target);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "compact color-gallery layout at " + target);
			boolean menuRoute = com.microproject.ui.util.SwingUiDispatcher.callAndWait(() ->
				hasCollapsedColorMenu("RibbonFillColor") && hasCollapsedColorMenu("RibbonFontColor"));
			if (menuRoute) {
				Rectangle measured = boundsOnScreen(window);
				assertTrue(measured.width >= minimum && measured.width <= initial.width, "invalid compact frame width " + measured);
				com.microproject.ui.testsupport.GuiRunRecorder.step("compact-color-gallery-layout", java.util.Map.of(
					"initialWidth", initial.width, "windowWidth", measured.width, "windowHeight", measured.height,
					"minimumWidth", minimum, "collapsedMenus", true));
				return;
			}
			if (width <= minimum) throw new AssertionError("No physical collapsed color-gallery route down to supported width " + minimum);
		}
	}

	private boolean hasCollapsedColorMenu(String commandId) {
		for (Component component : UiComponentWalker.flatten(window.getRibbonPanel())) {
			if (!(component instanceof AbstractButton button) || !button.isShowing() || !button.isEnabled()) continue;
			if (button.getClientProperty(com.microproject.ui.ribbon.ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY) instanceof JPopupMenu popup
				&& UiComponentWalker.flatten(popup).stream().anyMatch(child -> child instanceof JMenu menu
					&& commandId.equals(RibbonGuiSupport.buttonId(menu)) && menu.isEnabled())) return true;
		}
		return false;
	}

	private void verifyColorGalleryKeyboardAndAccessibility(Robot robot, String commandId,
		NormalTask first, NormalTask second, SpreadSheet sheet) throws Exception {
		AbstractButton command = findVisibleOrOverflowButton(robot, commandId);
		JPopupMenu popup = galleryPopup(command);
		assertTrue(command instanceof JMenu, commandId + " must expose a keyboard-operable submenu host");
		assertTrue(command.getParent() instanceof JPopupMenu parent && parent.isShowing(),
			commandId + " must be mounted inside the physically opened overflow");
		Rectangle menuBounds = boundsOnScreen(command);
		com.microproject.ui.testsupport.GuiRunRecorder.step("compact-color-gallery-menu", java.util.Map.of(
			"command", commandId, "host", command.getClass().getName(), "parentShowing", true,
			"width", menuBounds.width, "height", menuBounds.height, "x", menuBounds.x, "y", menuBounds.y));
		openGalleryWithKeyboard(robot, (JMenu) command, popup, commandId);
		assertGalleryWithinVisibleDisplay(popup, commandId);
		JToggleButton firstSwatch = UiComponentWalker.flatten(popup).stream()
			.filter(JToggleButton.class::isInstance).map(JToggleButton.class::cast)
			.filter(button -> "#00B050".equals(button.getActionCommand())).findFirst()
			.orElseThrow(() -> new AssertionError(commandId + " gallery has no keyboard-selectable green swatch"));
		assertTrue(firstSwatch.isFocusable(), "gallery swatches must be keyboard focusable");
		assertTrue(firstSwatch.getAccessibleContext().getAccessibleName() != null
			&& !firstSwatch.getAccessibleContext().getAccessibleName().isBlank(),
			"gallery swatches must expose their color name and value");
		JButton moreColors = UiComponentWalker.flatten(popup).stream().filter(JButton.class::isInstance)
			.map(JButton.class::cast).filter(TaskInformationRibbonGuiAcceptanceTest::isMoreColorsAction)
			.findFirst().orElseThrow(() -> new AssertionError(commandId + " gallery has no More Colors action"));
		assertTrue(moreColors.isFocusable(), "gallery actions must be keyboard focusable");
		assertTrue(moreColors.getAccessibleContext().getAccessibleName() != null
			&& !moreColors.getAccessibleContext().getAccessibleName().isBlank(),
			"gallery actions must expose an accessible name");
		assertTrue(requestFocus(firstSwatch), commandId + " gallery swatch did not accept keyboard focus");
		GuiAcceptanceSupport.await(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == firstSwatch,
			commandId + " gallery did not deliver actual focus to the keyboard swatch");
		press(robot, KeyEvent.VK_SPACE);
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0x00B050).equals(first.getFontBackground())
			&& Integer.valueOf(0x00B050).equals(second.getFontBackground()),
			commandId + " gallery Space did not select the focused swatch");
		assertTrue(!popup.isShowing(), commandId + " keyboard color selection must close the gallery");
		click(robot, findVisibleOrOverflowButton(robot, "RibbonTopBarUndo"));
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0xF0F0F0).equals(first.getFontBackground())
			&& Integer.valueOf(0xE0E0E0).equals(second.getFontBackground()),
			commandId + " keyboard-selected color was not undoable");
		selectColorTasks(robot, sheet, first, second);

		command = findVisibleOrOverflowButton(robot, commandId);
		popup = galleryPopup(command);
		assertTrue(command instanceof JMenu, commandId + " must expose More Colors to keyboard navigation");
		openGalleryWithKeyboard(robot, (JMenu) command, popup, commandId + " More Colors");
		JButton keyboardMoreColors = UiComponentWalker.flatten(popup).stream().filter(JButton.class::isInstance)
			.map(JButton.class::cast).filter(TaskInformationRibbonGuiAcceptanceTest::isMoreColorsAction)
			.findFirst().orElseThrow(() -> new AssertionError(commandId + " gallery has no keyboard More Colors action"));
		assertTrue(requestFocus(keyboardMoreColors), "More Colors row did not accept keyboard focus");
		GuiAcceptanceSupport.await(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == keyboardMoreColors,
			"More Colors row did not receive keyboard focus before Enter");
		press(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> findColorChooserDialog() != null,
			"keyboard Enter on More Colors did not open the color chooser");
		Dialog chooserDialog = findColorChooserDialog();
		JColorChooser chooser = UiComponentWalker.flatten(chooserDialog).stream()
			.filter(JColorChooser.class::isInstance).map(JColorChooser.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("keyboard More Colors dialog has no color chooser"));
		SwingUtilities.invokeAndWait(() -> chooser.setColor(new Color(0x123ABC)));
		String okText = javax.swing.UIManager.getString("ColorChooser.okText");
		AbstractButton ok = UiComponentWalker.flatten(chooserDialog).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast)
			.filter(button -> okText == null ? "OK".equalsIgnoreCase(button.getText()) : okText.equals(button.getText()))
			.findFirst().orElseThrow(() -> new AssertionError("keyboard More Colors dialog has no OK button"));
		click(robot, ok);
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0x123ABC).equals(first.getFontBackground())
			&& Integer.valueOf(0x123ABC).equals(second.getFontBackground()),
			"keyboard More Colors confirmation did not apply its color");
		click(robot, findVisibleOrOverflowButton(robot, "RibbonTopBarUndo"));
		GuiAcceptanceSupport.await(() -> Integer.valueOf(0xF0F0F0).equals(first.getFontBackground())
			&& Integer.valueOf(0xE0E0E0).equals(second.getFontBackground()),
			"keyboard More Colors change was not undoable");
		selectColorTasks(robot, sheet, first, second);

	}

	private void verifyColorGalleryEscapeDismissal(Robot robot, String commandId) throws Exception {
		AbstractButton command = findVisibleOrOverflowButton(robot, commandId);
		JPopupMenu popup = galleryPopup(command);
		assertTrue(command instanceof JMenu, commandId + " must expose Escape dismissal from the keyboard");
		boolean originallyFocusable = command.isFocusable();
		openGalleryWithKeyboard(robot, (JMenu) command, popup, commandId + " Escape");
		JPopupMenu escapePopup = popup;
		JPopupMenu ribbonOverflow = (JPopupMenu) command.getParent();
		assertTrue(ribbonOverflow.isShowing(), commandId + " Escape test requires the outer ribbon overflow popup to be visible");
		JToggleButton focusSwatch = UiComponentWalker.flatten(escapePopup).stream()
			.filter(JToggleButton.class::isInstance).map(JToggleButton.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError(commandId + " Escape gallery has no focus target"));
		assertTrue(requestFocus(focusSwatch), commandId + " Escape gallery could not focus a swatch");
		press(robot, KeyEvent.VK_TAB);
		GuiAcceptanceSupport.await(() -> {
			Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			return focus != null && SwingUtilities.isDescendingFrom(focus, escapePopup);
			}, commandId + " gallery Tab navigation did not move focus within the popup");
		ConcurrentLinkedQueue<String> escapeDispatch = new ConcurrentLinkedQueue<>();
		java.awt.KeyEventDispatcher escapeProbe = event -> {
			if (event.getKeyCode() == KeyEvent.VK_ESCAPE) {
				escapeDispatch.add("id=" + event.getID() + ", source=" + event.getSource().getClass().getName()
					+ ", focus=" + KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
					+ ", selected=" + java.util.Arrays.stream(MenuSelectionManager.defaultManager().getSelectedPath())
						.map(element -> element.getComponent().getClass().getSimpleName()).toList());
			}
			return false;
		};
		KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(escapeProbe);
		try {
			robot.keyPress(KeyEvent.VK_ESCAPE);
			robot.keyRelease(KeyEvent.VK_ESCAPE);
			robot.waitForIdle();
			GuiAcceptanceSupport.await(() -> !escapePopup.isShowing(), commandId + " gallery Escape did not dismiss the popup");
			GuiAcceptanceSupport.await(() -> {
				KeyboardFocusManager focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
				return focusManager.getActiveWindow() == window;
			}, commandId + " gallery dismissal did not restore keyboard focus to its ribbon menu item");
		System.out.println("[COLOR_GALLERY_ESCAPE_TRACE] afterGalleryEscape focusOwner="
			+ KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
			+ ", selectedPath=" + java.util.Arrays.stream(MenuSelectionManager.defaultManager().getSelectedPath())
				.map(element -> element.getComponent().getClass().getSimpleName()).toList());
			assertTrue(ribbonOverflow.isShowing(), commandId + " first Escape should dismiss only the nested gallery; the outer ribbon popup must remain visible");
			press(robot, KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !ribbonOverflow.isShowing(), commandId + " second Escape did not dismiss the visible outer ribbon overflow popup; dispatch=" + escapeDispatch);
		System.out.println("[COLOR_GALLERY_ESCAPE_TRACE] outerDismissed=true, keyDispatch=" + escapeDispatch);
			assertTrue(escapeDispatch.stream().anyMatch(event -> event.contains("id=" + KeyEvent.KEY_PRESSED)
				&& event.contains("source=com.microproject.ui.ribbon.RibbonControlPopups$ExistingPopupMenu")),
				commandId + " second Escape did not dispatch to the focused ribbon menu item: " + escapeDispatch);
		} finally {
			KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(escapeProbe);
		}
		GuiAcceptanceSupport.await(() -> {
			KeyboardFocusManager focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
			return focusManager.getFocusedWindow() == window && focusManager.getActiveWindow() == window;
			}, commandId + " outer ribbon popup dismissal did not return focus to its window");
		String outerEscapeAction = "microproject.dismissRibbonOverflow." + escapePopup.getName();
		assertEquals(originallyFocusable, command.isFocusable(),
			commandId + " outer popup dismissal must restore the menu item's original focusability");
		assertNotEquals(outerEscapeAction, command.getInputMap(JComponent.WHEN_FOCUSED)
			.get(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0)),
			commandId + " outer popup dismissal must restore the menu item's original Escape binding");
	}

	private boolean showingRibbonCommand(String commandId) throws Exception {
		boolean[] showing = new boolean[1];
		SwingUtilities.invokeAndWait(() -> showing[0] = UiComponentWalker.flatten(window).stream()
			.anyMatch(component -> component instanceof AbstractButton button && button.isShowing()
				&& commandId.equals(RibbonGuiSupport.buttonId(button))));
		return showing[0];
	}

	private void selectColorTasks(Robot robot, SpreadSheet sheet, NormalTask first, NormalTask second) throws Exception {
		// Both rows may still be selected. Shift-click extends from the last plain click, so always make it.
		click(robot, cellOnScreen(sheet, rowForTask(sheet, first), nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).equals(List.of(first)),
			"physical click did not select only the first color-format task");
		robot.keyPress(KeyEvent.VK_SHIFT);
		click(robot, cellOnScreen(sheet, rowForTask(sheet, second), nameColumn(sheet)));
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).size() == 2
			&& manager.getCurrentFrame().getSelectedImpls(false).containsAll(List.of(first, second)),
			"physical Shift-click did not restore the two-task color-format selection");
	}

	@Test
	void taskColorGalleryEscapeFromDirectRibbonButton() throws Exception {
		boolean strictWide = "true".equalsIgnoreCase(System.getenv("MICROPROJECT_GUI_REQUIRE_WIDE_COLOR_GALLERY"));
		if (strictWide) {
			assertTrue(System.getProperty("os.name", "").startsWith("Windows"), "The wide diagnostic requires Windows");
			assertFalse(GraphicsEnvironment.isHeadless(), "The wide diagnostic requires a physical desktop");
		} else {
			Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for direct color-gallery Escape acceptance.");
		}
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("task-color-gallery-direct-escape", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Direct color gallery target");
		project.recalculate();
		undo.clear();
		showProject(project);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"direct color-gallery project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, task), nameColumn(sheet));
		SwingUtilities.invokeAndWait(() -> window.setExtendedState(JFrame.MAXIMIZED_BOTH));
		robot.waitForIdle();
		var config = com.microproject.ui.util.SwingUiDispatcher.callAndWait(window::getGraphicsConfiguration);
		var scale = config.getDefaultTransform();
		var screen = Toolkit.getDefaultToolkit().getScreenSize();
		var windowBounds = com.microproject.ui.util.SwingUiDispatcher.callAndWait(window::getBounds);
		String display = "screen=" + screen + ", window=" + windowBounds + ", scale=" + scale;
		com.microproject.ui.testsupport.GuiRunRecorder.step("direct-color-gallery-display", java.util.Map.of(
			"screenWidth", screen.width, "screenHeight", screen.height, "windowWidth", windowBounds.width,
			"windowHeight", windowBounds.height, "scaleX", scale.getScaleX(), "scaleY", scale.getScaleY(), "strictWide", strictWide));
		if (strictWide) {
			assertEquals(1.0, scale.getScaleX(), 0.001, display);
			assertEquals(1.0, scale.getScaleY(), 0.001, display);
			GuiAcceptanceSupport.await(() -> RibbonGuiSupport.findDirectVisibleButton(window.getRibbonPanel(), "RibbonFillColor") != null,
				"Required direct ribbon color gallery is not physically visible: " + display);
		}
		AbstractButton directCommand = RibbonGuiSupport.findDirectVisibleButton(window.getRibbonPanel(), "RibbonFillColor");
		if (strictWide) assertNotNull(directCommand, "Required direct ribbon command disappeared: " + display);
		else Assumptions.assumeTrue(directCommand != null,
			display + "; Direct ribbon color gallery requires full-width desktop; overflow coverage is provided by "
				+ "taskColorGalleriesApplySelectedTasksWithUndoRedoAndMpoReload");
		var buttonBounds = boundsOnScreen(directCommand);
		com.microproject.ui.testsupport.GuiRunRecorder.step("direct-color-gallery-button", java.util.Map.of(
			"command", RibbonGuiSupport.buttonId(directCommand), "x", buttonBounds.x, "y", buttonBounds.y,
			"width", buttonBounds.width, "height", buttonBounds.height, "overflow", false));
		if (strictWide) DialogScreenshotArtifacts.captureScreen(boundsOnScreen(window).intersection(config.getBounds()), "issue3811-direct-before");
		Integer fillBefore = task.getFontBackground();
		boolean dirtyBefore = project.isGroupDirty();
		long revisionBefore = project.getMutationState().revision();
		int undoBefore = undo.getEditNames().size();
		JPopupMenu popup = galleryPopup(directCommand);
		click(robot, directCommand);
		GuiAcceptanceSupport.await(popup::isShowing, "direct ribbon color command did not open the gallery");
		assertGalleryWithinVisibleDisplay(popup, "direct color gallery");
		JToggleButton swatch = UiComponentWalker.flatten(popup).stream().filter(JToggleButton.class::isInstance)
			.map(JToggleButton.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("direct color gallery has no keyboard focus target"));
		assertTrue(requestFocus(swatch), "direct gallery swatch did not accept keyboard focus");
		GuiAcceptanceSupport.await(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == swatch,
			"direct gallery did not deliver keyboard focus to its swatch");
		if (strictWide) DialogScreenshotArtifacts.captureScreen(boundsOnScreen(window).union(boundsOnScreen(popup)).intersection(config.getBounds()), "issue3811-direct-open");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !popup.isShowing(), "direct gallery Escape did not dismiss its popup");
		GuiAcceptanceSupport.await(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow() == window,
			"direct gallery Escape did not restore focus to the ribbon window");
		var focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		assertTrue(focus == null || !SwingUtilities.isDescendingFrom(focus, popup), "Escape left focus in the dismissed gallery");
		assertEquals(fillBefore, task.getFontBackground());
		assertEquals(dirtyBefore, project.isGroupDirty());
		assertEquals(revisionBefore, project.getMutationState().revision());
		assertEquals(undoBefore, undo.getEditNames().size());
		com.microproject.ui.testsupport.GuiRunRecorder.step("direct-color-gallery-escape", java.util.Map.of(
			"popupShowing", popup.isShowing(), "ownerWindowRestored", true,
			"focusOwner", focus == null ? "none" : focus.getClass().getName()));
		if (strictWide) DialogScreenshotArtifacts.captureScreen(boundsOnScreen(window).intersection(config.getBounds()), "issue3811-direct-after");
	}

	private void openGalleryWithKeyboard(Robot robot, JMenu command, JPopupMenu popup, String diagnosticName)
		throws Exception {
		assertTrue(command.getParent() instanceof JPopupMenu,
			diagnosticName + " keyboard host is not inside the parent popup");
		JPopupMenu parent = (JPopupMenu) command.getParent();
		GuiAcceptanceSupport.await(parent::isShowing, diagnosticName + " parent popup is not visible");
		press(robot, KeyEvent.VK_HOME);
		robot.waitForIdle();
		int limit = parent.getComponentCount() + 2;
		for (int attempt = 0; attempt < limit && !isMenuPathSelected(command); attempt++) {
			press(robot, KeyEvent.VK_DOWN);
			robot.waitForIdle();
		}
		assertTrue(isMenuPathSelected(command), diagnosticName + " keyboard navigation did not select the color menu");
		press(robot, KeyEvent.VK_RIGHT);
		GuiAcceptanceSupport.await(popup::isShowing, diagnosticName + " color gallery did not open with the keyboard");
	}

	private static boolean isMenuPathSelected(JMenu command) {
		for (MenuElement element : MenuSelectionManager.defaultManager().getSelectedPath()) {
			if (element.getComponent() == command) return true;
		}
		return false;
	}

	private static boolean requestFocus(Component component) throws Exception {
		boolean[] focused = new boolean[1];
		SwingUtilities.invokeAndWait(() -> focused[0] = component.requestFocusInWindow());
		return focused[0];
	}

	private static void assertGalleryWithinVisibleDisplay(JPopupMenu popup, String commandId) throws Exception {
		Rectangle[] popupBounds = new Rectangle[1];
		Rectangle[] displayBounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			Point origin = popup.getLocationOnScreen();
			popupBounds[0] = new Rectangle(origin.x, origin.y, popup.getWidth(), popup.getHeight());
			GraphicsConfiguration configuration = popup.getGraphicsConfiguration();
			displayBounds[0] = configuration == null ? null : configuration.getBounds();
		});
		assertNotNull(displayBounds[0], commandId + " gallery has no display configuration");
		assertTrue(displayBounds[0].contains(popupBounds[0]),
			commandId + " gallery popup must stay within visible display bounds: " + popupBounds[0]);
	}

	private void applyPhysicalMoreColors(Robot robot, String commandId, int rgb) throws Exception {
		AbstractButton command = findVisibleOrOverflowButton(robot, commandId);
		JPopupMenu popup = galleryPopup(command);
		click(robot, command);
		GuiAcceptanceSupport.await(popup::isShowing, commandId + " gallery did not open before More Colors");
		JButton moreColors = UiComponentWalker.flatten(popup).stream()
			.filter(JButton.class::isInstance).map(JButton.class::cast)
			.filter(TaskInformationRibbonGuiAcceptanceTest::isMoreColorsAction).findFirst()
			.orElseThrow(() -> new AssertionError(commandId + " gallery is missing More Colors"));
		click(robot, moreColors);
		Dialog chooserDialog = null;
		try {
			GuiAcceptanceSupport.await(() -> findColorChooserDialog() != null,
				"More Colors did not open the color chooser dialog");
			chooserDialog = findColorChooserDialog();
			JColorChooser chooser = UiComponentWalker.flatten(chooserDialog).stream()
				.filter(JColorChooser.class::isInstance).map(JColorChooser.class::cast).findFirst()
				.orElseThrow(() -> new AssertionError("More Colors dialog has no color chooser"));
			SwingUtilities.invokeAndWait(() -> chooser.setColor(new Color(rgb)));
			String okText = javax.swing.UIManager.getString("ColorChooser.okText");
			AbstractButton ok = UiComponentWalker.flatten(chooserDialog).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(button -> okText == null ? "OK".equalsIgnoreCase(button.getText()) : okText.equals(button.getText()))
				.findFirst().orElseThrow(() -> new AssertionError("More Colors dialog has no visible OK button"));
			click(robot, ok);
			Dialog confirmedDialog = chooserDialog;
			GuiAcceptanceSupport.await(() -> !confirmedDialog.isShowing(), "More Colors dialog did not close after confirmation");
		} finally {
			if (chooserDialog != null && chooserDialog.isShowing()) {
				Dialog opened = chooserDialog;
				SwingUtilities.invokeAndWait(opened::dispose);
			}
		}
	}

	private static boolean isMoreColorsAction(JButton button) {
		return button.getName() != null && button.getName().endsWith(".more-colors");
	}

	private static Dialog findColorChooserDialog() {
		for (Window candidate : Window.getWindows()) {
			if (candidate instanceof Dialog dialog && dialog.isShowing()
				&& UiComponentWalker.flatten(dialog).stream().anyMatch(JColorChooser.class::isInstance))
				return dialog;
		}
		return null;
	}

	private static JPopupMenu galleryPopup(AbstractButton button) {
		return (JPopupMenu) button.getClientProperty("MicroProject.ribbon.controlMenu");
	}

	@Test
	void physicalReportGanttOutputUsesTheDocumentGanttWithoutLeavingReport(@org.junit.jupiter.api.io.TempDir Path folder) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("gantt-output-acceptance", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		task.setName("A-first");
		project.setName("A-project");
		project.setFileName("A-project.mpo");
		for (int n = 1; n <= 90; n++) {
			var row = project.createScriptedTask();
			row.setName(n == 90 ? "A-last" : "Line " + n);
			row.setDuration(CalendarOption.getInstance().getMillisPerDay());
		}
		task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		var completed = project.createScriptedTask();
		completed.setName("A-hidden");
		completed.setDuration(CalendarOption.getInstance().getMillisPerDay());
		project.recalculate();
		task.setPercentComplete(0.5);
		completed.setPercentComplete(1.0);
		assertEquals(0.5, task.getPercentComplete(), 0.0001, "Gantt must have a partially complete row");
		assertEquals(1.0, completed.getPercentComplete(), 0.0001, "excluded row must genuinely be complete");
		showProject(project);
		var activeFrame = manager.getCurrentFrame();
		SwingUtilities.invokeAndWait(() -> window.setAlwaysOnTop(false));
		NormalTask foreign = createTask();
		foreign.setName("B-foreign");
		Project second = foreign.getOwningProject();
		second.setName("B-project");
		second.setFileName("B-project.mpo");
		second.setUniqueId(project.getUniqueId() + 1);
		var bComplete = second.createScriptedTask();
		bComplete.setName("B-complete");
		bComplete.setDuration(CalendarOption.getInstance().getMillisPerDay());
		second.recalculate();
		bComplete.setPercentComplete(1.0);
		assertEquals(1.0, bComplete.getPercentComplete(), 0.0001);
		// A restored Report workspace doesn't visit Gantt during frame initialization.
		SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(second));
		SwingUtilities.invokeAndWait(() -> { });
		var previousWorkspace = WorkspaceTransferStore.restore();
		var other = new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
		var bReference = new com.microproject.ui.export.GanttPreviewGuiEvidence.PreviewReference(second);
		try {
			SwingUtilities.invokeAndWait(() -> {
				WorkspaceTransferStore.capture(new GraphicManager.Workspace());
				other.set(new DocumentFrame(manager, second, "b-report-restore-before-first-gantt") {
					@Override public com.microproject.ui.view.model.cache.ReferenceNodeModelCache getReferenceCache(boolean task) {
						return task ? bReference : super.getReferenceCache(false);
					}
				});
				other.get().activateView(MenuActionConstants.ACTION_REPORT);
			});
			SwingUtilities.invokeAndWait(() -> { }); // let deferred initial-view selection finish
		} finally {
			if (previousWorkspace == null) WorkspaceTransferStore.clear();
			else WorkspaceTransferStore.capture(previousWorkspace);
		}
		assertNull(other.get().getGanttViewIfInitialized(), "B started directly in its Report workspace");
		assertTrue(manager.getFrameManager().getAllFrames().size() >= 2, "both projects must be open");
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
			.anyMatch(w -> w instanceof MainRibbonFrame && w != window && w.isShowing()),
			"the foreign project window did not open");
		// Keep the first ribbon physically exposed on 1024-wide CI displays.
		SwingUtilities.invokeAndWait(() -> {
			for (Window w : Window.getWindows()) {
				if (w instanceof MainRibbonFrame && w != window && w.isShowing()) {
					Rectangle screen = w.getGraphicsConfiguration().getBounds();
					w.setLocation(screen.x + screen.width - 160, screen.y + 80);
				}
			}
			window.setLocation(0, 0);
			window.toFront();
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		activateWindow(robot, window);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() == activeFrame && activeFrame.isActive(),
			"the first document did not regain ownership after opening the second");
		var existingGantt = activeFrame.getGanttViewIfInitialized();
		assertNotNull(existingGantt, "the opened Gantt must already exist");
		var ganttFilter = ((com.microproject.ui.view.model.transform.NodeCacheTransformer)
			existingGantt.getCache().getVisibleNodes().getTransformer()).getTransformer();
		SwingUtilities.invokeAndWait(() -> ganttFilter.setUserFilterId("Filter.IncompleteTasks"));
		GuiAcceptanceSupport.await(() -> existingGantt.getCache().getVisibleNodes().getElements().stream()
			.noneMatch(n -> n instanceof com.microproject.ui.view.model.cache.GraphicNode g
				&& g.getNode().getImpl() == completed), "source Gantt must exclude the complete task before report output");
		SwingUtilities.invokeAndWait(() -> manager.showReportView());
		var frame = manager.getCurrentFrame();
		var report = frame.getActiveTopView();
		assertTrue(report instanceof ReportView);
		var hostedGantt = frame.getGanttViewIfInitialized();
		boolean wasDirty = project.isDirty();
		SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
		activateWindow(robot, window);
		AbstractButton reportTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ReportRibbonTask.title"));
		clickAndAwaitSelected(robot, reportTab, "Report ribbon did not open");
		click(robot, findShowingButtonByCommand("RibbonReportGanttOutput"));
		var preview = new java.util.concurrent.atomic.AtomicReference<com.microproject.ui.print.PrintPreviewFrame>();
		GuiAcceptanceSupport.await(() -> {
			for (Window candidate : Window.getWindows()) {
				if (candidate instanceof com.microproject.ui.print.PrintPreviewFrame pdf && pdf.isShowing()) {
					preview.set(pdf);
					return true;
				}
			}
			return false;
		}, "Gantt print preview did not open");
		var aCache = new java.util.concurrent.atomic.AtomicReference<com.microproject.ui.view.model.cache.NodeModelCache>();
		try {
			var documentField = com.microproject.ui.print.PrintPreviewFrame.class.getDeclaredField("document");
			documentField.setAccessible(true);
			var document = (GraphPageable) documentField.get(preview.get());
			var renderer = (com.microproject.ui.export.svg.GanttSVGRenderer) document.getRenderer();
			aCache.set(renderer.getParams().getCache());
			org.junit.jupiter.api.Assertions.assertSame(project, renderer.getProject());
			assertTrue(document.getNumberOfPages() >= 2, "fixture must paginate rather than fitting on one page");
			org.junit.jupiter.api.Assertions.assertSame(report, frame.getActiveTopView());
			org.junit.jupiter.api.Assertions.assertSame(hostedGantt, frame.getGanttViewIfInitialized(), "preview must not initialize a Gantt view");
			com.microproject.ui.export.GanttPreviewGuiEvidence.cancelThenSave(robot, preview.get(), folder,
				"A-first", "A-last", "A-hidden", "B-foreign");
			org.junit.jupiter.api.Assertions.assertSame(report, frame.getActiveTopView());
			org.junit.jupiter.api.Assertions.assertEquals(wasDirty, project.isDirty(), "output must not edit the document");
			org.junit.jupiter.api.Assertions.assertEquals("Filter.IncompleteTasks", ganttFilter.getUserFilterId());
			var bPreview = new java.util.concurrent.atomic.AtomicReference<GraphPageable>();
			SwingUtilities.invokeAndWait(() -> {
				bPreview.set(com.microproject.ui.print.PrintDocumentFactory.getInstance().createGanttPreview(other.get(), null, null));
				bPreview.get().preview();
			});
			try {
				assertNull(other.get().getGanttViewIfInitialized());
				assertTrue(other.get().getActiveTopView() instanceof ReportView);
				var output = com.microproject.ui.export.GanttPreviewGuiEvidence.saveThenCloseBeforeWriting(
					robot, bPreview.get(), bReference, folder.resolve("b.pdf"));
				assertTrue(output.contains("B-complete"), "B inherited A's incomplete-only filter");
				assertTrue(output.contains("B-foreign"));
				assertFalse(output.contains("A-first"));
			} finally {
				SwingUtilities.invokeAndWait(bPreview.get().getPrintPreviewFrame()::dispose);
			}
			var bCache = bPreview.get().getRenderer().getParams().getCache();
			GuiAcceptanceSupport.await(() -> !java.util.Arrays.asList(bCache.getNodeModelListeners()).contains(bCache),
				"disposed B preview is still registered");
			assertTrue(java.util.Arrays.asList(aCache.get().getNodeModelListeners()).contains(aCache.get()), "closing B removed A's preview cache");
			String again = com.microproject.ui.export.GanttPreviewGuiEvidence.saveOnce(robot, preview.get(), folder.resolve("a-again.pdf"));
			assertTrue(again.contains("A-first") && again.contains("A-last"));
			assertFalse(again.contains("A-hidden") || again.contains("B-complete"), "opening and closing B must leave A's projection intact");
		} finally {
			SwingUtilities.invokeAndWait(preview.get()::dispose);
			SwingUtilities.invokeAndWait(other.get()::cleanUp);
			SwingUtilities.invokeAndWait(bReference::close);
		}
		GuiAcceptanceSupport.await(() -> !java.util.Arrays.asList(aCache.get().getNodeModelListeners()).contains(aCache.get()),
			"disposed initialized-Gantt preview is still registered");
	}

	@Test
	void physicalReportPrintPreviewShowsEveryPageThroughTheSharedGraphPageableRoute() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot report preview coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("report-preview-acceptance", undo), undo);
		project.initialize(false, false);
		long day = CalendarOption.getInstance().getMillisPerDay();
		long reportStart = project.getStart();
		for (int index = 1; index <= 45; index++) {
			NormalTask task = (NormalTask)project.createLocalTaskNode(null).getImpl();
			task.setName("Report task " + index);
			if (index <= 2) {
				task.setStart(reportStart + (index - 1) * 7L * day);
				task.setDuration(index * day);
				task.setFixedCost(index * 125.5d);
			}
		}
		project.recalculate();
		NormalTask reportTaskOne = (NormalTask)taskNamed(project, "Report task 1");
		NormalTask reportTaskTwo = (NormalTask)taskNamed(project, "Report task 2");
		long taskOneStart = reportTaskOne.getStart();
		long taskTwoStart = reportTaskTwo.getStart();
		long taskOneWork = reportTaskOne.getWork(null);
		long taskTwoWork = reportTaskTwo.getWork(null);
		double taskOneCost = reportTaskOne.getCost();
		double taskTwoCost = reportTaskTwo.getCost();
		assertNotEquals(taskOneStart, taskTwoStart, "fixture tasks must have distinct dates");
		assertNotEquals(taskOneWork, taskTwoWork, "fixture tasks must have distinct work");
		assertNotEquals(taskOneCost, taskTwoCost, "fixture tasks must have distinct costs");
		showProject(project);
		SwingUtilities.invokeAndWait(() -> manager.showReportView());
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveTopView() instanceof ReportView
			&& manager.getCurrentFrame().getActiveTopView().isPrintable(),
			"the Report view did not prepare printable content");
		ReportView reportView = (ReportView)manager.getCurrentFrame().getActiveTopView();
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		JComboBox<?> reportSelector = UiComponentWalker.flatten(reportView).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("Report selector was not rendered"));
		int taskReportIndex = -1;
		for (int index = 0; index < reportSelector.getItemCount(); index++) {
			if ("Task Information".equals(((ReportDefinition)reportSelector.getItemAt(index)).getName())) {
				taskReportIndex = index;
				break;
			}
		}
		assertTrue(taskReportIndex >= 0, "the rendered report selector must expose Task Information");
		String taskReportName = ((ReportDefinition)reportSelector.getItemAt(taskReportIndex)).getDisplayName();
		String alternateReport = ((ReportDefinition)reportSelector.getItemAt(reportSelector.getItemCount() - 1)).getDisplayName();
		click(robot, reportSelector);
		robot.keyPress(KeyEvent.VK_END);
		robot.keyRelease(KeyEvent.VK_END);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> reportView.getPrintable().model().title().equals(alternateReport),
			"physical report selection did not update the rendered report model");
		click(robot, reportSelector);
		robot.keyPress(KeyEvent.VK_HOME);
		robot.keyRelease(KeyEvent.VK_HOME);
		for (int index = 0; index < taskReportIndex; index++) {
			robot.keyPress(KeyEvent.VK_DOWN);
			robot.keyRelease(KeyEvent.VK_DOWN);
		}
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> reportView.getPrintable().model().title().equals(taskReportName),
			"physical report selection did not select Task Information by its configured report name");

		previousReportChooser = UiServices.getFileChooserProvider();
		reportCsvOutput = Files.createTempFile("report-view-export-", ".csv");
		Files.deleteIfExists(reportCsvOutput);
		List<UiServices.FileChooserOptions> requestedOptions = new CopyOnWriteArrayList<>();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				throw new AssertionError("Report View must use the shared save chooser contract");
			}
			@Override public String chooseFileName(UiServices.FileChooserOptions options, Object parent) {
				requestedOptions.add(options);
				return reportCsvOutput.toString();
			}
		});
		String exportCsvLabel = com.microproject.i18n.Messages.getString("ReportView.ExportCsv");
		AbstractButton exportCsv = UiComponentWalker.flatten(reportView).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> exportCsvLabel.equals(button.getText()) && button.isShowing())
			.findFirst().orElseThrow(() -> new AssertionError("Report View CSV button not visible: " + exportCsvLabel));
		activateWindow(robot, window);
		click(robot, exportCsv);
		GuiAcceptanceSupport.await(() -> Files.exists(reportCsvOutput), "physical Report View CSV route did not create its file");
		assertEquals(new UiServices.FileChooserOptions(true, "report.csv",
			exportCsvLabel, "CSV (*.csv)", "csv"), requestedOptions.get(0));
		String csv = Files.readString(reportCsvOutput, java.nio.charset.StandardCharsets.UTF_8);
		var taskModel = manager.getCurrentFrame().getTaskModel();
		var taskCache = manager.getCurrentFrame().createCache(true,
			com.microproject.reports.adapter.DataSourceProvider.TASK_REPORT_VIEW);
		taskCache.update();
		var renderedModel = reportView.getPrintable().model();
		String csvDiagnostics = "report=" + renderedModel.title() + " columns="
			+ renderedModel.columns().stream().map(com.microproject.field.Field::getId).toList()
			+ " reportRows=" + renderedModel.rows() + " taskRootChildren="
			+ taskModel.getChildCount(taskModel.getRoot()) + " visibleTaskCache=" + taskCache.getSize();
		assertTrue(renderedModel.rows().stream().anyMatch(row -> row.stream().anyMatch(value -> "Report task 1".equals(value))),
			"the printable report must retain fixture rows before CSV export: " + csvDiagnostics);
		assertReportRowsMatchCsv(renderedModel, csv, csvDiagnostics);
		assertReportTaskValues(renderedModel, csvDiagnostics);
		assertEquals(taskOneStart, reportTaskOne.getStart(), "report selection/export must not mutate task 1 dates");
		assertEquals(taskTwoStart, reportTaskTwo.getStart(), "report selection/export must not mutate task 2 dates");
		assertEquals(taskOneWork, reportTaskOne.getWork(null), "report selection/export must not mutate task 1 work");
		assertEquals(taskTwoWork, reportTaskTwo.getWork(null), "report selection/export must not mutate task 2 work");
		assertEquals(taskOneCost, reportTaskOne.getCost(), 0.001d, "report selection/export must not mutate task 1 cost");
		assertEquals(taskTwoCost, reportTaskTwo.getCost(), 0.001d, "report selection/export must not mutate task 2 cost");

		GraphPageable pageable = PrintDocumentFactory.getInstance().createDocument(manager.getCurrentFrame(), false, false);
		assertNotNull(pageable, "report view must create the shared GraphPageable document");
		assertTrue(pageable.getNumberOfPages() >= 2, "fixture must exercise all-page preview rather than a single page");
		assertEveryReportPageRenders(pageable);

		AbstractButton fileTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("FileRibbonTask.title"));
		clickAndAwaitSelected(robot, fileTab, "Robot click did not select the File ribbon tab");
		click(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("RibbonPrint.text")));
		AbstractButton preview = findShowingButtonByCommand("RibbonPrintPreview");
		GuiAcceptanceSupport.awaitBackstagePrintPreviewReady(robot, preview);
		assertTrue(preview.isEnabled(), "report print preview must use the application's enabled Print Preview command");
		click(robot, preview);
		JFrame[] previewFrame = new JFrame[1];
		GuiAcceptanceSupport.await(() -> {
			for (Window candidate : Window.getWindows()) {
				if (candidate instanceof JFrame frame && frame.isShowing()
					&& UiComponentWalker.flatten(frame).stream().anyMatch(ReportPreview.class::isInstance)) {
					previewFrame[0] = frame;
					return true;
				}
			}
			return false;
		}, "physical Print Preview did not open the report preview");
		try {
			long pageLabels = UiComponentWalker.flatten(previewFrame[0]).stream()
				.filter(JLabel.class::isInstance).map(JLabel.class::cast)
				.filter(label -> java.util.stream.IntStream.rangeClosed(1, pageable.getNumberOfPages())
					.anyMatch(page -> com.microproject.i18n.Messages.format("ReportPreview.Page", page).equals(label.getText())))
				.count();
			assertEquals(pageable.getNumberOfPages(), pageLabels,
				"the visible report preview must include one labeled panel for every printable page");
		} finally {
			SwingUtilities.invokeAndWait(previewFrame[0]::dispose);
		}
		ByteArrayOutputStream savedReport = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, savedReport), "report fixture must save to MPO");
		Project reloaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(savedReport.toByteArray()));
		NormalTask reloadedOne = (NormalTask)taskNamed(reloaded, "Report task 1");
		NormalTask reloadedTwo = (NormalTask)taskNamed(reloaded, "Report task 2");
		assertEquals(taskOneStart, reloadedOne.getStart(), "MPO reload must preserve task 1 date");
		assertEquals(taskTwoStart, reloadedTwo.getStart(), "MPO reload must preserve task 2 date");
		assertEquals(reportTaskOne.getDuration(), reloadedOne.getDuration(), "MPO reload must preserve task 1 duration");
		assertEquals(reportTaskTwo.getDuration(), reloadedTwo.getDuration(), "MPO reload must preserve task 2 duration");
		assertEquals(taskOneCost, reloadedOne.getCost(), 0.001d, "MPO reload must preserve task 1 cost");
		assertEquals(taskTwoCost, reloadedTwo.getCost(), 0.001d, "MPO reload must preserve task 2 cost");
	}

	@Test
	void physicalProjectDetailsReportShowsProjectWorkAndCostAndExportsTheSameValues() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot report coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("project-details-acceptance", undo), undo);
		project.initialize(false, false);
		long day = CalendarOption.getInstance().getMillisPerDay();
		NormalTask task = (NormalTask)project.createLocalTaskNode(null).getImpl();
		task.setName("Project Details work fixture");
		task.setDuration(2L * day);
		task.setFixedCost(137.25d);
		Resource resource = project.getResourcePool().createScriptedResource();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
		assignment.setWork(2L * day, null);
		project.recalculate();
		var workField = com.microproject.configuration.Configuration.getFieldFromId("Field.work");
		var costField = com.microproject.configuration.Configuration.getFieldFromId("Field.cost");
		Object expectedWork = workField.getText(project, null);
		Object expectedCost = costField.getText(project, null);
		assertNotNull(expectedWork);
		assertNotNull(expectedCost);
		showProject(project);
		SwingUtilities.invokeAndWait(() -> manager.showReportView());
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveTopView() instanceof ReportView
			&& manager.getCurrentFrame().getActiveTopView().isPrintable(), "Report view did not prepare Project Details");
		ReportView reportView = (ReportView)manager.getCurrentFrame().getActiveTopView();
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		JComboBox<?> selector = UiComponentWalker.flatten(reportView).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("Report selector was not rendered"));
		int projectDetailsIndex = -1;
		for (int index = 0; index < selector.getItemCount(); index++) {
			if ("Project Details".equals(((ReportDefinition)selector.getItemAt(index)).getName())) {
				projectDetailsIndex = index;
				break;
			}
		}
		assertTrue(projectDetailsIndex >= 0, "rendered report selector must expose Project Details");
		click(robot, selector);
		robot.keyPress(KeyEvent.VK_HOME);
		robot.keyRelease(KeyEvent.VK_HOME);
		for (int index = 0; index < projectDetailsIndex; index++) {
			robot.keyPress(KeyEvent.VK_DOWN);
			robot.keyRelease(KeyEvent.VK_DOWN);
		}
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> reportView.getPrintable().model().title().equals(Messages.getString("Report.name.ProjectDetails")),
			"physical report selection did not render Project Details");
		var model = reportView.getPrintable().model();
		int workColumn = reportColumn(model, "Field.work");
		int costColumn = reportColumn(model, "Field.cost");
		assertEquals(expectedWork, model.rows().get(0).get(workColumn), "rendered Project Details Work must equal project Work");
		assertEquals(expectedCost, model.rows().get(0).get(costColumn), "rendered Project Details Cost must equal project Cost");
		var reportLabels = java.util.ResourceBundle.getBundle("com.microproject.reports.model.ReportLabels");
		assertEquals(reportLabels.getString("scheduled"), model.displayLabel(workColumn),
			"Project Details must render the scheduled Work label");
		assertEquals(reportLabels.getString("scheduled"), model.displayLabel(costColumn),
			"Project Details must render the scheduled Cost label");

		previousReportChooser = UiServices.getFileChooserProvider();
		reportCsvOutput = Files.createTempFile("project-details-report-", ".csv");
		Files.deleteIfExists(reportCsvOutput);
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				throw new AssertionError("Report View must use the shared save chooser contract");
			}
			@Override public String chooseFileName(UiServices.FileChooserOptions options, Object parent) {
				return reportCsvOutput.toString();
			}
		});
		String exportLabel = com.microproject.i18n.Messages.getString("ReportView.ExportCsv");
		AbstractButton export = UiComponentWalker.flatten(reportView).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(button -> exportLabel.equals(button.getText()) && button.isShowing())
			.findFirst().orElseThrow(() -> new AssertionError("CSV export button was not rendered"));
		click(robot, export);
		GuiAcceptanceSupport.await(() -> Files.exists(reportCsvOutput), "physical CSV export did not create a file");
		String csv = Files.readString(reportCsvOutput, java.nio.charset.StandardCharsets.UTF_8);
		assertReportRowsMatchCsv(model, csv, "Project Details values");
		try (var parser = org.apache.commons.csv.CSVParser.parse(csv.startsWith("\uFEFF") ? csv.substring(1) : csv,
			org.apache.commons.csv.CSVFormat.RFC4180)) {
			var records = parser.getRecords();
			assertEquals(String.valueOf(expectedWork), records.get(1).get(workColumn), "CSV Work must match project Work");
			assertEquals(String.valueOf(expectedCost), records.get(1).get(costColumn), "CSV Cost must match project Cost");
		}
		assertEquals(expectedWork, workField.getText(project, null),
			"report selection/export must not mutate project Work");
		assertEquals(expectedCost, costField.getText(project, null),
			"report selection/export must not mutate project Cost");
		GraphPageable pageable = PrintDocumentFactory.getInstance().createDocument(manager.getCurrentFrame(), false, false);
		assertNotNull(pageable, "Project Details must prepare the shared print document");
		assertEveryReportPageRenders(pageable);
	}

	@Test
	void physicalWhoDoesWhatReportShowsResourceGroupsTasksAndWorkTotalsWithoutMutatingProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot report coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("who-does-what-acceptance", undo), undo);
		project.initialize(false, false);
		long day = CalendarOption.getInstance().getMillisPerDay();
		NormalTask taskA1 = (NormalTask)project.createLocalTaskNode(null).getImpl();
		taskA1.setName("Who task A1");
		taskA1.setDuration(day);
		NormalTask taskA2 = (NormalTask)project.createLocalTaskNode(null).getImpl();
		taskA2.setName("Who task A2");
		taskA2.setDuration(day);
		NormalTask taskB1 = (NormalTask)project.createLocalTaskNode(null).getImpl();
		taskB1.setName("Who task B1");
		taskB1.setDuration(day);
		NormalTask taskB2 = (NormalTask)project.createLocalTaskNode(null).getImpl();
		taskB2.setName("Who task B2");
		taskB2.setDuration(day);
		Resource resourceA = project.getResourcePool().createScriptedResource();
		resourceA.setName("Who resource A");
		Resource resourceB = project.getResourcePool().createScriptedResource();
		resourceB.setName("Who resource B");
		Assignment a1 = AssignmentService.getInstance().newAssignment(taskA1, resourceA, 1.0d, 0L, this);
		Assignment a2 = AssignmentService.getInstance().newAssignment(taskA2, resourceA, 1.0d, 0L, this);
		Assignment b1 = AssignmentService.getInstance().newAssignment(taskB1, resourceB, 1.0d, 0L, this);
		Assignment b2 = AssignmentService.getInstance().newAssignment(taskB2, resourceB, 1.0d, 0L, this);
		a1.setWork(day, null);
		a2.setWork(2L * day, null);
		b1.setWork(3L * day, null);
		b2.setWork(4L * day, null);
		project.recalculate();
		undo.clear();
		List<NormalTask> tasks = List.of(taskA1, taskA2, taskB1, taskB2);
		List<Assignment> assignments = List.of(a1, a2, b1, b2);
		List<Long> taskStarts = tasks.stream().map(NormalTask::getStart).toList();
		List<Long> taskFinishes = tasks.stream().map(NormalTask::getEnd).toList();
		List<Long> taskWorks = tasks.stream().map(task -> task.getWork(null)).toList();
		List<Long> assignmentStarts = assignments.stream().map(Assignment::getStart).toList();
		List<Long> assignmentFinishes = assignments.stream().map(Assignment::getEnd).toList();
		List<Long> assignmentWorks = assignments.stream().map(assignment -> assignment.getWork(null)).toList();
		List<Double> assignmentUnits = assignments.stream().map(Assignment::getUnits).toList();
		List<String> assignmentLinks = assignments.stream()
			.map(assignment -> assignment.getTask().getId() + ":" + assignment.getResource().getId()).toList();
		List<Boolean> taskDirty = tasks.stream().map(NormalTask::isDirty).toList();
		List<Boolean> assignmentDirty = assignments.stream().map(Assignment::isDirty).toList();
		long projectStart = project.getStart();
		long projectFinish = project.getEnd();
		long projectWork = project.getWork(null);
		List<Long> projectTaskIds = project.getTasks().stream().map(Task::getId).toList();
		boolean projectDirty = project.isDirty();
		assertFalse(undo.canUndo(), "Who Does What fixture must start with empty Undo history");
		showProject(project);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton reportTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ReportRibbonTask.title"));
		clickAndAwaitSelected(robot, reportTab, "Robot click did not select the Report ribbon tab");
		AbstractButton reportViewCommand = findShowingButtonByCommand("RibbonReport");
		assertTrue(reportViewCommand.isShowing() && reportViewCommand.isEnabled(), "Report view command must be visible and enabled");
		click(robot, reportViewCommand);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof ReportView
			&& manager.getCurrentFrame().getActiveTopView().isPrintable(), "physical Report ribbon command did not open printable Report view");
		ReportView reportView = (ReportView)manager.getCurrentFrame().getActiveTopView();
		JComboBox<?> selector = UiComponentWalker.flatten(reportView).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("Report selector was not rendered"));
		int whoDoesWhatIndex = -1;
		for (int index = 0; index < selector.getItemCount(); index++) {
			if ("Who Does What".equals(((ReportDefinition)selector.getItemAt(index)).getName())) {
				whoDoesWhatIndex = index;
				break;
			}
		}
		assertTrue(whoDoesWhatIndex >= 0, "Report selector must expose Who Does What");
		click(robot, selector);
		robot.keyPress(KeyEvent.VK_HOME);
		robot.keyRelease(KeyEvent.VK_HOME);
		for (int index = 0; index < whoDoesWhatIndex; index++) {
			robot.keyPress(KeyEvent.VK_DOWN);
			robot.keyRelease(KeyEvent.VK_DOWN);
		}
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> reportView.getPrintable().model().title().equals(Messages.getString("Report.name.WhoDoesWhat")),
			"physical report selection did not render Who Does What");
		var model = reportView.getPrintable().model();
		assertEquals(projectTaskIds, project.getTasks().stream().map(Task::getId).toList(),
			"opening/selecting Who Does What must not mutate the task tree");
		int taskColumn = reportColumn(model, "Field.assignmentTaskName");
		int workColumn = reportColumn(model, "Field.work");
		assertEquals(6, model.rows().size(), "two resource groups must each render two tasks and one summary row");
		assertEquals(List.of(resourceA.getId(), resourceA.getId(), resourceB.getId(), resourceB.getId()),
			java.util.stream.IntStream.range(0, model.rows().size()).filter(row -> !model.summaryRow(row))
				.mapToObj(row -> Long.valueOf(String.valueOf(model.groupValue(row)))).toList(),
			"assignment rows must retain their resource group IDs in model order");
		List<Integer> summaryRows = java.util.stream.IntStream.range(0, model.rows().size()).filter(model::summaryRow).boxed().toList();
		assertEquals(List.of(2, 5), summaryRows, "each resource group must end with a rendered summary row");
		assertEquals(resourceA.getId(), Long.parseLong(String.valueOf(model.groupValue(0))), "first resource group must identify resource A");
		assertEquals(resourceB.getId(), Long.parseLong(String.valueOf(model.groupValue(3))), "second resource group must identify resource B");
		assertEquals("Who task A1", model.rows().get(0).get(taskColumn));
		assertEquals("Who task A2", model.rows().get(1).get(taskColumn));
		assertEquals("Who task B1", model.rows().get(3).get(taskColumn));
		assertEquals("Who task B2", model.rows().get(4).get(taskColumn));
		var assignmentWorkField = com.microproject.configuration.Configuration.getFieldFromId("Field.work");
		assertEquals(assignmentWorkField.getText(a1, null), model.rows().get(0).get(workColumn),
			"resource A task 1 Work must match its assignment value");
		assertEquals(assignmentWorkField.getText(a2, null), model.rows().get(1).get(workColumn),
			"resource A task 2 Work must match its assignment value");
		assertEquals(assignmentWorkField.getText(b1, null), model.rows().get(3).get(workColumn),
			"resource B task 1 Work must match its assignment value");
		assertEquals(assignmentWorkField.getText(b2, null), model.rows().get(4).get(workColumn),
			"resource B task 2 Work must match its assignment value");
		assertEquals(com.microproject.datatype.DurationFormat.formatWork(a1.getWork(null) + a2.getWork(null), project.getDurationDefaults()),
			model.rows().get(2).get(workColumn), "resource A summary Work must equal its assignment total");
		assertEquals(com.microproject.datatype.DurationFormat.formatWork(b1.getWork(null) + b2.getWork(null), project.getDurationDefaults()),
			model.rows().get(5).get(workColumn), "resource B summary Work must equal its assignment total");
		assertEquals(assignmentWorks.get(0), a1.getWork(null));
		assertEquals(assignmentWorks.get(1), a2.getWork(null));
		assertEquals(assignmentWorks.get(2), b1.getWork(null));
		assertEquals(assignmentWorks.get(3), b2.getWork(null));
		assertNotEquals(model.rows().get(0).get(workColumn), model.rows().get(3).get(workColumn),
			"the assignment rows must retain distinguishable Work values");
		assertNotEquals(model.rows().get(2).get(workColumn), model.rows().get(5).get(workColumn),
			"resource summary Work totals must be distinguishable");
		previousReportChooser = UiServices.getFileChooserProvider();
		reportCsvOutput = Files.createTempFile("who-does-what-report-", ".csv");
		Files.deleteIfExists(reportCsvOutput);
		List<UiServices.FileChooserOptions> requestedOptions = new CopyOnWriteArrayList<>();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				throw new AssertionError("Report View must use the shared save chooser contract");
			}
			@Override public String chooseFileName(UiServices.FileChooserOptions options, Object parent) {
				requestedOptions.add(options);
				return reportCsvOutput.toString();
			}
		});
		String exportLabel = Messages.getString("ReportView.ExportCsv");
		AbstractButton export = UiComponentWalker.flatten(reportView).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(button -> exportLabel.equals(button.getText()) && button.isShowing())
			.findFirst().orElseThrow(() -> new AssertionError("CSV export button was not rendered"));
		click(robot, export);
		GuiAcceptanceSupport.await(() -> Files.exists(reportCsvOutput), "physical CSV export did not create a file");
		assertEquals(projectTaskIds, project.getTasks().stream().map(Task::getId).toList(),
			"CSV export must not mutate the task tree");
		assertEquals(new UiServices.FileChooserOptions(true, "report.csv", exportLabel, "CSV (*.csv)", "csv"), requestedOptions.get(0));
		String csv = Files.readString(reportCsvOutput, java.nio.charset.StandardCharsets.UTF_8);
		assertReportRowsMatchCsv(model, csv, "Who Does What resource groups, tasks, and Work totals");
		GraphPageable pageable = PrintDocumentFactory.getInstance().createDocument(manager.getCurrentFrame(), false, false);
		assertNotNull(pageable, "Who Does What must prepare a printable document");
		assertEquals(projectTaskIds, project.getTasks().stream().map(Task::getId).toList(),
			"print document preparation must not mutate the task tree");
		assertEveryReportPageRenders(pageable);
		assertEquals(projectWork, project.getWork(null), "report route must not mutate project Work");
		assertEquals(projectStart, project.getStart(), "report route must not mutate project start");
		assertEquals(projectFinish, project.getEnd(), "report route must not mutate project finish");
		assertEquals(projectTaskIds, project.getTasks().stream().map(Task::getId).toList(),
			"report route must not change project task count");
		assertEquals(projectDirty, project.isDirty(), "report route must not change project dirty state");
		assertEquals(taskStarts, tasks.stream().map(NormalTask::getStart).toList(), "report route must not change task starts");
		assertEquals(taskFinishes, tasks.stream().map(NormalTask::getEnd).toList(), "report route must not change task finishes");
		assertEquals(taskWorks, tasks.stream().map(task -> task.getWork(null)).toList(), "report route must not change task Work");
		assertEquals(taskDirty, tasks.stream().map(NormalTask::isDirty).toList(), "report route must not change task dirty states");
		assertEquals(assignmentStarts, assignments.stream().map(Assignment::getStart).toList(),
			"report route must not change assignment starts");
		assertEquals(assignmentFinishes, assignments.stream().map(Assignment::getEnd).toList(),
			"report route must not change assignment finishes");
		assertEquals(assignmentWorks, assignments.stream().map(assignment -> assignment.getWork(null)).toList(),
			"report route must not change assignment Work");
		assertEquals(assignmentUnits, assignments.stream().map(Assignment::getUnits).toList(),
			"report route must not change assignment Units");
		assertEquals(assignmentLinks, assignments.stream()
			.map(assignment -> assignment.getTask().getId() + ":" + assignment.getResource().getId()).toList(),
			"report route must not change task/resource assignment links");
		assertEquals(assignmentDirty, assignments.stream().map(Assignment::isDirty).toList(),
			"report route must not change assignment dirty states");
		assertFalse(undo.canUndo(), "report selection/export must not add project Undo history");
	}

	private static void assertReportRowsMatchCsv(com.microproject.reports.model.ReportModel model, String csv,
		String diagnostics) throws Exception {
		String csvWithoutBom = csv.startsWith("\uFEFF") ? csv.substring(1) : csv;
		try (org.apache.commons.csv.CSVParser parser = org.apache.commons.csv.CSVParser.parse(csvWithoutBom,
			org.apache.commons.csv.CSVFormat.RFC4180)) {
			List<org.apache.commons.csv.CSVRecord> records = parser.getRecords();
			assertEquals(model.rows().size() + 1, records.size(), "CSV row count must match rendered report: " + diagnostics);
			assertEquals(model.columns().stream().map(com.microproject.field.Field::getName).toList(),
				records.get(0).toList(), "CSV headers must match rendered report columns: " + diagnostics);
			for (int row = 0; row < model.rows().size(); row++) {
				assertEquals(model.rows().get(row).stream().map(value -> value == null ? "" : String.valueOf(value)).toList(),
					records.get(row + 1).toList(), "CSV values must match rendered report row " + row + ": " + diagnostics);
			}
		}
	}

	private static void assertReportTaskValues(com.microproject.reports.model.ReportModel model, String diagnostics) {
		int nameColumn = reportColumn(model, "Field.name");
		int startColumn = reportColumn(model, "Field.start");
		int durationColumn = reportColumn(model, "Field.duration");
		List<Object> one = model.rows().stream().filter(row -> "Report task 1".equals(row.get(nameColumn))).findFirst()
			.orElseThrow(() -> new AssertionError("Task Information report omitted task 1: " + diagnostics));
		List<Object> two = model.rows().stream().filter(row -> "Report task 2".equals(row.get(nameColumn))).findFirst()
			.orElseThrow(() -> new AssertionError("Task Information report omitted task 2: " + diagnostics));
		assertNotEquals(one.get(startColumn), two.get(startColumn),
			"Task Information must report the distinct task dates: " + diagnostics);
		assertNotEquals(one.get(durationColumn), two.get(durationColumn),
			"Task Information must report the distinct task durations: " + diagnostics);
	}

	private static int reportColumn(com.microproject.reports.model.ReportModel model, String fieldId) {
		for (int index = 0; index < model.columns().size(); index++) {
			if (fieldId.equals(model.columns().get(index).getId())) return index;
		}
		throw new AssertionError("Task Information report is missing " + fieldId + ": "
			+ model.columns().stream().map(com.microproject.field.Field::getId).toList());
	}

	private static void assertEveryReportPageRenders(GraphPageable pageable) throws Exception {
		for (int pageIndex = 0; pageIndex < pageable.getNumberOfPages(); pageIndex++) {
			java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(900, 700,
				java.awt.image.BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D graphics = image.createGraphics();
			try {
				assertEquals(java.awt.print.Printable.PAGE_EXISTS,
					pageable.getPrintable(pageIndex).print(graphics, pageable.getPageFormat(pageIndex), pageIndex),
					"every report page must render: page " + pageIndex);
			} finally {
				graphics.dispose();
			}
			long inkPixels = 0;
			for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
				if ((image.getRGB(x, y) & 0x00ffffff) != 0x00ffffff && (image.getRGB(x, y) >>> 24) != 0) inkPixels++;
			}
			assertTrue(inkPixels > 100, "report preview page must render visible content: page " + pageIndex);
		}
	}

	@Test
	void robotSaveShowsMpoRecoveryCopyAfterLockFailure() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setNewLook(true);
		Environment.setClientSide(true);
		Alert.setPresenter(new SwingAlertPresenter());

		NormalTask task = createTask();
		Project project = task.getOwningProject();
		Path target = Files.createTempFile("mpo-save-feedback-", ".mpo");
		Path lockPath = Path.of(target + ".lock");
		Path recoveryCopy = null;
		Project[] cleanupProject = new Project[1];
		Dialog[] alert = new Dialog[1];
		AbstractButton[] staleSaveButton = new AbstractButton[1];
		javax.swing.Action[] staleSaveAction = new javax.swing.Action[1];
		boolean[] recoverySaveCompleted = new boolean[1];
		try {
			MpoFileImporter importer = new MpoFileImporter();
			try (OutputStream output = Files.newOutputStream(target)) {
				assertTrue(importer.saveProject(project, output), "the initial MPO fixture must save");
			}
			byte[] originalArchive = Files.readAllBytes(target);
			project = new MpoFileImporter().loadProject(new ByteArrayInputStream(originalArchive));
			task = taskNamed(project, "Ribbon information acceptance");
			long taskId = task.getUniqueId();
			project.setFileName(target.toString());
			task.setName("Edit preserved in recovery copy");
			Files.createDirectory(lockPath);
			Project openedProject = project;
			cleanupProject[0] = openedProject;
			ProjectFactory.getInstance().addProject(openedProject, false, false);
			showProject(openedProject);
			JobQueue saveQueue = manager.getJobQueue();
			SessionFactory.getInstance().setJobQueue(saveQueue);
			assertSame(saveQueue, SessionFactory.getInstance().getJobQueue(),
				"the File/Save route must start with the fixture's active job queue");
			assertSame(saveQueue, SessionFactory.getInstance().getLocalSession().getJobQueue(),
				"the local save session must use the fixture's active job queue");
			GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getProject() == openedProject, "the MPO project did not open");

			Robot robot = new com.microproject.ui.testsupport.GuiRobot();
			robot.setAutoDelay(45);
			activateWindow(robot, window);
			AbstractButton fileTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("FileRibbonTask.title"));
			clickAndAwaitSelected(robot, fileTab, "Robot click did not select the File ribbon tab");
			GuiAcceptanceSupport.await(fileTab::isSelected, "Robot click did not select the File ribbon tab");
			AbstractButton save = findShowingButtonByCommand("RibbonSaveProject");
			staleSaveButton[0] = save;
			staleSaveAction[0] = manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_SAVE_PROJECT);
			assertNotNull(staleSaveAction[0], "the visible Save command must resolve to its canonical action for teardown testing");
			assertTrue(save.isEnabled(), "Save must be enabled for the edited MPO project");
			ConcurrentLinkedQueue<String> saveActionEvents = new ConcurrentLinkedQueue<>();
			save.addActionListener(event -> saveActionEvents.add(Instant.now()
				+ " factoryQueue=" + queueIdentity(SessionFactory.getInstance().getJobQueue())
				+ " localQueue=" + queueIdentity(SessionFactory.getInstance().getLocalSession().getJobQueue())));
			click(robot, save);

			GuiAcceptanceSupport.await(() -> {
				for (Window candidate : Window.getWindows())
					if (candidate instanceof Dialog dialog && dialog.isShowing()
						&& UiComponentWalker.flatten(dialog).stream().filter(JLabel.class::isInstance)
							.map(JLabel.class::cast).anyMatch(label -> label.getText() != null
								&& label.getText().contains(target.getFileName() + ".conflict-"))) {
						alert[0] = dialog;
						return true;
					}
				return false;
			}, "the physical Save route did not display the recovery-copy path");
			assertArrayEquals(originalArchive, Files.readAllBytes(target), "a failed save must leave the shared archive untouched");
			assertSame(saveQueue, SessionFactory.getInstance().getJobQueue(),
				"the session queue must remain attached through the Save recovery result");
			assertSame(saveQueue, SessionFactory.getInstance().getLocalSession().getJobQueue(),
				"the local save session queue must remain attached through the Save recovery result");
			assertEquals("saveProject", manager.getLastRibbonCommandResult().commandId(),
				"the physical Save route must reach its canonical ribbon command");
			assertFalse(manager.getLastRibbonCommandResult().status() == RibbonCommandResult.Status.FAILED,
				"the physical Save command must not fail before producing its recovery result");
			try (var files = Files.list(target.getParent())) {
				recoveryCopy = files.filter(path -> path.getFileName().toString().startsWith(target.getFileName() + ".conflict-"))
					.filter(path -> path.getFileName().toString().endsWith(".mpo"))
					.findFirst().orElseThrow(() -> new AssertionError("the alert named a recovery copy that was not written"));
			}
			Project recovered;
			try (var input = Files.newInputStream(recoveryCopy)) {
				recovered = new MpoFileImporter().loadProject(input);
			}
			assertEquals("Edit preserved in recovery copy", recovered.findByUniqueId(taskId).getName(),
				"the recovery copy must retain the user's unsaved edit");
			robot.keyPress(KeyEvent.VK_ENTER);
			robot.keyRelease(KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> !alert[0].isShowing(), "the recovery alert did not close after Enter");
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "Save recovery alert dismissal");
			assertEquals(1, saveActionEvents.size(),
				"the Save button must invoke the shared command exactly once; events=" + saveActionEvents);
			assertTrue(saveActionEvents.peek().contains("factoryQueue=" + queueIdentity(saveQueue)
				+ " localQueue=" + queueIdentity(saveQueue)),
				"the Save button action must observe the attached queue; events=" + saveActionEvents);
			recoverySaveCompleted[0] = true;
		} finally {
			if (alert[0] != null && alert[0].isShowing())
				SwingUtilities.invokeAndWait(alert[0]::dispose);
			if (cleanupProject[0] != null) {
				ProjectFactory factory = ProjectFactory.getInstance();
				// Removing a project changes Swing-backed portfolio models. Keep that
				// mutation on the EDT, as production close routes do, while retaining a
				// unique name so JobQueue duplicate suppression cannot discard cleanup.
				UiDispatch.setDispatcher(new com.microproject.ui.util.SwingUiDispatcher());
				Job removal = factory.getRemoveProjectJob(cleanupProject[0], false, false, true);
				if (removal != null) {
					CountDownLatch removalComplete = new CountDownLatch(1);
					removal.setName("gui-acceptance-remove-" + System.nanoTime());
					removal.addCompletionRunnable(removalComplete::countDown);
					SessionFactory.getInstance().getLocalSession().schedule(removal);
					assertTrue(removalComplete.await(30, TimeUnit.SECONDS),
						"the project removal job did not finish before the GUI manager closed");
				}
				GuiAcceptanceSupport.await(() -> factory.getPortfolio().getNodeModel().search(cleanupProject[0]) == null,
					"the test project did not leave the portfolio before the GUI manager closed");
			}
			if (recoverySaveCompleted[0] && staleSaveButton[0] != null && manager != null) {
				GraphicManager closedManager = manager;
				SwingUtilities.invokeAndWait(() -> {
					closedManager.cleanUp();
					window.dispose();
				});
				manager = null;
				SessionFactory.getInstance().setJobQueue(null);
				// The retained component is no longer showing and may be disabled, so
				// doClick() can silently skip its listener. Deliver the retained
				// canonical action directly to model a late event already queued before
				// window teardown; this is an integration lifecycle check, not a second
				// physical click.
				SwingUtilities.invokeAndWait(() -> staleSaveAction[0].actionPerformed(
					new java.awt.event.ActionEvent(staleSaveButton[0], java.awt.event.ActionEvent.ACTION_PERFORMED,
						staleSaveButton[0].getActionCommand())));
				assertEquals(RibbonCommandResult.Status.REJECTED, closedManager.getLastRibbonCommandResult().status(),
					"a late Save action from a closed window must be rejected before reaching the shared session");
				assertEquals("manager-closed", closedManager.getLastRibbonCommandResult().reason());
				String lateSaveTrace = queueLifecycleMessages.stream()
					.filter(message -> message.startsWith("EXTERNAL_COMMAND_START id=saveProject"))
					.reduce((first, second) -> second).orElse("");
				assertTrue(lateSaveTrace.contains("cleanedUp=true"),
					"the retained action must reach the closed manager guard; trace=" + lateSaveTrace);
				assertNull(SessionFactory.getInstance().getJobQueue(),
					"a stale Save action must not republish a closed manager's queue");
				assertNull(SessionFactory.getInstance().getLocalSession().getJobQueue(),
					"a stale Save action must not install a replacement queue on the shared session");
			}
			if (recoveryCopy != null) Files.deleteIfExists(recoveryCopy);
			Files.deleteIfExists(lockPath);
			Files.deleteIfExists(target);
		}
	}

	@Test
	void robotOpensIssue590DialogsWithoutClippedText() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousUiDebug = System.getProperty("microproject.ui.debug");
		System.setProperty("microproject.ui.debug", "true");
		diagnosticsLogger = Logger.getLogger("com.microproject.ui.diagnostics.UiButtonDiagnostics");
		previousDiagnosticsLevel = diagnosticsLogger.getLevel();
		diagnosticsLogger.setLevel(Level.FINE);
		diagnosticsHandler = new Handler() {
			@Override public void publish(LogRecord record) { diagnosticMessages.add(record.getMessage()); }
			@Override public void flush() { }
			@Override public void close() { }
		};
		diagnosticsLogger.addHandler(diagnosticsHandler);
		Environment.setNewLook(true);

		NormalTask task = createTask();
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"full ribbon task window did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, task), nameColumn(sheet));
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab");
		GuiAcceptanceSupport.await(taskTab::isSelected, "Robot click did not select the Task ribbon tab");
		AbstractButton update = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonUpdateTasks");
		GuiAcceptanceSupport.await(update::isEnabled, "Update Tasks remained disabled after selecting a task");
		click(robot, update);

		GuiAcceptanceSupport.await(() -> findUpdateTaskDialog() != null,
			"Task > Update did not open the Update Tasks dialog after a Robot click");
		long taskStartBeforeCancel = task.getStart();
		long taskEndBeforeCancel = task.getEnd();
		long taskDurationBeforeCancel = task.getDuration();
		double taskProgressBeforeCancel = task.getPercentComplete();
		boolean taskDirtyBeforeCancel = task.isDirty();
		boolean projectDirtyBeforeCancel = task.getOwningProject().needsSaving();
		boolean canUndoBeforeCancel = task.getOwningProject().getUndoController().canUndo();
		UpdateTaskDialog dialog = findUpdateTaskDialog();
		assertUpdateDialogComponentsFit(dialog);
		DialogScreenshotArtifacts.capture(dialog, "issue-590-update-tasks");

		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> findUpdateTaskDialog() == null,
			"Escape did not close Update Tasks after visual assertions");
		GuiAcceptanceSupport.await(() -> ribbonCommandResult(update) != null
				&& ribbonCommandResult(update).status() == RibbonCommandResult.Status.NO_CHANGE
				&& "dialog-cancelled".equals(ribbonCommandResult(update).reason()),
			"Escape did not publish the final Update Tasks dialog-cancelled command result");
		GuiAcceptanceSupport.await(() -> diagnosticContains("UI_COMMAND_RESULT id=RibbonUpdateTasks reason=dialog-cancelled"),
			"closing the Update Tasks dialog with Escape must be recorded as an intentional cancel outcome");
		assertFalse(diagnosticContains("UI_COMMAND_FAILURE id=RibbonUpdateTasks reason=no-observable-state-change"),
			"an observed modal cancel with unchanged project state is not a silent command failure");
		click(robot, update);
		GuiAcceptanceSupport.await(() -> findUpdateTaskDialog() != null,
			"Update Tasks could not be reopened after Cancel");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> findUpdateTaskDialog() == null,
			"the reopened Update Tasks dialog did not close through Cancel");
		GuiAcceptanceSupport.await(() -> diagnosticCount("UI_COMMAND_RESULT id=RibbonUpdateTasks reason=dialog-cancelled") >= 2,
			"each completed modal Cancel must be observed, including a reopened dialog");
		assertEquals(taskStartBeforeCancel, task.getStart());
		assertEquals(taskEndBeforeCancel, task.getEnd());
		assertEquals(taskDurationBeforeCancel, task.getDuration());
		assertEquals(taskProgressBeforeCancel, task.getPercentComplete(), 0.00001D);
		assertEquals(taskDirtyBeforeCancel, task.isDirty());
		assertEquals(projectDirtyBeforeCancel, task.getOwningProject().needsSaving());
		assertEquals(canUndoBeforeCancel, task.getOwningProject().getUndoController().canUndo(),
			"cancelling both dialog instances must not add Undo work");

		failUpdateTasksRoute = true;
		click(robot, update);
		GuiAcceptanceSupport.await(() -> ribbonCommandResult(update) != null
				&& ribbonCommandResult(update).status() == RibbonCommandResult.Status.FAILED
				&& diagnosticContains("UI_COMMAND_FAILURE id=RibbonUpdateTasks reason=command-failed"),
			"a real exception from the routed command must remain visible in the semantic result and diagnostics");
		assertTrue(diagnosticContains("commandReason=IllegalStateException"),
			"the true command failure cause must remain in the diagnostic outcome");
		assertEquals(taskStartBeforeCancel, task.getStart());
		assertEquals(taskEndBeforeCancel, task.getEnd());
		assertEquals(taskDurationBeforeCancel, task.getDuration());
		assertEquals(taskProgressBeforeCancel, task.getPercentComplete(), 0.00001D);
		assertEquals(taskDirtyBeforeCancel, task.isDirty());
		assertEquals(projectDirtyBeforeCancel, task.getOwningProject().needsSaving());
		assertEquals(canUndoBeforeCancel, task.getOwningProject().getUndoController().canUndo(),
			"a rejected route failure must preserve model state and Undo history");
		click(robot, update);
		GuiAcceptanceSupport.await(() -> findUpdateTaskDialog() != null,
			"Update Tasks did not recover after the injected command failure");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> findUpdateTaskDialog() == null,
			"recovered Update Tasks did not close through Cancel");

		AbstractButton recurring = findShowingButtonByCommand("RibbonInsertRecurring");
		click(robot, recurring);
		GuiAcceptanceSupport.await(() -> findRecurringTaskDialog() != null,
			"Task > Insert > Recurring Task did not open after a Robot click");
		Dialog recurringDialog = findRecurringTaskDialog();
		assertRecurringDialogComponentsFit(recurringDialog);
		DialogScreenshotArtifacts.capture(recurringDialog, "issue-590-recurring-task");
	}

	private static RibbonCommandResult ribbonCommandResult(AbstractButton button) {
		javax.swing.Action action = button.getAction();
		Object result = action == null ? null : action.getValue(RibbonCommandResult.RESULT_ACTION_PROPERTY);
		if (!(result instanceof RibbonCommandResult) && action != null) {
			javax.swing.Action delegate = UiButtonDiagnostics.unwrapAction(action);
			result = delegate == null ? null : delegate.getValue(RibbonCommandResult.RESULT_ACTION_PROPERTY);
		}
		return result instanceof RibbonCommandResult commandResult ? commandResult : null;
	}

	private boolean diagnosticContains(String fragment) {
		return diagnosticMessages.stream().anyMatch(message -> message.contains(fragment));
	}

	private long diagnosticCount(String fragment) {
		return diagnosticMessages.stream().filter(message -> message.contains(fragment)).count();
	}

	private static void assertUpdateDialogComponentsFit(UpdateTaskDialog dialog) throws Exception {
		DialogLayoutAssertions.assertTextControlsAtPreferredHeight(dialog, "Update Tasks dialog");
		final String[] clipping = new String[1];
		SwingUtilities.invokeAndWait(() -> {
			layoutTree(dialog);
			clipping[0] = null;
			AbstractButton help = findVisibleButton(dialog, MenuManager.getMenuString("Help.text"));
			assertNotNull(help, "Update Tasks must expose its online Help button");
			if (clipping[0] == null && help.getHeight() < help.getPreferredSize().height)
				clipping[0] = "Help button " + help.getClass().getName() + " bounds=" + help.getBounds()
					+ " preferred=" + help.getPreferredSize();
		});
		assertEquals(null, clipping[0], () -> "Update Tasks clips a text component: " + clipping[0]);
	}

	private static void assertRecurringDialogComponentsFit(Dialog dialog) throws Exception {
		DialogLayoutAssertions.assertTextControlsAtPreferredHeight(dialog, "Recurring Task dialog");
		final String[] clipping = new String[1];
		SwingUtilities.invokeAndWait(() -> {
			layoutTree(dialog);
			clipping[0] = null;
			AbstractButton create = findVisibleButton(dialog, Messages.getString("RecurringTaskDialog.Create"));
			AbstractButton cancel = findVisibleButton(dialog, Messages.getString("ButtonText.Cancel"));
			AbstractButton endByDate = findVisibleButton(dialog, Messages.getString("RecurringTaskDialog.EndByDate"));
			AbstractButton endAfterOccurrences = findVisibleButton(dialog,
				Messages.getString("RecurringTaskDialog.EndAfterOccurrences"));
			assertNotNull(create, "Recurring Task must expose its Create button");
			assertNotNull(cancel, "Recurring Task must expose its Cancel button");
			assertNotNull(endByDate, "Recurring Task must expose its end-by-date option");
			assertNotNull(endAfterOccurrences, "Recurring Task must expose its occurrence-count option");
			assertSame(endByDate.getParent(), endAfterOccurrences.getParent(),
				"The two end conditions must share their dedicated range panel");
			assertTrue(endAfterOccurrences.getY() > endByDate.getY(),
				"The end conditions must occupy separate rows so their controls cannot spill into each other");
			String overflow = findChildOutsideParent(endByDate.getParent());
			if (clipping[0] == null && overflow != null)
				clipping[0] = "Recurring Task range control overflows its panel: " + overflow;
			if (clipping[0] == null && (create.getHeight() < create.getPreferredSize().height
					|| cancel.getHeight() < cancel.getPreferredSize().height))
				clipping[0] = "Recurring Task buttons do not fit their labels";
		});
		assertEquals(null, clipping[0], () -> "Recurring Task clips a text component: " + clipping[0]);
	}

	private static String findChildOutsideParent(java.awt.Container parent) {
		for (Component child : parent.getComponents()) {
			Rectangle bounds = child.getBounds();
			if (bounds.x < 0 || bounds.y < 0 || bounds.x + bounds.width > parent.getWidth()
					|| bounds.y + bounds.height > parent.getHeight())
				return child.getClass().getName() + " bounds=" + bounds + " parent=" + parent.getSize();
			if (child instanceof java.awt.Container nested) {
				String overflow = findChildOutsideParent(nested);
				if (overflow != null)
					return overflow;
			}
		}
		return null;
	}

	/**
	 * Issue #724 A10: every Task Information tab shares the tallest tab's height on purpose, and the Resources tab
	 * spends that height on its assignment table instead of leaving a blank band under it.
	 */
	@Test
	void taskInformationResourcesTabFillsTheSharedTabHeightWithoutResizingTheDialog() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		Resource assignmentResource = task.getProject().getResourcePool().createScriptedResource();
		assignmentResource.setName("Task information assigned resource");
		AssignmentService.getInstance().newAssignment(task, assignmentResource, 1D, 0L, this);
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"full ribbon task window did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, task), nameColumn(sheet));
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab");
		AbstractButton information = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonTaskInformation");
		GuiAcceptanceSupport.await(information::isEnabled, "Task Properties > Information remained disabled");
		click(robot, information);
		GuiAcceptanceSupport.await(() -> findTaskInformationDialog() != null, "Task Information did not open");
		TaskInformationDialog dialog = findTaskInformationDialog();
		JTabbedPane tabs = findTabbedPane(dialog);
		int generalTab = 0;
		int resourcesTab = tabs.indexOfTab(Messages.getString("TaskInformationDialog.Resources")); //$NON-NLS-1$
		assertTrue(resourcesTab > 0, "Task Information must expose the Resources tab");
		int heightOnGeneral = dialog.getHeight();

		clickTab(robot, tabs, resourcesTab);
		java.awt.Dimension[] resourcesSize = new java.awt.Dimension[1];
		SwingUtilities.invokeAndWait(() -> {
			layoutTree(dialog);
			resourcesSize[0] = dialog.getSize();
		});
		assertEquals(heightOnGeneral, resourcesSize[0].height,
			"selecting the Resources tab must not resize the dialog; the shared tab height is intentional");
		JScrollPane tab = (JScrollPane) tabs.getComponentAt(resourcesTab);
		SpreadSheet assignments = findSpreadSheet(tab);
		assertNotNull(assignments, "Resources tab must contain its assignment spreadsheet");
		JScrollPane table = enclosingScrollPane(assignments);
		assertNotNull(table, "assignment spreadsheet must have a scroll pane");
		Component resourcesView = tab.getViewport().getView();
		int[] gap = new int[3];
		SwingUtilities.invokeAndWait(() -> {
			Rectangle tableBounds = SwingUtilities.convertRectangle(table.getParent(), table.getBounds(), resourcesView);
			gap[0] = resourcesView.getHeight() - (tableBounds.y + tableBounds.height);
			gap[1] = tableBounds.height;
			gap[2] = resourcesView.getHeight();
		});
		int bottomInset = ((JComponent) resourcesView).getInsets().bottom;
		assertTrue(gap[0] <= bottomInset + 16, "the assignment table must reach the Resources tab bottom (dialog border allowance 16px): gap=" + gap[0]
			+ " tableHeight=" + gap[1] + " tabContentHeight=" + gap[2] + " bottomInset=" + bottomInset);
		DialogLayoutAssertions.assertNoDeadBand((java.awt.Container) resourcesView, "Task Information Resources tab (#724 A10)");
		DialogScreenshotArtifacts.capture(dialog, "issue-724-task-info-resources");
		System.out.println("A10 resources tab: dialog=" + resourcesSize[0] + " tabContentHeight=" + gap[2]
			+ " tableHeight=" + gap[1] + " gapBelowTable=" + gap[0]);

		clickTab(robot, tabs, generalTab);
		SwingUtilities.invokeAndWait(() -> layoutTree(dialog));
		assertEquals(heightOnGeneral, dialog.getHeight(), "selecting General again must not resize the dialog");
	}

	@Test
	void robotClickOnTaskPropertiesInformationOpensTaskInformation() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		beginCommandDiagnosticCapture();
		Environment.setNewLook(true);

		NormalTask task = createTask();
		Resource assignmentResource = task.getProject().getResourcePool().createScriptedResource();
		assignmentResource.setName("Task information assigned resource");
		AssignmentService.getInstance().newAssignment(task, assignmentResource, 1D, 0L, this);
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"full ribbon task window did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		int row = rowForTask(sheet, task);
		int column = nameColumn(sheet);
		clickUntilSelected(robot, window, sheet, row, column);

		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab");
		GuiAcceptanceSupport.await(taskTab::isSelected, "Robot click did not select the Task ribbon tab");
		AbstractButton information = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonTaskInformation");
		GuiAcceptanceSupport.await(information::isEnabled,
			"Task Properties > Information remained disabled after selecting a task");
		RibbonCommandResult previousOutcome = manager.getLastRibbonCommandResult();
		click(robot, information);

		GuiAcceptanceSupport.await(() -> findTaskInformationDialog() != null,
			"Task Properties > Information did not open Task Information after a Robot click");
		assertRibbonOutcome(manager, previousOutcome, RibbonCommandResult.Status.DISPATCHED,
			List.of(task.getUniqueId()), List.of());
		assertCommandDiagnostics("RibbonTaskInformation", "RibbonTaskInformation", List.of(task.getUniqueId()),
			List.of(task.getUniqueId()), List.of());
		TaskInformationDialog dialog = findTaskInformationDialog();
		assertEquals(Messages.getString("TaskInformationDialog.TaskInformation") + " - " + task.getId(), dialog.getTitle());
		assertTextStyleTabComponentsFit(dialog);
		assertTabsUseAvailableScreenHeight(dialog);
		SwingUtilities.invokeAndWait(() -> {
			JTabbedPane tabs = findTabbedPane(dialog);
			assertEquals(Messages.getString("TaskInformationDialog.General"), tabs.getTitleAt(tabs.getSelectedIndex()));
			JTextComponent nameField = findTextComponent(dialog, task.getName());
			assertNotNull(nameField, "Task Information General tab must show the selected task name");
			assertEquals(FlatUiSupport.infoForeground(), nameField.getForeground(),
				"the model-provided task name must remain unmodified after deferred document events drain");
		});
		DialogScreenshotArtifacts.capture(dialog, "issue-460-task-information-general");
		assertTaskAssignmentShowsResource(robot, dialog, assignmentResource.getName());
		DialogScreenshotArtifacts.capture(dialog, "issue-460-task-information");
	}

	@Test
	void advancedConstraintTypePhysicalRouteUndoRedoAndMpoRecomputesFsSuccessor() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		beginCommandDiagnosticCapture();
		Environment.setNewLook(true);

		NormalTask task = createTask();
		Project project = task.getOwningProject();
		long day = CalendarOption.getInstance().getMillisPerDay();
		long constraintDate = CalendarOption.getInstance().makeValidEnd(project.getStart() + 5L * day, false);
		task.setDuration(day);
		task.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, constraintDate);
		NormalTask successor = project.createScriptedTask();
		successor.setName("Constraint successor acceptance");
		successor.setDuration(2L * day);
		project.connectTask(successor);
		NormalTask unrelated = project.createScriptedTask();
		unrelated.setName("Constraint unrelated acceptance");
		unrelated.setDuration(3L * day);
		project.connectTask(unrelated);
		DependencyService.getInstance().newDependency(task, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		project.getUndoController().clear();
		long beforeTargetStart = task.getStart();
		long beforeTargetFinish = task.getEnd();
		long beforeSuccessorStart = successor.getStart();
		long beforeSuccessorFinish = successor.getEnd();
		long beforeUnrelatedStart = unrelated.getStart();
		long beforeUnrelatedFinish = unrelated.getEnd();
		assertTrue(beforeTargetStart >= constraintDate, "SNET fixture must schedule target no earlier than its explicit constraint date");
		assertEquals(successor.getEffectiveWorkCalendar().adjustInsideCalendar(beforeTargetFinish, false), beforeSuccessorStart,
			"FS successor must start at the next working interval in its effective task calendar");
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"full ribbon task window did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, task), nameColumn(sheet));
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab");
		AbstractButton information = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonTaskInformation");
		click(robot, information);
		GuiAcceptanceSupport.await(() -> findTaskInformationDialog() != null,
			"Task Properties > Information did not open Task Information after a Robot click");
		TaskInformationDialog dialog = findTaskInformationDialog();
		JTabbedPane tabs = findTabbedPane(dialog);
		int advancedIndex = tabs.indexOfTab(Messages.getString("TaskInformationDialog.Advanced"));
		assertTrue(advancedIndex >= 0, "Task Information must expose its Advanced tab");
		Rectangle tabsBounds = boundsOnScreen(tabs);
		Rectangle advancedBounds = tabs.getBoundsAt(advancedIndex);
		click(robot, new Rectangle(tabsBounds.x + advancedBounds.x, tabsBounds.y + advancedBounds.y,
			advancedBounds.width, advancedBounds.height));
		GuiAcceptanceSupport.await(() -> tabs.getSelectedIndex() == advancedIndex,
			"Robot click did not open Task Information Advanced");
		JComboBox<?> constraintType = findConstraintTypeCombo(dialog);
		assertNotNull(constraintType, "Advanced must expose the constraint type combo");
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET.code(), task.getConstraintType());
		assertEquals(constraintDate, task.getConstraintDate(), "fixture constraint date must be deterministic");
		DialogScreenshotArtifacts.capture(dialog, "issue-794-constraint-type-advanced-before-edit");
		click(robot, constraintType);
		press(robot, KeyEvent.VK_HOME);
		int asapIndex = -1;
		for (int index = 0; index < constraintType.getItemCount(); index++)
			if (Messages.getString("ConstraintType.ASAP").equals(String.valueOf(constraintType.getItemAt(index)))) asapIndex = index;
		assertTrue(asapIndex >= 0, "Advanced constraint options must include As Soon As Possible");
		for (int index = 0; index < asapIndex; index++) press(robot, KeyEvent.VK_DOWN);
		press(robot, KeyEvent.VK_ENTER);
		press(robot, KeyEvent.VK_TAB);
		GuiAcceptanceSupport.await(() -> task.getConstraintType()
			== com.microproject.schedule.ConstraintType.Kind.ASAP.code(),
			"physical Advanced combo selection did not apply As Soon As Possible");
		GuiAcceptanceSupport.await(() -> Messages.getString("ConstraintType.ASAP")
			.equals(String.valueOf(constraintType.getSelectedItem())),
			"Advanced constraint type control did not render As Soon As Possible after verification");
		DialogScreenshotArtifacts.capture(dialog, "issue-794-constraint-type-advanced-after-edit");
		long afterTargetStart = task.getStart();
		long afterTargetFinish = task.getEnd();
		long afterSuccessorStart = successor.getStart();
		long afterSuccessorFinish = successor.getEnd();
		long afterUnrelatedStart = unrelated.getStart();
		long afterUnrelatedFinish = unrelated.getEnd();
		assertEquals(0L, task.getConstraintDate(), "ASAP must clear the inapplicable SNET constraint date");
		assertTrue(afterTargetStart < beforeTargetStart, "ASAP must move the future-SNET target earlier");
		assertTrue(afterTargetFinish < beforeTargetFinish, "ASAP must move the target finish earlier");
		assertEquals(successor.getEffectiveWorkCalendar().adjustInsideCalendar(afterTargetFinish, false), afterSuccessorStart,
			"explicit FS successor start must be recomputed at the next working interval in its effective calendar");
		assertTrue(afterSuccessorFinish < beforeSuccessorFinish, "explicit FS successor finish must follow the target's earlier schedule");
		assertEquals(beforeUnrelatedStart, afterUnrelatedStart, "constraint edit must preserve disconnected task start");
		assertEquals(beforeUnrelatedFinish, afterUnrelatedFinish, "constraint edit must preserve disconnected task finish");
		assertTrue(project.getUndoController().canUndo(), "constraint type edit must register Undo");
		// OK accepts the dialog edits as one undoable action; closing the window would cancel them.
		click(robot, findShowingButtonByText(dialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> !dialog.isVisible(), "Robot did not close Task Information before project Undo");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> task.getConstraintType()
			== com.microproject.schedule.ConstraintType.Kind.SNET.code(), "Ctrl+Z did not restore SNET");
		assertEquals(constraintDate, task.getConstraintDate(), "Undo must restore the SNET constraint date");
		assertEquals(beforeTargetStart, task.getStart());
		assertEquals(beforeTargetFinish, task.getEnd());
		assertEquals(successor.getEffectiveWorkCalendar().adjustInsideCalendar(beforeTargetFinish, false), successor.getStart());
		assertEquals(beforeSuccessorFinish, successor.getEnd());
		assertEquals(beforeUnrelatedStart, unrelated.getStart());
		assertEquals(beforeUnrelatedFinish, unrelated.getEnd());
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> task.getConstraintType()
			== com.microproject.schedule.ConstraintType.Kind.ASAP.code(), "Ctrl+Y did not restore ASAP");
		assertEquals(0L, task.getConstraintDate());
		assertEquals(afterTargetStart, task.getStart());
		assertEquals(afterTargetFinish, task.getEnd());
		assertEquals(afterSuccessorStart, successor.getStart());
		assertEquals(afterSuccessorFinish, successor.getEnd());
		assertEquals(afterUnrelatedStart, unrelated.getStart());
		assertEquals(afterUnrelatedFinish, unrelated.getEnd());
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(project, saved), "MPO save rejected physical constraint type edit");
		Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		NormalTask reopenedTask = (NormalTask) reopened.getTaskList().stream()
			.filter(candidate -> candidate.getId() == task.getId() && task.getName().equals(candidate.getName()))
			.findFirst().orElseThrow();
		assertEquals(task.getId(), reopenedTask.getId(), "MPO reload must retain the task's serialized UID");
		NormalTask reopenedSuccessor = taskNamed(reopened, successor.getName());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.ASAP.code(), reopenedTask.getConstraintType());
		assertEquals(0L, reopenedTask.getConstraintDate());
		assertEquals(afterTargetStart, reopenedTask.getStart());
		assertEquals(afterTargetFinish, reopenedTask.getEnd());
		assertEquals(afterSuccessorStart, reopenedSuccessor.getStart());
		assertEquals(afterSuccessorFinish, reopenedSuccessor.getEnd());
		assertEquals(beforeUnrelatedStart, taskNamed(reopened, unrelated.getName()).getStart());
		assertEquals(beforeUnrelatedFinish, taskNamed(reopened, unrelated.getName()).getEnd());
	}

	@Test
	void advancedConstraintDatePhysicalRouteRejectsInvalidTextAndPersistsUndoRedo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		Environment.setClientSide(true);
		Alert.setPresenter(new SwingAlertPresenter());

		NormalTask task = createTask();
		Project project = task.getOwningProject();
		long day = CalendarOption.getInstance().getMillisPerDay();
		long originalConstraintDate = CalendarOption.getInstance().makeValidEnd(project.getStart() + 5L * day, false);
		java.text.DateFormat dateFormat = com.microproject.options.EditOption.getInstance().getDateFormat();
		long intendedConstraintDate = CalendarOption.getInstance().makeValidEnd(originalConstraintDate + 14L * day, false);
		long[] editedConstraintDate = { intendedConstraintDate };
		task.setDuration(day);
		task.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, originalConstraintDate);
		NormalTask successor = project.createScriptedTask();
		successor.setName("Constraint date successor acceptance");
		successor.setDuration(2L * day);
		project.connectTask(successor);
		NormalTask unrelated = project.createScriptedTask();
		unrelated.setName("Constraint date unrelated acceptance");
		unrelated.setDuration(3L * day);
		project.connectTask(unrelated);
		DependencyService.getInstance().newDependency(task, successor, DependencyType.FS, 0L, this);
		project.recalculate();
		project.getUndoController().clear();
		long beforeTargetStart = task.getStart();
		long beforeTargetFinish = task.getEnd();
		long beforeSuccessorStart = successor.getStart();
		long beforeSuccessorFinish = successor.getEnd();
		long beforeUnrelatedStart = unrelated.getStart();
		long beforeUnrelatedFinish = unrelated.getEnd();
		assertTrue(beforeTargetStart >= originalConstraintDate, "SNET fixture must honor its initial constraint date");
		assertEquals(successor.getEffectiveWorkCalendar().adjustInsideCalendar(beforeTargetFinish, false), beforeSuccessorStart);
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"full ribbon task window did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, task), nameColumn(sheet));
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab");
		AbstractButton information = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonTaskInformation");
		click(robot, information);
		GuiAcceptanceSupport.await(() -> findTaskInformationDialog() != null,
			"Task Properties > Information did not open Task Information after a Robot click");
		TaskInformationDialog dialog = findTaskInformationDialog();
		JTabbedPane tabs = findTabbedPane(dialog);
		int advancedIndex = tabs.indexOfTab(Messages.getString("TaskInformationDialog.Advanced"));
		assertTrue(advancedIndex >= 0, "Task Information must expose its Advanced tab");
		Rectangle tabsBounds = boundsOnScreen(tabs);
		Rectangle advancedBounds = tabs.getBoundsAt(advancedIndex);
		click(robot, new Rectangle(tabsBounds.x + advancedBounds.x, tabsBounds.y + advancedBounds.y,
			advancedBounds.width, advancedBounds.height));
		GuiAcceptanceSupport.await(() -> tabs.getSelectedIndex() == advancedIndex,
			"Robot click did not open Task Information Advanced");
		com.microproject.ui.dialog.util.ExtDateField dateField = UiComponentWalker.flatten(tabs.getComponentAt(advancedIndex)).stream()
			.filter(com.microproject.ui.dialog.util.ExtDateField.class::isInstance)
			.map(com.microproject.ui.dialog.util.ExtDateField.class::cast).findFirst().orElseThrow();
		JTextComponent dateInput = dateField.getFormattedTextField();
		java.util.List<com.microproject.ui.dialog.util.ExtDateField> advancedDateFields = UiComponentWalker.flatten(tabs.getComponentAt(advancedIndex)).stream()
			.filter(com.microproject.ui.dialog.util.ExtDateField.class::isInstance)
			.map(com.microproject.ui.dialog.util.ExtDateField.class::cast).toList();
		JTextComponent deadlineInput = advancedDateFields.get(1).getFormattedTextField();
		assertEquals(originalConstraintDate, task.getConstraintDate());
		DialogScreenshotArtifacts.capture(dialog, "issue-794-constraint-date-advanced-before-edit");
		String committedText = dateFormat.format(new java.util.Date(intendedConstraintDate));
		click(robot, dateInput);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_A);
		typeAscii(robot, committedText);
		press(robot, KeyEvent.VK_TAB);
		GuiAcceptanceSupport.await(() -> committedText.equals(dateInput.getText()),
			"Advanced constraint date field did not render its committed value");
		editedConstraintDate[0] = task.getConstraintDate();
		assertEquals(committedText, dateFormat.format(new java.util.Date(editedConstraintDate[0])),
			"physical Advanced constraint date entry must match the model's displayed date");
		assertNotEquals(originalConstraintDate, editedConstraintDate[0]);
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET.code(), task.getConstraintType());
		assertTrue(task.getStart() >= editedConstraintDate[0], "SNET target must honor its edited constraint date");
		assertEquals(task.getEffectiveWorkCalendar().adjustInsideCalendar(task.getConstraintDate(), false), task.getStart(),
			"SNET task start must be normalized to the first effective-calendar working time at or after its constraint");
		assertTrue(task.getStart() > beforeTargetStart, "later SNET date must move the target later");
		assertTrue(task.getEnd() > beforeTargetFinish,
			"later SNET date must move the target finish later; originalConstraint=" + originalConstraintDate
				+ ", enteredConstraint=" + editedConstraintDate[0] + ", beforeStart=" + beforeTargetStart
				+ ", beforeFinish=" + beforeTargetFinish + ", afterStart=" + task.getStart()
				+ ", afterFinish=" + task.getEnd());
		assertEquals(successor.getEffectiveWorkCalendar().adjustInsideCalendar(task.getEnd(), false), successor.getStart(),
			"FS successor must follow the target's edited finish");
		assertTrue(successor.getEnd() > beforeSuccessorFinish, "FS successor finish must follow the target's later schedule");
		assertEquals(beforeUnrelatedStart, unrelated.getStart(), "disconnected task start must remain unchanged");
		assertEquals(beforeUnrelatedFinish, unrelated.getEnd(), "disconnected task finish must remain unchanged");
		assertTrue(project.getUndoController().canUndo(), "constraint date edit must register Undo");
		String constraintDateUndoName = project.getUndoController().getUndoName();
		assertFalse(project.getUndoController().canRedo(), "fresh constraint date edit must not leave a stale Redo");
		long editedTargetStart = task.getStart();
		long editedTargetFinish = task.getEnd();
		long editedSuccessorStart = successor.getStart();
		long editedSuccessorFinish = successor.getEnd();

		String undoBeforeInvalidEntry = project.getUndoController().getUndoName();
		long deadlineBeforeInvalidEntry = task.getDeadline();
		click(robot, dateInput);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_A);
		typeAscii(robot, "invalid");
		String undoBeforeInvalidTab = project.getUndoController().getUndoName();
		long deadlineBeforeInvalidTab = task.getDeadline();
		press(robot, KeyEvent.VK_TAB);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
			.anyMatch(candidate -> candidate instanceof Dialog && candidate.isShowing()
				&& !(candidate instanceof TaskInformationDialog)),
			"invalid constraint date must show validation feedback on focus traversal");
		Dialog validationDialog = java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof Dialog && candidate.isShowing()
				&& !(candidate instanceof TaskInformationDialog)).map(Dialog.class::cast).findFirst().orElseThrow();
		JOptionPane validationPane = UiComponentWalker.flatten(validationDialog).stream()
			.filter(JOptionPane.class::isInstance).map(JOptionPane.class::cast).findFirst().orElseThrow();
		assertNotNull(validationPane.getMessage(), "validation feedback must explain the rejected date");
		String invalidTabState = "undoBeforeInvalidEntry=" + undoBeforeInvalidEntry + ", deadlineBeforeInvalidEntry=" + deadlineBeforeInvalidEntry
			+ ", undoBeforeInvalidTab=" + undoBeforeInvalidTab + ", deadlineBeforeInvalidTab=" + deadlineBeforeInvalidTab
			+ ", deadline=" + task.getDeadline() + ", deadlineText=" + deadlineInput.getText()
			+ ", focusOwner=" + java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
			+ ", constraintText=" + dateInput.getText() + ", canUndo=" + project.getUndoController().canUndo()
			+ ", undo=" + project.getUndoController().getUndoName() + ", canRedo=" + project.getUndoController().canRedo()
			+ ", redo=" + project.getUndoController().getRedoName();
		DialogScreenshotArtifacts.capture(validationDialog, "issue-794-constraint-date-invalid-feedback");
		assertEquals(editedConstraintDate[0], task.getConstraintDate(), "invalid input must preserve committed constraint date");
		assertEquals(editedTargetStart, task.getStart());
		assertEquals(editedTargetFinish, task.getEnd());
		assertEquals(editedSuccessorStart, successor.getStart());
		assertEquals(editedSuccessorFinish, successor.getEnd());
		assertEquals(beforeUnrelatedStart, unrelated.getStart());
		assertEquals(beforeUnrelatedFinish, unrelated.getEnd());
		assertTrue(project.getUndoController().canUndo(), "rejected input must leave the committed Undo state available");
		long deadlineWhileAlertOpen = task.getDeadline();
		String undoWhileAlertOpen = project.getUndoController().getUndoName();
		boolean redoWhileAlertOpen = project.getUndoController().canRedo();
		AbstractButton ok = findShowingButtonByText(validationDialog, Messages.getString("ButtonText.OK"));
		click(robot, ok);
		GuiAcceptanceSupport.await(() -> !validationDialog.isShowing(), "Robot did not dismiss invalid-date validation feedback");
		GuiAcceptanceSupport.await(() -> java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() != null,
			"focus did not return after dismissing invalid-date validation feedback");
		String focusAfterAlert = "focusAfterAlert=" + java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
			+ ", deadline=" + task.getDeadline() + ", deadlineText=" + deadlineInput.getText()
			+ ", constraintText=" + dateInput.getText() + ", canUndo=" + project.getUndoController().canUndo()
			+ ", undo=" + project.getUndoController().getUndoName() + ", canRedo=" + project.getUndoController().canRedo()
			+ ", redo=" + project.getUndoController().getRedoName();
		assertEquals(0L, deadlineWhileAlertOpen, "invalid Tab must not commit an unrelated Deadline while validation is open; " + invalidTabState);
		assertEquals(0L, task.getDeadline(), "invalid Tab must not change Deadline after feedback dismissal; " + focusAfterAlert);
		assertEquals(constraintDateUndoName, undoWhileAlertOpen, "invalid Tab must preserve Undo while validation is open; " + invalidTabState);
		assertEquals(constraintDateUndoName, project.getUndoController().getUndoName(),
			"invalid Tab must preserve Undo after feedback dismissal; " + focusAfterAlert);
		assertFalse(redoWhileAlertOpen, "invalid Tab must preserve Redo while validation is open; " + invalidTabState);
		assertFalse(project.getUndoController().canRedo(), "invalid Tab must preserve Redo after feedback dismissal; " + focusAfterAlert);
		String undoBeforeReset = project.getUndoController().getUndoName();
		assertEquals(constraintDateUndoName, undoBeforeReset, "closing validation feedback itself must not add an edit; " + focusAfterAlert);
		press(robot, KeyEvent.VK_ESCAPE);
		String afterReset = "focus=" + java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
			+ ", deadline=" + task.getDeadline() + ", deadlineText=" + deadlineInput.getText()
			+ ", constraintText=" + dateInput.getText() + ", constraintInputValue=" + ((javax.swing.JFormattedTextField) dateInput).getValue()
			+ ", constraintModel=" + task.getConstraintDate() + ", canUndo=" + project.getUndoController().canUndo()
			+ ", undo=" + project.getUndoController().getUndoName() + ", canRedo=" + project.getUndoController().canRedo()
			+ ", redo=" + project.getUndoController().getRedoName();
		DialogScreenshotArtifacts.capture(dialog, "issue-794-constraint-date-invalid-dismissed");
		assertEquals(constraintDateUndoName, project.getUndoController().getUndoName(),
			"canceling the rejected text must not add an edit; " + afterReset);
		AbstractButton closeButton = findShowingButtonByText(dialog, Messages.getString("ButtonText.OK"));
		click(robot, closeButton);
		String afterCloseClick = "focus=" + java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
			+ ", deadline=" + task.getDeadline() + ", deadlineText=" + deadlineInput.getText()
			+ ", constraintText=" + dateInput.getText() + ", constraintInputValue=" + ((javax.swing.JFormattedTextField) dateInput).getValue()
			+ ", constraintModel=" + task.getConstraintDate() + ", canUndo=" + project.getUndoController().canUndo()
			+ ", undo=" + project.getUndoController().getUndoName() + ", canRedo=" + project.getUndoController().canRedo()
			+ ", redo=" + project.getUndoController().getRedoName();
		GuiAcceptanceSupport.await(() -> !dialog.isVisible(), "Robot did not close Task Information before project Undo");
		String undoNameBefore = project.getUndoController().getUndoName();
		assertEquals(constraintDateUndoName, undoNameBefore,
			"closing after rejected input must leave constraint date as the next Undo; afterReset=" + afterReset
				+ "; afterCloseClick=" + afterCloseClick);
		assertFalse(project.getUndoController().canRedo(), "closing after rejected input must preserve Redo availability");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		try {
			GuiAcceptanceSupport.await(() -> task.getConstraintDate() == originalConstraintDate,
				"Ctrl+Z did not restore the original constraint date");
		} catch (AssertionError failure) {
			throw new AssertionError(failure.getMessage() + "; original=" + originalConstraintDate
				+ ", current=" + task.getConstraintDate() + ", currentText="
				+ dateFormat.format(new java.util.Date(task.getConstraintDate())) + ", canUndo="
				+ project.getUndoController().canUndo() + ", canRedo=" + project.getUndoController().canRedo()
				+ ", undoNameBefore=" + undoNameBefore + ", undoNameAfter="
				+ project.getUndoController().getUndoName() + ", redoNameAfter="
				+ project.getUndoController().getRedoName(), failure);
		}
		assertEquals(beforeTargetStart, task.getStart());
		assertEquals(beforeTargetFinish, task.getEnd());
		assertEquals(beforeSuccessorStart, successor.getStart());
		assertEquals(beforeSuccessorFinish, successor.getEnd());
		assertEquals(beforeUnrelatedStart, unrelated.getStart());
		assertEquals(beforeUnrelatedFinish, unrelated.getEnd());
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> task.getConstraintDate() == editedConstraintDate[0],
			"Ctrl+Y did not restore the edited constraint date");
		assertEquals(editedTargetStart, task.getStart());
		assertEquals(editedTargetFinish, task.getEnd());
		assertEquals(editedSuccessorStart, successor.getStart());
		assertEquals(editedSuccessorFinish, successor.getEnd());
		assertEquals(beforeUnrelatedStart, unrelated.getStart());
		assertEquals(beforeUnrelatedFinish, unrelated.getEnd());
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(project, saved), "MPO save rejected physical constraint date edit");
		Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		NormalTask reopenedTask = (NormalTask) reopened.getTaskList().stream()
			.filter(candidate -> candidate.getId() == task.getId() && task.getName().equals(candidate.getName()))
			.findFirst().orElseThrow();
		assertEquals(task.getId(), reopenedTask.getId(), "MPO reload must retain the task's serialized UID");
		assertEquals(editedConstraintDate[0], reopenedTask.getConstraintDate());
		assertEquals(com.microproject.schedule.ConstraintType.Kind.SNET.code(), reopenedTask.getConstraintType());
		assertEquals(editedTargetStart, reopenedTask.getStart());
		assertEquals(editedTargetFinish, reopenedTask.getEnd());
		NormalTask reopenedSuccessor = taskNamed(reopened, successor.getName());
		assertEquals(editedSuccessorStart, reopenedSuccessor.getStart());
		assertEquals(editedSuccessorFinish, reopenedSuccessor.getEnd());
		NormalTask reopenedUnrelated = taskNamed(reopened, unrelated.getName());
		assertEquals(beforeUnrelatedStart, reopenedUnrelated.getStart());
		assertEquals(beforeUnrelatedFinish, reopenedUnrelated.getEnd());
	}

	private static JComboBox<?> findConstraintTypeCombo(Component component) {
		if (component instanceof JComboBox<?> combo)
			for (int index = 0; index < combo.getItemCount(); index++)
				if (Messages.getString("ConstraintType.ASAP").equals(String.valueOf(combo.getItemAt(index)))) return combo;
		if (component instanceof java.awt.Container container)
			for (Component child : container.getComponents()) {
				JComboBox<?> match = findConstraintTypeCombo(child);
				if (match != null) return match;
			}
		return null;
	}

	private static JTextComponent findTextComponent(Component component, String value) {
		if (component instanceof JTextComponent text && value.equals(text.getText())) return text;
		if (component instanceof java.awt.Container container)
			for (Component child : container.getComponents()) {
				JTextComponent match = findTextComponent(child, value);
				if (match != null) return match;
			}
		return null;
	}

	private static void assertTaskAssignmentShowsResource(Robot robot, TaskInformationDialog dialog,
			String expectedResourceName) throws Exception {
		JTabbedPane tabs = findTabbedPane(dialog);
		int resourcesTab = tabs.indexOfTab(Messages.getString("TaskInformationDialog.Resources")); //$NON-NLS-1$
		assertTrue(resourcesTab >= 0, "Task Information must expose the Resources tab");
		Rectangle tabsBounds = boundsOnScreen(tabs);
		Rectangle tabBounds = tabs.getBoundsAt(resourcesTab);
		click(robot, new Rectangle(tabsBounds.x + tabBounds.x, tabsBounds.y + tabBounds.y,
				tabBounds.width, tabBounds.height));
		GuiAcceptanceSupport.await(() -> tabs.getSelectedIndex() == resourcesTab,
				"Robot click did not select Task Information's Resources tab");
		SpreadSheet assignments = findSpreadSheet(tabs.getComponentAt(resourcesTab));
		assertNotNull(assignments, "Task Information Resources tab must contain its assignment spreadsheet");
		assertEquals(UsageDetailView.resourceAssignmentSpreadsheetCategory, assignments.getSpreadSheetCategory());
		// The tab is selected before its table has the rows of the task.
		GuiAcceptanceSupport.await(() -> assignments.getRowCount() > 0,
			"Task Information must show the task's resource assignment");
		JScrollPane assignmentViewport = enclosingScrollPane(assignments);
		assertNotNull(assignmentViewport, "Task Information assignment spreadsheet must have a scroll viewport");
		JComponent resourcesView = (JComponent) ((JScrollPane) tabs.getComponentAt(resourcesTab))
			.getViewport().getView();
		Rectangle assignmentBounds = SwingUtilities.convertRectangle(assignmentViewport.getParent(),
			assignmentViewport.getBounds(), resourcesView);
		assertTrue(assignmentBounds.height * 2 >= resourcesView.getHeight(),
			"Task Information Resources tab must give its growable assignment table most of the viewport; table="
				+ assignmentBounds + ", tabContent=" + resourcesView.getBounds());
		SpreadSheetModel model = (SpreadSheetModel) assignments.getModel();
		String displayedResourceName = null;
		for (int viewColumn = 0; viewColumn < assignments.getColumnModel().getColumnCount(); viewColumn++) {
			int modelColumn = assignments.convertColumnIndexToModel(viewColumn);
			Field field = model.getFieldInColumn(modelColumn);
			if (field != null && field.isNameField()) {
				displayedResourceName = String.valueOf(model.getValueAt(0, modelColumn));
				break;
			}
		}
		assertEquals(expectedResourceName, displayedResourceName,
				"Task Information must show the assigned resource name");
	}

	private static SpreadSheet findSpreadSheet(Component component) {
		if (component instanceof SpreadSheet sheet)
			return sheet;
		if (component instanceof java.awt.Container container)
			for (Component child : container.getComponents()) {
				SpreadSheet sheet = findSpreadSheet(child);
				if (sheet != null)
					return sheet;
			}
		return null;
	}

	private static JScrollPane enclosingScrollPane(Component component) {
		for (java.awt.Container parent = component.getParent(); parent != null; parent = parent.getParent())
			if (parent instanceof JScrollPane scrollPane)
				return scrollPane;
		return null;
	}

	private static void assertTabsUseAvailableScreenHeight(TaskInformationDialog dialog) throws Exception {
		GraphicsConfiguration configuration = dialog.getGraphicsConfiguration();
		assertNotNull(configuration, "Task Information must belong to a display configuration");
		Rectangle monitor = configuration.getBounds();
		Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
		Rectangle usable = new Rectangle(monitor.x + insets.left, monitor.y + insets.top,
				monitor.width - insets.left - insets.right, monitor.height - insets.top - insets.bottom);
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(usable.contains(dialog.getBounds()), () -> "Task Information dialog must fit the usable monitor bounds; dialog="
					+ dialog.getBounds() + ", usable=" + usable);
			JTabbedPane tabs = findTabbedPane(dialog);
			for (int tabIndex = 0; tabIndex < tabs.getTabCount(); tabIndex++) {
				tabs.setSelectedIndex(tabIndex);
				layoutTree(dialog);
				JScrollPane tab = (JScrollPane) tabs.getComponentAt(tabIndex);
				int maxViewportHeight = Math.max(120, usable.height - 160);
				int preferredContentHeight = tab.getViewport().getView().getPreferredSize().height;
				if (preferredContentHeight <= maxViewportHeight)
					assertFalse(tab.getVerticalScrollBar().isVisible(),
							"Tab " + tabs.getTitleAt(tabIndex)
								+ " should not scroll when its content fits within the available screen height");
				else
					assertTrue(tab.getVerticalScrollBar().isVisible(),
							"Tab " + tabs.getTitleAt(tabIndex)
								+ " should remain scrollable when its content exceeds the available screen height");
			}
			tabs.setSelectedIndex(0);
			layoutTree(dialog);
			JScrollPane generalTab = (JScrollPane) tabs.getComponentAt(0);
			Component generalContent = generalTab.getViewport().getView();
			Rectangle nameLabelBounds = componentBounds(generalContent,
				Messages.getString("Field.name") + ":"); //$NON-NLS-1$
			assertNotNull(nameLabelBounds, "Task Information General tab must expose its task name label");
			int expectedTopAllowance = ((JComponent) generalContent).getInsets().top
				+ nameLabelBounds.height;
			assertTrue(nameLabelBounds.y <= expectedTopAllowance,
				"Task Information General tab must keep its first form row near the viewport top; top gap="
					+ nameLabelBounds.y + "px, content=" + generalContent.getBounds() + ", viewport="
					+ generalTab.getViewport().getExtentSize() + ", allowed=" + expectedTopAllowance);
		});
	}

	private static Rectangle componentBounds(Component root, String labelText) {
		if (root instanceof JLabel label && labelText.equals(label.getText()))
			return new Rectangle(0, 0, label.getWidth(), label.getHeight());
		if (!(root instanceof java.awt.Container container))
			return null;
		for (Component child : container.getComponents()) {
			if (!child.isVisible())
				continue;
			Rectangle bounds = componentBounds(child, labelText);
			if (bounds != null) {
				bounds.translate(child.getX(), child.getY());
				return bounds;
			}
		}
		return null;
	}

	private static void assertTextStyleTabComponentsFit(TaskInformationDialog dialog) throws Exception {
		DialogLayoutAssertions.assertTextControlsAtPreferredHeight(dialog, "Task Information dialog");
		final List<String> tabTitles = new ArrayList<>();
		final List<java.awt.Container> tabContainers = new ArrayList<>();
		SwingUtilities.invokeAndWait(() -> {
			JTabbedPane tabs = findTabbedPane(dialog);
			assertNotNull(tabs, "Task Information must expose its tabs");
			AbstractButton help = findVisibleButton(dialog, MenuManager.getMenuString("Help.text"));
			assertNotNull(help, "Task Information must expose its online Help button");
			assertTrue(help.getHeight() >= help.getPreferredSize().height,
				"online Help button must retain its font-derived preferred height");
			for (int tabIndex = 0; tabIndex < tabs.getTabCount(); tabIndex++) {
				tabs.setSelectedIndex(tabIndex);
				layoutTree(dialog);
				Component tab = tabs.getComponentAt(tabIndex);
				if (tab instanceof JScrollPane scrollPane
						&& scrollPane.getViewport().getView() instanceof java.awt.Container view)
					tab = view;
				assertTrue(tab instanceof java.awt.Container,
					"Task Information tab has no layout container: " + tabs.getTitleAt(tabIndex));
				tabTitles.add(tabs.getTitleAt(tabIndex));
				tabContainers.add((java.awt.Container) tab);
			}
		});
		assertTrue(tabContainers.size() >= 3, "Task Information must expose all expected tabs");
		for (int tabIndex = 0; tabIndex < tabContainers.size(); tabIndex++)
			DialogLayoutAssertions.assertTextControlsAtPreferredHeight(tabContainers.get(tabIndex),
				"Task Information tab " + tabTitles.get(tabIndex));
	}

	private static JTabbedPane findTabbedPane(java.awt.Container root) {
		for (Component child : root.getComponents()) {
			if (child instanceof JTabbedPane tabs)
				return tabs;
			if (child instanceof java.awt.Container nested) {
				JTabbedPane tabs = findTabbedPane(nested);
				if (tabs != null)
					return tabs;
			}
		}
		return null;
	}

	private static void clickTab(Robot robot, JTabbedPane tabs, int index) throws Exception {
		Rectangle tabsBounds = boundsOnScreen(tabs);
		Rectangle tabBounds = tabs.getBoundsAt(index);
		click(robot, new Rectangle(tabsBounds.x + tabBounds.x, tabsBounds.y + tabBounds.y, tabBounds.width, tabBounds.height));
		GuiAcceptanceSupport.await(() -> tabs.getSelectedIndex() == index, "Robot click did not select Task Information tab " + index);
	}

	private static void layoutTree(java.awt.Container root) {
		root.doLayout();
		for (Component child : root.getComponents()) {
			if (child instanceof java.awt.Container nested)
				layoutTree(nested);
		}
	}

	@Test
	void usageDetailViewRouteConstructsWithoutRuntimeFailure() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI view coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTaskWithProgress(0.0d);
		Resource assignmentResource = task.getOwningProject().getResourcePool().getResourceList().get(0);
		AssignmentService.getInstance().newAssignment(task, assignmentResource, 1.0d, 0L, this);
		task.getOwningProject().recalculate();
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null,
			"usage-detail window did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View ribbon tab");
		AbstractButton ganttButton = findShowingButtonByCommand("RibbonGantt");
		click(robot, ganttButton);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof GanttView gantt
			&& !gantt.isTracking(), "Gantt did not become the active view after a Robot click");
		assertGanttSelectedTaskZoom(robot, (GanttView)manager.getCurrentFrame().getActiveTopView(), task);
		AbstractButton trackingGanttButton = findShowingButtonByCommand("RibbonTrackingGantt");
		click(robot, trackingGanttButton);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof GanttView gantt
			&& gantt.isTracking(), "Tracking Gantt did not become the active view after a Robot click");
		assertGanttSelectedTaskZoom(robot, (GanttView)manager.getCurrentFrame().getActiveTopView(), task);
		AbstractButton taskUsageButton = findShowingButtonByCommand("RibbonTaskUsageDetail");
		click(robot, taskUsageButton);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof UsageDetailView,
			"Task Usage did not become the active view after a Robot click");
		UsageDetailView taskUsage = (UsageDetailView)manager.getCurrentFrame().getActiveTopView();
		assertNotNull(taskUsage.getSpreadSheet(), "task usage left spreadsheet was not initialized");
		assertNotNull(taskUsage.getTimeSpreadSheet(), "task usage time spreadsheet was not initialized");
		assertTrue(taskUsage.getSpreadSheet().getModel().getRowCount() > 0,
			"task usage spreadsheet did not expose the fixture task");
		assertNotNull(taskUsage.getTimeSpreadSheet().getModel(), "task usage time model was not initialized");
		assertTrue(taskUsage.getTimeSpreadSheet().getModel().getRowCount() > 0,
			"task usage time spreadsheet did not expose its time rows");
		assertUsageSelectedTaskZoom(robot, taskUsage, task);

		AbstractButton resourceUsageButton = findShowingButtonByCommand("RibbonResourceUsageDetail");
		click(robot, resourceUsageButton);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof UsageDetailView,
			"Resource Usage did not remain a usable active view after a Robot click");
		UsageDetailView resourceUsage = (UsageDetailView)manager.getCurrentFrame().getActiveTopView();
		assertNotNull(resourceUsage.getSpreadSheet(), "resource usage left spreadsheet was not initialized");
		assertNotNull(resourceUsage.getTimeSpreadSheet(), "resource usage time spreadsheet was not initialized");
		assertTrue(resourceUsage.getSpreadSheet().getModel().getRowCount() > 0,
			"resource usage spreadsheet did not expose the fixture resource");
		assertNotNull(resourceUsage.getTimeSpreadSheet().getModel(), "resource usage time model was not initialized");
		assertTrue(resourceUsage.getTimeSpreadSheet().getModel().getRowCount() > 0,
			"resource usage time spreadsheet did not expose its time rows");
		assertUsageSelectedTaskZoom(robot, resourceUsage, task);
	}

	@Test
	void timescaleRibbonChooserPhysicallyShowsConfiguredHierarchyLabels() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot timescale chooser coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		String formatTabLabel = ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("FormatRibbonTask.title");
		AtomicReference<AbstractButton> formatTabReference = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> formatTabReference.set(UiComponentWalker.flatten(window).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast).filter(AbstractButton::isShowing)
			.filter(button -> button.getText() != null && button.getText().contains(formatTabLabel))
			.findFirst().orElse(null)));
		AbstractButton formatTab = formatTabReference.get();
		assertNotNull(formatTab, "The contextual Gantt Format tab was not rendered");
		clickAndAwaitSelected(robot, formatTab, "Robot click did not select the Gantt Chart Format ribbon tab");
		SwingUtilities.invokeAndWait(() -> {
			DocumentStatusBar status = UiComponentWalker.flatten(window).stream()
				.filter(DocumentStatusBar.class::isInstance).map(DocumentStatusBar.class::cast)
				.filter(DocumentStatusBar::isShowing).findFirst().orElseThrow();
			String zoom = status.zoomLabel().getText();
			assertTrue(zoom.contains(">") || zoom.contains("＞"), "status must show the hierarchy: " + zoom);
			assertFalse(zoom.matches(".*\\([0-9]+/[0-9]+.*"), "status must omit the position: " + zoom);
		});
		click(robot, findShowingButtonByCommand("RibbonTimescale"));
		AtomicBoolean chooserVisible = new AtomicBoolean();
		GuiAcceptanceSupport.await(() -> {
			try {
				SwingUtilities.invokeAndWait(() -> chooserVisible.set(java.util.Arrays.stream(Window.getWindows())
					.anyMatch(candidate -> candidate.isShowing() && UiComponentWalker.flatten(candidate).stream()
						.anyMatch(JComboBox.class::isInstance))));
			} catch (Exception exception) {
				throw new AssertionError("Unable to inspect the Timescale chooser on the EDT", exception);
			}
			return chooserVisible.get();
		}, "the physical Timescale ribbon command did not open its chooser");
		AtomicReference<String[]> expectedReference = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			var scales = com.microproject.configuration.Configuration.getInstance().getTimeScales();
			expectedReference.set(DocumentStatusBar.formatScaleChoices(
				manager.getMenuManager().getString("RibbonTimescale.text"), scales.getScaleCount(), scales::getScale));
		});
		String[] expected = expectedReference.get();
		AtomicReference<JComboBox<?>> comboReference = new AtomicReference<>();
		List<String> renderedLabels = new ArrayList<>();
		SwingUtilities.invokeAndWait(() -> {
			JComboBox<?> combo = java.util.Arrays.stream(Window.getWindows()).filter(Window::isShowing)
				.flatMap(candidate -> UiComponentWalker.flatten(candidate).stream())
				.filter(JComboBox.class::isInstance).map(JComboBox.class::cast)
				.filter(candidate -> candidate.getItemCount() == expected.length
					&& expected[0].equals(candidate.getItemAt(0)))
				.findFirst().orElse(null);
			if (combo != null) {
				comboReference.set(combo);
				for (int index = 0; index < combo.getItemCount(); index++)
					renderedLabels.add((String)combo.getItemAt(index));
			}
		});
		JComboBox<?> combo = comboReference.get();
		assertNotNull(combo, "The Timescale chooser did not render its scale list");
		assertEquals(9, renderedLabels.size(), "the rendered chooser must retain all nine configured scale levels");
		for (int index = 0; index < expected.length; index++) {
			String actual = renderedLabels.get(index);
			assertEquals(expected[index], actual, "rendered hierarchy label at scale " + (index + 1));
			assertFalse(actual.contains("Timescale"), "chooser rows must omit the title prefix");
			assertFalse(actual.matches(".*\\s+[1-9]$"), "chooser rows must omit the position suffix");
		}
		click(robot, combo);
		AtomicBoolean popupVisible = new AtomicBoolean();
		GuiAcceptanceSupport.await(() -> {
			try {
				SwingUtilities.invokeAndWait(() -> popupVisible.set(combo.isShowing() && combo.isPopupVisible()
					&& combo.getItemCount() == expected.length));
			} catch (Exception exception) {
				throw new AssertionError("Unable to inspect the visible Timescale dropdown on the EDT", exception);
			}
			return popupVisible.get();
		}, "the chooser's physical dropdown did not render all scale rows");
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
	}

	@Test
	void physicalSelectedTasksZoomFitsBothSeparatedGanttTasksWithoutChangingModelOrUndo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask first = createTask();
		Project project = first.getOwningProject();
		// #1831: the +10 / +70 day offsets must not depend on the run date's weekday.
		project.setStartDate(com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.JANUARY, 5).getTimeInMillis());
		NormalTask second = project.createScriptedTask();
		second.setName("Second separated zoom task");
		Resource usageResource = project.getResourcePool().getResourceList().get(0);
		AssignmentService.getInstance().newAssignment(first, usageResource, 1.0d, 0L, this);
		AssignmentService.getInstance().newAssignment(second, usageResource, 1.0d, 0L, this);
		long day = CalendarOption.getInstance().getMillisPerDay();
		long firstStart = project.getStart() + 10L * day;
		long secondStart = project.getStart() + 70L * day;
		first.setStart(firstStart);
		first.setDuration(2L * day);
		second.setStart(secondStart);
		second.setDuration(3L * day);
		project.recalculate();
		long firstEnd = first.getEnd();
		long secondEnd = second.getEnd();
		project.getUndoController().clear();
		assertFalse(project.getUndoController().canUndo(), "zoom fixture must start with an empty project undo history");
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveTopView() instanceof GanttView,
			"Gantt did not become the active view");
		GanttView view = (GanttView)manager.getCurrentFrame().getActiveTopView();
		SpreadSheet sheet = view.getSpreadSheet();
		int firstRow = rowForTask(sheet, first);
		int secondRow = rowForTask(sheet, second);
		assertTrue(firstRow >= 0 && secondRow >= 0 && firstRow != secondRow,
			"Gantt must expose both separated fixture tasks");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View ribbon tab");
		AbstractButton ganttButton = findShowingButtonByCommand("RibbonGantt");
		click(robot, ganttButton);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof GanttView gantt
			&& !gantt.isTracking(), "Gantt did not become the active view after a Robot click");
		dismissRibbonOverflow(robot, ganttButton, viewTab,
			() -> manager.getCurrentFrame().getActiveTopView() instanceof GanttView gantt && !gantt.isTracking(),
			"Closing the View ribbon overflow must preserve the Gantt view");
		view = (GanttView)manager.getCurrentFrame().getActiveTopView();
		sheet = view.getSpreadSheet();
		firstRow = rowForTask(sheet, first);
		secondRow = rowForTask(sheet, second);
		final GanttView selectedView = view;
		final SpreadSheet selectedSheet = sheet;
		final int selectedFirstRow = firstRow;
		final int selectedSecondRow = secondRow;
		click(robot, cellOnScreen(selectedSheet, selectedFirstRow, nameColumn(selectedSheet)));
		Rectangle secondCell = cellOnScreen(selectedSheet, selectedSecondRow, nameColumn(selectedSheet));
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.mouseMove(secondCell.x + secondCell.width / 2, secondCell.y + secondCell.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> java.util.Arrays.equals(selectedSheet.getSelectedRows(),
			new int[] { selectedFirstRow, selectedSecondRow }),
			"Robot Ctrl-click must select both separated Gantt task rows");
		assertArrayEquals(new long[] { first.getUniqueId(), second.getUniqueId() },
			java.util.Arrays.stream(selectedSheet.getSelectedRows()).mapToLong(row ->
				((Task)((SpreadSheetModel)selectedSheet.getModel()).getNodeForDisplayRow(row).getImpl()).getUniqueId()).toArray(),
			"physical selection must contain both stable task IDs");
		AbstractButton zoomSelected = findShowingButtonByCommand("RibbonZoomSelectedTasks");
		GuiAcceptanceSupport.await(zoomSelected::isEnabled, "Selected Tasks zoom remained disabled for two dated Gantt rows");
		logSelectedZoomState("Gantt before", selectedSheet, selectedView.getGantt(),
			selectedView::getVisibleDateRange, selectedView::getScale, first, second);
		click(robot, zoomSelected);
		try {
			GuiAcceptanceSupport.await(() -> {
				var visible = selectedView.getVisibleDateRange();
				return visible != null && visible.start() <= firstStart && visible.end() >= secondEnd;
			}, "Selected Tasks zoom did not fit the full two-task date span");
		} finally {
			logSelectedZoomState("Gantt after", selectedSheet, selectedView.getGantt(),
				selectedView::getVisibleDateRange, selectedView::getScale, first, second);
		}
		dismissRibbonOverflow(robot, zoomSelected, viewTab, () -> {
			var visible = selectedView.getVisibleDateRange();
			return visible != null && visible.start() <= firstStart && visible.end() >= secondEnd
				&& java.util.Arrays.equals(selectedSheet.getSelectedRows(), new int[] { selectedFirstRow, selectedSecondRow });
		}, "Closing the View ribbon overflow must preserve Gantt zoom and selection");
		assertEquals(firstStart, first.getStart(), "zoom must not change the first selected task start");
		assertEquals(firstEnd, first.getEnd(), "zoom must not change the first selected task finish");
		assertEquals(secondStart, second.getStart(), "zoom must not change the second selected task start");
		assertEquals(secondEnd, second.getEnd(), "zoom must not change the second selected task finish");
		assertFalse(project.getUndoController().canUndo(), "view-only zoom must not add project undo history");

		AbstractButton taskUsageButton = findShowingButtonByCommand("RibbonTaskUsageDetail");
		click(robot, taskUsageButton);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof UsageDetailView,
			"Task Usage did not become the active view after a Robot click");
		dismissRibbonOverflow(robot, taskUsageButton, viewTab,
			() -> manager.getCurrentFrame().getActiveTopView() instanceof UsageDetailView,
			"Closing the View ribbon overflow must preserve Task Usage");
		UsageDetailView usageView = (UsageDetailView)manager.getCurrentFrame().getActiveTopView();
		SpreadSheet usageSheet = usageView.getSpreadSheet();
		int usageFirstRow = rowForUsageTask(usageView, first);
		int usageSecondRow = rowForUsageTask(usageView, second);
		assertTrue(usageFirstRow >= 0 && usageSecondRow >= 0 && usageFirstRow != usageSecondRow,
			"Task Usage must expose both separated fixture tasks");
		click(robot, cellOnScreen(usageSheet, usageFirstRow, 0));
		Rectangle usageSecondCell = cellOnScreen(usageSheet, usageSecondRow, 0);
		robot.keyPress(KeyEvent.VK_SHIFT);
		robot.mouseMove(usageSecondCell.x + usageSecondCell.width / 2, usageSecondCell.y + usageSecondCell.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.keyRelease(KeyEvent.VK_SHIFT);
		robot.waitForIdle();
		assertArrayEquals(new long[] { first.getUniqueId(), second.getUniqueId() },
			java.util.Arrays.stream(usageSheet.getSelectedRows()).mapToLong(row -> {
				Object implementation = ((SpreadSheetModel)usageSheet.getModel()).getNodeForDisplayRow(row).getImpl();
				return implementation instanceof Assignment assignment
					? assignment.getTask().getUniqueId() : ((Task)implementation).getUniqueId();
			}).distinct().sorted().toArray(), "Task Usage Shift-selection must contain both stable task IDs");
		AbstractButton usageZoomSelected = findShowingButtonByCommand("RibbonZoomSelectedTasks");
		GuiAcceptanceSupport.await(usageZoomSelected::isEnabled,
			"Selected Tasks zoom remained disabled for two dated Task Usage rows");
		logSelectedZoomState("Task Usage before", usageSheet, usageView.getTimeSpreadSheet(),
			usageView::getVisibleDateRange, usageView::getScale, first, second);
		click(robot, usageZoomSelected);
		try {
			GuiAcceptanceSupport.await(() -> {
				var visible = usageView.getVisibleDateRange();
				return visible != null && visible.start() <= firstStart && visible.end() >= secondEnd;
			}, "Task Usage Selected Tasks zoom did not fit the full two-task date span");
		} finally {
			logSelectedZoomState("Task Usage after", usageSheet, usageView.getTimeSpreadSheet(),
				usageView::getVisibleDateRange, usageView::getScale, first, second);
		}
		dismissRibbonOverflow(robot, usageZoomSelected, viewTab, () -> {
			var visible = usageView.getVisibleDateRange();
			return visible != null && visible.start() <= firstStart && visible.end() >= secondEnd
				&& java.util.Arrays.equals(new long[] { first.getUniqueId(), second.getUniqueId() },
					java.util.Arrays.stream(usageSheet.getSelectedRows()).mapToLong(row -> {
					Object implementation = ((SpreadSheetModel)usageSheet.getModel()).getNodeForDisplayRow(row).getImpl();
					return implementation instanceof Assignment assignment
						? assignment.getTask().getUniqueId() : ((Task)implementation).getUniqueId();
					}).distinct().sorted().toArray());
		}, "Closing the View ribbon overflow must preserve Task Usage zoom and selection");
		assertEquals(firstStart, first.getStart(), "Task Usage zoom must not change first task start");
		assertEquals(firstEnd, first.getEnd(), "Task Usage zoom must not change first task finish");
		assertEquals(secondStart, second.getStart(), "Task Usage zoom must not change second task start");
		assertEquals(secondEnd, second.getEnd(), "Task Usage zoom must not change second task finish");
		assertFalse(project.getUndoController().canUndo(), "Task Usage view-only zoom must not add project undo history");

		AbstractButton trackingGanttButton = findShowingButtonByCommand("RibbonTrackingGantt");
		click(robot, trackingGanttButton);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof GanttView gantt
			&& gantt.isTracking(), "Tracking Gantt did not become active after a Robot click");
		dismissRibbonOverflow(robot, trackingGanttButton, viewTab,
			() -> manager.getCurrentFrame().getActiveTopView() instanceof GanttView gantt && gantt.isTracking(),
			"Closing the View ribbon overflow must preserve Tracking Gantt");
		GanttView trackingView = (GanttView)manager.getCurrentFrame().getActiveTopView();
		SpreadSheet trackingSheet = trackingView.getSpreadSheet();
		int trackingFirstRow = rowForTask(trackingSheet, first);
		int trackingSecondRow = rowForTask(trackingSheet, second);
		assertTrue(trackingFirstRow >= 0 && trackingSecondRow >= 0 && trackingFirstRow != trackingSecondRow,
			"Tracking Gantt must expose both separated fixture tasks");
		click(robot, cellOnScreen(trackingSheet, trackingFirstRow, nameColumn(trackingSheet)));
		Rectangle trackingSecondCell = cellOnScreen(trackingSheet, trackingSecondRow, nameColumn(trackingSheet));
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.mouseMove(trackingSecondCell.x + trackingSecondCell.width / 2,
			trackingSecondCell.y + trackingSecondCell.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
		assertArrayEquals(new int[] { trackingFirstRow, trackingSecondRow }, trackingSheet.getSelectedRows(),
			"Robot Ctrl-click must select both separated Tracking Gantt task rows");
		assertArrayEquals(new long[] { first.getUniqueId(), second.getUniqueId() },
			java.util.Arrays.stream(trackingSheet.getSelectedRows()).mapToLong(row ->
				((Task)((SpreadSheetModel)trackingSheet.getModel()).getNodeForDisplayRow(row).getImpl()).getUniqueId()).toArray(),
			"Tracking Gantt physical selection must contain both stable task IDs");
		AbstractButton trackingZoomSelected = findShowingButtonByCommand("RibbonZoomSelectedTasks");
		GuiAcceptanceSupport.await(trackingZoomSelected::isEnabled,
			"Selected Tasks zoom remained disabled for two dated Tracking Gantt rows");
		logSelectedZoomState("Tracking Gantt before", trackingSheet, trackingView.getGantt(),
			trackingView::getVisibleDateRange, trackingView::getScale, first, second);
		click(robot, trackingZoomSelected);
		try {
			GuiAcceptanceSupport.await(() -> {
				var visible = trackingView.getVisibleDateRange();
				return visible != null && visible.start() <= firstStart && visible.end() >= secondEnd;
			}, "Tracking Gantt Selected Tasks zoom did not fit the full two-task date span");
		} finally {
			logSelectedZoomState("Tracking Gantt after", trackingSheet, trackingView.getGantt(),
				trackingView::getVisibleDateRange, trackingView::getScale, first, second);
		}
		dismissRibbonOverflow(robot, trackingZoomSelected, viewTab, () -> {
			var visible = trackingView.getVisibleDateRange();
			return visible != null && visible.start() <= firstStart && visible.end() >= secondEnd
				&& java.util.Arrays.equals(trackingSheet.getSelectedRows(), new int[] { trackingFirstRow, trackingSecondRow });
		}, "Closing the View ribbon overflow must preserve Tracking Gantt zoom and selection");
		assertEquals(firstStart, first.getStart(), "Tracking Gantt zoom must not change first task start");
		assertEquals(firstEnd, first.getEnd(), "Tracking Gantt zoom must not change first task finish");
		assertEquals(secondStart, second.getStart(), "Tracking Gantt zoom must not change second task start");
		assertEquals(secondEnd, second.getEnd(), "Tracking Gantt zoom must not change second task finish");
		assertFalse(project.getUndoController().canUndo(), "Tracking Gantt view-only zoom must not add project undo history");

		AbstractButton resourceUsageButton = findShowingButtonByCommand("RibbonResourceUsageDetail");
		click(robot, resourceUsageButton);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof UsageDetailView,
			"Resource Usage did not become active after a Robot click");
		dismissRibbonOverflow(robot, resourceUsageButton, viewTab,
			() -> manager.getCurrentFrame().getActiveTopView() instanceof UsageDetailView,
			"Closing the View ribbon overflow must preserve Resource Usage");
		UsageDetailView resourceUsageView = (UsageDetailView)manager.getCurrentFrame().getActiveTopView();
		SpreadSheet resourceUsageSheet = resourceUsageView.getSpreadSheet();
		int resourceFirstRow = rowForUsageTask(resourceUsageView, first);
		int resourceSecondRow = rowForUsageTask(resourceUsageView, second);
		assertTrue(resourceFirstRow >= 0 && resourceSecondRow >= 0 && resourceFirstRow != resourceSecondRow,
			"Resource Usage must expose both assigned fixture tasks");
		click(robot, cellOnScreen(resourceUsageSheet, resourceFirstRow, 0));
		Rectangle resourceSecondCell = cellOnScreen(resourceUsageSheet, resourceSecondRow, 0);
		robot.keyPress(KeyEvent.VK_SHIFT);
		robot.mouseMove(resourceSecondCell.x + resourceSecondCell.width / 2,
			resourceSecondCell.y + resourceSecondCell.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.keyRelease(KeyEvent.VK_SHIFT);
		robot.waitForIdle();
		assertArrayEquals(new long[] { first.getUniqueId(), second.getUniqueId() },
			java.util.Arrays.stream(resourceUsageSheet.getSelectedRows()).mapToLong(row -> {
				Object implementation = ((SpreadSheetModel)resourceUsageSheet.getModel()).getNodeForDisplayRow(row).getImpl();
				return implementation instanceof Assignment assignment
					? assignment.getTask().getUniqueId() : ((Task)implementation).getUniqueId();
			}).distinct().sorted().toArray(), "Resource Usage Shift-selection must contain both stable task IDs");
		AbstractButton resourceZoomSelected = findShowingButtonByCommand("RibbonZoomSelectedTasks");
		GuiAcceptanceSupport.await(resourceZoomSelected::isEnabled,
			"Selected Tasks zoom remained disabled for two dated Resource Usage assignment rows");
		logSelectedZoomState("Resource Usage before", resourceUsageSheet, resourceUsageView.getTimeSpreadSheet(),
			resourceUsageView::getVisibleDateRange, resourceUsageView::getScale, first, second);
		click(robot, resourceZoomSelected);
		try {
			GuiAcceptanceSupport.await(() -> {
				var visible = resourceUsageView.getVisibleDateRange();
				return visible != null && visible.start() <= firstStart && visible.end() >= secondEnd;
			}, "Resource Usage Selected Tasks zoom did not fit the full two-task date span");
		} finally {
			logSelectedZoomState("Resource Usage after", resourceUsageSheet, resourceUsageView.getTimeSpreadSheet(),
				resourceUsageView::getVisibleDateRange, resourceUsageView::getScale, first, second);
		}
		dismissRibbonOverflow(robot, resourceZoomSelected, viewTab, () -> {
			var visible = resourceUsageView.getVisibleDateRange();
			return visible != null && visible.start() <= firstStart && visible.end() >= secondEnd
				&& java.util.Arrays.equals(new long[] { first.getUniqueId(), second.getUniqueId() },
					java.util.Arrays.stream(resourceUsageSheet.getSelectedRows()).mapToLong(row -> {
					Object implementation = ((SpreadSheetModel)resourceUsageSheet.getModel()).getNodeForDisplayRow(row).getImpl();
					return implementation instanceof Assignment assignment
						? assignment.getTask().getUniqueId() : ((Task)implementation).getUniqueId();
					}).distinct().sorted().toArray());
		}, "Closing the View ribbon overflow must preserve Resource Usage zoom and selection");
		assertEquals(firstStart, first.getStart(), "Resource Usage zoom must not change first task start");
		assertEquals(firstEnd, first.getEnd(), "Resource Usage zoom must not change first task finish");
		assertEquals(secondStart, second.getStart(), "Resource Usage zoom must not change second task start");
		assertEquals(secondEnd, second.getEnd(), "Resource Usage zoom must not change second task finish");
		assertFalse(project.getUndoController().canUndo(), "Resource Usage view-only zoom must not add project undo history");
	}

	private void logSelectedZoomState(String label, SpreadSheet sheet, Component timeline,
			java.util.function.Supplier<com.microproject.ui.view.views.SelectedTasksTimescaleZoom.DateRange> visibleRange,
			java.util.function.IntSupplier scale, Task first, Task second) throws Exception {
		java.util.concurrent.atomic.AtomicReference<String> diagnostic = new java.util.concurrent.atomic.AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			long[] resolved = { Long.MAX_VALUE, Long.MIN_VALUE };
			List<String> selected = new ArrayList<>();
			for (Object node : sheet.getSelectedNodesImpl())
				appendSelectedZoomNode(node, selected, resolved);
			java.awt.Container parent = timeline.getParent();
			javax.swing.JScrollPane scrollPane = null;
			while (parent != null) {
				if (parent instanceof javax.swing.JScrollPane found) {
					scrollPane = found;
					break;
				}
				parent = parent.getParent();
			}
			String viewport = scrollPane == null ? "none" : "extent=" + scrollPane.getViewport().getExtentSize()
				+ ",position=" + scrollPane.getViewport().getViewPosition()
				+ ",view=" + scrollPane.getViewport().getViewSize()
				+ ",horizontal=" + scrollPane.getHorizontalScrollBar().getValue()
				+ "/" + scrollPane.getHorizontalScrollBar().getMaximum();
			String resolvedRange = resolved[0] == Long.MAX_VALUE ? "none" : resolved[0] + ".." + resolved[1];
			var visible = visibleRange.get();
			Object activeView = manager.getCurrentFrame() == null ? null : manager.getCurrentFrame().getActiveTopView();
			diagnostic.set("active=" + (activeView == null ? "none" : activeView.getClass().getSimpleName())
				+ ",selected=" + selected + ",resolved=" + resolvedRange
				+ ",expected=" + first.getUniqueId() + ":" + first.getStart() + ".." + first.getEnd()
				+ ";" + second.getUniqueId() + ":" + second.getStart() + ".." + second.getEnd()
				+ ",visible=" + visible + ",scale=" + scale.getAsInt() + ",viewport=" + viewport);
		});
		System.out.println("SELECTED_TASKS_ZOOM " + label + " " + diagnostic.get());
	}

	private static void appendSelectedZoomNode(Object node, List<String> selected, long[] resolved) {
		if (node instanceof Task task) {
			selected.add("Task(" + task.getUniqueId() + "," + task.getStart() + ".." + task.getEnd() + ")");
			includeSelectedZoomDates(task.getStart(), task.getEnd(), resolved);
		} else if (node instanceof Assignment assignment) {
			Task task = assignment.getTask();
			selected.add("Assignment(" + (task == null ? "?" : task.getUniqueId()) + ","
				+ assignment.getStart() + ".." + assignment.getEnd() + ")");
			if (!includeSelectedZoomDates(assignment.getStart(), assignment.getEnd(), resolved) && task != null)
				includeSelectedZoomDates(task.getStart(), task.getEnd(), resolved);
		} else if (node instanceof Resource resource && resource.getAssignments() != null) {
			selected.add("Resource");
			for (Object assignment : resource.getAssignments())
				if (assignment instanceof Assignment)
					appendSelectedZoomNode(assignment, selected, resolved);
		} else {
			selected.add(node == null ? "null" : node.getClass().getName());
		}
	}

	private static boolean includeSelectedZoomDates(long start, long end, long[] resolved) {
		if (start <= 0 || end < start)
			return false;
		resolved[0] = Math.min(resolved[0], start);
		resolved[1] = Math.max(resolved[1], end);
		return true;
	}

	private void assertUsageSelectedTaskZoom(Robot robot, UsageDetailView view, NormalTask task) throws Exception {
		int row = rowForUsageTask(view, task);
		assertTrue(row >= 0, "usage view must expose the task or its assignment row");
		long start = task.getStart();
		long end = task.getEnd();
		AbstractButton zoomSelected = findShowingButtonByCommand("RibbonZoomSelectedTasks");
		SwingUtilities.invokeAndWait(() -> {
			view.getSpreadSheet().clearSelection();
			manager.setZoomButtons();
		});
		assertFalse(zoomSelected.isEnabled(), "Selected Tasks zoom must be disabled without a Usage row selection");
		click(robot, cellOnScreen(view.getSpreadSheet(), row, 0));
		GuiAcceptanceSupport.await(() -> manager.getMenuManager()
				.getActionFromId(com.microproject.ui.menu.MenuActionConstants.ACTION_ZOOM_SELECTED_TASKS).isEnabled(),
			"Selected Tasks zoom must enable for a dated task row in a Usage view");
		// Selecting the row closes any responsive ribbon overflow that was opened
		// while checking the disabled state; reacquire its current physical route.
		click(robot, findShowingButtonByCommand("RibbonZoomSelectedTasks"));
		GuiAcceptanceSupport.await(() -> {
			com.microproject.ui.view.views.SelectedTasksTimescaleZoom.DateRange visible = view.getVisibleDateRange();
			return visible != null && visible.start() <= start && visible.end() >= end;
			}, "Selected Tasks zoom did not fit the task date span in the visible timescale");
		assertEquals(start, task.getStart(), "view-only zoom must preserve task start");
		assertEquals(end, task.getEnd(), "view-only zoom must preserve task finish");
	}

	private void assertGanttSelectedTaskZoom(Robot robot, GanttView view, NormalTask task) throws Exception {
		SpreadSheet sheet = view.getSpreadSheet();
		int row = rowForTask(sheet, task);
		assertTrue(row >= 0, "Gantt must expose the selected task row");
		long start = task.getStart();
		long end = task.getEnd();
		AbstractButton zoomSelected = findShowingButtonByCommand("RibbonZoomSelectedTasks");
		SwingUtilities.invokeAndWait(() -> {
			sheet.clearSelection();
			manager.setZoomButtons();
		});
		assertFalse(zoomSelected.isEnabled(), "Selected Tasks zoom must be disabled without a Gantt row selection");
		click(robot, cellOnScreen(sheet, row, nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> manager.getMenuManager()
				.getActionFromId(com.microproject.ui.menu.MenuActionConstants.ACTION_ZOOM_SELECTED_TASKS).isEnabled(),
			"Selected Tasks zoom must enable for a dated selection in Gantt or Tracking Gantt");
		// A row click closes the overflow popup; the earlier transient menu item
		// is no longer a showing physical target after that selection transition.
		click(robot, findShowingButtonByCommand("RibbonZoomSelectedTasks"));
		GuiAcceptanceSupport.await(() -> {
			var visible = view.getVisibleDateRange();
			return visible != null && visible.start() <= start && visible.end() >= end;
			}, "Selected Tasks zoom did not fit the task date span in Gantt/Tracking Gantt");
		assertEquals(start, task.getStart(), "view-only Gantt zoom must preserve task start");
		assertEquals(end, task.getEnd(), "view-only Gantt zoom must preserve task finish");
	}

	private static int rowForUsageTask(UsageDetailView view, NormalTask task) {
		if (!(view.getSpreadSheet().getModel() instanceof SpreadSheetModel model))
			return -1;
		for (int row = 0; row < model.getRowCount(); row++) {
			Node node = model.getNodeForDisplayRow(row);
			if (node == null || node.isVoid())
				continue;
			Object impl = node.getImpl();
			if (impl == task || impl instanceof Assignment assignment && assignment.getTask() == task)
				return row;
		}
		return -1;
	}

	private static int rowForUsageAssignment(UsageDetailView view, Assignment assignment) {
		if (!(view.getSpreadSheet().getModel() instanceof SpreadSheetModel model))
			return -1;
		for (int row = 0; row < model.getRowCount(); row++) {
			Node node = model.getNodeForDisplayRow(row);
			if (node != null && !node.isVoid() && node.getImpl() == assignment)
				return row;
		}
		return -1;
	}

	private static int rowForUsageDirectTask(UsageDetailView view, NormalTask task) {
		if (!(view.getSpreadSheet().getModel() instanceof SpreadSheetModel model))
			return -1;
		for (int row = 0; row < model.getRowCount(); row++) {
			Node node = model.getNodeForDisplayRow(row);
			if (node != null && !node.isVoid() && node.getImpl() == task)
				return row;
		}
		return -1;
	}

	@Test
	void robotBottomViewSelectionRemainsVisibleUntilExplicitNoSubWindow() throws Exception {
		checkBottomViewSelectionAndLegend(1600, 700, false);
	}

	/** Changing the upper view above an open chart keeps the divider, so the new table shows its rows. */
	@Test
	void robotUpperViewKeepsItsRowsWhenItIsChangedAboveTheResourceGraph() throws Exception {
		UpperViewFixture fixture = showGanttAboveResourceGraph();
		int divider = onEdtInt(() -> manager.getCurrentFrame().getMainView().getDividerLocation());
		showResourceSheet(fixture.robot());
		assertUpperRowsVisible("Resource Sheet", divider);
		showGantt(fixture.robot());
		assertUpperRowsVisible("Gantt", divider);
	}

	private record UpperViewFixture(Robot robot, Resource first, Resource second) { }

	private UpperViewFixture showGanttAboveResourceGraph() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI view coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		Project project = task.getOwningProject();
		NormalTask other = project.createScriptedTask();
		other.setName("Other task");
		Resource first = project.getResourcePool().createScriptedResource();
		first.setName("First worker");
		Resource second = project.getResourcePool().createScriptedResource();
		second.setName("Second worker");
		AssignmentService.getInstance().newAssignment(task, first, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(other, second, 0.5D, 0L, this);
		project.recalculate();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1024, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null, "the task table did not open");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, task), nameColumn(sheet));
		clickRibbon(robot, "ReportRibbonTask.title", "RibbonHistogram");
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getMainView().getBottomComponent() != null,
			"Histogram bottom view did not become visible");
		return new UpperViewFixture(robot, first, second);
	}

	private void clickRibbon(Robot robot, String tabKey, String command) throws Exception {
		AbstractButton tab = findShowingButtonByText(
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString(tabKey));
		if (!onEdtBoolean(tab::isSelected))
			clickAndAwaitSelected(robot, tab, "Robot click did not select the ribbon tab " + tabKey);
		AbstractButton button = com.microproject.ui.testsupport.RibbonGuiSupport.findVisibleOrExpand(robot, window, command);
		if (command.equals("RibbonGantt"))
			com.microproject.ui.testsupport.RibbonGuiSupport.clickSplitPrimary(robot, button);
		else
			click(robot, button);
		robot.waitForIdle();
		GuiAcceptanceSupport.awaitLaidOut(window, "the changed views did not lay out");
		robot.waitForIdle();
		robot.delay(300);
	}

	private void showResourceSheet(Robot robot) throws Exception {
		clickRibbon(robot, "ViewRibbonTask.title", "RibbonResources");
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveSpreadSheet() != null
			&& onEdtBoolean(() -> rowForResource(manager.getCurrentFrame().getActiveSpreadSheet(),
				manager.getCurrentFrame().getProject().getResourcePool().getResourceList().stream()
					.map(Resource.class::cast).findFirst().orElseThrow()) >= 0), "the Resource Sheet did not open");
	}

	private void showGantt(Robot robot) throws Exception {
		clickRibbon(robot, "ViewRibbonTask.title", "RibbonGantt");
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getMainView().getTopComponent()
			instanceof com.microproject.ui.view.views.GanttView, "the Gantt did not open");
	}
	/** Every lower pane, a chosen divider, save and restore of the layout and a second document, by ribbon clicks. */
	@Test
	void robotViewChangesKeepTheChosenDividerForEveryLowerPaneAndDocument() throws Exception {
		checkViewChangesAboveLowerPanes(1024, true);
	}

	@Test
	void robotViewChangesKeepTheChosenDividerInTheNarrowestWindow() throws Exception {
		checkViewChangesAboveLowerPanes(MainRibbonFrame.MINIMUM_SIZE.width, false);
	}

	/** A restored invalid divider at the top edge uses a visible fallback in the smallest window. */
	@Test
	void robotViewChangesRecoverAnInvalidDividerInTheSmallestWindow() throws Exception {
		UpperViewFixture fixture = showGanttAboveResourceGraph();
		int[] requested = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			window.setSize(MainRibbonFrame.MINIMUM_SIZE);
			manager.getCurrentFrame().getMainView().setDividerLocation(0);
			requested[0] = manager.getCurrentFrame().getMainView().getDividerLocation();
		});
		assertEquals(0, requested[0], "the fixture requested the top edge");
		GuiAcceptanceSupport.awaitLaidOut(window, "the smallest window did not lay out");
		showResourceSheet(fixture.robot());
		assertCompactPanesVisible("Resource Sheet after the invalid divider fallback");
		int fallback = onEdtInt(() -> manager.getCurrentFrame().getMainView().getDividerLocation());
		assertTrue(fallback > 0, "the invalid divider must use a positive fallback");
		showGantt(fixture.robot());
		assertCompactPanesVisible("Gantt after the invalid divider fallback");
		assertEquals(fallback, onEdtInt(() -> manager.getCurrentFrame().getMainView().getDividerLocation()));
	}
	private void checkViewChangesAboveLowerPanes(int width, boolean documentsAndWorkspace) throws Exception {
		UpperViewFixture fixture = showGanttAboveResourceGraph();
		Robot robot = fixture.robot();
		SwingUtilities.invokeAndWait(() -> window.setSize(width, 700));
		GuiAcceptanceSupport.awaitLaidOut(window, "the resized window did not lay out");
		DocumentFrame frame = manager.getCurrentFrame();
		Project project = frame.getProject();
		List<Object> model = modelFacts(frame);

		for (String pane : List.of("RibbonHistogram", "RibbonCharts")) {
			if (pane.equals("RibbonCharts"))
				clickRibbon(robot, "ReportRibbonTask.title", pane);
			GuiAcceptanceSupport.await(() -> frame.getActiveBottomView() != null, "the lower pane did not open: " + pane);
			int chosen = dragMainDivider(robot, frame, -60);
			showResourceSheet(robot);
			assertUpperRowsVisible(pane + " below the Resource Sheet", chosen);
			showGantt(robot);
			assertUpperRowsVisible(pane + " below the Gantt", chosen);
		}

		clickRibbon(robot, "ViewRibbonTask.title", "RibbonDetails");
		GuiAcceptanceSupport.await(() -> frame.getMainView().getBottomComponent() == null, "Details did not close the pane");
		showResourceSheet(robot);
		assertUpperRowsVisible("Resource Sheet without a lower pane");
		showGantt(robot);
		assertUpperRowsVisible("Gantt without a lower pane");
		clickRibbon(robot, "ViewRibbonTask.title", "RibbonDetails");
		GuiAcceptanceSupport.await(() -> frame.getMainView().getBottomComponent() != null, "Details did not reopen the pane");
		assertUpperRowsVisible("Gantt with the reopened pane");
		if (!documentsAndWorkspace) {
			assertEquals(model, modelFacts(frame), "view changes must not edit the document or its history");
			return;
		}

		int chosen = dragMainDivider(robot, frame, -50);
		var saved = new java.util.concurrent.atomic.AtomicReference<DocumentFrame.Workspace>();
		SwingUtilities.invokeAndWait(() -> saved.set((DocumentFrame.Workspace) frame.createWorkspace(0)));
		dragMainDivider(robot, frame, 80);
		SwingUtilities.invokeAndWait(() -> frame.restoreWorkspace(saved.get(), 0));
		robot.waitForIdle();
		GuiAcceptanceSupport.awaitLaidOut(window, "the restored layout did not lay out");
		assertUpperRowsVisible("restored layout", chosen);
		showResourceSheet(robot);
		assertUpperRowsVisible("Resource Sheet after restoring", chosen);
		showGantt(robot);
		assertUpperRowsVisible("Gantt after restoring", chosen);

		MainRibbonFrame first = window;
		SwingUtilities.invokeAndWait(() -> first.setAlwaysOnTop(false));
		NormalTask otherTask = createTask();
		SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(otherTask.getOwningProject()));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getProject() == otherTask.getOwningProject()
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null, "the second document did not open");
		window = (MainRibbonFrame) SwingUtilities.getWindowAncestor(manager.getCurrentFrame().getActiveSpreadSheet());
		activateWindow(robot, window);
		clickRibbon(robot, "ReportRibbonTask.title", "RibbonHistogram");
		int otherChosen = dragMainDivider(robot, manager.getCurrentFrame(), -30);
		showResourceSheet(robot);
		assertUpperRowsVisible("second document, Resource Sheet", otherChosen);
		showGantt(robot);
		assertUpperRowsVisible("second document, Gantt", otherChosen);

		// The platform cascades new windows, so the second one can lie over the first title bar. Put it there every
		// time: a click at the first window's corner alone would then reach the second window (#4258).
		MainRibbonFrame second = window;
		DocumentFrame secondFrame = manager.getCurrentFrame();
		SwingUtilities.invokeAndWait(() -> second.setLocation(first.getLocation()));
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> second.getLocationOnScreen().equals(first.getLocationOnScreen())
				&& KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() == second
				&& manager.getCurrentFrame() == secondFrame),
			"the second window did not cover the first title bar and remain active");
		Rectangle firstBounds = boundsOnScreen(first);
		Rectangle secondBounds = boundsOnScreen(second);
		Point oldClick = new Point(firstBounds.x + Math.min(40, firstBounds.width / 2), firstBounds.y + 12);
		assertTrue(secondBounds.contains(oldClick), "the old activation click must be covered by the second window");
		// Positive control: reproduce the old, blind Robot activation under the actual overlap.
		// Clicking the occluding window should leave its document active, not activate the hidden one.
		activateWindow(robot, first);
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> manager.getCurrentFrame() == secondFrame
				&& KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() == second),
			"the covered click did not leave the second document active");
		Point actualOldClick = java.awt.MouseInfo.getPointerInfo().getLocation();
		assertTrue(Math.abs(actualOldClick.x - oldClick.x) <= 1 && Math.abs(actualOldClick.y - oldClick.y) <= 1,
			"the old Robot activation click must reach the expected screen position");
		System.out.println("#4258 old covered click " + oldClick + ", pointer=" + actualOldClick
			+ ", first=" + firstBounds + ", second=" + secondBounds + ", active=second");
		GuiAcceptanceSupport.awaitMultiClickIntervalSince(robot, System.nanoTime());
		window = first;
		try {
			GuiAcceptanceSupport.activateAndAwaitRenderedWindow(first, first.getContentPane(), robot, false,
				"first document after using the second");
			GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> manager.getCurrentFrame() == frame
					&& KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() == first),
				"the first document did not become active again");
		} catch (AssertionError failure) {
			DocumentFrame current = manager.getCurrentFrame();
			java.awt.PointerInfo pointer = java.awt.MouseInfo.getPointerInfo();
			throw new AssertionError(failure.getMessage() + "; first bounds=" + first.getBounds()
				+ ", second bounds=" + second.getBounds() + ", active window="
				+ KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow()
				+ ", current document window=" + (current == null ? null : SwingUtilities.getWindowAncestor(current))
				+ ", pointer=" + (pointer == null ? null : pointer.getLocation()), failure);
		}
		System.out.println("#4258 semantic caption click pointer=" + java.awt.MouseInfo.getPointerInfo().getLocation()
			+ ", active=first, expected document confirmed");
		assertUpperRowsVisible("first document after using the second", chosen);
		showResourceSheet(robot);
		assertUpperRowsVisible("first document, Resource Sheet", chosen);
		showGantt(robot);
		assertUpperRowsVisible("first document, Gantt", chosen);
		assertEquals(model, modelFacts(frame), "view changes must not edit the document or its history");
	}

	private List<Object> modelFacts(DocumentFrame frame) throws Exception {
		var facts = new ArrayList<Object>();
		SwingUtilities.invokeAndWait(() -> {
			Project project = frame.getProject();
			for (var item : project.getTasks()) {
				Task task = (Task) item;
				facts.add(List.of(task.getName(), task.getStart(), task.getEnd(), task.getDuration(), task.isDirty()));
			}
			facts.add(project.isDirty());
			facts.add(frame.getUndoController().canUndo());
			facts.add(frame.getUndoController().canRedo());
		});
		return facts;
	}

	/** Drags the divider between the upper view and the lower pane and returns where it ended. */
	private int dragMainDivider(Robot robot, DocumentFrame frame, int dy) throws Exception {
		var split = frame.getMainView();
		var divider = new java.util.concurrent.atomic.AtomicReference<Component>();
		SwingUtilities.invokeAndWait(() -> divider.set(
			((javax.swing.plaf.basic.BasicSplitPaneUI) split.getUI()).getDivider()));
		int before = onEdtInt(split::getDividerLocation);
		Rectangle bounds = boundsOnScreen(divider.get());
		int x = bounds.x + bounds.width * 3 / 4;
		int y = bounds.y + bounds.height / 2;
		robot.mouseMove(x, y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		for (int step = 1; step <= 8; step++)
			robot.mouseMove(x, y + dy * step / 8);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> split.getDividerLocation() != before),
			"the physical divider drag did not move the divider from " + before);
		robot.delay(300);
		return onEdtInt(split::getDividerLocation);
	}

	/** At minimum window height, retain a full upper row and a visible lower chart. */
	private void assertCompactPanesVisible(String view) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var split = manager.getCurrentFrame().getMainView();
			SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
			assertTrue(sheet.getVisibleRect().height >= sheet.getRowHeight(), view + " has no complete upper row");
			assertTrue(split.getBottomComponent().getHeight() >= sheet.getRowHeight(), view + " hides the lower graph");
		});
	}
	private void assertUpperRowsVisible(String view) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
			assertTrue(sheet.getVisibleRect().height >= 3 * sheet.getRowHeight(),
				view + " shows no usable rows: " + sheet.getVisibleRect().height + " px");
		});
	}

	private void assertUpperRowsVisible(String view, int divider) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
			assertTrue(sheet.getVisibleRect().height >= 3 * sheet.getRowHeight(), view + " shows no usable rows: "
				+ sheet.getVisibleRect().height + " px, divider " + manager.getCurrentFrame().getMainView().getDividerLocation());
			assertEquals(divider, manager.getCurrentFrame().getMainView().getDividerLocation(), view + " moved the divider");
		});
	}

	@Test
	void classicMenuSetupKeepsSwingMutationsOnEdt() {
		var recorder = com.microproject.ui.testsupport.GuiRunRecorder.current();
		assertNotNull(recorder.directory(), "the local EDT recorder must be active for this test");
		int before = recorder.count("edt-violation");
		JRootPane rootPane = com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(JRootPane::new);
		Action action = new javax.swing.AbstractAction() {
			@Override public void actionPerformed(java.awt.event.ActionEvent event) { }
		};
		JMenu root = installClassicMenu(() -> rootPane, "Task", "TaskModeManual", () -> action, rootPane::revalidate);
		assertEquals("TaskModeManual", com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(
			() -> root.getItem(0).getActionCommand()));
		assertEquals(before, recorder.count("edt-violation"), "classic menu fixture setup must stay on the EDT");
	}

	private static JMenu installClassicMenu(Supplier<JRootPane> rootPaneSupplier, String title, String commandId,
			Supplier<Action> actionSupplier, Runnable validate) {
		return com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(() -> {
			JMenuBar bar = new JMenuBar();
			JMenu root = new JMenu(title);
			JMenuItem item = new JMenuItem(actionSupplier.get());
			item.setActionCommand(commandId);
			root.add(item);
			bar.add(root);
			rootPaneSupplier.get().setJMenuBar(bar);
			validate.run();
			return root;
		});
	}

	private static int onEdtInt(java.util.function.IntSupplier value) throws Exception {
		int[] result = new int[1];
		SwingUtilities.invokeAndWait(() -> result[0] = value.getAsInt());
		return result[0];
	}

	private static boolean onEdtBoolean(java.util.function.BooleanSupplier value) {
		boolean[] result = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> result[0] = value.getAsBoolean());
		} catch (InterruptedException | java.lang.reflect.InvocationTargetException e) {
			throw new AssertionError(e);
		}
		return result[0];
	}

	/** Returning to the Gantt shows the resources of its selected task in the open chart without another click. */
	@Test
	void robotResourceGraphFollowsTheSelectionOfTheReturnedUpperView() throws Exception {
		UpperViewFixture fixture = showGanttAboveResourceGraph();
		ChartView graph = manager.getCurrentFrame().getHistogramView();
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> isResourceSelected(graph, fixture.first())),
			"the graph did not show the resource of the selected task");
		awaitResourceGraphPeaks(graph, 1D, 0D);
		int divider = onEdtInt(() -> manager.getCurrentFrame().getMainView().getDividerLocation());
		showResourceSheet(fixture.robot());
		SwingUtilities.invokeAndWait(() -> manager.getCurrentFrame().getMainView().setDividerLocation(divider));
		fixture.robot().waitForIdle();
		SpreadSheet resources = manager.getCurrentFrame().getActiveSpreadSheet();
		clickUntilSelected(fixture.robot(), window, resources, rowForResource(resources, fixture.second()), 1);
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> isResourceSelected(graph, fixture.second())),
			"the graph did not follow the Resource Sheet selection");
		awaitResourceGraphPeaks(graph, 0.5D, 0.5D);
		showGantt(fixture.robot());
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> isResourceSelected(graph, fixture.first())
			&& !isResourceSelected(graph, fixture.second())), "the graph kept the resource of the other view");
		awaitResourceGraphPeaks(graph, 1D, 0D);

		// Keyboard movement in the restored upper table must keep the chart in sync too.
		SpreadSheet tasks = manager.getCurrentFrame().getActiveSpreadSheet();
		NormalTask firstTask = manager.getCurrentFrame().getProject().getTaskList().stream()
			.filter(NormalTask.class::isInstance).map(NormalTask.class::cast)
			.filter(task -> task.getAssignments().stream().anyMatch(assignment ->
				((Assignment) assignment).getResource() == fixture.first())).findFirst().orElseThrow();
		click(fixture.robot(), cellOnScreen(tasks, rowForTask(tasks, firstTask), nameColumn(tasks)));
		GuiAcceptanceSupport.await(() -> onEdtBoolean(tasks::isFocusOwner), "task table did not receive keyboard focus");
		fixture.robot().keyPress(KeyEvent.VK_DOWN);
		fixture.robot().keyRelease(KeyEvent.VK_DOWN);
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> isResourceSelected(graph, fixture.second())),
			"the graph did not follow keyboard selection of the second task");
		awaitResourceGraphPeaks(graph, 0.5D, 0D);
		fixture.robot().keyPress(KeyEvent.VK_UP);
		fixture.robot().keyRelease(KeyEvent.VK_UP);
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> isResourceSelected(graph, fixture.first())),
			"the graph did not follow keyboard selection back to the first task");
		awaitResourceGraphPeaks(graph, 1D, 0D);

		// An empty upper selection remains empty after switching away and back.
		SwingUtilities.invokeAndWait(tasks::clearSelection);
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> !isResourceSelected(graph, fixture.first())
			&& !isResourceSelected(graph, fixture.second())), "the graph retained a resource after clearing the task selection");
		showResourceSheet(fixture.robot());
		showGantt(fixture.robot());
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> !isResourceSelected(graph, fixture.first())
			&& !isResourceSelected(graph, fixture.second())), "the graph retained a resource after returning to an empty selection");

		// Choosing a resource explicitly in the graph survives a focus change to the ribbon.
		javax.swing.JTree tree = UiComponentWalker.flatten(graph).stream().filter(javax.swing.JTree.class::isInstance)
			.map(javax.swing.JTree.class::cast).findFirst().orElseThrow();
		int secondRow = onEdtInt(() -> {
			for (int row = 0; row < tree.getRowCount(); row++) {
				Object node = tree.getPathForRow(row).getLastPathComponent();
				if (node instanceof GraphicNode graphic && graphic.getNode().getImpl() == fixture.second()) return row;
			}
			return -1;
		});
		assertTrue(secondRow >= 0, "second resource is absent from the graph legend");
		click(fixture.robot(), awaitStableVisibleTreeRow(tree, secondRow));
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> isResourceSelected(graph, fixture.second())),
			"the explicit graph selection did not take effect");
		AbstractButton viewTab = findShowingButtonByText(
			ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
		click(fixture.robot(), viewTab);
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> isResourceSelected(graph, fixture.second())),
			"a focus change lost the explicit graph selection");
		// An active task filter survives a view round trip and the graph follows the visible task.
		NormalTask completed = manager.getCurrentFrame().getProject().getTaskList().stream()
			.filter(NormalTask.class::isInstance).map(NormalTask.class::cast)
			.filter(task -> "Other task".equals(task.getName())).findFirst().orElseThrow();
		SwingUtilities.invokeAndWait(() -> {
			completed.setPercentComplete(1D);
			manager.getCurrentFrame().getProject().recalculate();
			manager.getCurrentFrame().getGanttView().getViewConfiguration().getTransform()
				.setUserFilterId("Filter.IncompleteTasks");
		});
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> !taskIsVisible(tasks, completed)),
			"the incomplete-task filter did not hide the completed task");
		click(fixture.robot(), cellOnScreen(tasks, rowForTask(tasks, firstTask), nameColumn(tasks)));
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> isResourceSelected(graph, fixture.first())),
			"the graph did not follow the selected task under the filter");
		List<Object> beforeViews = modelFacts(manager.getCurrentFrame());
		showResourceSheet(fixture.robot());
		showGantt(fixture.robot());
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> !taskIsVisible(tasks, completed)
			&& isResourceSelected(graph, fixture.first())), "view changes lost the active filter or the graph selection");
		assertEquals(beforeViews, modelFacts(manager.getCurrentFrame()), "filtered view changes must not edit the model or history");
	}

	@Test
	void robotResourceGraphFitsCompactPaneAndKeepsManualDivider() throws Exception {
		checkBottomViewSelectionAndLegend(819, 576, true);
	}

	private void checkBottomViewSelectionAndLegend(int width, int height, boolean checkManualDivider) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI view coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setSize(width, height));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null,
			"bottom-view test window did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View ribbon tab");

		boolean wasDark = ThemeManager.isDark();
		Resource resource = task.getOwningProject().getResourcePool().createScriptedResource();
		resource.setName("Issue 1777 chart resource");
		AssignmentService.getInstance().newAssignment(task, resource, 2D, 0L, this); // twice what the resource can do
		task.getOwningProject().recalculate();
		ThemeManager.applyTheme(true);
		SwingUtilities.invokeAndWait(() -> manager.getCurrentFrame().activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_HISTOGRAM));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveBottomView() != null
			&& manager.getCurrentFrame().getMainView().getBottomComponent() != null,
			"Histogram bottom view did not become visible");
		assertTrue(manager.getCurrentFrame().getMainView().getBottomComponent().isShowing(),
			"Histogram bottom component must be physically visible");
		ChartView graph = manager.getCurrentFrame().getHistogramView();
		TimeChartPanel chart = UiComponentWalker.flatten(graph).stream().filter(TimeChartPanel.class::isInstance)
			.map(TimeChartPanel.class::cast).findFirst().orElseThrow();
		javax.swing.JTree resourceTree = UiComponentWalker.flatten(graph).stream()
			.filter(javax.swing.JTree.class::isInstance).map(javax.swing.JTree.class::cast).findFirst().orElseThrow();
		int resourceRow = -1;
		for (int row = 0; row < resourceTree.getRowCount(); row++) {
			Object value = resourceTree.getPathForRow(row).getLastPathComponent();
			if (value instanceof GraphicNode graphicNode && graphicNode.getNode().getImpl() == resource) {
				resourceRow = row;
				break;
			}
		}
		assertTrue(resourceRow >= 0, "assigned resource was missing from the Resource Graph legend");
		int selectedResourceRow = resourceRow;
		SwingUtilities.invokeAndWait(() -> resourceTree.setSelectionRow(selectedResourceRow));
		assertTrue(resourceTree.isRowSelected(resourceRow), "assigned resource could not be selected in the legend");
		java.awt.Paint darkSeriesPaint = chart.getChart().getXYPlot().getRenderer(0).getSeriesPaint(0);
		assertResourceGraphTheme(chart);
		ThemeManager.applyTheme(false);
		assertResourceGraphTheme(chart);
		assertTrue(resourceTree.isRowSelected(resourceRow), "theme switch changed resource selection");
		assertNotEquals(darkSeriesPaint, chart.getChart().getXYPlot().getRenderer(0).getSeriesPaint(0),
			"the default series color must follow the theme (#2987)");
		ThemeManager.applyTheme(true);
		assertResourceGraphTheme(chart);
		assertTrue(resourceTree.isRowSelected(resourceRow), "returning to dark theme changed resource selection");
		assertEquals(darkSeriesPaint, chart.getChart().getXYPlot().getRenderer(0).getSeriesPaint(0),
			"returning to dark theme changed the selected resource's series styling");
		awaitResourceGraphPixels(robot, chart, FlatUiSupport.dataSurfaceBackground());
		assertResourceGraphAllocatedInk(robot, chart);
		captureResourceGraph(robot, chart, (checkManualDivider ? "compact-" : "") + "issue-1777-resource-graph-dark-open.png");

		AbstractButton details = findShowingButtonByCommand("RibbonDetails");
		click(robot, details);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveBottomView() == null
			&& manager.getCurrentFrame().getMainView().getBottomComponent() == null,
			"Details did not close the bottom view after a Robot click");
		GuiAcceptanceSupport.await(() -> !details.isSelected(),
			"Details remained selected after closing the bottom view");

		click(robot, details);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveBottomView() != null
			&& manager.getCurrentFrame().getMainView().getBottomComponent() != null,
			"Details did not restore the last bottom view after a Robot click");
		GuiAcceptanceSupport.await(details::isSelected,
			"Details was not selected after restoring the bottom view");
		TimeChartPanel reopenedChart = UiComponentWalker.flatten(manager.getCurrentFrame().getHistogramView()).stream()
			.filter(TimeChartPanel.class::isInstance).map(TimeChartPanel.class::cast).findFirst().orElseThrow();
		assertResourceGraphTheme(reopenedChart);
		boolean selectedAfterSameThemeReopen = isResourceSelected(manager.getCurrentFrame().getHistogramView(), resource);
		captureResourceGraph(robot, reopenedChart, (checkManualDivider ? "compact-" : "") + "issue-1777-resource-graph-dark-reopened.png");

		click(robot, details);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveBottomView() == null
			&& manager.getCurrentFrame().getMainView().getBottomComponent() == null,
			"Details did not close the restored bottom view after a Robot click");
		ThemeManager.applyTheme(false);
		click(robot, findShowingButtonByCommand("RibbonDetails"));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveBottomView() != null,
			"Details did not restore the chart after theme changes while closed");
		TimeChartPanel switchedReopenedChart = UiComponentWalker.flatten(manager.getCurrentFrame().getHistogramView()).stream()
			.filter(TimeChartPanel.class::isInstance).map(TimeChartPanel.class::cast).findFirst().orElseThrow();
		assertResourceGraphTheme(switchedReopenedChart);
		awaitResourceGraphPixels(robot, switchedReopenedChart, FlatUiSupport.dataSurfaceBackground());
		Rectangle reopenedWindow = SwingUtilities.getWindowAncestor(switchedReopenedChart).getBounds();
		Path reopenedEvidence = Path.of("build", "issue-2990-evidence", "bottom-pane-light-reopened.png");
		Files.createDirectories(reopenedEvidence.getParent());
		ImageIO.write(robot.createScreenCapture(reopenedWindow), "png", reopenedEvidence.toFile());
		for (Component part : UiComponentWalker.flatten(manager.getCurrentFrame().getHistogramView()))
			if (part instanceof javax.swing.JTree || part instanceof javax.swing.JPanel && part.getBackground() instanceof javax.swing.plaf.UIResource)
				assertFalse(ColorLuminance.isDark(part.getBackground()),
					"the reopened pane kept the dark theme: " + part.getClass().getName() + " " + part.getBackground());
		awaitResourceGraphPixels(robot, switchedReopenedChart, FlatUiSupport.dataSurfaceBackground());
		assertEquals(selectedAfterSameThemeReopen, isResourceSelected(manager.getCurrentFrame().getHistogramView(), resource),
			"switching themes while the chart was closed changed resource selection across reopen");
		captureResourceGraph(robot, switchedReopenedChart, (checkManualDivider ? "compact-" : "") + "issue-1777-resource-graph-light-reopened.png");
		if (checkManualDivider)
			checkResourceGraphManualAndSavedDivider(robot, manager.getCurrentFrame());
		ThemeManager.applyTheme(wasDark);
	}

	/** Even an intentionally short resource legend remains scrollable; layout must not undo the user's divider. */
	private void checkResourceGraphManualAndSavedDivider(Robot robot, DocumentFrame frame) throws Exception {
		var split = frame.getMainView();
		var graph = frame.getHistogramView();
		var divider = new java.util.concurrent.atomic.AtomicReference<Component>();
		var originalLocation = new java.util.concurrent.atomic.AtomicInteger();
		var moveBy = new java.util.concurrent.atomic.AtomicInteger();
		SwingUtilities.invokeAndWait(() -> {
			originalLocation.set(split.getDividerLocation());
			assertTrue(graph.getHeight() <= split.getHeight() / 2 + split.getDividerSize(),
					"opening the graph must leave the main view at least half of the workspace");
			divider.set(((javax.swing.plaf.basic.BasicSplitPaneUI) split.getUI()).getDivider());
			moveBy.set(Math.min(graph.getHeight() / 2, split.getMaximumDividerLocation() - originalLocation.get()));
			assertTrue(moveBy.get() > 24, "fixture must permit shrinking the bottom pane");
		});
		Rectangle dividerBounds = boundsOnScreen(divider.get());
		int x = dividerBounds.x + dividerBounds.width * 3 / 4;
		int y = dividerBounds.y + dividerBounds.height / 2;
		robot.mouseMove(x, y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		for (int step = 1; step <= 8; step++)
			robot.mouseMove(x, y + moveBy.get() * step / 8);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> split.getDividerLocation() > originalLocation.get() + 24,
				"physical divider drag must shrink the resource graph");
		int chosen = split.getDividerLocation();
		var legendPane = graph.getLeftScrollPane();
		GuiAcceptanceSupport.await(() -> legendPane.getVerticalScrollBar().isShowing(),
				"a manually reduced legend must have a vertical scroll fallback");
		Rectangle scrollBounds = boundsOnScreen(legendPane.getVerticalScrollBar());
		robot.mouseMove(scrollBounds.x + scrollBounds.width / 2, scrollBounds.y + scrollBounds.height / 2);
		robot.mouseWheel(12);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> legendPane.getVerticalScrollBar().getValue() > 0,
				"the visible legend scrollbar must scroll");
		SwingUtilities.invokeAndWait(() -> {
			var last = UiComponentWalker.flatten(graph).stream().filter(javax.swing.JList.class::isInstance)
					.map(javax.swing.JList.class::cast)
					.filter(list -> java.util.stream.IntStream.range(0, list.getModel().getSize())
							.anyMatch(row -> list.getModel().getElementAt(row) == Item.OVERALLOCATED_FILTERED))
					.findFirst().orElseThrow();
			int index = java.util.stream.IntStream.range(0, last.getModel().getSize())
					.filter(row -> last.getModel().getElementAt(row) == Item.OVERALLOCATED_FILTERED).findFirst().orElseThrow();
			assertTrue(last.getVisibleRect().contains(last.getCellBounds(index, index)),
					"scrolling the short pane must reveal the complete final overallocation row");
		});
		ThemeManager.applyTheme(true);
		assertEquals(chosen, split.getDividerLocation(), "theme change must not overwrite the manually chosen divider");
		var saved = new java.util.concurrent.atomic.AtomicReference<DocumentFrame.Workspace>();
		SwingUtilities.invokeAndWait(() -> {
			saved.set((DocumentFrame.Workspace) frame.createWorkspace(0));
			split.setDividerLocation(originalLocation.get());
			frame.restoreWorkspace(saved.get(), 0);
		});
		assertEquals(chosen, frame.getMainView().getDividerLocation(), "workspace restoration must preserve the user's short pane");
	}

	/** Reads the rendered chart datasets, not just the tree selection, after each view switch. */
	private static void awaitResourceGraphPeaks(ChartView graph, double selected, double filtered) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdtBoolean(() -> {
			TimeChartPanel chart = UiComponentWalker.flatten(graph).stream().filter(TimeChartPanel.class::isInstance)
				.map(TimeChartPanel.class::cast).findFirst().orElse(null);
			if (chart == null) return false;
			var plot = chart.getChart().getXYPlot();
			double selectedPeak = Double.NaN, filteredPeak = Double.NaN;
			for (int d = 0; d < plot.getDatasetCount(); d++) {
				var dataset = plot.getDataset(d);
				if (dataset == null) continue;
				for (int series = 0; series < dataset.getSeriesCount(); series++) {
					Object key = dataset.getSeriesKey(series);
					if (!Item.ALLOCATED_RESOURCE.name().equals(key) && !Item.ALLOCATED_FILTERED.name().equals(key)) continue;
					if (dataset.getItemCount(series) == 0) continue;
					double peak = 0D;
					for (int item = 0; item < dataset.getItemCount(series); item++)
						peak = Math.max(peak, dataset.getYValue(series, item));
					if (Item.ALLOCATED_RESOURCE.name().equals(key)) selectedPeak = peak;
					else filteredPeak = peak;
				}
			}
			return Math.abs(selectedPeak - selected) < 0.00001D && Math.abs(filteredPeak - filtered) < 0.00001D;
		}), "Resource Graph datasets did not match the selected and filtered allocations: " + selected + ", " + filtered);
	}
	private static boolean taskIsVisible(SpreadSheet sheet, NormalTask task) {
		CommonSpreadSheetModel model = (CommonSpreadSheetModel) sheet.getModel();
		for (int row = 0; row < sheet.getRowCount(); row++)
			if (model.getNode(row) != null && model.getNode(row).getNode().getImpl() == task) return true;
		return false;
	}
	private static boolean isResourceSelected(ChartView graph, Resource resource) {
		javax.swing.JTree tree = UiComponentWalker.flatten(graph).stream().filter(javax.swing.JTree.class::isInstance)
			.map(javax.swing.JTree.class::cast).findFirst().orElse(null);
		if (tree == null)
			return false;
		for (int row : tree.getSelectionRows() == null ? new int[0] : tree.getSelectionRows()) {
			Object value = tree.getPathForRow(row).getLastPathComponent();
			if (value instanceof GraphicNode graphicNode && graphicNode.getNode().getImpl() == resource)
				return true;
		}
		return false;
	}

	private static void assertResourceGraphTheme(TimeChartPanel chart) {
		Color expectedBackground = FlatUiSupport.dataSurfaceBackground();
		Color expectedForeground = FlatUiSupport.labelForeground();
		Color expectedGrid = FlatUiSupport.spreadsheetGridColor();
		assertEquals(expectedBackground, chart.getChart().getBackgroundPaint(), "chart background did not follow theme");
		assertEquals(expectedBackground, chart.getChart().getXYPlot().getBackgroundPaint(), "plot background did not follow theme");
		assertEquals(expectedForeground, chart.getChart().getXYPlot().getDomainAxis().getTickLabelPaint(), "domain labels did not follow theme");
		assertEquals(expectedGrid, chart.getChart().getXYPlot().getDomainGridlinePaint(), "domain grid did not follow theme");
	}

	/** The theme background must be the most common color of the chart as shown on the screen. */
	private static void awaitResourceGraphPixels(Robot robot, TimeChartPanel chart, Color expected) throws Exception {
		var found = new java.util.concurrent.atomic.AtomicReference<>("nothing");
		try {
			GuiAcceptanceSupport.await(() -> {
				try {
					Rectangle visible = chart.getVisibleRect();
					Point location = chart.getLocationOnScreen();
					Rectangle screenBounds = new Rectangle(location.x + visible.x, location.y + visible.y,
						visible.width, visible.height);
					BufferedImage image = robot.createScreenCapture(screenBounds);
					// Single points can fall on a grid or series line when a small screen leaves little of the chart.
					java.util.Map<Integer, Integer> pixels = new java.util.HashMap<>();
					for (int y = 0; y < image.getHeight(); y++)
						for (int x = 0; x < image.getWidth(); x++)
							pixels.merge(image.getRGB(x, y), 1, Integer::sum);
					var mostCommon = java.util.Collections.max(pixels.entrySet(), java.util.Map.Entry.comparingByValue());
					found.set(String.format("#%06x on %d%% of %dx%d", mostCommon.getKey() & 0xffffff,
						100 * mostCommon.getValue() / (image.getWidth() * image.getHeight()), image.getWidth(), image.getHeight()));
					return mostCommon.getKey() == expected.getRGB();
				} catch (RuntimeException exception) {
					return false;
				}
			}, "Resource Graph screen pixels did not render the expected theme background " + expected);
		} catch (AssertionError wrong) {
			throw new AssertionError(wrong.getMessage() + "; most common color: " + found.get(), wrong);
		}
	}

	/** At least one actual allocated bar must remain painted within the visible data area. */
	private static void assertResourceGraphAllocatedInk(Robot robot, TimeChartPanel chart) throws Exception {
		GuiAcceptanceSupport.await(() -> {
			var probe = com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(() -> {
				var colors = new java.util.HashSet<Integer>();
				var plot = chart.getChart().getXYPlot();
				for (int d = 0; d < plot.getDatasetCount(); d++) {
					var dataset = plot.getDataset(d);
					var renderer = plot.getRenderer(d);
					if (dataset == null || renderer == null) continue;
					for (int series = 0; series < dataset.getSeriesCount(); series++) {
						Object key = dataset.getSeriesKey(series);
						if ((Item.ALLOCATED_FILTERED.name().equals(key) || Item.ALLOCATED_RESOURCE.name().equals(key))
								&& renderer.getItemPaint(series, 0) instanceof Color paint)
							colors.add(paint.getRGB());
					}
				}
				var area = chart.getScreenDataArea();
				Rectangle region = area == null ? new Rectangle() : area.getBounds().intersection(chart.getVisibleRect());
				Point origin = chart.getLocationOnScreen();
				region.translate(origin.x, origin.y);
				return new GraphInkProbe(region, colors);
			});
			if (probe.area().width < 5 || probe.area().height < 5 || probe.colors().isEmpty()) return false;
			BufferedImage pixels = robot.createScreenCapture(probe.area());
			int painted = 0;
			for (int y = 0; y < pixels.getHeight(); y++)
				for (int x = 0; x < pixels.getWidth(); x++)
					if (probe.colors().contains(pixels.getRGB(x, y)) && ++painted >= 4) return true;
			return false;
		}, "the actual Resource Graph plot must contain allocated bar ink");
	}

	private record GraphInkProbe(Rectangle area, java.util.Set<Integer> colors) { }

	/** The legend must name every series, the overallocation line included, without cutting off a row (#3068). */
	private static void assertResourceGraphLegendFullyVisible(TimeChartPanel chart) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ChartView graph = (ChartView) SwingUtilities.getAncestorOfClass(ChartView.class, chart);
			javax.swing.JList<?> legend = UiComponentWalker.flatten(graph == null ? SwingUtilities.getWindowAncestor(chart) : graph)
				.stream().filter(javax.swing.JList.class::isInstance).map(javax.swing.JList.class::cast)
				.filter(list -> java.util.stream.IntStream.range(0, list.getModel().getSize())
					.anyMatch(row -> list.getModel().getElementAt(row) == Item.OVERALLOCATED_FILTERED))
				.findFirst().orElseThrow(() -> new AssertionError("the legend has no entry for the overallocation line"));
			assertTrue(legend.isShowing(), "the legend is not showing");
			Rectangle rows = legend.getCellBounds(0, legend.getModel().getSize() - 1);
			assertTrue(legend.getVisibleRect().contains(rows),
				"the legend cuts off a row: rows=" + rows + " visible=" + legend.getVisibleRect());
		});
	}

	private static void captureResourceGraph(Robot robot, TimeChartPanel chart, String name) throws Exception {
		assertResourceGraphLegendFullyVisible(chart);
		// The legend beside the graph uses the same colors, so take the whole application window.
		Rectangle screenBounds = SwingUtilities.getWindowAncestor(chart).getBounds();
		BufferedImage image = robot.createScreenCapture(screenBounds);
		Path output = Path.of("build", "issue-1777-evidence", name);
		Files.createDirectories(output.getParent());
		ImageIO.write(image, "png", output.toFile());
	}

	@Test
	void robotDetailsOpensResourceUsageForAResourceView() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI view coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null,
			"resource bottom-view test window did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View ribbon tab");

		SwingUtilities.invokeAndWait(() -> manager.getCurrentFrame()
			.activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCES));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() != null
			&& manager.getCurrentFrame().getActiveTopView().showsResources(),
			"Resource Sheet did not become the top view");

		AbstractButton details = findShowingButtonByCommand("RibbonDetails");
		click(robot, details);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveBottomView()
				== manager.getCurrentFrame().getResourceUsageView(),
			"Details did not open Resource Usage for a resource view");
		assertTrue(manager.getCurrentFrame().getMainView().getBottomComponent().isShowing(),
			"Resource Usage bottom component must be physically visible");
		GuiAcceptanceSupport.await(details::isSelected, "Details was not selected after opening Resource Usage");
	}

	@Test
	void robotTaskFormReadsCurrentSelectionWithoutReplacingOtherDetailsPanes() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask first = createTask();
		Project project = first.getOwningProject();
		first.setName("First task form row");
		NormalTask second = project.createScriptedTask();
		second.setName("Second task form row");
		Resource resource = project.getResourcePool().createScriptedResource();
		resource.setName("Task Form resource before rename");
		AssignmentService.getInstance().newAssignment(second, resource, 1.0d, 0L, this);
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1580, 820));
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View tab");

		DocumentFrame frame = manager.getCurrentFrame();
		SpreadSheet sheet = frame.getTopSpreadSheet();
		int firstRow = sheet.taskNodeToViewRow(project.getTaskModel().search(first));
		int secondRow = sheet.taskNodeToViewRow(project.getTaskModel().search(second));
		assertTrue(firstRow >= 0 && secondRow >= 0);
		clickUntilSelected(robot, window, sheet, firstRow, 1);
		click(robot, RibbonGuiSupport.openAndFindLowerView(robot, window, "RibbonTaskForm"));
		assertEquals("First task form row", visibleTaskFormName(frame));
		var undo = project.getUndoController();
		for (String key : java.util.List.of("cancel", "ok")) {
			click(robot, findInTaskForm(frame, "Field.name"));
			robot.keyPress(KeyEvent.VK_CONTROL);
			robot.keyPress(KeyEvent.VK_A);
			robot.keyRelease(KeyEvent.VK_A);
			robot.keyRelease(KeyEvent.VK_CONTROL);
			robot.keyPress(KeyEvent.VK_X);
			robot.keyRelease(KeyEvent.VK_X);
			robot.keyPress(KeyEvent.VK_TAB);
			robot.keyRelease(KeyEvent.VK_TAB);
			robot.waitForIdle();
			assertEquals("First task form row", first.getName());
			assertEquals("x", visibleTaskFormName(frame));
			assertFalse(findInTaskForm(frame, "TaskForm.button.next").isEnabled());
			click(robot, findInTaskForm(frame, "TaskForm.button." + key));
			if ("cancel".equals(key)) {
				assertEquals("First task form row", first.getName());
				assertEquals(first.getName(), visibleTaskFormName(frame));
			} else {
				assertEquals("x", first.getName());
				SwingUtilities.invokeAndWait(() -> undo.undo());
				assertEquals("First task form row", first.getName());
				SwingUtilities.invokeAndWait(() -> undo.redo());
				assertEquals("x", first.getName());
				SwingUtilities.invokeAndWait(() -> undo.undo());
				assertEquals("First task form row", first.getName());
			}
		}
		clickUntilSelected(robot, window, sheet, secondRow, 1);
		assertEquals("Second task form row", visibleTaskFormName(frame));
		click(robot, findShowingButtonByCommand("RibbonDetails"));
		GuiAcceptanceSupport.await(() -> frame.getActiveBottomView() == null, "Details did not close Task Form");
		click(robot, findShowingButtonByCommand("RibbonDetails"));
		assertEquals("Second task form row", visibleTaskFormName(frame));

		assertEquals("Task Form resource before rename", visibleTaskFormResourceName(frame));
		SwingUtilities.invokeAndWait(() -> assertTrue(com.microproject.configuration.Configuration
			.getFieldFromId("Field.name").setValue(resource, this, "Task Form resource after rename")));
		assertEquals("Second task form row", visibleTaskFormName(frame));
		assertEquals("Task Form resource after rename", visibleTaskFormResourceName(frame),
			"the form must refresh after a model edit that does not reselect the task");
		ResourcePool originalPool = project.getResourcePool();
		DataFactoryUndoController poolUndo = new DataFactoryUndoController();
		Project poolOwner = Project.createProject(ResourcePool.createRourcePool("task-form-shared-pool", poolUndo), poolUndo);
		poolOwner.initialize(false, false);
		poolOwner.setFileName(Path.of(System.getProperty("java.io.tmpdir"), "task-form-shared-pool.mpo").toString());
		SwingUtilities.invokeAndWait(() -> com.microproject.model.resource.SharedResourcePoolService.getInstance()
			.share(project, poolOwner, com.microproject.model.resource.SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE));
		assertSame(poolOwner.getResourcePool(), project.getResourcePool());
		// Sharing can rebuild the upper table. Reselect the task before testing a change in the new pool.
		int sharedRow = sheet.taskNodeToViewRow(project.getTaskModel().search(second));
		assertTrue(sharedRow >= 0);
		clickUntilSelected(robot, window, sheet, sharedRow, 1);
		assertEquals("Second task form row", visibleTaskFormName(frame));
		Resource sharedResource = second.getAssignments().stream().map(Assignment.class::cast).map(Assignment::getResource)
			.filter(candidate -> candidate == resource).findFirst().orElseThrow();
		SwingUtilities.invokeAndWait(() -> assertTrue(com.microproject.configuration.Configuration
			.getFieldFromId("Field.name").setValue(sharedResource, this, "Task Form shared resource after rename")));
		assertEquals("Task Form shared resource after rename", visibleTaskFormResourceName(frame),
			"the form must follow a rename from the new shared pool without reselecting the task");
		var listenerField = DocumentFrame.class.getDeclaredField("taskFormResourceListener");
		listenerField.setAccessible(true);
		Object listener = listenerField.get(frame);
		assertFalse(poolHasListener(originalPool, listener), "Task Form must disconnect from the old resource pool");
		assertTrue(poolHasListener(project.getResourcePool(), listener), "Task Form must connect to the new resource pool");

		SwingUtilities.invokeAndWait(sheet::clearSelection);
		assertEquals("", visibleTaskFormName(frame), "no visible selection must clear the form");

		SwingUtilities.invokeAndWait(() -> frame.activateView(com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCES));
		assertNull(frame.getActiveBottomView(), "Resource Sheet must not contain a stale task pane");
		click(robot, findShowingButtonByCommand("RibbonDetails"));
		GuiAcceptanceSupport.await(() -> frame.getActiveBottomView() == frame.getResourceUsageView(),
			"Details did not keep its native resource-usage fallback");
		assertEquals("First task form row", first.getName());
		assertEquals("Second task form row", second.getName());
	}

	private static boolean poolHasListener(ResourcePool pool, Object listener) throws Exception {
		var listenersField = com.microproject.document.ObjectEventManager.class.getDeclaredField("listeners");
		listenersField.setAccessible(true);
		var listeners = (com.microproject.util.ListenerRegistry<?>) listenersField.get(pool.getObjectEventManager());
		return listeners.snapshot().stream().anyMatch(candidate -> candidate == listener);
	}

	private static String visibleTaskFormResourceName(DocumentFrame frame) throws Exception {
		AtomicReference<String> name = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> name.set((String) UiComponentWalker.flatten(frame.getMainView().getBottomComponent())
			.stream().filter(JTable.class::isInstance).map(JTable.class::cast)
			.filter(table -> "TaskForm.assignments".equals(table.getName()))
			.findFirst().orElseThrow().getValueAt(0, 0)));
		return name.get();
	}

	private static Component findInTaskForm(DocumentFrame frame, String componentName) throws Exception {
		AtomicReference<Component> found = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> found.set(UiComponentWalker.flatten(frame.getMainView().getBottomComponent())
			.stream().filter(component -> componentName.equals(component.getName())).findFirst().orElseThrow()));
		return found.get();
	}

	private static String visibleTaskFormName(DocumentFrame frame) throws Exception {
		GuiAcceptanceSupport.await(() -> frame.getMainView().getBottomComponent()
			instanceof com.microproject.ui.view.views.TaskFormView form && form.isShowing(), "Task Form is not visible");
		AtomicReference<String> name = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> name.set(UiComponentWalker.flatten(frame.getMainView().getBottomComponent())
			.stream().filter(JTextField.class::isInstance).map(JTextField.class::cast)
			.filter(field -> "Field.name".equals(field.getName())).findFirst().orElseThrow().getText()));
		return name.get();
	}

	@Test
	void robotTaskDetailsFormEditsPercentCompleteAsOneUndoStep() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask first = createTask();
		Project project = first.getOwningProject();
		first.setName("Details form row");
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1580, 820));
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View tab");

		DocumentFrame frame = manager.getCurrentFrame();
		SpreadSheet sheet = frame.getTopSpreadSheet();
		int firstRow = sheet.taskNodeToViewRow(project.getTaskModel().search(first));
		assertTrue(firstRow >= 0);
		clickUntilSelected(robot, window, sheet, firstRow, 1);
		click(robot, RibbonGuiSupport.openAndFindLowerView(robot, window, "RibbonTaskDetailsForm"));
		GuiAcceptanceSupport.await(() -> frame.getMainView().getBottomComponent()
			instanceof com.microproject.ui.view.views.TaskFormView form && form.isShowing()
			&& "TaskDetailsForm".equals(form.getViewName()), "Task Details Form is not visible");
		findInTaskForm(frame, "Field.deadline");
		findInTaskForm(frame, "Field.constraintType");
		var undo = project.getUndoController();
		click(robot, findInTaskForm(frame, "Field.percentComplete"));
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_5);
		robot.keyRelease(KeyEvent.VK_5);
		robot.keyPress(KeyEvent.VK_0);
		robot.keyRelease(KeyEvent.VK_0);
		robot.waitForIdle();
		assertEquals(0.0d, first.getPercentComplete(), 1e-9, "typing alone must not commit");
		click(robot, findInTaskForm(frame, "TaskForm.button.ok"));
		assertEquals(0.5d, first.getPercentComplete(), 0.01d);
		SwingUtilities.invokeAndWait(() -> undo.undo());
		assertEquals(0.0d, first.getPercentComplete(), 1e-9);
		SwingUtilities.invokeAndWait(() -> undo.redo());
		assertEquals(0.5d, first.getPercentComplete(), 0.01d);
		SwingUtilities.invokeAndWait(() -> undo.undo());
		assertEquals(0.0d, first.getPercentComplete(), 1e-9);
	}

	@Test
	void robotCalendarOptionsRibbonRouteOpensUsableDialog() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null,
			"calendar options project window did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton projectTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ProjectRibbonTask.title"));
		clickAndAwaitSelected(robot, projectTab, "Robot click did not select the Project ribbon tab");
		AbstractButton calendarOptions = findShowingButtonByCommand("RibbonCalendarOptions");
		GuiAcceptanceSupport.await(calendarOptions::isEnabled, "Calendar Options remained disabled");
		click(robot, calendarOptions);
		GuiAcceptanceSupport.await(() -> findCalendarOptionsDialog() != null,
			"Calendar Options did not show CalendarDialogBox");
		CalendarDialogBox dialog = findCalendarOptionsDialog();
		DialogLayoutAssertions.assertTextControlsAtPreferredHeight(dialog, "Calendar Options dialog");
		DialogScreenshotArtifacts.capture(dialog, "issue-590-calendar-options");
		assertTrue(dialog.getWidth() > 240 && dialog.getHeight() > 180,
			"Calendar Options opened without a usable dialog body: " + dialog.getSize());
		assertTrue(UiComponentWalker.flatten(dialog).stream().anyMatch(Component::isShowing),
			"Calendar Options dialog body has no showing components");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(),
			"Escape did not close the Calendar Options dialog");
	}

	@Test
	void robotChangeWorkingTimeProjectRibbonRouteOpensAndCancels() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null,
			"working-time project window did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton projectTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ProjectRibbonTask.title"));
		clickAndAwaitSelected(robot, projectTab, "Robot click did not select the Project ribbon tab");
		GuiAcceptanceSupport.await(projectTab::isSelected, "Project ribbon tab did not become selected");
		AbstractButton changeWorkingTime = findShowingButtonByCommand("RibbonChangeWorkingTime");
		assertTrue(changeWorkingTime.isEnabled(), "Change Working Time requires the active project calendar to be editable");
		click(robot, changeWorkingTime);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
			.anyMatch(candidate -> candidate instanceof ChangeWorkingTimeDialogBox && candidate.isShowing()),
			"Project ribbon Change Working Time did not open its dialog");
		ChangeWorkingTimeDialogBox dialog = java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof ChangeWorkingTimeDialogBox && candidate.isShowing())
			.map(ChangeWorkingTimeDialogBox.class::cast).findFirst().orElseThrow();
		com.microproject.model.calendar.WorkingCalendar calendar = (com.microproject.model.calendar.WorkingCalendar)
			manager.getCurrentFrame().getProject().getWorkCalendar();
		int exceptionCount = calendar.getExceptionDays().length;
		int workWeekCount = calendar.getWorkWeekPeriods().size();
		DialogLayoutAssertions.assertTextControlsAtPreferredHeight(dialog, "Change Working Time ribbon route");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Escape did not cancel Change Working Time");
		assertEquals(exceptionCount, calendar.getExceptionDays().length,
			"closing without parent OK must not commit calendar exceptions");
		assertEquals(workWeekCount, calendar.getWorkWeekPeriods().size(),
			"closing without parent OK must not commit work weeks");
	}

	@Test
	void robotIssue592StatusDateAndUpdateProjectDialogsFitVisualMatrix() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot visual coverage.");
		beginCommandDiagnosticCapture();
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		Project project = task.getOwningProject();
		project.setStatusDate(task.getEnd() + 86_400_000L);
		long originalStatusDate = project.getStatusDate();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null,
			"Issue #592 project window did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton projectTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ProjectRibbonTask.title"));
		clickAndAwaitSelected(robot, projectTab, "Project ribbon tab did not become selected");

		AbstractButton statusDate = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonStatusDate");
		String renderedStatusDate = statusDate.getText().replaceAll("(?i)<br\\s*/?>", " ").replaceAll("<[^>]*>", "");
		String localizedDate = com.microproject.options.EditOption.getInstance().getDateFormat()
			.format(new java.util.Date(originalStatusDate));
		assertTrue(renderedStatusDate.startsWith(localizedDate + " ") && renderedStatusDate.endsWith(":"),
			"Status Date ribbon value/caption must remain readable at this locale and scale: " + renderedStatusDate);
		click(robot, statusDate);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
			.anyMatch(candidate -> candidate instanceof StatusDateDialog && candidate.isShowing()),
			"Status Date dialog did not open for visual inspection");
		StatusDateDialog statusDialog = java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof StatusDateDialog && candidate.isShowing())
			.map(StatusDateDialog.class::cast).findFirst().orElseThrow();
		DialogLayoutAssertions.assertFixedSizeForm(statusDialog, statusDialog, "Issue #592 Status Date dialog (#724)");
		DialogScreenshotArtifacts.capture(statusDialog, "issue-724-status-date");
		click(robot, findShowingButtonByText(statusDialog, Messages.getString("ButtonText.Cancel")));
		GuiAcceptanceSupport.await(() -> !statusDialog.isShowing(), "Status Date visual dialog did not cancel");
		assertEquals(originalStatusDate, project.getStatusDate(), "visual inspection must not change Status Date");

		AbstractButton updateProject = RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonUpdateProject");
		boolean couldUndo = project.getUndoController().canUndo();
		click(robot, updateProject);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
			.anyMatch(candidate -> candidate instanceof UpdateProjectDialogBox && candidate.isShowing()),
			"Update Project dialog did not open for visual inspection");
		UpdateProjectDialogBox updateDialog = java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof UpdateProjectDialogBox && candidate.isShowing())
			.map(UpdateProjectDialogBox.class::cast).findFirst().orElseThrow();
		DialogLayoutAssertions.assertFixedSizeForm(updateDialog, updateDialog,
			"Issue #592 Update Project dialog (#724)");
		DialogScreenshotArtifacts.capture(updateDialog, "issue-724-update-project");
		click(robot, findShowingButtonByText(updateDialog, Messages.getString("ButtonText.Cancel")));
		GuiAcceptanceSupport.await(() -> !updateDialog.isShowing(), "Update Project visual dialog did not cancel");
		GuiAcceptanceSupport.await(() -> diagnosticContains(
			"UI_COMMAND_RESULT id=RibbonUpdateProject reason=dialog-cancelled"),
			"Update Project cancellation must publish an intentional no-change result");
		assertFalse(diagnosticContains("UI_COMMAND_FAILURE id=RibbonUpdateProject "));
		RibbonCommandResult result = manager.getCurrentFrame().getLastTaskCommandResult();
		assertNotNull(result);
		assertEquals("dialog-cancelled", result.reason());
		assertEquals(RibbonCommandResult.Status.NO_CHANGE, result.status());
		assertEquals(couldUndo, project.getUndoController().canUndo());
		assertEquals(originalStatusDate, project.getStatusDate(), "visual inspection must not alter Status Date");
	}

	@Test
	void robotChangeWorkingTimeCommandResolvesSelectedResourceCalendar() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		Project project = task.getOwningProject();
		Resource resource = project.getResourcePool().createScriptedResource();
		resource.setName("Selected resource calendar");
		WorkingCalendar resourceCalendar = WorkingCalendar.getInstanceBasedOn(project.getWorkCalendar());
		resourceCalendar.setName("Selected resource calendar work time");
		resource.setWorkCalendar(resourceCalendar);
		showProject(project);
		SwingUtilities.invokeAndWait(() -> {
			window.setSize(1600, 700);
			manager.getCurrentFrame().activateResourceView();
		});
		DocumentFrame documentFrame = manager.getCurrentFrame();
		ResourceView resourceView = documentFrame.getResourceView();
		GuiAcceptanceSupport.await(() -> documentFrame.getActiveTopView() == resourceView,
			"Resource Sheet did not become active");
		SpreadSheet resourceSheet = resourceView.getSpreadSheet();
		int resourceRow = rowForResource(resourceSheet, resource);
		assertTrue(resourceRow >= 0, "the test resource must be present in Resource Sheet's visible rows");
		// Seed the typed row selection through its canonical Swing selection model;
		// the subsequent command itself is exercised with physical Robot input.
		SwingUtilities.invokeAndWait(() -> resourceSheet.setRowSelectionInterval(resourceRow, resourceRow));
		Object selected = documentFrame.getSelectedImpl();
		assertTrue(selected instanceof Resource && "Selected resource calendar".equals(((Resource) selected).getName()),
			"resource selection must resolve to the selected resource, got " + selected);

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		// ResourceView presents a one-time product notice for ordinary projects.
		// Dismiss that expected modal before testing the Project ribbon route.
		if (java.util.Arrays.stream(Window.getWindows()).anyMatch(candidate -> candidate instanceof Dialog && candidate.isShowing())) {
			press(robot, KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
				.noneMatch(candidate -> candidate instanceof Dialog && candidate.isShowing()),
				"the expected Resource Sheet notice did not close");
		}
		AbstractButton projectTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ProjectRibbonTask.title"));
		for (int attempt = 0; attempt < 3 && !projectTab.isSelected(); attempt++) {
			if (attempt > 0) activateWindow(robot, window);
			clickAndAwaitSelected(robot, projectTab, "Robot click did not select the Project ribbon tab");
		}
		GuiAcceptanceSupport.await(projectTab::isSelected, "Project ribbon tab was not selected after bounded physical clicks");
		AbstractButton changeWorkingTime = findShowingButtonByCommand("RibbonChangeWorkingTime");
		assertTrue(changeWorkingTime.isEnabled(), "Change Working Time must be enabled for a selected writable resource");
		click(robot, changeWorkingTime);
		GuiAcceptanceSupport.await(() -> findWorkingTimeDialog() != null, "Change Working Time did not open");
		ChangeWorkingTimeDialogBox dialog = findWorkingTimeDialog();
		assertTrue(UiComponentWalker.flatten(dialog).stream().filter(JComboBox.class::isInstance)
			.map(JComboBox.class::cast).anyMatch(combo -> combo.getSelectedItem() == resourceCalendar),
			"DocumentFrame must open Change Working Time on the selected resource's calendar");
		JTabbedPane tabs = findTabbedPane(dialog);
		assertNotNull(tabs, "Change Working Time must expose calendar tabs");
		Rectangle exceptionsTab = tabs.getBoundsAt(2);
		Rectangle tabsBounds = boundsOnScreen(tabs);
		click(robot, new Rectangle(tabsBounds.x + exceptionsTab.x + exceptionsTab.width / 2,
			tabsBounds.y + exceptionsTab.y + exceptionsTab.height / 2, 1, 1));
		GuiAcceptanceSupport.await(() -> tabs.getSelectedIndex() == 2, "Exceptions tab did not become active");
		AbstractButton add = UiComponentWalker.flatten(dialog).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(button -> "calendarExceptionAddButton".equals(button.getName()))
			.findFirst().orElseThrow(() -> new AssertionError("resource exception Add button is absent"));
		assertTrue(add.isEnabled(), "resource-specific calendar exceptions must be editable");
		physicallyScrollIntoView(robot, add, "Resource calendar Exception Add button");
		click(robot, add);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
			.anyMatch(candidate -> candidate instanceof Dialog && candidate.isShowing() && candidate != dialog),
			"resource calendar Add editor did not open");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
			.noneMatch(candidate -> candidate instanceof Dialog && candidate.isShowing() && candidate != dialog),
			"Escape did not close resource calendar Add editor");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Escape did not cancel Change Working Time");
		assertTrue(resourceCalendar.getRecurringExceptions().isEmpty(), "Cancel must leave resource calendar unchanged");
	}

	private static ChangeWorkingTimeDialogBox findWorkingTimeDialog() {
		return java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof ChangeWorkingTimeDialogBox && candidate.isShowing())
			.map(ChangeWorkingTimeDialogBox.class::cast).findFirst().orElse(null);
	}

	@Test
	void robotCalendarCommandSwitchesTheTopViewToCalendar() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI view coverage.");
		previousFormatLocale = Locale.getDefault(Locale.Category.FORMAT);
		Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ja-JP-u-ca-japanese"));
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null,
			"calendar test window did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View ribbon tab");
		GuiAcceptanceSupport.await(viewTab::isSelected, "Robot click did not select the View ribbon tab");
		AbstractButton calendarButton = findShowingButtonByCommand("RibbonCalendarView");
		click(robot, calendarButton);
		// The Calendar command switches the top view; it no longer opens the settings dialog.
		GuiAcceptanceSupport.await(() -> com.microproject.ui.menu.MenuActionConstants.ACTION_CALENDAR_VIEW
			.equals(manager.getCurrentFrame().getTopViewId()), "Calendar command did not switch the top view to Calendar");
		GuiAcceptanceSupport.await(calendarButton::isSelected, "Calendar command button must stay pressed for the active view");
		AbstractButton reopenedCalendarButton = findShowingButtonByCommand("RibbonCalendarView");
		assertTrue(reopenedCalendarButton.isSelected(), "Calendar command must stay pressed after reopening its group");
		click(robot, reopenedCalendarButton);
		SwingUtilities.invokeAndWait(() -> { });
		assertTrue(reopenedCalendarButton.isSelected(), "clicking the active Calendar view again must not unpress it");
		assertEquals(com.microproject.ui.menu.MenuActionConstants.ACTION_CALENDAR_VIEW, manager.getCurrentFrame().getTopViewId(),
			"clicking the active Calendar view again must keep the Calendar view");
		assertTrue(manager.getCurrentFrame().getCalendarViewDialog() == null
			|| !manager.getCurrentFrame().getCalendarViewDialog().isShowing(),
			"the Calendar view command must not open the calendar settings dialog");
		CalendarViewDialogBox dialog = manager.getCurrentFrame().getEmbeddedCalendarDialog();
		assertNotNull(dialog, "Calendar view must expose its embedded calendar");
		Component calendarView = manager.getCurrentFrame().getCalendarView();
		assertTrue(calendarView.isShowing(), "embedded calendar view must be visible");
		JScrollPane scrollPane = UiComponentWalker.flatten(calendarView).stream()
			.filter(JScrollPane.class::isInstance).map(JScrollPane.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("calendar canvas scroll pane is missing"));
		JComponent canvas = (JComponent) scrollPane.getViewport().getView();
		assertTrue(canvas.getWidth() > 0 && canvas.getHeight() > 0,
			"calendar canvas must have positive display bounds");
		int[] cardCount = new int[1];
		String[] displayedMonth = new String[1];
		SwingUtilities.invokeAndWait(() -> {
			cardCount[0] = dialog.getVisibleTaskCardCount();
			displayedMonth[0] = dialog.getDisplayedMonth();
		});
		assertTrue(cardCount[0] > 0, "task fixture must render at least one calendar card");
		assertTrue(displayedMonth[0].contains("令和"),
			"the visible calendar month header must include the FORMAT-locale Japanese calendar date");
		AbstractButton[] navigation = UiComponentWalker.flatten(calendarView).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(AbstractButton::isShowing).toArray(AbstractButton[]::new);
		assertTrue(navigation.length >= 3, "calendar must show previous, today, and next controls");
		click(robot, navigation[0]);
		GuiAcceptanceSupport.await(() -> calendarView.isShowing() && !displayedMonth[0].equals(readDisplayedMonth(dialog)),
			"previous-month navigation must keep the calendar dialog visible and change its month");
	}

	@Test
	void robotNetworkAndWbsRibbonRoutesRenderTheirDedicatedViews() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI view coverage.");
		MicroProjectThemeTokens originalTheme = MicroProjectTheme.tokens();
		boolean wasDark = !originalTheme.appBackground().equals(MicroProjectThemeTokens.light().appBackground());
		LookAndFeel originalLookAndFeel = UIManager.getLookAndFeel();
		try {
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		FlatLafSupport.ensureInitialized();
		FlatDarkLaf.setup();
		MicroProjectTheme.installDark();
		Project themeProject = loadNetworkThemeSample();
		showProject(themeProject);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null,
			"network/WBS test window did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View ribbon tab");
		GuiAcceptanceSupport.await(viewTab::isSelected, "View ribbon tab was not selected");

		AbstractButton network = findShowingButtonByCommand("RibbonNetwork");
		click(robot, network);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof PertView,
			"RibbonNetwork did not activate the real network view");
		assertNetworkThemeFixture(manager.getCurrentFrame().getActiveTopView());
		captureDarkView(manager.getCurrentFrame().getActiveTopView(), "network");
		assertDarkReadableView(manager.getCurrentFrame().getActiveTopView(), "network");
		exerciseLightThemeTransition(manager.getCurrentFrame().getActiveTopView(), "network");

		AbstractButton wbs = findShowingButtonByCommand("RibbonWBS");
		click(robot, wbs);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof TreeView,
			"RibbonWBS did not activate the real WBS view");
		assertTrue(countViewNodes(manager.getCurrentFrame().getActiveTopView()) > 1, "WBS sample must render multiple visible tasks");
		captureDarkView(manager.getCurrentFrame().getActiveTopView(), "wbs");
		assertDarkReadableView(manager.getCurrentFrame().getActiveTopView(), "WBS");
		exerciseLightThemeTransition(manager.getCurrentFrame().getActiveTopView(), "wbs");

		AbstractButton rbs = findShowingButtonByCommand("RibbonRBS");
		click(robot, rbs);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getActiveTopView() instanceof TreeView tree && tree.showsResources(),
			"RibbonRBS did not activate the real RBS view");
		assertTrue(countViewNodes(manager.getCurrentFrame().getActiveTopView()) > 1, "RBS sample must render multiple visible resources");
		captureDarkView(manager.getCurrentFrame().getActiveTopView(), "rbs");
		assertDarkReadableView(manager.getCurrentFrame().getActiveTopView(), "RBS");
		exerciseLightThemeTransition(manager.getCurrentFrame().getActiveTopView(), "rbs");
		} finally {
			UIManager.setLookAndFeel(originalLookAndFeel);
			if (wasDark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
		}
	}

	private static void assertNetworkThemeFixture(Object view) {
		assertTrue(countViewNodes(view) > 1, "Network sample must render multiple visible tasks");
		PertView pertView = (PertView) view;
		Network network = (Network) pertView.getViewport().getView();
		var dependencies = network.getModel().getDependencyIterator();
		int count = 0;
		while (dependencies.hasNext()) { dependencies.next(); count++; }
		assertTrue(count > 0, "Network sample must render dependency edges");
	}

	private void exerciseLightThemeTransition(Object view, String viewName) throws Exception {
		int originalNodeCount = countViewNodes(view);
		SwingUtilities.invokeAndWait(() -> {
			FlatLightLaf.setup();
			MicroProjectTheme.installLight();
			SwingUtilities.updateComponentTreeUI(window);
		});
		GuiAcceptanceSupport.await(() -> isShowingView(view), viewName + " view must remain visible after switching to light theme");
		captureDarkView(view, viewName + "-light");
		assertLightReadableView(view, viewName);
		assertEquals(originalNodeCount, countViewNodes(view), viewName + " data must remain in the view after theme switching");
		SwingUtilities.invokeAndWait(() -> {
			FlatDarkLaf.setup();
			MicroProjectTheme.installDark();
			SwingUtilities.updateComponentTreeUI(window);
			((Component) view).repaint();
		});
		GuiAcceptanceSupport.await(() -> isShowingView(view), viewName + " view must remain visible after returning to dark theme");
		assertDarkReadableView(view, viewName + " (restored dark)");
		captureDarkView(view, viewName.toLowerCase().startsWith("network") ? "network-restored-dark"
			: viewName.toLowerCase().startsWith("wbs") ? "wbs-restored-dark" : "rbs-restored-dark");
	}

	private static void assertLightReadableView(Object view, String viewName) {
		assertTrue(isShowingView(view), viewName + " view must remain visible in light theme");
		MicroProjectThemeTokens tokens = MicroProjectTheme.tokens();
		assertEquals(MicroProjectThemeTokens.light().appBackground(), tokens.appBackground(),
			viewName + " theme tokens must switch to light");
		boolean hasLightBackground = false;
		java.util.List<String> backgrounds = new java.util.ArrayList<>();
		for (Component component : UiComponentWalker.flatten((Component) view)) {
			if (!component.isShowing()) continue;
			Color background = component.getBackground();
			backgrounds.add(component.getClass().getSimpleName() + "=" + colorHex(background));
			hasLightBackground |= Color.WHITE.equals(background) || tokens.tableBackground().equals(background)
				|| tokens.panelBackground().equals(background);
		}
		assertTrue(hasLightBackground, viewName + " must expose a light view background: " + backgrounds);
		if (view instanceof TreeView treeView) assertRenderedNetworkFormContrast(
			(Network) treeView.getViewport().getView(), treeView.getCache(), viewName + " (light)");
		else if (view instanceof PertView pertView) assertRenderedNetworkFormContrast(
			(Network) pertView.getViewport().getView(), pertView.getCache(), viewName + " (light)");
	}

	private static int countViewNodes(Object view) {
		var cache = view instanceof TreeView treeView ? treeView.getCache()
			: view instanceof PertView pertView ? pertView.getCache() : null;
		assertNotNull(cache, "view must expose its node cache");
		int count = 0;
		java.util.ListIterator<GraphicNode> nodes = cache.getIterator();
		while (nodes.hasNext()) { nodes.next(); count++; }
		return count;
	}

	private static void assertDarkReadableView(Object view, String viewName) {
		assertTrue(isShowingView(view), viewName + " view was activated without becoming visible");
		MicroProjectThemeTokens tokens = MicroProjectTheme.tokens();
		boolean hasDarkBackground = false;
		java.util.List<String> backgrounds = new java.util.ArrayList<>();
		for (Component component : UiComponentWalker.flatten((Component) view)) {
			if (!component.isShowing()) continue;
			Color background = component.getBackground();
			backgrounds.add(component.getClass().getSimpleName() + "=" + colorHex(background));
			hasDarkBackground |= tokens.tableBackground().equals(background)
				|| tokens.spreadsheetBodyBackground().equals(background) || tokens.panelBackground().equals(background)
				|| relativeLuminance(background) < 0.15d;
		}
		assertTrue(hasDarkBackground, viewName + " view must expose an active dark theme background token; app="
			+ colorHex(tokens.appBackground()) + ", panel=" + colorHex(tokens.panelBackground())
			+ ", body=" + colorHex(tokens.spreadsheetBodyBackground()) + ", components=" + backgrounds);
		if (view instanceof TreeView treeView) assertRenderedNetworkFormContrast(
			(Network) treeView.getViewport().getView(), treeView.getCache(), viewName);
		else if (view instanceof PertView pertView) assertRenderedNetworkFormContrast(
			(Network) pertView.getViewport().getView(), pertView.getCache(), viewName);
	}

	@SuppressWarnings("unchecked")
	private static void assertRenderedNetworkFormContrast(Network network, NodeModelCache cache, String viewName) {
		if (SwingUtilities.isEventDispatchThread()) {
			assertRenderedNetworkFormContrastOnEdt(network, cache, viewName);
			return;
		}
		try {
			SwingUtilities.invokeAndWait(() -> assertRenderedNetworkFormContrastOnEdt(network, cache, viewName));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new AssertionError("Interrupted while rendering " + viewName + " form contrast on the EDT", e);
		} catch (java.lang.reflect.InvocationTargetException e) {
			Throwable cause = e.getCause();
			if (cause instanceof AssertionError assertionError) throw assertionError;
			if (cause instanceof RuntimeException runtimeException) throw runtimeException;
			if (cause instanceof Error error) throw error;
			throw new AssertionError("Could not render " + viewName + " form contrast on the EDT", cause);
		}
	}

	@SuppressWarnings("unchecked")
	private static void assertRenderedNetworkFormContrastOnEdt(Network network, NodeModelCache cache, String viewName) {
		try {
			NetworkRenderer graphRenderer = (NetworkRenderer) network.getUI().getGraphRenderer();
			java.lang.reflect.Field rendererField = NetworkRenderer.class.getDeclaredField("renderer");
			rendererField.setAccessible(true);
			NetworkCellRenderer cellRenderer = (NetworkCellRenderer) rendererField.get(graphRenderer);
			java.lang.reflect.Field formatsField = FormComponent.class.getDeclaredField("selectedFormats");
			formatsField.setAccessible(true);
			java.util.List<String> diagnostics = new java.util.ArrayList<>();
			int checked = 0;
			java.util.ListIterator<GraphicNode> nodes = cache.getIterator();
			while (nodes.hasNext()) {
				GraphicNode node = nodes.next();
				FormComponent actualForm = cellRenderer.getRendererComponent(node, network.getZoom());
				if (actualForm == null) {
					var modelNode = node.getNode();
					Object implementation = modelNode == null ? null : modelNode.getImpl();
					System.out.println("Skipping network form contrast for node without a main BarFormat: view=" + viewName
						+ ", node=" + modelNode + ", implementation="
						+ (implementation == null ? "null" : implementation.getClass().getName())
						+ ", level=" + node.getLevel());
					continue;
				}
				java.util.List<BarFormat> formats = (java.util.List<BarFormat>) formatsField.get(actualForm);
				for (BarFormat format : formats) {
					TexturedShape shape = format.getMiddle() != null ? format.getMiddle()
						: format.getStart() != null ? format.getStart() : format.getEnd();
					if (shape == null) continue;
					FormComponent isolatedFormat = new FormComponent(java.util.List.of(format), network.getZoom(), false, network.useTextures());
					isolatedFormat.setSize(240, 80);
					BufferedImage rendered = new BufferedImage(240, 80, BufferedImage.TYPE_INT_ARGB);
					java.awt.Graphics2D graphics = rendered.createGraphics();
					try { isolatedFormat.paint(graphics); } finally { graphics.dispose(); }
					Color localCardFill = dominantRenderedColor(rendered);
					if (localCardFill == null) continue;
					int darkSurfacePixels = 0;
					for (int x = 0; x < rendered.getWidth(); x++) for (int y = 0; y < rendered.getHeight(); y++) {
						int pixel = rendered.getRGB(x, y);
						if ((pixel >>> 24) != 0 && relativeLuminance(new Color(pixel, true)) < 0.15d) darkSurfacePixels++;
					}
					double ratio = contrastRatio(isolatedFormat.getForeground(), localCardFill);
					diagnostics.add("format=" + format.getName() + ", localFill=" + colorHex(localCardFill)
						+ ", paint=" + (shape.getPaint() == null ? "null" : shape.getPaint().getClass().getSimpleName())
						+ ", isolatedDarkPixels=" + darkSurfacePixels
						+ ", foreground=" + colorHex(isolatedFormat.getForeground()) + ", contrast=" + ratio);
					checked++;
					if (ratio < 4.5d) saveIsolatedContrastFailure(viewName, network, format, formats,
						shape, rendered, isolatedFormat.getForeground(), localCardFill, ratio, darkSurfacePixels);
					assertTrue(ratio >= 4.5d, viewName + " rendered form has unreadable contrast: " + diagnostics);
					if (MicroProjectTheme.tokens().appBackground().equals(MicroProjectThemeTokens.dark().appBackground()))
						assertTrue(darkSurfacePixels > 100, viewName + " individual format " + format.getName()
							+ " must render its own dark local surface: " + diagnostics);
				}
			}
			assertTrue(checked > 0, viewName + " has no rendered form with a measurable fill: " + diagnostics);
			System.out.println("Dark renderer diagnostics [" + viewName + "]: " + diagnostics);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError("Could not inspect actual " + viewName + " renderer state", e);
		}
	}

	private static void saveIsolatedContrastFailure(String viewName, Network network, BarFormat format,
		java.util.List<BarFormat> selectedFormats, TexturedShape shape, BufferedImage rendered,
		Color foreground, Color localFill, double contrast, int darkSurfacePixels) {
		try {
			Path artifacts = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts"));
			Files.createDirectories(artifacts);
			String safeView = viewName.replaceAll("[^A-Za-z0-9._-]", "_");
			String safeFormat = String.valueOf(format.getId()).replaceAll("[^A-Za-z0-9._-]", "_");
			String baseName = "diagram-contrast-failure-" + safeView + "-" + safeFormat + "-" + Instant.now().toEpochMilli();
			Path imagePath = artifacts.resolve(baseName + ".png");
			Path metadataPath = artifacts.resolve(baseName + ".txt");
			ImageIO.write(rendered, "png", imagePath.toFile());
			StringBuilder metadata = new StringBuilder()
				.append("view=").append(viewName).append('\n')
				.append("format.id=").append(format.getId()).append('\n')
				.append("format.name=").append(format.getName()).append('\n')
				.append("format.layer=").append(format.getLayer()).append('\n')
				.append("format.main=").append(format.isMain()).append('\n')
				.append("raster.width=").append(rendered.getWidth()).append('\n')
				.append("raster.height=").append(rendered.getHeight()).append('\n')
				.append("network.useTextures=").append(network.useTextures()).append('\n')
				.append("theme.appBackground=").append(colorHex(MicroProjectTheme.tokens().appBackground())).append('\n')
				.append("theme.panelBackground=").append(colorHex(MicroProjectTheme.tokens().panelBackground())).append('\n')
				.append("theme.spreadsheetBodyBackground=").append(colorHex(MicroProjectTheme.tokens().spreadsheetBodyBackground())).append('\n')
				.append("theme.labelForeground=").append(colorHex(MicroProjectTheme.tokens().labelForeground())).append('\n')
				.append("foreground=").append(colorHex(foreground)).append('\n')
				.append("dominantRasterColor=").append(colorHex(localFill)).append('\n')
				.append("contrast=").append(contrast).append('\n')
				.append("darkPixels=").append(darkSurfacePixels).append('\n')
				.append("selectedFormats=").append(selectedFormats.stream()
					.map(selected -> selected.getId() + ":" + selected.getName() + ":layer=" + selected.getLayer())
					.toList()).append('\n')
				.append("shape.name=").append(shape.getShapeName()).append('\n')
				.append("shape.colorName=").append(shape.getColorName()).append('\n')
				.append("shape.color=").append(shape.getColor() == null ? "null" : colorHex(shape.getColor())).append('\n')
				.append("shape.paintName=").append(shape.getPaintName()).append('\n')
				.append("shape.paintClass=").append(shape.getPaint() == null ? "null" : shape.getPaint().getClass().getName()).append('\n')
				.append("shape.strokeName=").append(shape.getStrokeName()).append('\n')
				.append("shape.strokeClass=").append(shape.getStroke() == null ? "null" : shape.getStroke().getClass().getName()).append('\n')
				.append("shape.scaleX=").append(shape.getShapeScaleX()).append('\n')
				.append("shape.scaleY=").append(shape.getShapeScaleY()).append('\n')
				.append("rasterFile=").append(imagePath.getFileName()).append('\n');
			Files.writeString(metadataPath, metadata.toString(), java.nio.charset.StandardCharsets.UTF_8);
			System.out.println("Saved diagram contrast failure diagnostics: " + imagePath + " and " + metadataPath);
		} catch (Exception diagnosticFailure) {
			System.err.println("Could not save isolated diagram contrast diagnostic: " + diagnosticFailure);
		}
	}

	private static Color dominantRenderedColor(BufferedImage image) {
		java.util.Map<Integer, Integer> counts = new java.util.HashMap<>();
		int dominant = 0;
		int highestCount = 0;
		for (int x = 0; x < image.getWidth(); x++) {
			for (int y = 0; y < image.getHeight(); y++) {
				int pixel = image.getRGB(x, y);
				if ((pixel >>> 24) == 0) continue;
				int rgb = pixel & 0x00ffffff;
				int count = counts.merge(rgb, 1, Integer::sum);
				if (count > highestCount) {
					dominant = rgb;
					highestCount = count;
				}
			}
		}
		return highestCount == 0 ? null : new Color(dominant);
	}

	private static double contrastRatio(Color foreground, Color background) {
		double foregroundLuminance = relativeLuminance(foreground);
		double backgroundLuminance = relativeLuminance(background);
		double lighter = Math.max(foregroundLuminance, backgroundLuminance);
		double darker = Math.min(foregroundLuminance, backgroundLuminance);
		return (lighter + 0.05d) / (darker + 0.05d);
	}

	private static double relativeLuminance(Color color) {
		return 0.2126d * linearize(color.getRed() / 255d)
			+ 0.7152d * linearize(color.getGreen() / 255d)
			+ 0.0722d * linearize(color.getBlue() / 255d);
	}

	private static double linearize(double channel) {
		return channel <= 0.04045d ? channel / 12.92d : Math.pow((channel + 0.055d) / 1.055d, 2.4d);
	}

	private static String colorHex(Color color) {
		return String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
	}

	private static void captureDarkView(Object view, String viewName) throws Exception {
		Window owner = SwingUtilities.getWindowAncestor((Component) view);
		if (owner != null) {
			owner.setAlwaysOnTop(true);
			owner.toFront();
			owner.requestFocus();
			owner.setAlwaysOnTop(false);
			new Robot().delay(250);
		}
		Component component = (Component) view;
		Point location = component.getLocationOnScreen();
		Rectangle bounds = new Rectangle(location.x, location.y, component.getWidth(), component.getHeight());
		Path artifacts = Path.of("build", "reports", "guiTest-artifacts");
		Files.createDirectories(artifacts);
		Path imagePath = artifacts.resolve("issue-945-" + viewName + "-dark.png");
		ImageIO.write(new Robot().createScreenCapture(bounds), "png", imagePath.toFile());
		if (!viewName.endsWith("-light") && (viewName.startsWith("network") || viewName.startsWith("wbs") || viewName.startsWith("rbs")))
			assertDarkPhysicalCapture(imagePath, viewName);
	}

	private static void assertDarkPhysicalCapture(Path imagePath, String viewName) throws Exception {
		BufferedImage image = ImageIO.read(imagePath.toFile());
		long darkPixels = 0, brightPixels = 0;
		long expectedLinkPixels = 0;
		// The exact dark value is Microsoft's Visual Studio Fluent SystemFillSolidNeutral token, used as a neutral indicator-color reference;
		// it is not documented as a Microsoft Project connector color.
		Color expectedLink = new Color(0x8A8A8A);
		for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
			Color color = new Color(image.getRGB(x, y), true);
			if (relativeLuminance(color) < 0.15d) darkPixels++;
			if (relativeLuminance(color) > 0.8d) brightPixels++;
			if (Math.abs(color.getRed() - expectedLink.getRed()) <= 30
				&& Math.abs(color.getGreen() - expectedLink.getGreen()) <= 30
				&& Math.abs(color.getBlue() - expectedLink.getBlue()) <= 30) expectedLinkPixels++;
		}
		double darkRatio = darkPixels / (double) (image.getWidth() * image.getHeight());
		double brightRatio = brightPixels / (double) (image.getWidth() * image.getHeight());
		assertTrue(darkRatio > 0.50d, viewName + " physical screen capture must contain a dominant dark canvas; dark=" + darkRatio + ", bright=" + brightRatio);
		assertTrue(brightRatio < 0.20d, viewName + " physical capture must not contain large bright cards on the dark canvas; dark=" + darkRatio + ", bright=" + brightRatio);
		if (viewName.startsWith("network")) {
			double linkContrast = contrastRatio(expectedLink, MicroProjectTheme.tokens().spreadsheetBodyBackground());
			assertTrue(linkContrast >= 3d, "default connector token blend must retain at least 3:1 contrast: " + linkContrast);
			assertTrue(expectedLinkPixels > 10, "physical Network image must show the resolved default connector color; pixels=" + expectedLinkPixels);
			System.out.println("Physical connector [network]: color=" + colorHex(expectedLink) + ", contrast=" + linkContrast + ", pixels=" + expectedLinkPixels);
		}
		System.out.println("Physical dark capture [" + viewName + "]: dark=" + darkRatio + ", bright=" + brightRatio + ", path=" + imagePath.toAbsolutePath());
	}

	private static boolean isShowingView(Object view) {
		return view instanceof Component component && component.isShowing();
	}

	@Test
	void calendarDependencyMarkerOpensTheLinkDialogAndCanRemoveTheLink() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI view coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("calendar-link-acceptance", undo), undo);
		project.initialize(false, false);
		NormalTask predecessor = project.createScriptedTask(); predecessor.setName("Calendar link predecessor");
		NormalTask successor = project.createScriptedTask(); successor.setName("Calendar link successor");
		NormalTask unrelated = project.createScriptedTask(); unrelated.setName("Calendar unrelated task");
		Dependency link = DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		Dependency unrelatedLink = DependencyService.getInstance().newDependency(successor, unrelated, DependencyType.SS, 0L, this);
		project.recalculate();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null, "calendar link project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View ribbon tab for Calendar");
		click(robot, findShowingButtonByCommand("RibbonCalendarView"));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getEmbeddedCalendarDialog() != null
			&& manager.getCurrentFrame().getCalendarView().isShowing(), "calendar view did not open");
		CalendarViewDialogBox calendar = manager.getCurrentFrame().getEmbeddedCalendarDialog();
		JScrollPane scrollPane = UiComponentWalker.flatten(manager.getCurrentFrame().getCalendarView()).stream()
			.filter(JScrollPane.class::isInstance).map(JScrollPane.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("calendar canvas scroll pane is missing"));
		JComponent canvas = (JComponent) scrollPane.getViewport().getView();
		GuiAcceptanceSupport.await(() -> calendar.getDependencyMarkerBounds(predecessor) != null,
			"calendar dependency marker did not render");
		Rectangle marker = new Rectangle(calendar.getDependencyMarkerBounds(predecessor));
		physicallyScrollIntoView(robot, canvas, marker, "Calendar predecessor dependency marker");
		marker = new Rectangle(calendar.getDependencyMarkerBounds(predecessor));
		Point canvasLocation = canvas.getLocationOnScreen();
		click(robot, new Rectangle(canvasLocation.x + marker.x, canvasLocation.y + marker.y, marker.width, marker.height));
		GuiAcceptanceSupport.await(() -> findDependencyDialog() != null, "calendar marker did not open dependency dialog");
		DependencyDialog dependencyDialog = findDependencyDialog();
		assertEquals(3, calendar.getVisibleTaskCardCount(), "calendar must render both link endpoints and the unrelated task");
		assertTrue(predecessor.getSuccessorList().contains(link) && successor.getPredecessorList().contains(link),
			"the marker dialog must open while the selected model link still connects its endpoints");
		AbstractButton remove = findVisibleButton(dependencyDialog, Messages.getString("Text.Remove"));
		assertNotNull(remove, "dependency dialog must expose Remove");
		click(robot, remove);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().isEmpty(),
			"removing the dependency from the calendar link dialog did not update the model");
		assertTrue(predecessor.getSuccessorList().isEmpty(), "Remove must clear the selected link from both endpoints");
		assertTrue(successor.getPredecessorList().isEmpty(), "Remove must clear the selected incoming link");
		assertEquals(List.of(unrelatedLink), List.copyOf(successor.getSuccessorList()),
			"Remove must preserve the unrelated successor dependency");
		assertEquals(List.of(unrelatedLink), List.copyOf(unrelated.getPredecessorList()),
			"Remove must preserve the unrelated predecessor dependency");
		// Unlinking reschedules these tasks onto the same day; expand that week through
		// the real Calendar Format route before asserting every card is visible.
		clickAndAwaitSelected(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("CalendarFormat.contextualTitle")), "Robot click did not select Calendar Format");
		click(robot, findShowingButtonByCommand("RibbonCalendarWeekHeightBestFit"));
		GuiAcceptanceSupport.await(() -> calendar.getVisibleTaskCardCount() == 3,
			"Best Fit must show all three calendar task cards after unlinking");
		GuiAcceptanceSupport.await(() -> calendar.getDependencyMarkerBounds(predecessor) == null,
			"calendar must remove the selected dependency marker after Remove");
		activateWindow(robot, window);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> predecessor.getSuccessorList().contains(link)
			&& successor.getPredecessorList().contains(link), "Ctrl+Z did not restore the calendar dependency endpoints");
		CalendarViewDialogBox restoredCalendar = manager.getCurrentFrame().getEmbeddedCalendarDialog();
		GuiAcceptanceSupport.await(() -> restoredCalendar.getDependencyMarkerBounds(predecessor) != null,
			"Ctrl+Z did not restore the rendered calendar dependency marker");
		assertEquals(List.of(unrelatedLink), List.copyOf(successor.getSuccessorList()),
			"Undo must preserve the unrelated dependency");
		activateWindow(robot, window);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> !predecessor.getSuccessorList().contains(link)
			&& !successor.getPredecessorList().contains(link), "Ctrl+Y did not remove the calendar dependency again");
		CalendarViewDialogBox redoneCalendar = manager.getCurrentFrame().getEmbeddedCalendarDialog();
		GuiAcceptanceSupport.await(() -> redoneCalendar.getDependencyMarkerBounds(predecessor) == null,
			"Ctrl+Y did not remove the rendered calendar dependency marker again");
		assertSame(predecessor, link.getPredecessor(), "removing a link must not remove its predecessor task");
		assertSame(successor, link.getSuccessor(), "removing a link must not remove its successor task");
		ByteArrayOutputStream unlinkedSnapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, unlinkedSnapshot), "MPO save rejected the unlinked calendar project");
		Project unlinkedReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(unlinkedSnapshot.toByteArray()));
		NormalTask reloadedPredecessor = (NormalTask) taskNamed(unlinkedReload, predecessor.getName());
		NormalTask reloadedSuccessor = (NormalTask) taskNamed(unlinkedReload, successor.getName());
		NormalTask reloadedUnrelated = (NormalTask) taskNamed(unlinkedReload, unrelated.getName());
		assertTrue(reloadedPredecessor.getSuccessorList().isEmpty(), "MPO reload restored the removed calendar dependency");
		assertTrue(reloadedSuccessor.getPredecessorList().isEmpty(), "MPO reload restored the removed calendar predecessor");
		assertEquals(1, reloadedSuccessor.getSuccessorList().size(), "MPO reload lost the unrelated dependency");
		assertEquals(reloadedUnrelated, ((Dependency) reloadedSuccessor.getSuccessorList().iterator().next()).getSuccessor());
		assertEquals(3, redoneCalendar.getVisibleTaskCardCount(), "task cards must remain rendered after Undo/Redo and save");
	}

	private static String readDisplayedMonth(CalendarViewDialogBox dialog) {
		String[] value = new String[1];
		try {
			SwingUtilities.invokeAndWait(() -> value[0] = dialog.getDisplayedMonth());
		} catch (Exception exception) {
			throw new AssertionError("could not read calendar month", exception);
		}
		return value[0];
	}

	@Test
	void timesheetRouteConstructsItsDedicatedSpreadsheet() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI view coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		Resource resource = task.getOwningProject().getResourcePool().getResourceList().get(0);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
		task.getOwningProject().recalculate();
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"timesheet test project did not become active");
		Object priorTopView = manager.getCurrentFrame().getActiveTopView();
		boolean canUndoBeforeDialog = task.getOwningProject().getUndoController().canUndo();
		long assignmentWorkBeforeDialog = assignment.getWork(null);
		timesheetFieldLogger = Logger.getLogger(Field.class.getName());
		previousTimesheetFieldLoggerLevel = timesheetFieldLogger.getLevel();
		timesheetFieldLogger.setLevel(Level.ALL);
		timesheetFieldHandler = new Handler() {
			@Override
			public void publish(LogRecord record) {
				if (record != null && record.getLevel().intValue() >= Level.SEVERE.intValue())
					timesheetFieldErrors.add(record);
			}

			@Override public void flush() { }
			@Override public void close() { }
		};
		timesheetFieldHandler.setLevel(Level.ALL);
		timesheetFieldLogger.addHandler(timesheetFieldHandler);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton resourceTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ResourceRibbonTask.title"));
		clickAndAwaitSelected(robot, resourceTab, "Robot click did not select the Resource ribbon tab");
		AbstractButton timesheet = findShowingButtonByCommand("RibbonTimesheet");
		GuiAcceptanceSupport.await(timesheet::isEnabled, "Timesheet remained disabled on the Resource ribbon");
		click(robot, timesheet);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
				.filter(TimesheetDialog.class::isInstance)
				.map(TimesheetDialog.class::cast)
				.anyMatch(dialog -> dialog.isShowing() && dialog.getSpreadSheetPane() != null
						&& dialog.getSpreadSheetPane().getSpreadSheet() != null),
			"RibbonTimesheet did not construct its dedicated spreadsheet");
		TimesheetDialog dialog = java.util.Arrays.stream(Window.getWindows())
			.filter(TimesheetDialog.class::isInstance)
			.map(TimesheetDialog.class::cast)
			.filter(TimesheetDialog::isShowing)
			.findFirst().orElseThrow();
		TimesheetEntryPane pane = dialog.getSpreadSheetPane();
		assertNotNull(pane, "timesheet entry pane was not initialized");
		assertNotNull(pane.getSpreadSheet(), "timesheet spreadsheet was not initialized");
		assertNotNull(pane.getSpreadSheet().getModel(), "timesheet spreadsheet model was not initialized");
		assertTrue(pane.hasRows(), "timesheet spreadsheet did not expose the fixture assignment");
		assertTrue(pane.getSpreadSheet().getModel().getRowCount() > 0,
			"timesheet spreadsheet model did not expose assignment rows");
		List<String> actualColumnIds = new ArrayList<>();
		SwingUtilities.invokeAndWait(() -> {
			actualColumnIds.addAll(pane.getSpreadSheet().getFieldArray().stream().map(Field::getId).toList());
			for (int row = 0; row < pane.getSpreadSheet().getModel().getRowCount(); row++) {
				for (int column = 0; column < pane.getSpreadSheet().getModel().getColumnCount(); column++)
					pane.getSpreadSheet().getModel().getValueAt(row, column);
			}
			pane.getSpreadSheet().repaint();
			pane.getSpreadSheet().paintImmediately(0, 0, pane.getSpreadSheet().getWidth(), pane.getSpreadSheet().getHeight());
		});
		robot.waitForIdle();
		assertEquals(
			List.of("Field.assignmentResourceName", "Field.assignmentTaskName", "Field.assignmentProjectName",
				"Field.actualWork", "Field.remainingWork", "Field.percentComplete", "Field.timesheetStatus",
				"Field.lastTimesheetUpdate"),
			actualColumnIds,
			"timesheet spreadsheet columns must match Spreadsheet.Timesheet.completion in order");
		DialogScreenshotArtifacts.capture(dialog, "issue-1796-timesheet-completion-columns");
		assertTrue(timesheetFieldErrors.isEmpty(),
			() -> "timesheet cell rendering logged Field exceptions: " + timesheetFieldErrors.stream()
				.map(record -> record.getMessage() + " (" + record.getThrown() + ")").toList());
		assertEquals(assignmentWorkBeforeDialog, assignment.getWork(null),
			"opening Timesheet must not mutate assignment work");

		activateWindow(robot, dialog);
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Robot Escape did not cancel and close Timesheet");
		assertSame(priorTopView, manager.getCurrentFrame().getActiveTopView(),
			"canceling Timesheet must return to the previously active document view");
		assertEquals(assignmentWorkBeforeDialog, assignment.getWork(null),
			"canceling Timesheet must preserve assignment work");
		assertEquals(canUndoBeforeDialog, task.getOwningProject().getUndoController().canUndo(),
			"canceling Timesheet must not add or remove project Undo history");
	}

	@Test
	void robotHideActualOutlineSummaryAndDescendantsPersistsAndRoundTripsUndoRedo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Task ribbon Robot coverage.");
		beginCommandDiagnosticCapture();
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		OutlineFixture fixture = createOutlineFixture("outline-summary-hide-issue-60");
		Project project = fixture.project();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setExtendedState(java.awt.Frame.MAXIMIZED_BOTH));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"outline summary visibility project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		Gantt gantt = manager.getCurrentFrame().getGanttView().getGantt();
		String collapseBeforeHide = taskCollapseState(sheet, fixture.parent());
		List<NormalTask> affected = List.of(fixture.parent(), fixture.firstSibling(), fixture.lastSibling(), fixture.leaf());
		List<Long> selectedIds = List.of(fixture.parent().getUniqueId());
		List<Long> affectedIds = affected.stream().map(NormalTask::getUniqueId).sorted().toList();
		for (NormalTask task : List.of(fixture.parent(), fixture.firstSibling(), fixture.lastSibling(), fixture.leaf(),
				fixture.adjacentFirst(), fixture.adjacentLast(), fixture.readOnlyTask())) {
			assertTrue(isTaskVisible(sheet, task), "fixture task must start visible in the table: " + task.getName());
			assertTrue(isTaskVisibleInGantt(gantt, task), "fixture task must start visible in Gantt: " + task.getName());
		}
		clickUntilSelectedAwayFromOutlineIcon(robot, window, sheet, rowForTask(sheet, fixture.parent()), nameColumn(sheet));
		assertEquals(selectedIds, sheet.getSelectedNodes().stream()
			.filter(node -> node.getImpl() instanceof Task)
			.map(node -> ((Task) node.getImpl()).getUniqueId()).toList(),
			"physical selection must target only the real outline summary parent");
		String collapseAfterSelect = taskCollapseState(sheet, fixture.parent());
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab");
		AbstractButton hide = findVisibleOrOverflowButton(robot, "RibbonHideSelectedTasks");
		GuiAcceptanceSupport.await(hide::isEnabled, "Hide Selected Tasks remained disabled for a selected outline summary");
		RibbonCommandResult previous = manager.getLastRibbonCommandResult();
		click(robot, hide);
		GuiAcceptanceSupport.await(() -> affected.stream().allMatch(NormalTask::isHiddenTask),
			"hiding the real summary did not hide it and every descendant: " + manager.getLastRibbonCommandResult());
		assertRibbonOutcome(manager, previous, RibbonCommandResult.Status.CHANGED, selectedIds, affectedIds);
		assertCommandDiagnostics("RibbonHideSelectedTasks", "HideSelectedTasks", selectedIds, selectedIds, affectedIds);
		for (NormalTask task : affected) {
			GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, task), "hidden summary descendant remained in table: " + task.getName());
			GuiAcceptanceSupport.await(() -> !isTaskVisibleInGantt(gantt, task), "hidden summary descendant remained in Gantt: " + task.getName());
		}
		String collapseAfterHide = taskCollapseState(sheet, fixture.parent());
		assertFalse(isTaskCollapsed(sheet, fixture.parent()), "Hide must preserve the expanded summary view state: "
			+ collapseBeforeHide + " -> " + collapseAfterSelect + " -> " + collapseAfterHide);
		for (NormalTask task : List.of(fixture.adjacentFirst(), fixture.adjacentLast(), fixture.readOnlyTask())) {
			assertFalse(task.isHiddenTask(), "Hide on the summary must not hide unrelated/read-only task: " + task.getName());
			assertTrue(isTaskVisible(sheet, task), "unrelated/read-only task disappeared from table: " + task.getName());
			assertTrue(isTaskVisibleInGantt(gantt, task), "unrelated/read-only task disappeared from Gantt: " + task.getName());
		}
		ByteArrayOutputStream hiddenBytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, hiddenBytes), "MPO save rejected summary-hidden state");
		Project hiddenReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(hiddenBytes.toByteArray()));
		for (NormalTask task : affected)
			assertTrue(taskNamed(hiddenReload, task.getName()).isHiddenTask(), "MPO reload lost hidden summary descendant " + task.getName());
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> affected.stream().noneMatch(NormalTask::isHiddenTask), "Ctrl+Z did not undo summary Hide");
		String collapseAfterUndo = taskCollapseState(sheet, fixture.parent());
		assertFalse(isTaskCollapsed(sheet, fixture.parent()), "Undo Hide must preserve the expanded summary view state: "
			+ collapseBeforeHide + " -> " + collapseAfterSelect + " -> " + collapseAfterHide + " -> " + collapseAfterUndo);
		for (NormalTask task : affected)
			GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, task),
				"Undo summary Hide did not restore table row: " + task.getName());
		for (NormalTask task : affected)
			GuiAcceptanceSupport.await(() -> isTaskVisibleInGantt(gantt, task),
				"Undo summary Hide did not restore Gantt row: " + task.getName());
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> affected.stream().allMatch(NormalTask::isHiddenTask), "Ctrl+Y did not redo summary Hide");
		for (NormalTask task : affected)
			GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, task) && !isTaskVisibleInGantt(gantt, task),
				"Redo summary Hide did not remove table/Gantt row: " + task.getName());
		AbstractButton showAll = findVisibleOrOverflowButton(robot, "RibbonShowAllTasks");
		click(robot, showAll);
		GuiAcceptanceSupport.await(() -> affected.stream().noneMatch(NormalTask::isHiddenTask), "Show All did not restore summary descendants");
		for (NormalTask task : affected)
			GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, task) && isTaskVisibleInGantt(gantt, task),
				"Show All did not restore table/Gantt row: " + task.getName());
		ByteArrayOutputStream shownBytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, shownBytes), "MPO save rejected shown summary state");
		Project shownReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(shownBytes.toByteArray()));
		for (NormalTask task : affected)
			assertFalse(taskNamed(shownReload, task.getName()).isHiddenTask(), "MPO reload retained hidden summary descendant " + task.getName());
		for (NormalTask task : List.of(fixture.adjacentFirst(), fixture.adjacentLast(), fixture.readOnlyTask()))
			assertFalse(taskNamed(shownReload, task.getName()).isHiddenTask(), "MPO reload changed unrelated task " + task.getName());
	}

	@Test
	void robotHideSelectedGroupedSummaryAndMembersPersistsAndRoundTripsUndoRedo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Task ribbon Robot coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		OutlineFixture fixture = createOutlineFixture("group-hide-issue-60");
		Project project = fixture.project();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"group visibility project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		Gantt gantt = manager.getCurrentFrame().getGanttView().getGantt();
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View ribbon tab for grouping");
		openRibbonPopupCommand(robot, "RibbonChooseGroup", "RibbonMoreGroups");
		JComboBox<?> groupChoice = findShowingTransformCombo("Grouper.None");
		int durationGroupIndex = -1;
		for (int index = 0; index < groupChoice.getItemCount(); index++) {
			Object item = groupChoice.getItemAt(index);
			if (item instanceof CommonTransformFactory factory && "Grouper.CompleteIncomplete".equals(factory.getId())) {
				durationGroupIndex = index;
				break;
			}
		}
		assertTrue(durationGroupIndex >= 0, "the task-view grouping chooser must expose Complete/Incomplete");
		GuiAcceptanceSupport.selectComboBoxItem(robot, groupChoice, durationGroupIndex);
		Dialog groupChooser = (Dialog) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		click(robot, findShowingButtonByText(groupChooser, javax.swing.UIManager.getString("OptionPane.okButtonText")));
		GuiAcceptanceSupport.await(() -> {
			CommonSpreadSheetModel model = (CommonSpreadSheetModel) sheet.getModel();
			for (int row = 0; row < sheet.getRowCount(); row++)
				if (model.getNode(row) != null && model.getNode(row).getNode().getImpl() instanceof com.microproject.node.GroupNodeImpl)
					return true;
			return false;
		}, "physical View > Group did not create a virtual group row");
		CommonSpreadSheetModel groupedModel = (CommonSpreadSheetModel) sheet.getModel();
		int groupRow = -1;
		com.microproject.node.Node groupNode = null;
		for (int row = 0; row < sheet.getRowCount(); row++) {
			if (groupedModel.getNode(row) != null
					&& groupedModel.getNode(row).getNode().getImpl() instanceof com.microproject.node.GroupNodeImpl) {
				groupRow = row;
				groupNode = groupedModel.getNode(row).getNode();
				break;
			}
		}
		assertTrue(groupRow >= 0, "a physical virtual group row must be rendered in the task table");
		assertNotNull(groupNode);
		int selectedGroupRow = groupRow;
		clickUntilSelected(robot, window, sheet, selectedGroupRow, nameColumn(sheet));
		List<Long> selectedIds = sheet.getSelectedNodes().stream()
			.filter(node -> node.getImpl() instanceof Task)
			.map(node -> ((Task) node.getImpl()).getUniqueId()).toList();
		assertEquals(1, selectedIds.size(), "physical row selection must identify exactly one virtual group task");
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab");
		AbstractButton hide = findVisibleOrOverflowButton(robot, "RibbonHideSelectedTasks");
		GuiAcceptanceSupport.await(hide::isEnabled, "Hide Selected Tasks remained disabled for a selected virtual group");
		RibbonCommandResult previous = manager.getLastRibbonCommandResult();
		click(robot, hide);
		List<NormalTask> expected = List.of(fixture.firstSibling(), fixture.leaf(), fixture.adjacentFirst(), fixture.adjacentLast());
		List<Long> expectedIds = expected.stream().map(NormalTask::getUniqueId).sorted().toList();
		GuiAcceptanceSupport.await(() -> expected.stream().allMatch(NormalTask::isHiddenTask),
			"hiding the virtual group did not hide all writable member and descendant tasks; group="
				+ ((Task) groupNode.getImpl()).getName() + " hidden=" + expected.stream().filter(NormalTask::isHiddenTask)
					.map(NormalTask::getName).toList() + " result=" + manager.getLastRibbonCommandResult());
		assertRibbonOutcome(manager, previous, RibbonCommandResult.Status.CHANGED, selectedIds, expectedIds);
		for (NormalTask task : expected) {
			GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, task), "hidden group member remained in the task table: " + task.getName());
			GuiAcceptanceSupport.await(() -> !isTaskVisibleInGantt(gantt, task), "hidden group member remained in Gantt: " + task.getName());
		}
		assertFalse(fixture.parent().isHiddenTask(), "the current Complete/Incomplete grouper does not include its summary parent");
		assertFalse(fixture.lastSibling().isHiddenTask(), "the current Complete/Incomplete grouper does not include this nested summary");
		assertFalse(fixture.readOnlyTask().isHiddenTask(), "group Hide must leave a read-only member unchanged");
		ByteArrayOutputStream hiddenBytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, hiddenBytes), "MPO save rejected group-hidden tasks");
		Project hiddenReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(hiddenBytes.toByteArray()));
		for (NormalTask task : expected)
			assertTrue(taskNamed(hiddenReload, task.getName()).isHiddenTask(), "MPO reload lost hidden group member " + task.getName());
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> expected.stream().noneMatch(NormalTask::isHiddenTask), "Ctrl+Z did not undo group Hide");
		for (NormalTask task : expected)
			GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, task) && isTaskVisibleInGantt(gantt, task),
				"Undo group Hide did not restore table and Gantt rows: " + task.getName());
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> expected.stream().allMatch(NormalTask::isHiddenTask), "Ctrl+Y did not redo group Hide");
		for (NormalTask task : expected)
			GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, task) && !isTaskVisibleInGantt(gantt, task),
				"Redo group Hide did not remove table and Gantt rows: " + task.getName());
		AbstractButton showAll = findVisibleOrOverflowButton(robot, "RibbonShowAllTasks");
		click(robot, showAll);
		GuiAcceptanceSupport.await(() -> expected.stream().noneMatch(NormalTask::isHiddenTask), "Show All did not restore group members");
		for (NormalTask task : expected)
			GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, task) && isTaskVisibleInGantt(gantt, task),
				"Show All did not restore table and Gantt rows: " + task.getName());
		ByteArrayOutputStream shownBytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, shownBytes), "MPO save rejected Show All after group Hide");
		Project shownReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(shownBytes.toByteArray()));
		for (NormalTask task : expected)
			assertFalse(taskNamed(shownReload, task.getName()).isHiddenTask(), "MPO reload retained hidden group member " + task.getName());
		// Grouping is a project-view preference shared by later physical GUI routes; restore the default.
		click(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ViewRibbonTask.title")));
		openRibbonPopupCommand(robot, "RibbonChooseGroup", "RibbonMoreGroups");
		JComboBox<?> resetGroupChoice = findShowingTransformCombo("Grouper.CompleteIncomplete");
		int noGroupIndex = -1;
		for (int index = 0; index < resetGroupChoice.getItemCount(); index++) {
			Object item = resetGroupChoice.getItemAt(index);
			if (item instanceof CommonTransformFactory factory && "Grouper.None".equals(factory.getId())) {
				noGroupIndex = index;
				break;
			}
		}
		assertTrue(noGroupIndex >= 0, "the task-view grouping chooser must expose the ungrouped view");
		GuiAcceptanceSupport.selectComboBoxItem(robot, resetGroupChoice, noGroupIndex);
		Dialog resetGroupDialog = (Dialog) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		click(robot, findShowingButtonByText(resetGroupDialog, javax.swing.UIManager.getString("OptionPane.okButtonText")));
		GuiAcceptanceSupport.await(() -> {
			CommonSpreadSheetModel model = (CommonSpreadSheetModel) sheet.getModel();
			for (int row = 0; row < sheet.getRowCount(); row++)
				if (model.getNode(row) != null && model.getNode(row).getNode().getImpl() instanceof com.microproject.node.GroupNodeImpl)
					return false;
			return true;
		}, "group Hide test did not restore the ungrouped task view");
	}

	@Test
	void taskModePopupRouteUsesVisibleItemAndSharedMutationFixture() throws Exception {
		runTaskModePhysicalRoute("popup", context -> {
			rightClick(context.robot(), context.cell());
		SpreadSheetPopupMenu popup = context.sheet().getPopup();
		GuiAcceptanceSupport.await(() -> popup != null && popup.isVisible(), "Task Mode popup did not open");
		JMenuItem item = GuiPhysicalRouteAdapter.visiblePopupItem(popup,
				"popup." + com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_MODE_MANUAL);
		GuiAcceptanceSupport.await(item::isEnabled, "Task Mode popup item remained disabled");
		click(context.robot(), item);
		return null;
	});
	}

	@Test
	void taskModeShortcutRouteUsesRootPaneBindingAndSharedMutationFixture() throws Exception {
		runTaskModePhysicalRoute("shortcut", context -> {
		GuiPhysicalRouteAdapter.assertRootPaneBinding(window.getRootPane(),
				javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_M, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), "TaskModeManual");
		press(context.robot(), KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_M);
		return null;
	});
	}

	@Test
	void taskModeMenuRouteUsesVisibleMenuItemAndSharedMutationFixture() throws Exception {
		runTaskModePhysicalRoute("menu", context -> {
			JMenu root = installClassicMenu(window::getRootPane, "Task", "TaskModeManual",
				() -> manager.getMenuManager().getActionFromId("TaskModeManual"), window::validate);
			GuiAcceptanceSupport.await(() -> onEdtBoolean(root::isShowing), "Task Mode menu root did not become visible");
			click(context.robot(), root);
			JMenuItem item = com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(
				() -> GuiPhysicalRouteAdapter.visiblePopupItem(root.getPopupMenu(), "TaskModeManual"));
			GuiAcceptanceSupport.await(() -> onEdtBoolean(item::isEnabled), "Task Mode menu item remained disabled");
			click(context.robot(), item);
			return null;
		});
	}

	@Test
	void statusDateRibbonRouteUsesSharedMutationFixture() throws Exception {
		runProgressPhysicalRoute("status-date", context -> {
			AbstractButton statusDate = GuiPhysicalRouteAdapter.visibleButton(context.robot(), window, "RibbonStatusDate");
			String expectedDate = com.microproject.options.EditOption.getInstance().getDateFormat()
					.format(new java.util.Date(initialStatusDate));
			String statusDateText = statusDate.getText().replaceAll("(?i)<br\\s*/?>", " ").replaceAll("<[^>]*>", "");
			assertTrue(statusDateText.startsWith(expectedDate + " "),
					"MSP Status Date control must show the current date before its caption: " + statusDateText);
			assertTrue(statusDateText.endsWith(":"),
					"MSP Status Date control must retain its caption after the date value: " + statusDateText);
			click(context.robot(), statusDate);
			GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
					.anyMatch(candidate -> candidate instanceof StatusDateDialog && candidate.isShowing()),
					"Status Date dialog did not open for cancel verification");
			StatusDateDialog cancelled = java.util.Arrays.stream(Window.getWindows())
					.filter(candidate -> candidate instanceof StatusDateDialog && candidate.isShowing())
					.map(StatusDateDialog.class::cast).findFirst().orElseThrow();
			DialogLayoutAssertions.assertFixedSizeForm(cancelled, cancelled, "Status Date dialog (#724)");
			assertTrue(UiComponentWalker.flatten(cancelled).stream()
					.filter(com.microproject.ui.dialog.util.ExtDateField.class::isInstance)
					.map(com.microproject.ui.dialog.util.ExtDateField.class::cast)
					.anyMatch(field -> field.isEnabled() && field.getDateValue() != null),
					"A configured MSP Status Date must be shown in the editable date field");
			click(context.robot(), findShowingButtonByText(cancelled, Messages.getString("ButtonText.Cancel")));
			GuiAcceptanceSupport.await(() -> !cancelled.isShowing(), "Status Date cancel did not close dialog");
			assertEquals(initialStatusDate, contextProject().getStatusDate(), "Cancel must not change status date");
			click(context.robot(), GuiPhysicalRouteAdapter.visibleButton(context.robot(), window, "RibbonStatusDate"));
			chooseStatusDateNotSet(context.robot());
			awaitStatusDateRibbonMatchesModel();
			return null;
		}, () -> !contextProject().isStatusDateSet(), this::statusDateRibbonMatchesModel,
			() -> contextProject().isStatusDateSet() && statusDateRibbonMatchesModel(), "StatusDate");
	}
	@Test
	void statusDateRibbonCanSetSpecificDatePhysically() throws Exception {
		runProgressPhysicalRoute("status-set-date", context -> {
			click(context.robot(), GuiPhysicalRouteAdapter.visibleButton(context.robot(), window, "RibbonStatusDate"));
			GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
					.anyMatch(candidate -> candidate instanceof StatusDateDialog && candidate.isShowing()),
					"Status Date dialog did not open for date selection");
			StatusDateDialog dialog = java.util.Arrays.stream(Window.getWindows())
					.filter(candidate -> candidate instanceof StatusDateDialog && candidate.isShowing())
					.map(StatusDateDialog.class::cast).findFirst().orElseThrow();
			AbstractButton picker = UiComponentWalker.flatten(dialog).stream()
					.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
					.filter(button -> "...".equals(button.getText())).findFirst().orElseThrow();
			click(context.robot(), picker);
			GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(javax.swing.MenuSelectionManager.defaultManager().getSelectedPath())
					.anyMatch(JPopupMenu.class::isInstance), "Status Date calendar popup did not open");
			JPopupMenu popup = java.util.Arrays.stream(javax.swing.MenuSelectionManager.defaultManager().getSelectedPath())
					.filter(JPopupMenu.class::isInstance).map(JPopupMenu.class::cast).findFirst().orElseThrow();
			javax.swing.JLabel selectedDay = UiComponentWalker.flatten(popup).stream()
					.filter(javax.swing.JLabel.class::isInstance).map(javax.swing.JLabel.class::cast)
					.filter(label -> "3".equals(label.getText()) && label.getMouseListeners().length > 0)
					.findFirst().orElseThrow();
			click(context.robot(), selectedDay);
			com.microproject.ui.dialog.util.ExtDateField dateField = UiComponentWalker.flatten(dialog).stream()
					.filter(com.microproject.ui.dialog.util.ExtDateField.class::isInstance)
					.map(com.microproject.ui.dialog.util.ExtDateField.class::cast).findFirst().orElseThrow();
			assertNotNull(dateField.getDateValue(), "Selecting a calendar day must update the date field");
			assertTrue(initialStatusDate != dateField.getDateValue().getTime(),
					"The physical calendar selection must replace the preselected status date");
			click(context.robot(), findShowingButtonByText(dialog, Messages.getString("ButtonText.OK")));
			GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Status Date date selection did not close dialog");
			assertTrue(initialStatusDate != contextProject().getStatusDate(),
					"Accepting the selected date must update the project model");
			return null;
		}, () -> contextProject().isStatusDateSet() && contextProject().getStatusDate() != initialStatusDate,
			this::statusDateRibbonMatchesModel,
			() -> contextProject().isStatusDateSet() && contextProject().getStatusDate() == initialStatusDate
				&& statusDateRibbonMatchesModel(), "StatusDate");
	}
	@Test
	void statusDatePopupRouteUsesSharedMutationFixture() throws Exception {
		runProgressPhysicalRoute("status-popup", c -> { rightClick(c.robot(), c.cell()); SpreadSheetPopupMenu p=c.sheet().getPopup(); GuiAcceptanceSupport.await(p::isVisible,"Status popup absent"); click(c.robot(), GuiPhysicalRouteAdapter.visiblePopupItem(p,"popup.StatusDate")); chooseStatusDateNotSet(c.robot()); return null; }, () -> !contextProject().isStatusDateSet(), this::statusDateRibbonMatchesModel, () -> contextProject().isStatusDateSet() && statusDateRibbonMatchesModel(), "StatusDate");
	}
	@Test
	void statusDateShortcutRouteUsesSharedMutationFixture() throws Exception {
		runProgressPhysicalRoute("status-shortcut", c -> { GuiPhysicalRouteAdapter.assertRootPaneBinding(window.getRootPane(),javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_S,InputEvent.CTRL_DOWN_MASK|InputEvent.ALT_DOWN_MASK),"StatusDate"); press(c.robot(),KeyEvent.VK_CONTROL,KeyEvent.VK_ALT,KeyEvent.VK_S); chooseStatusDateNotSet(c.robot()); return null; }, () -> !contextProject().isStatusDateSet(), this::statusDateRibbonMatchesModel, () -> contextProject().isStatusDateSet() && statusDateRibbonMatchesModel(), "StatusDate");
	}

	@Test
	void markOnTrackPopupRouteUsesSharedMutationFixture() throws Exception {
		runProgressPhysicalRoute("mark-popup", c -> { rightClick(c.robot(), c.cell()); SpreadSheetPopupMenu p=c.sheet().getPopup(); GuiAcceptanceSupport.await(p::isVisible,"Mark popup absent"); click(c.robot(), GuiPhysicalRouteAdapter.visiblePopupItem(p,"popup.MarkOnTrack")); return null; }, () -> contextTask().getPercentComplete()!=initialPercentComplete, () -> contextTask().getPercentComplete()==initialPercentComplete, "MarkOnTrack");
	}
	@Test
	void markOnTrackShortcutRouteUsesSharedMutationFixture() throws Exception {
		runProgressPhysicalRoute("mark-shortcut", c -> { GuiPhysicalRouteAdapter.assertRootPaneBinding(window.getRootPane(),javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_T,InputEvent.CTRL_DOWN_MASK|InputEvent.SHIFT_DOWN_MASK),"MarkOnTrack"); press(c.robot(),KeyEvent.VK_CONTROL,KeyEvent.VK_SHIFT,KeyEvent.VK_T); return null; }, () -> contextTask().getPercentComplete()!=initialPercentComplete, () -> contextTask().getPercentComplete()==initialPercentComplete, "MarkOnTrack");
	}
	@Test
	void markOnTrackMenuRouteUsesSharedMutationFixture() throws Exception {
		runProgressPhysicalRoute("mark-menu", c -> {
			JMenu root = installClassicMenu(window::getRootPane, "Task", "MarkOnTrack",
				() -> manager.getMenuManager().getActionFromId("MarkOnTrack"), window::validate);
			GuiAcceptanceSupport.await(() -> onEdtBoolean(root::isShowing), "Mark on Track menu root did not become visible");
			click(c.robot(), root);
			JMenuItem visible = com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(
				() -> GuiPhysicalRouteAdapter.visiblePopupItem(root.getPopupMenu(), "MarkOnTrack"));
			GuiAcceptanceSupport.await(() -> onEdtBoolean(visible::isEnabled), "Mark on Track menu item remained disabled for a selected task");
			click(c.robot(), visible);
			return null;
		}, () -> contextTask().getPercentComplete() != initialPercentComplete,
			() -> contextTask().getPercentComplete() == initialPercentComplete, "MarkOnTrack");
	}
	@Test
	void markOnTrackRibbonIsDisabledWithoutTaskSelection() throws Exception {
		runProgressPhysicalRoute("mark-on-track-no-selection", c -> {
			// Keep the tracking band in overflow regardless of label width differences
			// between supported locales and the desktop's native resolution.
			int[] requestedWidth = new int[1];
			SwingUtilities.invokeAndWait(() -> {
				GraphicsConfiguration configuration = window.getGraphicsConfiguration();
				Rectangle usable = new Rectangle(configuration.getBounds());
				Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
				usable.width -= insets.left + insets.right;
				requestedWidth[0] = Math.min(720, usable.width);
				window.setSize(requestedWidth[0], 700);
				window.validate();
			});
			AbstractButton markOnTrack = GuiPhysicalRouteAdapter.visibleButton(c.robot(), window, "RibbonMarkOnTrack");
			JPopupMenu[] popupAncestor = new JPopupMenu[1];
			boolean[] popupVisible = new boolean[1];
			boolean[] commandEnabled = new boolean[1];
			int[] actualWindowWidth = new int[1];
			SwingUtilities.invokeAndWait(() -> {
				actualWindowWidth[0] = window.getWidth();
				for (Component current = markOnTrack; current != null; current = current.getParent()) {
					if (current instanceof JPopupMenu popup) {
						popupAncestor[0] = popup;
						popupVisible[0] = popup.isVisible();
						break;
					}
				}
				commandEnabled[0] = markOnTrack.isEnabled();
			});
			assertEquals(requestedWidth[0], actualWindowWidth[0], "The responsive fixture must keep its screen-aware requested width");
			assertTrue(popupAncestor[0] != null && popupVisible[0],
				"The narrow disabled-command fixture must exercise the visible ribbon overflow popup");
			assertFalse(commandEnabled[0], "MSP Mark on Track requires selected tasks");
			clickDisabled(c.robot(), markOnTrack);
			assertEquals(initialPercentComplete, contextTask().getPercentComplete(),
					"A disabled command must leave the task unchanged");
			return null;
		}, () -> contextTask().getPercentComplete() == initialPercentComplete,
			() -> contextTask().getPercentComplete() == initialPercentComplete, "MarkOnTrack", false);
	}

	@Test
	void updateProjectRibbonRouteOpensAndConfirmsDialogPhysically() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Update Project Robot coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		Project project = task.getOwningProject();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null,
				"Update Project project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, task), nameColumn(sheet));
		click(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ProjectRibbonTask.title")));
		AbstractButton update = GuiPhysicalRouteAdapter.visibleButton(robot, window, "RibbonUpdateProject");
		GuiAcceptanceSupport.await(update::isEnabled, "Update Project remained disabled");
		click(robot, update);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
				.anyMatch(candidate -> candidate instanceof UpdateProjectDialogBox && candidate.isShowing()),
				"Update Project dialog did not open");
		UpdateProjectDialogBox dialog = java.util.Arrays.stream(Window.getWindows())
				.filter(candidate -> candidate instanceof UpdateProjectDialogBox && candidate.isShowing())
				.map(UpdateProjectDialogBox.class::cast).findFirst().orElseThrow();
		AbstractButton selectedTasks = findShowingButtonByText(dialog,
			Messages.getString("UpdateProjectDialogBox.SelectedTasks"));
		assertTrue(selectedTasks.isSelected(), "an existing task selection must default to Selected Tasks");
		assertEquals(project.getStatusDate(), dialog.getForm().getUpdateDate().getTime(),
			"Update Project date defaults to the effective project Status Date");
		AbstractButton ok = findShowingButtonByText(dialog, Messages.getString("ButtonText.OK"));
		click(robot, ok);
		// The dialog may retain focus on its date editor after the first physical
		// click; Enter is the native confirmation fallback used by MSP-style dialogs.
		press(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Update Project confirmation did not close dialog");
	}

	/**
	 * Document-derived acceptance decision, not an empirical MSP run: completing
	 * work through a date after scheduled finish records Actual Finish at scheduled
	 * finish while leaving the separately configured Status Date intact. See
	 * https://support.microsoft.com/en-us/project/update-work-on-a-project-to-show-actual-progress
	 * https://support.microsoft.com/en-us/project/project-status-date and
	 * https://support.microsoft.com/en-us/project/actual-finish-task-field.
	 */
	@Test
	void updateProjectMenuRouteUsesDeferredDialogFixture() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Update Project menu coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		task.setDuration(CalendarOption.getInstance().getMillisPerDay() * 4L);
		Project project = task.getOwningProject();
		NormalTask selectedPeer = project.createScriptedTask();
		selectedPeer.setName("Update Project selected peer");
		selectedPeer.setDuration(CalendarOption.getInstance().getMillisPerDay() * 4L);
		NormalTask unselected = project.createScriptedTask();
		unselected.setName("Update Project unselected peer");
		unselected.setDuration(CalendarOption.getInstance().getMillisPerDay() * 4L);
		Resource resource = project.getResourcePool().createScriptedResource();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
		assignment.setWork(CalendarOption.getInstance().getMillisPerDay() * 4L, null);
		Assignment peerAssignment = AssignmentService.getInstance().newAssignment(selectedPeer, resource, 1.0d, 0L, this);
		peerAssignment.setWork(CalendarOption.getInstance().getMillisPerDay() * 4L, null);
		Assignment unselectedAssignment = AssignmentService.getInstance().newAssignment(unselected, resource, 1.0d, 0L, this);
		unselectedAssignment.setWork(CalendarOption.getInstance().getMillisPerDay() * 4L, null);
		project.recalculate();
		task.setPercentComplete(0.5d);
		selectedPeer.setPercentComplete(0.5d);
		unselected.setPercentComplete(0.5d);
		project.recalculate();
		project.setStatusDate(task.getStart());
		long taskActualWorkBefore = task.getActualWork(null);
		long taskRemainingWorkBefore = task.getRemainingWork();
		long assignmentActualWorkBefore = assignment.getActualWork(null);
		long assignmentRemainingWorkBefore = assignment.getRemainingWork();
		long peerActualWorkBefore = selectedPeer.getActualWork(null);
		long peerRemainingWorkBefore = selectedPeer.getRemainingWork();
		long peerAssignmentActualWorkBefore = peerAssignment.getActualWork(null);
		long peerAssignmentRemainingWorkBefore = peerAssignment.getRemainingWork();
		long unselectedActualWorkBefore = unselected.getActualWork(null);
		long unselectedRemainingWorkBefore = unselected.getRemainingWork();
		long unselectedAssignmentActualWorkBefore = unselectedAssignment.getActualWork(null);
		long unselectedAssignmentRemainingWorkBefore = unselectedAssignment.getRemainingWork();
		long updateThroughDate = task.getEnd() + 86_400_000L;
		showProject(project);
		long statusDateBeforeUpdate = project.getStatusDate();
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null, "Update Project menu project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot(); robot.setAutoDelay(45); activateWindow(robot, window);
		SpreadSheet selectionSheet = manager.getCurrentFrame().getActiveSpreadSheet();
		click(robot, cellOnScreen(selectionSheet, rowForTask(selectionSheet, task), nameColumn(selectionSheet)));
		robot.keyPress(KeyEvent.VK_SHIFT);
		click(robot, cellOnScreen(selectionSheet, rowForTask(selectionSheet, selectedPeer), 0));
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).containsAll(List.of(task, selectedPeer))
				&& !manager.getCurrentFrame().getSelectedImpls(false).contains(unselected),
			"Physical multi-selection did not select only the two Update Project target tasks");
		JMenu root = installClassicMenu(window::getRootPane, "Project", "UpdateProject",
			() -> manager.getMenuManager().getActionFromId("UpdateProject"), window::validate);
		GuiAcceptanceSupport.await(() -> onEdtBoolean(root::isShowing), "Update Project menu root did not become visible");
		GuiCommandAcceptanceFixture.verifyDeferredDialog("UpdateProject", () -> {
			click(robot, root);
			JMenuItem item = com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(
				() -> GuiPhysicalRouteAdapter.visiblePopupItem(root.getPopupMenu(), "UpdateProject"));
			click(robot, item);
			return null;
		}, () -> manager.getLastRibbonCommandResult(),
			() -> java.util.Arrays.stream(Window.getWindows()).anyMatch(w -> w instanceof UpdateProjectDialogBox && w.isShowing()),
			() -> {
				UpdateProjectDialogBox dialog = java.util.Arrays.stream(Window.getWindows()).filter(w -> w instanceof UpdateProjectDialogBox && w.isShowing()).map(UpdateProjectDialogBox.class::cast).findFirst().orElseThrow();
				assertTrue(findShowingButtonByText(dialog, Messages.getString("UpdateProjectDialogBox.SelectedTasks")).isSelected(),
					"an existing physical multi-task selection must default Update Project to Selected Tasks");
				assertEquals(statusDateBeforeUpdate, dialog.getForm().getUpdateDate().getTime(),
					"Update Project date defaults to the fixed project Status Date");
				com.microproject.ui.dialog.util.ExtDateField updateDate = UiComponentWalker.flatten(dialog).stream()
					.filter(com.microproject.ui.dialog.util.ExtDateField.class::isInstance)
					.map(com.microproject.ui.dialog.util.ExtDateField.class::cast).findFirst().orElseThrow();
				updateDate.setValue(new java.util.Date(updateThroughDate));
				assertEquals(updateThroughDate, updateDate.getDateValue().getTime(),
					"The dialog must carry the explicit complete-through date at/after scheduled finish");
				click(robot, findShowingButtonByText(dialog,
					Messages.getString("UpdateProjectDialogBox.SetZeroOrHundredOnly")));
				click(robot, findShowingButtonByText(dialog, Messages.getString("ButtonText.OK"))); return null;
			}, () -> manager.getLastRibbonCommandResult(), () -> {
				boolean changed = task.getPercentComplete() == 1D
					&& selectedPeer.getPercentComplete() == 1D
					&& task.getActualStart() == task.getStart() && task.getActualFinish() == task.getEnd()
					&& task.getActualWork(null) == task.getWork(null) && task.getRemainingWork() == 0L
					&& assignment.getActualStart() == task.getActualStart()
					&& assignment.getActualFinish() == task.getActualFinish()
					&& assignment.getActualWork(null) == assignment.getWork(null)
					&& assignment.getRemainingWork() == 0L
					&& selectedPeer.getActualWork(null) == selectedPeer.getWork(null)
					&& selectedPeer.getRemainingWork() == 0L
					&& peerAssignment.getActualWork(null) == peerAssignment.getWork(null)
					&& peerAssignment.getRemainingWork() == 0L
					&& unselected.getPercentComplete() == 0.5D
					&& unselected.getActualWork(null) == unselectedActualWorkBefore
					&& unselected.getRemainingWork() == unselectedRemainingWorkBefore
					&& unselectedAssignment.getActualWork(null) == unselectedAssignmentActualWorkBefore
					&& unselectedAssignment.getRemainingWork() == unselectedAssignmentRemainingWorkBefore;
				if (!changed) return false;
				assertEquals("", mpoProgressDiagnostic(project, List.of(task, selectedPeer, unselected),
					List.of(assignment, peerAssignment, unselectedAssignment), "Applied"));
				return true;
			},
			() -> { press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z); return null; },
				() -> {
				boolean undone = task.getPercentComplete() == 0.5D && task.getActualWork(null) == taskActualWorkBefore
					&& task.getRemainingWork() == taskRemainingWorkBefore
					&& assignment.getActualWork(null) == assignmentActualWorkBefore
					&& assignment.getRemainingWork() == assignmentRemainingWorkBefore
					&& selectedPeer.getPercentComplete() == 0.5D
					&& selectedPeer.getActualWork(null) == peerActualWorkBefore
					&& selectedPeer.getRemainingWork() == peerRemainingWorkBefore
					&& peerAssignment.getActualWork(null) == peerAssignmentActualWorkBefore
					&& peerAssignment.getRemainingWork() == peerAssignmentRemainingWorkBefore
					&& unselected.getActualWork(null) == unselectedActualWorkBefore
					&& unselected.getRemainingWork() == unselectedRemainingWorkBefore
					&& unselectedAssignment.getActualWork(null) == unselectedAssignmentActualWorkBefore
					&& unselectedAssignment.getRemainingWork() == unselectedAssignmentRemainingWorkBefore
					&& project.getStatusDate() == statusDateBeforeUpdate;
				if (!undone) return false;
				assertEquals("", mpoProgressDiagnostic(project, List.of(task, selectedPeer, unselected),
					List.of(assignment, peerAssignment, unselectedAssignment), "Undo"));
				return true;
				},
			() -> { press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y); return null; },
				() -> task.getPercentComplete() == 1D && selectedPeer.getPercentComplete() == 1D && task.getActualStart() == task.getStart()
					&& task.getActualFinish() == task.getEnd() && task.getActualWork(null) == task.getWork(null)
					&& task.getRemainingWork() == 0L && assignment.getActualStart() == task.getActualStart()
					&& assignment.getActualFinish() == task.getActualFinish()
					&& assignment.getActualWork(null) == assignment.getWork(null)
					&& task.getActualWork(null) == assignment.getActualWork(null)
					&& project.getStatusDate() == statusDateBeforeUpdate
					&& unselected.getPercentComplete() == 0.5D
					&& unselected.getActualWork(null) == unselectedActualWorkBefore
					&& unselected.getRemainingWork() == unselectedRemainingWorkBefore
					&& unselectedAssignment.getActualWork(null) == unselectedAssignmentActualWorkBefore
					&& unselectedAssignment.getRemainingWork() == unselectedAssignmentRemainingWorkBefore,
			() -> {
				assertTrue(isTaskVisible(manager.getCurrentFrame().getActiveSpreadSheet(), task),
					"Updated task row did not render after the physical Update Project route");
				assertEquals("", mpoProgressDiagnostic(project, List.of(task, selectedPeer, unselected),
					List.of(assignment, peerAssignment, unselectedAssignment), "Redo"));
				return true;
			});
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, task),
			"Updated task row did not render after the physical Update Project route");
		Rectangle taskNameCell = sheet.getCellRect(rowForTask(sheet, task), nameColumn(sheet), true);
		assertTrue(sheet.getVisibleRect().contains(taskNameCell),
			"Updated task row must be inside the rendered spreadsheet viewport");
	}

	private static String mpoProgressDiagnostic(Project project, List<NormalTask> tasks, List<Assignment> assignments,
			String stage) {
		try {
			ByteArrayOutputStream saved = new ByteArrayOutputStream();
			MpoFileImporter importer = new MpoFileImporter();
			if (!importer.saveProject(project, saved)) return stage + ": saveProject returned false";
			Project reloaded = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
			if (reloaded.getStatusDate() != project.getStatusDate()) return stage + ": project Status Date mismatch";
			for (NormalTask task : tasks) {
				Task found = reloaded.getTaskList().stream()
					.filter(candidate -> candidate.getId() == task.getId()).findFirst().orElse(null);
				if (!(found instanceof NormalTask copy)) return stage + ": missing task id=" + task.getId();
				if (copy.getPercentComplete() != task.getPercentComplete()) return stage + ": percent mismatch task=" + task.getName();
				if (copy.getActualWork(null) != task.getActualWork(null)) return stage + ": task actual work mismatch task=" + task.getName();
				if (copy.getRemainingWork() != task.getRemainingWork()) return stage + ": task remaining work mismatch task=" + task.getName();
			}
			for (Assignment assignment : assignments) {
				NormalTask task = (NormalTask) reloaded.getTaskList().stream()
					.filter(candidate -> candidate.getId() == assignment.getTask().getId())
					.findFirst().orElse(null);
				if (task == null) return stage + ": missing owning task id=" + assignment.getTask().getId();
				Assignment copy = (Assignment) task.getAssignments().stream()
				.filter(candidate -> {
					Assignment candidateAssignment = (Assignment) candidate;
					return !candidateAssignment.isDefault()
						&& candidateAssignment.getResource().getId() == assignment.getResource().getId();
				}).map(Assignment.class::cast).findFirst().orElse(null);
				if (copy == null) return stage + ": missing task/resource assignment taskUid="
					+ assignment.getTask().getId() + " resourceId=" + assignment.getResource().getId();
				if (copy.getActualWork(null) != assignment.getActualWork(null)) return stage + ": assignment actual work mismatch uid=" + assignment.getUniqueId();
				if (copy.getRemainingWork() != assignment.getRemainingWork()) return stage + ": assignment remaining work mismatch uid=" + assignment.getUniqueId();
			}
			return "";
		} catch (Exception exception) {
			return stage + ": " + exception;
		}
	}

	private NormalTask progressTask;
	private Project progressProject;
	private long initialStatusDate;
	private double initialPercentComplete;
	private String lastStatusDateViewDiagnostic;
	private Project contextProject() { return progressProject; }
	private NormalTask contextTask() { return progressTask; }
	private boolean statusDateRibbonMatchesModel() {
		List<AbstractButton> candidates = new ArrayList<>(StatusDateControlUpdater.collectStatusDateButtons(window));
		String value = !contextProject().isStatusDateSet() ? "NA"
				: com.microproject.options.EditOption.getInstance().getDateFormat()
					.format(new java.util.Date(contextProject().getStatusDate()));
		String label = manager.getMenuManager().getStringOrNull("RibbonStatusDate.text");
		String expectedDisplay = value + " " + (label == null ? "Status Date" : label) + ":";
		Object actionName = manager.getMenuManager().getActionFromId("StatusDate").getValue(javax.swing.Action.NAME);
		List<AbstractButton> showingButtons = candidates.stream().filter(AbstractButton::isShowing).toList();
		List<AbstractButton> controlsToVerify = showingButtons.isEmpty()
			? candidates.stream().filter(button -> expectedDisplay.equals(
				button.getAccessibleContext() == null ? null : button.getAccessibleContext().getAccessibleName())).toList()
			: showingButtons;
		boolean matches = controlsToVerify.stream().anyMatch(button -> {
			String text = button.getText().replaceAll("(?i)<br\\s*/?>", " ").replaceAll("<[^>]*>", "");
			return text.startsWith(value + " ") && text.endsWith(":")
				&& button.getAccessibleContext() != null
				&& expectedDisplay.equals(button.getAccessibleContext().getAccessibleName())
				&& expectedDisplay.equals(actionName);
		});
		if (!matches) {
			String diagnostic = statusDateViewFailure(candidates, controlsToVerify.isEmpty() ? null : controlsToVerify.get(0));
			if (!diagnostic.equals(lastStatusDateViewDiagnostic))
				System.err.println("[GUI_STATUS_DATE_VIEW] " + diagnostic);
			lastStatusDateViewDiagnostic = diagnostic;
		}
		else lastStatusDateViewDiagnostic = null;
		return matches;
	}

	private void awaitStatusDateRibbonMatchesModel() throws Exception {
		try {
			com.microproject.ui.testsupport.TestAwait.awaitTrue(this::statusDateRibbonMatchesModel, java.time.Duration.ofSeconds(5),
				"the Status Date ribbon to match the model");
			return;
		} catch (AssertionError timedOut) {
			// fall through to the diagnostic failure below
		}
		throw new AssertionError("Status Date ribbon did not refresh to match the model after bounded polling: "
			+ lastStatusDateViewDiagnostic);
	}

	private String statusDateViewFailure(List<AbstractButton> candidates, AbstractButton button) {
		Project project = contextProject();
		Object actionName = manager.getMenuManager().getActionFromId("StatusDate").getValue(javax.swing.Action.NAME);
		String text = button == null ? "<no showing Status Date button>"
			: button.getText().replaceAll("(?i)<br\\s*/?>", " ").replaceAll("<[^>]*>", "");
		return "Status Date ribbon did not match model: isStatusDateSet=" + project.isStatusDateSet()
				+ ", statusDate=" + project.getStatusDate() + "; button="
				+ (button == null ? "none" : button.getClass().getName() + "@"
					+ Integer.toHexString(System.identityHashCode(button)) + " " + button
					+ "[actionCommand=" + button.getActionCommand() + ", showing=" + button.isShowing()
					+ ", bounds=" + button.getBounds() + ", text=" + text
					+ ", accessibleName=" + button.getAccessibleContext().getAccessibleName())
				+ "]; matching candidates=" + candidates.stream().map(candidate -> candidate.getClass().getSimpleName()
					+ "@" + Integer.toHexString(System.identityHashCode(candidate)) + "[showing="
					+ candidate.isShowing() + ",visible=" + candidate.isVisible() + ",bounds=" + candidate.getBounds()
					+ ",text=" + candidate.getText() + "]").toList()
				+ "; StatusDate Action.NAME=" + actionName;
	}

	@Test
	void baselineRibbonRouteRegistersCoreChangeInSwingUndoHistory() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Baseline Robot coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		Project project = task.getOwningProject();
		NormalTask summary = project.createScriptedTask();
		summary.setName("Baseline roll-up summary");
		var taskModel = project.getTaskModel();
		var summaryNode = taskModel.search(summary);
		assertTrue(taskModel.relocate(List.of(taskModel.search(task)), summaryNode, 0,
			com.microproject.node.model.NodeModel.SILENT));
		summary.setWbsChildrenNodes(taskModel.getHierarchy().getChildren(summaryNode));
		task.setWbsParent(summary);
		Resource resource = project.getResourcePool().createScriptedResource();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
		task.setFixedCost(10.0d);
		summary.setFixedCost(5.0d);
		long day = CalendarOption.getInstance().getMillisPerDay();
		assignment.setWork(day, null);
		project.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE), false, List.of(summary));
		assertNull(task.getSnapshot(Snapshottable.BASELINE),
			"The physical overwrite route starts with a new leaf and an already-baselined ancestor");
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"Baseline project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		click(robot, cellOnScreen(sheet, rowForTask(sheet, task), nameColumn(sheet)));
		click(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ProjectRibbonTask.title")));
		AbstractButton saveBaseline = findVisibleOrOverflowButton(robot, "RibbonSaveBaseline");
		GuiAcceptanceSupport.await(saveBaseline::isEnabled, "Save Baseline remained disabled");
		openBaselineDialog(robot, "RibbonSaveBaseline");
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
				.anyMatch(candidate -> candidate instanceof BaselineDialog && candidate.isShowing()),
			"Save Baseline dialog did not open");
		BaselineDialog dialog = java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof BaselineDialog && candidate.isShowing())
			.map(BaselineDialog.class::cast).findFirst().orElseThrow();
		click(robot, findShowingButtonByText(dialog, Messages.getString("Text.SelectedTasks")));
		ResourceBundle baselineLabels = ResourceBundle.getBundle("com.microproject.ui.dialog.usability");
		click(robot, findShowingButtonByText(dialog,
			baselineLabels.getString("baseline.rollupToSummaryTasks")));
		click(robot, findShowingButtonByText(dialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> isActiveDialogOwnedBy(dialog, baselineLabels.getString("baseline.overwriteTitle")),
			"A new selected leaf must still confirm overwrite of its already-baselined ancestor");
		Dialog ancestorOverwrite = activeDialogOwnedBy(dialog);
		click(robot, findShowingButtonByText(ancestorOverwrite, baselineLabels.getString("dialog.yes")));
		GuiAcceptanceSupport.await(() -> !dialog.isShowing() && task.getSnapshot(Snapshottable.BASELINE) != null,
			"Confirmed selected-task save did not store the baseline snapshot");
		assertTrue(sheet.getSelectedNodes().contains(taskModel.search(task)),
			"A completed Save Baseline command must preserve the user's selected task row");
		assertTrue(rowForTask(sheet, task) >= 0, "Baseline mutation must keep the task visible");
		long originalBaselineStart = task.getBaselineStart(Snapshottable.BASELINE);
		int originalSummaryBaselineProfileCount = ((com.microproject.model.task.TaskSnapshot)
			summary.getSnapshot(Snapshottable.BASELINE))
			.captureBaselineProfiles(summary, Snapshottable.BASELINE).size();
		Assignment.BaselineValues originalBaselineValues = assignment.getBaselineValues(Snapshottable.BASELINE);
		assertEquals(Long.valueOf(day), originalBaselineValues.work(),
			"The first save must capture the seeded one-day assignment baseline");
		assertEquals(10.0d, task.getBaselineCost(Snapshottable.BASELINE), 0.001d,
			"The leaf Baseline Cost includes its own saved Fixed Cost");
		assertEquals(15.0d, summary.getBaselineCost(Snapshottable.BASELINE), 0.001d,
			"The summary Baseline Cost includes the leaf total and its own Fixed Cost exactly once");
		long replacementStart = project.getEffectiveWorkCalendar().add(task.getStart(),
			day, false);
		SwingUtilities.invokeAndWait(() -> {
			task.setStart(replacementStart);
			task.setFixedCost(20.0d);
			assignment.setWork(3L * day, null);
			project.recalculate();
		});
		assertEquals(replacementStart, task.getStart(), "Fixture must move the current task before overwrite");
		assertNotEquals(originalBaselineStart, task.getStart(),
			"Replacement current start must differ from the seeded baseline start");
		// The schedule mutation below is fixture setup, not the Save Baseline route.
		// Select the task again so the second dialog exercises the overwrite path
		// with an explicit physical selection after the model refresh.
		click(robot, cellOnScreen(sheet, rowForTask(sheet, task), nameColumn(sheet)));
		long overwrittenBaselineStart = task.getStart();
		long currentAssignmentWork = assignment.getWork(null);
		openBaselineDialog(robot, "RibbonSaveBaseline");
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
				.anyMatch(candidate -> candidate instanceof BaselineDialog && candidate.isShowing()),
			"Overwrite Save Baseline dialog did not open");
		BaselineDialog overwriteDialog = java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof BaselineDialog && candidate.isShowing())
			.map(BaselineDialog.class::cast).findFirst().orElseThrow();
		click(robot, findShowingButtonByText(overwriteDialog, Messages.getString("Text.SelectedTasks")));
		click(robot, findShowingButtonByText(overwriteDialog,
			baselineLabels.getString("baseline.rollupToSummaryTasks")));
		AbstractButton summaryRollupCheckbox = findShowingButtonByText(overwriteDialog,
			baselineLabels.getString("baseline.rollupToSummaryTasks"));
		boolean[] summaryRollupSelected = new boolean[1];
		SwingUtilities.invokeAndWait(() -> summaryRollupSelected[0] = summaryRollupCheckbox.isSelected());
		assertTrue(summaryRollupSelected[0], "The physical summary-roll-up checkbox must remain selected");
		AtomicInteger baselineEventCount = new AtomicInteger();
		com.microproject.schedule.ScheduleEventListener baselineListener = event -> {
			if (com.microproject.schedule.ScheduleEvent.BASELINE.equals(event.getType())) baselineEventCount.incrementAndGet();
		};
		AtomicInteger undoEditCount = new AtomicInteger();
		com.microproject.undo.EditListener undoListener = edit -> undoEditCount.incrementAndGet();
		project.addScheduleListener(baselineListener);
		project.getUndoController().getEditSupport().addEditListener(undoListener);
		int eventCountBeforeConfirmation = baselineEventCount.get();
		boolean undoBeforeConfirmation = project.getUndoController().canUndo();
		boolean dirtyBeforeConfirmation = project.needsSaving();
		click(robot, findShowingButtonByText(overwriteDialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> isActiveDialogOwnedBy(overwriteDialog,
				baselineLabels.getString("baseline.overwriteTitle")),
			"Overwriting an occupied baseline must ask before mutation");
		assertTrue(overwriteDialog.getForm().isRollupToSummaryTasks(),
			"Accepting the dialog binds the physical summary-roll-up choice before overwrite preflight");
		Dialog noConfirmation = activeDialogOwnedBy(overwriteDialog);
		String[] promptUiState = new String[2];
		boolean[] promptOwnedByChooser = new boolean[1];
		SwingUtilities.invokeAndWait(() -> {
			promptUiState[0] = componentText(noConfirmation);
			promptUiState[1] = ((javax.swing.JDialog) noConfirmation).getRootPane().getDefaultButton().getText();
			promptOwnedByChooser[0] = noConfirmation.getOwner() == overwriteDialog
				&& baselineLabels.getString("baseline.overwriteTitle").equals(noConfirmation.getTitle());
		});
		assertTrue(promptOwnedByChooser[0], "The localized overwrite prompt must be owned by its chooser");
		assertTrue(promptUiState[0].contains(baselineLabels.getString("baseline.overwritePrompt")),
			"The confirmation must explain which operation is being confirmed");
		assertEquals(baselineLabels.getString("dialog.no"), promptUiState[1],
			"No must be the confirmation's default button");
		click(robot, findShowingButtonByText(noConfirmation,
			baselineLabels.getString("dialog.no")));
		GuiAcceptanceSupport.await(() -> !isShowingOnEdt(noConfirmation) && isShowingOnEdt(overwriteDialog),
			"No must leave the baseline chooser open");
		assertEquals(Snapshottable.BASELINE, overwriteDialog.getForm().getBaselineNumber(),
			"No must retain the selected baseline slot");
		assertFalse(overwriteDialog.getForm().isEntireProject(), "No must retain the selected task scope");
		assertTrue(overwriteDialog.getForm().isRollupToSummaryTasks(),
			"No must retain the selected summary roll-up option");
		assertEquals(originalBaselineStart, task.getBaselineStart(Snapshottable.BASELINE));
		assertEquals(originalBaselineValues, assignment.getBaselineValues(Snapshottable.BASELINE));
		assertEquals(currentAssignmentWork, assignment.getWork(null));
		assertEquals(eventCountBeforeConfirmation, baselineEventCount.get(), "No must not publish baseline events");
		assertEquals(0, undoEditCount.get(), "No must not publish an undo edit");
		assertEquals(undoBeforeConfirmation, project.getUndoController().canUndo(), "No must not add an Undo edit");
		assertEquals(dirtyBeforeConfirmation, project.needsSaving(), "No must not dirty the project");

		click(robot, findShowingButtonByText(overwriteDialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> isActiveDialogOwnedBy(overwriteDialog,
				baselineLabels.getString("baseline.overwriteTitle")),
			"The overwrite confirmation did not reopen after No");
		Dialog escapeConfirmation = activeDialogOwnedBy(overwriteDialog);
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !isShowingOnEdt(escapeConfirmation) && isShowingOnEdt(overwriteDialog),
			"Escape must leave the baseline chooser open");
		assertEquals(Snapshottable.BASELINE, overwriteDialog.getForm().getBaselineNumber(),
			"Escape must retain the selected baseline slot");
		assertFalse(overwriteDialog.getForm().isEntireProject(), "Escape must retain the selected task scope");
		assertTrue(overwriteDialog.getForm().isRollupToSummaryTasks(),
			"Escape must retain the selected summary roll-up option");
		assertEquals(originalBaselineStart, task.getBaselineStart(Snapshottable.BASELINE));
		assertEquals(originalBaselineValues, assignment.getBaselineValues(Snapshottable.BASELINE));
		assertEquals(currentAssignmentWork, assignment.getWork(null));
		assertEquals(eventCountBeforeConfirmation, baselineEventCount.get(), "Escape must not publish baseline events");
		assertEquals(0, undoEditCount.get(), "Escape must not publish an undo edit");
		assertEquals(undoBeforeConfirmation, project.getUndoController().canUndo(), "Escape must not add an Undo edit");
		assertEquals(dirtyBeforeConfirmation, project.needsSaving(), "Escape must not dirty the project");

		click(robot, findShowingButtonByText(overwriteDialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> isActiveDialogOwnedBy(overwriteDialog,
				baselineLabels.getString("baseline.overwriteTitle")),
			"The overwrite confirmation did not reopen after Escape");
		Dialog yesConfirmation = activeDialogOwnedBy(overwriteDialog);
		click(robot, findShowingButtonByText(yesConfirmation,
			baselineLabels.getString("dialog.yes")));
		GuiAcceptanceSupport.await(() -> !overwriteDialog.isShowing()
				&& task.getBaselineStart(Snapshottable.BASELINE) == overwrittenBaselineStart
				&& ((com.microproject.model.task.TaskSnapshot) summary.getSnapshot(Snapshottable.BASELINE))
					.captureBaselineProfiles(summary, Snapshottable.BASELINE).size() == 1
				&& baselineEventCount.get() == eventCountBeforeConfirmation + 1 && undoEditCount.get() == 1,
			"Save Baseline did not overwrite the task and roll its baseline up to the summary");
		project.removeScheduleListener(baselineListener);
		project.getUndoController().getEditSupport().removeEditListener(undoListener);
		assertEquals(eventCountBeforeConfirmation + 1, baselineEventCount.get(), "Yes must publish one baseline change");
		Assignment.BaselineValues overwrittenBaselineValues = assignment.getBaselineValues(Snapshottable.BASELINE);
		assertEquals(Long.valueOf(3L * day), overwrittenBaselineValues.work(),
			"Overwrite must capture the explicitly seeded three-day assignment work");
		assertEquals(20.0d, task.getBaselineCost(Snapshottable.BASELINE), 0.001d,
			"The overwritten leaf Baseline Cost includes its replacement Fixed Cost");
		assertEquals(25.0d, summary.getBaselineCost(Snapshottable.BASELINE), 0.001d,
			"The rolled-up summary includes descendant Baseline Cost and its own Fixed Cost once");
		assertEquals(1, ((com.microproject.model.task.TaskSnapshot) summary.getSnapshot(Snapshottable.BASELINE))
			.captureBaselineProfiles(summary, Snapshottable.BASELINE).size(),
			"The summary receives one detached child baseline profile");
		assertNotEquals(originalBaselineValues, overwrittenBaselineValues,
			"Overwrite must produce assignment baseline values distinct from the prior slot");

		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> task.getBaselineStart(Snapshottable.BASELINE) == originalBaselineStart
				&& ((com.microproject.model.task.TaskSnapshot) summary.getSnapshot(Snapshottable.BASELINE))
					.captureBaselineProfiles(summary, Snapshottable.BASELINE).size() == originalSummaryBaselineProfileCount
				&& originalBaselineValues.equals(assignment.getBaselineValues(Snapshottable.BASELINE)),
			"Undo did not restore the overwritten task and summary baseline snapshots");
		assertEquals(originalBaselineValues, assignment.getBaselineValues(Snapshottable.BASELINE));
		assertEquals(10.0d, task.getBaselineCost(Snapshottable.BASELINE), 0.001d,
			"Undo restores the leaf total Baseline Cost");
		assertEquals(15.0d, summary.getBaselineCost(Snapshottable.BASELINE), 0.001d,
			"Undo restores the summary total Baseline Cost without rolling Fixed Cost into its own field");
		assertEquals(overwrittenBaselineStart, task.getStart(), "Undo must preserve the current task schedule");
		assertEquals(currentAssignmentWork, assignment.getWork(null), "Undo must preserve current assignment work");
		ByteArrayOutputStream restoredSaved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, restoredSaved), "MPO save must accept the restored baseline");
		Project restoredReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(restoredSaved.toByteArray()));
		NormalTask restoredTask = (NormalTask) taskNamed(restoredReload, task.getName());
		assertEquals(originalBaselineStart, restoredTask.getBaselineStart(Snapshottable.BASELINE));
		assertEquals(10.0d, restoredTask.getBaselineCost(Snapshottable.BASELINE), 0.001d,
			"MPO reopen preserves the restored leaf total Baseline Cost");
		NormalTask restoredSummary = (NormalTask) taskNamed(restoredReload, summary.getName());
		assertEquals(originalSummaryBaselineProfileCount,
			((com.microproject.model.task.TaskSnapshot) restoredSummary.getSnapshot(Snapshottable.BASELINE))
				.captureBaselineProfiles(restoredSummary, Snapshottable.BASELINE).size(),
			"Undo snapshot MPO reload must restore the summary profile list");
		Assignment restoredAssignment = (Assignment) restoredTask.getAssignments().iterator().next();
		assertEquals(originalBaselineValues, restoredAssignment.getBaselineValues(Snapshottable.BASELINE));
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> task.getBaselineStart(Snapshottable.BASELINE) == overwrittenBaselineStart
				&& ((com.microproject.model.task.TaskSnapshot) summary.getSnapshot(Snapshottable.BASELINE))
					.captureBaselineProfiles(summary, Snapshottable.BASELINE).size() == 1
				&& overwrittenBaselineValues.equals(assignment.getBaselineValues(Snapshottable.BASELINE)),
			"Redo did not restore the replacement task and summary baseline snapshots");
		assertEquals(overwrittenBaselineValues, assignment.getBaselineValues(Snapshottable.BASELINE));
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, saved), "MPO save must accept the overwritten baseline");
		Project reloaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray()));
		NormalTask reloadedTask = (NormalTask) taskNamed(reloaded, task.getName());
		assertEquals(overwrittenBaselineStart, reloadedTask.getBaselineStart(Snapshottable.BASELINE),
			"MPO reopen must retain the replacement baseline");
		assertEquals(20.0d, reloadedTask.getBaselineCost(Snapshottable.BASELINE), 0.001d,
			"MPO reopen preserves the overwritten leaf total Baseline Cost");
		NormalTask reloadedSummary = (NormalTask) taskNamed(reloaded, summary.getName());
		assertEquals(25.0d, reloadedSummary.getBaselineCost(Snapshottable.BASELINE), 0.001d,
			"MPO reopen preserves the rolled-up summary total Baseline Cost");
		assertEquals(1, ((com.microproject.model.task.TaskSnapshot) reloadedSummary.getSnapshot(Snapshottable.BASELINE))
			.captureBaselineProfiles(reloadedSummary, Snapshottable.BASELINE).size(),
			"MPO reopen must retain the summary's detached rolled-up profile");
		Assignment reloadedAssignment = (Assignment) reloadedTask.getAssignments().iterator().next();
		assertEquals(overwrittenBaselineValues, reloadedAssignment.getBaselineValues(Snapshottable.BASELINE));
	}

	@Test
	void recaptureBaselineOneEntireProjectPreservesBaselineZeroAndCurrentValuesAcrossUndoRedoAndMpo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Baseline Robot coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		Project project = task.getOwningProject();
		long day = CalendarOption.getInstance().getMillisPerDay();
		Resource resource = project.getResourcePool().getResourceList().get(0);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
		task.setDuration(day);
		task.setFixedCost(10.0d);
		assignment.setWork(day, null);
		project.recalculate();
		project.saveCurrentToSnapshot(Snapshottable.BASELINE, true, null);
		long baselineZeroStart = task.getBaselineStart(Snapshottable.BASELINE);
		double baselineZeroWork = task.getBaselineWork(Snapshottable.BASELINE);
		double baselineZeroCost = task.getBaselineCost(Snapshottable.BASELINE);

		long baselineOneStart = project.getEffectiveWorkCalendar().add(task.getStart(), day, false);
		SwingUtilities.invokeAndWait(() -> {
			task.setStart(baselineOneStart);
			task.setFixedCost(20.0d);
			assignment.setWork(2L * day, null);
			project.recalculate();
		});
		project.saveCurrentToSnapshot(Snapshottable.BASELINE_1, true, null);
		long oldBaselineOneStart = task.getBaselineStart(Snapshottable.BASELINE_1);
		double oldBaselineOneWork = task.getBaselineWork(Snapshottable.BASELINE_1);
		double oldBaselineOneCost = task.getBaselineCost(Snapshottable.BASELINE_1);
		long recapturedStart = project.getEffectiveWorkCalendar().add(task.getStart(), day, false);
		SwingUtilities.invokeAndWait(() -> {
			task.setStart(recapturedStart);
			task.setFixedCost(35.0d);
			assignment.setWork(3L * day, null);
			project.recalculate();
		});
		long currentStart = task.getStart();
		long currentWork = task.getWork(null);
		double currentCost = task.getCost();
		project.recalculate();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"Baseline 1 recapture project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		click(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ProjectRibbonTask.title")));
		openBaselineDialog(robot, "RibbonSaveBaseline");
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
				.anyMatch(candidate -> candidate instanceof BaselineDialog && candidate.isShowing()),
			"Save Baseline dialog did not open for Baseline 1 recapture");
		BaselineDialog dialog = java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof BaselineDialog && candidate.isShowing())
			.map(BaselineDialog.class::cast).findFirst().orElseThrow();
		JComboBox<?> baselineSelector = UiComponentWalker.flatten(dialog).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast).findFirst().orElseThrow();
		GuiAcceptanceSupport.selectComboBoxItem(robot, baselineSelector, Snapshottable.BASELINE_1);
		AbstractButton entireProject = findShowingButtonByText(dialog, Messages.getString("Text.EntireProject"));
		click(robot, entireProject);
		assertEquals(Snapshottable.BASELINE_1.intValue(), baselineSelector.getSelectedIndex(),
			"Physical chooser selection must target Baseline 1");
		assertTrue(entireProject.isSelected(), "Physical scope selection must target Entire Project");
		ResourceBundle baselineLabels = ResourceBundle.getBundle("com.microproject.ui.dialog.usability");
		click(robot, findShowingButtonByText(dialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> isActiveDialogOwnedBy(dialog, baselineLabels.getString("baseline.overwriteTitle")),
			"Recapturing occupied Baseline 1 must show an overwrite confirmation");
		Dialog confirmation = activeDialogOwnedBy(dialog);
		String[] promptText = new String[1];
		SwingUtilities.invokeAndWait(() -> promptText[0] = componentText(confirmation));
		assertTrue(promptText[0].contains(baselineLabels.getString("baseline.overwritePrompt")),
			"Overwrite prompt must explain the confirmation");
		click(robot, findShowingButtonByText(confirmation, baselineLabels.getString("dialog.yes")));
		GuiAcceptanceSupport.await(() -> !dialog.isShowing()
				&& task.getBaselineStart(Snapshottable.BASELINE_1) == recapturedStart,
			"Confirmed Entire Project save did not recapture Baseline 1");
		assertEquals(baselineZeroStart, task.getBaselineStart(Snapshottable.BASELINE),
			"Recapturing Baseline 1 must leave Baseline 0 unchanged");
		assertEquals(baselineZeroWork, task.getBaselineWork(Snapshottable.BASELINE), 0.001d);
		assertEquals(baselineZeroCost, task.getBaselineCost(Snapshottable.BASELINE), 0.001d);
		double recapturedWork = task.getBaselineWork(Snapshottable.BASELINE_1);
		double recapturedCost = task.getBaselineCost(Snapshottable.BASELINE_1);
		assertEquals(3L * day, recapturedWork, 0.001d);
		assertEquals(35.0d, recapturedCost, 0.001d);
		assertEquals(currentStart, task.getStart(), "Saving Baseline 1 must not change the current start");
		assertEquals(currentWork, task.getWork(null), "Saving Baseline 1 must not change current work");
		assertEquals(currentCost, task.getCost(), 0.001d, "Saving Baseline 1 must not change current cost");

		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> task.getBaselineStart(Snapshottable.BASELINE_1) == oldBaselineOneStart,
			"Undo did not restore the previous Baseline 1");
		assertEquals(oldBaselineOneWork, task.getBaselineWork(Snapshottable.BASELINE_1), 0.001d);
		assertEquals(oldBaselineOneCost, task.getBaselineCost(Snapshottable.BASELINE_1), 0.001d);
		assertEquals(baselineZeroStart, task.getBaselineStart(Snapshottable.BASELINE));
		assertEquals(currentStart, task.getStart());
		assertEquals(currentWork, task.getWork(null));
		assertEquals(currentCost, task.getCost(), 0.001d);
		ByteArrayOutputStream undoSaved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(project, undoSaved), "MPO save must accept the undone Baseline 1 state");
		Project undoReload = importer.loadProject(new ByteArrayInputStream(undoSaved.toByteArray()));
		NormalTask undoReloadTask = taskNamed(undoReload, task.getName());
		assertEquals(baselineZeroStart, undoReloadTask.getBaselineStart(Snapshottable.BASELINE));
		assertEquals(baselineZeroWork, undoReloadTask.getBaselineWork(Snapshottable.BASELINE), 0.001d);
		assertEquals(baselineZeroCost, undoReloadTask.getBaselineCost(Snapshottable.BASELINE), 0.001d);
		assertEquals(oldBaselineOneStart, undoReloadTask.getBaselineStart(Snapshottable.BASELINE_1));
		assertEquals(oldBaselineOneWork, undoReloadTask.getBaselineWork(Snapshottable.BASELINE_1), 0.001d);
		assertEquals(oldBaselineOneCost, undoReloadTask.getBaselineCost(Snapshottable.BASELINE_1), 0.001d);
		assertEquals(currentStart, undoReloadTask.getStart());
		assertEquals(currentWork, undoReloadTask.getWork(null));
		assertEquals(currentCost, undoReloadTask.getCost(), 0.001d);

		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> task.getBaselineStart(Snapshottable.BASELINE_1) == recapturedStart,
			"Redo did not restore the recaptured Baseline 1");
		assertEquals(recapturedWork, task.getBaselineWork(Snapshottable.BASELINE_1), 0.001d);
		assertEquals(recapturedCost, task.getBaselineCost(Snapshottable.BASELINE_1), 0.001d);
		assertEquals(baselineZeroStart, task.getBaselineStart(Snapshottable.BASELINE));
		assertEquals(currentStart, task.getStart());
		assertEquals(currentWork, task.getWork(null));
		assertEquals(currentCost, task.getCost(), 0.001d);
		ByteArrayOutputStream redoSaved = new ByteArrayOutputStream();
		assertTrue(importer.saveProject(project, redoSaved), "MPO save must accept the redone Baseline 1 state");
		Project redoReload = importer.loadProject(new ByteArrayInputStream(redoSaved.toByteArray()));
		NormalTask redoReloadTask = taskNamed(redoReload, task.getName());
		assertEquals(baselineZeroStart, redoReloadTask.getBaselineStart(Snapshottable.BASELINE));
		assertEquals(baselineZeroWork, redoReloadTask.getBaselineWork(Snapshottable.BASELINE), 0.001d);
		assertEquals(baselineZeroCost, redoReloadTask.getBaselineCost(Snapshottable.BASELINE), 0.001d);
		assertEquals(recapturedStart, redoReloadTask.getBaselineStart(Snapshottable.BASELINE_1));
		assertEquals(recapturedWork, redoReloadTask.getBaselineWork(Snapshottable.BASELINE_1), 0.001d);
		assertEquals(recapturedCost, redoReloadTask.getBaselineCost(Snapshottable.BASELINE_1), 0.001d);
		assertEquals(currentStart, redoReloadTask.getStart());
		assertEquals(currentWork, redoReloadTask.getWork(null));
		assertEquals(currentCost, redoReloadTask.getCost(), 0.001d);
	}

	/**
	 * Selected Tasks Save Baseline into a numbered slot, physical route.
	 * Source (document-derived compatibility decision): Microsoft "Set and save a baseline in Project"
	 * https://support.microsoft.com/en-us/project/set-and-save-a-baseline-in-project
	 * lists Baseline through Baseline 10 and the "Selected tasks" scope; only the selected tasks
	 * receive the saved Start/Finish/Duration/Work/Cost in that slot.
	 */
	@Test
	void recaptureBaselineOneSelectedTasksPreservesUnselectedAndBaselineZeroAcrossUndoRedoAndMpo() throws Exception {
		runSelectedTasksBaselineJourney(Snapshottable.BASELINE_1, false, true);
	}

	@Test
	void saveBaselineTwoSelectedTasksIntoEmptySlotPreservesOthersAcrossUndoRedoAndMpo() throws Exception {
		runSelectedTasksBaselineJourney(Snapshottable.BASELINE_2, false, false);
	}

	@Test
	void saveBaselineTenSelectedTasksIntoEmptySlotPreservesOthersAcrossUndoRedoAndMpo() throws Exception {
		runSelectedTasksBaselineJourney(Snapshottable.BASELINE_10, false, false);
	}

	/**
	 * Selected Tasks Clear Baseline for a numbered slot, physical route.
	 * Source (document-derived compatibility decision): Microsoft "Clear a baseline"
	 * https://support.microsoft.com/en-us/project/clear-a-baseline
	 * clears the chosen baseline for the selected tasks only; current values are untouched.
	 */
	@Test
	void clearBaselineTenSelectedTasksPreservesOthersAcrossUndoRedoAndMpo() throws Exception {
		runSelectedTasksBaselineJourney(Snapshottable.BASELINE_10, true, true);
	}

	private record BaselineSlotState(boolean present, long start, long finish, long duration, double work,
			double cost, Object assignmentValues) {
		static BaselineSlotState capture(NormalTask task, Integer slot) {
			Assignment assignment = (Assignment) task.getAssignments().iterator().next();
			if (task.getSnapshot(slot) == null) {
				return new BaselineSlotState(false, 0L, 0L, 0L, 0d, 0d, assignment.getBaselineValues(slot));
			}
			return new BaselineSlotState(true, task.getBaselineStart(slot), task.getBaselineFinish(slot),
				com.microproject.datatype.Duration.millis(task.getBaselineDuration(slot)), task.getBaselineWork(slot), task.getBaselineCost(slot),
				assignment.getBaselineValues(slot));
		}
	}

	private static java.util.Map<Integer, BaselineSlotState> captureBaselineSlots(NormalTask task, Integer... slots) {
		java.util.Map<Integer, BaselineSlotState> states = new java.util.LinkedHashMap<>();
		for (Integer slot : slots) states.put(slot, BaselineSlotState.capture(task, slot));
		return states;
	}

	private static void assertBaselineSlots(String message, java.util.Map<Integer, BaselineSlotState> expected,
			java.util.Map<Integer, BaselineSlotState> actual) {
		assertEquals(expected.keySet(), actual.keySet(), message);
		for (Integer slot : expected.keySet()) {
			BaselineSlotState e = expected.get(slot);
			BaselineSlotState a = actual.get(slot);
			String where = message + " (slot " + slot + ")";
			assertEquals(e.present(), a.present(), where + " presence");
			assertEquals(e.start(), a.start(), where + " start");
			assertEquals(e.finish(), a.finish(), where + " finish");
			assertEquals(e.duration(), a.duration(), where + " duration");
			assertEquals(e.work(), a.work(), 0.001d, where + " work");
			assertEquals(e.cost(), a.cost(), 0.001d, where + " cost");
			assertEquals(e.assignmentValues(), a.assignmentValues(), where + " assignment baseline values");
		}
	}

	/**
	 * One physical journey for Selected Tasks Save/Clear Baseline in {@code slot}: ribbon Project tab,
	 * Set/Clear Baseline dialog, slot combo and Selected Tasks radio driven by Robot, then one Ctrl+Z,
	 * one Ctrl+Y and MPO save/reload after each. Only the selected task's {@code slot} may change;
	 * Baseline 0, Baseline 1, the other slots and the unselected task must stay identical, and current
	 * values must never change.
	 */
	private void runSelectedTasksBaselineJourney(Integer slot, boolean clear, boolean occupied) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Baseline Robot coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask selected = createTask();
		Project project = selected.getOwningProject();
		NormalTask other = project.createScriptedTask();
		other.setName("Baseline " + slot + " unselected peer");
		long day = CalendarOption.getInstance().getMillisPerDay();
		Resource resource = project.getResourcePool().createScriptedResource();
		Assignment selectedAssignment = AssignmentService.getInstance().newAssignment(selected, resource, 1.0d, 0L, this);
		Assignment otherAssignment = AssignmentService.getInstance().newAssignment(other, resource, 1.0d, 0L, this);
		SwingUtilities.invokeAndWait(() -> {
			selected.setDuration(day);
			other.setDuration(day);
			selected.setFixedCost(10.0d);
			other.setFixedCost(70.0d);
			selectedAssignment.setWork(day, null);
			otherAssignment.setWork(day, null);
			project.recalculate();
		});
		project.saveCurrentToSnapshot(Snapshottable.BASELINE, true, null);
		shiftBothStarts(project, selected, other, day, 1L, 2L);
		project.saveCurrentToSnapshot(Snapshottable.BASELINE_1, true, null);
		if (occupied && !slot.equals(Snapshottable.BASELINE_1)) {
			shiftBothStarts(project, selected, other, day, 1L, 1L);
			project.saveCurrentToSnapshot(slot, true, null);
		}
		// Current values diverge from every stored slot for both tasks, so a leaked scope would be visible.
		shiftBothStarts(project, selected, other, day, 1L, 1L);
		SwingUtilities.invokeAndWait(() -> {
			selected.setFixedCost(35.0d);
			selectedAssignment.setWork(3L * day, null);
			project.recalculate();
		});
		long currentStart = selected.getStart();
		long currentFinish = selected.getEnd();
		long currentDuration = selected.getCurrentSchedule().getRawDuration();
		long currentWork = selected.getWork(null);
		double currentCost = selected.getCost();
		long otherCurrentStart = other.getStart();
		Integer[] tracked = {Snapshottable.BASELINE, Snapshottable.BASELINE_1, Snapshottable.BASELINE_2,
			Snapshottable.BASELINE_10};
		java.util.Map<Integer, BaselineSlotState> selectedBefore = captureBaselineSlots(selected, tracked);
		java.util.Map<Integer, BaselineSlotState> otherBefore = captureBaselineSlots(other, tracked);
		assertEquals(occupied, selectedBefore.get(slot).present(), "Fixture slot occupancy must match the journey");

		showProject(project);
		// Exercise the collapsed Project > Schedule popup without changing desktop resolution.
		SwingUtilities.invokeAndWait(() -> window.setSize(900, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"Selected-task Baseline " + slot + " project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		click(robot, cellOnScreen(sheet, rowForTask(sheet, selected), nameColumn(sheet)));
		click(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ProjectRibbonTask.title")));
		openBaselineDialog(robot, clear ? "RibbonClearBaseline" : "RibbonSaveBaseline");
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
				.anyMatch(candidate -> candidate instanceof BaselineDialog && candidate.isShowing()),
			"Baseline dialog did not open for selected-task journey");
		BaselineDialog dialog = java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof BaselineDialog && candidate.isShowing())
			.map(BaselineDialog.class::cast).findFirst().orElseThrow();
		JComboBox<?> baselineSelector = UiComponentWalker.flatten(dialog).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast).findFirst().orElseThrow();
		GuiAcceptanceSupport.selectComboBoxItem(robot, baselineSelector, slot);
		AbstractButton selectedTasks = findShowingButtonByText(dialog, Messages.getString("Text.SelectedTasks"));
		click(robot, selectedTasks);
		assertEquals(slot.intValue(), baselineSelector.getSelectedIndex(),
			"Physical chooser selection must target Baseline " + slot);
		assertTrue(selectedTasks.isSelected(), "Physical scope selection must target Selected Tasks");
		ResourceBundle labels = ResourceBundle.getBundle("com.microproject.ui.dialog.usability");
		click(robot, findShowingButtonByText(dialog, Messages.getString("ButtonText.OK")));
		if (!clear && occupied) {
			GuiAcceptanceSupport.await(() -> isActiveDialogOwnedBy(dialog, labels.getString("baseline.overwriteTitle")),
				"Overwriting occupied Baseline " + slot + " must ask for confirmation");
			click(robot, findShowingButtonByText(activeDialogOwnedBy(dialog), labels.getString("dialog.yes")));
		}
		java.util.Map<Integer, BaselineSlotState> selectedAfter = new java.util.LinkedHashMap<>(selectedBefore);
		if (clear) {
			GuiAcceptanceSupport.await(() -> !dialog.isShowing() && selected.getSnapshot(slot) == null,
				"Selected Tasks clear did not remove the selected task's Baseline " + slot);
			selectedAfter.put(slot, BaselineSlotState.capture(selected, slot));
			assertFalse(selectedAfter.get(slot).present());
			assertNull(selectedAfter.get(slot).assignmentValues(), "Clear must remove assignment Baseline values");
		} else {
			GuiAcceptanceSupport.await(() -> !dialog.isShowing() && selected.getSnapshot(slot) != null
					&& selected.getBaselineStart(slot) == currentStart,
				"Selected Tasks save did not capture the selected task into Baseline " + slot);
			BaselineSlotState saved = BaselineSlotState.capture(selected, slot);
			assertEquals(currentFinish, saved.finish(), "Saved baseline finish must equal the current finish");
			// Duration unit bits are a display attribute that MPO reload normalizes; compare the millisecond value.
			assertEquals(com.microproject.datatype.Duration.millis(currentDuration), saved.duration(), "Saved baseline duration must equal the current duration");
			assertEquals((double) currentWork, saved.work(), 0.001d, "Saved baseline work must equal the current work");
			assertEquals(currentCost, saved.cost(), 0.001d, "Saved baseline cost must equal the current cost");
			assertNotNull(saved.assignmentValues(), "Saved baseline must include the selected assignment values");
			selectedAfter.put(slot, saved);
		}
		Runnable assertLive = () -> {
			assertBaselineSlots("Selected task", selectedAfter, captureBaselineSlots(selected, tracked));
			assertBaselineSlots("Unselected task", otherBefore, captureBaselineSlots(other, tracked));
			assertEquals(currentStart, selected.getStart(), "Baseline command must not change the current start");
			assertEquals(currentWork, selected.getWork(null), "Baseline command must not change current work");
			assertEquals(currentCost, selected.getCost(), 0.001d, "Baseline command must not change current cost");
			assertEquals(otherCurrentStart, other.getStart(), "Baseline command must not touch the unselected task");
		};
		assertLive.run();
		assertReloadedBaselines("post-command", project, selected, other, tracked, selectedAfter, otherBefore, currentStart);

		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> (selected.getSnapshot(slot) != null) == occupied
				&& (!occupied || selected.getBaselineStart(slot) == selectedBefore.get(slot).start()),
			"Undo did not restore the selected task's Baseline " + slot);
		assertBaselineSlots("Undo selected task", selectedBefore, captureBaselineSlots(selected, tracked));
		assertBaselineSlots("Undo unselected task", otherBefore, captureBaselineSlots(other, tracked));
		assertEquals(currentStart, selected.getStart());
		assertEquals(currentWork, selected.getWork(null));
		assertReloadedBaselines("undone", project, selected, other, tracked, selectedBefore, otherBefore, currentStart);

		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> clear ? selected.getSnapshot(slot) == null
				: selected.getSnapshot(slot) != null && selected.getBaselineStart(slot) == currentStart,
			"Redo did not reapply the selected task's Baseline " + slot + " change");
		assertLive.run();
		assertReloadedBaselines("redone", project, selected, other, tracked, selectedAfter, otherBefore, currentStart);
	}

	private static void assertReloadedBaselines(String stage, Project project, NormalTask selected, NormalTask other,
			Integer[] tracked, java.util.Map<Integer, BaselineSlotState> expectedSelected,
			java.util.Map<Integer, BaselineSlotState> expectedOther, long currentStart) throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		assertTrue(importer.saveProject(project, bytes), "MPO save must accept the " + stage + " state");
		Project reloaded = importer.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		assertBaselineSlots(stage + " reloaded selected task", expectedSelected,
			captureBaselineSlots(taskNamed(reloaded, selected.getName()), tracked));
		assertBaselineSlots(stage + " reloaded unselected task", expectedOther,
			captureBaselineSlots(taskNamed(reloaded, other.getName()), tracked));
		assertEquals(currentStart, taskNamed(reloaded, selected.getName()).getStart());
	}

	private static void shiftBothStarts(Project project, NormalTask selected, NormalTask other, long day,
			long selectedDays, long otherDays) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			selected.setStart(project.getEffectiveWorkCalendar().add(selected.getStart(), selectedDays * day, false));
			other.setStart(project.getEffectiveWorkCalendar().add(other.getStart(), otherDays * day, false));
			project.recalculate();
		});
	}

	@Test
	void clearBaselineRibbonRouteUndoRedoAndMpoRoundTripPreserveCurrentValues() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Clear Baseline Robot coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		Project project = task.getOwningProject();
		long day = CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(day);
		task.setFixedCost(125.0d);
		Resource resource = project.getResourcePool().createScriptedResource();
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0d, 0L, this);
		assignment.setWork(2L * day, null);
		project.recalculate();
		project.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE), true, null);
		assertNotNull(task.getSnapshot(Snapshottable.BASELINE), "Fixture must have a whole-project Baseline");
		Assignment.BaselineValues savedAssignmentBaseline = assignment.getBaselineValues(Snapshottable.BASELINE);
		assertNotNull(savedAssignmentBaseline, "Fixture must include assignment Baseline values");
		long currentStart = task.getStart();
		long currentFinish = task.getEnd();
		long currentDuration = task.getDuration();
		long currentWork = task.getWork(null);
		double currentCost = task.getCost();
		long currentAssignmentWork = assignment.getWork(null);
		double currentAssignmentCost = assignment.getCost();

		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null,
			"Clear Baseline project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton projectTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ProjectRibbonTask.title"));
		click(robot, projectTab);
		openBaselineDialog(robot, "RibbonClearBaseline");
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
				.anyMatch(candidate -> candidate instanceof BaselineDialog && candidate.isShowing()),
			"Clear Baseline chooser did not open");
		BaselineDialog dialog = java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof BaselineDialog && candidate.isShowing())
			.map(BaselineDialog.class::cast).findFirst().orElseThrow();
		assertEquals(Snapshottable.BASELINE, dialog.getForm().getBaselineNumber(),
			"Clear Baseline chooser must default to Baseline slot 0");
		assertTrue(dialog.getForm().isEntireProject(), "Clear Baseline chooser must default to Entire Project");
		assertTrue(findShowingButtonByText(dialog, Messages.getString("Text.EntireProject")).isSelected(),
			"Entire Project must be visibly selected in the Clear Baseline chooser");
		click(robot, findShowingButtonByText(dialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> !dialog.isShowing() && task.getSnapshot(Snapshottable.BASELINE) == null,
			"Clear Baseline did not close the chooser and remove the whole-project Baseline");
		assertNull(assignment.getBaselineValues(Snapshottable.BASELINE), "Clear must remove assignment Baseline values");
		assertCurrentTaskValues(task, assignment, currentStart, currentFinish, currentDuration, currentWork,
			currentCost, currentAssignmentWork, currentAssignmentCost);

		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> task.getSnapshot(Snapshottable.BASELINE) != null
				&& savedAssignmentBaseline.equals(assignment.getBaselineValues(Snapshottable.BASELINE)),
			"Undo did not restore task and assignment Baseline values");
		assertCurrentTaskValues(task, assignment, currentStart, currentFinish, currentDuration, currentWork,
			currentCost, currentAssignmentWork, currentAssignmentCost);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> task.getSnapshot(Snapshottable.BASELINE) == null
				&& assignment.getBaselineValues(Snapshottable.BASELINE) == null,
			"Redo did not clear task and assignment Baseline values");
		assertCurrentTaskValues(task, assignment, currentStart, currentFinish, currentDuration, currentWork,
			currentCost, currentAssignmentWork, currentAssignmentCost);

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(project, saved), "MPO save must accept the cleared Baseline state");
		Project reloaded = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		NormalTask reloadedTask = (NormalTask) taskNamed(reloaded, task.getName());
		assertNull(reloadedTask.getSnapshot(Snapshottable.BASELINE), "MPO reopen must retain the cleared Baseline slot");
		Assignment reloadedAssignment = (Assignment) reloadedTask.getAssignments().iterator().next();
		assertNull(reloadedAssignment.getBaselineValues(Snapshottable.BASELINE),
			"MPO reopen must retain the cleared assignment Baseline slot");
		assertCurrentTaskValues(reloadedTask, reloadedAssignment, currentStart, currentFinish, currentDuration,
			currentWork, currentCost, currentAssignmentWork, currentAssignmentCost);
	}

	private static void assertCurrentTaskValues(NormalTask task, Assignment assignment, long start, long finish,
		long duration, long work, double cost, long assignmentWork, double assignmentCost) {
		assertEquals(start, task.getStart(), "Clear Baseline must preserve the current task start");
		assertEquals(finish, task.getEnd(), "Clear Baseline must preserve the current task finish");
		assertEquals(duration, task.getDuration(), "Clear Baseline must preserve the current task duration");
		assertEquals(work, task.getWork(null), "Clear Baseline must preserve current task work");
		assertEquals(cost, task.getCost(), 0.001d, "Clear Baseline must preserve current task cost");
		assertEquals(assignmentWork, assignment.getWork(null), "Clear Baseline must preserve current assignment work");
		assertEquals(assignmentCost, assignment.getCost(), 0.001d, "Clear Baseline must preserve current assignment cost");
	}

	private void runProgressPhysicalRoute(String routeName, TaskModeRoute route,
			java.util.function.BooleanSupplier after, java.util.function.BooleanSupplier before, String commandId) throws Exception {
		runProgressPhysicalRoute(routeName, route, after, before, commandId, true);
	}

	private void runProgressPhysicalRoute(String routeName, TaskModeRoute route,
			java.util.function.BooleanSupplier after, java.util.function.BooleanSupplier viewAfter,
			java.util.function.BooleanSupplier before, String commandId) throws Exception {
		runProgressPhysicalRoute(routeName, route, after, viewAfter, before, commandId, true);
	}

	private void runProgressPhysicalRoute(String routeName, TaskModeRoute route,
			java.util.function.BooleanSupplier after, java.util.function.BooleanSupplier before, String commandId,
			boolean selectTask) throws Exception {
		runProgressPhysicalRoute(routeName, route, after, () -> true, before, commandId, selectTask);
	}

	private void runProgressPhysicalRoute(String routeName, TaskModeRoute route,
			java.util.function.BooleanSupplier after, java.util.function.BooleanSupplier viewAfter,
			java.util.function.BooleanSupplier before, String commandId, boolean selectTask) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for progress Robot coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		progressTask = createTask();
		progressProject = progressTask.getOwningProject();
		if (commandId.equals("StatusDate")) progressProject.setStatusDate(1L);
		initialStatusDate = progressProject.getStatusDate();
		if (commandId.equals("MarkOnTrack")) progressTask.setImportedPercentComplete(0.5D);
		initialPercentComplete = progressTask.getPercentComplete();
		showProject(progressProject);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null, routeName + " project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		if (selectTask) click(robot, cellOnScreen(sheet, rowForTask(sheet, progressTask), nameColumn(sheet)));
		else SwingUtilities.invokeAndWait(sheet::clearSelection);
		AbstractButton progressTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString(commandId.equals("MarkOnTrack") ? "TaskRibbonTask.title" : "ProjectRibbonTask.title"));
		clickAndAwaitSelected(robot, progressTab, routeName + " ribbon tab did not become selected");
		SwingUtilities.invokeAndWait(() -> { });
		TaskModeContext context = new TaskModeContext(robot, sheet,
				cellOnScreen(sheet, rowForTask(sheet, progressTask), nameColumn(sheet)), progressTask);
		if (!selectTask) {
			assertEquals(0, sheet.getSelectedRows().length, "No-selection fixture must have no selected task rows");
			route.run(context);
			assertTrue(after.getAsBoolean(), "Disabled Mark on Track must preserve task progress");
			return;
		}
		GuiCommandAcceptanceFixture.verifyMutation(commandId, () -> route.run(context),
			() -> manager.getCurrentFrame().getLastTaskCommandResult(), after,
			() -> rowForTask(sheet, progressTask) >= 0 && viewAfter.getAsBoolean(),
			() -> { press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z); return null; }, before,
			() -> { press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y); return null; }, after,
			() -> {
				ByteArrayOutputStream saved = new ByteArrayOutputStream();
				if (!new MpoFileImporter().saveProject(progressProject, saved)) return false;
				Project reloaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray()));
				return commandId.equals("StatusDate") ? reloaded.isStatusDateSet() == progressProject.isStatusDateSet()
						&& (!reloaded.isStatusDateSet() || reloaded.getStatusDate() == progressProject.getStatusDate())
						: Double.compare(taskNamed(reloaded, progressTask.getName()).getPercentComplete(), initialPercentComplete) != 0;
			});
	}

	private void chooseStatusDateNotSet(Robot robot) throws Exception {
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
				.anyMatch(candidate -> candidate instanceof StatusDateDialog && candidate.isShowing()),
				"Status Date dialog did not open");
		StatusDateDialog dialog = java.util.Arrays.stream(Window.getWindows())
				.filter(candidate -> candidate instanceof StatusDateDialog && candidate.isShowing())
				.map(StatusDateDialog.class::cast).findFirst().orElseThrow();
		JCheckBox notSet = (JCheckBox) UiComponentWalker.flatten(dialog).stream()
				.filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast)
				.filter(JCheckBox::isShowing).findFirst().orElseThrow();
		click(robot, notSet);
		click(robot, findShowingButtonByText(dialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Status Date dialog did not close");
	}

	@FunctionalInterface
	private interface TaskModeRoute { Void run(TaskModeContext context) throws Exception; }

	private record TaskModeContext(Robot robot, SpreadSheet sheet, Rectangle cell, NormalTask task) {}

	@Test
	void automaticTaskModeShortcutRoundTripsThroughUndoAndMpo() throws Exception {
		runTaskModePhysicalRoute("automatic shortcut", false, context -> {
			GuiPhysicalRouteAdapter.assertRootPaneBinding(window.getRootPane(),
				javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_A, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
				"TaskModeAutomatic");
			press(context.robot(), KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_A);
			return null;
		});
	}

	private void runTaskModePhysicalRoute(String routeName, TaskModeRoute route) throws Exception {
		runTaskModePhysicalRoute(routeName, true, route);
	}

	private void runTaskModePhysicalRoute(String routeName, boolean manual, TaskModeRoute route) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Task Mode Robot coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		task.setManuallyScheduled(!manual);
		Project project = task.getOwningProject();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
				routeName + " Task Mode project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		Rectangle cell = cellOnScreen(sheet, rowForTask(sheet, task), nameColumn(sheet));
		click(robot, cell);
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == rowForTask(sheet, task),
				"Task Mode selection was not established");
		GuiCommandAcceptanceFixture.verifyMutation(manual ? "TaskModeManual" : "TaskModeAutomatic", () -> route.run(new TaskModeContext(robot, sheet, cell, task)),
			() -> manager.getCurrentFrame().getLastTaskCommandResult(), () -> task.isManuallyScheduled() == manual,
			() -> rowForTask(sheet, task) >= 0, () -> { press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z); return null; },
			() -> task.isManuallyScheduled() != manual, () -> { press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y); return null; },
			() -> task.isManuallyScheduled() == manual, () -> {
				ByteArrayOutputStream saved = new ByteArrayOutputStream();
				if (!new MpoFileImporter().saveProject(project, saved)) return false;
				Project reloaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray()));
				return taskNamed(reloaded, task.getName()).isManuallyScheduled() == manual;
			});
	}

	@Test
	void copyCutPasteThroughRibbonUseTheSharedEditPipeline() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask source = createTask();
		Project project = source.getOwningProject();
		NormalTask target = project.createScriptedTask();
		target.setName("Ribbon paste target");
		project.recalculate();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null, "edit test project did not become visible");
		beginCommandDiagnosticCapture();
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		click(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("TaskRibbonTask.title")));
		// Selecting a ribbon tab can rebuild the active spreadsheet; capture the
		// current view after the rebuild before exercising physical clipboard routes.
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		Point sourceRowHeaderPoint = rowHeaderTargetOnScreen(sheet.getRowHeader(), rowForTask(sheet, source), false).screenPoint();
		click(robot, new Rectangle(sourceRowHeaderPoint.x, sourceRowHeaderPoint.y, 1, 1));
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == rowForTask(sheet, source)
			&& sheet.isRowHeaderSelectionActive(),
			"source task row header selection was lost after switching to the Task ribbon tab");
		AbstractButton copy = findShowingButtonByCommand("RibbonCopy");
		GuiAcceptanceSupport.await(copy::isEnabled, "Copy remained disabled after selecting source task");
		click(robot, copy);
		dismissTaskRibbonOverflow(robot, copy,
			() -> sheet.getSelectedRow() == rowForTask(sheet, source) && sheet.isRowHeaderSelectionActive(),
			"the physical Copy must preserve its selected source row");
		click(robot, cellOnScreen(sheet, rowForTask(sheet, target), nameColumn(sheet)));
		// Paste Insert is intentionally popup-only in the ribbon shell.  Exercise
		// its real physical route as part of the same clipboard fixture so every
		// routed CommandId has Robot evidence.
		Rectangle targetCell = cellOnScreen(sheet, rowForTask(sheet, target), nameColumn(sheet));
		List<String> orderBeforePasteInsert = taskOrder(project);
		List<Long> taskIdsBeforePasteInsert = taskIds(project);
		List<Task> taskReferencesBeforePasteInsert = List.copyOf(project.getTaskList());
		int taskCountBeforePasteInsert = project.getTaskList().size();
		rightClick(robot, targetCell);
		SpreadSheetPopupMenu popup = sheet.getPopup();
		GuiAcceptanceSupport.await(() -> popup != null && popup.isVisible(),
			"physical right click did not show the paste popup");
		JMenuItem pasteInsert = popupItem(popup, "popup." + com.microproject.ui.menu.MenuActionConstants.ACTION_PASTE_INSERT);
		GuiAcceptanceSupport.await(pasteInsert::isEnabled, "Paste Insert remained disabled after Copy");
		int pasteInsertDiagnosticStart = diagnosticMessages.size();
		click(robot, pasteInsert);
		GuiAcceptanceSupport.await(() -> manager.getLastRibbonCommandResult() != null
			&& "PasteInsert".equals(manager.getLastRibbonCommandResult().commandId()),
			"physical Paste Insert did not reach the canonical CommandId route");
		GuiAcceptanceSupport.await(() -> manager.getLastRibbonCommandResult().selectedTaskIds().equals(List.of(target.getUniqueId()))
			&& manager.getLastRibbonCommandResult().affectedTaskIds().size() == 1
			&& manager.getCurrentFrame().getTopViewId().equals(manager.getLastRibbonCommandResult().activeViewId()),
			"physical Paste Insert did not publish selected/affected task IDs and active view: "
				+ manager.getLastRibbonCommandResult());
		assertEquals(1, diagnosticMessages.stream().skip(pasteInsertDiagnosticStart)
			.filter(message -> message.startsWith("UI_COMMAND_RESULT id=PasteInsert ")).count(),
			"physical Paste Insert must emit exactly one semantic command result");
		GuiAcceptanceSupport.await(() -> project.getTaskList().size() == taskCountBeforePasteInsert + 1,
			"Paste Insert did not add exactly one task row");
		List<NormalTask> insertedTasks = project.getTaskList().stream()
			.filter(candidate -> taskReferencesBeforePasteInsert.stream().noneMatch(previous -> previous == candidate))
			.map(NormalTask.class::cast).toList();
		assertEquals(1, insertedTasks.size(), "Paste Insert must add exactly one new task identity");
		NormalTask insertedTask = insertedTasks.getFirst();
		assertEquals(List.of(target.getUniqueId()), manager.getLastRibbonCommandResult().selectedTaskIds());
		assertEquals(List.of(insertedTask.getUniqueId()), manager.getLastRibbonCommandResult().affectedTaskIds());
		List<String> expectedInsertedOrder = new ArrayList<>(orderBeforePasteInsert);
		int targetOrderIndex = expectedInsertedOrder.indexOf(target.getName());
		assertTrue(targetOrderIndex >= 0, "Paste Insert anchor must remain in the project order");
		expectedInsertedOrder.add(targetOrderIndex, source.getName());
		assertEquals(expectedInsertedOrder, taskOrder(project),
			"Paste Insert must place the copied task immediately before the selected target");
		Gantt gantt = manager.getCurrentFrame().getGanttView().getGantt();
		GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, insertedTask)
			&& isTaskVisibleInGantt(gantt, insertedTask),
			"Paste Insert task did not appear in both rendered task views");
		int insertedSheetRow = rowForTask(sheet, insertedTask);
		int insertedGanttRow = gantt.getCache().getVisibleNodes().getProjectionIndex()
			.rowForNode((GraphicNode) sheet.getCache().getGraphicNode(
				((CommonSpreadSheetModel) sheet.getModel()).getNode(insertedSheetRow).getNode()));
		assertEquals(insertedSheetRow, insertedGanttRow,
			"Paste Insert task must occupy the matching rendered spreadsheet and Gantt row");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> taskIds(project).equals(taskIdsBeforePasteInsert)
			&& taskOrder(project).equals(orderBeforePasteInsert)
			&& sameTaskIdentities(taskReferencesBeforePasteInsert, project.getTaskList()),
			"one physical Ctrl+Z did not restore the exact pre-insert model state");
		try {
			GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, insertedTask),
				"spreadsheet did not remove the pasted task after Undo");
		} catch (AssertionError failure) {
			SpreadSheet currentSheet = manager.getCurrentFrame().getActiveSpreadSheet();
			throw new AssertionError("spreadsheet retained the undone task; capturedSheetRow="
				+ rowForTask(sheet, insertedTask) + ", activeSheetRow=" + rowForTask(currentSheet, insertedTask)
				+ ", capturedSheetRows=" + sheet.getRowCount() + ", activeSheetRows=" + currentSheet.getRowCount()
				+ ", modelSearch=" + project.getTaskModel().search(insertedTask)
				+ ", hierarchyContainsInsertedIdentity=" + projectHierarchyContainsTask(project, insertedTask)
				+ ", taskListContainsInsertedIdentity=" + containsTaskIdentity(project, insertedTask)
				+ ", capturedAndActiveSame=" + (sheet == currentSheet), failure);
		}
		GuiAcceptanceSupport.await(() -> !isTaskVisibleInGantt(gantt, insertedTask),
			"Gantt did not remove the pasted task after Undo");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> taskIds(project).size() == taskCountBeforePasteInsert + 1
			&& taskIds(project).contains(insertedTask.getId())
			&& containsTaskIdentity(project, insertedTask)
			&& taskOrder(project).equals(expectedInsertedOrder)
			&& isTaskVisible(sheet, insertedTask) && isTaskVisibleInGantt(gantt, insertedTask),
			"one physical Ctrl+Y did not restore the inserted task in both views");
		ByteArrayOutputStream pastedInsertSnapshot = new ByteArrayOutputStream();
		MpoFileImporter mpoImporter = new MpoFileImporter();
		assertTrue(mpoImporter.saveProject(project, pastedInsertSnapshot), "MPO save rejected Paste Insert state");
		Project pastedInsertReload = mpoImporter.loadProject(new ByteArrayInputStream(pastedInsertSnapshot.toByteArray()));
		assertEquals(expectedInsertedOrder, taskOrder(pastedInsertReload),
			"MPO reload must preserve Paste Insert task count and order");

		click(robot, cellOnScreen(sheet, rowForTask(sheet, target), nameColumn(sheet)));
		AbstractButton paste = findShowingButtonByCommand("RibbonPaste");
		GuiAcceptanceSupport.await(paste::isEnabled, "Paste remained disabled after Copy");
		List<Task> taskReferencesBeforePaste = List.copyOf(project.getTaskList());
		int pasteDiagnosticStart = diagnosticMessages.size();
		click(robot, paste);
		assertEquals("Paste", manager.getLastRibbonCommandResult().commandId(),
			"physical Paste must use the canonical ribbon command dispatcher");
		List<NormalTask> pastedTasks = project.getTaskList().stream()
			.filter(candidate -> taskReferencesBeforePaste.stream().noneMatch(previous -> previous == candidate))
			.map(NormalTask.class::cast).toList();
		assertFalse(pastedTasks.isEmpty(), "physical Paste must add task identities");
		assertEquals(List.of(target.getUniqueId()), manager.getLastRibbonCommandResult().selectedTaskIds());
		assertEquals(pastedTasks.stream().map(NormalTask::getUniqueId).toList(),
			manager.getLastRibbonCommandResult().affectedTaskIds());
		assertEquals(manager.getCurrentFrame().getTopViewId(), manager.getLastRibbonCommandResult().activeViewId());
		assertEquals(1, diagnosticMessages.stream().skip(pasteDiagnosticStart)
			.filter(message -> message.startsWith("UI_COMMAND_RESULT id=Paste ")).count(),
			"physical Paste must emit exactly one semantic command result");

		click(robot, cellOnScreen(sheet, rowForTask(sheet, source), nameColumn(sheet)));
		AbstractButton cut = findShowingButtonByCommand("RibbonCut");
		GuiAcceptanceSupport.await(cut::isEnabled, "Cut remained disabled after selecting source task");
		click(robot, cut);
		// A desktop clipboard provider may defer or reject exportDone; assert the
		// physical Action remains wired and leave model commit coverage to a real
		// clipboard-enabled environment.
		assertEquals("Cut", manager.getLastRibbonCommandResult().commandId(),
			"physical Cut must use the canonical ribbon command dispatcher");
	}

	private static double guiScale() {
		try {
			String configured = System.getProperty("sun.java2d.uiScale");
			if (configured != null)
				return Double.parseDouble(configured);
		} catch (NumberFormatException ignored) {
			// Fall through to the active device transform.
		}
		return GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
			.getDefaultConfiguration().getDefaultTransform().getScaleX();
	}

	@Test
	void mutationCommandsAreDisabledWithoutTaskSelection() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask task = createTask();
		showProject(task.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setExtendedState(java.awt.Frame.MAXIMIZED_BOTH));
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"no-selection test project did not become visible");
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		SwingUtilities.invokeAndWait(sheet::clearSelection);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).isEmpty(),
			"test fixture did not reach the no-selection state");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab");
		GuiAcceptanceSupport.await(taskTab::isSelected, "Robot click did not select the Task ribbon tab");
		assertFalse(findVisibleOrOverflowButton(robot, "RibbonLink").isEnabled(),
			"Link must be disabled without two selected tasks");
		assertFalse(findVisibleOrOverflowButton(robot, "RibbonUnlink").isEnabled(),
			"Unlink must be disabled without a selected task");
		assertFalse(findVisibleOrOverflowButton(robot, "RibbonTaskInformation").isEnabled(),
			"Task Information must be disabled without a selected task");
		assertFalse(findVisibleOrOverflowButton(robot, "RibbonIndent").isEnabled(),
			"Indent must be disabled without a selected task");
		assertFalse(findVisibleOrOverflowButton(robot, "RibbonOutdent").isEnabled(),
			"Outdent must be disabled without a selected task");
		clickAndAwaitSelected(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ViewRibbonTask.title")), "Robot click did not select the View ribbon tab");
		assertFalse(findVisibleOrOverflowButton(robot, "RibbonCollapse").isEnabled(),
			"Collapse must be disabled without a selected task");
		assertFalse(findVisibleOrOverflowButton(robot, "RibbonExpand").isEnabled(),
			"Expand must be disabled without a selected task");
		clickAndAwaitSelected(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("TaskRibbonTask.title")), "Robot click did not select the Task ribbon tab");
		AbstractButton hide = findVisibleOrOverflowButton(robot, "RibbonHideSelectedTasks");
		AbstractButton show = findVisibleOrOverflowButton(robot, "RibbonShowAllTasks");
		assertFalse(hide.isEnabled(), "Hide Selected Tasks must be disabled without a selected task");
		assertFalse(show.isEnabled(), "Show All Tasks must be disabled when no task is hidden");
	}

	@Test
	void collapseAndExpandSelectedSummaryChangesVisibleRows() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		beginCommandDiagnosticCapture();
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		OutlineFixture fixture = createOutlineFixture("ribbon-outline-acceptance");
		DataFactoryUndoController undo = fixture.undo();
		Project project = fixture.project();
		NormalTask parent = fixture.parent();
		NormalTask child = fixture.firstSibling();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"outline test project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		Gantt gantt = manager.getCurrentFrame().getGanttView().getGantt();
		undo.clear();
		assertTrue(isTaskVisible(sheet, child), "fixture must start with the child visible in the task table");
		assertTrue(isTaskVisibleInGantt(gantt, parent), "Gantt must show the selected summary before collapse");
		assertTrue(isTaskVisibleInGantt(gantt, child), "Gantt must show the child before collapse");
		assertFalse(undo.canUndo(), "view-state fixture must start with an empty project undo history");
		JTable rowHeader = sheet.getRowHeader();
		RowHeaderTarget parentRowTarget = rowHeaderTargetOnScreen(rowHeader, rowForTask(sheet, parent), false);
		click(robot, new Rectangle(parentRowTarget.screenPoint().x, parentRowTarget.screenPoint().y, 1, 1));
		assertTrue(isTaskVisible(sheet, child), "selecting the summary row must not collapse its children");
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the View ribbon tab");
		AbstractButton collapse = findVisibleOrOverflowButton(robot, "RibbonCollapse");
		GuiAcceptanceSupport.await(collapse::isEnabled, "Collapse remained disabled for a selected summary");
		RibbonCommandResult previousCollapseOutcome = manager.getLastRibbonCommandResult();
		click(robot, collapse);
		GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, child), "Collapse did not hide the child row");
		GuiAcceptanceSupport.await(() -> !isTaskVisibleInGantt(gantt, child), "Collapse did not hide the child Gantt row");
		assertTrue(isTaskVisibleInGantt(gantt, parent), "Collapse must keep the summary visible in Gantt");
		assertSame(parent, child.getWbsParentTask(), "Collapse must not mutate the project hierarchy");
		assertFalse(undo.canUndo(), "view-only Collapse must not add a project undo edit");
		assertRibbonOutcome(manager, previousCollapseOutcome, RibbonCommandResult.Status.CHANGED, parent.getUniqueId());
		assertCommandDiagnostics("RibbonCollapse", "Collapse", List.of(parent.getUniqueId()), List.of(parent.getUniqueId()), List.of(parent.getUniqueId()));
		ByteArrayOutputStream collapsedSnapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, collapsedSnapshot),
				"MPO save failed after the view-only Collapse operation");
		Project collapsedReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(collapsedSnapshot.toByteArray()));
		NormalTask reloadedParent = taskNamed(collapsedReload, "Outline parent");
		NormalTask reloadedChild = taskNamed(collapsedReload, "Outline first child");
		assertNotNull(reloadedParent, "Collapse persistence check lost the summary task");
		assertNotNull(reloadedChild, "Collapse persistence check lost the child task");
		assertSame(reloadedParent, reloadedChild.getWbsParentTask(),
				"view-only Collapse must preserve the hierarchy after MPO save/reload");
		assertFalse(reloadedChild.isHiddenTask(), "view-only Collapse must not persist as a hidden-task mutation");

		AbstractButton expand = findVisibleOrOverflowButton(robot, "RibbonExpand");
		RibbonCommandResult previousExpandOutcome = manager.getLastRibbonCommandResult();
		click(robot, expand);
		GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, child), "Expand did not restore the child row");
		GuiAcceptanceSupport.await(() -> isTaskVisibleInGantt(gantt, child), "Expand did not restore the child Gantt row");
		assertSame(parent, child.getWbsParentTask(), "Expand must not mutate the project hierarchy");
		assertFalse(undo.canUndo(), "view-only Expand must not add a project undo edit");
		assertRibbonOutcome(manager, previousExpandOutcome, RibbonCommandResult.Status.CHANGED, parent.getUniqueId());
		assertCommandDiagnostics("RibbonExpand", "Expand", List.of(parent.getUniqueId()), List.of(parent.getUniqueId()), List.of(parent.getUniqueId()));

		// Exercise the task-row popup as a physical entry point to the shared view-only command.
		JTable outlineRowHeader = sheet.getRowHeader();
		RowHeaderTarget popupParentTarget = rowHeaderTargetOnScreen(outlineRowHeader, rowForTask(sheet, parent), false);
		Rectangle parentRowHeaderPoint = new Rectangle(popupParentTarget.screenPoint().x, popupParentTarget.screenPoint().y, 1, 1);
		assertTrue(manager.getCurrentFrame().getSelectedImpls(false).contains(parent),
				"the summary row must be selected before opening its task popup");
		rightClick(robot, parentRowHeaderPoint);
		SpreadSheetPopupMenu popup = sheet.getPopup();
		GuiAcceptanceSupport.await(() -> popup != null && popup.isVisible(),
				"physical right click did not open the selected summary task popup");
		JMenuItem popupCollapse = popupItem(popup, "popup." + com.microproject.ui.menu.MenuActionConstants.ACTION_COLLAPSE);
		GuiAcceptanceSupport.await(popupCollapse::isEnabled, "popup Collapse remained disabled for the selected summary");
		RibbonCommandResult previousPopupCollapseOutcome = manager.getLastRibbonCommandResult();
		click(robot, popupCollapse);
		GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, child), "popup Collapse did not hide the child table row");
		GuiAcceptanceSupport.await(() -> !isTaskVisibleInGantt(gantt, child), "popup Collapse did not hide the child Gantt row");
		assertTrue(isTaskVisibleInGantt(gantt, parent), "popup Collapse must keep the summary visible in Gantt");
		assertSame(parent, child.getWbsParentTask(), "popup Collapse must preserve the parent-child hierarchy");
		assertFalse(undo.canUndo(), "popup Collapse must not add a project undo edit");
		assertRibbonOutcome(manager, previousPopupCollapseOutcome, RibbonCommandResult.Status.CHANGED, parent.getUniqueId());

		rightClick(robot, parentRowHeaderPoint);
		GuiAcceptanceSupport.await(popup::isVisible, "physical right click did not reopen the summary task popup");
		JMenuItem popupExpand = popupItem(popup, "popup." + com.microproject.ui.menu.MenuActionConstants.ACTION_EXPAND);
		GuiAcceptanceSupport.await(popupExpand::isEnabled, "popup Expand remained disabled for the collapsed selected summary");
		RibbonCommandResult previousPopupExpandOutcome = manager.getLastRibbonCommandResult();
		click(robot, popupExpand);
		GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, child), "popup Expand did not restore the child table row");
		GuiAcceptanceSupport.await(() -> isTaskVisibleInGantt(gantt, child), "popup Expand did not restore the child Gantt row");
		assertTrue(isTaskVisibleInGantt(gantt, parent), "popup Expand must keep the summary visible in Gantt");
		assertSame(parent, child.getWbsParentTask(), "popup Expand must preserve the parent-child hierarchy");
		assertFalse(undo.canUndo(), "popup Expand must not add a project undo edit");
		assertRibbonOutcome(manager, previousPopupExpandOutcome, RibbonCommandResult.Status.CHANGED, parent.getUniqueId());

		// The keyboard shortcuts must reach the same view-only command pipeline.
		SwingUtilities.invokeAndWait(sheet::requestFocusInWindow);
		int collapseShortcutDiagnosticStart = diagnosticMessages.size();
		press(robot, KeyEvent.VK_ALT, KeyEvent.VK_SHIFT, KeyEvent.VK_SUBTRACT);
		GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, child)
				&& !isTaskVisibleInGantt(gantt, child),
			"Alt+Shift+Subtract did not collapse the selected summary through the shared command route");
		assertFalse(undo.canUndo(), "keyboard Collapse must remain a view-only action");
		GuiAcceptanceSupport.await(() -> diagnosticMessages.stream().skip(collapseShortcutDiagnosticStart).anyMatch(message ->
			message.startsWith("UI_COMMAND_RESULT id=Collapse ")
				&& message.contains("selectedTaskIds=" + List.of(parent.getUniqueId()))
				&& message.contains("affectedTaskIds=" + List.of(parent.getUniqueId()))
				&& message.endsWith("activeView=" + manager.getCurrentFrame().getTopViewId())),
			"keyboard Collapse did not publish its semantic selection and view outcome");
		int expandShortcutDiagnosticStart = diagnosticMessages.size();
		press(robot, KeyEvent.VK_ALT, KeyEvent.VK_SHIFT, KeyEvent.VK_ADD);
		GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, child)
				&& isTaskVisibleInGantt(gantt, child),
			"Alt+Shift+Add did not expand the selected summary through the shared command route");
		assertFalse(undo.canUndo(), "keyboard Expand must remain a view-only action");
		GuiAcceptanceSupport.await(() -> diagnosticMessages.stream().skip(expandShortcutDiagnosticStart).anyMatch(message ->
			message.startsWith("UI_COMMAND_RESULT id=Expand ")
				&& message.contains("selectedTaskIds=" + List.of(parent.getUniqueId()))
				&& message.contains("affectedTaskIds=" + List.of(parent.getUniqueId()))
				&& message.endsWith("activeView=" + manager.getCurrentFrame().getTopViewId())),
			"keyboard Expand did not publish its semantic selection and view outcome");
	}

	@Test
	void robotRightClickTaskPopupIndentUsesSharedRouteAndRoundTripsPersistence() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		OutlineFixture fixture = createOutlineFixture("popup-indent-acceptance");
		Project project = fixture.project();
		NormalTask predecessor = fixture.adjacentFirst();
		NormalTask target = fixture.adjacentLast();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"popup indent project did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		Rectangle targetCell = cellOnScreen(sheet, rowForTask(sheet, target), nameColumn(sheet));
		click(robot, targetCell);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(target),
			"left click did not select the popup target task");
		rightClick(robot, targetCell);
		SpreadSheetPopupMenu popup = sheet.getPopup();
		GuiAcceptanceSupport.await(() -> popup != null && popup.isVisible(),
			"physical right click did not show the task popup");
		JMenuItem indent = popupItem(popup, "popup." + com.microproject.ui.menu.MenuActionConstants.ACTION_INDENT);
		GuiAcceptanceSupport.await(indent::isEnabled, "popup Indent remained disabled for the selected task");
		assertSame(manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_INDENT), indent.getAction(),
				"the physical task popup must use the canonical GraphicManager Indent Action");
		click(robot, indent);
		GuiAcceptanceSupport.await(() -> target.getWbsParentTask() == predecessor,
			"popup Indent did not use the shared command route");
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(target),
			"popup Indent did not preserve the selected task");

		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> target.getWbsParentTask() == null,
			"Ctrl+Z did not undo popup Indent");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> target.getWbsParentTask() == predecessor,
			"Ctrl+Y did not redo popup Indent");

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, saved),
			"MPO save rejected the project after popup Indent");
		Project reloaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray()));
		NormalTask reloadedPredecessor = taskNamed(reloaded, "Adjacent first");
		NormalTask reloadedTarget = taskNamed(reloaded, "Adjacent last");
		assertEquals(reloadedPredecessor, reloadedTarget.getWbsParentTask(),
			"MPO reload lost the hierarchy created through the physical popup command");

		Gantt gantt = manager.getCurrentFrame().getGanttView().getGantt();
		assertTrue(manager.getCurrentFrame().getSelectedImpls(false).contains(target),
				"the indented task must remain selected before opening its popup for Outdent");
		Rectangle outdentTargetCell = cellOnScreen(sheet, rowForTask(sheet, target), nameColumn(sheet));
		rightClick(robot, outdentTargetCell);
		GuiAcceptanceSupport.await(popup::isVisible, "physical right click did not reopen the indented task popup");
		JMenuItem outdent = popupItem(popup, "popup." + com.microproject.ui.menu.MenuActionConstants.ACTION_OUTDENT);
		GuiAcceptanceSupport.await(outdent::isEnabled, "popup Outdent remained disabled for the selected child task");
		assertSame(manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_OUTDENT), outdent.getAction(),
				"the physical task popup must use the canonical GraphicManager Outdent Action");
		RibbonCommandResult previousOutdentOutcome = manager.getLastRibbonCommandResult();
		click(robot, outdent);
		GuiAcceptanceSupport.await(() -> target.getWbsParentTask() == null,
				"popup Outdent did not make the selected task a root task");
		GuiAcceptanceSupport.await(() -> outlineProjectionMatches(sheet, gantt, predecessor, target, 0, 0),
				"popup Outdent did not render aligned root rows in the table and Gantt");
		assertTrue(manager.getCurrentFrame().getSelectedImpls(false).contains(target),
				"popup Outdent did not preserve the selected task identity");
		assertRibbonOutcome(manager, previousOutdentOutcome, RibbonCommandResult.Status.CHANGED, target.getUniqueId());
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> target.getWbsParentTask() == predecessor,
				"one Undo did not restore the task parent after popup Outdent");
		assertTrue(outlineProjectionMatches(sheet, gantt, predecessor, target, 0, 1),
				"one Undo did not restore the parent and aligned child rows after popup Outdent");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> target.getWbsParentTask() == null,
				"one Redo did not restore the root task state after popup Outdent");
		assertTrue(outlineProjectionMatches(sheet, gantt, predecessor, target, 0, 0),
				"one Redo did not restore aligned root rows after popup Outdent");
		ByteArrayOutputStream outdented = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, outdented),
				"MPO save rejected the hierarchy restored through physical popup Outdent");
		Project outdentReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(outdented.toByteArray()));
		NormalTask outdentReloadTarget = taskNamed(outdentReload, "Adjacent last");
		assertNotNull(outdentReloadTarget, "MPO reload lost the Outdent target");
		assertNull(outdentReloadTarget.getWbsParentTask(), "MPO reload retained the parent after physical popup Outdent");
		assertEquals(0, outdentReloadTarget.getOutlineLevel(), "MPO reload changed the root outline depth after popup Outdent");
	}

	@Test
	@GuiJourney(InputMechanism.CONTEXT_MENU)
	void robotTaskPopupInsertAddsSelectedRowCountAboveSelectionAndOneUndoRevertsBatch() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask first = createTask();
		Project project = first.getOwningProject();
		Node secondNode = project.createLocalTaskNode(null);
		NormalTask second = (NormalTask) secondNode.getImpl();
		second.setName("Popup multi insert second");
		Node thirdNode = project.createLocalTaskNode(null);
		NormalTask third = (NormalTask) thirdNode.getImpl();
		third.setName("Popup multi insert third");
		project.recalculate();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"multi insert project did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		Rectangle firstCell = cellOnScreen(sheet, rowForTask(sheet, first), nameColumn(sheet));
		Rectangle secondCell = cellOnScreen(sheet, rowForTask(sheet, second), nameColumn(sheet));
		click(robot, firstCell);
		robot.keyPress(KeyEvent.VK_SHIFT);
		click(robot, secondCell);
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).containsAll(List.of(first, second)),
			"Shift-click did not select both task rows");
		Object root = project.getTaskModel().getRoot();
		int beforeChildren = project.getTaskModel().getChildCount(root);
		int beforeRows = sheet.getRowCount();
		int firstIndex = project.getTaskModel().getIndexOfChild(root, project.getTaskModel().search(first));
		int firstRowBefore = rowForTask(sheet, first);
		int secondRowBefore = rowForTask(sheet, second);
		int thirdRowBefore = rowForTask(sheet, third);
		List<Object> beforeOrder = new ArrayList<>();
		for (int index = 0; index < beforeChildren; index++) beforeOrder.add(project.getTaskModel().getChild(root, index));
		project.getUndoController().clear();
		rightClick(robot, secondCell);
		SpreadSheetPopupMenu popup = sheet.getPopup();
		GuiAcceptanceSupport.await(() -> popup != null && popup.isVisible(),
			"physical right click did not show the task popup for multi insert");
		JMenuItem insert = popupItem(popup, "popup." + com.microproject.ui.menu.MenuActionConstants.ACTION_INSERT_TASK);
		GuiAcceptanceSupport.await(insert::isEnabled, "task popup Insert remained disabled for the selected rows");
		click(robot, insert);
		GuiAcceptanceSupport.await(() -> project.getTaskModel().getChildCount(root) == beforeChildren + 2,
			"popup Insert did not add two contiguous model rows");
		GuiAcceptanceSupport.await(() -> sheet.getRowCount() == beforeRows + 2,
			"the task table did not render both inserted rows");
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, first) == firstRowBefore + 2
				&& rowForTask(sheet, second) == secondRowBefore + 2 && rowForTask(sheet, third) == thirdRowBefore + 2,
			"the rendered blank rows are not located directly above the selected range");
		assertEquals(1, thirdRowBefore - secondRowBefore,
			"the fixture tasks must be adjacent before insertion");
		List<Object> afterOrder = new ArrayList<>();
		for (int index = 0; index < project.getTaskModel().getChildCount(root); index++) afterOrder.add(project.getTaskModel().getChild(root, index));
		assertEquals(beforeOrder.subList(0, firstIndex), afterOrder.subList(0, firstIndex));
		assertEquals(beforeOrder.subList(firstIndex, beforeOrder.size()),
			afterOrder.subList(firstIndex + 2, afterOrder.size()),
			"popup Insert must place the complete batch directly above the selected range");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> project.getTaskModel().getChildCount(root) == beforeChildren,
			"one Ctrl+Z did not remove the complete two-row insertion");
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, first) == firstRowBefore && rowForTask(sheet, third) == thirdRowBefore,
			"the task table did not restore its original row positions after Undo");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> project.getTaskModel().getChildCount(root) == beforeChildren + 2,
			"one Ctrl+Y did not restore the complete two-row insertion");
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, first) == firstRowBefore + 2,
			"the task table did not restore the inserted row positions after Redo");
		Node insertedNode = (Node) project.getTaskModel().getChild(root, firstIndex);
		int insertedRow = rowForTask(sheet, first) - 2;
		assertSame(insertedNode, sheet.getNodeAtRow(insertedRow),
			"the visible row immediately above the selected range must be the inserted placeholder Node");
		assertTrue(insertedNode.getImpl() instanceof com.microproject.node.VoidNodeImpl,
			"the first newly inserted task row must start blank");
		click(robot, cellOnScreen(sheet, insertedRow, nameColumn(sheet)));
		GuiAcceptanceSupport.await(sheet::isFocusOwner, "the new task name cell did not receive focus");
		press(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(sheet::isEditing, "F2 did not start editing the inserted task name");
		Component editor = sheet.getEditorComponent();
		GuiAcceptanceSupport.await(() -> editor != null
			&& KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() != null
			&& (KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() == editor
				|| (editor instanceof java.awt.Container container
					&& SwingUtilities.isDescendingFrom(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner(), container))),
			"the inserted task editor did not receive keyboard focus");
		for (char character : "new beta task".toCharArray()) {
			int keyCode = character == ' ' ? KeyEvent.VK_SPACE : KeyEvent.getExtendedKeyCodeForChar(character);
			if (keyCode == KeyEvent.VK_UNDEFINED) throw new AssertionError("No key code for " + character);
			robot.keyPress(keyCode);
			robot.keyRelease(keyCode);
		}
		robot.waitForIdle();
		press(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing()
			&& sheet.getNodeAtRow(insertedRow) != null
			&& sheet.getNodeAtRow(insertedRow).getImpl() instanceof NormalTask
			&& "new beta task".equals(((NormalTask) sheet.getNodeAtRow(insertedRow).getImpl()).getName()),
			"physical keyboard input did not commit the inserted task name");
		ByteArrayOutputStream insertedSnapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, insertedSnapshot),
			"MPO save rejected the newly inserted and named task");
		Project insertedReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(insertedSnapshot.toByteArray()));
		assertEquals("new beta task", taskNamed(insertedReload, "new beta task").getName(),
			"MPO reload lost the task created by physical Insert and keyboard input");
		SwingUtilities.invokeAndWait(sheet::clearSelection);
		int beforeUnselectedInsert = project.getTaskModel().getChildCount(root);
		press(robot, KeyEvent.VK_INSERT);
		GuiAcceptanceSupport.await(() -> project.getTaskModel().getChildCount(root) == beforeUnselectedInsert + 1,
			"Insert with no selected row did not preserve the single-row default");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> project.getTaskModel().getChildCount(root) == beforeUnselectedInsert,
			"one Ctrl+Z did not revert the single-row default insertion");
	}

	@Test
	void robotRightClickTaskPopupHideAndShowUseTheSharedVisibilityRoute() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		Environment.setNewLook(true);
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		assertTrue(Alert.allowPopups(), "the lock rejection acceptance test requires interactive alerts");
		OutlineFixture fixture = createOutlineFixture("popup-visibility-acceptance");
		NormalTask target = fixture.leaf();
		Project project = fixture.project();
		NormalTask companion = fixture.adjacentFirst();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"popup visibility project did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		Gantt gantt = manager.getCurrentFrame().getGanttView().getGantt();
		Rectangle targetCell = cellOnScreen(sheet, rowForTask(sheet, target), nameColumn(sheet));
		click(robot, targetCell);
		rightClick(robot, targetCell);
		SpreadSheetPopupMenu popup = sheet.getPopup();
		GuiAcceptanceSupport.await(() -> popup != null && popup.isVisible(),
			"physical right click did not show the task popup for Hide");
		JMenuItem hide = popupItem(popup, "popup." + com.microproject.ui.menu.MenuActionConstants.ACTION_HIDE_SELECTED_TASKS);
		GuiAcceptanceSupport.await(hide::isEnabled, "popup Hide Selected Tasks remained disabled for the selected task");
		Alert.setPresenter(new SwingAlertPresenter());
		project.setCollaborationSession(new CollaborationSession(project,
				System.getProperty("java.io.tmpdir") + "/microproject-popup-visibility-lock.mpo", "visibility-lock-test") {
			@Override
			public Task tryAcquireTasks(Iterable<Task> tasks) {
				if (tasks == null) return null;
				java.util.Iterator<Task> iterator = tasks.iterator();
				return iterator.hasNext() ? iterator.next() : null;
			}

			@Override
			public String describeLockOwner(Task task) {
				return "robot lock test";
			}
		});
		click(robot, hide);
		Dialog lockWarning = awaitTaskLockWarning(target, "robot lock test");
		assertFalse(target.isHiddenTask(), "a collaborator-locked task must remain unchanged after Hide rejection");
		assertTrue(isTaskVisible(sheet, target) && isTaskVisibleInGantt(gantt, target),
				"a rejected Hide must preserve both table and Gantt rows");
		assertEquals(RibbonCommandResult.Status.REJECTED, manager.getLastRibbonCommandResult().status(),
				"the popup route must publish a rejected semantic command outcome when locking fails");
		assertEquals("collaboration-lock-denied", manager.getLastRibbonCommandResult().reason());
		press(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !lockWarning.isShowing(), "the collaboration lock warning did not close after Enter");
		project.setCollaborationSession(null);
		rightClick(robot, targetCell);
		GuiAcceptanceSupport.await(popup::isVisible, "task popup did not reopen after dismissing the lock warning");
		hide = popupItem(popup, "popup." + com.microproject.ui.menu.MenuActionConstants.ACTION_HIDE_SELECTED_TASKS);
		click(robot, hide);
		GuiAcceptanceSupport.await(target::isHiddenTask, "popup Hide Selected Tasks did not update the task model");
		GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, target), "popup Hide Selected Tasks did not remove the visible row");
		GuiAcceptanceSupport.await(() -> !isTaskVisibleInGantt(gantt, target), "popup Hide Selected Tasks did not remove the Gantt row");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> !target.isHiddenTask(), "Ctrl+Z did not undo popup Hide Selected Tasks");
		GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, target) && isTaskVisibleInGantt(gantt, target),
				"Undo popup Hide did not restore the table and Gantt rows");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(target::isHiddenTask, "Ctrl+Y did not redo popup Hide Selected Tasks");
		GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, target) && !isTaskVisibleInGantt(gantt, target),
				"Redo popup Hide did not hide the table and Gantt rows");

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, saved), "MPO save rejected the popup-hidden task state");
		Project reloaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertTrue(taskNamed(reloaded, target.getName()).isHiddenTask(), "MPO reload lost popup-hidden task state");

		Rectangle companionCell = cellOnScreen(sheet, rowForTask(sheet, companion), nameColumn(sheet));
		click(robot, companionCell);
		rightClick(robot, companionCell);
		GuiAcceptanceSupport.await(popup::isVisible, "physical right click did not show the task popup for Show All");
		JMenuItem show = popupItem(popup, "popup." + com.microproject.ui.menu.MenuActionConstants.ACTION_SHOW_ALL_TASKS);
		GuiAcceptanceSupport.await(show::isEnabled, "popup Show All Tasks remained disabled after hiding a task");
		click(robot, show);
		GuiAcceptanceSupport.await(() -> !target.isHiddenTask(), "popup Show All Tasks did not restore the task model");
		GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, target), "popup Show All Tasks did not restore the visible row");
		GuiAcceptanceSupport.await(() -> isTaskVisibleInGantt(gantt, target), "popup Show All Tasks did not restore the Gantt row");
		ByteArrayOutputStream shownSnapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, shownSnapshot), "MPO save rejected popup Show All state");
		Project shownReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(shownSnapshot.toByteArray()));
		assertFalse(taskNamed(shownReload, target.getName()).isHiddenTask(), "MPO reload lost popup Show All state");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(target::isHiddenTask, "Ctrl+Z did not undo popup Show All Tasks");
		GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, target) && !isTaskVisibleInGantt(gantt, target),
				"Undo popup Show All did not hide the table and Gantt rows");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> !target.isHiddenTask(), "Ctrl+Y did not redo popup Show All Tasks");
		GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, target) && isTaskVisibleInGantt(gantt, target),
				"Redo popup Show All did not restore the table and Gantt rows");
	}

	@Test
	void robotMoveTaskShortcutRequiresAndUsesWholeRowSelectionWithUndoRedo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("robot-move-shortcut-acceptance", undo), undo);
		project.initialize(false, false);
		NormalTask first = project.createScriptedTask();
		first.setName("Move shortcut first");
		NormalTask second = project.createScriptedTask();
		second.setName("Move shortcut second");
		project.recalculate();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"move-shortcut test project did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		click(robot, cellOnScreen(sheet, rowForTask(sheet, second), nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == rowForTask(sheet, second)
				&& sheet.getSelectedColumnCount() == sheet.getColumnCount(),
			"physical task selection did not select the entire task row required by MSP");
		press(robot, KeyEvent.VK_ALT, KeyEvent.VK_SHIFT, KeyEvent.VK_UP);
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, second) < rowForTask(sheet, first),
			"Robot Alt+Shift+Up did not move the selected whole task row");
		assertEquals(RibbonCommandResult.Status.CHANGED, manager.getLastRibbonCommandResult().status(),
			"the physical move shortcut must publish a changed semantic outcome");
		assertEquals(List.of(second.getUniqueId()), manager.getLastRibbonCommandResult().selectedTaskIds(),
			"the semantic move outcome must identify the stable selected task");
		assertEquals(List.of(second.getUniqueId()), manager.getLastRibbonCommandResult().affectedTaskIds(),
			"the semantic move outcome must identify the changed task");
		assertEquals(manager.getCurrentFrame().getTopViewId(), manager.getLastRibbonCommandResult().activeViewId(),
			"the semantic move outcome must identify the active view");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, first) < rowForTask(sheet, second),
			"Ctrl+Z did not restore the task order after the move shortcut");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, second) < rowForTask(sheet, first),
			"Ctrl+Y did not reapply the task order after the move shortcut");
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab for task movement");
		click(robot, cellOnScreen(sheet, rowForTask(sheet, first), nameColumn(sheet)));
		click(robot, cellOnScreen(sheet, rowForTask(sheet, second), nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> sheet.isRowFullySelected(rowForTask(sheet, second)),
			"Move Down must start from a physically selected whole task row");
		AbstractButton moveDown = findVisibleOrOverflowButton(robot, "RibbonMoveTaskDown");
		GuiAcceptanceSupport.await(moveDown::isEnabled, "Move Down remained disabled for the selected whole task row");
		assertEquals("RibbonMoveTaskDown", moveDown.getActionCommand(),
			"the physical Move Down button must dispatch its declared ribbon command");
		click(robot, moveDown);
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, first) < rowForTask(sheet, second),
			"physical Task-ribbon Move Down did not move the selected task below its sibling");
		assertEquals(RibbonCommandResult.Status.CHANGED, manager.getLastRibbonCommandResult().status(),
			"the physical Move Down button must publish a changed semantic outcome");
		assertEquals("TaskRowMove", manager.getLastRibbonCommandResult().commandId(),
			"Move Down must reach the shared task-row move command");
		assertEquals(List.of(second.getUniqueId()), manager.getLastRibbonCommandResult().selectedTaskIds(),
			"Move Down outcome must retain the selected task identity");
		assertEquals(List.of(second.getUniqueId()), manager.getLastRibbonCommandResult().affectedTaskIds(),
			"Move Down outcome must identify the changed task");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, second) < rowForTask(sheet, first),
			"one Undo must restore the order before physical Move Down");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, first) < rowForTask(sheet, second),
			"one Redo must reapply physical Move Down");
		click(robot, cellOnScreen(sheet, rowForTask(sheet, first), nameColumn(sheet)));
		click(robot, cellOnScreen(sheet, rowForTask(sheet, second), nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> sheet.isRowFullySelected(rowForTask(sheet, second)),
			"Move Up must start from a physically selected whole task row");
		moveDown = findVisibleOrOverflowButton(robot, "RibbonMoveTaskUp");
		GuiAcceptanceSupport.await(moveDown::isEnabled, "Move Up remained disabled for the selected whole task row");
		assertEquals("RibbonMoveTaskUp", moveDown.getActionCommand(),
			"the physical Move Up button must dispatch its declared ribbon command");
		click(robot, moveDown);
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, second) < rowForTask(sheet, first),
			"physical Task-ribbon Move Up did not move the selected task above its sibling");
		assertEquals(RibbonCommandResult.Status.CHANGED, manager.getLastRibbonCommandResult().status(),
			"the physical Move Up button must publish a changed semantic outcome");
		assertEquals("TaskRowMove", manager.getLastRibbonCommandResult().commandId(),
			"Move Up must reach the shared task-row move command");
		assertEquals(List.of(second.getUniqueId()), manager.getLastRibbonCommandResult().selectedTaskIds(),
			"Move Up outcome must retain the selected task identity");
		assertEquals(List.of(second.getUniqueId()), manager.getLastRibbonCommandResult().affectedTaskIds(),
			"Move Up outcome must identify the changed task");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, first) < rowForTask(sheet, second),
			"one Undo must restore the order before physical Move Up");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, second) < rowForTask(sheet, first),
			"one Redo must reapply physical Move Up");
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(project, saved), "MPO save rejected the moved task order");
		Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertEquals(List.of("Move shortcut second", "Move shortcut first"), taskOrder(reopened),
			"MPO reload must preserve the moved row order");
		assertEquals(second.getId(), taskNamed(reopened, "Move shortcut second").getId(),
			"MPO reload must preserve the moved task's serialized UID");
		assertEquals(first.getId(), taskNamed(reopened, "Move shortcut first").getId(),
			"MPO reload must preserve the other task's serialized UID");
	}

	@Test
	@GuiJourney(InputMechanism.TASK_ROW_DRAG)
	void physicalTaskRowHeaderDragReordersStableTasksAndSurvivesUndoAndReload() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		beginCommandDiagnosticCapture();
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new SwingAlertPresenter());

		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("physical-task-row-drag", undo), undo);
		project.initialize(false, false);
		NormalTask first = project.createScriptedTask();
		first.setName("Row drag first");
		NormalTask second = project.createScriptedTask();
		second.setName("Row drag second");
		NormalTask third = project.createScriptedTask();
		third.setName("Row drag third");
		project.recalculate();
		List<String> originalOrder = taskOrder(project);
		ProjectTaskKey firstTaskKey = ProjectTaskKey.from(first).orElseThrow();
		ProjectTaskKey secondTaskKey = ProjectTaskKey.from(second).orElseThrow();
		assertEquals(List.of("Row drag first", "Row drag second", "Row drag third"), originalOrder);
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"row-drag test project did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		String selectionBeforePress = spreadSheetSelectionDiagnostics(sheet);
		int sourceRow = rowForTask(sheet, second);
		int targetRow = rowForTask(sheet, first);
		JTable[] rowHeaderBox = new JTable[1];
		Point[] points = new Point[2];
		int[] dragState = { 0, -1 };
		SwingUtilities.invokeAndWait(() -> {
			rowHeaderBox[0] = sheet.getRowHeader();
			JTable rowHeader = rowHeaderBox[0];
			rowHeader.addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
				@Override
				public void mouseDragged(java.awt.event.MouseEvent event) {
					dragState[0]++;
					dragState[1] = rowHeader.rowAtPoint(event.getPoint());
				}
			});
		});
		JTable rowHeader = rowHeaderBox[0];
		GuiAcceptanceSupport.await(() -> sheet.isShowing() && rowHeader.isShowing(),
			"task row header was not visible for the physical move gesture; " + componentInputDiagnostics(rowHeader));
		points[0] = moveToRowHeaderTarget(robot, rowHeader, sourceRow, false,
			"Robot source move did not hit the visible source row");
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			robot.delay(100);
			GuiAcceptanceSupport.await(() -> {
				boolean[] selected = new boolean[1];
				try {
					SwingUtilities.invokeAndWait(() -> selected[0] = sheet.isRowFullySelected(sourceRow));
				} catch (Exception exception) {
					throw new AssertionError("could not inspect row selection on the EDT", exception);
				}
				return selected[0];
			}, "physical row-header press must select the complete source task row before dragging");
			RowHeaderTarget initialTarget = rowHeaderTargetOnScreen(rowHeader, targetRow, true);
			robot.mouseMove((points[0].x + initialTarget.screenPoint().x) / 2,
				(points[0].y + initialTarget.screenPoint().y) / 2);
			int[] observedDrag = new int[3];
			Point[] targetHover = new Point[1];
			RowHeaderTarget[] currentTarget = new RowHeaderTarget[1];
			long cursorDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
			do {
				currentTarget[0] = rowHeaderTargetOnScreen(rowHeader, targetRow, true);
				points[1] = currentTarget[0].screenPoint();
				robot.mouseMove(points[1].x, points[1].y);
				robot.waitForIdle();
				SwingUtilities.invokeAndWait(() -> {
					observedDrag[0] = dragState[0];
					observedDrag[1] = dragState[1];
					observedDrag[2] = rowHeader.getCursor().getType();
					Point hover = rowHeader.getMousePosition();
					targetHover[0] = hover;
				});
				if (rowHeaderHoverRow(rowHeader) == targetRow && observedDrag[0] > 0
						&& observedDrag[1] == targetRow && observedDrag[2] == Cursor.MOVE_CURSOR)
					break;
				if (System.nanoTime() >= cursorDeadline)
					break;
				// Fixed sleep kept: the loop re-moves the Robot pointer every pass and cannot be a pure condition wait.
				Thread.sleep(25);
			} while (true);
			assertTrue(observedDrag[0] > 0, "physical row-header drag must deliver MOUSE_DRAGGED; events="
				+ observedDrag[0] + " source=" + points[0] + " target=" + points[1]
				+ " targetHover=" + targetHover[0] + " " + componentInputDiagnostics(rowHeader));
			assertEquals(targetRow, observedDrag[1], "physical drag must reach the intended target task row; source="
				+ sourceRow + " target=" + targetRow + " lastDragRow=" + observedDrag[1]
				+ " target=" + currentTarget[0]);
			assertEquals(Cursor.MOVE_CURSOR, observedDrag[2], "valid row-header target must show move cursor before release; "
				+ "cursor=" + observedDrag[2] + " dragEvents=" + observedDrag[0] + " dragRow=" + observedDrag[1]
				+ " sourcePoint=" + points[0] + " targetPoint=" + points[1] + " pointer="
				+ java.awt.MouseInfo.getPointerInfo().getLocation() + " target=" + currentTarget[0]
				+ "; " + rowDragFailureDiagnostics(sheet, rowHeader, first, second, sourceRow, targetRow,
					observedDrag, currentTarget[0]) + "; selectionBeforePress=" + selectionBeforePress);

			assertEquals(targetRow, rowHeaderHoverRow(rowHeader),
				"physical pointer must remain over the target task row before release");
		} finally {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			robot.waitForIdle();
		}

		GuiAcceptanceSupport.await(() -> visibleMoveConfirmation() != null,
			"physical row-header drag did not ask for its documented move confirmation");
		Dialog confirmation = visibleMoveConfirmation();
		AbstractButton accept = findVisibleButton(confirmation, "OK");
		if (accept == null) accept = findVisibleButton(confirmation, "はい");
		if (accept == null) accept = findVisibleButton(confirmation, "確認");
		assertNotNull(accept, "move confirmation must expose its affirmative button");
		click(robot, accept);
		List<String> movedOrder = List.of("Row drag second", "Row drag first", "Row drag third");
		GuiAcceptanceSupport.await(() -> taskOrder(project).equals(movedOrder),
			"accepted physical task row drag did not reorder the selected stable task");
		assertEquals(0, rowForTask(sheet, second), "the spreadsheet must redraw the moved task at its new row");
		assertEquals(1, rowForTask(sheet, first), "the spreadsheet must redraw the relocation anchor after the moved task");

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(project, saved), "row-drag hierarchy mutation must save as MPO");
		Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertEquals(movedOrder, taskOrder(reopened), "row-drag hierarchy mutation must survive MPO save/reload");
		NormalTask reopenedSecond = taskNamed(reopened, "Row drag second");
		NormalTask reopenedFirst = taskNamed(reopened, "Row drag first");
		assertEquals(second.getId(), reopenedSecond.getId(), "MPO reload must preserve the moved task's serialized UID");
		assertEquals(first.getId(), reopenedFirst.getId(), "MPO reload must preserve the relocation anchor's serialized UID");
		assertTrue(ProjectTaskKey.from(reopenedSecond).isPresent(), "MPO reload must publish an assigned project-scoped key");
		assertTrue(ProjectTaskKey.from(reopenedFirst).isPresent(), "MPO reload must publish an assigned project-scoped key");
		assertNotEquals(secondTaskKey, ProjectTaskKey.from(reopenedSecond).orElseThrow(),
			"reload remaps the runtime LocalSession ID to the serialized task UID");
		assertNotEquals(firstTaskKey, ProjectTaskKey.from(reopenedFirst).orElseThrow(),
			"reload remaps the runtime LocalSession ID to the serialized task UID");
		activateWindow(robot, window);
		SwingUtilities.invokeAndWait(sheet::requestFocusInWindow);
		GuiAcceptanceSupport.await(() -> sheet.isFocusOwner(), "task table did not regain focus for physical Undo/Redo");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> taskOrder(project).equals(originalOrder),
			"one physical Ctrl+Z must restore the exact pre-drag task order");
		assertEquals(0, rowForTask(sheet, first), "Undo must redraw the original task table order");
		assertEquals(1, rowForTask(sheet, second), "Undo must restore the moved task's original row");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> taskOrder(project).equals(movedOrder),
			"one physical Ctrl+Y must reapply the task row relocation");
		assertEquals(0, rowForTask(sheet, second), "Redo must redraw the moved task at its relocated row");
	}

	@Test
	void robotRightClickTaskPopupDeleteUsesSharedRouteAndRoundTripsPersistence() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask target = createTask();
		Project project = target.getOwningProject();
		project.recalculate();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"popup delete project did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		Rectangle targetCell = cellOnScreen(sheet, rowForTask(sheet, target), nameColumn(sheet));
		click(robot, targetCell);
		rightClick(robot, targetCell);
		SpreadSheetPopupMenu popup = sheet.getPopup();
		GuiAcceptanceSupport.await(() -> popup != null && popup.isVisible(),
				"physical right click did not show the task popup for Delete");
		JMenuItem delete = popupItem(popup, "popup." + com.microproject.ui.menu.MenuActionConstants.ACTION_DELETE);
		GuiAcceptanceSupport.await(delete::isEnabled, "popup Delete remained disabled for the selected task");
		click(robot, delete);
		GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, target),
				"popup Delete did not remove the selected row");

		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> isTaskVisible(sheet, target),
				"Ctrl+Z did not restore the row deleted through the popup");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> !isTaskVisible(sheet, target),
				"Ctrl+Y did not reapply popup Delete");

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, saved),
				"MPO save rejected the task deleted through the physical popup");
		Project reloaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertTrue(reloaded.getTaskList().stream().noneMatch(candidate -> target.getName().equals(candidate.getName())),
				"MPO reload retained the task deleted through the physical popup");
	}

	@Test
	void robotNameCellIndentShortcutsRoundTripModelAndPersistence() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		beginCommandDiagnosticCapture();
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		OutlineFixture fixture = createOutlineFixture("robot-shortcut-acceptance");
		Project project = fixture.project();
		DataFactoryUndoController undo = fixture.undo();
		NormalTask predecessor = fixture.adjacentFirst();
		NormalTask target = fixture.adjacentLast();
		NormalTask outdentTarget = (NormalTask) project.createLocalTaskNode(
			project.getTaskModel().search(fixture.parent())).getImpl();
		outdentTarget.setName("Outline middle child");
		assertTrue(project.getTaskModel().relocate(List.of(project.getTaskModel().search(outdentTarget)),
			project.getTaskModel().search(fixture.parent()), 1, com.microproject.node.model.NodeModel.NORMAL),
			"the outdent regression fixture must place its selected task between two siblings");
		project.recalculate();
		NormalTask trailingSibling = fixture.lastSibling();
		long outdentDisplayId = outdentTarget.getId();
		long outdentUniqueId = outdentTarget.getUniqueId();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"shortcut test project did not become visible");
		Gantt gantt = manager.getCurrentFrame().getGanttView().getGantt();
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		int nameColumn = nameColumn(sheet);
		SwingUtilities.invokeAndWait(sheet::requestFocusInWindow);
		GuiAcceptanceSupport.await(sheet::isFocusOwner, "shortcut spreadsheet did not accept focus before Robot input");

		// Microsoft publishes conflicting Project Desktop key directions in these references:
		// https://support.microsoft.com/en-us/accessibility/project/keyboard-shortcuts-for-project
		// https://support.microsoft.com/en-us/project/edit-a-project-in-project-desktop
		// This verifies microProject's existing root-pane binding; the compatibility choice remains open in issue #414.
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new SwingAlertPresenter());
		assertTrue(Alert.allowPopups(), "the collaboration lock acceptance requires interactive alerts");
		click(robot, cellOnScreen(sheet, rowForTask(sheet, target), nameColumn));
		GuiAcceptanceSupport.await(sheet::isFocusOwner, "name-cell click did not give focus to the spreadsheet");
		press(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(sheet::isEditing, "F2 did not enter name-cell editing");
		undo.clear();
		project.setCollaborationSession(new CollaborationSession(project,
				System.getProperty("java.io.tmpdir") + "/microproject-shortcut-indent-lock.mpo", "shortcut-indent-lock-test") {
			@Override
			public Task tryAcquireTasks(Iterable<Task> tasks) {
				if (tasks == null) return null;
				java.util.Iterator<Task> iterator = tasks.iterator();
				return iterator.hasNext() ? iterator.next() : null;
			}

			@Override
			public String describeLockOwner(Task task) {
				return "robot shortcut lock";
			}
		});
		press(robot, KeyEvent.VK_ALT, KeyEvent.VK_SHIFT, KeyEvent.VK_RIGHT);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getLastTaskCommandResult() != null
				&& manager.getCurrentFrame().getLastTaskCommandResult().status() == RibbonCommandResult.Status.REJECTED,
			"the physical hierarchy shortcut did not publish the collaboration lock rejection");
		assertEquals("collaboration-lock-denied", manager.getCurrentFrame().getLastTaskCommandResult().reason());
		assertNull(target.getWbsParentTask(), "a collaboration-locked Indent shortcut changed the hierarchy");
		assertTrue(isTaskVisible(sheet, target) && isTaskVisibleInGantt(gantt, target),
			"a collaboration-locked Indent shortcut changed the table or Gantt projection");
		assertFalse(undo.canUndo(), "a collaboration-locked Indent shortcut created an undo edit");
		Dialog lockWarning = awaitTaskLockWarning(target, "robot shortcut lock");
		press(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !lockWarning.isShowing(),
			"the hierarchy shortcut lock warning did not close after Enter");
		project.setCollaborationSession(null);
		click(robot, cellOnScreen(sheet, rowForTask(sheet, target), nameColumn));
		GuiAcceptanceSupport.await(sheet::isFocusOwner, "name-cell click did not restore focus after lock rejection");
		press(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(sheet::isEditing, "F2 did not resume name-cell editing after lock rejection");
		press(robot, KeyEvent.VK_ALT, KeyEvent.VK_SHIFT, KeyEvent.VK_RIGHT);
		GuiAcceptanceSupport.await(() -> target.getWbsParentTask() == predecessor,
				"Robot Alt+Shift+Right did not indent the selected name row");
		GuiAcceptanceSupport.await(() -> isTaskVisibleInGantt(gantt, target),
				"Indent shortcut removed the task from the Gantt projection");
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(target),
				"Robot Alt+Shift+Right lost the selected task");
		assertSemanticCommandResult("Indent", List.of(target.getUniqueId()), List.of(target.getUniqueId()));
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> target.getWbsParentTask() == null,
				"Ctrl+Z did not undo shortcut Indent");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> target.getWbsParentTask() == predecessor,
				"Ctrl+Y did not redo shortcut Indent");
		click(robot, cellOnScreen(sheet, rowForTask(sheet, outdentTarget), nameColumn));
		GuiAcceptanceSupport.await(sheet::isFocusOwner, "second name-cell click did not give focus to the spreadsheet");
		press(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(sheet::isEditing, "F2 did not enter the second name-cell edit");
		press(robot, KeyEvent.VK_ALT, KeyEvent.VK_SHIFT, KeyEvent.VK_LEFT);
		GuiAcceptanceSupport.await(() -> outdentTarget.getWbsParentTask() == null,
				"Robot Alt+Shift+Left did not outdent the selected name row");
		GuiAcceptanceSupport.await(() -> trailingSibling.getWbsParentTask() == outdentTarget,
				"Outdent did not reparent the trailing sibling under the selected task");
		GuiAcceptanceSupport.await(() -> isTaskVisibleInGantt(gantt, outdentTarget),
				"Outdent shortcut removed the task from the Gantt projection");
		GuiAcceptanceSupport.await(() -> rowForTask(sheet, outdentTarget) == rowForTask(sheet, fixture.firstSibling()) + 1,
				"Outdent did not keep the selected task immediately after its former preceding sibling");
		assertEquals(outdentDisplayId, outdentTarget.getId(), "Outdent must preserve the selected task's displayed ID");
		assertEquals(outdentUniqueId, outdentTarget.getUniqueId(), "Outdent must preserve the selected task's identity");
		assertEquals(rowForTask(sheet, outdentTarget) + 1, rowForTask(sheet, trailingSibling),
				"the trailing sibling must immediately follow the selected task in outline order");
		assertTrue(manager.getCurrentFrame().getSelectedImpls(false).contains(outdentTarget),
				"Outdent shortcut lost the selected task identity");
		assertSemanticCommandResult("Outdent", List.of(outdentTarget.getUniqueId()), List.of(outdentTarget.getUniqueId()));
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> outdentTarget.getWbsParentTask() == fixture.parent(),
				"Ctrl+Z did not undo shortcut Outdent");
		GuiAcceptanceSupport.await(() -> trailingSibling.getWbsParentTask() == fixture.parent(),
				"Ctrl+Z did not restore the trailing sibling to the original summary");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> outdentTarget.getWbsParentTask() == null,
				"Ctrl+Y did not redo shortcut Outdent");
		GuiAcceptanceSupport.await(() -> trailingSibling.getWbsParentTask() == outdentTarget,
				"Ctrl+Y did not redo trailing sibling reparenting");

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, saved),
				"MPO save rejected the hierarchy from the physical indent shortcuts");
		byte[] savedMpo = saved.toByteArray();
		long persistedOutdentUid = persistedTaskUid(savedMpo, outdentUniqueId);
		assertTrue(persistedOutdentUid > 0L, "the serialized task UID must be positive");
		Project reloaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(savedMpo));
		assertNotNull(taskNamed(reloaded, "Adjacent first"), "MPO reload lost the shortcut predecessor");
		assertSame(taskNamed(reloaded, "Adjacent first"), taskNamed(reloaded, "Adjacent last").getWbsParentTask(),
				"MPO reload lost the hierarchy from Alt+Shift+Right");
		NormalTask reloadedOutdent = taskNamed(reloaded, "Outline middle child");
		assertNull(reloadedOutdent.getWbsParentTask(), "MPO reload retained the parent removed by Alt+Shift+Left");
		assertSame(reloadedOutdent, taskNamed(reloaded, "Outline last child").getWbsParentTask(),
				"MPO reload lost the trailing sibling reparented by Alt+Shift+Left");
		assertEquals(outdentDisplayId, reloadedOutdent.getId(), "MPO reload changed the outdented task ID");
		assertEquals(persistedOutdentUid, reloadedOutdent.getUniqueId(),
			"MPO reload changed the outdented task's serialized UID");
		assertSame(reloadedOutdent, reloaded.findByUniqueId(persistedOutdentUid),
			"the task-identity entry must identify the reloaded outdent target");
	}

	private static long persistedTaskUid(byte[] mpoArchive, long sourceUid) throws IOException {
		JsonNode taskIdentities = null;
		try (ZipInputStream archive = new ZipInputStream(new ByteArrayInputStream(mpoArchive))) {
			ZipEntry entry;
			while ((entry = archive.getNextEntry()) != null) {
				if ("changes/task-identities.json".equals(entry.getName())) {
					taskIdentities = new ObjectMapper().readTree(archive.readAllBytes());
					break;
				}
			}
		}
		assertNotNull(taskIdentities, "the saved MPO must contain its task identity map");
		JsonNode persistedUid = taskIdentities.get(Long.toString(sourceUid));
		assertNotNull(persistedUid, "the MPO task identity map must contain source UID " + sourceUid);
		assertTrue(persistedUid.isIntegralNumber() && persistedUid.canConvertToLong(),
			"the serialized task UID must be an integer");
		return persistedUid.longValue();
	}

	@Test
	void robotResourceGraphBarOverlapRendersAndSurvivesWorkspaceReload() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new SwingAlertPresenter());
		NormalTask task = createTask();
		Project project = task.getOwningProject();
		task.setDuration(60L * CalendarOption.getInstance().getMillisPerDay());
		Resource resource = project.getResourcePool().createScriptedResource();
		resource.setName("Resource Graph overlap fixture");
		AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		project.recalculate();
		showProject(project);
		DocumentFrame frame = manager.getCurrentFrame();
		SwingUtilities.invokeAndWait(() -> {
			window.setSize(1600, 800);
			frame.activateView(MenuActionConstants.ACTION_HISTOGRAM);
		});
		ChartView graph = frame.getHistogramView();
		GuiAcceptanceSupport.await(() -> frame.getActiveResourceGraphView() == graph && graph.isShowing(),
			"Resource Graph pane did not become active");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		javax.swing.JTree resourceTree = UiComponentWalker.flatten(graph).stream()
			.filter(javax.swing.JTree.class::isInstance).map(javax.swing.JTree.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("Resource Graph legend tree is missing"));
		int resourceRow = com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(() -> {
			for (int row = 0; row < resourceTree.getRowCount(); row++) {
				Object value = resourceTree.getPathForRow(row).getLastPathComponent();
				if (value instanceof com.microproject.ui.view.model.cache.GraphicNode graphicNode
					&& graphicNode.getNode().getImpl() == resource)
					return row;
			}
			return -1;
		});
		assertTrue(resourceRow >= 0, "the Resource Graph legend must contain the allocated resource");
		java.awt.Rectangle resourceCellBounds = awaitStableVisibleTreeRow(resourceTree, resourceRow);
		java.awt.Point robotTarget = WindowAcceptanceAssertions.robotPointFor(resourceCellBounds);
		robot.mouseMove(robotTarget.x, robotTarget.y);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		robot.delay(150);
		int selectedResourceRow = resourceRow;
		GuiAcceptanceSupport.await(() -> resourceTree.isRowSelected(selectedResourceRow),
			"Robot did not select the allocated resource in the Resource Graph legend");
		AbstractButton formatTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ResourceGraphFormat.contextualTitle"));
		clickAndAwaitSelected(robot, formatTab, "Robot did not activate the Resource Graph Format contextual tab");
		AbstractButton barStyles = findShowingButtonByCommand("RibbonResourceGraphBarStyles");
		GuiAcceptanceSupport.await(barStyles::isEnabled, "Resource Graph Bar Styles remained disabled");
		click(robot, barStyles);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
			.anyMatch(candidate -> candidate instanceof JDialog dialog && dialog.isShowing()
				&& ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ResourceGraph.title.barStyles").equals(dialog.getTitle())),
			"Resource Graph Bar Styles dialog did not open");
		JDialog dialog = java.util.Arrays.stream(Window.getWindows()).filter(JDialog.class::isInstance).map(JDialog.class::cast)
			.filter(candidate -> candidate.isShowing()
				&& ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ResourceGraph.title.barStyles").equals(candidate.getTitle()))
			.findFirst().orElseThrow();
		JSpinner overlap = UiComponentWalker.flatten(dialog).stream().filter(JSpinner.class::isInstance).map(JSpinner.class::cast)
			.filter(candidate -> ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ResourceGraph.dialog.percentBarOverlap")
				.equals(candidate.getAccessibleContext().getAccessibleName()))
			.findFirst().orElseThrow(() -> new AssertionError("Bar overlap spinner is missing from the real dialog"));
		JTextField overlapEditor = ((JSpinner.DefaultEditor) overlap.getEditor()).getTextField();
		click(robot, overlapEditor);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_A);
		typeAscii(robot, "0");
		assertEquals(100, overlap.getValue(), "typing without Enter must leave the spinner model uncommitted");
		assertEquals("0", overlapEditor.getText(), "the typed valid spinner text must remain visible before OK");
		click(robot, findShowingButtonByText(dialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Bar Styles dialog did not close after applying overlap");
		assertEquals(0, graph.getResourceGraphSettings().getPercentBarOverlap(),
			"the OK route must commit the physically typed value before applying it");

		click(robot, barStyles);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
			.anyMatch(candidate -> candidate instanceof JDialog current && current.isShowing()
				&& ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ResourceGraph.title.barStyles").equals(current.getTitle())),
			"the second Bar Styles dialog did not open");
		JDialog invalidDialog = java.util.Arrays.stream(Window.getWindows()).filter(JDialog.class::isInstance).map(JDialog.class::cast)
			.filter(candidate -> candidate.isShowing()
				&& ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ResourceGraph.title.barStyles").equals(candidate.getTitle()))
			.findFirst().orElseThrow();
		JSpinner invalidOverlap = UiComponentWalker.flatten(invalidDialog).stream().filter(JSpinner.class::isInstance)
			.map(JSpinner.class::cast).filter(candidate -> ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ResourceGraph.dialog.percentBarOverlap").equals(candidate.getAccessibleContext().getAccessibleName()))
			.findFirst().orElseThrow();
		JTextField invalidEditor = ((JSpinner.DefaultEditor) invalidOverlap.getEditor()).getTextField();
		click(robot, invalidEditor);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_A);
		typeAscii(robot, "101");
		assertEquals(0, invalidOverlap.getValue(), "typing an out-of-range value must not change the committed model value");
		assertEquals("101", invalidEditor.getText(), "the out-of-range value must be physically typed before leaving the spinner");
		press(robot, KeyEvent.VK_TAB);
		assertEquals("101", invalidEditor.getText(), "an invalid typed value must survive focus loss until the OK validator runs");
		assertEquals(0, invalidOverlap.getValue(), "focus loss must not apply the invalid spinner text to the model");
		click(robot, findShowingButtonByText(invalidDialog, Messages.getString("ButtonText.OK")));
		String invalidOverlapMessage = ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ResourceGraph.dialog.invalidBarOverlap");
		GuiAcceptanceSupport.await(() -> findDialogContainingText(invalidOverlapMessage) != null,
			"the OK route must show an invalid overlap warning with the localized message: " + invalidOverlapMessage);
		Dialog invalidWarning = findDialogContainingText(invalidOverlapMessage);
		DialogScreenshotArtifacts.capture(invalidWarning, "issue-1179-invalid-resource-graph-overlap-warning");
		assertEquals(0, graph.getResourceGraphSettings().getPercentBarOverlap(),
			"rejecting an out-of-range value through OK must preserve the prior setting");
		click(robot, findShowingButtonByText(invalidWarning, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> !invalidWarning.isShowing(), "the overlap warning did not dismiss after physical OK");
		assertEquals(0, graph.getResourceGraphSettings().getPercentBarOverlap(),
			"dismissing the invalid-input warning must keep the prior overlap setting");
		assertTrue(resourceTree.isRowSelected(selectedResourceRow),
			"dismissing an invalid overlap warning must keep the selected Resource Graph resource");

		TimeChartPanel panel = UiComponentWalker.flatten(graph).stream().filter(TimeChartPanel.class::isInstance)
			.map(TimeChartPanel.class::cast).findFirst().orElseThrow();
		XYPlot renderedPlot = panel.getChart().getXYPlot();
		int resourceSeries = -1;
		for (int i = 0; i < renderedPlot.getDatasetCount(); i++)
			if (renderedPlot.getDataset(i) != null && Item.ALLOCATED_RESOURCE.name().equals(renderedPlot.getDataset(i).getSeriesKey(0)))
				resourceSeries = i;
		assertTrue(resourceSeries >= 0, "the rendered graph must include the allocated resource bar dataset");
		IntervalXYDataset renderedBars = (IntervalXYDataset) renderedPlot.getDataset(resourceSeries);
		assertTrue(renderedBars.getItemCount(0) > 1, "the graph fixture must span multiple timescale periods");
		double periodWidth = renderedBars.getXValue(0, 1) - renderedBars.getXValue(0, 0);
		assertEquals(periodWidth / 2D, renderedBars.getEndXValue(0, 0) - renderedBars.getStartXValue(0, 0), 1D,
			"zero overlap must render separate half-width bars in a period");

		java.util.concurrent.atomic.AtomicReference<DocumentFrame.Workspace> savedWorkspace = new java.util.concurrent.atomic.AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> savedWorkspace.set((DocumentFrame.Workspace) frame.createWorkspace(0)));
		int savedMainDivider = ((com.microproject.ui.view.views.MainView.Workspace)
			savedWorkspace.get().getMainView()).getDividerLocation();
		SwingUtilities.invokeAndWait(() -> {
			graph.getResourceGraphSettings().setPercentBarOverlap(80);
			graph.resourceGraphSettingsChanged();
			frame.getMainView().setDividerLocation(savedMainDivider == 100 ? 200 : 100);
			frame.restoreWorkspace(savedWorkspace.get(), 0);
		});
		java.util.concurrent.atomic.AtomicReference<List<Component>> restoredSplits = new java.util.concurrent.atomic.AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> restoredSplits.set(java.util.Arrays.stream(frame.getComponents())
			.filter(JSplitPane.class::isInstance).toList()));
		assertEquals(List.of(frame.getTaskInspectorSplit()), restoredSplits.get(),
			"workspace restore must replace the previous inspector split instead of leaving a stale opaque copy on top (#1447)");
		assertSame(frame.getTaskInspectorSplit(), frame.getMainView().getParent(),
			"the restored main view must sit in the frame's only inspector split");
		ChartView restoredGraph = frame.getActiveResourceGraphView();
		assertSame(graph, restoredGraph, "workspace restore must keep the active Resource Graph view attached");
		assertEquals(0, restoredGraph.getResourceGraphSettings().getPercentBarOverlap(),
			"workspace reload must restore Bar overlap on an already initialized view");
		assertEquals(savedMainDivider, frame.getMainView().getDividerLocation(),
			"restoring an existing view must retain the saved main split divider");
		TimeChartPanel restoredPanel = UiComponentWalker.flatten(restoredGraph).stream()
			.filter(TimeChartPanel.class::isInstance).map(TimeChartPanel.class::cast).findFirst().orElseThrow();
		XYPlot restoredPlot = restoredPanel.getChart().getXYPlot();
		GuiAcceptanceSupport.await(() -> hasDatasetSeries(restoredPlot, Item.ALLOCATED_RESOURCE.name()),
			"workspace restore did not rebuild the selected resource dataset; selectedRow="
				+ resourceTree.isRowSelected(selectedResourceRow) + ", visible=" + restoredGraph.isShowing()
				+ ", datasets=" + datasetSeries(restoredPlot));
		int restoredIndex = -1;
		for (int i = 0; i < restoredPlot.getDatasetCount(); i++)
			if (restoredPlot.getDataset(i) != null && Item.ALLOCATED_RESOURCE.name().equals(restoredPlot.getDataset(i).getSeriesKey(0)))
				restoredIndex = i;
		assertTrue(restoredIndex >= 0, "workspace reload must rebuild the allocated resource bar dataset; selectedRow="
			+ resourceTree.isRowSelected(selectedResourceRow) + ", datasets=" + datasetSeries(restoredPlot));
		IntervalXYDataset restoredBars = (IntervalXYDataset) restoredPlot.getDataset(restoredIndex);
		assertEquals(periodWidth / 2D, restoredBars.getEndXValue(0, 0) - restoredBars.getStartXValue(0, 0), 1D,
			"workspace reload must redraw the saved zero-overlap bar widths");
	}

	@Test
	void ribbonLinkBusyWarningPreservesExistingEdgeAndRetries(@org.junit.jupiter.api.io.TempDir Path folder) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new SwingAlertPresenter());
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("busy-link-acceptance", undo), undo);
		project.initialize(false, false);
		NormalTask existingFrom = project.createScriptedTask();
		existingFrom.setName("Existing source");
		NormalTask existingTo = project.createScriptedTask();
		existingTo.setName("Existing destination");
		NormalTask predecessor = project.createScriptedTask();
		predecessor.setName("Busy link source");
		NormalTask successor = project.createScriptedTask();
		successor.setName("Busy link destination");
		Dependency existing = DependencyService.getInstance().newDependency(existingFrom, existingTo, DependencyType.FS, 0L, this);
		project.recalculate();
		undo.clear();
		showProject(project);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null, "busy-link task table did not open");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		Gantt gantt = manager.getCurrentFrame().getGanttView().getGantt();
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, predecessor), nameColumn(sheet));
		robot.keyPress(KeyEvent.VK_SHIFT);
		try {
			click(robot, cellOnScreen(sheet, rowForTask(sheet, successor), nameColumn(sheet)));
		} finally {
			robot.keyRelease(KeyEvent.VK_SHIFT);
		}
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).equals(List.of(predecessor, successor)),
			"physical Shift-click did not select exactly the intended busy-link pair");
		String originalSelection = selectionState(sheet);
		assertEquals(1, gantt.getModel().getCache().getEdgesSize(), "fixture must render one unrelated existing edge");
		Path lockDocument = folder.resolve("busy-link.mpo");
		try (var out = Files.newOutputStream(lockDocument)) {
			assertTrue(new MpoFileImporter().saveProject(project, out));
		}
		var editor = new CollaborationSession(project, lockDocument.toString(), "busy link editor");
		var originalSession = project.getCollaborationSession();
		project.setCollaborationSession(editor);
		// CollaborationMetadataStore's .json sidecar has a sibling .lock marker. Hold an
		// actual OS file lock on this isolated fixture, as its EDT contention test does.
		Path sidecar = Path.of(editor.getSidecarFileName());
		Path marker = sidecar.resolveSibling(sidecar.getFileName().toString().replaceFirst("\\.json$", ".lock"));
		assertNotEquals(sidecar, marker);
		boolean dirtyBefore = project.isDirty();
		long[] datesBefore = {predecessor.getStart(), predecessor.getEnd(), successor.getStart(), successor.getEnd(),
			existingFrom.getStart(), existingFrom.getEnd(), existingTo.getStart(), existingTo.getEnd()};
		try (var warnings = new OwnedWarningCounter(window)) {
			try (var channel = java.nio.channels.FileChannel.open(marker,
					java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE);
				 var held = channel.tryLock()) {
				assertNotNull(held, "a real OS metadata lock must be held by the test");
				AbstractButton link = findVisibleOrOverflowButton(robot, "RibbonLink");
				GuiAcceptanceSupport.await(link::isEnabled, "Link must be enabled before metadata contention");
				var previous = manager.getLastRibbonCommandResult();
				click(robot, link);
				Dialog warning = awaitVisibleCollaborationWarning(switch (Locale.getDefault().getLanguage()) {
					case "ja" -> "共同作業のロックが使用中のため、変更できませんでした。もう一度実行してください。";
					case "en" -> "The change was not made because the collaboration lock is busy. Please try again.";
					default -> com.microproject.i18n.Messages.getString("Collaboration.LockBusy");
				});
				DialogScreenshotArtifacts.captureScreen(boundsOnScreen(warning), "ribbon-link-busy-warning");
				assertTrue(previous != manager.getLastRibbonCommandResult(), "busy Link must publish a new command outcome");
				assertEquals(RibbonCommandResult.Status.REJECTED, manager.getLastRibbonCommandResult().status());
				assertEquals("collaboration-lock-denied", manager.getLastRibbonCommandResult().reason());
				assertTrue(successor.getPredecessorList().isEmpty(), "busy Link must not create a dependency");
				assertSame(existing, existingTo.getPredecessorList().iterator().next(), "busy Link changed the existing dependency");
				assertEquals(1, gantt.getModel().getCache().getEdgesSize());
				assertArrayEquals(datesBefore, new long[] {predecessor.getStart(), predecessor.getEnd(), successor.getStart(),
					successor.getEnd(), existingFrom.getStart(), existingFrom.getEnd(), existingTo.getStart(), existingTo.getEnd()});
				assertFalse(undo.canUndo(), "busy Link must not create an undo edit");
				assertEquals(dirtyBefore, project.isDirty());
				assertEquals(originalSelection, selectionState(sheet));
				assertTrue(editor.getLocalLocks().isEmpty(), "busy Link must not leave a borrowed task lease");
				press(robot, KeyEvent.VK_ENTER);
				GuiAcceptanceSupport.await(() -> !warning.isShowing(), "Enter did not acknowledge the real busy warning");
				GuiAcceptanceSupport.await(sheet::isFocusOwner, "the table did not regain focus after the busy warning");
				assertEquals(originalSelection, selectionState(sheet));
				assertEquals(1, warnings.count(), "one rejected Link must open exactly one busy warning");
			}
			AbstractButton retry = findVisibleOrOverflowButton(robot, "RibbonLink");
			GuiAcceptanceSupport.await(retry::isEnabled, "Link remained disabled after the OS lock was released");
			click(robot, retry);
			GuiAcceptanceSupport.await(() -> successor.getPredecessorList().size() == 1
				&& gantt.getModel().getCache().getEdgesSize() == 2, "releasing contention must allow the same physical Link to succeed");
			assertSame(existing, existingTo.getPredecessorList().iterator().next());
			assertSame(predecessor, ((Dependency) successor.getPredecessorList().iterator().next()).getPredecessor());
			assertEquals(java.util.Set.of(predecessor.getUniqueId(), successor.getUniqueId()), editor.getLocalLocks());
			assertEquals(1, warnings.count(), "successful retry must not open another warning");
		} finally {
			project.setCollaborationSession(originalSession);
			editor.stop();
		}
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().isEmpty()
			&& gantt.getModel().getCache().getEdgesSize() == 1, "one Undo must remove only the retried link");
		assertSame(existing, existingTo.getPredecessorList().iterator().next());
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().size() == 1
			&& gantt.getModel().getCache().getEdgesSize() == 2, "one Redo must restore only the retried link");
		assertSame(existing, existingTo.getPredecessorList().iterator().next());
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(project, saved), "the successful retry and unrelated edge must save");
		Project reopened = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		for (String[] edge : new String[][] { {"Existing source", "Existing destination"}, {"Busy link source", "Busy link destination"} }) {
			NormalTask reloadedTarget = taskNamed(reopened, edge[1]);
			assertEquals(1, reloadedTarget.getPredecessorList().size(), "MPO reopen must retain exactly one intended edge for " + edge[1]);
			Dependency reloadedEdge = (Dependency) reloadedTarget.getPredecessorList().iterator().next();
			assertEquals(edge[0], ((Task) reloadedEdge.getPredecessor()).getName());
			assertEquals(DependencyType.Kind.FS, reloadedEdge.getDependencyKind());
			assertEquals(0L, reloadedEdge.getLag());
		}
	}

	/** Count actual newly opened owned warning windows; detach even on a failed test. */
	private static final class OwnedWarningCounter implements AutoCloseable {
		private final java.util.concurrent.atomic.AtomicInteger count = new java.util.concurrent.atomic.AtomicInteger();
		private final java.awt.event.AWTEventListener listener;

		OwnedWarningCounter(Window owner) {
			listener = event -> {
				if (event instanceof java.awt.event.WindowEvent opening
						&& opening.getID() == java.awt.event.WindowEvent.WINDOW_OPENED
						&& opening.getWindow() instanceof javax.swing.JDialog dialog && dialog.getOwner() == owner
						&& UiComponentWalker.flatten(dialog).stream().anyMatch(component ->
							component instanceof JOptionPane pane && pane.getMessageType() == JOptionPane.WARNING_MESSAGE))
					count.incrementAndGet();
			};
			Toolkit.getDefaultToolkit().addAWTEventListener(listener, java.awt.AWTEvent.WINDOW_EVENT_MASK);
		}

		int count() { return count.get(); }

		@Override public void close() { Toolkit.getDefaultToolkit().removeAWTEventListener(listener); }
	}

	@Test
	void linkAndUnlinkSelectedTasksThroughRibbonRoundTripsDependency(@org.junit.jupiter.api.io.TempDir Path folder) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		beginCommandDiagnosticCapture();
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		OutlineFixture fixture = createOutlineFixture("ribbon-link-acceptance");
		DataFactoryUndoController undo = fixture.undo();
		Project project = fixture.project();
		NormalTask predecessor = fixture.adjacentFirst();
		NormalTask successor = fixture.adjacentLast();
		showProject(project);
		// This journey explicitly covers the collapsed Task-group popup.
		SwingUtilities.invokeAndWait(() -> window.setSize(900, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"link test project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		Gantt gantt = manager.getCurrentFrame().getGanttView().getGantt();
		assertEquals(0, gantt.getModel().getCache().getEdgesSize(), "fixture must start without Gantt dependencies");
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		click(robot, cellOnScreen(sheet, rowForTask(sheet, predecessor), nameColumn(sheet)));
		robot.keyPress(KeyEvent.VK_SHIFT);
		click(robot, cellOnScreen(sheet, rowForTask(sheet, successor), nameColumn(sheet)));
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(predecessor)
				&& manager.getCurrentFrame().getSelectedImpls(false).contains(successor),
			"Shift-click did not preserve both selected tasks");
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab");
		assertFalse(RibbonGuiSupport.findVisibleOrExpand(robot, window, "RibbonTaskInformation").isEnabled(),
			"Task Information must not stay enabled for a multi-task selection");
		// The width at which the group of Link collapses depends on the label widths of the language (#2950).
		for (int width = 900; width - 50 >= MainRibbonFrame.MINIMUM_SIZE.width && showingRibbonCommand("RibbonLink"); width -= 50) {
			int narrower = width - 50;
			SwingUtilities.invokeAndWait(() -> window.setSize(narrower, 700));
			GuiAcceptanceSupport.await(() -> window.getWidth() == narrower, "the window did not narrow to " + narrower);
			robot.waitForIdle();
		}
		AbstractButton link = findVisibleOrOverflowButton(robot, "RibbonLink");
		GuiAcceptanceSupport.await(link::isEnabled, "Link remained disabled for two selected tasks");
		JPopupMenu[] linkOverflow = new JPopupMenu[1];
		SwingUtilities.invokeAndWait(() -> {
			for (Component current = link; current != null; current = current.getParent()) {
				if (current instanceof JPopupMenu popup) {
					linkOverflow[0] = popup;
					break;
				}
			}
		});
		assertTrue(linkOverflow[0] != null && linkOverflow[0].isShowing(),
				"Ribbon Link must be obtained from the visible Task overflow popup");
		String selectionBeforeLinkDispatch = spreadSheetSelectionDiagnostics(sheet);
		String selectedBeforeRefusal = selectionState(sheet);
		long[] datesBeforeRefusal = {predecessor.getStart(), predecessor.getEnd(), successor.getStart(), successor.getEnd()};
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new SwingAlertPresenter());
		undo.clear();
		Path lockDocument = folder.resolve("ribbon-link.mpo");
		try (var out = Files.newOutputStream(lockDocument)) {
			assertTrue(new MpoFileImporter().saveProject(project, out), "save the isolated collaboration fixture");
		}
		var editor = new CollaborationSession(project, lockDocument.toString(), "ribbon editor");
		var peer = new CollaborationSession(project, lockDocument.toString(), "robot link lock test");
		var originalSession = project.getCollaborationSession();
		RibbonCommandResult previousLinkOutcome;
		AbstractButton retryLink;
		var warningCounter = new OwnedWarningCounter(window);
		try {
			project.setCollaborationSession(editor);
			assertTrue(peer.tryAcquireTaskLock(successor), "a separate editor must own the successor before Link");
			assertEquals("robot link lock test", editor.describeLockOwner(successor));
			previousLinkOutcome = manager.getLastRibbonCommandResult();
			boolean dirtyBeforeRefusal = project.isDirty();
			Dialog lockWarning;
			click(robot, link);
			try {
				lockWarning = awaitTaskLockWarning(successor, "robot link lock test");
			} catch (AssertionError failure) {
				throw new AssertionError(failure.getMessage() + "; " + linkLockFailureDiagnostics(link, linkOverflow[0],
					predecessor, successor, gantt, undo, previousLinkOutcome, editor, peer)
					+ "; selectionBeforeLinkDispatch=" + selectionBeforeLinkDispatch, failure);
			}
			DialogScreenshotArtifacts.captureScreen(boundsOnScreen(lockWarning), "ribbon-link-task-lock-warning");
			assertEquals(selectedBeforeRefusal, selectionState(sheet), "a lock rejection must preserve the active range");
			assertArrayEquals(datesBeforeRefusal, new long[] {predecessor.getStart(), predecessor.getEnd(), successor.getStart(), successor.getEnd()},
				"a lock rejection must not change scheduling dates");
			assertEquals(dirtyBeforeRefusal, project.isDirty(), "a lock rejection must preserve document dirty state");
			assertTrue(successor.getPredecessorList().isEmpty(), "a lock-rejected Ribbon Link must not mutate dependencies");
			assertEquals(0, gantt.getModel().getCache().getEdgesSize(), "a lock-rejected Ribbon Link must not add a Gantt edge");
			assertEquals(RibbonCommandResult.Status.REJECTED, manager.getLastRibbonCommandResult().status(),
					"the Ribbon Link route must publish rejection while its warning remains open");
			assertEquals("collaboration-lock-denied", manager.getLastRibbonCommandResult().reason());
			assertFalse(undo.canUndo(), "a lock-rejected Ribbon Link must not create an undo edit");
			assertEquals(java.util.Set.of(successor.getUniqueId()), peer.getLocalLocks(), "rejection must preserve the peer lease");
			assertTrue(editor.getLocalLocks().isEmpty(), "rejection must release any borrowed endpoint");
			press(robot, KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> !lockWarning.isShowing(), "the Ribbon Link lock warning did not close after Enter");
			GuiAcceptanceSupport.await(sheet::isFocusOwner, "the task table did not regain focus after acknowledging the Link warning");
			assertEquals(selectedBeforeRefusal, selectionState(sheet), "warning acknowledgement changed the active range");
			assertEquals(1, warningCounter.count(), "one rejected Link must open exactly one warning");
			peer.stop(); // Retry through the same active editor session after the real owner releases its lease.
			// The modal warning can close the original overflow. Reopen it as a user would,
			// rather than clicking an enabled but detached button from the first popup.
			retryLink = findVisibleOrOverflowButton(robot, "RibbonLink");
			SwingUtilities.invokeAndWait(() -> linkOverflow[0] =
				(JPopupMenu) SwingUtilities.getAncestorOfClass(JPopupMenu.class, retryLink));
			assertTrue(linkOverflow[0] != null && linkOverflow[0].isShowing(),
				"the retry must use the visible Task overflow");
			GuiAcceptanceSupport.await(retryLink::isEnabled, "Link stayed disabled after dismissing the lock rejection");
			previousLinkOutcome = manager.getLastRibbonCommandResult();
			click(robot, retryLink);
			GuiAcceptanceSupport.await(() -> successor.getPredecessorList().size() == 1,
					"Link did not create a dependency between the selected tasks");
			GuiAcceptanceSupport.await(() -> gantt.getModel().getCache().getEdgesSize() == 1,
					"Link did not create one visible Gantt dependency");
			assertEquals(java.util.Set.of(predecessor.getUniqueId(), successor.getUniqueId()), editor.getLocalLocks(),
				"the successful retry must keep the leases for the newly linked endpoints");
		} finally {
			warningCounter.close();
			project.setCollaborationSession(originalSession);
			try { editor.stop(); } finally { peer.stop(); }
		}
		dismissTaskRibbonOverflow(robot, retryLink,
			() -> successor.getPredecessorList().size() == 1 && gantt.getModel().getCache().getEdgesSize() == 1,
			"Dismissing the Task ribbon overflow after Link must preserve the dependency");
		GuiAcceptanceSupport.await(() -> !linkOverflow[0].isShowing(),
				"Dismissing the Task ribbon overflow after Link did not close its popup");
		assertRibbonOutcome(manager, previousLinkOutcome, RibbonCommandResult.Status.CHANGED,
			predecessor.getUniqueId(), successor.getUniqueId());
		assertCommandDiagnostics("RibbonLink", "Link", List.of(predecessor.getUniqueId(), successor.getUniqueId()),
			List.of(predecessor.getUniqueId(), successor.getUniqueId()), List.of(predecessor.getUniqueId(), successor.getUniqueId()));
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, saved),
				"MPO save did not accept the project after the physical Link command");
		Project reloaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray()));
		NormalTask reloadedPredecessor = taskNamed(reloaded, "Adjacent first");
		NormalTask reloadedSuccessor = taskNamed(reloaded, "Adjacent last");
		assertEquals(1, reloadedSuccessor.getPredecessorList().size(),
				"MPO reload lost the dependency created through the ribbon");
		Dependency reloadedDependency = (Dependency) reloadedSuccessor.getPredecessorList().iterator().next();
		assertEquals("Adjacent first", ((Task) reloadedDependency.getPredecessor()).getName(),
				"MPO reload connected the successor to the wrong predecessor");
		assertTrue(reloadedSuccessor.getWbsParentTask() == null && reloadedPredecessor.getWbsParentTask() == null,
				"MPO reload changed the top-level hierarchy of linked tasks");

		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().isEmpty()
				&& gantt.getModel().getCache().getEdgesSize() == 0, "Ctrl+Z did not undo the link");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_Y);
		robot.keyRelease(KeyEvent.VK_Y);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().size() == 1
				&& gantt.getModel().getCache().getEdgesSize() == 1, "Ctrl+Y did not redo the link");
		Dependency linkedDependency = (Dependency) successor.getPredecessorList().iterator().next();
		// Microsoft Project Online Desktop Client and Project Standard/Professional 2016–2024
		// document double-clicking a Gantt link line to edit its Type. This is a
		// document-derived compatibility decision, not an observed MSP run:
		// https://support.microsoft.com/en-gb/project/change-a-task-link
		// The scheduler consequence is judged against Microsoft's scheduling guidance:
		// https://support.microsoft.com/en-us/project/how-project-schedules-tasks-behind-the-scenes
		int originalType = linkedDependency.getDependencyType();
		long originalSuccessorStart = successor.getStart();
		long originalSuccessorFinish = successor.getEnd();
		com.microproject.ui.view.model.cache.GraphicDependency graphicLink =
			(com.microproject.ui.view.model.cache.GraphicDependency) gantt.getModel().getCache().getEdgeElementAt(0);
		GuiAcceptanceSupport.await(() -> hasPaintedGanttLink(gantt, graphicLink), "Gantt dependency edge did not render");
		Rectangle edgeTarget = ganttDependencyEdgeTarget(robot, gantt, graphicLink);
		doubleClick(robot, edgeTarget);
		GuiAcceptanceSupport.await(() -> findDependencyDialog() != null, "physical Gantt dependency edge did not open DependencyDialog");
		DependencyDialog edgeDialog = findDependencyDialog();
		JComboBox<?> typeChoice = UiComponentWalker.flatten(edgeDialog).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("DependencyDialog type list is missing"));
		com.microproject.model.dependency.DependencyType.Kind initialTargetKind =
			com.microproject.model.dependency.DependencyType.Kind.SS;
		int targetTypeIndex = java.util.stream.IntStream.range(0, typeChoice.getItemCount())
			.filter(index -> Integer.valueOf(initialTargetKind.code()).equals(
				com.microproject.model.dependency.DependencyType.mapStringToValue(
					String.valueOf(typeChoice.getItemAt(index)))))
			.findFirst().orElseThrow(() -> new AssertionError("DependencyDialog has no SS link type"));
		click(robot, typeChoice);
		press(robot, KeyEvent.VK_HOME);
		for (int index = 0; index < targetTypeIndex; index++) press(robot, KeyEvent.VK_DOWN);
		press(robot, KeyEvent.VK_ENTER);
		click(robot, findVisibleButton(edgeDialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> linkedDependency.getDependencyType() != originalType,
			"applying a changed type from the physical Gantt edge dialog did not update the dependency");
		int changedType = linkedDependency.getDependencyType();
		long changedSuccessorStart = successor.getStart();
		long changedSuccessorFinish = successor.getEnd();
		com.microproject.model.dependency.DependencyType.Kind changedKind =
			com.microproject.model.dependency.DependencyType.Kind.fromCode(changedType);
		assertEquals(changedKind.code(), changedType, "the selected alternate must resolve to an exact dependency kind");
		if (changedKind == com.microproject.model.dependency.DependencyType.Kind.SS
				|| changedKind == com.microproject.model.dependency.DependencyType.Kind.FS) {
			assertNotEquals(originalSuccessorStart, changedSuccessorStart,
				"changing to SS/FS must recalculate the successor start");
		} else {
			assertNotEquals(originalSuccessorFinish, changedSuccessorFinish,
				"changing to FF/SF must recalculate the successor finish");
		}
		assertEquals(1, gantt.getModel().getCache().getEdgesSize(), "changing a dependency type must retain its Gantt edge");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> linkedDependency.getDependencyType() == originalType
			&& successor.getStart() == originalSuccessorStart, "one Undo did not restore the dependency type and schedule");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> linkedDependency.getDependencyType() == changedType
			&& successor.getStart() == changedSuccessorStart, "one Redo did not restore the changed dependency type and schedule");
		ByteArrayOutputStream changedTypeSnapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, changedTypeSnapshot), "MPO save rejected the changed dependency type");
		Project changedTypeReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(changedTypeSnapshot.toByteArray()));
		Dependency reloadedChangedType = (Dependency) taskNamed(changedTypeReload, "Adjacent last").getPredecessorList().iterator().next();
		assertEquals(changedType, reloadedChangedType.getDependencyType(), "MPO reload lost the dependency type edited from the Gantt edge");

		// Exercise the remaining documented FF and SF link types through the same
		// physical Gantt edge and DependencyDialog route. Link scheduling rules are
		// derived from Microsoft Project Desktop documentation, not an MSP run.
		for (com.microproject.model.dependency.DependencyType.Kind targetKind : List.of(
				com.microproject.model.dependency.DependencyType.Kind.FF,
				com.microproject.model.dependency.DependencyType.Kind.SF)) {
			long priorStart = successor.getStart();
			long priorFinish = successor.getEnd();
			int priorType = linkedDependency.getDependencyType();
			com.microproject.ui.view.model.cache.GraphicDependency currentGraphicDependency =
				(com.microproject.ui.view.model.cache.GraphicDependency) gantt.getModel().getCache().getEdgeElementAt(0);
			GuiAcceptanceSupport.await(() -> hasPaintedGanttLink(gantt, currentGraphicDependency),
				"Gantt dependency edge did not render for " + targetKind);
			Rectangle currentEdgeTarget = ganttDependencyEdgeTarget(robot, gantt, currentGraphicDependency);
			doubleClick(robot, currentEdgeTarget);
			GuiAcceptanceSupport.await(() -> findDependencyDialog() != null,
				"physical Gantt dependency edge did not open DependencyDialog for " + targetKind);
			DependencyDialog typeDialog = findDependencyDialog();
			JComboBox<?> typeCombo = UiComponentWalker.flatten(typeDialog).stream()
				.filter(JComboBox.class::isInstance).map(JComboBox.class::cast).findFirst()
				.orElseThrow(() -> new AssertionError("DependencyDialog type list is missing for " + targetKind));
			int targetIndex = java.util.stream.IntStream.range(0, typeCombo.getItemCount())
				.filter(index -> Integer.valueOf(targetKind.code()).equals(
					com.microproject.model.dependency.DependencyType.mapStringToValue(
						String.valueOf(typeCombo.getItemAt(index)))))
				.findFirst().orElseThrow(() -> new AssertionError("DependencyDialog is missing " + targetKind));
			click(robot, typeCombo);
			press(robot, KeyEvent.VK_HOME);
			for (int index = 0; index < targetIndex; index++) press(robot, KeyEvent.VK_DOWN);
			press(robot, KeyEvent.VK_ENTER);
			click(robot, findVisibleButton(typeDialog, Messages.getString("ButtonText.OK")));
			GuiAcceptanceSupport.await(() -> linkedDependency.getDependencyType() == targetKind.code(),
				"physical DependencyDialog edit did not apply " + targetKind);
			long targetStart = successor.getStart();
			long targetFinish = successor.getEnd();
			assertEquals(targetKind.code(), linkedDependency.getDependencyType(), "dependency kind code mismatch for " + targetKind);
			if (targetKind == com.microproject.model.dependency.DependencyType.Kind.FF
					|| targetKind == com.microproject.model.dependency.DependencyType.Kind.SF) {
				long requiredPredecessorDate = targetKind == com.microproject.model.dependency.DependencyType.Kind.FF
					? predecessor.getEnd() : predecessor.getStart();
				// SF compares working time: a finish at the end of the previous working period meets a start.
				assertTrue(targetKind == com.microproject.model.dependency.DependencyType.Kind.FF
						? targetFinish >= requiredPredecessorDate
						: successor.getEffectiveWorkCalendar().compare(requiredPredecessorDate, targetFinish, false) <= 0,
					targetKind + " successor finish must be on or after the predecessor's "
						+ (targetKind == com.microproject.model.dependency.DependencyType.Kind.FF ? "finish" : "start"));
			} else {
				assertNotEquals(priorStart, targetStart, targetKind + " must recalculate successor start");
			}
			assertEquals(1, gantt.getModel().getCache().getEdgesSize(), "editing " + targetKind + " must retain its Gantt edge");
			press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> linkedDependency.getDependencyType() == priorType
				&& successor.getStart() == priorStart && successor.getEnd() == priorFinish,
				"one Undo did not restore the dependency and schedule for " + targetKind);
			press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
			GuiAcceptanceSupport.await(() -> linkedDependency.getDependencyType() == targetKind.code()
				&& successor.getStart() == targetStart && successor.getEnd() == targetFinish,
				"one Redo did not restore the dependency and schedule for " + targetKind);
			ByteArrayOutputStream typeSnapshot = new ByteArrayOutputStream();
			assertTrue(new MpoFileImporter().saveProject(project, typeSnapshot), "MPO save rejected " + targetKind);
			Project typeReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(typeSnapshot.toByteArray()));
			Dependency reloadedType = (Dependency) taskNamed(typeReload, "Adjacent last").getPredecessorList().iterator().next();
			assertEquals(targetKind.code(), reloadedType.getDependencyType(), "MPO reload lost " + targetKind);
		}

		long typeChangedSuccessorStart = successor.getStart();
		long typeChangedSuccessorFinish = successor.getEnd();
		long originalLag = linkedDependency.getLag();
		assertEquals(0L, com.microproject.datatype.Duration.millis(originalLag),
			"the fixture dependency must start with semantically zero lag");
		long workdayMillis = Math.round(project.getDurationDefaults().minutesPerDay() * 60_000.0d);
		com.microproject.ui.view.model.cache.GraphicDependency lagGraphicDependency =
			(com.microproject.ui.view.model.cache.GraphicDependency) gantt.getModel().getCache().getEdgeElementAt(0);
		GuiAcceptanceSupport.await(() -> hasPaintedGanttLink(gantt, lagGraphicDependency),
			"Gantt dependency edge did not render for lag editing");
		Rectangle lagEdgeTarget = ganttDependencyEdgeTarget(robot, gantt, lagGraphicDependency);
		doubleClick(robot, lagEdgeTarget);
		GuiAcceptanceSupport.await(() -> findDependencyDialog() != null,
			"physical Gantt dependency edge did not reopen DependencyDialog for lag editing");
		DependencyDialog lagDialog = findDependencyDialog();
		JTextField lagField = UiComponentWalker.flatten(lagDialog).stream()
			.filter(JTextField.class::isInstance).map(JTextField.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("DependencyDialog lag field is missing"));
		click(robot, lagField);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_A);
		press(robot, KeyEvent.VK_1);
		press(robot, KeyEvent.VK_D);
		click(robot, findVisibleButton(lagDialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> com.microproject.datatype.Duration.millis(linkedDependency.getLag()) != 0L,
			"applying a positive lag from the physical Gantt edge dialog did not update the dependency");
		long changedLag = linkedDependency.getLag();
		long laggedSuccessorStart = successor.getStart();
		long laggedSuccessorFinish = successor.getEnd();
		assertEquals(workdayMillis, com.microproject.datatype.Duration.millis(changedLag),
			"entering 1d must set one project workday of lag");
		assertNotEquals(typeChangedSuccessorStart, laggedSuccessorStart,
			"a positive one-day dependency lag must recalculate the successor schedule");
		assertEquals(1, gantt.getModel().getCache().getEdgesSize(), "changing dependency lag must retain its Gantt edge");
		click(robot, cellOnScreen(sheet, rowForTask(sheet, predecessor), nameColumn(sheet)));
		String beforeLagUndoDiagnostic = lagUndoDiagnostic(project, linkedDependency, successor);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		String immediatelyAfterLagUndoDiagnostic = lagUndoDiagnostic(project, linkedDependency, successor);
		System.out.println("[lag Undo diagnostic] before Ctrl+Z: " + beforeLagUndoDiagnostic);
		System.out.println("[lag Undo diagnostic] immediately after Ctrl+Z: " + immediatelyAfterLagUndoDiagnostic);
		awaitLagUndoDiagnostic("dependency lag", () -> com.microproject.datatype.Duration.millis(linkedDependency.getLag())
				== com.microproject.datatype.Duration.millis(originalLag),
			project, linkedDependency, successor);
		awaitLagUndoDiagnostic("successor start", () -> successor.getStart() == typeChangedSuccessorStart,
			project, linkedDependency, successor);
		awaitLagUndoDiagnostic("successor finish", () -> successor.getEnd() == typeChangedSuccessorFinish,
			project, linkedDependency, successor);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> com.microproject.datatype.Duration.millis(linkedDependency.getLag())
				== com.microproject.datatype.Duration.millis(changedLag)
			&& successor.getStart() == laggedSuccessorStart && successor.getEnd() == laggedSuccessorFinish,
			"one Redo did not restore the dependency lag and schedule");
		ByteArrayOutputStream changedLagSnapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, changedLagSnapshot), "MPO save rejected the changed dependency lag");
		Project changedLagReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(changedLagSnapshot.toByteArray()));
		Dependency reloadedChangedLag = (Dependency) taskNamed(changedLagReload, "Adjacent last").getPredecessorList().iterator().next();
		assertEquals(com.microproject.datatype.Duration.millis(changedLag),
			com.microproject.datatype.Duration.millis(reloadedChangedLag.getLag()),
			"MPO reload lost the dependency lag edited from the Gantt edge");
		assertEquals(linkedDependency.getDependencyType(), reloadedChangedLag.getDependencyType(),
			"MPO reload changed the dependency type after lag editing");

		// Microsoft defines negative lag as lead/overlap. This is a
		// document-derived compatibility decision, not an observed MSP run:
		// https://support.microsoft.com/en-us/project/add-lead-or-lag-time-to-a-task
		com.microproject.ui.view.model.cache.GraphicDependency fsGraphicDependency =
			(com.microproject.ui.view.model.cache.GraphicDependency) gantt.getModel().getCache().getEdgeElementAt(0);
		GuiAcceptanceSupport.await(() -> hasPaintedGanttLink(gantt, fsGraphicDependency),
			"Gantt dependency edge did not render for FS lead setup");
		Rectangle fsEdgeTarget = ganttDependencyEdgeTarget(robot, gantt, fsGraphicDependency);
		doubleClick(robot, fsEdgeTarget);
		GuiAcceptanceSupport.await(() -> findDependencyDialog() != null,
			"physical Gantt dependency edge did not reopen DependencyDialog for FS lead setup");
		DependencyDialog fsDialog = findDependencyDialog();
		JComboBox<?> fsTypeChoice = UiComponentWalker.flatten(fsDialog).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("DependencyDialog type list is missing for FS lead setup"));
		int fsTypeIndex = java.util.stream.IntStream.range(0, fsTypeChoice.getItemCount())
			.filter(index -> Integer.valueOf(com.microproject.model.dependency.DependencyType.Kind.FS.code()).equals(
				com.microproject.model.dependency.DependencyType.mapStringToValue(
					String.valueOf(fsTypeChoice.getItemAt(index)))))
			.findFirst().orElseThrow(() -> new AssertionError("DependencyDialog is missing FS for lead setup"));
		click(robot, fsTypeChoice);
		press(robot, KeyEvent.VK_HOME);
		for (int index = 0; index < fsTypeIndex; index++) press(robot, KeyEvent.VK_DOWN);
		press(robot, KeyEvent.VK_ENTER);
		click(robot, findVisibleButton(fsDialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> linkedDependency.getDependencyType()
			== com.microproject.model.dependency.DependencyType.Kind.FS.code(),
			"physical DependencyDialog did not apply FS before lead editing");
		long positiveSuccessorStart = successor.getStart();
		long positiveSuccessorFinish = successor.getEnd();
		long leadBoundary = linkedDependency.getEffectiveWorkCalendar()
			.add(predecessor.getEnd(), -workdayMillis, false);
		long expectedLeadSuccessorStart = Math.max(project.getStart(), successor.calcOffsetFrom(
			leadBoundary, leadBoundary, false, false, successor.isMilestone()));
		java.util.Map<Long, int[]> dependencyCounts = project.getTaskList().stream()
			.collect(java.util.stream.Collectors.toMap(Task::getUniqueId,
				task -> new int[] { task.getDependencyList(true).size(), task.getDependencyList(false).size() }));
		java.util.Map<Long, long[]> unrelatedTaskDates = project.getTaskList().stream()
			.map(Task.class::cast)
			.filter(task -> task != predecessor && task != successor)
			.collect(java.util.stream.Collectors.toMap(Task::getUniqueId,
				task -> new long[] { task.getStart(), task.getEnd() }));
		com.microproject.ui.view.model.cache.GraphicDependency leadGraphicDependency =
			(com.microproject.ui.view.model.cache.GraphicDependency) gantt.getModel().getCache().getEdgeElementAt(0);
		GuiAcceptanceSupport.await(() -> hasPaintedGanttLink(gantt, leadGraphicDependency),
			"Gantt dependency edge did not render for negative lag editing");
		Rectangle leadEdgeTarget = ganttDependencyEdgeTarget(robot, gantt, leadGraphicDependency);
		doubleClick(robot, leadEdgeTarget);
		GuiAcceptanceSupport.await(() -> findDependencyDialog() != null,
			"physical Gantt dependency edge did not reopen DependencyDialog for negative lag editing");
		DependencyDialog leadDialog = findDependencyDialog();
		JTextField leadField = UiComponentWalker.flatten(leadDialog).stream()
			.filter(JTextField.class::isInstance).map(JTextField.class::cast).findFirst()
			.orElseThrow(() -> new AssertionError("DependencyDialog lag field is missing for negative lag"));
		click(robot, leadField);
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_A);
		press(robot, KeyEvent.VK_MINUS);
		press(robot, KeyEvent.VK_1);
		press(robot, KeyEvent.VK_D);
		click(robot, findVisibleButton(leadDialog, Messages.getString("ButtonText.OK")));
		GuiAcceptanceSupport.await(() -> com.microproject.datatype.Duration.millis(linkedDependency.getLag()) < 0L,
			"applying -1d from the physical Gantt edge dialog did not create a lead");
		long leadLag = linkedDependency.getLag();
		long leadSuccessorStart = successor.getStart();
		long leadSuccessorFinish = successor.getEnd();
		assertEquals(com.microproject.model.dependency.DependencyType.Kind.FS.code(), linkedDependency.getDependencyType(),
			"the physical lead edit must retain FS type");
		assertEquals(-workdayMillis, com.microproject.datatype.Duration.millis(leadLag),
			"entering -1d must set one project workday of lead");
		assertNotEquals(positiveSuccessorStart, leadSuccessorStart,
			"a negative one-day dependency lag must recalculate the successor start");
		assertNotEquals(positiveSuccessorFinish, leadSuccessorFinish,
			"a negative one-day dependency lag must recalculate the successor finish");
		assertEquals(expectedLeadSuccessorStart, leadSuccessorStart,
			"FS -1d must schedule at the later of the calendar-adjusted lead boundary and project start");
		assertEquals(1, gantt.getModel().getCache().getEdgesSize(), "negative lag must retain its Gantt edge");
		assertEquals(predecessor, linkedDependency.getPredecessor(), "lead edit changed the predecessor identity");
		assertEquals(successor, linkedDependency.getSuccessor(), "lead edit changed the successor identity");
		for (Task task : project.getTaskList().stream().map(Task.class::cast).toList()) {
			if (task == predecessor || task == successor) continue;
			long[] priorDates = unrelatedTaskDates.get(task.getUniqueId());
			assertNotNull(priorDates, "the fixture's unrelated task set changed");
			assertEquals(priorDates[0], task.getStart(), "lead edit changed unrelated task start: " + task.getName());
			assertEquals(priorDates[1], task.getEnd(), "lead edit changed unrelated task finish: " + task.getName());
		}
		for (Task task : project.getTaskList()) {
			int[] priorCounts = dependencyCounts.get(task.getUniqueId());
			assertNotNull(priorCounts, "the fixture's task graph changed during lead edit");
			assertEquals(priorCounts[0], task.getDependencyList(true).size(),
				"lead edit changed predecessor adjacency count: " + task.getName());
			assertEquals(priorCounts[1], task.getDependencyList(false).size(),
				"lead edit changed successor adjacency count: " + task.getName());
		}
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> com.microproject.datatype.Duration.millis(linkedDependency.getLag())
				== com.microproject.datatype.Duration.millis(changedLag)
			&& linkedDependency.getDependencyType() == com.microproject.model.dependency.DependencyType.Kind.FS.code()
			&& successor.getStart() == positiveSuccessorStart && successor.getEnd() == positiveSuccessorFinish,
			"one Undo did not restore the prior dependency type, lag, and successor schedule");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> com.microproject.datatype.Duration.millis(linkedDependency.getLag())
				== com.microproject.datatype.Duration.millis(leadLag)
			&& linkedDependency.getDependencyType() == com.microproject.model.dependency.DependencyType.Kind.FS.code()
			&& successor.getStart() == leadSuccessorStart && successor.getEnd() == leadSuccessorFinish,
			"one Redo did not restore the FS negative lag and successor schedule");
		ByteArrayOutputStream leadSnapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, leadSnapshot), "MPO save rejected the negative dependency lag");
		Project leadReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(leadSnapshot.toByteArray()));
		NormalTask reloadedLeadPredecessor = taskNamed(leadReload, "Adjacent first");
		NormalTask reloadedLeadSuccessor = taskNamed(leadReload, "Adjacent last");
		assertEquals(1, reloadedLeadSuccessor.getPredecessorList().size(), "MPO reload lost the lead dependency");
		Dependency reloadedLead = (Dependency) reloadedLeadSuccessor.getPredecessorList().iterator().next();
		assertEquals(reloadedLeadPredecessor, reloadedLead.getPredecessor(), "MPO reload changed the lead predecessor identity");
		assertEquals(reloadedLeadSuccessor, reloadedLead.getSuccessor(), "MPO reload changed the lead successor identity");
		assertEquals(com.microproject.datatype.Duration.millis(leadLag),
			com.microproject.datatype.Duration.millis(reloadedLead.getLag()), "MPO reload lost the negative lag");
		assertEquals(com.microproject.model.dependency.DependencyType.Kind.FS.code(), reloadedLead.getDependencyType(),
			"MPO reload changed the lead dependency type");
		assertEquals(leadSuccessorStart, reloadedLeadSuccessor.getStart(), "MPO reload changed the lead successor start");
		assertEquals(leadSuccessorFinish, reloadedLeadSuccessor.getEnd(), "MPO reload changed the lead successor finish");

		click(robot, cellOnScreen(sheet, rowForTask(sheet, predecessor), nameColumn(sheet)));
		robot.keyPress(KeyEvent.VK_SHIFT);
		click(robot, cellOnScreen(sheet, rowForTask(sheet, successor), nameColumn(sheet)));
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> {
			java.util.Set<Long> selectedIds = manager.getCurrentFrame().getSelectedImpls(false).stream()
				.map(Task.class::cast).map(Task::getUniqueId).collect(java.util.stream.Collectors.toSet());
			return selectedIds.contains(predecessor.getUniqueId()) && selectedIds.contains(successor.getUniqueId());
		}, "physical Shift-click did not select both stable task IDs before Unlink");
		AbstractButton unlink = findVisibleOrOverflowButton(robot, "RibbonUnlink");
		GuiAcceptanceSupport.await(unlink::isEnabled, "Unlink became disabled for the two selected tasks");
		RibbonCommandResult previousUnlinkOutcome = manager.getLastRibbonCommandResult();
		click(robot, unlink);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().isEmpty(),
				"Unlink did not remove the dependency between the selected tasks");
		GuiAcceptanceSupport.await(() -> gantt.getModel().getCache().getEdgesSize() == 0,
				"Unlink did not remove the visible Gantt dependency");
		assertRibbonOutcome(manager, previousUnlinkOutcome, RibbonCommandResult.Status.CHANGED,
			predecessor.getUniqueId(), successor.getUniqueId());
		assertCommandDiagnostics("RibbonUnlink", "Unlink", List.of(predecessor.getUniqueId(), successor.getUniqueId()),
			List.of(predecessor.getUniqueId(), successor.getUniqueId()), List.of(predecessor.getUniqueId(), successor.getUniqueId()));
		ByteArrayOutputStream unlinkedSnapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, unlinkedSnapshot),
				"MPO save did not accept the project after the physical Unlink command");
		Project unlinkedReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(unlinkedSnapshot.toByteArray()));
		assertEquals(0, taskNamed(unlinkedReload, "Adjacent last").getPredecessorList().size(),
				"MPO reload restored the dependency removed through the ribbon");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().size() == 1
				&& gantt.getModel().getCache().getEdgesSize() == 1, "Ctrl+Z did not undo Unlink");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().isEmpty()
				&& gantt.getModel().getCache().getEdgesSize() == 0, "Ctrl+Y did not redo Unlink");

		// Microsoft documents Ctrl+F2 for Link and Ctrl+Shift+F2 for Unlink.
		// Exercise those root-pane routes physically against the same selected tasks
		// and canonical actions used by the ribbon buttons above.
		SwingUtilities.invokeAndWait(sheet::requestFocusInWindow);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(predecessor)
				&& manager.getCurrentFrame().getSelectedImpls(false).contains(successor),
			"the ribbon routes must leave both intended task IDs selected for keyboard Link");
		RibbonCommandResult beforeShortcutLink = manager.getLastRibbonCommandResult();
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().size() == 1
				&& gantt.getModel().getCache().getEdgesSize() == 1, "Ctrl+F2 did not link the selected tasks");
		assertRibbonOutcome(manager, beforeShortcutLink, RibbonCommandResult.Status.CHANGED,
			predecessor.getUniqueId(), successor.getUniqueId());
		assertEquals("Link", manager.getLastRibbonCommandResult().commandId(),
			"Ctrl+F2 must reach the canonical Link action used by Ribbon Link");
		assertTrue(manager.getCurrentFrame().getSelectedImpls(false).contains(predecessor)
				&& manager.getCurrentFrame().getSelectedImpls(false).contains(successor),
			"Ctrl+F2 must preserve the selected task identities");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().isEmpty()
				&& gantt.getModel().getCache().getEdgesSize() == 0, "one Undo did not revert Ctrl+F2 Link");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().size() == 1
				&& gantt.getModel().getCache().getEdgesSize() == 1, "one Redo did not restore Ctrl+F2 Link");
		ByteArrayOutputStream shortcutLinkedSnapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, shortcutLinkedSnapshot),
			"MPO save rejected the dependency created through Ctrl+F2");
		Project shortcutLinkedReload = new MpoFileImporter().loadProject(
			new ByteArrayInputStream(shortcutLinkedSnapshot.toByteArray()));
		Dependency shortcutReloadedDependency = (Dependency) taskNamed(shortcutLinkedReload, "Adjacent last")
				.getPredecessorList().iterator().next();
		assertEquals("Adjacent first", ((Task) shortcutReloadedDependency.getPredecessor()).getName(),
			"MPO reload changed the dependency endpoint created through Ctrl+F2");

		RibbonCommandResult beforeShortcutUnlink = manager.getLastRibbonCommandResult();
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().isEmpty()
				&& gantt.getModel().getCache().getEdgesSize() == 0, "Ctrl+Shift+F2 did not unlink the selected tasks");
		assertRibbonOutcome(manager, beforeShortcutUnlink, RibbonCommandResult.Status.CHANGED,
			predecessor.getUniqueId(), successor.getUniqueId());
		assertEquals("Unlink", manager.getLastRibbonCommandResult().commandId(),
			"Ctrl+Shift+F2 must reach the canonical Unlink action used by Ribbon Unlink");
		assertTrue(manager.getCurrentFrame().getSelectedImpls(false).contains(predecessor)
				&& manager.getCurrentFrame().getSelectedImpls(false).contains(successor),
			"Ctrl+Shift+F2 must preserve the selected task identities");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().size() == 1
				&& gantt.getModel().getCache().getEdgesSize() == 1, "one Undo did not revert Ctrl+Shift+F2 Unlink");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> successor.getPredecessorList().isEmpty()
				&& gantt.getModel().getCache().getEdgesSize() == 0, "one Redo did not restore Ctrl+Shift+F2 Unlink");
		ByteArrayOutputStream shortcutUnlinkedSnapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, shortcutUnlinkedSnapshot),
			"MPO save rejected the dependency removal through Ctrl+Shift+F2");
		Project shortcutUnlinkedReload = new MpoFileImporter().loadProject(
			new ByteArrayInputStream(shortcutUnlinkedSnapshot.toByteArray()));
		assertEquals(0, taskNamed(shortcutUnlinkedReload, "Adjacent last").getPredecessorList().size(),
			"MPO reload restored the dependency removed through Ctrl+Shift+F2");
	}

	@Test
	void ribbonLinkRejectsCycleWithoutChangingExistingDependenciesOrSchedules() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		beginCommandDiagnosticCapture();
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousBatchMode = Environment.isBatchMode();
		Environment.setNewLook(true);
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new SwingAlertPresenter());
		OutlineFixture fixture = createOutlineFixture("ribbon-link-cycle-acceptance");
		DataFactoryUndoController undo = fixture.undo();
		Project project = fixture.project();
		NormalTask a = project.createScriptedTask();
		a.setName("Cycle A");
		NormalTask b = project.createScriptedTask();
		b.setName("Cycle B");
		NormalTask c = project.createScriptedTask();
		c.setName("Cycle C");
		NormalTask unrelated = project.createScriptedTask();
		unrelated.setName("Cycle unrelated");
		project.recalculate();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"cycle test project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		Gantt gantt = manager.getCurrentFrame().getGanttView().getGantt();
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		assertTrue(isTaskVisible(sheet, a) && isTaskVisible(sheet, b) && isTaskVisible(sheet, c),
			"the three independent cycle tasks must be visible in the spreadsheet");
		assertEquals(0, gantt.getModel().getCache().getEdgesSize(), "cycle fixture must start without Gantt dependencies");
		undo.clear();
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab for cycle links");
		click(robot, cellOnScreen(sheet, rowForTask(sheet, a), nameColumn(sheet)));
		robot.keyPress(KeyEvent.VK_SHIFT);
		click(robot, cellOnScreen(sheet, rowForTask(sheet, b), nameColumn(sheet)));
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(a)
				&& manager.getCurrentFrame().getSelectedImpls(false).contains(b),
			"physical selection did not include Cycle A and Cycle B");
		AbstractButton link = findVisibleOrOverflowButton(robot, "RibbonLink");
		GuiAcceptanceSupport.await(link::isEnabled, "Link remained disabled for Cycle A and Cycle B");
		RibbonCommandResult previous = manager.getLastRibbonCommandResult();
		click(robot, link);
		GuiAcceptanceSupport.await(() -> b.getPredecessorList().size() == 1
				&& gantt.getModel().getCache().getEdgesSize() == 1, "physical Ribbon Link did not create A→B");
		assertRibbonOutcome(manager, previous, RibbonCommandResult.Status.CHANGED, a.getUniqueId(), b.getUniqueId());

		click(robot, cellOnScreen(sheet, rowForTask(sheet, b), nameColumn(sheet)));
		robot.keyPress(KeyEvent.VK_SHIFT);
		click(robot, cellOnScreen(sheet, rowForTask(sheet, c), nameColumn(sheet)));
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(b)
				&& manager.getCurrentFrame().getSelectedImpls(false).contains(c),
			"physical selection did not include Cycle B and Cycle C");
		link = findVisibleOrOverflowButton(robot, "RibbonLink");
		GuiAcceptanceSupport.await(link::isEnabled, "Link remained disabled for Cycle B and Cycle C");
		previous = manager.getLastRibbonCommandResult();
		click(robot, link);
		GuiAcceptanceSupport.await(() -> c.getPredecessorList().size() == 1
				&& gantt.getModel().getCache().getEdgesSize() == 2, "physical Ribbon Link did not create B→C");
		assertRibbonOutcome(manager, previous, RibbonCommandResult.Status.CHANGED, b.getUniqueId(), c.getUniqueId());
		assertSame(a, ((Dependency) b.getPredecessorList().iterator().next()).getPredecessor(), "the first link must be A→B");
		assertSame(b, ((Dependency) c.getPredecessorList().iterator().next()).getPredecessor(), "the second link must be B→C");

		long aStart = a.getStart(), aFinish = a.getEnd();
		long bStart = b.getStart(), bFinish = b.getEnd();
		long cStart = c.getStart(), cFinish = c.getEnd();
		long unrelatedStart = unrelated.getStart(), unrelatedFinish = unrelated.getEnd();
		boolean undoAvailable = undo.canUndo(), redoAvailable = undo.canRedo();
		String undoName = undo.getUndoName(), redoName = undo.getRedoName();
		assertTrue(undoAvailable, "the successful chain links must be undoable before the cycle attempt");

		// Link orders its endpoints by visible row order, not by Ctrl-click order.
		// Put C before A in the active projection so the physical ribbon command
		// actually attempts C→A and exercises the cycle guard.
		taskSortViewToRestore = manager.getCurrentFrame().topTransformConfiguration();
		previousTaskSortSpec = taskSortViewToRestore.getTransform().getTaskSortSpec();
		SwingUtilities.invokeAndWait(() -> taskSortViewToRestore.getTransform().setTaskSortSpec(new TaskSortSpec(
			List.of(new TaskSortSpec.Key("Sorter.Name", false)), false)));
		GuiAcceptanceSupport.await(() -> visibleTaskOrder(sheet).indexOf("Cycle C")
				< visibleTaskOrder(sheet).indexOf("Cycle A"),
			"descending Name projection did not place Cycle C before Cycle A; rows=" + visibleTaskOrder(sheet));

		click(robot, cellOnScreen(sheet, rowForTask(sheet, c), nameColumn(sheet)));
		robot.keyPress(KeyEvent.VK_CONTROL);
		click(robot, cellOnScreen(sheet, rowForTask(sheet, a), nameColumn(sheet)));
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> {
			java.util.Set<NormalTask> selected = manager.getCurrentFrame().getSelectedImpls(false).stream()
				.map(NormalTask.class::cast).collect(java.util.stream.Collectors.toSet());
			return selected.size() == 2 && selected.contains(a) && selected.contains(c);
		}, "physical Ctrl-click did not select exactly Cycle C and Cycle A");
		link = findVisibleOrOverflowButton(robot, "RibbonLink");
		GuiAcceptanceSupport.await(link::isEnabled, "Link remained disabled for Cycle C and Cycle A");
		previous = manager.getLastRibbonCommandResult();
		click(robot, link);
		String circularWarning = Messages.getString("Message.circularDependency");
		Dialog warningDialog = awaitCircularWarning(circularWarning);
		assertTrue(dialogText(warningDialog).contains(circularWarning),
			"cycle rejection must display the localized circular-dependency warning");
		captureDialog(robot, warningDialog, "ribbon-link-cycle-warning.png");
		dismissDialog(robot, warningDialog);
		RibbonCommandResult previousCycleAttempt = previous;
		GuiAcceptanceSupport.await(() -> manager.getLastRibbonCommandResult() != previousCycleAttempt
				&& manager.getLastRibbonCommandResult().status() == RibbonCommandResult.Status.REJECTED
				&& "invalid-association".equals(manager.getLastRibbonCommandResult().reason()),
			"physical Ribbon Link did not publish a command result; selected="
				+ manager.getCurrentFrame().getSelectedImpls(false).stream()
					.map(NormalTask.class::cast).map(NormalTask::getName).toList()
				+ "; view=" + visibleTaskOrder(sheet) + "; result=" + manager.getLastRibbonCommandResult());
		RibbonCommandResult rejected = manager.getLastRibbonCommandResult();
		assertEquals(RibbonCommandResult.Status.REJECTED, rejected.status(), "cycle Link must publish a semantic rejection");
		assertEquals("invalid-association", rejected.reason(), "cycle Link must report the association validation rejection");
		assertEquals(List.of(c.getUniqueId(), a.getUniqueId()), rejected.selectedTaskIds(),
			"cycle rejection must identify the selected endpoint tasks");
		assertEquals(1, b.getPredecessorList().size(), "cycle rejection changed B's predecessor adjacency");
		assertEquals(1, c.getPredecessorList().size(), "cycle rejection changed C's predecessor adjacency");
		assertTrue(a.getPredecessorList().isEmpty(), "cycle rejection inserted C→A into A's predecessor adjacency");
		assertTrue(c.getSuccessorList().isEmpty(), "cycle rejection inserted C→A into C's successor adjacency");
		assertSame(a, ((Dependency) b.getPredecessorList().iterator().next()).getPredecessor(), "cycle rejection changed A→B");
		assertSame(b, ((Dependency) c.getPredecessorList().iterator().next()).getPredecessor(), "cycle rejection changed B→C");
		assertEquals(2, gantt.getModel().getCache().getEdgesSize(), "cycle rejection changed the existing Gantt edge count");
		java.util.Set<String> renderedEdges = java.util.stream.IntStream.range(0, gantt.getModel().getCache().getEdgesSize())
			.mapToObj(index -> (com.microproject.ui.view.model.cache.GraphicDependency)
				gantt.getModel().getCache().getEdgeElementAt(index))
			.map(edge -> ((Task) edge.getPredecessor().getNode().getImpl()).getName() + "→"
				+ ((Task) edge.getSuccessor().getNode().getImpl()).getName())
			.collect(java.util.stream.Collectors.toSet());
		assertEquals(java.util.Set.of("Cycle A→Cycle B", "Cycle B→Cycle C"), renderedEdges,
			"Gantt must retain exactly the two original directed dependency edges");
		assertEquals(aStart, a.getStart()); assertEquals(aFinish, a.getEnd());
		assertEquals(bStart, b.getStart()); assertEquals(bFinish, b.getEnd());
		assertEquals(cStart, c.getStart()); assertEquals(cFinish, c.getEnd());
		assertEquals(unrelatedStart, unrelated.getStart()); assertEquals(unrelatedFinish, unrelated.getEnd());
		assertEquals(undoAvailable, undo.canUndo(), "cycle rejection changed Undo availability");
		assertEquals(redoAvailable, undo.canRedo(), "cycle rejection changed Redo availability");
		assertEquals(undoName, undo.getUndoName(), "cycle rejection changed the Undo edit name");
		assertEquals(redoName, undo.getRedoName(), "cycle rejection changed the Redo edit name");

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(project, saved), "MPO save rejected the cycle-safe dependency chain");
		Project reloaded = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		reloaded.recalculate();
		NormalTask reloadedA = taskNamed(reloaded, "Cycle A");
		NormalTask reloadedB = taskNamed(reloaded, "Cycle B");
		NormalTask reloadedC = taskNamed(reloaded, "Cycle C");
		assertEquals(0, reloadedA.getPredecessorList().size(), "MPO reload added an incoming cycle edge to A");
		assertEquals(1, reloadedB.getPredecessorList().size(), "MPO reload lost A→B");
		assertEquals(1, reloadedC.getPredecessorList().size(), "MPO reload lost B→C");
		assertSame(reloadedA, ((Dependency) reloadedB.getPredecessorList().iterator().next()).getPredecessor(),
			"MPO reload changed the first dependency endpoint");
		assertSame(reloadedB, ((Dependency) reloadedC.getPredecessorList().iterator().next()).getPredecessor(),
			"MPO reload changed the second dependency endpoint");
		assertEquals(1, reloadedA.getSuccessorList().size(), "MPO reload added a second successor to A");
		assertEquals(1, reloadedB.getSuccessorList().size(), "MPO reload added the rejected C→A edge");
		assertTrue(reloadedC.getSuccessorList().isEmpty(), "MPO reload retained the rejected C→A edge");
	}

	private static Dialog awaitCircularWarning(String message) throws Exception {
		Dialog[] found = new Dialog[1];
		GuiAcceptanceSupport.await(() -> {
			for (Window candidate : Window.getWindows()) {
				if (candidate instanceof Dialog dialog && dialog.isShowing() && dialogText(dialog).contains(message)) {
					found[0] = dialog;
					return true;
				}
			}
			return false;
		}, "cycle command did not display its circular-dependency warning");
		return found[0];
	}

	private static String dialogText(Dialog dialog) {
		String[] text = new String[1];
		try {
			SwingUtilities.invokeAndWait(() -> text[0] = componentText(dialog));
		} catch (Exception failure) {
			throw new AssertionError("could not inspect cycle warning dialog", failure);
		}
		return text[0];
	}

	private static void captureDialog(Robot robot, Dialog dialog, String fileName) throws Exception {
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> bounds[0] = new Rectangle(dialog.getBounds()));
		Path artifact = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"), fileName);
		Files.createDirectories(artifact.getParent());
		ImageIO.write(robot.createScreenCapture(bounds[0]), "png", artifact.toFile());
	}

	private static void dismissDialog(Robot robot, Dialog dialog) throws Exception {
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			AbstractButton button = UiComponentWalker.flatten(dialog).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast).findFirst()
				.orElseThrow(() -> new AssertionError("warning dialog has no dismissal button"));
			java.awt.Point point = button.getLocationOnScreen();
			bounds[0] = new Rectangle(point.x, point.y, button.getWidth(), button.getHeight());
		});
		robot.mouseMove(bounds[0].x + bounds[0].width / 2, bounds[0].y + bounds[0].height / 2);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "physical click did not dismiss cycle warning");
	}

	@Test
	void clearLevelingRibbonScopesPreserveManualSplitsAndRoundTripUndoMpo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("ribbon-clear-leveling", undo), undo);
		project.initialize(false, false);
		NormalTask selected = project.createScriptedTask();
		selected.setName("Clear leveling selected");
		NormalTask other = project.createScriptedTask();
		other.setName("Clear leveling other");
		long hour = com.microproject.model.calendar.WorkCalendar.MILLIS_IN_HOUR;
		long workday = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		selected.setDuration(workday);
		other.setDuration(workday);
		long selectedGapStart = selected.getStart() + hour;
		selected.splitForLeveling(this, selectedGapStart, selectedGapStart + hour);
		selected.split(this, selectedGapStart, selectedGapStart + hour);
		long otherGapStart = other.getStart() + 2L * hour;
		other.splitForLeveling(this, otherGapStart, otherGapStart + hour);
		selected.setLevelingDelay(com.microproject.datatype.Duration.millis(86_400_000L));
		other.setLevelingDelay(com.microproject.datatype.Duration.millis(172_800_000L));
		assertEquals(1, selected.getLevelingTaskSplitIntervals().size(),
			"fixture must start with one generated split on the selected task");
		assertEquals(1, selected.getManualTaskSplitIntervals().size(),
			"fixture must retain an overlapping manual split as independent ownership");
		assertEquals(1, other.getLevelingTaskSplitIntervals().size(),
			"fixture must start with a generated split on the unselected task");
		undo.clear();
		project.recalculate();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"Clear Leveling task sheet did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		click(robot, cellOnScreen(sheet, rowForTask(sheet, selected), nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(selected),
			"physical task click did not select the Clear Leveling target");
		clickAndAwaitSelected(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("ResourceRibbonTask.title")), "Robot click did not select the Resource ribbon tab");
		AbstractButton clearSelected = findVisibleOrOverflowButton(robot, "RibbonClearLevelSelection");
		GuiAcceptanceSupport.await(clearSelected::isEnabled,
			"Clear Leveling (Selection) must be enabled for an editable task selection");
		String activeView = manager.getCurrentFrame().getTopViewId();
		var selectedSplits = List.copyOf(selected.getLevelingTaskSplitIntervals());
		var manualSplits = List.copyOf(selected.getManualTaskSplitIntervals());
		var otherSplits = List.copyOf(other.getLevelingTaskSplitIntervals());
		boolean dirtyBefore = project.isDirty();
		long revisionBefore = project.getMutationState().revision();
		var previousResult = manager.getLastRibbonCommandResult();
		click(robot, clearSelected);
		GuiAcceptanceSupport.await(() -> findShowingOptionPane() != null,
			"Clear selected leveling must ask for confirmation before changing the project");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> findShowingOptionPane() == null,
			"Escape did not cancel Clear Leveling confirmation");
		assertEquals(86_400_000L, com.microproject.datatype.Duration.millis(selected.getLevelingDelay()),
			"canceling confirmation must leave selected leveling untouched");
		assertEquals(selectedSplits, selected.getLevelingTaskSplitIntervals());
		assertEquals(manualSplits, selected.getManualTaskSplitIntervals());
		assertEquals(172_800_000L, com.microproject.datatype.Duration.millis(other.getLevelingDelay()));
		assertEquals(otherSplits, other.getLevelingTaskSplitIntervals());
		assertEquals(dirtyBefore, project.isDirty(), "canceling confirmation must preserve dirty state");
		assertEquals(revisionBefore, project.getMutationState().revision(), "canceling confirmation must not mutate the model");
		assertFalse(undo.canUndo(), "canceling confirmation must not add an Undo edit");
		assertFalse(undo.canRedo(), "canceling confirmation must not add a Redo edit");
		assertTrue(manager.getCurrentFrame().getSelectedImpls(false).contains(selected),
			"canceling confirmation must retain the physical task selection");
		assertEquals(activeView, manager.getCurrentFrame().getTopViewId(), "canceling confirmation must retain the active view");
		GuiAcceptanceSupport.await(() -> manager.getLastRibbonCommandResult() != previousResult,
			"Clear Leveling cancellation did not publish a new command result");
		var cancelled = manager.getLastRibbonCommandResult();
		assertEquals(com.microproject.ribbon.CommandId.RESOURCE_CLEAR_LEVEL_SELECTION.actionId(), cancelled.commandId());
		assertEquals(RibbonCommandResult.Status.NO_CHANGE, cancelled.status());
		assertEquals("dialog-cancelled", cancelled.reason());
		assertEquals(List.of(selected.getUniqueId()), cancelled.selectedTaskIds());
		assertTrue(cancelled.affectedTaskIds().isEmpty());
		assertEquals(activeView, cancelled.activeViewId());
		click(robot, clearSelected);
		GuiAcceptanceSupport.await(() -> findShowingOptionPane() != null,
			"Clear selected leveling confirmation did not reopen");
		press(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> com.microproject.datatype.Duration.millis(selected.getLevelingDelay()) == 0L
				&& selected.getLevelingTaskSplitIntervals().isEmpty(),
			"Clear Leveling (Selection) did not clear selected delay and generated split");
		assertEquals(1, selected.getManualTaskSplitIntervals().size(), "manual split must remain after selected clear");
		assertEquals(172_800_000L, com.microproject.datatype.Duration.millis(other.getLevelingDelay()),
			"selected clear must leave other tasks unchanged");
		assertEquals(1, other.getLevelingTaskSplitIntervals().size());
		assertTrue(manager.getCurrentFrame().getSelectedImpls(false).contains(selected),
			"Clear Leveling must preserve the user's task selection");
		assertEquals(activeView, manager.getCurrentFrame().getTopViewId(), "Clear Leveling must preserve the active view");
		assertEquals(List.of(selected.getUniqueId()), manager.getLastRibbonCommandResult().affectedTaskIds());
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> com.microproject.datatype.Duration.millis(selected.getLevelingDelay()) == 86_400_000L
				&& selected.getLevelingTaskSplitIntervals().size() == 1,
			"one Ctrl+Z did not restore the selected leveling state");
		assertEquals(1, selected.getManualTaskSplitIntervals().size(), "Undo must retain manual split ownership");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> com.microproject.datatype.Duration.millis(selected.getLevelingDelay()) == 0L
				&& selected.getLevelingTaskSplitIntervals().isEmpty(),
			"one Ctrl+Y did not clear selected leveling again");

		click(robot, findVisibleOrOverflowButton(robot, "RibbonClearLevelAll"));
		GuiAcceptanceSupport.await(() -> findShowingOptionPane() != null,
			"Clear Leveling (All) must ask for confirmation before changing the project");
		press(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> com.microproject.datatype.Duration.millis(other.getLevelingDelay()) == 0L
				&& other.getLevelingTaskSplitIntervals().isEmpty(),
			"Clear Leveling (All) did not clear the remaining generated leveling state");
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(project, saved), "MPO save rejected the cleared leveling project");
		Project reloaded = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertEquals(0L, com.microproject.datatype.Duration.millis(taskNamed(reloaded, selected.getName()).getLevelingDelay()));
		assertEquals(1, taskNamed(reloaded, selected.getName()).getManualTaskSplitIntervals().size(),
			"MPO reload must preserve the manually owned split after both clear scopes");
		assertTrue(taskNamed(reloaded, selected.getName()).getLevelingTaskSplitIntervals().isEmpty());
		assertTrue(taskNamed(reloaded, other.getName()).getLevelingTaskSplitIntervals().isEmpty());
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> com.microproject.datatype.Duration.millis(other.getLevelingDelay()) == 172_800_000L
				&& other.getLevelingTaskSplitIntervals().size() == 1,
			"one Ctrl+Z did not undo Clear Leveling (All)");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> com.microproject.datatype.Duration.millis(other.getLevelingDelay()) == 0L,
			"one Ctrl+Y did not redo Clear Leveling (All)");
	}

	private static JOptionPane findShowingOptionPane() {
		for (Window candidate : Window.getWindows()) {
			if (!candidate.isShowing()) continue;
			JOptionPane[] panes = UiComponentWalker.flatten(candidate).stream()
				.filter(JOptionPane.class::isInstance).map(JOptionPane.class::cast).toArray(JOptionPane[]::new);
			if (panes.length > 0) return panes[0];
		}
		return null;
	}

	@Test
	void physicalTaskInspectorDiagnosticsAreAvailableWithoutATask() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Desktop session required");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		var undo = new com.microproject.undo.DataFactoryUndoController();
		Project empty = Project.createProject(com.microproject.model.resource.ResourcePool.createRourcePool("Empty inspection", undo), undo);
		empty.initialize(false, false);
		showProject(empty);
		SwingUtilities.invokeAndWait(() -> window.setSize(1320, 760));
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		clickAndAwaitSelected(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title")), "Task ribbon must open on an empty project");
		AbstractButton launcher = findVisibleOrOverflowButton(robot, "RibbonTaskInspector");
		assertFalse(launcher.isEnabled(), "Blank project has no task to inspect");
		JPopupMenu popup = openTaskInspectorMenu(robot);
		assertFalse(popup.getComponent(0).isEnabled(), "Menu Inspect must also require a task");
		assertTrue(popup.getComponent(1).isEnabled(), "Document-level Warnings must be available");
		assertTrue(popup.getComponent(2).isEnabled(), "Document-level Suggestions must be available");
		assertTrue(popup.getComponent(3).isEnabled(), "Document-level Ignored Problems must be available");
		assertFalse(manager.getCurrentFrame().taskInspectorVisible());
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !popup.isShowing(), "Escape must close diagnostics without opening the pane");
		var prefs = manager.getPreferences();
		boolean warnings = prefs.isShowTaskWarnings();
		try {
			click(robot, (JMenuItem) openTaskInspectorMenu(robot).getComponent(1));
			GuiAcceptanceSupport.await(() -> prefs.isShowTaskWarnings() != warnings,
				"Document diagnostics must remain executable from a blank project");
			assertFalse(manager.getCurrentFrame().taskInspectorVisible());
		} finally {
			prefs.setShowTaskWarnings(warnings);
		}
		var owningFrame = manager.getCurrentFrame();
		SwingUtilities.invokeAndWait(() -> {
			// This fixture is freshly constructed and unregistered; close it as a clean document.
			empty.setDirty(false);
			empty.setGroupDirty(false);
			manager.closeDocumentWindow(owningFrame);
		});
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() == null, "Fixture close must reach the no-document state");
		assertFalse(launcher.isShowing(), "No-document ribbon must not expose this document action");
	}

	private JPopupMenu openTaskInspectorMenu(Robot robot) throws Exception {
		AbstractButton launcher = findVisibleOrOverflowButton(robot, "RibbonTaskInspector");
		AbstractButton arrow = UiComponentWalker.flatten(launcher).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> "microproject.ribbon.controlMenuButton.RibbonTaskInspector".equals(button.getName()))
			.findFirst().orElseThrow(() -> new AssertionError("Inspect Task has no diagnostic dropdown"));
		click(robot, arrow);
		java.util.concurrent.atomic.AtomicReference<JPopupMenu> result = new java.util.concurrent.atomic.AtomicReference<>();
		GuiAcceptanceSupport.await(() -> {
			for (MenuElement entry : MenuSelectionManager.defaultManager().getSelectedPath()) {
				if (entry instanceof JPopupMenu popup && popup.isShowing()
					&& "microproject.ribbon.controlMenu.RibbonTaskInspector".equals(popup.getName())) {
					result.set(popup);
					return true;
				}
			}
			return false;
		}, "Inspector menu did not open");
		return result.get();
	}

	@Test
	@GuiJourney(InputMechanism.TASK_ROW_CLICK)
	void physicalTaskInspectorFollowsSelectionAndNavigatesOnlyVisiblePredecessors() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask successor = createTask();
		Project project = successor.getOwningProject();
		NormalTask predecessor = project.createScriptedTask();
		predecessor.setName("Inspector predecessor");
		successor.setName("Inspector successor");
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		Resource inspectorResource = project.getResourcePool().createScriptedResource();
		inspectorResource.setName("Inspector audit assignment");
		Assignment predecessorAssignment = AssignmentService.getInstance().newAssignment(
			predecessor, inspectorResource, 1D, 0L, this);
		Assignment successorAssignment = AssignmentService.getInstance().newAssignment(
			successor, inspectorResource, 1D, 0L, this);
		project.recalculate();
		NormalTask otherTask = createTask();
		otherTask.getOwningProject().setName("Inspector inactive document");
		otherTask.setIgnoreWarnings(true);
		successor.setIgnoreWarnings(true);
		showProject(otherTask.getOwningProject());
		SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(project));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getProject() == project,
			"Inspector fixture must have the intended document active");
		DocumentFrame owningFrame = manager.getCurrentFrame();
		SwingUtilities.invokeAndWait(() -> {
			window.setAlwaysOnTop(false);
			window = (MainRibbonFrame) SwingUtilities.getWindowAncestor(owningFrame.getActiveSpreadSheet());
			window.setSize(1320, 760);
			window.setAlwaysOnTop(true);
			window.toFront();
		});
		GuiAcceptanceSupport.await(() -> window.isShowing() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"the task Inspector project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, successor), nameColumn(sheet));
		clickAndAwaitSelected(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title")), "Robot click did not select the Task ribbon tab");
		var preferences = manager.getPreferences();
		boolean initialWarnings = preferences.isShowTaskWarnings();
		boolean initialSuggestions = preferences.isShowTaskSuggestions();
		boolean dirtyBeforeMenu = project.needsSaving();
		boolean undoBeforeMenu = project.getUndoController().canUndo();
		var originalWindows = java.util.Arrays.stream(Window.getWindows())
			.filter(w -> w.isShowing() && (w instanceof java.awt.Frame || w instanceof Dialog)).toList();
		JPopupMenu inspectorMenu = openTaskInspectorMenu(robot);
		assertEquals(4, inspectorMenu.getComponentCount());
		assertFalse(owningFrame.taskInspectorVisible(), "Opening the dropdown must not open the pane");
		assertEquals(originalWindows, java.util.Arrays.stream(Window.getWindows())
			.filter(w -> w.isShowing() && (w instanceof java.awt.Frame || w instanceof Dialog)).toList());
		assertTrue(owningFrame.getSelectedImpls(false).contains(successor));
		assertEquals(dirtyBeforeMenu, project.needsSaving());
		assertEquals(undoBeforeMenu, project.getUndoController().canUndo());
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !inspectorMenu.isShowing(), "Escape did not dismiss the menu");
		assertFalse(owningFrame.taskInspectorVisible());
		try {
			for (int pass = 0; pass < 2; pass++) {
				boolean expectedWarnings = preferences.isShowTaskWarnings();
				var warning = (javax.swing.JCheckBoxMenuItem) openTaskInspectorMenu(robot).getComponent(1);
				assertEquals(expectedWarnings, warning.isSelected(), "Warnings check must reflect its preference on reopen");
				click(robot, warning);
				GuiAcceptanceSupport.await(() -> preferences.isShowTaskWarnings() != expectedWarnings,
					"Warnings click did not change the real preference");
				boolean expectedSuggestions = preferences.isShowTaskSuggestions();
				var suggestion = (javax.swing.JCheckBoxMenuItem) openTaskInspectorMenu(robot).getComponent(2);
				assertEquals(expectedSuggestions, suggestion.isSelected(), "Suggestions check must reflect its preference on reopen");
				click(robot, suggestion);
				GuiAcceptanceSupport.await(() -> preferences.isShowTaskSuggestions() != expectedSuggestions,
					"Suggestions click did not change the real preference");
			}
			assertEquals(initialWarnings, preferences.isShowTaskWarnings());
			assertEquals(initialSuggestions, preferences.isShowTaskSuggestions());
		} finally {
			preferences.setShowTaskWarnings(initialWarnings);
			preferences.setShowTaskSuggestions(initialSuggestions);
		}
		assertEquals(dirtyBeforeMenu, project.needsSaving(), "Display preferences must not edit tasks");
		assertEquals(undoBeforeMenu, project.getUndoController().canUndo(), "Display preferences must not add task Undo");
		click(robot, (JMenuItem) openTaskInspectorMenu(robot).getComponent(0));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().taskInspectorVisible()
				&& manager.getCurrentFrame().getSelectedImpls(false).contains(successor),
			"Inspect Task did not open its pane for the selected task");
		JSplitPane inspectorSplit = manager.getCurrentFrame().getTaskInspectorSplit();
		assertTrue(inspectorSplit.getDividerLocation() > 0, "the Inspector must appear to the left of project information");
		assertTrue(inspectorSplit.getLeftComponent().isVisible(), "the Inspector pane must remain visible");
		SwingUtilities.invokeAndWait(() -> inspectorSplit.setDividerLocation(300));
		long predecessorStart = predecessor.getStart();
		long successorStart = successor.getStart();
		boolean dirtyBefore = project.needsSaving();
		boolean undoBefore = project.getUndoController().canUndo();
		AbstractButton predecessorLink = inspectorPredecessorButton("Inspector predecessor");
		assertTrue(inspectorLinkFitsNaturalHeight(predecessorLink),
			"Inspector sections and predecessor controls must keep natural heights in the narrow pane: button="
				+ inspectorButtonBounds(predecessorLink) + "; viewport="
				+ inspectorViewportBounds(SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, predecessorLink) instanceof javax.swing.JScrollPane scrollPane
					? scrollPane.getViewport() : null));
		java.util.concurrent.atomic.AtomicBoolean predecessorRouteInvoked = new java.util.concurrent.atomic.AtomicBoolean();
		predecessorLink.addActionListener(event -> predecessorRouteInvoked.set(true));
		click(robot, predecessorLink);
		GuiAcceptanceSupport.await(predecessorRouteInvoked::get,
			"the physical predecessor-link click did not invoke its route; label=" + predecessorLink.getText());
		try {
			GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(predecessor),
				"clicking the visible predecessor did not select its rendered spreadsheet row");
		} catch (AssertionError failure) {
			Node predecessorNode = DocumentFrame.findTaskNode(project, predecessor);
			throw new AssertionError(failure.getMessage() + "; routeInvoked=" + predecessorRouteInvoked.get()
				+ "; " + inspectorNavigationDiagnostics(sheet, predecessor, predecessorNode), failure);
		}
		GuiAcceptanceSupport.await(() -> taskInspectorTitleContains("Inspector predecessor"),
			"the Inspector did not follow the physical predecessor selection");
		assertEquals(predecessorStart, predecessor.getStart());
		assertEquals(successorStart, successor.getStart());
		assertEquals(dirtyBefore, project.needsSaving(), "inspection and navigation must not dirty the project");
		assertEquals(undoBefore, project.getUndoController().canUndo(), "inspection and navigation must not add Undo history");

		clickUntilSelected(robot, window, sheet, rowForTask(sheet, successor), nameColumn(sheet));
		GuiAcceptanceSupport.await(() -> taskInspectorTitleContains("Inspector successor"),
			"the Inspector did not update when selection returned to the successor");
		boolean assignmentDirtyBefore = project.needsSaving();
		boolean assignmentUndoBefore = project.getUndoController().canUndo();
		long[] assignmentScheduleBefore = { predecessor.getStart(), predecessor.getEnd(),
			successor.getStart(), successor.getEnd() };
		RibbonGuiSupport.clickSplitPrimary(robot, findVisibleOrOverflowButton(robot, "RibbonTaskInspector"));
		GuiAcceptanceSupport.await(() -> !manager.getCurrentFrame().taskInspectorVisible(),
			"the existing Task Inspector must close before opening it from an assignment row");
		SwingUtilities.invokeAndWait(() -> manager.getCurrentFrame()
			.activateView(MenuActionConstants.ACTION_TASK_USAGE_DETAIL));
		UsageDetailView usageView = (UsageDetailView)manager.getCurrentFrame().getActiveTopView();
		SpreadSheet usageSheet = usageView.getSpreadSheet();
		GuiAcceptanceSupport.await(() -> rowForUsageAssignment(usageView, successorAssignment) >= 0
				&& rowForUsageAssignment(usageView, predecessorAssignment) >= 0,
			"Task Usage did not expose both Inspector fixture assignment rows");
		click(robot, cellOnScreen(usageSheet, rowForUsageAssignment(usageView, successorAssignment), 0));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(successorAssignment),
			"the physical Task Usage click did not retain the selected assignment row");
		clickAndAwaitSelected(robot, findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title")), "Robot click did not select the Task ribbon tab for an assignment row");
		AbstractButton inspectorButton = findVisibleOrOverflowButton(robot, "RibbonTaskInspector");
		GuiAcceptanceSupport.await(inspectorButton::isEnabled,
			"Task Inspector must remain enabled for a selected Task Usage assignment");
		RibbonGuiSupport.clickSplitPrimary(robot, inspectorButton);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().taskInspectorVisible()
				&& taskInspectorTitleContains("Inspector successor"),
			"Task Inspector did not resolve the selected assignment row to its owning task");
		assertTrue(manager.getCurrentFrame().getSelectedImpls(false).contains(successorAssignment),
			"opening Task Inspector must preserve the Task Usage assignment row selection");
		assertTrue(taskInspectorContainsText(Messages.getString("TaskInspector.TaskDates")),
			"the assignment Inspector must display its task date section");
		java.text.DateFormat projectDate = com.microproject.util.DateTime.withPlainSpaces(java.text.DateFormat.getDateTimeInstance());
		projectDate.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
		String expectedInspectorDates = projectDate.format(new java.util.Date(successor.getStart())) + " – "
			+ projectDate.format(new java.util.Date(successor.getEnd()));
		assertTrue(taskInspectorContainsText(expectedInspectorDates),
			"the assignment Inspector must display the selected task's start and finish");
		assertNotNull(inspectorPredecessorButton("Inspector predecessor"),
			"the assignment Inspector must display the existing predecessor link");
		click(robot, cellOnScreen(usageSheet, rowForUsageAssignment(usageView, predecessorAssignment), 0));
		GuiAcceptanceSupport.await(() -> taskInspectorTitleContains("Inspector predecessor"),
			"the open Inspector did not follow a different selected assignment row");
		int successorTaskRow = rowForUsageDirectTask(usageView, successor);
		assertTrue(successorTaskRow >= 0, "Task Usage must expose the task row separately from its assignment row");
		click(robot, cellOnScreen(usageSheet, successorTaskRow, 0));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(successor),
			"the Task Usage click did not select the direct task row");
		GuiAcceptanceSupport.await(() -> manager.getTaskInspectorTarget(manager.getCurrentFrame()) == successor,
			"the shared task selection resolver did not accept the selected Task Usage task row");
		GuiAcceptanceSupport.await(() -> taskInspectorTitleContains("Inspector successor"),
			"the open Inspector did not follow a direct task row after an assignment row");
		SwingUtilities.invokeAndWait(() -> manager.getCurrentFrame().activateView(MenuActionConstants.ACTION_GANTT));
		GuiAcceptanceSupport.await(() -> taskInspectorTitleContains("Inspector successor"),
			"switching back to Gantt must preserve the selected task in the open Inspector");
		assertArrayEquals(assignmentScheduleBefore, new long[] { predecessor.getStart(), predecessor.getEnd(),
			successor.getStart(), successor.getEnd() }, "Task Inspector must not alter task schedules");
		assertEquals(assignmentDirtyBefore, project.needsSaving(), "Task Inspector must not alter save state");
		assertEquals(assignmentUndoBefore, project.getUndoController().canUndo(), "Task Inspector must not alter Undo history");
		int[] hiddenCount = new int[1];
		SwingUtilities.invokeAndWait(() -> hiddenCount[0] = TaskVisibilityService.hideTasks(
			project, List.of(predecessor), project.getUndoController()));
		assertEquals(1, hiddenCount[0],
			"the fixture must hide exactly the predecessor row before testing filtered navigation");
		GuiAcceptanceSupport.await(() -> sheet.taskNodeToViewRow(DocumentFrame.findTaskNode(project, predecessor)) < 0,
			"the hidden predecessor must be absent from visible view coordinates");
		// Reselecting the same cell after filtering is a separate single click.
		// Windows can otherwise combine it with the preceding selection click
		// and open Task Information, blocking the Inspector link below.
		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, successor), nameColumn(sheet));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(successor)
				&& sheet.getSelectedRow() == rowForTask(sheet, successor),
			"the visible successor must be physically selected after the predecessor projection changes");
		int selectionBeforeHiddenClick = sheet.getSelectedRow();
		List<Object> selectedBeforeHiddenClick = manager.getCurrentFrame().getSelectedImpls(false);
		boolean dirtyBeforeHiddenClick = project.needsSaving();
		boolean undoBeforeHiddenClick = project.getUndoController().canUndo();
		AbstractButton hiddenPredecessorLink = inspectorPredecessorButton("Inspector predecessor");
		java.util.concurrent.atomic.AtomicBoolean hiddenRouteInvoked = new java.util.concurrent.atomic.AtomicBoolean();
		hiddenPredecessorLink.addActionListener(event -> hiddenRouteInvoked.set(true));
		click(robot, hiddenPredecessorLink);
		GuiAcceptanceSupport.await(hiddenRouteInvoked::get,
			"the hidden predecessor click did not invoke its route; button=" + inspectorButtonBounds(hiddenPredecessorLink)
				+ "; viewport=" + inspectorViewportBounds(
					(javax.swing.JViewport) SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, hiddenPredecessorLink)));
		try {
			GuiAcceptanceSupport.await(() -> taskInspectorTitleEquals(Messages.getString("TaskInspector.PredecessorHidden")),
				"the Inspector must explain when a predecessor is hidden by the current projection");
		} catch (AssertionError failure) {
			throw new AssertionError(failure.getMessage() + "; hiddenRouteInvoked=" + hiddenRouteInvoked.get()
				+ "; button=" + inspectorButtonBounds(hiddenPredecessorLink)
				+ "; " + inspectorNavigationDiagnostics(sheet, predecessor, DocumentFrame.findTaskNode(project, predecessor)), failure);
		}
		assertEquals(selectionBeforeHiddenClick, sheet.getSelectedRow(), "hidden predecessor navigation must preserve selection");
		assertEquals(selectedBeforeHiddenClick, manager.getCurrentFrame().getSelectedImpls(false),
			"hidden predecessor navigation must preserve the selected task identity");
		assertEquals(dirtyBeforeHiddenClick, project.needsSaving(), "hidden navigation must not mutate the project");
		assertEquals(undoBeforeHiddenClick, project.getUndoController().canUndo(), "hidden navigation must not change Undo history");
		SwingUtilities.invokeAndWait(() -> successor.setManualDates(predecessor.getStart(), predecessor.getEnd()));
		assertTrue(com.microproject.model.task.ScheduleDiagnosticsService.hasDependencyConflict(successor),
			"An actual ignored dependency conflict is required for the display oracle");
		SpreadSheet diagnosticSheet = manager.getCurrentFrame().getActiveSpreadSheet();
		assertFalse(showsIgnoredConflictIndicator(diagnosticSheet, successor), "Ignored conflict is initially hidden");
		boolean dirtyBeforeOverlay = project.needsSaving();
		boolean undoBeforeOverlay = project.getUndoController().canUndo();
		JMenuItem ignored = (JMenuItem) openTaskInspectorMenu(robot).getComponent(3);
		click(robot, ignored);
		GuiAcceptanceSupport.await(() -> DocumentFrame.showsIgnoredDiagnostics(diagnosticSheet), "Ignored Problems must show the active document's ignored diagnostics");
		assertTrue(successor.isIgnoreWarnings(), "Viewing ignored problems must not clear the owning task's flag");
		assertFalse(DocumentFrame.showsIgnoredDiagnostics(manager.getFrameForProject(otherTask.getOwningProject()).getActiveSpreadSheet()),
			"Inactive document must not inherit the display overlay");
		assertTrue(showsIgnoredConflictIndicator(diagnosticSheet, successor), "Ignored conflict is visibly distinguished from normal warnings");
		assertFalse(showsIgnoredConflictIndicator(diagnosticSheet, predecessor), "Non-conflicting task gains no warning");
		click(robot, (JMenuItem) openTaskInspectorMenu(robot).getComponent(3));
		assertTrue(showsIgnoredConflictIndicator(diagnosticSheet, successor), "Show again must not hide warnings");
		assertTrue(successor.isIgnoreWarnings());
		assertEquals(dirtyBeforeOverlay, project.needsSaving());
		assertEquals(undoBeforeOverlay, project.getUndoController().canUndo());

		var archive = new java.io.ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive), "MPO must save ignored warning");
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(archive.toByteArray()));
		assertTrue(taskNamed(reopened, "Inspector successor").isIgnoreWarnings(),
			"The ignore flag must survive an MPO roundtrip");
		showProject(reopened);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getProject() == reopened,
			"Reloaded MPO must own the active document");
		SwingUtilities.invokeAndWait(() -> manager.getCurrentFrame().activateView(MenuActionConstants.ACTION_GANTT));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getTopSpreadSheet() != null,
			"Reloaded document must display its task table");
		SpreadSheet reopenedSheet = manager.getCurrentFrame().getTopSpreadSheet();
		assertFalse(DocumentFrame.showsIgnoredDiagnostics(reopenedSheet), "The transient overlay must not survive reopen");
		assertTrue(otherTask.isIgnoreWarnings());
	}

	private static boolean showsIgnoredConflictIndicator(SpreadSheet sheet, Task task) throws Exception {
		java.util.concurrent.atomic.AtomicBoolean has = new java.util.concurrent.atomic.AtomicBoolean();
		SwingUtilities.invokeAndWait(() -> {
			var renderer = new com.microproject.ui.view.spreadsheet.renderer.IndicatorsRenderer();
			var component = renderer.getTableCellRendererComponent(sheet, task, false, false, 0, 0);
			has.set(UiComponentWalker.flatten(component).stream()
				.anyMatch(child -> child instanceof JLabel marker && "○".equals(marker.getText())
					&& Messages.getString("TaskIndicatorsComponent.IgnoredDependencyConflict").replace("<br>", "")
						.equals(marker.getAccessibleContext().getAccessibleName())));
		});
		return has.get();
	}

	private boolean taskInspectorTitleContains(String text) {
		return taskInspectorTitle().contains(text);
	}

	private boolean taskInspectorTitleEquals(String text) {
		return text.equals(taskInspectorTitle());
	}

	private String taskInspectorTitle() {
		String[] title = new String[1];
		try {
			SwingUtilities.invokeAndWait(() -> title[0] = manager.getCurrentFrame().getTaskInspectorPanel().getTitleText());
		} catch (Exception failure) {
			throw new IllegalStateException("could not read Inspector title on the EDT", failure);
		}
		return title[0];
	}

	private boolean taskInspectorContainsText(String text) throws Exception {
		boolean[] contains = new boolean[1];
		SwingUtilities.invokeAndWait(() -> contains[0] = UiComponentWalker.flatten(
			manager.getCurrentFrame().getTaskInspectorPanel()).stream().anyMatch(component ->
				component instanceof JLabel label && label.getText() != null && label.getText().contains(text)
				|| component instanceof javax.swing.JTextArea area && area.getText().contains(text)));
		return contains[0];
	}

	private String inspectorNavigationDiagnostics(SpreadSheet sheet, Task expected, Node expectedNode) {
		String[] result = new String[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				int[] modelRows = sheet.nodesToRows(List.of(expectedNode));
				int modelRow = modelRows.length == 0 ? -1 : modelRows[0];
				int viewRow = sheet.taskNodeToViewRow(expectedNode);
				int selectedRow = sheet.getSelectedRow();
				int selectedModelRow = selectedRow < 0 ? -1 : sheet.convertRowIndexToModel(selectedRow);
				String rowSelection = java.util.Arrays.stream(sheet.getSelectedRows())
					.mapToObj(row -> row + "->" + sheet.convertRowIndexToModel(row)).toList().toString();
				String selectedNodes = sheet.getSelectedNodes().stream().map(node -> {
					Object implementation = node.getImpl();
					return (implementation instanceof Task task ? task.getName() : String.valueOf(implementation))
						+ "[node=" + System.identityHashCode(node) + ",impl="
						+ System.identityHashCode(implementation) + "]";
				}).toList().toString();
				String frameSelection = manager.getCurrentFrame().getSelectedImpls(false).stream()
					.map(value -> value instanceof Task task ? task.getName() + "[impl="
						+ System.identityHashCode(value) + "]" : String.valueOf(value)).toList().toString();
				Object cached = ((SpreadSheetModel) sheet.getModel()).getCache().getGraphicNode(expectedNode);
				result[0] = "expected=" + expected.getName() + "[node=" + System.identityHashCode(expectedNode)
					+ ",impl=" + System.identityHashCode(expected) + ",graphic="
					+ System.identityHashCode(cached) + ",modelRow=" + modelRow + ",viewRow=" + viewRow
					+ "]; tableSelectedRows(view->model)=" + rowSelection + ",selectedRow=" + selectedRow
					+ ",selectedModelRow=" + selectedModelRow + ",selectedNodes=" + selectedNodes
					+ ",frameSelectedImpls=" + frameSelection + ",inspectorTitle="
					+ manager.getCurrentFrame().getTaskInspectorPanel().getTitleText();
			});
		} catch (Exception failure) {
			return "inspector navigation diagnostic collection failed: " + failure;
		}
		return result[0];
	}

	private AbstractButton inspectorPredecessorButton(String predecessorName) throws Exception {
		AbstractButton[] found = new AbstractButton[1];
		javax.swing.JViewport[] foundViewport = new javax.swing.JViewport[1];
		SwingUtilities.invokeAndWait(() -> {
			TaskInspectorPanel panel = manager.getCurrentFrame().getTaskInspectorPanel();
			findInspectorButton(panel, predecessorName, found);
			if (found[0] != null) {
				for (java.awt.Container parent = found[0].getParent(); parent != null; parent = parent.getParent()) {
					if (parent instanceof javax.swing.JScrollPane scrollPane) {
						javax.swing.JViewport viewport = scrollPane.getViewport();
						foundViewport[0] = viewport;
						scrollInspectorButtonToCenter(found[0], viewport);
						break;
					}
				}
			}
		});
		if (found[0] == null)
			throw new AssertionError("Inspector predecessor control not found for: " + predecessorName);
		GuiAcceptanceSupport.await(() -> inspectorButtonCenterIsVisible(found[0], foundViewport[0], predecessorName),
			"Inspector predecessor control did not reach the visible scroll viewport: " + predecessorName
				+ "; button=" + inspectorButtonBounds(found[0]) + "; viewport=" + inspectorViewportBounds(foundViewport[0]));
		return found[0];
	}

	private static void scrollInspectorButtonToCenter(AbstractButton button, javax.swing.JViewport viewport) {
		javax.swing.JComponent view = (javax.swing.JComponent) viewport.getView();
		view.validate();
		viewport.validate();
		java.awt.Rectangle bounds = javax.swing.SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), view);
		java.awt.Dimension extent = viewport.getExtentSize();
		int x = Math.max(0, bounds.x + bounds.width / 2 - extent.width / 2);
		int y = Math.max(0, bounds.y + bounds.height / 2 - extent.height / 2);
		int maxX = Math.max(0, view.getWidth() - extent.width);
		int maxY = Math.max(0, view.getHeight() - extent.height);
		viewport.setViewPosition(new java.awt.Point(Math.min(maxX, x), Math.min(maxY, y)));
	}

	private boolean inspectorButtonCenterIsVisible(AbstractButton button, javax.swing.JViewport viewport,
			String predecessorName) {
		boolean[] visible = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				TaskInspectorPanel current = manager.getCurrentFrame().getTaskInspectorPanel();
				if (button == null || viewport == null || !button.isShowing() || !viewport.isShowing()
						|| !javax.swing.SwingUtilities.isDescendingFrom(button, current)) return;
				scrollInspectorButtonToCenter(button, viewport);
				java.awt.Rectangle buttonBounds = new java.awt.Rectangle(button.getLocationOnScreen(), button.getSize());
				java.awt.Rectangle viewportBounds = new java.awt.Rectangle(viewport.getLocationOnScreen(), viewport.getExtentSize());
				visible[0] = viewportBounds.contains(buttonBounds.getCenterX(), buttonBounds.getCenterY());
			});
		} catch (Exception failure) {
			throw new IllegalStateException("could not prepare Inspector predecessor target " + predecessorName, failure);
		}
		return visible[0];
	}

	private static String inspectorButtonBounds(AbstractButton button) {
		return button == null || !button.isShowing() ? "not-showing"
			: new java.awt.Rectangle(button.getLocationOnScreen(), button.getSize()).toString();
	}

	private static String inspectorViewportBounds(javax.swing.JViewport viewport) {
		return viewport == null || !viewport.isShowing() ? "not-showing"
			: new java.awt.Rectangle(viewport.getLocationOnScreen(), viewport.getExtentSize()).toString()
				+ " viewPosition=" + viewport.getViewPosition() + " viewSize=" + viewport.getViewSize();
	}

	private static boolean inspectorLinkFitsNaturalHeight(AbstractButton button) {
		boolean[] fits = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				if (button == null || !button.isShowing()) return;
				javax.swing.JScrollPane scroll = (javax.swing.JScrollPane) SwingUtilities.getAncestorOfClass(
					javax.swing.JScrollPane.class, button);
				fits[0] = scroll != null && button.getHeight() <= 80
					&& button.getHeight() < scroll.getViewport().getExtentSize().height;
			});
		} catch (Exception failure) {
			throw new IllegalStateException("could not inspect Inspector control dimensions", failure);
		}
		return fits[0];
	}

	private static void findInspectorButton(java.awt.Container parent, String expectedPrefix, AbstractButton[] result) {
		for (java.awt.Component component : parent.getComponents()) {
			if (component instanceof AbstractButton button && button.getText() != null
				&& button.getText().startsWith(expectedPrefix + " — ")) {
				result[0] = button;
				return;
			}
			if (component instanceof java.awt.Container nested) {
				findInspectorButton(nested, expectedPrefix, result);
				if (result[0] != null) return;
			}
		}
	}

	/** Issue #724: View > Filter > Date range prompts for its dates in TransformParameterDialog, a fixed-size form. */
	@Test
	void physicalDateRangeFilterOpensTheFixedSizeParameterDialog() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for physical filter coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("task-date-range-filter", undo), undo);
		project.initialize(false, false);
		project.createScriptedTask().setName("Date range target");
		// The production startup installs the parameter-dialog provider in StartupFactory's static initializer.
		Class.forName("com.microproject.ui.frame.StartupFactory", true, getClass().getClassLoader());
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1120, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"date range filter project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		taskFilterViewToRestore = manager.getCurrentFrame().topTransformConfiguration();
		previousTaskFilterId = taskFilterViewToRestore.getTransform().getUserFilterId();
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View ribbon tab for filtering");
		openRibbonPopupCommand(robot, "RibbonChooseFilter", "RibbonMoreFilters");
		JComboBox<?> filterChoice = findShowingTransformCombo("Filter.DateRange");
		int rangeIndex = -1;
		for (int index = 0; index < filterChoice.getItemCount(); index++) {
			if (filterChoice.getItemAt(index) instanceof CommonTransformFactory factory
					&& "Filter.DateRange".equals(factory.getId())) rangeIndex = index;
		}
		assertTrue(rangeIndex >= 0, "the shared task filter list must expose Date range");
		GuiAcceptanceSupport.selectComboBoxItem(robot, filterChoice, rangeIndex);
		Dialog chooser = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() instanceof Dialog dialog
			? dialog : null;
		assertNotNull(chooser, "the generic task Filter chooser must remain open after selecting Date range");
		click(robot, findShowingButtonByText(chooser, javax.swing.UIManager.getString("OptionPane.okButtonText")));
		final com.microproject.ui.dialog.TransformParameterDialog[] parameters = new com.microproject.ui.dialog.TransformParameterDialog[1];
		GuiAcceptanceSupport.await(() -> {
			for (Window candidate : Window.getWindows()) {
				if (candidate.isShowing() && candidate instanceof com.microproject.ui.dialog.TransformParameterDialog found) {
					parameters[0] = found;
					return true;
				}
			}
			return false;
		}, "choosing the Date range filter did not open the parameter dialog");
		DialogLayoutAssertions.assertFixedSizeForm(parameters[0], parameters[0], "Date range parameter dialog (#724)");
		DialogScreenshotArtifacts.capture(parameters[0], "issue-724-transform-parameter");
		AbstractButton ok = findShowingButtonByText(parameters[0], Messages.getString("ButtonText.OK"));
		assertTrue(ok != null && ok.isEnabled(), "the parameter dialog must expose an enabled OK button");
		robot.keyPress(java.awt.event.KeyEvent.VK_ENTER);
		robot.keyRelease(java.awt.event.KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !parameters[0].isShowing(), "OK did not close the parameter dialog");
	}

	@Test
	void physicalIncompleteTaskFilterPreservesDomainAndSelectsVisibleTaskByStableId() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for physical filter coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("task-filter-acceptance", undo), undo);
		project.initialize(false, false);
		NormalTask alpha = project.createScriptedTask();
		alpha.setName("Filter Target Alpha");
		NormalTask zulu = project.createScriptedTask();
		zulu.setName("Filter Target Zulu");
		NormalTask completed = project.createScriptedTask();
		completed.setName("Filter Hidden Complete");
		completed.setDuration(CalendarOption.getInstance().getMillisPerDay());
		completed.setPercentComplete(1.0d);
		assertEquals(1.0d, completed.getPercentComplete(), "the completed filter fixture must retain 100% progress");
		List<NormalTask> tasks = List.of(alpha, zulu, completed);
		List<String> originalOutline = taskOrder(project);
		List<Long> originalIds = tasks.stream().map(NormalTask::getUniqueId).toList();
		List<Long> originalStarts = tasks.stream().map(NormalTask::getStart).toList();
		List<Long> originalFinishes = tasks.stream().map(NormalTask::getEnd).toList();
		List<Long> originalDurations = tasks.stream().map(NormalTask::getDuration).toList();
		List<Double> originalProgress = tasks.stream().map(NormalTask::getPercentComplete).toList();

		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1120, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"task filter project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		GanttView ganttView = manager.getCurrentFrame().getGanttView();
		assertSame(sheet.getCache(), ganttView.getCache(), "task table and Gantt must share the live filter projection");
		taskFilterViewToRestore = manager.getCurrentFrame().topTransformConfiguration();
		previousTaskFilterId = taskFilterViewToRestore.getTransform().getUserFilterId();
		boolean dirtyBeforeFilter = project.needsSaving();
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View ribbon tab for filtering");
		openRibbonPopupCommand(robot, "RibbonChooseFilter", "RibbonMoreFilters");
		JComboBox<?> filterChoice = findShowingTransformCombo("Filter.IncompleteTasks");
		int incompleteIndex = -1;
		for (int index = 0; index < filterChoice.getItemCount(); index++) {
			if (filterChoice.getItemAt(index) instanceof CommonTransformFactory factory
					&& "Filter.IncompleteTasks".equals(factory.getId())) incompleteIndex = index;
		}
		assertTrue(incompleteIndex >= 0, "the shared task filter list must expose Incomplete Tasks");
		GuiAcceptanceSupport.selectComboBoxItem(robot, filterChoice, incompleteIndex);
		Dialog chooser = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() instanceof Dialog dialog
			? dialog : null;
		assertNotNull(chooser, "the generic task Filter chooser must remain open after selecting Incomplete Tasks");
		click(robot, findShowingButtonByText(chooser, javax.swing.UIManager.getString("OptionPane.okButtonText")));
		GuiAcceptanceSupport.await(() -> "Filter.IncompleteTasks".equals(
			manager.getCurrentFrame().topTransformConfiguration().getTransform().getUserFilterId()),
			"the physical View > Filter route did not retain Incomplete Tasks");
		GuiAcceptanceSupport.await(() -> visibleTaskOrder(sheet).equals(List.of(alpha.getName(), zulu.getName())),
			"the incomplete-task filter did not hide the completed task from the table: " + visibleTaskOrder(sheet));
		assertFalse(isTaskVisibleInGantt(ganttView.getGantt(), completed),
			"the completed task must also be absent from the filtered Gantt projection");
		assertTrue(isTaskVisibleInGantt(ganttView.getGantt(), alpha));
		assertTrue(isTaskVisibleInGantt(ganttView.getGantt(), zulu));
		assertEquals(originalOutline, taskOrder(project), "filtering must preserve project outline order");
		assertEquals(originalIds, tasks.stream().map(NormalTask::getUniqueId).toList(), "filtering must preserve task identities");
		assertEquals(originalStarts, tasks.stream().map(NormalTask::getStart).toList(), "filtering must not change task starts");
		assertEquals(originalFinishes, tasks.stream().map(NormalTask::getEnd).toList(), "filtering must not change task finishes");
		assertEquals(originalDurations, tasks.stream().map(NormalTask::getDuration).toList(), "filtering must not change task durations");
		assertEquals(originalProgress, tasks.stream().map(NormalTask::getPercentComplete).toList(), "filtering must not change task progress");
		assertEquals(dirtyBeforeFilter, project.needsSaving(), "view-only filtering must not dirty project data");

		int selectedRow = rowForTask(sheet, zulu);
		clickUntilSelected(robot, window, sheet, selectedRow, nameColumn(sheet));
		assertEquals(List.of(zulu.getUniqueId()), sheet.getSelectedNodes().stream()
			.filter(node -> node.getImpl() instanceof Task)
			.map(node -> ((Task) node.getImpl()).getUniqueId()).toList(),
			"physical selection in the filtered table must resolve to the visible task's stable ID");
		GraphicNode selectedNode = (GraphicNode) sheet.getCache().getGraphicNode(
			((CommonSpreadSheetModel) sheet.getModel()).getNode(selectedRow).getNode());
		int ganttRow = ganttView.getGantt().getCache().getVisibleNodes().getProjectionIndex().rowForNode(selectedNode);
		assertEquals(selectedRow, ganttRow, "the selected filtered table task must stay aligned with its Gantt row");
		assertEquals(originalOutline, taskOrder(project), "physical selection after filtering must remain view-only");
		assertEquals(dirtyBeforeFilter, project.needsSaving(), "filter selection must not dirty project data");
	}

	@Test
	void taskSheetSortsTheVisibleGanttProjection() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("task-sheet-sorting", undo), undo);
		project.initialize(false, false);
		project.setStartDate(com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.JANUARY, 5).getTimeInMillis());
		NormalTask later = project.createScriptedTask();
		later.setName("Later");
		NormalTask earlier = project.createScriptedTask();
		earlier.setName("Earlier");
		long day = CalendarOption.getInstance().getMillisPerDay();
		long start = project.getStart();
		later.setStart(start + 2 * day);
		earlier.setStart(start + day);
		project.recalculate();
		List<String> outline = List.of("Later", "Earlier");
		List<String> byStart = List.of("Earlier", "Later");
		assertEquals(outline, taskOrder(project));
		assertTrue(earlier.getStart() < later.getStart());
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1120, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
			&& manager.getCurrentFrame().getActiveSpreadSheet() != null, "project not ready");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		taskSortViewToRestore = manager.getCurrentFrame().topTransformConfiguration();
		previousTaskSortSpec = taskSortViewToRestore.getTransform().getTaskSortSpec();
		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "View tab not selected");
		RibbonGuiSupport.clickSplitPrimary(robot, findShowingButtonByCommand("RibbonTaskSheet"));
		GuiAcceptanceSupport.await(() -> "TaskSheet".equals(manager.getTopViewId())
			&& activeSheetShows(outline), "visible Task Sheet did not open in outline order");
		boolean dirtyBefore = project.needsSaving();
		chooseSortGalleryItem(robot, "RibbonSortStartDate");
		GuiAcceptanceSupport.await(() -> activeSheetShows(byStart), "Start Date did not sort the visible Task Sheet");
		chooseSortGalleryItem(robot, "RibbonSortId");
		GuiAcceptanceSupport.await(() -> activeSheetShows(outline), "ID did not restore the visible Task Sheet order");
		openSortBy(robot);
		JComboBox<?> choice = findShowingTransformCombo("Sorter.StartDate");
		int startIndex = -1;
		for (int i = 0; i < choice.getItemCount(); i++) {
			if (choice.getItemAt(i) instanceof CommonTransformFactory factory && "Sorter.StartDate".equals(factory.getId())) {
				startIndex = i;
				break;
			}
		}
		assertTrue(startIndex >= 0, "Start Date must be offered in Sort By");
		GuiAcceptanceSupport.selectComboBoxItem(robot, choice, startIndex);
		Dialog dialog = (Dialog) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		click(robot, findShowingButtonByText(dialog, javax.swing.UIManager.getString("OptionPane.okButtonText")));
		GuiAcceptanceSupport.await(() -> activeSheetShows(byStart), "Sort By did not reorder the visible Task Sheet");
		RibbonGuiSupport.clickSplitPrimary(robot, findShowingButtonByCommand("RibbonGantt"));
		GuiAcceptanceSupport.await(() -> MenuActionConstants.ACTION_GANTT.equals(manager.getTopViewId())
			&& activeSheetShows(byStart), "returning to Gantt lost the sorted rows");
		assertEquals(outline, taskOrder(project), "sorting the view must not reorder the project");
		assertEquals(dirtyBefore, project.needsSaving(), "sorting the view must not dirty the project");
	}

	private boolean activeSheetShows(List<String> expected) {
		SpreadSheet active = manager.getCurrentFrame().getActiveSpreadSheet();
		return active != null && active.isShowing() && expected.equals(visibleTaskOrder(active));
	}

	@Test
	void physicalTaskSortSupportsAscendingStartAndDescendingFinishForViewAndOutline() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("task-date-sort-acceptance", undo), undo);
		project.initialize(false, false);
		// #1831: start on a Monday so the +1 / +2 day starts never fall on a weekend and collapse.
		project.setStartDate(com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.JANUARY, 5).getTimeInMillis());
		NormalTask later = project.createScriptedTask();
		later.setName("Date sort later");
		NormalTask earlier = project.createScriptedTask();
		earlier.setName("Date sort earlier");
		NormalTask tiedEarlier = project.createScriptedTask();
		tiedEarlier.setName("Date sort tied earlier");
		NormalTask emptyDate = project.createScriptedTask();
		emptyDate.setName("Date sort empty");
		long day = CalendarOption.getInstance().getMillisPerDay();
		long start = project.getStart();
		later.setDuration(day / 2);
		earlier.setDuration(4 * day);
		tiedEarlier.setDuration(day / 2);
		later.setStart(start + 2 * day);
		earlier.setStart(start + day);
		tiedEarlier.setStart(start + day);
		project.recalculate();
		// Zero is the task-date empty sentinel; keep it after the scheduling pass.
		emptyDate.getCurrentSchedule().setStart(0);
		emptyDate.getCurrentSchedule().setEnd(0);
		List<String> originalOutline = taskOrder(project);
		assertEquals(List.of("Date sort later", "Date sort earlier", "Date sort tied earlier", "Date sort empty"), originalOutline,
			"fixture must begin in outline order rather than date order");
		assertTrue(earlier.getStart() < later.getStart(), "fixture must retain distinct scheduled start dates after recalculation");
		assertEquals(earlier.getStart(), tiedEarlier.getStart(), "fixture must retain an equal-date tie after recalculation");
		assertEquals(0, emptyDate.getStart(), "fixture empty Start Date must retain the zero sentinel");
		long[] originalStarts = { later.getStart(), earlier.getStart(), tiedEarlier.getStart(), emptyDate.getStart() };
		long[] originalFinishes = { later.getEnd(), earlier.getEnd(), tiedEarlier.getEnd(), emptyDate.getEnd() };
		assertTrue(earlier.getEnd() > later.getEnd() && later.getEnd() > tiedEarlier.getEnd(),
			"fixture must distinguish Finish Date descending from Start Date ordering");

		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1120, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"task date-sort project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		GanttView ganttView = manager.getCurrentFrame().getGanttView();
		taskSortViewToRestore = manager.getCurrentFrame().topTransformConfiguration();
		previousTaskSortSpec = taskSortViewToRestore.getTransform().getTaskSortSpec();
		assertSame(ganttView.getSpreadSheet(), sheet);
		assertSame(sheet.getCache(), ganttView.getCache(), "task table and Gantt must share the live projection");
		assertEquals(originalOutline, visibleTaskOrder(sheet), "task table must initially follow outline order");

		AbstractButton viewTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ViewRibbonTask.title"));
		clickAndAwaitSelected(robot, viewTab, "Robot click did not select the View ribbon tab");
		openSortBy(robot);
		JComboBox<?> sorterChoice = findShowingTransformCombo("Sorter.StartDate");
		int dateSorterIndex = -1;
		for (int index = 0; index < sorterChoice.getItemCount(); index++) {
			Object item = sorterChoice.getItemAt(index);
			if (item instanceof CommonTransformFactory factory && "Sorter.StartDate".equals(factory.getId())) {
				dateSorterIndex = index;
				break;
			}
		}
		assertTrue(dateSorterIndex >= 0, "the shared task-view sorter list must expose Start Date");
		GuiAcceptanceSupport.selectComboBoxItem(robot, sorterChoice, dateSorterIndex);
		assertTrue(sorterChoice.getSelectedItem() instanceof CommonTransformFactory selectedSorter
				&& "Sorter.StartDate".equals(selectedSorter.getId()),
			"Robot keyboard selection must choose the Start Date sorter before dialog confirmation");
		Dialog chooser = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() instanceof Dialog dialog
			? dialog : null;
		assertNotNull(chooser, "the generic task Sort dialog must remain open after choosing a sorter");
		JComboBox<?> startDirection = findTaskSortDirection(chooser);
		assertEquals(0, startDirection.getSelectedIndex(), "Start Date begins in ascending order");
		click(robot, findShowingButtonByText(chooser, javax.swing.UIManager.getString("OptionPane.okButtonText")));
		GuiAcceptanceSupport.await(() -> visibleTaskOrder(sheet).equals(
			List.of("Date sort earlier", "Date sort tied earlier", "Date sort later", "Date sort empty")),
			"the physical View > Sort route did not apply the Start Date ordering stably; rows="
				+ visibleTaskOrder(sheet) + ", selectedSorter="
				+ manager.getCurrentFrame().topTransformConfiguration().getTransform().getUserSorterId());
		GuiAcceptanceSupport.await(() -> "Sorter.StartDate".equals(
			manager.getCurrentFrame().topTransformConfiguration().getTransform().getUserSorterId()),
			"the active task-view configuration did not retain Start Date as its selected sorter");
		assertEquals(originalOutline, taskOrder(project), "date sorting must remain view-only");
		assertArrayEquals(originalStarts, new long[] { later.getStart(), earlier.getStart(), tiedEarlier.getStart(), emptyDate.getStart() },
			"date sorting must not change task schedules");
		assertArrayEquals(originalFinishes, new long[] { later.getEnd(), earlier.getEnd(), tiedEarlier.getEnd(), emptyDate.getEnd() },
			"date sorting must not change task finishes");
		for (NormalTask task : List.of(earlier, tiedEarlier, later, emptyDate)) {
			int sheetRow = rowForTask(sheet, task);
			GraphicNode graphicNode = (GraphicNode) sheet.getCache().getGraphicNode(
				((CommonSpreadSheetModel) sheet.getModel()).getNode(sheetRow).getNode());
			int ganttRow = ganttView.getGantt().getCache().getVisibleNodes().getProjectionIndex().rowForNode(graphicNode);
			assertEquals(sheetRow, ganttRow, "sorted Start Date must keep table and Gantt rows aligned");
		}
		click(robot, cellOnScreen(sheet, rowForTask(sheet, tiedEarlier), nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> ganttView.getGantt().getHighlightedRows()
				.equals(java.util.Set.of(rowForTask(sheet, tiedEarlier))),
			"visible-row selection identity must follow the tied task after ascending Start Date sorting");

		openSortBy(robot);
		JComboBox<?> descendingStartChoice = findShowingTransformCombo("Sorter.StartDate");
		int descendingStartIndex = -1;
		for (int index = 0; index < descendingStartChoice.getItemCount(); index++) {
			if (descendingStartChoice.getItemAt(index) instanceof CommonTransformFactory factory
					&& "Sorter.StartDate".equals(factory.getId())) descendingStartIndex = index;
		}
		assertTrue(descendingStartIndex >= 0, "the shared task-view sorter list must expose Start Date");
		GuiAcceptanceSupport.selectComboBoxItem(robot, descendingStartChoice, descendingStartIndex);
		Dialog descendingStartChooser = (Dialog) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		JComboBox<?> descendingStartDirection = findTaskSortDirection(descendingStartChooser);
		GuiAcceptanceSupport.selectComboBoxItem(robot, descendingStartDirection, 1);
		click(robot, findShowingButtonByText(descendingStartChooser, javax.swing.UIManager.getString("OptionPane.okButtonText")));
		GuiAcceptanceSupport.await(() -> visibleTaskOrder(sheet).equals(
				List.of("Date sort later", "Date sort earlier", "Date sort tied earlier", "Date sort empty")),
			"descending Start Date must reverse distinct dates, preserve ties, and leave empty dates last; rows="
				+ visibleTaskOrder(sheet));
		assertEquals(originalOutline, taskOrder(project), "descending Start Date remains view-only");

		// Microsoft Project's Application.Sort documents Ascending1=False for a
		// selected field (https://learn.microsoft.com/en-us/office/vba/api/project.application.sort).
		// Exercise the documented direction through the same task-view route.
		openSortBy(robot);
		JComboBox<?> finishSorterChoice = findShowingTransformCombo("Sorter.StartDate");
		int finishSorterIndex = -1;
		for (int index = 0; index < finishSorterChoice.getItemCount(); index++) {
			Object item = finishSorterChoice.getItemAt(index);
			if (item instanceof CommonTransformFactory factory && "Sorter.FinishDate".equals(factory.getId())) {
				finishSorterIndex = index;
				break;
			}
		}
		assertTrue(finishSorterIndex >= 0, "the shared task-view sorter list must expose Finish Date");
		GuiAcceptanceSupport.selectComboBoxItem(robot, finishSorterChoice, finishSorterIndex);
		Dialog finishChooser = (Dialog) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		JComboBox<?> finishDirection = findTaskSortDirection(finishChooser);
		GuiAcceptanceSupport.selectComboBoxItem(robot, finishDirection, 1);
		assertEquals(1, finishDirection.getSelectedIndex(), "Finish Date must be explicitly set to descending");
		click(robot, findShowingButtonByText(finishChooser, javax.swing.UIManager.getString("OptionPane.okButtonText")));
		List<String> descendingFinishOrder = List.of("Date sort earlier", "Date sort later", "Date sort tied earlier", "Date sort empty");
		GuiAcceptanceSupport.await(() -> visibleTaskOrder(sheet).equals(descendingFinishOrder),
			"descending Finish Date must order by task finish, independently of Start Date; rows=" + visibleTaskOrder(sheet));
		assertEquals("Sorter.FinishDate", taskSortViewToRestore.getTransform().getUserSorterId());
		assertFalse(taskSortViewToRestore.getTransform().isUserSorterAscending());
		assertEquals(originalOutline, taskOrder(project), "descending view sort must not reorder the task model");
		assertArrayEquals(originalStarts, new long[] { later.getStart(), earlier.getStart(), tiedEarlier.getStart(), emptyDate.getStart() },
			"descending view sort must not change task starts");
		assertArrayEquals(originalFinishes, new long[] { later.getEnd(), earlier.getEnd(), tiedEarlier.getEnd(), emptyDate.getEnd() },
			"descending view sort must not change task finishes");
		NormalTask selectedAfterFinishSort = later;
		int finishSortSelectedRow = rowForTask(sheet, selectedAfterFinishSort);
		assertTrue(finishSortSelectedRow >= 0, "the selected Finish Date task must remain visible");
		click(robot, cellOnScreen(sheet, finishSortSelectedRow, nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> ganttView.getGantt().getHighlightedRows()
				.equals(java.util.Set.of(rowForTask(sheet, selectedAfterFinishSort))),
			"selecting a visible task after descending Finish Date must highlight its matching Gantt row");
		int selectedFinishSheetRow = rowForTask(sheet, selectedAfterFinishSort);
		GraphicNode selectedFinishGraphicNode = (GraphicNode) sheet.getCache().getGraphicNode(
			((CommonSpreadSheetModel) sheet.getModel()).getNode(selectedFinishSheetRow).getNode());
		assertSame(selectedAfterFinishSort, selectedFinishGraphicNode.getNode().getImpl(),
			"Finish Date selection must retain the selected task identity");
		int selectedFinishGanttRow = ganttView.getGantt().getCache().getVisibleNodes().getProjectionIndex()
			.rowForNode(selectedFinishGraphicNode);
		assertEquals(selectedFinishSheetRow, selectedFinishGanttRow,
			"selected Finish Date task must occupy the same visible table and Gantt row");

		// Microsoft Project's Sort dialog permits a secondary field with its own direction.
		// Keep Outline off is view-only here; this product contract does not rewrite WBS.
		openSortBy(robot);
		Dialog multiKeyChooser = (Dialog) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		JComboBox<?> multiPrimary = findShowingTransformCombo("Sorter.FinishDate");
		int startIndex = -1;
		for (int index = 0; index < multiPrimary.getItemCount(); index++) {
			if (multiPrimary.getItemAt(index) instanceof CommonTransformFactory factory
					&& "Sorter.StartDate".equals(factory.getId())) startIndex = index;
		}
		GuiAcceptanceSupport.selectComboBoxItem(robot, multiPrimary, startIndex);
		JComboBox<?> multiPrimaryDirection = findTaskSortDirection(multiKeyChooser);
		GuiAcceptanceSupport.selectComboBoxItem(robot, multiPrimaryDirection, 0);
		assertEquals(0, multiPrimaryDirection.getSelectedIndex(),
			"the new primary Start Date key must be explicitly ascending after a descending prior sort");
		JComboBox<?> secondField = UiComponentWalker.flatten(multiKeyChooser).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast)
			.filter(field -> "microproject.taskSort.secondary".equals(field.getName())).findFirst().orElseThrow();
		int nameIndex = -1;
		for (int index = 0; index < secondField.getItemCount(); index++) {
			if (secondField.getItemAt(index) instanceof CommonTransformFactory factory
					&& "Sorter.Name".equals(factory.getId())) nameIndex = index;
		}
		assertTrue(nameIndex >= 0, "the secondary key must use the shared task sorter catalog");
		GuiAcceptanceSupport.selectComboBoxItem(robot, secondField, nameIndex);
		assertTrue(secondField.getSelectedItem() instanceof CommonTransformFactory selectedName
				&& "Sorter.Name".equals(selectedName.getId()),
			"the physical chooser must select Name as its secondary key; selected="
				+ (secondField.getSelectedItem() instanceof CommonTransformFactory selected
					? selected.getId() : secondField.getSelectedItem())
				+ "; " + GuiAcceptanceSupport.comboState(secondField));
		JComboBox<?> secondDirection = UiComponentWalker.flatten(multiKeyChooser).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast)
			.filter(field -> "microproject.taskSort.secondaryDirection".equals(field.getName())).findFirst().orElseThrow();
		GuiAcceptanceSupport.selectComboBoxItem(robot, secondDirection, 1);
		assertEquals(1, secondDirection.getSelectedIndex(), "the secondary Name key must be explicitly descending");
		JCheckBox keepOutline = UiComponentWalker.flatten(multiKeyChooser).stream()
			.filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast)
			.filter(check -> "microproject.taskSort.keepOutline".equals(check.getName())).findFirst().orElseThrow();
		click(robot, keepOutline);
		click(robot, findShowingButtonByText(multiKeyChooser, javax.swing.UIManager.getString("OptionPane.okButtonText")));
		assertEquals(List.of(new TaskSortSpec.Key("Sorter.StartDate", true), new TaskSortSpec.Key("Sorter.Name", false)),
			taskSortViewToRestore.getTransform().getTaskSortSpec().keys(),
			"confirming the dialog must atomically commit both selected keys and directions");
		GuiAcceptanceSupport.await(() -> visibleTaskOrder(sheet).equals(
				List.of("Date sort tied earlier", "Date sort earlier", "Date sort later", "Date sort empty")),
			"the physical sort route must apply the secondary descending Name key; rows=" + visibleTaskOrder(sheet));
		assertFalse(taskSortViewToRestore.getTransform().isKeepOutline());
		assertEquals(List.of(new TaskSortSpec.Key("Sorter.StartDate", true), new TaskSortSpec.Key("Sorter.Name", false)),
			taskSortViewToRestore.getTransform().getTaskSortSpec().keys());
		assertEquals(originalOutline, taskOrder(project), "flat view sorting must not mutate task outline/WBS order");
		for (NormalTask task : List.of(earlier, tiedEarlier, later, emptyDate)) {
			int sheetRow = rowForTask(sheet, task);
			GraphicNode graphicNode = (GraphicNode) sheet.getCache().getGraphicNode(
					((CommonSpreadSheetModel) sheet.getModel()).getNode(sheetRow).getNode());
			assertEquals(1, sheet.getCache().getLevel(graphicNode), "flat sort rows must have one displayed level");
			int ganttRow = ganttView.getGantt().getCache().getVisibleNodes().getProjectionIndex().rowForNode(graphicNode);
			assertEquals(sheetRow, ganttRow, "flat view sort must keep table and Gantt rows aligned");
		}
		for (NormalTask task : List.of(earlier, tiedEarlier, later, emptyDate)) {
			int sheetRow = rowForTask(sheet, task);
			var graphicNode = sheet.getCache().getGraphicNode(((CommonSpreadSheetModel) sheet.getModel()).getNode(sheetRow).getNode());
			int ganttRow = ganttView.getGantt().getCache().getVisibleNodes().getProjectionIndex().rowForNode((GraphicNode) graphicNode);
			assertEquals(sheetRow, ganttRow, "Gantt must paint the task at the same visible row as its table row");
		}
		List<Long> flatModeIds = List.of(later.getId(), earlier.getId(), tiedEarlier.getId(), emptyDate.getId());
		openSortBy(robot);
		Dialog flatSortChooser = (Dialog) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		JCheckBox flatPermanent = UiComponentWalker.flatten(flatSortChooser).stream()
			.filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast)
			.filter(check -> "microproject.taskSort.permanentOrder".equals(check.getName())).findFirst().orElseThrow();
		assertFalse(flatPermanent.isEnabled(), "Keep Outline off must disable permanent ordering and renumbering");
		assertFalse(flatPermanent.isSelected(), "a flat projection cannot retain a permanent-order selection");
		JComboBox<?> reopenedSecondary = UiComponentWalker.flatten(flatSortChooser).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast)
			.filter(field -> "microproject.taskSort.secondary".equals(field.getName())).findFirst().orElseThrow();
		assertEquals("Sorter.Name", ((CommonTransformFactory) reopenedSecondary.getSelectedItem()).getId(),
			"reopening the chooser must restore the complete secondary key");
		JComboBox<?> reopenedSecondaryDirection = UiComponentWalker.flatten(flatSortChooser).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast)
			.filter(field -> "microproject.taskSort.secondaryDirection".equals(field.getName())).findFirst().orElseThrow();
		assertEquals(1, reopenedSecondaryDirection.getSelectedIndex(),
			"reopening the chooser must restore the secondary key direction");
		JCheckBox reopenedKeepOutline = UiComponentWalker.flatten(flatSortChooser).stream()
			.filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast)
			.filter(check -> "microproject.taskSort.keepOutline".equals(check.getName())).findFirst().orElseThrow();
		assertFalse(reopenedKeepOutline.isSelected(), "reopening the chooser must restore Keep Outline=false");
		clickDisabled(robot, flatPermanent);
		assertFalse(flatPermanent.isSelected(), "a disabled permanent-order option cannot be activated physically");
		click(robot, findShowingButtonByText(flatSortChooser, javax.swing.UIManager.getString("OptionPane.cancelButtonText")));
		GuiAcceptanceSupport.await(() -> !flatSortChooser.isShowing(), "flat sort review dialog did not close");
		assertEquals(originalOutline, taskOrder(project), "flat mode must never mutate WBS order");
		assertEquals(flatModeIds, List.of(later.getId(), earlier.getId(), tiedEarlier.getId(), emptyDate.getId()),
			"flat mode must never permanently renumber task IDs");
		click(robot, cellOnScreen(sheet, rowForTask(sheet, tiedEarlier), nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> ganttView.getGantt().getHighlightedRows()
				.equals(java.util.Set.of(rowForTask(sheet, tiedEarlier))),
			"the rendered Gantt highlight did not follow the sorted task's table row");
		Point selectedRowHeaderPoint = rowHeaderTargetOnScreen(sheet.getRowHeader(), rowForTask(sheet, tiedEarlier), false).screenPoint();
		click(robot, new Rectangle(selectedRowHeaderPoint.x, selectedRowHeaderPoint.y, 1, 1));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(tiedEarlier),
			"the task row-header selection precondition was not established before permanent sorting");

		List<Long> originalIds = List.of(later.getId(), earlier.getId(), tiedEarlier.getId(), emptyDate.getId());
		boolean undoBeforeCancel = project.getUndoController().canUndo();
		boolean dirtyBeforeCancel = project.needsSaving();
		openSortBy(robot);
		Dialog permanentChooser = (Dialog) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		JCheckBox permanentCheck = UiComponentWalker.flatten(permanentChooser).stream()
			.filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast)
			.filter(check -> check.getText().equals(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("Sort.PermanentTaskOrder"))).findFirst().orElseThrow();
		JCheckBox keepOutlineForCancel = UiComponentWalker.flatten(permanentChooser).stream()
			.filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast)
			.filter(check -> "microproject.taskSort.keepOutline".equals(check.getName())).findFirst().orElseThrow();
		click(robot, keepOutlineForCancel);
		assertTrue(permanentCheck.isEnabled(), "permanent ordering is available after restoring Keep Outline");
		click(robot, permanentCheck);
		click(robot, findShowingButtonByText(permanentChooser, javax.swing.UIManager.getString("OptionPane.okButtonText")));
		GuiAcceptanceSupport.await(() -> java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() instanceof Dialog dialog
				&& dialog != permanentChooser, "permanent task sort did not ask for a second confirmation");
		Dialog confirmation = (Dialog) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		click(robot, findShowingButtonByText(confirmation, javax.swing.UIManager.getString("OptionPane.noButtonText")));
		GuiAcceptanceSupport.await(() -> !confirmation.isShowing(), "No did not cancel permanent task sorting");
		assertEquals(originalOutline, taskOrder(project), "confirmation cancel must leave task order unchanged");
		assertEquals(originalIds, List.of(later.getId(), earlier.getId(), tiedEarlier.getId(), emptyDate.getId()),
			"confirmation cancel must leave task IDs unchanged");
		assertEquals(undoBeforeCancel, project.getUndoController().canUndo(), "confirmation cancel must not add an Undo edit");
		assertEquals(dirtyBeforeCancel, project.needsSaving(), "confirmation cancel must not dirty the project");

		openSortBy(robot);
		JComboBox<?> permanentSorterAgain = findShowingTransformCombo("Sorter.FinishDate");
		int finishDateIndex = -1;
		for (int index = 0; index < permanentSorterAgain.getItemCount(); index++) {
			Object item = permanentSorterAgain.getItemAt(index);
			if (item instanceof CommonTransformFactory factory && "Sorter.FinishDate".equals(factory.getId())) {
				finishDateIndex = index;
				break;
			}
		}
		assertTrue(finishDateIndex >= 0);
		GuiAcceptanceSupport.selectComboBoxItem(robot, permanentSorterAgain, finishDateIndex);
		Dialog permanentChooserAgain = (Dialog) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		GuiAcceptanceSupport.selectComboBoxItem(robot, findTaskSortDirection(permanentChooserAgain), 1);
		assertEquals(1, findTaskSortDirection(permanentChooserAgain).getSelectedIndex(),
			"the permanent sort must use the explicitly selected descending direction");
		JCheckBox permanentCheckAgain = UiComponentWalker.flatten(permanentChooserAgain).stream()
			.filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast)
			.filter(check -> check.getText().equals(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
				.getString("Sort.PermanentTaskOrder"))).findFirst().orElseThrow();
		JCheckBox keepOutlineAgain = UiComponentWalker.flatten(permanentChooserAgain).stream()
			.filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast)
			.filter(check -> "microproject.taskSort.keepOutline".equals(check.getName())).findFirst().orElseThrow();
		click(robot, keepOutlineAgain);
		assertTrue(permanentCheckAgain.isEnabled(), "permanent ordering is enabled after restoring Keep Outline");
		click(robot, permanentCheckAgain);
		click(robot, findShowingButtonByText(permanentChooserAgain, javax.swing.UIManager.getString("OptionPane.okButtonText")));
		GuiAcceptanceSupport.await(() -> java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() instanceof Dialog dialog
				&& dialog != permanentChooserAgain, "confirmed permanent task sort did not ask before mutation");
		Dialog confirmationAgain = (Dialog) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
		click(robot, findShowingButtonByText(confirmationAgain,
				javax.swing.UIManager.getString("OptionPane.yesButtonText")));
		GuiAcceptanceSupport.await(() -> taskOrder(project).equals(descendingFinishOrder),
			"confirmed permanent Finish Date descending sort did not change outline order");
		assertTrue(manager.getCurrentFrame().getSelectedImpls(false).contains(tiedEarlier),
			"permanent sorting must preserve selected task identity");
		assertTrue(earlier.getId() < later.getId() && later.getId() < tiedEarlier.getId() && tiedEarlier.getId() < emptyDate.getId(),
			"permanent descending task sort must renumber IDs in outline order");
		assertEquals(ViewTransformer.SORTER_NONE_ID,
			manager.getCurrentFrame().topTransformConfiguration().getTransform().getUserSorterId(),
			"permanent ordering must clear the view-only sorter after applying it to the model");
		for (NormalTask task : List.of(earlier, tiedEarlier, later, emptyDate)) {
			int sheetRow = rowForTask(sheet, task);
			var graphicNode = sheet.getCache().getGraphicNode(((CommonSpreadSheetModel) sheet.getModel()).getNode(sheetRow).getNode());
			int ganttRow = ganttView.getGantt().getCache().getVisibleNodes().getProjectionIndex().rowForNode((GraphicNode) graphicNode);
			assertEquals(sheetRow, ganttRow, "Gantt must paint permanently reordered tasks at their table rows");
		}
		ByteArrayOutputStream permanentMpo = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, permanentMpo), "MPO save rejected the permanent task order");
		Project permanentReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(permanentMpo.toByteArray()));
		assertEquals(descendingFinishOrder,
			taskOrder(permanentReload), "MPO reload must preserve permanent task ordering");
		assertEquals(List.of(earlier.getId(), later.getId(), tiedEarlier.getId(), emptyDate.getId()),
			List.of(taskNamed(permanentReload, "Date sort earlier").getId(),
				taskNamed(permanentReload, "Date sort later").getId(),
				taskNamed(permanentReload, "Date sort tied earlier").getId(),
				taskNamed(permanentReload, "Date sort empty").getId()),
			"MPO reload must preserve renumbered task IDs");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> taskOrder(project).equals(originalOutline),
			"one Undo must restore the previous task order");
		assertEquals(originalIds, List.of(later.getId(), earlier.getId(), tiedEarlier.getId(), emptyDate.getId()),
			"one Undo must restore the previous task IDs");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> taskOrder(project).equals(descendingFinishOrder),
			"one Redo must restore the permanent task order");
	}

	@Test
	void nextOverallocationSelectsNextVisibleTaskAndWrapsWithoutMutatingSchedule() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("ribbon-next-overallocation", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask first = project.createScriptedTask();
		first.setName("Next Overallocation first task");
		NormalTask second = project.createScriptedTask();
		second.setName("Next Overallocation second task");
		Resource resource = pool.newResourceInstance();
		resource.setName("Next Overallocation resource");
		AssignmentService.getInstance().newAssignment(first, resource, 1.0, 0L, getClass());
		AssignmentService.getInstance().newAssignment(second, resource, 1.0, 0L, getClass());
		project.recalculate();
		assertTrue(new com.microproject.model.resource.TeamPlannerService().overallocatedTasks(project).containsAll(List.of(first, second)),
			"the acceptance fixture must contain two genuinely overallocated tasks");
		long firstStart = first.getStart();
		long firstFinish = first.getEnd();
		long secondStart = second.getStart();
		long secondFinish = second.getEnd();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"Next Overallocation task sheet did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		click(robot, cellOnScreen(sheet, rowForTask(sheet, first), nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(first),
			"physical task click did not select the first overallocated task");
		AbstractButton resourceTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ResourceRibbonTask.title"));
		clickAndAwaitSelected(robot, resourceTab, "Robot click did not select the Resource ribbon tab");
		AbstractButton next = findShowingButtonByCommand("RibbonNextOverallocation");
		GuiAcceptanceSupport.await(next::isEnabled, "Next Overallocation must be enabled in a task view");
		click(robot, next);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(second),
			"Next Overallocation did not select the next overallocated task in visible row order");
		assertFalse(next.isSelected(), "Next Overallocation is a momentary navigation command");
		assertTrue(sheet.getVisibleRect().contains(sheet.getCellRect(rowForTask(sheet, second), 0, true)),
			"the destination task row must be visible after navigation");
		click(robot, next);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(first),
			"Next Overallocation must wrap to the first visible candidate at the end of the list");
		assertEquals(firstStart, first.getStart());
		assertEquals(firstFinish, first.getEnd());
		assertEquals(secondStart, second.getStart());
		assertEquals(secondFinish, second.getEnd());
		SwingUtilities.invokeAndWait(() -> {
			((com.microproject.model.resource.ResourceImpl) resource).setMaximumUnits(2.0);
			project.recalculate();
		});
		assertTrue(new com.microproject.model.resource.TeamPlannerService().overallocatedTasks(project).isEmpty(),
			"the empty-result state must have no remaining overallocated task");
		click(robot, next);
		String noCandidateMessage = com.microproject.ui.dialog.UsabilityStrings.text("resource.nextOverallocation.noneVisible");
		GuiAcceptanceSupport.await(() -> findDialogContainingText(noCandidateMessage) != null,
			"an empty result must explain that no visible overallocation remains");
		Dialog noCandidateDialog = findDialogContainingText(noCandidateMessage);
		click(robot, findShowingButtonByText(noCandidateDialog, Messages.getString("ButtonText.OK")));
		assertEquals(firstStart, first.getStart(), "navigation and empty-result feedback must not change schedules");
		assertEquals(secondStart, second.getStart(), "navigation and empty-result feedback must not change schedules");
	}

	@Test
	void nextOverallocationUsesDatedCutoverAndSkipsTheVisibleUnderCapacityTask() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("ribbon-dated-overallocation", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);

		// microProject stores project wall time on the model's GMT clock.
		long hour = 3_600_000L;
		long morning = Instant.parse("2031-01-06T08:00:00Z").toEpochMilli(); // Monday
		long bookingStart = morning + hour;
		long cutover = morning + 2L * hour;
		long bookingEnd = morning + 3L * hour;
		project.setStart(morning);
		project.setStartConstraint(morning);
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Shared capacity changes from 100% to 50%");
		resource.setMaximumUnits(1D);
		((Availability) resource.getAvailabilityTable().newValueObject(cutover)).setMaximumUnits(0.50D);

		// Outline order is First / Control / Second. The control is deliberately
		// scheduled earlier: Next is ordinary visible row order, not date sorting.
		Assignment firstBooking = bookForDatedOverallocation(project, resource, "First spanning booking",
			bookingStart, 2L * hour, 0.30D);
		Assignment controlBooking = bookForDatedOverallocation(project, resource, "Unaffected before either booking",
			morning, hour, 0.30D);
		Assignment secondBooking = bookForDatedOverallocation(project, resource, "Second spanning booking",
			bookingStart, 2L * hour, 0.30D);
		NormalTask first = (NormalTask) firstBooking.getTask();
		NormalTask control = (NormalTask) controlBooking.getTask();
		NormalTask second = (NormalTask) secondBooking.getTask();
		List<NormalTask> tasks = List.of(first, control, second);
		List<Assignment> bookings = List.of(firstBooking, controlBooking, secondBooking);
		project.recalculate();
		assertEquals(List.of(bookingStart, morning, bookingStart), bookings.stream().map(Assignment::getStart).toList());
		assertEquals(List.of(bookingEnd, bookingStart, bookingEnd), bookings.stream().map(Assignment::getEnd).toList());
		assertEquals(hour, resource.getEffectiveWorkCalendar().compare(cutover, bookingStart, false));
		assertEquals(hour, resource.getEffectiveWorkCalendar().compare(bookingEnd, cutover, false));
		assertEquals(1D, ((Availability) resource.getAvailabilityTable().findActive(bookingStart)).getMaximumUnits());
		assertEquals(0.50D, ((Availability) resource.getAvailabilityTable().findActive(cutover)).getMaximumUnits());

		showProject(project);
		SwingUtilities.invokeAndWait(() -> {
			Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			window.setBounds(usable.x, usable.y, Math.min(1600, usable.width), Math.min(700, usable.height));
		});
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet().isShowing(),
			"the dated overallocation task table must be visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		GuiAcceptanceSupport.awaitLaidOut(window, "the dated task rows must be laid out", sheet);
		int firstRow = sheet.convertRowIndexToView(rowForTask(sheet, first));
		int controlRow = sheet.convertRowIndexToView(rowForTask(sheet, control));
		int secondRow = sheet.convertRowIndexToView(rowForTask(sheet, second));
		assertTrue(firstRow >= 0 && firstRow < controlRow && controlRow < secondRow,
			"the three tasks, with the unaffected one between the two overloaded ones, must all be visible");
		assertTrue(sheet.getVisibleRect().contains(sheet.getCellRect(controlRow, nameColumn(sheet), true)),
			"the under-capacity control must be on screen, not hidden by a filter");

		click(robot, cellOnScreen(sheet, firstRow, nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> sheetHasOnlySelectedTask(sheet, first),
			"the first spanning task must be selected via its visible row");
		AbstractButton resourceTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("ResourceRibbonTask.title"));
		clickAndAwaitSelected(robot, resourceTab, "Robot click did not select the Resource ribbon tab");
		var taskStarts = tasks.stream().map(NormalTask::getStart).toList();
		var taskFinishes = tasks.stream().map(NormalTask::getEnd).toList();
		var assignmentStarts = bookings.stream().map(Assignment::getStart).toList();
		var assignmentFinishes = bookings.stream().map(Assignment::getEnd).toList();
		var assignmentUnits = bookings.stream().map(Assignment::getUnits).toList();
		var assignmentWork = bookings.stream().map(assignment -> assignment.getWork(null)).toList();
		var namesBefore = undo.getUndoNames(100);
		var dirtyBefore = project.captureDirtyState();
		long revisionBefore = project.getMutationState().revision();

		AbstractButton next = findVisibleOrOverflowButton(robot, "RibbonNextOverallocation");
		GuiAcceptanceSupport.await(next::isEnabled, "Next Overallocation must be enabled in the task view");
		click(robot, next);
		GuiAcceptanceSupport.await(() -> sheetHasOnlySelectedTask(sheet, second),
			"Next Overallocation must skip the visible under-capacity task and select the second affected task");
		assertTrue(sheet.getVisibleRect().contains(sheet.getCellRect(secondRow, 0, true)),
			"the second affected task row must remain visible");
		// Re-find the real command: selecting an item may close its overflow popup.
		click(robot, findVisibleOrOverflowButton(robot, "RibbonNextOverallocation"));
		GuiAcceptanceSupport.await(() -> sheetHasOnlySelectedTask(sheet, first),
			"Next Overallocation must wrap to the first affected task in visible row order");

		assertEquals(taskStarts, tasks.stream().map(NormalTask::getStart).toList());
		assertEquals(taskFinishes, tasks.stream().map(NormalTask::getEnd).toList());
		assertEquals(assignmentStarts, bookings.stream().map(Assignment::getStart).toList());
		assertEquals(assignmentFinishes, bookings.stream().map(Assignment::getEnd).toList());
		assertEquals(assignmentUnits, bookings.stream().map(Assignment::getUnits).toList());
		assertEquals(assignmentWork, bookings.stream().map(assignment -> assignment.getWork(null)).toList());
		assertEquals(namesBefore, undo.getUndoNames(100), "selection must create no Undo entry");
		assertEquals(dirtyBefore, project.captureDirtyState(), "selection must not dirty the project");
		assertEquals(revisionBefore, project.getMutationState().revision(), "selection must not mutate the project model");
	}

	private Assignment bookForDatedOverallocation(Project project, Resource resource, String name, long start,
			long duration, double units) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		task.setDuration(duration);
		new TeamPlannerService().reschedule(task, start, this);
		Assignment booking = AssignmentService.getInstance().newAssignment(task, resource, units, 0L, this);
		booking.adjustRemainingDuration(duration, false);
		return booking;
	}

	@Test
	void unlinkingOneTaskWithMultipleLinksPromptsAndRemovesOnlyTheChosenLink() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("ribbon-unlink-choice", undo), undo);
		project.initialize(false, false);
		NormalTask predecessor = project.createScriptedTask(); predecessor.setName("Choice predecessor");
		NormalTask selected = project.createScriptedTask(); selected.setName("Choice selected");
		NormalTask successor = project.createScriptedTask(); successor.setName("Choice successor");
		Dependency incoming = DependencyService.getInstance().newDependency(predecessor, selected, DependencyType.FS, 0L, this);
		Dependency outgoing = DependencyService.getInstance().newDependency(selected, successor, DependencyType.SS, 0L, this);
		project.recalculate();
		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1600, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null && manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"unlink-choice project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		Gantt gantt = manager.getCurrentFrame().getGanttView().getGantt();
		Object successorPredecessorsBefore = predecessorCellValue(sheet, successor);
		click(robot, cellOnScreen(sheet, rowForTask(sheet, selected), nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).contains(selected),
			"single task selection was not retained for unlink choice");
		AbstractButton taskTab = findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu")
			.getString("TaskRibbonTask.title"));
		clickAndAwaitSelected(robot, taskTab, "Robot click did not select the Task ribbon tab");
		AbstractButton unlink = findVisibleOrOverflowButton(robot, "RibbonUnlink");
		GuiAcceptanceSupport.await(unlink::isEnabled, "Unlink remained disabled for a selected task with dependencies");
		undo.clear();
		assertEquals(2, gantt.getModel().getCache().getEdgesSize(), "fixture must show both incident Gantt dependencies");
		click(robot, unlink);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
			.anyMatch(candidate -> candidate instanceof java.awt.Dialog && candidate.isShowing()),
			"unlink choice dialog did not open");
		JComboBox<?> dependencyChoices = awaitVisibleCombo();
		assertEquals(2, dependencyChoices.getItemCount(), "chooser must offer both incident dependencies");
		assertTrue(dependencyChoices.getItemAt(1).toString().contains("Choice selected → Choice successor"),
			"second chooser option must be the outgoing dependency selected for removal");
		click(robot, dependencyChoices);
		robot.keyPress(KeyEvent.VK_DOWN);
		robot.keyRelease(KeyEvent.VK_DOWN);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> selected.getPredecessorList().size() + selected.getSuccessorList().size() == 1
				&& gantt.getModel().getCache().getEdgesSize() == 1,
			"unlink choice did not remove exactly one incident dependency");
		assertEquals(1, selected.getPredecessorList().size() + selected.getSuccessorList().size());
		assertSame(incoming, selected.getPredecessorList().iterator().next(),
			"the incoming link must remain after choosing the outgoing link");
		assertFalse(selected.getSuccessorList().contains(outgoing),
			"the chosen outgoing link must be absent from the selected task's rendered relationship model");
		assertTrue(rowForTask(sheet, selected) >= 0, "the selected task must remain in the spreadsheet after Unlink");
		assertNotEquals(successorPredecessorsBefore, predecessorCellValue(sheet, successor),
			"the successor's spreadsheet Predecessors cell must reflect the removed dependency");
		ByteArrayOutputStream removedSnapshot = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, removedSnapshot), "MPO save failed after the physical multi-link Unlink");
		Project removedReload = new MpoFileImporter().loadProject(new ByteArrayInputStream(removedSnapshot.toByteArray()));
		NormalTask reloadedSelected = taskNamed(removedReload, "Choice selected");
		assertEquals(1, reloadedSelected.getPredecessorList().size(), "MPO reload must preserve the remaining incoming link");
		assertEquals(0, reloadedSelected.getSuccessorList().size(), "MPO reload must preserve removal of the outgoing link");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> selected.getSuccessorList().size() == 1
				&& gantt.getModel().getCache().getEdgesSize() == 2
				&& java.util.Objects.equals(successorPredecessorsBefore, predecessorCellValue(sheet, successor)),
			"physical Ctrl+Z did not restore the chosen outgoing link and Gantt edge");
		assertSame(outgoing, selected.getSuccessorList().iterator().next(), "Undo must restore the chosen dependency");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> selected.getSuccessorList().isEmpty()
				&& gantt.getModel().getCache().getEdgesSize() == 1
				&& !java.util.Objects.equals(successorPredecessorsBefore, predecessorCellValue(sheet, successor)),
			"physical Ctrl+Y did not remove only the chosen outgoing link again");
		assertEquals(1, selected.getPredecessorList().size(), "Redo must preserve the unchosen incoming link");
	}

	private static JComboBox<?> awaitVisibleCombo() throws Exception {
		final JComboBox<?>[] result = new JComboBox<?>[1];
		GuiAcceptanceSupport.await(() -> {
			for (Window window : Window.getWindows()) {
				if (window.isShowing() && window instanceof java.awt.Container container) {
					result[0] = findCombo(container);
					if (result[0] != null) return true;
				}
			}
			return false;
		}, "unlink choice combo did not become visible");
		return result[0];
	}

	private static Object predecessorCellValue(SpreadSheet sheet, NormalTask task) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		int modelColumn = -1;
		for (int column = 0; column < model.getColumnCount(); column++) {
			Field field = model.getFieldInColumn(column);
			if (field != null && "Field.predecessors".equals(field.getId())) {
				modelColumn = column;
				break;
			}
		}
		if (modelColumn < 0) throw new AssertionError("Task spreadsheet is missing the Predecessors field");
		int viewRow = sheet.convertRowIndexToView(rowForTask(sheet, task));
		int viewColumn = sheet.convertColumnIndexToView(modelColumn);
		return sheet.getValueAt(viewRow, viewColumn);
	}

	private static JComboBox<?> findCombo(java.awt.Container container) {
		for (java.awt.Component child : container.getComponents()) {
			if (child instanceof JComboBox<?> combo && combo.isShowing()) return combo;
			if (child instanceof java.awt.Container nested) {
				JComboBox<?> found = findCombo(nested);
				if (found != null) return found;
			}
		}
		return null;
	}

	@Test
	void secondaryDocumentWindowUsesTheSameRibbonShell() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for window coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		NormalTask first = createTask();
		NormalTask second = createTask();
		second.getOwningProject().setName("secondary-window-second");
		second.getOwningProject().setUniqueId(first.getOwningProject().getUniqueId() + 1);
		first.getOwningProject().setFileName("secondary-window-first.mpo");
		second.getOwningProject().setFileName("secondary-window-second.mpo");
		showProject(first.getOwningProject());
		SwingUtilities.invokeAndWait(() -> window.setAlwaysOnTop(false));
		assertFalse(window.isAlwaysOnTop(), "the primary test fixture must not cover the secondary document window");
		SwingUtilities.invokeAndWait(() -> manager.addProjectFrame(second.getOwningProject()));
		assertTrue(manager.getFrameManager().getAllFrames().size() >= 2,
			"second document was not registered: firstId=" + first.getOwningProject().getUniqueId()
				+ " secondId=" + second.getOwningProject().getUniqueId()
				+ " sameProject=" + (first.getOwningProject() == second.getOwningProject())
				+ " equals=" + first.getOwningProject().equals(second.getOwningProject()));
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof MainRibbonFrame && candidate != window)
			.map(MainRibbonFrame.class::cast)
			.anyMatch(candidate -> candidate.isShowing() && candidate.getRibbonPanel() != null
				&& documentTitleContains(candidate, "secondary-window-second")),
			"secondary document window did not install the ribbon shell");
		second.getOwningProject().setDirty(false);
		second.getOwningProject().setGroupDirty(false);
		previousJobQueue = SessionFactory.getInstance().getJobQueue();
		if (previousJobQueue == null)
			SessionFactory.getInstance().setJobQueue(new JobQueue("gui-acceptance", false));
		MainRibbonFrame secondary = java.util.Arrays.stream(Window.getWindows())
			.filter(candidate -> candidate instanceof MainRibbonFrame && candidate != window)
			.map(MainRibbonFrame.class::cast)
			.filter(candidate -> candidate.isShowing() && documentTitleContains(candidate, "secondary-window-second"))
			.findFirst().orElseThrow(() -> new AssertionError("secondary window disappeared"));
		assertWindowFitsUsableScreen(window, "primary document window");
		assertWindowFitsUsableScreen(secondary, "secondary document window");
		DocumentFrame secondaryDocument = manager.getFrameForProject(second.getOwningProject());
		assertNotNull(secondaryDocument, "secondary project must remain registered before close");
		assertEquals(2, manager.getFrameManager().getAllFrames().size());
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		activateWindow(robot, secondary);
		GuiAcceptanceSupport.await(secondary::isFocused,
			"physical activation did not bring the secondary document window above the primary window");
		RibbonController primaryRibbon = (RibbonController) window.getRibbonPanel()
			.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
		RibbonController secondaryRibbon = (RibbonController) secondary.getRibbonPanel()
			.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
		RibbonDisplayMode primaryMode = primaryRibbon.getRibbonDisplayMode();
		RibbonDisplayMode secondaryMode = secondaryRibbon.getRibbonDisplayMode();
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_F1);
		robot.keyRelease(KeyEvent.VK_F1);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> secondaryRibbon.getRibbonDisplayMode() != secondaryMode,
			"physical Ctrl+F1 did not toggle the secondary document ribbon");
		assertEquals(primaryMode, primaryRibbon.getRibbonDisplayMode(),
			"a secondary root-pane shortcut must not toggle the primary window ribbon");
		AbstractButton closeButton = WindowAcceptanceAssertions.findFlatLafTitleButton(secondary, "Close");
		clickWithWindowsDpi(robot, secondary, closeButton, boundsOnScreen(closeButton));
		GuiAcceptanceSupport.await(() -> !secondary.isShowing(),
			"Robot title-bar close button did not close the secondary window");
		GuiAcceptanceSupport.await(() -> manager.getFrameForProject(second.getOwningProject()) == null,
			"closed secondary window left its project registered in the frame manager");
		assertTrue(window.isShowing(), "closing the secondary document must leave the primary window visible");
		assertEquals(1, manager.getFrameManager().getAllFrames().size(),
			"closing a secondary project must preserve the primary document frame");
	}

	private static boolean documentTitleContains(MainRibbonFrame frame, String expected) {
		return frame.getRibbonPanel() != null && UiComponentWalker.flatten(frame.getRibbonPanel()).stream()
			.filter(JLabel.class::isInstance).map(JLabel.class::cast)
			.anyMatch(label -> "officeChromeDocumentTitle".equals(label.getName())
				&& label.getText() != null && label.getText().contains(expected));
	}

	private static void awaitLagUndoDiagnostic(String label, java.util.function.BooleanSupplier condition,
		Project project, Dependency dependency, NormalTask successor) throws Exception {
		try {
			com.microproject.ui.testsupport.TestAwait.awaitTrue(condition, java.time.Duration.ofSeconds(5), "lag Undo to restore " + label);
		} catch (AssertionError timedOut) {
			// the assertion below adds the final state
		}
		assertTrue(condition.getAsBoolean(), "lag Undo did not restore " + label + "; final state: "
			+ lagUndoDiagnostic(project, dependency, successor));
	}

	private static String lagUndoDiagnostic(Project project, Dependency dependency, NormalTask successor) {
		java.awt.Component focused = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		javax.swing.JRootPane rootPane = SwingUtilities.getRootPane(focused);
		javax.swing.KeyStroke ctrlZ = javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK);
		Object actionKey = rootPane == null ? null
			: rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(ctrlZ);
		javax.swing.Action action = rootPane == null || actionKey == null ? null
			: rootPane.getActionMap().get(actionKey);
		com.microproject.undo.UndoController undo = project.getUndoController();
		return "lag=" + dependency.getLag() + ", type=" + dependency.getDependencyType()
			+ ", successorStart=" + successor.getStart() + ", successorFinish=" + successor.getEnd()
			+ ", canUndo=" + undo.canUndo() + ", canRedo=" + undo.canRedo()
			+ ", undoName=" + undo.getUndoName() + ", redoName=" + undo.getRedoName()
			+ ", focus=" + (focused == null ? "null" : focused.getClass().getName() + "@"
				+ Integer.toHexString(System.identityHashCode(focused)))
			+ ", rootPane=" + (rootPane == null ? "null" : rootPane.getClass().getName())
			+ ", ctrlZKey=" + ctrlZ + ", ctrlZActionKey=" + actionKey
			+ ", ctrlZAction=" + (action == null ? "null" : action.getClass().getName() + "@"
				+ Integer.toHexString(System.identityHashCode(action)));
	}

	private record OutlineFixture(Project project, DataFactoryUndoController undo, NormalTask parent,
			NormalTask firstSibling, NormalTask lastSibling, NormalTask leaf,
			NormalTask adjacentFirst, NormalTask adjacentLast, NormalTask readOnlyTask) {}

	private static OutlineFixture createOutlineFixture(String poolName) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(poolName, undo), undo);
		project.initialize(false, false);
		Node parentNode = project.createLocalTaskNode(null);
		NormalTask parent = (NormalTask) parentNode.getImpl();
		parent.setName("Outline parent");
		Node firstNode = project.createLocalTaskNode(parentNode);
		NormalTask firstSibling = (NormalTask) firstNode.getImpl();
		firstSibling.setName("Outline first child");
		Node lastNode = project.createLocalTaskNode(parentNode);
		NormalTask lastSibling = (NormalTask) lastNode.getImpl();
		lastSibling.setName("Outline last child");
		Node leafNode = project.createLocalTaskNode(lastNode);
		NormalTask leaf = (NormalTask) leafNode.getImpl();
		leaf.setName("Outline leaf");
		NormalTask adjacentFirst = project.createScriptedTask();
		adjacentFirst.setName("Adjacent first");
		NormalTask adjacentLast = project.createScriptedTask();
		adjacentLast.setName("Adjacent last");
		NormalTask readOnlyTask = project.createScriptedTask();
		readOnlyTask.setName("Read-only external task");
		readOnlyTask.setExternal(true);
		project.recalculate();
		return new OutlineFixture(project, undo, parent, firstSibling, lastSibling, leaf,
			adjacentFirst, adjacentLast, readOnlyTask);
	}

	private static NormalTask createTask() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("ribbon-task-information", undo);
		Project project = Project.createProject(resourcePool, undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Ribbon information acceptance");
		project.getResourcePool().createScriptedResource().setName("Ribbon resource acceptance");
		return task;
	}

	private static Project loadNetworkThemeSample() throws Exception {
		Path sample = Path.of("..", "..", "samples", "Commercial construction project plan.pod").toAbsolutePath().normalize();
		assertTrue(Files.isRegularFile(sample), "Physical dark-theme acceptance sample must exist: " + sample);
		LocalFileImporter importer = new LocalFileImporter();
		importer.setFileName(sample.toString());
		importer.importFile();
		Project project = importer.getProject();
		assertNotNull(project, "Physical dark-theme POD sample must load");
		assertTrue(project.getTaskList().size() > 1, "Theme sample must contain multiple tasks");
		return project;
	}

	private static NormalTask createTaskWithProgress(double percentComplete) {
		NormalTask task = createTask();
		task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		task.setPercentComplete(percentComplete);
		assertEquals(percentComplete, task.getPercentComplete(), 0.00001d,
			"Progress fixture must use a nonzero-duration task so percent complete is task-level work progress");
		return task;
	}

	private static void assertProgressTaskFixtureRendered(SpreadSheet sheet, NormalTask task, double percentComplete)
			throws Exception {
		GuiAcceptanceSupport.await(() -> sheet.isShowing() && isTaskVisible(sheet, task),
			"Progress fixture task row did not render in the visible task sheet");
		int row = rowForTask(sheet, task);
		Rectangle nameCell = sheet.getCellRect(row, nameColumn(sheet), true);
		assertTrue(sheet.getVisibleRect().contains(nameCell),
			"Progress fixture task name cell must be inside the rendered spreadsheet viewport");
		assertEquals(percentComplete, task.getPercentComplete(), 0.00001d,
			"Progress fixture domain value must be established before the physical command");
	}

	private static NormalTask taskNamed(Project project, String name) {
		for (Task task : project.getTaskList()) {
			if (name.equals(task.getName()))
				return (NormalTask) task;
		}
		throw new AssertionError("Reloaded task is absent: " + name);
	}

	private static String queueIdentity(JobQueue queue) {
		return queue == null ? "null" : queue.getName() + "@" + Integer.toHexString(System.identityHashCode(queue));
	}

	private void showProject(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window candidate : Window.getWindows()) {
				if (candidate instanceof JFrame frame
					&& UiComponentWalker.flatten(frame).stream().anyMatch(ReportPreview.class::isInstance))
					frame.dispose();
				if (candidate instanceof Dialog && candidate.isShowing())
					candidate.dispose();
				if (candidate instanceof MainRibbonFrame)
					candidate.dispose();
			}
			window = new MainRibbonFrame("microProject — Task Information ribbon acceptance", null);
			manager = new GraphicManager(window) {
				@Override protected boolean beforeUpdateTasksRoute(DocumentFrame frame) {
					if (failUpdateTasksRoute) {
						failUpdateTasksRoute = false;
						throw new IllegalStateException("injected Update Tasks route failure");
					}
					return super.beforeUpdateTasksRoute(frame);
				}
			};
			window.setGraphicManager(manager);
			manager.initView();
			manager.addProjectFrame(project);
			window.setSize(1120, 700);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
			window.toFront();
			window.requestFocus();
		});
	}

	@Test
	// Microsoft documents one-shot formatting, double-click to continue, and Escape to stop; the exact
	// six task text attributes are a document-derived microProject rule because Project's support page
	// does not enumerate task-format fields. Gantt bar appearance remains a separate per-view style.
	// Source: https://support.microsoft.com/en-us/word/use-the-format-painter
	void formatPainterCopiesTaskTextStyleOnceOrContinuouslyWithUndoAndMpoReload() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("format-painter-acceptance", undo), undo);
		project.initialize(false, false);
		NormalTask source = project.createScriptedTask();
		source.setName("Format source");
		source.setFontFamily("Dialog");
		source.setFontSize(15);
		source.setFontColor(0x2457A6);
		source.setFontBold(true);
		source.setFontItalic(true);
		source.setFontStrikethrough(true);
		NormalTask firstTarget = project.createScriptedTask();
		firstTarget.setName("Format first target");
		NormalTask secondTarget = project.createScriptedTask();
		secondTarget.setName("Format second target");
		NormalTask thirdTarget = project.createScriptedTask();
		thirdTarget.setName("Format third target");
		NormalTask untouched = project.createScriptedTask();
		untouched.setName("Format untouched");
		project.recalculate();
		List<Long> originalIds = List.of(source.getId(), firstTarget.getId(), secondTarget.getId(),
			thirdTarget.getId(), untouched.getId());
		long[] originalDates = { firstTarget.getStart(), firstTarget.getEnd(), secondTarget.getStart(),
			secondTarget.getEnd(), thirdTarget.getStart(), thirdTarget.getEnd(), untouched.getStart(), untouched.getEnd() };
		long[] originalDurations = { firstTarget.getDurationMillis(), secondTarget.getDurationMillis(),
			thirdTarget.getDurationMillis(), untouched.getDurationMillis() };
		undo.clear();

		showProject(project);
		SwingUtilities.invokeAndWait(() -> window.setSize(1120, 700));
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().getActiveSpreadSheet() != null,
			"format-painter project did not become visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(robot, window);
		SpreadSheet sheet = manager.getCurrentFrame().getActiveSpreadSheet();
		int sourceRow = rowForTask(sheet, source);
		clickUntilSelected(robot, window, sheet, sourceRow, nameColumn(sheet));
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_SPACE);
		GuiAcceptanceSupport.await(() -> sheet.isColumnFullySelected(nameColumn(sheet)),
			"Ctrl+Space must select the active field's column");
		// Restore the source active field before selecting its row.
		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
		click(robot, cellOnScreen(sheet, sourceRow, nameColumn(sheet)));
		press(robot, KeyEvent.VK_SHIFT, KeyEvent.VK_SPACE);
		GuiAcceptanceSupport.await(() -> sheet.isRowHeaderSelectionActive() && sheet.isRowFullySelected(sourceRow),
			"Shift+Space must select the active task row through the root pane");
		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
		click(robot, cellOnScreen(sheet, sourceRow, nameColumn(sheet)));
		GuiAcceptanceSupport.await(() -> !sheet.isRowHeaderSelectionActive() && sheetHasOnlySelectedTask(sheet, source),
			"a physical task-name click did not restore ordinary row selection after Shift+Space");
		AbstractButton painter = findShowingButtonByCommand("RibbonFormatPainter");
		assertTrue(painter.isEnabled(), "Format Painter must be enabled for one editable task source");
		dismissTaskRibbonOverflow(robot, painter, () -> sheetHasOnlySelectedTask(sheet, source),
			"the Format Painter source selection must remain intact");
		robot.keyPress(KeyEvent.VK_SHIFT);
		click(robot, cellOnScreen(sheet, rowForTask(sheet, firstTarget), 0));
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false)
				.containsAll(List.of(source, firstTarget)), "Shift-click must create the mixed multi-task selection fixture");
		painter = findShowingButtonByCommand("RibbonFormatPainter");
		assertFalse(painter.isEnabled(), "Format Painter must reject a multiple-task source selection");
		dismissTaskRibbonOverflow(robot, painter,
			() -> manager.getCurrentFrame().getSelectedImpls(false).containsAll(List.of(source, firstTarget)),
			"the mixed task selection must remain intact");
		// The lead row can already be the source while Shift-click has extended the selection.
		// clickUntilSelected only checks that lead row, so issue an unmodified physical click
		// here to collapse the multi-selection before asserting single-source enablement.
		click(robot, cellOnScreen(sheet, rowForTask(sheet, source), 0));
		GuiAcceptanceSupport.await(() -> sheetHasOnlySelectedTask(sheet, source),
			"an unmodified source-row click did not collapse the Format Painter source selection");
		painter = findShowingButtonByCommand("RibbonFormatPainter");
		GuiAcceptanceSupport.await(painter::isEnabled, "Format Painter must re-enable for a single source task");
		painter = findShowingButtonByCommand("RibbonFormatPainter");
		click(robot, painter);
		GuiAcceptanceSupport.await(this::formatPainterActionSelected, "one-shot Format Painter did not enter its armed state");
		painter = findShowingButtonByCommand("RibbonFormatPainter");
		assertTrue(painter.isSelected(), "the current Format Painter control must show its armed state");
		dismissTaskRibbonOverflow(robot, painter, this::formatPainterActionSelected,
			"Format Painter must remain armed after dismissing its overflow");
		assertTrue(isDefaultTaskTextStyle(firstTarget) && isDefaultTaskTextStyle(secondTarget)
				&& isDefaultTaskTextStyle(thirdTarget),
			"moving focus to the ribbon while Format Painter is armed must not apply formatting");
		robot.keyPress(KeyEvent.VK_SHIFT);
		click(robot, cellOnScreen(sheet, rowForTask(sheet, secondTarget), 0));
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame().getSelectedImpls(false).size() == 3
				&& manager.getCurrentFrame().getSelectedImpls(false).containsAll(List.of(source, firstTarget, secondTarget)),
			"one physical Shift-click must select the source and both target tasks together");
		GuiAcceptanceSupport.await(() -> hasTaskTextStyle(firstTarget, source) && hasTaskTextStyle(secondTarget, source),
			"one physical multi-row target selection did not receive all six source text-style properties");
		GuiAcceptanceSupport.await(() -> !formatPainterActionSelected(),
			"one-shot Format Painter must disarm after one target selection");
		painter = findShowingButtonByCommand("RibbonFormatPainter");
		assertFalse(painter.isSelected(), "the current Format Painter control must show its disarmed state");
		dismissTaskRibbonOverflow(robot, painter, () -> !formatPainterActionSelected(),
			"one-shot Format Painter must remain disarmed");
		assertTrue(undo.canUndo(), "one target application must create one undoable mutation");
		assertEquals("Format first target", firstTarget.getName(), "format painting must preserve task data");
		assertEquals("Format second target", secondTarget.getName(), "format painting must preserve every selected task name");
		assertEquals("Format third target", thirdTarget.getName(), "format painting must preserve unselected task data");
		assertEquals("Format untouched", untouched.getName(), "format painting must preserve unrelated task data");
		assertArrayEquals(originalDates, new long[] { firstTarget.getStart(), firstTarget.getEnd(), secondTarget.getStart(),
			secondTarget.getEnd(), thirdTarget.getStart(), thirdTarget.getEnd(), untouched.getStart(), untouched.getEnd() },
			"text formatting must not change schedule dates");
		assertArrayEquals(originalDurations, new long[] { firstTarget.getDurationMillis(), secondTarget.getDurationMillis(),
			thirdTarget.getDurationMillis(), untouched.getDurationMillis() }, "text formatting must preserve task durations");
		java.awt.Font fallback = new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 12);
		assertEquals(com.microproject.ui.view.TaskFontStyle.resolveFont(source, fallback),
			com.microproject.ui.view.TaskFontStyle.resolveFont(firstTarget, fallback),
			"the task sheet and Gantt text renderer must resolve the same copied text format");
		java.awt.Component renderedTaskName = renderedTaskNameCell(sheet, firstTarget);
		assertEquals(com.microproject.ui.view.TaskFontStyle.resolveFont(firstTarget, renderedTaskName.getFont()),
			renderedTaskName.getFont(), "the rendered task-table name must display the copied font attributes");
		assertEquals(com.microproject.ui.view.TaskFontStyle.resolveColor(firstTarget, renderedTaskName.getForeground()),
			renderedTaskName.getForeground(), "the rendered task-table name must display the copied font color");

		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> isDefaultTaskTextStyle(firstTarget) && isDefaultTaskTextStyle(secondTarget),
			"one Undo did not restore both targets' original task text styles atomically");
		press(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> hasTaskTextStyle(firstTarget, source) && hasTaskTextStyle(secondTarget, source),
			"one Redo did not restore both targets' copied task text styles atomically");

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter importer = new MpoFileImporter();
		assertTrue(importer.saveProject(project, saved), "MPO save rejected the formatted task project");
		Project reloaded = importer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		Task reloadedFirst = taskNamed(reloaded, "Format first target");
		Task reloadedSecond = taskNamed(reloaded, "Format second target");
		assertTrue(reloadedFirst.isFontBold() && reloadedFirst.isFontItalic() && reloadedFirst.isFontStrikethrough());
		assertEquals("Dialog", reloadedFirst.getFontFamily());
		assertEquals(15, reloadedFirst.getFontSize());
		assertEquals(Integer.valueOf(0x2457A6), reloadedFirst.getFontColor());
		assertTrue(hasTaskTextStyle(reloadedSecond, source), "MPO reload must preserve the second painted target style");

		// Undo/Redo leaves the painted multi-row selection active. The helper below
		// only checks the lead row and could skip the click while that selection
		// still contains several tasks, so explicitly collapse it before rearming.
		click(robot, cellOnScreen(sheet, rowForTask(sheet, source), 0));
		GuiAcceptanceSupport.await(() -> sheetHasOnlySelectedTask(sheet, source),
			"a physical source-row click did not collapse the painted multi-row selection");
		// An actual double-click in a collapsed group must reach the same button twice.
		// Looking it up again between clicks can silently reopen a wrongly dismissed popup.
		SwingUtilities.invokeAndWait(() -> window.setSize(MainRibbonFrame.MINIMUM_SIZE.width, 700));
		robot.waitForIdle();
		painter = findShowingButtonByCommand("RibbonFormatPainter");
		assertTrue(SwingUtilities.getAncestorOfClass(JPopupMenu.class, painter) instanceof JPopupMenu menu
			&& menu.isShowing(), "exercise the collapsed Clipboard group");
		Rectangle painterBounds = com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds(painter);
		robot.mouseMove(painterBounds.x + painterBounds.width / 2, painterBounds.y + painterBounds.height / 2);
		int savedDelay = robot.getAutoDelay();
		try {
			robot.setAutoDelay(12);
			for (int i = 0; i < 2; i++) {
				robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
				robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			}
		} finally {
			robot.setAutoDelay(savedDelay);
		}
		robot.waitForIdle();
		GuiAcceptanceSupport.await(this::formatPainterActionSelected,
			"the physical double-click must arm continuous mode without reopening the group");
		dismissTaskRibbonOverflow(robot, painter, this::formatPainterActionSelected,
			"continuous Format Painter must remain armed after dismissing its overflow");
		SwingUtilities.invokeAndWait(() -> window.setSize(1120, 700));
		robot.waitForIdle();
		painter = findShowingButtonByCommand("RibbonFormatPainter");
		assertTrue(painter.isSelected(), "the current Format Painter control must remain armed in continuous mode");
		dismissTaskRibbonOverflow(robot, painter, this::formatPainterActionSelected,
			"continuous Format Painter must remain armed after dismissing its overflow");
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, secondTarget), 0);
		GuiAcceptanceSupport.await(() -> secondTarget.isFontBold() && secondTarget.getFontSize() == 15,
			"continuous Format Painter did not format its first target");
		GuiAcceptanceSupport.await(this::formatPainterActionSelected,
			"continuous Format Painter must remain armed after a target selection");
		painter = findShowingButtonByCommand("RibbonFormatPainter");
		assertTrue(painter.isSelected(), "the current Format Painter control must remain armed after a target selection");
		dismissTaskRibbonOverflow(robot, painter, this::formatPainterActionSelected,
			"continuous Format Painter must remain armed before selecting its source again");
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, source), nameColumn(sheet));
		press(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(sheet::isEditing, "F2 did not open the source cell editor");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "Escape did not cancel the active cell editor");
		GuiAcceptanceSupport.await(this::formatPainterActionSelected,
			"Escape cancelling a cell edit must leave continuous Format Painter armed");
		painter = findShowingButtonByCommand("RibbonFormatPainter");
		assertTrue(painter.isSelected(), "the current Format Painter control must remain armed after Escape cancels an edit");
		dismissTaskRibbonOverflow(robot, painter, this::formatPainterActionSelected,
			"continuous Format Painter must remain armed after dismissing its overflow");
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, thirdTarget), 0);
		GuiAcceptanceSupport.await(() -> thirdTarget.isFontBold() && thirdTarget.getFontSize() == 15,
			"continuous Format Painter did not format its next target");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !formatPainterActionSelected(), "Escape must stop continuous Format Painter mode");
		painter = findShowingButtonByCommand("RibbonFormatPainter");
		assertFalse(painter.isSelected(), "the current Format Painter control must show continuous mode stopped");
		dismissTaskRibbonOverflow(robot, painter, () -> !formatPainterActionSelected(),
			"continuous Format Painter must remain disarmed");
		clickUntilSelected(robot, window, sheet, rowForTask(sheet, untouched), 0);
		assertFalse(untouched.isFontBold() || untouched.isFontItalic() || untouched.isFontStrikethrough()
			|| untouched.getFontSize() != 0 || untouched.getFontFamily() != null || untouched.getFontColor() != null,
			"the target selected after Escape must remain unchanged");
		assertEquals(originalIds, List.of(source.getId(), firstTarget.getId(), secondTarget.getId(),
			thirdTarget.getId(), untouched.getId()), "format painting must not reorder or renumber tasks");
		assertArrayEquals(originalDates, new long[] { firstTarget.getStart(), firstTarget.getEnd(), secondTarget.getStart(),
			secondTarget.getEnd(), thirdTarget.getStart(), thirdTarget.getEnd(), untouched.getStart(), untouched.getEnd() },
			"continuous text formatting must leave all target schedules unchanged");
	}

	private boolean formatPainterActionSelected() {
		Action action = manager.getMenuManager().getActionFromId("RibbonFormatPainter");
		return action != null && Boolean.TRUE.equals(action.getValue(Action.SELECTED_KEY));
	}

	private static boolean hasTaskTextStyle(Task target, Task source) {
		return TaskFormatPainterService.capture(target).equals(TaskFormatPainterService.capture(source));
	}

	private static boolean isDefaultTaskTextStyle(Task task) {
		return TaskFormatPainterService.capture(task).equals(
			new TaskFormatPainterService.TaskTextFormat(null, 0, null, false, false, false));
	}

	private void dismissTaskRibbonOverflow(Robot robot, Component command, BooleanSupplier preservedState,
			String preservedStateMessage) throws Exception {
		dismissRibbonOverflow(robot, command,
			findShowingButtonByText(ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("TaskRibbonTask.title")),
			preservedState, preservedStateMessage);
	}

	private void dismissRibbonOverflow(Robot robot, Component command, AbstractButton selectedTab,
			BooleanSupplier preservedState, String preservedStateMessage) throws Exception {
		JPopupMenu[] overflow = new JPopupMenu[1];
		SwingUtilities.invokeAndWait(() -> {
			for (Component current = command; current != null; current = current.getParent()) {
				if (current instanceof JPopupMenu popup) {
					overflow[0] = popup;
					break;
				}
			}
		});
		if (overflow[0] == null || !overflow[0].isShowing()) {
			GuiAcceptanceSupport.await(preservedState::getAsBoolean, preservedStateMessage);
			return;
		}
		assertTrue(selectedTab.isSelected(), "The selected ribbon tab must already be active before dismissing its overflow");
		click(robot, selectedTab);
		GuiAcceptanceSupport.await(selectedTab::isSelected, "Ribbon tab lost selection while dismissing its overflow");
		if (overflow[0] != null) {
			GuiAcceptanceSupport.await(() -> !overflow[0].isShowing(),
				"Clicking the selected ribbon tab did not close its overflow popup");
		}
		GuiAcceptanceSupport.await(preservedState::getAsBoolean, preservedStateMessage);
	}

	private static boolean sheetHasOnlySelectedTask(SpreadSheet sheet, Task expected) {
		boolean[] selected = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				List<Node> nodes = sheet.getSelectedNodes();
				selected[0] = sheet.getSelectedRows().length == 1 && nodes.size() == 1
					&& nodes.getFirst().getImpl() == expected;
			});
		} catch (Exception failure) {
			throw new IllegalStateException("could not inspect single-source task selection", failure);
		}
		return selected[0];
	}

	private AbstractButton findShowingButtonByText(String text) throws Exception {
		return GuiAcceptanceSupport.findShowingButtonByText(window, text);
	}

	private static AbstractButton findShowingButtonByText(java.awt.Container container, String text) throws Exception {
		return GuiAcceptanceSupport.findShowingButtonByText(container, text);
	}

	/** Opens a ribbon popup and physically selects its requested command. */
	private void openRibbonPopupCommand(Robot robot, String root, String command) throws Exception {
		AbstractButton trigger = findVisibleOrOverflowButton(robot, root);
		JPopupMenu popup = (JPopupMenu) trigger.getClientProperty("MicroProject.ribbon.controlMenu");
		assertNotNull(popup, root + " must expose its command menu");
		click(robot, trigger);
		GuiAcceptanceSupport.await(popup::isShowing, root + " menu did not open");
		JMenuItem item = GuiPhysicalRouteAdapter.visiblePopupItem(popup, command);
		assertNotNull(item, root + " menu is missing " + command);
		java.util.concurrent.atomic.AtomicBoolean invoked = new java.util.concurrent.atomic.AtomicBoolean();
		java.awt.event.ActionListener probe = event -> invoked.set(true);
		SwingUtilities.invokeAndWait(() -> item.addActionListener(probe));
		try {
			click(robot, item);
			GuiAcceptanceSupport.await(invoked::get, root + " popup item did not receive its physical click: " + command);
		} finally {
			SwingUtilities.invokeAndWait(() -> item.removeActionListener(probe));
		}
	}

	private void openBaselineDialog(Robot robot, String command) throws Exception {
		openRibbonPopupCommand(robot, "RibbonSaveBaseline", command);
	}

	/** Opens the View > Sort gallery and picks its Sort By item, which opens the generic Sort dialog. */
	private void openSortBy(Robot robot) throws Exception {
		chooseSortGalleryItem(robot, "RibbonSortBy");
	}

	private void chooseSortGalleryItem(Robot robot, String command) throws Exception {
		click(robot, findShowingButtonByCommand("RibbonChooseSort"));
		GuiAcceptanceSupport.await(() -> showingButtonInAnyWindow(command) != null,
			"the Sort gallery did not expose " + command);
		click(robot, showingButtonInAnyWindow(command));
	}

	private static AbstractButton showingButtonInAnyWindow(String command) {
		for (java.awt.Window candidate : java.awt.Window.getWindows())
			for (java.awt.Component component : UiComponentWalker.flatten(candidate))
				if (component instanceof AbstractButton button && button.isShowing()
					&& command.equals(button.getActionCommand())) return button;
		return null;
	}

	private AbstractButton findShowingButtonByCommand(String command) throws Exception {
		return RibbonGuiSupport.findVisibleOrExpand(new com.microproject.ui.testsupport.GuiRobot(), window, command);
	}

	private AbstractButton findVisibleOrOverflowButton(Robot robot, String command) throws Exception {
		return RibbonGuiSupport.findVisibleOrExpand(robot, window, command);
	}

	private static int rowForTask(SpreadSheet sheet, NormalTask task) {
		CommonSpreadSheetModel model = (CommonSpreadSheetModel) sheet.getModel();
		for (int row = 0; row < sheet.getRowCount(); row++) {
			if (model.getNode(row) != null && model.getNode(row).getNode().getImpl() == task)
				return row;
		}
		throw new AssertionError("Task is absent from the visible spreadsheet");
	}

	private static java.awt.Component renderedTaskNameCell(SpreadSheet sheet, Task task) throws Exception {
		java.awt.Component[] rendered = new java.awt.Component[1];
		SwingUtilities.invokeAndWait(() -> {
			int row = rowForTask(sheet, (NormalTask)task);
			int viewRow = sheet.convertRowIndexToView(row);
			int viewColumn = nameColumn(sheet);
			if (viewColumn < 0)
				throw new AssertionError("Task-name field is not visible in the spreadsheet");
			javax.swing.table.TableCellRenderer renderer = sheet.getCellRenderer(viewRow, viewColumn);
			rendered[0] = renderer.getTableCellRendererComponent(sheet, sheet.getValueAt(viewRow, viewColumn),
				false, false, viewRow, viewColumn);
		});
		return rendered[0];
	}

	private static List<String> taskOrder(Project project) {
		List<String> names = new ArrayList<>();
		java.util.Iterator<Task> iterator = project.getTaskOutlineIterator();
		while (iterator.hasNext())
			names.add(iterator.next().getName());
		return names;
	}

	private static List<Long> taskIds(Project project) {
		List<Long> ids = new ArrayList<>();
		java.util.Iterator<Task> iterator = project.getTaskOutlineIterator();
		while (iterator.hasNext())
			ids.add(iterator.next().getId());
		return ids;
	}

	private static List<String> visibleTaskOrder(SpreadSheet sheet) {
		List<String> names = new ArrayList<>();
		CommonSpreadSheetModel model = (CommonSpreadSheetModel) sheet.getModel();
		for (int row = 0; row < sheet.getRowCount(); row++) {
			if (model.getNode(row) != null && model.getNode(row).getNode() != null
					&& model.getNode(row).getNode().getImpl() instanceof Task task)
				names.add(task.getName());
		}
		return names;
	}

	private static int rowForTask(Project project, NormalTask task) {
		int row = 0;
		java.util.Iterator<Task> iterator = project.getTaskOutlineIterator();
		while (iterator.hasNext()) {
			if (iterator.next() == task)
				return row;
			row++;
		}
		throw new AssertionError("Task is absent from the project outline: " + task.getName());
	}

	private static void assertOutlineProjection(SpreadSheet sheet, Gantt gantt, NormalTask predecessor,
			NormalTask task, int predecessorDepth, int taskDepth, String phase) {
		assertTrue(outlineProjectionMatches(sheet, gantt, predecessor, task, predecessorDepth, taskDepth),
			phase + " did not preserve expected outline depth, order, and spreadsheet/Gantt row alignment"
				+ " actualDepths=" + predecessor.getOutlineLevel() + "/" + task.getOutlineLevel()
				+ " parents=" + (task.getWbsParentTask() == null ? "null" : task.getWbsParentTask().getName())
				+ " rows=" + rowForTask(sheet, predecessor) + "/" + rowForTask(sheet, task)
				+ " ganttRow=" + gantt.getCache().getVisibleNodes().getProjectionIndex().rowForNode(
					(GraphicNode) sheet.getCache().getGraphicNode(((CommonSpreadSheetModel) sheet.getModel())
						.getNode(rowForTask(sheet, task)).getNode())));
	}

	private static boolean outlineProjectionMatches(SpreadSheet sheet, Gantt gantt, NormalTask predecessor,
			NormalTask task, int predecessorDepth, int taskDepth) {
		if (predecessor.getOutlineLevel() != predecessorDepth || task.getOutlineLevel() != taskDepth)
			return false;
		if (taskDepth == predecessorDepth + 1 ? task.getWbsParentTask() != predecessor : task.getWbsParentTask() != null)
			return false;
		int predecessorRow = rowForTask(sheet, predecessor);
		int taskRow = rowForTask(sheet, task);
		if (taskRow != predecessorRow + 1)
			return false;
		CommonSpreadSheetModel sheetModel = (CommonSpreadSheetModel) sheet.getModel();
		GraphicNode graphicNode = (GraphicNode) sheet.getCache().getGraphicNode(sheetModel.getNode(taskRow).getNode());
		int ganttRow = gantt.getCache().getVisibleNodes().getProjectionIndex().rowForNode(graphicNode);
		if (ganttRow != taskRow)
			return false;
		java.awt.Point[] centers = new java.awt.Point[2];
		try {
			SwingUtilities.invokeAndWait(() -> {
				int viewRow = sheet.convertRowIndexToView(taskRow);
				java.awt.Rectangle cell = sheet.getCellRect(viewRow, nameColumn(sheet), true);
				java.awt.Point sheetOrigin = sheet.getLocationOnScreen();
				java.awt.Point ganttOrigin = gantt.getLocationOnScreen();
				centers[0] = new java.awt.Point(0, sheetOrigin.y + cell.y + cell.height / 2);
				centers[1] = new java.awt.Point(0, ganttOrigin.y + ganttRow * gantt.getRowHeight() + gantt.getRowHeight() / 2);
			});
		} catch (Exception failure) {
			throw new AssertionError("Could not compare rendered task row centers", failure);
		}
		return Math.abs(centers[0].y - centers[1].y) <= 1;
	}

	private static JComboBox<?> findShowingTransformCombo(String transformId) throws Exception {
		JComboBox<?>[] result = new JComboBox<?>[1];
		SwingUtilities.invokeAndWait(() -> {
			for (Window candidate : Window.getWindows()) {
				if (!candidate.isShowing()) continue;
				for (Component component : UiComponentWalker.flatten(candidate)) {
					if (!(component instanceof JComboBox<?> combo) || !combo.isShowing()) continue;
					for (int index = 0; index < combo.getItemCount(); index++) {
						Object item = combo.getItemAt(index);
						if (item instanceof CommonTransformFactory factory && transformId.equals(factory.getId())) {
							result[0] = combo;
							return;
						}
					}
				}
			}
		});
		assertNotNull(result[0], "Visible generic Sort dialog combo missing transform " + transformId);
		return result[0];
	}

	private static JComboBox<?> findTaskSortDirection(Dialog dialog) {
		return UiComponentWalker.flatten(dialog).stream()
			.filter(JComboBox.class::isInstance).map(JComboBox.class::cast)
			.filter(combo -> "microproject.taskSort.direction".equals(combo.getName()))
			.findFirst().orElseThrow(() -> new AssertionError("Task sort direction chooser missing"));
	}

	private static Dialog visibleMoveConfirmation() {
		for (Window candidate : Window.getWindows()) {
			if (candidate instanceof Dialog dialog && dialog.isShowing()
					&& (findVisibleButton(dialog, "OK") != null || findVisibleButton(dialog, "はい") != null
							|| findVisibleButton(dialog, "確認") != null))
				return dialog;
		}
		return null;
	}

	private static boolean isTaskVisible(SpreadSheet sheet, NormalTask task) {
		CommonSpreadSheetModel model = (CommonSpreadSheetModel) sheet.getModel();
		for (int row = 0; row < sheet.getRowCount(); row++) {
			if (model.getNode(row) != null && model.getNode(row).getNode() != null
					&& model.getNode(row).getNode().getImpl() == task)
				return true;
		}
		return false;
	}

	private static boolean projectHierarchyContainsTask(Project project, Task task) {
		AtomicBoolean found = new AtomicBoolean();
		project.getTaskModel().getHierarchy().visitAll(value -> {
			if (value instanceof Node node && node.getImpl() == task)
				found.set(true);
		});
		return found.get();
	}

	private static boolean containsTaskIdentity(Project project, Task task) {
		return project.getTaskList().stream().anyMatch(candidate -> candidate == task);
	}

	private static boolean sameTaskIdentities(List<Task> expected, List<Task> actual) {
		if (expected.size() != actual.size()) return false;
		for (int index = 0; index < expected.size(); index++) {
			if (expected.get(index) != actual.get(index)) return false;
		}
		return true;
	}

	private static String taskCollapseState(SpreadSheet sheet, NormalTask task) {
		var cache = sheet.getCache();
		var node = cache.getModel().search(task);
		GraphicNode graphicNode = node == null ? null : (GraphicNode) cache.getGraphicNode(node);
		return graphicNode == null ? "missing" : "identity=" + System.identityHashCode(graphicNode)
			+ ",collapsed=" + graphicNode.isCollapsed() + ",composite=" + graphicNode.isComposite()
			+ ",collapseLevel=" + com.microproject.view.configuration.GraphicConfiguration.getInstance().getCollapseLevel();
	}

	private static boolean isTaskCollapsed(SpreadSheet sheet, NormalTask task) {
		var cache = sheet.getCache();
		var node = cache.getModel().search(task);
		GraphicNode graphicNode = node == null ? null : (GraphicNode) cache.getGraphicNode(node);
		return graphicNode != null && graphicNode.isCollapsed();
	}

	/** Wait for and independently identify the physically visible localized warning. */
	private Dialog awaitTaskLockWarning(Task target, String lockOwner) throws Exception {
		String expected = switch (Locale.getDefault().getLanguage()) {
			case "ja" -> "タスク「" + target.getName() + "」は" + lockOwner + "がロックしているため、変更できませんでした。";
			case "en" -> "Task “" + target.getName() + "” was not changed because it is locked by " + lockOwner + ".";
			default -> com.microproject.i18n.Messages.format("Collaboration.TaskNotChangedLocked", target.getName(), lockOwner);
		};
		return awaitVisibleCollaborationWarning(expected);
	}

	private Dialog awaitVisibleCollaborationWarning(String expected) throws Exception {
		Dialog[] result = new Dialog[1];
		GuiAcceptanceSupport.await(() -> {
			try {
				SwingUtilities.invokeAndWait(() -> {
					for (Window candidate : Window.getWindows()) {
						if (!(candidate instanceof javax.swing.JDialog dialog) || !dialog.isShowing()
								|| dialog.getOwner() != window || !dialog.isModal()
								|| KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow() != dialog)
							continue;
						for (Component component : UiComponentWalker.flatten(dialog)) {
							if (!(component instanceof JOptionPane pane) || !pane.isShowing()
									|| pane.getMessageType() != JOptionPane.WARNING_MESSAGE
									|| !expected.equals(pane.getMessage())) continue;
							String visibleText = UiComponentWalker.flatten(pane).stream()
								.filter(JLabel.class::isInstance).map(JLabel.class::cast)
								.filter(label -> label.isShowing() && !label.getVisibleRect().isEmpty()
									&& label.getText() != null)
								.map(JLabel::getText).reduce("", (a, b) -> a + " " + b)
								.replaceAll("(?i)<br\\s*/?>", " ").replaceAll("<[^>]+>", " ")
								.replaceAll("\\s+", " ").trim();
							AbstractButton ok = dialog.getRootPane().getDefaultButton();
							if (visibleText.contains(expected) && ok != null && ok.isShowing() && ok.isEnabled()) {
								result[0] = dialog;
								System.out.println("TASK_LOCK_WARNING_VISIBLE: " + visibleText);
								return;
							}
						}
					}
				});
			} catch (Exception failure) {
				throw new AssertionError("Could not inspect the actual collaboration warning on the EDT", failure);
			}
			return result[0] != null;
		}, "collaboration rejection did not show the expected localized warning and real OK button: " + expected);
		return result[0];
	}

	private static Dialog findDialogContainingText(String expected) {
		for (Window candidate : Window.getWindows()) {
			if (candidate instanceof Dialog dialog && dialog.isShowing()
					&& componentText(dialog).contains(expected))
				return dialog;
		}
		return null;
	}

	private static String componentText(java.awt.Container container) {
		StringBuilder text = new StringBuilder();
		for (Component component : container.getComponents()) {
			if (component instanceof JLabel label) text.append(label.getText());
			if (component instanceof JTextComponent textComponent) text.append(textComponent.getText());
			if (component instanceof JOptionPane optionPane) appendMessageText(optionPane.getMessage(), text);
			if (component instanceof java.awt.Container child) text.append(componentText(child));
		}
		return text.toString().replaceAll("(?i)<br\\s*/?>", " ")
				.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ");
	}

	private static boolean hasDatasetSeries(XYPlot plot, String seriesName) {
		return datasetSeries(plot).contains(seriesName);
	}

	private static List<String> datasetSeries(XYPlot plot) {
		List<String> series = new ArrayList<>();
		for (int datasetIndex = 0; datasetIndex < plot.getDatasetCount(); datasetIndex++) {
			if (plot.getDataset(datasetIndex) == null) continue;
			for (int seriesIndex = 0; seriesIndex < plot.getDataset(datasetIndex).getSeriesCount(); seriesIndex++)
				series.add(String.valueOf(plot.getDataset(datasetIndex).getSeriesKey(seriesIndex)));
		}
		return series;
	}

	private static boolean isActiveDialogOwnedBy(Window expectedOwner, String expectedTitle) {
		boolean[] result = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
				result[0] = active instanceof Dialog dialog && dialog.getOwner() == expectedOwner
					&& expectedTitle.equals(dialog.getTitle());
			});
		} catch (Exception exception) {
			throw new AssertionError("Could not inspect the active confirmation on the EDT", exception);
		}
		return result[0];
	}

	private static Dialog activeDialogOwnedBy(Window expectedOwner) throws Exception {
		Dialog[] result = new Dialog[1];
		SwingUtilities.invokeAndWait(() -> {
			Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
			if (active instanceof Dialog dialog && dialog.getOwner() == expectedOwner) result[0] = dialog;
		});
		if (result[0] == null) throw new AssertionError("No active confirmation is owned by the baseline chooser");
		return result[0];
	}

	private static boolean isShowingOnEdt(Window window) {
		boolean[] result = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> result[0] = window.isShowing());
		} catch (Exception exception) {
			throw new AssertionError("Could not inspect the dialog on the EDT", exception);
		}
		return result[0];
	}

	private static void appendMessageText(Object message, StringBuilder text) {
		if (message instanceof Object[] messages) {
			for (Object item : messages) appendMessageText(item, text);
		} else if (message instanceof Component component) {
			if (component instanceof JLabel label) text.append(label.getText());
			if (component instanceof JTextComponent textComponent) text.append(textComponent.getText());
			if (component instanceof java.awt.Container container) text.append(componentText(container));
		} else if (message != null) {
			text.append(message);
		}
	}

	private static boolean isTaskVisibleInGantt(Gantt gantt, NormalTask task) {
		var cache = gantt.getModel().getCache();
		for (int row = 0; row < cache.getSize(); row++) {
			Object element = cache.getElementAt(row);
			if (element instanceof GraphicNode graphicNode && graphicNode.getNode() != null
					&& graphicNode.getNode().getImpl() == task)
				return true;
		}
		return false;
	}

	private static int nameColumn(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int modelColumn = 0; modelColumn < model.getColumnCount(); modelColumn++) {
			Field field = model.getFieldInColumn(modelColumn);
			if (field != null && field.isNameField())
				return sheet.convertColumnIndexToView(modelColumn);
		}
		throw new AssertionError("Task-name column is absent from the visible spreadsheet");
	}

	private static int rowForResource(SpreadSheet sheet, Resource resource) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int row = 0; row < model.getRowCount(); row++) {
			Node node = model.getNodeForDisplayRow(row);
			if (node != null && node.getImpl() == resource) return row;
		}
		return -1;
	}

	private static Rectangle cellOnScreen(SpreadSheet sheet, int row, int column) throws Exception {
		Rectangle[] result = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			Rectangle cell = sheet.getCellRect(row, column, true);
			Point location = sheet.getLocationOnScreen();
			result[0] = new Rectangle(location.x + cell.x, location.y + cell.y, cell.width, cell.height);
		});
		return result[0];
	}

	private static void assertRibbonOutcome(GraphicManager manager, RibbonCommandResult previousOutcome,
			RibbonCommandResult.Status expectedStatus,
			Long... expectedTaskIds) throws Exception {
		List<Long> expectedIds = List.of(expectedTaskIds);
		assertRibbonOutcome(manager, previousOutcome, expectedStatus, expectedIds, expectedIds);
	}

	private static void assertRibbonOutcome(GraphicManager manager, RibbonCommandResult previousOutcome,
			RibbonCommandResult.Status expectedStatus, List<Long> expectedSelectedTaskIds,
			List<Long> expectedAffectedTaskIds) throws Exception {
		GuiAcceptanceSupport.await(() -> manager.getLastRibbonCommandResult() != null
				&& manager.getLastRibbonCommandResult() != previousOutcome,
			"GraphicManager did not record a new command outcome");
		RibbonCommandResult result = manager.getLastRibbonCommandResult();
		assertEquals(expectedStatus, result.status(), "ribbon command status: " + result);
		assertEquals(expectedSelectedTaskIds, result.selectedTaskIds(), "ribbon command selected task IDs");
		assertEquals(expectedAffectedTaskIds, result.affectedTaskIds(), "ribbon command affected task IDs");
		assertEquals(manager.getCurrentFrame().getTopViewId(), result.activeViewId(),
			"ribbon command outcome must identify the independently observed active view");
	}

	private void beginCommandDiagnosticCapture() {
		previousUiDebug = System.getProperty("microproject.ui.debug");
		System.setProperty("microproject.ui.debug", "true");
		diagnosticMessages.clear();
		diagnosticsLogger = Logger.getLogger(UiButtonDiagnostics.class.getName());
		previousDiagnosticsLevel = diagnosticsLogger.getLevel();
		diagnosticsLogger.setLevel(Level.FINE);
		diagnosticsHandler = new Handler() {
			@Override public void publish(LogRecord record) {
				if (record != null && record.getMessage() != null)
					diagnosticMessages.add(record.getMessage());
			}
			@Override public void flush() { }
			@Override public void close() { }
		};
		diagnosticsLogger.addHandler(diagnosticsHandler);
		graphicManagerDiagnosticsLogger = Logger.getLogger(GraphicManager.class.getName());
		previousGraphicManagerDiagnosticsLevel = graphicManagerDiagnosticsLogger.getLevel();
		graphicManagerDiagnosticsLogger.setLevel(Level.FINE);
		graphicManagerDiagnosticsHandler = new Handler() {
			@Override public void publish(LogRecord record) {
				if (record != null && record.getMessage() != null)
					diagnosticMessages.add(record.getMessage());
			}
			@Override public void flush() { }
			@Override public void close() { }
		};
		graphicManagerDiagnosticsLogger.addHandler(graphicManagerDiagnosticsHandler);
	}

	private void assertCommandDiagnostics(String uiCommandId, String semanticCommandId, List<Long> physicalTaskIds,
			List<Long> expectedSelectedTaskIds, List<Long> expectedAffectedTaskIds) throws Exception {
		List<String> physicalIdentities = physicalTaskIds.stream()
			.map(id -> "NormalTask#" + id).sorted().toList();
		String physicalSelection = "selection=" + physicalIdentities;
		String semanticResult = "UI_COMMAND_RESULT id=" + semanticCommandId + " ";
		String independentlyObservedView = manager.getCurrentFrame().getTopViewId();
		GuiAcceptanceSupport.await(() -> diagnosticMessages.stream().anyMatch(message ->
			message.startsWith("UI_COMMAND id=" + uiCommandId + " ")
				&& message.contains(physicalSelection)),
			"physical UI diagnostic for " + uiCommandId + " must identify exactly " + physicalIdentities);
		GuiAcceptanceSupport.await(() -> diagnosticMessages.stream().anyMatch(message ->
			message.startsWith(semanticResult)
				&& message.contains("selectedTaskIds=" + expectedSelectedTaskIds)
				&& message.contains("affectedTaskIds=" + expectedAffectedTaskIds)
				&& message.endsWith("activeView=" + independentlyObservedView)),
			"semantic diagnostic for " + semanticCommandId
				+ " must match selected/affected IDs and independently observed active view");
	}

	private void assertSemanticCommandResult(String commandId, List<Long> expectedSelectedTaskIds,
			List<Long> expectedAffectedTaskIds) throws Exception {
		String semanticResult = "UI_COMMAND_RESULT id=" + commandId + " ";
		String independentlyObservedView = manager.getCurrentFrame().getTopViewId();
		GuiAcceptanceSupport.await(() -> diagnosticMessages.stream().anyMatch(message ->
			message.startsWith(semanticResult)
				&& message.contains("selectedTaskIds=" + expectedSelectedTaskIds)
				&& message.contains("affectedTaskIds=" + expectedAffectedTaskIds)
				&& message.endsWith("activeView=" + independentlyObservedView)),
			"semantic diagnostic for " + commandId
				+ " must match the post-edit selection, affected IDs, and independently observed view");
	}

	private static Rectangle boundsOnScreen(java.awt.Component component) throws Exception {
		return WindowAcceptanceAssertions.boundsOnScreen(component);
	}

	private static void assertWindowFitsUsableScreen(MainRibbonFrame frame, String description) {
		GraphicsConfiguration configuration = frame.getGraphicsConfiguration();
		Rectangle usable = new Rectangle(configuration.getBounds());
		Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
		usable.x += insets.left;
		usable.y += insets.top;
		usable.width -= insets.left + insets.right;
		usable.height -= insets.top + insets.bottom;
		assertTrue(usable.contains(frame.getBounds()), description + " must remain fully visible in the monitor work area; frame="
			+ frame.getBounds() + ", usable=" + usable + ", scale=" + configuration.getDefaultTransform());
	}

	private static void clickAndAwaitSelected(Robot robot, AbstractButton button, String failureMessage) throws Exception {
		if (buttonSelectedOnEdt(button))
			return;
		click(robot, button);
		try {
			GuiAcceptanceSupport.await(() -> buttonSelectedOnEdt(button), failureMessage);
		} catch (AssertionError failure) {
			throw new AssertionError(failure.getMessage() + "; afterClick={"
				+ componentInputDiagnostics(button) + "}; windows={" + visibleWindowInputDiagnostics() + "}", failure);
		}
	}

	private static boolean buttonSelectedOnEdt(AbstractButton button) {
		boolean[] selected = new boolean[1];
		try { SwingUtilities.invokeAndWait(() -> selected[0] = button.isSelected()); }
		catch (Exception exception) { throw new AssertionError("could not inspect ribbon tab on EDT", exception); }
		return selected[0];
	}

	private record RowHeaderTarget(Point screenPoint, Rectangle cell, Rectangle visible) {}

	private static RowHeaderTarget rowHeaderTargetOnScreen(JTable rowHeader, int row, boolean beforeHalf)
			throws Exception {
		RowHeaderTarget[] target = new RowHeaderTarget[1];
		SwingUtilities.invokeAndWait(() -> {
			Rectangle cell = rowHeader.getCellRect(row, 0, true);
			Rectangle visible = cell.intersection(rowHeader.getVisibleRect());
			assertFalse(visible.isEmpty(), "task row cell must intersect the visible row header; cell="
				+ cell + ", visibleRect=" + rowHeader.getVisibleRect() + ", row=" + row);
			int x = visible.x + visible.width / 2;
			int y = beforeHalf
				? visible.y + Math.max(1, visible.height / 4)
				: visible.y + visible.height / 2;
			if (beforeHalf)
				assertTrue(y < cell.y + cell.height / 2, "target must remain in the before half of the task row");
			Point location = rowHeader.getLocationOnScreen();
			target[0] = new RowHeaderTarget(new Point(location.x + x, location.y + y), cell, visible);
		});
		return target[0];
	}

	private static Point moveToRowHeaderTarget(Robot robot, JTable rowHeader, int row, boolean beforeHalf,
			String failureMessage) throws Exception {
		RowHeaderTarget[] target = new RowHeaderTarget[1];
		try {
			com.microproject.ui.testsupport.TestAwait.awaitTrue(() -> {
				try {
					target[0] = rowHeaderTargetOnScreen(rowHeader, row, beforeHalf);
					robot.mouseMove(target[0].screenPoint().x, target[0].screenPoint().y);
					robot.waitForIdle();
					return rowHeaderHoverRow(rowHeader) == row;
				} catch (Exception targetFailed) {
					throw new AssertionError(targetFailed);
				}
			}, java.time.Duration.ofSeconds(8), "the pointer to hover the row header target");
			return target[0].screenPoint();
		} catch (AssertionError timedOut) {
			// fall through to the diagnostic failure below
		}
		throw new AssertionError(failureMessage + "; target=" + target[0] + "; "
			+ componentInputDiagnostics(rowHeader) + "; windows={" + visibleWindowInputDiagnostics() + "}");
	}

	private static Point componentMousePosition(Component component) {
		Point[] local = new Point[1];
		try { SwingUtilities.invokeAndWait(() -> local[0] = component.getMousePosition()); }
		catch (Exception exception) { throw new AssertionError("could not inspect component pointer position on EDT", exception); }
		return local[0];
	}

	private static int rowHeaderHoverRow(JTable rowHeader) {
		int[] row = { -1 };
		try {
			SwingUtilities.invokeAndWait(() -> {
				Point point = rowHeader.getMousePosition();
				if (point != null) row[0] = rowHeader.rowAtPoint(point);
			});
		} catch (Exception exception) {
			throw new AssertionError("could not inspect row header hover on EDT", exception);
		}
		return row[0];
	}

	private static String visibleWindowInputDiagnostics() {
		String[] value = new String[1];
		try {
			SwingUtilities.invokeAndWait(() -> value[0] = java.util.Arrays.stream(Window.getWindows())
				.filter(Window::isShowing)
				.map(candidate -> candidate.getClass().getSimpleName() + "[active=" + candidate.isActive()
					+ ",focused=" + candidate.isFocused() + ",modal=" + (candidate instanceof Dialog dialog
						&& dialog.isModal()) + ",bounds=" + candidate.getBounds() + "]")
				.collect(Collectors.joining("; ")));
		} catch (Exception exception) {
			return "windowSnapshotError=" + exception;
		}
		return value[0];
	}

	private String rowDragFailureDiagnostics(SpreadSheet sheet, JTable rowHeader, NormalTask first, NormalTask second,
		int sourceRow, int targetRow, int[] observedDrag, RowHeaderTarget target) {
		Point localMouse = componentMousePosition(rowHeader);
		java.awt.dnd.DropTarget dropTarget = rowHeader.getDropTarget();
		List<String> selectedTasks = manager.getCurrentFrame().getSelectedImpls(false).stream()
			.filter(Task.class::isInstance).map(Task.class::cast)
			.map(task -> task.getUniqueId() + ":" + task.getName()).sorted().toList();
		RibbonCommandResult outcome = manager.getLastRibbonCommandResult();
		return "dragSnapshot={releaseAttempted=false, activeView=" + manager.getCurrentFrame().getTopViewId()
			+ ", spreadsheetSelection=" + spreadSheetSelectionDiagnostics(sheet)
			+ ", selectedTaskIds=" + selectedTasks + ", sheetSelectedRows=" + java.util.Arrays.toString(sheet.getSelectedRows())
			+ ", headerSelectedRows=" + java.util.Arrays.toString(rowHeader.getSelectedRows())
			+ ", sourceTask=" + second.getUniqueId() + ":" + second.getName() + "@row" + sourceRow
			+ ", targetTask=" + first.getUniqueId() + ":" + first.getName() + "@row" + targetRow
			+ ", localPointer=" + localMouse + ", hoverRow=" + (localMouse == null ? -1 : rowHeader.rowAtPoint(localMouse))
			+ ", sourceCell=" + rowHeader.getCellRect(sourceRow, 0, true) + ", targetCell=" + rowHeader.getCellRect(targetRow, 0, true)
			+ ", dragEnabled=" + rowHeader.getDragEnabled() + ", dropMode=" + rowHeader.getDropMode()
			+ ", transferHandler=" + (rowHeader.getTransferHandler() == null ? "null" : rowHeader.getTransferHandler().getClass().getName())
			+ ", dropTarget=" + (dropTarget == null ? "null" : dropTarget.getClass().getName()
				+ "[active=" + dropTarget.isActive() + ", actions=" + dropTarget.getDefaultActions() + "]")
			+ ", dragEvents=" + observedDrag[0] + ", lastDragRow=" + observedDrag[1] + ", cursor=" + observedDrag[2]
			+ ", commandOutcome=" + outcome + ", commandDiagnostics=" + List.copyOf(diagnosticMessages)
			+ ", component=" + componentInputDiagnostics(rowHeader) + ", windows={" + visibleWindowInputDiagnostics() + "}}";
	}

	private String linkLockFailureDiagnostics(AbstractButton link, JPopupMenu overflow, NormalTask predecessor,
		NormalTask successor, Gantt gantt, DataFactoryUndoController undo, RibbonCommandResult previousOutcome,
		CollaborationSession editor, CollaborationSession peer) {
		List<String> selectedTasks = manager.getCurrentFrame().getSelectedImpls(false).stream()
			.filter(Task.class::isInstance).map(Task.class::cast)
			.map(task -> task.getUniqueId() + ":" + task.getName()).sorted().toList();
		RibbonCommandResult currentOutcome = manager.getLastRibbonCommandResult();
		return "linkLockSnapshot={activeView=" + manager.getCurrentFrame().getTopViewId()
			+ ", spreadsheetSelection=" + spreadSheetSelectionDiagnostics(manager.getCurrentFrame().getActiveSpreadSheet())
			+ ", selectedTaskIds=" + selectedTasks
			+ ", popupShowing=" + (overflow != null && overflow.isShowing())
			+ ", popupInvoker=" + (overflow == null ? "null" : overflow.getInvoker())
			+ ", linkEnabled=" + link.isEnabled() + ", alertAllowed=" + Alert.allowPopups()
			+ ", editorLeases=" + editor.getLocalLocks() + ", peerLeases=" + peer.getLocalLocks()
			+ ", previousOutcome=" + previousOutcome + ", currentOutcome=" + currentOutcome
			+ ", outcomeUnchanged=" + (previousOutcome == currentOutcome)
			+ ", predecessorTask=" + predecessor.getUniqueId() + ":" + predecessor.getName()
			+ ", successorTask=" + successor.getUniqueId() + ":" + successor.getName()
			+ ", successorPredecessorCount=" + successor.getPredecessorList().size()
			+ ", ganttEdgeCount=" + gantt.getModel().getCache().getEdgesSize()
			+ ", undoCanUndo=" + undo.canUndo()
			+ ", visibleDialogs=" + visibleDialogTextDiagnostics()
			+ ", commandDiagnostics=" + List.copyOf(diagnosticMessages)
			+ ", component=" + componentInputDiagnostics(link)
			+ ", windows={" + visibleWindowInputDiagnostics() + "}}";
	}

	private static String spreadSheetSelectionDiagnostics(SpreadSheet sheet) {
		if (sheet == null)
			return "sheet=null";
		String[] result = new String[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				if (!(sheet.getModel() instanceof SpreadSheetModel model) || model.getCache() == null) {
					result[0] = "model=" + sheet.getModel().getClass().getName() + ",cache=null";
					return;
				}
				var projection = model.getCache().getVisibleNodes().getProjectionIndex();
				List<String> selectedRows = java.util.Arrays.stream(sheet.getSelectedRows()).mapToObj(viewRow -> {
					int modelRow = sheet.convertRowIndexToModel(viewRow);
					return viewRow + "->" + modelRow + ":" + (modelRow >= 0 && modelRow < projection.size()
						? projection.keyAt(modelRow) : "out-of-range");
				}).toList();
				List<String> selectedImpls = sheet.getSelectedNodes().stream()
					.map(node -> node == null ? "null" : node.getClass().getSimpleName() + "/"
						+ (node.getImpl() == null ? "null" : node.getImpl().getClass().getSimpleName()))
					.toList();
				result[0] = "model=" + model.getClass().getSimpleName() + ",rowMultiple=" + model.getRowMultiple()
					+ ",rows=" + sheet.getRowCount() + ",columns=" + sheet.getColumnCount()
					+ ",selectedRows=" + selectedRows + ",selectedColumns="
					+ java.util.Arrays.toString(sheet.getSelectedColumns()) + ",selectedNodes=" + selectedImpls
					+ ",hierarchySnapshot=" + sheet.captureHierarchySelection()
					+ ",dependencySnapshot=" + sheet.captureTaskDependencySelection()
					+ ",projectionRevision=" + projection.topologyRevision();
			});
		} catch (Exception exception) {
			return "selectionDiagnosticError=" + exception;
		}
		return result[0];
	}

	private static String visibleDialogTextDiagnostics() {
		String[] result = new String[1];
		try {
			SwingUtilities.invokeAndWait(() -> result[0] = java.util.Arrays.stream(Window.getWindows())
				.filter(Dialog.class::isInstance).map(Dialog.class::cast).filter(Dialog::isShowing)
				.map(dialog -> dialog.getClass().getSimpleName() + "[title=" + dialog.getTitle()
					+ ",modal=" + dialog.isModal() + ",text=" + UiComponentWalker.flatten(dialog).stream()
						.filter(component -> component instanceof JLabel || component instanceof AbstractButton)
						.map(component -> component instanceof JLabel label ? label.getText()
							: ((AbstractButton) component).getText())
						.filter(java.util.Objects::nonNull).collect(Collectors.joining("|")) + "]")
				.collect(Collectors.joining("; ")));
		} catch (Exception exception) {
			return "dialogSnapshotError=" + exception;
		}
		return result[0];
	}

	private static boolean hasShowingCommand(String command) {
		boolean[] found = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				for (Window candidate : Window.getWindows()) {
					if (!(candidate instanceof MainRibbonFrame frame) || !frame.isShowing()) continue;
					found[0] = UiComponentWalker.flatten(frame).stream().filter(AbstractButton.class::isInstance)
						.map(RibbonGuiButton::adapt).anyMatch(button -> button.isShowing()
							&& command.equals(button.getActionCommand()));
					if (found[0]) break;
				}
			});
		} catch (Exception exception) {
			throw new AssertionError("could not inspect visible ribbon commands", exception);
		}
		return found[0];
	}

	private static String componentInputDiagnostics(Component component) {
		Point[] local = new Point[1];
		Point[] screen = new Point[1];
		java.awt.Dimension[] size = new java.awt.Dimension[1];
		java.awt.Rectangle[] visible = new java.awt.Rectangle[1];
		GraphicsConfiguration[] configuration = new GraphicsConfiguration[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				local[0] = component.getMousePosition();
				try { screen[0] = component.getLocationOnScreen(); } catch (java.awt.IllegalComponentStateException ignored) { }
				size[0] = component.getSize();
				visible[0] = component instanceof JComponent swing ? swing.getVisibleRect() : null;
				configuration[0] = component.getGraphicsConfiguration();
			});
		} catch (Exception exception) {
			return "componentSnapshotError=" + exception;
		}
		return "component=" + component.getClass().getSimpleName() + ", showing=" + component.isShowing()
			+ ", enabled=" + component.isEnabled() + ", size=" + size[0] + ", visibleRect=" + visible[0]
			+ ", localMouse=" + local[0] + ", locationOnScreen=" + screen[0]
			+ ", pointer=" + java.awt.MouseInfo.getPointerInfo().getLocation()
			+ ", toolkitDpi=" + Toolkit.getDefaultToolkit().getScreenResolution()
			+ ", uiScale=" + System.getProperty("sun.java2d.uiScale", "default")
			+ ", graphicsTransform=" + (configuration[0] == null ? null : configuration[0].getDefaultTransform());
	}

	private static void click(Robot robot, Component component) throws Exception {
		WindowAcceptanceAssertions.clickComponent(robot, component);
	}

	private static void clickDisabled(Robot robot, Component component) throws Exception {
		WindowAcceptanceAssertions.clickDisabledComponent(robot, component);
	}

	private static void click(Robot robot, Rectangle bounds) {
		robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		robot.delay(150);
	}

	// A Gantt edge opens its dialog on the second native mouse press. Do not
	// wait for the GUI to settle between the two halves of the same gesture.
	private static void doubleClick(Robot robot, Rectangle bounds) {
		robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		for (int i = 0; i < 2; i++) {
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		robot.waitForIdle();
	}

	private static void clickWithWindowsDpi(Robot robot, MainRibbonFrame frame, AbstractButton button, Rectangle bounds)
		throws Exception {
		Point awtTarget = new Point(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		Point robotTarget = WindowAcceptanceAssertions.robotPointFor(bounds);
		GraphicsConfiguration configuration = frame.getGraphicsConfiguration();
		Rectangle screenBounds = configuration.getBounds();
		String suffix = (System.getProperty("user.language", "unknown") + "-"
			+ System.getProperty("sun.java2d.uiScale", "default")).replaceAll("[^A-Za-z0-9_.-]", "_");
		String name = "secondary-window-close-" + suffix;
		Path artifactDirectory = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts"));
		Files.createDirectories(artifactDirectory);
		BufferedImage screenshot = robot.createScreenCapture(screenBounds);
		ImageIO.write(screenshot, "png", artifactDirectory.resolve(name + "-before-click.png").toFile());
		robot.mouseMove(robotTarget.x, robotTarget.y);
		robot.waitForIdle();
		Point actualPointer = java.awt.MouseInfo.getPointerInfo().getLocation();
		String diagnostics = "frameBounds=" + frame.getBounds() + System.lineSeparator()
			+ "frameLocationOnScreen=" + frame.getLocationOnScreen() + System.lineSeparator()
			+ "closeButtonBoundsOnScreen=" + bounds + System.lineSeparator()
			+ "screenBounds=" + screenBounds + System.lineSeparator()
			+ "toolkitDpi=" + Toolkit.getDefaultToolkit().getScreenResolution() + System.lineSeparator()
			+ "graphicsTransform=" + configuration.getDefaultTransform() + System.lineSeparator()
			+ "awtTarget=" + awtTarget + System.lineSeparator()
			+ "robotTarget=" + robotTarget + System.lineSeparator()
			+ "pointerAfterMove=" + actualPointer + System.lineSeparator()
			+ "buttonShowing=" + button.isShowing() + System.lineSeparator();
		Files.writeString(artifactDirectory.resolve(name + "-coordinates.txt"), diagnostics);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		robot.delay(150);
	}

	private static void clickUntilSelected(Robot robot, java.awt.Window window, SpreadSheet sheet, int row, int column)
		throws Exception {
		for (int attempt = 0; attempt < 3 && sheet.getSelectedRow() != row; attempt++) {
			if (attempt > 0) activateWindow(robot, window);
			click(robot, cellOnScreen(sheet, row, column));
		}
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == row,
			"physical task-table click did not establish the selected row after bounded foreground retries");
	}

	private static void clickUntilSelectedAwayFromOutlineIcon(Robot robot, java.awt.Window window, SpreadSheet sheet,
		int row, int column) throws Exception {
		for (int attempt = 0; attempt < 3 && sheet.getSelectedRow() != row; attempt++) {
			if (attempt > 0) activateWindow(robot, window);
			Rectangle cell = cellOnScreen(sheet, row, column);
			robot.mouseMove(cell.x + Math.max(4, cell.width - 8), cell.y + cell.height / 2);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			robot.waitForIdle();
			robot.delay(150);
		}
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == row,
			"physical task-table click away from the outline icon did not select the summary row");
	}

	private static void rightClick(Robot robot, Rectangle bounds) {
		robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
		robot.waitForIdle();
		robot.delay(150);
	}

	private static JMenuItem popupItem(SpreadSheetPopupMenu popup, String name) {
		for (java.awt.Component component : popup.getComponents()) {
			if (component instanceof JMenuItem item && name.equals(item.getName()))
				return item;
		}
		throw new AssertionError("Task popup item is absent: " + name);
	}

	// The window was just resized: read the row geometry on the EDT and wait until the row is
	// scrolled into view and its screen bounds stop moving, so the physical click hits the row.
	private static Rectangle awaitStableVisibleTreeRow(javax.swing.JTree tree, int row) throws Exception {
		AtomicReference<Rectangle> previous = new AtomicReference<>();
		AtomicInteger stableSamples = new AtomicInteger();
		GuiAcceptanceSupport.await(() -> {
			Rectangle current = com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(() -> {
				if (!tree.isShowing() || row >= tree.getRowCount()) return null;
				tree.scrollRowToVisible(row);
				Rectangle rowBounds = tree.getRowBounds(row);
				if (rowBounds == null || rowBounds.isEmpty()) return null;
				Rectangle visible = rowBounds.intersection(tree.getVisibleRect());
				if (visible.isEmpty() || visible.height < rowBounds.height) return null;
				Point location = tree.getLocationOnScreen();
				return new Rectangle(location.x + visible.x, location.y + visible.y, visible.width, visible.height);
			});
			if (current != null && current.equals(previous.get())) stableSamples.incrementAndGet();
			else {
				previous.set(current);
				stableSamples.set(0);
			}
			return current != null && stableSamples.get() >= 3;
		}, "Resource Graph legend row " + row + " did not settle at a visible screen position");
		// Cross an EDT barrier so validation queued behind the last sample runs before the click.
		SwingUtilities.invokeAndWait(() -> { });
		return previous.get();
	}

	private static void activateWindow(Robot robot, java.awt.Window window) throws Exception {
		Rectangle bounds = boundsOnScreen(window);
		robot.mouseMove(bounds.x + Math.min(40, bounds.width / 2), bounds.y + 12);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static void press(Robot robot, int... keys) {
		for (int key : keys)
			robot.keyPress(key);
		for (int index = keys.length - 1; index >= 0; index--)
			robot.keyRelease(keys[index]);
		robot.waitForIdle();
	}

	private static void typeAscii(Robot robot, String text) {
		for (char character : text.toCharArray()) {
			int keyCode = KeyEvent.getExtendedKeyCodeForChar(character);
			if (keyCode == KeyEvent.VK_UNDEFINED)
				throw new IllegalArgumentException("Unsupported Robot character: " + character);
			if (Character.isUpperCase(character)) robot.keyPress(KeyEvent.VK_SHIFT);
			robot.keyPress(keyCode);
			robot.keyRelease(keyCode);
			if (Character.isUpperCase(character)) robot.keyRelease(KeyEvent.VK_SHIFT);
		}
		robot.waitForIdle();
	}

	private static void closeWindowWithRobot(Robot robot, Window target) throws Exception {
		Rectangle bounds = new Rectangle();
		SwingUtilities.invokeAndWait(() -> bounds.setBounds(target.getBounds()));
		robot.mouseMove(bounds.x + bounds.width - 14, bounds.y + 12);
		robot.waitForIdle();
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static TaskInformationDialog findTaskInformationDialog() {
		for (Window candidate : Window.getWindows()) {
			if (candidate instanceof TaskInformationDialog dialog && dialog.isVisible())
				return dialog;
		}
		return null;
	}

	private static UpdateTaskDialog findUpdateTaskDialog() {
		for (Window candidate : Window.getWindows()) {
			if (candidate instanceof UpdateTaskDialog dialog && dialog.isVisible())
				return dialog;
		}
		return null;
	}

	private static Dialog findRecurringTaskDialog() {
		for (Window candidate : Window.getWindows()) {
			if (candidate instanceof Dialog dialog && dialog.isVisible()
					&& Messages.getString("RecurringTaskDialog.Title").equals(dialog.getTitle()))
				return dialog;
		}
		return null;
	}

	private static CalendarDialogBox findCalendarOptionsDialog() {
		for (Window candidate : Window.getWindows()) {
			if (candidate instanceof CalendarDialogBox dialog && dialog.isVisible())
				return dialog;
		}
		return null;
	}

	private static DependencyDialog findDependencyDialog() {
		for (Window candidate : Window.getWindows())
			if (candidate instanceof DependencyDialog dialog && dialog.isVisible()) return dialog;
		return null;
	}

	private record DependencyEdgeSegment(double startX, double startY, double endX, double endY,
			double length, int order) { }

	private record DependencyEdgeTarget(Rectangle screenBounds, Point localPoint) { }

	private static boolean hasPaintedGanttLink(Gantt gantt,
			com.microproject.ui.view.model.cache.GraphicDependency dependency) {
		boolean[] result = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> result[0] = !paintedGanttLink(gantt, dependency).getBounds2D().isEmpty());
		} catch (Exception e) {
			throw new AssertionError("Could not inspect the painted link on the EDT", e);
		}
		return result[0];
	}

	private static java.awt.geom.GeneralPath paintedGanttLink(Gantt gantt,
			com.microproject.ui.view.model.cache.GraphicDependency dependency) {
		return ((com.microproject.ui.view.gantt.GanttUI) gantt.getUI())
			.getGanttRenderer().copyPaintedLinkPath(dependency);
	}

	private static Rectangle ganttDependencyEdgeTarget(Robot robot, Gantt gantt,
			com.microproject.ui.view.model.cache.GraphicDependency dependency) throws Exception {
		Task predecessor = (Task) dependency.getDependency().getPredecessor();
		Task successor = (Task) dependency.getDependency().getSuccessor();
		SwingUtilities.invokeAndWait(() -> {
			gantt.scrollToTask(successor, false);
			gantt.repaint();
		});
		robot.waitForIdle();

		java.util.concurrent.atomic.AtomicReference<DependencyEdgeTarget> resolved =
			new java.util.concurrent.atomic.AtomicReference<>();
		java.util.concurrent.atomic.AtomicReference<String> diagnostic = new java.util.concurrent.atomic.AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			var path = paintedGanttLink(gantt, dependency);
			java.awt.geom.PathIterator iterator = path.getPathIterator(null, 0.5d);
			double[] coordinates = new double[6];
			double startX = 0d, startY = 0d;
			int order = 0;
			List<DependencyEdgeSegment> segments = new ArrayList<>();
			while (!iterator.isDone()) {
				int segment = iterator.currentSegment(coordinates);
				if (segment == java.awt.geom.PathIterator.SEG_MOVETO) {
					startX = coordinates[0]; startY = coordinates[1];
				} else if (segment == java.awt.geom.PathIterator.SEG_LINETO) {
					double endX = coordinates[0], endY = coordinates[1];
					double length = Math.hypot(endX - startX, endY - startY);
					if (length > 0d)
						segments.add(new DependencyEdgeSegment(startX, startY, endX, endY, length, order++));
					startX = endX; startY = endY;
				}
				iterator.next();
			}
			segments.sort(java.util.Comparator.comparingDouble(DependencyEdgeSegment::length).reversed()
				.thenComparingInt(DependencyEdgeSegment::order));
			Rectangle clip = gantt.getVisibleRect();
			java.awt.GraphicsConfiguration graphicsConfiguration = gantt.getGraphicsConfiguration();
			Rectangle screenBounds = graphicsConfiguration == null
				? new Rectangle(Toolkit.getDefaultToolkit().getScreenSize()) : graphicsConfiguration.getBounds();
			Point location = gantt.getLocationOnScreen();
			java.awt.geom.Rectangle2D pathBounds = path.getBounds2D();
			diagnostic.set("dependency=" + predecessor.getUniqueId() + "->" + successor.getUniqueId()
				+ " dates=" + predecessor.getStart() + ".." + predecessor.getEnd() + "/"
				+ successor.getStart() + ".." + successor.getEnd()
				+ " path=" + pathBounds + " visibleClip=" + clip + " screen=" + screenBounds);
			for (DependencyEdgeSegment edge : segments) {
				for (double fraction : new double[] { 0.5d, 0.25d, 0.75d, 0.125d, 0.875d }) {
					Point local = new Point((int) Math.round(edge.startX() + (edge.endX() - edge.startX()) * fraction),
						(int) Math.round(edge.startY() + (edge.endY() - edge.startY()) * fraction));
					if (!clip.contains(local))
						continue;
					Point screenPoint = new Point(location.x + local.x, location.y + local.y);
					if (!screenBounds.contains(screenPoint))
						continue;
					com.microproject.ui.view.graph.GraphZone hit = gantt.getUI().getObjectAt(local.x, local.y);
					if (hit != null && hit.getObject() == dependency) {
						resolved.set(new DependencyEdgeTarget(
							new Rectangle(screenPoint.x, screenPoint.y, 1, 1), local));
						return;
					}
				}
			}
		});
		DependencyEdgeTarget target = resolved.get();
		if (target == null)
			throw new AssertionError("No visible physical hit point resolves to the expected Gantt dependency; "
				+ diagnostic.get());
		System.out.println("[GANTT_DEPENDENCY_EDGE_TARGET] " + diagnostic.get()
			+ " localPoint=" + target.localPoint() + " screenPoint=" + target.screenBounds());
		return target.screenBounds();
	}

	private static AbstractButton findVisibleButton(java.awt.Container container, String text) {
		try {
			return GuiAcceptanceSupport.findShowingButtonByText(container, text);
		} catch (AssertionError missingButton) {
			return null;
		} catch (Exception failure) {
			throw new AssertionError("Unable to inspect visible button for semantic label: " + text, failure);
		}
	}

}
