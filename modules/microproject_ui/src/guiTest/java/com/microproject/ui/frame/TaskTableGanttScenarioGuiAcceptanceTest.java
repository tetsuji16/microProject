/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import javax.swing.AbstractButton;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.configuration.Configuration;
import com.microproject.configuration.Init;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.job.JobQueue;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;
import com.microproject.session.SessionFactory;
import com.microproject.ui.dialog.ProjectDialog;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.util.SwingAlertPresenter;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.gantt.GanttUI;
import com.microproject.ui.view.graph.GraphZone;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.util.Alert;
import com.microproject.util.DateTime;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiServices;
import com.microproject.view.configuration.CellStyles;

/**
 * Issue #2692, work step 3: the finish-to-start scenario of the task table and the Gantt chart,
 * driven by physical input. Monday 2030-06-03, working days 08:00-12:00 and 13:00-17:00, no
 * exceptions, automatic tasks A -> B (finish-to-start, no lag) and an unrelated task C. Changing A
 * from one day to two moves B from Tuesday 06-04 08:00 to Wednesday 06-05 08:00 and leaves C alone.
 *
 * <p>Expected values follow Microsoft's published pages (all HTTP 200):
 * <ul>
 * <li><a href="https://support.microsoft.com/en-us/project/link-tasks-in-a-project">Link tasks in a project</a>:
 * "Dependencies drive the project schedule - once you link the tasks, every change you make to the
 * predecessor affects the successor", and the default link is finish-to-start, "the first task (the
 * predecessor) needs to finish before the second task (the successor) can start".</li>
 * <li><a href="https://support.microsoft.com/en-us/project/how-project-schedules-tasks-behind-the-scenes">How Project
 * schedules tasks behind the scenes</a>: a new task "is scheduled to start on the project's start date";
 * "the successor task ... is scheduled to begin as soon as the predecessor task ... is scheduled to finish"
 * for an automatically scheduled finish-to-start link, so a longer predecessor moves the successor and an
 * unlinked task does not move.</li>
 * </ul>
 */
class TaskTableGanttScenarioGuiAcceptanceTest {
	private static final long DAY = 8L * 3_600_000L;
	@TempDir Path files;
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousRibbon;
	private boolean previousNewLook;
	private boolean previousClientSide;
	private UiServices.FileChooserProvider previousChooser;
	private JobQueue previousJobQueue;
	private RibbonDisplayMode previousRibbonMode;
	private boolean environmentCaptured;

	@Test
	void robotChangesPredecessorDurationAndTableGanttUndoRedoSaveAsAndReloadAgree() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Path mpo = files.resolve("fs-scenario.mpo");
		createWindow("microProject — #2692 FS scenario acceptance");
		installChooser(mpo);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);

		long monday8 = at(3, 8);
		long tuesday8 = at(4, 8);
		long wednesday8 = at(5, 8);
		// A project made through File > New is registered with the portfolio, so Close and Save As work as for a user.
		Project project = onEdt(() -> {
			var options = new HashMap<String, Object>();
			options.put("updateViewClosure", (java.util.function.Consumer<Object>) form -> {
				((ProjectDialog.Form) form).setName("FS scenario");
				((ProjectDialog.Form) form).setLocal(true);
			});
			assertTrue(manager.doNewProjectNoDialog(options), "the New Project route did not create a project");
			return manager.getCurrentFrame().getProject();
		});
		onEdt(() -> {
			project.setStartDate(monday8);
			NormalTask a = newTask(project, "A");
			NormalTask b = newTask(project, "B");
			newTask(project, "C");
			DependencyService.getInstance().newDependency(a, b, DependencyType.FS, 0L, project);
			project.recalculate();
			return null;
		});
		DocumentFrame frame = awaitFrame(project);
		SpreadSheet sheet = onEdt(frame::getTopSpreadSheet);
		Gantt gantt = onEdt(() -> frame.getGanttView().getGantt());
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(gantt::isShowing), "the Gantt chart did not show");
		// The chart opens at today's date; bring the project's first Monday into view.
		onEdt(() -> gantt.scrollToDate(monday8));
		assertFalse("the fixture must hold three automatic tasks", onEdt(() -> anyManual(project)));

		// Before: A 06-03 .. 06-03 17:00, B starts 06-04 08:00, C starts 06-03 08:00.
		assertSchedule(project, "before", monday8, tuesday8, monday8);
		String bStartBefore = cellText(sheet, project, "B", "Field.start");
		String bFinishBefore = cellText(sheet, project, "B", "Field.finish");
		String cStartBefore = cellText(sheet, project, "C", "Field.start");
		int[] bBarBefore = barExtent(gantt, task(project, "B"));
		int[] cBarBefore = barExtent(gantt, task(project, "C"));

		// 1. Physical edit of A's duration in the task table: 1 day -> 2 days.
		editCell(robot, sheet, rowOf(sheet, project, "A"), "Field.duration", "2");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> task(project, "A").getDuration() == 2 * DAY),
			"the Duration edit did not reach task A");
		assertSchedule(project, "after edit", monday8, wednesday8, monday8);
		assertNotEquals(bStartBefore, cellText(sheet, project, "B", "Field.start"), "the table must show B's new start");
		assertNotEquals(bFinishBefore, cellText(sheet, project, "B", "Field.finish"), "the table must show B's new finish");
		assertEquals(cStartBefore, cellText(sheet, project, "C", "Field.start"), "the table must keep C's start");
		String bStartAfter = cellText(sheet, project, "B", "Field.start");
		int[] bBarAfter = barExtent(gantt, task(project, "B"));
		assertTrue(bBarAfter[0] > bBarBefore[0], "the Gantt bar of B must move right");
		assertArrayEq(cBarBefore, barExtent(gantt, task(project, "C")), "the Gantt bar of C must not move");

		// 2. Ctrl+Z restores the schedule in the table and the chart; Ctrl+Y applies it again.
		pressCtrl(robot, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> task(project, "A").getDuration() == DAY), "Ctrl+Z did not undo the Duration edit");
		assertSchedule(project, "after undo", monday8, tuesday8, monday8);
		assertEquals(bStartBefore, cellText(sheet, project, "B", "Field.start"), "Undo must restore B's start in the table");
		assertArrayEq(bBarBefore, barExtent(gantt, task(project, "B")), "Undo must restore B's Gantt bar");
		assertArrayEq(cBarBefore, barExtent(gantt, task(project, "C")), "Undo must not move C");
		pressCtrl(robot, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> task(project, "A").getDuration() == 2 * DAY), "Ctrl+Y did not redo the Duration edit");
		assertSchedule(project, "after redo", monday8, wednesday8, monday8);
		assertEquals(bStartAfter, cellText(sheet, project, "B", "Field.start"), "Redo must show B's new start in the table");
		assertArrayEq(bBarAfter, barExtent(gantt, task(project, "B")), "Redo must restore B's moved Gantt bar");

		// 3. Save As through File > Save As, then reload through the same Backstage and from the file.
		clickFileTab(robot);
		clickNamed(robot, "officeBackstageNav-saveAs");
		clickNamed(robot, "officeBackstageCommand-RibbonSaveProjectAs");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> Files.isRegularFile(mpo) && !project.needsSaving()),
			"Save As did not publish the MPO");
		assertEquals(mpo.toString(), onEdt(project::getFileName));
		Project fromFile;
		try (var in = Files.newInputStream(mpo)) { fromFile = new MpoFileImporter().loadProject(in); }
		assertSchedule(fromFile, "MPO loaded from the file", monday8, wednesday8, monday8);
		assertEquals(2 * DAY, task(fromFile, "A").getDuration());
		assertNotNull(task(fromFile, "A").getSuccessorList().findRight(task(fromFile, "B")), "the A -> B link must be saved");

		// Backstage left the document frame inactive; a click in the table makes it the active document again.
		clickCell(robot, sheet, rowOf(sheet, project, "A"), "Field.name");
		closeProject(robot, mpo);
		Project reopened = openThroughBackstage(robot, mpo);
		assertSchedule(reopened, "reopened document", monday8, wednesday8, monday8);
		DocumentFrame reopenedFrame = awaitFrame(reopened);
		SpreadSheet reopenedSheet = onEdt(reopenedFrame::getTopSpreadSheet);
		Gantt reopenedGantt = onEdt(() -> reopenedFrame.getGanttView().getGantt());
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(reopenedGantt::isShowing), "the reopened Gantt chart did not show");
		onEdt(() -> reopenedGantt.scrollToDate(monday8));
		assertEquals(bStartAfter, cellText(reopenedSheet, reopened, "B", "Field.start"), "the reopened table must show B's start");
		assertEquals(cStartBefore, cellText(reopenedSheet, reopened, "C", "Field.start"), "the reopened table must show C's start");
		assertTrue(barExtent(reopenedGantt, task(reopened, "B"))[0] > barExtent(reopenedGantt, task(reopened, "C"))[0],
			"in the reopened chart B starts after C");
	}

	private static NormalTask newTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(CalendarOption.getInstance().getMillisPerDay());
		return task;
	}

	private static boolean anyManual(Project project) {
		for (Object value : project.getTaskList())
			if (value instanceof NormalTask task && task.isManuallyScheduled()) return true;
		return false;
	}

	private static void assertFalse(String message, boolean value) {
		org.junit.jupiter.api.Assertions.assertFalse(value, message);
	}

	/** 2030-06-<day> at the hour, in the default zone (stored schedule values are read as GMT). */
	private static long at(int day, int hour) {
		Calendar time = DateTime.calendarInstance(2030, Calendar.JUNE, day);
		time.set(Calendar.HOUR_OF_DAY, hour);
		time.set(Calendar.MINUTE, 0);
		time.set(Calendar.SECOND, 0);
		time.set(Calendar.MILLISECOND, 0);
		return time.getTimeInMillis();
	}

	private static void assertSchedule(Project project, String when, long aStart, long bStart, long cStart) throws Exception {
		onEdt(() -> {
			assertEquals(aStart, task(project, "A").getStart(), when + ": A start");
			assertEquals(bStart, task(project, "B").getStart(), when + ": B start");
			assertEquals(cStart, task(project, "C").getStart(), when + ": C start");
			return null;
		});
	}

	private static void assertArrayEq(int[] expected, int[] actual, String message) {
		assertTrue(Math.abs(expected[0] - actual[0]) <= 1 && Math.abs(expected[1] - actual[1]) <= 1,
			message + ": expected " + java.util.Arrays.toString(expected) + " but was " + java.util.Arrays.toString(actual));
	}

	/**
	 * The left and right pixels of the task's bar from its dates, once the chart's hit test finds the bar at the
	 * middle and nothing of it beside either end. The chart registers hit zones when it paints, so this retries.
	 */
	private static int[] barExtent(Gantt gantt, NormalTask task) throws Exception {
		int[][] found = new int[1][];
		String[] state = new String[1];
		try {
			GuiAcceptanceSupport.await(() -> {
				found[0] = onEdtArray(() -> findBarExtent(gantt, task, state));
				return found[0] != null;
			}, "no interactive Gantt bar was rendered for " + task.getName());
		} catch (AssertionError failure) {
			throw new AssertionError(failure.getMessage() + " " + state[0], failure);
		}
		return found[0];
	}

	private static int[] onEdtArray(Callable<int[]> action) {
		try { return onEdt(action); }
		catch (Exception failure) { throw new IllegalStateException("Could not inspect the Gantt chart on EDT", failure); }
	}

	private static int[] findBarExtent(Gantt gantt, NormalTask task, String[] state) {
		GanttUI ui = (GanttUI) gantt.getUI();
		int left = (int) Math.round(gantt.getCoord().toX(task.getStart()));
		int right = (int) Math.round(gantt.getCoord().toX(task.getEnd()));
		Object cached = gantt.getModel().getCache().getGraphicNode(task.getOwningProject().getTaskModel().search(task));
		state[0] = "bar=[" + left + ", " + right + "] visible=" + gantt.getVisibleRect() + " node=" + cached;
		if (!(cached instanceof GraphicNode node)) return null;
		int row = gantt.getModel().getCache().getVisibleNodes().getProjectionIndex().rowForNode(node);
		if (row < 0) return null;
		int barY = (int) Math.round(ui.getBarY(row) + ui.getGanttRenderer().barShapeFor(node).offset()
			+ ui.getGanttRenderer().barShapeFor(node).height() / 2.0d);
		// The bar is hit exactly where its dates put it: inside at the middle, not beside either end.
		int middle = (left + right) / 2;
		if (!hits(ui, middle, barY, task) || hits(ui, left - 8, barY, task) || hits(ui, right + 8, barY, task)) {
			state[0] += " barY=" + barY + " hitMiddle=" + hits(ui, middle, barY, task);
			return null;
		}
		return new int[] { left, right };
	}

	private static boolean hits(GanttUI ui, int x, int y, NormalTask task) {
		GraphZone zone = ui.getNodeAt(x, y);
		return zone != null && zone.getObject() instanceof GraphicNode hit && hit.getNode().getImpl() == task;
	}

	private static String cellText(SpreadSheet sheet, Project project, String name, String fieldId) throws Exception {
		return onEdt(() -> {
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			int column = sheet.convertColumnIndexToView(model.getModelColumnForField(Configuration.getFieldFromId(fieldId)));
			assertTrue(column >= 0, fieldId + " is not shown in the task sheet");
			for (int row = 0; row < sheet.getRowCount(); row++) {
				var node = model.getNodeForDisplayRow(row);
				if (node != null && node.getImpl() instanceof Task task && name.equals(task.getName()))
					return String.valueOf(sheet.getValueAt(row, column));
			}
			throw new AssertionError(name + " is not shown in " + project.getName());
		});
	}

	@AfterEach
	void disposeApplication() throws Exception {
		if (manager != null) SwingUtilities.invokeAndWait(manager::cleanUp);
		if (window != null) SwingUtilities.invokeAndWait(() -> {
			window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
			window.dispose();
		});
		if (environmentCaptured) {
			Alert.setPresenter(null);
			Environment.setRibbonUI(previousRibbon);
			Environment.setNewLook(previousNewLook);
			Environment.setClientSide(previousClientSide);
			UiServices.setFileChooserProvider(previousChooser);
			SessionFactory.getInstance().setJobQueue(previousJobQueue);
			RibbonDisplayPreferences.save(previousRibbonMode);
			UiDispatch.setDispatcher(null);
		}
	}

	private void createWindow(String title) throws Exception {
		previousRibbon = Environment.isRibbonUI();
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		previousJobQueue = SessionFactory.getInstance().getJobQueue();
		previousRibbonMode = RibbonDisplayPreferences.load();
		environmentCaptured = true;
		Environment.setClientSide(true);
		Environment.setRibbonUI(true);
		Environment.setNewLook(true);
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		Alert.setPresenter(new SwingAlertPresenter());
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Init.initialize();
		assertNotNull(CellStyles.getInstance());
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame(title, null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			window.setSize(1400, 760);
			window.setLocationByPlatform(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(window::isShowing), "GUI acceptance window did not show");
	}

	private static void installChooser(Path mpo) {
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				return mpo.toString();
			}
			@Override public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
				return List.of(mpo.toString());
			}
		});
	}

	private DocumentFrame awaitFrame(Project project) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> {
			DocumentFrame frame = manager.getFrameForProject(project);
			return frame != null && frame.getTopSpreadSheet() != null && frame.getTopSpreadSheet().isShowing()
				&& frame.getGanttView() != null;
		}), "the project window did not show its task sheet");
		return onEdt(() -> manager.getFrameForProject(project));
	}

	private Project openThroughBackstage(Robot robot, Path mpo) throws Exception {
		clickFileTab(robot);
		clickNamed(robot, "officeBackstageNav-open");
		clickNamed(robot, "officeBackstageCommand-RibbonOpenProject");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> {
			DocumentFrame frame = manager.findFrameForProjectFile(mpo.toString());
			if (frame == null || frame.getProject() == null || frame.getTopSpreadSheet() == null) return false;
			return task(frame.getProject(), "B") != null && frame.getTopSpreadSheet().isShowing();
		}), "File/Open did not show the saved MPO");
		return onEdt(() -> manager.findFrameForProjectFile(mpo.toString()).getProject());
	}

	private void closeProject(Robot robot, Path mpo) throws Exception {
		clickFileTab(robot);
		clickNamed(robot, "officeBackstageNav-close");
		try {
			GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> manager.findFrameForProjectFile(mpo.toString()) == null),
				"File/Close did not close the saved project");
		} catch (AssertionError failure) {
			StringBuilder windows = new StringBuilder();
			for (java.awt.Window candidate : java.awt.Window.getWindows())
				if (candidate.isShowing()) windows.append(candidate.getClass().getSimpleName()).append('/')
					.append(candidate instanceof java.awt.Dialog d ? d.getTitle() : "").append(' ');
			throw new AssertionError(failure.getMessage() + "; showing windows: " + windows + "; backstage="
				+ onEdt(() -> named(window, "officeBackstageView") != null && named(window, "officeBackstageView").isShowing()), failure);
		}
	}

	private void clickCell(Robot robot, SpreadSheet sheet, int row, String fieldId) throws Exception {
		int column = onEdt(() -> {
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			return sheet.convertColumnIndexToView(model.getModelColumnForField(Configuration.getFieldFromId(fieldId)));
		});
		assertTrue(column >= 0, fieldId + " is not shown in the task sheet");
		activateWindow(robot);
		Point point = onEdt(() -> {
			Rectangle cell = sheet.getCellRect(row, column, true);
			sheet.scrollRectToVisible(cell);
			Rectangle visible = cell.intersection(sheet.getVisibleRect());
			assertTrue(visible.width > 4 && visible.height > 4, fieldId + " cell is not visible");
			Point origin = sheet.getLocationOnScreen();
			return new Point(origin.x + visible.x + visible.width / 2, origin.y + visible.y + visible.height / 2);
		});
		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "select " + fieldId);
		assertEquals(row, onEdt(sheet::getSelectedRow), "the click must select row " + row + " for " + fieldId);
	}

	/** Selects the cell with the mouse, starts editing with F2, pastes the text and commits with Enter. */
	private void editCell(Robot robot, SpreadSheet sheet, int row, String fieldId, String text) throws Exception {
		clickCell(robot, sheet, row, fieldId);
		robot.keyPress(KeyEvent.VK_F2);
		robot.keyRelease(KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> sheet.isEditing() && editorText(sheet) != null),
			"F2 did not start editing " + fieldId);
		SwingUtilities.invokeAndWait(() -> Toolkit.getDefaultToolkit().getSystemClipboard()
			.setContents(new StringSelection(text), null));
		pressCtrl(robot, KeyEvent.VK_A);
		pressCtrl(robot, KeyEvent.VK_V);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> text.equals(editorText(sheet).getText())),
			"the editor did not receive " + text + " for " + fieldId);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> !sheet.isEditing()), fieldId + " edit did not commit");
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "commit " + fieldId);
	}

	private static JTextComponent editorText(SpreadSheet sheet) {
		Component editor = sheet.getEditorComponent();
		if (editor instanceof NameCellComponent name) return name.getTextComponent() instanceof JTextComponent text ? text : null;
		return firstText(editor);
	}

	private static JTextComponent firstText(Component component) {
		if (component instanceof JTextComponent text) return text;
		if (component instanceof Container container)
			for (Component child : container.getComponents()) {
				JTextComponent found = firstText(child);
				if (found != null) return found;
			}
		return null;
	}

	private static int rowOf(SpreadSheet sheet, Project project, String name) throws Exception {
		return onEdt(() -> {
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			for (int row = 0; row < sheet.getRowCount(); row++) {
				var node = model.getNodeForDisplayRow(row);
				if (node != null && node.getImpl() instanceof Task task && name.equals(task.getName())) return row;
			}
			throw new AssertionError(name + " is not shown in " + project.getName());
		});
	}

	private static NormalTask task(Project project, String name) {
		for (Object value : project.getTaskList())
			if (value instanceof NormalTask task && name.equals(task.getName())) return task;
		return null;
	}

	private void clickFileTab(Robot robot) throws Exception {
		Component tab = onEdt(() -> findText(window.getRibbonPanel(), "File", "ファイル"));
		assertNotNull(tab, "File tab is missing");
		click(robot, tab);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> named(window, "officeBackstageView") != null),
			"File tab did not open Backstage");
	}

	private void clickNamed(Robot robot, String name) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> named(window, name) instanceof AbstractButton button
			&& button.isShowing() && button.isEnabled()), "Backstage command is not visible and enabled: " + name);
		click(robot, onEdt(() -> named(window, name)));
	}

	private void click(Robot robot, Component component) throws Exception {
		activateWindow(robot);
		Point point = onEdt(() -> {
			Rectangle bounds = component.getBounds();
			Point origin = component.getLocationOnScreen();
			return new Point(origin.x + Math.max(2, bounds.width / 2), origin.y + Math.max(2, bounds.height / 2));
		});
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "physical click " + component.getName());
	}

	private void activateWindow(Robot robot) throws Exception {
		SwingUtilities.invokeAndWait(window::toFront);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(window::isActive), "application window did not activate");
		robot.waitForIdle();
	}

	private static void pressCtrl(Robot robot, int key) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
	}

	private static Component named(Component root, String name) {
		if (root == null) return null;
		if (name.equals(root.getName())) return root;
		if (root instanceof Container container)
			for (Component child : container.getComponents()) {
				Component found = named(child, name);
				if (found != null) return found;
			}
		return null;
	}

	private static Component findText(Component root, String... labels) {
		if (root instanceof AbstractButton button && button.getText() != null
				&& java.util.Arrays.stream(labels).anyMatch(label -> label.equalsIgnoreCase(button.getText().trim()))) return button;
		if (root instanceof Container container)
			for (Component child : container.getComponents()) {
				Component found = findText(child, labels);
				if (found != null) return found;
			}
		return null;
	}

	private static boolean onEdtUnchecked(Callable<Boolean> action) {
		try { return onEdt(action); }
		catch (Exception failure) { throw new IllegalStateException("Could not inspect Swing state on EDT", failure); }
	}

	private static <T> T onEdt(Callable<T> action) throws Exception {
		FutureTask<T> task = new FutureTask<>(action);
		SwingUtilities.invokeLater(task);
		return task.get(20, TimeUnit.SECONDS);
	}
}
