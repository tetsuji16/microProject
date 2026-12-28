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
package com.microproject.contrib.calendar;

import java.util.Calendar;
import java.util.Collection;
import java.util.Comparator;
import java.util.TreeSet;
import java.util.function.ToLongFunction;

/** Ordered, closed ranges selected in the month view and working-time dialog. */
public abstract class CalendarRanges<T> extends TreeSet<T> {
	private static final long serialVersionUID = 1L;
	private final ToLongFunction<T> start;
	private final ToLongFunction<T> end;

	protected CalendarRanges(ToLongFunction<T> start, ToLongFunction<T> end) {
		this(start, end, Comparator.comparingLong(start).thenComparingLong(end));
	}

	protected CalendarRanges(ToLongFunction<T> start, ToLongFunction<T> end, Comparator<? super T> order) {
		super(order);
		this.start = start;
		this.end = end;
	}

	protected abstract T createInterval(long start, long end);

	@Override
	public boolean add(T selection) {
		var ranges = iterator();
		while (ranges.hasNext()) {
			T existing = ranges.next();
			if (end.applyAsLong(existing) < start.applyAsLong(selection))
				continue;
			if (start.applyAsLong(existing) > end.applyAsLong(selection))
				break;
			selection = createInterval(Math.min(start.applyAsLong(existing), start.applyAsLong(selection)),
					Math.max(end.applyAsLong(existing), end.applyAsLong(selection)));
			ranges.remove();
		}
		return super.add(selection);
	}

	/** Copy a snapshot without coalescing ranges that were selected separately. */
	@Override
	public boolean addAll(Collection<? extends T> snapshot) {
		if (snapshot == null)
			return false;
		boolean changed = false;
		for (T interval : snapshot)
			changed |= super.add(interval);
		return changed;
	}

	public long getStart() {
		return isEmpty() ? -1 : start.applyAsLong(first());
	}

	public long getEnd() {
		return isEmpty() ? -1 : end.applyAsLong(last());
	}

	public boolean containsDate(long date) {
		for (T range : this) {
			if (start.applyAsLong(range) <= date && date <= end.applyAsLong(range))
				return true;
		}
		return false;
	}

	protected void removeSelectedWeekdays(boolean[] weekdays, Calendar calendar) {
		removeIf(range -> {
			calendar.setTimeInMillis(start.applyAsLong(range));
			return weekdays[calendar.get(Calendar.DAY_OF_WEEK) - 1];
		});
	}
}
