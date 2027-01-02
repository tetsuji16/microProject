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

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

import javax.swing.JTable;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.ui.view.collaboration.CollaborationHelper;
import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.undo.AllOrNothingEdit;
import com.microproject.util.Alert;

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
	private final List<String> fillErrors = new ArrayList<>();
	private Exception lastWriteError;
	private final Map<Node, Object> materializedByFill = new IdentityHashMap<>();
	private final Map<Node, FillOwner> fillOwners = new IdentityHashMap<>();

	private record FillOwner(Project project, CollaborationSession session) { }

	private static FillOwner fillOwner(Node node) {
		Task task = CollaborationHelper.toTask(node);
		Project project = task == null ? null
			: (task.getOwningProject() == null ? task.getProject() : task.getOwningProject());
		return new FillOwner(project, project == null ? null : project.getCollaborationSession());
	}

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

	/** Re-locate by node and field identity; neither the former view nor model column need be stable. */
	public Cell locateVisible(Cell cell) {
		if (table.getModel() != model || cell == null || model.getCache() == null
				|| !(model.getCache().getGraphicNode(cell.node()) instanceof GraphicNode graphic)) return null;
		int row = model.findGraphicNodeRow(graphic);
		if (row < 0) return null;
		int viewRow = table.convertRowIndexToView(row);
		return viewRow < 0 ? null : resolve(viewRow, cell.field());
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
	 * Writes through the table's model path. A refusal is kept in {@link #takeWriteError()} instead of being
	 * shown now, so the caller can take the batch back before it reports the reason. A cell whose task is no
	 * longer shown is skipped.
	 */
	@Override
	public boolean setValueReportingErrors(Cell cell, Object value) {
		Cell now = current(cell);
		if (now == null)
			return true;
		lastWriteError = null;
		if (table instanceof CommonSpreadSheet sheet && sheet.getModel() == model)
			return sheet.writeCellValue(value, now.viewRow(), now.viewColumn(), error -> lastWriteError = error);
		try {
			model.setValueForNode(now.node(), now.field(), value);
			return true;
		} catch (RuntimeException error) {
			lastWriteError = error;
			return false;
		}
	}

	@Override
	public Exception takeWriteError() {
		Exception error = lastWriteError;
		lastWriteError = null;
		return error;
	}

	@Override
	public boolean applyAllOrNothing(BooleanSupplier changes) {
		if (model.getCache() == null)
			return changes.getAsBoolean();
		return AllOrNothingEdit.apply(model.getCache().getModel(), changes);
	}

	@Override
	public boolean setFillValue(Cell cell, Object targetObject, Object value) {
		if (table.getModel() != model || model.isReadOnly() || cell.field() == null)
			return false;
		int column = model.getModelColumnForField(cell.field());
		if (column <= 0 || model.getFieldInColumn(column) != cell.field()
				|| table.convertColumnIndexToView(column) < 0)
			return false;
		Node node = cell.node();
		Object expected = materializedByFill.getOrDefault(node, targetObject);
		if (node.getImpl() != expected)
			return false; // a listener may have filled or replaced this node since preparation
		FillOwner authorized = fillOwners.get(node);
		if (authorized != null) {
			FillOwner current = fillOwner(node);
			if (authorized.project() != current.project() || authorized.session() != current.session())
				return false; // approval from another owning document/session does not apply
		}
		if (expected instanceof Task task) {
			if (model.getCache() == null || model.getCache().getModel().search(task) == null)
				return false;
			// This exact task was selected before the filter changed. The node writer still uses
			// the field checks and TaskCommandGateway, but does not require a visible row.
			return reportFillWrite(() -> model.writeEditableValueForNode(cell.node(), cell.field(), value));
		}
		// Other row kinds retain their ordinary visible-row dispatch, including blank row creation.
		Cell now = current(cell);
		if (now == null || now.modelColumn() != column || !model.isCellEditable(now.modelRow(), column)
				|| Objects.deepEquals(model.getValueAt(now.modelRow(), column), value))
			return false;
		return reportFillWrite(() -> model.writeValueAt(value, now.modelRow(), column, created -> {
			if (created.node() == node && node.getImpl() == created.value()) {
				materializedByFill.put(node, created.value());
				fillOwners.put(node, fillOwner(node));
			}
		}));
	}

	private boolean reportFillWrite(BooleanSupplier write) {
		return table instanceof CommonSpreadSheet sheet
			? sheet.reportCellWrite(write, error -> fillErrors.add(Objects.toString(error.getMessage(), error.toString())))
			: write.getAsBoolean();
	}

	@Override
	public int applyFillBatch(List<Cell> targets, IntSupplier write) {
		if (table.getModel() != model || model.isReadOnly() || model.getCache() == null)
			return 0;
		fillOwners.clear();
		// A session can roll back its own partial lock acquisition, but not another session's.
		// Reject a batch spanning multiple sessions before acquiring any leases.
		List<Node> lockNodes = new ArrayList<>();
		CollaborationSession lockSession = null;
		Project lockOwner = null;
		for (Node node : targets.stream().map(Cell::node).distinct().toList()) {
			FillOwner owner = fillOwner(node);
			fillOwners.put(node, owner);
			CollaborationSession session = owner.session();
			if (session == null)
				continue;
			if (lockSession != null && lockSession != session) {
				Alert.warn(Messages.getString("Collaboration.FillMultipleDocuments"), table);
				return 0;
			}
			lockSession = session;
			lockOwner = owner.project();
			lockNodes.add(node);
		}
		if (lockOwner != null && !CollaborationHelper.tryLockNodes(lockOwner, lockNodes, table, "fill"))
			return 0;
		fillErrors.clear();
		materializedByFill.clear();
		int[] written = { 0 };
		try {
			// A cell the model refuses takes back the cells already written (#3389).
			boolean applied = AllOrNothingEdit.apply(model.getCache().getModel(), () -> {
				written[0] = write.getAsInt();
				return fillErrors.isEmpty();
			});
			return applied ? written[0] : 0;
		} finally {
			materializedByFill.clear();
			fillOwners.clear();
			// An error dialog can enter a nested Swing event loop. Never open it while Fill owns Undo.
			if (!fillErrors.isEmpty()) {
				String message = String.join("\n", fillErrors.stream().distinct().toList());
				fillErrors.clear();
				Alert.error(message, table);
			}
		}
	}

	Object preparePasteValue(Cell cell, String text) throws com.microproject.field.FieldParseException {
		// Unreadable Yes/No text is a syntax failure, not a model refusal.
		// Check syntax without replacing the original text: a blank must keep its existing
		// no-value validation and write behavior, and the model owns Boolean conversion.
		if (cell.field().isBoolean()) cell.field().parseYesNo(text);
		return com.microproject.ui.util.DateFieldSupport.resolveYearless(cell.field(), text,
			() -> com.microproject.ui.util.DateFieldSupport.referenceDateFromPreviousRows(table, cell.viewRow(), cell.viewColumn()));
	}

	/** Checks the value against the field through the model's side-effect-free path; a rejection is thrown. */
	@Override
	public void validate(Cell cell, Object value) {
		Cell now = current(cell);
		if (now != null)
			model.validateValueAt(value, now.modelRow(), now.modelColumn());
	}

	@Override
	public void validateWithActualStart(Cell cell, Object value, Object actualStart) {
		Cell now = current(cell);
		if (now != null)
			model.validateValueAt(value, now.modelRow(), now.modelColumn(), actualStart);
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
