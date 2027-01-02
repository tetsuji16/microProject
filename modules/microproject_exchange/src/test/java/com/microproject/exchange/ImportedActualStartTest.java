/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import com.microproject.configuration.Configuration;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.testsupport.OpenedProjectContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mpxj.mspdi.MSPDIReader;

/**
 * The actual start of a task and of its assignments in an MSPDI file must survive the import, a recalculation and
 * a round trip (#4107). Days and times are of October 2026: the 12th is a Monday, and work is 08-12 and 13-17.
 */
class ImportedActualStartTest {
	private static final String MON_8 = "12T08:00", MON_9 = "12T09:00", MON_11 = "12T11:00", TUE_9 = "13T09:00", TUE_11 = "13T11:00";
	private static final double HOUR = 3_600_000D;

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	/** What a task row shows, and what its assignments hold; "-" is no date. */
	private record Row(String start, String finish, String actualStart, double work, double actualWork, double remainingWork) { }
	private record Expected(int uid, String start, String finish, String actualStart, int percent, List<Row> rows) { }

	@ParameterizedTest(name = "{0}")
	@CsvSource({
		// case, task and assignment start, actual start, finish, actual finish, percent, actual hours, resulting start
		"in progress,       12T09:00, 12T09:00, 13T09:00, -,         25, 2",
		"complete,          12T09:00, 12T09:00, 13T09:00, 13T09:00, 100, 8",
		"started idle,      12T09:00, 12T09:00, 13T09:00, -,          0, 0",
		"started later,     12T08:00, 12T09:00, 13T09:00, -,         25, 2",
		"started Saturday,  17T10:00, 17T10:00, 19T17:00, -,         25, 2",
		"started too early, 13T07:30, 13T07:30, 13T17:00, -,         25, 2",
		"at project start,  12T08:00, 12T08:00, 12T17:00, -,         25, 2"})
	void actualStartOfAnAutomaticTaskIsKept(String name, String start, String actualStart, String finish,
			String actualFinish, int percent, int actual) throws Exception {
		roundTrip(xml(task(1, start, finish, actualStart, actualFinish, 8, percent, 8, actual, ""),
				row(1, 1, 1, start, finish, actualStart, actualFinish, 8, actual)),
			new Expected(1, actualStart, finish, actualStart, percent,
				List.of(new Row(actualStart, finish, actualStart, 8, actual, 8 - actual))));
	}

	@Test
	void anUnstartedTaskIsStillScheduledFromTheProjectStart() throws Exception {
		roundTrip(xml(task(1, MON_9, TUE_9, "-", "-", 8, 0, 8, 0, ""), row(1, 1, 1, MON_9, TUE_9, "-", "-", 8, 0)),
			new Expected(1, MON_8, "12T17:00", "-", 0, List.of(new Row(MON_8, "12T17:00", "-", 8, 0, 8))));
	}

	@ParameterizedTest
	@CsvSource({"1, 12T11:00", "0, -"})
	void eachAssignmentKeepsItsOwnActualStart(int secondActual, String secondActualStart) throws Exception {
		roundTrip(xml(task(1, MON_9, TUE_11, MON_9, "-", 10, 20, 16, 2 + secondActual, ""),
				row(1, 1, 1, MON_9, TUE_9, MON_9, "-", 8, 2) + row(2, 1, 2, MON_11, TUE_11, secondActualStart, "-", 8, secondActual)),
			new Expected(1, MON_9, TUE_11, MON_9, 20, List.of(new Row(MON_9, TUE_9, MON_9, 8, 2, 6),
				new Row(MON_11, TUE_11, secondActualStart, 8, secondActual, 8 - secondActual))));
	}

	@Test
	void anAssignmentOnAnotherCalendarKeepsItsOwnActualStart() throws Exception {
		// Resource 2 does not work on Monday.
		String source = xml(task(1, MON_9, "14T10:00", MON_9, "-", 17, 20, 16, 4, ""),
			row(1, 1, 1, MON_9, TUE_9, MON_9, "-", 8, 2) + row(2, 1, 2, "13T10:00", "14T10:00", "13T10:00", "-", 8, 2));
		String calendar = source.substring(source.indexOf("<Calendar>"), source.indexOf("</Calendar>"));
		String exception = "<Exceptions><Exception><EnteredByOccurrences>0</EnteredByOccurrences><TimePeriod>"
			+ "<FromDate>2026-10-12T00:00:00</FromDate><ToDate>2026-10-12T23:59:00</ToDate></TimePeriod>"
			+ "<Occurrences>1</Occurrences><Type>1</Type><DayWorking>0</DayWorking></Exception></Exceptions></Calendar>";
		source = source.replace("</Calendars>", calendar.replace("<UID>1<", "<UID>2<").replace("Standard", "Off on Monday")
			+ exception + "</Calendars>").replace("<Name>Second</Name>", "<Name>Second</Name><CalendarUID>2</CalendarUID>");
		roundTrip(source, new Expected(1, MON_9, "14T10:00", MON_9, 20, List.of(new Row(MON_9, TUE_9, MON_9, 8, 2, 6),
			new Row("13T10:00", "14T10:00", "13T10:00", 8, 2, 6))));
	}

	/** Work with its own distribution over the days is checked against the schedule, so the file did not even open. */
	@Test
	void contouredWorkThatStartedAfterTheProjectOpens() throws Exception {
		String rows = spread(2, MON_9, MON_11, 2) + spread(1, MON_11, "12T17:00", 5) + spread(1, "13T08:00", TUE_9, 1);
		roundTrip(xml(task(1, MON_9, TUE_9, MON_9, "-", 8, 25, 8, 2, ""), row(1, 1, 1, MON_9, TUE_9, MON_9, "-", 8, 2)
				.replace("<WorkContour>0</WorkContour>", "<WorkContour>8</WorkContour>" + rows)),
			new Expected(1, MON_9, TUE_9, MON_9, 25, List.of(new Row(MON_9, TUE_9, MON_9, 8, 2, 6))));
	}

	@Test
	void aPredecessorMovesOnlyTheRemainingWorkOfAStartedTask() throws Exception {
		String link = "<PredecessorLink><PredecessorUID>%d</PredecessorUID><Type>1</Type></PredecessorLink>";
		roundTrip(xml(task(1, MON_8, "12T17:00", "-", "-", 8, 0, 8, 0, "")
				+ task(2, MON_9, "13T15:00", MON_9, "-", 8, 25, 8, 2, link.formatted(1))
				+ task(3, "13T15:00", "14T15:00", "-", "-", 8, 0, 8, 0, link.formatted(2)),
				row(1, 1, 1, MON_8, "12T17:00", "-", "-", 8, 0) + row(2, 2, 2, MON_9, "13T15:00", MON_9, "-", 8, 2)
				+ row(3, 3, 1, "13T15:00", "14T15:00", "-", "-", 8, 0)),
			new Expected(1, MON_8, "12T17:00", "-", 0, List.of(new Row(MON_8, "12T17:00", "-", 8, 0, 8))),
			new Expected(2, MON_9, "13T15:00", MON_9, 25, List.of(new Row(MON_9, "13T15:00", MON_9, 8, 2, 6))),
			new Expected(3, "13T15:00", "14T15:00", "-", 0, List.of(new Row("13T15:00", "14T15:00", "-", 8, 0, 8))));
	}

	@ParameterizedTest
	@CsvSource({"manual", "start no earlier than"})
	void aTaskWithADateOfItsOwnKeepsItsActualStart(String kind) throws Exception {
		String fields = "manual".equals(kind) ? "<Manual>1</Manual><ManualStart>" + date(MON_9) + "</ManualStart><ManualFinish>"
			+ date(TUE_9) + "</ManualFinish>" : "<ConstraintType>4</ConstraintType><ConstraintDate>" + date(MON_9) + "</ConstraintDate>";
		roundTrip(xml(task(1, MON_9, TUE_9, MON_9, "-", 8, 25, 8, 2, fields), row(1, 1, 1, MON_9, TUE_9, MON_9, "-", 8, 2)),
			new Expected(1, MON_9, TUE_9, MON_9, 25, List.of(new Row(MON_9, TUE_9, MON_9, 8, 2, 6))));
	}

	@Test
	void aManualTaskMayStartBeforeItsActualStart() throws Exception {
		String fields = "<Manual>1</Manual><ManualStart>" + date(MON_8) + "</ManualStart><ManualFinish>" + date(TUE_9) + "</ManualFinish>";
		roundTrip(xml(task(1, MON_8, TUE_9, MON_9, "-", 9, 22, 8, 2, fields), row(1, 1, 1, MON_9, TUE_9, MON_9, "-", 8, 2)),
			new Expected(1, MON_8, TUE_9, MON_9, 22, List.of(new Row(MON_9, TUE_9, MON_9, 8, 2, 6))));
	}

	/** The actual start of a summary is that of its first started child. The other children stay where they are. */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void aStartedTaskDoesNotMoveTheOtherTasksOfItsSummary(boolean assigned) throws Exception {
		String rows = row(1, 2, 1, TUE_9, "14T09:00", TUE_9, "-", 8, 2) + row(2, 3, 2, MON_8, "12T17:00", "-", "-", 8, 0);
		Project project = read(xml(task(1, MON_8, "14T09:00", TUE_9, "-", 17, 12, 16, 2, "<Summary>1</Summary>")
			+ child(task(2, TUE_9, "14T09:00", TUE_9, "-", 8, 25, 8, 2, "")) + child(task(3, MON_8, "12T17:00", "-", "-", 8, 0, 8, 0, "")),
			assigned ? rows : ""));
		try {
			for (int i = 0; i < 3; i++) {
				assertEquals(List.of(MON_8, "14T09:00", TUE_9), dates(task(project, 1)), "summary " + i);
				assertEquals(List.of(TUE_9, "14T09:00", TUE_9), dates(task(project, 2)), "started " + i);
				assertEquals(List.of(MON_8, "12T17:00", "-"), dates(task(project, 3)), "not started " + i);
				project.recalculate();
			}
		} finally {
			project.dispose();
		}
	}

	private static String child(String task) {
		return task.replace("<OutlineLevel>1</OutlineLevel>", "<OutlineLevel>2</OutlineLevel>");
	}

	private static List<String> dates(NormalTask task) {
		return List.of(text(task.getStart()), text(task.getEnd()), text(task.getActualStart()));
	}

	/** A task scheduled as late as possible is placed from its finish; its recorded start still is the one of the file. */
	@Test
	void theActualStartOfALateTaskIsKeptAndDoesNotMoveItsAssignment() throws Exception {
		Project project = read(xml(task(1, MON_8, TUE_9, MON_9, "-", 8, 25, 8, 2, "<ConstraintType>1</ConstraintType>")
			+ task(2, MON_8, "14T17:00", "-", "-", 24, 0, 0, 0, ""), row(1, 1, 1, MON_9, TUE_9, MON_9, "-", 8, 2)));
		try {
			NormalTask task = task(project, 1);
			assertEquals(MON_9, text(task.getActualStart()));
			assertEquals("14T17:00", text(task.getEnd()));
			assertEquals("14T17:00", text(assignments(task).getFirst().getEnd()));
			assertEquals("14T08:00", text(assignments(task).getFirst().getStart()));
		} finally {
			project.dispose();
		}
	}

	private void roundTrip(byte[] source, Expected... expected) throws Exception {
		requireSourceActualStarts(source, expected);
		Project project = read(source);
		try {
			check("import", project, expected);
			project.recalculate();
			check("recalculation", project, expected);
			var saved = new ByteArrayOutputStream();
			assertTrue(new MpoFileImporter().saveProject(project, saved));
			Project reopened = opened.open(new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray())));
			try {
				check("MPO", reopened, expected);
				reopened.recalculate();
				check("recalculated MPO", reopened, expected);
				saved.reset();
				new MSPDISerializer().saveProjectOrThrow(reopened, saved);
				requireSourceActualStarts(saved.toByteArray(), expected);
				Project again = read(saved.toByteArray());
				try {
					check("MSPDI", again, expected);
				} finally {
					again.dispose();
				}
			} finally {
				reopened.dispose();
			}
		} finally {
			project.dispose();
		}
	}

	/** The expected actual starts are those an independent reader finds in the file. */
	private static void requireSourceActualStarts(byte[] source, Expected... expected) throws Exception {
		var file = new MSPDIReader().read(new ByteArrayInputStream(source));
		for (Expected e : expected) {
			var task = file.getTaskByUniqueID(e.uid());
			assertEquals(e.actualStart(), text(task.getActualStart()));
			assertEquals(e.rows().stream().map(Row::actualStart).toList(),
				task.getResourceAssignments().stream().map(row -> text(row.getActualStart())).toList());
		}
	}

	private static void check(String stage, Project project, Expected... expected) {
		for (Expected e : expected) {
			NormalTask task = task(project, e.uid());
			List<Row> rows = new ArrayList<>();
			for (Assignment a : assignments(task))
				rows.add(new Row(text(a.getStart()), text(a.getEnd()), text(a.getActualStart()), a.getWork(null) / HOUR,
					a.getActualWork(null) / HOUR, a.getRemainingWork() / HOUR));
			assertEquals(e, new Expected(e.uid(), text(task.getStart()), text(task.getEnd()), text(task.getActualStart()),
				(int) Math.round(task.getPercentComplete() * 100D), rows), stage);
			// The cells of the task table.
			assertEquals(e.start(), text(((Number) cell(task, "Field.start")).longValue()), stage);
			assertEquals(e.actualStart(), text(((Number) cell(task, "Field.actualStart")).longValue()), stage);
		}
	}

	private static Object cell(NormalTask task, String field) {
		Object value = Configuration.getFieldFromId(field).getValue(task, null);
		return value instanceof java.util.Date date ? Long.valueOf(date.getTime()) : value == null ? Long.valueOf(0L) : value;
	}

	private static NormalTask task(Project project, long uid) {
		return assertInstanceOf(NormalTask.class, project.findByUniqueId(uid));
	}

	private static List<Assignment> assignments(NormalTask task) {
		List<Assignment> result = new ArrayList<>();
		for (Object value : task.getAssignments()) result.add((Assignment) value);
		return result;
	}

	private Project read(byte[] source) throws Exception {
		return opened.open(new MspImporter().importProject(new ByteArrayInputStream(source), "xml", (progress, label) -> { }));
	}

	private Project read(String source) throws Exception {
		return read(source.getBytes(StandardCharsets.UTF_8));
	}

	private void roundTrip(String source, Expected... expected) throws Exception {
		roundTrip(source.getBytes(StandardCharsets.UTF_8), expected);
	}

	private static String text(long instant) {
		return instant == 0L ? "-" : text(LocalDateTime.ofInstant(Instant.ofEpochMilli(instant), ZoneOffset.UTC));
	}

	private static String text(LocalDateTime date) {
		return date == null ? "-" : date.toString().substring("2026-10-".length());
	}

	private static String date(String dayAndTime) {
		return "2026-10-" + dayAndTime + ":00";
	}

	private static String element(String name, String dayAndTime) {
		return "-".equals(dayAndTime) ? "" : "<" + name + ">" + date(dayAndTime) + "</" + name + ">";
	}

	private static String hours(String name, int hours) {
		return "<" + name + ">PT" + hours + "H0M0S</" + name + ">";
	}

	private static String task(int uid, String start, String finish, String actualStart, String actualFinish, int duration,
			int percent, int work, int actual, String fields) {
		return "<Task><UID>" + uid + "</UID><ID>" + uid + "</ID><Name>Task " + uid + "</Name><Type>0</Type><OutlineLevel>1</OutlineLevel>"
			+ element("Start", start) + element("Finish", finish) + hours("Duration", duration) + "<DurationFormat>7</DurationFormat>"
			+ hours("Work", work) + "<PercentComplete>" + percent + "</PercentComplete>" + element("ActualStart", actualStart)
			+ element("ActualFinish", actualFinish) + hours("ActualWork", actual) + hours("RemainingWork", work - actual) + fields + "</Task>";
	}

	private static String row(int uid, int task, int resource, String start, String finish, String actualStart,
			String actualFinish, int work, int actual) {
		return "<Assignment><UID>" + uid + "</UID><TaskUID>" + task + "</TaskUID><ResourceUID>" + resource + "</ResourceUID>"
			+ "<PercentWorkComplete>" + 100 * actual / work + "</PercentWorkComplete>" + element("ActualFinish", actualFinish)
			+ element("ActualStart", actualStart) + hours("ActualWork", actual) + element("Finish", finish)
			+ hours("RemainingWork", work - actual) + element("Start", start) + "<Units>1</Units>" + hours("Work", work)
			+ "<WorkContour>0</WorkContour></Assignment>";
	}

	private static String spread(int type, String start, String finish, int hours) {
		return "<TimephasedData><Type>" + type + "</Type><UID>1</UID>" + element("Start", start) + element("Finish", finish)
			+ "<Unit>2</Unit>" + hours("Value", hours) + "</TimephasedData>";
	}

	/** The calendar and header of the constraint fixture, starting on Monday at 08:00, with these tasks. */
	private static String xml(String tasks, String assignments) throws IOException {
		Path file = Path.of("testdata", "constraint-scheduling.xml");
		if (!Files.isRegularFile(file)) file = Path.of("modules", "microproject_exchange").resolve(file);
		String header = Files.readString(file);
		return header.substring(0, header.indexOf("<Tasks>")) + "<Tasks>" + tasks + "</Tasks><Resources>"
			+ "<Resource><UID>1</UID><ID>1</ID><Name>First</Name><Type>1</Type><MaxUnits>1</MaxUnits></Resource>"
			+ "<Resource><UID>2</UID><ID>2</ID><Name>Second</Name><Type>1</Type><MaxUnits>1</MaxUnits></Resource></Resources>"
			+ "<Assignments>" + assignments + "</Assignments></Project>";
	}
}
