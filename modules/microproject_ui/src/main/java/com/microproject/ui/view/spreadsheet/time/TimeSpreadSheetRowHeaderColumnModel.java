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
package com.microproject.ui.view.spreadsheet.time;

import java.util.Collection;

import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.table.DefaultTableColumnModel;
import javax.swing.table.TableColumn;

import com.microproject.ui.view.spreadsheet.common.RowHeaderColumnModelHelper;
import com.microproject.ui.view.spreadsheet.renderer.TimeSpreadSheetRowHeaderRenderer;
/**
 *
 */
public class TimeSpreadSheetRowHeaderColumnModel extends DefaultTableColumnModel {

	private static final long serialVersionUID = 7827675168567028346L;

	static final int MIN_WIDTH = 72;
	static final int MAX_WIDTH = 160;
	/** Space on each side of the longest heading. */
	private static final int TEXT_PADDING = 6;

	int columnIndex=0;
	public TimeSpreadSheetRowHeaderColumnModel() {
		super();
	}
	
	public void addColumn(TableColumn tc){
			boolean configured = RowHeaderColumnModelHelper.configureRowHeaderColumn(tc, MIN_WIDTH,
					new TimeSpreadSheetRowHeaderRenderer(), columnIndex);
			if (configured) {
				super.addColumn(tc);
			}
			columnIndex++;
		}

	/** Makes the heading column wide enough for the longest of the shown fields. Returns its width. */
	int fitWidth(JTable rowHeader, Collection<?> fields) {
		TableColumn column = getColumn(0);
		int text = 0;
		for (Object field : fields) {
			JLabel label = (JLabel) column.getCellRenderer().getTableCellRendererComponent(rowHeader, field, false, false, 0, 0);
			text = Math.max(text, label.getFontMetrics(label.getFont()).stringWidth(label.getText()));
		}
		int width = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, text + 2 * TEXT_PADDING));
		// Both limits hold the column at one width; the order keeps the lower one below the upper one.
		column.setMinWidth(Math.min(width, column.getMaxWidth()));
		column.setMaxWidth(width);
		column.setMinWidth(width);
		column.setPreferredWidth(width);
		return width;
	}
}

