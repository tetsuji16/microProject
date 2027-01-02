/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.undo.DataFactoryUndoController;

/** What ends the text in place of a manual start, finish or duration (#4211). */
class ManualScheduleTextTest {
	private static final long HOUR = 3_600_000L;
	private static final long DAY = 86_400_000L;
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	private static final String START = TaskSheetScheduleWorkflow.START_FIELD_ID;
	private static final String FINISH = TaskSheetScheduleWorkflow.FINISH_FIELD_ID;
	private static final String DURATION = TaskSheetScheduleWorkflow.DURATION_FIELD_ID;
	private static final ManualScheduleText FINISH_TYPED = ManualScheduleText.of("", "after approval", "");

	private final DataFactoryUndoController undo = new DataFactoryUndoController();

	@Test
	void textDoesNotChangeTheScheduleAndSurvivesRecalculation() {
		NormalTask task = manualTask(ManualScheduleText.of("TBD", null, null));
		task.getProject().recalculate();
		assertEquals(ManualScheduleText.of("TBD", null, null), task.getManualScheduleText());
		assertEquals(MONDAY, task.getStart());
		assertEquals(MONDAY + 9 * HOUR, task.getEnd());
		assertEquals(8 * HOUR, Duration.millis(task.getDuration()));
	}

	@Test
	void anEntryEndsTheTextOfItsFieldAndTwoKnownValuesEndTheThird() throws Exception {
		NormalTask task = manualTask(FINISH_TYPED);
		enter(task, START, new Date(MONDAY + DAY));
		// The finish moved with the start, but it is still only a stand-in for what was typed.
		assertEquals(ManualScheduleText.of(null, "after approval", ""), task.getManualScheduleText());
		assertEquals(MONDAY + DAY, task.getStart());
		enter(task, DURATION, new Duration(16 * HOUR));
		assertTrue(task.getManualScheduleText().isNone());
		assertEquals(MONDAY + 2 * DAY + 9 * HOUR, task.getEnd());
		undo.undo();
		assertEquals(ManualScheduleText.of(null, "after approval", ""), task.getManualScheduleText());
		undo.undo();
		assertEquals(FINISH_TYPED, task.getManualScheduleText());
		assertEquals(MONDAY, task.getStart());
		undo.redo();
		assertEquals(ManualScheduleText.of(null, "after approval", ""), task.getManualScheduleText());
		undo.redo();
		assertTrue(task.getManualScheduleText().isNone());
	}

	@Test
	void finishEntryEndsItsTextAndUndoBringsItBack() throws Exception {
		NormalTask task = manualTask(FINISH_TYPED);
		enter(task, FINISH, new Date(MONDAY + DAY + 9 * HOUR));
		assertEquals(ManualScheduleText.of("", null, ""), task.getManualScheduleText());
		undo.undo();
		assertEquals(FINISH_TYPED, task.getManualScheduleText());
		undo.redo();
		assertEquals(ManualScheduleText.of("", null, ""), task.getManualScheduleText());
	}

	/** The cell shows the text, so entering the stand-in value itself is an edit. */
	@ParameterizedTest
	@ValueSource(strings = { START, FINISH, DURATION })
	void enteringTheStandInValueEndsTheText(String fieldId) throws Exception {
		NormalTask task = manualTask(ManualScheduleText.of("a", "b", "c"));
		task.getProject().setGroupDirty(false);
		Object value = Configuration.getFieldFromId(fieldId).getValue(task, sheet());
		enter(task, fieldId, value);
		assertEquals(null, task.getManualScheduleText().forField(fieldId));
		assertEquals(2, java.util.stream.Stream.of(START, FINISH, DURATION)
			.filter(id -> task.getManualScheduleText().forField(id) != null).count());
		assertEquals(value, Configuration.getFieldFromId(fieldId).getValue(task, sheet()));
		assertTrue(task.getProject().isGroupDirty());
		undo.undo();
		assertEquals(ManualScheduleText.of("a", "b", "c"), task.getManualScheduleText());
	}

	@Test
	void movingTheBarGivesBothDatesAndMovingItBackDoesNotReviveTheText() {
		NormalTask task = manualTask(ManualScheduleText.of("TBD", "", ""));
		long finish = task.getEnd();
		task.moveInterval(this, MONDAY + DAY, finish + DAY, new ScheduleInterval(MONDAY, finish), false);
		assertEquals(MONDAY + DAY, task.getStart());
		assertTrue(task.getManualScheduleText().isNone());
		task.moveInterval(this, MONDAY, finish, new ScheduleInterval(task.getStart(), task.getEnd()), false);
		assertEquals(MONDAY, task.getStart());
		assertTrue(task.getManualScheduleText().isNone());
	}

	@Test
	void modelSettersEndTheTextToo() {
		NormalTask task = manualTask(ManualScheduleText.of("a", "b", "c"));
		task.setDuration(24 * HOUR);
		assertEquals(null, task.getManualScheduleText().duration());
		task = manualTask(ManualScheduleText.of("a", "b", "c"));
		task.setManualDates(MONDAY, MONDAY + DAY);
		assertEquals(ManualScheduleText.of("a", null, "c"), task.getManualScheduleText());
	}

	@Test
	void onlyAManualTaskHasText() {
		NormalTask task = manualTask(FINISH_TYPED);
		new TaskModeService().apply(List.of(task), TaskModeService.Mode.AUTOMATIC);
		assertTrue(task.getManualScheduleText().isNone());
	}

	@Test
	void textBelongsToItsTaskAlone() {
		NormalTask task = manualTask(FINISH_TYPED);
		NormalTask other = manualTask(ManualScheduleText.NONE);
		other.setUniqueId(task.getUniqueId());
		assertTrue(other.getManualScheduleText().isNone());
		Task copy = (Task) task.clone();
		assertEquals(FINISH_TYPED, copy.getManualScheduleText());
		copy.setManualScheduleText(null);
		assertEquals(FINISH_TYPED, task.getManualScheduleText());
		assertFalse(ManualScheduleText.of(null, "", null).isNone());
	}

	private void enter(NormalTask task, String fieldId, Object value) throws Exception {
		NodeModel model = task.getProject().getTaskModel();
		model.setFieldValue(Configuration.getFieldFromId(fieldId), model.search(task), this, value, sheet(), NodeModel.NORMAL);
	}

	private static FieldContext sheet() {
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		return context;
	}

	private NormalTask manualTask(ManualScheduleText text) {
		Project project = Project.createProject(ResourcePool.createRourcePool("manual text", undo), undo);
		project.initialize(false, false);
		project.setStartDate(MONDAY);
		NormalTask task = project.createScriptedTask();
		task.setDuration(8 * HOUR);
		project.recalculate();
		task.setManuallyScheduled(true);
		task.setManualScheduleText(text);
		assertEquals(MONDAY, task.getStart());
		return task;
	}
}
