/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MathUtilsTest {
	@Test
	void roundsToSixDecimalPlaces() {
		assertEquals(0.333333, MathUtils.roundToDecentPrecision(1.0 / 3.0));
		assertEquals(66.666667, MathUtils.roundToDecentPrecision(200.0 / 3.0));
		assertEquals(0.3, MathUtils.roundToDecentPrecision(0.1 + 0.2));
	}

	@Test
	void roundsNegativeValuesTowardPositiveInfinityAtTheHalfwayPoint() {
		assertEquals(0.0, MathUtils.roundToDecentPrecision(-0.0000004));
		assertEquals(-0.000001, MathUtils.roundToDecentPrecision(-0.0000006));
	}
}
