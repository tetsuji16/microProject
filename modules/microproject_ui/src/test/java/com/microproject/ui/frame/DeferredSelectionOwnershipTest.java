/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import com.microproject.model.task.Task;
import com.microproject.model.task.ProgressLineSettings;
import com.microproject.node.Node;
import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DeferredSelectionOwnershipTest {
    @ParameterizedTest
    @CsvSource({"false,CELL", "true,CELL", "false,HEADER", "true,GANTT", "false,KEYBOARD", "true,COLUMN", "false,ALL", "true,ALL", "false,F8", "true,F8", "false,NAME_END", "false,NONE", "true,NONE"})
    void queuedSelectionIntentWinsOverHistoryRefresh(boolean redo, String route) throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second", "Third")) {
            var sheet = f.sheet();
            HeadlessDocumentFixture.onEdt(() -> sheet.changeSelection(row(sheet, f.task(0)),
                route.equals("NAME_END") ? nameColumn(sheet) : 1, false, false));
            boolean viewHistory = route.equals("F8") || route.equals("NAME_END");
            var settings = new ProgressLineSettings(true, ProgressLineSettings.ReferenceDate.STATUS_DATE,
                false, 1, ProgressLineSettings.IntervalUnit.WEEK);
            if (viewHistory) {
                // A progress-line edit is a real history step without replacing the task projection.
                HeadlessDocumentFixture.onEdt(() -> assertTrue(f.manager.applyProgressLineSettings(
                    f.project, f.frame.getGanttView(), settings, true)));
                assertEquals(settings, f.project.getProgressLineSettings());
            } else {
                assertEquals(RibbonCommandResult.Status.CHANGED, f.run(CommandId.TASK_MODE_MANUAL).status());
                assertTrue(f.task(0).isManuallyScheduled());
            }
            if (redo) {
                HeadlessDocumentFixture.onEdt(() -> f.manager.doUndoRedo(true));
                HeadlessDocumentFixture.onEdt(() -> assertHistory(f, viewHistory, settings, false));
            }
            if (viewHistory) {
                HeadlessDocumentFixture.onEdt(() -> {
                    int row = row(sheet, f.task(0));
                    sheet.changeSelection(row, route.equals("NAME_END") ? nameColumn(sheet) : 1, false, false);
                });
            }
            var failure = new AtomicReference<Throwable>();
            // Two input actions are already queued before dispatch begins. Undo posts its
            // refresh after the newer input; the later refresh must not undo that selection.
            HeadlessDocumentFixture.onEdt(() -> {
                SwingUtilities.invokeLater(() -> checked(failure, () -> {
                    f.manager.doUndoRedo(!redo);
                    assertHistory(f, viewHistory, settings, redo);
                }));
                SwingUtilities.invokeLater(() -> checked(failure, () -> {
                    int target = row(sheet, f.task(1));
                    switch (route) {
                        case "CELL" -> click(sheet, target, 1);
                        case "HEADER" -> sheet.selectTaskRowsFromGesture(target, false, false, true, false);
                        case "GANTT" -> sheet.selectTaskRowFromGantt(target, false, false);
                        case "COLUMN" -> sheet.selectColumnAndAllRows(2);
                        case "ALL" -> sheet.selectAll();
                        case "F8" -> {
                            press(sheet, KeyEvent.VK_F8);
                            press(sheet, KeyEvent.VK_DOWN);
                        }
                        case "NAME_END" -> sheet.executeNameCellBoundaryJump(true);
                        case "KEYBOARD" -> sheet.getActionMap().get("selectNextRow").actionPerformed(
                            new ActionEvent(sheet, ActionEvent.ACTION_PERFORMED, "selectNextRow"));
                        case "NONE" -> { }
                        default -> fail("unknown route " + route);
                    }
                    assertRouteSelection(sheet, route, f);
                }));
            });
            HeadlessDocumentFixture.onEdt(() -> {});
            HeadlessDocumentFixture.onEdt(() -> {
                if (failure.get() != null) throw new AssertionError("queued action failed", failure.get());
                assertRouteSelection(sheet, route, f);
                assertHistory(f, viewHistory, settings, redo);
                if (route.equals("HEADER") || route.equals("GANTT"))
                    assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount(), "whole row remains selected");
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"TAB", "ENTER"})
    void admittedDeferredRestoreDoesNotOverrideRangeTraversal(String key) throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second", "Third")) {
            var sheet = f.sheet();
            var failure = new AtomicReference<Throwable>();
            HeadlessDocumentFixture.onEdt(() -> {
                int row = row(sheet, f.task(0));
                sheet.changeSelection(row, 1, false, false);
                sheet.changeSelection(row, 2, false, true);
                assertArrayEquals(new int[]{1, 2}, sheet.getSelectedColumns());
                assertEquals(2, sheet.getSelection().getActiveColumn());
                // Exercise the real restore helper used by history, drawing and leveling.
                // Unlike a task projection-changing edit, this leaves the range cursor live.
                var snapshot = DocumentFrame.SelectionSnapshot.capture(f.frame, List.of());
                SwingUtilities.invokeLater(() -> checked(failure, () -> {
                    press(sheet, key.equals("TAB") ? KeyEvent.VK_TAB : KeyEvent.VK_ENTER);
                    assertRangeCursor(sheet, f.task(0));
                }));
                snapshot.restore();
            });
            HeadlessDocumentFixture.onEdt(() -> {});
            HeadlessDocumentFixture.onEdt(() -> {
                if (failure.get() != null) throw new AssertionError("range traversal failed", failure.get());
                assertRangeCursor(sheet, f.task(0));
            });
        }
    }

    private static void assertRangeCursor(SpreadSheet sheet, Task expected) {
        assertSelection(sheet, expected);
        assertArrayEquals(new int[]{1, 2}, sheet.getSelectedColumns());
        assertEquals(1, sheet.getSelection().getActiveColumn());
        assertTrue(sheet.getSelection().hasExplicitCellRange());
    }

    @Test
    void linkUndoRedoRetainOriginalMultipleTaskRowsWithoutNewInput() throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second", "Third")) {
            var sheet = f.sheet();
            HeadlessDocumentFixture.onEdt(() -> {
                sheet.selectTaskRowsFromGesture(row(sheet, f.task(0)), false, false, true, false);
                sheet.selectTaskRowsFromGesture(row(sheet, f.task(1)), false, true, true, false);
            });
            assertEquals(RibbonCommandResult.Status.CHANGED, f.run(CommandId.LINK).status());
            for (boolean undo : new boolean[]{true, false}) {
                HeadlessDocumentFixture.onEdt(() -> f.manager.doUndoRedo(undo));
                HeadlessDocumentFixture.onEdt(() -> {
                    assertEquals(List.of(f.task(0), f.task(1)), Arrays.stream(sheet.getSelectedRows())
                        .mapToObj(sheet::getNodeAtViewRow).map(Node::getImpl).toList());
                    assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount());
                });
            }
        }
    }

    @Test
    void explicitDeselectBeforeNextUndoDoesNotRecoverEarlierMultiSelection() throws Exception {
        try (var f = new HeadlessDocumentFixture("First", "Second", "Third")) {
            var sheet = f.sheet();
            HeadlessDocumentFixture.onEdt(() -> {
                sheet.selectTaskRowsFromGesture(row(sheet, f.task(0)), false, false, true, false);
                sheet.selectTaskRowsFromGesture(row(sheet, f.task(1)), false, true, true, false);
            });
            assertEquals(RibbonCommandResult.Status.CHANGED, f.run(CommandId.LINK).status());
            HeadlessDocumentFixture.onEdt(() -> f.manager.doUndoRedo(true));
            HeadlessDocumentFixture.onEdt(() -> {
                assertEquals(List.of(f.task(0), f.task(1)), Arrays.stream(sheet.getSelectedRows())
                    .mapToObj(sheet::getNodeAtViewRow).map(Node::getImpl).toList());
                sheet.selectTaskRowsFromGesture(row(sheet, f.task(0)), true, false, true, false);
                sheet.selectTaskRowsFromGesture(row(sheet, f.task(1)), true, false, true, false);
                assertEquals(0, sheet.getSelectedRowCount());
                f.manager.doUndoRedo(false);
            });
            HeadlessDocumentFixture.onEdt(() -> {});
            HeadlessDocumentFixture.onEdt(() -> assertEquals(0, sheet.getSelectedRowCount(),
                "explicit newer empty selection must not recover old multi-selection"));
        }
    }

    private static void assertHistory(HeadlessDocumentFixture f, boolean viewHistory,
            ProgressLineSettings settings, boolean applied) {
        if (viewHistory) assertEquals(applied ? settings : null, f.project.getProgressLineSettings());
        else assertEquals(applied, f.task(0).isManuallyScheduled());
    }

    private static void assertRouteSelection(SpreadSheet sheet, String route, HeadlessDocumentFixture f) {
        if (route.equals("F8")) {
            assertEquals(List.of(f.task(0), f.task(1)), Arrays.stream(sheet.getSelectedRows())
                .mapToObj(sheet::getNodeAtViewRow).map(Node::getImpl).toList());
            assertArrayEquals(new int[]{1}, sheet.getSelectedColumns());
            assertEquals(row(sheet, f.task(1)), sheet.getSelection().getActiveRow());
        } else if (route.equals("NAME_END")) {
            assertSelection(sheet, f.task(2));
            assertArrayEquals(new int[]{nameColumn(sheet)}, sheet.getSelectedColumns());
        } else if (route.equals("ALL")) {
            assertEquals(List.of(f.task(0), f.task(1), f.task(2)), Arrays.stream(sheet.getSelectedRows())
                .mapToObj(sheet::getNodeAtViewRow).map(Node::getImpl).toList());
            assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount());
        } else if (route.equals("COLUMN")) {
            assertEquals(2, sheet.getActiveHeaderColumn());
            assertArrayEquals(new int[]{2}, sheet.getSelectedColumns());
            assertEquals(sheet.getRowCount(), sheet.getSelectedRowCount());
        } else {
            assertSelection(sheet, route.equals("NONE") ? f.task(0) : f.task(1));
        }
    }

    private static void checked(AtomicReference<Throwable> failure, Runnable action) {
        try { action.run(); } catch (Throwable t) { failure.compareAndSet(null, t); }
    }

    private static int nameColumn(SpreadSheet sheet) {
        for (int column = 0; column < sheet.getColumnCount(); column++)
            if (sheet.isNameFieldColumn(column)) return column;
        throw new AssertionError("task name column missing");
    }

    private static int row(SpreadSheet sheet, Task task) {
        for (int row = 0; row < sheet.getRowCount(); row++) {
            Node node = sheet.getNodeAtViewRow(row);
            if (node != null && node.getImpl() == task) return row;
        }
        throw new AssertionError("missing row for " + task.getName());
    }

    private static void assertSelection(SpreadSheet sheet, Task expected) {
        assertEquals(List.of(expected), Arrays.stream(sheet.getSelectedRows())
            .mapToObj(sheet::getNodeAtViewRow).map(Node::getImpl).toList(), "newest selection must survive");
    }

    private static void press(SpreadSheet sheet, int code) {
        // Directly redispatch to the product's focused-component key handler in headless Swing.
        KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(sheet,
            new KeyEvent(sheet, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED));
    }

    private static void click(SpreadSheet sheet, int row, int column) {
        // The headless look-and-feel's native mouse handler requires a display;
        // keep the product's actual press/release/click controller, as in SelectionAnchorRestoreTest.
        for (var listener : sheet.getMouseListeners())
            if (listener.getClass().getName().contains("TableUI")) sheet.removeMouseListener(listener);
        var cell = sheet.getCellRect(row, column, true);
        for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED})
            sheet.dispatchEvent(new MouseEvent(sheet, id, System.currentTimeMillis(),
                id == MouseEvent.MOUSE_PRESSED ? MouseEvent.BUTTON1_DOWN_MASK : 0,
                cell.x + cell.width / 2, cell.y + cell.height / 2, 1, false, MouseEvent.BUTTON1));
    }
}
