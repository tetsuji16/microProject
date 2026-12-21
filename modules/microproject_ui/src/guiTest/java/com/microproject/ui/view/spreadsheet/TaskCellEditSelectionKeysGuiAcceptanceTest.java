/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.Callable;

import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Selection keys pressed while a task-table cell is being edited act on the text in the
 * editor, with real key events (#2873).  The table selection and the active cell stay put,
 * and the edit continues.
 */
class TaskCellEditSelectionKeysGuiAcceptanceTest {
	private static final String TEXT = "Alpha beta gamma";
	private GuiProjectWindow appWindow;

	@AfterEach
	void closeWindow() throws Exception {
		if (appWindow != null) {
			appWindow.close();
			appWindow = null;
		}
	}

	@Test
	void selectionKeysWhileEditingSelectEditorTextAndLeaveTheTableAlone() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture();
		appWindow = fixture.window;
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		fixture.window.activate();
		int column = findColumn(fixture.sheet, "Field.name");
		clickCell(robot, fixture, fixture.taskRow, column);
		GuiAcceptanceSupport.await(() -> fixture.sheet.isFocusOwner(), "spreadsheet did not receive focus");

		pressKey(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(fixture.sheet::isEditing, "F2 must start editing");
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			JTextComponent text = editorText(fixture);
			return text != null && text.isFocusOwner();
		}), "editor text did not receive focus");
		settleEdt();
		int[] rows = onEdt(() -> fixture.sheet.getSelectedRows());
		int[] columns = onEdt(() -> fixture.sheet.getSelectedColumns());
		int activeRow = onEdt(() -> fixture.sheet.getSelection().getActiveRow());
		int activeColumn = onEdt(() -> fixture.sheet.getSelection().getActiveColumn());
		int length = TEXT.length();
		assertEquals(TEXT, onEdt(() -> editorText(fixture).getText()), "the editor holds the task name");

		// Shift+Home: from the caret (end) to the start of the input.
		press(robot, KeyEvent.VK_HOME, true, false);
		assertSelection(fixture, "Shift+Home", 0, length);
		assertTableUntouched(fixture, rows, columns, activeRow, activeColumn, "Shift+Home");

		// Home clears the selection at the start; Shift+Right and Shift+Left extend and shrink by one character.
		press(robot, KeyEvent.VK_HOME, false, false);
		press(robot, KeyEvent.VK_RIGHT, true, false);
		press(robot, KeyEvent.VK_RIGHT, true, false);
		assertSelection(fixture, "Shift+Right x2", 0, 2);
		press(robot, KeyEvent.VK_LEFT, true, false);
		assertSelection(fixture, "Shift+Left", 0, 1);
		assertTableUntouched(fixture, rows, columns, activeRow, activeColumn, "Shift+Left/Right");

		// Ctrl+Shift+Right extends by one word; Ctrl+Shift+Left shrinks it back.
		press(robot, KeyEvent.VK_HOME, false, false);
		press(robot, KeyEvent.VK_RIGHT, true, true);
		assertSelection(fixture, "Ctrl+Shift+Right", 0, "Alpha ".length());
		press(robot, KeyEvent.VK_LEFT, true, true);
		assertSelection(fixture, "Ctrl+Shift+Left", 0, 0);
		assertTableUntouched(fixture, rows, columns, activeRow, activeColumn, "Ctrl+Shift+Left/Right");

		// Shift+End and Ctrl+Shift+End/Home on a one-line input.
		press(robot, KeyEvent.VK_HOME, false, false);
		press(robot, KeyEvent.VK_END, true, false);
		assertSelection(fixture, "Shift+End", 0, length);
		press(robot, KeyEvent.VK_END, false, false);
		press(robot, KeyEvent.VK_HOME, true, true);
		assertSelection(fixture, "Ctrl+Shift+Home", 0, length);
		press(robot, KeyEvent.VK_HOME, false, false);
		press(robot, KeyEvent.VK_END, true, true);
		assertSelection(fixture, "Ctrl+Shift+End", 0, length);
		assertTableUntouched(fixture, rows, columns, activeRow, activeColumn, "Shift/Ctrl+Shift+Home/End");
		// Ctrl+Home / Ctrl+End without Shift move the caret to the start / end of the input (#2884).
		press(robot, KeyEvent.VK_HOME, false, true);
		assertSelection(fixture, "Ctrl+Home", 0, 0);
		press(robot, KeyEvent.VK_END, false, true);
		assertSelection(fixture, "Ctrl+End", length, length);
		assertTableUntouched(fixture, rows, columns, activeRow, activeColumn, "Ctrl+Home/End");
		assertEquals(TEXT, onEdt(() -> editorText(fixture).getText()), "selection keys must not change the text");
	}

	private static void assertSelection(Fixture fixture, String key, int start, int end) throws Exception {
		settleEdt();
		assertTrue(onEdt(fixture.sheet::isEditing), key + ": the edit must continue; focus owner="
			+ onEdt(() -> String.valueOf(java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()))
			+ " row=" + onEdt(() -> fixture.sheet.getSelectedRow()) + " col=" + onEdt(() -> fixture.sheet.getSelectedColumn())
			+ " rows=" + onEdt(() -> java.util.Arrays.toString(fixture.sheet.getSelectedRows())));
		int[] sel = selection(fixture);
		assertEquals(start, sel[0], key + ": selection start");
		assertEquals(end, sel[1], key + ": selection end");
	}

	private static void assertTableUntouched(Fixture fixture, int[] rows, int[] columns, int activeRow, int activeColumn, String key) {
		assertTrue(onEdt(fixture.sheet::isEditing), key + ": the edit must continue");
		assertEquals(fixture.taskRow, (int) onEdt(fixture.sheet::getEditingRow), key + ": editing row");
		assertArrayEquals(rows, onEdt(() -> fixture.sheet.getSelectedRows()), key + ": selected rows");
		assertArrayEquals(columns, onEdt(() -> fixture.sheet.getSelectedColumns()), key + ": selected columns");
		assertEquals(activeRow, (int) onEdt(() -> fixture.sheet.getSelection().getActiveRow()), key + ": active row");
		assertEquals(activeColumn, (int) onEdt(() -> fixture.sheet.getSelection().getActiveColumn()), key + ": active column");
	}

	private static int[] selection(Fixture fixture) {
		return onEdt(() -> {
			JTextComponent text = editorText(fixture);
			return new int[] { text.getSelectionStart(), text.getSelectionEnd() };
		});
	}

	/** Presses a key with optional Shift and Ctrl held, through the real keyboard. */
	private static void press(Robot robot, int keyCode, boolean shift, boolean ctrl) {
		if (ctrl) robot.keyPress(KeyEvent.VK_CONTROL);
		if (shift) robot.keyPress(KeyEvent.VK_SHIFT);
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
		if (shift) robot.keyRelease(KeyEvent.VK_SHIFT);
		if (ctrl) robot.keyRelease(KeyEvent.VK_CONTROL);
	}

	private static void pressKey(Robot robot, int keyCode) {
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
	}

	private static void settleEdt() throws Exception {
		for (int i = 0; i < 6; i++) {
			SwingUtilities.invokeAndWait(() -> { });
			Thread.sleep(40);
		}
	}

	private static <T> T onEdt(Callable<T> action) {
		try {
			final Object[] result = new Object[1];
			SwingUtilities.invokeAndWait(() -> {
				try {
					result[0] = action.call();
				} catch (Exception e) {
					throw new IllegalStateException(e);
				}
			});
			@SuppressWarnings("unchecked") T value = (T) result[0];
			return value;
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static JTextComponent editorText(Fixture fixture) {
		Component editor = fixture.sheet.getEditorComponent();
		if (editor instanceof NameCellComponent name)
			return (JTextComponent) name.getTextComponent();
		if (editor instanceof JTextComponent text)
			return text;
		return null;
	}

	private static void clickCell(Robot robot, Fixture fixture, int row, int column) throws Exception {
		final Rectangle[] cell = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			fixture.sheet.changeSelection(row, column, false, false);
			Rectangle bounds = fixture.sheet.getCellRect(row, column, true);
			Point location = fixture.sheet.getLocationOnScreen();
			cell[0] = new Rectangle(location.x + bounds.x, location.y + bounds.y, bounds.width, bounds.height);
		});
		robot.mouseMove(cell[0].x + cell[0].width / 2, cell[0].y + cell[0].height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static Fixture createFixture() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = com.microproject.model.resource.ResourcePoolFactory.getInstance().createResourcePool("Untitled 1", undoController);
		resourcePool.setLocal(true);
		Project project = Project.createProject(resourcePool, undoController);
		undoController.setDataFactory(project);
		project.setName("Untitled 1");
		project.setMaster(true);
		project.setInitialized(true);
		((com.microproject.node.model.DefaultNodeModel) project.getTaskOutline()).setDataFactory(project);
		NormalTask task = project.createScriptedTask();
		task.setName(TEXT);
		NormalTask otherTask = project.createScriptedTask();
		otherTask.setName("Other task");
		GuiProjectWindow window = GuiProjectWindow.open(project);
		SpreadSheet sheet = window.manager().getCurrentFrame().getActiveSpreadSheet();
		GuiAcceptanceSupport.await(() -> sheet.isShowing() && sheet.getWidth() > 0, "task sheet did not show");
		return new Fixture(window, sheet, rowOfName(sheet, TEXT));
	}

	private static int rowOfName(SpreadSheet sheet, String name) {
		int nameColumn = findColumn(sheet, "Field.name");
		for (int row = 0; row < sheet.getRowCount(); row++) {
			if (String.valueOf(sheet.getValueAt(row, nameColumn)).contains(name))
				return row;
		}
		throw new AssertionError("task row not found in the visible rows: " + name);
	}

	private static int findColumn(SpreadSheet sheet, String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int modelColumn = 0; modelColumn < model.getColumnCount(); modelColumn++) {
			Field field = model.getFieldInColumn(modelColumn);
			if (field != null && fieldId.equals(field.getId()))
				return sheet.convertColumnIndexToView(modelColumn);
		}
		throw new IllegalArgumentException("Missing column " + fieldId);
	}

	private record Fixture(GuiProjectWindow window, SpreadSheet sheet, int taskRow) { }
}
