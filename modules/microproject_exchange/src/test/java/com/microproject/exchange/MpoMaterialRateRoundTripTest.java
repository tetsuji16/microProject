/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static com.microproject.exchange.MpoAssignmentValuesRoundTripTest.schedule;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.HasTimeDistributedData;
import com.microproject.model.costing.CostRate;
import com.microproject.model.costing.CostRateIndex;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** No way of changing a material resource's rates leaves a project that cannot be saved (#3281). */
class MpoMaterialRateRoundTripTest {
	private static final long HOUR = 3_600_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void materialAndCostResourcesHaveNoOvertimeRate() {
		Project project = project();
		for (ResourceType.Kind kind : new ResourceType.Kind[] { ResourceType.Kind.MATERIAL, ResourceType.Kind.COST }) {
			ResourceImpl resource = resource(project, kind.name(), ResourceType.Kind.WORK);
			assertFalse(resource.isReadOnlyOvertimeRate(null));
			resource.setResourceTypeKind(kind);
			assertTrue(resource.isReadOnlyOvertimeRate(null), kind + " cell");
			assertTrue(row(resource, 1).isReadOnlyOvertimeRate(null), kind + " rate table");

			resource.setOvertimeRate(new Rate(5.0D, TimeUnit.NON_TEMPORAL));
			row(resource, 1).setOvertimeRate(new Rate(5.0D, TimeUnit.HOURS));

			assertEquals(0.0D, resource.getOvertimeRate().getValue());
			assertEquals(0.0D, row(resource, 1).getOvertimeRate().getValue());
		}
	}

	@Test
	void savesWhateverWasDoneToTheRatesOfAMaterialResource(@TempDir Path directory) throws Exception {
		Project project = project();
		ResourceImpl material = resource(project, "M", ResourceType.Kind.MATERIAL);
		// The resource sheet and resource information set the resource's own rates.
		material.setStandardRate(new Rate(100.0D, TimeUnit.NON_TEMPORAL));
		material.setOvertimeRate(new Rate(5.0D, TimeUnit.HOURS));
		// The cost rate table sets a row's, where a typed "20/h" keeps its time unit.
		CostRate tableB = row(material, 1);
		tableB.setStandardRate(new Rate(20.0D / HOUR, TimeUnit.HOURS));
		tableB.setOvertimeRate(new Rate(7.0D / HOUR, TimeUnit.HOURS));
		assign(project, material, "A");
		((Assignment) assign(project, material, "B").getAssignments().getFirst()).setCostRateIndex(CostRateIndex.Kind.B);
		project.recalculate();

		assertSameAfterReopening(project, directory.resolve("edited.mpo"));
	}

	@Test
	void savesAWorkResourceWithRatesInEveryTableThatBecameMaterial(@TempDir Path directory) throws Exception {
		Project project = project();
		ResourceImpl resource = resource(project, "W", ResourceType.Kind.WORK);
		resource.setStandardRate(new Rate(100.0D / HOUR, TimeUnit.HOURS));
		for (int table = 1; table < 5; table++) {
			row(resource, table).setStandardRate(new Rate(table * 10.0D / HOUR, TimeUnit.HOURS));
			row(resource, table).setOvertimeRate(new Rate(table * 15.0D / HOUR, TimeUnit.HOURS));
		}
		((Assignment) assign(project, resource, "C").getAssignments().getFirst()).setCostRateIndex(CostRateIndex.Kind.C);

		resource.setResourceTypeKind(ResourceType.Kind.MATERIAL);
		project.recalculate();
		assertSameAfterReopening(project, directory.resolve("changed.mpo"));

		// Going back gives the other tables their work rates again.
		resource.setResourceTypeKind(ResourceType.Kind.WORK);
		assertEquals(30.0D / HOUR, row(resource, 2).getOvertimeRate().getValue() / 1.0D, 1.0e-12);
		assertEquals(TimeUnit.HOURS, row(resource, 2).getStandardRate().getTimeUnit());
	}

	/** Cost cells are read-only, and only a saved baseline takes a time-phased cost of its own. */
	@Test
	void theCostContourOfACurrentAssignmentCannotBecomePersonal(@TempDir Path directory) throws Exception {
		Project project = project();
		ResourceImpl material = resource(project, "M", ResourceType.Kind.MATERIAL);
		Assignment assignment = (Assignment) assign(project, material, "A").getAssignments().getFirst();
		for (Object type : new Object[] { HasTimeDistributedData.COST, HasTimeDistributedData.ACTUAL_COST }) {
			try {
				assignment.setInterval(type, assignment.getStart(), assignment.getEnd(), 500.0D);
			} catch (IllegalStateException | IllegalArgumentException refused) {
				// Only a baseline accepts one.
			}
			assertFalse(assignment.getCostContour().isPersonal(), String.valueOf(type));
		}
		assertSameAfterReopening(project, directory.resolve("cost.mpo"));
	}

	private void assertSameAfterReopening(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		opened.open(reader.getProject());
		assertEquals(String.join("\n", state(project)), String.join("\n", state(reader.getProject())));
	}

	private static List<String> state(Project project) {
		List<String> lines = new ArrayList<>(schedule(project));
		for (Object value : project.getResourcePool().getResourceList()) {
			ResourceImpl resource = (ResourceImpl) value;
			if (resource.isDefault()) continue;
			for (int table = 0; table < 5; table++) {
				CostRate row = row(resource, table);
				lines.add(resource.getName() + " table " + table + " standard=" + row.getStandardRate().getValue() + "/"
					+ row.getStandardRate().getTimeUnit() + " overtime=" + row.getOvertimeRate().getValue());
			}
		}
		return lines;
	}

	private static CostRate row(ResourceImpl resource, int table) {
		return (CostRate) resource.getCostRateTable(table).getList().getFirst();
	}

	private Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("rates", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static ResourceImpl resource(Project project, String name, ResourceType.Kind kind) {
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName(name);
		resource.setResourceTypeKind(kind);
		return resource;
	}

	private NormalTask assign(Project project, ResourceImpl resource, String name) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(5L * 8 * HOUR);
		AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), 2.0D, 0L, this, true);
		return task;
	}
}
