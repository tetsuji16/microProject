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
package com.microproject.algorithm;

import java.util.GregorianCalendar;

import com.microproject.util.DateTime;

/** A bounded interval cursor, optionally advancing by a Gregorian calendar field. */
public final class RangeIntervalGenerator implements IntervalGenerator {
	private long start;
	private long currentEnd;
	private final long end;
	private final GregorianCalendar calendar;
	private final int calendarField;

	private RangeIntervalGenerator(long start, long end, long firstEnd,
			GregorianCalendar calendar, int calendarField) {
		this.start = start;
		this.end = end;
		this.calendar = calendar;
		this.calendarField = calendarField;
		currentEnd = firstEnd;
	}

	/** A filter starts at the opening boundary, then visits the selected span. */
	public static RangeIntervalGenerator betweenInstance(long start, long end) {
		return new RangeIntervalGenerator(start, end, start, null, 0);
	}

	public static RangeIntervalGenerator getInstance(long start, long end) {
		return new RangeIntervalGenerator(start, end, end, null, 0);
	}

	public static RangeIntervalGenerator getInstance(long start, long end, int calendarStepUnit) {
		var calendar = new GregorianCalendar();
		calendar.setTimeInMillis(start);
		var result = new RangeIntervalGenerator(start, end, start, calendar, calendarStepUnit);
		result.currentEnd = result.nextBoundary();
		return result;
	}

	/** Advance once in the original calendar, clipping a partial final period.
	 * A timestamp is a boundary, never a stride to add to another timestamp. */
	private long nextBoundary() {
		if (calendar == null)
			return end;
		calendar.add(calendarField, 1);
		long next = calendar.getTimeInMillis();
		return next <= currentEnd ? end : Math.min(next, end);
	}

	@Override
	public boolean test(Object ignored) {
		boolean another = hasNext();
		start = currentEnd;
		currentEnd = another ? nextBoundary() : end;
		return another;
	}

	@Override
	public boolean hasNext() {
		return currentEnd < end;
	}

	@Override
	public RangeIntervalGenerator current() {
		return this;
	}

	@Override
	public long currentEnd() {
		return currentEnd;
	}

	@Override
	public long currentStart() {
		return start;
	}

	public long getEnd() {
		return end;
	}

	public long getStart() {
		return start;
	}

	public static RangeIntervalGenerator continuous() {
		return getInstance(0, DateTime.getMaxCalendar().getTimeInMillis());
	}

	public static RangeIntervalGenerator empty() {
		return getInstance(0, 0);
	}

	public static RangeIntervalGenerator getInstance() {
		return getInstance(0, Long.MAX_VALUE);
	}

	@Override
	public boolean isCurrentActive() {
		return true;
	}

	@Override
	public boolean canBeShared() {
		return true;
	}
}
