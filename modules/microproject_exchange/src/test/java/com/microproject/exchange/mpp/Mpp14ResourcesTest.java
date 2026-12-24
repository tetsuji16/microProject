/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.mpxj.Duration;
import org.mpxj.ProjectFile;
import org.mpxj.Relation;
import org.mpxj.RelationType;
import org.mpxj.TimeUnit;
import org.mpxj.mpp.MPPReader;

class Mpp14ResourcesTest {
	@Test
	void summaryCountsNestedWorkOnce() throws Exception {
		var data = new ProjectFile();
		data.setDefaultCalendar(data.addDefaultBaseCalendar());
		var parent = data.addTask();
		parent.setName("Phase");
		parent.setOutlineLevel(1);
		parent.setSummary(true);
		var child = parent.addTask();
		child.setName("Activity");
		child.setOutlineLevel(2);
		for (var task : java.util.List.of(parent, child)) {
			task.setStart(LocalDateTime.of(2025, 1, 6, 8, 0));
			task.setFinish(LocalDateTime.of(2025, 1, 6, 17, 0));
			task.setDuration(Duration.getInstance(1, TimeUnit.DAYS));
			task.setWork(Duration.getInstance(8, TimeUnit.HOURS));
			task.setCost(200);
		}
		data.updateStructure();
		new MppSummary("Project", null).restore(data);
		var output = new ByteArrayOutputStream();
		new Mpp14Writer().write(data, output);
		var read = new MPPReader().read(new ByteArrayInputStream(output.toByteArray()));
		assertEquals(8.0, read.getTaskByUniqueID(0).getWork().getDuration(), 0.001);
		assertEquals(200.0, read.getTaskByUniqueID(0).getCost().doubleValue(), 0.001);
		assertEquals(parent.getUniqueID(), read.getTaskByUniqueID(child.getUniqueID()).getParentTaskUniqueID());
	}

	@Test
	void exportsEditedMaterialResourceWithUnitAndRate() throws Exception {
		var source = java.nio.file.Path.of("testdata/mpxj/project2019/resource-misc-project2019-mpp14.mpp");
		var model = new com.microproject.exchange.mpx.MspImporter()
			.importProject(source.toAbsolutePath().toString(), (v, label) -> {});
		var resource = model.getResourcePool().getResourceList().stream()
			.filter(r -> "Resource 1".equals(r.getName())).findFirst().orElseThrow();
		resource.setResourceTypeKind(com.microproject.model.resource.ResourceType.Kind.MATERIAL);
		resource.setMaterialLabel("kg");
		resource.setStandardRate(new com.microproject.datatype.Rate(125.5, com.microproject.datatype.TimeUnit.NON_TEMPORAL));
		var output = new ByteArrayOutputStream();
		new Mpp14Writer().write(Mpp14Export.snapshot(model), output);
		var read = new MPPReader().read(new ByteArrayInputStream(output.toByteArray()));
		var edited = read.getResourceByUniqueID((int) resource.getUniqueId());
		assertEquals(org.mpxj.ResourceType.MATERIAL, edited.getType());
		assertEquals("kg", edited.getMaterialLabel());
		assertEquals("Code1", edited.getCode());
		assertEquals(125.5, edited.getStandardRate().getAmount(), 0.001);
	}

	@Test
	void resourceAssignmentAndLinkSurviveReadBack() throws Exception {
		ProjectFile project = new ProjectFile();
		var first = project.addTask();
		first.setName("Design");
		first.setStart(LocalDateTime.of(2025, 1, 6, 8, 0));
		first.setFinish(LocalDateTime.of(2025, 1, 6, 17, 0));
		first.setDuration(Duration.getInstance(1, TimeUnit.DAYS));
		var second = project.addTask();
		second.setName("Review");
		second.setStart(LocalDateTime.of(2025, 1, 7, 8, 0));
		second.setFinish(LocalDateTime.of(2025, 1, 7, 17, 0));
		second.setDuration(Duration.getInstance(1, TimeUnit.DAYS));
		var resource = project.addResource();
		resource.setName("Engineer");
		var rates = new org.mpxj.CostRateTable();
		rates.add(new org.mpxj.CostRateTableEntry(org.mpxj.CostRateTableEntry.DEFAULT_ENTRY.getStartDate(),
			org.mpxj.CostRateTableEntry.DEFAULT_ENTRY.getEndDate(), 0, new org.mpxj.Rate(800.0, TimeUnit.DAYS), org.mpxj.Rate.ZERO));
		resource.setCostRateTable(0, rates);
		assertEquals(800.0, resource.getStandardRate().getAmount(), 0.001);
		var assignment = first.addResourceAssignment(resource);
		assignment.setUnits(100);
		assignment.setBaselineStart(10, first.getStart());
		assignment.setBaselineCost(10, 150.5);
		assignment.setBaselineWork(10, Duration.getInstance(6, TimeUnit.HOURS));
		assignment.setWork(Duration.getInstance(8, TimeUnit.HOURS));
		assignment.setStart(first.getStart());
		assignment.setFinish(first.getFinish());
		second.addPredecessor(new Relation.Builder().predecessorTask(first)
			.type(RelationType.FINISH_START).lag(Duration.getInstance(1, TimeUnit.HOURS)));
		var bytes = new ByteArrayOutputStream();
		new Mpp14Writer().write(project, bytes);
		var read = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
		assertEquals("Engineer", read.getResourceByUniqueID(resource.getUniqueID()).getName());
		var hourly = read.getResourceByUniqueID(resource.getUniqueID()).getStandardRate();
		assertEquals(TimeUnit.HOURS, hourly.getUnits());
		assertEquals(100.0, hourly.getAmount(), 0.001);
		var readTask = read.getTaskByUniqueID(first.getUniqueID());
		assertEquals(1, readTask.getResourceAssignments().size());
		var readAssignment = readTask.getResourceAssignments().getFirst();
		assertNotNull(readAssignment.getResource());
		assertEquals(first.getStart(), readAssignment.getBaselineStart(10));
		assertEquals(150.5, readAssignment.getBaselineCost(10).doubleValue(), 0.01);
		assertEquals(6, readAssignment.getBaselineWork(10).getDuration(), 0.01);
		assertEquals(100, readAssignment.getUnits().doubleValue(), 0.01);
		assertEquals(8, readAssignment.getWork().convertUnits(TimeUnit.HOURS, read.getProjectProperties()).getDuration(), 0.01);
		var links = read.getTaskByUniqueID(second.getUniqueID()).getPredecessors();
		assertEquals(1, links.size());
		assertEquals(first.getUniqueID(), links.getFirst().getPredecessorTask().getUniqueID());
		assertEquals(RelationType.FINISH_START, links.getFirst().getType());
		assertEquals(1, links.getFirst().getLag().convertUnits(TimeUnit.HOURS, read.getProjectProperties()).getDuration(), 0.01);
	}
}
