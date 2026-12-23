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
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.mpxj.TimeUnit;

import com.microproject.datatype.Duration;

/** Pins the XLSX duration text rules (#2602). */
class ExternalDurationXlsxTest {

	private static void assertLag(String text, double value, TimeUnit unit) {
		org.mpxj.Duration lag = ExternalDuration.parseXlsxLagText(text);
		assertEquals(value, lag.getDuration(), 1e-9, text);
		assertEquals(unit, lag.getUnits(), text);
	}

	@Test
	void parsesEveryWorkingAndElapsedSuffix() {
		assertLag("90.0m", 90, TimeUnit.MINUTES);
		assertLag("2.5h", 2.5, TimeUnit.HOURS);
		assertLag("2d", 2, TimeUnit.DAYS);
		assertLag("1w", 1, TimeUnit.WEEKS);
		assertLag("3mo", 3, TimeUnit.MONTHS);
		assertLag("1y", 1, TimeUnit.YEARS);
		assertLag("1em", 1, TimeUnit.ELAPSED_MINUTES);
		assertLag("1eh", 1, TimeUnit.ELAPSED_HOURS);
		assertLag("1ed", 1, TimeUnit.ELAPSED_DAYS);
		assertLag("1ew", 1, TimeUnit.ELAPSED_WEEKS);
		assertLag("1emo", 1, TimeUnit.ELAPSED_MONTHS);
		assertLag("1ey", 1, TimeUnit.ELAPSED_YEARS);
		assertLag(" -1.0h ", -1, TimeUnit.HOURS);
	}

	@Test
	void readsUnitlessIntegersAsMillisecondsAndPercentages() {
		assertLag("90000", 1.5, TimeUnit.MINUTES);
		assertLag("-1500", -0.025, TimeUnit.MINUTES);
		assertLag("%0.5", 50, TimeUnit.PERCENT);
		assertLag("e%0.25", 25, TimeUnit.ELAPSED_PERCENT);
		assertLag("50%", 50, TimeUnit.PERCENT);
	}

	@Test
	void rejectsBlankAndInvalidText() {
		for (String text : new String[] { "", "   ", "2D", "2 d", ".5d", "+1d", "1.5", "2e", "abc", "%x",
				"99999999999999999999" }) {
			assertNull(ExternalDuration.parseXlsxLagText(text), text);
		}
	}

	@Test
	void formatsPlainMillisecondsAndPercentages() {
		assertEquals("-1500", ExternalDuration.formatXlsxLag(-1500L));
		assertEquals("%0.5", ExternalDuration.formatXlsxLag(Duration.getInstance(0.5, com.microproject.datatype.TimeUnit.PERCENT)));
		assertEquals("e%0.5",
				ExternalDuration.formatXlsxLag(Duration.getInstance(0.5, com.microproject.datatype.TimeUnit.ELAPSED_PERCENT)));
	}

	@Test
	void decodesTheOldEncodedLagWithItsUnit() {
		int[] types = { com.microproject.datatype.TimeUnit.MINUTES, com.microproject.datatype.TimeUnit.HOURS,
				com.microproject.datatype.TimeUnit.DAYS, com.microproject.datatype.TimeUnit.ELAPSED_WEEKS };
		TimeUnit[] units = { TimeUnit.MINUTES, TimeUnit.HOURS, TimeUnit.DAYS, TimeUnit.ELAPSED_WEEKS };
		for (int i = 0; i < types.length; i++) {
			long encoded = Duration.getInstance(2, types[i], com.microproject.datatype.DurationDefaults.PRODUCT_DEFAULTS);
			org.mpxj.Duration lag = ExternalDuration.xlsxEncodedLag(encoded);
			assertEquals(units[i], lag.getUnits());
			assertEquals(Duration.millis(encoded) / 60000.0, lag.getDuration(), 1e-9);
		}
		org.mpxj.Duration percent = ExternalDuration
				.xlsxEncodedLag(Duration.getInstance(0.5, com.microproject.datatype.TimeUnit.PERCENT));
		assertEquals(TimeUnit.PERCENT, percent.getUnits());
		assertEquals(50, percent.getDuration(), 1e-9);
	}

	@Test
	void elapsedXlsxTextMatchesMspdiDurations() {
		String[][] pairs = { { "1em", "PT1M" }, { "1eh", "PT1H" }, { "1ed", "P1D" }, { "1ew", "P7D" },
				{ "1emo", "P1M" }, { "1ey", "P1Y" } };
		for (String[] pair : pairs) {
			long xlsx = Duration.millis(ExternalDuration.parseXlsxLagText(pair[0]) == null ? 0L
					: ExternalDuration.toMillis(ExternalDuration.parseXlsxLagText(pair[0]), null));
			assertEquals(ExternalDuration.parseMspdiMillis(pair[1]).longValue(), xlsx, pair[0]);
		}
	}
}
