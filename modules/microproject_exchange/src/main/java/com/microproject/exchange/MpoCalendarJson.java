/*******************************************************************************
* MIT License
*
* Copyright (c) 2026 microProject
******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import com.microproject.configuration.Settings;
import com.microproject.util.DateTime;
import com.microproject.model.calendar.CalendarDefinition;
import com.microproject.model.calendar.CalendarRecurrence;
import com.microproject.model.calendar.RecurringCalendarException;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkRange;
import com.microproject.model.calendar.WorkWeek;
import com.microproject.model.calendar.WorkWeekPeriod;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkingHours;
import static com.microproject.exchange.MpoJsonValues.*;

/** Writes and reads the calendar and recurrence objects shared by the baseline and schedule sidecars (#1873). */
final class MpoCalendarJson {
	private static final int MAX_RECORD_COUNT = MpoFileImporter.MAX_RECORD_COUNT;

	private MpoCalendarJson() {
	}

	static void writeCalendar(ObjectNode node, com.microproject.model.calendar.WorkCalendar calendar) {
		CalendarDefinition definition = calendar.getConcreteInstance();
		node.put("name", calendar.getName());
		writeCalendarBody(node, definition::getWeekDay, definition.getExceptionDays(),
			definition.getWorkWeekPeriods(), definition.getRecurringExceptions());
	}

	/**
	* Shared week / exceptions / workWeeks / recurringExceptions block of both calendar schemas. The
	* callers differ on purpose in what they pass: project and resource calendars write their
	* concrete (inheritance-resolved) definition, schedule calendars write only their own differences.
	*/
	static void writeCalendarBody(ObjectNode node, java.util.function.IntFunction<WorkDay> weekDay,
		WorkDay[] exceptionDays, java.util.List<WorkWeekPeriod> workWeekPeriods,
		java.util.List<RecurringCalendarException> recurringExceptions) {
		var week = node.putArray("week");
		for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++)
			writeCalendarDay(week.addObject(), weekDay.apply(day));
		var exceptions = node.putArray("exceptions");
		for (WorkDay day : exceptionDays) writeCalendarDay(exceptions.addObject(), day);
		var periods = node.putArray("workWeeks");
		for (WorkWeekPeriod period : workWeekPeriods) {
			ObjectNode item = periods.addObject();
			item.put("name", period.getName());
			item.put("start", period.getStart());
			item.put("end", period.getEnd());
			var days = item.putArray("week");
			for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++)
				writeCalendarDay(days.addObject(), period.getWeekDay(day));
		}
		var recurring = node.putArray("recurringExceptions");
		for (RecurringCalendarException exception : recurringExceptions) {
			ObjectNode item = recurring.addObject();
			writeCalendarDay(item.putObject("template"), exception.getTemplate());
			writeRecurrence(item.putObject("recurrence"), exception.getRecurrence());
		}
	}

	static void writeCalendarDay(ObjectNode node, WorkDay day) {
		if (day == null) {
			node.put("defined", false);
			return;
		}
		node.put("defined", true);
		node.put("start", day.getStart());
		node.put("end", day.getEnd());
		node.put("description", day.getDescription() == null ? "" : day.getDescription());
		var ranges = node.putArray("ranges");
		java.util.List<WorkRange> intervals = day.getWorkingHours().getIntervals();
		for (int index = 0; index < intervals.size(); index++) {
			WorkRange range = intervals.get(index);
			if (range == null) continue;
			ObjectNode item = ranges.addObject();
			item.put("index", index);
			item.put("start", range.getStart());
			item.put("end", range.getEnd());
			item.put("overtime", range.isOvertime());
		}
	}

	static void writeRecurrence(ObjectNode node, CalendarRecurrence recurrence) {
		node.put("pattern", recurrence.getPattern().name());
		node.put("endMode", recurrence.getEndMode().name());
		node.put("start", recurrence.getStartDate());
		node.put("finish", recurrence.getFinishDate());
		node.put("count", recurrence.getOccurrenceCount());
		node.put("frequency", recurrence.getFrequency());
		node.put("workingDaysOnly", recurrence.isWorkingDaysOnly());
		node.put("relative", recurrence.isRelative());
		node.put("ordinal", recurrence.getOrdinal());
		node.put("weekday", recurrence.getWeekday());
		node.put("month", recurrence.getMonth());
		node.put("dayOfMonth", recurrence.getDayOfMonth());
		var weekdays = node.putArray("weekdays");
		java.util.BitSet selected = recurrence.getWeekdays();
		for (int day = selected.nextSetBit(0); day >= 0; day = selected.nextSetBit(day + 1)) weekdays.add(day);
	}

	static WorkingCalendar readCalendar(JsonNode node) throws IOException {
		return readCalendarDefinition(node, "baseline", true).copyForBaselineSnapshot();
	}

	static WorkingCalendar readCalendarDefinition(JsonNode node, String context) throws IOException {
		return readCalendarDefinition(node, context, false);
	}

	private static WorkingCalendar readCalendarDefinition(JsonNode node, String context, boolean effective)
			throws IOException {
		JsonNode weekNode = node.path("week");
		JsonNode exceptionsNode = node.path("exceptions");
		JsonNode periodsNode = node.path("workWeeks");
		JsonNode recurringNode = node.path("recurringExceptions");
		JsonNode name = node.path("name");
		if ((!name.isTextual() && !name.isNull()) || !weekNode.isArray()
				|| weekNode.size() != WorkWeek.DAYS_IN_WEEK || !exceptionsNode.isArray()
				|| exceptionsNode.size() > MAX_RECORD_COUNT || !periodsNode.isArray()
				|| periodsNode.size() > MAX_RECORD_COUNT || !recurringNode.isArray()
				|| recurringNode.size() > MAX_RECORD_COUNT)
			throw new IOException("Invalid mpo " + context + " calendar");
		WorkingCalendar calendar = WorkingCalendar.getInstance();
		calendar.setName(name.textValue());
		for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++)
			calendar.setWeekDay(day, readCalendarDay(weekNode.get(day), effective));
		for (JsonNode exception : exceptionsNode) calendar.addOrReplaceException(readCalendarDay(exception, effective));
		for (JsonNode periodNode : periodsNode) {
			JsonNode periodWeek = periodNode.path("week");
			if (!periodNode.path("name").isTextual() || !periodWeek.isArray()
					|| periodWeek.size() != WorkWeek.DAYS_IN_WEEK)
				throw new IOException("Invalid mpo " + context + " work-week period");
			long periodStart = integralLong(periodNode.path("start"), "start");
			long periodEnd = integralLong(periodNode.path("end"), "end");
			WorkWeek week = new WorkWeek();
			for (int day = 0; day < WorkWeek.DAYS_IN_WEEK; day++) week.setWeekDay(day, readCalendarDay(periodWeek.get(day), effective));
			calendar.addOrReplaceWorkWeekPeriod(new WorkWeekPeriod(periodNode.path("name").textValue(),
				periodStart, periodEnd, week));
		}
		for (JsonNode recurring : recurringNode) {
			WorkDay template = readCalendarDay(recurring.path("template"), effective);
			CalendarRecurrence rule = readRecurrence(recurring.path("recurrence"));
			calendar.addOrReplaceRecurringException(new RecurringCalendarException(template, rule));
		}
		return calendar;
	}

	private static WorkDay readCalendarDay(JsonNode node, boolean effective) throws IOException {
		if (!node.path("defined").isBoolean()) throw new IOException("Invalid mpo calendar day defined flag");
		if (!node.path("defined").booleanValue()) return null;
		if (!node.path("description").isTextual() || !node.path("ranges").isArray())
			throw new IOException("Invalid mpo calendar day");
		WorkDay day = new WorkDay(integralLong(node.path("start"), "start"), integralLong(node.path("end"), "end"),
			node.path("description").textValue());
		int count = node.path("ranges").size();
		boolean extended = count > Settings.CALENDAR_INTERVALS;
		WorkingHours hours;
		try {
			hours = effective ? WorkingHours.forSavedIntersection(count) : new WorkingHours();
		} catch (IllegalArgumentException invalidCount) {
			throw new IOException("Invalid mpo calendar day", invalidCount);
		}
		if (count > hours.getIntervals().size()) throw new IOException("Invalid mpo calendar day");
		java.util.HashSet<Integer> indexes = new java.util.HashSet<>();
		for (JsonNode range : node.path("ranges")) {
			if (!range.path("overtime").isBoolean())
				throw new IOException("Invalid mpo calendar work range");
			int index = integralInt(range.path("index"), "index");
			if (index < 0 || index >= hours.getIntervals().size() || !indexes.add(Integer.valueOf(index)))
				throw new IOException("Duplicate or out-of-range mpo calendar work range");
			try {
				long start = integralLong(range.path("start"), "start");
				long end = integralLong(range.path("end"), "end");
				if (extended && (start < 0L || end <= start || end > DateTime.hour24()))
					throw new IOException("Invalid mpo calendar intersection");
				hours.setInterval(index, start, end);
			} catch (Exception exception) {
				throw new IOException("Invalid mpo calendar work range", exception);
			}
			WorkRange restored = hours.getInterval(index);
			if (restored != null) restored.setOvertime(range.path("overtime").booleanValue());
		}
		// Only computed days may exceed the ordinary editable limit. Such an intersection
		// has a dense sequence of ordered, nonoverlapping intervals; never accept lost slots.
		if (extended) {
			WorkRange previous = null;
			for (WorkRange current : hours.getIntervals()) {
				if (current == null || (previous != null && current.getStart() < previous.getEnd()))
					throw new IOException("Invalid mpo calendar intersection");
				previous = current;
			}
		}
		day.setWorkingHours(hours);
		return day;
	}

	static CalendarRecurrence readRecurrence(JsonNode node) throws IOException {
		try {
			CalendarRecurrence.Pattern pattern = CalendarRecurrence.Pattern.valueOf(requiredText(node, "pattern"));
			CalendarRecurrence.EndMode endMode = CalendarRecurrence.EndMode.valueOf(requiredText(node, "endMode"));
			long start = requiredLong(node, "start");
			long finish = requiredLong(node, "finish");
			int count = requiredInt(node, "count");
			int frequency = requiredInt(node, "frequency");
			boolean relative = requiredBoolean(node, "relative");
			int dayOfMonth = requiredInt(node, "dayOfMonth");
			int ordinal = requiredInt(node, "ordinal");
			int weekday = requiredInt(node, "weekday");
			int month = requiredInt(node, "month");
			return switch (pattern) {
				case DAILY -> CalendarRecurrence.daily(start, frequency, requiredBoolean(node, "workingDaysOnly"),
					endMode, finish, count);
				case WEEKLY -> {
					java.util.BitSet weekdays = new java.util.BitSet(8);
					JsonNode weekdayNodes = node.path("weekdays");
					if (!weekdayNodes.isArray()) throw new IOException("Invalid mpo weekly recurrence weekdays");
					for (JsonNode item : weekdayNodes) {
						int weekdayCode = integralInt(item, "weekday");
						if (weekdayCode < 1 || weekdayCode > 7)
							throw new IOException("Invalid mpo weekly recurrence weekday");
						weekdays.set(weekdayCode);
					}
					yield CalendarRecurrence.weekly(start, frequency, weekdays, endMode, finish, count);
				}
				case MONTHLY -> CalendarRecurrence.monthly(start, frequency, relative, dayOfMonth, ordinal,
					weekday, endMode, finish, count);
				case YEARLY -> CalendarRecurrence.yearly(start, frequency, relative, month, dayOfMonth,
					ordinal, weekday, endMode, finish, count);
			};
		} catch (IOException exception) {
			throw exception;
		} catch (RuntimeException exception) {
			throw new IOException("Invalid mpo baseline calendar recurrence", exception);
		}
	}
}
