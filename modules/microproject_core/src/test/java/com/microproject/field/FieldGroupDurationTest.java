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
package com.microproject.field;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;

/** A group row's duration is its working time expressed in the project's working days (#2084). */
class FieldGroupDurationTest {
	private static final long HOUR = 3_600_000L;

	@Test
	void fiveEightHourWorkingDaysAreFiveDays() {
		long duration = Field.groupDuration(5 * 8 * HOUR, DurationDefaults.PRODUCT_DEFAULTS);
		assertEquals(TimeUnit.DAYS, Duration.getType(duration));
		assertEquals(5 * 8 * HOUR, Duration.millis(duration));
		assertEquals(5.0D, Duration.getValue(duration, DurationDefaults.PRODUCT_DEFAULTS), 1e-9);
	}

	@Test
	void theProjectDayLengthDefinesTheDay() {
		DurationDefaults sevenHourDays = new DurationDefaults(420.0D, 2100.0D, 20.0D);
		long duration = Field.groupDuration(3 * 7 * HOUR, sevenHourDays);
		assertEquals(3 * 7 * HOUR, Duration.millis(duration));
		assertEquals(3.0D, Duration.getValue(duration, sevenHourDays), 1e-9);
	}
}
