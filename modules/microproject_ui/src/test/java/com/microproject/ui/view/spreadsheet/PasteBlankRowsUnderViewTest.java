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
import javax.swing.undo.UndoableEdit;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
 * Issue #2056: the validation pass of a cell paste must not turn blank rows into tasks, and a paste that fails
 * must leave no blank task behind. The paste goes through {@link NodeListTransferable#pasteString} with a
 * name sort or a name filter active, because the writes then land on rows that are re-ordered or hidden.
 */
class PasteBlankRowsUnderViewTest {
	private static final String NONE = "none";
	private static final String SORTED = "sorted";
	private static final String FILTERED = "filtered";

	private record Fixture(Project project, SpreadSheet sheet, List<NormalTask> tasks, List<Object> postedEdits) { }

	private static NormalTask createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private static Fixture createFixture(String view) {
		List<Object> posted = new ArrayList<>();
		var undo = new DataFactoryUndoController() {
			@Override
			public void editPosted(UndoableEdit edit) {
				posted.add(edit);
				super.editPosted(edit);
			}
		};
		Project project = Project.createProject(ResourcePool.createRourcePool("paste-blank-" + view, undo), undo);
		project.initialize(false, false);
		List<NormalTask> tasks = List.of(createTask(project, "A"), createTask(project, "B"), createTask(project, "C"),
			createTask(project, "Hidden"));
		Field nameField = FieldDictionary.getInstance().getFieldFromId("Field.name");
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "paste-blank-" + view,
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
		return new Fixture(project, sheet, tasks, posted);
	}

	private static Fixture fixture(String view) throws Exception {
		var setup = new AtomicReference<Fixture>();
		SwingUtilities.invokeAndWait(() -> setup.set(createFixture(view)));
		return setup.get();
	}

	private static int viewColumn(SpreadSheet sheet, String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < sheet.getColumnCount(); column++)
			if (fieldId.equals(model.getFieldInColumn(sheet.convertColumnIndexToModel(column)).getId()))
				return column;
		throw new IllegalArgumentException("Missing field " + fieldId);
	}

	/** The view row of the last task row: the rows below it are blank rows. */
	private static int lastTaskViewRow(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		int last = -1;
		for (int row = 0; row < sheet.getRowCount(); row++) {
			Node node = model.getNodeForDisplayRow(sheet.convertRowIndexToModel(row));
			if (!node.isVoid() && node.getImpl() instanceof NormalTask)
				last = row;
		}
		return last;
	}

	private static boolean paste(Fixture fixture, String text, int row, int column) throws Exception {
		var result = new AtomicReference<Boolean>();
		SwingUtilities.invokeAndWait(() -> result.set(NodeListTransferable.pasteString(text, fixture.sheet(), row, column)));
		return result.get();
	}

	@ParameterizedTest(name = "view={0}")
	@ValueSource(strings = { NONE, SORTED, FILTERED })
	void aFailedPasteLeavesNoBlankTaskAndNoUndoEdit(String view) throws Exception {
		Fixture fixture = fixture(view);
		SpreadSheet sheet = fixture.sheet();
		// a sorted sheet has no blank rows, so its paste starts one row higher and stays inside the tasks
		boolean blankRowsBelow = !SORTED.equals(view);
		int row = lastTaskViewRow(sheet) - (blankRowsBelow ? 0 : 1);
		assertTrue(row >= 0 && (!blankRowsBelow || row < sheet.getRowCount() - 2), "the paste must start on a task row");
		int tasks = fixture.project().getTaskList().size();
		int rows = sheet.getRowCount();
		List<String> names = fixture.tasks().stream().map(NormalTask::getName).toList();
		List<Long> durations = fixture.tasks().stream().map(NormalTask::getDuration).toList();
		fixture.postedEdits().clear();

		// the middle cell is blank (a blank row when below the tasks); the last duration cannot be parsed
		String text = blankRowsBelow ? "1 day\n\nnot a duration" : "1 day\nnot a duration";
		boolean applied = paste(fixture, text, row, viewColumn(sheet, "Field.duration"));

		assertFalse(applied, "the paste contains an unparsable duration");
		assertEquals(tasks, fixture.project().getTaskList().size(), "a failed paste must not create tasks");
		assertEquals(rows, sheet.getRowCount(), "a failed paste must not turn blank rows into rows");
		assertEquals(names, fixture.tasks().stream().map(NormalTask::getName).toList(),
			"a failed paste must not change any task name");
		assertEquals(durations, fixture.tasks().stream().map(NormalTask::getDuration).toList(),
			"a failed paste must not change any task duration");
		assertEquals(List.of(), fixture.postedEdits(), "a failed paste must post no Undo edit");
	}
}
