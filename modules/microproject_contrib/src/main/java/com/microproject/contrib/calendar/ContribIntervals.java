/*
 * (C) Copyright 2026 microProject
 *
 *
 * This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation; either version 2.1 of the License, or
 * (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301,
 * USA.
 *
 * [Java is a trademark or registered trademark of Sun Microsystems, Inc.
 * in the United States and other countries.]
 *
 *
*/
package com.microproject.contrib.calendar;

import java.util.Comparator;

import org.jdesktop.swing.calendar.DateSpan;

public class ContribIntervals extends CalendarRanges<DateSpan> {
	private static final long serialVersionUID = 7669971886645821425L;

	public ContribIntervals() {
		super(DateSpan::getStart, DateSpan::getEnd);
	}

	public ContribIntervals(Comparator<? super DateSpan> order) {
		super(DateSpan::getStart, DateSpan::getEnd, order);
	}

	@Override
	protected DateSpan createInterval(long start, long end) {
		return new DateSpan(start, end);
	}

	void eliminateWeekdayDuplicates(boolean[] weekdays) {
		removeSelectedWeekdays(weekdays, JXXMonthView.calendarInstance());
	}
}
