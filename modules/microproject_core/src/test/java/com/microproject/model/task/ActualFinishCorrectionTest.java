/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.Date;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;

class ActualFinishCorrectionTest {
	@Test
	void theActualFinishOfACompletedTaskCanBeMovedEarlierOrLater() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("actual-finish", undo), undo);
		project.initialize(false, false);
		project.setStartDate(at("2026-04-02T08:00:00Z"));
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(2L * 8L * 3_600_000L);
		project.recalculate();

		for (String day : new String[] { "06", "03", "07", "20", "17" }) {
			long finish = at("2026-04-" + day + "T17:00:00Z");
			task.setActualFinish(finish);
			project.recalculate();
			assertEquals(finish, task.getActualFinish(), day);
			assertEquals(1D, task.getPercentComplete(), day);
			assertEquals(at("2026-04-02T08:00:00Z"), task.getActualStart(), day);
		}

	}

	@Test
	void afterTheActualStartIsEnteredAnEarlierFinishIsAccepted() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("early-start", undo), undo);
		project.initialize(false, false);
		project.setStartDate(at("2030-04-01T08:00:00Z"));
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(2L * 8L * 3_600_000L);
		// Planned two weeks after the project starts.
		task.setScheduleConstraint(ConstraintType.Kind.SNET, at("2030-04-15T08:00:00Z"));
		project.recalculate();
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		var finish = new Date(at("2030-04-04T17:00:00Z"));
		var field = Configuration.getFieldFromId("Field.actualFinish");
		var refusal = assertThrows(FieldParseException.class, () -> field.setValue(task, this, finish, context));
		assertEquals(Messages.getString("Message.actualStartNeededFirst"), refusal.getMessage());

		Configuration.getFieldFromId("Field.actualStart").setValue(task, this, new Date(at("2030-04-03T08:00:00Z")), context);
		project.recalculate();
		field.setValue(task, this, finish, context);
		project.recalculate();

		assertEquals(at("2030-04-03T08:00:00Z"), task.getActualStart());
		assertEquals(finish.getTime(), task.getActualFinish());
		assertEquals(2L * 8L * 3_600_000L, task.getDurationMillis());
		var cleared = assertThrows(FieldParseException.class, () -> field.setValue(task, this, null, context));
		assertEquals(Messages.getString("Message.actualFinishCannotBeCleared"), cleared.getMessage());
		assertEquals(finish.getTime(), task.getActualFinish());
	}

	@Test
	void aFinishBeforeTheStartIsRefusedAndChangesNothing() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("early-finish", undo), undo);
		project.initialize(false, false);
		project.setStartDate(at("2030-04-01T08:00:00Z"));
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(2L * 8L * 3_600_000L);
		project.recalculate();

		assertRefused(task, at("2030-03-28T17:00:00Z"));
		task.setActualFinish(at("2030-04-04T17:00:00Z"));
		project.recalculate();
		assertRefused(task, at("2030-03-28T17:00:00Z"));
	}

	private void assertRefused(NormalTask task, long finish) {
		var before = state(task);
		var field = Configuration.getFieldFromId("Field.actualFinish");
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);

		assertThrows(FieldParseException.class, () -> field.setValue(task, this, new Date(finish), context));
		assertThrows(FieldParseException.class, () -> field.validateValue(task, new Date(finish), context));
		task.setActualFinish(finish);

		assertEquals(before, state(task));
	}

	private static String state(NormalTask task) {
		return task.getStart() + "/" + task.getEnd() + " " + task.getActualStart() + "/" + task.getActualFinish() + " "
			+ task.getPercentComplete() + " " + task.getDurationMillis() + " " + task.getWork(null);
	}

	private static long at(String instant) {
		return Instant.parse(instant).toEpochMilli();
	}
}
