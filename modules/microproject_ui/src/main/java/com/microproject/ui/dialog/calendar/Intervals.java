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
package com.microproject.ui.dialog.calendar;

import java.util.List;

import com.microproject.contrib.calendar.CalendarRanges;
import com.microproject.contrib.calendar.ContribIntervals;
import com.microproject.model.time.HasStartAndEnd;
import com.microproject.util.DateTime;

public class Intervals extends CalendarRanges<HasStartAndEnd> implements HasStartAndEnd {
	private static final long serialVersionUID = 8034271239891113511L;

	public Intervals(ContribIntervals source) {
		super(HasStartAndEnd::getStart, HasStartAndEnd::getEnd);
		if (source != null)
			addAll(snapshot(source));
	}

	static List<CalendarInterval> snapshot(ContribIntervals source) {
		return source.stream().map(span -> new CalendarInterval(span.getStart(), span.getEnd())).toList();
	}

	@Override
	protected HasStartAndEnd createInterval(long start, long end) {
		return new CalendarInterval(start, end);
	}

	void eliminateWeekdayDuplicates(boolean[] weekdays) {
		removeSelectedWeekdays(weekdays, DateTime.calendarInstance());
	}
}
