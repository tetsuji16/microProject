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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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

	/** #3369: actual keyboard and clipboard entry in one window, then the owning Details Form. */
	@Test
	void yearlessDatesAgreeAcrossDirectPasteAndDetailsForm() throws Exception {
		open();
		// Establish the reference date independently of the keyboard route under test.
		// The earlier physical setup typed 2030/6/3 but intermittently stored 2026/02/03.
		onEdt(() -> {
			task(0).setStart(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
			project.recalculate();
		});
		assertCell(0, "Field.start", "2030/06/03");
		clickCell(1, "Field.start");
		key(KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> sheet.isEditing()
			&& java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()
				instanceof javax.swing.text.JTextComponent, "date editor owns keyboard focus");
		shortcut(KeyEvent.VK_A);
		for (char ch : "6/6".toCharArray()) {
			key(KeyEvent.getExtendedKeyCodeForChar(ch));
			robot.waitForIdle();
		}
		onEdt(() -> assertEquals("6/6", ((javax.swing.text.JTextComponent)java.awt.KeyboardFocusManager
			.getCurrentKeyboardFocusManager().getFocusOwner()).getText(), "physical yearless draft before commit"));
		key(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "date commit");
		assertCell(1, "Field.start", "2030/06/06");

		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
		clickCell(1, "Field.start");
		GuiAcceptanceSupport.await(() -> sheet.isFocusOwner(), "focus before undo");
		shortcut(KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> !DAY.format(new Date(task(1).getStart())).equals("2030/06/06"), "undo direct entry");
		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
		clickCell(1, "Field.start");
		int pasteColumn = col("Field.start");
		GuiAcceptanceSupport.await(() -> sheet.isFocusOwner() && !sheet.isEditing()
			&& sheet.getSelection().getActiveRow() == 1
			&& sheet.getSelection().getActiveColumn() == pasteColumn, "selected Start cell owns keyboard focus");
		java.awt.datatransfer.Clipboard clipboard = java.awt.Toolkit.getDefaultToolkit().getSystemClipboard();
		clipboard.setContents(new java.awt.datatransfer.StringSelection("6/6"), null);
		assertEquals("6/6", clipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor), "system clipboard before physical paste");
		var invoked = new java.util.concurrent.atomic.AtomicInteger();
		javax.swing.Action[] original = new javax.swing.Action[1];
		Object[] actionKey = new Object[1];
		onEdt(() -> {
			assertEquals("2030/06/03", DAY.format((Date)sheet.getValueAt(0, pasteColumn)), "preceding cell anchor");
			assertTrue(java.util.Arrays.equals(new int[]{1}, sheet.getSelectedRows()), "only B row selected");
			// A task cell click highlights the row. The active cell is the paste target.
			assertTrue(sheet.getSelection().isActiveCell(1, pasteColumn));
			assertFalse(sheet.getSelection().hasExplicitCellRange());
			assertFalse(sheet.isRowHeaderSelectionActive());
			var stroke = javax.swing.KeyStroke.getKeyStroke("shift ctrl V");
			actionKey[0] = sheet.getInputMap(javax.swing.JComponent.WHEN_FOCUSED).get(stroke);
			assertEquals("spreadsheet.clipboardPasteValues", actionKey[0], "installed physical paste-values binding");
			original[0] = sheet.getActionMap().get(actionKey[0]);
			assertNotNull(original[0], "paste-values action");
			assertTrue(original[0].isEnabled(), "paste-values enabled");
			// Observe the command without substituting its behavior or bypassing the real key.
			sheet.getActionMap().put(actionKey[0], new javax.swing.AbstractAction() {
				@Override public void actionPerformed(java.awt.event.ActionEvent event) {
					invoked.incrementAndGet();
					original[0].actionPerformed(event);
					System.err.println("yearless paste actual action: B=" + new Date(task(1).getStart())
						+ ", selected=" + java.util.Arrays.toString(sheet.getSelectedRows())
						+ " / " + java.util.Arrays.toString(sheet.getSelectedColumns()));
				}
			});
		});
		try {
			robot.keyPress(KeyEvent.VK_SHIFT);
			try { shortcut(KeyEvent.VK_V); } finally { robot.keyRelease(KeyEvent.VK_SHIFT); }
			GuiAcceptanceSupport.await(() -> invoked.get() > 0, "physical Ctrl+Shift+V invokes paste-values action");
			GuiAcceptanceSupport.await(() -> DAY.format(new Date(task(1).getStart())).equals("2030/06/06"), "paste as values");
			assertEquals(1, invoked.get(), "physical paste dispatched once");
		} finally {
			onEdt(() -> sheet.getActionMap().put(actionKey[0], original[0]));
		}
		assertCell(1, "Field.start", "2030/06/06");

		// An optional date not shown in the Entry table must still follow the preceding displayed task.
		onEdt(() -> task(0).setDeadline(java.time.Instant.parse("2030-06-03T17:00:00Z").toEpochMilli()));
		clickCell(1, "Field.name");
		long[] previous = new long[1];
		onEdt(() -> {
			previous[0] = task(1).getDeadline();
			window.manager().getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_DETAILS_FORM)
				.actionPerformed(new java.awt.event.ActionEvent(sheet, java.awt.event.ActionEvent.ACTION_PERFORMED, "TaskDetailsForm"));
		});
		GuiAcceptanceSupport.await(() -> window.manager().getCurrentFrame().getActiveBottomView()
			instanceof com.microproject.ui.view.views.TaskFormView, "Task Details Form opened");
		javax.swing.JComponent[] controls = new javax.swing.JComponent[2];
		onEdt(() -> {
			var form = (com.microproject.ui.view.views.TaskFormView) window.manager().getCurrentFrame().getActiveBottomView();
			controls[0] = named(form, "Field.deadline");
			controls[1] = named(form, "TaskForm.button.ok");
			assertNotNull(controls[0], "deadline control");
			assertNotNull(controls[1], "form OK button");
		});
		GuiAcceptanceSupport.await(() -> controls[0].isShowing() && controls[1].isShowing(), "deadline and OK visible");
		click(controls[0]);
		shortcut(KeyEvent.VK_A);
		type("6/6");
		click(controls[1]);
		GuiAcceptanceSupport.await(() -> DAY.format(new Date(task(1).getDeadline())).equals("2030/06/06"), "form deadline committed");
		onEdt(() -> {
			project.getUndoController().undo();
			assertEquals(previous[0], task(1).getDeadline(), "undo form deadline");
			project.getUndoController().redo();
			assertEquals("2030/06/06", DAY.format(new Date(task(1).getDeadline())), "redo form deadline");
		});
	}

	private void shortcut(int code) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		try { key(code); } finally { robot.keyRelease(KeyEvent.VK_CONTROL); }
	}

	private static javax.swing.JComponent named(java.awt.Container parent, String name) {
		for (java.awt.Component child : parent.getComponents()) {
			if (child instanceof javax.swing.JComponent c && name.equals(c.getName())) return c;
			if (child instanceof java.awt.Container c) {
				var found = named(c, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	private void click(javax.swing.JComponent component) throws Exception {
		java.awt.Point[] point = new java.awt.Point[1];
		onEdt(() -> {
			component.scrollRectToVisible(new Rectangle(0, 0, component.getWidth(), component.getHeight()));
			java.awt.Point origin = component.getLocationOnScreen();
			point[0] = new java.awt.Point(origin.x + component.getWidth()/2, origin.y + component.getHeight()/2);
			assertTrue(component.isEnabled(), "enabled " + component.getName());
		});
		robot.mouseMove(point[0].x, point[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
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
		GuiAcceptanceSupport.await(() -> sheet.getSelection().getActiveRow() == row
			&& sheet.getSelection().getActiveColumn() == c, "select cell " + row + "," + c);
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
