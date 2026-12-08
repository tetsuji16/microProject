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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.event.HierarchyEvent;
import com.microproject.node.event.HierarchyListener;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

class SheetCellResolverTest {
	@Test
	void resolvesAMovedColumnToItsFieldAndNode() throws Exception {
		Project project = createProject();
		NormalTask first = createTask(project, "First");
		createTask(project, "Second");
		SheetCellResolver[] resolverRef = new SheetCellResolver[1];
		SpreadSheet[] sheetRef = new SpreadSheet[1];
		int[] columns = new int[2];

		SwingUtilities.invokeAndWait(() -> {
			sheetRef[0] = createSheet(project);
			SpreadSheet sheet = sheetRef[0];
			columns[0] = viewColumnOf(sheet, "Field.name");
			sheet.getColumnModel().moveColumn(columns[0], sheet.getColumnCount() - 1);
			columns[1] = viewColumnOf(sheet, "Field.name");
			resolverRef[0] = SheetCellResolver.of(sheet);
		});

		assertTrue(columns[1] != columns[0], "the Name column must have moved");
		SheetCellResolver.Cell cell = resolverRef[0].resolve(0, columns[1]);
		assertNotNull(cell);
		assertEquals("Field.name", cell.field().getId());
		assertEquals(first, cell.node().getImpl());
		Field name = cell.field();
		SheetCellResolver.Cell byField = resolverRef[0].resolve(0, name);
		assertEquals(cell, byField);
		assertEquals("First", resolverRef[0].getValue(cell));
	}

	@Test
	void pasteWritesTheFieldUnderTheViewColumnAfterAColumnMove() throws Exception {
		Project project = createProject();
		NormalTask first = createTask(project, "First");
		SpreadSheet[] sheetRef = new SpreadSheet[1];
		boolean[] pasted = new boolean[1];

		SwingUtilities.invokeAndWait(() -> {
			sheetRef[0] = createSheet(project);
			SpreadSheet sheet = sheetRef[0];
			sheet.getColumnModel().moveColumn(viewColumnOf(sheet, "Field.name"), sheet.getColumnCount() - 1);
			pasted[0] = NodeListTransferable.pasteString("Renamed", sheet, 0, viewColumnOf(sheet, "Field.name"));
		});

		assertTrue(pasted[0]);
		assertEquals("Renamed", first.getName());
	}

	@Test
	void outOfRangeCellsDoNotResolve() throws Exception {
		Project project = createProject();
		createTask(project, "Only");
		SheetCellResolver[] resolverRef = new SheetCellResolver[1];
		int[] counts = new int[2];

		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet(project);
			resolverRef[0] = SheetCellResolver.of(sheet);
			counts[0] = sheet.getRowCount();
			counts[1] = sheet.getColumnCount();
		});

		assertNull(resolverRef[0].resolve(-1, 0));
		assertNull(resolverRef[0].resolve(counts[0], 0));
		assertNull(resolverRef[0].resolve(0, counts[1]));
		assertNull(resolverRef[0].resolve(0, (Field) null));
	}

	@Test
	void fillReportsTheActualWritesWhenOneTaskAlreadyMatches() throws Exception {
		Project project = createProject();
		NormalTask source = createTask(project, "Copied");
		NormalTask unchanged = createTask(project, "Copied");
		NormalTask target = createTask(project, "Target");
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet(project);
			sheet.getCache().update();
			int column = viewColumnOf(sheet, "Field.name");
			SheetCellResolver resolver = SheetCellResolver.of(sheet);
			assertEquals(1, FillCommand.execute(resolver, new int[] {0, 1, 2}, new int[] {column},
				FillCommand.FillDirection.DOWN));
			assertEquals("Copied", source.getName());
			assertEquals("Copied", unchanged.getName());
			assertEquals("Copied", target.getName());
			project.getUndoController().undo();
			assertEquals("Target", target.getName());
		});
	}

	@Test
	void fillRefusesTheEntireBatchIfAResolvedTargetIsLocked() throws Exception {
		Project project = createProject();
		createTask(project, "Source");
		NormalTask unlocked = createTask(project, "Unlocked");
		NormalTask locked = createTask(project, "Locked");
		List<Task> checked = new ArrayList<>();
		project.setCollaborationSession(new CollaborationSession(project,
				new java.io.File(System.getProperty("java.io.tmpdir"), "microproject-fill-lock-test.mpo").getAbsolutePath(),
				"test-user") {
			@Override public Task tryAcquireTasks(Iterable<Task> tasks) {
				tasks.forEach(checked::add);
				return checked.contains(locked) ? locked : null;
			}
			@Override public String describeLockOwner(Task task) { return "another user"; }
		});
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet(project);
			sheet.getCache().update();
			var undo = project.getUndoController();
			boolean canUndo = undo.canUndo();
			int column = viewColumnOf(sheet, "Field.name");
			assertEquals(0, FillCommand.execute(SheetCellResolver.of(sheet), new int[] {0, 1, 2},
				new int[] {column}, FillCommand.FillDirection.DOWN));
			assertEquals(List.of(unlocked, locked), checked, "the batch locks the exact targets, not its source");
			assertEquals("Unlocked", unlocked.getName());
			assertEquals("Locked", locked.getName());
			assertEquals(canUndo, undo.canUndo(), "a refused batch must not create undo history");
		});
	}

	@Test
	void fillAcrossSeparateCollaborationSessionsNeverAcquiresAPartialLease() throws Exception {
		Project first = createProject();
		Project other = createProject();
		createTask(first, "Source");
		NormalTask localTarget = createTask(first, "Local");
		NormalTask linkedTarget = createTask(first, "Linked");
		linkedTarget.setOwningProject(other);
		List<Task> attempted = new ArrayList<>();
		for (Project owner : List.of(first, other)) {
			owner.setCollaborationSession(new CollaborationSession(owner,
					new java.io.File(System.getProperty("java.io.tmpdir"), "microproject-fill-multiple-locks.mpo")
						.getAbsolutePath(), "test-user") {
				@Override public Task tryAcquireTasks(Iterable<Task> tasks) {
					tasks.forEach(attempted::add);
					return owner == other ? linkedTarget : null;
				}
				@Override public String describeLockOwner(Task task) { return "another user"; }
			});
		}
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet(first);
			sheet.getCache().update();
			int column = viewColumnOf(sheet, "Field.name");
			assertEquals(0, FillCommand.execute(SheetCellResolver.of(sheet), new int[] {0, 1, 2},
				new int[] {column}, FillCommand.FillDirection.DOWN));
			assertTrue(attempted.isEmpty(), "no session can acquire a lease for this refused batch");
			assertEquals("Local", localTarget.getName());
			assertEquals("Linked", linkedTarget.getName());
		});
	}

	@Test
	void fillDoesNotWriteAnotherTaskMaterializedByALaterModelListener() throws Exception {
		Project project = createProject();
		createTask(project, "Source");
		NormalTask target = createTask(project, "Before");
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet(project);
			sheet.getCache().update();
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			int column = viewColumnOf(sheet, "Field.name");
			var blank = SheetCellResolver.of(sheet).resolve(2, column);
			assertTrue(blank.node().isVoid(), "third row must be the selected blank");
			model.setCommittedValueListener(() -> {
				model.setCommittedValueListener(null);
				model.setValueAt("Interloper", blank.modelRow(), blank.modelColumn());
			});
			int written = FillCommand.execute(SheetCellResolver.of(sheet), new int[] {0, 1, 2},
				new int[] {column}, FillCommand.FillDirection.DOWN);
			assertEquals(1, written, "the unreconciled blank target must not count as a successful write");
			assertEquals("Source", target.getName());
			assertEquals("Interloper", ((Task) blank.node().getImpl()).getName());
		});
	}

	@Test
	void fillCanCompleteBothColumnsOfItsOwnNewTaskAndUndoCreation() throws Exception {
		Project project = createProject();
		NormalTask source = createTask(project, "Source");
		source.setCustomText(0, "Copied note");
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet(project);
			FieldDictionary fields = FieldDictionary.getInstance();
			sheet.setFieldArray(new ArrayList<>(List.of(fields.getFieldFromId("Field.id"),
				fields.getFieldFromId("Field.name"), fields.getFieldFromId("Field.customText1"))));
			sheet.getCache().update();
			int name = viewColumnOf(sheet, "Field.name");
			int text = viewColumnOf(sheet, "Field.customText1");
			var blank = SheetCellResolver.of(sheet).resolve(1, name);
			assertTrue(blank.node().isVoid());
			assertEquals(2, FillCommand.execute(SheetCellResolver.of(sheet), new int[] {0, 1},
				new int[] {name, text}, FillCommand.FillDirection.DOWN));
			NormalTask created = (NormalTask) blank.node().getImpl();
			assertEquals("Source", created.getName());
			assertEquals("Copied note", created.getCustomText(0));
			project.getUndoController().undo();
			assertTrue(blank.node().isVoid(), "one Undo restores the blank");
			assertFalse(project.getTasks().contains(created));
		});
	}

	@Test
	void fillDoesNotAdoptAHierarchysReplacementOfItsOwnNewTask() throws Exception {
		Project project = createProject();
		NormalTask source = createTask(project, "Source");
		source.setCustomText(0, "Copied note");
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet(project);
			FieldDictionary fields = FieldDictionary.getInstance();
			sheet.setFieldArray(new ArrayList<>(List.of(fields.getFieldFromId("Field.id"),
				fields.getFieldFromId("Field.name"), fields.getFieldFromId("Field.customText1"))));
			sheet.getCache().update();
			int name = viewColumnOf(sheet, "Field.name");
			int text = viewColumnOf(sheet, "Field.customText1");
			var blank = SheetCellResolver.of(sheet).resolve(1, name);
			assertTrue(blank.node().isVoid());
			NodeModel nodeModel = sheet.getCache().getModel();
			NormalTask replacement = (NormalTask) project.createUnvalidatedObject(nodeModel, null);
			replacement.setName("Replacement");
			replacement.setCustomText(0, "Keep this note");
			HierarchyListener listener = new HierarchyListener() {
				@Override public void nodesChanged(HierarchyEvent e) {
					if (e.getNodes().length == 1 && e.getNodes()[0] == blank.node() && !blank.node().isVoid()) {
						nodeModel.getHierarchy().removeHierarchyListener(this);
						nodeModel.replaceImpl(blank.node(), replacement, this, NodeModel.EVENT);
					}
				}
				@Override public void nodesInserted(HierarchyEvent e) { }
				@Override public void nodesRemoved(HierarchyEvent e) { }
				@Override public void structureChanged(HierarchyEvent e) { }
			};
			nodeModel.getHierarchy().addHierarchyListener(listener);
			try {
				assertEquals(1, FillCommand.execute(SheetCellResolver.of(sheet), new int[] {0, 1},
					new int[] {name, text}, FillCommand.FillDirection.DOWN));
				assertSame(replacement, blank.node().getImpl(), "the listener replaced the new task during Fill");
				assertEquals("Keep this note", replacement.getCustomText(0));
			} finally {
				nodeModel.getHierarchy().removeHierarchyListener(listener);
			}
		});
	}

	@Test
	void fillSkipsAnExistingTaskMovedToAnotherOwningDocumentDuringFill() throws Exception {
		Project project = createProject();
		Project other = createProject();
		createTask(project, "Source");
		NormalTask first = createTask(project, "First");
		NormalTask moved = createTask(project, "Moved");
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet(project);
			sheet.getCache().update();
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			int column = viewColumnOf(sheet, "Field.name");
			model.setCommittedValueListener(() -> {
				model.setCommittedValueListener(null);
				moved.setOwningProject(other);
			});
			assertEquals(1, FillCommand.execute(SheetCellResolver.of(sheet), new int[] {0, 1, 2},
				new int[] {column}, FillCommand.FillDirection.DOWN));
			assertEquals("Source", first.getName());
			assertEquals("Moved", moved.getName());
		});
	}

	private static int viewColumnOf(SpreadSheet sheet, String fieldId) {
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			Field field = (Field) sheet.getColumnModel().getColumn(column).getIdentifier();
			if (fieldId.equals(field.getId()))
				return column;
		}
		throw new AssertionError("Missing column for " + fieldId);
	}

	private static Project createProject() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("resolver-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private static SpreadSheet createSheet(Project project) {
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "resolver-test", null);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.entry", true);
		return sheet;
	}
}
