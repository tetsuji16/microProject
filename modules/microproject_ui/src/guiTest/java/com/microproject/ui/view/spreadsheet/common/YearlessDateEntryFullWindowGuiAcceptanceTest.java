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
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;

/**
 * A Start or Finish typed without a year in the task table of the real application window
 * (ribbon frame, Gantt view, project created as File &gt; New does) is a date in the year of the
 * reference date taken from the rows above, never the following year. The reference date is set
 * by typing a full date into the first row, so the test does not depend on today's date.
 */
class YearlessDateEntryFullWindowGuiAcceptanceTest {
	private static final SimpleDateFormat DAY = new SimpleDateFormat("yyyy/MM/dd");
	static { DAY.setTimeZone(TimeZone.getTimeZone("GMT")); }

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
	void yearlessStartAndFinishStayInTheYearOfTheReferenceDate() throws Exception {
		open();
		// working days are typed, as a start on a weekend moves to Monday
		// row 0 fixes the reference date 2026-12-01 for the rows below it
		enter(0, "Field.start", "2026/12/01");
		enter(0, "Field.finish", "2026/12/01");
		enter(1, "Field.start", "11/30");
		assertCell(1, "Field.start", "2026/11/30");
		enter(1, "Field.finish", "12/4");
		assertCell(1, "Field.finish", "2026/12/04");
		enter(2, "Field.start", "11/17");
		assertCell(2, "Field.start", "2026/11/17");
		enter(3, "Field.start", "1/5");
		assertCell(3, "Field.start", "2026/01/05");
	}

	private void open() throws Exception {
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
		// the project starts on the day the test runs unless it is fixed; a task cannot be scheduled
		// before the project start, so the dates below need a project that starts before them
		onEdt(() -> project.setStartDate(java.time.LocalDate.of(2026, 1, 1).atTime(8, 0)
			.toInstant(java.time.ZoneOffset.UTC).toEpochMilli()));
		for (int row = 0; row < 4; row++) {
			clickCell(row, "Field.name");
			type("T" + row);
			GuiAcceptanceSupport.await(sheet::isEditing, "name editing");
			key(KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "name commit");
			robot.delay(150);
		}
	}

	private void enter(int row, String fieldId, String text) throws Exception {
		clickCell(row, fieldId);
		type(text);
		GuiAcceptanceSupport.await(sheet::isEditing, "editing started");
		key(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "commit");
		robot.delay(250);
	}

	private void assertCell(int row, String fieldId, String expected) throws Exception {
		String[] stored = new String[1];
		onEdt(() -> {
			Task t = task(row);
			long v = "Field.start".equals(fieldId) ? t.getStart() : t.getEnd();
			stored[0] = DAY.format(new Date(v));
		});
		assertEquals(expected, stored[0], "stored " + fieldId + " of row " + row);
		assertEquals(expected, cellText(row, fieldId), "drawn " + fieldId + " of row " + row);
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

	private String cellText(int row, String fieldId) throws Exception {
		String[] t = new String[1];
		int c = col(fieldId);
		onEdt(() -> {
			java.awt.Component r = sheet.prepareRenderer(sheet.getCellRenderer(row, c), row, c);
			t[0] = r instanceof javax.swing.JLabel l ? l.getText() : String.valueOf(r);
		});
		return t[0];
	}
}
