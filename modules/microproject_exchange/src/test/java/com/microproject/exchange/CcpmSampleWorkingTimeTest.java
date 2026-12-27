/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;

/**
 * The checked-in CCPM walkthrough samples must use a daytime working calendar.
 * A working day that crosses midnight (for example 17:00-02:00) made typed
 * dates land on the neighbouring day. All values are GMT-read milliseconds (ADR-0003).
 */
class CcpmSampleWorkingTimeTest {

	private static final String HISTORY_SAMPLE = "CCPM 標準システム導入 20タスク（履歴付き）.mpo";

	private CalendarOption previousOptions;

	@BeforeEach
	void rememberCalendarOptions() {
		previousOptions = CalendarOption.getInstance();
	}

	@AfterEach
	void restoreCalendarOptions() {
		CalendarOption.setInstance(previousOptions);
	}

	static Stream<String> samples() {
		return Stream.of(
			"CCPM path comparison English.mpo",
			"CCPM path comparison 日本語.mpo",
			"CCPM 標準システム導入 20タスク.mpo",
			HISTORY_SAMPLE,
			"CCPM sample English.mpo");
	}

	@Test
	void downloadableHistoryZipContainsTheSameMpoAsTheStandaloneSample() throws Exception {
		byte[] standalone = Files.readAllBytes(findSample(HISTORY_SAMPLE).toPath());
		try (ZipFile archive = new ZipFile(findSample("CCPM-history-sample.zip"))) {
			assertEquals(1, archive.size(), "The download must contain just the walkthrough MPO");
			var entry = archive.getEntry(HISTORY_SAMPLE);
			assertNotNull(entry, "Keep the existing MPO filename inside the ZIP");
			try (var input = archive.getInputStream(entry)) {
				assertArrayEquals(standalone, input.readAllBytes(), "The guide downloads must match");
			}
		}
	}

	private static final LocalDate TYPED_START = LocalDate.of(2026, 8, 26); // Wednesday
	private static final LocalDate TYPED_FINISH = LocalDate.of(2027, 3, 17); // Wednesday

	@ParameterizedTest
	@MethodSource("samples")
	void sampleUsesADaytimeWorkingCalendar(String name) throws Exception {
		Project project = load(name);
		assertEquals(LocalTime.of(8, 0), project.getDefaultStartTime(), name);
		assertEquals(LocalTime.of(17, 0), project.getDefaultFinishTime(), name);
		Task task = anyLeaf(project);
		long midnight = gmt(TYPED_START.atStartOfDay());
		long firstWorking = task.getEffectiveWorkCalendar().adjustInsideCalendar(midnight, false);
		long lastWorking = task.getEffectiveWorkCalendar().adjustInsideCalendar(midnight + 23L * 3600_000L, true);
		assertEquals(TYPED_START.atTime(8, 0), local(firstWorking), name + ": first working time of the day");
		assertEquals(TYPED_START.atTime(17, 0), local(lastWorking), name + ": last working time of the day");
	}

	@ParameterizedTest
	@MethodSource("samples")
	void typedDateOnlyStartStaysOnTheTypedDay(String name) throws Exception {
		Project project = load(name);
		Task task = firstLeafWithoutPredecessor(project);
		Field start = Configuration.getFieldFromId("Field.start");
		start.setText(task, start.getFormat(task).format(new Date(gmt(TYPED_START.atStartOfDay()))), taskSheetContext());
		assertEquals(TYPED_START, local(task.getStart()).toLocalDate(), name + ": " + task.getName());
	}

	@ParameterizedTest
	@MethodSource("samples")
	void typedDateOnlyFinishStaysOnTheTypedDay(String name) throws Exception {
		Project project = load(name);
		Task task = firstLeafWithoutPredecessor(project);
		Field finish = Configuration.getFieldFromId("Field.finish");
		finish.setText(task, finish.getFormat(task).format(new Date(gmt(TYPED_FINISH.atStartOfDay()))), taskSheetContext());
		assertEquals(TYPED_FINISH, local(task.getEnd()).toLocalDate(), name + ": " + task.getName());
	}

	@ParameterizedTest
	@MethodSource("samples")
	void typedRemainingDurationOnAnUnstartedTaskKeepsItIncomplete(String name) throws Exception {
		Project project = load(name);
		long day = CalendarOption.getInstance().getMillisPerDay();
		// The longest unstarted task, so that the typed remaining duration is
		// shorter than the whole task (10 days, or one day less for short tasks).
		NormalTask task = null;
		for (Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			Task candidate = (Task) tasks.next();
			if (candidate instanceof NormalTask normal && !normal.isSummary() && !normal.isMilestone()
					&& normal.getPercentComplete() == 0D
					&& (task == null || normal.getDuration() > task.getDuration())) {
				task = normal;
			}
		}
		assertNotNull(task, name + ": expected an unstarted task");
		long wholeDays = Duration.millis(task.getDuration()) / day;
		long typedDays = Math.min(10L, wholeDays - 1L);
		assertTrue(typedDays >= 1L, name + ": " + task.getName() + " is too short: " + wholeDays + " days");
		long startBefore = task.getStart();
		Field remaining = Configuration.getFieldFromId("Field.remainingDuration");
		remaining.setText(task, Long.toString(typedDays), taskSheetContext());
		String label = name + ": " + task.getName();
		assertNotEquals(0L, Duration.millis(task.getRemainingDuration()), label + " remaining duration");
		assertEquals(startBefore, task.getStart(), label + " start");
		assertTrue(task.getPercentComplete() < 1D, label + " percent complete " + task.getPercentComplete());
		assertEquals((double) typedDays, Duration.millis(task.getRemainingDuration()) / (double) day, 0.00001D, label);
	}

	private static Task anyLeaf(Project project) {
		for (Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			Task task = (Task) tasks.next();
			if (!task.isSummary()) return task;
		}
		throw new AssertionError("Expected a leaf task");
	}

	private static Task firstLeafWithoutPredecessor(Project project) {
		for (Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			Task task = (Task) tasks.next();
			if (!task.isSummary() && !task.isMilestone() && task.getPredecessorList().isEmpty()) return task;
		}
		throw new AssertionError("Expected a task without a predecessor");
	}

	private static FieldContext taskSheetContext() {
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		return context;
	}

	private static long gmt(LocalDateTime value) {
		return value.toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	private static LocalDateTime local(long gmtMillis) {
		return LocalDateTime.ofInstant(Instant.ofEpochMilli(gmtMillis), ZoneOffset.UTC);
	}

	private static Project load(String name) throws Exception {
		MpoFileImporter reader = new MpoFileImporter();
		reader.setFileName(findSample(name).getAbsolutePath());
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.importFile();
		Project project = reader.getProject();
		// Opening a project in the application activates its calendar options.
		if (project.getCalendarOption() != null) CalendarOption.setInstance(project.getCalendarOption());
		return project;
	}

	private static File findSample(String name) {
		for (String prefix : new String[] { "samples/", "../samples/", "../../samples/" }) {
			File sample = new File(prefix + name);
			if (sample.isFile()) return sample;
		}
		throw new AssertionError("Missing sample: " + name);
	}

	@ParameterizedTest
	@CsvSource({
		"CCPM path comparison English.mpo, 2026-12-31",
		"CCPM path comparison 日本語.mpo, 2026-08-28",
		"CCPM sample English.mpo, 2026-08-24"
	})
	void savedBranchesKeepTheirDatesOnOpen(String name, LocalDate start) throws Exception {
		Project project = load(name);
		assertEquals(start, local(project.getStart()).toLocalDate(), name);
		try (ZipFile zip = new ZipFile(findSample(name));
				var input = zip.getInputStream(zip.getEntry("content.xml"))) {
			var factory = javax.xml.parsers.DocumentBuilderFactory.newDefaultNSInstance();
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			var tasks = factory.newDocumentBuilder().parse(input).getElementsByTagNameNS("*", "Task");
			assertEquals(11, tasks.getLength(), name);
			var starts = new HashSet<LocalDate>();
			for (int i = 0; i < tasks.getLength(); i++) {
				var row = (org.w3c.dom.Element) tasks.item(i);
				long id = Long.parseLong(row.getElementsByTagNameNS("*", "UID").item(0).getTextContent());
				Task task = project.findByUniqueId(id);
				assertNotNull(task, name + " UID " + id);
				LocalDateTime saved = LocalDateTime.parse(row.getElementsByTagNameNS("*", "Start").item(0).getTextContent());
				assertEquals(saved, local(task.getStart()), name + " " + task.getName());
				starts.add(saved.toLocalDate());
			}
			assertEquals(8, starts.size(), name);
			Task first = project.findByUniqueId(1);
			Task release = project.findByUniqueId(5);
			assertEquals(3, first.getSuccessorList().size(), name);
			assertEquals(4, release.getPredecessorList().size(), name);
			assertTrue(local(release.getStart()).getYear() > start.getYear(), name);
		}
	}

	@Test
	void leapDaySampleKeepsCompletedInProgressAndUnstartedTasks() throws Exception {
		Project project = load("CCPM 進捗混在 うるう日.mpo");
		assertEquals(LocalDate.of(2028, 2, 29), local(project.getStart()).toLocalDate());
		assertEquals(1D, project.findByUniqueId(1).getPercentComplete(), 0.00001D);
		assertEquals(0.5D, project.findByUniqueId(2).getPercentComplete(), 0.00001D);
		assertEquals(0D, project.findByUniqueId(3).getPercentComplete(), 0.00001D);
		assertEquals(0L, project.findByUniqueId(3).getActualStart());
	}
}
