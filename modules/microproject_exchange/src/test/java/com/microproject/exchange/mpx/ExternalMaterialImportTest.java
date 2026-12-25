/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.mpx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MicrosoftImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.costing.CostRate;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;

/** Material resources of XML written by another program (#3340). */
class ExternalMaterialImportTest {
	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	/** One 8 hour task and a material; all values are literals, cost in hundredths as the format has it. */
	private static String xml(String resource, String assignment) {
		return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
			+ "<Project xmlns=\"http://schemas.microsoft.com/project\"><SaveVersion>14</SaveVersion>"
			+ "<StartDate>2026-03-02T08:00:00</StartDate><MinutesPerDay>480</MinutesPerDay><ScheduleFromStart>1</ScheduleFromStart>"
			+ "<Tasks><Task><UID>1</UID><ID>1</ID><Name>Pour</Name><OutlineLevel>1</OutlineLevel>"
			+ "<Start>2026-03-02T08:00:00</Start><Finish>2026-03-02T17:00:00</Finish><Duration>PT8H0M0S</Duration>"
			+ "</Task></Tasks>"
			+ "<Resources><Resource><UID>1</UID><ID>1</ID><Name>Concrete</Name><Type>0</Type>"
			+ "<IsCostResource>0</IsCostResource><MaterialLabel>kg</MaterialLabel><MaxUnits>1</MaxUnits>" + resource
			+ "</Resource></Resources>"
			+ "<Assignments><Assignment><UID>1</UID><TaskUID>1</TaskUID><ResourceUID>1</ResourceUID>"
			+ "<Start>2026-03-02T08:00:00</Start><Finish>2026-03-02T17:00:00</Finish>" + assignment
			+ "</Assignment></Assignments></Project>";
	}

	private static String quantity(String units, String work, int cost, int actual) {
		return consumed(units, work, "PT0H0M0S", work, cost, actual);
	}

	private static String consumed(String units, String work, String actualWork, String remainingWork, int cost,
			int actual) {
		return "<ActualCost>" + actual + "</ActualCost><ActualWork>" + actualWork + "</ActualWork><Cost>" + cost
			+ "</Cost><RemainingCost>" + (cost - actual) + "</RemainingCost><RemainingWork>" + remainingWork
			+ "</RemainingWork><Units>" + units + "</Units><Work>" + work + "</Work>";
	}

	private static final String PER_UNIT = "<StandardRate>12.34</StandardRate><StandardRateFormat>8</StandardRateFormat>";

	@Test
	void theQuantityAndCostOfTheFileAreKept(@TempDir Path directory) throws Exception {
		Project project = open(directory, xml(PER_UNIT, quantity("2.5", "PT2H30M0S", 3085, 0)));

		assertMaterial(project, 2.5D, 12.34D, 30.85D, 0.0D);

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
		assertMaterial(reader.getProject(), 2.5D, 12.34D, 30.85D, 0.0D);
	}

	/** A rate per hour or day is not a price a material can have; the amount stays. */
	@Test
	void aPriceGivenAsARatePerTimeKeepsItsAmount(@TempDir Path directory) throws Exception {
		for (String format : new String[] { "2", "3" }) {
			Project project = open(directory, xml("<StandardRate>12.34</StandardRate><StandardRateFormat>" + format
				+ "</StandardRateFormat>", quantity("2.5", "PT2H30M0S", 3085, 0)));

			assertMaterial(project, 2.5D, 12.34D, 30.85D, 0.0D);
		}
	}

	@Test
	void anOvertimeRateIsNamedOnceAndTheFileOpens(@TempDir Path directory) throws Exception {
		String rates = "<StandardRate>12.34</StandardRate><StandardRateFormat>2</StandardRateFormat>"
			+ "<OvertimeRate>20</OvertimeRate><OvertimeRateFormat>2</OvertimeRateFormat><Rates>"
			+ rate(0) + rate(1) + "</Rates>";
		MspImporter importer = read(directory, xml(rates, quantity("2.5", "PT2H30M0S", 3085, 0)));
		Project project = importer.importProject(directory.resolve("external.xml").toString(), (value, label) -> { });
		opened.open(project);

		assertMaterial(project, 2.5D, 12.34D, 30.85D, 0.0D);
		assertEquals(1, importer.getImportWarnings().size(), () -> String.valueOf(importer.getImportWarnings()));
		assertEquals(1, importer.getImportWarnings().getFirst().split("Concrete", -1).length - 1);
	}

	private static String rate(int table) {
		return "<Rate><RatesFrom>1984-01-01T00:00:00</RatesFrom><RatesTo>2049-12-31T23:59:00</RatesTo><RateTable>" + table
			+ "</RateTable><StandardRate>12.34</StandardRate><StandardRateFormat>2</StandardRateFormat>"
			+ "<OvertimeRate>20</OvertimeRate><OvertimeRateFormat>2</OvertimeRateFormat></Rate>";
	}

	@Test
	void allRateTablesAreReadAndTheAssignmentUsesItsOwn(@TempDir Path directory) throws Exception {
		StringBuilder rates = new StringBuilder("<Rates>");
		for (int table = 0; table < 5; table++)
			rates.append("<Rate><RatesFrom>1984-01-01T00:00:00</RatesFrom><RatesTo>2049-12-31T23:59:00</RatesTo>")
				.append("<RateTable>").append(table).append("</RateTable><StandardRate>").append(table + 1)
				.append("</StandardRate><StandardRateFormat>").append(table % 2 == 0 ? 8 : 2)
				.append("</StandardRateFormat></Rate>");
		rates.append("</Rates>");
		for (int table = 0; table < 5; table++) {
			double cost = (table + 1) * 2.5D;
			Project project = open(directory, xml(rates.toString(), "<CostRateTable>" + table + "</CostRateTable>"
				+ quantity("2.5", "PT2H30M0S", (int) Math.round(cost * 100), 0)));

			Assignment assignment = assignment(project);
			assertEquals(cost, assignment.getCost(null), 0.005D, "table " + table);
			for (int other = 0; other < 5; other++) {
				CostRate row = (CostRate) ((ResourceImpl) assignment.getResource()).getCostRateTable(other).getList().getFirst();
				assertEquals(other + 1, row.getStandardRate().getValue(), 1.0e-6, "table " + other);
			}
		}
	}

	/** Units is a consumption per time; Work holds the total it adds up to. */
	@Test
	void aConsumptionPerTimeKeepsTheTotal(@TempDir Path directory) throws Exception {
		for (String units : new String[] { "2", "16" }) {
			Project project = open(directory, xml(PER_UNIT, "<HasFixedRateUnits>0</HasFixedRateUnits><RateScale>"
				+ (units.equals("2") ? 2 : 3) + "</RateScale>" + quantity(units, "PT16H0M0S", 19744, 0)));

			Assignment assignment = assignment(project);
			assertEquals(197.44D, assignment.getCost(null), 0.005D, units);
			assertEquals(16.0D, assignment.getUnits() * assignment.getDurationMillis(), 1.0e-6);
			assertEquals(units.equals("2") ? com.microproject.datatype.TimeUnit.HOURS : com.microproject.datatype.TimeUnit.DAYS,
				assignment.getRate().getTimeUnit());
		}
	}

	@Test
	void consumedMaterialKeepsItsActualCost(@TempDir Path directory) throws Exception {
		Project done = open(directory, xml(PER_UNIT, "<ActualStart>2026-03-02T08:00:00</ActualStart>"
			+ "<ActualFinish>2026-03-02T17:00:00</ActualFinish>"
			+ consumed("10", "PT10H0M0S", "PT10H0M0S", "PT0H0M0S", 12340, 12340)));
		assertMaterial(done, 10.0D, 12.34D, 123.40D, 123.40D);

		// A consumption per time is consumed as the time passes.
		Project half = open(directory, xml(PER_UNIT, "<HasFixedRateUnits>0</HasFixedRateUnits><RateScale>2</RateScale>"
			+ "<ActualStart>2026-03-02T08:00:00</ActualStart><Stop>2026-03-02T12:00:00</Stop>"
			+ consumed("2", "PT16H0M0S", "PT8H0M0S", "PT8H0M0S", 19744, 9872)));
		Assignment assignment = assignment(half);
		assertEquals(197.44D, assignment.getCost(null), 0.005D);
		assertEquals(98.72D, assignment.getActualCost(null), 0.005D);
	}

	/** A fixed quantity counts as spent once it is started, so a part of it cannot be kept. */
	@Test
	void aPartlyConsumedFixedQuantityKeepsTheCostAndNamesTheActualCost(@TempDir Path directory) throws Exception {
		MspImporter importer = read(directory, xml(PER_UNIT, "<ActualStart>2026-03-02T08:00:00</ActualStart>"
			+ "<Stop>2026-03-02T12:00:00</Stop>" + consumed("10", "PT10H0M0S", "PT5H0M0S", "PT5H0M0S", 12340, 6170)));

		Project project = importer.importProject(directory.resolve("external.xml").toString(), (value, label) -> { });
		opened.open(project);

		Assignment assignment = assignment(project);
		assertEquals(123.40D, assignment.getCost(null), 0.005D);
		assertEquals(0.5D, assignment.getPercentComplete(), 1.0e-6);
		assertTrue(importer.getImportWarnings().stream().anyMatch(warning -> warning.contains("Pour (Concrete): 123.4 / 61.7")),
			() -> String.valueOf(importer.getImportWarnings()));
	}

	@Test
	void aCostThatCannotBeKeptIsNamed(@TempDir Path directory) throws Exception {
		MspImporter importer = read(directory, xml(PER_UNIT, quantity("2.5", "PT2H30M0S", 99900, 0)));

		opened.open(importer.importProject(directory.resolve("external.xml").toString(), (value, label) -> { }));

		assertTrue(importer.getImportWarnings().stream().anyMatch(warning -> warning.contains("Pour (Concrete): 999.0 / 0.0")),
			() -> String.valueOf(importer.getImportWarnings()));
	}

	/** An MPP file is read into the same MPXJ model and imported by the same steps. */
	@Test
	void anMppFileGoesTheSameWay() throws Exception {
		org.mpxj.ProjectFile file = new org.mpxj.ProjectFile();
		file.getProjectProperties().setStartDate(java.time.LocalDateTime.of(2026, 3, 2, 8, 0));
		file.getProjectProperties().setMppFileType(Integer.valueOf(14));
		file.getProjectProperties().setDefaultCalendar(file.addDefaultBaseCalendar());
		org.mpxj.Resource concrete = file.addResource();
		concrete.setName("Concrete");
		concrete.setType(org.mpxj.ResourceType.MATERIAL);
		concrete.set(org.mpxj.ResourceField.MATERIAL_LABEL, "kg");
		concrete.getCostRateTable(0).clear();
		concrete.getCostRateTable(0).add(new org.mpxj.CostRateTableEntry(
			org.mpxj.common.LocalDateTimeHelper.START_DATE_NA, org.mpxj.common.LocalDateTimeHelper.END_DATE_NA,
			Double.valueOf(0), new org.mpxj.Rate(12.34D, org.mpxj.TimeUnit.HOURS),
			new org.mpxj.Rate(5D, org.mpxj.TimeUnit.HOURS)));
		org.mpxj.Task task = file.addTask();
		task.setName("Pour");
		task.setStart(java.time.LocalDateTime.of(2026, 3, 2, 8, 0));
		task.setFinish(java.time.LocalDateTime.of(2026, 3, 2, 17, 0));
		task.setDuration(org.mpxj.Duration.getInstance(8, org.mpxj.TimeUnit.HOURS));
		org.mpxj.ResourceAssignment assigned = task.addResourceAssignment(concrete);
		assigned.setStart(task.getStart());
		assigned.setFinish(task.getFinish());
		assigned.setUnits(Double.valueOf(250));
		assigned.setWork(org.mpxj.Duration.getInstance(2.5, org.mpxj.TimeUnit.HOURS));
		assigned.setCost(Double.valueOf(30.85D));
		MspImporter importer = new MspImporter();
		importer.mpxProjectFile = file;
		java.lang.reflect.Method load = MspImporter.class.getDeclaredMethod("importProject_", MspImporter.ProgressClosure.class);
		load.setAccessible(true);

		Project project = (Project) load.invoke(importer, (MspImporter.ProgressClosure) (value, label) -> { });
		opened.open(project);

		assertMaterial(project, 2.5D, 12.34D, 30.85D, 0.0D);
		assertTrue(importer.getImportWarnings().getFirst().contains("Concrete"),
			() -> String.valueOf(importer.getImportWarnings()));
	}

	private static void assertMaterial(Project project, double units, double price, double cost, double actual) {
		Assignment assignment = assignment(project);
		ResourceImpl resource = (ResourceImpl) assignment.getResource();
		assertEquals(ResourceType.Kind.MATERIAL, resource.getResourceTypeKind());
		assertEquals("kg", resource.getMaterialLabel());
		assertEquals(price, resource.getStandardRate().getValue(), 1.0e-6, "price");
		assertEquals(units, assignment.getUnits(), 1.0e-6, "units");
		assertEquals(cost, assignment.getCost(null), 0.005D, "cost");
		assertEquals(actual, assignment.getActualCost(null), 0.005D, "actual cost");
		assertEquals(cost - actual, assignment.getRemainingCost(null), 0.005D, "remaining cost");
		assertEquals(cost, ((NormalTask) assignment.getTask()).getCost(null), 0.005D, "task cost");
	}

	private static Assignment assignment(Project project) {
		List<Assignment> found = new ArrayList<>();
		for (java.util.Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();)
			if (iterator.next() instanceof NormalTask task && !task.isSummary())
				task.getAssignments().forEach(value -> found.add((Assignment) value));
		assertEquals(1, found.size());
		return found.getFirst();
	}

	private static MspImporter read(Path directory, String xml) throws Exception {
		Files.writeString(directory.resolve("external.xml"), xml);
		return new MspImporter();
	}

	private Project open(Path directory, String xml) throws Exception {
		Path path = directory.resolve("external.xml");
		Files.writeString(path, xml);
		var reader = new MicrosoftImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		opened.open(reader.getProject());
		return reader.getProject();
	}
}
