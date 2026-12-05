/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingUtilities;
import javax.swing.table.TableRowSorter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.node.Node;
import com.microproject.options.GeneralOption;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class SpreadSheetVisibleRowSelectionTest {
	/**
	 * Microsoft's Task Inspector guidance follows selected tasks and offers
	 * predecessor navigation. This Office-consistent contract resolves stable
	 * task identity through the current filtered/sorted visible row.
	 * Source: https://support.microsoft.com/en-us/project/view-and-track-scheduling-factors
	 */
	@Test
	void restoresStableTaskIdentityThroughSortedAndFilteredViewRows() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("visible-row-selection", undo), undo);
		project.initialize(false, false);
		NormalTask zulu = project.createScriptedTask();
		zulu.setName("Zulu task");
		NormalTask alpha = project.createScriptedTask();
		alpha.setName("Alpha task");
		NormalTask echo = project.createScriptedTask();
		echo.setName("Echo task");
		Node zuluNode = findNode(project.getTaskModel().getRoot(), zulu);
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "inspector-visible-row", null);
		cache.update();
		SpreadSheet[] sheetRef = new SpreadSheet[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.summary", true);
			sheetRef[0] = sheet;
		});
		SpreadSheet sheet = sheetRef[0];
		SwingUtilities.invokeAndWait(() -> {
			CommonSpreadSheetModel model = (CommonSpreadSheetModel) sheet.getModel();
			int nameColumn = -1;
			for (int column = 0; column < model.getColumnCount(); column++) {
				if ("Field.name".equals(model.getFieldInColumn(column).getId())) nameColumn = column;
			}
			assertTrue(nameColumn >= 0, "task table must expose its stable Name field");
			TableRowSorter<CommonSpreadSheetModel> sorter = new TableRowSorter<>(model);
			sheet.setRowSorter(sorter);
			sorter.setSortKeys(List.of(new RowSorter.SortKey(nameColumn, SortOrder.ASCENDING)));
			sorter.sort();
			int modelRow = sheet.nodesToRows(List.of(zuluNode))[0];
			int viewRow = sheet.taskNodeToViewRow(zuluNode);
			assertTrue(viewRow >= 0);
			assertTrue(viewRow != modelRow, "fixture must distinguish view coordinates from model coordinates");
			sheet.restoreTaskRowSelection(List.of(zuluNode));
			assertEquals(viewRow, sheet.getSelectedRow());
			assertEquals(modelRow, sheet.convertRowIndexToModel(sheet.getSelectedRow()));

			int finalNameColumn = nameColumn;
			sorter.setRowFilter(new RowFilter<>() {
				@Override public boolean include(Entry<? extends CommonSpreadSheetModel, ? extends Integer> entry) {
					return !"Zulu task".equals(String.valueOf(entry.getValue(finalNameColumn)));
				}
			});
			assertEquals(-1, sheet.taskNodeToViewRow(zuluNode), "a filtered task has no visible view row");
			sheet.restoreTaskRowSelection(List.of(zuluNode));
			assertEquals(-1, sheet.getSelectedRow(), "filtered predecessor must not map onto an unrelated visible row");
		});
	}

	/**
	 * Microsoft documents Shift+click as selecting the adjacent tasks between the
	 * first selected task and the clicked task; the first task stays the anchor.
	 * Source: https://support.microsoft.com/en-us/office/select-tasks-or-resources-in-project
	 * Issue #1896: B, Shift+A, Shift+C must leave B and C selected, and Delete
	 * must keep A.
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void reversedShiftRangeKeepsTheOriginalAnchorForSelectionAndDelete(boolean rowHeaderForSecondExtend)
			throws Exception {
		boolean confirmDeletes = GeneralOption.getInstance().isConfirmDeletes();
		GeneralOption.getInstance().setConfirmDeletes(false);
		try {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("reversed-shift-range", undo), undo);
			project.initialize(false, false);
			NormalTask a = project.createScriptedTask();
			a.setName("Task A");
			NormalTask b = project.createScriptedTask();
			b.setName("Task B");
			NormalTask c = project.createScriptedTask();
			c.setName("Task C");
			long aId = a.getId();
			long bId = b.getId();
			long cId = c.getId();
			Node aNode = findNode(project.getTaskModel().getRoot(), a);
			Node bNode = findNode(project.getTaskModel().getRoot(), b);
			Node cNode = findNode(project.getTaskModel().getRoot(), c);
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "reversed-shift-range", null);
			cache.update();
			SpreadSheet[] sheetRef = new SpreadSheet[1];
			SwingUtilities.invokeAndWait(() -> {
				SpreadSheet sheet = new SpreadSheet();
				sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
				SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
					"Spreadsheet.Task.summary", true);
				sheetRef[0] = sheet;
			});
			SpreadSheet sheet = sheetRef[0];
			SwingUtilities.invokeAndWait(() -> {
				int rowA = sheet.taskNodeToViewRow(aNode);
				int rowB = sheet.taskNodeToViewRow(bNode);
				int rowC = sheet.taskNodeToViewRow(cNode);
				assertEquals(rowA + 1, rowB, "fixture tasks must be adjacent");
				assertEquals(rowB + 1, rowC, "fixture tasks must be adjacent");
				long[] datesBefore = { a.getStart(), a.getEnd(), b.getStart(), b.getEnd(), c.getStart(), c.getEnd() };
				project.getUndoController().clear();

				sheet.selectTaskRowsFromGesture(rowB, false, false, false, false);
				sheet.selectTaskRowsFromGesture(rowA, false, true, false, false);
				assertEquals(List.of(aId, bId), selectedTaskIds(sheet), "upward Shift range from B");
				sheet.selectTaskRowsFromGesture(rowC, false, true, rowHeaderForSecondExtend, false);
				assertEquals(List.of(bId, cId), selectedTaskIds(sheet),
					"the reversed Shift range must keep B as its anchor");
				sheet.selectTaskRowsFromGesture(rowA, false, true, rowHeaderForSecondExtend, false);
				assertEquals(List.of(aId, bId), selectedTaskIds(sheet),
					"reversing again must still extend from the original anchor B");
				sheet.selectTaskRowsFromGesture(rowC, false, true, false, false);
				assertEquals(List.of(bId, cId), selectedTaskIds(sheet));

				assertFalse(project.getUndoController().canUndo(), "selection must not add an undo step");
				assertEquals(List.of(aId, bId, cId), List.of(a.getId(), b.getId(), c.getId()),
					"selection must not reorder tasks");
				assertEquals(datesBefore[0], a.getStart());
				assertEquals(datesBefore[1], a.getEnd());
				assertEquals(datesBefore[2], b.getStart());
				assertEquals(datesBefore[3], b.getEnd());
				assertEquals(datesBefore[4], c.getStart());
				assertEquals(datesBefore[5], c.getEnd());

				sheet.deleteAction.execute();
				assertEquals(List.of("Task A"), taskNames(project), "Delete must remove only B and C");

				project.getUndoController().undo();
				assertEquals(List.of("Task A", "Task B", "Task C"), taskNames(project),
					"Undo must restore B and C");
				assertEquals(List.of(aId, bId, cId), List.of(a.getId(), b.getId(), c.getId()),
					"Undo must restore the deleted tasks with their IDs");
			});
		} finally {
			GeneralOption.getInstance().setConfirmDeletes(confirmDeletes);
		}
	}

	/** Plain clicks replace the selection and Ctrl+click toggles noncontiguous rows. */
	@Test
	void plainAndCtrlTaskRowSelectionRemainUnchanged() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("plain-ctrl-selection", undo), undo);
		project.initialize(false, false);
		NormalTask a = project.createScriptedTask();
		NormalTask b = project.createScriptedTask();
		NormalTask c = project.createScriptedTask();
		Node aNode = findNode(project.getTaskModel().getRoot(), a);
		Node cNode = findNode(project.getTaskModel().getRoot(), c);
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "plain-ctrl-selection", null);
		cache.update();
		SpreadSheet[] sheetRef = new SpreadSheet[1];
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = new SpreadSheet();
			sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.summary", true);
			sheetRef[0] = sheet;
		});
		SpreadSheet sheet = sheetRef[0];
		SwingUtilities.invokeAndWait(() -> {
			int rowA = sheet.taskNodeToViewRow(aNode);
			int rowC = sheet.taskNodeToViewRow(cNode);
			sheet.selectTaskRowsFromGesture(rowA, false, false, false, false);
			assertEquals(List.of(a.getId()), selectedTaskIds(sheet));
			sheet.selectTaskRowsFromGesture(rowC, true, false, false, false);
			assertEquals(List.of(a.getId(), c.getId()), selectedTaskIds(sheet), "Ctrl+click adds a noncontiguous row");
			sheet.selectTaskRowsFromGesture(rowA, true, false, false, false);
			assertEquals(List.of(c.getId()), selectedTaskIds(sheet), "Ctrl+click on a selected row removes it");
			sheet.selectTaskRowsFromGesture(rowA, false, false, false, false);
			assertEquals(List.of(a.getId()), selectedTaskIds(sheet), "a plain click replaces the selection");
			assertFalse(b.getId() == a.getId());
		});
	}

	private static List<Long> selectedTaskIds(SpreadSheet sheet) {
		List<Long> ids = new ArrayList<>();
		for (Object impl : sheet.getSelectedNodesImpl()) {
			if (impl instanceof NormalTask task) ids.add(task.getId());
		}
		ids.sort(null);
		return ids;
	}

	private static List<String> taskNames(Project project) {
		List<String> names = new ArrayList<>();
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			names.add(((NormalTask) tasks.next()).getName());
		}
		return names;
	}

	private static Node findNode(Object candidate, Object task) {
		if (!(candidate instanceof Node node)) return null;
		if (node.getImpl() == task) return node;
		if (node.getChildren() == null) return null;
		for (Object child : node.getChildren()) {
			Node found = findNode(child, task);
			if (found != null) return found;
		}
		return null;
	}
}
