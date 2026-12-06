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

import javax.swing.JTable;

import com.microproject.field.Field;
import com.microproject.node.Node;
import com.microproject.ui.view.model.cache.GraphicNode;

/**
 * Single place where a task-sheet cell given in view coordinates (the row and column indexes of the
 * {@link JTable}, which follow sorting, filtering and column moves) is resolved to the node and field it
 * shows, and to the model coordinates used to read, test and write that cell.
 *
 * <p>Every multi-cell write (clear, paste, fill, replace) resolves its targets here and keeps the
 * resulting {@link Cell}; callers never convert between view and model indexes themselves. A
 * {@link Cell} resolved before the first write stays valid when an earlier write hides or re-sorts rows,
 * because it carries the node and field rather than a display position (#1898).</p>
 */
public final class SheetCellResolver implements SheetCellAccess {
	/** A resolved cell: its node and field, plus the view and model coordinates it was resolved from. */
	public record Cell(Node node, Field field, int viewRow, int viewColumn, int modelRow, int modelColumn) { }

	private final JTable table;
	private final SpreadSheetModel model;

	private SheetCellResolver(JTable table, SpreadSheetModel model) {
		this.table = table;
		this.model = model;
	}

	/** Returns a resolver for the table, or null when it does not display a {@link SpreadSheetModel}. */
	public static SheetCellResolver of(JTable table) {
		if (table != null && table.getModel() instanceof SpreadSheetModel model)
			return new SheetCellResolver(table, model);
		return null;
	}

	/** Resolves the cell shown at the given view row and view column, or null when it is outside the sheet. */
	@Override
	public Cell resolve(int viewRow, int viewColumn) {
		if (viewRow < 0 || viewRow >= table.getRowCount() || viewColumn < 0 || viewColumn >= table.getColumnCount())
			return null;
		int modelRow = table.convertRowIndexToModel(viewRow);
		int modelColumn = table.convertColumnIndexToModel(viewColumn);
		return build(viewRow, viewColumn, modelRow, modelColumn);
	}

	/** Resolves the cell of a field in the given view row, or null when the field is not shown. */
	@Override
	public Cell resolve(int viewRow, Field field) {
		if (field == null || viewRow < 0 || viewRow >= table.getRowCount())
			return null;
		int modelColumn = model.getModelColumnForField(field);
		if (modelColumn < 0)
			return null;
		int viewColumn = table.convertColumnIndexToView(modelColumn);
		if (viewColumn < 0)
			return null;
		return build(viewRow, viewColumn, table.convertRowIndexToModel(viewRow), modelColumn);
	}

	private Cell build(int viewRow, int viewColumn, int modelRow, int modelColumn) {
		if (modelRow < 0 || modelRow >= model.getRowCount() || modelColumn <= 0 || modelColumn >= model.getColumnCount())
			return null;
		Node node = model.getNodeForDisplayRow(modelRow);
		if (node == null)
			return null;
		return new Cell(node, model.getFieldInColumn(modelColumn), viewRow, viewColumn, modelRow, modelColumn);
	}

	/**
	 * Re-reads where a resolved cell is shown now. An earlier write in the same operation can hide or
	 * re-sort rows, so the view and model rows a {@link Cell} was resolved with may name another task; the
	 * node and the model column never change. Returns null when the node is no longer shown (#1898).
	 */
	private Cell current(Cell cell) {
		if (model.getCache() == null || !(model.getCache().getGraphicNode(cell.node()) instanceof GraphicNode graphicNode))
			return null;
		int modelRow = model.findGraphicNodeRow(graphicNode);
		if (modelRow < 0)
			return null;
		int viewRow = table.convertRowIndexToView(modelRow);
		int viewColumn = table.convertColumnIndexToView(cell.modelColumn());
		if (viewRow < 0 || viewColumn < 0)
			return null;
		return new Cell(cell.node(), cell.field(), viewRow, viewColumn, modelRow, cell.modelColumn());
	}

	@Override
	public boolean isEditable(Cell cell) {
		Cell now = current(cell);
		return now != null && model.isCellEditable(now.modelRow(), now.modelColumn());
	}

	@Override
	public Object getValue(Cell cell) {
		Cell now = current(cell);
		return now == null ? null : model.getValueAt(now.modelRow(), now.modelColumn());
	}

	/**
	 * Writes through the table, so a failure is reported to the user and left in the sheet's last exception
	 * (the path cell editing uses) instead of being thrown. A cell whose task is no longer shown is skipped.
	 */
	@Override
	public void setValueReportingErrors(Cell cell, Object value) {
		Cell now = current(cell);
		if (now != null)
			table.setValueAt(value, now.viewRow(), now.viewColumn());
	}

	/** Checks the value against the field through the model's side-effect-free path; a rejection is thrown. */
	@Override
	public void validate(Cell cell, Object value) {
		Cell now = current(cell);
		if (now != null)
			model.validateValueAt(value, now.modelRow(), now.modelColumn());
	}

	/**
	 * Writes straight to the model; a parse or validation failure is thrown to the caller. A task or other
	 * existing row is written through its node, never through a row index an earlier write may have moved
	 * (#1898, #2057). A blank row has no node to address yet, so it is re-resolved from its view position.
	 */
	@Override
	public void setValue(Cell cell, Object value) {
		if (!cell.node().isVoid()) {
			model.setValueForNode(cell.node(), cell.field(), value);
			return;
		}
		Cell blank = resolve(cell.viewRow(), cell.viewColumn());
		if (blank != null)
			model.setValueAt(value, blank.modelRow(), blank.modelColumn());
	}
}
