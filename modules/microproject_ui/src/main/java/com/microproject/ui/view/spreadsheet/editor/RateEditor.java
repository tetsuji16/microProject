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
import java.text.NumberFormat;
import java.text.ParseException;

import javax.swing.JTable;
import javax.swing.JTextField;

import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.RateRenderer;
import com.microproject.datatype.CanSupplyRateUnit;
import com.microproject.datatype.RateFormat;

/**
 *
 */
public class RateEditor extends SimpleEditor {
	private static final long serialVersionUID = 462846199585731624L;
	private transient RateFormat fixedCostFormat;

	// NumberFormat/DecimalFormat is not thread-safe; use a fresh instance per call (issue #184).
	public Component getTableCellEditorComponent(JTable table, Object value,
			boolean arg2, int row, int column) {
		SpreadSheetModel model  = (SpreadSheetModel) table.getModel();
		Object rowObject = model.getObjectInRow(row);
		RateFormat rowFormat = (RateFormat) RateRenderer.getFormat(table, row, column);
		fixedCostFormat = rowFormat.isFixedCost() ? rowFormat : null;
		boolean labor = true;
		if (rowObject instanceof CanSupplyRateUnit) 
			labor = ((CanSupplyRateUnit)rowObject).getTimeUnitLabel() == null;
		if (!labor) {
			percent = false;
			temporal =false;
		}
		
		JTextField result = (JTextField) super.getTableCellEditorComponent(table, value, arg2, row, column);
		result.setText(RateRenderer.formatValue(table, row, column, value));
		return result;
	}
	String timeUnit =null;
	boolean money = false;
	boolean percent = false;
	boolean temporal = true;
	/**
	 * @param timeUnit - For material resource unit, otherwise use null
	 * 
	 */
	public RateEditor(String timeUnit, boolean money, boolean percent, boolean temporal) {
		super();
		this.money = money;
		this.percent = percent;
		this.temporal = temporal;
		this.timeUnit = timeUnit;
	}


	/**
	 * @see javax.swing.CellEditor#getCellEditorValue()
	 */
	public Object getCellEditorValue() {
		RateFormat format = fixedCostFormat == null
			? RateFormat.getInstance(timeUnit, money, percent, temporal) : fixedCostFormat;
		if (fixedCostFormat != null || durationDefaults() != null) {
			java.text.ParsePosition position = new java.text.ParsePosition(0);
			Object parsed = format.parseObject(component.getText(), position, durationDefaults());
			return parsed != null && position.getIndex() == component.getText().length() ? parsed : null;
		}
		try { // try parsing as currency
			return format.parseObject(com.microproject.util.FullWidthInput.normalize(component.getText()));
		} catch (ParseException e) {
			if (percent) return null; // read as a plain number, "50 junk" would mean 5000%
		}
		try { // try parsing as number
			return NumberFormat.getNumberInstance().parseObject(com.microproject.util.FullWidthInput.normalize(component.getText()));
		} catch (ParseException e1) {
		}
		//neither parse was good
		return null;
	}
}

