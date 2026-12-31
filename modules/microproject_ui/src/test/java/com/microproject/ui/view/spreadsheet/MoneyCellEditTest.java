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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleSupplier;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** Issue #4091: money and rate cells refuse misread numbers, and typing and pasting give the same value. */
class MoneyCellEditTest {
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "en-US|1,5|1,234.5|$1,234.50", "ja-JP|1,5|1,234.5|\uffe51,234.5",
		"de-DE|1.5|1.234,5|1.234,50 \u20ac", "hi-IN|1,5|1,234.5|\u20b91,234.50" })
	void invalidTextIsRefusedAndValidTextCommitsOneUndoableValue(String locale, String wrongGrouping, String plain,
			String currency) throws Exception {
		Locale original = Locale.getDefault();
		var priorPresenter = Alert.class.getDeclaredField("presenter");
		priorPresenter.setAccessible(true);
		AlertPresenter prior = (AlertPresenter) priorPresenter.get(null);
		boolean client = Environment.isClientSide(), batch = Environment.isBatchMode();
		var alerts = new Alerts();
		try {
			Locale.setDefault(Locale.forLanguageTag(locale));
			Messages.reset();
			Environment.setClientSide(true);
			Environment.setBatchMode(false);
			Alert.setPresenter(alerts);
			String[] good = { plain, currency };
			SwingUtilities.invokeAndWait(() -> {
				verifyFixedCost(alerts.errors, wrongGrouping, good);
				verifyStandardRate(alerts.errors, wrongGrouping, good);
				verifyMaterialRate();
			});
		} finally {
			Alert.setPresenter(prior);
			Environment.setClientSide(client);
			Environment.setBatchMode(batch);
			Locale.setDefault(original);
			Messages.reset();
		}
	}

	private static void verifyFixedCost(List<Object> alerts, String wrongGrouping, String[] good) {
		Project project = project();
		NormalTask task = project.createScriptedTask();
		task.setName("Task");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		SpreadSheet sheet = sheet(NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()),
			SpreadSheetCategories.taskSpreadsheetCategory, "Field.fixedCost", true);
		verify(sheet, project, alerts, "Field.fixedCost", wrongGrouping, good, task::getFixedCost, "");
	}

	private static void verifyStandardRate(List<Object> alerts, String wrongGrouping, String[] good) {
		Project project = project();
		ResourceImpl resource = (ResourceImpl) project.getResourcePool().createScriptedResource();
		resource.setName("Worker");
		SpreadSheet sheet = sheet(
			NodeModelCacheFactory.createResourceNodeModelCache(project.getResourcePool(), project.getResourceModel()),
			SpreadSheetCategories.resourceSpreadsheetCategory, "Field.standardRate", false);
		verify(sheet, project, alerts, "Field.standardRate", wrongGrouping, good,
			() -> resource.getStandardRate().getValue() * 3_600_000D, "/h");
	}

	/** A material price is a plain amount: both routes accept the number and refuse any word after it. */
	private static void verifyMaterialRate() {
		Project project = project();
		ResourceImpl resource = (ResourceImpl) project.getResourcePool().createScriptedResource();
		resource.setName("Steel");
		resource.setResourceTypeKind(com.microproject.model.resource.ResourceType.Kind.MATERIAL);
		resource.setMaterialLabel("kg");
		SpreadSheet sheet = sheet(
			NodeModelCacheFactory.createResourceNodeModelCache(project.getResourcePool(), project.getResourceModel()),
			SpreadSheetCategories.resourceSpreadsheetCategory, "Field.standardRate", false);
		int column = 0;
		while (!"Field.standardRate".equals(((SpreadSheetModel) sheet.getModel()).getFieldInViewColumn(column).getId()))
			column++;
		assertTrue(edit(sheet, column, "7"));
		assertEquals(7, resource.getStandardRate().getValue(), 1e-9);
		assertTrue(NodeListTransferable.pasteString("8", sheet, 0, column));
		assertEquals(8, resource.getStandardRate().getValue(), 1e-9);
		for (String bad : new String[] { "9 junk", "9 kg", "9/h" }) {
			assertFalse(edit(sheet, column, bad), bad);
			assertFalse(NodeListTransferable.pasteString(bad, sheet, 0, column), bad);
		}
		assertEquals(8, resource.getStandardRate().getValue(), 1e-9);
	}

	private static void verify(SpreadSheet sheet, Project project, List<Object> alerts, String fieldId,
			String wrongGrouping, String[] good, DoubleSupplier value, String unit) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		int modelColumn = 1;
		while (!fieldId.equals(model.getFieldInColumn(modelColumn).getId()))
			modelColumn++;
		int column = sheet.convertColumnIndexToView(modelColumn);
		var controller = project.getUndoController();
		assertTrue(edit(sheet, column, "25" + unit), fieldId);
		assertEquals(25, value.getAsDouble(), 1e-6, fieldId);

		for (String bad : new String[] { wrongGrouping, wrongGrouping + unit, "5 junk", "junk" }) {
			controller.clear();
			alerts.clear();
			assertFalse(edit(sheet, column, bad), fieldId + " typed " + bad);
			assertEquals(1, alerts.size(), fieldId + " one warning for " + bad);
			assertEquals(25, value.getAsDouble(), 1e-6, fieldId + " typed " + bad);
			assertFalse(controller.canUndo(), fieldId + " no Undo entry for " + bad);

			int target = modelColumn;
			assertThrows(RuntimeException.class, () -> model.setValueAt(bad, 0, target), bad);
			assertFalse(NodeListTransferable.pasteString(bad, sheet, 0, column), fieldId + " pasted " + bad);
			assertEquals(25, value.getAsDouble(), 1e-6, fieldId + " pasted " + bad);
			assertFalse(controller.canUndo(), fieldId + " no Undo entry for pasted " + bad);
		}

		for (String text : good) {
			String typed = text + unit;
			assertTrue(edit(sheet, column, "25" + unit), fieldId);
			controller.clear();
			alerts.clear();
			assertTrue(edit(sheet, column, typed), fieldId + " typed " + typed);
			assertTrue(alerts.isEmpty(), typed);
			assertEquals(1234.5, value.getAsDouble(), 1e-6, fieldId + " typed " + typed);
			controller.undo();
			assertEquals(25, value.getAsDouble(), 1e-6, fieldId + " undo " + typed);
			assertTrue(NodeListTransferable.pasteString(typed, sheet, 0, column), fieldId + " pasted " + typed);
			assertEquals(1234.5, value.getAsDouble(), 1e-6, fieldId + " pasted " + typed);
		}
	}

	private static Project project() {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("money-edit", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static SpreadSheet sheet(ReferenceNodeModelCache reference, String category, String fieldId, boolean task) {
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "money-edit", null);
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(category);
		var fields = new SpreadSheetFieldArray();
		fields.addField("Field.name");
		fields.addField(fieldId);
		sheet.setCache(cache, fields, fields.getCellStyle(), fields.getActionList());
		cache.update();
		var context = new com.microproject.field.FieldContext();
		context.setLeftAssociation(true);
		context.setTaskSheetUpdate(task);
		((SpreadSheetModel) sheet.getModel()).setFieldContext(context);
		return sheet;
	}

	private static boolean edit(SpreadSheet sheet, int column, String text) {
		assertTrue(sheet.editCellAt(0, column));
		((JTextField) sheet.getEditorComponent()).setText(text);
		boolean stopped = sheet.getCellEditor().stopCellEditing();
		if (sheet.isEditing())
			sheet.getCellEditor().cancelCellEditing();
		return stopped;
	}

	private static final class Alerts implements AlertPresenter {
		final List<Object> errors = new ArrayList<>();
		@Override public void warn(Object message, Object parent) { errors.add(message); }
		@Override public void error(Object message, Object parent) { errors.add(message); }
		@Override public int confirmYesNo(Object message) { return Alert.NO_OPTION; }
		@Override public int confirm(Object message) { return Alert.CANCEL_OPTION; }
		@Override public boolean okCancel(Object message) { return false; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { errors.add(message); }
	}
}
