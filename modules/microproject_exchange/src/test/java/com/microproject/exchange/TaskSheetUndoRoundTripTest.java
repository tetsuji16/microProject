/*
MIT License

Copyright (c) 2026 microProject

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import javax.swing.undo.CannotUndoException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.undo.ModelFieldEdit;

/** #3357, #3358: Undo of a task-sheet entry restores everything the entry changed, also in the saved file. */
class TaskSheetUndoRoundTripTest {
	private static final long HOUR = 3_600_000L;
	private static final long DAY = 24 * HOUR;

	private Project project;
	private DataFactoryUndoController undo;

	@ParameterizedTest
	@CsvSource({
		// field, value, assignments, manually scheduled
		"Field.actualFinish, date, 1, false",
		"Field.actualFinish, date, 0, false",
		"Field.actualFinish, date, 1, true",
		"Field.actualFinish, date, 0, true",
		"Field.actualStart, date, 1, false",
		"Field.start, date, 1, false",
		"Field.finish, date, 1, false",
		"Field.duration, 3d, 1, false",
		"Field.duration, 3d, 0, false",
		"Field.percentComplete, 0.75, 2, false",
		"Field.complete, true, 2, false",
		"Field.actualDuration, 4h, 1, false",
		"Field.remainingDuration, 2d, 1, false",
		"Field.remainingDuration, 6d, 1, false",
		"Field.remainingDuration, 6d, 0, false",
		"Field.remainingDuration, 6d, 1, true",
		"Field.percentWorkComplete, 0.75, 2, false",
		"Field.actualWork, 12h, 2, false",
		"Field.actualWork, 24h, 2, false",
		"Field.work, 32h, 2, false",
		"Field.remainingWork, 0h, 2, false",
	})
	void undoRestoresEverythingTheEntryChanged(String fieldId, String input, int assignments, boolean manual)
			throws Exception {
		NormalTask task = createProject(assignments, manual, fieldId.startsWith("Field.constraint"));
		List<String> before = state(project);
		undo.discardAllEdits();

		Object entered = value(task, fieldId, input);
		edit(task, fieldId, entered);

		if (fieldId.equals("Field.actualFinish")) {
			// The finish typed is the finish shown, scheduled and held by every assignment, also when manual.
			long finish = ((Date) entered).getTime();
			assertEquals(finish, task.getActualFinish(), "actual finish");
			assertEquals(finish, task.getEnd(), "finish");
			for (Object entry : task.getAssignments()) assertEquals(finish, ((Assignment) entry).getEnd(), "assignment finish");
		}

		List<String> after = state(project);
		assertNotEquals(before, after, "the entry changes the schedule");
		undo.undo();
		assertEquals(before, state(project), "Undo");
		assertFalse(undo.canUndo(), "one entry is one Undo step");
		assertEquals(before, state(reload(project)), "saved after Undo");
		undo.redo();
		assertEquals(after, state(project), "Redo");
		undo.undo();
		assertEquals(before, state(project), "Undo again");
	}

	@ParameterizedTest
	@CsvSource({ "0, false", "1, false", "1, true" })
	void remainingDurationReopensAFinishedTaskInOneStep(int assignments, boolean manual) throws Exception {
		NormalTask task = createProject(assignments, manual, false);
		edit(task, "Field.actualFinish", new Date(task.getEnd() + 7 * DAY));
		long duration = task.getDurationMillis();
		List<String> finished = state(project);
		undo.discardAllEdits();

		// Longer than the six days the finished task lasts, so the done part stays and eight days are added.
		edit(task, "Field.remainingDuration", "8d");
		assertEquals(duration + 8 * 8 * HOUR, task.getDurationMillis());
		assertTrue(task.getPercentComplete() < 1D);
		List<String> reopened = state(project);

		undo.undo();
		assertEquals(finished, state(project), "Undo");
		assertFalse(undo.canUndo());
		undo.redo();
		assertEquals(reopened, state(project), "Redo");
	}

	/** More remaining than before adds to what is done: 4 days at 50 % with 3 days entered is 5 days, 2 done. */
	@ParameterizedTest
	@CsvSource({
		// assignments, scheduling type, elapsed, estimated
		"2, FIXED_UNITS, false, false",
		"1, FIXED_UNITS, false, false",
		"1, FIXED_WORK, false, false",
		"0, FIXED_UNITS, true, false",
		"1, FIXED_UNITS, false, true",
	})
	void moreRemainingDurationThanBeforeKeepsTheDonePart(int assignments, String type, boolean elapsed, boolean estimated)
			throws Exception {
		NormalTask task = createProject(0, false, false);
		for (int i = 0; i < assignments; i++) {
			var worker = project.getResourcePool().newResourceInstance();
			worker.setName("Worker" + i);
			AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, this);
		}
		long day = (elapsed ? 24 : 8) * HOUR;
		task.setDuration(Duration.getInstance(4, elapsed ? TimeUnit.ELAPSED_DAYS : TimeUnit.DAYS));
		task.setSchedulingType(com.microproject.schedule.SchedulingType.Kind.valueOf(type));
		task.setEstimated(estimated);
		project.recalculate();
		task.setPercentComplete(0.5D);
		project.recalculate();
		assertEquals(2 * day, Duration.millis(task.getActualDuration()), "done before the entry");
		long actualStart = task.getActualStart();
		List<String> before = state(project);
		undo.discardAllEdits();

		edit(task, "Field.remainingDuration", elapsed ? "3ed" : "3d");

		assertEquals(5 * day, Duration.millis(task.getDurationMillis()), "duration");
		assertEquals(2 * day, Duration.millis(task.getActualDuration()), "actual duration");
		assertEquals(actualStart, task.getActualStart(), "actual start");
		List<String> after = state(project);
		undo.undo();
		assertEquals(before, state(project), "Undo");
		assertFalse(undo.canUndo());
		undo.redo();
		assertEquals(after, state(project), "Redo");
	}

	/** A finish before the planned start, entered in the sheet while the predecessor is still open. */
	@ParameterizedTest
	@CsvSource({
		// assignments, manually scheduled, duration entered, estimated, finish day entered, day it counts as
		"0, false, 2d, false, 4, 4",
		"1, false, 2d, false, 4, 4",
		"2, false, 2d, false, 4, 4",
		"1, true, 2d, false, 4, 4",
		"1, false, 2d, true, 4, 4",
		"1, false, 2ed, false, 7, 7",
		"1, false, 2d, false, 8, 7",
	})
	void anEarlyFinishIsOneUndoStepAndSurvivesSaving(int assignments, boolean manual, String entered, boolean estimated,
			int day, int counted) throws Exception {
		NormalTask task = createProject(0, false, false);
		project.setStartDate(date(3, 8));
		NormalTask first = (NormalTask) project.getTaskList().get(0);
		NormalTask successor = (NormalTask) project.getTaskList().get(1);
		assertTrue(task == first);
		first.setDuration(5 * 8 * HOUR);
		for (int i = 0; i < assignments; i++) {
			var worker = project.getResourcePool().newResourceInstance();
			worker.setName("Worker" + i);
			AssignmentService.getInstance().newAssignment(successor, worker, 1D, 0L, this);
		}
		successor.setEffortDriven(false);
		edit(successor, "Field.duration", entered);
		successor.setEstimated(estimated);
		if (manual) successor.setManuallyScheduled(true);
		project.recalculate();
		assertTrue(successor.getStart() > date(counted, 17), "planned to start after the finish");
		long duration = successor.getDurationMillis();
		long work = successor.getWork(null);
		String shown = durationText(successor);
		List<String> before = state(project);
		undo.discardAllEdits();

		edit(successor, "Field.actualFinish", new Date(date(day, 17)));

		assertEquals(date(counted, 17), successor.getActualFinish(), "actual finish");
		assertTrue(successor.getActualStart() > 0L && successor.getActualStart() < successor.getActualFinish());
		assertEquals(duration, successor.getDurationMillis(), "duration");
		assertEquals(shown, durationText(successor), "the entered unit and the estimate mark stay");
		assertEquals(work, successor.getWork(null), "work");
		assertEquals(assignments == 0 ? 1 : assignments, successor.getAssignments().size());
		List<String> after = state(project);
		undo.undo();
		assertEquals(before, state(project), "Undo");
		assertFalse(undo.canUndo(), "one entry is one Undo step");
		undo.redo();
		assertEquals(after, state(project), "Redo");

		Project reloaded = reload(project);
		reloaded.recalculate();
		NormalTask read = (NormalTask) reloaded.getTaskList().get(1);
		assertEquals(successor.getStart(), read.getStart(), "saved start");
		assertEquals(successor.getActualStart(), read.getActualStart(), "saved actual start");
		assertEquals(successor.getActualFinish(), read.getActualFinish(), "saved finish");
		assertEquals(duration, read.getDurationMillis(), "saved duration");
		assertEquals(work, read.getWork(null), "saved work");
	}

	@Test
	void anEarlyFinishReconstructsWithoutNegativeConsumption() throws Exception {
		NormalTask first = createProject(0, false, false);
		project.setStartDate(date(3, 8));
		NormalTask successor = (NormalTask) project.getTaskList().get(1);
		var worker = project.getResourcePool().newResourceInstance();
		worker.setName("Worker");
		for (NormalTask task : List.of(first, successor)) {
			task.setDuration(5 * 8 * HOUR);
			AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, this);
		}
		project.recalculate();
		var service = new CriticalChainService();
		service.settings(project).setEnabled(true);
		service.settings(project).setBufferFraction(0.5D);
		service.apply(project, List.of(worker));

		edit(successor, "Field.actualFinish", new Date(date(4, 17)));

		var points = service.reconstructHistory(project).points();
		assertFalse(points.isEmpty());
		for (var point : points) assertTrue(point.consumptionPercent() >= 0D, point.toString());
	}

	private static String durationText(NormalTask task) {
		return Configuration.getFieldFromId("Field.duration").getText(task, new FieldContext());
	}

	@ParameterizedTest
	@CsvSource({ "false", "true" })
	void clearingActualFinishIsRefusedAndChangesNothing(boolean manual) throws Exception {
		NormalTask task = createProject(1, manual, false);
		edit(task, "Field.actualFinish", new Date(task.getEnd() + 7 * DAY));
		List<String> finished = state(project);
		undo.discardAllEdits();

		assertThrows(FieldParseException.class, () -> edit(task, "Field.actualFinish", null));

		assertEquals(finished, state(project));
		assertFalse(undo.canUndo());
	}

	@ParameterizedTest
	@CsvSource({ "false", "true" })
	void refusedActualFinishLeavesTheTaskAndHistoryAlone(boolean manual) throws Exception {
		NormalTask task = createProject(1, manual, false);
		List<String> before = state(project);
		undo.discardAllEdits();

		assertThrows(Exception.class, () -> edit(task, "Field.actualFinish", "not a date"));

		assertEquals(before, state(project));
		assertFalse(undo.canUndo());
	}

	@Test
	void anUndoThatCannotBeAppliedKeepsTheHistoryPosition() throws Exception {
		NormalTask task = createProject(1, false, false);
		undo.discardAllEdits();
		NodeModel model = project.getTaskModel();
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		undo.getEditSupport().postEdit(ModelFieldEdit.create(model, Configuration.getFieldFromId("Field.actualFinish"),
				model.search(task), this, null, "not a date", context, null));
		List<String> before = state(project);

		assertThrows(CannotUndoException.class, undo::undo);

		assertTrue(undo.canUndo(), "the step is still to be undone");
		assertFalse(undo.canRedo());
		assertEquals(before, state(project));
	}

	private NormalTask createProject(int assignments, boolean manual, boolean constrained) throws Exception {
		undo = new DataFactoryUndoController();
		project = Project.createProject(ResourcePool.createRourcePool("sheet-undo", undo), undo);
		project.initialize(false, false);
		project.setStart(date(3, 8));
		NormalTask task = project.createScriptedTask();
		task.setName("A");
		NormalTask successor = project.createScriptedTask();
		successor.setName("B");
		List<Assignment> added = new ArrayList<>();
		for (int i = 0; i < assignments; i++) {
			var worker = project.getResourcePool().newResourceInstance();
			worker.setName("Worker" + i);
			added.add(AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, this));
		}
		task.setDuration(8L * HOUR);
		successor.setDuration(8L * HOUR);
		DependencyService.getInstance().newDependency(task, successor, DependencyType.Kind.FS.code(), 0L, this);
		if (manual) task.setManuallyScheduled(true);
		if (constrained) task.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, date(5, 8));
		project.recalculate();
		if (assignments > 0) {
			// Each assignment has progressed differently, so a total written back cannot restore them.
			for (int i = 0; i < added.size(); i++) added.get(i).setPercentComplete(0.25D * (added.size() - i));
			project.recalculate();
		}
		return task;
	}

	private static Object value(NormalTask task, String fieldId, String input) {
		return switch (input) {
			case "date" -> new Date(fieldId.equals("Field.actualStart") ? task.getStart() + DAY
				: fieldId.equals("Field.start") || fieldId.equals("Field.constraintDate") ? task.getStart() + 7 * DAY
				: task.getEnd() + 7 * DAY);
			case "true" -> Boolean.TRUE;
			case "asap" -> Integer.valueOf(com.microproject.schedule.ConstraintType.Kind.ASAP.code());
			default -> fieldId.startsWith("Field.percent") ? Double.valueOf(input) : input;
		};
	}

	/** 2030-06-03 is a Monday. */
	private static long date(int day, int hour) {
		return LocalDateTime.of(2030, 6, day, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	private void edit(NormalTask task, String fieldId, Object value) throws Exception {
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		NodeModel model = project.getTaskModel();
		model.setFieldValue(Configuration.getFieldFromId(fieldId), model.search(task), this, value, context,
				NodeModel.NORMAL);
	}

	private static List<String> state(Project project) {
		List<String> result = new ArrayList<>();
		for (Task value : project.getTaskList()) {
			NormalTask task = (NormalTask) value;
			result.add(task.getName() + " start=" + task.getStart() + " end=" + task.getEnd() + " actual="
				+ task.getActualStart() + "/" + task.getActualFinish() + " %=" + task.getPercentComplete()
				+ " constraint=" + task.getConstraintType() + "/" + task.getConstraintDate() + " duration="
				+ task.getDurationMillis() + " work=" + task.getWork(null) + "/" + task.getActualWork(null)
				+ " manual=" + task.isManuallyScheduled());
			for (Object entry : task.getAssignments()) {
				Assignment assignment = (Assignment) entry;
				result.add("  " + assignment.getResource().getName() + " work=" + assignment.getWork(null) + "/"
					+ assignment.getActualWork(null) + " start=" + assignment.getStart() + " end=" + assignment.getEnd());
			}
		}
		return result;
	}

	private static Project reload(Project project) throws Exception {
		var out = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, out));
		return new MpoFileImporter().loadProject(new ByteArrayInputStream(out.toByteArray()));
	}
}
