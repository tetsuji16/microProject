/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.awt.event.ActionEvent;
import java.util.function.Supplier;

import javax.swing.AbstractAction;

import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;

final class SheetSelectionShortcut extends AbstractAction {
	private static final long serialVersionUID = 5590846588189792096L;
	private final boolean column;
	private final transient Supplier<CommonSpreadSheet> sheetSupplier;

	SheetSelectionShortcut(String name, boolean column, Supplier<CommonSpreadSheet> sheetSupplier) {
		super(name);
		this.column = column;
		this.sheetSupplier = sheetSupplier;
	}

	@Override public boolean isEnabled() {
		CommonSpreadSheet sheet = sheetSupplier.get();
		return sheet != null && !sheet.isEditing();
	}

	@Override public void actionPerformed(ActionEvent event) {
		CommonSpreadSheet sheet = sheetSupplier.get();
		if (sheet == null || sheet.isEditing()) return;
		if (column) {
			int viewColumn = sheet.getCurrentViewColumn();
			if (viewColumn >= 0 && viewColumn < sheet.getColumnCount())
				sheet.selectColumnAndAllRows(viewColumn);
		} else {
			int viewRow = sheet.getSelection() == null ? -1 : sheet.getSelection().getActiveRow();
			if (viewRow < 0 || viewRow >= sheet.getRowCount() || !sheet.getSelectionModel().isSelectedIndex(viewRow))
				viewRow = sheet.getSelectedRow();
			if (viewRow >= 0 && viewRow < sheet.getRowCount())
				sheet.selectRowAndAllColumns(viewRow);
		}
	}
}
