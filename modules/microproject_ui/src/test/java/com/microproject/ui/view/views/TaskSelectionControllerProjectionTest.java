/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

class TaskSelectionControllerProjectionTest {
	@Test
	void explicitCellColumnsSurviveDeletionBeforeSelectedTask() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("selection", undo), undo);
		project.initialize(false, false);
		for (int index = 1; index <= 3; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName("Task " + index);
		}
		project.recalculate();

		var sheetReference = new AtomicReference<SpreadSheet>();
		var controllerReference = new AtomicReference<TaskSelectionController>();
		var cacheReference = new AtomicReference<NodeModelCache>();
		var referenceCacheReference = new AtomicReference<ReferenceNodeModelCache>();
		var selectedTaskReference = new AtomicReference<Object>();
		var earlierNodeReference = new AtomicReference<GraphicNode>();
		var selectedNodeReference = new AtomicReference<GraphicNode>();
		var selectedColumnIdsReference = new AtomicReference<List<String>>();
		var activeColumnIdReference = new AtomicReference<String>();
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "selection", null);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			Gantt gantt = new Gantt(project, "selection");
			gantt.setCache(cache);
			SelectionFollowTrigger follow = new SelectionFollowTrigger(() -> false, () -> {});
			controllerReference.set(new TaskSelectionController(gantt, sheet, follow));
			sheetReference.set(sheet);
			cacheReference.set(cache);
			referenceCacheReference.set(reference);
			earlierNodeReference.set((GraphicNode) cache.getElementAt(0));
			selectedTaskReference.set(((GraphicNode) cache.getElementAt(2)).getNode().getImpl());
			sheet.setRowSelectionInterval(2, 2);
			sheet.setColumnSelectionInterval(1, 2);
			sheet.getSelection().setActiveCellInRange(2, 1);
			selectedColumnIdsReference.set(selectedColumnIds(sheet));
			activeColumnIdReference.set(((SpreadSheetModel) sheet.getModel()).getFieldInViewColumn(1).getId());
			sheet.getColumnModel().moveColumn(1, 4);
			assertEquals(new HashSet<>(selectedColumnIdsReference.get()), new HashSet<>(selectedColumnIds(sheet)));
			for (int column = 0; column < sheet.getColumnCount(); column++) {
				if (activeColumnIdReference.get().equals(((SpreadSheetModel) sheet.getModel()).getFieldInViewColumn(column).getId())) {
					sheet.getSelection().setActiveCellInRange(2, column);
					break;
				}
			}
		});

		try {
			SwingUtilities.invokeAndWait(() -> cacheReference.get().deleteNodes(
				List.of(earlierNodeReference.get().getNode())));
			SwingUtilities.invokeAndWait(() -> {
				SpreadSheet sheet = sheetReference.get();
				assertEquals(1, sheet.getSelectedRowCount());
				assertEquals(new HashSet<>(selectedColumnIdsReference.get()), new HashSet<>(selectedColumnIds(sheet)));
				assertFalse(sheet.isRowHeaderSelectionActive());
				assertTrue(sheet.getSelection().hasExplicitCellRange());
				assertEquals(activeColumnIdReference.get(),
					((SpreadSheetModel) sheet.getModel()).getFieldInViewColumn(sheet.getCurrentViewColumn()).getId());
				assertSame(selectedTaskReference.get(), sheet.getNodeAtViewRow(sheet.getSelectedRow()).getImpl());
				selectedNodeReference.set((GraphicNode) sheet.getCache().getElementAt(sheet.convertRowIndexToModel(sheet.getSelectedRow())));
			});
			SwingUtilities.invokeAndWait(() -> cacheReference.get().deleteNodes(
				List.of(selectedNodeReference.get().getNode())));
			SwingUtilities.invokeAndWait(() -> assertEquals(0, sheetReference.get().getSelectedRowCount()));
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				controllerReference.get().close();
				sheetReference.get().cleanUp();
				cacheReference.get().close();
				referenceCacheReference.get().close();
			});
		}
	}

	private static List<String> selectedColumnIds(SpreadSheet sheet) {
		List<String> columns = new ArrayList<>();
		for (int column : sheet.getSelectedColumns()) {
			var field = ((SpreadSheetModel) sheet.getModel()).getFieldInViewColumn(column);
			if (field != null) columns.add(field.getId());
		}
		return columns;
	}
}
