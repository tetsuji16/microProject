/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** A machine is a separate category that is scheduled, priced and leveled as a work resource (#3724). */
class MachineResourceTest {
	private static final long HOUR = 3_600_000L;
	private static final double PER_HOUR = 1.0D / HOUR;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void hasTimeRatesACalendarAndNoMaterialLabel() {
		ResourceImpl machine = resource(project(), ResourceType.Kind.MACHINE);
		machine.setStandardRate(new Rate(10.0D * PER_HOUR, TimeUnit.HOURS));

		assertTrue(machine.isLabor());
		assertFalse(machine.isMaterial());
		assertEquals(ResourceType.Kind.MACHINE, machine.getResourceTypeKind());
		assertEquals(TimeUnit.HOURS, machine.getStandardRate().getTimeUnit());
		assertFalse(machine.fieldHideBaseCalendar(null));
		assertFalse(machine.fieldHideOvertimeRate(null));
	}

	@Test
	void onlyAMaterialHasAnEditableMaterialLabel() {
		Project project = project();
		for (ResourceType.Kind kind : ResourceType.Kind.values())
			assertEquals(kind != ResourceType.Kind.MATERIAL,
				resource(project, kind).isReadOnlyMaterialLabel(null), kind.name());
	}

	@Test
	void costsAndSchedulesLikeAWorkResource() {
		String work = scheduled(ResourceType.Kind.WORK), machine = scheduled(ResourceType.Kind.MACHINE);

		// 2 machines at 10 an hour for 40 hours, half of it done.
		assertTrue(work.startsWith("cost=800.0 actual=400.0 work=" + 80L * HOUR), work);
		assertEquals(work, machine);
	}

	@Test
	void changingBetweenWorkAndMachineKeepsRatesAndAssignments() {
		Project project = project();
		ResourceImpl resource = resource(project, ResourceType.Kind.WORK);
		resource.setStandardRate(new Rate(10.0D * PER_HOUR, TimeUnit.HOURS));
		NormalTask task = task(project);
		assign(task, resource, 2.0D);
		project.recalculate();
		String before = state(task);

		for (var kind : List.of(ResourceType.Kind.MACHINE, ResourceType.Kind.WORK)) {
			resource.setResourceTypeKind(kind);
			project.recalculate();
			assertEquals(before, state(task), kind.name());
			assertEquals(TimeUnit.HOURS, resource.getStandardRate().getTimeUnit(), kind.name());
		}
	}

	@Test
	void isLeveledLikeAWorkResource() {
		assertEquals(1, leveledChanges(ResourceType.Kind.WORK));
		assertEquals(1, leveledChanges(ResourceType.Kind.MACHINE));
		assertEquals(0, leveledChanges(ResourceType.Kind.MATERIAL));
	}

	@Test
	void savingKeepsTheRatesCostAndSchedule(@TempDir Path directory) throws Exception {
		Project project = project();
		ResourceImpl machine = resource(project, ResourceType.Kind.MACHINE);
		machine.setStandardRate(new Rate(10.0D * PER_HOUR, TimeUnit.HOURS));
		machine.setCostPerUse(5.0D);
		NormalTask task = task(project);
		assign(task, machine, 2.0D);
		project.recalculate();
		String before = state(task);

		Path file = directory.resolve("machine.mpo");
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		opened.open(reader.getProject());

		NormalTask reopened = (NormalTask) reader.getProject().getTaskOutlineIterator().next();
		assertEquals(before, state(reopened));
	}

	@Test
	void standardXmlHasTheMachineAsAWorkResource(@TempDir Path directory) throws Exception {
		Project project = project();
		ResourceImpl machine = resource(project, ResourceType.Kind.MACHINE);
		machine.setStandardRate(new Rate(10.0D * PER_HOUR, TimeUnit.HOURS));
		assign(task(project), machine, 2.0D);
		project.recalculate();
		Path file = directory.resolve("machine.xml");
		var writer = new MicrosoftImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();

		var exported = new org.mpxj.mspdi.MSPDIReader().read(file.toFile()).getResources().stream()
			.filter(resource -> "MACHINE".equals(resource.getName())).findFirst().orElseThrow();

		assertEquals(org.mpxj.ResourceType.WORK, exported.getType());
		assertEquals(10.0D, exported.getStandardRate().getAmount(), 0.001D);
		assertEquals(org.mpxj.TimeUnit.HOURS, exported.getStandardRate().getUnits());
	}

	/** Earlier versions gave a machine a price per unit and a quantity, which a POD file can still hold. */
	@Test
	void aMachineWithAnEarlierPricePerUnitKeepsItsCost() {
		Project project = project();
		ResourceImpl machine = resource(project, ResourceType.Kind.MACHINE);
		NormalTask task = task(project);
		assign(task, machine, 2.0D);
		((com.microproject.model.costing.CostRate) machine.getCostRateTable(0).getList().getFirst())
			.setStandardRate(new Rate(10.0D, TimeUnit.NON_TEMPORAL));
		((Assignment) task.getAssignments().getFirst()).setRateUnit(TimeUnit.NON_TEMPORAL);
		project.recalculate();

		assertEquals(20.0D, task.getCost(null), 0.001D);
	}

	private String scheduled(ResourceType.Kind kind) {
		Project project = project();
		ResourceImpl resource = resource(project, kind);
		resource.setStandardRate(new Rate(10.0D * PER_HOUR, TimeUnit.HOURS));
		NormalTask task = task(project);
		assign(task, resource, 2.0D);
		project.recalculate();
		task.setPercentComplete(0.5D);
		return state(task);
	}

	private int leveledChanges(ResourceType.Kind kind) {
		Project project = project();
		ResourceImpl resource = resource(project, kind);
		assign(task(project), resource, 1.0D);
		assign(task(project), resource, 1.0D);
		project.recalculate();
		return new ResourceLevelingService().preview(project, List.of(resource), new ResourceLevelingService.Options(
			ResourceLevelingService.Order.ID_ONLY, false, true, Long.MIN_VALUE, Long.MAX_VALUE, false,
			ResourceLevelingService.Sensitivity.DAY, false, false)).changes().size();
	}

	private static String state(NormalTask task) {
		Assignment assignment = (Assignment) task.getAssignments().getFirst();
		return "cost=" + Math.round(task.getCost(null) * 100.0D) / 100.0D
			+ " actual=" + Math.round(task.getActualCost(null) * 100.0D) / 100.0D
			+ " work=" + com.microproject.datatype.Duration.millis(assignment.getWork(null))
			+ " units=" + assignment.getUnits() + " temporal=" + assignment.isTemporal()
			+ " length=" + (task.getEnd() - task.getStart());
	}

	private Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("machine", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask task(Project project) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Task");
		task.setDuration(5L * 8 * HOUR);
		return task;
	}

	private static ResourceImpl resource(Project project, ResourceType.Kind kind) {
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName(kind.name());
		resource.setResourceTypeKind(kind);
		return resource;
	}

	private void assign(NormalTask task, ResourceImpl resource, double units) {
		AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), units, 0L, this, true);
	}
}
