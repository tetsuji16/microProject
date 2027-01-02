/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.calendar;

import java.util.ArrayList;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import com.microproject.transaction.ProjectMutationState;

/** Other import tests can leave anonymous calendars in the process-wide choices. */
public final class BaseCalendarChoicesFixture implements BeforeEachCallback, AfterEachCallback {
	private ArrayList<WorkingCalendar> original;

	@Override
	public void beforeEach(ExtensionContext context) {
		CalendarService service = CalendarService.getInstance();
		service.getDefaultInstance();
		ProjectMutationState.coordinated(() -> {
			original = service.baseCalendars;
			var choices = new ArrayList<>(original);
			choices.removeIf(calendar -> calendar.getName() == null || calendar.getName().isBlank());
			service.baseCalendars = choices;
		});
	}

	@Override
	public void afterEach(ExtensionContext context) {
		if (original == null) return;
		ProjectMutationState.coordinated(() -> {
			CalendarService.getInstance().baseCalendars = original;
			original = null;
		});
	}
}
