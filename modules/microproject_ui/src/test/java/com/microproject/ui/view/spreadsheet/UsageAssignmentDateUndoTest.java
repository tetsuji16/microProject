/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.stream.IntStream;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.time.ImmutableInterval;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.ConstraintType;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** #4118: Undo of a date in an assignment row of a usage sheet brings back the whole plan, and Redo the entry. */
class UsageAssignmentDateUndoTest {
	private static final long HOUR = 3_600_000L, DAY = 24 * HOUR;
	private static final long MON = Instant.parse("2030-03-04T00:00:00Z").toEpochMilli();

	@ParameterizedTest
	@CsvSource({ "actualStart, 0", "actualStart, 2", "actualFinish, 0", "actualFinish, 2", "start, 0", "start, 2" })
	void undoAndRedoRestorePlanActualsAndSavedFile(String field, int actualHours) throws Exception {
		onEventThread(() -> {
			for (boolean byResource : new boolean[] { false, true })
				for (int startHour : new int[] { 8, 9 })
					try (Plan plan = new Plan(startHour, actualHours); Sheet sheet = new Sheet(plan, byResource)) {
						List<Object> before = plan.state();
						sheet.enter(plan.edited, field, dateFor(field));
						List<Object> entered = plan.state();
						assertNotEquals(before, entered);
						for (int pass = 0; pass < 2; pass++) {
							plan.undo.undo();
							assertEquals(before, plan.state());
							assertFalse(plan.undo.canUndo());
							assertTrue(plan.project.needsSaving());
							assertEquals(before, plan.reopened());
							plan.undo.redo();
							assertEquals(entered, plan.state());
							assertFalse(plan.undo.canRedo());
							assertTrue(plan.project.needsSaving());
						}
						assertEquals(entered, plan.reopened());
					}
		});
	}

	/** Each step is undone to the state that the step before it left, whatever route the steps took. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void otherStepsBeforeAndAfterTheEntryKeepTheirOwnUndo(boolean byResource) throws Exception {
		onEventThread(() -> {
			try (Plan plan = new Plan(8, 0); Sheet sheet = new Sheet(plan, byResource)) {
				List<List<Object>> states = new ArrayList<>(List.of(plan.state()));
				NodeModel tasks = plan.project.getTaskModel();
				tasks.setFieldValue(field("percentComplete"), tasks.search(plan.task), this, "25%", null, NodeModel.NORMAL);
				states.add(plan.state());
				sheet.enter(plan.other, "actualStart", new Date(MON + 14 * HOUR));
				states.add(plan.state());
				sheet.enter(plan.edited, "actualStart", dateFor("actualStart"));
				states.add(plan.state());
				tasks.setFieldValue(field("work"), tasks.search(plan.last), this, "4h", null, NodeModel.NORMAL);
				states.add(plan.state());
				for (int step = states.size() - 2; step >= 0; step--) {
					plan.undo.undo();
					assertEquals(states.get(step), plan.state(), "undo to step " + step);
				}
				assertFalse(plan.undo.canUndo());
				for (int step = 1; step < states.size(); step++) {
					plan.undo.redo();
					assertEquals(states.get(step), plan.state(), "redo to step " + step);
				}
			}
		});
	}

	/** After a save, the undone plan is not the one in the file. */
	@Test
	void undoAfterASaveNeedsSavingAgain() throws Exception {
		onEventThread(() -> {
			try (Plan plan = new Plan(8, 0); Sheet sheet = new Sheet(plan, false)) {
				sheet.enter(plan.edited, "actualStart", dateFor("actualStart"));
				plan.project.markSaved();
				plan.undo.undo();
				assertTrue(plan.project.needsSaving());
			}
		});
	}

	/** An assignment that left the task is not brought back by the history of a resource sheet. */
	@Test
	void anAssignmentThatIsGoneIsLeftAlone() throws Exception {
		onEventThread(() -> {
			try (Plan plan = new Plan(8, 0); Sheet sheet = new Sheet(plan, true)) {
				sheet.enter(plan.edited, "actualStart", dateFor("actualStart"));
				AssignmentService.getInstance().remove(plan.edited, this, false);
				plan.project.recalculate();
				List<Object> removed = plan.state();
				try { plan.undo.undo(); }
				catch (javax.swing.undo.CannotUndoException refused) { /* either refusal leaves the plan */ }
				assertEquals(removed, plan.state());
			}
		});
	}

	private static Date dateFor(String field) {
		return new Date("actualFinish".equals(field) ? MON + DAY + 12 * HOUR : MON + 10 * HOUR);
	}

	private static Field field(String name) {
		return Configuration.getFieldFromId("Field." + name);
	}

	private interface Body { void run() throws Exception; }

	private static void onEventThread(Body body) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try { body.run(); }
			catch (Exception e) { throw new AssertionError(e); }
		});
	}

	/** A task of two resources with different calendars, between a predecessor and a constrained successor. */
	private static final class Plan implements AutoCloseable {
		final DataFactoryUndoController undo = new DataFactoryUndoController();
		final ResourcePool pool = ResourcePool.createRourcePool("date undo", undo);
		final Project project = Project.createProject(pool, undo);
		final NormalTask task, last;
		final Assignment edited, other;

		Plan(int startHour, int actualHours) throws Exception {
			project.initialize(false, false);
			project.setStart(MON + startHour * HOUR);
			project.setStartConstraint(MON + startHour * HOUR);
			NormalTask first = task("First", 0L);
			task = task("Usage task", 16 * HOUR);
			last = task("Last", 8 * HOUR);
			last.setScheduleConstraint(ConstraintType.Kind.SNET, MON + 2 * DAY + 13 * HOUR);
			WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
			calendar.setName("Tuesday off");
			WorkDay off = new WorkDay(MON + DAY, MON + DAY);
			off.getWorkingHours().setNonWorking();
			calendar.addOrReplaceException(off);
			edited = assign("Worker", null);
			other = assign("Absent on Tuesday", calendar);
			project.recalculate();
			DependencyService.getInstance().newDependency(first, task, DependencyType.FS, 0L, this);
			DependencyService.getInstance().newDependency(task, last, DependencyType.FS, 0L, this);
			if (actualHours > 0) edited.setActualWork(actualHours * HOUR, null);
			project.recalculate();
			undo.clear();
			project.markSaved();
		}

		private NormalTask task(String name, long duration) {
			NormalTask created = (NormalTask) project.createLocalTaskNode(null).getImpl();
			created.setName(name);
			created.setDuration(duration);
			return created;
		}

		private Assignment assign(String name, WorkingCalendar calendar) {
			Resource resource = pool.createScriptedResource();
			resource.setName(name);
			if (calendar != null) resource.setWorkCalendar(calendar);
			AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), 1D, 0L, project, false);
			return (Assignment) task.getAssignments().stream().filter(a -> ((Assignment) a).getResource() == resource)
				.findFirst().orElseThrow();
		}

		List<Object> state() { return state(project); }

		/** Plan, actuals and every day of each row; no value that names an object. */
		static List<Object> state(Project project) {
			List<Object> state = new ArrayList<>();
			state.add(project.getStart());
			state.add(project.getEnd());
			for (Task each : project.getTaskList()) {
				NormalTask row = (NormalTask) each;
				state.addAll(List.of(row.getName(), row.getStart(), row.getEnd(), row.getActualStart(), row.getActualFinish(),
					row.getStop(), row.getDurationMillis(), row.getPercentComplete(), row.getConstraintType(), row.getConstraintDate()));
				for (Object value : row.getAssignments()) {
					Assignment a = (Assignment) value;
					state.addAll(List.of(a.getResource().getName(), a.getStart(), a.getEnd(), a.getActualStart(), a.getActualFinish(),
						a.getStop(), a.getUnits(), Duration.millis(a.getWork(null)), Duration.millis(a.getActualWork(null)),
						Duration.millis(a.getRemainingWork(null))));
					for (int day = 0; day < 7; day++) {
						FieldContext context = new FieldContext();
						context.setInterval(new ImmutableInterval(MON + day * DAY, MON + (day + 1) * DAY));
						state.add(Duration.millis(a.getWork(context)));
						state.add(Duration.millis(a.getActualWork(context)));
					}
				}
			}
			return state;
		}

		List<Object> reopened() throws Exception {
			ByteArrayOutputStream saved = new ByteArrayOutputStream();
			assertTrue(new MpoFileImporter().saveProject(project, saved));
			Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray()));
			try { return state(reopened); }
			finally { reopened.dispose(); }
		}

		@Override public void close() { project.dispose(); }
	}

	/** The assignment rows of Task Usage or Resource Usage, edited through the table model. */
	private static final class Sheet implements AutoCloseable {
		private final ReferenceNodeModelCache reference;
		private final NodeModelCache cache;
		private final SpreadSheet sheet = new SpreadSheet();

		Sheet(Plan plan, boolean byResource) {
			reference = byResource
				? NodeModelCacheFactory.createResourceNodeModelCache(plan.pool, plan.project.getResourceModel())
				: NodeModelCacheFactory.createTaskNodeModelCache(plan.project, plan.project.getTaskModel());
			cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference,
				byResource ? "ResourceUsageDetail" : "TaskUsageDetail", null);
			cache.update();
			String category = byResource ? SpreadSheetCategories.resourceAssignmentSpreadsheetCategory
				: SpreadSheetCategories.taskAssignmentSpreadsheetCategory;
			sheet.setSpreadSheetCategory(category);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, category,
				byResource ? "Spreadsheet.Assignment.resourceUsage" : "Spreadsheet.Assignment.taskUsage", !byResource);
			var fields = new ArrayList<>(sheet.getFieldArray());
			for (String name : List.of("actualStart", "actualFinish", "start"))
				if (!fields.contains(field(name))) fields.add(field(name));
			sheet.setFieldArray(fields);
		}

		void enter(Assignment assignment, String fieldName, Object value) {
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			int row = IntStream.range(0, model.getRowCount()).filter(r -> model.getObjectInRow(r) == assignment).findFirst().orElseThrow();
			int column = model.getModelColumnForField(field(fieldName));
			assertTrue(model.isCellEditable(row, column));
			model.setValueAt(value, row, column);
		}

		@Override public void close() {
			sheet.cleanUp();
			cache.close();
			reference.close();
		}
	}
}
