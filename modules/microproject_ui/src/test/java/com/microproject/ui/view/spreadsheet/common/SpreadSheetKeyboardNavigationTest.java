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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/**
 * Sheet navigation keys follow Microsoft Project's table shortcuts: Tab and
 * Shift+Tab move one field, Home/End move to the first/last field of the row,
 * and Ctrl+Home/Ctrl+End move to the first field of the first row and the last
 * field of the last task row.  Every key moves from the visible active cell, never
 * from an incidental JTable lead, and never starts an edit (#1432).
 */
class SpreadSheetKeyboardNavigationTest {
	@Test
	void tabAndShiftTabMoveOneFieldWithinTheRow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(1, 1, false, false);

			press(sheet, KeyEvent.VK_TAB, 0);
			assertActiveCell(sheet, 1, 2);

			press(sheet, KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK);
			press(sheet, KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK);
			assertActiveCell(sheet, 1, 0);
			assertFalse(sheet.isEditing(), "navigation must not start an edit");
		});
	}

	@Test
	void homeAndEndMoveToTheFirstAndLastFieldOfTheRow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(1, 1, false, false);

			press(sheet, KeyEvent.VK_END, 0);
			assertActiveCell(sheet, 1, sheet.getColumnCount() - 1);

			press(sheet, KeyEvent.VK_HOME, 0);
			assertActiveCell(sheet, 1, 0);
		});
	}

	@Test
	void ctrlHomeAndCtrlEndMoveToTheCornersOfTheSheet() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(1, 1, false, false);
			int lastTaskRow = 2; // three tasks, followed by blank entry rows
			assertTrue(sheet.getRowCount() > 3, "the fixture must have trailing blank rows");

			press(sheet, KeyEvent.VK_END, InputEvent.CTRL_DOWN_MASK);
			assertActiveCell(sheet, lastTaskRow, sheet.getColumnCount() - 1);

			press(sheet, KeyEvent.VK_HOME, InputEvent.CTRL_DOWN_MASK);
			assertActiveCell(sheet, 0, 0);
		});
	}

	@Test
	void ctrlArrowKeysMoveToTheEdgesOfTheRowAndOfTheTaskList() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			int lastTaskRow = 2; // three tasks, followed by blank entry rows
			sheet.changeSelection(1, 1, false, false);

			// Microsoft Project: Ctrl+Right / Ctrl+Left = last / first field in the row.
			press(sheet, KeyEvent.VK_RIGHT, InputEvent.CTRL_DOWN_MASK);
			assertActiveCell(sheet, 1, sheet.getColumnCount() - 1);
			press(sheet, KeyEvent.VK_LEFT, InputEvent.CTRL_DOWN_MASK);
			assertActiveCell(sheet, 1, 0);

			// Ctrl+Down / Ctrl+Up = last / first row, staying in the same field.
			sheet.changeSelection(1, 2, false, false);
			press(sheet, KeyEvent.VK_DOWN, InputEvent.CTRL_DOWN_MASK);
			assertActiveCell(sheet, lastTaskRow, 2);
			press(sheet, KeyEvent.VK_UP, InputEvent.CTRL_DOWN_MASK);
			assertActiveCell(sheet, 0, 2);
		});
	}

	@Test
	void navigationStartsFromTheActiveCellOfAWholeRowSelection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			// A task-table click selects the whole row and keeps the clicked field active.
			sheet.selectRowAndAllColumns(1);
			sheet.getSelection().setActiveCell(1, 2);

			press(sheet, KeyEvent.VK_TAB, 0);
			assertActiveCell(sheet, 1, 3);
		});
	}

	@Test
	void shiftBackspaceReducesAWholeRowToItsActiveFieldWithoutEditing() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.selectRowAndAllColumns(1);
			sheet.getSelection().setActiveCell(1, 2);
			Object before = sheet.getValueAt(1, 2);

			press(sheet, KeyEvent.VK_BACK_SPACE, InputEvent.SHIFT_DOWN_MASK);
			sheet.processKeyEvent(new KeyEvent(sheet, KeyEvent.KEY_TYPED, System.currentTimeMillis(),
				InputEvent.SHIFT_DOWN_MASK, KeyEvent.VK_UNDEFINED, '\b'));

			assertActiveCell(sheet, 1, 2);
			assertFalse(sheet.isRowHeaderSelectionActive());
			assertFalse(sheet.isEditing(), "reducing the selection must not start clearing the field");
			assertEquals(before, sheet.getValueAt(1, 2), "the field must not be cleared");
		});
	}

	@Test
	void shiftBackspaceReducesAHeaderColumnWithoutCreatingAnUnrequestedSelection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.clearSelection();
			press(sheet, KeyEvent.VK_BACK_SPACE, InputEvent.SHIFT_DOWN_MASK);
			assertEquals(0, sheet.getSelectedRowCount());
			assertFalse(sheet.isEditing());

			sheet.selectColumnAndAllRows(2);
			press(sheet, KeyEvent.VK_BACK_SPACE, InputEvent.SHIFT_DOWN_MASK);
			assertActiveCell(sheet, 0, 2);
			assertFalse(sheet.isHeaderColumnSelectionActive());
			assertFalse(sheet.isEditing());
		});
	}

	@Test
	void tabAndEnterTraverseOnlyTheRectangleWithoutChangingItsAnchors() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(0, 1, false, false);
			sheet.changeSelection(1, 3, false, true);
			int[] rows = sheet.getSelectedRows();
			int[] columns = sheet.getSelectedColumns();
			assertEquals(2, rows.length);
			assertEquals(3, columns.length);
			int rowAnchor = sheet.getSelectionModel().getAnchorSelectionIndex();
			int columnAnchor = sheet.getColumnModel().getSelectionModel().getAnchorSelectionIndex();
			press(sheet, KeyEvent.VK_TAB, 0);
			assertRangeFocus(sheet, 0, 1, rows, columns);
			press(sheet, KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK);
			assertRangeFocus(sheet, 1, 3, rows, columns);
			press(sheet, KeyEvent.VK_ENTER, 0);
			assertRangeFocus(sheet, 0, 1, rows, columns);
			press(sheet, KeyEvent.VK_ENTER, 0);
			assertRangeFocus(sheet, 1, 1, rows, columns);
			press(sheet, KeyEvent.VK_ENTER, 0);
			assertRangeFocus(sheet, 0, 2, rows, columns);
			press(sheet, KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK);
			assertRangeFocus(sheet, 1, 1, rows, columns);
			assertEquals(rowAnchor, sheet.getSelectionModel().getAnchorSelectionIndex());
			assertEquals(columnAnchor, sheet.getColumnModel().getSelectionModel().getAnchorSelectionIndex());
			assertFalse(sheet.isEditing());
		});
	}

	@Test
	void explicitFullWidthRangeWrapsButAnOrdinaryTaskClickDoesNot() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			int lastColumn = sheet.getColumnCount() - 1;
			sheet.changeSelection(0, 0, false, false);
			sheet.changeSelection(0, lastColumn, false, true);
			press(sheet, KeyEvent.VK_TAB, 0);
			assertEquals(0, sheet.getSelection().getActiveColumn());
			assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount());

			sheet.selectRowAndAllColumns(0);
			sheet.setRowHeaderSelectionActive(false);
			sheet.getSelection().setActiveCell(0, lastColumn);
			press(sheet, KeyEvent.VK_TAB, 0);
			assertEquals(lastColumn, sheet.getSelection().getActiveColumn(), "one active field is not a wrapping range");
			press(sheet, KeyEvent.VK_ENTER, 0);
			assertActiveCell(sheet, 1, lastColumn);
			press(sheet, KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK);
			assertActiveCell(sheet, 0, lastColumn);
		});
	}

	@Test
	void oneColumnRangeWrapsWithoutCyclingAcrossNonrectangularHoles() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(0, 2, false, false);
			sheet.changeSelection(2, 2, false, true);
			press(sheet, KeyEvent.VK_ENTER, 0);
			assertRangeFocus(sheet, 0, 2, new int[] {0, 1, 2}, new int[] {2});
			press(sheet, KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK);
			assertRangeFocus(sheet, 2, 2, new int[] {0, 1, 2}, new int[] {2});

			sheet.getSelectionModel().removeSelectionInterval(1, 1);
			press(sheet, KeyEvent.VK_TAB, 0);
			assertActiveCell(sheet, 2, 3);
			assertFalse(sheet.getSelection().hasExplicitCellRange());
		});
	}

	@Test
	void columnReorderRetiresRangeTraversalAndRetainsTheSameActiveFieldAndTask() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(0, 1, false, false);
			sheet.changeSelection(1, 2, false, true);
			var model = (com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel();
			var field = model.getFieldInViewColumn(2).getId();
			var activeTask = sheet.getCache().getVisibleNodes().getProjectionIndex()
				.keyAt(sheet.convertRowIndexToModel(1));
			sheet.getColumnModel().moveColumn(2, 1);
			press(sheet, KeyEvent.VK_TAB, 0);
			assertRangeFocus(sheet, 1, 1, new int[] {0, 1}, new int[] {1, 2});
			assertEquals(field, model.getFieldInViewColumn(sheet.getSelection().getActiveColumn()).getId());
			assertEquals(activeTask, sheet.getCache().getVisibleNodes().getProjectionIndex()
				.keyAt(sheet.convertRowIndexToModel(sheet.getSelection().getActiveRow())));
			assertFalse(sheet.getSelection().hasExplicitCellRange());
		});
	}

	@Test
	void filterRefreshDoesNotContinueTraversalOnTheTaskThatReusedTheOldRow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(0, 1, false, false);
			sheet.changeSelection(1, 2, false, true);
			var cache = sheet.getCache();
			var active = cache.getVisibleNodes().getProjectionIndex().keyAt(sheet.convertRowIndexToModel(1));
			var transformer = (com.microproject.ui.view.model.transform.NodeCacheTransformer)
				cache.getVisibleNodes().getTransformer();
			transformer.getTransformer().setHiddenFilter(new com.microproject.node.transform.filtering.NodeFilter() {
				@Override public boolean test(Object object) {
					return !(object instanceof com.microproject.node.Node node
						&& node.getImpl() instanceof NormalTask task && "First task".equals(task.getName()));
				}
			});
			cache.update();
			assertEquals(0, sheet.convertRowIndexToView(cache.getVisibleNodes().getProjectionIndex().rowForKey(active)));
			// Retain a visible range after filtering without publishing a new active field.
			sheet.getSelectionModel().setSelectionInterval(0, 1);
			sheet.getColumnModel().getSelectionModel().setSelectionInterval(1, 2);
			press(sheet, KeyEvent.VK_TAB, 0);
			assertRangeFocus(sheet, 0, 2, new int[] {0, 1}, new int[] {1, 2});
			assertEquals(active, cache.getVisibleNodes().getProjectionIndex()
				.keyAt(sheet.convertRowIndexToModel(sheet.getSelection().getActiveRow())));
			assertFalse(sheet.getSelection().hasExplicitCellRange());
		});
	}

	@Test
	void distributionSheetDoesNotAcquireTaskRangeNavigation() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.timeSpreadsheetCategory);
			sheet.changeSelection(0, 1, false, false);
			sheet.changeSelection(1, 2, false, true);
			assertFalse(sheet.getSelection().hasExplicitCellRange());
			press(sheet, KeyEvent.VK_TAB, 0);
			assertActiveCell(sheet, 1, 3);
		});
	}


	@Test
	void f8ExtendsAndShrinksFromTheOriginalCellAndEscapeEndsTheMode() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(1, 2, false, false);
			Object value = sheet.getValueAt(1, 2);
			press(sheet, KeyEvent.VK_F8, 0);
			press(sheet, KeyEvent.VK_DOWN, 0);
			press(sheet, KeyEvent.VK_RIGHT, 0);
			assertRangeFocus(sheet, 2, 3, new int[] {1, 2}, new int[] {2, 3});
			press(sheet, KeyEvent.VK_UP, 0);
			press(sheet, KeyEvent.VK_LEFT, 0);
			press(sheet, KeyEvent.VK_LEFT, 0);
			assertRangeFocus(sheet, 1, 1, new int[] {1}, new int[] {1, 2});
			press(sheet, KeyEvent.VK_ESCAPE, 0);
			press(sheet, KeyEvent.VK_DOWN, 0);
			assertRangeFocus(sheet, 2, 1, new int[] {2}, new int[] {1});
			assertEquals(value, sheet.getValueAt(1, 2));
			assertFalse(sheet.isEditing());
		});
	}

	@Test
	void f8DoesNotInterceptAnActiveEditorOrShiftF8() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(0, 1, false, false);
			press(sheet, KeyEvent.VK_F8, InputEvent.SHIFT_DOWN_MASK);
			press(sheet, KeyEvent.VK_DOWN, 0);
			assertRangeFocus(sheet, 1, 1, new int[] {1}, new int[] {1});
			press(sheet, KeyEvent.VK_F8, 0);
			sheet.editActiveCell();
			assertTrue(sheet.isEditing());
			press(sheet, KeyEvent.VK_F8, 0);
			assertTrue(sheet.isEditing());
			sheet.getCellEditor().cancelCellEditing();
			press(sheet, KeyEvent.VK_DOWN, 0);
			assertRangeFocus(sheet, 2, 1, new int[] {2}, new int[] {1});
		});
	}

	@Test
	void f8DoesNotExtendTowardAnIndexReusedByAFilter() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(1, 2, false, false);
			press(sheet, KeyEvent.VK_F8, 0);
			var cache = sheet.getCache();
			var transformer = (com.microproject.ui.view.model.transform.NodeCacheTransformer)
				cache.getVisibleNodes().getTransformer();
			transformer.getTransformer().setHiddenFilter(new com.microproject.node.transform.filtering.NodeFilter() {
				@Override public boolean test(Object object) {
					return !(object instanceof com.microproject.node.Node node
						&& node.getImpl() instanceof NormalTask task && "First task".equals(task.getName()));
				}
			});
			cache.update();
			int[] rows = sheet.getSelectedRows(), columns = sheet.getSelectedColumns();
			press(sheet, KeyEvent.VK_DOWN, 0);
			org.junit.jupiter.api.Assertions.assertArrayEquals(rows, sheet.getSelectedRows());
			org.junit.jupiter.api.Assertions.assertArrayEquals(columns, sheet.getSelectedColumns());
		});
	}

	@Test
	void shiftHomeAndShiftEndExtendTheSelectionToTheFirstAndLastFieldOfTheRow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			int last = sheet.getColumnCount() - 1;
			sheet.changeSelection(1, 2, false, false);

			press(sheet, KeyEvent.VK_END, InputEvent.SHIFT_DOWN_MASK);
			assertRangeFocus(sheet, 1, last, new int[] {1}, range(2, last));

			sheet.changeSelection(1, 2, false, false);
			press(sheet, KeyEvent.VK_HOME, InputEvent.SHIFT_DOWN_MASK);
			assertRangeFocus(sheet, 1, 0, new int[] {1}, range(0, 2));
			assertFalse(sheet.isEditing());
		});
	}

	@Test
	void ctrlShiftHomeAndEndExtendTheSelectionToTheCornersOfTheInformation() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			int last = sheet.getColumnCount() - 1;
			sheet.changeSelection(1, 2, false, false);

			press(sheet, KeyEvent.VK_HOME, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
			assertRangeFocus(sheet, 0, 0, new int[] {0, 1}, range(0, 2));

			sheet.changeSelection(1, 2, false, false);
			press(sheet, KeyEvent.VK_END, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
			assertRangeFocus(sheet, 2, last, new int[] {1, 2}, range(2, last));
		});
	}

	@Test
	void ctrlShiftUpAndDownExtendTheSelectionToTheFirstAndLastRow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(1, 2, false, false);

			press(sheet, KeyEvent.VK_UP, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
			assertRangeFocus(sheet, 0, 2, new int[] {0, 1}, new int[] {2});

			sheet.changeSelection(1, 2, false, false);
			press(sheet, KeyEvent.VK_DOWN, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);
			assertRangeFocus(sheet, 2, 2, new int[] {1, 2}, new int[] {2});
		});
	}

	@Test
	void shiftPageDownAndPageUpExtendTheSelectionByOnePageWithoutLeavingTheTaskRows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(0, 2, false, false);

			press(sheet, KeyEvent.VK_PAGE_DOWN, InputEvent.SHIFT_DOWN_MASK);
			int end = sheet.getSelection().getActiveRow();
			assertTrue(end >= 1 && end <= 2, "one page down stays within the task rows: " + end);
			assertEquals(0, sheet.getSelectedRows()[0]);
			assertEquals(end, sheet.getSelectedRows()[sheet.getSelectedRowCount() - 1]);
			assertEquals(2, sheet.getSelection().getActiveColumn());

			sheet.changeSelection(2, 2, false, false);
			press(sheet, KeyEvent.VK_PAGE_UP, InputEvent.SHIFT_DOWN_MASK);
			int top = sheet.getSelection().getActiveRow();
			assertTrue(top >= 0 && top <= 1, "one page up moves up: " + top);
			assertEquals(top, sheet.getSelectedRows()[0]);
			assertEquals(2, sheet.getSelectedRows()[sheet.getSelectedRowCount() - 1]);
		});
	}

	/**
	 * While a cell is edited, Shift+Home/End, Shift+Left/Right and Ctrl+Shift+Left/Right/Home/End
	 * act on the characters in the editor (Microsoft Project's entry-bar rows: Shift+Home and
	 * Shift+End extend the selection to the start or end of the text).  The table selection, the
	 * active cell and the edit are unchanged (#2873).  The keys go to the editor component, as the
	 * keyboard focus manager delivers them; the same keys sent to the table while an editor is
	 * attached but not focused are a harness artifact, not a product path (see the PR for #2873).
	 */
	@Test
	void selectionKeysWhileEditingSelectTheEditorTextOnly() throws Exception {
		// The Aqua text-field key bindings (the default look and feel on macOS) differ from the
		// Windows/Linux ones that Microsoft Project's documented keys map to.
		org.junit.jupiter.api.Assumptions.assumeFalse(
			System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("mac"));
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(1, 1, false, false);
			assertTrue(sheet.editActiveCell());
			assertTrue(sheet.isEditing());
			javax.swing.text.JTextComponent text = editorText(sheet);
			// Line navigation needs a laid-out view; the editor is not on screen in a unit test.
			text.setSize(400, 24);
			text.setText("Alpha beta gamma");
			text.setCaretPosition(text.getDocument().getLength());
			int length = text.getDocument().getLength();

			keyInEditor(text, KeyEvent.VK_HOME, InputEvent.SHIFT_DOWN_MASK);
			assertEditorSelection(text, "Shift+Home", 0, length);
			assertEditStillOnOriginalCell(sheet, "Shift+Home");

			// Character moves need a painted view to compute the next position, which a headless
			// unit test does not have; the real-key GUI test checks the selected characters.
			// Here the editor itself must own the keys, so they never reach the table.
			for (int arrow : new int[] {KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT}) {
				text.setCaretPosition(0);
				assertTrue(text.getInputMap().get(KeyStroke.getKeyStroke(arrow, InputEvent.SHIFT_DOWN_MASK)) != null);
				keyInEditor(text, arrow, InputEvent.SHIFT_DOWN_MASK);
			}
			assertEditStillOnOriginalCell(sheet, "Shift+Left/Right");

			text.setCaretPosition(0);
			int wordMask = InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK;
			keyInEditor(text, KeyEvent.VK_RIGHT, wordMask);
			assertEditorSelection(text, "Ctrl+Shift+Right", 0, "Alpha ".length());
			keyInEditor(text, KeyEvent.VK_LEFT, wordMask);
			assertEditorSelection(text, "Ctrl+Shift+Left", 0, 0);
			assertEditStillOnOriginalCell(sheet, "Ctrl+Shift+Left/Right");

			text.setCaretPosition(0);
			keyInEditor(text, KeyEvent.VK_END, InputEvent.SHIFT_DOWN_MASK);
			assertEditorSelection(text, "Shift+End", 0, length);
			text.setCaretPosition(length);
			keyInEditor(text, KeyEvent.VK_HOME, wordMask);
			assertEditorSelection(text, "Ctrl+Shift+Home", 0, length);
			text.setCaretPosition(0);
			keyInEditor(text, KeyEvent.VK_END, wordMask);
			assertEditorSelection(text, "Ctrl+Shift+End", 0, length);
			assertEditStillOnOriginalCell(sheet, "Shift/Ctrl+Shift+Home/End");
			assertEquals("Alpha beta gamma", text.getText());
		});
	}

	/**
	 * While a cell is edited, Ctrl+Home / Ctrl+End move the caret to the start / end of the input.
	 * The table selection, the active cell and the edit are unchanged (#2884).
	 */
	@Test
	void ctrlHomeAndEndWhileEditingMoveTheEditorCaretOnly() throws Exception {
		org.junit.jupiter.api.Assumptions.assumeFalse(
			System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("mac"));
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(1, 1, false, false);
			assertTrue(sheet.editActiveCell());
			assertTrue(sheet.isEditing());
			javax.swing.text.JTextComponent text = editorText(sheet);
			text.setSize(400, 24);
			text.setText("Alpha beta gamma");
			int length = text.getDocument().getLength();
			text.setCaretPosition(length);

			keyInEditor(text, KeyEvent.VK_HOME, InputEvent.CTRL_DOWN_MASK);
			assertEditorSelection(text, "Ctrl+Home", 0, 0);
			assertEditStillOnOriginalCell(sheet, "Ctrl+Home");
			keyInEditor(text, KeyEvent.VK_END, InputEvent.CTRL_DOWN_MASK);
			assertEditorSelection(text, "Ctrl+End", length, length);
			assertEditStillOnOriginalCell(sheet, "Ctrl+End");
			assertEquals("Alpha beta gamma", text.getText());
		});
	}

	private static javax.swing.text.JTextComponent editorText(SpreadSheet sheet) {
		java.awt.Component editor = sheet.getEditorComponent();
		if (editor instanceof com.microproject.ui.view.spreadsheet.renderer.NameCellComponent name)
			return (javax.swing.text.JTextComponent) name.getTextComponent();
		return (javax.swing.text.JTextComponent) editor;
	}

	private static void keyInEditor(javax.swing.text.JTextComponent text, int keyCode, int modifiers) {
		KeyEvent event = new KeyEvent(text, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
			modifiers, keyCode, KeyEvent.CHAR_UNDEFINED);
		SwingUtilities.processKeyBindings(event);
	}

	private static void assertEditorSelection(javax.swing.text.JTextComponent text, String key, int start, int end) {
		assertEquals(start, text.getSelectionStart(), key + ": selection start");
		assertEquals(end, text.getSelectionEnd(), key + ": selection end");
	}

	private static void assertEditStillOnOriginalCell(SpreadSheet sheet, String key) {
		assertTrue(sheet.isEditing(), key + ": the edit continues");
		assertEquals(1, sheet.getEditingRow(), key + ": editing row");
		assertRangeFocus(sheet, 1, 1, new int[] {1}, new int[] {1});
	}

	private static int[] range(int from, int to) {
		return java.util.stream.IntStream.rangeClosed(from, to).toArray();
	}

	private static void assertRangeFocus(SpreadSheet sheet, int row, int column, int[] rows, int[] columns) {
		assertEquals(row, sheet.getSelection().getActiveRow());
		assertEquals(column, sheet.getSelection().getActiveColumn());
		org.junit.jupiter.api.Assertions.assertArrayEquals(rows, sheet.getSelectedRows());
		org.junit.jupiter.api.Assertions.assertArrayEquals(columns, sheet.getSelectedColumns());
	}

	private static void assertActiveCell(SpreadSheet sheet, int row, int column) {
		assertEquals(row, sheet.getSelection().getActiveRow(), "active row");
		assertEquals(column, sheet.getSelection().getActiveColumn(), "active column");
		assertTrue(sheet.isCellSelected(row, column), "the active cell must be selected");
		assertEquals(1, sheet.getSelectedRowCount(), "navigation collapses the selection to one row");
		assertEquals(1, sheet.getSelectedColumnCount(), "navigation collapses the selection to one column");
	}

	private static void press(SpreadSheet sheet, int keyCode, int modifiers) {
		sheet.processKeyEvent(new KeyEvent(sheet, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
			modifiers, keyCode, KeyEvent.CHAR_UNDEFINED));
	}

	private static SpreadSheet createSheet() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("navigation-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		for (String name : new String[] {"First task", "Second task", "Third task"})
			createTask(project, name);
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()),
			"navigation-test",
			null);
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		SpreadSheetUtils.setFieldsAndContext(sheet,
			cache,
			SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.entry",
			true);
		cache.update();
		return sheet;
	}

	private static void createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
	}
}
