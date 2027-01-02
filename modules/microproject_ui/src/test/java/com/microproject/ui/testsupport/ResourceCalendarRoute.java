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
package com.microproject.ui.testsupport;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Objects;

import javax.swing.JComboBox;
import javax.swing.SwingUtilities;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.ui.dialog.util.ComponentFactory;
import com.microproject.ui.dialog.util.FieldComponentMap;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** The ways a user gives a resource its base calendar. */
public enum ResourceCalendarRoute {
	TYPED, LIST, PASTE, DIALOG, FIELD_TEXT;

	public static final Field FIELD = Configuration.getFieldFromId("Field.baseCalendar");

	/** The bare write of a field's text records no history. */
	public boolean recordsHistory() {
		return this != FIELD_TEXT;
	}

	public void choose(ResourceImpl resource, String name) {
		SpreadSheet sheet = sheet(resource.getResourcePool());
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		int column = model.getModelColumnForField(FIELD);
		int viewColumn = sheet.convertColumnIndexToView(column);
		int row = row(model, resource);
		switch (this) {
			case TYPED -> model.setValueAt(name, row, column);
			case LIST -> {
				var editor = sheet.getCellEditor(row, viewColumn);
				var list = (JComboBox<?>) editor.getTableCellEditorComponent(sheet, sheet.getValueAt(row, viewColumn), true, row, viewColumn);
				pick(list, name);
				assertTrue(editor.stopCellEditing());
				model.setValueAt(editor.getCellEditorValue(), row, column);
			}
			case PASTE -> assertTrue(NodeListTransferable.pasteString(name, sheet, row, viewColumn));
			case DIALOG -> pick(picker(new FieldComponentMap(resource)), name);
			case FIELD_TEXT -> {
				try {
					FIELD.setText(resource, name, null);
				} catch (FieldParseException refused) {
					throw new AssertionError(refused);
				}
			}
		}
	}

	public static int row(SpreadSheetModel model, ResourceImpl resource) {
		for (int row = 0; row < model.getRowCount(); row++)
			if (model.getNode(row) != null && model.getNode(row).getNode().getImpl() == resource) return row;
		throw new AssertionError("The sheet does not show " + resource.getName());
	}

	public static JComboBox<?> picker(FieldComponentMap map) {
		JComboBox<?> list = (JComboBox<?>) map.getComponent(FIELD.getId(), 0);
		ComponentFactory.updateValueOfComponent(list, FIELD, map);
		return list;
	}

	public static void pick(JComboBox<?> list, String name) {
		for (int i = 0; i < list.getItemCount(); i++)
			if (Objects.toString(list.getItemAt(i), "").equals(name)) {
				list.setSelectedItem(list.getItemAt(i));
				return;
			}
		throw new AssertionError("The list does not offer " + name);
	}

	public static SpreadSheet sheet(ResourcePool pool) {
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createResourceNodeModelCache(pool, pool.getResourceOutline()), "resource-calendar-route", null);
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.resourceSpreadsheetCategory);
		var fields = new SpreadSheetFieldArray();
		fields.addField("Field.id"); // the row header
		fields.addField("Field.name");
		fields.addField(FIELD.getId());
		sheet.setCache(cache, fields, fields.getCellStyle(), fields.getActionList());
		cache.update();
		var context = new FieldContext();
		context.setLeftAssociation(true);
		((SpreadSheetModel) sheet.getModel()).setFieldContext(context);
		return sheet;
	}

	public static void onEdt(Runnable body) throws Exception {
		Throwable[] failure = new Throwable[1];
		SwingUtilities.invokeAndWait(() -> {
			try {
				body.run();
			} catch (Throwable thrown) {
				failure[0] = thrown;
			}
		});
		if (failure[0] != null) throw new AssertionError(failure[0].toString(), failure[0]);
	}
}
