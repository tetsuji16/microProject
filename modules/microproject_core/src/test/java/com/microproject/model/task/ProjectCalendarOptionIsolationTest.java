/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.microproject.model.resource.ResourcePool;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;

class ProjectCalendarOptionIsolationTest {
	@Test void legacyCreationDoesNotShareMutableCalendarDefaults() {
		var savedDefault = CalendarOption.getDefaultInstance();
		var savedActive = CalendarOption.getInstance();
		Project a = null, b = null, c = null;
		try {
			var defaults = savedDefault.copy();
			defaults.setAddedCalendarTimeIsNonStop(false);
			CalendarOption.setDefaultInstance(defaults);
			CalendarOption.setInstance(defaults.copy());
			a = create("Calendar A");
			b = create("Calendar B");
			assertFalse(a.getCalendarOption().isAddedCalendarTimeIsNonStop());
			assertFalse(b.getCalendarOption().isAddedCalendarTimeIsNonStop());
			long bStart = b.getStart(), bEnd = b.getEnd();
			a.getCalendarOption().setAddedCalendarTimeIsNonStop(true);
			assertFalse(defaults.isAddedCalendarTimeIsNonStop(), "changing A cannot mutate the new-document defaults");
			assertFalse(b.getCalendarOption().isAddedCalendarTimeIsNonStop(), "changing A cannot mutate B");
			c = create("Calendar C");
			assertFalse(c.getCalendarOption().isAddedCalendarTimeIsNonStop());
			assertNotSame(defaults, a.getCalendarOption());
			assertNotSame(a.getCalendarOption(), b.getCalendarOption());
			assertNotSame(defaults, c.getCalendarOption());
			assertEquals(bStart, b.getStart());
			assertEquals(bEnd, b.getEnd());
		} finally {
			if (a != null) a.dispose();
			if (b != null) b.dispose();
			if (c != null) c.dispose();
			CalendarOption.setDefaultInstance(savedDefault);
			CalendarOption.setInstance(savedActive);
		}
	}


	@Test void postDeserializationFallbackOwnsAnIndependentOption() throws Exception {
		var savedDefault = CalendarOption.getDefaultInstance();
		var savedActive = CalendarOption.getInstance();
		Project legacy = null, source = null;
		try {
			var defaults = savedDefault.copy();
			defaults.setAddedCalendarTimeIsNonStop(false);
			CalendarOption.setDefaultInstance(defaults);
			CalendarOption.setInstance(defaults.copy());
			source = create("Legacy calendar fallback");
			// Test the actual Java object read hook for a legacy document whose workspace
			// contains no calendar options. The production POD reader calls postDeserialization
			// on this newly deserialized object, not on an initialized live document.
			source.calendarOption = null;
			var bytes = new java.io.ByteArrayOutputStream();
			try (var out = new java.io.ObjectOutputStream(bytes)) {
				out.writeObject(source);
			}
			try (var input = new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray()))) {
				legacy = (Project) input.readObject();
			}
			legacy.setUndoController(new DataFactoryUndoController());
			legacy.postDeserialization();
			assertNotNull(legacy.getCalendarOption());
			assertNotSame(defaults, legacy.getCalendarOption());
			legacy.getCalendarOption().setAddedCalendarTimeIsNonStop(true);
			assertFalse(defaults.isAddedCalendarTimeIsNonStop());
		} finally {
			if (legacy != null) legacy.dispose();
			if (source != null) source.dispose();
			CalendarOption.setDefaultInstance(savedDefault);
			CalendarOption.setInstance(savedActive);
		}
	}

	private static Project create(String name) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		return project;
	}
}
