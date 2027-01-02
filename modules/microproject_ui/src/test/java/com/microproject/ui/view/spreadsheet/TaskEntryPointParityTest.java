/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.configuration.FieldDictionary;
import com.microproject.datatype.Duration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldConverter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.filtering.ColumnValueFilter;
import com.microproject.node.transform.sorting.TaskSortSpec;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.FillCommand.FillDirection;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.FullWidthInput;
import com.microproject.view.configuration.SpreadSheetCategories;

/**
 * Issue #2095: one typed text must be stored as the same value whichever entry point it goes in through, and
 * the value must land in the task that was chosen before the operation, whatever the sheet's sort, filter and
 * column order. The entry points are the task sheet cell ({@link SpreadSheetModel#setValueAt}), the dialog
 * conversion ({@link FieldConverter#convert} then {@link Field#setValue}), paste, fill and replace.
 *
 * <p>Fill copies a cell's value, so its source cell is first typed through the sheet cell. Replace only
 * rewrites text cells, so every cell stands in as a text placeholder that the replacement overwrites; both
 * therefore compare the write path of the real sheet rather than a separate text parser.</p>
 */
class TaskEntryPointParityTest {
	private enum Entry { CELL, DIALOG, PASTE, FILL, REPLACE }

	private static final String PLACEHOLDER = "§";
	private static final List<String> FIELD_IDS = List.of("Field.start", "Field.finish", "Field.duration",
		"Field.remainingDuration", "Field.percentComplete", "Field.name");

	private static final Map<String, List<String>> INPUTS = Map.of(
		"Field.start", List.of("2026/12/14", "2026-12-14", "12/14", "２０２６/１２/１４"),
		"Field.finish", List.of("2026/12/18", "2026-12-18", "12/18", "２０２６/１２/１８"),
		"Field.duration", List.of("3d", "3 days", "3", "1w"),
		"Field.remainingDuration", List.of("2d", "2 days", "2", "1w"),
		"Field.percentComplete", List.of("50", "50%", "５０", "12.5"),
		"Field.name", List.of("Alpha", "Zeta task", "日本語", "Alpha 2"));

	/** How the sheet is arranged while the value goes in. */
	private enum View {
		PLAIN(false, false, false), SORTED(true, false, false), FILTERED(false, true, false),
		REORDERED(false, false, true), ALL(true, true, true);

		final boolean sorted;
		final boolean filtered;
		final boolean reordered;

		View(boolean sorted, boolean filtered, boolean reordered) {
			this.sorted = sorted;
			this.filtered = filtered;
			this.reordered = reordered;
		}
	}

	/** What one entry point left behind: every task's stored values, and which tasks it was aimed at. */
	private record Outcome(List<List<Object>> tasks, int chosen, int fillSource, List<Object> chosenBefore) { }

	private record Fixture(Project project, SpreadSheet sheet, List<NormalTask> tasks) { }

	private static NormalTask createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

	private static Field field(String id) {
		return FieldDictionary.getInstance().getFieldFromId(id);
	}

	/** Four tasks A, B, C and Hidden; the filter shows A, B, C and the name this test types. */
	private static Fixture createFixture(View view, String sheetId, String typedName) {
		return createFixture(view, sheetId, typedName, null);
	}

	private static Fixture createFixture(View view, String sheetId, String typedName, java.time.LocalDateTime projectStart) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("entry-parity", undo), undo);
		project.initialize(false, false);
		if (projectStart != null) {
			long start = projectStart.toInstant(java.time.ZoneOffset.UTC).toEpochMilli();
			project.setStart(start);
			project.setStartConstraint(start);
		}
		NormalTask a = createTask(project, "A");
		NormalTask b = createTask(project, "B");
		NormalTask c = createTask(project, "C");
		NormalTask hidden = createTask(project, "Hidden");
		Field nameField = field("Field.name");
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "entry-parity-" + view,
			transformer -> {
				ViewTransformer transform = (ViewTransformer) transformer;
				if (view.sorted)
					transform.setTaskSortSpec(new TaskSortSpec(List.of(new TaskSortSpec.Key("Sorter.Name", false)), true));
				if (view.filtered) {
					ColumnValueFilter filter = new ColumnValueFilter(nameField);
					List<String> accepted = new ArrayList<>(List.of("A", "B", "C"));
					accepted.add(typedName.trim());
					filter.setAcceptedValues(accepted, false, false);
					transform.setColumnFilter(filter);
				}
			});
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
			sheetId, true);
		cache.update();
		if (view.reordered) {
			int last = sheet.getColumnCount() - 1;
			for (int k = 1; k < last; k++)
				sheet.moveColumn(last, k);
		}
		return new Fixture(project, sheet, List.of(a, b, c, hidden));
	}

	@org.junit.jupiter.api.Test void pastingYearlessStartUsesThePrecedingVisibleTask() throws Exception {
		run(() -> {
			Fixture f = createFixture(View.PLAIN, sheetFor("Field.start"), "");
			NormalTask a = f.tasks().get(0), b = f.tasks().get(1);
			a.setStart(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
			f.project().recalculate();
			int row = viewRowOf(f, b), column = viewColumnOf(f, field("Field.start"));
			f.sheet().changeSelection(row, column, false, false);
			f.sheet().setColumnSelectionInterval(0, f.sheet().getColumnCount() - 1);
			assertTrue(f.sheet().getSelection().isActiveCell(row, column));
			assertTrue(NodeListTransferable.pasteString("6/6", f.sheet()));
			assertEquals("2030-06-03T08:00:00Z", java.time.Instant.ofEpochMilli(a.getStart()).toString());
			assertEquals(java.time.LocalDate.of(2030,6,6), java.time.Instant.ofEpochMilli(b.getStart())
				.atZone(com.microproject.util.DateTime.calendarInstance().getTimeZone().toZoneId()).toLocalDate());
		});
	}

	@org.junit.jupiter.api.Test void mixedDatePasteBindsReferencesBeforeItsFirstWrite() throws Exception {
		run(() -> {
			Fixture f = createFixture(View.PLAIN, sheetFor("Field.start"), "");
			NormalTask a = f.tasks().get(0), b = f.tasks().get(1);
			a.setStart(java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
			f.project().recalculate();
			int row = viewRowOf(f, a), column = viewColumnOf(f, field("Field.start"));
			assertTrue(NodeListTransferable.pasteString("2031/6/3\n６／６", f.sheet(), row, column));
			var zone = com.microproject.util.DateTime.calendarInstance().getTimeZone().toZoneId();
			assertEquals(java.time.LocalDate.of(2031,6,3), java.time.Instant.ofEpochMilli(a.getStart()).atZone(zone).toLocalDate());
			assertEquals(java.time.LocalDate.of(2030,6,6), java.time.Instant.ofEpochMilli(b.getStart()).atZone(zone).toLocalDate());
		});
	}

	private static int viewRowOf(Fixture fixture, NormalTask task) {
		SpreadSheet sheet = fixture.sheet();
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int row = 0; row < sheet.getRowCount(); row++) {
			Node node = model.getNodeForDisplayRow(sheet.convertRowIndexToModel(row));
			if (node != null && node.getImpl() == task)
				return row;
		}
		return -1;
	}

	private static int viewColumnOf(Fixture fixture, Field field) {
		SpreadSheetModel model = (SpreadSheetModel) fixture.sheet().getModel();
		int modelColumn = model.getModelColumnForField(field);
		assertTrue(modelColumn > 0, "the task sheet must show " + field.getId());
		return fixture.sheet().convertColumnIndexToView(modelColumn);
	}

	/** The built-in task sheet that shows the field. */
	private static String sheetFor(String fieldId) {
		return "Field.remainingDuration".equals(fieldId) || "Field.percentComplete".equals(fieldId)
			? "Spreadsheet.Task.tracking" : "Spreadsheet.Task.entry";
	}

	/** The context the task information dialog writes with: the task sheet's schedule rules apply. */
	private static FieldContext dialogContext() {
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		return context;
	}

	/**
	 * What the task information dialog hands to {@link Field#setValue}: a percent spinner parses its text with the
	 * field's format; every other text goes through {@link FieldConverter}.
	 */
	private static Object dialogValue(Field field, String text) throws Exception {
		if (field.isPercent())
			return field.getFormat().parseObject(FullWidthInput.normalize(text));
		return FieldConverter.convert(text, field.getDisplayType(), null);
	}

	/** A comparable copy of every value this test types, for one task. */
	private static List<Object> stored(NormalTask task) {
		List<Object> values = new ArrayList<>();
		for (String id : FIELD_IDS) {
			Object value = field(id).getValue(task);
			if (value instanceof Date date)
				values.add("date:" + date.getTime());
			else if (value instanceof Duration duration)
				values.add("duration:" + duration.getEncodedMillis());
			else
				values.add(value);
		}
		return values;
	}

	private static void run(Runnable action) throws Exception {
		SwingUtilities.invokeAndWait(action);
	}

	/** Types the text into the task shown at view row 1 through one entry point; returns every task's stored values. */
	private static Outcome enter(Entry entry, View view, String fieldId, String text) throws Exception {
		return enter(entry, view, fieldId, text, null);
	}

	private static Outcome enter(Entry entry, View view, String fieldId, String text, java.time.LocalDateTime projectStart)
			throws Exception {
		var setup = new AtomicReference<Fixture>();
		boolean alignYearlessReference = ("Field.start".equals(fieldId) || "Field.finish".equals(fieldId))
			&& com.microproject.util.YearlessDateInputParser.needsReferenceDate(text);
		// Only the yearless parity cases compare a no-reference entry point with
		// paste's intentional preceding-row reference. Give their tasks the same
		// civil year on a normal workday, without changing other fixtures.
		var start = projectStart != null || !alignYearlessReference ? projectStart : firstMondayOfJune().atTime(8, 0);
		run(() -> setup.set(createFixture(view, sheetFor(fieldId), fieldId.equals("Field.name") ? text : "", start)));
		Fixture fixture = setup.get();
		if (projectStart != null) run(fixture.project()::recalculate);
		Field field = field(fieldId);
		var failure = new AtomicReference<Throwable>();
		var chosenIndex = new AtomicReference<Integer>();
		var sourceIndex = new AtomicReference<Integer>();
		var before = new AtomicReference<List<Object>>();
		run(() -> {
			try {
				SpreadSheet sheet = fixture.sheet();
				SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
				// the task chosen before the operation is the one shown at view row 1
				NormalTask task = (NormalTask) model.getNodeForDisplayRow(sheet.convertRowIndexToModel(1)).getImpl();
				chosenIndex.set(fixture.tasks().indexOf(task));
				before.set(stored(task));
				sourceIndex.set(fixture.tasks().indexOf(model.getNodeForDisplayRow(sheet.convertRowIndexToModel(0)).getImpl()));
				int column = viewColumnOf(fixture, field);
				switch (entry) {
				case CELL -> model.setValueAt(text, sheet.convertRowIndexToModel(viewRowOf(fixture, task)),
					sheet.convertColumnIndexToModel(column));
				case DIALOG -> field.setValue(task, fixture.project(), dialogValue(field, text), dialogContext());
				case PASTE -> NodeListTransferable.pasteString(text, sheet, viewRowOf(fixture, task), column);
				case FILL -> {
					NormalTask source = (NormalTask) model.getNodeForDisplayRow(sheet.convertRowIndexToModel(0)).getImpl();
					model.setValueAt(text, sheet.convertRowIndexToModel(viewRowOf(fixture, source)),
						sheet.convertColumnIndexToModel(column));
					int sourceRow = viewRowOf(fixture, source);
					int targetRow = viewRowOf(fixture, task);
					sheet.clearSelection();
					sheet.addRowSelectionInterval(Math.min(sourceRow, targetRow), Math.min(sourceRow, targetRow));
					sheet.addRowSelectionInterval(Math.max(sourceRow, targetRow), Math.max(sourceRow, targetRow));
					sheet.setColumnSelectionInterval(column, column);
					sheet.fillSelection(sourceRow < targetRow ? FillDirection.DOWN : FillDirection.UP);
				}
				case REPLACE -> {
					SheetCellAccess access = new PlaceholderCells(SheetCellResolver.of(sheet));
					int row = viewRowOf(fixture, task);
					ReplaceCellsCommand.execute(access, new ReplaceCellsCommand.Host() {
						@Override
						public boolean accepts(SheetCellResolver.Cell cell) {
							return cell.node().getImpl() == task;
						}
					}, field, row, row, sheet.getRowCount(), PLACEHOLDER, text, true);
				}
				}
			} catch (Throwable t) {
				failure.set(t);
			}
		});
		assertNull(failure.get(), () -> entry + " must not throw: " + failure.get());
		return new Outcome(fixture.tasks().stream().map(TaskEntryPointParityTest::stored).toList(), chosenIndex.get(),
			sourceIndex.get(), before.get());
	}

	private static java.time.LocalDate firstMondayOfJune() {
		return java.time.LocalDate.of(java.time.LocalDate.now().getYear(), 6, 1)
			.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY));
	}

	/** Reads every cell as the placeholder text, so the replace command has text to replace. */
	private static final class PlaceholderCells implements SheetCellAccess {
		private final SheetCellResolver real;

		PlaceholderCells(SheetCellResolver real) {
			this.real = real;
		}

		@Override
		public SheetCellResolver.Cell resolve(int viewRow, int viewColumn) {
			return real.resolve(viewRow, viewColumn);
		}

		@Override
		public SheetCellResolver.Cell resolve(int viewRow, Field field) {
			return real.resolve(viewRow, field);
		}

		@Override
		public boolean isEditable(SheetCellResolver.Cell cell) {
			return real.isEditable(cell);
		}

		@Override
		public Object getValue(SheetCellResolver.Cell cell) {
			return PLACEHOLDER;
		}

		@Override
		public boolean setValueReportingErrors(SheetCellResolver.Cell cell, Object value) {
			return real.setValueReportingErrors(cell, value);
		}

		@Override
		public Exception takeWriteError() {
			return real.takeWriteError();
		}

		@Override
		public boolean applyAllOrNothing(java.util.function.BooleanSupplier changes) {
			return real.applyAllOrNothing(changes);
		}

		@Override
		public boolean setFillValue(SheetCellResolver.Cell cell, Object targetObject, Object value) {
			return real.setFillValue(cell, targetObject, value);
		}

		@Override
		public void validate(SheetCellResolver.Cell cell, Object value) {
			real.validate(cell, value);
		}

		@Override
		public void setValue(SheetCellResolver.Cell cell, Object value) {
			real.setValue(cell, value);
		}
	}

	static List<Arguments> cases() {
		List<Arguments> cases = new ArrayList<>();
		for (View view : View.values())
			for (String id : FIELD_IDS)
				for (String text : INPUTS.get(id))
					cases.add(Arguments.of(view, id, text));
		return cases;
	}

	/**
	 * Every entry point stores in the chosen task (the one shown at view row 1, whatever the sort puts there) what
	 * the sheet cell stores, and leaves every other task alone. Fill types its source (the task shown at view row
	 * 0) through the cell first, so that task is not compared for fill.
	 */
	@ParameterizedTest(name = "view={0}, field={1}, text={2}")
	@MethodSource("cases")
	void everyEntryPointStoresTheSameValueInTheChosenTask(View view, String fieldId, String text) throws Exception {
		Map<Entry, Outcome> results = new LinkedHashMap<>();
		for (Entry entry : Entry.values())
			results.put(entry, enter(entry, view, fieldId, text));
		Outcome viaCell = results.get(Entry.CELL);
		int chosen = viaCell.chosen();
		assertNotEquals(viaCell.chosenBefore(), viaCell.tasks().get(chosen), "the cell route must change the chosen task");
		for (Entry entry : Entry.values()) {
			Outcome via = results.get(entry);
			assertEquals(chosen, via.chosen(), entry + " must aim at the same task");
			for (int i = 0; i < via.tasks().size(); i++) {
				if (entry == Entry.CELL || entry == Entry.FILL && i == via.fillSource() && i != chosen)
					continue;
				String what = i == chosen ? "store what the sheet cell stores in the chosen task" : "leave task " + i + " alone";
				assertEquals(viaCell.tasks().get(i), via.tasks().get(i), entry + " must " + what);
			}
		}
	}

	/**
	 * #4106: with a project that starts at midnight, the start of a task is 08:00 before the edit already, so every
	 * entry point begins from the same date, and Undo and Redo restore it.
	 */
	@ParameterizedTest(name = "field={0}, text={1}")
	@org.junit.jupiter.params.provider.CsvSource({"Field.percentComplete, 50", "Field.duration, 3d", "Field.remainingDuration, 2d",
		"Field.name, Alpha"})
	void everyEntryPointStartsAtTheWorkingTimeAfterANonworkingProjectStart(String fieldId, String text) throws Exception {
		var midnight = firstMondayOfJune().atStartOfDay();
		String start = "date:" + midnight.plusHours(8).toInstant(java.time.ZoneOffset.UTC).toEpochMilli();
		List<Object> viaCell = null;
		for (Entry entry : Entry.values()) {
			Outcome via = enter(entry, View.PLAIN, fieldId, text, midnight);
			assertEquals(start, via.chosenBefore().getFirst(), entry + ": before the edit");
			List<Object> chosen = via.tasks().get(via.chosen());
			assertEquals(start, chosen.getFirst(), entry + ": after the edit");
			if (viaCell == null) viaCell = chosen;
			assertEquals(viaCell, chosen, entry + " must store what the sheet cell stores");
		}
	}

	@org.junit.jupiter.api.Test void undoAndRedoOfProgressKeepTheWorkingStartAfterANonworkingProjectStart() throws Exception {
		run(() -> {
			var midnight = firstMondayOfJune().atStartOfDay();
			long start = midnight.plusHours(8).toInstant(java.time.ZoneOffset.UTC).toEpochMilli();
			Fixture f = createFixture(View.PLAIN, sheetFor("Field.percentComplete"), "", midnight);
			f.project().recalculate();
			NormalTask task = f.tasks().get(1);
			List<Object> before = stored(task);
			((SpreadSheetModel) f.sheet().getModel()).setValueAt("50", f.sheet().convertRowIndexToModel(viewRowOf(f, task)),
				f.sheet().convertColumnIndexToModel(viewColumnOf(f, field("Field.percentComplete"))));
			List<Object> after = stored(task);
			assertNotEquals(before, after);
			assertEquals(start, task.getActualStart());
			f.project().getUndoController().undo();
			assertEquals(before, stored(task));
			assertEquals(start, task.getStart());
			f.project().getUndoController().redo();
			assertEquals(after, stored(task));
			assertEquals(start, task.getActualStart());
		});
	}
}
