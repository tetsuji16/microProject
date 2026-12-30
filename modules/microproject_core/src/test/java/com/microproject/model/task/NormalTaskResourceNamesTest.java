/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.SchedulingType;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;

class NormalTaskResourceNamesTest {
	@Test
	void typingAnUnregisteredResourceNameCreatesAndAssignsOneLocalWorkResource() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("resource-name-entry", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();

		task.setResourceNames("Aiko");

		assertEquals(1, pool.getResourceList().size());
		assertEquals("Aiko", pool.getResourceList().getFirst().getName());
		assertEquals("Aiko", task.getResourceNames());
		assertEquals(1, task.getAssignments().size());
	}

	@Test
	void typingAnExistingResourceNameReusesThatResourceInsteadOfCreatingAnother() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("resource-name-reuse", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		Resource resource = pool.newResourceInstance();
		resource.setName("Aiko");
		NormalTask task = project.createScriptedTask();

		task.setResourceNames("Aiko");

		assertEquals(1, pool.getResourceList().size());
		assertSame(resource, ((Assignment) task.getAssignments().getFirst()).getResource());
	}

	// Microsoft, "Change the task type for more accurate scheduling":
	// https://support.microsoft.com/en-us/project/change-the-task-type-for-more-accurate-scheduling
	// Fixed work: changing units recalculates duration; fixed duration: it recalculates work.
	@ParameterizedTest
	@CsvSource({
		"FIXED_WORK,50,80,160", "FIXED_WORK,100,80,80", "FIXED_WORK,200,80,40",
		"FIXED_DURATION,50,40,80", "FIXED_DURATION,100,80,80"
	})
	void initialResourceUnitsAndHistoryRespectTaskType(SchedulingType.Kind type, int percent,
			int workHours, int durationHours) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Resource units", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long monday = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(monday);
		project.setStartConstraint(monday);
		var alpha = pool.newResourceInstance();
		alpha.setName("Alpha");
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(monday);
		task.setSchedulingType(type);
		task.setEffortDriven(type == SchedulingType.Kind.FIXED_WORK);
		task.setDuration(Duration.setAsDays(80L * HOUR));
		if (type == SchedulingType.Kind.FIXED_WORK) task.setWork(80L * HOUR);
		project.recalculate();
		undo.clear();
		var original = (Assignment) task.getAssignments().getFirst();
		assertAllocation(task, original.getResource(), 1D, 80, 80, monday);

		var model = project.getTaskModel();
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		project.runModelCommand(mark -> {
			mark.run();
			model.setFieldValue(Configuration.getFieldFromId("Field.resourceNames"), model.search(task),
				this, "Alpha[" + percent + "%]", context, NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, result -> true);
		project.recalculate();
		var assigned = task.findAssignment(alpha);
		assertAllocation(task, alpha, percent / 100D, workHours, durationHours, monday);

		for (int step = 0; step < 2; ++step) {
			undo.undo();
			project.recalculate();
			assertSame(original, task.getAssignments().getFirst());
			assertEquals(0, undo.getUndoNames(2).size());
			assertEquals(0, alpha.getAssignments().size());
			assertAllocation(task, original.getResource(), 1D, 80, 80, monday);
			undo.redo();
			project.recalculate();
			assertSame(assigned, task.findAssignment(alpha));
			assertSame(assigned, alpha.findAssignment(task));
			assertEquals(1, alpha.getAssignments().size());
			assertAllocation(task, alpha, percent / 100D, workHours, durationHours, monday);
		}
	}

	@ParameterizedTest
	@CsvSource({ "50,8,152,false", "100,8,80,false", "200,8,44,false", "33,14,214,false",
			"50,4,156,true", "50,54,106,false", "50,72,88,false" })
	void firstResourceKeepsRecordedWorkAndOnlyRescalesTheRemainder(int percent, int actualHours,
			int durationHours, boolean shortDays) throws Exception {
		var task = startedTask(actualHours, shortDays);
		var project = task.getProject();
		var undo = project.getUndoController();
		var original = (Assignment) task.getAssignments().getFirst();
		var resource = project.getResourcePool().getResourceList().getFirst();
		long stop = task.getStop();
		long finish = task.getEnd();
		double progress = task.getPercentComplete();
		assertEquals(actualHours / 80D, progress);
		// The recorded work stays, so its share of the new duration is what is complete (#3359).
		double assignedProgress = (double) actualHours / durationHours;
		edit(task, "Field.resourceNames", "Alpha[" + percent + "%]");
		var assigned = task.findAssignment(resource);
		for (int cycle = 0; cycle < 3; cycle++) {
			assertSame(assigned, task.getAssignments().getFirst());
			assertSame(assigned, resource.findAssignment(task));
			assertEquals(percent / 100D, assigned.getUnits());
			assertWork(task, actualHours, durationHours, stop, assignedProgress);
			if (cycle == 2) break;
			undo.undo();
			project.recalculate();
			assertSame(original, task.getAssignments().getFirst());
			assertEquals(0, resource.getAssignments().size());
			assertEquals(finish, task.getEnd());
			assertEquals("", task.getResourceNames());
			assertFalse(undo.canUndo());
			assertWork(task, actualHours, 80, stop, progress);
			undo.redo();
			project.recalculate();
		}
	}

	@ParameterizedTest
	@CsvSource({ "Alpha［５０％］", "Alpha[50]", "Alpha[50.00%]" })
	void equivalentRateSpellingsKeepIndependentProgressThroughRedo(String entry) throws Exception {
		var task = startedTask(8, false);
		var project = task.getProject();
		task.restoreImportedPercentCompleteOverride(0.37D);
		long stop = task.getStop();
		edit(task, "Field.resourceNames", entry);
		assertWork(task, 8, 152, stop, 0.37D);
		project.getUndoController().undo();
		project.recalculate();
		assertWork(task, 8, 80, stop, 0.37D);
		project.getUndoController().redo();
		project.recalculate();
		assertWork(task, 8, 152, stop, 0.37D);
	}

	@ParameterizedTest
	@CsvSource({"DIRECT_RETAIN", "TABLE_ADD", "TABLE_REMOVE"})
	void initialsEditKeepsRetainedAssignmentDetailsAndHistory(String route) throws Exception {
		var task = startedTask(8, false, SchedulingType.Kind.FIXED_DURATION);
		var project = task.getProject();
		var pool = project.getResourcePool();
		var alpha = pool.getResourceList().getFirst();
		alpha.setInitials("AA");
		var bravo = pool.createScriptedResource();
		bravo.setName("Bravo");
		bravo.setInitials("BB");
		edit(task, "Field.resourceNames", "Alpha[50%]");
		boolean remove = route.equals("TABLE_REMOVE");
		if (remove) edit(task, "Field.resourceInitials", "AA;BB");
		var kept = task.findAssignment(alpha);
		long work = kept.getWork(null);
		long stop = kept.getStop();
		Runnable assertRetained = () -> {
			assertSame(kept, task.findAssignment(alpha));
			assertSame(kept, alpha.findAssignment(task));
			assertEquals(1, alpha.getAssignments().size());
			assertEquals(0.5D, kept.getUnits());
			assertEquals(8L * HOUR, kept.getActualWork(null));
			assertEquals(work, kept.getWork(null));
			assertEquals(stop, kept.getStop());
		};
		assertRetained.run();
		var undo = project.getUndoController();
		undo.clear();
		if (route.equals("DIRECT_RETAIN")) {
			task.setResourceInitials("AA");
			project.recalculate();
			assertRetained.run();
			assertEquals(1, task.getAssignments().size());
			return;
		}
		var beforePeer = task.findAssignment(bravo);
		edit(task, "Field.resourceInitials", remove ? "AA" : "AA;BB");
		var afterPeer = task.findAssignment(bravo);
		assertRetained.run();
		assertEquals(remove ? 1 : 2, task.getAssignments().size());
		assertEquals(remove ? 0 : 1, bravo.getAssignments().size());
		assertSame(afterPeer, bravo.findAssignment(task));
		undo.undo();
		project.recalculate();
		assertRetained.run();
		assertSame(beforePeer, task.findAssignment(bravo));
		assertSame(beforePeer, bravo.findAssignment(task));
		assertEquals(remove ? 2 : 1, task.getAssignments().size());
		assertFalse(undo.canUndo());
		undo.redo();
		project.recalculate();
		assertRetained.run();
		assertSame(afterPeer, task.findAssignment(bravo));
		assertSame(afterPeer, bravo.findAssignment(task));
		assertEquals(remove ? 1 : 2, task.getAssignments().size());
	}

	@Test
	void initialsCannotMoveRecordedHoursToAnotherDay() throws Exception {
		var task = startedTask(8, true);
		var resource = task.getProject().getResourcePool().getResourceList().getFirst();
		resource.setInitials("AA");
		var original = task.getAssignments().getFirst();
		long stop = task.getStop();
		double progress = task.getPercentComplete();
		assertThrows(FieldParseException.class, () -> task.setResourceInitials("AA"));
		assertSame(original, task.getAssignments().getFirst());
		assertEquals(0, resource.getAssignments().size());
		assertWork(task, 8, 80, stop, progress);
	}

	@ParameterizedTest
	@CsvSource({ "8,Alpha[50%],true", "8,New[33%],false", "8,Alpha[90%],false",
			"8,New[50%];Alpha[50%],false", "8,New[0%],false" })
	void refusesUnrepresentableRecordedWorkBeforeCreatingOrAttachingAResource(int actualHours, String entry,
			boolean shortDays) throws Exception {
		var task = startedTask(actualHours, shortDays);
		var project = task.getProject();
		var pool = project.getResourcePool();
		var resources = pool.getResourceList();
		long poolRevision = pool.getCoordinationRevision();
		var original = (Assignment) task.getAssignments().getFirst();
		long start = task.getStart();
		long stop = task.getStop();
		long finish = task.getEnd();
		double progress = task.getPercentComplete();
		task.setDirty(false);
		project.setGroupDirty(false);
		long revision = project.getMutationState().revision();
		// A direct model write still performs the same check without the UI gateway.
		var error = assertThrows(FieldParseException.class, () -> task.setResourceNames(entry));
		assertEquals(com.microproject.i18n.Messages.getString("Message.cannotAssignRecordedWork"), error.getMessage());
		assertEquals(revision, project.getMutationState().revision());
		assertSame(original, task.getAssignments().getFirst());
		assertEquals(1D, original.getUnits());
		assertEquals(resources, pool.getResourceList());
		assertEquals(poolRevision, pool.getCoordinationRevision());
		assertEquals(0, resources.getFirst().getAssignments().size());
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
		assertEquals("", task.getResourceNames());
		assertFalse(project.getUndoController().canUndo());
		assertFalse(project.getUndoController().canRedo());
		assertFalse(task.isDirty());
		assertFalse(project.isGroupDirty());
		assertWork(task, actualHours, 80, stop, progress);
	}

	@ParameterizedTest
	@CsvSource({ "true", "false" })
	void firstFixedDurationAllocationKeepsRecordedWorkLikeAnEditedRate(boolean direct) throws Exception {
		var task = startedTask(8, false, SchedulingType.Kind.FIXED_DURATION);
		var project = task.getProject();
		var undo = project.getUndoController();
		var resource = project.getResourcePool().getResourceList().getFirst();
		long stop = task.getStop();
		long finish = task.getEnd();
		if (!direct) {
			edit(task, "Field.resourceNames", "Alpha");
			assertFixedDuration(task, resource, 1D, 80, stop, finish);
		}
		edit(task, "Field.resourceNames", "Alpha[50%]");
		for (int cycle = 0; cycle < 3; cycle++) {
			assertFixedDuration(task, resource, 0.5D, 44, stop, finish);
			if (cycle == 2) break;
			undo.undo();
			project.recalculate();
			if (direct) assertEquals("", task.getResourceNames());
			else assertFixedDuration(task, resource, 1D, 80, stop, finish);
			assertEquals(8 * HOUR, task.getActualWork(null));
			assertEquals(finish, task.getEnd());
			undo.redo();
			project.recalculate();
		}
	}

	private static void assertFixedDuration(NormalTask task, Resource resource, double units, int workHours,
			long stop, long finish) {
		assertEquals(1, task.getAssignments().size());
		var assignment = (Assignment) task.getAssignments().getFirst();
		assertSame(resource, assignment.getResource());
		assertEquals(units, assignment.getUnits());
		assertEquals(workHours * HOUR, assignment.getWork(null));
		assertEquals(8 * HOUR, assignment.getActualWork(null));
		assertEquals((workHours - 8) * HOUR, assignment.getRemainingWork());
		assertEquals(workHours * HOUR, task.getWork(null));
		assertEquals(8 * HOUR, task.getActualWork(null));
		assertEquals((workHours - 8) * HOUR, task.getRemainingWork(null));
		assertEquals(stop, task.getStop());
		assertEquals(80 * HOUR, Duration.millis(task.getDuration()));
		assertEquals(finish, task.getEnd());
		assertEquals(finish, assignment.getEnd());
	}

	private NormalTask startedTask(int actualHours, boolean shortDays) throws Exception {
		return startedTask(actualHours, shortDays, SchedulingType.Kind.FIXED_WORK);
	}

	private NormalTask startedTask(int actualHours, boolean shortDays, SchedulingType.Kind type) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Recorded work", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long monday = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(monday);
		project.setStartConstraint(monday);
		var resource = pool.createScriptedResource();
		resource.setName("Alpha");
		if (shortDays) {
			var cal = WorkingCalendar.getStandardBasedInstance();
			cal.setName("Six hours");
			for (int day = java.util.Calendar.MONDAY; day <= java.util.Calendar.FRIDAY; day++) {
				var hours = new WorkingHours();
				hours.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
				hours.setInterval(1, WorkingHours.hourTime(13), WorkingHours.hourTime(15));
				var workday = new WorkDay();
				workday.setWorkingHours(hours);
				cal.setWeekDay(day - 1, workday);
			}
			resource.setBaseCalendar(cal);
		}
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(monday);
		task.setSchedulingType(type);
		task.setEffortDriven(type == SchedulingType.Kind.FIXED_WORK);
		task.setDuration(Duration.setAsDays(80L * HOUR));
		task.setWork(80L * HOUR);
		project.recalculate();
		edit(task, "Field.actualWork", new Duration(actualHours * HOUR));
		undo.clear();
		return task;
	}

	private void edit(NormalTask task, String field, Object value) throws Exception {
		var project = task.getProject();
		var model = project.getTaskModel();
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		project.runModelCommand(mark -> {
			mark.run();
			model.setFieldValue(Configuration.getFieldFromId(field), model.search(task), this, value, context, NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, result -> true);
		project.recalculate();
	}

	private static void assertWork(NormalTask task, int actualHours, int durationHours, long stop, double progress) {
		assertEquals(1, task.getAssignments().size());
		var assignment = (Assignment) task.getAssignments().getFirst();
		assertEquals(80 * HOUR, assignment.getWork(null));
		assertEquals(actualHours * HOUR, assignment.getActualWork(null));
		assertEquals((80 - actualHours) * HOUR, assignment.getRemainingWork());
		assertEquals(stop, assignment.getStop());
		assertEquals(stop, task.getStop());
		assertEquals(progress, task.getPercentComplete());
		assertEquals(durationHours * HOUR, Duration.millis(task.getDuration()));
		assertEquals(assignment.getEnd(), task.getEnd());
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		for (String field : new String[] { "Field.work", "Field.actualWork", "Field.remainingWork" }) {
			long expected = switch (field) {
				case "Field.work" -> 80;
				case "Field.actualWork" -> actualHours;
				default -> 80 - actualHours;
			};
			assertEquals(expected * HOUR, ((Number) Configuration.getFieldFromId(field).getValue(task, context)).longValue(), field);
		}
	}

	/** Issue #2399: one Undo of a multi-assignment Resource Names edit restores work, duration and dates. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
		"FIXED_WORK|Alpha;Bravo|Alpha[50%]",
		"FIXED_WORK|Alpha[50%]|Bravo[50%]",
		"FIXED_WORK|Bravo[50%]|''",
		"FIXED_WORK|Alpha;Bravo|''",
		"FIXED_WORK|Alpha|Alpha;Bravo",
		"FIXED_WORK|Alpha[50%]|Alpha[25%]",
		"FIXED_DURATION|Alpha;Bravo|Alpha[50%]",
		"FIXED_DURATION|Bravo[50%]|''",
		"FIXED_UNITS|Alpha;Bravo|Alpha[50%]",
		"FIXED_UNITS|Bravo[50%]|''"
	})
	void undoAndRedoOfAResourceNamesEditRestoreTheWholeAllocation(SchedulingType.Kind type, String before, String after)
			throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Resource edit history", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long monday = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(monday);
		project.setStartConstraint(monday);
		for (String name : new String[] { "Alpha", "Bravo" }) pool.newResourceInstance().setName(name);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(monday);
		task.setSchedulingType(type);
		task.setEffortDriven(type == SchedulingType.Kind.FIXED_WORK);
		task.setDuration(Duration.setAsDays(80L * HOUR));
		if (type == SchedulingType.Kind.FIXED_WORK) task.setWork(80L * HOUR);
		project.recalculate();
		setResourceNames(project, task, before);
		project.recalculate();
		undo.clear();
		String beforeState = allocation(task);
		setResourceNames(project, task, after);
		project.recalculate();
		String afterState = allocation(task);
		org.junit.jupiter.api.Assertions.assertNotEquals(beforeState, afterState);
		for (int step = 0; step < 2; ++step) {
			undo.undo();
			project.recalculate();
			assertEquals(beforeState, allocation(task), "Undo " + step);
			undo.redo();
			project.recalculate();
			assertEquals(afterState, allocation(task), "Redo " + step);
		}
	}

	private void setResourceNames(Project project, NormalTask task, String names) throws Exception {
		var model = project.getTaskModel();
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		project.runModelCommand(mark -> {
			mark.run();
			model.setFieldValue(Configuration.getFieldFromId("Field.resourceNames"), model.search(task),
				this, names, context, NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, result -> true);
	}

	private static String allocation(NormalTask task) {
		var rows = new java.util.TreeMap<String, String>();
		for (Object value : task.getAssignments()) {
			var assignment = (Assignment) value;
			rows.put(assignment.getResource().getName(), assignment.getUnits() + "/" + assignment.getWork(null) / 60_000L
				+ "m/" + assignment.getStart() + "-" + assignment.getEnd());
		}
		return rows + " work=" + task.getWork(null) / 60_000L + "m duration=" + Duration.millis(task.getDuration()) / 60_000L
			+ "m " + task.getStart() + "-" + task.getEnd();
	}

	private static final long HOUR = 3_600_000L;

	private static void assertAllocation(NormalTask task, Resource resource, double units,
			int workHours, int durationHours, long start) {
		assertEquals(1, task.getAssignments().size());
		var assignment = (Assignment) task.getAssignments().getFirst();
		assertSame(resource, assignment.getResource());
		assertEquals(units, assignment.getUnits());
		assertEquals(workHours * HOUR, assignment.getWork(null));
		assertEquals(workHours * HOUR, task.getWork(null));
		assertEquals(workHours * HOUR, task.getRemainingWork(null));
		assertEquals(0L, task.getActualWork(null));
		assertEquals(durationHours * HOUR, Duration.millis(task.getDuration()));
		assertEquals(start, task.getStart());
		String finish = switch (durationHours) {
			case 40 -> "2030-06-07T17:00:00Z";
			case 80 -> "2030-06-14T17:00:00Z";
			case 160 -> "2030-06-28T17:00:00Z";
			default -> throw new AssertionError("Missing standard-calendar finish");
		};
		assertEquals(java.time.Instant.parse(finish).toEpochMilli(), task.getEnd());
		assertEquals(task.getStart(), assignment.getStart());
		assertEquals(task.getEnd(), assignment.getEnd());
	}
}
