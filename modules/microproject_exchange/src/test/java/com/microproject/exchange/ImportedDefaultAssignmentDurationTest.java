/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileInputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;

class ImportedDefaultAssignmentDurationTest {
	private static final String SAMPLE = "CCPM path comparison English.mpo";

	private static Project load() throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		try (FileInputStream input = new FileInputStream(Path.of("..", "..", "samples", SAMPLE).toFile())) {
			return importer.loadProject(input);
		}
	}

	private static List<NormalTask> unassignedLeaves(Project project) {
		List<NormalTask> result = new ArrayList<>();
		for (Task task : project.getTaskList())
			if (task instanceof NormalTask normal && normal.isNormal() && !normal.isWbsParent()
					&& !normal.hasRealAssignments())
				result.add(normal);
		return result;
	}

	@Test
	void remainingDurationOnAnImportedTaskWithoutAssignmentsLeavesItIncomplete() throws Exception {
		CalendarOption previous = CalendarOption.getInstance();
		Project project = load();
		try {
			CalendarOption.setInstance(project.getCalendarOption());
			long day = project.getCalendarOption().getMillisPerDay();
			List<NormalTask> leaves = unassignedLeaves(project);
			assertFalse(leaves.isEmpty(), "sample must contain tasks without assignments");
			int checked = 0;
			for (NormalTask task : leaves) {
				long duration = task.getDuration();
				if (duration < 12 * day)
					continue;
				Field remaining = Configuration.getFieldFromId("Field.remainingDuration");
				FieldContext context = new FieldContext();
				context.setTaskSheetUpdate(true);
				remaining.setText(task, "10", context);
				String label = task.getName() + " duration=" + duration / day + "d";
				assertEquals(10L * day, task.getRemainingDuration(), label + ": remaining duration");
				assertTrue(task.getPercentComplete() < 1.0D, label + ": percent complete " + task.getPercentComplete());
				assertEquals(duration, task.getDuration(), label + ": duration");
				checked++;
			}
			assertTrue(checked > 0, "sample must contain an unassigned task of at least 12 days");
		} finally {
			CalendarOption.setInstance(previous);
		}
	}

	@Test
	void importedDefaultAssignmentSpansTheImportedTaskDuration() throws Exception {
		CalendarOption previous = CalendarOption.getInstance();
		Project project = load();
		try {
			CalendarOption.setInstance(project.getCalendarOption());
			for (NormalTask task : unassignedLeaves(project)) {
				Assignment assignment = (Assignment) task.getAssignments().iterator().next();
				assertEquals(task.getDuration(), assignment.getDuration(),
					task.getName() + ": default assignment duration must match the task duration");
			}
		} finally {
			CalendarOption.setInstance(previous);
		}
	}
}
