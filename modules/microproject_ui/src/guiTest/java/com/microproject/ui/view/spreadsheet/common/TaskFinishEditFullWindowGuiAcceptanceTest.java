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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.field.Field;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.schedule.ConstraintType;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.editor.DateEditor;
import com.microproject.undo.DataFactoryUndoController;

/**
 * A committed Finish edit in the task table of the real application window (ribbon frame,
 * Gantt view, project created as File &gt; New does) changes the task finish, with real keys.
 * Full dates, yearless dates and an F2 tail edit are typed into plain, linked, constrained,
 * manually scheduled and partly complete tasks; both the stored and the drawn finish are checked.
 */
class TaskFinishEditFullWindowGuiAcceptanceTest {
	private static final SimpleDateFormat DAY = new SimpleDateFormat("yyyy/MM/dd");
	static { DAY.setTimeZone(TimeZone.getTimeZone("GMT")); }
	private static final String FINISH = "Field.finish";
	private static final int TASKS = 6;
	/** Working days, so the finish a task gets is exactly the date typed. */
	private static final String[] WORKDAYS = { "11", "12", "13", "14", "15", "18" };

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
	void typedFullFinishIsStoredAndDrawnForEveryTaskKind() throws Exception {
		openTaskKinds();
		for (int row = 0; row < TASKS; row++) {
			String expected = "2030/03/" + WORKDAYS[row];
			clickCell(row, FINISH);
			type(expected);
			commit();
			assertFinish(row, expected);
		}
	}

	@Test
	void typedYearlessFinishKeepsTheYearOfThePreviousRows() throws Exception {
		openTaskKinds();
		for (int row = 0; row < TASKS; row++) {
			clickCell(row, FINISH);
			type("2030/02/" + WORKDAYS[row]);
			commit();
		}
		// row 0 has no earlier row to take the year from; the others follow the rows above them
		String[] yearless = { "3/26", "3/27", "3/28", "3/29", "4/1" };
		String[] expected = { "2030/03/26", "2030/03/27", "2030/03/28", "2030/03/29", "2030/04/01" };
		for (int row = 1; row < TASKS; row++) {
			clickCell(row, FINISH);
			type(yearless[row - 1]);
			commit();
			assertFinish(row, expected[row - 1]);
		}
	}

	@Test
	void f2TailEditOfFinishIsStoredAndDrawnForEveryTaskKind() throws Exception {
		openTaskKinds();
		for (int row = 0; row < TASKS; row++) {
			clickCell(row, FINISH);
			type("2030/03/01");
			commit();
			if (row == 2) {
				assertFsSuccessorRemainsAfterPredecessor();
			}
			clickCell(row, FINISH);
			key(KeyEvent.VK_F2);
			GuiAcceptanceSupport.await(sheet::isEditing, "editing " + row);
			key(KeyEvent.VK_END);
			key(KeyEvent.VK_BACK_SPACE);
			key(KeyEvent.VK_BACK_SPACE);
			type(WORKDAYS[row]);
			assertEquals("2030/03/" + WORKDAYS[row], editorText());
			commit();
			assertFinish(row, "2030/03/" + WORKDAYS[row]);
		}
	}

	private void openTaskKinds() throws Exception {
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
		String[] names = { "Plain", "Pred", "Succ", "Snet", "Manual", "Percent" };
		for (int row = 0; row < names.length; row++) {
			clickCell(row, "Field.name");
			type(names[row]);
			GuiAcceptanceSupport.await(sheet::isEditing, "name editing");
			key(KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "name commit");
			robot.delay(150);
		}
		onEdt(() -> {
			try {
				DependencyService.getInstance().newDependency(task(1), task(2), DependencyType.FS, 0L, this);
				task(3).setConstraintTypeKind(ConstraintType.Kind.SNET);
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
			task(4).setManuallyScheduled(true);
			task(5).setPercentComplete(0.5);
			project.recalculate();
		});
	}

	private void commit() throws Exception {
		GuiAcceptanceSupport.await(sheet::isEditing, "editing started");
		key(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "commit");
		robot.delay(250);
	}

	private void assertFinish(int row, String expected) throws Exception {
		String[] stored = new String[1];
		onEdt(() -> stored[0] = DAY.format(new Date(task(row).getEnd())));
		assertEquals(expected, stored[0], "stored finish of row " + row);
		assertEquals(expected, cellText(row), "drawn finish of row " + row);
	}

	private void assertFsSuccessorRemainsAfterPredecessor() throws Exception {
		onEdt(() -> {
			Task predecessor = task(1);
			Task successor = task(2);
			assertEquals(1, successor.getPredecessorList().size(), "FS link after too-early Finish entry");
			assertTrue(successor.getStart() > predecessor.getEnd(), "successor must remain after predecessor Finish");
			assertEquals(com.microproject.options.CalendarOption.getInstance().getMillisPerDay(),
				Duration.millis(successor.getDuration()),
				"one-day successor duration after too-early Finish entry");
		});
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

	private String editorText() throws Exception {
		String[] t = new String[1];
		onEdt(() -> {
			java.awt.Component c = sheet.getEditorComponent();
			t[0] = c instanceof DateEditor.ExtDateField d ? d.getTextField().getText() : String.valueOf(c);
		});
		return t[0];
	}

	private String cellText(int row) throws Exception {
		String[] t = new String[1];
		int c = col(FINISH);
		onEdt(() -> {
			java.awt.Component r = sheet.prepareRenderer(sheet.getCellRenderer(row, c), row, c);
			t[0] = r instanceof javax.swing.JLabel l ? l.getText() : String.valueOf(r);
		});
		return t[0];
	}
}
