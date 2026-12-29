/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.spreadsheet.common;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.DefaultListSelectionModel;
import javax.swing.ListSelectionModel;

import com.microproject.field.Field;
import com.microproject.node.Node;

/**
 * An exact, document-view-local selection. Column/row indexes are presentation
 * coordinates, not identities; history may re-create columns or reorder rows.
 */
public final class SheetSelectionShape {
    private enum Mode { EMPTY, CELLS, ROW_HIGHLIGHT, ROW_HEADER, COLUMN_HEADER }

    private record RowKey(int indexHint, Node node, Object impl) {
        static RowKey of(int indexHint, Node node) {
            return node == null ? null : new RowKey(indexHint, node, node.isVoid() ? null : node.getImpl());
        }
    }

    private record ColumnKey(String fieldId, Object other) {
        static ColumnKey of(Object identifier) {
            if (identifier instanceof Field field) return new ColumnKey(field.getId(), null);
            return identifier == null ? null : new ColumnKey(null, identifier);
        }
    }

    private final CommonSpreadSheet owner;
    private final Mode mode;
    private final List<RowKey> rows;
    private final List<ColumnKey> columns;
    private final RowKey activeRow, rowAnchor, rowLead;
    private final ColumnKey activeColumn, columnAnchor, columnLead;
    private final boolean explicitRange;

    private SheetSelectionShape(CommonSpreadSheet owner, Mode mode,
            List<RowKey> rows, List<ColumnKey> columns, RowKey activeRow, RowKey rowAnchor,
            RowKey rowLead, ColumnKey activeColumn, ColumnKey columnAnchor, ColumnKey columnLead,
            boolean explicitRange) {
        this.owner = owner;
        this.mode = mode;
        this.rows = List.copyOf(rows);
        this.columns = List.copyOf(columns);
        this.activeRow = activeRow;
        this.rowAnchor = rowAnchor;
        this.rowLead = rowLead;
        this.activeColumn = activeColumn;
        this.columnAnchor = columnAnchor;
        this.columnLead = columnLead;
        this.explicitRange = explicitRange;
    }

    /**
     * A row-only legacy/programmatic projection has no complete cell shape.
     * It deliberately remains on the existing document history fallback.
     */
    public static SheetSelectionShape capture(CommonSpreadSheet sheet) {
        return capture(sheet, null, null);
    }

    /** Captures a selection whose row indexes still reflect the last observed view. */
    public static SheetSelectionShape capture(CommonSpreadSheet sheet, int[] rememberedRows, Node[] rememberedNodes) {
        if (sheet == null || sheet.getSelection() == null) return null;
        int rowCount = sheet.getSelectedRowCount(), columnCount = sheet.getSelectedColumnCount();
        Mode mode;
        if (rowCount == 0 && columnCount == 0) mode = Mode.EMPTY;
        else if (sheet.isHeaderColumnSelectionActive()) mode = Mode.COLUMN_HEADER;
        else if (sheet.isRowHeaderSelectionActive()) mode = Mode.ROW_HEADER;
        else if (sheet.isWholeRowAroundActiveCell()) mode = Mode.ROW_HIGHLIGHT;
        else if (rowCount == 0 || columnCount == 0) return null;
        else mode = Mode.CELLS;

        var rowKeys = new ArrayList<RowKey>();
        for (int row : mode == Mode.COLUMN_HEADER ? new int[0] : sheet.getSelectedRows()) {
            RowKey key = rememberedRowAt(sheet, row, rememberedRows, rememberedNodes);
            if (key != null) rowKeys.add(key);
        }
        var columnKeys = new ArrayList<ColumnKey>();
        for (int column : mode == Mode.ROW_HEADER || mode == Mode.ROW_HIGHLIGHT ? new int[0] : sheet.getSelectedColumns()) {
            ColumnKey key = columnAt(sheet, column);
            if (key != null) columnKeys.add(key);
        }
        var selection = sheet.getSelection();
        var rowSelection = sheet.getSelectionModel();
        var columnSelection = sheet.getColumnModel().getSelectionModel();
        return new SheetSelectionShape(sheet, mode, rowKeys, columnKeys,
            rememberedRowAt(sheet, selection.getActiveRow(), rememberedRows, rememberedNodes),
            rememberedRowAt(sheet, rowSelection.getAnchorSelectionIndex(), rememberedRows, rememberedNodes),
            rememberedRowAt(sheet, rowSelection.getLeadSelectionIndex(), rememberedRows, rememberedNodes),
            columnAt(sheet, selection.getActiveColumn()), columnAt(sheet, columnSelection.getAnchorSelectionIndex()),
            columnAt(sheet, columnSelection.getLeadSelectionIndex()), selection.hasExplicitCellRange());
    }

    public boolean isEmpty() { return mode == Mode.EMPTY; }
    public boolean isRowHeader() { return mode == Mode.ROW_HEADER; }
    public boolean isColumnHeader() { return mode == Mode.COLUMN_HEADER; }

    /**
     * Returns false only if the exact owner is absent or requested rows are
     * not projected yet and partial restoration was not authorized. No cell
     * is selected using a stale index, even when a field/row was deleted.
     */
    public boolean restore(CommonSpreadSheet sheet, boolean allowPartialRows) {
        if (sheet != owner || sheet.getSelection() == null) return false;
        if (mode == Mode.EMPTY) {
            sheet.clearSelection();
            return true;
        }
        var rowIndex = mode == Mode.COLUMN_HEADER ? null : new RowIndex(sheet);
        var columnIndex = new ColumnIndex(sheet);
        int[] selectedRows = mode == Mode.COLUMN_HEADER ? sequence(sheet.getRowCount())
            : rows.stream().mapToInt(rowIndex::resolve).filter(row -> row >= 0).distinct().sorted().toArray();
        if (mode != Mode.COLUMN_HEADER && selectedRows.length < rows.size() && !allowPartialRows)
            return false;
        int[] selectedColumns = mode == Mode.ROW_HEADER || mode == Mode.ROW_HIGHLIGHT ? sequence(sheet.getColumnCount())
            : columns.stream().mapToInt(columnIndex::resolve).filter(column -> column >= 0).distinct().sorted().toArray();
        int activeRowIndex = rowIndex == null ? -1 : rowIndex.resolve(activeRow);
        int activeColumnIndex = columnIndex.resolve(activeColumn);
        boolean activeSurvives = contains(selectedRows, activeRowIndex) && contains(selectedColumns, activeColumnIndex);
        // An active-cell row highlight is visual only. Losing the active field
        // must not turn it into an editable selection of every column.
        if (selectedRows.length == 0 || selectedColumns.length == 0 || mode == Mode.ROW_HIGHLIGHT && !activeSurvives) {
            sheet.clearSelection();
            return true;
        }

        var selection = sheet.getSelection();
        var rowsModel = sheet.getSelectionModel();
        var columnsModel = sheet.getColumnModel().getSelectionModel();
        boolean rowsAdjusting = rowsModel.getValueIsAdjusting(), columnsAdjusting = columnsModel.getValueIsAdjusting();
        rowsModel.setValueIsAdjusting(true);
        columnsModel.setValueIsAdjusting(true);
        try {
            sheet.clearSelection();
            sheet.setRowHeaderSelectionActive(mode == Mode.ROW_HEADER);
            sheet.setHeaderColumnSelectionActive(mode == Mode.COLUMN_HEADER);
            select(rowsModel, selectedRows, rowIndex == null ? -1 : rowIndex.resolve(rowAnchor),
                rowIndex == null ? -1 : rowIndex.resolve(rowLead));
            select(columnsModel, selectedColumns, columnIndex.resolve(columnAnchor), columnIndex.resolve(columnLead));
            if (activeSurvives && (mode == Mode.CELLS || mode == Mode.ROW_HIGHLIGHT)) {
                if (explicitRange && mode == Mode.CELLS)
                    selection.setActiveCellInRange(activeRowIndex, activeColumnIndex);
                else selection.setActiveCell(activeRowIndex, activeColumnIndex);
            } else selection.clearActiveCell();
        } finally {
            columnsModel.setValueIsAdjusting(columnsAdjusting);
            rowsModel.setValueIsAdjusting(rowsAdjusting);
        }
        return true;
    }

    private static void select(ListSelectionModel model, int[] indexes, int anchor, int lead) {
        for (int index : indexes) model.addSelectionInterval(index, index);
        restoreEndpoints(model, contains(indexes, anchor) ? anchor : indexes[0],
            contains(indexes, lead) ? lead : indexes[indexes.length - 1]);
    }

    /** Moving the lead must not change the selected interval. */
    static void restoreEndpoints(ListSelectionModel model, int anchor, int lead) {
        if (model instanceof DefaultListSelectionModel selection) {
            if (anchor >= 0 && model.isSelectedIndex(anchor)) selection.setAnchorSelectionIndex(anchor);
            if (lead >= 0 && model.isSelectedIndex(lead)) selection.moveLeadSelectionIndex(lead);
        }
    }

    private static int[] sequence(int count) {
        return java.util.stream.IntStream.range(0, count).toArray();
    }

    private static boolean contains(int[] values, int value) {
        return value >= 0 && Arrays.binarySearch(values, value) >= 0;
    }

    private static RowKey rowAt(CommonSpreadSheet sheet, int row) {
        return row < 0 || row >= sheet.getRowCount() ? null : RowKey.of(row, sheet.getNodeAtViewRow(row));
    }

    private static RowKey rememberedRowAt(CommonSpreadSheet sheet, int row, int[] rememberedRows, Node[] rememberedNodes) {
        if (rememberedRows != null && rememberedNodes != null && rememberedRows.length == rememberedNodes.length) {
            int index = Arrays.binarySearch(rememberedRows, row);
            if (index >= 0) return RowKey.of(row, rememberedNodes[index]);
        }
        return rowAt(sheet, row);
    }

    private static ColumnKey columnAt(CommonSpreadSheet sheet, int column) {
        return column < 0 || column >= sheet.getColumnCount() ? null
            : ColumnKey.of(sheet.getColumnModel().getColumn(column).getIdentifier());
    }

    private static final class RowIndex {
        private Map<Node, Integer> nodes;
        private Map<Object, Integer> objects;
        private final CommonSpreadSheet sheet;

        RowIndex(CommonSpreadSheet sheet) { this.sheet = sheet; }

        private void indexRows() {
            if (nodes != null) return;
            nodes = new IdentityHashMap<>();
            objects = new IdentityHashMap<>();
            for (int row = 0; row < sheet.getRowCount(); row++) {
                RowKey key = rowAt(sheet, row);
                if (key == null) continue;
                nodes.merge(key.node(), row, (a, b) -> -1);
                if (key.impl() != null) objects.merge(key.impl(), row, (a, b) -> -1);
            }
        }

        int resolve(RowKey key) {
            if (key == null) return -1;
            // Most layout changes do not move rows. A position is merely a
            // hint and is usable only after exact identity verification.
            RowKey hinted = rowAt(sheet, key.indexHint());
            if (hinted != null && hinted.node() == key.node() && hinted.impl() == key.impl())
                return key.indexHint();
            indexRows();
            int exact = nodes.getOrDefault(key.node(), -1);
            if (exact >= 0) {
                RowKey current = rowAt(sheet, exact);
                if (current != null && current.impl() == key.impl()) return exact;
            }
            return key.impl() == null ? -1 : objects.getOrDefault(key.impl(), -1);
        }
    }

    private static final class ColumnIndex {
        private final Map<ColumnKey, Integer> columns = new LinkedHashMap<>();
        ColumnIndex(CommonSpreadSheet sheet) {
            for (int column = 0; column < sheet.getColumnCount(); column++) {
                ColumnKey key = columnAt(sheet, column);
                if (key != null) columns.merge(key, column, (a, b) -> -1);
            }
        }
        int resolve(ColumnKey key) {
            return key == null ? -1 : columns.getOrDefault(key, -1);
        }
    }
}
