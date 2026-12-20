/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpp;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.mpxj.DayType;
import org.mpxj.LocalTimeRange;
import org.mpxj.ProjectCalendar;
import org.mpxj.ProjectCalendarException;
import org.mpxj.ProjectCalendarHours;
import org.mpxj.ProjectFile;
import org.mpxj.Resource;

/** Writes MPP14 calendar records and their variable data. */
final class Mpp14Calendars {
	private static final LocalDate EPOCH = LocalDate.of(1983, 12, 31);
	private static final String PREFIX = "   114/TBkndCal/";

	private Mpp14Calendars() {
	}

	static void encode(ProjectFile project, Map<String, byte[]> streams) throws IOException {
		int count = project.getCalendars().size();
		ByteBuffer fixed = Mpp14Binary.buffer(Math.multiplyExact(count, 12));
		Mpp14Variables variable = new Mpp14Variables();
		Set<Integer> ids = new HashSet<>();
		for (ProjectCalendar calendar : project.getCalendars()) {
			Integer id = calendar.getUniqueID();
			if (id == null || id <= 0 || !ids.add(id)) {
				throw new IOException("Invalid or duplicate MPP14 calendar ID: " + id);
			}
			if (!calendar.getWorkWeeks().isEmpty()) {
				throw new IOException("MPP14 calendar work weeks are not yet supported");
			}
			Integer parent = calendar.getParentUniqueID();
			int resourceId = 0;
			for (Resource resource : project.getResources()) {
				if (resource.getCalendar() == calendar) {
					if (resource.getUniqueID() == null || resourceId != 0) {
						throw new IOException("Invalid calendar resource association");
					}
					resourceId = resource.getUniqueID();
				}
			}
			fixed.putInt(parent == null ? -1 : parent).putInt(resourceId).putInt(id);
			byte[] name = Mpp14Binary.text(calendar.getName() == null ? "" : calendar.getName());
			variable.add(id, 1, name);
			variable.add(id, 8, calendarData(calendar));
		}
		streams.put(PREFIX + "FixedMeta", Mpp14Binary.fixedMeta(10, count, 12));
		streams.put(PREFIX + "FixedData", fixed.array());
		variable.write(streams, PREFIX);
	}

	private static byte[] calendarData(ProjectCalendar calendar) throws IOException {
		ByteArrayOutputStream data = new ByteArrayOutputStream();
		ByteBuffer days = Mpp14Binary.buffer(424);
		for (int index = 0; index < 7; index++) {
			DayOfWeek day = DayOfWeek.of((index + 6) % 7 + 1);
			int offset = index * 60;
			if (calendar.getCalendarDayType(day) == DayType.DEFAULT && calendar.getParent() != null) {
				days.putShort(offset, (short) 1);
			} else {
				ProjectCalendarHours hours = calendar.getHours(day);
				putHours(days, offset + 2, offset + 8, offset + 20, hours);
			}
		}
		if (calendar.getCalendarExceptions().size() > 32767) {
			throw new IOException("Too many MPP14 calendar exceptions");
		}
		days.putShort(420, (short) calendar.getCalendarExceptions().size());
		data.writeBytes(days.array());
		for (ProjectCalendarException exception : calendar.getCalendarExceptions()) {
			if (exception.getRecurring() != null) {
				throw new IOException("Recurring MPP14 calendar exceptions are not yet supported");
			}
			byte[] name = exception.getName() == null ? new byte[0] : Mpp14Binary.text(exception.getName());
			int padded = (name.length + 3) & ~3;
			ByteBuffer record = Mpp14Binary.buffer(92 + padded);
			record.putShort(0, date(exception.getFromDate()));
			record.putShort(2, date(exception.getToDate()));
			record.putShort(72, (short) 1);
			putHours(record, 14, 20, 32, exception);
			record.putInt(88, name.length);
			record.position(92);
			record.put(name);
			data.writeBytes(record.array());
		}
		return data.toByteArray();
	}

	private static short date(LocalDate date) throws IOException {
		if (date == null) {
			throw new IOException("Missing MPP14 calendar exception date");
		}
		long days = ChronoUnit.DAYS.between(EPOCH, date);
		if (days < 0 || days >= 65535) {
			throw new IOException("MPP14 calendar date out of range: " + date);
		}
		return (short) days;
	}

	private static void putHours(ByteBuffer buffer, int countOffset, int startOffset, int durationOffset,
		ProjectCalendarHours hours) throws IOException {
		int count = hours == null ? 0 : hours.size();
		if (count > 5) {
			throw new IOException("MPP14 supports at most five calendar periods per day");
		}
		buffer.putShort(countOffset, (short) count);
		for (int i = 0; i < count; i++) {
			LocalTimeRange range = hours.get(i);
			LocalTime start = range.getStart();
			LocalTime end = range.getEnd();
			if (start == null || end == null || start.toSecondOfDay() % 60 != 0 || end.toSecondOfDay() % 60 != 0
				|| start.getNano() != 0 || end.getNano() != 0) {
				throw new IOException("MPP14 calendar periods must use whole minutes");
			}
			int startMinutes = start.toSecondOfDay() / 60;
			int duration = end.toSecondOfDay() / 60 - startMinutes;
			if (duration <= 0 && end.equals(LocalTime.MIDNIGHT)) {
				duration += 1440;
			}
			if (duration <= 0) {
				throw new IOException("Invalid MPP14 calendar period");
			}
			buffer.putShort(startOffset + i * 2, (short) (startMinutes * 10));
			buffer.putInt(durationOffset + i * 4, duration * 10);
		}
	}
}
