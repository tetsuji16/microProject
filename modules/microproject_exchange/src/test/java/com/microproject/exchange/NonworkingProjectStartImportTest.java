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

import com.microproject.configuration.Configuration;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.testsupport.OpenedProjectContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A file whose project starts outside working hours opens with its automatic tasks at the start the file gives
 * them, not at the start of the project (#4106). The 11th of October 2026 is a Sunday.
 */
class NonworkingProjectStartImportTest {
	private static final String SUNDAY = "2026-10-11T18:00:00", MONDAY = "2026-10-12T08:00:00", FINISH = "2026-10-12T17:00:00";
	private static final String EVENING = "<WeekDay><DayType>1</DayType><DayWorking>1</DayWorking><WorkingTimes><WorkingTime>"
		+ "<FromTime>17:00:00</FromTime><ToTime>23:00:00</ToTime></WorkingTime></WorkingTimes></WeekDay>";

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path directory;

	@ParameterizedTest(name = "{0}")
	@CsvSource({
		"automatic,               2026-10-11T18:00:00, 2026-10-12T08:00:00, 2026-10-12T17:00:00",
		"automatic from midnight, 2026-10-12T00:00:00, 2026-10-12T08:00:00, 2026-10-12T17:00:00",
		"working project start,   2026-10-12T08:00:00, 2026-10-12T08:00:00, 2026-10-12T17:00:00",
		"must start on,           2026-10-11T18:00:00, 2026-10-12T08:00:00, 2026-10-12T17:00:00",
		"manual,                  2026-10-11T18:00:00, 2026-10-12T08:00:00, 2026-10-12T17:00:00",
		"works on Sunday evening, 2026-10-11T18:00:00, 2026-10-11T18:00:00, 2026-10-12T11:00:00"})
	void tasksKeepTheirStartWhenTheProjectStartsEarlier(String kind, String header, String expected, String finish) throws Exception {
		Project project = read(source(kind, header));
		try {
			check(project, header, expected, finish);
			project.recalculate();
			check(project, header, expected, finish);
			var saved = new ByteArrayOutputStream();
			assertTrue(new MpoFileImporter().saveProject(project, saved));
			Project reopened = opened.open(new MpoFileImporter().loadProject(new ByteArrayInputStream(saved.toByteArray())));
			try {
				check(reopened, header, expected, finish);
				reopened.recalculate();
				check(reopened, header, expected, finish);
				saved.reset();
				new MSPDISerializer().saveProjectOrThrow(reopened, saved);
				Project again = read(saved.toByteArray());
				try {
					check(again, header, expected, finish);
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

	/** An MPO an earlier version saved with the task at the project start opens as saved; recalculating corrects it. */
	@Test
	void aSavedStartOutsideWorkingHoursIsCorrectedByTheNextRecalculationOnly() throws Exception {
		Project project = read(source("automatic", SUNDAY));
		Path file = directory.resolve("saved.mpo");
		try {
			task(project).getCurrentSchedule().setStart(at(SUNDAY));
			var saved = new ByteArrayOutputStream();
			assertTrue(new MpoFileImporter().saveProject(project, saved));
			Files.write(file, saved.toByteArray());
		} finally {
			project.dispose();
		}
		Path withoutSchedules = directory.resolve("older.mpo");
		MpoArchives.rewrite(file, withoutSchedules, MpoFileImporter.TASK_SCHEDULES_ENTRY, null);
		for (Path mpo : new Path[] { file, withoutSchedules }) {
			try (var input = Files.newInputStream(mpo)) {
				Project reopened = opened.open(new MpoFileImporter().loadProject(input));
				try {
					check(reopened, SUNDAY, SUNDAY, FINISH);
					assertFalse(reopened.isDirty());
					reopened.recalculate();
					check(reopened, SUNDAY, MONDAY, FINISH);
				} finally {
					reopened.dispose();
				}
			}
		}
	}

	private static void check(Project project, String projectStart, String start, String finish) {
		assertEquals(Instant.parse(projectStart + "Z"), Instant.ofEpochMilli(project.getStart()));
		NormalTask task = task(project);
		assertEquals(Instant.parse(start + "Z"), Instant.ofEpochMilli(task.getStart()));
		assertEquals(at(start), ((java.util.Date) Configuration.getFieldFromId("Field.start").getValue(task, null)).getTime(),
			"the start cell of the task table");
		assertEquals(8 * 3_600_000L, task.getDurationMillis());
		assertEquals(Instant.parse(finish + "Z"), Instant.ofEpochMilli(task.getEnd()));
	}

	private static NormalTask task(Project project) {
		return assertInstanceOf(NormalTask.class, project.findByUniqueId(2L));
	}

	private static long at(String dateAndTime) {
		return Instant.parse(dateAndTime + "Z").toEpochMilli();
	}

	private Project read(byte[] source) throws Exception {
		return opened.open(new MspImporter().importProject(new ByteArrayInputStream(source), "xml", (progress, label) -> { }));
	}

	/** The constraint fixture with its one-day task on Monday 08:00-17:00. */
	private static byte[] source(String kind, String header) throws IOException {
		Path file = Path.of("testdata", "constraint-scheduling.xml");
		if (!Files.isRegularFile(file)) file = Path.of("modules", "microproject_exchange").resolve(file);
		String fields = switch (kind) {
			case "must start on" -> "<ConstraintType>2</ConstraintType><ConstraintDate>" + MONDAY + "</ConstraintDate>";
			case "manual" -> "<ConstraintType>0</ConstraintType><Manual>1</Manual><ManualStart>" + MONDAY
				+ "</ManualStart><ManualFinish>" + FINISH + "</ManualFinish>";
			default -> "<ConstraintType>0</ConstraintType>";
		};
		String xml = Files.readString(file).replace("<StartDate>" + MONDAY, "<StartDate>" + header)
			.replace("<ConstraintType>1</ConstraintType>", fields);
		int second = xml.indexOf("<UID>2</UID>");
		xml = xml.substring(0, second) + xml.substring(second).replace("2026-10-14T", "2026-10-12T");
		if (kind.startsWith("works"))
			xml = xml.replace("<WeekDay><DayType>1</DayType><DayWorking>0</DayWorking></WeekDay>", EVENING);
		return xml.getBytes(StandardCharsets.UTF_8);
	}
}
