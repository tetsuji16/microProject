/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import javax.swing.AbstractButton;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.dialog.BaselineDialog;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.common.SpreadSheetRowHeader;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Issue #2736: after the task table is switched to the Tracking table, a sort or a collapse that
 * removes rows must not throw inside Swing, and the row header must keep one row per task-table row.
 * The failure needs a row header that keeps a height per row; saving a baseline gives it one, as the
 * Tracking Gantt then makes room for baseline bars. Without that step the switch and the sort alone
 * did not fail on Windows.
 * Every step is the input a person uses: the right-click table menu on the sheet corner, Project >
 * Save Baseline, the View ribbon's Sort gallery and the outline triangle in the Name cell.
 */
class TaskSheetFieldContextSortGuiAcceptanceTest {
	/**
	 * Large enough that the rows a sort moves before the unchanged middle block outnumber the blank
	 * rows the sheet keeps below the last task, so that a removal fired with stale row numbers points
	 * past the end of the row header.
	 */
	private static final int SUMMARIES = 13;
	private static final int CHILDREN_PER_SUMMARY = 8;

	private GuiProjectWindow appWindow;
	private Thread.UncaughtExceptionHandler previousUncaughtHandler;
	private Handler logCapture;
	private final List<Throwable> failures = new CopyOnWriteArrayList<>();

	@BeforeEach
	void recordFailures() {
		previousUncaughtHandler = Thread.getDefaultUncaughtExceptionHandler();
		Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
			failures.add(error);
			if (previousUncaughtHandler != null) previousUncaughtHandler.uncaughtException(thread, error);
		});
		// Some command paths catch and log a listener failure instead of letting it reach the EDT.
		logCapture = new Handler() {
			@Override public void publish(LogRecord record) {
				if (record.getThrown() != null && record.getLevel().intValue() >= Level.WARNING.intValue()
						&& isSwingTableFailure(record.getThrown()))
					failures.add(record.getThrown());
			}
			@Override public void flush() { }
			@Override public void close() { }
		};
		Logger.getLogger("").addHandler(logCapture);
	}

	@AfterEach
	void closeWindow() throws Exception {
		try {
			if (appWindow != null) {
				appWindow.close();
				appWindow = null;
			}
		} finally {
			Logger.getLogger("").removeHandler(logCapture);
			Thread.setDefaultUncaughtExceptionHandler(previousUncaughtHandler);
		}
	}

	@Test
	void sortAndCollapseAfterSwitchingToTrackingTableKeepRowHeaderAligned() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		try {
			runJourney();
		} catch (AssertionError | Exception failure) {
			// The GUI gate prints tagged lines of a failed test; keep the reason in the job log.
			System.out.println("[TASK_SHEET_SORT_FAILURE] " + failure);
			for (Throwable suppressed : failure.getSuppressed()) {
				System.out.println("[TASK_SHEET_SORT_FAILURE] suppressed: " + suppressed);
				StackTraceElement[] frames = suppressed.getStackTrace();
				for (int i = 0; i < Math.min(8, frames.length); i++)
					System.out.println("[TASK_SHEET_SORT_FAILURE]   at " + frames[i]);
			}
			throw failure;
		}
	}

	private void runJourney() throws Exception {
		Project project = createProject();
		appWindow = GuiProjectWindow.open(project);
		SpreadSheet sheet = appWindow.manager().getCurrentFrame().getActiveSpreadSheet();
		Robot robot = appWindow.robot();
		int taskRows = SUMMARIES * (CHILDREN_PER_SUMMARY + 1);
		GuiAcceptanceSupport.await(() -> sheet.isShowing() && taskNames(sheet).size() == taskRows,
			"the task sheet did not show all " + taskRows + " tasks");
		assertRowHeaderAligned(sheet, "the opened task sheet");

		// 1. Right-click the sheet corner and choose the Tracking table.
		String tracking = Messages.getString("Spreadsheet.Task.tracking");
		rightClick(robot, sheet.getCorner());
		GuiAcceptanceSupport.await(() -> findShowingMenuItem(tracking) != null,
			"the corner menu did not list the " + tracking + " table");
		click(robot, findShowingMenuItem(tracking));
		GuiAcceptanceSupport.await(() -> onEdt(() -> tracking.equals(String.valueOf(sheet.getFieldArray()))),
			"the task sheet did not switch to the " + tracking + " table: " + onEdt(() -> String.valueOf(sheet.getFieldArray())));
		settle(robot);
		assertNoFailures("switching to the " + tracking + " table");
		assertRowHeaderAligned(sheet, "the " + tracking + " table");

		// 2. Project > Save Baseline: the tracking view gets room for baseline bars, and the row header
		//    then keeps a height for each row.
		saveBaseline(robot);
		GuiAcceptanceSupport.await(() -> headerKeepsRowHeights(sheet),
			"saving a baseline did not give the row header a height per row: " + headerState(sheet));
		settle(robot);
		assertNoFailures("saving a baseline");
		assertRowHeaderAligned(sheet, "saving a baseline");

		// 3. View > Sort > Priority reverses the summaries around the unchanged middle summary. The sort
		//    also drops the blank rows below the last task, so rows go away in three separate blocks.
		List<String> original = taskNames(sheet);
		quickSort(robot, "RibbonSortPriority");
		GuiAcceptanceSupport.await(() -> summaryName(SUMMARIES).equals(firstName(sheet)),
			"the Priority sort did not move the last summary to the top: " + taskNames(sheet));
		settle(robot);
		assertNoFailures("the Priority sort");
		assertRowHeaderAligned(sheet, "the Priority sort");
		assertEquals(summaryName((SUMMARIES + 1) / 2), taskNames(sheet).get(((SUMMARIES - 1) / 2) * (CHILDREN_PER_SUMMARY + 1)),
			"the middle summary must keep its row, so the sort moves two separate blocks of rows");

		// 4. Collapse the first summary with its outline triangle: its children's rows go away.
		int rowsBefore = onEdt(sheet::getRowCount);
		clickOutlineIcon(robot, sheet, 0);
		GuiAcceptanceSupport.await(() -> onEdt(sheet::getRowCount) == rowsBefore - CHILDREN_PER_SUMMARY,
			"collapsing the first summary did not remove its " + CHILDREN_PER_SUMMARY + " child rows");
		settle(robot);
		assertNoFailures("collapsing a summary after the sort");
		assertRowHeaderAligned(sheet, "collapsing a summary after the sort");

		// 5. Expand it again and sort back by ID: the outline returns to its original order.
		clickOutlineIcon(robot, sheet, 0);
		GuiAcceptanceSupport.await(() -> onEdt(sheet::getRowCount) == rowsBefore,
			"expanding the first summary did not restore its child rows");
		quickSort(robot, "RibbonSortId");
		GuiAcceptanceSupport.await(() -> original.equals(taskNames(sheet)),
			"the ID sort did not restore the outline order: " + taskNames(sheet));
		settle(robot);
		assertNoFailures("the ID sort");
		assertRowHeaderAligned(sheet, "the ID sort");
	}

	/**
	 * Whether the row header keeps a height per row. A JTable with per-row heights reports 0 for the
	 * row just past its end, and its uniform row height otherwise. Only then does a removal fired with
	 * stale row numbers reach Swing's per-row height table.
	 */
	private static boolean headerKeepsRowHeights(SpreadSheet sheet) {
		return onEdt(() -> {
			SpreadSheetRowHeader header = sheet.getRowHeader();
			return !sheet.hasMeasuredRowHeights() && header.getRowHeight(header.getRowCount()) == 0;
		});
	}

	private static String headerState(SpreadSheet sheet) {
		return onEdt(() -> {
			SpreadSheetRowHeader header = sheet.getRowHeader();
			return "rows=" + sheet.getRowCount() + " headerRows=" + header.getRowCount()
				+ " headerPerRowHeights=" + (header.getRowHeight(header.getRowCount()) == 0)
				+ " measured=" + sheet.hasMeasuredRowHeights();
		});
	}

	private void saveBaseline(Robot robot) throws Exception {
		String projectTab = java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ProjectRibbonTask.title");
		AbstractButton tab = GuiAcceptanceSupport.findShowingButtonByText(appWindow.window(), projectTab);
		if (!onEdt(tab::isSelected)) click(robot, tab);
		GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "the Project ribbon tab did not become selected");
		AbstractButton save = RibbonGuiSupport.findVisibleOrExpand(robot, appWindow.window().getRibbonPanel(), "RibbonSaveBaseline");
		WindowAcceptanceAssertions.clickComponent(robot, save);
		// Save Baseline is a menu of Save Baseline and Clear Baseline; choose its Save Baseline item.
		GuiAcceptanceSupport.await(() -> saveBaselineItem(save) != null, "the Save Baseline menu did not open its items");
		WindowAcceptanceAssertions.clickComponent(robot, saveBaselineItem(save));
		GuiAcceptanceSupport.await(() -> visibleBaselineDialog() != null, "Project > Save Baseline did not open its dialog");
		BaselineDialog dialog = visibleBaselineDialog();
		String ok = Messages.getString("ButtonText.OK");
		AbstractButton okButton = onEdt(() -> {
			for (Component component : flatten(dialog))
				if (component instanceof AbstractButton button && button.isShowing() && ok.equals(button.getText())) return button;
			return null;
		});
		WindowAcceptanceAssertions.clickComponent(robot, okButton);
		GuiAcceptanceSupport.await(() -> visibleBaselineDialog() == null, "the Save Baseline dialog did not close on OK");
	}

	private static AbstractButton saveBaselineItem(AbstractButton menu) {
		return onEdt(() -> {
			for (Window window : Window.getWindows())
				for (Component component : flatten(window))
					if (component instanceof AbstractButton button && button != menu && !(button instanceof javax.swing.JMenu)
							&& button.isShowing() && "RibbonSaveBaseline".equals(button.getActionCommand()))
						return button;
			return null;
		});
	}

	private static BaselineDialog visibleBaselineDialog() {
		return onEdt(() -> {
			for (Window window : Window.getWindows())
				if (window instanceof BaselineDialog dialog && dialog.isShowing()) return dialog;
			return null;
		});
	}

	/** A logged failure counts when it is an index error or was thrown inside Swing's table code. */
	private static boolean isSwingTableFailure(Throwable thrown) {
		for (Throwable current = thrown; current != null; current = current.getCause()) {
			if (current instanceof IndexOutOfBoundsException) return true;
			for (StackTraceElement frame : current.getStackTrace())
				if (frame.getClassName().equals("javax.swing.SizeSequence")
						|| frame.getClassName().equals("javax.swing.JTable")
						|| frame.getClassName().startsWith("javax.swing.table.")) return true;
		}
		return false;
	}

	private void assertNoFailures(String step) {
		if (failures.isEmpty()) return;
		AssertionError error = new AssertionError(step + " threw " + failures.size() + " exception(s); first: " + failures.get(0));
		failures.forEach(error::addSuppressed);
		throw error;
	}

	/** One row header row per sheet row, each at the same height and position as its sheet row. */
	private static void assertRowHeaderAligned(SpreadSheet sheet, String step) {
		String mismatch = onEdt(() -> {
			SpreadSheetRowHeader header = sheet.getRowHeader();
			int rows = sheet.getRowCount();
			if (header.getRowCount() != rows || sheet.getModel().getRowCount() != rows)
				return "row header rows=" + header.getRowCount() + ", sheet rows=" + rows
					+ ", model rows=" + sheet.getModel().getRowCount();
			for (int row = 0; row < rows; row++) {
				Rectangle body = sheet.getCellRect(row, 0, true);
				Rectangle label = header.getCellRect(row, 0, true);
				if (body.y != label.y || body.height != label.height || header.getRowHeight(row) != sheet.getRowHeight(row))
					return "row " + row + ": sheet y=" + body.y + " h=" + body.height + ", row header y=" + label.y
						+ " h=" + label.height + " rowHeight=" + header.getRowHeight(row);
			}
			return null;
		});
		assertEquals(null, mismatch, step + ": the row header does not line up with the task sheet");
	}

	private void quickSort(Robot robot, String command) throws Exception {
		String viewTab = java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title");
		click(robot, GuiAcceptanceSupport.findShowingButtonByText(appWindow.window(), viewTab));
		GuiAcceptanceSupport.await(() -> findShowingButtonByCommand(appWindow.window(), "RibbonChooseSort") != null,
			"the View ribbon did not show the Sort command");
		click(robot, findShowingButtonByCommand(appWindow.window(), "RibbonChooseSort"));
		GuiAcceptanceSupport.await(() -> findShowingButtonByCommand(command) != null,
			"the Sort gallery did not list " + command);
		click(robot, findShowingButtonByCommand(command));
	}

	private static void clickOutlineIcon(Robot robot, SpreadSheet sheet, int row) throws Exception {
		Point target = onEdt(() -> {
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			int column = nameColumn(sheet);
			Rectangle cell = sheet.getCellRect(row, column, false);
			GraphicNode node = model.getNode(row);
			int level = model.getCache().getLevel(node);
			Dimension size = cell.getSize();
			for (int x = 0; x < cell.width; x++) {
				Point local = new Point(x, cell.height / 2);
				if (NameCellComponent.isOnIcon(local, size, level)) {
					Rectangle icon = iconBounds(size, level);
					Point onScreen = sheet.getLocationOnScreen();
					return new Point(onScreen.x + cell.x + icon.x + icon.width / 2, onScreen.y + cell.y + cell.height / 2);
				}
			}
			throw new AssertionError("row " + row + " has no outline icon");
		});
		robot.mouseMove(target.x, target.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
	}

	private static Rectangle iconBounds(Dimension cellSize, int level) {
		NameCellComponent reference = NameCellComponent.getInstance();
		reference.setSize(cellSize);
		reference.setLevel(level);
		reference.doLayout();
		return reference.getIconLabel().getBounds();
	}

	private static int nameColumn(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			var field = model.getFieldInViewColumn(column);
			if (field != null && field.isNameField()) return column;
		}
		throw new AssertionError("the task sheet has no Name column");
	}

	private static String firstName(SpreadSheet sheet) {
		List<String> names = taskNames(sheet);
		return names.isEmpty() ? "" : names.get(0);
	}

	/** Task names in row order, without the blank rows below the last task. */
	private static List<String> taskNames(SpreadSheet sheet) {
		return onEdt(() -> {
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			List<String> names = new ArrayList<>();
			for (int row = 0; row < sheet.getRowCount(); row++) {
				GraphicNode node = model.getNode(row);
				if (node != null && !node.isVoid() && node.getNode().getImpl() instanceof Task task)
					names.add(task.getName());
			}
			return names;
		});
	}

	private static String summaryName(int index) {
		return String.format("Summary %02d", index);
	}

	private static Project createProject() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		// Same steps as the application's File > New path (ProjectFactory.createProjectAsync).
		ResourcePool resourcePool = com.microproject.model.resource.ResourcePoolFactory.getInstance()
			.createResourcePool("Issue 2736", undoController);
		resourcePool.setLocal(true);
		Project project = Project.createProject(resourcePool, undoController);
		undoController.setDataFactory(project);
		project.setName("Issue 2736");
		project.setMaster(true);
		project.setInitialized(true);
		((com.microproject.node.model.DefaultNodeModel) project.getTaskOutline()).setDataFactory(project);
		NodeModel model = project.getTaskModel();
		List<NormalTask> children = new ArrayList<>();
		for (int summary = 1; summary <= SUMMARIES; summary++) {
			NormalTask parent = addTask(project, summaryName(summary));
			// Priority sorts ascending: the summaries come out in reverse order and the middle one stays.
			parent.setPriority(100 + (SUMMARIES - summary) * 50);
			for (int child = 1; child <= CHILDREN_PER_SUMMARY; child++)
				children.add(addTask(project, String.format("Task %02d-%02d", summary, child)));
		}
		// Indent after every task exists, in order, so each child finds its summary (as the ribbon does).
		for (NormalTask child : children)
			model.indent(List.of((Node) model.search(child)), 1, NodeModel.EVENT);
		project.recalculate();
		project.getUndoController().clear();
		return project;
	}

	private static NormalTask addTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private static void settle(Robot robot) throws Exception {
		robot.waitForIdle();
		for (int i = 0; i < 6; i++) {
			SwingUtilities.invokeAndWait(() -> { });
			Thread.sleep(40);
		}
	}

	private static void click(Robot robot, Component component) throws Exception {
		assertNotNull(component, "nothing to click");
		Point location = onEdt(component::getLocationOnScreen);
		robot.mouseMove(location.x + component.getWidth() / 2, location.y + component.getHeight() / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static void rightClick(Robot robot, Component component) throws Exception {
		assertNotNull(component, "nothing to right-click");
		Point location = onEdt(component::getLocationOnScreen);
		assertTrue(component.getWidth() > 0 && component.getHeight() > 0, "the target has no size: " + component);
		robot.mouseMove(location.x + component.getWidth() / 2, location.y + component.getHeight() / 2);
		robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
		robot.waitForIdle();
	}

	private static JMenuItem findShowingMenuItem(String text) {
		return onEdt(() -> {
			for (Window window : Window.getWindows())
				for (Component component : flatten(window))
					if (component instanceof JMenuItem item && item.isShowing() && text.equals(item.getText())) return item;
			return null;
		});
	}

	/** Finds a showing button or menu item in any window, including popup windows. */
	private static AbstractButton findShowingButtonByCommand(String command) {
		return onEdt(() -> {
			for (Window window : Window.getWindows()) {
				AbstractButton found = findShowingButtonByCommand(window, command);
				if (found != null) return found;
			}
			return null;
		});
	}

	private static AbstractButton findShowingButtonByCommand(Component root, String command) {
		for (Component component : flatten(root))
			if (component instanceof AbstractButton button && button.isShowing() && command.equals(button.getActionCommand()))
				return button;
		return null;
	}

	private static List<Component> flatten(Component root) {
		List<Component> components = new ArrayList<>();
		components.add(root);
		if (root instanceof Container container)
			for (Component child : container.getComponents()) components.addAll(flatten(child));
		return components;
	}

	private static <T> T onEdt(Callable<T> action) {
		if (SwingUtilities.isEventDispatchThread()) {
			try {
				return action.call();
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		}
		try {
			final Object[] result = new Object[1];
			final RuntimeException[] failure = new RuntimeException[1];
			SwingUtilities.invokeAndWait(() -> {
				try {
					result[0] = action.call();
				} catch (RuntimeException | Error e) {
					if (e instanceof Error error) throw error;
					failure[0] = (RuntimeException) e;
				} catch (Exception e) {
					failure[0] = new IllegalStateException(e);
				}
			});
			if (failure[0] != null) throw failure[0];
			@SuppressWarnings("unchecked") T value = (T) result[0];
			return value;
		} catch (java.lang.reflect.InvocationTargetException e) {
			if (e.getCause() instanceof Error error) throw error;
			throw new IllegalStateException(e.getCause());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}
}
