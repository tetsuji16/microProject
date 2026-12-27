/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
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
import com.microproject.model.costing.CostRateIndex;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Material resources written to XML (#3382) and the default of ScheduleFromStart (#3383). */
class XmlMaterialAndScheduleRoundTripTest {
	private static final long HOUR = 3_600_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void materialAssignmentsSurviveXml(@TempDir Path directory) throws Exception {
		Project project = materialProject();
		List<String> before = describe(project);

		Path xml = directory.resolve("saved.xml");
		var writer = new MicrosoftImporter();
		writer.setProject(project);
		writer.setFileName(xml.toString());
		writer.exportFile();

		assertEquals(before, describe(open(xml)));
	}

	@Test
	void aFileWithoutScheduleFromStartIsScheduledFromItsStart(@TempDir Path directory) throws Exception {
		Path path = directory.resolve("external.xml");
		Files.writeString(path, xml(""));
		assertTrue(open(path).isForward(), "the schema default is true");

		Files.writeString(path, xml("<ScheduleFromStart>0</ScheduleFromStart><FinishDate>2026-03-02T17:00:00</FinishDate>"));
		assertFalse(open(path).isForward(), "0 still schedules from the finish");
	}

	private static String xml(String schedule) {
		return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
			+ "<Project xmlns=\"http://schemas.microsoft.com/project\"><SaveVersion>14</SaveVersion>" + schedule
			+ "<StartDate>2026-03-02T08:00:00</StartDate><MinutesPerDay>480</MinutesPerDay>"
			+ "<Tasks><Task><UID>1</UID><ID>1</ID><Name>Pour</Name><OutlineLevel>1</OutlineLevel>"
			+ "<Start>2026-03-02T08:00:00</Start><Finish>2026-03-02T17:00:00</Finish><Duration>PT8H0M0S</Duration>"
			+ "</Task></Tasks></Project>";
	}

	/** A task each for a fixed quantity, a consumption per hour, and a consumed quantity from table B. */
	private Project materialProject() throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("p", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName("Concrete");
		resource.setResourceTypeKind(ResourceType.Kind.MATERIAL);
		resource.setMaterialLabel("kg");
		resource.setCostPerUse(1.0D);
		resource.setStandardRate(new Rate(12.34D, TimeUnit.NON_TEMPORAL));
		((com.microproject.model.costing.CostRate) resource.getCostRateTable(1).getList().getFirst())
			.setStandardRate(new Rate(3.5D, TimeUnit.NON_TEMPORAL));
		for (String name : new String[] { "Fixed", "PerHour", "Consumed" }) {
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName(name);
			task.setDuration(8L * HOUR);
			AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), 10.0D, 0L, this, false);
			Assignment assignment = (Assignment) task.getAssignments().getFirst();
			if (name.equals("PerHour")) {
				assignment.forceUnits(2.0D / HOUR);
				assignment.setRateUnit(TimeUnit.HOURS);
			}
			if (name.equals("Consumed")) {
				assignment.setCostRateIndex(CostRateIndex.Kind.B);
				assignment.setPercentComplete(1.0D);
			}
		}
		return project;
	}

	private static List<String> describe(Project project) {
		List<String> lines = new ArrayList<>();
		for (java.util.Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			if (!(iterator.next() instanceof NormalTask task) || task.isSummary()) continue;
			for (Object value : task.getAssignments()) {
				Assignment assignment = (Assignment) value;
				ResourceImpl resource = (ResourceImpl) assignment.getResource();
				lines.add(String.format(java.util.Locale.ROOT, "%s %s %s %s units %.6f unit %d table %d cost %.2f actual %.2f pc %.2f",
					task.getName(), resource.getName(), resource.getResourceTypeKind(), resource.getMaterialLabel(),
					assignment.isTemporal() ? assignment.getUnits() * HOUR : assignment.getUnits(),
					assignment.isTemporal() ? assignment.getRate().getTimeUnit() : -1, assignment.getCostRateIndex(),
					assignment.getCost(null), assignment.getActualCost(null), assignment.getPercentComplete()));
			}
		}
		assertEquals(3, lines.size(), () -> String.valueOf(lines));
		return lines;
	}

	private Project open(Path path) throws Exception {
		var reader = new MicrosoftImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		opened.open(reader.getProject());
		return reader.getProject();
	}
}
