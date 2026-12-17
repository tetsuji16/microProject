/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.awt.event.ActionEvent;
import java.util.function.Supplier;

import javax.swing.AbstractAction;

import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.spreadsheet.SpreadSheet;

/** Both minus keys use the existing sheet delete action and its command/Undo rules. */
final class SheetDeleteRowShortcut extends AbstractAction {
	private static final long serialVersionUID = 1L;
	private final transient Supplier<SpreadSheet> sheetSupplier;

	SheetDeleteRowShortcut(String name, Supplier<SpreadSheet> sheetSupplier) {
		super(name);
		this.sheetSupplier = sheetSupplier;
	}

	@Override public boolean isEnabled() {
		return targetRow(sheetSupplier.get()) >= 0;
	}

	@Override public void actionPerformed(ActionEvent event) {
		SpreadSheet sheet = sheetSupplier.get();
		int row = targetRow(sheet);
		if (row < 0) return;
		sheet.selectRowAndAllColumns(row);
		sheet.executeAction(MenuActionConstants.ACTION_DELETE);
	}

	private static int targetRow(SpreadSheet sheet) {
		if (sheet == null || sheet.isEditing()) return -1;
		int row = sheet.getSelection() == null ? -1 : sheet.getSelection().getActiveRow();
		if (row >= 0 && row < sheet.getRowCount() && sheet.getSelectionModel().isSelectedIndex(row)) return row;
		// A header-only multi-row selection has no unique current field.
		return sheet.getSelectedRowCount() == 1 ? sheet.getSelectedRow() : -1;
	}
}
