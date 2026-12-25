/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.mpx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.Duration;
import org.mpxj.ProjectFile;
import org.mpxj.TimeUnit;
import org.mpxj.mspdi.MSPDIWriter;

import com.microproject.exchange.MicrosoftImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;

/** The amounts of a cost resource without a rate, which Microsoft Project keeps on each assignment (#3290). */
class CostResourceAmountImportTest {
	private static final LocalDateTime MONDAY = LocalDateTime.of(2026, 3, 2, 8, 0);
	private static final LocalDateTime FRIDAY = LocalDateTime.of(2026, 3, 6, 17, 0);
	/** Task name, cost, actual cost, fixed cost of the task. */
	private static final Object[][] TASKS = {
		{ "Planned", 500.0D, 0.0D, 0.0D },
		{ "Started", 1234567.89D, 400000.0D, 25.0D },
		{ "Done", 300.0D, 300.0D, 0.0D },
		{ "Third", 100.0D, 33.33D, 0.0D },
		{ "Free", 0.0D, 0.0D, 10.0D },
	};

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void openingXmlKeepsTheAmounts(@TempDir Path directory) throws Exception {
		Project project = openXml(write(microsoftFile(), directory.resolve("microsoft.xml")));

		assertAmounts(project);

		// The amount is the units, so it stays editable.
		Assignment assignment = (Assignment) tasks(project).getFirst().getAssignments().getFirst();
		assignment.forceUnits(700.0D);
		assertEquals(700.0D, assignment.getCost(null), 0.005D);
	}

	@Test
	void savingToMpoAndXmlKeepsTheAmounts(@TempDir Path directory) throws Exception {
		Project project = openXml(write(microsoftFile(), directory.resolve("microsoft.xml")));

		Path mpo = directory.resolve("saved.mpo");
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(mpo.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(mpo.toString());
		reader.importFile();
		opened.open(reader.getProject());
		assertAmounts(reader.getProject());

		Path xml = directory.resolve("saved.xml");
		var xmlWriter = new MicrosoftImporter();
		xmlWriter.setProject(project);
		xmlWriter.setFileName(xml.toString());
		xmlWriter.exportFile();
		assertAmounts(openXml(xml));
	}

	/** An MPP file is read into the same MPXJ model and imported by the same steps. */
	@Test
	void anMppFileGoesTheSameWay() throws Exception {
		ProjectFile source = microsoftFile();
		source.getProjectProperties().setMppFileType(Integer.valueOf(14));
		MspImporter importer = new MspImporter();
		importer.mpxProjectFile = source;

		Project project = load(importer);
		opened.open(project);

		assertAmounts(project);
		assertTrue(importer.getImportWarnings().isEmpty(), () -> String.valueOf(importer.getImportWarnings()));
	}

	@Test
	void saysSoWhenAnAmountCannotBeKept() throws Exception {
		ProjectFile source = microsoftFile();
		// More spent than the whole amount has no place in price times units.
		org.mpxj.ResourceAssignment overrun = source.getResourceAssignments().get(2);
		overrun.setActualCost(Double.valueOf(450.0D));
		MspImporter importer = new MspImporter();
		importer.mpxProjectFile = source;

		load(importer);

		assertTrue(importer.getImportWarnings().stream().anyMatch(warning -> warning.contains("Done (Travel)")),
			() -> String.valueOf(importer.getImportWarnings()));
	}

	private static Project load(MspImporter importer) throws Exception {
		java.lang.reflect.Method load = MspImporter.class.getDeclaredMethod("importProject_", MspImporter.ProgressClosure.class);
		load.setAccessible(true);
		return (Project) load.invoke(importer, (MspImporter.ProgressClosure) (value, label) -> { });
	}

	private static void assertAmounts(Project project) {
		double total = 0.0D;
		double expectedTotal = 0.0D;
		List<NormalTask> tasks = tasks(project);
		assertEquals(TASKS.length, tasks.size());
		for (int index = 0; index < TASKS.length; index++) {
			Object[] expected = TASKS[index];
			NormalTask task = tasks.get(index);
			double cost = (Double) expected[1];
			double actual = (Double) expected[2];
			double fixed = (Double) expected[3];
			Assignment assignment = (Assignment) task.getAssignments().getFirst();
			assertEquals(ResourceType.Kind.COST, ((ResourceImpl) assignment.getResource()).getResourceTypeKind());
			assertEquals(cost, assignment.getCost(null), 0.005D, expected[0] + " cost");
			assertEquals(actual, assignment.getActualCost(null), 0.005D, expected[0] + " actual cost");
			assertEquals(cost - actual, assignment.getRemainingCost(null), 0.005D, expected[0] + " remaining cost");
			assertEquals(cost + fixed, task.getCost(null), 0.005D, expected[0] + " task cost");
			total += task.getCost(null);
			expectedTotal += cost + fixed;
		}
		assertEquals(expectedTotal, total, 0.01D, "project total");
	}

	private static List<NormalTask> tasks(Project project) {
		List<NormalTask> tasks = new ArrayList<>();
		for (java.util.Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();)
			if (iterator.next() instanceof NormalTask task && !task.isSummary()) tasks.add(task);
		return tasks;
	}

	private static List<Assignment> assignments(Project project) {
		return tasks(project).stream().map(task -> (Assignment) task.getAssignments().getFirst()).toList();
	}

	/** A file as Microsoft Project writes one: no rate on the cost resource, an amount on each assignment. */
	private static ProjectFile microsoftFile() {
		ProjectFile file = new ProjectFile();
		file.getProjectProperties().setStartDate(MONDAY);
		file.getProjectProperties().setMinutesPerDay(Integer.valueOf(480));
		org.mpxj.ProjectCalendar calendar = file.addDefaultBaseCalendar();
		file.getProjectProperties().setDefaultCalendar(calendar);
		org.mpxj.Resource travel = file.addResource();
		travel.setName("Travel");
		travel.setType(org.mpxj.ResourceType.COST);
		for (Object[] row : TASKS) {
			org.mpxj.Task task = file.addTask();
			task.setName((String) row[0]);
			task.setStart(MONDAY);
			task.setFinish(FRIDAY);
			task.setDuration(Duration.getInstance(5, TimeUnit.DAYS));
			task.setFixedCost((Double) row[3]);
			double cost = (Double) row[1];
			double actual = (Double) row[2];
			org.mpxj.ResourceAssignment assignment = task.addResourceAssignment(travel);
			assignment.setStart(MONDAY);
			assignment.setFinish(FRIDAY);
			assignment.setUnits(Double.valueOf(100.0D));
			assignment.setWork(Duration.getInstance(0, TimeUnit.HOURS));
			assignment.setCost(Double.valueOf(cost));
			assignment.setRemainingCost(Double.valueOf(cost - actual));
			if (actual > 0.0D) {
				assignment.setActualCost(Double.valueOf(actual));
				assignment.setActualStart(MONDAY);
				if (actual == cost) assignment.setActualFinish(FRIDAY);
			}
		}
		return file;
	}

	private static Path write(ProjectFile file, Path path) throws Exception {
		new MSPDIWriter().write(file, path.toFile());
		return path;
	}

	private Project openXml(Path path) throws Exception {
		var reader = new MicrosoftImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		opened.open(reader.getProject());
		return reader.getProject();
	}
}
