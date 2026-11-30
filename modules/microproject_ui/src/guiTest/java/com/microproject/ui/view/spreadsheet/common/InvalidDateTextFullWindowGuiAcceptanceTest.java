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
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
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
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;

/**
 * A date cell of the task table of the real application window (ribbon frame, Gantt view,
 * project created as File &gt; New does) refuses a date text that is not a date: digits typed
 * into the middle of the year, or a day of three digits. The invalid-date warning is raised and
 * both the stored and the drawn value stay as they were.
 */
class InvalidDateTextFullWindowGuiAcceptanceTest {
	private static final SimpleDateFormat DAY = new SimpleDateFormat("yyyy/MM/dd");
	static { DAY.setTimeZone(TimeZone.getTimeZone("GMT")); }
	private static final String START = "Field.start";
	private static final String ORIGINAL = "2030/03/11";

	private GuiProjectWindow window;
	private SpreadSheet sheet;
	private Robot robot;
	private Project project;
	private final List<Object> warnings = new CopyOnWriteArrayList<>();

	private boolean previousClientSide;
	private boolean previousBatchMode;

	@AfterEach
	void close() throws Exception {
		Alert.setPresenter(null);
		Environment.setClientSide(previousClientSide);
		Environment.setBatchMode(previousBatchMode);
		if (window != null)
			window.close();
	}

	@Test
	void digitsTypedIntoTheYearAreRefusedWithAWarning() throws Exception {
		openWithTask();
		editTail(4, "30"); // 2030|/03/11 -> 203030/03/11
		assertRefused();
	}

	@Test
	void aDayOfThreeDigitsIsRefusedWithAWarning() throws Exception {
		openWithTask();
		editTail(ORIGINAL.length(), "0"); // 2030/03/11| -> 2030/03/110
		assertRefused();
	}

	private void assertRefused() throws Exception {
		assertEquals(1, warnings.size(), "invalid-date warning: " + warnings);
		assertEquals(Messages.getString("Message.invalidDate"), String.valueOf(warnings.get(0)));
		assertEquals(ORIGINAL, DAY.format(new Date(storedStart())), "stored start");
		assertEquals(ORIGINAL, cellText(0, START), "drawn start");
	}

	/** F2 on the start cell, caret after {@code caret} characters, type {@code text}, Enter. */
	private void editTail(int caret, String text) throws Exception {
		clickCell(0, START);
		key(KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(sheet::isEditing, "editing");
		key(KeyEvent.VK_HOME);
		for (int i = 0; i < caret; i++)
			key(KeyEvent.VK_RIGHT);
		type(text);
		key(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "commit");
		robot.delay(250);
	}

	private void openWithTask() throws Exception {
		previousClientSide = Environment.isClientSide();
		previousBatchMode = Environment.isBatchMode();
		Environment.setClientSide(true); // Alert only reaches a presenter in the client application
		Environment.setBatchMode(false);
		open();
		Alert.setPresenter(new RecordingPresenter()); // after the window start-up has set its own
		clickCell(0, START);
		type(ORIGINAL);
		GuiAcceptanceSupport.await(sheet::isEditing, "editing started");
		key(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "commit");
		robot.delay(250);
		assertEquals(ORIGINAL, cellText(0, START), "task created by the start date");
		warnings.clear();
	}

	private final class RecordingPresenter implements AlertPresenter {
		public void warn(Object message, Object parent) { warnings.add(message); }
		public void error(Object message, Object parent) { warnings.add(message); }
		public int confirmYesNo(Object message) { return Alert.YES_OPTION; }
		public int confirm(Object message) { return Alert.OK_OPTION; }
		public boolean okCancel(Object message) { return true; }
		public String renameProject(String name, Set<String> projectNames, boolean saveAs) { return name; }
		public void warnWithOnceOption(Object message, String preference, Object parent) { warnings.add(message); }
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

	private long storedStart() throws Exception {
		long[] t = new long[1];
		onEdt(() -> t[0] = task(0).getStart());
		return t[0];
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
