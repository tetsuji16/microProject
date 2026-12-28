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

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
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

	/**
	 * A weekday header covers that weekday across the calendar. Subtract only
	 * the covered dates from explicit ranges, not every range that happens to
	 * begin on a covered weekday. Keep the remaining closed instant ranges.
	 */
	protected void removeSelectedWeekdays(boolean[] weekdays, Calendar calendar) {
		boolean any = false;
		boolean all = true;
		for (int day = 0; day < 7; day++) {
			any |= weekdays[day];
			all &= weekdays[day];
		}
		if (!any || isEmpty()) return;
		if (all) {
			clear();
			return;
		}
		ZoneId zone = calendar.getTimeZone().toZoneId();
		var retained = new ArrayList<T>();
		boolean changed = false;
		for (T range : this) {
			long begin = start.applyAsLong(range);
			long finish = end.applyAsLong(range);
			LocalDate first = Instant.ofEpochMilli(begin).atZone(zone).toLocalDate();
			LocalDate last = Instant.ofEpochMilli(finish).atZone(zone).toLocalDate();
			long retainedStart = begin;
			boolean removed = false;
			boolean exhausted = false;
			for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
				// DayOfWeek is Monday=1..Sunday=7; selectedWeekdays is Sunday=0.
				if (!weekdays[day.getDayOfWeek().getValue() % 7]) continue;
				long cutStart = day.equals(first) ? begin
						: day.atStartOfDay(zone).toInstant().toEpochMilli();
				long nextStart = day.equals(last) ? finish
						: day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
				// A zone can skip a civil date; do not split at a zero-length day.
				if (!day.equals(last) && nextStart <= cutStart) continue;
				if (retainedStart < cutStart) retained.add(createInterval(retainedStart, cutStart - 1));
				removed = true;
				if (day.equals(last)) {
					exhausted = true;
					break;
				}
				retainedStart = nextStart;
			}
			if (!removed) retained.add(range);
			else {
				changed = true;
				if (!exhausted && retainedStart <= finish)
					retained.add(createInterval(retainedStart, finish));
			}
		}
		if (changed) {
			clear();
			// Like any selection snapshot, do not implicitly merge separate ranges.
			addAll(retained);
		}
	}
}
