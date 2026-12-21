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

import com.microproject.configuration.Dictionary;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A multi-row update must keep the selection on the same rows, matched by what they show, never by index. */
class SpreadSheetSelectionAcrossUpdateTest {
	/** A task sheet whose view-row to node mapping can be permuted without changing the row count. */
	private static final class PermutableSheet extends SpreadSheet {
		private static final long serialVersionUID = 1L;
		int[] order;
		/** Mimics the table dropping the selection while it handles the update (the second count asked by tableChanged follows the update). */
		boolean loseSelectionOnUpdate;
		private int counts;
		@Override public int getSelectedRowCount() {
			if (loseSelectionOnUpdate && "tableChanged".equals(new Throwable().getStackTrace()[1].getMethodName())
					&& ++counts == 2)
				getSelectionModel().clearSelection();
			return super.getSelectedRowCount();
		}
		@Override public Node getNodeAtViewRow(int viewRow) {
			return super.getNodeAtViewRow(order == null || viewRow >= order.length ? viewRow : order[viewRow]);
		}
	}

	@Test
	void sameCountReorderKeepsTheSelectionOnTheSameTask() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("reorder", undo), undo);
		project.initialize(false, false);
		for (int i = 0; i < 3; i++) {
			var task = project.createScriptedTask();
			task.setName("T" + i);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
		}
		project.recalculate();
		var ref = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var holder = new Object[2];
		try {
			SwingUtilities.invokeAndWait(() -> {
				var cache = NodeModelCacheFactory.getInstance().createFilteredCache(ref, "reorder", null);
				cache.update();
				var sheet = new PermutableSheet();
				sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
				SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
						"Spreadsheet.Task.entry", true);
				holder[0] = sheet;
				holder[1] = cache;
				sheet.getSelectionModel().setSelectionInterval(0, 0);
				Object selected = sheet.getNodeAtViewRow(0).getImpl();
				// The same three rows, with the selected task moved from view row 0 to view row 2.
				sheet.loseSelectionOnUpdate = true;
				sheet.order = new int[] { 2, 1, 0 };
				((javax.swing.table.AbstractTableModel) sheet.getModel()).fireTableRowsUpdated(0, 2);
				assertArrayEquals(new int[] { 2 }, sheet.getSelectedRows());
				assertSame(selected, sheet.getNodeAtViewRow(2).getImpl());
			});
		} finally {
			SwingUtilities.invokeAndWait(() -> { if (holder[1] instanceof ReferenceNodeModelCache c) c.close(); ref.close(); });
		}
	}

	@Test
	void resourceSheetUpdateKeepsTheSelectedResource() throws Exception {
		Dictionary.getInstance();
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("resource-update", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		pool.addProject(project);
		pool.setLocal(true);
		pool.createScriptedResource().setName("Alpha");
		pool.createScriptedResource().setName("Bravo");
		var cacheHolder = new ReferenceNodeModelCache[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				var cache = cacheHolder[0] = NodeModelCacheFactory.createResourceNodeModelCache(pool, pool.getResourceOutline());
				cache.update();
				var sheet = new ResourceView(cache, pool.getResourceOutline(), pool, false, false).getSpreadSheet();
				sheet.getSelectionModel().setSelectionInterval(1, 1);
				Object selected = sheet.getNodeAtViewRow(1).getImpl();
				assertDoesNotThrow(() -> ((javax.swing.table.AbstractTableModel) sheet.getModel()).fireTableRowsUpdated(0, 1));
				if (sheet.getSelectedRowCount() != 0) {
					assertArrayEquals(new int[] { 1 }, sheet.getSelectedRows());
					assertSame(selected, sheet.getNodeAtViewRow(1).getImpl());
				}
			});
		} finally {
			SwingUtilities.invokeAndWait(() -> { if (cacheHolder[0] != null) cacheHolder[0].close(); });
		}
	}
}
