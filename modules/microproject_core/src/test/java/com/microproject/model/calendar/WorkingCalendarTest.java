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
package com.microproject.model.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.util.Calendar;

import org.junit.jupiter.api.Test;

import com.microproject.options.CalendarOption;
import com.microproject.util.DateTime;

class WorkingCalendarTest {
	@Test
	void makeScratchCopyCopiesNameWithoutSharingIdentity() {
		WorkingCalendar original = WorkingCalendar.getInstance();
		original.setName("Original");

		WorkingCalendar copy = original.makeScratchCopy();

		assertNotSame(original, copy);
		assertEquals("Original", copy.getName());
		copy.setName("Copy");
		assertEquals("Original", original.getName());
	}

	@Test
	void mutatorsInvalidateConcreteCalendarCache() {
		WorkingCalendar calendar = WorkingCalendar.getInstance();
		calendar.getConcreteInstance();
		assertFalse(calendar.isInvalid());

		calendar.addCalendarTime(0L, CalendarOption.getInstance().getMillisPerDay());

		assertTrue(calendar.isInvalid());
	}

	@Test
	void failedSerializationRestoresTheBaseCalendar() throws Exception {
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		calendar.addOrReplaceException(new FailingWorkDay(timestamp(2024, Calendar.JUNE, 4)));
		WorkCalendar base = calendar.getBaseCalendar();
		assertTrue(base != null, "the fixture must have a base calendar to restore");
		ObjectOutputStream out = new ObjectOutputStream(new ByteArrayOutputStream());

		org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> out.writeObject(calendar));

		assertEquals(base, calendar.getBaseCalendar(),
			"a failed save must not leave the live calendar without its base");
	}

	/** A serializable member whose write fails so the calendar's writeObject aborts mid-save. */
	private static final class FailingWorkDay extends WorkDay {
		private static final long serialVersionUID = 1L;

		FailingWorkDay(long start) {
			super(start);
		}

		private void writeObject(ObjectOutputStream out) throws IOException {
			throw new IOException("simulated write failure");
		}
	}

	@Test
	void derivedCalendarScratchCopyKeepsExceptionsIndependent() throws Exception {
		WorkingCalendar derived = WorkingCalendar.getStandardBasedInstance();
		WorkDay exception = new WorkDay(timestamp(2024, Calendar.JUNE, 4));
		derived.addOrReplaceException(exception);

		WorkingCalendar copy = derived.makeScratchCopy();
		copy.removeException(findException(copy, exception.getStart()));

		assertEquals(3, derived.getConcreteInstance().getExceptions().length);
		assertEquals(2, copy.getConcreteInstance().getExceptions().length);
		assertNotEquals(derived.getConcreteInstance().getExceptions().length, copy.getConcreteInstance().getExceptions().length);
	}

	@Test
	void weekdayDescriptorUsesTheCalendarOverrideForDisplayAndEditing() throws Exception {
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		WorkingHours hours = new WorkingHours();
		hours.setInterval(0, WorkingHours.hourTime(9), WorkingHours.hourTime(12));
		WorkDay monday = new WorkDay();
		monday.setWorkingHours(hours);
		calendar.setWeekDay(Calendar.MONDAY - 1, monday);

		DayDescriptor descriptor = calendar.getWeekDayDescriptor(Calendar.MONDAY);
		assertTrue(descriptor.isModified());
		assertEquals(3L * 60L * 60L * 1000L, descriptor.getWorkingHours().getDuration());
	}

	@Test
	void dumpPreservesWeekdayAndExceptionEntries() {
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		WorkDay exception = new WorkDay(timestamp(2024, Calendar.JUNE, 4));
		calendar.addOrReplaceException(exception);

		String dump = calendar.dump();

		assertTrue(dump.startsWith("Calendar " + calendar.getName() + "\nweekdays\n"));
		for (int day = 0; day < 7; day++) {
			assertTrue(dump.contains("day[" + day + "]"));
		}
		for (WorkDay exceptionDay : calendar.getExceptionDays()) {
			assertTrue(dump.contains("exception" + exceptionDay));
		}
	}

	private static long timestamp(int year, int month, int dayOfMonth) {
		return DateTime.calendarInstance(year, month, dayOfMonth).getTimeInMillis();
	}

	private static WorkDay findException(WorkingCalendar calendar, long start) {
		for (WorkDay day : calendar.getExceptionDays()) {
			if (day != null && day.getStart() == start) {
				return day;
			}
		}
		throw new AssertionError("Expected exception day not found: " + start);
	}
}
