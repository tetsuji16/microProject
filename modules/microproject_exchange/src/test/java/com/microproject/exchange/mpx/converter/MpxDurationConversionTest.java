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
package com.microproject.exchange.mpx.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.exchange.normalize.ExternalDuration;
import org.mpxj.TimeUnit;
import org.mpxj.TimeUnitDefaultsContainer;

/**
 * Locks the external-duration conversion that MPXJ imports go through (see issues #155 and #2600).
 * Elapsed units are wall-clock: a month is 30 days and a year 365 days. Working units follow the
 * source project's declared defaults.
 */
public class MpxDurationConversionTest {

	private static final long MINUTE = 60_000L;
	private static final TimeUnitDefaultsContainer DEFAULTS = MpxUtils.timeUnitDefaults(null);

	private static long millis(double amount, TimeUnit unit) {
		return ExternalDuration.toMillis(org.mpxj.Duration.getInstance(amount, unit), DEFAULTS);
	}

	@Test
	public void elapsedUnitsUseWallClockLengths() {
		assertEquals(Duration.setAsElapsed(1L * MINUTE), millis(1, TimeUnit.ELAPSED_MINUTES));
		assertEquals(Duration.setAsElapsed(60L * MINUTE), millis(1, TimeUnit.ELAPSED_HOURS));
		assertEquals(Duration.setAsElapsed(1440L * MINUTE), millis(1, TimeUnit.ELAPSED_DAYS));
		assertEquals(Duration.setAsElapsed(10080L * MINUTE), millis(1, TimeUnit.ELAPSED_WEEKS));
		assertEquals(Duration.setAsElapsed(43200L * MINUTE), millis(1, TimeUnit.ELAPSED_MONTHS));
		assertEquals(Duration.setAsElapsed(525600L * MINUTE), millis(1, TimeUnit.ELAPSED_YEARS));
	}

	@Test
	public void workingUnitsFollowTheDeclaredDefaults() {
		assertEquals(2L * 60L * MINUTE, millis(2, TimeUnit.HOURS));
		assertEquals(2L * 480L * MINUTE, millis(2, TimeUnit.DAYS));
		assertEquals(2400L * MINUTE, millis(1, TimeUnit.WEEKS));
	}

	@Test
	public void fixedLengthsApplyWhenNoDefaultsAreKnown() {
		ExternalDuration twoDays = ExternalDuration.of(2, ExternalDuration.Unit.DAYS, false);
		assertEquals(2L * 1440L * MINUTE, twoDays.toMillis(null));
	}

	@Test
	public void nullDurationIsZero() {
		assertEquals(0L, ExternalDuration.toMillis(null, DEFAULTS));
		assertEquals(0L, ExternalDuration.toDelayMillis(null, DEFAULTS));
		assertEquals(0L, ExternalDuration.toProjectDuration(null, com.microproject.datatype.DurationDefaults.PRODUCT_DEFAULTS));
	}

	@Test
	public void everyMpxTimeUnitConvertsWithoutOutOfBounds() {
		// Regression for issue #155: no TimeUnit value may throw or produce a negative result.
		for (TimeUnit unit : TimeUnit.values()) {
			if (unit == TimeUnit.PERCENT || unit == TimeUnit.ELAPSED_PERCENT)
				continue;
			long value = millis(1, unit);
			assertTrue(Duration.millis(value) >= 0L,
					"unit " + unit + " (value=" + unit.getValue() + ") produced invalid result " + value);
		}
	}

	@Test
	public void convertedMinutesCannotSpillIntoTheFirstDurationFlagBit() {
		for (int sign : new int[] {-1, 1}) {
			long outside = sign * 144_115_188_075_855_872L;
			double minutes = outside / 60_000D;
			assertEquals("MPXJ duration is outside the supported millisecond range",
				assertThrows(IllegalArgumentException.class, () -> millis(minutes, TimeUnit.MINUTES)).getMessage());
			double inside = Math.nextAfter(minutes, 0D);
			assertEquals(Math.round(inside * 60_000D), millis(inside, TimeUnit.MINUTES));
		}
	}

	@Test
	public void percentIsRejectedAsATimeSpanAndIgnoredAsADelay() {
		org.mpxj.Duration percent = org.mpxj.Duration.getInstance(50, TimeUnit.PERCENT);
		assertThrows(IllegalArgumentException.class, () -> ExternalDuration.toMillis(percent, DEFAULTS));
		assertEquals(0L, ExternalDuration.toDelayMillis(percent, DEFAULTS));
	}

	@Test
	public void millisRoundTripThroughMinutesKeepsTheElapsedFlag() {
		org.mpxj.Duration working = ExternalDuration.ofMillis(90L * MINUTE, false).toMpxj();
		assertEquals(TimeUnit.MINUTES, working.getUnits());
		assertEquals(90.0, working.getDuration(), 0.0001);
		org.mpxj.Duration elapsed = ExternalDuration.ofMillis(90L * MINUTE, true).toMpxj();
		assertEquals(TimeUnit.ELAPSED_MINUTES, elapsed.getUnits());
	}

	@Test
	public void unitsMapToProjectUnitsAndBack() {
		for (TimeUnit unit : TimeUnit.values()) {
			ExternalDuration value = ExternalDuration.fromMpxj(org.mpxj.Duration.getInstance(3, unit));
			assertEquals(MpxUtils.toMpxTimeUnit(value.projectTimeUnit()), value.toMpxj().getUnits(), "unit " + unit);
		}
	}
	@Test
	public void mspdiAndMpxjUseTheSameElapsedYearAndMonth() {
		for (var pair : java.util.List.of(
				java.util.Map.entry("P1Y", TimeUnit.ELAPSED_YEARS),
				java.util.Map.entry("P1M", TimeUnit.ELAPSED_MONTHS))) {
			long expected = Duration.millis(millis(1, pair.getValue()));
			assertEquals(expected, ExternalDuration.parseMspdiMillis(pair.getKey()).longValue());
		}
		assertEquals(31_536_000_000L, ExternalDuration.parseMspdiMillis("P1Y").longValue());
		assertEquals(2_592_000_000L, ExternalDuration.parseMspdiMillis("P1M").longValue());
		long precise = 3_661_125L;
		assertEquals(precise, ExternalDuration.parseMspdiMillis(ExternalDuration.formatMspdiMillis(precise)).longValue());
	}

}
