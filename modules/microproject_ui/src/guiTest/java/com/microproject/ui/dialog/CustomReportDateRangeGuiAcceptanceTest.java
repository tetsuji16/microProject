/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.GraphicsEnvironment;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

import javax.swing.JSpinner;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;

/** The date range of the report builder means days of the project, whatever the time zone of the computer is. */
class CustomReportDateRangeGuiAcceptanceTest {
	@Test
	void theRangeHoldsTheTasksThatStartOnItsDays() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		TimeZone before = TimeZone.getDefault();
		try {
			for (String zone : List.of("Asia/Tokyo", "GMT", "America/Los_Angeles")) {
				TimeZone.setDefault(TimeZone.getTimeZone(zone));
				SwingUtilities.invokeAndWait(() -> check(zone));
			}
		} finally {
			TimeZone.setDefault(before);
		}
	}

	private static void check(String zone) {
		CustomReportDialogBox dialog = new CustomReportDialogBox(null, project(), report -> { });
		try {
			dialog.useDateRange.setSelected(true);
			assertEquals(List.of("Mon", "Tue", "Wed", "Thu"), names(dialog), "the first range is the whole project, " + zone);
			assertEquals(sheetDate("2026-01-05"), text(dialog.from), zone);
			assertEquals(sheetDate("2026-01-08"), text(dialog.to), zone);
			set(dialog.from, 6);
			set(dialog.to, 7);
			assertEquals(List.of("Tue", "Wed"), names(dialog), zone);
		} finally {
			dialog.dispose();
		}
	}

	private static String sheetDate(String day) {
		return com.microproject.ui.util.ScheduleDateDisplay
				.tableDate(java.time.Instant.parse(day + "T00:00:00Z").toEpochMilli());
	}

	private static void set(JSpinner spinner, int day) {
		((JSpinner.DateEditor) spinner.getEditor()).getTextField().setText("2026-01-0" + day);
		try {
			spinner.commitEdit();
		} catch (java.text.ParseException failure) {
			throw new AssertionError(failure);
		}
	}

	private static String text(JSpinner spinner) {
		return ((JSpinner.DateEditor) spinner.getEditor()).getTextField().getText();
	}

	private static List<String> names(CustomReportDialogBox dialog) {
		return dialog.filteredTasks().stream().map(Task::getName).toList();
	}

	/** Four tasks of one day, each starting at the first working hour of its day. */
	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("report-range", undo), undo);
		project.initialize(false, false);
		project.setForward(true);
		project.setStartDate(DateTime.calendarInstance(2026, Calendar.JANUARY, 5).getTimeInMillis());
		NormalTask previous = null;
		for (String name : List.of("Mon", "Tue", "Wed", "Thu")) {
			NormalTask task = (NormalTask) project.createScriptedTask();
			task.setName(name);
			task.setDuration(CalendarOption.getInstance().getMillisPerDay());
			if (previous != null) link(previous, task);
			previous = task;
		}
		project.recalculate();
		return project;
	}

	private static void link(NormalTask before, NormalTask after) {
		try {
			com.microproject.model.dependency.DependencyService.getInstance().newDependency(before, after,
				com.microproject.model.dependency.DependencyType.FS, 0L, CustomReportDateRangeGuiAcceptanceTest.class);
		} catch (com.microproject.association.InvalidAssociationException failure) {
			throw new AssertionError(failure);
		}
	}
}
