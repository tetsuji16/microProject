/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import com.microproject.model.task.Task;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

/** Column-layout replay is a presentation operation, not a new user selection. */
class ColumnLayoutHistorySelectionTest {
    @ParameterizedTest
    @ValueSource(strings = {"wrap", "alignment", "heading"})
    void historyKeepsTheLastActiveTaskCellWithoutAnotherClick(String layout) throws Exception {
        try (var fixture = new HeadlessDocumentFixture("First task with a sufficiently long name", "Second task")) {
            var sheet = fixture.sheet();
            var headingBefore = new java.util.concurrent.atomic.AtomicBoolean();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = nameColumn(sheet);
                headingBefore.set(sheet.isColumnHeaderWrap(name + 1));
                sheet.changeSelection(row(sheet, fixture.task(1)), name, false, false);
                applyLayout(sheet, name, layout, headingBefore.get());
                assertLayout(sheet, name, layout, true, headingBefore.get());
                assertEquals(name, sheet.getActiveHeaderColumn(), "initial user layout command selects its column");
                assertTrue(fixture.frame.getUndoController().canUndo());
                // Match the physical Wrap Text journey: click the first task before Ctrl+Z.
                sheet.changeSelection(row(sheet, fixture.task(0)), name, false, false);
                assertActive(sheet, fixture.task(0), name);
                fixture.manager.doUndoRedo(true);
                assertLayout(sheet, name, layout, false, headingBefore.get());
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = nameColumn(sheet);
                assertActive(sheet, fixture.task(0), name);
                assertTrue(fixture.frame.getUndoController().canRedo());
                fixture.manager.doUndoRedo(false);
                assertLayout(sheet, name, layout, true, headingBefore.get());
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> assertActive(sheet, fixture.task(0), nameColumn(sheet)));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void newerSelectionWinsOverDeferredColumnLayoutHistory(boolean redo) throws Exception {
        try (var fixture = new HeadlessDocumentFixture("First task", "Second task")) {
            var sheet = fixture.sheet();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = nameColumn(sheet);
                sheet.changeSelection(row(sheet, fixture.task(0)), name, false, false);
                applyLayout(sheet, name, "wrap", false);
                sheet.changeSelection(row(sheet, fixture.task(0)), name, false, false);
                if (redo) fixture.manager.doUndoRedo(true);
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = nameColumn(sheet);
                sheet.changeSelection(row(sheet, fixture.task(0)), name, false, false);
                fixture.manager.doUndoRedo(!redo);
                // A genuine new selection arrives before the old queued restore.
                sheet.changeSelection(row(sheet, fixture.task(1)), name, false, false);
                assertLayout(sheet, name, "wrap", redo, false);
                assertActive(sheet, fixture.task(1), name);
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> assertActive(sheet, fixture.task(1), nameColumn(sheet)));
        }
    }

    @Test
    void rapidHistoryReplayDoesNotTurnTheActiveCellIntoAColumnSelection() throws Exception {
        try (var fixture = new HeadlessDocumentFixture("First task", "Second task")) {
            var sheet = fixture.sheet();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = nameColumn(sheet);
                sheet.changeSelection(row(sheet, fixture.task(0)), name, false, false);
                applyLayout(sheet, name, "wrap", false);
                sheet.changeSelection(row(sheet, fixture.task(0)), name, false, false);
                long intent = sheet.selectionIntentRevision();
                fixture.manager.doUndoRedo(true);
                assertLayout(sheet, name, "wrap", false, false);
                fixture.manager.doUndoRedo(false);
                assertLayout(sheet, name, "wrap", true, false);
                assertActive(sheet, fixture.task(0), name);
                assertEquals(intent, sheet.selectionIntentRevision(), "history is not newer user input");
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> assertActive(sheet, fixture.task(0), nameColumn(sheet)));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void realTaskCellClickPreservesRowHighlightAndAnchors(boolean rapid) throws Exception {
        try (var fixture = new HeadlessDocumentFixture("First task", "Second task")) {
            var sheet = fixture.sheet();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = nameColumn(sheet), first = row(sheet, fixture.task(0));
                click(sheet, first, name);
                assertWholeRowCell(sheet, fixture.task(0), name);
                applyLayout(sheet, name, "wrap", false);
                click(sheet, first, name);
                assertWholeRowCell(sheet, fixture.task(0), name);
                fixture.manager.doUndoRedo(true);
                assertLayout(sheet, name, "wrap", false, false);
                if (rapid) {
                    assertWholeRowCell(sheet, fixture.task(0), name);
                    fixture.manager.doUndoRedo(false);
                    assertLayout(sheet, name, "wrap", true, false);
                    assertWholeRowCell(sheet, fixture.task(0), name);
                }
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = nameColumn(sheet);
                assertWholeRowCell(sheet, fixture.task(0), name);
                if (!rapid) fixture.manager.doUndoRedo(false);
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> assertWholeRowCell(sheet, fixture.task(0), nameColumn(sheet)));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void explicitHeaderSelectionRemainsHeaderRatherThanTaskRows(boolean rowHeader) throws Exception {
        try (var fixture = new HeadlessDocumentFixture("First task", "Second task")) {
            var sheet = fixture.sheet();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = nameColumn(sheet), first = row(sheet, fixture.task(0));
                sheet.changeSelection(first, name, false, false);
                applyLayout(sheet, name, "wrap", false);
                if (rowHeader) sheet.selectTaskRowsFromGesture(first, false, false, true, false);
                else sheet.selectColumnAndAllRows(name);
                assertHeaderSelection(sheet, first, name, rowHeader);
                fixture.manager.doUndoRedo(true);
                assertLayout(sheet, name, "wrap", false, false);
                assertHeaderSelection(sheet, first, name, rowHeader);
                fixture.manager.doUndoRedo(false);
                assertLayout(sheet, name, "wrap", true, false);
                assertHeaderSelection(sheet, first, name, rowHeader);
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> assertHeaderSelection(sheet, row(sheet, fixture.task(0)), nameColumn(sheet), rowHeader));
        }
    }

    @Test
    void newerRealCellClickRetainsWholeRowAndAnchorsAfterQueuedHistoryRestore() throws Exception {
        try (var fixture = new HeadlessDocumentFixture("First task", "Second task")) {
            var sheet = fixture.sheet();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = nameColumn(sheet);
                click(sheet, row(sheet, fixture.task(0)), name);
                applyLayout(sheet, name, "wrap", false);
                click(sheet, row(sheet, fixture.task(0)), name);
                fixture.manager.doUndoRedo(true);
                click(sheet, row(sheet, fixture.task(1)), name);
                assertWholeRowCell(sheet, fixture.task(1), name);
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> assertWholeRowCell(sheet, fixture.task(1), nameColumn(sheet)));
        }
    }

    @Test
    void emptySelectionDoesNotBecomeAnEntireColumnDuringHistory() throws Exception {
        try (var fixture = new HeadlessDocumentFixture("First task", "Second task")) {
            var sheet = fixture.sheet();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = nameColumn(sheet), first = row(sheet, fixture.task(0));
                click(sheet, first, name);
                applyLayout(sheet, name, "wrap", false);
                click(sheet, first, name);
                sheet.selectTaskRowsFromGesture(first, true, false, false, false);
                assertEmpty(sheet);
                fixture.manager.doUndoRedo(true);
                assertLayout(sheet, name, "wrap", false, false);
                assertEmpty(sheet);
                fixture.manager.doUndoRedo(false);
                assertLayout(sheet, name, "wrap", true, false);
                assertEmpty(sheet);
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> assertEmpty(sheet));
        }
    }

    private static void assertEmpty(SpreadSheet sheet) {
        assertEquals(0, sheet.getSelectedRowCount());
        assertEquals(0, sheet.getSelectedColumnCount());
        assertEquals(-1, sheet.getSelection().getActiveRow());
        assertFalse(sheet.isHeaderColumnSelectionActive());
        assertFalse(sheet.isRowHeaderSelectionActive());
    }

    private static void assertWholeRowCell(SpreadSheet sheet, Task task, int name) {
        assertActive(sheet, task, name);
        int row = row(sheet, task);
        assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount(), "row highlight must not collapse to one cell");
        assertFalse(sheet.isRowHeaderSelectionActive());
        assertFalse(sheet.isHeaderColumnSelectionActive());
        assertEquals(row, sheet.getSelectionModel().getAnchorSelectionIndex());
        assertEquals(row, sheet.getSelectionModel().getLeadSelectionIndex());
        assertEquals(0, sheet.getColumnModel().getSelectionModel().getAnchorSelectionIndex());
        assertEquals(sheet.getColumnCount() - 1, sheet.getColumnModel().getSelectionModel().getLeadSelectionIndex());
    }

    private static void assertHeaderSelection(SpreadSheet sheet, int row, int column, boolean rowHeader) {
        assertEquals(rowHeader, sheet.isRowHeaderSelectionActive());
        assertEquals(!rowHeader, sheet.isHeaderColumnSelectionActive());
        assertEquals(-1, sheet.getSelection().getActiveRow());
        assertEquals(-1, sheet.getSelection().getActiveColumn());
        if (rowHeader) {
            assertArrayEquals(new int[]{row}, sheet.getSelectedRows());
            assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount());
            assertEquals(row, sheet.getSelectionModel().getAnchorSelectionIndex());
            assertEquals(row, sheet.getSelectionModel().getLeadSelectionIndex());
        } else {
            assertArrayEquals(new int[]{column}, sheet.getSelectedColumns());
            assertEquals(sheet.getRowCount(), sheet.getSelectedRowCount());
            assertEquals(column, sheet.getColumnModel().getSelectionModel().getAnchorSelectionIndex());
            assertEquals(column, sheet.getColumnModel().getSelectionModel().getLeadSelectionIndex());
        }
    }

    private static void click(SpreadSheet sheet, int row, int column) {
        // Headless Swing retains the actual product click controller. Only the native
        // Look-and-Feel mouse handler (which requires a display) is removed.
        for (var listener : sheet.getMouseListeners())
            if (listener.getClass().getName().contains("TableUI")) sheet.removeMouseListener(listener);
        var cell = sheet.getCellRect(row, column, true);
        for (int id : new int[]{java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED,
                java.awt.event.MouseEvent.MOUSE_CLICKED})
            sheet.dispatchEvent(new java.awt.event.MouseEvent(sheet, id, System.currentTimeMillis(),
                id == java.awt.event.MouseEvent.MOUSE_PRESSED ? java.awt.event.MouseEvent.BUTTON1_DOWN_MASK : 0,
                cell.x + cell.width / 2, cell.y + cell.height / 2, 1, false, java.awt.event.MouseEvent.BUTTON1));
    }

    private static void applyLayout(SpreadSheet sheet, int name, String layout, boolean headingBefore) {
        switch (layout) {
            case "wrap" -> {
                assertTrue(sheet.canWrapColumn("Field.name"));
                assertFalse(sheet.isColumnCellWrap("Field.name"));
                sheet.toggleColumnCellWrap("Field.name");
            }
            case "alignment" -> assertTrue(sheet.setColumnAlignment(name + 1, SpreadSheetFieldArray.ALIGN_RIGHT));
            case "heading" -> assertTrue(sheet.setColumnHeaderWrap(name + 1, !headingBefore));
            default -> fail(layout);
        }
    }

    private static void assertLayout(SpreadSheet sheet, int name, String layout, boolean applied, boolean headingBefore) {
        switch (layout) {
            case "wrap" -> assertEquals(applied, sheet.isColumnCellWrap("Field.name"));
            case "alignment" -> assertEquals(applied ? SpreadSheetFieldArray.ALIGN_RIGHT : SpreadSheetFieldArray.ALIGN_DEFAULT,
                sheet.getColumnAlignment(name + 1));
            case "heading" -> assertEquals(applied ? !headingBefore : headingBefore, sheet.isColumnHeaderWrap(name + 1));
            default -> fail(layout);
        }
    }

    private static void assertActive(SpreadSheet sheet, Task task, int name) {
        int row = row(sheet, task);
        assertEquals(row, sheet.getSelection().getActiveRow(), "active task row");
        assertEquals(name, sheet.getSelection().getActiveColumn(), "active field");
        assertSame(task, sheet.getNodeAtViewRow(row).getImpl());
        assertArrayEquals(new int[]{row}, sheet.getSelectedRows());
    }

    private static int nameColumn(SpreadSheet sheet) {
        for (int column = 0; column < sheet.getColumnCount(); column++)
            if (sheet.isNameFieldColumn(column)) return column;
        throw new AssertionError("missing Name column");
    }

    private static int row(SpreadSheet sheet, Task task) {
        for (int row = 0; row < sheet.getRowCount(); row++)
            if (sheet.getNodeAtViewRow(row) != null && sheet.getNodeAtViewRow(row).getImpl() == task) return row;
        throw new AssertionError("missing task " + task.getName());
    }

    private static void drain() throws Exception {
        HeadlessDocumentFixture.onEdt(() -> {});
        HeadlessDocumentFixture.onEdt(() -> {});
    }
}
