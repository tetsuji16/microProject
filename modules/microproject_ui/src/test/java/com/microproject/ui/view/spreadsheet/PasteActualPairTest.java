/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.EditOption;
import com.microproject.schedule.ConstraintType;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** An actual start and finish pasted together are judged as the pair they are, whatever the column order. */
class PasteActualPairTest {
	private static final long START = at("2030-04-01T08:00:00Z");
	private static final long PLANNED = at("2030-05-01T08:00:00Z");

	@ParameterizedTest
	@CsvSource({ "false", "true" })
	void aValidPairBeforeThePlannedStartIsPasted(boolean finishFirst) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Project project = project(START);
			NormalTask task = planned(project);
			SpreadSheet sheet = sheet(project);
			int column = arrange(sheet, finishFirst);
			project.getUndoController().clear();

			assertTrue(NodeListTransferable.pasteString(pair("2030-04-03", "2030-04-04", finishFirst), sheet, 0, column));

			assertEquals("2030-04-03", day(task.getActualStart()));
			assertEquals("2030-04-04", day(task.getActualFinish()));
			assertEquals(1D, task.getPercentComplete());
			assertEquals("2030-04-03", day(task.getStart()));
			assertEquals(2L * 8L * 3_600_000L, task.getDurationMillis());
			project.getUndoController().undo();
			assertEquals(0L, task.getActualFinish());
			assertEquals(PLANNED, task.getStart());
			assertFalse(project.getUndoController().canUndo(), "the paste is one Undo unit");
		});
	}

	@ParameterizedTest
	@CsvSource({ "false", "true" })
	void aFinishBeforeThePastedStartWritesNothing(boolean finishFirst) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Project project = project(START);
			NormalTask task = planned(project);
			SpreadSheet sheet = sheet(project);
			int column = arrange(sheet, finishFirst);
			List<Object> before = List.of(task.getStart(), task.getEnd(), task.getActualStart(), task.getDurationMillis());
			project.getUndoController().clear();

			assertFalse(NodeListTransferable.pasteString(pair("2030-04-05", "2030-04-03", finishFirst), sheet, 0, column));

			assertEquals(before, List.of(task.getStart(), task.getEnd(), task.getActualStart(), task.getDurationMillis()));
			assertFalse(project.getUndoController().canUndo());
		});
	}

	@ParameterizedTest
	@CsvSource({ "false", "true" })
	void aNewRowTakesBothActualsInEitherOrder(boolean finishFirst) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Project project = project(START);
			planned(project);
			SpreadSheet sheet = sheet(project);
			var fields = new java.util.ArrayList<com.microproject.field.Field>();
			for (String id : finishFirst ? List.of("Field.name", "Field.actualFinish", "Field.actualStart")
					: List.of("Field.name", "Field.actualStart", "Field.actualFinish"))
				fields.add(com.microproject.configuration.Configuration.getFieldFromId(id));
			String text = "New\t" + pair("2030-04-03", "2030-04-04", finishFirst);

			var parsed = NodeListTransferable.stringToNodeList(text, sheet, fields, project);

			assertFalse(parsed.hasFailures());
			NormalTask task = (NormalTask) parsed.nodes().getFirst().getImpl();
			sheet.setRowSelectionInterval(0, 0);
			assertTrue(sheet.pasteNodesFromClipboard(parsed.nodes(), true));
			project.recalculate();
			assertEquals("2030-04-03", day(task.getActualStart()));
			assertEquals("2030-04-04", day(task.getActualFinish()), "finish");
			assertEquals(2L * 8L * 3_600_000L, task.getDurationMillis());
		});
	}

	@Test
	void aFinishPastedAloneCountsTheStartBack() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Project project = project(START);
			NormalTask task = planned(project);
			SpreadSheet sheet = sheet(project);
			project.getUndoController().clear();

			assertTrue(NodeListTransferable.pasteString(text("2030-04-04", 17), sheet, 0, column(sheet, "Field.actualFinish")));

			assertEquals("2030-04-03", day(task.getActualStart()));
			assertEquals("2030-04-04", day(task.getActualFinish()));
			project.getUndoController().undo();
			assertEquals(PLANNED, task.getStart());
		});
	}

	@Test
	void aFinishNotAfterTheRecordedStartIsRefused() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Project project = project(START);
			NormalTask task = planned(project);
			task.setActualStart(at("2030-04-05T08:00:00Z"));
			project.recalculate();
			SpreadSheet sheet = sheet(project);
			project.getUndoController().clear();

			assertFalse(NodeListTransferable.pasteString(text("2030-04-03", 17), sheet, 0, column(sheet, "Field.actualFinish")));

			assertEquals(0L, task.getActualFinish());
			assertFalse(project.getUndoController().canUndo());
		});
	}

	/** Fill copies both actuals to a task planned later, also with the finish column left of the start column. */
	@ParameterizedTest
	@CsvSource({ "false", "true" })
	void fillDownCopiesTheActualPair(boolean finishFirst) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Project project = project(START);
			NormalTask source = planned(project);
			NormalTask target = planned(project);
			source.setActualStart(at("2030-04-01T08:00:00Z"));
			project.recalculate();
			source.setActualFinish(at("2030-04-03T17:00:00Z"));
			project.recalculate();
			SpreadSheet sheet = sheet(project);
			int column = arrange(sheet, finishFirst);
			sheet.setRowSelectionInterval(0, 1);
			sheet.setColumnSelectionInterval(column, column + 1);

			sheet.fillDownSelection();
			project.recalculate();

			assertEquals("2030-04-01", day(target.getActualStart()));
			assertEquals("2030-04-01", day(target.getStart()));
			assertEquals("2030-04-03", day(target.getActualFinish()));
			assertEquals(3L * 8L * 3_600_000L, target.getDurationMillis());
		});
	}

	/** Moves the two actual columns into the wanted order, next to each other; returns the left one. */
	private static int arrange(SpreadSheet sheet, boolean finishFirst) {
		String left = finishFirst ? "Field.actualFinish" : "Field.actualStart";
		String right = finishFirst ? "Field.actualStart" : "Field.actualFinish";
		int from = column(sheet, right);
		int after = column(sheet, left);
		sheet.moveColumn(from, from < after ? after : after + 1);
		return column(sheet, left);
	}

	private static String pair(String start, String finish, boolean finishFirst) {
		return finishFirst ? text(finish, 17) + "\t" + text(start, 8) : text(start, 8) + "\t" + text(finish, 17);
	}

	private static String text(String day, int hour) {
		return EditOption.getInstance().getShortDateFormat()
			.format(new Date(at(day + "T" + (hour < 10 ? "0" + hour : hour) + ":00:00Z")));
	}

	private static String day(long millis) {
		return Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString();
	}

	private static long at(String instant) {
		return Instant.parse(instant).toEpochMilli();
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
