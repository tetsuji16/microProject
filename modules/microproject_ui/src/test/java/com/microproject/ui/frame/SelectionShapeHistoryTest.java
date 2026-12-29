/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.microproject.field.Field;
import com.microproject.model.task.Task;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Exact semantic selection after real document history and column layout replay. */
class SelectionShapeHistoryTest {
    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void rectangleRetainsRowsColumnsActiveAndBothEndpoints(boolean rapid, boolean reverse) throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second", "Third")) {
            var s = f.sheet();
            var expected = new AtomicReference<State>();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = name(s);
                s.changeSelection(row(s, f.task(0)), name, false, false);
                s.toggleColumnCellWrap("Field.name");
                int first = row(s, f.task(reverse ? 1 : 0)), last = row(s, f.task(reverse ? 0 : 1));
                s.changeSelection(first, reverse ? name + 1 : name, false, false);
                s.changeSelection(last, reverse ? name : name + 1, false, true);
                assertEquals(2, s.getSelectedRowCount());
                assertEquals(2, s.getSelectedColumnCount());
                assertTrue(s.getSelection().hasExplicitCellRange());
                expected.set(state(s));
                f.manager.doUndoRedo(true);
                assertFalse(s.isColumnCellWrap("Field.name"));
                if (rapid) {
                    assertEquals(expected.get(), state(s), "immediate Undo must preserve rectangle");
                    f.manager.doUndoRedo(false);
                    assertTrue(s.isColumnCellWrap("Field.name"));
                    assertEquals(expected.get(), state(s), "rapid Redo must preserve rectangle");
                }
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> {
                assertEquals(expected.get(), state(s), "deferred restoration must preserve rectangle");
                if (!rapid) f.manager.doUndoRedo(false);
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> {
                assertTrue(s.isColumnCellWrap("Field.name"));
                assertEquals(expected.get(), state(s));
            });
        }
    }

    @Test void disjointCellsDoNotBecomeFullRows() throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second", "Third")) {
            var s = f.sheet();
            var expected = new AtomicReference<State>();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = name(s);
                s.changeSelection(row(s, f.task(0)), name, false, false);
                s.toggleColumnCellWrap("Field.name");
                s.changeSelection(row(s, f.task(0)), name, false, false);
                s.changeSelection(row(s, f.task(2)), name + 2, true, false);
                assertArrayEquals(new int[]{row(s, f.task(0)), row(s, f.task(2))}, s.getSelectedRows());
                assertArrayEquals(new int[]{name, name + 2}, s.getSelectedColumns());
                expected.set(state(s));
                f.manager.doUndoRedo(true);
                assertEquals(expected.get(), state(s));
                f.manager.doUndoRedo(false);
                assertEquals(expected.get(), state(s));
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> assertEquals(expected.get(), state(s)));
        }
    }

    @Test void movedFieldsFollowIdentityRatherThanOldVisibleIndexes() throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second", "Third")) {
            var s = f.sheet();
            var expected = new AtomicReference<State>();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = name(s);
                var before = s.getFieldArrayWithWidths(s.getFieldArray());
                String neighbour = field(s, name + 1);
                s.changeSelection(row(s, f.task(0)), name, false, false);
                assertTrue(s.applyColumnLayoutPreset(before.move(name + 1, name + 3), "move name"));
                int a = column(s, "Field.name"), b = column(s, neighbour);
                assertNotEquals(name, a);
                s.changeSelection(row(s, f.task(0)), a, false, false);
                s.changeSelection(row(s, f.task(1)), b, true, false);
                assertEquals(2, s.getSelectedColumnCount());
                expected.set(state(s));
                f.manager.doUndoRedo(true);
                assertEquals(name, column(s, "Field.name"));
                assertEquals(expected.get(), state(s));
                f.manager.doUndoRedo(false);
                assertEquals(expected.get(), state(s));
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> assertEquals(expected.get(), state(s)));
        }
    }

    @Test void removingSelectedFieldKeepsOnlySurvivingIdentities() throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second")) {
            var s = f.sheet();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = name(s);
                var before = s.getFieldArrayWithWidths(s.getFieldArray());
                String removed = field(s, name + 1);
                s.changeSelection(row(s, f.task(0)), name, false, false);
                assertTrue(s.applyColumnLayoutPreset(before.removeField(name + 2), "remove field"));
                assertEquals(-1, column(s, removed));
                f.manager.doUndoRedo(true);
                assertTrue(column(s, removed) >= 0);
                s.changeSelection(row(s, f.task(0)), column(s, "Field.name"), false, false);
                s.changeSelection(row(s, f.task(1)), column(s, removed), false, true);
                assertEquals(2, s.getSelectedColumnCount());
                f.manager.doUndoRedo(false);
                assertEquals(-1, column(s, removed));
                assertArrayEquals(new int[]{column(s, "Field.name")}, s.getSelectedColumns());
                assertArrayEquals(new int[]{row(s, f.task(0)), row(s, f.task(1))}, s.getSelectedRows());
                assertEquals(-1, s.getSelection().getActiveColumn());
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> {
                assertArrayEquals(new int[]{column(s, "Field.name")}, s.getSelectedColumns());
                assertArrayEquals(new int[]{row(s, f.task(0)), row(s, f.task(1))}, s.getSelectedRows());
                assertEquals(-1, s.getSelection().getActiveColumn());
                assertFalse(s.isHeaderColumnSelectionActive());
                assertFalse(s.isRowHeaderSelectionActive());
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    void newerRangeOrDeselectWinsOverDeferredHistory(boolean deselect) throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second", "Third")) {
            var s = f.sheet();
            var expected = new AtomicReference<State>();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = name(s);
                s.changeSelection(row(s, f.task(0)), name, false, false);
                s.toggleColumnCellWrap("Field.name");
                s.changeSelection(row(s, f.task(0)), name, false, false);
                s.changeSelection(row(s, f.task(1)), name + 1, false, true);
                f.manager.doUndoRedo(true);
                s.changeSelection(row(s, f.task(2)), name + 1, false, false);
                if (deselect) s.selectTaskRowsFromGesture(row(s, f.task(2)), true, false, false, false);
                else s.changeSelection(row(s, f.task(1)), name + 2, false, true);
                expected.set(state(s));
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> assertEquals(expected.get(), state(s)));
        }
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    void deletedRowNeverSelectsItsReplacementAndNewInputCancelsRetry(boolean newer) throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Delete target", "Third")) {
            var s = f.sheet();
            f.select(f.task(1));
            assertEquals(com.microproject.ribbon.RibbonCommandResult.Status.CHANGED,
                f.run(com.microproject.ribbon.CommandId.DELETE).status());
            f.undo();
            var expected = new AtomicReference<State>();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = name(s);
                s.changeSelection(row(s, f.task(0)), name, false, false);
                s.changeSelection(row(s, f.task(1)), name + 1, false, true);
                assertEquals(2, s.getSelectedRowCount());
                f.manager.doUndoRedo(false);
                assertFalse(f.project.getTaskList().contains(f.task(1)));
                assertArrayEquals(new int[]{row(s, f.task(0))}, s.getSelectedRows(), "the row that took the deleted index is not selected");
                assertArrayEquals(new int[]{name, name + 1}, s.getSelectedColumns());
                assertEquals(-1, s.getSelection().getActiveRow());
                if (newer) s.changeSelection(row(s, f.task(2)), name + 2, false, false);
                expected.set(state(s));
            });
            // Allow the bounded projection retries to expire, not merely the first EDT callback.
            Thread.sleep(1300);
            drain();
            HeadlessDocumentFixture.onEdt(() -> assertEquals(expected.get(), state(s)));
        }
    }

    @Test void newerBlankChartGestureCancelsPendingRectangleRestoration() throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second", "Third")) {
            var s = f.sheet();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = name(s);
                s.changeSelection(row(s, f.task(0)), name, false, false);
                s.toggleColumnCellWrap("Field.name");
                s.changeSelection(row(s, f.task(1)), name + 1, false, true);
                f.manager.doUndoRedo(true);
                var gantt = f.frame.getGanttView().getGantt();
                int y = gantt.getRowHeights().totalHeight(gantt.getCache().getSize()) + 20;
                var click = new java.awt.event.MouseEvent(gantt, java.awt.event.MouseEvent.MOUSE_PRESSED,
                    System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 10, y,
                    10, y, 1, false, java.awt.event.MouseEvent.BUTTON1);
                gantt.getInteractor().mousePressed(click);
                assertEquals(0, s.getSelectedRowCount(), "actual blank Gantt press clears selection");
                assertEquals(0, s.getSelectedColumnCount());
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> {
                assertEquals(0, s.getSelectedRowCount(), "a newer Gantt deselection supersedes history");
                assertEquals(0, s.getSelectedColumnCount());
            });
        }
    }

    @Test void newerColumnHeaderDoesNotHighlightAllGanttRowsAfterTopologyChange() throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Delete target", "Third")) {
            var s = f.sheet();
            f.select(f.task(1));
            assertEquals(com.microproject.ribbon.RibbonCommandResult.Status.CHANGED,
                f.run(com.microproject.ribbon.CommandId.DELETE).status());
            f.undo();
            HeadlessDocumentFixture.onEdt(() -> {
                int name = name(s);
                s.changeSelection(row(s, f.task(0)), name, false, false);
                s.changeSelection(row(s, f.task(1)), name + 1, false, true);
                f.manager.doUndoRedo(false);
                s.selectColumnAndAllRows(name);
                assertTrue(s.isHeaderColumnSelectionActive());
                assertEquals(s.getRowCount(), s.getSelectedRowCount());
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> {
                assertTrue(s.isHeaderColumnSelectionActive());
                assertEquals(s.getRowCount(), s.getSelectedRowCount());
                var gantt = f.frame.getGanttView().getGantt();
                assertEquals(java.util.Set.of(row(s, f.task(0))), gantt.getHighlightedRows(),
                    "presentation column must not become selected Gantt tasks");
            });
        }
    }

    @Test void taskSelectionControllerFollowsAReplacedSpreadsheetSelectionModel() throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second")) {
            var sheet = f.sheet();
            HeadlessDocumentFixture.onEdt(() -> {
                var originalSelectionModel = sheet.getSelectionModel();
                com.microproject.ui.view.spreadsheet.SpreadSheetUtils.setFieldsAndContext(sheet,
                    ((com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel()).getCache(),
                    com.microproject.view.configuration.SpreadSheetCategories.taskSpreadsheetCategory,
                    "Spreadsheet.Task.entry", true);
                assertNotSame(originalSelectionModel, sheet.getSelectionModel());
                int selectedRow = row(sheet, f.task(1));
                sheet.changeSelection(selectedRow, name(sheet), false, false);
                assertEquals(java.util.Set.of(selectedRow), f.frame.getGanttView().getGantt().getHighlightedRows());
            });
        }
    }

    @Test void queuedRectangleHistoryDoesNotRestoreOntoAnotherDocument() throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second", "Third")) {
            var s = f.sheet();
            var undo = new com.microproject.undo.DataFactoryUndoController();
            var other = com.microproject.model.task.Project.createProject(
                com.microproject.model.resource.ResourcePool.createRourcePool("Other", undo), undo);
            other.initialize(false, false);
            var one = other.createScriptedTask(); one.setName("Other first");
            var two = other.createScriptedTask(); two.setName("Other second");
            other.recalculate();
            var otherSheet = new AtomicReference<SpreadSheet>();
            var expected = new AtomicReference<State>();
            HeadlessDocumentFixture.onEdt(() -> {
                var frame = f.manager.addProjectFrame(other);
                frame.activateGanttView();
                f.manager.setCurrentFrame(frame);
                var second = frame.getActiveSpreadSheet();
                otherSheet.set(second);
                int c = name(second);
                second.changeSelection(row(second, one), c + 1, false, false);
                second.changeSelection(row(second, two), c + 2, false, true);
                expected.set(state(second));
                f.manager.setCurrentFrame(f.frame);
                int name = name(s);
                s.changeSelection(row(s, f.task(0)), name, false, false);
                s.toggleColumnCellWrap("Field.name");
                s.changeSelection(row(s, f.task(0)), name, false, false);
                s.changeSelection(row(s, f.task(1)), name + 1, false, true);
                f.manager.doUndoRedo(true);
                f.manager.setCurrentFrame(frame);
                assertEquals(expected.get(), state(second));
            });
            drain();
            HeadlessDocumentFixture.onEdt(() -> {
                assertSame(other, f.manager.getCurrentFrame().getProject());
                assertEquals(expected.get(), state(otherSheet.get()));
            });
        }
    }

    private record State(List<Long> rows, List<String> columns, Long activeRow, String activeColumn,
            Long rowAnchor, Long rowLead, String columnAnchor, String columnLead,
            boolean rowHeader, boolean columnHeader, boolean explicitRange) { }

    private static State state(SpreadSheet s) {
        var selection = s.getSelection();
        var rows = s.getSelectionModel();
        var columns = s.getColumnModel().getSelectionModel();
        return new State(Arrays.stream(s.getSelectedRows()).mapToObj(r -> taskId(s, r)).toList(),
            Arrays.stream(s.getSelectedColumns()).mapToObj(c -> field(s, c)).sorted().toList(),
            taskId(s, selection.getActiveRow()), field(s, selection.getActiveColumn()),
            taskId(s, rows.getAnchorSelectionIndex()), taskId(s, rows.getLeadSelectionIndex()),
            field(s, columns.getAnchorSelectionIndex()), field(s, columns.getLeadSelectionIndex()),
            s.isRowHeaderSelectionActive(), s.isHeaderColumnSelectionActive(), selection.hasExplicitCellRange());
    }
    private static Long taskId(SpreadSheet s, int row) {
        var node = s.getNodeAtViewRow(row);
        return node != null && node.getImpl() instanceof Task task ? task.getUniqueId() : null;
    }
    private static String field(SpreadSheet s, int column) {
        return column >= 0 && column < s.getColumnCount() && s.getColumnModel().getColumn(column).getIdentifier() instanceof Field field
            ? field.getId() : null;
    }
    private static int column(SpreadSheet s, String id) {
        for (int column = 0; column < s.getColumnCount(); column++) if (id.equals(field(s, column))) return column;
        return -1;
    }
    private static int name(SpreadSheet s) { int column = column(s, "Field.name"); assertTrue(column >= 0); return column; }
    private static int row(SpreadSheet s, Task task) {
        for (int row = 0; row < s.getRowCount(); row++)
            if (s.getNodeAtViewRow(row) != null && s.getNodeAtViewRow(row).getImpl() == task) return row;
        throw new AssertionError("missing task " + task.getName());
    }
    private static void drain() throws Exception {
        HeadlessDocumentFixture.onEdt(() -> {});
        HeadlessDocumentFixture.onEdt(() -> {});
    }
}
