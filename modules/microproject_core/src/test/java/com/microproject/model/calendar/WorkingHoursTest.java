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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.util.DateTime;

/**
 * Guards the contract that {@link WorkingHours#hasHours()} is a pure query
 * (issue #156): it must not zero the cached {@code duration}, which is used
 * by {@link WorkDay#isWorking()} and the CalendarService working-day checks.
 */
class WorkingHoursTest {

	@Test
	void setIntervalDoesNotExtendAnAlreadyNextDayMidnightEnd() throws WorkRangeException {
		WorkingHours hours = new WorkingHours();

		hours.setInterval(0, WorkingHours.hourTime(23), DateTime.hour24());

		assertEquals(DateTime.hour24(), hours.getInterval(0).getEnd(),
			"an end already expressed as the next midnight must not gain another day");
	}

	@Test
	void hasHoursDoesNotMutateDuration() {
		WorkingHours hours = new WorkingHours();
		assertEquals(0, hours.getDuration());
		assertFalse(hours.hasHours());

		WorkingHours working = new WorkingHours();
		try {
			// 8:00-12:00 and 13:00-17:00 -> 8 hours
			working.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
			working.setInterval(1, WorkingHours.hourTime(13), WorkingHours.hourTime(17));
		} catch (WorkRangeException e) {
			throw new AssertionError("unexpected", e);
		}

		long durationBefore = working.getDuration();
		assertTrue(durationBefore > 0);
		assertTrue(working.hasHours());
		// hasHours() must not change the cached working time
		assertEquals(durationBefore, working.getDuration());
	}

	@Test
	void workDayIsWorkingUsesUncorruptedDuration() {
		WorkingHours working = new WorkingHours();
		try {
			working.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
		} catch (WorkRangeException e) {
			throw new AssertionError("unexpected", e);
		}
		WorkDay day = new WorkDay();
		day.setWorkingHours(working);

		assertTrue(day.isWorking());
		assertTrue(day.getWorkingHours().hasHours());
		// previously this zeroed duration and made isWorking() false
		assertTrue(day.isWorking());
		assertEquals(working.getDuration(), day.getDuration());
	}

	@Test
	void setNonWorkingClearsRangesSoHasHoursAndWorkTimeAgree() throws WorkRangeException {
		WorkingHours hours = new WorkingHours();
		hours.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));

		hours.setNonWorking();

		assertEquals(0, hours.getDuration());
		assertFalse(hours.hasHours());
		assertEquals(0, hours.calcWorkTimeAfter(0));
	}

	@Test
	void workDayDoesNotShareCallerWorkingHours() throws WorkRangeException {
		WorkingHours callerHours = new WorkingHours();
		callerHours.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
		WorkDay day = new WorkDay();
		day.setWorkingHours(callerHours);

		callerHours.setNonWorking();

		assertTrue(day.getWorkingHours().hasHours());
		assertTrue(day.getDuration() > 0);
	}

	@Test
	void calendarWeekdayDoesNotMutateTheSharedDefaultWorkingHours() throws Exception {
		long defaultDuration = WorkingHours.getDefault().getDuration();
		assertTrue(defaultDuration > 0);

		WorkingCalendar calendar = WorkingCalendar.getInstance();
		boolean[] selectedDays = new boolean[7];
		selectedDays[0] = true;
		CalendarService.getInstance().setDaysWorkingHours(
			calendar, java.util.Set.of(), selectedDays, WorkingHours.getDefault());

		calendar.getWeekDay(0).getWorkingHours().setNonWorking();

		assertEquals(defaultDuration, WorkingHours.getDefault().getDuration());
		assertTrue(WorkingHours.getDefault().hasHours());
	}

	@Test
	void intersectionReturnsTypedOrderedRangesWithTheSameElapsedWork() throws WorkRangeException {
		WorkingHours first = new WorkingHours();
		first.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
		first.setInterval(1, WorkingHours.hourTime(13), WorkingHours.hourTime(17));
		WorkingHours second = new WorkingHours();
		second.setInterval(0, WorkingHours.hourTime(9), WorkingHours.hourTime(14));

		WorkingHours intersection = first.intersectWith(second);

		assertEquals(2, intersection.getIntervals().size());
		assertEquals(WorkingHours.hourTime(9), intersection.getIntervals().getFirst().getStart());
		assertEquals(WorkingHours.hourTime(12), intersection.getIntervals().getFirst().getEnd());
		assertEquals(WorkingHours.hourTime(13), intersection.getIntervals().get(1).getStart());
		assertEquals(WorkingHours.hourTime(14), intersection.getIntervals().get(1).getEnd());
		assertEquals(4L * 60L * 60L * 1000L, intersection.getDuration());
	}

	@Test
	void equalityMatchesTheWorkingRangeArrayAndItsHashCode() throws WorkRangeException {
		WorkingHours original = new WorkingHours();
		original.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
		WorkingHours copy = original.clone();

		assertEquals(original, copy);
		assertEquals(original.hashCode(), copy.hashCode());
	}

	@Test
	void validateRejectsPartiallyOverlappingRanges() throws WorkRangeException {
		WorkingHours hours = new WorkingHours();
		hours.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
		hours.setInterval(1, WorkingHours.hourTime(11), WorkingHours.hourTime(13));
		assertThrows(WorkRangeException.class, hours::validate);
	}

	@Test
	void validateRejectsNestedRanges() throws WorkRangeException {
		WorkingHours hours = new WorkingHours();
		hours.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
		hours.setInterval(1, WorkingHours.hourTime(10), WorkingHours.hourTime(11));
		assertThrows(WorkRangeException.class, hours::validate);
	}

	@Test
	void validateAcceptsAdjacentAndDisjointRanges() throws WorkRangeException {
		WorkingHours adjacent = new WorkingHours();
		adjacent.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
		adjacent.setInterval(1, WorkingHours.hourTime(12), WorkingHours.hourTime(13));
		assertDoesNotThrow(adjacent::validate);

		WorkingHours disjoint = new WorkingHours();
		disjoint.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
		disjoint.setInterval(1, WorkingHours.hourTime(13), WorkingHours.hourTime(17));
		assertDoesNotThrow(disjoint::validate);
	}
}
