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
package com.microproject.ui.view.spreadsheet.common;

import java.awt.Component;

import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumnModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.plaf.UIResource;

import com.microproject.ui.util.FlatUiSupport;

public class CommonTableHeader extends JTableHeader {

	public CommonTableHeader() {
	}

	public CommonTableHeader(TableColumnModel cm) {
		super(cm);
		com.microproject.ui.util.LocaleOrientation.keepLeftToRight(this);
		setDefaultRenderer(new SafeHeaderRenderer());
    }
    public void updateUI(){
    	super.updateUI();
    	if (!(getDefaultRenderer() instanceof SafeHeaderRenderer)) {
    		setDefaultRenderer(new SafeHeaderRenderer());
    	}
    	FlatUiSupport.applyTableHeaderStyle(this);
    	// Each header cell renderer owns its own edges. A container border is painted
    	// after the cells and would draw the separator over the active column's
    	// bottom outline (#860); FlatTableHeaderUI still paints the trailing separator.
    	setBorder(null);
    	resizeAndRepaint();
    	invalidate();//PENDING
        }

	/** Gives a column heading the colors and outline of the table's current selection. */
	public static void applySelectionStyle(JLabel label, JTable table, boolean isSelected, int column) {
		boolean active, selected = isSelected;
		if (table instanceof CommonSpreadSheet spreadSheet) {
			active = spreadSheet.getActiveHeaderColumn() == column;
			selected |= spreadSheet.isHeaderColumnHighlighted(column);
		} else {
			active = table != null && table.getSelectedColumn() == column;
		}
		FlatUiSupport.applyTableHeaderCellStyle(label, selected, active);
	}

    private static final class SafeHeaderRenderer extends DefaultTableCellRenderer implements UIResource {
    	private static final long serialVersionUID = 1L;

    	@Override
		public Component getTableCellRendererComponent(javax.swing.JTable table, Object value, boolean isSelected,
				boolean hasFocus, int row, int column) {
			JLabel label = (JLabel) super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
			applySelectionStyle(label, table, isSelected, column);
    		label.setHorizontalAlignment(CENTER);
    		return label;
    	}
    }

}
