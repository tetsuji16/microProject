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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Iterator;
import java.util.ArrayList;

import javax.swing.SwingUtilities;
import javax.swing.table.TableColumn;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class SpreadSheetUtilsTest {
	private static void assertSameFields(java.util.List<Field> expected, java.util.List<Field> actual) {
		assertEquals(expected.size(), actual.size());
		for (int i = 0; i < expected.size(); i++)
			assertSame(expected.get(i), actual.get(i), "field at " + i);
	}

	@Test
	void usageSpreadsheetCategoriesExposeCombinedFieldLists() {
		FieldDictionary dictionary = FieldDictionary.getInstance();

		assertSameFields(dictionary.getTaskAndAssignmentFields(),
			SpreadSheetUtils.getFieldsForCategory(SpreadSheetCategories.taskAssignmentSpreadsheetCategory));
		assertSameFields(dictionary.getResourceAndAssignmentFields(),
			SpreadSheetUtils.getFieldsForCategory(SpreadSheetCategories.resourceAssignmentSpreadsheetCategory));
		assertSameFields(dictionary.getAssignmentFields(),
			SpreadSheetUtils.getFieldsForCategory(SpreadSheetCategories.timesheetSpreadsheetCategory));
	}

	@Test
	void filteredAssignmentSpreadsheetKeepsTheRequestedColumnCategory() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			DataFactoryUndoController undoController = new DataFactoryUndoController();
			Project project = Project.createProject(
				ResourcePool.createRourcePool("filtered-category", undoController), undoController);
			ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				reference, "View.ResourceInformation.Assignments", null);

			SpreadSheet sheet = SpreadSheetUtils.createFilteredSpreadsheet(cache,
				SpreadSheetCategories.taskAssignmentSpreadsheetCategory,
				"Spreadsheet.Assignment.taskUsage", false, new String[] { "Delete" });

			assertEquals(SpreadSheetCategories.taskAssignmentSpreadsheetCategory, sheet.getSpreadSheetCategory());
			assertSameFields(FieldDictionary.getInstance().getTaskAndAssignmentFields(), sheet.getAvailableFields());
			assertEquals("Delete", sheet.getActionList()[0]);
			sheet.cleanUp();
		});
	}

	@Test
	void delaySpreadsheetResolvesFromConfiguredTaskFieldArray() {
		SpreadSheetFieldArray fieldArray = SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.delay");

		assertNotNull(fieldArray);
		assertTrue(indexOf(fieldArray, "Field.delay") > 0);
		assertTrue(indexOf(fieldArray, "Field.levelingDelay") > indexOf(fieldArray, "Field.delay"));
		assertTrue(indexOf(fieldArray, "Field.predecessors") > indexOf(fieldArray, "Field.levelingDelay"));
		assertTrue(indexOf(fieldArray, "Field.resourceNames") > indexOf(fieldArray, "Field.predecessors"));
	}

	@Test
	void existingTaskSpreadsheetsStillResolve() {
		assertNotNull(SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.entry"));
		assertNotNull(SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.tracking"));
		assertNotNull(SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.usage"));
	}

	@Test
	void trackingSpreadsheetKeepsTaskIndicatorsVisible() {
		SpreadSheetFieldArray fields = SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.tracking");

		assertTrue(indexOf(fields, "Field.indicators") > indexOf(fields, "Field.id"));
		assertTrue(indexOf(fields, "Field.indicators") < indexOf(fields, "Field.name"));
	}

	@Test
	void viewColumnResolutionFollowsColumnsAfterReordering() {
		SpreadSheetFieldArray fields = SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.entry");
		SpreadSheetColumnModel columns = new SpreadSheetColumnModel(fields);
		for (int i = 0; i < 3; i++)
			columns.addColumn(new TableColumn(i));

		Field firstDisplayed = (Field) fields.get(1);
		Field secondDisplayed = (Field) fields.get(2);
		assertSame(firstDisplayed, columns.getFieldInViewColumn(0));
		assertSame(secondDisplayed, columns.getFieldInViewColumn(1));

		columns.moveColumn(0, 1);
		assertSame(secondDisplayed, columns.getFieldInViewColumn(0));
		assertSame(firstDisplayed, columns.getFieldInViewColumn(1));
	}

	@Test
	void usageSpreadsheetsStillResolve() {
		assertNotNull(SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.taskAssignmentSpreadsheetCategory,
			"Spreadsheet.Assignment.taskUsage"));
		assertNotNull(SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.resourceAssignmentSpreadsheetCategory,
			"Spreadsheet.Assignment.resourceUsage"));
		assertNotNull(SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.timeSpreadsheetCategory,
			"Spreadsheet.TaskUsage.default"));
		assertNotNull(SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.timeSpreadsheetCategory,
			"Spreadsheet.ResourceUsage.default"));
	}

	@Test
	void clearingAnUninitializedSpreadsheetDoesNotAssumeACommonModel() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			try {
				sheet.clearActions();
			} finally {
				sheet.cleanUp();
			}
		});
	}

	@Test
	void taskColumnMinimumWidthsProtectReadableValues() {
		assertTrue(SpreadSheetColumnModel.minimumReadableWidth("Field.name") >= 140);
		assertTrue(SpreadSheetColumnModel.minimumReadableWidth("Field.duration") >= 60);
		assertTrue(SpreadSheetColumnModel.minimumReadableWidth("Field.start") >= 100);
		assertTrue(SpreadSheetColumnModel.minimumReadableWidth("Field.finish") >= 100);
	}

	@Test
	void savedWidthsAndManualFlagsSurviveColumnRebuild() {
		SpreadSheetFieldArray fields = SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.entry").clone();
		fields.setWidths(new ArrayList<>(java.util.List.of(-1, 275, 81)));
		fields.setManualWidths(new ArrayList<>(java.util.List.of(false, true, false)));

		SpreadSheetColumnModel columns = new SpreadSheetColumnModel(fields);
		columns.applySavedWidthConfiguration(fields);
		for (int i = 0; i < 3; i++) columns.addColumn(new TableColumn(i));
		columns.restoreSavedWidths();

		assertEquals(275, columns.getColumn(0).getWidth());
		assertTrue(columns.isWidthManuallyAdjusted(fields.get(1).getId()));
		assertEquals(Math.max(81, SpreadSheetColumnModel.minimumReadableWidth(fields.get(2).getId())),
			columns.getColumn(1).getWidth());
	}

	@Test
	void malformedSavedWidthMetadataIsIgnoredSafely() {
		SpreadSheetFieldArray fields = SpreadSheetFieldArray.getFromId(
			SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.entry").clone();
		fields.setWidths(new ArrayList<>(java.util.List.of(-1, -20)));
		fields.setManualWidths(new ArrayList<>(java.util.List.of(false, true)));

		SpreadSheetColumnModel columns = new SpreadSheetColumnModel(fields);
		columns.applySavedWidthConfiguration(fields);
		for (int i = 0; i < 3; i++) columns.addColumn(new TableColumn(i));
		columns.restoreSavedWidths();

		assertTrue(columns.getColumn(0).getWidth() >= SpreadSheetColumnModel.minimumReadableWidth(fields.get(1).getId()));
		assertFalse(columns.isWidthManuallyAdjusted(fields.get(1).getId()));
	}


	private static int indexOf(SpreadSheetFieldArray fieldArray, String fieldId) {
		int index = 0;
		for (Iterator i = fieldArray.iterator(); i.hasNext(); index++) {
			Field field = (Field) i.next();
			if (fieldId.equals(field.getId())) {
				return index;
			}
		}
		return -1;
	}
}
