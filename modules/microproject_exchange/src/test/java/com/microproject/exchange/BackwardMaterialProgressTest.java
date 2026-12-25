/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Progress on a material or work assignment in a project scheduled from its finish. */
class BackwardMaterialProgressTest {
	private static final long HOUR = 3_600_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void progressDoesNotSplitAFixedMaterialAssignment(@TempDir Path directory) throws Exception {
		for (boolean forward : new boolean[] { true, false })
			for (double percent : new double[] { 0.25D, 0.5D, 1.0D }) {
				Project project = project(forward, ResourceType.Kind.MATERIAL);
				Assignment assignment = assignment(project);
				String before = describe(assignment);
				long end = assignment.getEnd();

				assignment.setPercentComplete(percent);

				String state = (forward ? "from start " : "from finish ") + percent + ": " + before + " -> " + describe(assignment);
				assertEquals(123.40D, assignment.getCost(null), 0.005D, state);
				assertEquals(end, assignment.getEnd(), state);

				Path mpo = directory.resolve(forward + "-" + percent + ".mpo");
				var writer = new MpoFileImporter();
				writer.setProject(project);
				writer.setFileName(mpo.toString());
				writer.exportFile();
				var reader = new MpoFileImporter();
				reader.setProjectFactory(ProjectFactory.getInstance());
				reader.setFileName(mpo.toString());
				reader.importFile();
				opened.open(reader.getProject());
				Assignment reopened = assignment(reader.getProject());
				assertEquals(123.40D, reopened.getCost(null), 0.005D, "reopened " + state + " " + describe(reopened));
				assertEquals(end, reopened.getEnd(), "reopened " + state + " " + describe(reopened));
			}
	}

	@Test
	void progressDoesNotMoveTheEndOfAWorkAssignment() throws Exception {
		Project project = project(false, ResourceType.Kind.WORK);
		Assignment assignment = assignment(project);
		long end = assignment.getEnd();
		long work = assignment.getWork(null);

		assignment.setPercentComplete(0.25D);

		assertEquals(end, assignment.getEnd(), describe(assignment));
		assertEquals(work, assignment.getWork(null), describe(assignment));
	}

	private Project project(boolean forward, ResourceType.Kind kind) throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("p", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		project.setForward(forward);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName("Concrete");
		resource.setResourceTypeKind(kind);
		resource.setStandardRate(new Rate(12.34D, TimeUnit.NON_TEMPORAL));
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Pour");
		task.setDuration(8L * HOUR);
		AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), 10.0D, 0L, this, false);
		return project;
	}

	private static Assignment assignment(Project project) {
		NormalTask task = (NormalTask) project.getTaskOutlineIterator().next();
		return (Assignment) task.getAssignments().getFirst();
	}

	private static String describe(Assignment assignment) {
		NormalTask task = (NormalTask) assignment.getTask();
		return "[start " + new java.util.Date(assignment.getStart()) + " stop " + new java.util.Date(assignment.getStop())
			+ " end " + new java.util.Date(assignment.getEnd()) + " cost " + assignment.getCost(null) + " taskStart "
			+ new java.util.Date(task.getStart()) + " taskEnd " + new java.util.Date(task.getEnd()) + " contour "
			+ assignment.getWorkContour().getClass().getSimpleName() + "]";
	}
}
