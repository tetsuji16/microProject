/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.node.Node;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.util.SwingAlertPresenter;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.DateTime;
import com.microproject.util.Environment;
import com.microproject.view.configuration.SpreadSheetCategories;

/** Optional named desktop coverage for task-progress parity, independent of the standard smoke list. */
class TaskPercentProgressGuiAcceptanceTest {
	private static final long HOUR = 3_600_000L;
	@TempDir Path files;

	@Test
	void robotMatchesTaskSheetAndFixedRibbonWithNamedAndDefaultAssignments() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Fixture fixture = newFixture();
		try (var window = GuiProjectWindow.open(fixture.project())) {
			fitDesktop(window);
			SpreadSheet sheet = onEdt(() -> window.manager().getCurrentFrame().getActiveSpreadSheet());
			int percent = onEdt(() -> {
				SpreadSheetUtils.setFieldsAndContext(sheet, ((SpreadSheetModel) sheet.getModel()).getCache(),
					SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.tracking", true);
				SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
				return sheet.convertColumnIndexToView(model.getModelColumnForField(Configuration.getFieldFromId("Field.percentComplete")));
			});
			assertTrue(percent >= 0, "tracking table must show Percent Complete");
			for (Node node : List.of(fixture.named(), fixture.unassigned())) {
				NormalTask task = (NormalTask) node.getImpl();
				int row = onEdt(() -> sheet.taskNodeToViewRow(node));
				State original = onEdt(() -> state(task));
				Robot robot = window.robot();
				clickCell(robot, sheet, row, percent);
				key(robot, KeyEvent.VK_F2);
				GuiAcceptanceSupport.await(() -> sheet.isEditing() && sheet.getEditorComponent() instanceof JTextComponent field
					&& field.isFocusOwner(), "physical F2 did not focus the progress editor");
				robot.keyPress(KeyEvent.VK_CONTROL);
				key(robot, KeyEvent.VK_A);
				robot.keyRelease(KeyEvent.VK_CONTROL);
				robot.waitForIdle();
				assertEquals(onEdt(() -> ((JTextComponent) sheet.getEditorComponent()).getText()),
					onEdt(() -> ((JTextComponent) sheet.getEditorComponent()).getSelectedText()),
					"physical Ctrl+A must select the existing percentage before replacement");
				key(robot, KeyEvent.VK_5);
				key(robot, KeyEvent.VK_0);
				robot.waitForIdle();
				assertEquals("50", onEdt(() -> ((JTextComponent) sheet.getEditorComponent()).getText()));
				key(robot, KeyEvent.VK_ENTER);
				GuiAcceptanceSupport.await(() -> task.getActualWork(null) == 8L * HOUR, "physical table progress did not commit");
				State fromTable = onEdt(() -> state(task));
				assertEquals(0.5D, fromTable.fraction(), 1e-9D);
				assertEquals(8L * HOUR, fromTable.remaining());
				assertEquals(16L * HOUR, fromTable.work());

				// Observe the edited cell on the desktop; do not click a ribbon or transfer focus
				// between the edit and keyboard history. A correct model alone can hide stale text.
				Point pointer = java.awt.MouseInfo.getPointerInfo().getLocation();
				int half = percentTextWidth(robot, sheet, row, percent);
				historyKey(robot, KeyEvent.VK_Z);
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 0D, "task-table Ctrl+Z did not restore progress");
				assertEquals(original, onEdt(() -> state(task)));
				int zero = percentTextWidth(robot, sheet, row, percent);
				assertTrue(half >= zero + 3, "Ctrl+Z must remove the extra digit in 50% without a click: 50%="
					+ half + " px, 0%=" + zero + " px");
				historyKey(robot, KeyEvent.VK_Y);
				GuiAcceptanceSupport.await(() -> task.getActualWork(null) == 8L * HOUR, "task-table Ctrl+Y did not restore 50%");
				assertEquals(fromTable, onEdt(() -> state(task)));
				int redone = percentTextWidth(robot, sheet, row, percent);
				assertTrue(Math.abs(redone - half) <= 2 && redone >= zero + 3,
					"Ctrl+Y must paint the extra digit again: before=" + half + ", zero=" + zero + ", Redo=" + redone);
				historyKey(robot, KeyEvent.VK_Z);
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 0D, "one more Ctrl+Z must return to zero");
				int undone = percentTextWidth(robot, sheet, row, percent);
				assertTrue(Math.abs(undone - zero) <= 2 && redone >= undone + 3,
					"second Undo must remove that digit again: first zero=" + zero + ", second zero=" + undone);
				assertEquals(pointer, java.awt.MouseInfo.getPointerInfo().getLocation(), "mouse must stay still during keyboard history");
				clickCell(robot, sheet, row, 1);
				clickCommand(window, "RibbonPercentComplete50");
				GuiAcceptanceSupport.await(() -> task.getActualWork(null) == 8L * HOUR, "physical fixed Ribbon command did not commit");
				assertEquals(fromTable, onEdt(() -> state(task)));
				assertEquals(List.of(task.getUniqueId()), window.manager().getLastRibbonCommandResult().affectedTaskIds());

				clickCommand(window, "RibbonTopBarUndo");
				GuiAcceptanceSupport.await(() -> task.getPercentComplete() == 0D, "Ribbon Undo did not restore progress");
				assertEquals(original, onEdt(() -> state(task)));
				clickCommand(window, "RibbonTopBarRedo");
				GuiAcceptanceSupport.await(() -> task.getActualWork(null) == 8L * HOUR, "Ribbon Redo did not restore real progress");
				assertEquals(fromTable, onEdt(() -> state(task)));
			}

			Path file = files.resolve("progress.mpo");
			MpoFileImporter writer = new MpoFileImporter();
			writer.setProject(fixture.project());
			writer.setFileName(file.toString());
			writer.exportFile();
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.setFileName(file.toString());
			reader.importFile();
			assertEquals(2L, reader.getProject().getTasks().stream().filter(NormalTask.class::isInstance)
				.map(NormalTask.class::cast).filter(task -> task.getName().endsWith("progress"))
				.filter(task -> state(task).actual() == 8L * HOUR && state(task).remaining() == 8L * HOUR
					&& state(task).work() == 16L * HOUR).count(), "both actual workloads must survive native reopen");
		}
	}

	@Test
	void robotUndoWarnsAndDoesNotReplayANewerAssignmentSetting() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		Fixture fixture = newFixture();
		NormalTask named = (NormalTask) fixture.named().getImpl();
		NormalTask unassigned = (NormalTask) fixture.unassigned().getImpl();
		boolean oldClient = Environment.isClientSide();
		boolean oldBatch = Environment.isBatchMode();
		// The direct window fixture does not run StartupFactory.
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new SwingAlertPresenter());
		try (var window = GuiProjectWindow.open(fixture.project())) {
			fitDesktop(window);
			SpreadSheet sheet = onEdt(() -> window.manager().getCurrentFrame().getActiveSpreadSheet());
			int first = onEdt(() -> sheet.taskNodeToViewRow(fixture.named()));
			int second = onEdt(() -> sheet.taskNodeToViewRow(fixture.unassigned()));
			Robot robot = window.robot();
			clickCell(robot, sheet, first, 1);
			robot.keyPress(KeyEvent.VK_SHIFT);
			try { clickCell(robot, sheet, second, 1); }
			finally { robot.keyRelease(KeyEvent.VK_SHIFT); }
			assertEquals(2, onEdt(sheet::getSelectedRowCount));
			clickCommand(window, "RibbonPercentComplete50");
			GuiAcceptanceSupport.await(() -> named.getActualWork(null) == 8L * HOUR
				&& unassigned.getActualWork(null) == 8L * HOUR, "both selected tasks must reach actual 50%");
			assertEquals(RibbonCommandResult.Status.CHANGED, window.manager().getLastRibbonCommandResult().status());

			Assignment assignment = (Assignment) named.getAssignments().getFirst();
			// An independently committed assignment edit must stay outside the earlier progress history.
			onEdt(() -> { assignment.setCostRateIndex(1); return null; });
			clickCommand(window, "RibbonTopBarUndo");
			String expected = Messages.getString("Message.progressHistoryKeptNewerEdits");
			GuiAcceptanceSupport.await(() -> dialogWithText(expected) != null, "localized Undo warning did not appear");
			JDialog warning = dialogWithText(expected);
			assertNotNull(warning);
			assertEquals(1, assignment.getCostRateIndex());
			assertEquals(8L * HOUR, named.getActualWork(null));
			assertEquals(0L, unassigned.getActualWork(null));
			key(robot, KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> !warning.isShowing(), "physical dismissal did not close the warning");
			window.activate();
			clickCommand(window, "RibbonTopBarRedo");
			GuiAcceptanceSupport.await(() -> unassigned.getActualWork(null) == 8L * HOUR, "eligible task did not return on Redo");
			assertEquals(1, assignment.getCostRateIndex());
			assertEquals(8L * HOUR, named.getActualWork(null));
		} finally {
			Environment.setClientSide(oldClient);
			Environment.setBatchMode(oldBatch);
		}
	}

	private static void fitDesktop(GuiProjectWindow window) throws Exception {
		onEdt(() -> {
			window.window().setAlwaysOnTop(false);
			window.window().setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
			return null;
		});
		window.activate();
		GuiAcceptanceSupport.awaitLaidOut(window.window(), "main project window did not finish layout");
	}

	private static void historyKey(Robot robot, int keyCode) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		try { key(robot, keyCode); }
		finally { robot.keyRelease(KeyEvent.VK_CONTROL); }
		robot.waitForIdle();
	}

	private static int percentTextWidth(Robot robot, SpreadSheet sheet, int row, int column) throws Exception {
		robot.waitForIdle();
		Rectangle screen = onEdt(() -> {
			Rectangle cell = sheet.getCellRect(row, column, false);
			cell.grow(-3, -2); // exclude both borders and the keyboard focus outline
			assertTrue(sheet.getVisibleRect().contains(cell), "progress text must be fully visible");
			Point origin = sheet.getLocationOnScreen();
			cell.translate(origin.x, origin.y);
			return cell;
		});
		var image = robot.createScreenCapture(screen);
		// Font antialiasing and cell focus can move glyphs horizontally by two pixels.
		// Measure their horizontal extent, not their absolute position or exact subpixel ink.
		int left = screen.width;
		int right = -1;
		for (int y = 0; y < screen.height; y++) for (int x = 0; x < screen.width; x++) {
			int rgb = image.getRGB(x, y);
			if (((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255) < 384) {
				left = Math.min(left, x);
				right = Math.max(right, x);
			}
		}
		assertTrue(right >= left, "the rendered percent must contain text");
		return right - left + 1;
	}

	private static void clickCommand(GuiProjectWindow window, String command) throws Exception {
		Robot robot = window.robot();
		var button = RibbonGuiSupport.findVisibleOrExpand(robot, window.window(), command);
		GuiAcceptanceSupport.await(button::isEnabled, "command is disabled: " + command);
		WindowAcceptanceAssertions.clickComponent(robot, button);
	}

	private static void clickCell(Robot robot, SpreadSheet sheet, int row, int column) throws Exception {
		assertTrue(row >= 0, "fixture row is off the sheet projection");
		Point point = onEdt(() -> {
			Rectangle cell = sheet.getCellRect(row, column, true);
			sheet.scrollRectToVisible(cell);
			Rectangle visible = cell.intersection(sheet.getVisibleRect());
			assertTrue(visible.width > 4 && visible.height > 4, "fixture cell is not visible");
			Point origin = sheet.getLocationOnScreen();
			return new Point(origin.x + visible.x + visible.width / 2, origin.y + visible.y + visible.height / 2);
		});
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static JDialog dialogWithText(String text) {
		for (Window window : Window.getWindows())
			if (window instanceof JDialog dialog && dialog.isShowing() && containsText(dialog, text)) return dialog;
		return null;
	}

	private static boolean containsText(Container container, String text) {
		for (Component child : container.getComponents()) {
			if (child instanceof JOptionPane pane && text.equals(pane.getMessage())) return true;
			if (child instanceof Container nested && containsText(nested, text)) return true;
		}
		return false;
	}

	private static Fixture newFixture() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("progress GUI", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStartDate(DateTime.calendarInstance(2030, Calendar.MARCH, 11).getTimeInMillis());
		Node named = addTask(project, "Named progress");
		Node unassigned = addTask(project, "Unassigned progress");
		AssignmentService.getInstance().newAssignment((NormalTask) named.getImpl(), pool.createScriptedResource(),
			1D, 0L, TaskPercentProgressGuiAcceptanceTest.class);
		project.recalculate();
		return new Fixture(project, named, unassigned);
	}

	private static Node addTask(Project project, String name) {
		Node node = project.createLocalTaskNode(null);
		NormalTask task = (NormalTask) node.getImpl();
		task.setName(name);
		task.setDuration(16L * HOUR);
		return node;
	}

	private static State state(NormalTask task) {
		Assignment assignment = (Assignment) task.getAssignments().getFirst();
		return new State(task.getPercentComplete(), assignment.getPercentComplete(), task.getActualStart(),
			assignment.getActualStart(), task.getStop(), assignment.getStop(), Duration.millis(task.getActualDuration()),
			assignment.getActualWork(null), assignment.getRemainingWork(), assignment.getWork(null));
	}

	private static void key(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
	}

	private static <T> T onEdt(Callable<T> action) throws Exception {
		FutureTask<T> task = new FutureTask<>(action);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}

	private record Fixture(Project project, Node named, Node unassigned) { }
	private record State(double fraction, double assignmentFraction, long start, long assignmentStart, long stop,
			long assignmentStop, long actualDuration, long actual, long remaining, long work) { }
}
