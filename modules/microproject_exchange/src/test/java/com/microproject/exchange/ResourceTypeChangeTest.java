/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static com.microproject.exchange.MpoAssignmentValuesRoundTripTest.schedule;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.datatype.Duration;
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

/** Changing the type of an assigned resource gives its assignments the values of the new type (#3255). */
class ResourceTypeChangeTest {
	private static final long HOUR = 3_600_000L;
	private static final int WORK = ResourceType.Kind.WORK.code();
	private static final int MATERIAL = ResourceType.Kind.MATERIAL.code();
	private static final int COST = ResourceType.Kind.COST.code();
	private static final int[][] CHANGES = { { WORK, MATERIAL }, { WORK, COST }, { MATERIAL, WORK },
		{ MATERIAL, COST }, { COST, WORK }, { COST, MATERIAL } };

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void everyChangeGivesValuesThatAreTheSameAfterReopening(@TempDir Path directory) throws Exception {
		for (int[] change : CHANGES) {
			Example example = example(change[0]);
			example.resource.setResourceType(change[1]);
			example.project.recalculate();
			String expected = state(example.project);

			Project reopened = roundTrip(example.project, directory.resolve(change[0] + "-" + change[1] + ".mpo"));

			assertEquals(expected, state(reopened), change[0] + " to " + change[1]);
			reopened.recalculate();
			assertEquals(expected, state(reopened), change[0] + " to " + change[1] + " after recalculation");
		}
	}

	@Test
	void goingBackRestoresTheAssignmentsAndRates(@TempDir Path directory) throws Exception {
		for (int[] change : CHANGES) {
			Example example = example(change[0]);
			String expected = state(example.project);

			// Undo of the field edit sets the old type again; Redo sets the new one.
			example.resource.setResourceType(change[1]);
			String changed = state(example.project);
			example.resource.setResourceType(change[0]);

			assertEquals(expected, state(example.project), change[0] + " to " + change[1] + " and back");
			example.resource.setResourceType(change[1]);
			assertEquals(changed, state(example.project), change[0] + " to " + change[1] + " again");
		}
	}

	@Test
	void aConsumptionPerTimeSurvivesGoingToACostResourceAndBack() throws Exception {
		Example example = example(MATERIAL);
		Assignment assignment = (Assignment) example.tasks.getFirst().getAssignments().getFirst();
		assignment.setRate(new Rate(5.0D / Duration.timeUnitFactor(TimeUnit.DAYS), TimeUnit.DAYS));
		example.project.recalculate();
		String expected = state(example.project);

		example.resource.setResourceType(COST);
		assertEquals(TimeUnit.NON_TEMPORAL, assignment.getRate().getTimeUnit());
		assertEquals(5.0D, assignment.getUnits(), 1.0e-9, "the number stays");
		example.resource.setResourceType(MATERIAL);

		assertEquals(expected, state(example.project));
	}

	private record Example(Project project, ResourceImpl resource, List<NormalTask> tasks) { }

	private Example example(int type) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("change", undo), undo);
		project.initialize(false, false);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName("R");
		resource.setResourceType(type);
		resource.setStandardRate(new Rate(100.0D, type == WORK ? TimeUnit.HOURS : TimeUnit.NON_TEMPORAL));
		resource.setCostPerUse(10.0D);
		List<NormalTask> tasks = new ArrayList<>();
		for (int percent : new int[] { 0, 50 }) {
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName("T" + percent);
			task.setDuration(5L * 8 * HOUR);
			AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), 0.5D, 0L, this, true);
			project.recalculate();
			if (percent > 0) task.setPercentComplete(percent / 100.0D);
			tasks.add(task);
		}
		project.recalculate();
		assertTrue(tasks.stream().allMatch(task -> task.getCost(null) > 0.0D), "the example has a cost");
		return new Example(project, resource, tasks);
	}

	private static String state(Project project) {
		List<String> lines = new ArrayList<>(schedule(project));
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			for (Object value : ((NormalTask) tasks.next()).getAssignments()) {
				Assignment assignment = (Assignment) value;
				if (!assignment.isDefault()) lines.add("per=" + assignment.getRate().getTimeUnit());
			}
		}
		ResourceImpl resource = (ResourceImpl) project.getResourcePool().getResourceList().stream()
			.filter(value -> !((ResourceImpl) value).isDefault()).findFirst().orElseThrow();
		lines.add("type=" + resource.getResourceType() + " rate=" + resource.getStandardRate().getValue() + "/"
			+ resource.getStandardRate().getTimeUnit() + " perUse=" + resource.getCostPerUse());
		return String.join("\n", lines);
	}

	private Project roundTrip(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		opened.open(reader.getProject());
		return reader.getProject();
	}
}
