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
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.node.Node;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.options.CalendarOption;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.util.DateFieldSupport;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;

/**
 * A date typed into an empty row of the task table of the real application window (ribbon
 * frame, Gantt view, project created as File &gt; New does) creates the task, also when the
 * date equals the date the editor offers for an empty cell. The next row is then still free
 * for the next entry.
 */
class BlankRowDefaultDateFullWindowGuiAcceptanceTest {
	private static final SimpleDateFormat DAY = new SimpleDateFormat("yyyy/MM/dd");
	static { DAY.setTimeZone(TimeZone.getTimeZone("GMT")); }
	private static final String START = "Field.start";
	private static final String FINISH = "Field.finish";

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
	void startEqualToTheOfferedDefaultCreatesTheTaskAndTheNextRowTakesTheNextEntry() throws Exception {
		open();
		String offered = offeredDefault(START);
		String expected = expectedValidStart(offered);
		clickCell(0, START);
		type(offered);
		commit();
		assertEquals(1, taskCount(), "task created by the start date");
		assertEquals(expected, storedStart(0), "stored start of row 0");
		assertEquals(expected, cellText(0, START), "drawn start of row 0");

		clickCell(1, FINISH);
		type("2030/03/13");
		commit();
		assertEquals(2, taskCount(), "task created by the finish date of the next row");
		assertEquals(expected, storedStart(0), "row 0 is unchanged");
		assertEquals(expected, cellText(0, START), "row 0 is still drawn unchanged");
		assertEquals("2030/03/13", storedFinish(1), "stored finish of row 1");
		assertEquals("2030/03/13", cellText(1, FINISH), "drawn finish of row 1");
	}

	@Test
	void enterWithoutTypingInAnEmptyRowCreatesNothing() throws Exception {
		open();
		clickCell(0, START);
		key(KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(sheet::isEditing, "editing");
		key(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "commit");
		robot.delay(250);
		assertEquals(0, taskCount(), "no task without an entry");
	}

	private void open() throws Exception {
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
	}

	private String offeredDefault(String fieldId) throws Exception {
		String[] t = new String[1];
		onEdt(() -> {
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			t[0] = DAY.format(DateFieldSupport.defaultDateFor(model.getFieldInViewColumn(col(fieldId))));
		});
		return t[0];
	}

	/**
	 * Computes the expected valid start date for an offered default date.
	 * The product applies CalendarOption.makeValidStart to set the default start time,
	 * then adjusts to working time using the project's effective work calendar.
	 */
	private String expectedValidStart(String offered) throws Exception {
		long[] result = new long[1];
		onEdt(() -> {
			Date offeredDate;
			try {
				offeredDate = DAY.parse(offered);
			} catch (java.text.ParseException e) {
				throw new RuntimeException(e);
			}
			long offeredMillis = offeredDate.getTime();
			WorkCalendar calendar = project.getEffectiveWorkCalendar();
			long normalized = calendar.adjustInsideCalendar(CalendarOption.getInstance().makeValidStart(offeredMillis, false), false);
			result[0] = normalized;
		});
		return DAY.format(new Date(result[0]));
	}

	private int taskCount() throws Exception {
		int[] n = new int[1];
		onEdt(() -> {
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			for (int row = 0; row < model.getRowCount(); row++) {
				Node node = model.getNodeForDisplayRow(row);
				if (node != null && !node.isVoid() && node.getImpl() instanceof Task)
					n[0]++;
			}
		});
		return n[0];
	}

	private String storedStart(int index) throws Exception {
		String[] t = new String[1];
		onEdt(() -> t[0] = DAY.format(new Date(task(index).getStart())));
		return t[0];
	}

	private String storedFinish(int index) throws Exception {
		String[] t = new String[1];
		onEdt(() -> t[0] = DAY.format(new Date(task(index).getEnd())));
		return t[0];
	}

	private void commit() throws Exception {
		GuiAcceptanceSupport.await(sheet::isEditing, "editing started");
		key(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "commit");
		robot.delay(250);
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
