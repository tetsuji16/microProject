/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.testsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;

class OpenedProjectContextTest {
	@Test
	void activatesTheProjectOptionsAndRestoresTheGlobalOnesAfterTheTest() throws Exception {
		OpenedProjectContext context = new OpenedProjectContext();
		CalendarOption before = CalendarOption.getInstance();
		assertEquals(8, before.getDefaultStartHour(), "the test starts from the 8:00 default");

		context.beforeEach(null);
		CalendarOption custom = CalendarOption.getNewInstance();
		custom.setDefaultStartHour(10);
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("calendar context", undo), undo);
		project.setCalendarOption(custom);
		context.open(project);
		assertSame(custom, CalendarOption.getInstance(), "the app activation method makes the project options global");
		assertEquals(10, CalendarOption.getInstance().getDefaultStartHour());
		context.afterEach(null);

		assertSame(before, CalendarOption.getInstance(), "the global options are restored after the test");
		assertEquals(8, CalendarOption.getInstance().getDefaultStartHour(), "a fresh test sees the 8:00 default");
	}
}
