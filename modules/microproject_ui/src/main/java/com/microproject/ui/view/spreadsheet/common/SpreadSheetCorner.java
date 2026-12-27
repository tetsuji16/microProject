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

import java.awt.event.MouseEvent;

import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;

import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.selection.SpreadSheetColumnsPopupMenu;
import com.microproject.ui.view.spreadsheet.selection.TimeSpreadSheetColumnsPopupMenu;
import com.microproject.ui.view.spreadsheet.time.TimeSpreadSheet;
import com.microproject.configuration.Dictionary;
import com.microproject.i18n.Messages;
import com.microproject.util.Environment;
import com.microproject.ui.util.FlatUiSupport;

public class SpreadSheetCorner extends GradientCorner implements ListSelectionListener {
	protected CommonSpreadSheet spreadSheet;
	public SpreadSheetCorner(CommonSpreadSheet spreadSheet) {
		if (spreadSheet.isCanSelectFieldArray())
			setToolTipText("dummy"); // needed so getToolTipText will be called
		this.spreadSheet=spreadSheet;
		if (spreadSheet instanceof SpreadSheet) {
			spreadSheet.getRowHeader().getSelectionModel().addListSelectionListener(this);
			spreadSheet.getColumnModel().getSelectionModel().addListSelectionListener(this);
		}

		setBorder(FlatUiSupport.tableHeaderBorder());
		installCornerMouseActions(this::showColumnsPopup, () -> {
			spreadSheet.selectEntireSpreadsheet();
			if (Environment.isMac()) setSelected(true);
		});
	}

	private void showColumnsPopup(MouseEvent e) {
		if (spreadSheet.getSpreadSheetCategory() == null || !spreadSheet.isCanSelectFieldArray())
			return;
		if (spreadSheet instanceof TimeSpreadSheet timeSheet)
			new TimeSpreadSheetColumnsPopupMenu(timeSheet, spreadSheet.getSpreadSheetCategory()).show(spreadSheet, e.getX(), e.getY());
		else
			new SpreadSheetColumnsPopupMenu(spreadSheet, spreadSheet.getSpreadSheetCategory()).show(spreadSheet, e.getX(), e.getY());
	}


	public String getToolTipText(MouseEvent e) {
		return Messages.format("Format.htmlTooltip",
				Dictionary.getCategoryText(spreadSheet.getSpreadSheetCategory()), spreadSheet.getFieldArray(),
				Messages.getString("Text.rightClickSelectToSpreadsheet"));
	}

	public void cleanUp() {
		if (spreadSheet instanceof SpreadSheet) {
			spreadSheet.getRowHeader().getSelectionModel().removeListSelectionListener(this);
			spreadSheet.getColumnModel().getSelectionModel().removeListSelectionListener(this);
		}
	}


	public void valueChanged(ListSelectionEvent e) {
		boolean allRowsSelected = spreadSheet.getRowCount() > 0
			&& spreadSheet.getSelectedRowCount() == spreadSheet.getRowCount();
		boolean allColumnsSelected = spreadSheet.getColumnCount() > 0
			&& spreadSheet.getSelectedColumnCount() == spreadSheet.getColumnCount();
		setSelected(allRowsSelected && allColumnsSelected);
	}
}
