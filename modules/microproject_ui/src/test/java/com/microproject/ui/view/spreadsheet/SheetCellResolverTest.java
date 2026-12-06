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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

class SheetCellResolverTest {
	@Test
	void resolvesAMovedColumnToItsFieldAndNode() throws Exception {
		Project project = createProject();
		NormalTask first = createTask(project, "First");
		createTask(project, "Second");
		SheetCellResolver[] resolverRef = new SheetCellResolver[1];
		SpreadSheet[] sheetRef = new SpreadSheet[1];
		int[] columns = new int[2];

		SwingUtilities.invokeAndWait(() -> {
			sheetRef[0] = createSheet(project);
			SpreadSheet sheet = sheetRef[0];
			columns[0] = viewColumnOf(sheet, "Field.name");
			sheet.getColumnModel().moveColumn(columns[0], sheet.getColumnCount() - 1);
			columns[1] = viewColumnOf(sheet, "Field.name");
			resolverRef[0] = SheetCellResolver.of(sheet);
		});

		assertTrue(columns[1] != columns[0], "the Name column must have moved");
		SheetCellResolver.Cell cell = resolverRef[0].resolve(0, columns[1]);
		assertNotNull(cell);
		assertEquals("Field.name", cell.field().getId());
		assertEquals(first, cell.node().getImpl());
		Field name = cell.field();
		SheetCellResolver.Cell byField = resolverRef[0].resolve(0, name);
		assertEquals(cell, byField);
		assertEquals("First", resolverRef[0].getValue(cell));
	}

	@Test
	void pasteWritesTheFieldUnderTheViewColumnAfterAColumnMove() throws Exception {
		Project project = createProject();
		NormalTask first = createTask(project, "First");
		SpreadSheet[] sheetRef = new SpreadSheet[1];
		boolean[] pasted = new boolean[1];

		SwingUtilities.invokeAndWait(() -> {
			sheetRef[0] = createSheet(project);
			SpreadSheet sheet = sheetRef[0];
			sheet.getColumnModel().moveColumn(viewColumnOf(sheet, "Field.name"), sheet.getColumnCount() - 1);
			pasted[0] = NodeListTransferable.pasteString("Renamed", sheet, 0, viewColumnOf(sheet, "Field.name"));
		});

		assertTrue(pasted[0]);
		assertEquals("Renamed", first.getName());
	}

	@Test
	void outOfRangeCellsDoNotResolve() throws Exception {
		Project project = createProject();
		createTask(project, "Only");
		SheetCellResolver[] resolverRef = new SheetCellResolver[1];
		int[] counts = new int[2];

		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet(project);
			resolverRef[0] = SheetCellResolver.of(sheet);
			counts[0] = sheet.getRowCount();
			counts[1] = sheet.getColumnCount();
		});

		assertNull(resolverRef[0].resolve(-1, 0));
		assertNull(resolverRef[0].resolve(counts[0], 0));
		assertNull(resolverRef[0].resolve(0, counts[1]));
		assertNull(resolverRef[0].resolve(0, (Field) null));
	}

	private static int viewColumnOf(SpreadSheet sheet, String fieldId) {
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			Field field = (Field) sheet.getColumnModel().getColumn(column).getIdentifier();
			if (fieldId.equals(field.getId()))
				return column;
		}
		throw new AssertionError("Missing column for " + fieldId);
	}

	private static Project createProject() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("resolver-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private static SpreadSheet createSheet(Project project) {
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "resolver-test", null);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.entry", true);
		return sheet;
	}
}
