/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.stream.IntStream;

import javax.swing.SwingUtilities;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.DataFactoryUndoController;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TaskCellRangeKeyboardGuiAcceptanceTest {
	@Test
	void physicalDragAndRangeKeysKeepSelectionAndSynchronizeTheGanttViewport() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("range-keys", undo), undo);
		project.initialize(false, false);
		for (int i = 0; i < 70; i++)
			project.createScriptedTask().setName("Range task " + i);
		project.recalculate();
		MainRibbonFrame[] windows = new MainRibbonFrame[1];
		GraphicManager[] managers = new GraphicManager[1];
		GanttView[] views = new GanttView[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				var window = windows[0] = new MainRibbonFrame("Task range navigation", null);
				var manager = managers[0] = new GraphicManager(window);
				window.setGraphicManager(manager);
				manager.initView();
				DocumentFrame frame = manager.addProjectFrame(project);
				window.setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
				window.setVisible(true);
				frame.activateGanttView();
				views[0] = (GanttView) frame.getActiveTopView();
			});
			Robot robot = new GuiRobot();
			GuiAcceptanceSupport.activateAndAwaitRenderedWindow(windows[0], windows[0].getContentPane(),
				robot, true, "Task range navigation");
			GanttView view = views[0];
			SpreadSheet sheet = view.getSpreadSheet();
			var sheetPort = view.getLeftScrollPane().getViewport();
			var ganttPort = view.getRightScrollPane().getViewport();
			int top = 3, bottom = 5, left = 0, right = 1;
			int[] expectedRows = IntStream.rangeClosed(top, bottom).toArray();
			int[] expectedColumns = {left, right};
			Point[] points = new Point[2];
			SwingUtilities.invokeAndWait(() -> {
				assertTrue(sheet.getRowCount() > bottom);
				assertNotEquals(taskId(sheet, top), taskId(sheet, bottom));
				sheet.scrollRectToVisible(sheet.getCellRect(bottom, right, true));
				points[0] = cellCenter(sheet, top, left);
				points[1] = cellCenter(sheet, bottom, right);
			});
			drag(robot, points[0], points[1]);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "physical task cell-range drag");
			int[] anchors = new int[2];
			boolean[] canUndo = new boolean[1];
			SwingUtilities.invokeAndWait(() -> {
				assertCell(sheet, bottom, right, expectedRows, expectedColumns);
				anchors[0] = sheet.getSelectionModel().getAnchorSelectionIndex();
				anchors[1] = sheet.getColumnModel().getSelectionModel().getAnchorSelectionIndex();
				canUndo[0] = undo.canUndo();
				project.markSaved();
				// Deliberately clip the destination of the first wrap by one pixel.
				// The real Tab key must expose it using the shared paired scroll route.
				int clippedY = sheet.getCellRect(top, left, true).y + 1;
				sheetPort.setViewPosition(new Point(sheetPort.getViewPosition().x, clippedY));
				assertEquals(clippedY, sheetPort.getViewPosition().y, "prepared clipped top cell");
				assertEquals(clippedY, ganttPort.getViewPosition().y, "the Gantt follows fixture scroll");
			});
			keyAndAssert(robot, sheet, KeyEvent.VK_TAB, false, top, left, expectedRows, expectedColumns);
			SwingUtilities.invokeAndWait(() -> {
				assertTrue(sheet.getVisibleRect().contains(sheet.getCellRect(top, left, true)),
					"Tab wrap must scroll the active cell fully into view");
				assertEquals(sheetPort.getViewPosition().y, ganttPort.getViewPosition().y,
					"the physical key must not misalign the Gantt and task rows");
			});
			keyAndAssert(robot, sheet, KeyEvent.VK_TAB, true, bottom, right, expectedRows, expectedColumns);
			keyAndAssert(robot, sheet, KeyEvent.VK_ENTER, false, top, left, expectedRows, expectedColumns);
			keyAndAssert(robot, sheet, KeyEvent.VK_ENTER, false, top + 1, left, expectedRows, expectedColumns);
			keyAndAssert(robot, sheet, KeyEvent.VK_ENTER, true, top, left, expectedRows, expectedColumns);
			keyAndAssert(robot, sheet, KeyEvent.VK_TAB, false, top, right, expectedRows, expectedColumns);
			SwingUtilities.invokeAndWait(() -> {
				assertEquals(anchors[0], sheet.getSelectionModel().getAnchorSelectionIndex());
				assertEquals(anchors[1], sheet.getColumnModel().getSelectionModel().getAnchorSelectionIndex());
				assertEquals(sheetPort.getViewPosition().y, ganttPort.getViewPosition().y);
				assertEquals(canUndo[0], undo.canUndo());
				assertFalse(project.needsSaving(), "range traversal is not a document edit");
			});
			checkF8Mode(robot, sheet, view, expectedRows, expectedColumns, top, left, right);
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				if (windows[0] != null) windows[0].dispose();
				if (managers[0] != null) managers[0].cleanUp();
			});
		}
	}


	private static void checkF8Mode(Robot robot, SpreadSheet sheet, GanttView view,
			int[] priorRows, int[] priorColumns, int top, int left, int right) throws Exception {
		String status = com.microproject.i18n.Messages.getString("StatusBar.ExtendTaskSelection");
		assertNotEquals("StatusBar.ExtendTaskSelection", status);
		keyAndAssert(robot, sheet, KeyEvent.VK_F8, false, top, right, priorRows, priorColumns);
		SwingUtilities.invokeAndWait(() -> assertTrue(showsLabel(SwingUtilities.getWindowAncestor(sheet), status)));
		keyAndAssert(robot, sheet, KeyEvent.VK_DOWN, false, top + 1, right,
			new int[] {top, top + 1}, new int[] {right});
		keyAndAssert(robot, sheet, KeyEvent.VK_LEFT, false, top + 1, left,
			new int[] {top, top + 1}, new int[] {left, right});
		keyAndAssert(robot, sheet, KeyEvent.VK_UP, false, top, left,
			new int[] {top}, new int[] {left, right});
		keyAndAssert(robot, sheet, KeyEvent.VK_F8, false, top, left,
			new int[] {top}, new int[] {left, right});
		SwingUtilities.invokeAndWait(() -> assertFalse(showsLabel(SwingUtilities.getWindowAncestor(sheet), status)));
		keyAndAssert(robot, sheet, KeyEvent.VK_F8, false, top, left,
			new int[] {top}, new int[] {left, right});
		SwingUtilities.invokeAndWait(() -> view.getGantt().requestFocusInWindow());
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "Gantt focus exits extension mode");
		SwingUtilities.invokeAndWait(() -> {
			assertSame(view.getGantt(), KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
			assertFalse(showsLabel(SwingUtilities.getWindowAncestor(sheet), status));
		});
	}

	private static boolean showsLabel(java.awt.Component component, String text) {
		if (component instanceof javax.swing.JLabel label && label.isShowing() && text.equals(label.getText()))
			return true;
		if (component instanceof java.awt.Container container) {
			for (var child : container.getComponents())
				if (showsLabel(child, text)) return true;
		}
		return false;
	}

	private static long taskId(SpreadSheet sheet, int row) {
		var node = (com.microproject.ui.view.model.cache.GraphicNode) sheet.getCache().getElementAt(row);
		return ((com.microproject.model.task.Task) node.getNode().getImpl()).getUniqueId();
	}

	private static Point cellCenter(SpreadSheet sheet, int row, int column) {
		var bounds = sheet.getCellRect(row, column, true);
		var point = new Point(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		assertTrue(sheet.getVisibleRect().contains(point), "fixture cell center must be visible: " + point);
		SwingUtilities.convertPointToScreen(point, sheet);
		return point;
	}

	private static void drag(Robot robot, Point from, Point to) {
		robot.mouseMove(from.x, from.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			for (int i = 1; i <= 12; i++) {
				robot.mouseMove(from.x + (to.x - from.x) * i / 12, from.y + (to.y - from.y) * i / 12);
				robot.delay(25);
			}
		} finally {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
	}

	private static void keyAndAssert(Robot robot, SpreadSheet sheet, int key, boolean shift,
			int row, int column, int[] rows, int[] columns) throws Exception {
		if (shift) robot.keyPress(KeyEvent.VK_SHIFT);
		try {
			robot.keyPress(key);
			robot.keyRelease(key);
		} finally {
			if (shift) robot.keyRelease(KeyEvent.VK_SHIFT);
		}
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, KeyEvent.getKeyText(key) + " range traversal");
		SwingUtilities.invokeAndWait(() -> assertCell(sheet, row, column, rows, columns));
	}

	private static void assertCell(SpreadSheet sheet, int row, int column, int[] rows, int[] columns) {
		assertSame(sheet, KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
		assertArrayEquals(rows, sheet.getSelectedRows());
		assertArrayEquals(columns, sheet.getSelectedColumns());
		assertEquals(row, sheet.getSelection().getActiveRow());
		assertEquals(column, sheet.getSelection().getActiveColumn());
		assertFalse(sheet.isEditing());
	}
}
