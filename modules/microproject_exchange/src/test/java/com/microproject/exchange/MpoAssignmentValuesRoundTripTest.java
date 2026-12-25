/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.costing.CostRate;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Saving and reopening changes no date, work or cost, however awkward the values (#3224). */
class MpoAssignmentValuesRoundTripTest {
	private static final long HOUR = 3_600_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void reopeningKeepsTheWholeSchedule(@TempDir Path directory) throws Exception {
		Project project = awkwardProject();
		List<String> expected = schedule(project);
		Project reopened = roundTrip(project, directory.resolve("first.mpo"));
		assertEquals(String.join("\n", expected), String.join("\n", schedule(reopened)));
		reopened.recalculate();
		assertEquals(String.join("\n", expected), String.join("\n", schedule(reopened)), "after recalculation");
		assertEquals(String.join("\n", expected),
			String.join("\n", schedule(roundTrip(reopened, directory.resolve("second.mpo")))));
	}

	@Test
	void costRateTablesKeepTheirCostThroughPlainXml(@TempDir Path directory) throws Exception {
		Project project = tableProject();
		List<String> expected = costs(project);
		Path file = directory.resolve("tables.xml");
		var writer = new MicrosoftImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		var reader = new MicrosoftImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		assertEquals(expected, costs(opened.open(reader.getProject())));
		assertEquals(expected, costs(roundTrip(project, directory.resolve("tables.mpo"))));
	}

	@Test
	void unknownCostRateTableOpensAsTableA(@TempDir Path directory) throws Exception {
		Project project = tableProject();
		Path file = directory.resolve("tables.mpo");
		roundTrip(project, file);
		String xml = new String(MpoArchives.entries(file).get("content.xml"), StandardCharsets.UTF_8);
		String unknown = xml.replaceAll("<CostRateTable>[1-4]</CostRateTable>", "<CostRateTable>9</CostRateTable>");
		assertNotEquals(xml, unknown);
		Path edited = directory.resolve("unknown.mpo");
		MpoArchives.rewrite(file, edited, "content.xml", unknown.getBytes(StandardCharsets.UTF_8));
		assertTrue(costs(open(edited)).stream().allMatch(line -> line.startsWith(" table=0")));
	}

	@Test
	void fileWithoutTheEntryOpensAsBeforeAndAnEditedAssignmentWins(@TempDir Path directory) throws Exception {
		Project project = tableProject();
		Assignment assignment = first(project);
		assignment.adjustRemainingUnits(1.0D / 3.0D, assignment.getUnits(), true, false);
		assignment.setRequestDemandType(2);
		project.recalculate();
		Path file = directory.resolve("values.mpo");
		roundTrip(project, file);
		Path older = directory.resolve("older.mpo");
		MpoArchives.rewrite(file, older, MpoAssignmentExactValues.ENTRY, null);
		Assignment rounded = first(open(older));
		assertEquals(0.3333D, rounded.getUnits());
		assertEquals(0, rounded.getRequestDemandType());
		// Another program changes the units in content.xml and keeps the entry.
		String xml = new String(MpoArchives.entries(file).get("content.xml"), StandardCharsets.UTF_8);
		Path edited = directory.resolve("edited.mpo");
		MpoArchives.rewrite(file, edited, "content.xml",
			xml.replace("<Units>0.3333</Units>", "<Units>0.5</Units>").getBytes(StandardCharsets.UTF_8));
		Assignment changed = first(open(edited));
		assertEquals(0.5D, changed.getUnits());
		assertEquals(2, changed.getRequestDemandType());
	}

	private Project tableProject() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("tables", undo), undo);
		project.initialize(false, false);
		for (int table = 1; table < 5; table++) {
			ResourceImpl resource = project.getResourcePool().newResourceInstance();
			resource.setName("table " + table);
			resource.setUniqueId(322600L + table);
			for (int index = 0; index < 5; index++) {
				CostRate rate = (CostRate) resource.getCostRateTable(index).getList().getFirst();
				rate.setStandardRate(new Rate((index + 1) * 10.0D / HOUR, TimeUnit.HOURS));
			}
			AssignmentService.getInstance()
				.newAssignment(task(project, "table " + table, 20L + table), resource, 1.0D, 0L, this)
				.setCostRateIndex(table);
		}
		project.recalculate();
		return project;
	}

	private static Assignment first(Project project) {
		NormalTask task = (NormalTask) project.getTaskOutlineIterator().next();
		return (Assignment) task.getAssignments().getFirst();
	}

	private static List<String> costs(Project project) {
		return schedule(project).stream().filter(line -> line.startsWith("  "))
			.map(line -> line.substring(line.indexOf(" table="))).toList();
	}

	Project awkwardProject() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("awkward", undo), undo);
		project.initialize(false, false);
		Assignment thirds = add(project, "thirds", 1L, 1.0D / 3.0D);
		thirds.setCostRateIndex(1);
		thirds.setRequestDemandType(2);
		Assignment subSecond = add(project, "sub-second", 2L, 1.0D);
		subSecond.setWork(36_123_456L, null);
		subSecond.setCostRateIndex(2);
		Assignment leveled = add(project, "leveled", 3L, 1.0D);
		leveled.setLevelingDelay(Duration.getInstance(1.0D / 7.0D, TimeUnit.DAYS));
		leveled.setDelay(Duration.getInstance(1.0D / 7.0D, TimeUnit.DAYS));
		leveled.setCostRateIndex(3);
		Assignment contoured = add(project, "contoured", 4L, 2.0D / 7.0D);
		contoured.setWorkContourType(ContourTypes.BACK_LOADED);
		contoured.setCostRateIndex(4);
		Assignment started = add(project, "started", 5L, 1.0D / 3.0D);
		started.setActualWork(3_600_420L, null);
		started.setCostRateIndex(1);
		Assignment split = add(project, "split", 6L, 2.0D / 3.0D);
		split.setCostRateIndex(2);
		NormalTask splitTask = (NormalTask) split.getTask();
		project.recalculate();
		splitTask.split(this, splitTask.getStart() + 2 * HOUR, splitTask.getStart() + 26 * HOUR);
		Assignment edited = add(project, "personal contour", 7L, 1.0D / 3.0D);
		edited.setWorkContourType(ContourTypes.BELL);
		edited.setActualWork(3_660_000L, null);
		edited.setWork(50L * HOUR + 7L * 60_000L, null);
		Assignment finished = add(project, "finished", 8L, 1.0D / 7.0D);
		finished.setPercentComplete(1.0D);
		finished.setCostRateIndex(4);
		Assignment just = add(project, "just started", 9L, 2.0D / 7.0D);
		just.setActualStart(just.getStart());
		ResourceImpl material = resource(project, "material", 300L, ResourceType.MATERIAL);
		NormalTask materialTask = task(project, "material task", 10L);
		Assignment quantity = AssignmentService.getInstance().newAssignment(materialTask, material, 7.0D, 0L, this);
		quantity.setRate(new Rate(7.0D, TimeUnit.NON_TEMPORAL));
		quantity.setCostRateIndex(2);
		quantity.setRequestDemandType(1);
		// Two resources of different rates and fractions on one task.
		NormalTask shared = (NormalTask) thirds.getTask();
		ResourceImpl second = resource(project, "second", 200L);
		AssignmentService.getInstance().newAssignment(shared, second, 1.0D / 7.0D, 0L, this);
		project.recalculate();
		return project;
	}

	private Assignment add(Project project, String name, long id, double units) {
		NormalTask task = task(project, name, id);
		ResourceImpl resource = resource(project, name, id);
		return AssignmentService.getInstance().newAssignment(task, resource, units, 0L, this);
	}

	private static NormalTask task(Project project, String name, long id) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setUniqueId(322400L + id);
		task.setDuration(5L * 8 * HOUR);
		return task;
	}

	private static ResourceImpl resource(Project project, String name, long id) {
		return resource(project, name, id, ResourceType.WORK);
	}

	private static ResourceImpl resource(Project project, String name, long id, int type) {
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName(name);
		resource.setUniqueId(322500L + id);
		resource.setResourceType(type);
		for (int table = 0; table < 5; table++) {
			CostRate rate = (CostRate) resource.getCostRateTable(table).getList().getFirst();
			rate.setStandardRate(type == ResourceType.MATERIAL
				? new Rate((table + 1) * 2.5D, TimeUnit.NON_TEMPORAL)
				: new Rate((table + 1) * (10.1234567D + id % 7) / HOUR, TimeUnit.HOURS));
			rate.setCostPerUse(table * 3.125D);
		}
		return resource;
	}

	static List<String> schedule(Project project) {
		List<String> lines = new ArrayList<>();
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			if (!(tasks.next() instanceof NormalTask task)) continue;
			lines.add(task.getName() + " start=" + task.getStart() + " end=" + task.getEnd() + " duration="
				+ Duration.millis(task.getDuration()) + " work=" + task.getWork(null) + " actualWork="
				+ task.getActualWork(null) + " cost=" + money(task.getCost(null)) + " actualCost="
				+ money(task.getActualCost(null)));
			for (Object value : task.getAssignments()) {
				Assignment a = (Assignment) value;
				if (a.isDefault()) continue;
				lines.add("  " + a.getResource().getName() + " start=" + a.getStart() + " end=" + a.getEnd()
					+ " work=" + a.getWork(null) + " actualWork=" + a.getActualWork(null) + " remaining="
					+ a.getRemainingWork(null) + " units=" + a.getUnits() + " delay=" + Duration.millis(a.getDelay())
					+ " levelingDelay=" + Duration.millis(a.getLevelingDelay()) + " contour=" + a.getWorkContourType()
					+ " table=" + a.getCostRateIndex() + " demand=" + a.getRequestDemandType() + " cost="
					+ money(a.getCost(null)) + " actualCost=" + money(a.getActualCost(null)));
			}
		}
		return lines;
	}

	private static String money(double value) {
		return String.format(java.util.Locale.ROOT, "%.6f", value);
	}

	Project roundTrip(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		return open(path);
	}

	private Project open(Path path) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		Project reopened = reader.getProject();
		opened.open(reopened);
		return reopened;
	}
}
