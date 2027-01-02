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
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.mpxj.DayType;
import org.mpxj.LocalTimeRange;
import org.mpxj.ProjectCalendar;
import org.mpxj.ProjectCalendarException;
import org.mpxj.ProjectCalendarHours;
import org.mpxj.ProjectFile;
import org.mpxj.Resource;
import org.mpxj.RecurringData;
import org.mpxj.RecurrenceType;

/** Writes MPP14 calendar records and their variable data. */
final class Mpp14Calendars {
	private static final LocalDate EPOCH = LocalDate.of(1983, 12, 31);
	private static final String PREFIX = "   114/TBkndCal/";
	/** The owner that Project writes for a base calendar. 0 would name the blank resource row. */
	private static final int NO_RESOURCE = -1;
	private static final int MAX_EXCEPTION_RECORDS = 32767;
	static final long MAX_EXCEPTION_PROOF = 131_072;

	private Mpp14Calendars() {
	}

	static void encode(ProjectFile project, Mpp14ResourceIds resourceIds, Map<String, byte[]> streams) throws IOException {
		int count = project.getCalendars().size();
		ByteBuffer fixed = Mpp14Binary.buffer(Math.multiplyExact(count, 12));
		Mpp14Variables variable = new Mpp14Variables();
		Set<Integer> ids = new HashSet<>();
		for (ProjectCalendar calendar : project.getCalendars()) {
			Integer id = calendar.getUniqueID();
			if (id == null || id <= 0 || !ids.add(id)) {
				throw new IOException("Invalid or duplicate MPP14 calendar ID: " + id);
			}
			Integer parent = calendar.getParentUniqueID();
			Integer resourceId = null;
			for (Resource resource : project.getResources()) {
				if (resource.getCalendar() == calendar) {
					if (resource.getUniqueID() == null || resourceId != null) {
						throw new IOException("Invalid calendar resource association");
					}
					resourceId = resourceIds.get(resource.getUniqueID());
				}
			}
			fixed.putInt(parent == null ? -1 : parent).putInt(resourceId == null ? NO_RESOURCE : resourceId).putInt(id);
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
		List<ProjectCalendarException> exceptions = new ArrayList<>();
		var declarations = calendar.getCalendarExceptions();
		// Bound each declaration and the total before our explicit expansion or
		// recurrence encoding. MPXJ may sort/materialize its own declarations
		// when returning this list; this guard does not control that accessor.
		checkExceptionBudget(declarations, true);
		for (ProjectCalendarException exception : declarations) {
			var rule = exception.getRecurring();
			if (!requiresExplicitOccurrences(rule)) {
				exceptions.add(exception);
			} else {
				// The format has no working-days-only bit or multi-year interval.
				var expandedCalendar = new ProjectFile().addCalendar();
				for (LocalDate occurrence : rule.getDates()) {
					var expanded = expandedCalendar.addCalendarException(occurrence, occurrence);
					expanded.setName(exception.getName());
					for (var range : exception) expanded.add(range);
					exceptions.add(expanded);
				}
			}
		}
		if (exceptions.size() > MAX_EXCEPTION_RECORDS) {
			throw new IOException("Too many MPP14 calendar exceptions");
		}
		days.putShort(420, (short) exceptions.size());
		data.writeBytes(days.array());
		for (ProjectCalendarException exception : exceptions) {
			byte[] name = exception.getName() == null ? new byte[0] : Mpp14Binary.text(exception.getName());
			int padded = (name.length + 3) & ~3;
			ByteBuffer record = Mpp14Binary.buffer(92 + padded);
			record.putShort(0, date(exception.getFromDate()));
			record.putShort(2, date(exception.getToDate()));
			putRecurrence(record, exception);
			putHours(record, 14, 20, 32, exception);
			record.putInt(88, name.length);
			record.position(92);
			record.put(name);
			data.writeBytes(record.array());
		}
		if (!calendar.getWorkWeeks().isEmpty()) {
			// Four-byte work week section header precedes the dated week records.
			data.writeBytes(new byte[4]);
			for (var week : calendar.getWorkWeeks()) {
				var range = week.getDateRange();
				if (range == null) throw new IOException("Missing MPP14 work week date range");
				ByteBuffer record = Mpp14Binary.buffer(436);
				for (int index = 0; index < 7; index++) {
					DayOfWeek day = DayOfWeek.of((index + 6) % 7 + 1);
					int offset = index * 60;
					if (week.getCalendarDayType(day) == DayType.DEFAULT) {
						record.putShort(offset, (short) 1);
					} else {
						putHours(record, offset + 2, offset + 8, offset + 20, week.getCalendarHours(day));
					}
				}
				record.putShort(420, date(range.getStart()));
				record.putShort(422, date(range.getEnd()));
				byte[] name = week.getName() == null ? new byte[0] : Mpp14Binary.text(week.getName());
				record.putInt(432, name.length);
				data.writeBytes(record.array());
				data.writeBytes(name);
				data.writeBytes(new byte[(-name.length) & 3]);
			}
		}
		return data.toByteArray();
	}

	static boolean contiguousDailySpan(RecurringData rule) {
		return rule != null && rule.getRecurrenceType() == RecurrenceType.DAILY
			&& (rule.getFrequency() == null || rule.getFrequency() == 1) && !rule.getWorkingDaysOnly();
	}

	private static boolean requiresExplicitOccurrences(RecurringData rule) {
		return rule != null && (rule.getWorkingDaysOnly()
			|| rule.getRecurrenceType() == RecurrenceType.YEARLY && rule.getFrequency() != null && rule.getFrequency() > 1);
	}

	/**
	 * Bound MPXJ's generated date array without calling getDates. MPXJ 16.12.2
	 * uses the declared finish if present, otherwise the occurrence count; the
	 * yearly calculation advances one year regardless of its frequency field.
	 */
	private static long occurrenceUpperBound(RecurringData rule) throws IOException {
		LocalDate first = rule.getStartDate();
		LocalDate last = rule.getFinishDate();
		date(first);
		int frequency = rule.getFrequency() == null ? 1 : rule.getFrequency();
		if (frequency < 1 || frequency > 65535 || rule.getRecurrenceType() == null)
			throw new IOException("Invalid calendar recurrence count or frequency");
		if (last == null) {
			return rule.getOccurrences() == null ? 1L : Math.max(1L, rule.getOccurrences());
		}
		date(last);
		long span = ChronoUnit.DAYS.between(first, last);
		if (span < 0) throw new IOException("Invalid calendar recurrence date range");
		return switch (rule.getRecurrenceType()) {
			case DAILY -> span / frequency + 1;
			case WEEKLY -> {
				// The library starts on the Sunday preceding the first day.
				int days = 0;
				for (var day : DayOfWeek.values()) if (rule.getWeeklyDay(day)) days++;
				if (days == 0) throw new IOException("Weekly exception has no weekdays");
				long weekSpan = span + first.getDayOfWeek().getValue() % 7;
				yield Math.min(span + 1, (weekSpan / (7L * frequency) + 1) * days);
			}
			case MONTHLY -> ChronoUnit.MONTHS.between(YearMonth.from(first), YearMonth.from(last)) / frequency + 1;
			case YEARLY -> (long) last.getYear() - first.getYear() + 1;
		};
	}

	static void checkExceptionBudget(List<ProjectCalendarException> declarations, boolean encoding) throws IOException {
		long records = 0;
		long proof = 0;
		long generated = 0;
		for (var exception : declarations) {
			var rule = exception.getRecurring();
			long count = rule == null ? 1 : occurrenceUpperBound(rule);
			if (count > 65535) throw new IOException("Too many MPP14 calendar exception dates before recurrence expansion");
			records += requiresExplicitOccurrences(rule) ? count : 1;
			generated += count;
			proof += rule == null || contiguousDailySpan(rule) ? 1 : count;
			if (encoding && records > MAX_EXCEPTION_RECORDS)
				throw new IOException("Too many MPP14 calendar exception records before recurrence expansion");
			if (generated > MAX_EXCEPTION_PROOF || proof > MAX_EXCEPTION_PROOF)
				throw new IOException("Too many MPP14 calendar exception dates before recurrence expansion");
		}
	}

	private static void putRecurrence(ByteBuffer record, ProjectCalendarException exception) throws IOException {
		var rule = exception.getRecurring();
		if (rule == null) {
			record.putShort(72, (short) 1);
			return;
		}
		int count = rule.getDates().length;
		int frequency = rule.getFrequency() == null ? 1 : rule.getFrequency();
		if (count < 1 || count > 65535 || frequency < 1 || frequency > 65535)
			throw new IOException("Invalid calendar recurrence count or frequency");
		record.putShort(4, (short) count);
		switch (rule.getRecurrenceType()) {
			case DAILY -> {
				record.putShort(72, (short) 7);
				record.putShort(76, (short) frequency);
			}
			case WEEKLY -> {
				int mask = 0;
				for (DayOfWeek day : DayOfWeek.values()) {
					if (rule.getWeeklyDay(day)) mask |= 1 << (day.getValue() % 7);
				}
				if (mask == 0) throw new IOException("Weekly exception has no weekdays");
				record.putShort(72, (short) 6);
				record.put(76, (byte) mask);
				record.putShort(78, (short) frequency);
			}
			case MONTHLY, YEARLY -> {
				boolean yearly = rule.getRecurrenceType() == org.mpxj.RecurrenceType.YEARLY;
				boolean relative = rule.getRelative();
				if (!yearly && !relative && frequency > 255) throw new IOException("Monthly interval exceeds MPP14 limit");
				record.putShort(72, (short) ((yearly ? 2 : 4) + (relative ? 1 : 0)));
				if (yearly) record.put(76, (byte) (rule.getMonthNumber() - 1));
				else record.putShort(78, (short) frequency);
				int offset = yearly ? 77 : 76;
				record.put(offset, (byte) (rule.getDayNumber() - (relative ? 1 : 0)));
				if (relative) record.put(offset + 1, (byte) (rule.getDayOfWeek().getValue() % 7 + 3));
			}
		}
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
