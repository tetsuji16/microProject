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

import java.nio.charset.StandardCharsets;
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

/** A project with cost resources saves, and reopens with the same type, amounts, dates and actuals (#3246). */
class MpoCostResourceRoundTripTest {
	private static final long HOUR = 3_600_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void savesACostResourceWithoutAssignments(@TempDir Path directory) throws Exception {
		Project project = project();
		task(project, "Idle");
		cost(project, "Travel");

		Project reopened = roundTrip(project, directory.resolve("idle.mpo"));

		assertEquals(resources(project), resources(reopened));
	}

	@Test
	void reopeningKeepsTypeAmountsDatesAndActuals(@TempDir Path directory) throws Exception {
		Project project = assignedProject();
		List<String> expectedResources = resources(project);
		List<String> expected = schedule(project);
		assertTrue(expected.stream().anyMatch(line -> line.contains("cost=50.0") && !line.contains("actualCost=0.0")),
			() -> "the example has no cost to lose: " + expected);

		Project reopened = roundTrip(project, directory.resolve("cost.mpo"));

		assertEquals(expectedResources, resources(reopened));
		assertEquals(String.join("\n", expected), String.join("\n", schedule(reopened)));
		reopened.recalculate();
		assertEquals(String.join("\n", expected), String.join("\n", schedule(reopened)), "after recalculation");
		Project again = roundTrip(reopened, directory.resolve("again.mpo"));
		assertEquals(expectedResources, resources(again));
		assertEquals(String.join("\n", expected), String.join("\n", schedule(again)));
	}

	@Test
	void savesAfterEveryChangeOfResourceType(@TempDir Path directory) throws Exception {
		int[] types = { ResourceType.Kind.WORK.code(), ResourceType.Kind.MATERIAL.code(), ResourceType.Kind.COST.code() };
		for (int from : types)
			for (int to : types) {
				Project project = project();
				task(project, "Idle");
				ResourceImpl resource = resource(project, "Changed");
				resource.setResourceType(from);
				resource.setResourceType(to);

				Project reopened = roundTrip(project, directory.resolve(from + "-" + to + ".mpo"));

				assertEquals(resources(project), resources(reopened), from + " to " + to);
			}
	}

	@Test
	void savesAfterAnAssignedWorkResourceBecomesACostResource(@TempDir Path directory) throws Exception {
		Project project = project();
		NormalTask task = task(project, "Changed");
		ResourceImpl resource = resource(project, "Changed");
		assign(project, task, resource, 1.0D);
		resource.setResourceType(ResourceType.Kind.COST.code());
		project.recalculate();
		// The assignment still holds the hours it had as work; a reopened cost assignment holds its units instead.
		List<String> expected = withoutWork(schedule(project));

		Project reopened = roundTrip(project, directory.resolve("changed.mpo"));

		assertEquals(resources(project), resources(reopened));
		assertEquals(String.join("\n", expected), String.join("\n", withoutWork(schedule(reopened))));
	}

	@Test
	void filesWithoutCostResourcesCarryNoCostMarkAndKeepTheirTypes(@TempDir Path directory) throws Exception {
		Project project = project();
		task(project, "Idle");
		resource(project, "Worker");
		resource(project, "Steel").setResourceType(ResourceType.Kind.MATERIAL.code());
		Path file = directory.resolve("plain.mpo");

		Project reopened = roundTrip(project, file);

		assertFalse(new String(MpoArchives.entries(file).get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8)
			.contains("<IsCostResource>1</IsCostResource>"));
		assertEquals(resources(project), resources(reopened));
	}

	@Test
	void writesTheStandardCostResourceElementInPlainXml(@TempDir Path directory) throws Exception {
		Path file = directory.resolve("cost.xml");
		var writer = new MicrosoftImporter();
		writer.setProject(assignedProject());
		writer.setFileName(file.toString());
		writer.exportFile();

		String xml = java.nio.file.Files.readString(file, StandardCharsets.UTF_8);

		assertTrue(xml.contains("<IsCostResource>1</IsCostResource>"));
	}

	private Project assignedProject() throws Exception {
		Project project = project();
		ResourceImpl travel = cost(project, "Travel");
		travel.setStandardRate(new Rate(100.0D, TimeUnit.NON_TEMPORAL));
		travel.setOvertimeRate(new Rate(7.5D, TimeUnit.NON_TEMPORAL));
		travel.setCostPerUse(50.0D);
		CostRate tableB = (CostRate) travel.getCostRateTable(1).getList().getFirst();
		tableB.setStandardRate(new Rate(1.0D / 3.0D, TimeUnit.NON_TEMPORAL));
		tableB.setCostPerUse(5.0D);
		NormalTask other = task(project, "TableB");
		assign(project, other, travel, 1.0D).setCostRateIndex(CostRateIndex.Kind.B);
		int index = 0;
		for (double units : new double[] { 1.0D, 1.0D / 3.0D, 2.0D / 3.0D })
			for (int percent : new int[] { 0, 33, 50, 100 }) {
				NormalTask task = task(project, "T" + index++);
				assign(project, task, travel, units);
				project.recalculate();
				if (percent > 0) task.setPercentComplete(percent == 33 ? 1.0D / 3.0D : percent / 100.0D);
			}
		NormalTask delayed = task(project, "Delayed");
		assign(project, delayed, travel, 1.0D).setDelay(Duration.getInstance(1.0D / 7.0D, TimeUnit.DAYS));
		NormalTask split = task(project, "Split");
		assign(project, split, travel, 1.0D);
		project.recalculate();
		split.split(this, split.getStart() + 2 * HOUR, split.getStart() + 26 * HOUR);
		project.recalculate();
		return project;
	}

	private static List<String> withoutWork(List<String> schedule) {
		return schedule.stream().map(line -> line.replaceFirst(" work=\\d+", "")).toList();
	}

	private Assignment assign(Project project, NormalTask task, ResourceImpl resource, double units) {
		AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), units, 0L, this, true);
		return (Assignment) task.getAssignments().getFirst();
	}

	private static List<String> resources(Project project) {
		List<String> lines = new ArrayList<>();
		for (Object value : project.getResourcePool().getResourceList()) {
			ResourceImpl resource = (ResourceImpl) value;
			if (resource.isDefault()) continue;
			// The unit of a rate of zero says nothing: changing from material leaves it "per hour".
			lines.add(resource.getName() + " type=" + resource.getResourceType() + " standard="
				+ rate(resource.getStandardRate())
				+ " overtime=" + rate(resource.getOvertimeRate())
				+ " perUse=" + resource.getCostPerUse());
		}
		return lines;
	}

	private static String rate(Rate rate) {
		return rate.getValue() == 0.0D ? "0" : rate.getValue() + "/" + rate.getTimeUnit();
	}

	private Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("cost", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask task(Project project, String name) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(5L * 8 * HOUR);
		return task;
	}

	private static ResourceImpl resource(Project project, String name) {
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName(name);
		return resource;
	}

	private static ResourceImpl cost(Project project, String name) {
		ResourceImpl resource = resource(project, name);
		resource.setResourceType(ResourceType.Kind.COST.code());
		return resource;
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
