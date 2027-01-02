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
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport;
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
	void rejectedCrossRowTabReleasesOnlyTheNewDestinationLease(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var sheet = createSheet();
			var model = (SpreadSheetModel) sheet.getModel();
			var source = (NormalTask) model.getNodeInRow(0).getImpl();
			var target = (NormalTask) model.getNodeInRow(1).getImpl();
			var document = dir.resolve("shared.mpo").toString();
			var local = new com.microproject.collaboration.CollaborationSession(source.getProject(), document, "local");
			var peer = new com.microproject.collaboration.CollaborationSession(source.getProject(), document, "peer");
			source.getProject().setCollaborationSession(local);
			try {
				int col = -1;
				for (int c = 1; c < sheet.getColumnCount(); c++)
					if ("Field.duration".equals(model.getFieldInViewColumn(c).getId())) col = c;
				assertTrue(col > 0);
				int last = sheet.getColumnCount() - 1;
				sheet.moveColumn(col, last);
				sheet.changeSelection(0, last, false, false);
				assertTrue(sheet.editActiveCell());
				assertTrue(local.getLocalLocks().contains(source.getUniqueId()));
				editorText(sheet).setText("!!!!");
				keyInEditor(editorText(sheet), KeyEvent.VK_TAB, 0);
				assertTrue(sheet.isCellEditing(0, last));
				assertFalse(local.getLocalLocks().contains(target.getUniqueId()));
				assertTrue(local.getLocalLocks().contains(source.getUniqueId()));
				// Failed navigation must not block the other collaborator from the next row.
				assertTrue(peer.tryAcquireTaskLock(target));
				assertFalse(peer.tryAcquireTaskLock(source));
				peer.stop();
				// Conversely, an already-owned destination lease must be preserved.
				assertTrue(local.tryAcquireTaskLock(target));
				keyInEditor(editorText(sheet), KeyEvent.VK_TAB, 0);
				assertTrue(sheet.isCellEditing(0, last));
				assertTrue(local.getLocalLocks().contains(target.getUniqueId()));
				editorText(sheet).setText("2d");
				keyInEditor(editorText(sheet), KeyEvent.VK_TAB, 0);
				assertTrue(sheet.isCellEditing(1, 1));
				assertTrue(local.getLocalLocks().contains(target.getUniqueId()));
			} finally {
				source.getProject().setCollaborationSession(null);
				local.stop();
				peer.stop();
			}
		});
	}

	@Test
	void rejectedDurationTabKeepsItsDraftForCorrection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var sheet = createSheet();
			var model = (SpreadSheetModel)sheet.getModel();
			int column = -1;
			for (int c = 1; c < sheet.getColumnCount(); c++)
				if ("Field.duration".equals(model.getFieldInViewColumn(c).getId())) column = c;
			assertTrue(column > 0);
			var task = (NormalTask) model.getNodeInRow(1).getImpl();
			long old = task.getDurationMillis();
			sheet.changeSelection(1, column, false, false);
			assertTrue(sheet.editActiveCell());
			var editor = editorText(sheet);
			editor.setText("!!!!");
			keyInEditor(editor, KeyEvent.VK_TAB, 0);
			assertActiveCell(sheet, 1, column);
			assertTrue(sheet.isCellEditing(1, column));
			assertEquals("!!!!", editorText(sheet).getText());
			assertEquals(old, task.getDurationMillis());
			editorText(sheet).setText("2d");
			keyInEditor(editorText(sheet), KeyEvent.VK_TAB, 0);
			assertEquals(2L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay(), task.getDurationMillis());
			assertTrue(sheet.isEditing() && sheet.getEditingColumn() != column);
		});
	}

	@Test
	void tabTracksTheTaskAndFieldIfCommittingReordersTheSheet() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var sheet = createSheet(new SpreadSheet() {
				@Override public void editingStopped(javax.swing.event.ChangeEvent e) {
					super.editingStopped(e);
					// Synchronous projection change at the edit boundary.
					((javax.swing.table.TableRowSorter<?>)getRowSorter()).sort();
				}
			});
			var model = (SpreadSheetModel) sheet.getModel();
			var sorter = new javax.swing.table.TableRowSorter<>(model);
			sheet.setRowSorter(sorter);
			int name = sheet.convertColumnIndexToModel(1);
			sorter.setSortKeys(java.util.List.of(new javax.swing.RowSorter.SortKey(name, javax.swing.SortOrder.ASCENDING)));
			sorter.sort();
			var original = model.getNodeInRow(0);
			var before = sheet.convertRowIndexToView(0);
			sheet.changeSelection(before, 1, false, false);
			assertTrue(sheet.editActiveCell());
			var editor = editorText(sheet);
			editor.setText("Zulu renamed");
			keyInEditor(editor, KeyEvent.VK_TAB, 0);
			int after = sheet.convertRowIndexToView(0);
			assertTrue(before != after, "the edited task must change its visible row");
			assertEquals("Zulu renamed", ((NormalTask)original.getImpl()).getName());
			assertActiveCell(sheet, after, 2);
			assertTrue(sheet.isCellEditing(after, 2));
		});
	}

	@Test
	void tabWrapsOverReadOnlyColumnsAndRefusedDestinationKeepsSourceDraft() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var deny = new boolean[1];
			var sheet = createSheet(new SpreadSheet() {
				@Override protected com.microproject.ui.view.collaboration.CollaborationHelper.EditorReservation reserveCellEditor(com.microproject.node.Node node) {
					return deny[0] ? null : super.reserveCellEditor(node);
				}
			});
			int last = sheet.getColumnCount() - 1;
			sheet.moveColumn(1, last); // move Name to end; first editable field is now Task Mode
			sheet.changeSelection(0, last, false, false);
			assertTrue(sheet.editActiveCell());
			var text = editorText(sheet);
			var task = (NormalTask) ((SpreadSheetModel)sheet.getModel()).getNodeInRow(0).getImpl();
			String original = task.getName();
			text.setText("Draft");
			deny[0] = true;
			keyInEditor(text, KeyEvent.VK_TAB, 0);
			assertTrue(sheet.isCellEditing(0, last));
			assertEquals("Draft", text.getText());
			assertEquals(original, task.getName());
			deny[0] = false;
			keyInEditor(text, KeyEvent.VK_TAB, 0);
			assertTrue(sheet.isCellEditing(1, 1));
			assertActiveCell(sheet, 1, 1);
			assertEquals("Draft", task.getName());
			var source = sheet.getEditorComponent();
			SwingUtilities.processKeyBindings(new KeyEvent(source, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
					InputEvent.SHIFT_DOWN_MASK, KeyEvent.VK_TAB, KeyEvent.CHAR_UNDEFINED));
			assertTrue(sheet.isCellEditing(0, last));
			assertActiveCell(sheet, 0, last);
		});
	}

	@Test
	void tabFromActiveNameEditorCommitsAndStartsNextEditableField() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(1, 1, false, false);
			assertTrue(sheet.editActiveCell());
			var text = editorText(sheet);
			var model = (SpreadSheetModel) sheet.getModel();
			var task = (NormalTask) model.getNodeInRow(1).getImpl();
			String original = task.getName();
			text.setText("しけん");
			text.putClientProperty(ImeTextInputSupport.COMPOSITION_PROPERTY, Boolean.TRUE);
			keyInEditor(text, KeyEvent.VK_TAB, 0);
			assertTrue(sheet.isCellEditing(1, 1));
			assertEquals(original, task.getName());
			text.putClientProperty(ImeTextInputSupport.COMPOSITION_PROPERTY, Boolean.FALSE);
			text.setText("確定済み");
			var tab = KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0);
			assertFalse(text.getFocusTraversalKeys(java.awt.KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS)
					.contains(tab), "AWT must not consume a plain Tab before the sheet editor");
			keyInEditor(text, KeyEvent.VK_TAB, 0);
			assertActiveCell(sheet, 1, 2);
			assertTrue(sheet.isCellEditing(1, 2));
			assertEquals("確定済み", task.getName());
			var source = sheet.getEditorComponent();
			var reverse = new KeyEvent(source, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
					InputEvent.SHIFT_DOWN_MASK, KeyEvent.VK_TAB, KeyEvent.CHAR_UNDEFINED);
			SwingUtilities.processKeyBindings(reverse);
			assertActiveCell(sheet, 1, 1);
			assertTrue(sheet.isCellEditing(1, 1));
		});
	}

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

			assertSingleCell(sheet, 1, 2);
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
			assertSingleCell(sheet, 0, 2);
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
			assertRowOfActiveCell(sheet, 2, 1);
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
			assertRowOfActiveCell(sheet, 1, 1);
			press(sheet, KeyEvent.VK_F8, 0);
			sheet.editActiveCell();
			assertTrue(sheet.isEditing());
			press(sheet, KeyEvent.VK_F8, 0);
			assertTrue(sheet.isEditing());
			sheet.getCellEditor().cancelCellEditing();
			press(sheet, KeyEvent.VK_DOWN, 0);
			assertRowOfActiveCell(sheet, 2, 1);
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

	@Test
	void anArrowKeyLeavesTheRowSelectedAndPaintedAsAClickDoes() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet clicked = createSheet();
			click(clicked, 2, 1);
			SpreadSheet moved = createSheet();
			click(moved, 1, 1);
			press(moved, KeyEvent.VK_DOWN, 0);

			assertRowOfActiveCell(moved, 2, 1);
			assertRowOfActiveCell(clicked, 2, 1);
			for (int column = 0; column < moved.getColumnCount(); column++)
				assertEquals(background(clicked, 2, column), background(moved, 2, column), "column " + column);
			assertFalse(background(moved, 2, 0).equals(background(moved, 0, 0)), "the row is highlighted");
		});
	}

	@Test
	void enterFromNameEditorAndKeyboardNavigationSelectOnlyTheBlankCell() throws Exception {
		SpreadSheet[] holder = new SpreadSheet[1];
		int[] blank = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			var sheet = holder[0] = createSheet();
			var model = (SpreadSheetModel) sheet.getModel();
			var task = (NormalTask) model.getNodeInRow(2).getImpl();
			var hierarchy = task.getProject().getTaskModel().getHierarchy();
			hierarchy.setNbEndVoidNodes(2);
			hierarchy.checkEndVoidNodes(com.microproject.node.model.NodeModel.EVENT);
			sheet.getCache().update();
			blank[0] = 3;
			assertTrue(sheet.getRowCount() > blank[0]);
			assertTrue(model.getNode(sheet.convertRowIndexToModel(blank[0])).isVoid());
			click(sheet, 2, 1);
			assertRowOfActiveCell(sheet, 2, 1);
			assertTrue(sheet.editActiveCell());
			editorText(sheet).setText("Renamed real task");
			keyInEditor(editorText(sheet), KeyEvent.VK_ENTER, 0);
			assertFalse(sheet.isEditing());
			assertEquals("Renamed real task", task.getName());
		});
		// Enter schedules its actual post-commit navigation on the EDT; fence that callback.
		SwingUtilities.invokeAndWait(() -> {
			var sheet = holder[0];
			int row = blank[0];
			assertSingleCell(sheet, row, 1);
			assertFalse(sheet.isRowHeaderSelectionActive());
			assertEquals(sheet.getSelectionBackground(), background(sheet, row, 1));
			assertFalse(sheet.getSelectionBackground().equals(background(sheet, row, 2)));
			press(sheet, KeyEvent.VK_RIGHT, 0);
			assertSingleCell(sheet, row, 2);
			press(sheet, KeyEvent.VK_LEFT, 0);
			assertSingleCell(sheet, row, 1);
			press(sheet, KeyEvent.VK_UP, 0);
			assertRowOfActiveCell(sheet, row - 1, 1);
			press(sheet, KeyEvent.VK_DOWN, 0);
			assertSingleCell(sheet, row, 1);
			sheet.selectRowAndAllColumns(row);
			assertTrue(sheet.isRowHeaderSelectionActive());
			assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount());
			click(sheet, row, 1);
			assertRowOfActiveCell(sheet, row, 1);
			assertEquals(sheet.getSelectionBackground(), background(sheet, row, 2));
			assertTrue(sheet.editActiveCell());
			editorText(sheet).setText("New task from placeholder");
			keyInEditor(editorText(sheet), KeyEvent.VK_ENTER, 0);
		});
		SwingUtilities.invokeAndWait(() -> {
			var sheet = holder[0];
			var model = (SpreadSheetModel) sheet.getModel();
			int row = blank[0];
			assertEquals("New task from placeholder", ((NormalTask)model.getNodeInRow(row).getImpl()).getName());
			assertTrue(model.getNode(sheet.convertRowIndexToModel(row + 1)).isVoid());
			assertSingleCell(sheet, row + 1, 1);
		});
	}

	@Test
	void resourcePlaceholderKeepsExistingKeyboardRowSelection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			ResourcePool pool = ResourcePool.createRourcePool("resource-navigation-test", undo);
			Project project = Project.createProject(pool, undo);
			project.initialize(false, false);
			pool.addProject(project);
			pool.setLocal(true);
			pool.createScriptedResource().setName("Resource A");
			var hierarchy = project.getResourceModel().getHierarchy();
			hierarchy.setNbEndVoidNodes(2);
			hierarchy.checkEndVoidNodes(com.microproject.node.model.NodeModel.EVENT);
			var sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.resourceSpreadsheetCategory);
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createResourceNodeModelCache(pool, project.getResourceModel()), "resource-navigation-test", null);
			try {
				SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.resourceSpreadsheetCategory,
					"Spreadsheet.Resource.entryWorkResources", true);
				cache.update();
				var model = (SpreadSheetModel)sheet.getModel();
				assertTrue(model.getNode(sheet.convertRowIndexToModel(1)).isVoid());
				click(sheet, 0, 1);
				assertRowOfActiveCell(sheet, 0, 1);
				press(sheet, KeyEvent.VK_DOWN, 0);
				assertRowOfActiveCell(sheet, 1, 1);
			} finally {
				cache.close();
			}
		});
	}

	@Test
	void everyKeyboardMoveKeepsTheWholeRowSelected() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			click(sheet, 0, 1);
			int[][] moves = {{KeyEvent.VK_DOWN, 0}, {KeyEvent.VK_UP, 0}, {KeyEvent.VK_RIGHT, 0},
				{KeyEvent.VK_LEFT, 0}, {KeyEvent.VK_TAB, 0}, {KeyEvent.VK_TAB, InputEvent.SHIFT_DOWN_MASK},
				{KeyEvent.VK_ENTER, 0}, {KeyEvent.VK_END, 0}, {KeyEvent.VK_HOME, 0},
				{KeyEvent.VK_DOWN, InputEvent.CTRL_DOWN_MASK}, {KeyEvent.VK_UP, InputEvent.CTRL_DOWN_MASK},
				{KeyEvent.VK_PAGE_DOWN, 0}, {KeyEvent.VK_PAGE_UP, 0}};
			for (int[] move : moves) {
				press(sheet, move[0], move[1]);
				assertRowOfActiveCell(sheet, sheet.getSelection().getActiveRow(), sheet.getSelection().getActiveColumn());
			}
			click(sheet, 0, 1);
			press(sheet, KeyEvent.VK_PAGE_DOWN, 0);
			assertEquals(1, sheet.getSelection().getActiveColumn(), "Page Down stays in the field");
		});
	}

	@Test
	void shiftArrowSelectsOnlyACellRangeFromTheActiveCell() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			click(sheet, 0, 1);
			press(sheet, KeyEvent.VK_DOWN, 0);
			press(sheet, KeyEvent.VK_DOWN, InputEvent.SHIFT_DOWN_MASK);
			assertRangeFocus(sheet, 2, 1, new int[] {1, 2}, new int[] {1});

			click(sheet, 1, 1);
			press(sheet, KeyEvent.VK_RIGHT, InputEvent.SHIFT_DOWN_MASK);
			assertRangeFocus(sheet, 1, 2, new int[] {1}, new int[] {1, 2});
		});
	}

	private static void assertRowOfActiveCell(SpreadSheet sheet, int row, int column) {
		assertRangeFocus(sheet, row, column, new int[] {row}, range(0, sheet.getColumnCount() - 1));
		assertFalse(sheet.isRowHeaderSelectionActive(), "a moved cell is not a row-header selection");
	}

	private static java.awt.Color background(SpreadSheet sheet, int row, int column) {
		return sheet.prepareRenderer(sheet.getCellRenderer(row, column), row, column).getBackground();
	}

	/** The sheet's own press route; a dispatched mouse event needs a display. */
	private static void click(SpreadSheet sheet, int row, int column) {
		var bounds = sheet.getCellRect(row, column, true);
		try {
			var press = SpreadSheet.class.getDeclaredMethod("handleTableMousePressed", java.awt.event.MouseEvent.class);
			press.setAccessible(true);
			press.invoke(sheet, new java.awt.event.MouseEvent(sheet, java.awt.event.MouseEvent.MOUSE_PRESSED,
				System.currentTimeMillis(), 0, bounds.x + bounds.width - 3, bounds.y + bounds.height / 2, 1, false,
				java.awt.event.MouseEvent.BUTTON1));
		} catch (ReflectiveOperationException exception) {
			throw new AssertionError(exception);
		}
	}

	/**
	 * The editor takes the key from the text field of the look and feel; the product binds none itself.
	 * Windows and Linux use Ctrl+Delete. Both look and feels on macOS (Aqua and FlatLaf) follow the
	 * system and use Option+Delete; Ctrl+Delete has no meaning in a text field there.
	 */
	@Test
	void ctrlDeleteInEditorDeletesOneWordAndCancelRestoresTheCell() throws Exception {
		boolean mac = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("mac");
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.changeSelection(1, 1, false, false);
			var before = rowValues(sheet, 1);
			assertTrue(sheet.editActiveCell());
			var text = editorText(sheet);
			text.setText("Alpha beta");
			text.setCaretPosition(6);
			keyInEditor(text, KeyEvent.VK_DELETE, mac ? InputEvent.ALT_DOWN_MASK : InputEvent.CTRL_DOWN_MASK);
			assertEquals("Alpha ", text.getText());
			assertEditStillOnOriginalCell(sheet, mac ? "Option+Delete" : "Ctrl+Delete");
			assertEquals(before, rowValues(sheet, 1));
			sheet.getCellEditor().cancelCellEditing();
			assertSingleCell(sheet, 1, 1);
			assertEquals(before, rowValues(sheet, 1));
		});
	}

	@Test
	void ctrlDeleteChangesOnlyTheActiveCellAfterAMoveOrAClickAndOneUndoRestores() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (boolean moved : new boolean[] {true, false}) {
				SpreadSheet sheet = createSheet();
				int name = nameColumn(sheet);
				activate(sheet, name, moved);
				var before = rowValues(sheet, 1);
				var undo = undoController(sheet);
				undo.clear();

				assertTrue(sheet.clearSelectedCellValues());

				assertOnlyCleared(sheet, before, name);
				undo.undo();
				assertEquals(before, rowValues(sheet, 1));
			}
		});
	}

	@Test
	void cutChangesOnlyTheActiveCellAfterAMoveOrAClick() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (boolean moved : new boolean[] {true, false}) {
				SpreadSheet sheet = createSheet();
				int name = nameColumn(sheet);
				activate(sheet, name, moved);
				var before = rowValues(sheet, 1);
				var undo = undoController(sheet);
				undo.clear();

				new com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferHandler(sheet)
					.exportToClipboard(sheet, new java.awt.datatransfer.Clipboard("cut"), javax.swing.TransferHandler.MOVE);

				assertOnlyCleared(sheet, before, name);
				undo.undo();
				assertEquals(before, rowValues(sheet, 1));
			}
		});
	}

	@Test
	void fillChangesNothingBeyondTheActiveCellAfterAMoveOrAClick() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (boolean moved : new boolean[] {true, false}) {
				for (var direction : com.microproject.ui.view.spreadsheet.FillCommand.FillDirection.values()) {
					SpreadSheet sheet = createSheet();
					showNameAndText(sheet);
					activate(sheet, 0, moved);
					var before = java.util.List.of(sheet.getValueAt(1, 0), sheet.getValueAt(1, 1));
					var undo = undoController(sheet);
					undo.clear();

					sheet.fillSelection(direction);

					assertEquals(before, java.util.List.of(sheet.getValueAt(1, 0), sheet.getValueAt(1, 1)),
						direction + " moved=" + moved);
					assertFalse(undo.canUndo(), direction + " moved=" + moved);
				}
			}
		});
	}

	/** Two text columns with different values, so that a fill across the row would succeed and show. */
	private static void showNameAndText(SpreadSheet sheet) {
		// A fresh array: the editing methods of the shared one register copies in the dictionary.
		var fields = new com.microproject.view.configuration.SpreadSheetFieldArray();
		fields.add(((com.microproject.view.configuration.SpreadSheetFieldArray) sheet.getFieldArray()).get(0));
		for (String id : new String[] {"Field.name", "Field.notes"})
			fields.add(com.microproject.configuration.Configuration.getFieldFromId(id));
		sheet.setFieldArray(fields);
		var model = (SpreadSheetModel) sheet.getModel();
		model.setValueAt("Note", 1, model.getModelColumnForViewColumn(1));
		assertEquals("Note", sheet.getValueAt(1, 1));
	}

	@Test
	void aRowChosenByItsNumberStillClearsAsAWholeRow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet();
			sheet.selectRowAndAllColumns(1);

			var block = sheet.cellCommandBlock();

			org.junit.jupiter.api.Assertions.assertArrayEquals(new int[] {1}, block.rows());
			org.junit.jupiter.api.Assertions.assertArrayEquals(range(0, sheet.getColumnCount() - 1), block.columns());
		});
	}

	/** Puts the name cell of the second task under the cursor, by keyboard or by click. */
	private static void activate(SpreadSheet sheet, int column, boolean moved) {
		// Scheduled before the snapshot, so that only the command under test changes values.
		var scheduled = (NormalTask) ((SpreadSheetModel) sheet.getModel()).getNodeInRow(1).getImpl();
		// A second clearable value in the row, so that a command widened to the row shows.
		var worker = scheduled.getProject().getResourcePool().newResourceInstance();
		worker.setName("Worker");
		com.microproject.model.assignment.AssignmentService.getInstance().newAssignment(scheduled, worker, 1.0D, 0L, sheet);
		scheduled.getProject().recalculate();
		if (moved) {
			click(sheet, 0, column);
			press(sheet, KeyEvent.VK_DOWN, 0);
		} else {
			click(sheet, 1, column);
		}
		assertRowOfActiveCell(sheet, 1, column);
	}

	private static int nameColumn(SpreadSheet sheet) {
		for (int column = 0; column < sheet.getColumnCount(); column++)
			if (sheet.isNameFieldColumn(column))
				return column;
		throw new AssertionError("no name column");
	}

	private static java.util.List<String> rowValues(SpreadSheet sheet, int row) {
		// Column 0 holds the indicators, which describe the row and have no value of their own.
		return java.util.stream.IntStream.range(1, sheet.getColumnCount())
			.mapToObj(column -> String.valueOf(sheet.getValueAt(row, column))).toList();
	}

	private static void assertOnlyCleared(SpreadSheet sheet, java.util.List<String> before, int column) {
		var expected = new java.util.ArrayList<>(before);
		expected.set(column - 1, "");
		assertEquals(expected, rowValues(sheet, 1));
	}

	private static DataFactoryUndoController undoController(SpreadSheet sheet) {
		var task = (NormalTask) ((SpreadSheetModel) sheet.getModel()).getNodeInRow(1).getImpl();
		return (DataFactoryUndoController) task.getProject().getUndoController();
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
		assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount(), "navigation highlights the whole row");
	}

	private static void assertSingleCell(SpreadSheet sheet, int row, int column) {
		assertRangeFocus(sheet, row, column, new int[] {row}, new int[] {column});
	}

	private static void press(SpreadSheet sheet, int keyCode, int modifiers) {
		sheet.processKeyEvent(new KeyEvent(sheet, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
			modifiers, keyCode, KeyEvent.CHAR_UNDEFINED));
	}

	private static SpreadSheet createSheet() {
		return createSheet(new SpreadSheet());
	}

	private static SpreadSheet createSheet(SpreadSheet sheet) {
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
