/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.TimeZone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.ProgressLineSettings;
import com.microproject.model.task.Project;
import com.microproject.ui.util.GanttProgress;
import com.microproject.undo.DataFactoryUndoController;

/** The file information, the progress line and the Gantt chart use the same current date (#3242). */
@ResourceLock("TimeZone")
class CurrentDateDisplayTest {
	private static final long TODAY = Instant.parse("2030-03-13T00:00:00Z").toEpochMilli();

	@Test
	void fileInformationAndProgressLineUseTodayWhileNoDateIsChosen() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("current-date-ui", undo), undo);
		project.initialize(false, false);
		project.setCurrentDateClock(Clock.fixed(Instant.ofEpochMilli(TODAY), ZoneOffset.UTC));
		TimeZone zone = TimeZone.getDefault();
		try {
			// A zone behind UTC must not show the day before.
			TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
			assertEquals(com.microproject.ui.util.ScheduleDateDisplay.tableDate(TODAY), ModernRibbonPanel.infoDate(project.getCurrentDate(), "-"));
		} finally {
			TimeZone.setDefault(zone);
		}
		assertEquals(List.of(TODAY), GanttProgress.progressLineReferenceDates(project, new ProgressLineSettings(
			true, ProgressLineSettings.ReferenceDate.CURRENT_DATE, false, 1, ProgressLineSettings.IntervalUnit.WEEK)));
	}
}
