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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.filtering.ColumnValueFilter;
import com.microproject.node.transform.sorting.TaskSortSpec;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.SpreadSheetRowHeader;
import com.microproject.ui.view.spreadsheet.command.TaskHierarchyEditIntent;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.Task;
import com.microproject.i18n.Messages;
import com.microproject.ui.menu.MenuManager;
import com.microproject.undo.DataFactoryUndoController;

class SpreadSheetMouseInteractionTest {
	@Test
	void msProjectShortcutMovesAWholeTaskRowAndHonorsBoundaries() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture=createFixture();
			RecordingSpreadSheet sheet=fixture.sheet();
			int firstRow=findRow(sheet,fixture.firstTask());
			int secondRow=findRow(sheet,fixture.secondTask());
			sheet.selectRowAndAllColumns(secondRow);
			assertTrue(sheet.canMoveSelectedTaskRows(-1,true));
			sheet.moveSelectedTaskRows(-1);

			assertTrue(findRow(sheet,fixture.secondTask())<findRow(sheet,fixture.firstTask()));
			assertFalse(sheet.canMoveSelectedTaskRows(-1,true));
			assertEquals(firstRow,findRow(sheet,fixture.secondTask()));
		});
	}

	@Test
	void singleClickSelectsTheClickedTaskRowWithoutStartingAnEdit() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			int column = findNameColumn(sheet);

			sheet.handleTableMousePressed(mousePress(sheet, row, column, MouseEvent.BUTTON1, 1));

			assertEquals(row, sheet.getSelectedRow());
			assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount(),
				"a task-cell click must select the complete task row");
			assertTrue(sheet.isRowFullySelected(row));
			assertFalse(sheet.isEditing());
			assertEquals(0, sheet.informationOpenCount);
		});
	}

	@Test
	void doubleClickSelectsTheTaskAndOpensInformationWithoutEditingTheCell() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			int column = findNameColumn(sheet);

			sheet.handleTableMousePressed(mousePress(sheet, row, column, MouseEvent.BUTTON1, 2));

			assertEquals(row, sheet.getSelectedRow());
			assertTrue(sheet.getSelection().isActiveCell(row, column));
			assertTrue(sheet.isRowFullySelected(row));
			assertFalse(sheet.isEditing());
			assertEquals(1, sheet.informationOpenCount);
			assertEquals(row, sheet.informationRow);
			assertEquals(column, sheet.informationColumn);
		});
	}

	@Test
	void rightClickSelectsTheClickedTaskAndShowsItsPopup() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int firstRow = findRow(sheet, fixture.firstTask());
			int secondRow = findRow(sheet, fixture.secondTask());
			int column = findNameColumn(sheet);
			sheet.changeSelection(firstRow, column, false, false);

			sheet.dispatchEvent(mousePress(sheet, secondRow, column, MouseEvent.BUTTON3, 1));
			sheet.dispatchEvent(mouseReleasePopup(sheet, secondRow, column));

			assertEquals(secondRow, sheet.getSelectedRow());
			assertTrue(sheet.getSelection().isActiveCell(secondRow, column));
			assertTrue(sheet.isRowFullySelected(secondRow));
			assertTrue(sheet.popupShown);
			assertEquals(secondRow, sheet.shownPopup.getRow());
			assertEquals(column, sheet.shownPopup.getCol());
		});
	}

	@Test
	void doubleClickResolvesTheTaskFromItsClickedRowInsteadOfCurrentSelection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			int row = findRow(fixture.sheet(), fixture.secondTask());

			assertSame(fixture.secondTask(), fixture.sheet().getTaskAtRow(row));
		});
	}

	@Test
	void taskTableDoubleClickNeverStartsCellEditing() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int nameColumn = findNameColumn(sheet);
			int row = findRow(sheet, fixture.secondTask());
			assertFalse(sheet.editCellAt(row, nameColumn, mousePress(sheet, row, nameColumn,
					MouseEvent.BUTTON1, 2)));
		});
	}

	@Test
	void notesDoubleClickUsesStableFieldIdAcrossLocalizedLabels() {
		Field notes = new Field();
		notes.setId("Field.notes");
		notes.setName("メモ");

		assertTrue(SpreadSheet.isNotesField(notes));
	}

	@Test
	void taskTableReinitializationDoesNotDuplicateMousePressHandling() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			int column = findNameColumn(sheet);

			// Rebuilding the task table happens when fields/context are reapplied.
			// Dispatch through Swing so every registered listener participates; prior to
			// the fix this invoked the custom press path twice.
			SpreadSheetUtils.setFieldsAndContext(sheet,
				fixture.sheet().getCache(),
				SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry",
				true);
			fixture.sheet().getCache().update();
			row = findRow(sheet, fixture.secondTask());
			column = findNameColumn(sheet);
			// BasicTableUI asks HeadlessToolkit for the native menu shortcut mask
			// on every plain press. This regression is specifically about the
			// spreadsheet's own post-delegate handler, so isolate that route from
			// the platform UI delegate while retaining normal component dispatch.
			sheet.setUI(null);
			sheet.resetMousePressCount();
			sheet.dispatchEvent(mousePress(sheet, row, column, MouseEvent.BUTTON1, 1));
			sheet.dispatchEvent(mousePress(sheet, row, column, MouseEvent.BUTTON1, 1));

			assertEquals(2, sheet.tableMousePressCount,
				"two physical clicks must reach the task-table handler exactly twice after a rebuild");
		});
	}

	@Test
	void popupTriggerOnMouseReleaseShowsTheSameTaskPopup() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			int column = findNameColumn(sheet);

			sheet.dispatchEvent(mouseReleasePopup(sheet, row, column));

			assertTrue(sheet.popupShown);
			assertEquals(row, sheet.shownPopup.getRow());
			assertEquals(column, sheet.shownPopup.getCol());
		});
	}

	@Test
	void taskPopupIsShownOnlyOnceWhenBothPlatformEventsMarkTheGesture() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			int column = findNameColumn(sheet);

			sheet.dispatchEvent(mousePress(sheet, row, column, MouseEvent.BUTTON3, 1));
			sheet.dispatchEvent(mouseReleasePopup(sheet, row, column));

			assertEquals(1, sheet.popupShowCount,
				"a platform that reports popup triggers on both press and release must show one popup");
			assertEquals(row, sheet.shownPopup.getRow());
		});
	}

	@Test
	void clickingATaskSheetHeaderSelectsItsColumn() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int column = findNameColumn(sheet);

			// Project's task-sheet header is a column-selection control.  It is
			// intentionally not a sort trigger: its selection enables actions such
			// as removing the displayed field with Backspace.
			sheet.getTableHeader().dispatchEvent(headerClick(sheet, column));

			assertTrue(sheet.isColumnFullySelected(column));
			assertEquals(sheet.getRowCount(), sheet.getSelectedRowCount());
		});
	}

	/** Issue #2411: a finished header drag reaches the document layout once, so a pending save sees it. */
	@Test
	void draggingAHeaderBoundaryUpdatesTheDocumentLayoutOnceOnRelease() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			Project project = fixture.project();
			sheet.setSize(1200, 400);
			sheet.getTableHeader().setSize(1200, 24);
			sheet.doLayout();
			int column = findNameColumn(sheet);
			var tableColumn = sheet.getColumnModel().getColumn(column);
			tableColumn.setPreferredWidth(310);
			tableColumn.setWidth(310);
			// This sheet uses the same field list that a new task table will receive.
			SpreadSheetFieldArray preset = (SpreadSheetFieldArray) sheet.getFieldArray();
			SpreadSheetFieldArray original = preset.clone();
			project.setFieldArray(sheet.getFieldArrayWithWidths(null));
			project.setDirty(false);
			project.setGroupDirty(false);
			var saved = project.getFieldArray();
			int savedWidth = saved.getWidth(column + 1);
			assertEquals(310, savedWidth);
			Rectangle bounds = sheet.getTableHeader().getHeaderRect(column);
			int boundary = bounds.x + bounds.width - 1;
			var header = sheet.getTableHeader();
			header.dispatchEvent(headerMouse(sheet, MouseEvent.MOUSE_PRESSED, boundary));
			tableColumn.setWidth(343); // what the header UI does while the boundary moves
			assertSame(saved, project.getFieldArray(), "the document changes once, at the end of the gesture");
			assertFalse(project.needsSaving());
			header.dispatchEvent(headerMouse(sheet, MouseEvent.MOUSE_RELEASED, boundary + 33));
			assertEquals(343, project.getFieldArray().getWidth(column + 1));
			assertTrue(project.needsSaving());
			var published = project.getFieldArray();
			assertTrue(published.isManualWidth(column + 1));
			assertEquals(original.getWidths(), preset.getWidths(), "a document's drag must not rewrite the shared preset");
			assertEquals(original.getManualWidths(), preset.getManualWidths());
			assertEquals(310, saved.getWidth(column + 1), "a previously captured layout must remain unchanged");
			assertFalse(saved.isManualWidth(column + 1));
			Fixture fresh = createFixture();
			assertFalse(((SpreadSheetColumnModel) fresh.sheet().getColumnModel()).isWidthManuallyAdjusted("Field.name"),
				"a new task table must not inherit the first document's manual width");
			// A click that does not change a width publishes nothing.
			project.setDirty(false);
			project.setGroupDirty(false);
			Rectangle moved = sheet.getTableHeader().getHeaderRect(column);
			header.dispatchEvent(headerMouse(sheet, MouseEvent.MOUSE_PRESSED, moved.x + moved.width - 1));
			header.dispatchEvent(headerMouse(sheet, MouseEvent.MOUSE_RELEASED, moved.x + moved.width - 1));
			assertSame(published, project.getFieldArray());
			assertFalse(project.needsSaving());
		});
	}

	private MouseEvent headerMouse(SpreadSheet sheet, int id, int x) {
		return new MouseEvent(sheet.getTableHeader(), id, System.currentTimeMillis(),
			id == MouseEvent.MOUSE_RELEASED ? 0 : MouseEvent.BUTTON1_DOWN_MASK,
			x, Math.max(1, sheet.getTableHeader().getHeaderRect(0).height / 2), 1, false, MouseEvent.BUTTON1);
	}

	@Test
	void doubleClickingAHeaderBoundaryFitsTheColumnToItsContent() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int column = findNameColumn(sheet);
			var tableColumn = sheet.getColumnModel().getColumn(column);
			tableColumn.setPreferredWidth(20);
			tableColumn.setWidth(20);
			Rectangle bounds = sheet.getTableHeader().getHeaderRect(column);
			int boundary = bounds.x + bounds.width;

			// The first click of the double-click is part of the resize gesture,
			// so it must not select the column under the boundary.
			sheet.getTableHeader().dispatchEvent(headerBoundaryClick(sheet, boundary, 1));
			assertFalse(sheet.isColumnFullySelected(column));
			assertEquals(20, tableColumn.getWidth());

			sheet.getTableHeader().dispatchEvent(headerBoundaryClick(sheet, boundary, 2));

			int contentWidth = 0;
			for (int row = 0; row < sheet.getRowCount(); row++)
				contentWidth = Math.max(contentWidth, sheet.prepareRenderer(
					sheet.getCellRenderer(row, column), row, column).getPreferredSize().width);
			assertTrue(tableColumn.getWidth() >= contentWidth,
				"the fitted width must show the widest cell: " + tableColumn.getWidth() + " < " + contentWidth);
			assertEquals(tableColumn.getWidth(), tableColumn.getPreferredWidth());
			assertFalse(sheet.isColumnFullySelected(column));
			SpreadSheetColumnModel columns = (SpreadSheetColumnModel) sheet.getColumnModel();
			assertTrue(columns.isWidthManuallyAdjusted(((Field) tableColumn.getIdentifier()).getId()),
				"a fitted width is the user's width and must persist like a dragged one");

			int fitted = tableColumn.getWidth();
			sheet.getTableHeader().dispatchEvent(headerBoundaryClick(sheet, boundary - 20 + fitted, 2));
			assertEquals(fitted, tableColumn.getWidth(), "fitting an already fitted column keeps its width");
		});
	}
	@Test
	void rowHeaderPopupDelegatesToTheTaskTablePopupPath() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			SpreadSheetRowHeader header = sheet.getRowHeader();

			header.dispatchEvent(rowHeaderPopupRelease(header, row));

			assertTrue(sheet.popupShown);
			assertEquals(row, sheet.shownPopup.getRow());
			assertEquals(0, sheet.shownPopup.getCol());
			assertEquals(header, sheet.popupInvoker);
		});
	}

	@Test
	void rowHeaderPopupIsShownOnlyOnceWhenBothPlatformEventsMarkTheGesture() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			SpreadSheetRowHeader header = sheet.getRowHeader();
			header.setUI(null);

			header.dispatchEvent(rowHeaderPopupPress(header, row));
			header.dispatchEvent(rowHeaderPopupRelease(header, row));

			assertEquals(1, sheet.popupShowCount,
				"row-header press/release popup triggers must share one popup dispatch");
			assertEquals(row, sheet.shownPopup.getRow());
			assertEquals(header, sheet.popupInvoker);
		});
	}

	@Test
	void leftButtonPopupTriggerTakesPrecedenceOverRowSelectionAndDispatchesOnce() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			SpreadSheetRowHeader header = sheet.getRowHeader();
			header.setUI(null);

			header.dispatchEvent(rowHeaderLeftPopupPress(header, row));

			assertEquals(1, sheet.popupShowCount,
				"a BUTTON1 popup trigger on press must open the task popup instead of starting row selection");
			assertEquals(row, sheet.shownPopup.getRow());
			assertEquals(header, sheet.popupInvoker);
		});
	}

	@Test
	void leftButtonPopupTriggerOnReleaseAndBothEventsDispatchOnce() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture releaseFixture = createFixture();
			RecordingSpreadSheet releaseSheet = releaseFixture.sheet();
			int releaseRow = findRow(releaseSheet, releaseFixture.secondTask());
			SpreadSheetRowHeader releaseHeader = releaseSheet.getRowHeader();
			releaseHeader.setUI(null);
			releaseHeader.dispatchEvent(rowHeaderMousePress(releaseHeader, releaseRow, 1));
			releaseHeader.dispatchEvent(rowHeaderLeftPopupRelease(releaseHeader, releaseRow));
			assertEquals(1, releaseSheet.popupShowCount, "release-only popup trigger must dispatch once");
			assertEquals(releaseRow, releaseSheet.shownPopup.getRow());

			Fixture bothFixture = createFixture();
			RecordingSpreadSheet bothSheet = bothFixture.sheet();
			int bothRow = findRow(bothSheet, bothFixture.secondTask());
			SpreadSheetRowHeader bothHeader = bothSheet.getRowHeader();
			bothHeader.setUI(null);
			bothHeader.dispatchEvent(rowHeaderLeftPopupPress(bothHeader, bothRow));
			bothHeader.dispatchEvent(rowHeaderLeftPopupRelease(bothHeader, bothRow));
			assertEquals(1, bothSheet.popupShowCount, "press and release popup triggers must dispatch once");
			assertEquals(bothRow, bothSheet.shownPopup.getRow());
		});
	}

	@Test
	void taskPopupStartsWithTaskInformationCommand() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			SpreadSheetPopupMenu popup = sheet.getPopup();
			JMenuItem information = assertInstanceOf(JMenuItem.class, popup.getComponent(0));

			assertEquals(Messages.getString("TaskInformationDialog.TaskInformation"), information.getText());
			information.doClick();
			assertEquals(1, sheet.informationOpenCount);
		});
	}

	@Test
	void taskPopupOffersFixAndIgnoreOnlyForTasksWithProblems() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			SpreadSheetPopupMenu popup = sheet.getPopup();
			NormalTask first = fixture.firstTask();
			NormalTask second = fixture.secondTask();
			first.setDuration(2L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
			try {
				com.microproject.model.dependency.DependencyService.getInstance().newDependency(
				first, second, com.microproject.model.dependency.DependencyType.FS, 0L, this);
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
			second.setManualDates(first.getStart(), first.getEnd());
			assertTrue(com.microproject.model.task.ScheduleDiagnosticsService.showsWarning(second));

			popup.setRow(findRow(sheet, first));
			assertFalse(menuItem(popup, "fixInTaskInspector").isVisible());
			assertFalse(menuItem(popup, "ignoreTaskProblems").isVisible());

			popup.setRow(findRow(sheet, second));
			assertTrue(menuItem(popup, "fixInTaskInspector").isVisible());
			assertTrue(menuItem(popup, "ignoreTaskProblems").isVisible());
			assertTrue(menuItem(popup, "ignoreTaskProblems").isEnabled());

			second.setIgnoreWarnings(true);
			popup.setRow(findRow(sheet, second));
			assertFalse(menuItem(popup, "fixInTaskInspector").isVisible());
			assertFalse(menuItem(popup, "ignoreTaskProblems").isVisible());
		});
	}

	@Test
	void taskPopupUsesLiveActionsAndFlatSvgIconsForEveryCommandItem() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			SpreadSheetPopupMenu popup = fixture.sheet().getPopup();

			for (java.awt.Component component : popup.getComponents()) {
				if (!(component instanceof JMenuItem item) || !item.getName().startsWith("popup."))
					continue;
				assertNotNull(item.getAction(), "popup item must have a live Swing action");
				assertNotNull(item.getIcon(), "popup item must have a FlatLaf SVG icon");
				assertEquals(16, item.getIcon().getIconWidth());
				assertEquals(16, item.getIcon().getIconHeight());
			}
		});
	}

	@Test
	void taskPopupRendersLocalizedLabelsForEveryVisibleCommand() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			SpreadSheetPopupMenu popup = fixture.sheet().getPopup();

			for (java.awt.Component component : popup.getComponents()) {
				if (!(component instanceof JMenuItem item) || !item.isVisible())
					continue;
				assertNotNull(item.getText(), "visible popup command must have a label: " + item.getName());
				assertFalse(item.getText().isBlank(), "visible popup command must not be icon-only: " + item.getName());
			}
		});
	}

	@Test
	void linkedSubprojectPopupExposesRecoveryActionsForAnUnloadedReference() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			DataFactoryUndoController undoController = new DataFactoryUndoController();
			Project master = Project.createProject(ResourcePool.createRourcePool("popup-master", undoController), undoController);
			master.initialize(false, false);
			master.setMaster(true);
			DefaultSubProj reference = new DefaultSubProj(master, 99101L);
			reference.setName("Missing child");
			reference.setSubprojectFile("C:/plans/missing-child.mpo");
			master.connectTask(reference);
			master.addToDefaultOutline(null, NodeFactory.getInstance().createNode(reference));

			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(master, master.getTaskModel()), "popup-master", null);
			RecordingSpreadSheet sheet = new RecordingSpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			cache.update();
			SpreadSheetPopupMenu popup = sheet.getPopup();
			int row = findRow(sheet, reference);
			popup.setRow(row);

			assertTrue(menuItem(popup, "openLinkedProject").isVisible());
			assertTrue(menuItem(popup, "refreshLinkedProject").isVisible());
			assertTrue(menuItem(popup, "locateLinkedProject").isVisible());
			assertTrue(menuItem(popup, "removeLinkedProject").isVisible());
			assertTrue(menuItem(popup, "locateLinkedProject").isEnabled());
		});
	}

	@Test
	void linkedSubprojectPopupUsesLocalizedRibbonLabelsAndIcons() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			DataFactoryUndoController undoController = new DataFactoryUndoController();
			Project master = Project.createProject(ResourcePool.createRourcePool("popup-style-master", undoController), undoController);
			master.initialize(false, false);
			master.setMaster(true);
			DefaultSubProj reference = new DefaultSubProj(master, 99102L);
			reference.setName("Missing child");
			reference.setSubprojectFile("C:/plans/missing-child.mpo");
			master.connectTask(reference);
			master.addToDefaultOutline(null, NodeFactory.getInstance().createNode(reference));

			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(master, master.getTaskModel()), "popup-style-master", null);
			RecordingSpreadSheet sheet = new RecordingSpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			cache.update();
			SpreadSheetPopupMenu popup = sheet.getPopup();
			popup.setRow(findRow(sheet, reference));

			assertEquals(MenuManager.getMenuString("RibbonOpenSubproject.text"), menuItem(popup, "openLinkedProject").getText());
			assertEquals(MenuManager.getMenuString("RibbonRefreshSubprojects.text"), menuItem(popup, "refreshLinkedProject").getText());
			assertEquals(MenuManager.getMenuString("RibbonLocateLinkedProject.text"), menuItem(popup, "locateLinkedProject").getText());
			assertEquals(MenuManager.getMenuString("RibbonRemoveSubproject.text"), menuItem(popup, "removeLinkedProject").getText());
			assertFalse(menuItem(popup, "openLinkedProject").getText().startsWith("!"));
			assertFalse(menuItem(popup, "refreshLinkedProject").getText().startsWith("!"));
			assertFalse(menuItem(popup, "locateLinkedProject").getText().startsWith("!"));
			assertFalse(menuItem(popup, "removeLinkedProject").getText().startsWith("!"));
			assertNotNull(menuItem(popup, "openLinkedProject").getIcon());
			assertNotNull(menuItem(popup, "refreshLinkedProject").getIcon());
			assertNotNull(menuItem(popup, "locateLinkedProject").getIcon());
			assertNotNull(menuItem(popup, "removeLinkedProject").getIcon());
		});
	}

	@Test
	void repeatedRowHeaderClickKeepsTheTaskRowSelected() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			SpreadSheetRowHeader rowHeader = sheet.getRowHeader();

			fireRowHeaderPress(rowHeader, row, 1);
			assertTrue(sheet.isRowFullySelected(row));

			fireRowHeaderPress(rowHeader, row, 1);
			assertTrue(sheet.isRowFullySelected(row));
		});
	}

	@Test
	void f2EditsTheClickedCellAfterWholeRowSelection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			int column = findNameColumn(sheet);

			sheet.handleTableMousePressed(mousePress(sheet, row, column, MouseEvent.BUTTON1, 1));

			assertTrue(sheet.editActiveCell());
			assertEquals(row, sheet.getEditingRow());
			assertEquals(column, sheet.getEditingColumn());
		});
	}

	@Test
	void f2WhileEditingKeepsTheSameEditorOpenWithoutCommitting() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			int column = findNameColumn(sheet);
			String original = fixture.secondTask().getName();

			sheet.handleTableMousePressed(mousePress(sheet, row, column, MouseEvent.BUTTON1, 1));
			assertTrue(sheet.editActiveCell());
			java.awt.Component editor = sheet.getEditorComponent();
			assertNotNull(editor);
			javax.swing.text.JTextComponent text = editor instanceof javax.swing.text.JTextComponent t ? t
				: (javax.swing.text.JTextComponent) ((com.microproject.ui.view.spreadsheet.renderer.NameCellComponent) editor).getTextComponent();
			text.setText("partial text");
			text.setCaretPosition(0);

			assertTrue(sheet.editActiveCell());

			assertTrue(sheet.isEditing(), "a repeated F2 must not stop the active editor");
			assertSame(editor, sheet.getEditorComponent(), "a repeated F2 must keep the same editor");
			assertEquals(original, fixture.secondTask().getName(), "a repeated F2 must not commit the partial text");
			assertEquals(text.getDocument().getLength(), text.getCaretPosition(), "the caret must move to the end");
		});
	}

	@Test
	void taskTableMoveIsUndoneByTheProjectUndoController() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			fixture.project().getUndoController().clear();
			sheet.selectRowAndAllColumns(findRow(sheet, fixture.secondTask()));

			assertTrue(sheet.moveSelectedTaskRows(-1));
			assertTrue(findRow(sheet, fixture.secondTask()) < findRow(sheet, fixture.firstTask()));

			fixture.project().getUndoController().undo();
			assertTrue(findRow(sheet, fixture.firstTask()) < findRow(sheet, fixture.secondTask()),
				"undo must restore the task-table order before the move");
		});
	}

	@Test
	void taskTableRowRelocationUsesStableTargetIdentityAndOneUndo() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			fixture.project().getUndoController().clear();
			int sourceRow = findRow(sheet, fixture.secondTask());
			int targetRow = findRow(sheet, fixture.firstTask());
			sheet.selectRowAndAllColumns(sourceRow);
			TaskHierarchyEditIntent.SelectionSnapshot selection = sheet.captureHierarchySelection();
			assertNotNull(selection, "drag must capture stable selected task identities before row-header selection changes");
			// The row-header JTable shares the task table's selection model. Its native drag handling
			// can move the visible selection to the drop row, so the command must use the press snapshot.
			sheet.selectRowAndAllColumns(targetRow);
			TaskHierarchyEditIntent intent = sheet.createRelocationIntent(selection, targetRow, false);
			assertTrue(sheet.canMoveTaskRowsTo(intent));

			assertTrue(sheet.moveTaskRowsTo(intent),
				"drag relocation before the target must route through a stable task-row intent");
			assertTrue(findRow(sheet, fixture.secondTask()) < findRow(sheet, fixture.firstTask()));

			fixture.project().getUndoController().undo();
			assertTrue(findRow(sheet, fixture.firstTask()) < findRow(sheet, fixture.secondTask()),
				"one Undo must restore the exact task order after relocation");

			fixture.project().getUndoController().redo();
			assertTrue(findRow(sheet, fixture.secondTask()) < findRow(sheet, fixture.firstTask()),
				"one Redo must restore the exact task order after relocation");
		});
	}

	@Test
	void rowHeaderSelectionReturnsKeyboardFocusToTheTaskTable() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.firstTask());

			fireRowHeaderPress(sheet.getRowHeader(), row, 1);

			assertEquals(1, sheet.focusRequestCount,
					"selecting a row from its header must return keyboard input to the task table");
		});
	}

	@Test
	void draggingAcrossTaskCellsCreatesACellRangeForClipboardOperations() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int firstRow = findRow(sheet, fixture.firstTask());
			int secondRow = findRow(sheet, fixture.secondTask());
			int nameColumn = findNameColumn(sheet);
			int nextColumn = Math.min(nameColumn + 1, sheet.getColumnCount() - 1);

			MouseEvent press = mousePress(sheet, firstRow, nameColumn, MouseEvent.BUTTON1, 1);
			sheet.beginCellRangeSelection(press);
			sheet.handleTableMousePressed(press);
			sheet.extendCellRangeSelection(mouseDrag(sheet, secondRow, nextColumn));

			assertEquals(2, sheet.getSelectedRowCount());
			assertEquals(nextColumn - nameColumn + 1, sheet.getSelectedColumnCount());
			assertFalse(sheet.isRowHeaderSelectionActive(),
					"a task-table drag must select cells rather than turn into a whole-row copy");
			assertEquals(2, sheet.getSelectedFields().size());
		});
	}

	@Test
	void ctrlClickingTaskIdsSelectsNonadjacentWholeRows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int firstRow = findRow(sheet, fixture.firstTask());
			int secondRow = findRow(sheet, fixture.secondTask());
			SpreadSheetRowHeader rowHeader = sheet.getRowHeader();

			fireRowHeaderPress(rowHeader, firstRow, 1);
			fireRowHeaderPress(rowHeader, secondRow, 1, true);

			assertEquals(2, sheet.getSelectedRowCount());
			assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount());
			assertTrue(sheet.getSelectionModel().isSelectedIndex(firstRow));
			assertTrue(sheet.getSelectionModel().isSelectedIndex(secondRow));
		});
	}

	@Test
	void rowHeaderDoubleClickOpensInformationForThatTask() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			SpreadSheetRowHeader rowHeader = sheet.getRowHeader();

			fireRowHeaderPress(rowHeader, row, 2);

			assertTrue(sheet.isRowFullySelected(row));
			assertEquals(1, sheet.informationOpenCount);
			assertEquals(row, sheet.informationRow);
		});
	}

	@Test
	void rowHeaderDragMovesTheSelectedTaskToAValidInsertionPosition() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			SpreadSheetRowHeader rowHeader = sheet.getRowHeader();
			int firstRow = findRow(sheet, fixture.firstTask());
			int secondRow = findRow(sheet, fixture.secondTask());
			long uniqueId = fixture.firstTask().getUniqueId();

			// Drag the selected ID row below the next task, as in MS Project.
			dispatchRowHeaderDrag(rowHeader, firstRow, secondRow, true, false);

			// The dragged task remains the sole selected row until drop.
			int[] selected = sheet.getSelectedRows();
			Arrays.sort(selected);
			assertEquals(Arrays.toString(new int[] { firstRow }), Arrays.toString(selected));
			assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount(),
					"row-header drag selects whole rows");

			dispatchRowHeaderRelease(rowHeader, secondRow, true);

			// A valid drop reorders the task but preserves its persistent identity.
			assertEquals(uniqueId, fixture.firstTask().getUniqueId());
			assertTrue(findRow(sheet, fixture.firstTask()) > findRow(sheet, fixture.secondTask()));
		});
	}

	@Test
	void rowHeaderDragRejectsOutlineLevelChangingDrop() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			Node firstNode = sheet.getCache().getModel().search(fixture.firstTask());
			Node secondNode = sheet.getCache().getModel().search(fixture.secondTask());
			assertTrue(sheet.getCache().getModel().relocate(Collections.singletonList(secondNode), firstNode, 0,
					com.microproject.node.model.NodeModel.NORMAL));
			sheet.getCache().update();
			int firstRow = findRow(sheet, fixture.firstTask());
			int secondRow = findRow(sheet, fixture.secondTask());
			SpreadSheetRowHeader rowHeader = sheet.getRowHeader();

			// The target would change the outline level, so MS Project-compatible
			// drag/drop must reject it without mutating the task hierarchy.
			dispatchRowHeaderDrag(rowHeader, firstRow, secondRow, false, false);
			dispatchRowHeaderRelease(rowHeader, secondRow, false);

			assertTrue(((Node) firstNode.getParent()).isRoot());
			assertEquals(0, fixture.firstTask().getOutlineLevel());
			assertEquals(1, sheet.getSelectedRowCount());
		});
	}

	@Test
	void keyboardMoveRejectsASingleTaskCellSelection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int firstRow = findRow(sheet, fixture.firstTask());
			int secondRow = findRow(sheet, fixture.secondTask());
			int column = findNameColumn(sheet);

			// Reproduce the reported sequence: select a column, then click a single
			// cell. This collapses the selection to one cell (1 row, 1 column) instead
			// of a whole row.
			sheet.selectColumnAndAllRows(column);
			assertTrue(sheet.isColumnFullySelected(column),
					"after selectColumnAndAllRows the column must be fully selected");
			sheet.changeSelection(secondRow, column, false, false);
			assertEquals(1, sheet.getSelectedRowCount(),
					"after selecting a column then a single cell, exactly one row is selected");
			assertEquals(1, sheet.getSelectedColumnCount(),
					"after selecting a column then a single cell, exactly one column is selected");
			assertFalse(sheet.getColumnCount() == sheet.getSelectedColumnCount(),
					"the selection is a single cell, NOT a whole row");

			// Microsoft Project Desktop documents Alt+Shift+Up/Down as requiring the
			// entire task row to be selected.  A collapsed single-cell selection must
			// therefore not mutate the task order.
			assertFalse(sheet.canMoveSelectedTaskRows(-1, false),
					"task move must reject a single task-cell selection");
			sheet.moveSelectedTaskRows(-1);
			assertEquals(secondRow, findRow(sheet, fixture.secondTask()),
					"the keyboard shortcut must not move a single-cell selection");
		});
	}

	@Test
	void dragMovePreconditionRejectsSingleCellSelection() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int firstRow = findRow(sheet, fixture.firstTask());
			int secondRow = findRow(sheet, fixture.secondTask());
			int column = findNameColumn(sheet);

			// Reproduce the reported sequence again, this time for the ID-column
			// drag-and-drop move path: select a column, then click a single cell.
			// The row-header intent must reject this incomplete row selection too.
			sheet.selectColumnAndAllRows(column);
			sheet.changeSelection(secondRow, column, false, false);
			assertEquals(1, sheet.getSelectedRowCount(),
					"after selecting a column then a single cell, exactly one row is selected");
			assertEquals(1, sheet.getSelectedColumnCount(),
					"after selecting a column then a single cell, exactly one column is selected");
			assertFalse(sheet.getColumnCount() == sheet.getSelectedColumnCount(),
					"the selection is a single cell, NOT a whole row");

			TaskHierarchyEditIntent.SelectionSnapshot selection = sheet.captureHierarchySelection();
			assertNull(selection, "a single cell cannot create a task hierarchy selection snapshot");
			TaskHierarchyEditIntent intent = sheet.createRelocationIntent(selection, firstRow, false);
			assertNull(intent, "an incomplete row selection cannot create a relocation intent");
			assertFalse(sheet.canMoveTaskRowsTo(intent), "drag-drop must reject a single task-cell selection");
			assertFalse(sheet.moveTaskRowsTo(intent), "drag-drop must not mutate a single-cell selection");
			assertEquals(secondRow, findRow(sheet, fixture.secondTask()),
					"single-cell drag must leave the task order unchanged");
		});
	}

	@Test
	void taskMoveRejectsASingleTaskCellSelectionRegardlessOfLegacyCallerFlag() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int column = findNameColumn(sheet);
			// A single cell is not a valid task-move selection, even on a real task
			// row.  This prevents a partial spreadsheet selection from relocating it.
			sheet.selectColumnAndAllRows(column);
			sheet.changeSelection(findRow(sheet, fixture.secondTask()), column, false, false);
			assertFalse(sheet.canMoveSelectedTaskRows(-1, false),
					"a single task cell must not be movable");
		});
	}

	@Test
	void movePreconditionRequiresEntireRowForEveryCommandRoute() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int row = findRow(sheet, fixture.secondTask());
			int column = findNameColumn(sheet);

			// Whole-row selection (all columns): move precondition is satisfied.
			sheet.selectRowAndAllColumns(row);
			assertTrue(sheet.isRowFullySelected(row),
					"selecting the whole row must be a fully-selected row");
			assertEquals(sheet.getColumnCount(), sheet.getSelectedColumnCount(),
					"whole-row selection selects every column");
			assertTrue(sheet.canMoveSelectedTaskRows(-1, true),
					"move up must be allowed when the whole row is selected");

			// A single-cell selection must be rejected regardless of the legacy
			// requireEntireRow argument, so no caller can bypass the MSP precondition.
			sheet.selectColumnAndAllRows(column);
			assertTrue(sheet.isColumnFullySelected(column),
					"after selectColumnAndAllRows the column must be fully selected");
			sheet.changeSelection(row, column, false, false);
			assertEquals(1, sheet.getSelectedColumnCount(),
					"after selecting a column then a single cell, exactly one column is selected");
			assertFalse(sheet.canMoveSelectedTaskRows(-1, true),
					"whole-row move precondition must reject a single-cell selection");
			assertFalse(sheet.canMoveSelectedTaskRows(-1, false),
					"legacy callers must not bypass the whole-row move precondition");
			assertFalse(sheet.moveSelectedTaskRows(-1),
					"Move Up/Down command must reject a single-cell selection");
		});
	}

	@Test
	void doubleClickingTheSummaryDisclosureTogglesOnceWithoutEditing() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("mouse-summary", undo), undo);
			project.initialize(false, false);
			var parentNode = project.createLocalTaskNode(null);
			var parent = (NormalTask) parentNode.getImpl();
			parent.setName("A summary");
			var child = (NormalTask) project.createLocalTaskNode(parentNode).getImpl();
			child.setName("A nested child");
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "mouse-test", null);
			RecordingSpreadSheet sheet = new RecordingSpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			sheet.setSize(1000, 360);
			sheet.getCache().update();
			int row = findRow(sheet, parent), col = findNameColumn(sheet);
			var bounds = sheet.getCellRect(row, col, false);
			assertTrue(findRow(sheet, child) >= 0);
			int hit = -1;
			long time = System.currentTimeMillis();
			for (int x = bounds.x; x < bounds.x + bounds.width; x++) {
				if (sheet.isOnIcon(new MouseEvent(sheet, MouseEvent.MOUSE_PRESSED, time,
						MouseEvent.BUTTON1_DOWN_MASK, x, bounds.y + bounds.height / 2, 1, false, MouseEvent.BUTTON1))) {
					hit = x;
					break;
				}
			}
			assertTrue(hit >= 0, "fixture summary disclosure must be hittable");
			var beforeUndo = undo.canUndo();
			project.markSaved();
			long beforeStart = child.getStart();
			long beforeFinish = child.getEnd();
			for (int count : new int[] {1, 2}) {
				var click = new MouseEvent(sheet, MouseEvent.MOUSE_PRESSED, time + (count-1)*100L,
					MouseEvent.BUTTON1_DOWN_MASK, hit, bounds.y + bounds.height / 2, count, false, MouseEvent.BUTTON1);
				sheet.handleTableMousePressed(click);
				boolean visible = false;
				for (int iRow = 0; iRow < sheet.getRowCount(); iRow++)
					if (sheet.getTaskAtRow(iRow) == child) visible = true;
				assertTrue(click.isConsumed(), "both presses belong to the disclosure, not Task Information");
				assertFalse(visible, "the second press must not undo the first collapse");
				assertEquals(0, sheet.informationOpenCount);
				assertFalse(sheet.isEditing());
			}
			var nextClick = new MouseEvent(sheet, MouseEvent.MOUSE_PRESSED, time + 1000L,
				MouseEvent.BUTTON1_DOWN_MASK, hit, bounds.y + bounds.height / 2, 1, false, MouseEvent.BUTTON1);
			sheet.handleTableMousePressed(nextClick);
			assertTrue(findRow(sheet, child) >= 0, "a later single click must still expand the summary");
			var secondExpandPress = new MouseEvent(sheet, MouseEvent.MOUSE_PRESSED, time + 1100L,
				MouseEvent.BUTTON1_DOWN_MASK, hit, bounds.y + bounds.height / 2, 2, false, MouseEvent.BUTTON1);
			sheet.handleTableMousePressed(secondExpandPress);
			assertTrue(secondExpandPress.isConsumed());
			assertTrue(findRow(sheet, child) >= 0, "the second press must not undo the first expansion");
			assertEquals(0, sheet.informationOpenCount);
			assertFalse(sheet.isEditing());
			assertEquals(parent, child.getWbsParentTask());
			assertEquals(beforeStart, child.getStart());
			assertEquals(beforeFinish, child.getEnd());
			assertEquals(beforeUndo, undo.canUndo());
			assertFalse(project.needsSaving(), "disclosure is not a schedule edit");
		});
	}

	private Fixture createFixture() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("mouse-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask firstTask = createTask(project, "First task");
		NormalTask secondTask = createTask(project, "Second task");

		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()),
			"mouse-test",
			null);
		RecordingSpreadSheet sheet = new RecordingSpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		SpreadSheetUtils.setFieldsAndContext(sheet,
			cache,
			SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.entry",
			true);
		cache.update();
		return new Fixture(project, sheet, firstTask, secondTask);
	}

	private NormalTask createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private int findNameColumn(SpreadSheet sheet) {
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			if (sheet.isNameFieldColumn(column)) {
				return column;
			}
		}
		return -1;
	}

	@Test
	void clearContentsClearsSelectedFieldRangeAsOneUndoableCellCommand() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int nameColumn = findNameColumn(sheet);
			int firstRow = findRow(sheet, fixture.firstTask());
			int secondRow = findRow(sheet, fixture.secondTask());
			int rowCount = sheet.getRowCount();
			sheet.setRowSelectionInterval(firstRow, secondRow);
			sheet.setColumnSelectionInterval(nameColumn, nameColumn);
			fixture.project().getUndoController().clear();

			assertTrue(sheet.clearSelectedCellValues());
			assertEquals("", fixture.firstTask().getName());
			assertEquals("", fixture.secondTask().getName());
			assertEquals(rowCount, sheet.getRowCount(), "clear must not delete the selected task rows");
			assertTrue(fixture.project().getUndoController().canUndo());

			fixture.project().getUndoController().undo();
			assertEquals("First task", fixture.firstTask().getName());
			assertEquals("Second task", fixture.secondTask().getName());
			fixture.project().getUndoController().redo();
			assertEquals("", fixture.firstTask().getName());
			assertEquals("", fixture.secondTask().getName());
		});
	}

	/**
	 * Issue #1898: Microsoft Project's Clear Contents (Ctrl+Delete) clears the selected cells. With a name
	 * AutoFilter or a descending name sort, clearing the first cell hides or re-sorts its row; the remaining
	 * clears must still reach the tasks that were selected, identified by task ID.
	 * Source: https://support.microsoft.com/en-us/office/keyboard-shortcuts-for-project-desktop-1b5e7c68-7dd4-4d4f-a1d2-1a4ed2b4b1e8
	 */
	@ParameterizedTest(name = "sorted={0}")
	@ValueSource(booleans = { false, true })
	void clearContentsUnderNameFilterOrSortClearsOnlyTheSelectedTasks(boolean sorted) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			DataFactoryUndoController undoController = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("clear-under-view", undoController),
				undoController);
			project.initialize(false, false);
			NormalTask a = createTask(project, "A");
			NormalTask b = createTask(project, "B");
			NormalTask c = createTask(project, "C");
			NormalTask hidden = createTask(project, "Hidden");
			Field nameField = FieldDictionary.getInstance().getFieldFromId("Field.name");
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()),
				"clear-under-view-" + sorted, transformer -> {
					ViewTransformer view = (ViewTransformer) transformer;
					if (sorted) {
						view.setTaskSortSpec(new TaskSortSpec(List.of(new TaskSortSpec.Key("Sorter.Name", false)), true));
					} else {
						ColumnValueFilter filter = new ColumnValueFilter(nameField);
						filter.setAcceptedValues(List.of("A", "B", "C"), false, false);
						view.setHiddenFilter(filter);
					}
				});
			RecordingSpreadSheet sheet = new RecordingSpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
			cache.update();
			List<NormalTask> all = List.of(a, b, c, hidden);
			List<Long> ids = all.stream().map(NormalTask::getId).toList();
			List<NormalTask> selected = sorted ? List.of(hidden, c) : List.of(a, b);
			int firstRow = findRow(sheet, selected.get(0));
			int secondRow = findRow(sheet, selected.get(1));
			assertTrue(firstRow >= 0 && secondRow == firstRow + 1, "the selected tasks must be adjacent display rows");
			if (sorted)
				assertTrue(findRow(sheet, c) < findRow(sheet, b) && findRow(sheet, b) < findRow(sheet, a),
					"descending name sort shows Hidden, C, B, A");
			else
				assertEquals(-1, findRow(sheet, hidden), "the AutoFilter must hide the Hidden task");
			int nameColumn = findNameColumn(sheet);
			sheet.setRowSelectionInterval(firstRow, secondRow);
			sheet.setColumnSelectionInterval(nameColumn, nameColumn);
			project.getUndoController().clear();
			int taskCount = project.getTaskList().size();

			assertTrue(sheet.clearSelectedCellValues());
			List<String> expectedCleared = names(all, selected, "");
			assertEquals(expectedCleared, all.stream().map(NormalTask::getName).toList(),
				"only the selected tasks' names may be cleared");
			assertEquals(ids, all.stream().map(NormalTask::getId).toList(), "clearing names must not renumber tasks");
			assertEquals(taskCount, project.getTaskList().size(), "clearing names must not delete tasks");

			project.getUndoController().undo();
			assertEquals(List.of("A", "B", "C", "Hidden"), all.stream().map(NormalTask::getName).toList(),
				"one Undo restores every cleared name");
			assertFalse(project.getUndoController().canUndo(), "the clear is one Undo unit");
			project.getUndoController().redo();
			assertEquals(expectedCleared, all.stream().map(NormalTask::getName).toList(),
				"one Redo clears the same task IDs again");
		});
	}

	private static List<String> names(List<NormalTask> all, List<NormalTask> cleared, String blank) {
		return all.stream().map(task -> cleared.contains(task) ? blank : switch (all.indexOf(task)) {
			case 0 -> "A";
			case 1 -> "B";
			case 2 -> "C";
			default -> "Hidden";
		}).toList();
	}

	private int findColumnById(SpreadSheet sheet, String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			if (fieldId.equals(model.getFieldInColumn(sheet.convertColumnIndexToModel(column)).getId()))
				return column;
		}
		return -1;
	}

	private void assertMixedClear(boolean cut) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int nameColumn = findNameColumn(sheet);
			int durationColumn = findColumnById(sheet, "Field.duration");
			assertTrue(durationColumn >= 0, "duration column present");
			int row = findRow(sheet, fixture.firstTask());
			long duration = fixture.firstTask().getDuration();
			sheet.setRowSelectionInterval(row, row);
			sheet.setColumnSelectionInterval(Math.min(nameColumn, durationColumn), Math.max(nameColumn, durationColumn));
			fixture.project().getUndoController().clear();
			int[] rows = {row};
			int[] columns = sheet.getSelectedColumns();

			assertTrue(cut ? sheet.cutSelectedCellValues(rows, columns) : sheet.clearSelectedCellValues(rows, columns));
			assertEquals("", fixture.firstTask().getName());
			assertEquals(duration, fixture.firstTask().getDuration());
			if (!cut) {
				assertTrue(fixture.project().getUndoController().canUndo());
				fixture.project().getUndoController().undo();
				assertEquals("First task", fixture.firstTask().getName());
				assertEquals(duration, fixture.firstTask().getDuration());
				assertFalse(fixture.project().getUndoController().canUndo(), "one undo restores the whole clear");
			}
		});
	}

	@Test
	void clearContentsSkipsNonClearableColumnsAndClearsTheRest() throws Exception {
		assertMixedClear(false);
	}

	@Test
	void cutContentsSkipsNonClearableColumnsAndClearsTheRest() throws Exception {
		assertMixedClear(true);
	}

	@Test
	void clearContentsOfOnlyNonClearableCellsLeavesValuesUnchanged() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int durationColumn = findColumnById(sheet, "Field.duration");
			int row = findRow(sheet, fixture.firstTask());
			long duration = fixture.firstTask().getDuration();
			sheet.changeSelection(row, durationColumn, false, false);
			fixture.project().getUndoController().clear();
			assertFalse(sheet.clearSelectedCellValues());
			assertEquals(duration, fixture.firstTask().getDuration());
			assertFalse(fixture.project().getUndoController().canUndo());
		});
	}

	@Test
	void clearContentsLeavesBlankAndReadOnlyCellsUntouched() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int nameColumn = findNameColumn(sheet);
			int firstRow = findRow(sheet, fixture.firstTask());
			sheet.changeSelection(firstRow, nameColumn, false, false);
			fixture.firstTask().setName("");
			fixture.project().getUndoController().clear();
			assertFalse(sheet.clearSelectedCellValues(), "an already blank field must not create an Undo edit");
			assertFalse(fixture.project().getUndoController().canUndo());

			fixture.firstTask().setName("Read-only task");
			Field nameField = ((SpreadSheetModel) sheet.getModel()).getFieldInColumn(
				sheet.convertColumnIndexToModel(nameColumn));
			nameField.setReadOnly(true);
			try {
				assertFalse(sheet.clearSelectedCellValues());
				assertEquals("Read-only task", fixture.firstTask().getName());
				assertFalse(fixture.project().getUndoController().canUndo());
			} finally {
				nameField.setReadOnly(false);
			}
		});
	}

	/** Issue #2866: Ctrl+Delete over a range skips a read-only column and comes back with one Undo. */
	@Test
	void clearContentsOverARangeKeepsTheReadOnlyColumnAndIsOneUndo() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture fixture = createFixture();
			RecordingSpreadSheet sheet = fixture.sheet();
			int nameColumn = findNameColumn(sheet);
			int linkColumn = findColumnById(sheet, "Field.predecessors");
			assertTrue(linkColumn >= 0, "predecessors column present");
			int firstRow = findRow(sheet, fixture.firstTask());
			int secondRow = findRow(sheet, fixture.secondTask());
			sheet.setValueAt(Long.toString(fixture.firstTask().getId()), secondRow, linkColumn);
			assertEquals(1, fixture.secondTask().getPredecessorList().size());
			int[] rows = {firstRow, secondRow};
			int[] columns = {nameColumn, linkColumn};
			int rowCount = sheet.getRowCount();
			Field linkField = ((SpreadSheetModel) sheet.getModel()).getFieldInColumn(
				sheet.convertColumnIndexToModel(linkColumn));
			fixture.project().getUndoController().clear();
			linkField.setReadOnly(true);
			try {
				assertTrue(sheet.clearSelectedCellValues(rows, columns));
				assertEquals("", fixture.firstTask().getName());
				assertEquals("", fixture.secondTask().getName());
				assertEquals(1, fixture.secondTask().getPredecessorList().size(), "the read-only column must not change");
				assertEquals(rowCount, sheet.getRowCount(), "clear must not delete the selected task rows");

				fixture.project().getUndoController().undo();
				assertEquals("First task", fixture.firstTask().getName());
				assertEquals("Second task", fixture.secondTask().getName());
				assertFalse(fixture.project().getUndoController().canUndo(), "one undo restores the whole clear");
			} finally {
				linkField.setReadOnly(false);
			}
			assertTrue(sheet.clearSelectedCellValues(rows, columns));
			assertEquals(0, fixture.secondTask().getPredecessorList().size(), "the same column clears once it is editable");
		});
	}

	private int findRow(SpreadSheet sheet, NormalTask task) {
		return findRow(sheet, (Task) task);
	}

	private int findRow(SpreadSheet sheet, Task task) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		Node node = (Node) sheet.getCache().getModel().search(task);
		return model.findGraphicNodeRow(sheet.getCache().getGraphicNode(node));
	}

	private JMenuItem menuItem(SpreadSheetPopupMenu popup, String name) {
		for (java.awt.Component component : popup.getComponents())
			if (component instanceof JMenuItem item && name.equals(item.getName()))
				return item;
		throw new AssertionError("Missing popup item " + name);
	}

	private MouseEvent mousePress(SpreadSheet sheet, int row, int column, int button, int clickCount) {
		Rectangle bounds = sheet.getCellRect(row, column, true);
		int modifiers = button == MouseEvent.BUTTON1
			? MouseEvent.BUTTON1_DOWN_MASK
			: MouseEvent.BUTTON3_DOWN_MASK;
		return new MouseEvent(sheet,
			MouseEvent.MOUSE_PRESSED,
			System.currentTimeMillis(),
			modifiers,
			bounds.x + Math.max(1, bounds.width / 2),
			bounds.y + Math.max(1, bounds.height / 2),
			clickCount,
			button == MouseEvent.BUTTON3,
			button);
	}

	private MouseEvent mouseDrag(SpreadSheet sheet, int row, int column) {
		Rectangle bounds = sheet.getCellRect(row, column, true);
		return new MouseEvent(sheet,
			MouseEvent.MOUSE_DRAGGED,
			System.currentTimeMillis(),
			MouseEvent.BUTTON1_DOWN_MASK,
			bounds.x + Math.max(1, bounds.width / 2),
			bounds.y + Math.max(1, bounds.height / 2),
			0,
			false,
			MouseEvent.NOBUTTON);
	}

	private MouseEvent mouseReleasePopup(SpreadSheet sheet, int row, int column) {
		Rectangle bounds = sheet.getCellRect(row, column, true);
		return new MouseEvent(sheet, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0,
			bounds.x + Math.max(1, bounds.width / 2), bounds.y + Math.max(1, bounds.height / 2),
			1, true, MouseEvent.BUTTON3);
	}

	private MouseEvent headerBoundaryClick(SpreadSheet sheet, int x, int clickCount) {
		return new MouseEvent(sheet.getTableHeader(), MouseEvent.MOUSE_CLICKED,
			System.currentTimeMillis(), MouseEvent.BUTTON1_DOWN_MASK,
			x, Math.max(1, sheet.getTableHeader().getHeaderRect(0).height / 2),
			clickCount, false, MouseEvent.BUTTON1);
	}
	private MouseEvent headerClick(SpreadSheet sheet, int column) {
		Rectangle bounds = sheet.getTableHeader().getHeaderRect(column);
		return new MouseEvent(sheet.getTableHeader(), MouseEvent.MOUSE_CLICKED,
			System.currentTimeMillis(), MouseEvent.BUTTON1_DOWN_MASK,
			bounds.x + Math.max(1, bounds.width / 2), bounds.y + Math.max(1, bounds.height / 2),
			1, false, MouseEvent.BUTTON1);
	}

	private MouseEvent rowHeaderPopupRelease(SpreadSheetRowHeader header, int row) {
		Rectangle bounds = header.getCellRect(row, 0, true);
		return new MouseEvent(header, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0,
			bounds.x + Math.max(1, bounds.width / 2), bounds.y + Math.max(1, bounds.height / 2),
			1, true, MouseEvent.BUTTON3);
	}

	private MouseEvent rowHeaderLeftPopupRelease(SpreadSheetRowHeader header, int row) {
		Rectangle bounds = header.getCellRect(row, 0, true);
		return new MouseEvent(header, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0,
			bounds.x + Math.max(1, bounds.width / 2), bounds.y + Math.max(1, bounds.height / 2),
			1, true, MouseEvent.BUTTON1);
	}

	private MouseEvent rowHeaderPopupPress(SpreadSheetRowHeader header, int row) {
		Rectangle bounds = header.getCellRect(row, 0, true);
		return new MouseEvent(header, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
			MouseEvent.BUTTON3_DOWN_MASK, bounds.x + Math.max(1, bounds.width / 2),
			bounds.y + Math.max(1, bounds.height / 2), 1, true, MouseEvent.BUTTON3);
	}

	private MouseEvent rowHeaderLeftPopupPress(SpreadSheetRowHeader header, int row) {
		Rectangle bounds = header.getCellRect(row, 0, true);
		return new MouseEvent(header, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
			MouseEvent.BUTTON1_DOWN_MASK | MouseEvent.CTRL_DOWN_MASK,
			bounds.x + Math.max(1, bounds.width / 2), bounds.y + Math.max(1, bounds.height / 2),
			1, true, MouseEvent.BUTTON1);
	}

	private MouseEvent rowHeaderMousePress(SpreadSheetRowHeader rowHeader, int row, int clickCount) {
		return rowHeaderMousePress(rowHeader, row, clickCount, false);
	}

	private MouseEvent rowHeaderMousePress(SpreadSheetRowHeader rowHeader, int row, int clickCount, boolean controlDown) {
		Rectangle bounds = rowHeader.getCellRect(row, 0, true);
		return new MouseEvent(rowHeader,
			MouseEvent.MOUSE_PRESSED,
			System.currentTimeMillis(),
			MouseEvent.BUTTON1_DOWN_MASK | (controlDown ? MouseEvent.CTRL_DOWN_MASK : 0),
			bounds.x + Math.max(1, bounds.width / 2),
			bounds.y + Math.max(1, bounds.height / 2),
			clickCount,
			false,
			MouseEvent.BUTTON1);
	}

	private void fireRowHeaderPress(SpreadSheetRowHeader rowHeader, int row, int clickCount) {
		fireRowHeaderPress(rowHeader, row, clickCount, false);
	}

	private void fireRowHeaderPress(SpreadSheetRowHeader rowHeader, int row, int clickCount, boolean controlDown) {
		rowHeader.setUI(null);
		rowHeader.dispatchEvent(rowHeaderMousePress(rowHeader,row,clickCount,controlDown));
	}

	private void fireRowHeaderDrag(SpreadSheetRowHeader rowHeader, int sourceRow, int targetRow, boolean after) {
		dispatchRowHeaderDrag(rowHeader,sourceRow,targetRow,after,true);
	}

	private void dispatchRowHeaderDrag(SpreadSheetRowHeader rowHeader,int sourceRow,int targetRow,boolean after,boolean release) {
		rowHeader.setUI(null);
		rowHeader.dispatchEvent(rowHeaderMousePress(rowHeader,sourceRow,1));
		Rectangle target = rowHeader.getCellRect(targetRow, 0, true);
		int y = after ? target.y + target.height - 2 : target.y + 2;
		MouseEvent drag = new MouseEvent(rowHeader, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(),
			MouseEvent.BUTTON1_DOWN_MASK, target.x + Math.max(1, target.width / 2), y, 0, false, MouseEvent.NOBUTTON);
		rowHeader.dispatchEvent(drag);
		if (release) dispatchRowHeaderRelease(rowHeader,targetRow,after);
	}

	private void dispatchRowHeaderRelease(SpreadSheetRowHeader rowHeader,int targetRow,boolean after) {
		Rectangle target=rowHeader.getCellRect(targetRow,0,true);
		int y=after?target.y+target.height-2:target.y+2;
		MouseEvent release = new MouseEvent(rowHeader, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(),
			0,target.x+Math.max(1,target.width/2),y,1,false,MouseEvent.BUTTON1);
		rowHeader.dispatchEvent(release);
	}

	private record Fixture(Project project, RecordingSpreadSheet sheet, NormalTask firstTask, NormalTask secondTask) {}

	private static final class RecordingSpreadSheet extends SpreadSheet {
		private static final long serialVersionUID = 1L;
		private int informationOpenCount;
		private int informationRow = -1;
		private int informationColumn = -1;
		private boolean popupShown;
		private SpreadSheetPopupMenu shownPopup;
		private java.awt.Component popupInvoker;
		private int popupShowCount;
		private int focusRequestCount;
		private int tableMousePressCount;

		@Override
		void handleTableMousePressed(MouseEvent e) {
			tableMousePressCount++;
			super.handleTableMousePressed(e);
		}

		private void resetMousePressCount() {
			tableMousePressCount = 0;
		}

		@Override
		public boolean requestFocusInWindow() {
			focusRequestCount++;
			return true;
		}

		@Override
		public void doDoubleClick(int row, int col) {
			informationOpenCount++;
			informationRow = row;
			informationColumn = col;
		}

		@Override
		protected void showPopupMenu(SpreadSheetPopupMenu popup, java.awt.Component invoker, MouseEvent e) {
			popupShown = true;
			popupShowCount++;
			shownPopup = popup;
			popupInvoker = invoker;
		}
	}
}
