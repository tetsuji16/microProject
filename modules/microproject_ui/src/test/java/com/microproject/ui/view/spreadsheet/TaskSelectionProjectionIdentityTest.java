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
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

class TaskSelectionProjectionIdentityTest {
	@Test
	void selectedTaskIdentitySurvivesDeletingAnEarlierProjectedRow() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("selection-projection", undo), undo);
		project.initialize(false, false);
		for (int index = 1; index <= 3; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Task " + index);
		}
		project.recalculate();

		SpreadSheet[] sheetRef = new SpreadSheet[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "selection-projection", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			sheetRef[0] = sheet;
		});
		SpreadSheet sheet = sheetRef[0];
		Object[] selectedTask = new Object[1];
		GraphicNode[] retainedNode = new GraphicNode[1];
		GraphicNode[] earlierNode = new GraphicNode[1];
		SwingUtilities.invokeAndWait(() -> {
			earlierNode[0] = (GraphicNode) sheet.getCache().getElementAt(0);
			var retained = (GraphicNode) sheet.getCache().getElementAt(1);
			retainedNode[0] = retained;
			selectedTask[0] = retained.getNode().getImpl();
			int selectedRow = sheet.getCache().getRowAt(retained);
			int selectedColumn = Math.min(1, sheet.getColumnCount() - 1);
			sheet.setSize(1000, 300);
			Rectangle cell = sheet.getCellRect(selectedRow, selectedColumn, true);
			sheet.handleTableMousePressed(new MouseEvent(sheet, MouseEvent.MOUSE_PRESSED,
				System.currentTimeMillis(), 0, cell.x + cell.width / 2, cell.y + cell.height / 2, 1, false,
				MouseEvent.BUTTON1));
		});
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(1, sheet.getSelectedRow());
			assertSame(selectedTask[0], sheet.getSelectedGraphicNodes().getFirst().getNode().getImpl());
			sheet.getCache().deleteNodes(List.of(earlierNode[0].getNode()));
		});
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(0, sheet.getSelectedRow());
			assertSame(retainedNode[0], sheet.getSelectedGraphicNodes().getFirst());
			assertSame(selectedTask[0], sheet.getSelectedGraphicNodes().getFirst().getNode().getImpl());
			sheet.getCache().deleteNodes(List.of(retainedNode[0].getNode()));
		});
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(0, sheet.getSelectedRowCount());
			assertEquals(List.of(), sheet.getSelectedGraphicNodes());
		});
	}
}
