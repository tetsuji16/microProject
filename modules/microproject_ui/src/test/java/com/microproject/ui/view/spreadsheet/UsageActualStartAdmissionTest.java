/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.time.ImmutableInterval;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;

/** The assignment column on either usage sheet must not silently replace the entered date. */
class UsageActualStartAdmissionTest {
	private static final long HOUR = 3_600_000L;
	private static final long DAY = 24 * HOUR;
	private static final long MON = Instant.parse("2030-03-04T00:00:00Z").toEpochMilli();

	@ParameterizedTest
	@CsvSource({"false,0,false", "false,2,false", "true,0,false", "true,2,false",
		"false,0,true", "false,2,true", "true,0,true", "true,2,true"})
	void invalidInputAndPasteLeaveActualsHistoryAndSavedScheduleAlone(boolean byResource, int units, boolean material) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try { checkUsage(byResource, units, material); }
			catch (Exception e) { throw new AssertionError(e); }
		});
	}

	private static void checkUsage(boolean byResource, int units, boolean material) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("actual-start-test", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStart(MON + 8 * HOUR); project.setStartConstraint(MON + 8 * HOUR);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Usage task"); task.setDuration(16 * HOUR);
		var resource = pool.createScriptedResource(); resource.setName(material ? "Steel" : "Worker");
		if (material) resource.setResourceTypeKind(ResourceType.Kind.MATERIAL);
		else {
			var calendar = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
			calendar.setName("Wednesday off");
			var exception = new com.microproject.model.calendar.WorkDay(MON + 2 * DAY, MON + 2 * DAY);
			exception.getWorkingHours().setNonWorking();
			calendar.addOrReplaceException(exception);
			resource.setWorkCalendar(calendar);
		}
		if (material) {
			var worker = pool.createScriptedResource(); worker.setName("Worker");
			AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, project);
		}
		AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), material ? 2.5D : 1D, 0L, project, false);
		var a = task.getAssignments().stream().map(Assignment.class::cast).filter(rowAssignment -> rowAssignment.getResource() == resource).findFirst().orElseThrow();
		project.recalculate();
		long actual = material ? 0L : units * HOUR;
		if (units != 0) {
			if (material) task.setPercentComplete(0.25D);
			else a.setActualWork(actual, null);
			project.recalculate();
		}
		var reference = byResource ? NodeModelCacheFactory.createResourceNodeModelCache(pool, project.getResourceModel())
			: NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference,
			byResource ? "ResourceUsageDetail" : "TaskUsageDetail", null);
		var sheet = new SpreadSheet();
		try {
			cache.update();
			var category = byResource ? com.microproject.view.configuration.SpreadSheetCategories.resourceAssignmentSpreadsheetCategory
				: com.microproject.view.configuration.SpreadSheetCategories.taskAssignmentSpreadsheetCategory;
			String table = byResource ? "Spreadsheet.Assignment.resourceUsage" : "Spreadsheet.Assignment.taskUsage";
			sheet.setSpreadSheetCategory(category);
			SpreadSheetUtils.setFieldsAndContext(sheet, cache, category, table, !byResource);
			var field = Configuration.getFieldFromId("Field.actualStart");
			var fields = new ArrayList<>(sheet.getFieldArray());
			var finish = Configuration.getFieldFromId("Field.actualFinish");
			fields.remove(field); fields.remove(finish);
			fields.addAll(byResource ? List.of(finish, field) : List.of(field, finish));
			sheet.setFieldArray(fields);
			var model = (SpreadSheetModel) sheet.getModel();
			int row = java.util.stream.IntStream.range(0,model.getRowCount()).filter(r -> model.getObjectInRow(r) == a).findFirst().orElse(-1), column = model.getModelColumnForField(field);
			assertTrue(row >= 0 && column > 0, "assignment row, Actual Start column");
			assertTrue(model.isCellEditable(row, column));
			undo.clear(); project.markSaved();
			var expected = state(a);
			assertEquals(material ? 2.5D : 1D, a.getUnits());
			assertEquals(MON + 8 * HOUR, a.getStart());
			assertEquals(units == 0 ? 0L : MON + 8 * HOUR, a.getActualStart());
			assertEquals(actual, Duration.millis(a.getActualWork(null)));
			long revision = project.getMutationState().revision();
			var invalidDates = new ArrayList<>(List.of(MON - 3 * DAY + 8 * HOUR, MON + 7 * HOUR,
				MON + 12 * HOUR + HOUR / 2, MON + 17 * HOUR, MON + 5 * DAY + 8 * HOUR));
			if (!material) invalidDates.add(MON + 2 * DAY + 10 * HOUR); // project works, resource doesn't
			for (long requested : invalidDates) {
				var date = new Date(requested);
				for (boolean validate : List.of(true, false)) {
					var failure = assertThrows(RuntimeException.class, () -> {
						if (validate) model.validateValueAt(date, row, column);
						else model.setValueAt(date, row, column);
					});
					assertInstanceOf(FieldParseException.class, failure.getCause());
					assertEquals(Messages.getString("Message.assignmentActualStartNotRepresentable"), failure.getCause().getMessage());
					assertEquals(expected, state(a));
					assertEquals(revision, project.getMutationState().revision());
					assertFalse(project.needsSaving()); assertFalse(undo.canUndo()); assertFalse(undo.canRedo());
				}
			}
			if (units > 0 && !material) {
				int finishColumn = model.getModelColumnForField(finish);
				assertTrue(model.isCellEditable(row, finishColumn));
				var date = new Date(MON - 3 * DAY + 17 * HOUR);
				var failure = assertThrows(RuntimeException.class, () -> model.setValueAt(date, row, finishColumn));
				assertInstanceOf(FieldParseException.class, failure.getCause());
				assertEquals(Messages.getString("Message.assignmentFinishNotAfterStart"), failure.getCause().getMessage());
				String pasted = com.microproject.options.EditOption.getInstance().getShortDateFormat().format(date);
				assertFalse(com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable.pasteString(pasted, sheet, row, finishColumn));
				var dateFormat = com.microproject.options.EditOption.getInstance().getShortDateFormat();
				// Wednesday is a resource holiday. The following Thursday is an otherwise admissible finish.
				String invalidStart = dateFormat.format(new Date(MON + 2 * DAY + 10 * HOUR));
				String goodFinish = dateFormat.format(new Date(MON + 3 * DAY + 17 * HOUR));
				String pair = byResource ? goodFinish + "\t" + invalidStart : invalidStart + "\t" + goodFinish;
				assertFalse(com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable.pasteString(
					pair, sheet, row, Math.min(column, finishColumn)), "no partial write in either column order");
				assertEquals(expected, state(a));
				assertEquals(revision, project.getMutationState().revision());
				assertFalse(undo.canUndo()); assertFalse(undo.canRedo()); assertFalse(project.needsSaving());
			}
			assertReopens(project, resource.getName(), material, expected);
			// A normal, representable working instant still reaches the actual field writer.
			model.validateValueAt(new Date(MON + 8 * HOUR), row, column); // zero delay at task origin
			var valid = new Date(MON + 10 * HOUR);
			model.validateValueAt(valid, row, column);
			model.setValueAt(valid, row, column);
			assertEquals(valid.getTime(), a.getActualStart()); assertTrue(undo.canUndo());
			model.validateValueAt(valid, row, column); // already-recorded instant
			assertThrows(RuntimeException.class, () -> model.validateValueAt(new Date(MON + 8 * HOUR), row, column));
			var accepted = state(a);
			assertReopens(project, resource.getName(), material, accepted);
			if (units > 0) {
				if (!material) {
					// A rejected edit must not replace the preceding valid operation on the Undo stack.
					var history = List.copyOf(undo.getEditNames());
					var date = new Date(MON - 3 * DAY + 17 * HOUR);
					int finishColumn = model.getModelColumnForField(finish);
					assertThrows(RuntimeException.class, () -> model.setValueAt(date, row, finishColumn));
					assertEquals(history, undo.getEditNames());
					assertEquals(accepted, state(a));
				}
				// Recorded undo values are not new user input. Exact Undo restoration is #4118.
				undo.undo(); assertTrue(undo.canRedo());
				undo.redo(); assertEquals(accepted, state(a));
			}
		} finally { sheet.cleanUp(); cache.close(); reference.close(); project.dispose(); }
	}

	private static void assertReopens(Project project, String resourceName, boolean material, List<Long> expected) throws Exception {
		var nativeFile = new MpoFileImporter();
		var out = new ByteArrayOutputStream();
		assertTrue(nativeFile.saveProject(project, out));
		var reopened = nativeFile.loadProject(new ByteArrayInputStream(out.toByteArray()));
		try {
			var reloaded = (NormalTask) reopened.getTaskList().stream().filter(t -> "Usage task".equals(t.getName())).findFirst().orElseThrow();
			assertEquals(material ? 2 : 1, reloaded.getAssignments().size());
			var after = reloaded.getAssignments().stream().map(Assignment.class::cast)
				.filter(rowAssignment -> resourceName.equals(rowAssignment.getResource().getName())).findFirst().orElseThrow();
			assertEquals(material ? 2.5D : 1D, after.getUnits());
			assertEquals(expected, state(after));
		} finally { reopened.dispose(); }
	}

	private static List<Long> state(Assignment a) {
		var day = new FieldContext(); day.setInterval(new ImmutableInterval(MON, MON + DAY));
		return List.of(a.getStart(), a.getEnd(), a.getStop(), a.getActualStart(), a.getActualFinish(),
			Duration.millis(a.getWork(null)), Duration.millis(a.getActualWork(null)), Duration.millis(a.getRemainingWork(null)),
			Duration.millis(a.getActualWork(day)), a.getTask().getStart(), a.getTask().getEnd());
	}
}
