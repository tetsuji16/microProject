/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.TimeZone;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.ConstraintType;
import com.microproject.ui.dialog.TaskInformationDialog;
import com.microproject.ui.dialog.util.ExtDateField;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;

/**
 * A Start typed in the task table, or in the Task Information dialog, of the real application
 * window (ribbon frame, Gantt view, project created as File &gt; New does) is a Start No Earlier
 * Than constraint: a start before the predecessor finish leaves the finish-to-start link intact,
 * a start after it moves the task there.  Both the stored and the drawn start are checked.
 */
class TaskStartEditFullWindowGuiAcceptanceTest {
	private static final SimpleDateFormat DAY = new SimpleDateFormat("yyyy/MM/dd");
	static { DAY.setTimeZone(TimeZone.getTimeZone("GMT")); }
	private static final String START = "Field.start";
	/** typed start, expected stored start and constraint date; the predecessor finishes Fri 2030/03/08. */
	private static final String[][] STEPS = {
		// before the project start (Mon 3/4) and the predecessor finish: still Start No Earlier Than
		{ "2030/03/01", "2030/03/11", "2030/03/01" },
		// before the predecessor finish: the link keeps the task on Mon 3/11
		{ "2030/03/06", "2030/03/11", "2030/03/06" },
		// after it: the task starts where it was typed
		{ "2030/03/13", "2030/03/13", "2030/03/13" },
	};

	private GuiProjectWindow window;
	private SpreadSheet sheet;
	private Robot robot;
	private Project project;

	@AfterEach
	void close() throws Exception {
		if (window != null)
			window.close();
	}

	@Test
	void startTypedInTheTaskTableKeepsTheLinkOrMovesTheTask() throws Exception {
		openLinkedTasks();
		for (String[] step : STEPS) {
			clickCell(1, START);
			type(step[0]);
			commit();
			assertStart(step[1], step[2]);
		}
	}

	@Test
	void startTypedInTaskInformationKeepsTheLinkOrMovesTheTask() throws Exception {
		openLinkedTasks();
		for (String[] step : STEPS) {
			TaskInformationDialog dialog = openTaskInformation(1);
			ExtDateField field = startField(dialog);
			clickOn(field.getTextField());
			key(KeyEvent.VK_HOME);
			robot.keyPress(KeyEvent.VK_SHIFT);
			key(KeyEvent.VK_END);
			robot.keyRelease(KeyEvent.VK_SHIFT);
			key(KeyEvent.VK_BACK_SPACE);
			type(step[0]);
			clickOn(GuiAcceptanceSupport.findShowingButtonByText(dialog, Messages.getString("ButtonText.OK")));
			GuiAcceptanceSupport.await(() -> !dialog.isShowing(), "Task Information closed");
			robot.delay(250);
			assertStart(step[1], step[2]);
		}
	}

	private void openLinkedTasks() throws Exception {
		// The steps of File > New: the project exists only through the application window.
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePoolFactory.getInstance().createResourcePool("Untitled 1", undo);
		pool.setLocal(true);
		project = Project.createProject(pool, undo);
		undo.setDataFactory(project);
		project.setName("Untitled 1");
		project.setMaster(true);
		project.setInitialized(true);
		((DefaultNodeModel) project.getTaskOutline()).setDataFactory(project);
		window = GuiProjectWindow.open(project);
		robot = window.robot();
		sheet = window.manager().getCurrentFrame().getActiveSpreadSheet();
		GuiAcceptanceSupport.await(() -> sheet.isShowing() && sheet.getWidth() > 0, "sheet");
		String[] names = { "Pred", "Succ" };
		for (int row = 0; row < names.length; row++) {
			clickCell(row, "Field.name");
			type(names[row]);
			GuiAcceptanceSupport.await(sheet::isEditing, "name editing");
			key(KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "name commit");
			robot.delay(150);
		}
		long projectStart = LocalDateTime.of(2030, 3, 4, 8, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
		onEdt(() -> {
			project.setStart(projectStart);
			project.setStartConstraint(projectStart);
			task(0).setDuration(5L * CalendarOption.getInstance().getMillisPerDay());
			DependencyService.getInstance().newDependency(task(0), task(1), DependencyType.FS, 0L, this);
			project.recalculate();
			assertEquals("2030/03/08", DAY.format(new Date(task(0).getEnd())));
			assertEquals("2030/03/11", DAY.format(new Date(task(1).getStart())));
		});
	}

	private TaskInformationDialog openTaskInformation(int row) throws Exception {
		clickCell(row, "Field.name");
		Rectangle[] r = new Rectangle[1];
		int c = col("Field.name");
		onEdt(() -> {
			Rectangle b = sheet.getCellRect(row, c, true);
			java.awt.Point p = sheet.getLocationOnScreen();
			r[0] = new Rectangle(p.x + b.x, p.y + b.y, b.width, b.height);
		});
		robot.mouseMove(r[0].x + r[0].width / 2, r[0].y + r[0].height / 2);
		for (int i = 0; i < 2; i++) {
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		GuiAcceptanceSupport.await(() -> dialogOrNull() != null, "Task Information opened");
		TaskInformationDialog dialog = dialogOrNull();
		robot.delay(300);
		return dialog;
	}

	private static TaskInformationDialog dialogOrNull() {
		for (Window w : Window.getWindows())
			if (w instanceof TaskInformationDialog d && d.isShowing())
				return d;
		return null;
	}

	/** The first date field of the General tab is the task Start. */
	private static ExtDateField startField(TaskInformationDialog dialog) throws Exception {
		ExtDateField[] found = new ExtDateField[1];
		SwingUtilities.invokeAndWait(() -> found[0] = firstDateField(dialog));
		return found[0];
	}

	private static ExtDateField firstDateField(java.awt.Container container) {
		for (java.awt.Component child : container.getComponents()) {
			if (child instanceof ExtDateField f && f.isShowing())
				return f;
			if (child instanceof java.awt.Container nested) {
				ExtDateField f = firstDateField(nested);
				if (f != null)
					return f;
			}
		}
		return null;
	}

	private void clickOn(java.awt.Component component) throws Exception {
		java.awt.Point[] p = new java.awt.Point[1];
		onEdt(() -> {
			java.awt.Point o = component.getLocationOnScreen();
			p[0] = new java.awt.Point(o.x + component.getWidth() / 2, o.y + component.getHeight() / 2);
		});
		robot.mouseMove(p[0].x, p[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		robot.delay(120);
	}

	private void commit() throws Exception {
		GuiAcceptanceSupport.await(sheet::isEditing, "editing started");
		key(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "commit");
		robot.delay(250);
	}

	private void assertStart(String expected, String constraint) throws Exception {
		String[] stored = new String[3];
		onEdt(() -> {
			stored[0] = DAY.format(new Date(task(1).getStart()));
			stored[1] = task(1).getConstraintTypeKind().toString();
			stored[2] = DAY.format(new Date(task(1).getConstraintDate()));
		});
		assertEquals(expected, stored[0], "stored start");
		assertEquals(ConstraintType.Kind.SNET.toString(), stored[1], "a typed start is Start No Earlier Than");
		assertEquals(constraint, stored[2], "constraint date");
		assertEquals(expected, cellText(1), "drawn start");
	}

	interface Act { void run() throws Exception; }

	private void onEdt(Act r) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try {
				r.run();
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		});
	}

	private Task task(int index) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		int seen = 0;
		for (int row = 0; row < model.getRowCount(); row++) {
			Node n = model.getNodeForDisplayRow(row);
			if (n != null && !n.isVoid() && n.getImpl() instanceof Task t && seen++ == index)
				return t;
		}
		throw new IllegalStateException("no task " + index);
	}

	private int col(String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int c = 0; c < sheet.getColumnCount(); c++) {
			Field f = model.getFieldInViewColumn(c);
			if (f != null && fieldId.equals(f.getId()))
				return c;
		}
		throw new IllegalArgumentException(fieldId);
	}

	private void clickCell(int row, String fieldId) throws Exception {
		Rectangle[] r = new Rectangle[1];
		int c = col(fieldId);
		onEdt(() -> {
			Rectangle b = sheet.getCellRect(row, c, true);
			java.awt.Point p = sheet.getLocationOnScreen();
			r[0] = new Rectangle(p.x + b.x, p.y + b.y, b.width, b.height);
		});
		robot.mouseMove(r[0].x + r[0].width / 2, r[0].y + r[0].height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> sheet.getSelection().getActiveRow() == row, "select row " + row);
		robot.delay(120);
	}

	private void key(int k) {
		robot.keyPress(k);
		robot.keyRelease(k);
	}

	private void type(String text) {
		for (char ch : text.toCharArray())
			key(KeyEvent.getExtendedKeyCodeForChar(ch));
	}

	private String cellText(int row) throws Exception {
		String[] t = new String[1];
		int c = col(START);
		onEdt(() -> {
			java.awt.Component r = sheet.prepareRenderer(sheet.getCellRenderer(row, c), row, c);
			t[0] = r instanceof javax.swing.JLabel l ? l.getText() : String.valueOf(r);
		});
		return t[0];
	}
}
