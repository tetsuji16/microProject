/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.ParsePosition;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.datatype.Rate;
import com.microproject.datatype.RateFormat;
import com.microproject.datatype.TimeUnit;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.costing.CostRate;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** A cost rate keeps its amount, its unit and the cost it causes in every saved format (#3027). */
class ResourceRateUnitsRoundTripTest {
	private static final long START = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli();
	private static final double HOUR = 3_600_000D;
	/** Cost rate tables A to E. */
	private static final int TABLES = 5;
	private static final String WORKER = "Paid worker";

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	private enum Format { MPO, MSPDI }

	@ParameterizedTest
	@CsvSource({
		"MPO, 3, m, 180", "MPO, 1000, h, 1000", "MPO, 1000, d, 125", "MPO, 1000, w, 25",
		"MPO, 1000, mo, 6.25", "MPO, 12345.67, mo, 77.1604375", "MPO, 100000, y, 48.07692307692308",
		"MSPDI, 3, m, 180", "MSPDI, 1000, h, 1000", "MSPDI, 1000, d, 125", "MSPDI, 1000, w, 25",
		"MSPDI, 1000, mo, 6.25", "MSPDI, 12345.67, mo, 77.1604375", "MSPDI, 100000, y, 48.07692307692308"
	})
	void typedRateSurvivesSavingAndReopening(Format format, double amount, String unit, double hourly) throws Exception {
		Project project = project();
		Resource worker = worker(project);
		// The standard rate scalar is selected according to the real local calendar date.
		// Keep the dated row strictly after both today and the task schedule.
		long laterDate = Math.max(com.microproject.util.DateTime.midnightToday(), com.microproject.util.DateTime.dayFloor(project.getFinishDate()))
			+ java.time.Duration.ofDays(365).toMillis();
		worker.setStandardRate(rate(amount, unit));
		worker.setOvertimeRate(rate(amount * 2, unit));
		CostRate later = (CostRate) worker.getCostRateTable(0).newValueObject(laterDate);
		later.setStandardRate(rate(amount * 3, unit));
		later.setOvertimeRate(rate(amount * 4, unit));
		for (int table = 1; table < TABLES; table++) {
			CostRate other = (CostRate) worker.getCostRateTable(table).getList().getFirst();
			other.setStandardRate(rate(amount * (4 + table), unit));
			other.setOvertimeRate(rate(amount * (9 + table), unit));
			CostRate dated = (CostRate) worker.getCostRateTable(table).newValueObject(laterDate);
			dated.setStandardRate(rate(amount * (14 + table), unit));
			dated.setOvertimeRate(rate(amount * (19 + table), unit));
		}
		project.recalculate();
		assertEquals(hourly, worker.getStandardRate().getValue() * HOUR, hourly * 1e-9, "the typed rate per hour");
		double cost = task(project).getCost(null);
		assertEquals(8 * hourly, cost, hourly * 1e-6, "one day of work");

		Project first = reopen(project, format);
		assertSameRates(worker, worker(first));
		assertEquals(cost, task(first).getCost(null), cost * 1e-6);
		// Each save used to shrink the rate again.
		Project second = reopen(first, format);
		assertSameRates(worker, worker(second));
		assertEquals(cost, task(second).getCost(null), cost * 1e-6);
	}

	@Test
	void externalXmlAmountIsPerHourWhateverUnitItIsDisplayedIn() throws Exception {
		Project project = project();
		worker(project).setStandardRate(rate(50, "h"));
		project.recalculate();
		var out = new ByteArrayOutputStream();
		new MSPDISerializer().saveProjectOrThrow(project, out);
		String xml = out.toString(StandardCharsets.UTF_8);
		String hourly = "<StandardRate>50</StandardRate><StandardRateFormat>2</StandardRateFormat>";
		String compact = xml.replaceAll(">\\s+<", "><");
		assertTrue(compact.contains(hourly), compact);

		Project monthly = read(compact.replace(hourly, hourly.replace(">2<", ">5<")).getBytes(StandardCharsets.UTF_8));
		Rate rate = worker(monthly).getStandardRate();
		assertEquals(TimeUnit.MONTHS, rate.getTimeUnit());
		assertEquals(50, rate.getValue() * HOUR, 1e-9);
		assertEquals(400, task(monthly).getCost(null), 1e-6);
	}

	@Test
	void costResourceXmlUsesSourceDurationsForTemporalScalarAndDatedRates() throws Exception {
		// MSPDI temporal StandardRate is an hourly currency amount even when the format is day/week/month.
		// The existing Cost resource compatibility path interprets that as the displayed fixed price.
		// A six-hour day, thirty-hour week and eighteen-day month are deliberately not process defaults.
		String xml = """
			<Project xmlns="http://schemas.microsoft.com/project">
			  <Name>Source cost rates</Name><ScheduleFromStart>1</ScheduleFromStart>
			  <StartDate>2030-06-03T08:00:00</StartDate>
			  <MinutesPerDay>360</MinutesPerDay><MinutesPerWeek>1800</MinutesPerWeek><DaysPerMonth>18</DaysPerMonth>
			  <Resources><Resource><UID>1</UID><ID>1</ID><Name>Paid worker</Name>
			    <Type>0</Type><IsCostResource>1</IsCostResource><MaxUnits>1</MaxUnits>
			    <StandardRate>2</StandardRate><StandardRateFormat>3</StandardRateFormat>
			    <OvertimeRate>3</OvertimeRate><OvertimeRateFormat>4</OvertimeRateFormat>
			    <Rates><Rate><RatesFrom>2031-01-01T00:00:00</RatesFrom>
			      <RatesTo>2031-12-31T23:59:59</RatesTo><RateTable>4</RateTable>
			      <StandardRate>4</StandardRate><StandardRateFormat>5</StandardRateFormat>
			      <OvertimeRate>5</OvertimeRate><OvertimeRateFormat>3</OvertimeRateFormat>
			      <CostPerUse>0</CostPerUse></Rate></Rates>
			  </Resource></Resources>
			</Project>
			""";
		var options = com.microproject.options.CalendarOption.getInstance();
		double oldDay = options.getHoursPerDay(), oldWeek = options.getHoursPerWeek(), oldMonth = options.getDaysPerMonth();
		long oldDefault = options.getDefaultDuration();
		try {
			options.setHoursPerDay(8D); options.setHoursPerWeek(40D); options.setDaysPerMonth(20D);
			Project project = read(xml.getBytes(StandardCharsets.UTF_8));
			Resource cost = worker(project);
			assertEquals(com.microproject.model.resource.ResourceType.Kind.COST, cost.getResourceTypeKind());
			assertEquals(new Rate(12D, TimeUnit.NON_TEMPORAL), cost.getStandardRate());
			assertEquals(new Rate(90D, TimeUnit.NON_TEMPORAL), cost.getOvertimeRate());
			var dated = (CostRate) cost.getCostRateTable(4).getList().getLast();
			assertEquals(432D, dated.getStandardRate().getValue(), 1E-9);
			assertEquals(TimeUnit.NON_TEMPORAL, dated.getStandardRate().getTimeUnit());
			assertEquals(30D, dated.getOvertimeRate().getValue(), 1E-9);
			assertEquals(TimeUnit.NON_TEMPORAL, dated.getOvertimeRate().getTimeUnit());
			options.setHoursPerDay(10D); options.setHoursPerWeek(50D); options.setDaysPerMonth(25D);
			Project restored = reopen(project, Format.MPO);
			assertSameRates(cost, worker(restored));
		} finally {
			options.setHoursPerDay(oldDay); options.setHoursPerWeek(oldWeek); options.setDaysPerMonth(oldMonth);
			options.setDefaultDuration(oldDefault);
		}
	}

	private static void assertSameRates(Resource expected, Resource actual) {
		assertRate(expected.getStandardRate(), actual.getStandardRate(), "standard");
		assertRate(expected.getOvertimeRate(), actual.getOvertimeRate(), "overtime");
		for (int table = 0; table < TABLES; table++) {
			var before = expected.getCostRateTable(table).getList();
			var after = actual.getCostRateTable(table).getList();
			assertEquals(before.size(), after.size(), "rows of table " + table);
			for (int row = 0; row < before.size(); row++) {
				CostRate old = (CostRate) before.get(row);
				CostRate now = (CostRate) after.get(row);
				assertEquals(old.getStart(), now.getStart());
				assertRate(old.getStandardRate(), now.getStandardRate(), "standard " + table + "/" + row);
				assertRate(old.getOvertimeRate(), now.getOvertimeRate(), "overtime " + table + "/" + row);
			}
		}
	}

	private static void assertRate(Rate expected, Rate actual, String name) {
		assertEquals(expected.getTimeUnit(), actual.getTimeUnit(), name);
		assertEquals(expected.getValue(), actual.getValue(), expected.getValue() * 1e-9, name);
		assertEquals(money().format(expected), money().format(actual), name);
	}

	private static Rate rate(double amount, String unit) {
		Rate rate = (Rate) money().parseObject(amount + "/" + unit, new ParsePosition(0));
		assertNotNull(rate);
		return rate;
	}

	private static RateFormat money() {
		return RateFormat.getInstance(null, true, false, true);
	}

	private Project project() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Rates", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		opened.open(project);
		project.setStart(START);
		project.setStartConstraint(START);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Paid work");
		task.setDuration((long) (8 * HOUR));
		var worker = pool.newResourceInstance();
		worker.setName(WORKER);
		AssignmentService.getInstance().newAssignment(task, worker, 1D, 0L, this);
		project.recalculate();
		return project;
	}

	private Project reopen(Project project, Format format) throws Exception {
		var out = new ByteArrayOutputStream();
		if (format == Format.MPO) {
			assertTrue(new MpoFileImporter().saveProject(project, out));
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			return opened.open(reader.loadProject(new ByteArrayInputStream(out.toByteArray())));
		}
		new MSPDISerializer().saveProjectOrThrow(project, out);
		return read(out.toByteArray());
	}

	private Project read(byte[] xml) throws Exception {
		var reader = new MicrosoftImporter();
		reader.setFileName("rates.xml");
		reader.setProjectFactory(ProjectFactory.getInstance());
		return opened.open(reader.loadProject(new ByteArrayInputStream(xml)));
	}

	private static Resource worker(Project project) {
		for (Object value : project.getResourcePool().getResourceList())
			if (value instanceof Resource resource && WORKER.equals(resource.getName())) return resource;
		throw new AssertionError("worker is missing");
	}

	private static NormalTask task(Project project) {
		return project.getTaskList().stream().filter(NormalTask.class::isInstance).map(NormalTask.class::cast)
			.filter(task -> "Paid work".equals(task.getName())).findFirst().orElseThrow();
	}
}
