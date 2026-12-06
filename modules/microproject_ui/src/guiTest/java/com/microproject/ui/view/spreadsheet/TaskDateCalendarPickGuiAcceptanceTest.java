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
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Calendar;
import java.util.concurrent.Callable;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.github.lgooddatepicker.components.CalendarPanel;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.spreadsheet.editor.DateEditor;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;

/** A date chosen from the calendar popup of a task-table date cell becomes the committed value. */
class TaskDateCalendarPickGuiAcceptanceTest {
	private GuiProjectWindow appWindow;

	@AfterEach
	void closeWindow() throws Exception {
		if (appWindow != null) {
			appWindow.close();
			appWindow = null;
		}
	}

	@ParameterizedTest(name = "{0}: {1} month(s) ahead, day {2} -> {3}")
	@CsvSource({
		"Field.start, 0, 30, 2026-11-30",
		"Field.start, 1, 15, 2026-12-15",
		"Field.finish, 0, 27, 2026-11-27",
		"Field.finish, 1, 15, 2026-12-15" })
	void calendarPickIsCommittedOnEnter(String fieldId, int monthsAhead, int day, String expected) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		System.out.println("TEST TZ " + java.util.TimeZone.getDefault().getID());
		Fixture fixture = createFixture();
		appWindow = fixture.window;
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		fixture.window.activate();
		int column = findColumn(fixture.sheet, fieldId);
		clickCell(robot, fixture, column);
		GuiAcceptanceSupport.await(fixture.sheet::isFocusOwner, "spreadsheet did not receive focus");

		pressKey(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(fixture.sheet::isEditing, "F2 did not start date editing");
		assertEquals(fixture.taskRow, fixture.sheet.getEditingRow(), "F2 must edit the task row");
		assertEquals(column, fixture.sheet.getEditingColumn(), "F2 must edit the " + fieldId + " cell");
		DateEditor.ExtDateField dateField = onEdt(() -> (DateEditor.ExtDateField) fixture.sheet.getEditorComponent());
		GuiAcceptanceSupport.await(() -> onEdt(() -> dateField.getTextField().isFocusOwner()), "date text did not get focus");
		long startBefore = fixture.task.getStart();
		long endBefore = fixture.task.getEnd();

		clickShowing(robot, () -> findComponent(dateField, "...", false));
		for (int i = 0; i < monthsAhead; i++)
			clickShowing(robot, () -> findComponent(null, NEXT_MONTH, false));
		clickShowing(robot, () -> findComponent(null, Integer.toString(day), true));

		// The click on a popup day button must not end the edit with the old text.
		GuiAcceptanceSupport.await(() -> onEdt(() -> !isPopupShowing()), "calendar popup did not close");
		LocalDate date = LocalDate.parse(expected);
		String shown = String.format("%04d/%02d/%02d", date.getYear(), date.getMonthValue(), date.getDayOfMonth());
		assertTrue(fixture.sheet.isEditing(), "choosing a day from the calendar must keep the cell editor open");
		assertEquals(shown, onEdt(() -> dateField.getTextField().getText()), "the editor must show the chosen date");
		assertEquals(startBefore, fixture.task.getStart(), "choosing a day must not commit the start before Enter");
		assertEquals(endBefore, fixture.task.getEnd(), "choosing a day must not commit the finish before Enter");

		pressKey(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !fixture.sheet.isEditing(), "Enter did not commit the chosen date");
		// The full application commits through its job queue; give it time before asserting.
		try {
			GuiAcceptanceSupport.await(() -> date.equals(java.time.Instant.ofEpochMilli(
				"Field.start".equals(fieldId) ? fixture.task.getStart() : fixture.task.getEnd())
				.atZone(ZoneOffset.UTC).toLocalDate()), "stored value did not reach " + date);
		} catch (AssertionError | RuntimeException late) {
			// fall through: the assertion below reports the stored value
		}
		long committed = "Field.start".equals(fieldId) ? fixture.task.getStart() : fixture.task.getEnd();
		assertEquals(date, java.time.Instant.ofEpochMilli(committed).atZone(ZoneOffset.UTC).toLocalDate(),
			fieldId + " must become the chosen date");
		String displayed = onEdt(() -> {
			Component rendered = fixture.sheet.prepareRenderer(fixture.sheet.getCellRenderer(fixture.taskRow, column),
				fixture.taskRow, column);
			return rendered instanceof javax.swing.JLabel label ? label.getText() : String.valueOf(rendered);
		});
		assertTrue(displayed.contains(shown), "the table must show " + shown + " but shows " + displayed);
	}

	private static boolean isPopupShowing() {
		return findComponent(null, NEXT_MONTH, false) != null;
	}

	/** The calendar panel's next-month button. */
	private static final String NEXT_MONTH = ">";

	/**
	 * Finds a showing component with the label. Day cells of the calendar panel are
	 * clickable labels; every other target is a button.
	 */
	private static JComponent findComponent(Component preferredRoot, String label, boolean day) {
		if (preferredRoot != null) {
			JComponent found = findIn(preferredRoot, label, day);
			if (found != null)
				return found;
		}
		for (Window window : Window.getWindows()) {
			if (!window.isShowing())
				continue;
			JComponent found = findIn(window, label, day);
			if (found != null)
				return found;
		}
		return null;
	}

	private static JComponent findIn(Component component, String label, boolean day) {
		if (component.isShowing()) {
			if (!day && component instanceof JButton button && button.getText() != null && label.equals(button.getText().trim()))
				return button;
			if (day && component instanceof JLabel cell && label.equals(cell.getText())
				&& cell.getMouseListeners().length > 0 && isInside(cell, CalendarPanel.class))
				return cell;
		}
		if (component instanceof Container container) {
			for (Component child : container.getComponents()) {
				JComponent found = findIn(child, label, day);
				if (found != null)
					return found;
			}
		}
		return null;
	}

	private static boolean isInside(Component component, Class<?> type) {
		for (Component c = component; c != null; c = c.getParent()) {
			if (type.isInstance(c))
				return true;
		}
		return false;
	}

	private static void clickShowing(Robot robot, Callable<JComponent> finder) throws Exception {
		Point[] center = new Point[1];
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			JComponent button = finder.call();
			if (button == null)
				return false;
			Point location = button.getLocationOnScreen();
			center[0] = new Point(location.x + button.getWidth() / 2, location.y + button.getHeight() / 2);
			return true;
		}), "calendar button not showing");
		assertNotNull(center[0]);
		robot.mouseMove(center[0].x, center[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		Thread.sleep(150);
	}

	private static void pressKey(Robot robot, int keyCode) {
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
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

	private static void clickCell(Robot robot, Fixture fixture, int column) throws Exception {
		final Rectangle[] cell = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			fixture.sheet.changeSelection(fixture.taskRow, column, false, false);
			Rectangle bounds = fixture.sheet.getCellRect(fixture.taskRow, column, true);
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
		project.setStartDate(DateTime.calendarInstance(2026, Calendar.NOVEMBER, 2).getTimeInMillis());
		NormalTask task = project.createScriptedTask();
		task.setName("Calendar task");
		task.setStart(DateTime.calendarInstance(2026, Calendar.NOVEMBER, 2).getTimeInMillis());
		project.recalculate();
		// The real application window: MainRibbonFrame + GraphicManager, the real task sheet and root-pane key bindings.
		GuiProjectWindow window = GuiProjectWindow.open(project);
		SpreadSheet sheet = window.manager().getCurrentFrame().getActiveSpreadSheet();
		GuiAcceptanceSupport.await(() -> sheet.isShowing() && sheet.getWidth() > 0, "task sheet did not show");
		return new Fixture(window, sheet, task, rowOfName(sheet, "Calendar task"));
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

	private record Fixture(GuiProjectWindow window, SpreadSheet sheet, NormalTask task, int taskRow) { }
}
