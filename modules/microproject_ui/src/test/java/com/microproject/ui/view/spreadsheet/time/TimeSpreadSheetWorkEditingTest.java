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
package com.microproject.ui.view.spreadsheet.time;

import static com.microproject.view.configuration.SpreadSheetCategories.timeSpreadsheetCategory;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.MouseEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.Money;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.Field;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.SwingDispatchExtension;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;

/** Time-phased cells of the Task Usage and Resource Usage views read typed values like the sheet cells. */
@ExtendWith(SwingDispatchExtension.class)
class TimeSpreadSheetWorkEditingTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2030-03-04T00:00:00Z").toEpochMilli();

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void materialWorkIsAQuantity(boolean taskUsage) throws Exception {
		Fixture f = fixture(taskUsage, true, "Field.work", null);

		assertEquals(3L, millis(type(f, "3")));
	}

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void retypingTheShownMaterialTextKeepsTheValue(boolean taskUsage) throws Exception {
		Fixture f = fixture(taskUsage, true, "Field.work", null);
		long before = millis(value(f));

		assertEquals(before, millis(type(f, null)));
	}

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void bareWorkUsesTheProjectsWorkUnit(boolean taskUsage) throws Exception {
		Fixture f = fixture(taskUsage, false, "Field.work",
			new DurationDefaults(480.0D, 2400.0D, 20.0D, TimeUnit.DAYS, TimeUnit.DAYS));

		assertEquals(3L * 8L * HOUR, millis(type(f, "3")));
	}

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void bareWorkIsHoursWithTheDefaultUnit(boolean taskUsage) throws Exception {
		Fixture f = fixture(taskUsage, false, "Field.work", null);

		assertEquals(3L * HOUR, millis(type(f, "3")));
	}

	@Test
	void costCellsStayReadOnly() throws Exception {
		for (boolean taskUsage : new boolean[] { true, false })
			for (String id : List.of("Field.cost", "Field.actualCost"))
				assertFalse(fixture(taskUsage, false, id, null).editable, id);
	}


	/** #3712: direct working-period actuals have a named, exact schedule history, not scalar blank replay. */
	@ParameterizedTest(name = "task usage={0}, private exception calendar={1}")
	@CsvSource({ "true,false", "false,false", "true,true", "false,true" })
	void actualWorkHistoryKeepsTheAbsolutePeriodAndOriginalSchedule(boolean taskUsage, boolean privateCalendar) throws Exception {
		var f = actualFixture(taskUsage, privateCalendar);
		try {
			ActualState before = actualState(f);
			var calendar = (com.microproject.model.calendar.WorkingCalendar) f.assignment().getEffectiveWorkCalendar();
			var originalRules = calendar.copyForBaselineSnapshot();
			var undo = f.project().getUndoController();
			String name = com.microproject.i18n.Messages.getString("Field.actualWork");
			type(findPeriod(f), "1h");
			ActualState after = actualState(f);
			assertEquals(HOUR, after.periodActual());
			assertEquals(HOUR, after.actual());
			assertTrue(undo.canUndo());
			var acceptedHistory = undo.getUndoNames(5);
			assertTrue(f.project().needsSaving());
			SwingUtilities.invokeAndWait(() -> {
				// Merely reading another date changes the live table FieldContext.
				var table = (TimeSpreadSheetModel) f.sheet().getModel();
				int alternate = f.column() + 1 < table.getColumnCount() ? f.column() + 1 : f.column() - 1;
				table.getValueAt(f.row(), alternate);
				// Saving the accepted work makes the next Undo a new unsaved change.
				f.project().markSaved();
				assertFalse(f.project().needsSaving());
				undo.undo();
			});
			assertEquals(before, actualState(f));
			assertEquals(List.of(name), acceptedHistory);
			assertTrue(f.project().needsSaving(), "undo after saving changes the saved document");
			assertEquals(List.of(name), undo.getRedoNames(5));
			assertTrue(originalRules.hasSameDefinition(calendar.copyForBaselineSnapshot()), "history did not rewrite a calendar");
			if (privateCalendar) org.junit.jupiter.api.Assertions.assertSame(calendar, f.assignment().getEffectiveWorkCalendar());
			SwingUtilities.invokeAndWait(undo::redo);
			assertEquals(after, actualState(f));
			assertEquals(List.of(name), undo.getUndoNames(5));
			assertTrue(originalRules.hasSameDefinition(calendar.copyForBaselineSnapshot()));
			if (privateCalendar) org.junit.jupiter.api.Assertions.assertSame(calendar, f.assignment().getEffectiveWorkCalendar());

			SwingUtilities.invokeAndWait(f.project()::markSaved);
			long revision = f.project().getMutationState().revision();
			var history = undo.getUndoNames(5);
			type(findPeriod(f), "1h");
			assertEquals(after, actualState(f));
			assertEquals(revision, f.project().getMutationState().revision(), "unchanged period is not a new model revision");
			assertEquals(history, undo.getUndoNames(5), "unchanged period is not another Undo step");
			assertFalse(f.project().needsSaving());
		} finally {
			SwingUtilities.invokeAndWait(f.sheet()::cleanUp);
			f.project().dispose();
		}
	}

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void actualWorkHistoryDoesNotOverwriteANewerCalendarRule(boolean taskUsage) throws Exception {
		var f = actualFixture(taskUsage, true);
		try {
			type(findPeriod(f), "1h");
			var accepted = actualState(f);
			var calendar = (com.microproject.model.calendar.WorkingCalendar) f.assignment().getEffectiveWorkCalendar();
			var previousRules = calendar.copyForBaselineSnapshot();
			SwingUtilities.invokeAndWait(() -> {
				long laterSaturday = MONDAY + 5 * 24 * HOUR + 8 * HOUR;
				calendar.addCalendarTime(laterSaturday, laterSaturday + 24 * HOUR);
			});
			var newerRules = calendar.copyForBaselineSnapshot();
			assertFalse(previousRules.hasSameDefinition(newerRules), "fixture changed a real calendar rule");
			SwingUtilities.invokeAndWait(f.project().getUndoController()::undo);
			assertEquals(accepted, actualState(f), "leave the affected task's newer calendar/profile intact");
			assertTrue(newerRules.hasSameDefinition(calendar.copyForBaselineSnapshot()));
			org.junit.jupiter.api.Assertions.assertSame(calendar, f.assignment().getEffectiveWorkCalendar());
		} finally {
			SwingUtilities.invokeAndWait(f.sheet()::cleanUp);
			f.project().dispose();
		}
	}

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void actualWorkHistoryDoesNotOverwriteANewerEstimatedFlag(boolean taskUsage) throws Exception {
		var f = actualFixture(taskUsage, false);
		try {
			type(findPeriod(f), "1h");
			var accepted = actualState(f);
			var task = (NormalTask) f.assignment().getTask();
			boolean estimate = !task.isEstimated();
			SwingUtilities.invokeAndWait(() -> task.setEstimated(estimate));
			assertEquals(estimate, task.isEstimated());
			SwingUtilities.invokeAndWait(f.project().getUndoController()::undo);
			assertEquals(estimate, task.isEstimated(), "newer authored estimate must not be restored from older history");
			assertEquals(accepted, actualState(f));
		} finally {
			SwingUtilities.invokeAndWait(f.sheet()::cleanUp);
			f.project().dispose();
		}
	}

	/** Save through the same LocalSession native writer used by File > Save, not a simulated dirty flag. */
	@ParameterizedTest(name = "task usage={0}, negative local IDs={1}")
	@CsvSource({ "true,false", "false,false", "true,true", "false,true" })
	void actualWorkHistorySurvivesRealMpoSave(boolean taskUsage, boolean negativeIds,
			@org.junit.jupiter.api.io.TempDir java.nio.file.Path folder) throws Exception {
		try (var identity = new NativeUsageSaveIdentity(negativeIds)) {
			verifyActualWorkHistorySurvivesRealMpoSave(taskUsage, negativeIds, folder);
		}
	}

	private void verifyActualWorkHistorySurvivesRealMpoSave(boolean taskUsage, boolean negativeIds,
			java.nio.file.Path folder) throws Exception {
		var f = actualFixture(taskUsage, false);
		try {
			SwingUtilities.invokeAndWait(() -> {
				f.assignment().getTask().setName("Actual work save history task");
				f.assignment().getResource().setName("Actual work save history resource");
				f.project().markSaved();
				f.project().getUndoController().clear();
			});
			ActualState before = actualState(f);
			type(findPeriod(f), "1h");
			ActualState accepted = actualState(f);
			assertEquals(HOUR, accepted.periodActual());
			assertEquals(HOUR, accepted.actual());
			var undo = f.project().getUndoController();
			var history = undo.getUndoNames(5);
			assertEquals(List.of(com.microproject.i18n.Messages.getString("Field.actualWork")), history);
			assertTrue(f.project().needsSaving());
			var file = folder.resolve("accepted.mpo");
			long sourceTaskId = f.assignment().getTask().getUniqueId();
			long sourceResourceId = f.assignment().getResource().getUniqueId();
			assertEquals(negativeIds, sourceTaskId < 0, "local task ID generator");
			assertEquals(negativeIds, sourceResourceId < 0, "local resource ID generator");
			var exportedResource = com.microproject.exchange.serialize.MPXConverter.exportedResourceIdentities(f.project()).get(sourceResourceId);
			org.junit.jupiter.api.Assertions.assertNotNull(exportedResource, "resource must have an export UID");
			assertTrue(exportedResource > 0, "serialized resource UID");
			saveNativeProject(f.project(), file);
			assertEquals(file.toString(), f.project().getFileName());
			assertFalse(f.project().needsSaving());
			assertEquals(history, undo.getUndoNames(5));
			byte[] saved = java.nio.file.Files.readAllBytes(file);
			assertTrue(saved.length > 0);
			Project reopened;
			try (var input = java.nio.file.Files.newInputStream(file)) {
				reopened = new com.microproject.exchange.MpoFileImporter().loadProject(input);
			}
			try {
				org.junit.jupiter.api.Assertions.assertNotSame(f.project(), reopened);
				long taskId = NativeUsageSaveIdentity.savedTaskUid(file, sourceTaskId, exportedResource);
				long resourceId = exportedResource;
				if (negativeIds) {
					assertTrue(taskId != sourceTaskId && resourceId != sourceResourceId,
						"negative local IDs are remapped to positive file identities");
				}
				var reloadedTask = (NormalTask) reopened.getTaskList().stream().filter(t -> t.getUniqueId() == taskId).findFirst().orElseThrow();
				assertEquals(f.assignment().getTask().getName(), reloadedTask.getName());
				// MSPDI exports a per-file assignment UID; the persisted task/resource pair owns this single assignment.
				var reloadedAssignments = reloadedTask.getAssignments().stream().map(a -> (Assignment) a)
					.filter(a -> a.getResource().getUniqueId() == resourceId).toList();
				assertEquals(1, reloadedAssignments.size());
				var reloadedAssignment = reloadedAssignments.getFirst();
				assertEquals(f.assignment().getResource().getName(), reloadedAssignment.getResource().getName());
				assertEquals(accepted, actualState(reloadedAssignment, f.start(), f.end()));
			} finally { reopened.dispose(); }
			SwingUtilities.invokeAndWait(undo::undo);
			assertEquals(before, actualState(f));
			assertTrue(f.project().needsSaving(), "Undo after a committed disk save creates unsaved changes");
			assertEquals(history, undo.getRedoNames(5));
			org.junit.jupiter.api.Assertions.assertArrayEquals(saved, java.nio.file.Files.readAllBytes(file),
				"Undo must not silently change the saved file");
			SwingUtilities.invokeAndWait(undo::redo);
			assertEquals(accepted, actualState(f));
		} finally {
			SwingUtilities.invokeAndWait(f.sheet()::cleanUp);
			f.project().dispose();
		}
	}

	private static void saveNativeProject(Project project, java.nio.file.Path file) throws Exception {
		var local = new com.microproject.session.LocalSession();
		local.setJobQueue(new com.microproject.job.JobQueue("actual work native save", false));
		var completed = new java.util.concurrent.CountDownLatch(1);
		var terminal = new java.util.concurrent.CountDownLatch(1);
		var callback = new java.util.concurrent.atomic.AtomicBoolean();
		var options = new com.microproject.session.SaveOptions();
		options.setLocal(true);
		options.setSaveAs(true);
		options.setFileName(file.toString());
		options.setImporter(com.microproject.session.LocalSession.MPO_PROJECT_IMPORTER);
		options.setPostSaving(value -> {
			callback.set(value == project && SwingUtilities.isEventDispatchThread() && java.nio.file.Files.isRegularFile(file));
			completed.countDown();
		});
		var job = local.getSaveProjectJob(List.of(project), options);
		job.addCompletionRunnable(terminal::countDown);
		job.execute();
		long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(15);
		assertTrue(completed.await(15, java.util.concurrent.TimeUnit.SECONDS), "native save did not report completion");
		assertTrue(terminal.await(Math.max(0L, deadline - System.nanoTime()), java.util.concurrent.TimeUnit.NANOSECONDS));
		assertTrue(callback.get(), "saved bytes were present before the EDT completion");
	}

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void actualWorkHistoryCannotMutateANewerReadOnlyOwner(boolean taskUsage) throws Exception {
		var f = actualFixture(taskUsage, false);
		try {
			type(findPeriod(f), "1h");
			var accepted = actualState(f);
			var undo = f.project().getUndoController();
			SwingUtilities.invokeAndWait(() -> f.project().setReadOnly(true));
			assertTrue(f.assignment().getTask().isReadOnly());
			assertTrue(undo.canUndo(), "fixture has the previously admitted history");
			SwingUtilities.invokeAndWait(undo::undo);
			assertEquals(accepted, actualState(f), "read-only owner is never overwritten by earlier history");
			assertTrue(f.project().isReadOnly());
		} finally {
			SwingUtilities.invokeAndWait(() -> { f.project().setReadOnly(false); f.sheet().cleanUp(); });
			f.project().dispose();
		}
	}

	@Test
	void actualWorkUndoStaysInItsExactDocument() throws Exception {
		var a = actualFixture(true, false);
		var b = actualFixture(false, false);
		try {
			ActualState originalA = actualState(a);
			type(findPeriod(a), "1h");
			type(findPeriod(b), "2h");
			ActualState acceptedB = actualState(b);
			assertEquals(2 * HOUR, acceptedB.periodActual());
			var historyB = b.project().getUndoController().getUndoNames(5);
			long revisionB = b.project().getMutationState().revision();
			SwingUtilities.invokeAndWait(a.project().getUndoController()::undo);
			assertEquals(originalA, actualState(a));
			assertEquals(acceptedB, actualState(b));
			assertEquals(historyB, b.project().getUndoController().getUndoNames(5));
			assertEquals(revisionB, b.project().getMutationState().revision());
		} finally {
			SwingUtilities.invokeAndWait(() -> { a.sheet().cleanUp(); b.sheet().cleanUp(); });
			a.project().dispose();
			b.project().dispose();
		}
	}

	@ParameterizedTest(name = "task usage={0}")
	@CsvSource({ "true", "false" })
	void failedWorkingPeriodCalculationDoesNotPostAHistoryReceipt(boolean taskUsage) throws Exception {
		var f = actualFixture(taskUsage, false);
		var original = f.project().getSchedulingAlgorithm();
		try {
			ActualState before = actualState(f);
			long revision = f.project().getMutationState().revision();
			SwingUtilities.invokeAndWait(() -> {
				var failing = (com.microproject.schedule.criticalpath.SchedulingAlgorithm)
					java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
						new Class<?>[]{com.microproject.schedule.criticalpath.SchedulingAlgorithm.class}, (proxy, method, args) -> {
							if (method.getName().equals("objectChanged") || method.getName().equals("scheduleChanged"))
								throw new IllegalStateException("bounded calculation failure");
							if (method.getName().equals("equals")) return proxy == args[0];
							try { return method.invoke(original, args); }
							catch (java.lang.reflect.InvocationTargetException failure) { throw failure.getCause(); }
						});
				f.project().setSchedulingAlgorithm(failing);
			});
			org.junit.jupiter.api.Assertions.assertThrows(java.lang.reflect.InvocationTargetException.class,
				() -> type(findPeriod(f), "1h"));
			SwingUtilities.invokeAndWait(() -> f.project().setSchedulingAlgorithm(original));
			assertEquals(before, actualState(f));
			assertEquals(revision, f.project().getMutationState().revision());
			assertFalse(f.project().needsSaving());
			assertFalse(f.project().getUndoController().canUndo());
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				f.project().setSchedulingAlgorithm(original);
				f.sheet().cleanUp();
			});
			f.project().dispose();
		}
	}

	private static ActualFixture actualFixture(boolean taskUsage, boolean privateCalendar) throws Exception {
		Fixture original = fixture(taskUsage, false, "Field.actualWork", null);
		ActualFixture[] result = new ActualFixture[1];
		SwingUtilities.invokeAndWait(() -> {
			Project project = original.sheet().getProject();
			var model = (TimeSpreadSheetModel) original.sheet().getModel();
			Assignment assignment = (Assignment) model.getNode(original.row()).getNode().getImpl();
			if (privateCalendar) {
				long saturday = MONDAY - 2 * 24 * HOUR + 8 * HOUR;
				assignment.addCalendarTime(saturday, saturday + 24 * HOUR);
				project.recalculate();
				model.getCache().update();
				original.sheet().createDefaultColumnsFromModel();
			}
			project.markSaved();
			project.getUndoController().clear();
			for (int column = 1; column < model.getColumnCount(); column++) {
				var interval = model.timeIntervals.get(column - 1);
				long start = assignment.getEffectiveWorkCalendar().adjustInsideCalendar(interval.getStart(), false);
				long end = assignment.getEffectiveWorkCalendar().adjustInsideCalendar(interval.getEnd(), true);
				if (end <= start || start < assignment.getStart() || start >= assignment.getEnd()) continue;
				assertTrue(model.isCellEditable(original.row(), column));
				result[0] = new ActualFixture(original.sheet(), assignment, original.row(), column,
					interval.getStart(), interval.getEnd(), project);
				return;
			}
			throw new AssertionError("no editable working period");
		});
		return result[0];
	}

	private static Fixture findPeriod(ActualFixture actual) throws Exception {
		Fixture[] result = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> {
			var model = (TimeSpreadSheetModel) actual.sheet().getModel();
			for (int column = 1; column < model.getColumnCount(); column++) {
				var interval = model.timeIntervals.get(column - 1);
				if (interval.getStart() == actual.start() && interval.getEnd() == actual.end()) {
					assertTrue(model.getNode(actual.row()).getNode().getImpl() == actual.assignment());
					result[0] = new Fixture(actual.sheet(), actual.row(), column, model.isCellEditable(actual.row(), column));
					return;
				}
			}
			throw new AssertionError("the original absolute interval disappeared");
		});
		return result[0];
	}

	private static ActualState actualState(ActualFixture f) throws Exception {
		return actualState(f.assignment(), f.start(), f.end());
	}

	private static ActualState actualState(Assignment assignment, long start, long end) throws Exception {
		ActualState[] result = new ActualState[1];
		SwingUtilities.invokeAndWait(() -> {
			var period = new com.microproject.field.FieldContext();
			period.setInterval(new com.microproject.model.time.ImmutableInterval(start, end));
			var task = (NormalTask) assignment.getTask();
			result[0] = new ActualState(task.getStart(), task.getEnd(), task.getActualStart(), task.getStop(),
				task.getDurationMillis(), task.getWork(null), task.getRemainingWork(null),
				assignment.getStart(), assignment.getEnd(), assignment.getStop(), assignment.getActualWork(null),
				assignment.getWork(null), assignment.getRemainingWork(null), assignment.getActualWork(period),
				assignment.storedWorkContour());
		});
		return result[0];
	}

	private record ActualFixture(TimeSpreadSheet sheet, Assignment assignment, int row, int column,
			long start, long end, Project project) { }
	private record ActualState(long taskStart, long taskFinish, long taskActualStart, long taskStop,
			long taskDuration, long taskWork, long taskRemaining, long assignmentStart, long assignmentFinish,
			long assignmentStop, long actual, long work, long remaining, long periodActual,
			com.microproject.model.assignment.BaselineAssignmentProfile.Contour contour) { }

	private static long millis(Object value) {
		return value == null ? 0L : Duration.millis(((Duration) value).getEncodedMillis());
	}

	private static Object value(Fixture f) throws Exception {
		final Object[] result = new Object[1];
		SwingUtilities.invokeAndWait(() -> result[0] = f.sheet.getModel().getValueAt(f.row, f.column));
		return result[0];
	}

	/** Types into the real cell editor; a null text retypes what the editor already shows. */
	private static Object type(Fixture f, String text) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(f.sheet.editCellAt(f.row, f.sheet.convertColumnIndexToView(f.column), new MouseEvent(f.sheet, MouseEvent.MOUSE_CLICKED,
				System.currentTimeMillis(), 0, 0, 0, 2, false)), "editable");
			JTextField editor = (JTextField) f.sheet.getEditorComponent();
			String typed = text == null ? editor.getText() : text;
			editor.setText("");
			editor.setText(typed);
			assertTrue(f.sheet.getCellEditor().stopCellEditing());
		});
		return value(f);
	}

	private static Fixture fixture(boolean taskUsage, boolean material, String fieldId, DurationDefaults defaults)
			throws Exception {
		final Fixture[] result = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var pool = ResourcePool.createRourcePool("usage edit", undo);
			var project = Project.createProject(pool, undo);
			project.initialize(false, false);
			if (defaults != null)
				project.setDurationDefaults(defaults);
			project.setStart(MONDAY + 8 * HOUR);
			project.setStartConstraint(MONDAY + 8 * HOUR);
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setDuration(16 * HOUR);
			Resource resource = pool.createScriptedResource();
			if (material)
				resource.setResourceTypeKind(ResourceType.Kind.MATERIAL);
			Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L,
				project);
			if (material)
				assignment.setWork(16L, null);
			project.recalculate();
			var reference = taskUsage ? NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel())
				: NodeModelCacheFactory.createResourceNodeModelCache(pool, project.getResourceModel());
			NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference,
				taskUsage ? "TaskUsageDetail" : "ResourceUsageDetail", null);
			cache.update();
			var sheet = new TimeSpreadSheet(project);
			sheet.setSpreadSheetCategory(timeSpreadsheetCategory);
			sheet.setCache(cache, new ArrayList<>(List.of(Configuration.getFieldFromId(fieldId))),
				SpreadSheetFieldArray.getConfiguredFromId(timeSpreadsheetCategory, "Spreadsheet.TaskUsage.default").getCellStyle(), null);
			sheet.setCoord(new CoordinatesConverter(project));
			sheet.createDefaultColumnsFromModel();
			var model = (TimeSpreadSheetModel) sheet.getModel();
			for (int row = 0; row < model.getRowCount(); row++) {
				if (model.getNode(row).getNode().getImpl() != assignment)
					continue;
				for (int column = 1; column < model.getColumnCount(); column++) {
					Object value = model.getValueAt(row, column);
					boolean filled = value instanceof Duration duration ? Duration.millis(duration.getEncodedMillis()) != 0L
						: value instanceof Money money ? money.doubleValue() != 0D
						: value instanceof Number number && number.doubleValue() != 0D;
					if (filled) {
						result[0] = new Fixture(sheet, row, column, model.isCellEditable(row, column));
						return;
					}
				}
				result[0] = new Fixture(sheet, row, 1, model.isCellEditable(row, 1));
				return;
			}
			throw new AssertionError("no assignment row");
		});
		return result[0];
	}

	private record Fixture(TimeSpreadSheet sheet, int row, int column, boolean editable) {
	}
}
