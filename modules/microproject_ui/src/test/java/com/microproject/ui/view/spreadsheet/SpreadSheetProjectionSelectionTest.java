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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;
import javax.swing.event.TableModelListener;
import javax.swing.table.AbstractTableModel;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeListener;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** A cache update that moves rows keeps the selected items and reports the selection once. */
class SpreadSheetProjectionSelectionTest {
	private static final class Fixture {
		SpreadSheet sheet;
		ViewNodeModelCache cache;
		ReferenceNodeModelCache reference;
		/** The names each selection notification carried. */
		final List<List<String>> told = new ArrayList<>();

		void select(String... names) {
			sheet.getSelectionModel().setValueIsAdjusting(true);
			sheet.clearSelection();
			for (String name : names)
				sheet.getSelectionModel().addSelectionInterval(row(name), row(name));
			sheet.getSelectionModel().setValueIsAdjusting(false);
		}

		int row(String name) {
			for (int row = 0; row < sheet.getRowCount(); row++)
				if (name.equals(name(sheet.getNodeAtViewRow(row)))) return row;
			return -1;
		}

		List<String> selected() {
			List<String> names = new ArrayList<>();
			for (int row : sheet.getSelectedRows()) names.add(name(sheet.getNodeAtViewRow(row)));
			return names;
		}

		void delete(String name) {
			cache.deleteNodes(List.of(sheet.getNodeAtViewRow(row(name))));
		}

		private static String name(Node node) {
			return node != null && node.getImpl() instanceof NormalTask task ? task.getName() : "";
		}
	}

	private interface Body {
		void run(Fixture fixture);
	}

	private static void onTaskSheet(Body body) throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("projection", undo), undo);
		project.initialize(false, false);
		for (String name : List.of("Alpha", "Bravo", "Charlie", "Delta")) {
			var task = project.createScriptedTask();
			task.setName(name);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
		}
		project.recalculate();
		var fixture = new Fixture();
		SwingUtilities.invokeAndWait(() -> {
			fixture.reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			fixture.cache = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
					.createFilteredCache(fixture.reference, "projection", null);
			fixture.cache.update();
			fixture.sheet = new SpreadSheet();
			fixture.sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(fixture.sheet, fixture.cache,
					SpreadSheetCategories.taskSpreadsheetCategory, "Spreadsheet.Task.entry", true);
			fixture.sheet.addSelectionNodeListener(event -> {
				for (int row : fixture.sheet.getSelectedRows())
					assertTrue(row < fixture.sheet.getRowCount(), "a listener saw a row past the end");
				fixture.told.add(event.getNodes().stream().map(node -> Fixture.name((Node) node)).toList());
			});
		});
		try {
			SwingUtilities.invokeAndWait(() -> body.run(fixture));
			// Whatever a later step on the event queue does, the selection the update left must survive it.
			var after = new ArrayList<String>();
			SwingUtilities.invokeAndWait(() -> after.addAll(fixture.selected()));
			var drained = new ArrayList<String>();
			SwingUtilities.invokeAndWait(() -> drained.addAll(fixture.selected()));
			assertEquals(after, drained);
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				fixture.sheet.cleanUp();
				fixture.cache.close();
				fixture.reference.close();
			});
		}
	}

	@Test
	void sortAndFilterKeepTheSelectedTasksAndColumns() throws Exception {
		onTaskSheet(fixture -> {
			fixture.select("Alpha", "Bravo");
			fixture.sheet.setColumnSelectionInterval(1, 2);
			fixture.told.clear();
			fixture.cache.getViewTransformer().setUserSorter("Sorter.Name", false);
			fixture.cache.update();
			assertEquals(List.of("Bravo", "Alpha"), fixture.selected());
			assertEquals(List.of(1, 2), java.util.Arrays.stream(fixture.sheet.getSelectedColumns()).boxed().toList());
			assertEquals(List.of(List.of("Bravo", "Alpha")), fixture.told);
			fixture.told.clear();
			fixture.cache.getViewTransformer().setUserFilterId("Filter.Milestones");
			fixture.cache.update();
			assertEquals(List.of(), fixture.selected());
			assertEquals(List.of(List.of()), fixture.told);
		});
	}

	@Test
	void twoRowChangesInOneEventKeepTheTaskAndReportEachOnce() throws Exception {
		onTaskSheet(fixture -> {
			fixture.select("Charlie");
			fixture.told.clear();
			fixture.delete("Alpha");
			fixture.delete("Bravo");
			assertEquals(List.of("Charlie"), fixture.selected());
			assertEquals(List.of(List.of("Charlie"), List.of("Charlie")), fixture.told);
		});
	}

	@Test
	void aDeletedTaskIsNotReplacedByItsNeighbour() throws Exception {
		onTaskSheet(fixture -> {
			fixture.select("Bravo");
			fixture.told.clear();
			fixture.delete("Bravo");
			assertEquals(List.of(), fixture.selected());
			assertEquals(List.of(List.of()), fixture.told);
		});
	}

	@Test
	void aSelectionMadeAfterTheUpdateWins() throws Exception {
		onTaskSheet(fixture -> {
			fixture.select("Charlie");
			fixture.delete("Alpha");
			fixture.select("Delta");
			assertEquals(List.of("Delta"), fixture.selected());
		});
	}

	@Test
	void aTableChangeWithoutACacheUpdateDoesNotSilenceLaterSelections() throws Exception {
		onTaskSheet(fixture -> {
			fixture.select("Bravo");
			((AbstractTableModel) fixture.sheet.getModel()).fireTableDataChanged();
			fixture.told.clear();
			fixture.select("Delta");
			assertEquals(List.of("Delta"), fixture.told.getLast());
		});
	}

	@Test
	void aFailureDuringTheUpdateDoesNotSilenceLaterSelections() throws Exception {
		onTaskSheet(fixture -> {
			fixture.select("Charlie");
			TableModelListener failing = event -> {
				throw new IllegalStateException("listener failure");
			};
			((AbstractTableModel) fixture.sheet.getModel()).addTableModelListener(failing);
			assertThrows(IllegalStateException.class, () -> fixture.delete("Alpha"));
			((AbstractTableModel) fixture.sheet.getModel()).removeTableModelListener(failing);
			fixture.told.clear();
			fixture.select("Delta");
			assertEquals(List.of("Delta"), fixture.told.getLast());
		});
	}

	@Test
	void aFailingListenerOfOneTableDoesNotSilenceAnotherTableOfTheSameModel() throws Exception {
		onTaskSheet(fixture -> {
			var other = new SpreadSheet();
			other.setModel((SpreadSheetModel) fixture.sheet.getModel(),
					(SpreadSheetColumnModel) fixture.sheet.getColumnModel());
			List<Integer> otherTold = new ArrayList<>();
			other.addSelectionNodeListener(event -> otherTold.add(event.getNodes().size()));
			fixture.select("Charlie");
			other.setRowSelectionInterval(fixture.row("Charlie"), fixture.row("Charlie"));
			boolean[] fail = { true };
			SelectionNodeListener failing = event -> {
				if (fail[0]) throw new IllegalStateException("listener failure");
			};
			fixture.sheet.addSelectionNodeListener(failing);
			other.addSelectionNodeListener(failing);
			assertThrows(IllegalStateException.class, () -> fixture.delete("Alpha"));
			fail[0] = false;
			fixture.told.clear();
			otherTold.clear();
			fixture.select("Delta");
			other.setRowSelectionInterval(0, 0);
			assertEquals(List.of("Delta"), fixture.told.getLast());
			assertEquals(1, otherTold.getLast());
		});
	}
}
