/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.time.LocalDate;
import java.util.concurrent.Callable;

import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** F2 on a task-table cell places the caret at the end of the text with nothing selected, every time. */
class TaskF2DateTailEditGuiAcceptanceTest {
	private JFrame frame;

	@AfterEach
	void closeWindow() throws Exception {
		if (frame != null) {
			SwingUtilities.invokeAndWait(() -> {
				frame.dispose();
				frame = null;
			});
		}
	}

	@ParameterizedTest(name = "F2 edits only the day of [{0}]")
	@ValueSource(strings = { "Field.start", "Field.finish" })
	void f2EditsOnlyTheLastPartOfTheDate(String fieldId) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		System.out.println("TEST TZ " + java.util.TimeZone.getDefault().getID());
		Fixture fixture = createFixture();
		showFixture(fixture);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		activateWindow(fixture);
		int column = findColumn(fixture.sheet, fieldId);
		clickCell(robot, fixture, fixture.taskRow, column);
		GuiAcceptanceSupport.await(() -> fixture.sheet.isFocusOwner(), "spreadsheet did not receive focus");

		// Round 1: 2026/11/1 -> F2, Backspace, "30", Enter.  Round 2 (same cell): F2, Backspace x2, "26", Enter.
		editTail(robot, fixture, fieldId, column, 1, new int[] { KeyEvent.VK_3, KeyEvent.VK_0 }, LocalDate.of(2026, 11, 30), true);
		SwingUtilities.invokeAndWait(() -> {
			fixture.sheet.changeSelection(fixture.taskRow, column, false, false);
			fixture.sheet.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(() -> fixture.sheet.isFocusOwner(), "spreadsheet did not regain focus");
		settleEdt();
		editTail(robot, fixture, fieldId, column, 2, new int[] { KeyEvent.VK_2, KeyEvent.VK_6 }, LocalDate.of(2026, 11, 26), false);
	}

	private static void editTail(Robot robot, Fixture fixture, String fieldId, int column, int backspaces, int[] typed,
		LocalDate expected, boolean first) throws Exception {
		pressKey(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(fixture.sheet::isEditing, "F2 did not start date editing");
		assertEquals(fixture.taskRow, fixture.sheet.getEditingRow(), "F2 must edit the task row");
		assertEquals(column, fixture.sheet.getEditingColumn(), "F2 must edit the " + fieldId + " cell");
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			JTextComponent text = editorText(fixture);
			return text != null && text.isFocusOwner();
		}), "editor text did not receive focus");
		settleEdt();
		assertCaretAtEnd(fixture, fieldId + " F2");
		String original = onEdt(() -> editorText(fixture).getText());
		if (first) {
			assertTrue(original.endsWith("2026/11/1") || original.endsWith("2026/11/2"),
				"the cell must hold a single-digit November day first but holds " + original);
		}
		for (int i = 0; i < backspaces; i++)
			pressKey(robot, KeyEvent.VK_BACK_SPACE);
		settleEdt();
		String afterBackspace = original.substring(0, original.length() - backspaces);
		assertEquals(afterBackspace, onEdt(() -> editorText(fixture).getText()), fieldId + ": Backspace must remove only the last character");
		for (int key : typed)
			pressKey(robot, key);
		settleEdt();
		String day = String.format("%02d", expected.getDayOfMonth());
		String expectedText = afterBackspace + day;
		assertEquals(expectedText, onEdt(() -> editorText(fixture).getText()), fieldId + ": editor text after typing");
		pressKey(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !fixture.sheet.isEditing(), "Enter did not commit the date");
		settleEdt();
		long committed = "Field.start".equals(fieldId) ? fixture.task.getStart() : fixture.task.getEnd();
		assertEquals(expected, java.time.Instant.ofEpochMilli(committed).atZone(java.time.ZoneOffset.UTC).toLocalDate(),
			fieldId + " stored value");
		String displayed = onEdt(() -> {
			Component rendered = fixture.sheet.prepareRenderer(fixture.sheet.getCellRenderer(fixture.taskRow, column),
				fixture.taskRow, column);
			return rendered instanceof javax.swing.JLabel label ? label.getText() : String.valueOf(rendered);
		});
		assertTrue(displayed.contains(String.format("%04d/%02d/%02d", expected.getYear(), expected.getMonthValue(), expected.getDayOfMonth()))
			|| displayed.contains(expectedText), fieldId + " displayed value " + displayed);
	}

	private static void pressKey(Robot robot, int keyCode) {
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
	}

	private void showFixture(Fixture fixture) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame = new JFrame("Task F2 caret GUI acceptance");
			JComponent root = frame.getRootPane();
			root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "EditField");
			ActionMap actions = root.getActionMap();
			actions.put("EditField", new AbstractAction() {
				@Override public void actionPerformed(java.awt.event.ActionEvent event) { fixture.sheet.editActiveCell(); }
			});
			frame.add(new JScrollPane(fixture.sheet));
			frame.setPreferredSize(new Dimension(900, 420));
			frame.pack();
			frame.setLocationByPlatform(true);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
		});
	}

	private void activateWindow(Fixture fixture) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame.toFront();
			frame.requestFocus();
			fixture.sheet.requestFocusInWindow();
		});
	}

	/** Lets the invokeLater chain (focus transfer, select-all-on-focus) finish. */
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
		try {
			return (JTextComponent) editor.getClass().getMethod("getTextField").invoke(editor);
		} catch (ReflectiveOperationException | RuntimeException e) {
			return null;
		}
	}

	private static void assertCaretAtEnd(Fixture fixture, String description) {
		int[] state = onEdt(() -> {
			JTextComponent text = editorText(fixture);
			return new int[] { text.getCaretPosition(), text.getDocument().getLength(), text.getSelectionStart(), text.getSelectionEnd() };
		});
		assertTrue(state[1] > 0, description + ": editor text is empty");
		assertEquals(state[1], state[0], description + ": caret must be at the end");
		assertEquals(state[2], state[3], description + ": nothing may be selected (selection " + state[2] + ".." + state[3] + ")");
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
		ResourcePool resourcePool = ResourcePool.createRourcePool("gui-f2-caret-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Original");
		task.setStart(com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.NOVEMBER, 1).getTimeInMillis());
		project.recalculate();
		NormalTask otherTask = project.createScriptedTask();
		otherTask.setName("Other task");
		final Fixture[] result = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "gui-f2-caret-test", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.entry", true);
			result[0] = new Fixture(sheet, task, rowOfName(sheet, "Original"), rowOfName(sheet, "Other task"));
		});
		return result[0];
	}

	/** Scans the visible rows for the task name; a missing row must fail the test, not click row -1. */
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

	private record Fixture(SpreadSheet sheet, NormalTask task, int taskRow, int otherRow) { }
}
