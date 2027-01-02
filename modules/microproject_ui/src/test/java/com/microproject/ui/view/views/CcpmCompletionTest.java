/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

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
	private static final long PLANNED = LocalDate.now().plusDays(60).atTime(8, 0).toInstant(ZoneOffset.UTC).toEpochMilli();

	@Test
	void completingTodayBeforeTheRecordedActualStartExplainsAndChangesNothing() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Project project = project(Instant.now().toEpochMilli());
			NormalTask task = planned(project);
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

				assertFalse(CcpmCompletion.today(sheet));

				assertEquals(List.of(Messages.getString("Message.invalidDate")), shown);
				assertEquals(0L, task.getActualFinish());
				assertFalse(project.getUndoController().canUndo());
			} finally {
				Alert.setPresenter(null);
				Environment.setClientSide(client);
			}
		});
	}

	private static NormalTask planned(Project project) {
		NormalTask task = project.createScriptedTask();
		task.setName("A");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		task.setDuration(2L * 8L * 3_600_000L);
		// Planned a month after the project starts.
		task.setScheduleConstraint(ConstraintType.Kind.SNET, PLANNED);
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
