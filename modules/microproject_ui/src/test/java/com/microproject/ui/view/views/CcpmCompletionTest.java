/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ConstraintType;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.view.configuration.SpreadSheetCategories;

class CcpmCompletionTest {
	// June 2030: the 3rd and the 10th are Mondays, the 8th is a Saturday. Every date is fixed.
	private static final long START = at("2030-06-03T08:00:00Z");
	private static final long PLANNED = at("2030-07-01T08:00:00Z");
	private static final long DAY = 8L * 3_600_000L;

	/** Today before the planned start, on it, and on a day off, before and after the planned start. */
	@ParameterizedTest
	@CsvSource({
		// planned start, today, actual start, actual finish, duration days
		"2030-07-01, 2030-06-05, 2030-06-04, 2030-06-05, 2",
		"2030-06-10, 2030-06-10, 2030-06-10, 2030-06-10, 1",
		"2030-07-01, 2030-06-08, 2030-06-06, 2030-06-07, 2",
		"2030-06-03, 2030-06-08, 2030-06-03, 2030-06-07, 5",
	})
	void completingOnAGivenDayMatchesTypingThatDay(String planned, String day, String start, String finish, int days)
			throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			List<String> results = new ArrayList<>();
			for (boolean typed : new boolean[] { false, true }) {
				Project project = project(START);
				NormalTask task = planned(project, at(planned + "T08:00:00Z"));
				SpreadSheet sheet = sheet(project);
				sheet.setRowSelectionInterval(0, 0);
				sheet.setColumnSelectionInterval(0, 0);
				if (typed)
					((SpreadSheetModel) sheet.getModel()).setValueAt(java.util.Date.from(Instant.parse(day + "T17:00:00Z")), 0,
						sheet.convertColumnIndexToModel(column(sheet, "Field.actualFinish")));
				else
					assertTrue(CcpmCompletion.on(sheet, LocalDate.parse(day)));
				project.recalculate();

				assertEquals(at(start + "T08:00:00Z"), task.getActualStart(), "actual start");
				assertEquals(at(finish + "T17:00:00Z"), task.getActualFinish(), "actual finish");
				assertEquals(days * DAY, task.getDurationMillis(), "duration");
				results.add(task.getStart() + "/" + task.getEnd() + " " + task.getWork(null));
			}
			assertEquals(results.get(0), results.get(1));
		});
	}

	@Test
	void completingTodayBeforeTheRecordedActualStartExplainsAndChangesNothing() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Project project = project(START);
			NormalTask task = planned(project, PLANNED);
			SpreadSheet sheet = sheet(project);
			task.setActualStart(PLANNED);
			project.recalculate();
			sheet.setRowSelectionInterval(0, 0);
			sheet.setColumnSelectionInterval(0, 0);
			List<Object> shown = new ArrayList<>();
			boolean client = Environment.isClientSide();
			Environment.setClientSide(true);
			Alert.setPresenter((AlertPresenter) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[] { AlertPresenter.class }, (proxy, method, arguments) -> {
					if (method.getName().equals("error")) shown.add(arguments[0]);
					return method.getReturnType() == int.class ? 0 : method.getReturnType() == boolean.class ? false : null;
				}));
			try {
				project.getUndoController().clear();

				assertFalse(CcpmCompletion.on(sheet, LocalDate.parse("2030-06-05")));

				assertEquals(List.of(Messages.getString("Message.invalidDate")), shown);
				assertEquals(0L, task.getActualFinish());
				assertFalse(project.getUndoController().canUndo());
			} finally {
				Alert.setPresenter(null);
				Environment.setClientSide(client);
			}
		});
	}

	private static long at(String instant) {
		return Instant.parse(instant).toEpochMilli();
	}

	private static NormalTask planned(Project project, long plannedStart) {
		NormalTask task = project.createScriptedTask();
		task.setName("A");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		task.setDuration(2L * 8L * 3_600_000L);
		task.setScheduleConstraint(ConstraintType.Kind.SNET, plannedStart);
		project.recalculate();
		return task;
	}

	private static SpreadSheet sheet(Project project) {
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "actual-pair", transformer -> { });
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
			"Spreadsheet.Task.tracking", true);
		cache.update();
		return sheet;
	}

	private static Project project(long start) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("actual-pair", undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		project.setStartDate(start);
		return project;
	}

	private static int column(SpreadSheet sheet, String id) {
		var model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < sheet.getColumnCount(); column++)
			if (id.equals(model.getFieldInViewColumn(column).getId())) return column;
		throw new IllegalArgumentException(id);
	}
}
