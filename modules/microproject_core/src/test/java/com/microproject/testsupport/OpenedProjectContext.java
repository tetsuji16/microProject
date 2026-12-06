/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.testsupport;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;

/**
 * Activates a loaded or created project the way the application does when it opens one
 * ({@link Project#activateCalendarOption(Project)}), and restores the global calendar options
 * after each test so that no test depends on the order of the others (issue #2097).
 *
 * <p>Register with {@code @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();}
 * and pass every project a test loads through {@link #open(Project)}.
 */
public final class OpenedProjectContext implements BeforeEachCallback, AfterEachCallback {
	private CalendarOption saved;

	@Override
	public void beforeEach(ExtensionContext context) {
		saved = CalendarOption.getInstance();
	}

	@Override
	public void afterEach(ExtensionContext context) {
		if (saved != null) {
			CalendarOption.setInstance(saved);
			saved = null;
		}
	}

	/** Makes the project's calendar options the global ones, as opening it in the application does. */
	public <P extends Project> P open(P project) {
		if (saved == null) {
			saved = CalendarOption.getInstance();
		}
		Project.activateCalendarOption(project);
		return project;
	}
}
