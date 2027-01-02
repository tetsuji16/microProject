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
package com.microproject.model.resource;

import java.util.Objects;

import com.microproject.field.FieldParseException;
import com.microproject.model.calendar.WorkCalendar;

/**
 * The calendar that a resource has before or after an edit of one of its fields. The edit can give the resource a
 * calendar of its own (#4117), so Undo and Redo put back the very calendar and not only the field's value.
 */
public record ResourceCalendarState(WorkCalendar calendar, String calendarName, String resourceName) {
	public static ResourceCalendarState capture(ResourceImpl resource) {
		WorkCalendar calendar = resource.getWorkCalendar();
		return new ResourceCalendarState(calendar, calendar == null ? null : calendar.getName(), resource.getName());
	}

	/** The value for an Undo step: {@code value} alone when the field's setter restores the calendar with it. */
	public Object undoValue(Object value, ResourceCalendarState after) {
		boolean renamed = calendar == after.calendar && !Objects.equals(calendarName, after.calendarName)
			&& !Objects.equals(calendarName, resourceName);
		return calendar != after.calendar || renamed ? new Replay(value, calendar, renamed ? calendarName : null) : value;
	}

	/** The value for the Redo of the same step. */
	public Object redoValue(Object value, ResourceCalendarState before) {
		return calendar == before.calendar ? value : new Replay(value, calendar, null);
	}

	/** Writes the plain value of a field. */
	@FunctionalInterface
	public interface ValueWriter {
		void write(Object value) throws FieldParseException;
	}

	/**
	 * A field value together with the calendar that the resource has with it.
	 *
	 * @param calendarName the name to give back to a calendar that the edit renamed, otherwise null
	 */
	public record Replay(Object value, WorkCalendar calendar, String calendarName) {
		/** Called inside the resource's command, which takes everything back when a step fails. */
		public void apply(ResourceImpl resource, ValueWriter writer) throws FieldParseException {
			resource.getGlobalResource().writeBesideCalendar(() -> writer.write(value));
			resource.getGlobalResource().replaceWorkCalendar(calendar);
			if (calendar != null && calendarName != null) calendar.setName(calendarName);
		}

		@Override public String toString() { return String.valueOf(value); }
	}
}
