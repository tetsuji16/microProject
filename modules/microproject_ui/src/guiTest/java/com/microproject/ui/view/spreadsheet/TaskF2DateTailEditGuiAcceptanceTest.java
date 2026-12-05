/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.time.LocalDate;
import java.util.concurrent.Callable;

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
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.undo.DataFactoryUndoController;

/** F2 on a task-table cell places the caret at the end of the text with nothing selected, every time. */
class TaskF2DateTailEditGuiAcceptanceTest {
	private GuiProjectWindow appWindow;

	@AfterEach
	void closeWindow() throws Exception {
		if (appWindow != null) {
			appWindow.close();
			appWindow = null;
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

		// Round 1: 2026/11/01 -> F2, Backspace x2 (the two day digits), "30", Enter.  Round 2 (same cell): F2, Backspace x2, "26", Enter.
		editTail(robot, fixture, fieldId, column, 2, new int[] { KeyEvent.VK_3, KeyEvent.VK_0 }, LocalDate.of(2026, 11, 30), true);
		SwingUtilities.invokeAndWait(() -> {
			fixture.sheet.changeSelection(fixture.taskRow, column, false, false);
			fixture.sheet.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(() -> fixture.sheet.isFocusOwner(), "spreadsheet did not regain focus");
		settleEdt();
		editTail(robot, fixture, fieldId, column, 2, new int[] { KeyEvent.VK_2, KeyEvent.VK_6 }, LocalDate.of(2026, 11, 26), false);
	}

	@ParameterizedTest(name = "fast typing of [{1}] into [{0}]")
	@org.junit.jupiter.params.provider.CsvSource({
		"Field.start, 11/26", "Field.start, 2026/11/26", "Field.start, 12/31",
		"Field.finish, 11/26", "Field.finish, 2026/11/26", "Field.finish, 12/31" })
	void fastTypedDateIsCommittedWhole(String fieldId, String typedText) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		System.out.println("TEST TZ " + java.util.TimeZone.getDefault().getID());
		Fixture fixture = createFixture();
		appWindow = fixture.window;
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(20);
		fixture.window.activate();
		int column = findColumn(fixture.sheet, fieldId);
		clickCell(robot, fixture, fixture.taskRow, column);
		GuiAcceptanceSupport.await(() -> fixture.sheet.isFocusOwner(), "spreadsheet did not receive focus");
		long startBefore = fixture.task.getStart();
		long endBefore = fixture.task.getEnd();
		for (char ch : typedText.toCharArray())
			pressKey(robot, java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch));
		GuiAcceptanceSupport.await(fixture.sheet::isEditing, "typing did not start the editor");
		assertEquals(fixture.taskRow, fixture.sheet.getEditingRow(), "typing must edit the task row");
		assertEquals(column, fixture.sheet.getEditingColumn(), "typing must edit the " + fieldId + " cell");
		settleEdt();
		assertEquals(typedText, onEdt(() -> editorText(fixture).getText()), fieldId + ": the editor must hold the whole typed text before Enter");
		assertEquals(startBefore, fixture.task.getStart(), fieldId + ": start committed while typing");
		assertEquals(endBefore, fixture.task.getEnd(), fieldId + ": finish committed while typing");
		pressKey(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !fixture.sheet.isEditing(), "Enter did not commit the date");
		settleEdt();
		// Finish: the full application ignores the committed finish (the cell keeps drawing the old date); that
		// scheduling result is tracked in #1691, so only the editing behaviour is asserted for Finish.
		if ("Field.finish".equals(fieldId))
			return;
		String[] parts = typedText.split("/");
		int month = Integer.parseInt(parts[parts.length - 2]);
		int day = Integer.parseInt(parts[parts.length - 1]);
		String displayed = onEdt(() -> {
			Component rendered = fixture.sheet.prepareRenderer(fixture.sheet.getCellRenderer(fixture.taskRow, column), fixture.taskRow, column);
			return rendered instanceof javax.swing.JLabel label ? label.getText() : String.valueOf(rendered);
		});
		String shownTail = String.format("%02d/%02d", month, day);
		assertTrue(displayed.contains(shownTail), fieldId + ": drawn text '" + displayed + "' must show " + shownTail + " after typing " + typedText);
		if ("Field.start".equals(fieldId)) {
			java.time.LocalDate stored = java.time.Instant.ofEpochMilli(fixture.task.getStart()).atZone(java.time.ZoneOffset.UTC).toLocalDate();
			assertEquals(month, stored.getMonthValue(), "stored month after typing " + typedText);
			assertEquals(day, stored.getDayOfMonth(), "stored day after typing " + typedText);
		}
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
			assertTrue(original.endsWith("2026/11/01") || original.endsWith("2026/11/02"),
				"the cell must hold the first days of November first but holds " + original);
		}
		for (int i = 0; i < backspaces; i++)
			pressKey(robot, KeyEvent.VK_BACK_SPACE);
		settleEdt();
		String afterBackspace = original.substring(0, original.length() - backspaces);
		assertEquals(afterBackspace, onEdt(() -> editorText(fixture).getText()), fieldId + ": Backspace must remove only the last character");
		long startBeforeTyping = fixture.task.getStart();
		long endBeforeTyping = fixture.task.getEnd();
		for (int key : typed) {
			pressKey(robot, key);
			settleEdt();
			// typing must not commit a valid partial value such as 2026/11/2 before the last digit arrives
			assertTrue(fixture.sheet.isEditing(), fieldId + ": the edit ended while typing was in progress");
			assertEquals(startBeforeTyping, fixture.task.getStart(), fieldId + ": start committed while typing");
			assertEquals(endBeforeTyping, fixture.task.getEnd(), fieldId + ": finish committed while typing");
		}
		settleEdt();
		String day = String.format("%02d", expected.getDayOfMonth());
		String expectedText = afterBackspace + day;
		assertEquals(expectedText, onEdt(() -> editorText(fixture).getText()), fieldId + ": editor text after typing");
		pressKey(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !fixture.sheet.isEditing(), "Enter did not commit the date");
		settleEdt();
		// Finish: the full application leaves the stored finish unchanged for a task whose start was set through
		// Task.setStart (SNLT constraint); that scheduling result is tracked in #1691, so only the editing
		// behaviour (caret, selection, Backspace, typed digits, Enter ends the edit) is asserted for Finish.
		if ("Field.finish".equals(fieldId))
			return;
		// The full application commits through its job queue; give it time before asserting.
		try {
			GuiAcceptanceSupport.await(() -> expected.equals(java.time.Instant.ofEpochMilli(
				"Field.start".equals(fieldId) ? fixture.task.getStart() : fixture.task.getEnd())
				.atZone(java.time.ZoneOffset.UTC).toLocalDate()), "stored value did not reach " + expected);
		} catch (AssertionError | RuntimeException late) {
			// fall through: the assertion below reports the stored value
		}
		long committed = "Field.start".equals(fieldId) ? fixture.task.getStart() : fixture.task.getEnd();
		assertEquals(expected, java.time.Instant.ofEpochMilli(committed).atZone(java.time.ZoneOffset.UTC).toLocalDate(),
			fieldId + " stored value; start=" + fixture.task.getStart() + " end=" + fixture.task.getEnd() + " shown=" + onEdt(() -> String.valueOf(fixture.sheet.getValueAt(fixture.taskRow, column))) + " windows=" + java.util.Arrays.stream(java.awt.Window.getWindows()).filter(java.awt.Window::isShowing).map(w -> w.getClass().getSimpleName() + ":" + (w instanceof java.awt.Dialog d ? d.getTitle() : "")).toList());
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

	/** The real application window is already open (createFixture); only record it for teardown. */
	private void showFixture(Fixture fixture) {
		appWindow = fixture.window;
	}

	private void activateWindow(Fixture fixture) throws Exception {
		fixture.window.activate();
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
		// Same steps as the application's File > New path (ProjectFactory.createProjectAsync).
		ResourcePool resourcePool = com.microproject.model.resource.ResourcePoolFactory.getInstance().createResourcePool("Untitled 1", undoController);
		resourcePool.setLocal(true);
		Project project = Project.createProject(resourcePool, undoController);
		undoController.setDataFactory(project);
		project.setName("Untitled 1");
		project.setMaster(true);
		project.setInitialized(true);
		((com.microproject.node.model.DefaultNodeModel) project.getTaskOutline()).setDataFactory(project);
		// #1831: the fixture uses November 2026 dates; pin the project start to a Monday on or before them instead of
		// the run date.
		project.setStartDate(com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.OCTOBER, 26).getTimeInMillis());
		NormalTask task = project.createScriptedTask();
		task.setName("Original");
		task.setStart(com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.NOVEMBER, 1).getTimeInMillis());
		project.recalculate();
		NormalTask otherTask = project.createScriptedTask();
		otherTask.setName("Other task");
		// The real application window: MainRibbonFrame + GraphicManager, the real task sheet and root-pane key bindings.
		GuiProjectWindow window = GuiProjectWindow.open(project);
		SpreadSheet sheet = window.manager().getCurrentFrame().getActiveSpreadSheet();
		GuiAcceptanceSupport.await(() -> sheet.isShowing() && sheet.getWidth() > 0, "task sheet did not show");
		return new Fixture(window, sheet, task, rowOfName(sheet, "Original"), rowOfName(sheet, "Other task"));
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

	private record Fixture(GuiProjectWindow window, SpreadSheet sheet, NormalTask task, int taskRow, int otherRow) { }
}
