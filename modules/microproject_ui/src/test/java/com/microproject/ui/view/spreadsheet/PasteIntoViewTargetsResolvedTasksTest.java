/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.filtering.ColumnValueFilter;
import com.microproject.node.transform.sorting.TaskSortSpec;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/**
 * Issue #2057: a cell paste writes to the tasks that were selected (or that the pasted block covers) when the
 * paste began. With a name sort or a name filter active, the first write moves or hides its row; the next
 * values must still reach the tasks they were resolved to, not whatever task now sits on the same row index.
 */
class PasteIntoViewTargetsResolvedTasksTest {
	private static final String NONE = "none";
	private static final String SORTED = "sorted";
	private static final String FILTERED = "filtered";

	private record Fixture(Project project, SpreadSheet sheet, NormalTask a, NormalTask b, NormalTask c, NormalTask hidden) {
		List<NormalTask> all() {
			return List.of(a, b, c, hidden);
		}

		List<String> names() {
			return all().stream().map(NormalTask::getName).toList();
		}
	}

	private static NormalTask createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private static Fixture createFixture(String view) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("paste-targets-" + view, undo), undo);
		project.initialize(false, false);
		NormalTask a = createTask(project, "A");
		NormalTask b = createTask(project, "B");
		NormalTask c = createTask(project, "C");
		NormalTask hidden = createTask(project, "Hidden");
		Field nameField = FieldDictionary.getInstance().getFieldFromId("Field.name");
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "paste-targets-" + view,
			transformer -> {
				ViewTransformer transform = (ViewTransformer) transformer;
				if (SORTED.equals(view)) {
					transform.setTaskSortSpec(new TaskSortSpec(List.of(new TaskSortSpec.Key("Sorter.Name", false)), true));
				} else if (FILTERED.equals(view)) {
					ColumnValueFilter filter = new ColumnValueFilter(nameField);
					filter.setAcceptedValues(List.of("A", "B", "C"), false, false);
					transform.setHiddenFilter(filter);
				}
			});
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.entry", true);
		cache.update();
		return new Fixture(project, sheet, a, b, c, hidden);
	}

	private static int nameColumn(SpreadSheet sheet) {
		for (int column = 0; column < sheet.getColumnCount(); column++)
			if (sheet.isNameFieldColumn(column))
				return column;
		throw new IllegalStateException("no name column");
	}

	/** The tasks shown in the first three view rows, in view order. */
	private static List<NormalTask> firstThreeShown(Fixture fixture) {
		SpreadSheetModel model = (SpreadSheetModel) fixture.sheet().getModel();
		List<NormalTask> shown = new ArrayList<>();
		for (int row = 0; row < 3; row++) {
			Node node = model.getNodeForDisplayRow(fixture.sheet().convertRowIndexToModel(row));
			shown.add(fixture.all().stream().filter(task -> task == node.getImpl()).findFirst().orElseThrow());
		}
		return shown;
	}

	/** Pasted names that move the written row to the end of a name sort, or out of the name filter. */
	private static String[] pastedNames(String view) {
		return FILTERED.equals(view) ? new String[] { "Z1", "Z2", "Z3" } : new String[] { "0a", "0b", "0c" };
	}

	private static void run(Runnable action) throws Exception {
		SwingUtilities.invokeAndWait(action);
	}

	/**
	 * Pastes a three-row name column over the first three shown rows and checks that exactly the tasks shown in
	 * those rows before the paste received the values, in order, and that one Undo restores them.
	 */
	@ParameterizedTest(name = "view={0}, route={1}")
	@CsvSource({ "none,anchor", "sorted,anchor", "filtered,anchor", "none,selection", "sorted,selection",
		"filtered,selection" })
	void pasteWritesTheTasksResolvedBeforeTheFirstWrite(String view, String route) throws Exception {
		var setup = new AtomicReference<Fixture>();
		run(() -> setup.set(createFixture(view)));
		Fixture fixture = setup.get();
		SpreadSheet sheet = fixture.sheet();
		var targets = new AtomicReference<List<NormalTask>>();
		var result = new AtomicReference<Boolean>();
		String[] names = pastedNames(view);
		String text = String.join("\n", names);
		List<String> before = fixture.names();
		var expected = new ArrayList<String>(before);
		run(() -> {
			targets.set(firstThreeShown(fixture));
			for (int i = 0; i < 3; i++)
				expected.set(fixture.all().indexOf(targets.get().get(i)), names[i]);
			int column = nameColumn(sheet);
			fixture.project().getUndoController().clear();
			if ("anchor".equals(route)) {
				result.set(NodeListTransferable.pasteString(text, sheet, 0, column));
			} else {
				sheet.setRowSelectionInterval(0, 2);
				sheet.setColumnSelectionInterval(column, column);
				result.set(NodeListTransferable.pasteString(text, sheet));
			}
		});

		assertTrue(result.get(), "the paste must succeed");
		assertEquals(expected, fixture.names(),
			"each pasted value must reach the task that was shown in its row when the paste began");
		assertTrue(fixture.project().getUndoController().canUndo());
		run(() -> fixture.project().getUndoController().undo());
		assertEquals(before, fixture.names(), "one Undo restores every pasted name");
		assertFalse(fixture.project().getUndoController().canUndo(), "the paste is one Undo unit");
	}
}
