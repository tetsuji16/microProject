/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.options.CalendarOption;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Every calendar option saved to MPO reads back, whatever the reader's own defaults are (#3217). */
class MpoCalendarOptionsRoundTripTest {
	private static final String ENTRY = "microproject/calendar-options.json";

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	private CalendarOption userDefaults;

	@BeforeEach
	void useProductDefaults() {
		userDefaults = CalendarOption.getDefaultInstance();
		CalendarOption.setDefaultInstance(CalendarOption.getNewInstance());
	}

	@AfterEach
	void restoreUserDefaults() {
		CalendarOption.setDefaultInstance(userDefaults);
	}

	private record Field(String name, Consumer<CalendarOption> set, Function<CalendarOption, Object> get) {
		@Override
		public String toString() {
			return name;
		}
	}

	private static Field field(String name, Consumer<CalendarOption> set, Function<CalendarOption, Object> get) {
		return new Field(name, set, get);
	}

	static List<Field> fields() {
		return List.of(
			field("showTimeInDates", o -> o.setShowTimeInDates(true), CalendarOption::isShowTimeInDates),
			field("weekStartsOn", o -> o.setWeekStartsOn(Calendar.THURSDAY), CalendarOption::getWeekStartsOn),
			field("fiscalYearStartsIn", o -> o.setFiscalYearStartsIn(4), CalendarOption::getFiscalYearStartsIn),
			field("defaultStartTime", o -> o.setDefaultStartHour(10), o -> List.of(o.getDefaultStartHour(),
				CalendarOption.timeOfDay(o.getDefaultStartTime(), o.getDefaultStartHour()))),
			field("defaultEndTime", o -> o.setDefaultEndHour(15), o -> List.of(o.getDefaultEndHour(),
				CalendarOption.timeOfDay(o.getDefaultEndTime(), o.getDefaultEndHour()))),
			field("hoursPerDay", o -> o.setHoursPerDay(7.5D), CalendarOption::getHoursPerDay),
			field("hoursPerWeek", o -> o.setHoursPerWeek(37.5D), CalendarOption::getHoursPerWeek),
			field("daysPerMonth", o -> o.setDaysPerMonth(19.0D), CalendarOption::getDaysPerMonth),
			field("defaultDuration", o -> o.setDefaultDuration(Duration.getInstance(3.0D, TimeUnit.DAYS)),
				CalendarOption::getDefaultDuration),
			field("addedCalendarTimeIsNonStop", o -> o.setAddedCalendarTimeIsNonStop(true),
				CalendarOption::isAddedCalendarTimeIsNonStop));
	}

	@ParameterizedTest
	@MethodSource("fields")
	void optionSurvivesTwoSavesAndStaysInItsDocument(Field field, @TempDir Path directory) throws Exception {
		Project project = newProject();
		CalendarOption option = project.getCalendarOption().copy();
		Object untouched = field.get().apply(option);
		field.set().accept(option);
		project.setCalendarOption(option);
		Object expected = field.get().apply(option);

		Project plain = roundTrip(newProject(), directory.resolve("plain.mpo"));
		Project reopened = roundTrip(project, directory.resolve("first.mpo"));
		assertEquals(expected, field.get().apply(reopened.getCalendarOption()));
		assertEquals(untouched, field.get().apply(CalendarOption.getDefaultInstance()), "user defaults");
		assertEquals(untouched, field.get().apply(plain.getCalendarOption()), "another document");
		Project again = roundTrip(reopened, directory.resolve("second.mpo"));
		assertEquals(expected, field.get().apply(again.getCalendarOption()));
	}

	@Test
	void fileWithoutTheEntryOpensAsBefore(@TempDir Path directory) throws Exception {
		Project project = newProject();
		CalendarOption option = project.getCalendarOption().copy();
		option.setWeekStartsOn(Calendar.FRIDAY);
		option.setShowTimeInDates(true);
		project.setCalendarOption(option);
		Path file = directory.resolve("values.mpo");
		roundTrip(project, file);
		Path older = directory.resolve("older.mpo");
		rewrite(file, older, entries -> entries.remove(ENTRY));
		CalendarOption custom = CalendarOption.getNewInstance();
		custom.setWeekStartsOn(Calendar.TUESDAY);
		CalendarOption.setDefaultInstance(custom);
		// An older file never carried these, and opens with the product values, not the reader's defaults.
		CalendarOption reopened = open(older).getCalendarOption();
		assertEquals(Calendar.SUNDAY, reopened.getWeekStartsOn());
		assertFalse(reopened.isShowTimeInDates());
		assertEquals(Calendar.TUESDAY, CalendarOption.getDefaultInstance().getWeekStartsOn());
	}

	@Test
	void standardElementsAreWrittenAndAnEditedOneWins(@TempDir Path directory) throws Exception {
		Project project = newProject();
		CalendarOption option = project.getCalendarOption().copy();
		option.setWeekStartsOn(Calendar.THURSDAY);
		option.setFiscalYearStartsIn(4);
		project.setCalendarOption(option);
		Path file = directory.resolve("values.mpo");
		roundTrip(project, file);
		String xml = new String(entries(file).get("content.xml"), StandardCharsets.UTF_8);
		assertTrue(xml.contains("<WeekStartDay>4</WeekStartDay>"), "Thursday");
		assertTrue(xml.contains("<FYStartDate>4</FYStartDate>"), "April");
		Path edited = directory.resolve("edited.mpo");
		rewrite(file, edited, entries -> {
			byte[] content = xml.replace("<WeekStartDay>4<", "<WeekStartDay>2<")
				.replace("<FYStartDate>4<", "<FYStartDate>10<").getBytes(StandardCharsets.UTF_8);
			entries.put("content.xml", content);
			// Keep the archive consistent, as the program that edited it would.
			String manifest = new String(entries.get("META-INF/manifest.xml"), StandardCharsets.UTF_8)
				.replace(MpoFileImporter.sha256(xml.getBytes(StandardCharsets.UTF_8)), MpoFileImporter.sha256(content));
			entries.put("META-INF/manifest.xml", manifest.getBytes(StandardCharsets.UTF_8));
		});
		CalendarOption reopened = open(edited).getCalendarOption();
		assertEquals(Calendar.TUESDAY, reopened.getWeekStartsOn());
		assertEquals(10, reopened.getFiscalYearStartsIn());
	}

	@Test
	void headerElementsAreReadWithoutTheProjectBody() throws Exception {
		// The task list is large and then broken: reading it at all would fail.
		String xml = "<Project xmlns=\"http://schemas.microsoft.com/project\"><Name>n</Name>"
			+ "<WeekStartDay>4</WeekStartDay><Tasks>" + "<Task><WeekStartDay>6</WeekStartDay></Task>".repeat(10_000)
			+ "<Task><";
		assertEquals(Map.of("WeekStartDay", "4"),
			MpoCalendarOptions.snapshot(xml.getBytes(StandardCharsets.UTF_8)));
	}

	private static Map<String, byte[]> entries(Path file) throws Exception {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		try (var zip = new ZipInputStream(Files.newInputStream(file))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				entries.put(entry.getName(), zip.readAllBytes());
		}
		return entries;
	}

	private static void rewrite(Path source, Path target, Consumer<Map<String, byte[]>> change) throws Exception {
		Map<String, byte[]> entries = entries(source);
		boolean listed = entries.containsKey(ENTRY);
		change.accept(entries);
		if (listed && !entries.containsKey(ENTRY)) {
			String manifest = new String(entries.get("META-INF/manifest.xml"), StandardCharsets.UTF_8)
				.replaceFirst("<[^<>]*path=\"" + ENTRY + "\"[^<>]*/>", "");
			entries.put("META-INF/manifest.xml", manifest.getBytes(StandardCharsets.UTF_8));
		}
		try (var zip = new ZipOutputStream(Files.newOutputStream(target))) {
			for (var entry : entries.entrySet()) {
				zip.putNextEntry(new ZipEntry(entry.getKey()));
				zip.write(entry.getValue());
				zip.closeEntry();
			}
		}
	}

	private static Project newProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("options", undo), undo);
		project.initialize(false, false);
		project.setCalendarOption(CalendarOption.getDefaultInstance().copy());
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Options task");
		return project;
	}

	private Project roundTrip(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		return open(path);
	}

	private Project open(Path path) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		Project reopened = reader.getProject();
		opened.open(reopened);
		return reopened;
	}
}
