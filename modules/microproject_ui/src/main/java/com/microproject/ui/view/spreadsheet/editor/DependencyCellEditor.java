/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.editor;

import java.awt.Component;
import java.awt.Container;

import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.TableCellEditor;

import com.microproject.model.task.Task;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;

/**
 * Editor of the predecessor and successor task-table cells: the ordinary text editor, plus a candidate
 * list for the item at the caret (see {@link DependencySuggestionSupport}). Parsing, validation, locking
 * and Undo stay in the existing cell commit.
 */
public class DependencyCellEditor extends SpreadSheetCellEditorAdapter {
	private DependencySuggestionSupport suggestions;

	public DependencyCellEditor(TableCellEditor delegate) {
		super(delegate);
	}

	@Override
	public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row, int column) {
		Component component = super.getTableCellEditorComponent(table, value, isSelected, row, column);
		JTextField field = textField(component);
		suggestions = field == null ? null : DependencySuggestionSupport.install(field);
		if (suggestions != null) suggestions.begin(ownerTask(table, row));
		return component;
	}

	@Override
	public boolean stopCellEditing() {
		boolean stopped = super.stopCellEditing();
		if (stopped && suggestions != null) suggestions.end();
		return stopped;
	}

	@Override
	public void cancelCellEditing() {
		if (suggestions != null) suggestions.end();
		super.cancelCellEditing();
	}

	/** The task of the edited row in the same document; null when the table is not a plain task table. */
	private static Task ownerTask(JTable table, int viewRow) {
		if (viewRow < 0 || !(table.getModel() instanceof SpreadSheetModel model)) return null;
		int modelRow = table.convertRowIndexToModel(viewRow);
		if (modelRow < 0 || modelRow >= model.getRowCount()) return null;
		var node = model.getNodeForDisplayRow(modelRow);
		return node != null && node.getImpl() instanceof Task task ? task : null;
	}

	private static JTextField textField(Component component) {
		if (component instanceof JTextField text) return text;
		if (component instanceof Container parent)
			for (Component child : parent.getComponents()) {
				JTextField found = textField(child);
				if (found != null) return found;
			}
		return null;
	}
}
