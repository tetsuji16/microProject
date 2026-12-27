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
package com.microproject.ui.view.views;

import java.awt.Color;
import java.awt.GraphicsEnvironment;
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

/** An arrow key selects a task row exactly as a click does (#3508). */
class TaskRowArrowSelectionGuiAcceptanceTest {
	@Test
	void physicalArrowKeyHighlightsTheWholeRowAndShiftArrowOnlyTheRange() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("row-arrow", undo), undo);
		project.initialize(false, false);
		for (int i = 0; i < 5; i++)
			project.createScriptedTask().setName("Arrow task " + i);
		project.recalculate();
		MainRibbonFrame[] windows = new MainRibbonFrame[1];
		GraphicManager[] managers = new GraphicManager[1];
		GanttView[] views = new GanttView[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				var window = windows[0] = new MainRibbonFrame("Task row arrow", null);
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
				robot, true, "Task row arrow");
			SpreadSheet sheet = views[0].getSpreadSheet();
			Point[] point = new Point[1];
			int[] nameColumn = new int[1];
			SwingUtilities.invokeAndWait(() -> {
				for (int column = 0; column < sheet.getColumnCount(); column++)
					if (((com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel())
							.getFieldInViewColumn(column).isNameField())
						nameColumn[0] = column;
				var bounds = sheet.getCellRect(1, nameColumn[0], true);
				point[0] = new Point(bounds.x + bounds.width - 6, bounds.y + bounds.height / 2);
				SwingUtilities.convertPointToScreen(point[0], sheet);
			});
			robot.mouseMove(point[0].x, point[0].y);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "click a task cell");
			Color[][] clicked = new Color[1][];
			SwingUtilities.invokeAndWait(() -> {
				assertRowSelected(sheet, 1, nameColumn[0]);
				clicked[0] = backgrounds(sheet, 1);
			});

			press(robot, KeyEvent.VK_DOWN, false);
			SwingUtilities.invokeAndWait(() -> {
				assertRowSelected(sheet, 2, nameColumn[0]);
				assertArrayEquals(clicked[0], backgrounds(sheet, 2), "arrow and click highlight alike");
				assertNotEquals(backgrounds(sheet, 3)[0], backgrounds(sheet, 2)[0], "the row is highlighted");
			});

			press(robot, KeyEvent.VK_DOWN, true);
			SwingUtilities.invokeAndWait(() -> {
				assertArrayEquals(new int[] {2, 3}, sheet.getSelectedRows());
				assertArrayEquals(new int[] {nameColumn[0]}, sheet.getSelectedColumns());
			});
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				if (windows[0] != null) windows[0].dispose();
				if (managers[0] != null) managers[0].cleanUp();
			});
		}
	}

	private static void press(Robot robot, int key, boolean shift) throws Exception {
		if (shift) robot.keyPress(KeyEvent.VK_SHIFT);
		try {
			robot.keyPress(key);
			robot.keyRelease(key);
		} finally {
			if (shift) robot.keyRelease(KeyEvent.VK_SHIFT);
		}
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, KeyEvent.getKeyText(key));
	}

	private static void assertRowSelected(SpreadSheet sheet, int row, int column) {
		assertArrayEquals(new int[] {row}, sheet.getSelectedRows());
		assertArrayEquals(IntStream.range(0, sheet.getColumnCount()).toArray(), sheet.getSelectedColumns());
		assertEquals(row, sheet.getSelection().getActiveRow());
		assertEquals(column, sheet.getSelection().getActiveColumn());
	}

	private static Color[] backgrounds(SpreadSheet sheet, int row) {
		return IntStream.range(0, sheet.getColumnCount())
			.mapToObj(column -> sheet.prepareRenderer(sheet.getCellRenderer(row, column), row, column).getBackground())
			.toArray(Color[]::new);
	}
}
