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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.text.DateFormat;

import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.WorkingHours;
import com.microproject.util.DateTime;

class ChangeWorkingTimeDialogBoxWorkingHoursParseTest {
	private static final DateFormat HOUR_FORMAT = DateTime.dateFormatInstance("H:mm");

	@Test
	void aBlankRowInTheMiddleDoesNotDiscardLaterWorkingTimes() throws Exception {
		WorkingHours hours = ChangeWorkingTimeDialogBox.parseWorkingHours(
			new String[] { "9:00", "", "13:00" },
			new String[] { "12:00", "", "17:00" }, HOUR_FORMAT);

		assertEquals(2, hours.getIntervals().stream().filter(java.util.Objects::nonNull).count(),
			"the blank row is skipped and the row below it is kept");
		assertEquals(WorkingHours.hourTime(9), hours.getInterval(0).getStart());
		assertEquals(WorkingHours.hourTime(12), hours.getInterval(0).getEnd());
		assertEquals(WorkingHours.hourTime(13), hours.getInterval(1).getStart());
		assertEquals(WorkingHours.hourTime(17), hours.getInterval(1).getEnd());
	}

	@Test
	void aRowWithOnlyOneSideFilledIsStillRejected() {
		assertThrows(IllegalArgumentException.class, () -> ChangeWorkingTimeDialogBox.parseWorkingHours(
			new String[] { "9:00", "", "13:00" },
			new String[] { "12:00", "17:00", "18:00" }, HOUR_FORMAT));
	}
}
