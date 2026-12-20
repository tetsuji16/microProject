/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.util.CalendarDisplayPreference;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.DateRenderer;
import com.microproject.undo.DataFactoryUndoController;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import static org.junit.jupiter.api.Assertions.*;

class SecondaryCalendarTaskSheetGuiAcceptanceTest {
	@Test
	void taskDateFitsBothLinesAndGanttRowsStayAlignedAfterToggle() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires a desktop");
		var previous = CalendarDisplayPreference.current();
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("secondary-calendar", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		task.setName("Calendar example");
		project.recalculate();
		var start = task.getStart();
		MainRibbonFrame[] window = new MainRibbonFrame[1];
		GraphicManager[] manager = new GraphicManager[1];
		GanttView[] view = new GanttView[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				CalendarDisplayPreference.select(CalendarDisplayPreference.GREGORIAN);
				window[0] = new MainRibbonFrame("Alternate calendar", null);
				manager[0] = new GraphicManager(window[0]);
				window[0].setGraphicManager(manager[0]);
				manager[0].initView();
				DocumentFrame document = manager[0].addProjectFrame(project);
				window[0].setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
				window[0].setVisible(true);
				document.activateGanttView();
				view[0] = (GanttView) document.getActiveTopView();
			});
			SpreadSheet sheet = view[0].getSpreadSheet();
			var robot = new GuiRobot();
			GuiAcceptanceSupport.activateAndAwaitRenderedWindow(window[0], window[0].getContentPane(), robot,
				true, "secondary calendar task sheet");
			int[] cell = new int[3]; // row, column, original height
			SwingUtilities.invokeAndWait(() -> {
				var model = (SpreadSheetModel) sheet.getModel();
				cell[0] = -1;
				cell[1] = -1;
				for (int row = 0; row < sheet.getRowCount(); row++) {
					var node = model.getNode(sheet.convertRowIndexToModel(row));
					if (node != null && node.getNode().getImpl() == task) { cell[0] = row; break; }
				}
				for (int column = 0; column < sheet.getColumnCount(); column++) {
					if ("Field.start".equals(model.getFieldInViewColumn(column).getId())) { cell[1] = column; break; }
				}
				assertTrue(cell[0] >= 0 && cell[1] >= 0, "start date cell not found");
				cell[2] = sheet.getRowHeight(cell[0]);
				sheet.scrollRectToVisible(sheet.getCellRect(cell[0], cell[1], true));
				CalendarDisplayPreference.select(CalendarDisplayPreference.JAPANESE);
			});
			GuiAcceptanceSupport.await(() -> sheet.getRowHeight(cell[0]) > cell[2]
				&& sheet.getRowHeight(cell[0]) == view[0].getGantt().getRowHeights().heightOf(cell[0]),
				"measured date height did not reach both views");
			Point[] target = new Point[1];
			SwingUtilities.invokeAndWait(() -> {
				var renderer = assertInstanceOf(DateRenderer.class,
					sheet.prepareRenderer(sheet.getCellRenderer(cell[0], cell[1]), cell[0], cell[1]));
				assertTrue(renderer.hasSecondaryLine());
				var rect = sheet.getCellRect(cell[0], cell[1], false);
				assertTrue(rect.height >= renderer.getPreferredSize().height, "row clips the date labels");
				var visible = rect.intersection(sheet.getVisibleRect());
				assertFalse(visible.isEmpty());
				var origin = sheet.getLocationOnScreen();
				target[0] = new Point(origin.x + (int) visible.getCenterX(), origin.y + (int) visible.getCenterY());
			});
			robot.mouseMove(target[0].x, target[0].y);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			robot.keyPress(KeyEvent.VK_F2);
			robot.keyRelease(KeyEvent.VK_F2);
			GuiAcceptanceSupport.await(sheet::isEditing, "F2 did not open the date editor");
			SwingUtilities.invokeAndWait(() -> {
				assertEquals(cell[1], sheet.getEditingColumn());
				Object edit = sheet.getCellEditor().getCellEditorValue();
				assertFalse(String.valueOf(edit).contains("<html>"), "editable value contains presentation markup");
				sheet.getCellEditor().cancelCellEditing();
				CalendarDisplayPreference.select(CalendarDisplayPreference.GREGORIAN);
				assertEquals(start, task.getStart());
			});
			GuiAcceptanceSupport.await(() -> sheet.getRowHeight(cell[0]) == cell[2]
				&& view[0].getGantt().getRowHeights().heightOf(cell[0]) == cell[2],
				"turning the alternate calendar off must restore both row heights");
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				CalendarDisplayPreference.select(previous);
				if (window[0] != null) window[0].dispose();
				if (manager[0] != null) manager[0].cleanUp();
			});
		}
	}
}
