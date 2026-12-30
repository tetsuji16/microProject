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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.JComboBox;
import javax.swing.SwingUtilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.field.Field;
import com.microproject.field.FieldTextParser;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.ui.view.spreadsheet.editor.YesNoComboBoxEditor;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/**
 * Issues #3978 and #3974: in a localized task sheet the Yes/No list, typed or pasted text
 * and Undo/Redo agree on the value behind each label.
 */
class YesNoLocaleSheetTest {
	private static final String FIELD = "Field.effortDriven";

	@ParameterizedTest
	@CsvSource({ "en,Yes,No,No", "ja,はい,いいえ,いいえ", "km,បាទ/ចាស,ទេ,ទេ", "km,បាទ/ចាស,ទេ,បាទ/ចាស ឬទេ",
		"ta,ஆம்,இல்லை,முடியாது " })
	void listPasteAndUndoUseTheLocalizedAnswers(String language, String yes, String no, String typedNo)
			throws Exception {
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag(language));
			Messages.reset();
			SwingUtilities.invokeAndWait(() -> verify(yes, no, typedNo));
		} finally {
			Locale.setDefault(original);
			Messages.reset();
		}
	}

	private static void verify(String yes, String no, String typedNo) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("yes-no-locale", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Task");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		task.setEffortDriven(false);
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "yes-no-locale", null);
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
		Field field = model.getFieldInColumn(modelColumn);

		var editor = new YesNoComboBoxEditor(FIELD);
		JComboBox<?> combo = (JComboBox<?>) editor.getTableCellEditorComponent(sheet, Boolean.FALSE, true, 0, column);
		List<Object> items = new ArrayList<>();
		for (int index = 0; index < combo.getItemCount(); index++)
			items.add(combo.getItemAt(index));
		assertEquals(List.of(yes, no), items);
		assertEquals(no, combo.getSelectedItem());
		combo.setSelectedIndex(0);
		model.setValueAt(editor.getCellEditorValue(), 0, modelColumn);
		assertTrue(task.isEffortDriven(), "the chosen Yes is stored");

		assertFalse(parse(field, typedNo));
		assertTrue(NodeListTransferable.pasteString(typedNo, sheet, 0, column));
		assertFalse(task.isEffortDriven(), "the pasted No is stored");
		project.getUndoController().undo();
		assertTrue(task.isEffortDriven());
		project.getUndoController().redo();
		assertFalse(task.isEffortDriven());

		assertTrue(NodeListTransferable.pasteString(yes, sheet, 0, column));
		assertTrue(task.isEffortDriven(), "the pasted Yes is stored");
	}

	private static boolean parse(Field field, String text) {
		try {
			return FieldTextParser.parseYesNo(field.getId(), text);
		} catch (com.microproject.field.FieldParseException e) {
			throw new AssertionError(text, e);
		}
	}
}
