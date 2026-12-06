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

import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.filtering.ColumnValueFilter;
import com.microproject.node.transform.sorting.TaskSortSpec;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/**
 * Edit &gt; Fill on a real task sheet (#2058). View and model column indexes, and view and model row indexes,
 * differ only when columns are moved or a sort or filter is active, so each case runs in all of those layouts.
 * The tasks a fill touches are the ones selected before it began, whatever a write does to the rows.
 */
class SheetFillViewIndexTest {
	private enum Layout { PLAIN, COLUMNS_MOVED, SORTED, FILTERED }

	@ParameterizedTest
	@EnumSource(Layout.class)
	void fillDownCopiesTheFirstSelectedNameIntoTheSelectedTasks(Layout layout) throws Exception {
		assertFill(layout, FillCommand.FillDirection.DOWN);
	}

	@ParameterizedTest
	@EnumSource(Layout.class)
	void fillUpCopiesTheLastSelectedNameIntoTheSelectedTasks(Layout layout) throws Exception {
		assertFill(layout, FillCommand.FillDirection.UP);
	}

	private static void assertFill(Layout layout, FillCommand.FillDirection direction) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			DataFactoryUndoController undoController = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("fill-view", undoController),
				undoController);
			project.initialize(false, false);
			// Created out of name order so that a sorted sheet shows them in a different order.
			List<NormalTask> all = new ArrayList<>(List.of(createTask(project, "C"), createTask(project, "A"),
				createTask(project, "B"), createTask(project, "Hidden")));
			Field nameField = FieldDictionary.getInstance().getFieldFromId("Field.name");
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()),
				"fill-view-" + layout + direction, transformer -> {
					ViewTransformer view = (ViewTransformer) transformer;
					if (layout == Layout.SORTED)
						view.setTaskSortSpec(new TaskSortSpec(List.of(new TaskSortSpec.Key("Sorter.Name", true)), true));
					else if (layout == Layout.FILTERED) {
						ColumnValueFilter filter = new ColumnValueFilter(nameField);
						filter.setAcceptedValues(List.of("A", "B", "C"), false, false);
						view.setHiddenFilter(filter);
					}
				});
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			cache.update();
			if (layout == Layout.COLUMNS_MOVED)
				sheet.getColumnModel().moveColumn(viewColumnOf(sheet, "Field.name"), sheet.getColumnCount() - 1);

			// Select the first three displayed rows of the Name column and note which tasks they show.
			List<NormalTask> selected = new ArrayList<>();
			for (int row = 0; row < 3; row++)
				selected.add(taskAtViewRow(sheet, row));
			int nameColumn = viewColumnOf(sheet, "Field.name");
			if (layout == Layout.COLUMNS_MOVED)
				assertEquals(sheet.getColumnCount() - 1, nameColumn, "the Name column must be the last view column");
			NormalTask source = direction == FillCommand.FillDirection.DOWN ? selected.get(0) : selected.get(2);
			String sourceName = source.getName();
			List<String> expected = new ArrayList<>();
			for (NormalTask task : all)
				expected.add(selected.contains(task) ? sourceName : task.getName());

			sheet.setRowSelectionInterval(0, 2);
			sheet.setColumnSelectionInterval(nameColumn, nameColumn);
			sheet.fillSelection(direction);

			assertEquals(expected, all.stream().map(NormalTask::getName).toList(),
				layout + " " + direction + ": every selected task takes the source name and no other task changes");
		});
	}

	private static NormalTask taskAtViewRow(SpreadSheet sheet, int viewRow) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		return (NormalTask) model.getObjectInRow(sheet.convertRowIndexToModel(viewRow));
	}

	private static int viewColumnOf(SpreadSheet sheet, String fieldId) {
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			Field field = (Field) sheet.getColumnModel().getColumn(column).getIdentifier();
			if (fieldId.equals(field.getId()))
				return column;
		}
		throw new AssertionError("Missing column for " + fieldId);
	}

	private static NormalTask createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}
}
