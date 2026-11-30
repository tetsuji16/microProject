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

import com.microproject.options.CalendarOption;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Fails the test that leaves the process-wide standard or default base calendar,
 * or the global calendar options, different from their definition. These calendars are shared by every project
 * created in the JVM, so a leaked edit silently changes later schedules.
 * Registered for all core tests through the JUnit extension service file.
 */
public final class SharedCalendarStateGuard implements AfterEachCallback {
	/** Captured when the extension is created, before any test has run. */
	private static final String PRISTINE = describeSharedCalendars();

	@Override
	public void afterEach(ExtensionContext context) {
		String current = describeSharedCalendars();
		if (!PRISTINE.equals(current)) {
			throw new AssertionError("Test changed a shared base calendar and must restore or copy it ("
				+ context.getDisplayName() + ")\nexpected:\n" + PRISTINE + "\nactual:\n" + current);
		}
	}

	static String describeSharedCalendars() {
		CalendarService service = CalendarService.getInstance();
		return service.getStandardInstance().dump() + service.getDefaultInstance().dump()
			+ describe(CalendarOption.getInstance()) + describe(CalendarOption.getDefaultInstance());
	}

	private static String describe(CalendarOption option) {
		return "option hoursPerDay=" + option.getHoursPerDay() + " hoursPerWeek=" + option.getHoursPerWeek()
			+ " daysPerMonth=" + option.getDaysPerMonth() + " weekStartsOn=" + option.getWeekStartsOn()
			+ " fiscalYearStartsIn=" + option.getFiscalYearStartsIn() + " startHour=" + option.getDefaultStartHour()
			+ " endHour=" + option.getDefaultEndHour() + " defaultDuration=" + option.getDefaultDuration()
			+ " nonStop=" + option.isAddedCalendarTimeIsNonStop() + " showTime=" + option.isShowTimeInDates() + "\n";
	}
}
