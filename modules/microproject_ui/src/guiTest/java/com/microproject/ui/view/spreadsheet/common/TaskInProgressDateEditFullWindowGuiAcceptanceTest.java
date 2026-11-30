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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.TimeZone;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.options.CalendarOption;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Start and Finish typed into the task table of the real application window for a task that
 * has started (50 % complete): a typed Start corrects the actual start and the start together and
 * keeps the duration; a typed Finish keeps the start, lengthens the duration and keeps the percent
 * complete.  Both the stored and the drawn dates are checked.
 */
class TaskInProgressDateEditFullWindowGuiAcceptanceTest {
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
	void startAndFinishTypedForAStartedTaskFollowTheStartedTaskRule() throws Exception {
		openStartedTask();
		// the task started Mon 3/4 and lasts five days; the Start is corrected to Wed 3/6
		clickCell(0, START);
		type("2030/03/06");
		commit();
		assertDates("2030/03/06", "2030/03/06", "2030/03/12", 5.0);
		// the Finish keeps the start of the started task and lengthens the duration
		clickCell(0, FINISH);
		type("2030/03/22");
		commit();
		assertDates("2030/03/06", "2030/03/06", "2030/03/22", 13.0);
	}

	private void openStartedTask() throws Exception {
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
		clickCell(0, "Field.name");
		type("Work");
		GuiAcceptanceSupport.await(sheet::isEditing, "name editing");
		key(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "name commit");
		robot.delay(150);
		long projectStart = LocalDateTime.of(2030, 3, 4, 8, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
		onEdt(() -> {
			project.setStart(projectStart);
			project.setStartConstraint(projectStart);
			task(0).setDuration(5L * CalendarOption.getInstance().getMillisPerDay());
			project.recalculate();
			((NormalTask) task(0)).setPercentComplete(0.5);
			project.recalculate();
			assertEquals("2030/03/04", DAY.format(new Date(((NormalTask) task(0)).getActualStart())));
		});
	}

	private void commit() throws Exception {
		GuiAcceptanceSupport.await(sheet::isEditing, "editing started");
		key(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "commit");
		robot.delay(250);
	}

	private void assertDates(String start, String actualStart, String finish, double durationDays) throws Exception {
		Object[] stored = new Object[5];
		onEdt(() -> {
			NormalTask t = (NormalTask) task(0);
			stored[0] = DAY.format(new Date(t.getStart()));
			stored[1] = DAY.format(new Date(t.getActualStart()));
			stored[2] = DAY.format(new Date(t.getEnd()));
			stored[3] = com.microproject.datatype.Duration.millis(t.getDuration())
					/ (double) CalendarOption.getInstance().getMillisPerDay();
			stored[4] = t.getPercentComplete();
		});
		assertEquals(start, stored[0], "stored start");
		assertEquals(actualStart, stored[1], "stored actual start");
		assertEquals(finish, stored[2], "stored finish");
		assertEquals(durationDays, (double) stored[3], 1e-9, "duration in days");
		assertEquals(0.5, (double) stored[4], 1e-9, "percent complete");
		assertEquals(start, cellText(0, START), "drawn start");
		assertEquals(finish, cellText(0, FINISH), "drawn finish");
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
