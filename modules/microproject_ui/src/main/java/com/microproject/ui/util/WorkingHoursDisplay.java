/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import java.text.DateFormat;
import java.text.DateFormatSymbols;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.IntFunction;

import com.microproject.i18n.Messages;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkRange;
import com.microproject.model.calendar.WorkingHours;

/** Working hours as screen text, in the language of the user. */
public final class WorkingHoursDisplay {
	private WorkingHoursDisplay() { }

	/**
	 * One line for each day of the week from Sunday; consecutive days with the same hours share a line.
	 *
	 * @param weekDay the day for 0 (Sunday) to 6 (Saturday), or null when no calendar defines it
	 */
	public static String week(IntFunction<WorkDay> weekDay) {
		String[] names = new DateFormatSymbols().getShortWeekdays();
		List<String> lines = new ArrayList<>();
		int first = 0;
		String hours = hours(weekDay.apply(0));
		for (int day = 1; day <= 7; day++) {
			String next = day < 7 ? hours(weekDay.apply(day)) : null;
			if (hours.equals(next)) continue;
			String days = first == day - 1 ? names[first + 1] : format("WorkingHours.DayRange", names[first + 1], names[day]);
			lines.add(format("WorkingHours.DayLine", days, hours));
			first = day;
			hours = next;
		}
		return String.join("\n", lines);
	}

	private static String hours(WorkDay day) {
		if (day == null) return Messages.getString("TaskInspector.Inherit");
		WorkingHours hours = day.getWorkingHours();
		if (hours == null || !hours.hasHours()) return Messages.getString("TaskInspector.Nonworking");
		DateFormat time = ScheduleDateDisplay.inPlanZone(DateFormat.getTimeInstance(DateFormat.SHORT));
		String text = null;
		for (WorkRange range : hours.getIntervals()) {
			if (range == null) continue;
			String next = format("WorkingHours.TimeRange", time.format(new Date(range.getStart())), time.format(new Date(range.getEnd())));
			text = text == null ? next : format("WorkingHours.List", text, next);
		}
		// The interface font has no narrow no-break space, which English time patterns put before AM and PM.
		return text.replace('\u202f', ' ');
	}

	private static String format(String key, Object... values) {
		return MessageFormat.format(Messages.getString(key), values);
	}
}
