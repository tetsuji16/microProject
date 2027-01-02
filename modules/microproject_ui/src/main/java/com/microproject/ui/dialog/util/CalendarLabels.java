/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.dialog.util;

import com.microproject.configuration.Configuration;
import com.microproject.model.calendar.WorkingCalendar;

/** The text of a calendar in a list of choices, which tells calendars of an equal name apart. */
public final class CalendarLabels {
	private CalendarLabels() {
	}

	/** The name, with the UID when another calendar of {@code choices} has the same name. */
	public static String label(WorkingCalendar calendar, Iterable<?> choices) {
		for (Object other : choices)
			if (other != calendar && other instanceof WorkingCalendar namesake
					&& java.util.Objects.equals(namesake.getName(), calendar.getName()))
				return withUid(calendar);
		return calendar.getName();
	}

	static String withUid(WorkingCalendar calendar) {
		return calendar + " (" + Configuration.getFieldFromId("Field.taskCalendar").getName() + " #" + calendar.getUniqueId() + ")";
	}
}
