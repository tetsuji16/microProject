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
package com.microproject.ui.view.spreadsheet.editor;

import java.awt.Component;

import javax.swing.JTable;
import javax.swing.JTextField;

import com.microproject.datatype.PercentFormat;
import com.microproject.field.FieldParseException;
import com.microproject.field.FieldTextParser;

public class PercentEditor extends SimpleEditor {
	private static final long serialVersionUID = -3775962878202196011L;

	public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row, int column) {
		JTextField result = (JTextField)super.getTableCellEditorComponent(table, value, isSelected, row, column);
		result.setText(value == null ? "" : PercentFormat.getInstance().format(value));
		result.setHorizontalAlignment(JTextField.RIGHT);
		result.selectAll();
		return result;
	}

	/**
	 * A valid percentage as its ratio. Invalid text is handed to the model as typed, so it is refused there
	 * exactly like the same text pasted or set on the field; the range is the field's to check.
	 */
	public Object getCellEditorValue() {
		String text = component.getText();
		if (text == null || text.isBlank())
			return null;
		try {
			return FieldTextParser.parsePercentText(text);
		} catch (FieldParseException e) {
			return text;
		}
	}
}
