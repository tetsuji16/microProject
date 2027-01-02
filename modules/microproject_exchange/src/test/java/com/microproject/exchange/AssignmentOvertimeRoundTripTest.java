/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.exchange.mpp.Mpp14Export;
import com.microproject.exchange.mpp.Mpp14Writer;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.costing.CostRate;
import com.microproject.model.costing.CostRateIndex;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Overtime work and its cost survive saving and reopening in MPO and MSPDI XML (#3360). */
class AssignmentOvertimeRoundTripTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli();

	@TempDir
	Path directory;
	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@ParameterizedTest
	@CsvSource({ "mpo,0,A,FLAT", "mpo,50,A,FLAT", "mpo,100,A,FLAT", "xml,0,A,FLAT", "xml,50,A,FLAT", "xml,100,A,FLAT",
		"mpo,50,B,FLAT", "mpo,50,E,FLAT", "xml,50,C,FLAT", "xml,50,D,FLAT",
		"mpo,0,A,FRONT_LOADED", "mpo,50,A,FRONT_LOADED", "xml,50,A,BACK_LOADED", "mpo,100,A,BELL",
		"mpo,0,A,CONTOURED", "mpo,50,A,CONTOURED", "xml,50,A,CONTOURED", "mpo,0,A,SPLIT", "mpo,50,A,SPLIT", "xml,50,A,SPLIT",
		"mpo,50,A,HALF_UNITS", "xml,50,A,HALF_UNITS", "mpo,50,A,DOUBLE_UNITS", "xml,0,A,DOUBLE_UNITS", "mpo,0,A,DELAY",
		"mpo,50,A,DELAY", "xml,50,A,DELAY" })
	void overtimeSurvivesTwoSaves(String format, int percent, CostRateIndex.Kind table, String contour)
			throws Exception {
		Project project = project(table);
		Assignment assignment = assignment(project);
		if ("CONTOURED".equals(contour)) {
			assignment.setWork(6 * HOUR, new com.microproject.field.FieldContext());
			assignment.makeContourPersonal();
			assignment.setWork(8 * HOUR, new com.microproject.field.FieldContext());
		} else if ("HALF_UNITS".equals(contour) || "DOUBLE_UNITS".equals(contour))
			assignment.adjustRemainingUnits("HALF_UNITS".equals(contour) ? 0.5D : 2D, assignment.getUnits(), true, true);
		else if ("DELAY".equals(contour))
			assignment.setDelay(8 * HOUR);
		else if (!"FLAT".equals(contour) && !"SPLIT".equals(contour))
			assignment.setWorkContourType(ContourTypes.Kind.valueOf(contour).code());
		assignment.setOvertimeWork(2 * HOUR);
		project.recalculate();
		if ("SPLIT".equals(contour)) {
			var task = (NormalTask) assignment.getTask();
			task.split(this, MONDAY + 2 * HOUR, MONDAY + 26 * HOUR);
			project.recalculate();
		}
		if (percent != 0) {
			assignment.setPercentComplete(percent / 100D);
			project.recalculate();
		}
		List<String> expected = values(project);

		// XML has no rows that state the gap of a started task with overtime, so the reopened assignment
		// ends without it. Its finish and stop are compared with those of the file itself (#3366).
		boolean gapLost = "xml".equals(format) && "SPLIT".equals(contour);
		Project reopened = reopen(project, format, "first");
		if (gapLost) {
			assertEquals(withoutDates(expected), withoutDates(values(reopened)), "first save");
			expected = values(reopened);
			assertEquals(((NormalTask) assignment(reopened).getTask()).getEnd(), assignment(reopened).getEnd());
		}
		assertEquals(expected, values(reopened), "first save");
		reopened.recalculate();
		assertEquals(expected, values(reopened), "recalculation");
		assertEquals(expected, values(reopen(reopened, format, "second")), "second save");
	}

	private static List<String> withoutDates(List<String> values) {
		return values.stream().filter(value -> !value.startsWith("end=") && !value.startsWith("stop=")).toList();
	}

	/** An XML file written by another program: 10 h of work of which 2 h are overtime, at 40/h and 60/h. */
	@ParameterizedTest
	@CsvSource({ "0", "50", "100" })
	void overtimeOfAnExternalXmlIsReadAndKept(int percent) throws Exception {
		Path path = directory.resolve("external.xml");
		Files.writeString(path, externalXml(percent));
		var importer = new MspImporter();
		Project project = read(importer, path);
		assertEquals(List.of(), importer.getImportWarnings());
		var expected = List.of(10 * HOUR, 2 * HOUR, percent * HOUR / 10, 44000L, percent * 440L, 8 * HOUR);
		assertEquals(expected, totals(project), "open");
		assertSplitAndDates(project, percent);
		for (String format : List.of("mpo", "xml")) {
			Project first = reopen(project, format, "first-" + format);
			first.recalculate();
			assertEquals(expected, totals(first), format);
			assertSplitAndDates(first, percent);
			Project second = reopen(first, format, "second-" + format);
			assertEquals(expected, totals(second), format + " twice");
			assertSplitAndDates(second, percent);
		}
	}

	/** Independent values of the issue: 2 h of the 10 h are overtime, and 8 h of work take Monday 08:00 to 17:00. */
	private static void assertSplitAndDates(Project project, int percent) {
		Assignment a = assignment(project);
		assertEquals(percent * 2 * HOUR / 100, a.getActualOvertimeWork(), "actual overtime");
		assertEquals((100 - percent) * HOUR / 10, a.getRemainingWork(), "remaining work");
		assertEquals((100 - percent) * 440L, Math.round((a.getCost(null) - a.getActualCost(null)) * 100), "remaining cost");
		assertEquals(MONDAY, a.getStart(), "start");
		assertEquals(MONDAY + 9 * HOUR, a.getEnd(), "finish");
		if (percent != 0)
			assertEquals(MONDAY + (percent == 50 ? 4 : 9) * HOUR, a.getStop(), "stop");
	}

	/** The model spreads overtime evenly, so another split between done and remaining overtime is named once. */
	@ParameterizedTest
	@CsvSource({ "0", "120" })
	void actualOvertimeOutOfProportionIsNamedOnce(int actualOvertimeMinutes) throws Exception {
		Path path = directory.resolve("external.xml");
		Files.writeString(path, externalXml(50)
			.replace("<ActualOvertimeWork>PT0H60M0S", "<ActualOvertimeWork>PT0H" + actualOvertimeMinutes + "M0S")
			.replace("<RemainingOvertimeWork>PT0H60M0S",
				"<RemainingOvertimeWork>PT0H" + (120 - actualOvertimeMinutes) + "M0S"));
		var importer = new MspImporter();
		Project project = read(importer, path);

		assertEquals(10 * HOUR, assignment(project).getWork(null), "work");
		assertEquals(2 * HOUR, assignment(project).getDetail().getOvertimeWork(), "overtime");
		assertOneWarningNamingTheAssignment(importer);
	}

	/**
	 * Another program may write timephased rows whose sum includes the overtime, with or without rows of
	 * actual overtime (type 3). The file opens, and overtime is not counted twice.
	 */
	@ParameterizedTest
	@CsvSource({ "0,false", "0,true", "50,false", "50,true" })
	void timephasedRowsThatIncludeOvertimeAreNotCountedTwice(int percent, boolean actualOvertimeRows) throws Exception {
		String rows = percent == 0 ? row(1, "08:00", "17:00", 10)
			: row(2, "08:00", "12:00", 5) + row(1, "13:00", "17:00", 5)
				+ (actualOvertimeRows ? row(3, "08:00", "12:00", 1) : "");
		Path path = directory.resolve("external.xml");
		Files.writeString(path, externalXml(percent)
			.replace("<Units>1</Units>", "<Units>1</Units><WorkContour>8</WorkContour>")
			.replace("</Assignment>", rows + "</Assignment>"));
		var importer = new MspImporter();
		Project project = read(importer, path);

		var expected = List.of(10 * HOUR, 2 * HOUR, percent * HOUR / 10, 44000L, percent * 440L, 8 * HOUR);
		assertEquals(expected, totals(project), "open");
		assertEquals(MONDAY, assignment(project).getStart(), "start");
		assertEquals(MONDAY + 9 * HOUR, assignment(project).getEnd(), "finish");
		assertOneWarningNamingTheAssignment(importer);
		assertEquals(expected, totals(reopen(project, "mpo", "saved")), "native save");
		assertEquals(expected, totals(reopen(project, "xml", "exported")), "XML save");
	}

	/** Rows that hold the regular work only are the form microProject writes itself, so nothing is named. */
	@ParameterizedTest
	@CsvSource({ "0", "50" })
	void timephasedRowsOfRegularWorkAreReadAsTheyAre(int percent) throws Exception {
		String rows = percent == 0 ? row(1, "08:00", "17:00", 8)
			: row(2, "08:00", "12:00", 4) + row(1, "13:00", "17:00", 4);
		Path path = directory.resolve("external.xml");
		Files.writeString(path, externalXml(percent)
			.replace("<Units>1</Units>", "<Units>1</Units><WorkContour>8</WorkContour>")
			.replace("</Assignment>", rows + "</Assignment>"));
		var importer = new MspImporter();
		Project project = read(importer, path);

		assertEquals(List.of(), importer.getImportWarnings());
		assertEquals(List.of(10 * HOUR, 2 * HOUR, percent * HOUR / 10, 44000L, percent * 440L, 8 * HOUR),
			totals(project));
	}

	/** Work that is all overtime cannot be spread over regular work; the file still opens with that work. */
	@Test
	void workThatIsAllOvertimeStaysRegularWorkAndIsNamed() throws Exception {
		Path path = directory.resolve("external.xml");
		Files.writeString(path, externalXml(0).replace("<OvertimeWork>PT2H0M0S", "<OvertimeWork>PT10H0M0S")
			.replace("<RemainingOvertimeWork>PT0H120M0S", "<RemainingOvertimeWork>PT10H0M0S"));
		var importer = new MspImporter();
		Project project = read(importer, path);

		assertEquals(10 * HOUR, assignment(project).getWork(null));
		assertOneWarningNamingTheAssignment(importer);
	}

	/** Contradicting overtime is not taken over, and the assignment is named; the total work stays. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
		"<OvertimeWork>PT2H0M0S|<OvertimeWork>PT11H0M0S",
		"<ActualOvertimeWork>PT0H60M0S|<ActualOvertimeWork>PT3H0M0S",
		"<ActualOvertimeWork>PT0H60M0S|<ActualOvertimeWork>PT0H0M0S" })
	void contradictingOvertimeIsNotImportedAndIsNamed(String stated, String replacement) throws Exception {
		Path path = directory.resolve("external.xml");
		String xml = externalXml(50).replace(stated, replacement);
		// Without any overtime done, all 2 h remain, which the last case's 1 h of remaining work cannot hold.
		if (replacement.endsWith("PT0H0M0S"))
			xml = xml.replace("<RemainingWork>PT5H", "<RemainingWork>PT1H").replace("<ActualWork>PT5H", "<ActualWork>PT9H");
		Files.writeString(path, xml);

		var importer = new MspImporter();
		Project project = read(importer, path);

		assertEquals(List.of(java.text.MessageFormat.format(Messages.getString("Message.overtimeInconsistent"),
			"overtime task (worker)")), importer.getImportWarnings());
		assertEquals(0L, assignment(project).getDetail().getOvertimeWork());
		assertEquals(10 * HOUR, assignment(project).getWork(null));
	}

	/** A file without overtime is read as before, whatever its overtime fields say. */
	@ParameterizedTest
	@CsvSource({ "0", "50", "100" })
	void fileWithoutOvertimeOpensWithoutWarning(int percent) throws Exception {
		Path path = directory.resolve("external.xml");
		int actual = percent * 8 / 100;
		Files.writeString(path, externalXml(percent)
			.replaceAll("<(Actual|Remaining)?OvertimeWork>[^<]*</(Actual|Remaining)?OvertimeWork>\\s*", "")
			.replace("<Work>PT10H", "<Work>PT8H")
			.replace("<ActualWork>PT" + percent / 10 + "H", "<ActualWork>PT" + actual + "H")
			.replace("<RemainingWork>PT" + (10 - percent / 10) + "H", "<RemainingWork>PT" + (8 - actual) + "H"));
		var importer = new MspImporter();
		Project project = read(importer, path);

		assertEquals(List.of(), importer.getImportWarnings());
		assertEquals(List.of(8 * HOUR, 0L, actual * HOUR, 32000L, percent * 320L, 8 * HOUR), totals(project));
	}

	/** Baselines saved with overtime keep their work; MPO also keeps their cost, which MSPDI cannot state apart. */
	@ParameterizedTest
	@CsvSource({ "mpo", "xml" })
	void baselineWithOvertimeSurvivesTwoSaves(String format) throws Exception {
		Project project = project(CostRateIndex.Kind.A);
		assignment(project).setOvertimeWork(2 * HOUR);
		project.recalculate();
		((NormalTask) assignment(project).getTask()).saveCurrentToSnapshot(Integer.valueOf(0));
		var expected = baseline(project);
		assertEquals(List.of(10 * HOUR, 44000L), expected, "saved baseline");

		Project reopened = reopen(project, format, "first");
		int kept = "mpo".equals(format) ? 2 : 1;
		assertEquals(expected.subList(0, kept), baseline(reopened).subList(0, kept), "first save");
		assertEquals(expected.subList(0, kept), baseline(reopen(reopened, format, "second")).subList(0, kept), "second save");
	}

	private static List<Long> baseline(Project project) {
		var context = new com.microproject.field.FieldContext();
		Assignment a = assignment(project);
		return List.of(a.getBaselineWork(0, context), Math.round(a.getBaselineCost(0, context) * 100));
	}

	private static String row(int type, String from, String to, int hours) {
		return "<TimephasedData><Type>" + type + "</Type><UID>1</UID><Start>2026-11-23T" + from
			+ ":00</Start><Finish>2026-11-23T" + to + ":00</Finish><Unit>2</Unit><Value>PT" + hours
			+ "H0M0S</Value></TimephasedData>";
	}

	private static void assertOneWarningNamingTheAssignment(MspImporter importer) {
		assertEquals(1, importer.getImportWarnings().size(), () -> String.valueOf(importer.getImportWarnings()));
		assertTrue(importer.getImportWarnings().getFirst().contains("overtime task (worker)"),
			() -> String.valueOf(importer.getImportWarnings()));
	}

	/** Overtime read from a binary Project file stays when the document is saved natively, whatever the resource ID (#4123). */
	@ParameterizedTest
	@CsvSource({ "0,7", "50,7", "100,7", "0,176564", "50,176564", "100,176564" })
	void overtimeOfAnMppFileSurvivesNativeSave(int percent, long resourceId) throws Exception {
		Project source = project(CostRateIndex.Kind.A);
		assignment(source).getResource().setUniqueId(resourceId);
		assignment(source).setOvertimeWork(2 * HOUR);
		source.recalculate();
		assignment(source).setPercentComplete(percent / 100D);
		source.recalculate();
		Path path = directory.resolve("source.mpp");
		try (var output = Files.newOutputStream(path)) {
			new Mpp14Writer().write(Mpp14Export.snapshot(source), output);
		}
		assertEquals(resourceId, assignment(source).getResource().getUniqueId(), "the exported project keeps its ID");
		Project imported = new MspImporter().importProject(path.toString(), (value, label) -> {});
		opened.open(imported);
		var expected = List.of(10 * HOUR, 2 * HOUR, percent * HOUR / 10, 44000L, percent * 440L, 8 * HOUR);
		assertEquals(expected, totals(imported), "MPP");
		assertSplitAndDates(imported, percent);
		Project first = reopen(imported, "mpo", "first");
		first.recalculate();
		assertEquals(expected, totals(first), "native save");
		assertSplitAndDates(first, percent);
		Project second = reopen(first, "mpo", "second");
		assertEquals(expected, totals(second), "second native save");
		assertSplitAndDates(second, percent);
	}

	private static List<Long> totals(Project project) {
		Assignment a = assignment(project);
		return List.of(a.getWork(null), a.getDetail().getOvertimeWork(), a.getActualWork(null),
			Math.round(a.getCost(null) * 100), Math.round(a.getActualCost(null) * 100), a.getDurationMillis());
	}

	@Test
	void invertedAssignmentSourceActualsAreRejectedBeforePublishingTheProject() throws Exception {
		// Change only the assignment, leaving the task's own coherent actual dates untouched.
		String xml = externalXml(100);
		int assignments = xml.indexOf("<Assignments>");
		String invalid = xml.substring(0, assignments) + xml.substring(assignments)
			.replace("<ActualFinish>2026-11-23T17:00:00", "<ActualFinish>2026-11-22T17:00:00");
		Path file = directory.resolve("inverted-assignment.xml");
		Files.writeString(file, invalid);
		var error = org.junit.jupiter.api.Assertions.assertThrows(Exception.class,
			() -> new MspImporter().importProject(file.toString(), (value, label) -> {}));
		StringBuilder diagnostic = new StringBuilder();
		for (Throwable cause = error; cause != null; cause = cause.getCause()) diagnostic.append(cause.getMessage()).append(' ');
		assertTrue(diagnostic.toString().contains("Recorded assignment finish is before its recorded start"), diagnostic.toString());
	}


	private static String externalXml(int percent) {
		String actual = percent == 0 ? "" : "<ActualStart>2026-11-23T08:00:00</ActualStart>"
			+ (percent == 100 ? "<ActualFinish>2026-11-23T17:00:00</ActualFinish>" : "");
		return """
			<?xml version="1.0" encoding="UTF-8"?>
			<Project xmlns="http://schemas.microsoft.com/project">
			<SaveVersion>14</SaveVersion><StartDate>2026-11-23T08:00:00</StartDate><CalendarUID>1</CalendarUID>
			<MinutesPerDay>480</MinutesPerDay><MinutesPerWeek>2400</MinutesPerWeek>
			<Calendars><Calendar><UID>1</UID><Name>Standard</Name><IsBaseCalendar>1</IsBaseCalendar></Calendar></Calendars>
			<Tasks><Task><UID>1</UID><ID>1</ID><Name>overtime task</Name><OutlineLevel>1</OutlineLevel>
			<Start>2026-11-23T08:00:00</Start><Finish>2026-11-23T17:00:00</Finish><Duration>PT8H0M0S</Duration>
			<PercentComplete>%1$d</PercentComplete>%2$s</Task></Tasks>
			<Resources><Resource><UID>1</UID><ID>1</ID><Name>worker</Name><Type>1</Type><MaxUnits>1</MaxUnits>
			<StandardRate>40</StandardRate><StandardRateFormat>2</StandardRateFormat>
			<OvertimeRate>60</OvertimeRate><OvertimeRateFormat>2</OvertimeRateFormat></Resource></Resources>
			<Assignments><Assignment><UID>1</UID><TaskUID>1</TaskUID><ResourceUID>1</ResourceUID>
			<Start>2026-11-23T08:00:00</Start><Finish>2026-11-23T17:00:00</Finish><Units>1</Units>%2$s
			<PercentWorkComplete>%1$d</PercentWorkComplete><Work>PT10H0M0S</Work><ActualWork>PT%3$dH0M0S</ActualWork>
			<RemainingWork>PT%4$dH0M0S</RemainingWork><OvertimeWork>PT2H0M0S</OvertimeWork>
			<ActualOvertimeWork>PT0H%5$dM0S</ActualOvertimeWork>
			<RemainingOvertimeWork>PT0H%6$dM0S</RemainingOvertimeWork></Assignment></Assignments>
			</Project>
			""".formatted(percent, actual, percent / 10, 10 - percent / 10, percent * 6 / 5, 120 - percent * 6 / 5);
	}

	/** Reads XML written by another program, keeping the importer for its warnings. */
	private Project read(MspImporter importer, Path path) throws Exception {
		Project project = importer.importProject(path.toString(), (value, label) -> {});
		opened.open(project);
		return project;
	}

	private Project openXml(Path path) throws Exception {
		var importer = new MicrosoftImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.setFileName(path.toString());
		try (var input = Files.newInputStream(path)) {
			Project loaded = importer.loadProject(input);
			opened.open(loaded);
			return loaded;
		}
	}

	/** The baseline cost includes the overtime premium, which a Baseline element can state only as its Cost (#3564). */
	@ParameterizedTest
	@CsvSource({ "xml,0,FLAT", "xml,50,FLAT", "xml,0,BACK_LOADED", "xml,0,THREE_DAYS", "xml,50,THREE_DAYS", "mpo,0,FLAT", "mpo,50,FLAT" })
	void baselineCostWithOvertimeSurvivesTwoSaves(String format, int percent, String contour) throws Exception {
		Project project = project(CostRateIndex.Kind.A);
		Assignment assignment = assignment(project);
		if ("THREE_DAYS".equals(contour))
			((NormalTask) assignment.getTask()).setDuration(24 * HOUR);
		else if (!"FLAT".equals(contour))
			assignment.setWorkContourType(ContourTypes.Kind.valueOf(contour).code());
		assignment.setOvertimeWork(2 * HOUR);
		project.recalculate();
		for (int slot = 0; slot <= 10; slot++)
			((NormalTask) assignment(project).getTask()).saveCurrentToSnapshot(Integer.valueOf(slot));
		if (percent != 0) {
			assignment(project).setPercentComplete(percent / 100D);
			project.recalculate();
		}
		List<String> expected = baselineValues(project);
		if (!"BACK_LOADED".equals(contour))
			assertTrue(expected.get(0).contains("assignmentCost=" + ("THREE_DAYS".equals(contour) ? 108000 : 44000) + " "),
				expected.get(0));
		List<String> current = values(project);

		Project first = reopen(project, format, "first");
		assertEquals(expected, baselineValues(first), "first save");
		assertEquals(current, values(first), "first save");
		Project second = reopen(first, format, "second");
		assertEquals(expected, baselineValues(second), "second save");
		assertEquals(current, values(second), "second save");
	}

	private static List<String> baselineValues(Project project) {
		Assignment a = assignment(project);
		var task = (NormalTask) a.getTask();
		var result = new java.util.ArrayList<String>();
		for (int slot = 0; slot <= 10; slot++) {
			Assignment baseline = a.getBaselineAssignment(Integer.valueOf(slot), false);
			result.add(slot + " assignmentCost=" + Math.round(baseline.cost(0L, Long.MAX_VALUE) * 100)
				+ " taskCost=" + Math.round(task.getBaselineCost(slot, 0L, Long.MAX_VALUE) * 100)
				+ " work=" + (long) task.getBaselineWork(slot, 0L, Long.MAX_VALUE) / 1000);
		}
		return result;
	}

	private Project project(CostRateIndex.Kind table) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("overtime", undo), undo);
		project.initialize(false, false);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		opened.open(project);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("overtime task");
		task.getCurrentSchedule().setStart(MONDAY);
		task.setDuration(8 * HOUR);
		var resource = project.getResourcePool().newResourceInstance();
		resource.setName("worker");
		var rate = (CostRate) resource.getCostRateTable(table).getList().getFirst();
		rate.setStandardRate(new Rate(40D / HOUR, TimeUnit.HOURS));
		rate.setOvertimeRate(new Rate(60D / HOUR, TimeUnit.HOURS));
		var assignment = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		if (table != CostRateIndex.Kind.A) assignment.setCostRateIndex(table);
		project.recalculate();
		return project;
	}

	private static Assignment assignment(Project project) {
		var task = (NormalTask) project.getTasks().stream().filter(t -> "overtime task".equals(t.getName()))
			.findFirst().orElseThrow();
		return (Assignment) task.getRealAssignments().getFirst();
	}

	private static List<String> values(Project project) {
		Assignment a = assignment(project);
		return List.of("work=" + a.getWork(null) / 1000, "overtime=" + a.getDetail().getOvertimeWork() / 1000,
			"actual=" + a.getActualWork(null) / 1000, "remaining=" + a.getRemainingWork() / 1000,
			"cost=" + Math.round(a.getCost(null) * 100), "actualCost=" + Math.round(a.getActualCost(null) * 100),
			"duration=" + a.getDurationMillis() / 1000, "start=" + a.getStart(), "end=" + a.getEnd(), "stop=" + a.getStop(),
			"table=" + a.getCostRateIndex(), "units=" + a.getUnits(), "contour=" + a.getWorkContourType());
	}

	private Project reopen(Project project, String format, String name) throws Exception {
		Path path = directory.resolve(name + "." + format);
		if ("mpo".equals(format)) {
			var writer = new MpoFileImporter();
			writer.setProject(project);
			writer.setFileName(path.toString());
			writer.exportFile();
			var importer = new MpoFileImporter();
			importer.setProjectFactory(ProjectFactory.getInstance());
			importer.setFileName(path.toString());
			importer.importFile();
			opened.open(importer.getProject());
			return importer.getProject();
		}
		var writer = new MicrosoftImporter();
		writer.setFileName(path.toString());
		try (var output = Files.newOutputStream(path)) {
			assertTrue(writer.saveProject(project, output));
		}
		return openXml(path);
	}
}
