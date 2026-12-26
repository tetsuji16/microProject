/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldContext;
import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;

/** The current date of a project is today until the user chooses one (#3242). */
class ProjectCurrentDateTest {
	/** 23:00 on 12 March in UTC, already 13 March in Tokyo. */
	private static final Instant EVENING = Instant.parse("2030-03-12T23:00:00Z");
	private static final long MARCH_13 = Instant.parse("2030-03-13T00:00:00Z").toEpochMilli();
	private static final long CHOSEN = Instant.parse("2030-03-20T00:00:00Z").toEpochMilli();

	@Test
	void anUnsetCurrentDateIsTheLocalDayAndIsNotStored() {
		Project project = project(EVENING, "Asia/Tokyo");
		long start = project.getStart();

		assertEquals(MARCH_13, project.getCurrentDate());

		assertEquals(0L, project.currentDate);
		assertFalse(project.needsSaving());
		assertEquals(start, project.getStart());
	}

	@Test
	void aChosenCurrentDateIsKept() {
		Project project = project(EVENING, "Asia/Tokyo");

		project.setCurrentDate(CHOSEN);

		assertEquals(CHOSEN, project.getCurrentDate());
		assertEquals(CHOSEN, project.currentDate);
	}

	@Test
	void writingTheShownDefaultBackKeepsFollowingToday() throws Exception {
		Project project = project(EVENING, "Asia/Tokyo");
		var field = Configuration.getFieldFromId("Field.currentDate");
		Object shown = field.getValue(project, new FieldContext());

		field.setValue(project, this, new java.util.Date(CHOSEN), new FieldContext());
		assertEquals(CHOSEN, project.getCurrentDate());
		field.setValue(project, this, shown, new FieldContext());

		assertEquals(0L, project.currentDate, "undoing the choice leaves no stored date");
		assertEquals(MARCH_13, project.getCurrentDate());
	}

	@Test
	void calculationSnapshotUsesOwnerClockEvenWhenCurrentDateIsOverridden() {
		Project tokyo = project(EVENING, "Asia/Tokyo");
		Project utc = project(EVENING, "UTC");
		tokyo.setCurrentDate(CHOSEN);
		ProjectContext snapshot = tokyo.context();
		assertEquals(MARCH_13, snapshot.today());
		assertEquals(MARCH_13 - 86_400_000L, utc.context().today());
		tokyo.setCurrentDateClock(Clock.fixed(EVENING, ZoneId.of("UTC")));
		assertEquals(MARCH_13, snapshot.today());
		assertEquals(CHOSEN, tokyo.getCurrentDate());
	}

	@Test
	void calendarSnapshotMatchesMinutePrecisionForExplicitAndDefaultTimes() {
		Project owner = project(EVENING, "UTC");
		ProjectContext context = owner.context();
		for (long value : new long[] { MARCH_13, MARCH_13 + 42_123_456L }) {
			for (boolean force : new boolean[] { false, true }) {
				assertEquals(owner.getCalendarOption().makeValidStart(value, force), context.makeValidStart(value, force));
				assertEquals(owner.getCalendarOption().makeValidEnd(value, force), context.makeValidEnd(value, force));
			}
		}
	}

	@Test
	void projectedTaskUsesOwningDocumentsDayLengthAndClock() {
		Project master = project(EVENING, "UTC");
		Project child = project(EVENING, "Asia/Tokyo");
		master.setDurationDefaults(new com.microproject.datatype.DurationDefaults(480, 2400, 20));
		child.setDurationDefaults(new com.microproject.datatype.DurationDefaults(360, 1800, 20));
		NormalTask task = new NormalTask(master);
		task.setOwningProject(child);
		ProjectContext snapshot = task.calculationContext();
		assertEquals(0.25, snapshot.workingDayFraction());
		assertEquals(MARCH_13, snapshot.today());
		task.setOwningProject(master);
		assertEquals(1.0 / 3, task.calculationContext().workingDayFraction());
		assertEquals(0.25, snapshot.workingDayFraction());
	}

	private static Project project(Instant now, String zone) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("current-date", undo), undo);
		project.initialize(false, false);
		project.setCurrentDateClock(Clock.fixed(now, ZoneId.of(zone)));
		project.markSaved();
		return project;
	}
}
