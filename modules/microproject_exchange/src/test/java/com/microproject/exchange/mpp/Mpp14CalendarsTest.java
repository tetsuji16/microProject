/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mpxj.LocalTimeRange;
import org.mpxj.ProjectCalendar;
import org.mpxj.ProjectFile;
import org.mpxj.mpp.MPPReader;

class Mpp14CalendarsTest {
	@Test
	void encodesWorkingPeriodsAndHoliday() throws IOException {
		ProjectFile project = new ProjectFile();
		ProjectCalendar calendar = project.addCalendar();
		calendar.setName("Office");
		var hours = calendar.addCalendarHours(DayOfWeek.MONDAY);
		hours.add(new LocalTimeRange(LocalTime.of(9, 0), LocalTime.NOON));
		hours.add(new LocalTimeRange(LocalTime.of(13, 0), LocalTime.of(17, 0)));
		calendar.addCalendarException(LocalDate.of(2026, 12, 25)).setName("Holiday");
		Map<String, byte[]> streams = new HashMap<>();
		Mpp14Calendars.encode(project, Mpp14ResourceIds.of(project), streams);
		ByteBuffer meta = ByteBuffer.wrap(streams.get("   114/TBkndCal/VarMeta")).order(ByteOrder.LITTLE_ENDIAN);
		int offset = meta.getInt(40);
		ByteBuffer data = ByteBuffer.wrap(streams.get("   114/TBkndCal/Var2Data")).order(ByteOrder.LITTLE_ENDIAN);
		int start = offset + 4;
		assertEquals(2, data.getShort(start + 60 + 2));
		assertEquals(5400, data.getShort(start + 60 + 8));
		assertEquals(1800, data.getInt(start + 60 + 20));
		assertEquals(1, data.getShort(start + 420));
		assertEquals(1, data.getShort(start + 424 + 72));
	}

	@Test
	void calendarPeriodsAndHolidaySurviveMppRead() throws Exception {
		ProjectFile project = new ProjectFile();
		ProjectCalendar calendar = project.addCalendar();
		calendar.setName("Office");
		var hours = calendar.addCalendarHours(DayOfWeek.MONDAY);
		hours.add(new LocalTimeRange(LocalTime.of(9, 0), LocalTime.NOON));
		hours.add(new LocalTimeRange(LocalTime.of(13, 0), LocalTime.of(17, 0)));
		calendar.addCalendarException(LocalDate.of(2026, 12, 25)).setName("Holiday");
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		new Mpp14Writer().write(project, bytes);
		ProjectFile result = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
		ProjectCalendar restored = result.getCalendarByName("Office");
		assertEquals(2, restored.getHours(DayOfWeek.MONDAY).size());
		assertEquals(LocalTime.of(13, 0), restored.getHours(DayOfWeek.MONDAY).get(1).getStart());
		assertEquals("Holiday", restored.getException(LocalDate.of(2026, 12, 25)).getName());
	}

	@Test
	void preservesDatedWorkWeeks() throws Exception {
		ProjectFile project = new ProjectFile();
		var calendar = project.addCalendar();
		calendar.setName("Office");
		var week = calendar.addWorkWeek();
		week.setName("Summer");
		week.setDateRange(new org.mpxj.LocalDateRange(LocalDate.of(2026, 6, 1), LocalDate.of(2026, 8, 31)));
		week.addCalendarHours(DayOfWeek.MONDAY).add(new LocalTimeRange(LocalTime.of(7, 0), LocalTime.NOON));
		var bytes = new ByteArrayOutputStream();
		new Mpp14Writer().write(project, bytes);
		var restored = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()))
			.getCalendarByName("Office").getWorkWeeks().getFirst();
		assertEquals(week.getName(), restored.getName());
		assertEquals(week.getDateRange(), restored.getDateRange());
		assertEquals(week.getCalendarHours(DayOfWeek.MONDAY), restored.getCalendarHours(DayOfWeek.MONDAY));
	}
	@Test
	void preservesWeeklyRuleAndEffectiveDates() throws Exception {
		ProjectFile project = new ProjectFile();
		ProjectCalendar calendar = project.addDefaultBaseCalendar();
		project.setDefaultCalendar(calendar);
		project.getProjectProperties().setStartDate(java.time.LocalDateTime.of(2026, 1, 1, 8, 0));
		calendar.setName("Weekly");
		var recurrence = new org.mpxj.RecurringData();
		recurrence.setStartDate(LocalDate.of(2026, 1, 5));
		recurrence.setFinishDate(LocalDate.of(2026, 1, 30));
		recurrence.setUseEndDate(true);
		recurrence.setRecurrenceType(org.mpxj.RecurrenceType.WEEKLY);
		recurrence.setFrequency(2);
		recurrence.setWeeklyDay(DayOfWeek.MONDAY, true);
		var exception = calendar.addCalendarException(recurrence);
		exception.setName("Alternate Monday");
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		new Mpp14Writer().write(project, bytes);
		var model = new com.microproject.exchange.mpx.MspImporter().importProject(
			new ByteArrayInputStream(bytes.toByteArray()), "mpp", (v, label) -> {});
		bytes.reset();
		new Mpp14Writer().write(Mpp14Export.snapshot(model), bytes);
		var restored = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray())).getCalendarByName("Weekly");
		assertEquals("Alternate Monday", restored.getCalendarExceptions().getFirst().getName());
		var saved = restored.getCalendarExceptions().getFirst().getRecurring();
		assertEquals(recurrence.getRecurrenceType(), saved.getRecurrenceType());
		assertEquals(recurrence.getFrequency(), saved.getFrequency());
		org.junit.jupiter.api.Assertions.assertArrayEquals(recurrence.getDates(), saved.getDates());
		for (LocalDate date : recurrence.getDates()) {
			org.junit.jupiter.api.Assertions.assertNotNull(restored.getException(date));
		}
		org.junit.jupiter.api.Assertions.assertNull(restored.getException(LocalDate.of(2026, 1, 12)));
	}

	@Test
	void preservesCalendarRulePatternsAndWorkingHours() throws Exception {
		for (var type : org.mpxj.RecurrenceType.values()) {
			for (boolean relative : new boolean[] { false, true }) {
				if (type == org.mpxj.RecurrenceType.WEEKLY || type == org.mpxj.RecurrenceType.DAILY && relative) continue;
				var project = new ProjectFile();
				var calendar = project.addCalendar();
				calendar.setName("Rules");
				var rule = new org.mpxj.RecurringData();
				rule.setRecurrenceType(type);
				rule.setStartDate(LocalDate.of(2026, 1, 1));
				rule.setFinishDate(LocalDate.of(2028, 12, 31));
				rule.setUseEndDate(true);
				rule.setRelative(relative);
				rule.setFrequency(type == org.mpxj.RecurrenceType.YEARLY ? 1 : 2);
				rule.setDayNumber(relative ? 2 : 15);
				rule.setDayOfWeek(DayOfWeek.TUESDAY);
				rule.setMonthNumber(3);
				var exception = calendar.addCalendarException(rule);
				exception.add(new LocalTimeRange(LocalTime.of(9, 0), LocalTime.NOON));
				var bytes = new ByteArrayOutputStream();
				new Mpp14Writer().write(project, bytes);
				var saved = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()))
					.getCalendarByName("Rules").getCalendarExceptions().getFirst();
				assertEquals(type, saved.getRecurring().getRecurrenceType());
				assertEquals(relative, saved.getRecurring().getRelative());
				org.junit.jupiter.api.Assertions.assertArrayEquals(rule.getDates(), saved.getRecurring().getDates());
				assertEquals(exception.get(0), saved.get(0));
			}
		}
	}

	@Test
	void rejectsDuplicateCalendarIds() {
		ProjectFile project = new ProjectFile();
		ProjectCalendar first = project.addCalendar();
		ProjectCalendar second = project.addCalendar();
		second.setUniqueID(first.getUniqueID());
		assertThrows(IOException.class, () -> Mpp14Calendars.encode(project, Mpp14ResourceIds.of(project), new HashMap<>()));
	}
}
