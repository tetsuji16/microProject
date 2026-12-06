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
import com.microproject.ui.view.views.SearchContext;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/**
 * Find and Replace &gt; Replace All on a real task sheet (#2059). A replaced name can move its row (name
 * sort) or hide it (name filter), so a scan that follows row indexes while it writes skips tasks and
 * replaces others twice. View and model indexes differ only when columns are moved or a sort or filter is
 * active, so each case runs in all of those layouts. Every matching task is replaced exactly once.
 */
class SheetReplaceAllViewIndexTest {
	private enum Layout { PLAIN, COLUMNS_MOVED, SORTED, FILTERED }

	/** The replacement contains the search text, so a second pass over a replaced task would show. */
	@ParameterizedTest
	@EnumSource(Layout.class)
	void replacementContainingTheSearchTextIsAppliedOncePerTask(Layout layout) throws Exception {
		assertReplaceAll(layout, "x", "xx", List.of("xx1", "xx2", "xx3", "m"));
	}

	/** The replaced task moves away from its scan position, so a row-index scan misses its neighbour. */
	@ParameterizedTest
	@EnumSource(Layout.class)
	void replacedTasksThatMoveDoNotHideTheRemainingOnes(Layout layout) throws Exception {
		assertReplaceAll(layout, "x", "y", List.of("y1", "y2", "y3", "m"));
	}

	private static void assertReplaceAll(Layout layout, String search, String replacement, List<String> expected)
			throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			DataFactoryUndoController undoController = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("replace-view", undoController),
				undoController);
			project.initialize(false, false);
			List<NormalTask> all = List.of(createTask(project, "x1"), createTask(project, "x2"),
				createTask(project, "x3"), createTask(project, "m"));
			Field nameField = FieldDictionary.getInstance().getFieldFromId("Field.name");
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()),
				"replace-view-" + layout + replacement, transformer -> {
					ViewTransformer view = (ViewTransformer) transformer;
					if (layout == Layout.SORTED)
						view.setTaskSortSpec(new TaskSortSpec(List.of(new TaskSortSpec.Key("Sorter.Name", true)), true));
					else if (layout == Layout.FILTERED) {
						// A replaced name no longer passes the filter, so the row leaves the sheet.
						ColumnValueFilter filter = new ColumnValueFilter(nameField);
						filter.setAcceptedValues(List.of("x1", "x2", "x3"), false, false);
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

			SearchContext context = new SearchContext() { };
			context.setField(nameField);
			context.setSearchValue(search);
			int replaced = sheet.replace(context, replacement, true);

			assertEquals(expected, all.stream().map(NormalTask::getName).toList(),
				layout + ": every matching task is replaced exactly once");
			assertEquals(3, replaced, layout + ": three cells are reported as changed");
		});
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
