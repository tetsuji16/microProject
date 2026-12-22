/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import javax.swing.JComboBox;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.options.GeneralOption;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.dialog.FindDialog;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Task-table keys and clicks that Microsoft documents (support.microsoft.com "Keyboard shortcuts
 * for Project", "Select and edit in a sheet view"; "Create and work with subtasks and summary
 * tasks") pressed through the real keyboard and mouse (#2692).  Each test drives one row of
 * docs/task-table-gantt-operation-spec.md.
 */
class TaskTableMicrosoftKeysGuiAcceptanceTest {
	private static final String[] NAMES = { "Alpha", "Bravo", "Charlie", "Delta" };
	private GuiProjectWindow appWindow;
	private boolean confirmDeletes;

	@BeforeEach
	void rememberOptions() {
		confirmDeletes = GeneralOption.getInstance().isConfirmDeletes();
		// The row delete asks for a confirmation unless this option is off; the key route is under test, not the prompt.
		GeneralOption.getInstance().setConfirmDeletes(false);
	}

	@AfterEach
	void closeWindow() throws Exception {
		GeneralOption.getInstance().setConfirmDeletes(confirmDeletes);
		for (Window window : Window.getWindows())
			if (window instanceof FindDialog && window.isShowing())
				onEdt(() -> { window.dispose(); return null; });
		if (appWindow != null) {
			appWindow.close();
			appWindow = null;
		}
	}

	@Test
	void shiftSpaceCtrlSpaceAndCtrlShiftSpaceSelectRowColumnAndEverything() throws Exception {
		Fixture f = open(false);
		Robot robot = f.robot;
		int column = findColumn(f.sheet, "Field.name");
		int rows = onEdt(f.sheet::getRowCount);
		int columns = onEdt(f.sheet::getColumnCount);
		clickCell(robot, f, 1, column);

		chord(robot, KeyEvent.VK_SPACE, KeyEvent.VK_SHIFT);
		settle();
		assertArrayEquals(new int[] { 1 }, onEdt(f.sheet::getSelectedRows), "Shift+Space selects the active row only");
		assertEquals(columns, onEdt(() -> f.sheet.getSelectedColumns().length), "Shift+Space selects every column of the row");

		clickCell(robot, f, 1, column);
		chord(robot, KeyEvent.VK_SPACE, KeyEvent.VK_CONTROL);
		settle();
		assertArrayEquals(new int[] { column }, onEdt(f.sheet::getSelectedColumns), "Ctrl+Space selects the active column only");
		assertEquals(rows, onEdt(() -> f.sheet.getSelectedRows().length), "Ctrl+Space selects every row of the column");

		clickCell(robot, f, 1, column);
		chord(robot, KeyEvent.VK_SPACE, KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT);
		settle();
		assertEquals(NAMES.length, onEdt(() -> f.sheet.getSelectedRows().length), "Ctrl+Shift+Space selects all tasks");
		assertEquals(columns, onEdt(() -> f.sheet.getSelectedColumns().length), "Ctrl+Shift+Space selects all columns");
	}

	@Test
	void ctrlClickAddsAndRemovesSingleRowsFromTheSelection() throws Exception {
		Fixture f = open(false);
		int column = findColumn(f.sheet, "Field.name");
		clickCell(f.robot, f, 0, column);
		clickCell(f.robot, f, 2, column, KeyEvent.VK_CONTROL);
		settle();
		assertArrayEquals(new int[] { 0, 2 }, onEdt(f.sheet::getSelectedRows), "Ctrl+click adds the clicked row");
		clickCell(f.robot, f, 3, column, KeyEvent.VK_CONTROL);
		settle();
		assertArrayEquals(new int[] { 0, 2, 3 }, onEdt(f.sheet::getSelectedRows), "a second Ctrl+click adds another row");
		clickCell(f.robot, f, 2, column, KeyEvent.VK_CONTROL);
		settle();
		assertArrayEquals(new int[] { 0, 3 }, onEdt(f.sheet::getSelectedRows), "Ctrl+click on a selected row removes it");
	}

	@Test
	void ctrlMinusOnTheNumpadAndTheTopRowDeleteTheSelectedRowAndUndoRestoresIt() throws Exception {
		Fixture f = open(false);
		int column = findColumn(f.sheet, "Field.name");
		clickCell(f.robot, f, 1, column);
		chord(f.robot, KeyEvent.VK_SUBTRACT, KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> !names(f).contains("Bravo"), "Ctrl+numpad minus must delete the row of the selected cell");
		assertEquals(List.of("Alpha", "Charlie", "Delta"), names(f), "only the selected row is deleted");
		clickCell(f.robot, f, 0, column);
		chord(f.robot, KeyEvent.VK_MINUS, KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> !names(f).contains("Alpha"), "Ctrl+top-row minus must delete the row as well");
		assertEquals(List.of("Charlie", "Delta"), names(f));
		chord(f.robot, KeyEvent.VK_Z, KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> names(f).contains("Alpha"), "one Undo must bring the deleted row back");
	}

	@Test
	void ctrlMinusWhileEditingACellKeepsTheRowAndTheEdit() throws Exception {
		Fixture f = open(false);
		int column = findColumn(f.sheet, "Field.name");
		clickCell(f.robot, f, 1, column);
		pressKey(f.robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(f.sheet::isEditing, "F2 must start editing");
		settle();
		chord(f.robot, KeyEvent.VK_SUBTRACT, KeyEvent.VK_CONTROL);
		chord(f.robot, KeyEvent.VK_MINUS, KeyEvent.VK_CONTROL);
		settle();
		assertEquals(List.of("Alpha", "Bravo", "Charlie", "Delta"), names(f), "no row is deleted while a cell is edited");
		assertTrue(onEdt(f.sheet::isEditing), "the edit continues");
	}

	@Test
	void ctrlDFillsTheFirstSelectedCellDownTheSelection() throws Exception {
		Fixture f = open(false);
		int column = findColumn(f.sheet, "Field.name");
		clickCell(f.robot, f, 0, column);
		chord(f.robot, KeyEvent.VK_DOWN, KeyEvent.VK_SHIFT);
		chord(f.robot, KeyEvent.VK_DOWN, KeyEvent.VK_SHIFT);
		settle();
		assertArrayEquals(new int[] { 0, 1, 2 }, onEdt(f.sheet::getSelectedRows), "Shift+Down extends the range to three rows");
		chord(f.robot, KeyEvent.VK_D, KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> names(f).equals(List.of("Alpha", "Alpha", "Alpha", "Delta")),
			"Ctrl+D must copy the top cell into the rest of the selection; names=" + names(f));
	}

	@Test
	void f5OpensGoToAndShiftF5AndCtrlFOpenFind() throws Exception {
		Fixture f = open(false);
		int column = findColumn(f.sheet, "Field.name");
		clickCell(f.robot, f, 0, column);

		pressKey(f.robot, KeyEvent.VK_F5);
		FindDialog goTo = awaitFindDialog();
		assertEquals("Field.id", searchedFieldId(goTo), "F5 is Go To, which searches the task ID");
		closeFindDialog(goTo);

		clickCell(f.robot, f, 0, column);
		chord(f.robot, KeyEvent.VK_F5, KeyEvent.VK_SHIFT);
		FindDialog shiftF5 = awaitFindDialog();
		assertFalse(onEdt(shiftF5::isReplaceMode), "Shift+F5 opens plain Find");
		assertEquals("Field.name", searchedFieldId(shiftF5), "Shift+F5 searches the field of the active column");
		closeFindDialog(shiftF5);

		clickCell(f.robot, f, 0, column);
		chord(f.robot, KeyEvent.VK_F, KeyEvent.VK_CONTROL);
		FindDialog ctrlF = awaitFindDialog();
		assertFalse(onEdt(ctrlF::isReplaceMode), "Ctrl+F opens plain Find");
		assertEquals("Field.name", searchedFieldId(ctrlF), "Ctrl+F searches the field of the active column");
	}

	@Test
	void ctrlF2LinksTheSelectedTasksAndCtrlShiftF2UnlinksThem() throws Exception {
		Fixture f = open(false);
		int column = findColumn(f.sheet, "Field.name");
		clickCell(f.robot, f, 0, column);
		chord(f.robot, KeyEvent.VK_DOWN, KeyEvent.VK_SHIFT);
		settle();
		chord(f.robot, KeyEvent.VK_F2, KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> f.tasks.get(1).getPredecessorList().size() == 1,
			"Ctrl+F2 must link the selected tasks in order");
		assertEquals(f.tasks.get(0), ((com.microproject.model.dependency.Dependency) f.tasks.get(1).getPredecessorList().iterator().next())
			.getPredecessor(), "the first selected task becomes the predecessor");
		assertEquals(0, f.tasks.get(2).getPredecessorList().size(), "an unselected task gets no link");
		clickCell(f.robot, f, 0, column);
		chord(f.robot, KeyEvent.VK_DOWN, KeyEvent.VK_SHIFT);
		settle();
		chord(f.robot, KeyEvent.VK_F2, KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> f.tasks.get(1).getPredecessorList().isEmpty(), "Ctrl+Shift+F2 must remove the link");
	}

	@Test
	void outlineIconClickCollapsesAndExpandsTheSummaryTask() throws Exception {
		Fixture f = open(true);
		// Rows: Summary (Alpha), Bravo, Charlie (children), Delta.
		assertEquals(List.of("Alpha", "Bravo", "Charlie", "Delta"), names(f), "the summary starts expanded");
		clickOutlineIcon(f, 0);
		GuiAcceptanceSupport.await(() -> names(f).equals(List.of("Alpha", "Delta")),
			"clicking the icon left of the summary name must hide its subtasks; names=" + names(f));
		clickOutlineIcon(f, 0);
		GuiAcceptanceSupport.await(() -> names(f).equals(List.of("Alpha", "Bravo", "Charlie", "Delta")),
			"clicking the icon again must show the subtasks; names=" + names(f));
	}

	private static List<String> names(Fixture f) {
		return onEdt(() -> {
			List<String> result = new ArrayList<>();
			int nameColumn = findColumn(f.sheet, "Field.name");
			for (int row = 0; row < f.sheet.getRowCount(); row++) {
				String value = String.valueOf(f.sheet.getValueAt(row, nameColumn)).trim();
				if (!value.isEmpty() && !"null".equals(value))
					result.add(value);
			}
			return result;
		});
	}

	private static FindDialog awaitFindDialog() throws Exception {
		GuiAcceptanceSupport.await(() -> findShowing() != null, "the Find / Go To dialog did not open");
		return findShowing();
	}

	private static FindDialog findShowing() {
		for (Window window : Window.getWindows())
			if (window instanceof FindDialog dialog && dialog.isShowing())
				return dialog;
		return null;
	}

	private static String searchedFieldId(FindDialog dialog) {
		return onEdt(() -> {
			JComboBox<?> combo = findCombo(dialog);
			return combo == null || !(combo.getSelectedItem() instanceof Field field) ? null : field.getId();
		});
	}

	private static JComboBox<?> findCombo(java.awt.Container container) {
		for (java.awt.Component child : container.getComponents()) {
			if (child instanceof JComboBox<?> combo && combo.getItemCount() > 0 && combo.getItemAt(0) instanceof Field)
				return combo;
			if (child instanceof java.awt.Container nested) {
				JComboBox<?> found = findCombo(nested);
				if (found != null)
					return found;
			}
		}
		return null;
	}

	private static void closeFindDialog(FindDialog dialog) throws Exception {
		onEdt(() -> { dialog.dispose(); return null; });
		GuiAcceptanceSupport.await(() -> findShowing() == null, "the Find dialog did not close");
	}

	/** Holds the modifiers (in order), taps the key, then releases everything. */
	private static void chord(Robot robot, int keyCode, int... modifiers) {
		for (int modifier : modifiers)
			robot.keyPress(modifier);
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
		for (int i = modifiers.length - 1; i >= 0; i--)
			robot.keyRelease(modifiers[i]);
	}

	private static void pressKey(Robot robot, int keyCode) {
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
	}

	private static void settle() throws Exception {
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

	private static void clickCell(Robot robot, Fixture f, int row, int column, int... heldKeys) throws Exception {
		Point target = onEdt(() -> {
			Rectangle bounds = f.sheet.getCellRect(row, column, true);
			Point location = f.sheet.getLocationOnScreen();
			// Right of the outline icon and indent, inside the text, so the click selects instead of toggling.
			return new Point(location.x + bounds.x + bounds.width - 6, location.y + bounds.y + bounds.height / 2);
		});
		robot.mouseMove(target.x, target.y);
		for (int key : heldKeys)
			robot.keyPress(key);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		for (int i = heldKeys.length - 1; i >= 0; i--)
			robot.keyRelease(heldKeys[i]);
		robot.waitForIdle();
		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
	}

	private static void clickOutlineIcon(Fixture f, int row) throws Exception {
		Point target = onEdt(() -> {
			SpreadSheetModel model = (SpreadSheetModel) f.sheet.getModel();
			Rectangle cell = f.sheet.getCellRect(row, findColumn(f.sheet, "Field.name"), false);
			GraphicNode node = model.getNode(row);
			NameCellComponent reference = NameCellComponent.getInstance();
			reference.setSize(new Dimension(cell.width, cell.height));
			reference.setLevel(model.getCache().getLevel(node));
			reference.doLayout();
			Rectangle icon = reference.getIconLabel().getBounds();
			Point origin = f.sheet.getLocationOnScreen();
			Point screen = new Point(origin.x + cell.x + icon.x + icon.width / 2, origin.y + cell.y + cell.height / 2);
			assertTrue(NameCellComponent.isOnIcon(new Point(screen.x - origin.x - cell.x, cell.height / 2),
				cell.getSize(), model.getCache().getLevel(node)), "the target point must be on the outline icon");
			return screen;
		});
		f.robot.mouseMove(target.x, target.y);
		f.robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		f.robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		f.robot.waitForIdle();
		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(f.robot);
	}

	private Fixture open(boolean withSummary) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = com.microproject.model.resource.ResourcePoolFactory.getInstance().createResourcePool("Untitled 1", undoController);
		resourcePool.setLocal(true);
		Project project = Project.createProject(resourcePool, undoController);
		undoController.setDataFactory(project);
		project.setName("Untitled 1");
		project.setMaster(true);
		project.setInitialized(true);
		((com.microproject.node.model.DefaultNodeModel) project.getTaskOutline()).setDataFactory(project);
		List<NormalTask> tasks = new ArrayList<>();
		for (String name : NAMES) {
			NormalTask task = project.createScriptedTask();
			task.setName(name);
			tasks.add(task);
		}
		if (withSummary) {
			NodeModel model = project.getTaskModel();
			model.indent(List.of((Node) model.search(tasks.get(1))), 1, NodeModel.EVENT);
			model.indent(List.of((Node) model.search(tasks.get(2))), 1, NodeModel.EVENT);
		}
		project.recalculate();
		undoController.clear();
		appWindow = GuiProjectWindow.open(project);
		SpreadSheet sheet = appWindow.manager().getCurrentFrame().getActiveSpreadSheet();
		GuiAcceptanceSupport.await(() -> sheet.isShowing() && sheet.getWidth() > 0, "task sheet did not show");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		appWindow.activate();
		return new Fixture(sheet, robot, tasks);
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

	private record Fixture(SpreadSheet sheet, Robot robot, List<NormalTask> tasks) { }
}
