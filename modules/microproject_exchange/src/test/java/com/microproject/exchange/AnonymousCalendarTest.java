/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.calendar.BaseCalendarChoicesFixture;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;

class AnonymousCalendarTest {
	@RegisterExtension
	final BaseCalendarChoicesFixture choices = new BaseCalendarChoicesFixture();

	@Test void mppDoesNotPublishAnonymousBases() throws Exception {
		var service = CalendarService.getInstance();
		assertNamedChoices();
		var before = service.getBaseCalendars();
		var file = Path.of("testdata/mpxj/mpp9timephasedsegments.mpp").toAbsolutePath();
		var importer = new MspImporter() {
			WorkingCalendar anonymous;

			@Override protected void importCalendars(Project project) {
				super.importCalendars(project);
				for (var source : mpxProjectFile.getCalendars()) {
					if (Integer.valueOf(10).equals(source.getUniqueID())) {
						assertNull(source.getName());
						anonymous = (WorkingCalendar) state.getImportedCalendarService().findImportedCalendar(source);
					}
				}
			}
		};
		var project = importer.importProject(file.toString(), (v, l) -> {});
		try {
			assertTrue(ProjectFactory.createInstance().addProject(project, false, false));
			project.recalculate();
			assertNotNull(importer.anonymous);
			assertNull(importer.anonymous.getName());
			assertEquals(10, importer.anonymous.getUniqueId());
			assertFalse(service.getBaseCalendars().contains(importer.anonymous));
			assertEquals(55L * 3_600_000, ((NormalTask) project.findByUniqueId(17)).getWork(null));
			assertNamedChoices();
		} finally {
			project.dispose();
		}
		assertNamedChoices();
		assertTrue(service.getBaseCalendars().containsAll(before));
	}

	@Test void anonymousBasesStillInvalidateDerivedCalendars() {
		var service = CalendarService.getInstance();
		var base = WorkingCalendar.getStandardBasedInstance();
		base.setName(null);
		service.add(base);
		var derived = WorkingCalendar.getInstanceBasedOn(base);
		derived.setName(null);
		service.add(derived);
		assertFalse(service.getBaseCalendars().contains(base));
		assertTrue(service.getDerivedCalendars().contains(derived));
		derived.getConcreteInstance();
		assertFalse(derived.isInvalid());
		base.invalidate();
		assertTrue(derived.isInvalid());
		assertNamedChoices();
		var named = WorkingCalendar.getStandardBasedInstance();
		named.setName("New named base");
		service.add(named);
		assertSame(named, CalendarService.findBaseCalendar(named.getName()));
	}

	private static void assertNamedChoices() {
		for (var calendar : CalendarService.getInstance().getBaseCalendars())
			assertTrue(calendar.getName() != null && !calendar.getName().isBlank());
	}

	@Test void baselineAcceptsExplicitNullOnlyAlongsideText() throws Exception {
		var calendar = WorkingCalendar.getStandardBasedInstance();
		calendar.setName(null);
		var node = new JsonMapper().createObjectNode();
		MpoCalendarJson.writeCalendar(node, calendar);
		assertNull(MpoCalendarJson.readCalendar(node).getName());
		node.remove("name");
		assertThrows(IOException.class, () -> MpoCalendarJson.readCalendar(node));
		node.put("name", 1);
		assertThrows(IOException.class, () -> MpoCalendarJson.readCalendar(node));
		node.put("name", false);
		assertThrows(IOException.class, () -> MpoCalendarJson.readCalendar(node));
		node.putArray("name");
		assertThrows(IOException.class, () -> MpoCalendarJson.readCalendar(node));
		node.putObject("name");
		assertThrows(IOException.class, () -> MpoCalendarJson.readCalendar(node));
		node.putNull("name");
		node.putArray("week");
		assertThrows(IOException.class, () -> MpoCalendarJson.readCalendar(node));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"   ", "Plant shift"})
	void taskCalendarSurvivesMpo(String name) throws Exception {
		String xml = """
			<Project xmlns="http://schemas.microsoft.com/project">
			<Name>Calendar test</Name><ScheduleFromStart>1</ScheduleFromStart>
			<StartDate>2026-12-08T08:00:00</StartDate><CalendarUID>1</CalendarUID>
			<Calendars><Calendar><UID>1</UID><Name>Standard</Name><IsBaseCalendar>1</IsBaseCalendar>
			<BaseCalendarUID>-1</BaseCalendarUID></Calendar>
			<Calendar><UID>6</UID>%s<IsBaseCalendar>1</IsBaseCalendar><BaseCalendarUID>-1</BaseCalendarUID>
			<Exceptions><Exception><EnteredByOccurrences>0</EnteredByOccurrences>
			<TimePeriod><FromDate>2026-12-07T00:00:00</FromDate><ToDate>2026-12-07T23:59:00</ToDate></TimePeriod>
			<Occurrences>1</Occurrences><Name>Holiday</Name><Type>1</Type><DayWorking>0</DayWorking>
			</Exception></Exceptions></Calendar></Calendars>
			<Tasks><Task><UID>9</UID><ID>1</ID><Name>Shift</Name><Start>2026-12-08T08:00:00</Start>
			<Finish>2026-12-08T17:00:00</Finish><Duration>PT8H0M0S</Duration><DurationFormat>7</DurationFormat>
			<CalendarUID>6</CalendarUID></Task></Tasks></Project>
			""".formatted(name == null ? "" : "<Name>" + name + "</Name>");
		var project = new MspImporter().importProject(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
			"xml", (v, l) -> {});
		try {
			assertTrue(ProjectFactory.createInstance().addProject(project, false, false));
			assertNamedChoices();
			if (name != null && !name.isBlank())
				assertSame(((NormalTask) project.findByUniqueId(9)).getWorkCalendar(), CalendarService.findBaseCalendar(name));
			assertTask(project, name);
			var bytes = new ByteArrayOutputStream();
			assertTrue(new MpoFileImporter().saveProject(project, bytes));
			var loaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes.toByteArray()));
			try {
				assertTask(loaded, name);
				loaded.recalculate();
				assertTask(loaded, name);
				assertNamedChoices();
			} finally {
				loaded.dispose();
			}
		} finally {
			project.dispose();
		}
	}

	private static void assertTask(Project project, String name) {
		var task = (NormalTask) project.findByUniqueId(9);
		var calendar = (WorkingCalendar) task.getWorkCalendar();
		assertNotSame(project.getWorkCalendar(), calendar);
		assertEquals(name, calendar.getName());
		assertEquals(6, calendar.getUniqueId());
		assertEquals(6, calendar.getId());
		assertEquals(0, calendar.compare(instant("07T17"), instant("07T08"), false));
		assertEquals(instant("08T08"), task.getStart());
		assertEquals(instant("08T17"), task.getEnd());
	}

	private static long instant(String dayHour) {
		return Instant.parse("2026-12-" + dayHour + ":00:00Z").toEpochMilli();
	}
}
