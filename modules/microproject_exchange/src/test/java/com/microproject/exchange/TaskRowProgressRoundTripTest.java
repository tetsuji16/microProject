/*
 * Copyright (c) 2026 microProject
 * SPDX-License-Identifier: MIT
 */
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** The progress that follows from actual work typed on a task row is the same after saving and reopening (#3359). */
class TaskRowProgressRoundTripTest {
	private static final long HOUR = 3_600_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@ParameterizedTest
	@CsvSource({ "10h, 0.25", "40h, 1", "0h, 0" })
	void savingKeepsTheProgress(String actualWork, double expected, @TempDir Path directory) throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("progress", undo), undo);
		project.initialize(false, false);
		ResourceImpl worker = project.getResourcePool().newResourceInstance();
		worker.setName("worker");
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setDuration(5L * 8 * HOUR);
		AssignmentService.getInstance().newAssignments(List.of(task), List.of(worker), 1.0D, 0L, this, true);
		task.setPercentComplete(0.5D);
		Configuration.getFieldFromId("Field.actualWork").setText(task, actualWork, new FieldContext());
		project.recalculate();
		assertEquals(expected, task.getPercentComplete(), 1.0e-9, "before saving");

		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(directory.resolve("progress.mpo").toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(directory.resolve("progress.mpo").toString());
		reader.importFile();
		opened.open(reader.getProject());

		NormalTask reopened = (NormalTask) reader.getProject().getTasks().getFirst();
		assertEquals(expected, reopened.getPercentComplete(), 1.0e-9, "% complete");
		assertEquals(Duration.millis(task.getActualWork(null)), Duration.millis(reopened.getActualWork(null)), "actual work");
		assertEquals(Duration.millis(task.getRemainingWork(null)), Duration.millis(reopened.getRemainingWork(null)), "remaining work");
		assertEquals(task.getActualFinish(), reopened.getActualFinish(), "actual finish");
	}
}
