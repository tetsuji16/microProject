/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.filtering.ColumnValueFilter;
import com.microproject.node.transform.sorting.TaskSortSpec;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.view.configuration.SpreadSheetCategories;

/**
 * Issue #2060: an insert paste of text rows must not drop the rows that fail to parse without telling the user.
 * A paste with an unparsable row inserts nothing and reports how many rows failed and which ones. It runs with
 * no view, a name sort and a name filter active, since the insert point is resolved from the selected row.
 */
class PasteInsertReportsFailedRowsTest {
	private static final String NONE = "none";
	private static final String SORTED = "sorted";
	private static final String FILTERED = "filtered";

	private final boolean clientSide = Environment.isClientSide();
	private final boolean batchMode = Environment.isBatchMode();
	private final List<String> errors = new ArrayList<>();

	@BeforeEach
	void recordErrors() {
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new AlertPresenter() {
			@Override public void warn(Object message, Object parent) { }
			@Override public void error(Object message, Object parent) { errors.add(String.valueOf(message)); }
			@Override public int confirmYesNo(Object message) { return Alert.NO_OPTION; }
			@Override public int confirm(Object message) { return Alert.NO_OPTION; }
			@Override public boolean okCancel(Object message) { return false; }
			@Override public String renameProject(String name, Set<String> projectNames, boolean saveAs) { return null; }
			@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
		});
	}

	@AfterEach
	void restore() {
		Alert.setPresenter(null);
		Environment.setClientSide(clientSide);
		Environment.setBatchMode(batchMode);
	}

	private static NormalTask createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private static SpreadSheet createSheet(Project project, String view) {
		Field nameField = FieldDictionary.getInstance().getFieldFromId("Field.name");
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "paste-insert-" + view,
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
		return sheet;
	}

	private static int durationColumn(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < sheet.getColumnCount(); column++)
			if ("Field.duration".equals(model.getFieldInColumn(sheet.convertColumnIndexToModel(column)).getId()))
				return column;
		throw new IllegalStateException("no duration column");
	}

	@ParameterizedTest(name = "view={0}")
	@ValueSource(strings = { NONE, SORTED, FILTERED })
	void anUnparsableRowIsReportedAndNothingIsInsertedSilently(String view) throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("paste-insert-" + view, undo), undo);
		project.initialize(false, false);
		for (String name : List.of("A", "B", "C", "Hidden"))
			createTask(project, name);
		int tasks = project.getTaskList().size();
		Method insertPaste = SpreadSheet.class.getDeclaredMethod("pasteInsertedClipboardContents", Transferable.class);
		insertPaste.setAccessible(true);
		var result = new AtomicReference<Object>();

		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = createSheet(project, view);
			sheet.changeSelection(0, durationColumn(sheet), false, false);
			project.getUndoController().clear();
			try {
				// the second of three rows is not a duration
				result.set(insertPaste.invoke(sheet, new StringSelection("1 day\nnot a duration\n2 days")));
			} catch (IllegalAccessException | InvocationTargetException e) {
				throw new RuntimeException(e);
			}
		});

		assertEquals(false, result.get(), "a paste with an unreadable row is not a success");
		assertEquals(tasks, project.getTaskList().size(), "no row may be inserted when one of them failed");
		assertFalse(project.getUndoController().canUndo(), "nothing was changed, so there is nothing to undo");
		assertEquals(1, errors.size(), "the user must be told exactly once");
		assertTrue(errors.get(0).contains("1") && errors.get(0).contains("2"),
			"the message must give the failed count (1) and the failed row number (2): " + errors.get(0));
	}
}
