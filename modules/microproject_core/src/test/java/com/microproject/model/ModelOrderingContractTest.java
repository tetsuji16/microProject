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
package com.microproject.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Calendar;
import java.util.Date;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.Rate;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.time.MutableInterval;

/** Pins what the orderable model types accept besides their own type, including null (#952). */
class ModelOrderingContractTest {
	@Test
	void rateOrdersByValueThenUnitAndRejectsForeignValues() {
		Rate rate = new Rate(1.0, 1);
		assertTrue(rate.compareTo(new Rate(2.0, 0)) < 0);
		assertTrue(rate.compareTo(new Rate(1.0, 0)) > 0);
		assertEquals(0, rate.compareTo(new Rate(1.0, 1)));
		assertThrows(IllegalArgumentException.class, () -> rate.compareTo(null));
		assertThrows(IllegalArgumentException.class, () -> rate.compareTo("1.0"));
	}

	@Test
	void workDayOrdersAgainstDatesAndCalendarsByStart() {
		WorkDay day = new WorkDay(86_400_000L);
		assertEquals(0, day.compareTo(new WorkDay(86_400_000L)));
		assertTrue(day.compareTo(new Date(day.getStart() + 1)) < 0);
		Calendar calendar = Calendar.getInstance();
		calendar.setTimeInMillis(day.getStart() - 1);
		assertTrue(day.compareTo(calendar) > 0);
	}

	@Test
	void workingCalendarSortsAfterNullAndBeforeForeignValues() {
		WorkingCalendar calendar = WorkingCalendar.getInstance();
		calendar.setName("b");
		assertEquals(1, calendar.compareTo(null));
		assertEquals(-1, calendar.compareTo("b"));
	}

	@Test
	void intervalOrdersByStartAndTreatsForeignValuesAsEqual() {
		MutableInterval interval = new MutableInterval(10, 20);
		assertTrue(interval.compareTo(new MutableInterval(11, 12)) < 0);
		assertEquals(0, interval.compareTo(new MutableInterval(10, 30)));
		assertEquals(0, interval.compareTo(null));
		assertEquals(0, interval.compare("a", interval));
	}
}
