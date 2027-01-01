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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.testsupport.OpenedProjectContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mpxj.mspdi.MSPDIReader;

class ImportedTaskConstraintTest {
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	// Three independent working days for task 1, one day for task 2, no links.
	// Thus ASAP can start on Monday; ALAP must finish on Wednesday.
	private static final String ALAP = "<ConstraintType>1</ConstraintType>";
	private static final String TUESDAY = "2026-10-13T10:00:00";

	private static byte[] input(boolean forward, Integer type, String date) throws IOException {
		Path file = Path.of("testdata", "constraint-scheduling.xml");
		if (!Files.isRegularFile(file)) file = Path.of("modules", "microproject_exchange").resolve(file);
		String xml = Files.readString(file);
		if (!forward) xml = xml.replace("<ScheduleFromStart>1", "<ScheduleFromStart>0");
		String declaration = type == null ? "" : "<ConstraintType>" + type + "</ConstraintType>";
		if (date != null) declaration += "<ConstraintDate>" + date + "</ConstraintDate>";
		return xml.replace(ALAP, declaration).getBytes(StandardCharsets.UTF_8);
	}

	@ParameterizedTest
	@CsvSource({"true,1,1,14", "true,0,0,12", "false,0,0,12", "false,1,1,14",
		"true,,0,12", "false,,1,14"})
	void flexibleConstraintsKeepTheDocumentDirectionAndDoNotInventADate(
			boolean forward, Integer sourceCode, int expectedCode, int day) throws Exception {
		roundTrip(input(forward, sourceCode, null), forward, expectedCode, null, day + "T08:00:00", day + "T17:00:00");
	}

	@ParameterizedTest
	@CsvSource({"false,,1,14", "false,0,0,12", "true,1,1,14"})
	void aRedundantDateIsNotAConstraintForAFlexibleTask(
			boolean forward, Integer sourceCode, int type, int day) throws Exception {
		roundTrip(input(forward, sourceCode, TUESDAY), forward, type, null, day + "T08:00:00", day + "T17:00:00");
	}

	@ParameterizedTest
	@CsvSource({"2,13T10:00:00,14T10:00:00", "3,12T10:00:00,13T10:00:00",
		"4,13T10:00:00,14T10:00:00", "5,12T08:00:00,12T17:00:00",
		"6,12T10:00:00,13T10:00:00", "7,12T08:00:00,12T17:00:00"})
	void aDatedConstraintPreservesItsDateAndMovesOnlyItsConstrainedBoundary(
			int type, String start, String finish) throws Exception {
		roundTrip(input(true, type, TUESDAY), true, type, TUESDAY, start, finish);
	}

	@ParameterizedTest
	@CsvSource({"3,17:00:00,13T08:00:00", "7,17:00:00,13T08:00:00",
		"3,12:00:00,12T13:00:00", "7,12:00:00,12T13:00:00"})
	void aFinishConstraintAtTheEndOfAWorkPeriodIsNotAdvancedToTheNextPeriod(
			int type, String time, String expectedStart) throws Exception {
		String finish = "13T" + time;
		roundTrip(input(false, type, "2026-10-" + finish), false, type, "2026-10-" + finish, expectedStart, finish);
	}

	@ParameterizedTest
	@CsvSource({"2,13T08:00:00,13T17:00:00", "4,13T13:00:00,14T12:00:00",
		"2,13T10:30:03.000,14T10:30:03", "2,13T10:30:03+09:00,14T10:30:03"})
	void aRepresentableStartConstraintUsesTheAuthoredWallClock(int type, String start, String finish)
			throws Exception {
		roundTrip(input(true, type, "2026-10-" + start), true, type, "2026-10-" + start, start, finish);
	}

	@org.junit.jupiter.api.Test
	void xmlWhitespaceAndOffHoursDoNotChangeTheAuthoredConstraint() throws Exception {
		String source = "2026-10-13T07:00:00";
		byte[] xml = new String(input(true, 4, "  " + source + "  "), StandardCharsets.UTF_8)
			.replace("<ConstraintType>4</ConstraintType>", "<ConstraintType> 4 </ConstraintType>")
			.getBytes(StandardCharsets.UTF_8);
		// The calendar starts at 08:00; the original 07:00 SNET limit is distinct from the computed start.
		roundTrip(xml, true, 4, source, "13T08:00:00", "13T17:00:00");
	}

	@org.junit.jupiter.api.Test
	void weekendStartLimitDoesNotScheduleWorkOnSaturday() throws Exception {
		String source = "2026-10-17T10:00:00";
		roundTrip(input(true, 4, source), true, 4, source, "19T08:00:00", "19T17:00:00");
	}

	@org.junit.jupiter.api.Test
	void closedHoursFinishLimitDoesNotAdvanceOrScheduleWorkDuringTheBreak() throws Exception {
		String source = "2026-10-13T12:30:00";
		roundTrip(input(false, 7, source), false, 7, source, "12T13:00:00", "13T12:00:00");
	}

	@ParameterizedTest
	@ValueSource(ints={2,3,4,5,6,7})
	void unusableRequiredDatesAreRejectedBeforeOpeningARescheduledDocument(int type) {
		for (String date : new String[]{null, "not-a-date", "2026-02-30T10:00:00", "1970-01-01T00:00:00+09:00",
				"1970-01-01T00:00:00.001", "2026-12-31T23:59:60", "2016-12-31T23:59:60",
				"2026-10-13T10:30:03.125", "0001-01-01T10:00:00", "2150-01-01T10:00:00"}) {
			var failure = assertThrows(IOException.class, () -> read(input(true, type, date)));
			assertTrue(failure.getMessage().contains("ConstraintDate"), failure::getMessage);
			assertTrue(failure.getMessage().contains("UID 2"), failure::getMessage);
		}
	}

	private Project read(byte[] bytes) throws Exception {
		return opened.open(new MspImporter().importProject(new ByteArrayInputStream(bytes), "xml", (n,label) -> {}));
	}

	private void roundTrip(byte[] bytes, boolean forward, int type, String date, String start, String finish)
			throws Exception {
		Project imported = read(bytes);
		try {
			check(imported, forward, type, date, start, finish);
			imported.recalculate();
			check(imported, forward, type, date, start, finish);
			var mpo = new MpoFileImporter();
			var out = new ByteArrayOutputStream();
			assertTrue(mpo.saveProject(imported, out));
			Project reopened = opened.open(mpo.loadProject(new ByteArrayInputStream(out.toByteArray())));
			try {
				check(reopened, forward, type, date, start, finish);
				out.reset();
				new MSPDISerializer().saveProjectOrThrow(reopened, out);
				var exported = new MSPDIReader().read(new ByteArrayInputStream(out.toByteArray())).getTaskByUniqueID(2);
				assertEquals(type, exported.getConstraintType().getValue());
				assertEquals(date == null ? null : LocalDateTime.parse(date, DateTimeFormatter.ISO_DATE_TIME), exported.getConstraintDate());
				Project xml = read(out.toByteArray());
				try { check(xml, forward, type, date, start, finish); } finally { xml.dispose(); }
			} finally { reopened.dispose(); }
		} finally { imported.dispose(); }
	}

	private static void check(Project p, boolean forward, int type, String date, String start, String finish) {
		assertEquals(forward, p.isForward());
		var task = (NormalTask)p.findByUniqueId(2L);
		assertNotNull(task);
		assertEquals(type, task.getConstraintType());
		assertEquals(date == null ? 0L : stamp(date), task.getConstraintDate());
		assertEquals(stamp("2026-10-" + start), task.getStart());
		assertEquals(stamp("2026-10-" + finish), task.getEnd());
		assertEquals(8L * 3_600_000L, task.getDurationMillis());
	}

	private static long stamp(String date) {
		return LocalDateTime.parse(date, DateTimeFormatter.ISO_DATE_TIME).toInstant(ZoneOffset.UTC).toEpochMilli();
	}
}
