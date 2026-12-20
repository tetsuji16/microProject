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
		Mpp14Calendars.encode(project, streams);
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
	void rejectsDuplicateCalendarIds() {
		ProjectFile project = new ProjectFile();
		ProjectCalendar first = project.addCalendar();
		ProjectCalendar second = project.addCalendar();
		second.setUniqueID(first.getUniqueID());
		assertThrows(IOException.class, () -> Mpp14Calendars.encode(project, new HashMap<>()));
	}
}
