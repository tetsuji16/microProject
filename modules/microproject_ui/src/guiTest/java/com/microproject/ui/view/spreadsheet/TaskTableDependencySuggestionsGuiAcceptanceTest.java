/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import com.microproject.ui.view.spreadsheet.editor.DependencySuggestionSupport;
import com.microproject.undo.DataFactoryUndoController;

/**
 * The predecessor cell offers same-document tasks by name, ID or WBS with real keys: the list never
 * writes the model, only the next ordinary commit does, and that commit is one Undo step.
 */
class TaskTableDependencySuggestionsGuiAcceptanceTest {
	private GuiProjectWindow appWindow;

	@AfterEach
	void closeWindow() throws Exception {
		if (appWindow != null) {
			appWindow.close();
			appWindow = null;
		}
	}

	@Test
	void sameNamedTasksAreToldApartByWbsAndOnlyTheChosenOneIsLinkedAtCommit() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture f = createFixture();
		appWindow = f.window;
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		f.window.activate();
		int column = findColumn(f.sheet, "Field.predecessors");
		clickCell(robot, f, f.followerRow, column);
		GuiAcceptanceSupport.await(() -> f.sheet.isFocusOwner(), "spreadsheet did not receive focus");
		long revision = onEdt(() -> f.project.getMutationState().revision());

		press(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> onEdt(() -> f.sheet.isEditing() && editorText(f) != null && editorText(f).isFocusOwner()),
			"F2 must start editing with focus in the editor");
		for (int key : new int[] { KeyEvent.VK_D, KeyEvent.VK_E, KeyEvent.VK_S, KeyEvent.VK_I, KeyEvent.VK_G, KeyEvent.VK_N })
			press(robot, key);
		GuiAcceptanceSupport.await(() -> onEdt(() -> support(f).isOpen() && support(f).isPopupVisible()), "the candidate list must be visible");
		assertEquals(2, onEdt(() -> support(f).candidates().size()), "both same-named tasks are listed");
		assertNotEquals(onEdt(() -> support(f).candidates().get(0).wbs()), onEdt(() -> support(f).candidates().get(1).wbs()));

		press(robot, KeyEvent.VK_DOWN);
		press(robot, KeyEvent.VK_DOWN);
		settleEdt();
		assertEquals(1, (int) onEdt(() -> support(f).selectedIndex()));
		assertEquals(f.followerRow, (int) onEdt(() -> f.sheet.getSelectedRow()), "list navigation does not change the selected task");
		assertEquals("design", onEdt(() -> editorText(f).getText()));

		press(robot, KeyEvent.VK_ENTER); // adopts the selected candidate only
		settleEdt();
		assertTrue(onEdt(() -> f.sheet.isEditing()), "adopting a candidate does not commit the cell");
		assertEquals(Long.toString(f.second.getId()), onEdt(() -> editorText(f).getText()));
		assertNull(onEdt(() -> f.second.getSuccessorList().findRight(f.follower)), "the model is unchanged before the cell commit");
		assertEquals(revision, (long) onEdt(() -> f.project.getMutationState().revision()));

		press(robot, KeyEvent.VK_ENTER); // ordinary cell commit
		GuiAcceptanceSupport.await(() -> !f.sheet.isEditing(), "Enter must commit the cell");
		settleEdt();
		assertNotNull(onEdt(() -> f.second.getSuccessorList().findRight(f.follower)));
		assertNull(onEdt(() -> f.first.getSuccessorList().findRight(f.follower)));

		onEdt(() -> { f.undo.undo(); return null; });
		assertNull(onEdt(() -> f.second.getSuccessorList().findRight(f.follower)), "one Undo removes the link");
		assertFalse(onEdt(() -> f.undo.canUndo()), "a committed cell is one Undo step");
		onEdt(() -> { f.undo.redo(); return null; });
		assertNotNull(onEdt(() -> f.second.getSuccessorList().findRight(f.follower)));
	}

	@Test
	void escapeClosesTheListFirstAndASecondEscapeCancelsTheEditWithoutChangingTheModel() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture f = createFixture();
		appWindow = f.window;
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		f.window.activate();
		int column = findColumn(f.sheet, "Field.predecessors");
		clickCell(robot, f, f.followerRow, column);
		GuiAcceptanceSupport.await(() -> f.sheet.isFocusOwner(), "spreadsheet did not receive focus");
		long revision = onEdt(() -> f.project.getMutationState().revision());
		press(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> onEdt(() -> f.sheet.isEditing() && editorText(f) != null && editorText(f).isFocusOwner()),
			"F2 must start editing with focus in the editor");
		press(robot, KeyEvent.VK_D);
		press(robot, KeyEvent.VK_E);
		GuiAcceptanceSupport.await(() -> onEdt(() -> support(f).isOpen() && support(f).isPopupVisible()), "the candidate list must be visible");

		press(robot, KeyEvent.VK_ESCAPE);
		settleEdt();
		assertFalse(onEdt(() -> support(f).isOpen()), "the first Esc closes the list");
		assertTrue(onEdt(() -> f.sheet.isEditing()), "the first Esc keeps the cell in edit");
		press(robot, KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !f.sheet.isEditing(), "the second Esc cancels the edit");
		settleEdt();
		assertEquals(revision, (long) onEdt(() -> f.project.getMutationState().revision()));
		assertFalse(onEdt(() -> f.undo.canUndo()));
	}

	private static void assertNotEquals(Object left, Object right) {
		org.junit.jupiter.api.Assertions.assertNotEquals(left, right);
	}

	private static DependencySuggestionSupport support(Fixture f) {
		return DependencySuggestionSupport.of((javax.swing.JTextField) editorText(f));
	}

	private static JTextComponent editorText(Fixture f) {
		var editor = f.sheet.getEditorComponent();
		if (editor instanceof JTextComponent text) return text;
		return null;
	}

	private static void press(Robot robot, int keyCode) {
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

	private static void clickCell(Robot robot, Fixture f, int row, int column) throws Exception {
		final Rectangle[] cell = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			f.sheet.changeSelection(row, column, false, false);
			Rectangle bounds = f.sheet.getCellRect(row, column, true);
			Point location = f.sheet.getLocationOnScreen();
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
		NormalTask first = project.createScriptedTask();
		first.setName("Design");
		NormalTask second = project.createScriptedTask();
		second.setName("Design");
		first.setWbs("1.1");
		second.setWbs("2.4");
		NormalTask follower = project.createScriptedTask();
		follower.setName("Follower");
		GuiProjectWindow window = GuiProjectWindow.open(project);
		SpreadSheet sheet = window.manager().getCurrentFrame().getActiveSpreadSheet();
		GuiAcceptanceSupport.await(() -> sheet.isShowing() && sheet.getWidth() > 0, "task sheet did not show");
		undoController.clear();
		return new Fixture(window, sheet, project, undoController, first, second, follower, rowOfName(sheet, "Follower"));
	}

	private static int rowOfName(SpreadSheet sheet, String name) {
		int nameColumn = findColumn(sheet, "Field.name");
		for (int row = 0; row < sheet.getRowCount(); row++)
			if (String.valueOf(sheet.getValueAt(row, nameColumn)).contains(name)) return row;
		throw new AssertionError("task row not found in the visible rows: " + name);
	}

	private static int findColumn(SpreadSheet sheet, String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int modelColumn = 0; modelColumn < model.getColumnCount(); modelColumn++) {
			Field field = model.getFieldInColumn(modelColumn);
			if (field != null && fieldId.equals(field.getId())) return sheet.convertColumnIndexToView(modelColumn);
		}
		throw new IllegalArgumentException("Missing column " + fieldId);
	}

	private record Fixture(GuiProjectWindow window, SpreadSheet sheet, Project project, DataFactoryUndoController undo,
		NormalTask first, NormalTask second, NormalTask follower, int followerRow) { }
}
