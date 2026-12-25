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

import com.microproject.datatype.Duration;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** A material assignment saves and reopens with its quantity, dates, cost and baselines, however it was edited (#3247). */
class MpoMaterialAssignmentRoundTripTest {
	private static final long HOUR = 3_600_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void keepsABaseline(@TempDir Path directory) throws Exception {
		Project project = project();
		for (int percent : new int[] { 0, 50, 100 }) {
			NormalTask task = task(project, "T" + percent);
			assign(project, task, material(project, "M" + percent), 3.5D);
			project.recalculate();
			if (percent > 0) task.setPercentComplete(percent / 100.0D);
			task.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		}
		NormalTask shaped = task(project, "Shaped");
		assign(project, shaped, material(project, "Shaped"), 3.5D).setWorkContourType(ContourTypes.BELL);
		NormalTask timed = task(project, "Timed");
		assign(project, timed, material(project, "Timed"), 1.0D)
			.setRate(new Rate(5.0D / Duration.timeUnitFactor(TimeUnit.DAYS), TimeUnit.DAYS));
		project.recalculate();
		shaped.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		timed.saveCurrentToSnapshot(Integer.valueOf(Snapshottable.BASELINE));
		check(project, directory);
	}

	@Test
	void keepsAWorkResourceThatBecameMaterial(@TempDir Path directory) throws Exception {
		Project project = project();
		for (int percent : new int[] { 0, 50, 100 }) {
			NormalTask task = task(project, "T" + percent);
			ResourceImpl resource = resource(project, "M" + percent);
			assign(project, task, resource, 1.0D);
			project.recalculate();
			if (percent > 0) task.setPercentComplete(percent / 100.0D);
			resource.setResourceType(ResourceType.Kind.MATERIAL.code());
		}
		project.recalculate();
		check(project, directory);
	}

	@Test
	void keepsAConsumptionPerTime(@TempDir Path directory) throws Exception {
		Project project = project();
		int index = 0;
		for (int unit : new int[] { TimeUnit.MINUTES, TimeUnit.HOURS, TimeUnit.DAYS, TimeUnit.WEEKS, TimeUnit.MONTHS }) {
			NormalTask task = task(project, "T" + index);
			assign(project, task, material(project, "M" + index++), 1.0D)
				.setRate(new Rate(5.0D / 3.0D / Duration.timeUnitFactor(unit), unit));
		}
		project.recalculate();
		check(project, directory);
	}

	@Test
	void keepsTheContourThatEditingTheConsumptionAfterProgressLeaves(@TempDir Path directory) throws Exception {
		Project project = project();
		double day = Duration.timeUnitFactor(TimeUnit.DAYS);
		for (int percent : new int[] { 33, 50 }) {
			NormalTask task = task(project, "T" + percent);
			Assignment assignment = assign(project, task, material(project, "M" + percent), 1.0D);
			assignment.setRate(new Rate(5.0D / day, TimeUnit.DAYS));
			project.recalculate();
			task.setPercentComplete(percent / 100.0D);
			assignment.setRate(new Rate(7.0D / day, TimeUnit.DAYS));
			assertTrue(assignment.getWorkContour().isPersonal(), "the edit leaves a personal contour");
		}
		project.recalculate();
		check(project, directory);
	}

	@Test
	void keepsALevelingDelay(@TempDir Path directory) throws Exception {
		Project project = project();
		NormalTask task = task(project, "Leveled");
		assign(project, task, material(project, "M"), 2.0D)
			.setLevelingDelay(Duration.getInstance(1.0D, TimeUnit.DAYS));
		project.recalculate();
		check(project, directory);
	}

	@Test
	void keepsAContour(@TempDir Path directory) throws Exception {
		Project project = project();
		for (int contour : new int[] { ContourTypes.BACK_LOADED, ContourTypes.BELL, ContourTypes.PLATEAU }) {
			NormalTask task = task(project, "T" + contour);
			assign(project, task, material(project, "M" + contour), 3.5D).setWorkContourType(contour);
		}
		project.recalculate();
		check(project, directory);
	}

	@Test
	void keepsEveryCombination(@TempDir Path directory) throws Exception {
		Project project = project();
		ResourceImpl material = material(project, "M");
		int index = 0;
		for (int contour : new int[] { ContourTypes.FLAT, ContourTypes.BACK_LOADED, ContourTypes.BELL })
			for (double quantity : new double[] { 1.0D, 1.0D / 3.0D })
				for (int percent : new int[] { 0, 33, 100 })
					for (int delay = 0; delay < 4; delay++)
						for (boolean perDay : new boolean[] { false, true }) {
							NormalTask task = task(project, "T" + index++);
							Assignment assignment = assign(project, task, material, quantity);
							if (perDay)
								assignment.setRate(new Rate(quantity / Duration.timeUnitFactor(TimeUnit.DAYS), TimeUnit.DAYS));
							if (contour != ContourTypes.FLAT) assignment.setWorkContourType(contour);
							if (delay == 1) assignment.setDelay(Duration.getInstance(1.0D / 7.0D, TimeUnit.DAYS));
							if (delay == 2) assignment.setLevelingDelay(Duration.getInstance(1.0D / 7.0D, TimeUnit.DAYS));
							project.recalculate();
							if (delay == 3) {
								project.recalculate();
								task.split(this, task.getStart() + 2 * HOUR, task.getStart() + 26 * HOUR);
								project.recalculate();
							}
							if (percent > 0) task.setPercentComplete(percent == 33 ? 1.0D / 3.0D : percent / 100.0D);
						}
		project.recalculate();
		check(project, directory);
	}

	@Test
	void anAssignmentWithoutTheseEditsIsWrittenWithFixedUnitsAsBefore(@TempDir Path directory) throws Exception {
		Project project = project();
		assign(project, task(project, "Plain"), material(project, "M"), 3.5D);
		project.recalculate();
		Path file = directory.resolve("plain.mpo");
		List<String> expected = state(project);

		Project reopened = roundTrip(project, file);

		String xml = new String(MpoArchives.entries(file).get(MpoFileImporter.PROJECT_ENTRY),
			java.nio.charset.StandardCharsets.UTF_8);
		assertFalse(xml.contains("<RateScale>"), "no consumption per time");
		assertFalse(xml.contains("<Baseline>"), "no baseline");
		assertEquals(expected, state(reopened));
		// A file from before the assignment values carried material assignments.
		Path older = directory.resolve("older.mpo");
		MpoArchives.rewrite(file, older, MpoAssignmentExactValues.ENTRY, null);
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(older.toString());
		reader.importFile();
		opened.open(reader.getProject());
		assertEquals(expected, state(reader.getProject()));
	}

	private void check(Project project, Path directory) throws Exception {
		// The hours a former work resource leaves behind are not a quantity; a reopened assignment holds its units.
		List<String> expected = state(project);
		Project reopened = roundTrip(project, directory.resolve("first.mpo"));
		assertEquals(String.join("\n", expected), String.join("\n", state(reopened)));
		reopened.recalculate();
		assertEquals(String.join("\n", expected), String.join("\n", state(reopened)), "after recalculation");
		assertEquals(String.join("\n", expected),
			String.join("\n", state(roundTrip(reopened, directory.resolve("second.mpo")))));
	}

	private static List<String> state(Project project) {
		List<String> lines = new ArrayList<>(schedule(project).stream()
			.map(line -> line.replaceFirst(" work=\\d+", "")).toList());
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			NormalTask task = (NormalTask) tasks.next();
			for (Object value : task.getAssignments()) {
				Assignment assignment = (Assignment) value;
				if (assignment.isDefault()) continue;
				StringBuilder line = new StringBuilder(assignment.getResource().getName() + " per="
					// The percentage a former work resource leaves behind says nothing about a quantity.
					+ (assignment.getRate().getTimeUnit() == TimeUnit.PERCENT ? TimeUnit.NON_TEMPORAL
						: assignment.getRate().getTimeUnit()) + " quantity=" + assignment.getUnits());
				line.append(" contour=" + assignment.storedWorkContour());
				Assignment baseline = assignment.getBaselineAssignment(Integer.valueOf(0), false);
				if (baseline != null)
					line.append(" baseline=" + baseline.getStart() + ".." + baseline.getEnd() + " units=" + baseline.getUnits()
						+ " work=" + baseline.getWork(null) + " cost=" + baseline.getCost(null));
				lines.add(line.toString());
			}
		}
		return lines;
	}

	private Assignment assign(Project project, NormalTask task, ResourceImpl resource, double units) {
		AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), units, 0L, this, true);
		return (Assignment) task.getAssignments().getFirst();
	}

	private Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("material", undo), undo);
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

	private static ResourceImpl material(Project project, String name) {
		ResourceImpl resource = resource(project, name);
		resource.setResourceType(ResourceType.Kind.MATERIAL.code());
		resource.setStandardRate(new Rate(100.0D, TimeUnit.NON_TEMPORAL));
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
