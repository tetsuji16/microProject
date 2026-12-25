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

	private static Project project(Instant now, String zone) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("current-date", undo), undo);
		project.initialize(false, false);
		project.setCurrentDateClock(Clock.fixed(now, ZoneId.of(zone)));
		project.markSaved();
		return project;
	}
}
