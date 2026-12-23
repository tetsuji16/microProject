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
package com.microproject.exchange.normalize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.mpxj.TimeUnit;

class ExternalDurationUnitTest {
	@Test
	void xlsxUnitTextMapsToPlainAndElapsedUnitsWithMinutesAsFallback() {
		String[] texts = { "m", "h", "d", "w", "mo", "y", "%" };
		TimeUnit[] plain = { TimeUnit.MINUTES, TimeUnit.HOURS, TimeUnit.DAYS, TimeUnit.WEEKS, TimeUnit.MONTHS,
				TimeUnit.YEARS, TimeUnit.PERCENT };
		TimeUnit[] elapsed = { TimeUnit.ELAPSED_MINUTES, TimeUnit.ELAPSED_HOURS, TimeUnit.ELAPSED_DAYS,
				TimeUnit.ELAPSED_WEEKS, TimeUnit.ELAPSED_MONTHS, TimeUnit.ELAPSED_YEARS, TimeUnit.ELAPSED_PERCENT };
		for (int i = 0; i < texts.length; i++) {
			assertEquals(plain[i], ExternalDuration.xlsxUnit(texts[i], false), texts[i]);
			assertEquals(elapsed[i], ExternalDuration.xlsxUnit(texts[i], true), texts[i]);
		}
		assertEquals(TimeUnit.MINUTES, ExternalDuration.xlsxUnit("", true));
		assertThrows(NullPointerException.class, () -> ExternalDuration.xlsxUnit(null, false));
	}
}
