/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mpxj.LocalDateTimeRange;
import org.mpxj.AssignmentField;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.mpx.converter.MpxDates;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;

/** A reader's inferred gap must be reconciled against all source work before transforming any row. */
class SplitInferredGapOrderTest {
	private static final long HOUR = 3_600_000L;

	@ParameterizedTest
	@CsvSource({"false,false", "true,false", "false,true", "true,true"})
	void inferredGapWithWorkByAnotherResourceIsOrderIndependent(boolean reverse, boolean distinctCalendars) throws Exception {
		String original = Files.readString(Path.of("testdata/split/split-contoured.xml"));
		String first = original.substring(original.indexOf("<Assignment>"), original.indexOf("</Assignment>") + 13);
		String second = """
				<Assignment>
				  <UID>2</UID><TaskUID>1</TaskUID><ResourceUID>2</ResourceUID>
				  <Start>2011-02-08T08:00:00</Start><Finish>2011-02-08T17:00:00</Finish>
				  <Units>1</Units><Work>PT8H0M0S</Work><RemainingWork>PT8H0M0S</RemainingWork>
				  <WorkContour>8</WorkContour>
				  <TimephasedData><Type>1</Type><UID>2</UID>
				    <Start>2011-02-08T08:00:00</Start><Finish>2011-02-08T17:00:00</Finish>
				    <Unit>2</Unit><Value>PT8H0M0S</Value>
				  </TimephasedData>
				</Assignment>
				""";
		String rows = reverse ? second.replace("<UID>2</UID>", "<UID>1</UID>")
				+ first.replace("<UID>1</UID>", "<UID>2</UID>") : first + second;
		String xml = original.replace(first, rows)
				.replaceFirst("<Duration>PT80H0M0S</Duration>", "<Duration>PT88H0M0S</Duration>")
				.replaceFirst("<Work>PT80H0M0S</Work>", "<Work>PT88H0M0S</Work>")
				.replace("</Resources>", """
						<Resource><UID>2</UID><ID>2</ID><Name>Other</Name><MaxUnits>1</MaxUnits><Type>1</Type></Resource>
						</Resources>""");

		// MPP14 currently requires one resource per exported calendar association.
		// Exercise real binary roundtrip on otherwise identical, distinct calendars.
		if (distinctCalendars) {
			StringBuilder weekdays = new StringBuilder();
			for (int day = 1; day <= 7; day++) {
				weekdays.append("<WeekDay><DayType>").append(day).append("</DayType><DayWorking>")
						.append(day == 1 || day == 7 ? "0" : "1").append("</DayWorking>");
				if (day >= 2 && day <= 6)
					weekdays.append("<WorkingTimes><WorkingTime><FromTime>08:00:00</FromTime><ToTime>12:00:00</ToTime></WorkingTime>"
							+ "<WorkingTime><FromTime>13:00:00</FromTime><ToTime>17:00:00</ToTime></WorkingTime></WorkingTimes>");
				weekdays.append("</WeekDay>");
			}
			String calendars = "<CalendarUID>1</CalendarUID><Calendars><Calendar><UID>1</UID><Name>Standard</Name>"
					+ "<IsBaseCalendar>1</IsBaseCalendar><WeekDays>" + weekdays + "</WeekDays></Calendar>"
					+ "<Calendar><UID>2</UID><Name>Worker calendar</Name><IsBaseCalendar>0</IsBaseCalendar><BaseCalendarUID>1</BaseCalendarUID></Calendar>"
					+ "<Calendar><UID>3</UID><Name>Other calendar</Name><IsBaseCalendar>0</IsBaseCalendar><BaseCalendarUID>1</BaseCalendarUID></Calendar></Calendars>";
			xml = xml.replace("<Tasks>", calendars + "<Tasks>")
					.replace("<Name>Worker</Name>", "<Name>Worker</Name><CalendarUID>2</CalendarUID>")
					.replace("<Name>Other</Name>", "<Name>Other</Name><CalendarUID>3</CalendarUID>");
		}

		// A synthetic reader inference at the actual MPXJ boundary: source Work
		// rows remain real XML, but the inferred task gap omits the second worker.
		MspImporter importer = new MspImporter() {
			@Override public void parseProject(InputStream in, String extension) throws Exception {
				super.parseProject(in, extension);
				var task = mpxProjectFile.getTaskByUniqueID(Integer.valueOf(1));
				assertEquals(reverse ? "Other" : "Worker",
						task.getResourceAssignments().getFirst().getResource().getName());
				var inferred = List.of(
						new LocalDateTimeRange(local("2011-02-07T08:00"), local("2011-02-07T17:00")),
						new LocalDateTimeRange(local("2011-02-09T08:00"), local("2011-02-21T17:00")));
				var other = task.getResourceAssignments().stream()
					.filter(row -> row.getResource().getName().equals("Other")).findFirst().orElseThrow();
				var omitted = new org.mpxj.TimephasedWork(other.getRawTimephasedRemainingRegularWork().getFirst());
				omitted.setTotalAmount(org.mpxj.Duration.getInstance(0, org.mpxj.TimeUnit.HOURS));
				other.set(AssignmentField.RAW_TIMEPHASED_REMAINING_REGULAR_WORK, List.of(omitted));
				assertEquals(inferred, task.getWorkSplits());
			}
		};
		Project model = importer.importProject(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "xml", (v, l) -> {});
		assertWork(model);
		assertTrue(importer.getImportWarnings().stream().anyMatch(warning -> warning.contains("Ignored inferred task split")));
		ByteArrayOutputStream mpo = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(model, mpo));
		assertWork(new MpoFileImporter().loadProject(new ByteArrayInputStream(mpo.toByteArray())));
		ByteArrayOutputStream standalone = new ByteArrayOutputStream();
		assertTrue(new MicrosoftImporter().saveProject(model, standalone));
		assertWork(new MspImporter().importProject(new ByteArrayInputStream(standalone.toByteArray()), "xml", (v, l) -> {}));
		if (distinctCalendars) {
			ByteArrayOutputStream mpp = new ByteArrayOutputStream();
			new com.microproject.exchange.mpp.Mpp14Writer().write(com.microproject.exchange.mpp.Mpp14Export.snapshot(model), mpp);
			assertWork(new MspImporter().importProject(new ByteArrayInputStream(mpp.toByteArray()), "mpp", (v, l) -> {}));
		}
	}

	private static void assertWork(Project project) {
		var task = (NormalTask) project.findByUniqueId(1);
		assertEquals(wall("2011-02-07T08:00"), task.getStart());
		assertEquals(wall("2011-02-21T17:00"), task.getEnd());
		assertEquals(88L * HOUR, task.getDurationMillis());
		assertTrue(task.getTaskSplitIntervals().isEmpty(), "another resource works in the inferred gap");
		int seen = 0;
		for (Object value : task.getAssignments()) {
			var row = (Assignment) value;
			switch (row.getResource().getName()) {
				case "Worker" -> {
					assertEquals(80L * HOUR, row.getWork(null));
					assertEquals(0L, row.work(wall("2011-02-08T08:00"), wall("2011-02-08T17:00")));
					assertEquals(8L * HOUR, row.work(wall("2011-02-09T08:00"), wall("2011-02-09T17:00")));
					assertEquals(wall("2011-02-21T17:00"), row.getEnd());
					seen++;
				}
				case "Other" -> {
					assertEquals(8L * HOUR, row.getWork(null));
					assertEquals(8L * HOUR, row.work(wall("2011-02-08T08:00"), wall("2011-02-08T17:00")));
					assertEquals(wall("2011-02-08T17:00"), row.getEnd());
					seen++;
				}
				default -> throw new AssertionError(row.getResource().getName());
			}
		}
		assertEquals(2, seen);
	}

	private static LocalDateTime local(String date) { return LocalDateTime.parse(date); }
	private static long wall(String date) { return MpxDates.toModelWallTime(local(date)); }
}
