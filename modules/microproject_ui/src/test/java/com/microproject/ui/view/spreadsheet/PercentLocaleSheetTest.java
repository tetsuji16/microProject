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

import java.util.Locale;

import javax.swing.SwingUtilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** Issue #4034: typed and pasted percent text reaches the task in a localized task sheet. */
class PercentLocaleSheetTest {
	private static final String FIELD = "Field.percentComplete";

	@ParameterizedTest
	@CsvSource({ "de-DE,'50,5%'", "en-US,50.5%", "ja-JP,50.5%" })
	void typedAndPastedPercentSpellingsSetTheExactValue(String locale, String fraction) throws Exception {
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag(locale));
			Messages.reset();
			SwingUtilities.invokeAndWait(() -> verify(fraction));
		} finally {
			Locale.setDefault(original);
			Messages.reset();
		}
	}

	private static void verify(String fraction) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("percent-locale", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Task");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "percent-locale", null);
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

		String[] texts = { "50", "50%", "50 %", "50\u00a0%", "0%", "100%", fraction };
		double[] values = { 0.5, 0.5, 0.5, 0.5, 0, 1, 0.505 };
		for (int i = 0; i < texts.length; i++) {
			model.setValueAt("25", 0, modelColumn);
			model.setValueAt(texts[i], 0, modelColumn);
			assertEquals(values[i], task.getPercentComplete(), 1e-9, "typed " + texts[i]);
			model.setValueAt("25", 0, modelColumn);
			assertTrue(NodeListTransferable.pasteString(texts[i], sheet, 0, column), "pasted " + texts[i]);
			assertEquals(values[i], task.getPercentComplete(), 1e-9, "pasted " + texts[i]);
		}

		model.setValueAt("25", 0, modelColumn);
		for (String bad : new String[] { "50%%", "50 % extra", "50 junk" }) {
			int column1 = modelColumn;
			assertThrows(RuntimeException.class, () -> model.setValueAt(bad, 0, column1), bad);
			assertFalse(NodeListTransferable.pasteString(bad, sheet, 0, column), bad);
			assertEquals(0.25, task.getPercentComplete(), 1e-9, bad);
		}
	}
}
