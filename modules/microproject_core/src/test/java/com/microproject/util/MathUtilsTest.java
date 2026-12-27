/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MathUtilsTest {
	@Test
	void roundsToSixDecimalPlaces() {
		assertEquals(0.333333, MathUtils.roundToDecentPrecision(1.0 / 3.0));
		assertEquals(66.666667, MathUtils.roundToDecentPrecision(200.0 / 3.0));
		assertEquals(0.3, MathUtils.roundToDecentPrecision(0.1 + 0.2));
	}

	@Test
	void removesTheResidueOfPercentArithmetic() {
		assertEquals(0.15, MathUtils.roundToDecentPrecision(0.15000000000000002));
		assertEquals(110.0, MathUtils.roundToDecentPrecision(1.1 * 100.0));
	}

	@Test
	void roundsDecimalHalvesAwayFromZero() {
		assertEquals(0.000001, MathUtils.roundToDecentPrecision(0.0000005));
		// 0.0001245 * 1000000 is 124.49999999999999 in binary, but the decimal value is a half.
		assertEquals(0.000125, MathUtils.roundToDecentPrecision(0.0001245));
		assertEquals(-0.000001, MathUtils.roundToDecentPrecision(-0.0000005));
	}

	@Test
	void roundsNegativeValuesToTheNearestStep() {
		assertEquals(0.0, MathUtils.roundToDecentPrecision(-0.0000004));
		assertEquals(-0.000001, MathUtils.roundToDecentPrecision(-0.0000006));
	}

	@Test
	void keepsValuesTooLargeForSixDecimalsInALong() {
		assertEquals(1.0e13, MathUtils.roundToDecentPrecision(1.0e13));
	}

	@Test
	void neverFailsOnNonFiniteInput() {
		assertEquals(0.0, MathUtils.roundToDecentPrecision(Double.NaN));
		// Larger than the maximum of every percent field, so the range check still rejects it.
		assertTrue(MathUtils.roundToDecentPrecision(Double.POSITIVE_INFINITY) > 99_999_999.0);
		assertTrue(MathUtils.roundToDecentPrecision(Double.NEGATIVE_INFINITY) < 0.0);
	}
}
