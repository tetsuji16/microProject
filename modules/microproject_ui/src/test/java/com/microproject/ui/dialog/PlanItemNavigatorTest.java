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
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.table.TableRowSorter;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #2927: moving from a preview row to the task table or the resource sheet. */
class PlanItemNavigatorTest {
	/** The document window behind the dialog, with real sheets but no frame. */
	private static final class FakeWindow implements PlanItemNavigator.Window {
		private final Project project;
		private final SpreadSheet tasks;
		private final SpreadSheet resources;
		private SpreadSheet current;

		FakeWindow(Project project, SpreadSheet tasks, SpreadSheet resources) {
			this.project = project;
			this.tasks = tasks;
			this.resources = resources;
			this.current = tasks;
		}

		@Override public Runnable rememberView() {
			SpreadSheet shown = current;
			return () -> current = shown;
		}

		@Override public Project project() { return project; }
		@Override public SpreadSheet currentSheet() { return current; }
		@Override public SpreadSheet showTaskSheet() { return current = tasks; }
		@Override public SpreadSheet showResourceSheet() { return current = resources; }
	}

	private record Fixture(Project project, DataFactoryUndoController undo, NormalTask first, NormalTask second,
			Resource resource) { }

	private static Fixture fixture() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("plan-item", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var first = project.createScriptedTask();
		first.setName("Same name");
		var second = project.createScriptedTask();
		second.setName("Same name");
		var resource = pool.createScriptedResource();
		resource.setName("Engineer");
		project.markSaved();
		return new Fixture(project, undo, first, second, resource);
	}

	private static SpreadSheet taskSheet(Project project, boolean editing) {
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "plan-item-tasks", null);
		cache.update();
		SpreadSheet sheet = sheet(editing);
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.summary", true);
		return sheet;
	}

	private static SpreadSheet resourceSheet(Project project, boolean editing) {
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createResourceNodeModelCache(project.getResourcePool(), project.getResourceModel()),
			"plan-item-resources", null);
		cache.update();
		SpreadSheet sheet = sheet(editing);
		sheet.setSpreadSheetCategory(SpreadSheetCategories.resourceSpreadsheetCategory);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.resourceSpreadsheetCategory,
			"Spreadsheet.Resource.entryWorkResources", true);
		return sheet;
	}

	private static SpreadSheet sheet(boolean editing) {
		return new SpreadSheet() {
			private static final long serialVersionUID = 1L;
			// The table asks isEditing() while it is being built, so it edits only once it is ready.
			@Override public boolean isEditing() { return editing && Boolean.TRUE.equals(getClientProperty("ready")); }
		};
	}

	@Test
	void selectsTheTaskOfTheRowAmongTasksWithTheSameName() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture f = fixture();
			SpreadSheet tasks = taskSheet(f.project(), false);
			var window = new FakeWindow(f.project(), tasks, resourceSheet(f.project(), false));
			var closed = new AtomicInteger();
			long start = f.second().getStart();
			boolean canUndo = f.undo().canUndo();

			assertTrue(PlanItemNavigator.revealTask(window, f.project(), f.second(), closed::incrementAndGet));

			assertEquals(1, closed.get());
			int expected = tasks.taskNodeToViewRow(f.project().getTaskModel().search(f.second()));
			assertTrue(expected >= 0);
			assertArrayEquals(new int[] { expected }, tasks.getSelectedRows());
			assertEquals(start, f.second().getStart());
			assertEquals(canUndo, f.undo().canUndo());
			assertFalse(f.project().needsSaving());
		});
	}

	@Test
	void selectsTheResourceInTheResourceSheet() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture f = fixture();
			SpreadSheet resources = resourceSheet(f.project(), false);
			var window = new FakeWindow(f.project(), taskSheet(f.project(), false), resources);
			boolean canUndo = f.undo().canUndo();

			assertTrue(PlanItemNavigator.revealResource(window, f.project(), f.resource(), () -> { }));

			int expected = resources.taskNodeToViewRow(f.project().getResourceModel().search(f.resource()));
			assertTrue(expected >= 0);
			assertArrayEquals(new int[] { expected }, resources.getSelectedRows());
			assertEquals(canUndo, f.undo().canUndo());
			assertFalse(f.project().needsSaving());
		});
	}

	@Test
	void staysInTheDialogWhileATableIsEditing() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture f = fixture();
			SpreadSheet tasks = taskSheet(f.project(), true);
			tasks.putClientProperty("ready", Boolean.TRUE);
			SpreadSheet resources = resourceSheet(f.project(), false);
			var window = new FakeWindow(f.project(), tasks, resources);
			var closed = new AtomicInteger();

			assertFalse(PlanItemNavigator.revealTask(window, f.project(), f.first(), closed::incrementAndGet));
			assertFalse(PlanItemNavigator.revealResource(window, f.project(), f.resource(), closed::incrementAndGet));

			assertEquals(0, closed.get());
			assertEquals(tasks, window.currentSheet(), "an edit in progress keeps its view");
			assertEquals(0, tasks.getSelectedRowCount());
			assertEquals(0, resources.getSelectedRowCount());
		});
	}

	@Test
	void staysInTheDialogWhenTheRowIsFilteredOut() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture f = fixture();
			// Start from the Resource Sheet and ask for a task whose row is filtered out.
			SpreadSheet tasks = taskSheet(f.project(), false);
			SpreadSheet resources = resourceSheet(f.project(), false);
			hideAllRows(tasks);
			var window = new FakeWindow(f.project(), tasks, resources);
			window.showResourceSheet();
			resources.setRowSelectionInterval(0, 0);
			var closed = new AtomicInteger();

			assertFalse(PlanItemNavigator.revealTask(window, f.project(), f.first(), closed::incrementAndGet));

			assertSame(resources, window.currentSheet(), "the Resource Sheet stays in front");
			assertArrayEquals(new int[] { 0 }, resources.getSelectedRows());
			assertEquals(0, tasks.getSelectedRowCount());

			// And from the task table ask for a resource whose row is filtered out.
			tasks = taskSheet(f.project(), false);
			resources = resourceSheet(f.project(), false);
			hideAllRows(resources);
			window = new FakeWindow(f.project(), tasks, resources);
			tasks.setRowSelectionInterval(1, 1);

			assertFalse(PlanItemNavigator.revealResource(window, f.project(), f.resource(), closed::incrementAndGet));

			assertSame(tasks, window.currentSheet(), "the task view stays in front");
			assertArrayEquals(new int[] { 1 }, tasks.getSelectedRows());
			assertEquals(0, resources.getSelectedRowCount());
			assertEquals(0, closed.get());
		});
	}

	@Test
	void staysInTheDialogWhenAnotherProjectIsShown() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Fixture f = fixture();
			Fixture other = fixture();
			SpreadSheet tasks = taskSheet(other.project(), false);
			var window = new FakeWindow(other.project(), tasks, resourceSheet(other.project(), false));

			assertFalse(PlanItemNavigator.revealTask(window, f.project(), f.first(), () -> { }));
			assertFalse(PlanItemNavigator.revealResource(window, f.project(), f.resource(), () -> { }));
			assertFalse(PlanItemNavigator.revealTask(null, f.project(), f.first(), () -> { }));

			assertEquals(0, tasks.getSelectedRowCount());
		});
	}

	private static void hideAllRows(SpreadSheet sheet) {
		var sorter = new TableRowSorter<>((CommonSpreadSheetModel) sheet.getModel());
		sorter.setRowFilter(new RowFilter<CommonSpreadSheetModel, Integer>() {
			@Override public boolean include(Entry<? extends CommonSpreadSheetModel, ? extends Integer> entry) {
				return false;
			}
		});
		sheet.setRowSorter(sorter);
	}
}
