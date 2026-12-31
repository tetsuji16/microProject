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

import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.ui.view.spreadsheet.editor.SpinEditor;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** Issue #4038: direct cell editing, paste and spinners refuse the same percent text. */
class PercentCellEditTest {
	private static final String FIELD = "Field.percentComplete";

	@ParameterizedTest
	@CsvSource({ "en-US,50.5%,'12,5%'", "ja-JP,50.5%,'12,5%'", "de-DE,'50,5%',12.5%" })
	void invalidTextIsRefusedAndValidTextCommitsOneUndoableValue(String locale, String fraction,
			String wrongGrouping) throws Exception {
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
			SwingUtilities.invokeAndWait(() -> verify(alerts.errors, fraction, wrongGrouping));
		} finally {
			Alert.setPresenter(prior);
			Environment.setClientSide(client);
			Environment.setBatchMode(batch);
			Locale.setDefault(original);
			Messages.reset();
		}
	}

	private static void verify(List<Object> alerts, String fraction, String wrongGrouping) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("percent-edit", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Task");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "percent-edit", null);
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		var fields = new SpreadSheetFieldArray();
		fields.addField("Field.name");
		fields.addField(FIELD);
		sheet.setCache(cache, fields, fields.getCellStyle(), fields.getActionList());
		cache.update();
		var context = new com.microproject.field.FieldContext();
		context.setLeftAssociation(true);
		context.setTaskSheetUpdate(true);
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		model.setFieldContext(context);
		int modelColumn = 1;
		while (!FIELD.equals(model.getFieldInColumn(modelColumn).getId()))
			modelColumn++;
		int column = sheet.convertColumnIndexToView(modelColumn);
		Field field = Configuration.getFieldFromId(FIELD);
		var controller = project.getUndoController();
		model.setValueAt("25", 0, modelColumn);

		for (String bad : new String[] { "-50%", "150%", "51%%", "51 % extra", "50 junk", "junk", wrongGrouping }) {
			undo.clear();
			alerts.clear();
			assertFalse(edit(sheet, column, bad), "typed " + bad);
			assertEquals(1, alerts.size(), "one warning for " + bad);
			assertFalse(String.valueOf(alerts.getFirst()).contains("Exception"), String.valueOf(alerts.getFirst()));
			assertEquals(0.25, task.getPercentComplete(), 1e-9, "typed " + bad);
			assertFalse(controller.canUndo(), "no Undo entry for " + bad);

			int target = modelColumn;
			assertThrows(RuntimeException.class, () -> model.setValueAt(bad, 0, target), bad);
			assertFalse(NodeListTransferable.pasteString(bad, sheet, 0, column), "pasted " + bad);
			assertThrows(Exception.class, () -> field.validateValue(spinner(field, bad), context), "spinner " + bad);
			assertEquals(0.25, task.getPercentComplete(), 1e-9, bad);
			assertFalse(controller.canUndo(), "no Undo entry for " + bad);
		}

		undo.clear();
		edit(sheet, column, "");
		assertEquals(0.25, task.getPercentComplete(), 1e-9, "empty text");
		assertFalse(controller.canUndo());
		assertTrue(sheet.editCellAt(0, column));
		((JTextField) sheet.getEditorComponent()).setText("99%");
		sheet.getCellEditor().cancelCellEditing();
		assertEquals(0.25, task.getPercentComplete(), 1e-9, "cancel");
		assertFalse(controller.canUndo());

		String[] texts = { "50", "50%", "50 %", "50\u00a0%", "0%", "100%", fraction };
		double[] values = { 0.5, 0.5, 0.5, 0.5, 0, 1, 0.505 };
		for (int i = 0; i < texts.length; i++) {
			model.setValueAt("25", 0, modelColumn);
			undo.clear();
			alerts.clear();
			assertTrue(edit(sheet, column, texts[i]), "typed " + texts[i]);
			assertTrue(alerts.isEmpty(), texts[i]);
			assertEquals(values[i], task.getPercentComplete(), 1e-9, "typed " + texts[i]);
			assertEquals(values[i], ((Number) spinner(field, texts[i])).doubleValue(), 1e-9, "spinner " + texts[i]);
			controller.undo();
			assertEquals(0.25, task.getPercentComplete(), 1e-9, "undo " + texts[i]);
			controller.redo();
			assertEquals(values[i], task.getPercentComplete(), 1e-9, "redo " + texts[i]);
		}
	}

	private static boolean edit(SpreadSheet sheet, int column, String text) {
		assertTrue(sheet.editCellAt(0, column));
		((JTextField) sheet.getEditorComponent()).setText(text);
		boolean stopped = sheet.getCellEditor().stopCellEditing();
		if (sheet.isEditing())
			sheet.getCellEditor().cancelCellEditing();
		return stopped;
	}

	private static Object spinner(Field field, String text) {
		var spinner = SpinEditor.getJSpinnerInstance(field, 0.25, false);
		((javax.swing.JSpinner.DefaultEditor) spinner.getEditor()).getTextField().setText(text);
		try {
			return SpinEditor.parseValue(spinner, field);
		} catch (java.text.ParseException e) {
			throw new IllegalArgumentException(e);
		}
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
