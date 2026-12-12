/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.ribbon.SwingRibbonModel.RibbonBand;

class RibbonBandLayoutPolicyTest {
	@Test
	void availableWidthKeepsUnmeasuredAndTooNarrowRowsAtZero() {
		assertEquals(0, RibbonBandLayoutPolicy.availableWidth(-1, 16, 8));
		assertEquals(0, RibbonBandLayoutPolicy.availableWidth(0, 16, 8));
		assertEquals(0, RibbonBandLayoutPolicy.availableWidth(47, 16, 8));
		assertEquals(0, RibbonBandLayoutPolicy.availableWidth(48, 16, 8));
		assertEquals(1, RibbonBandLayoutPolicy.availableWidth(49, 16, 8));
		assertEquals(976, RibbonBandLayoutPolicy.availableWidth(1024, 16, 8));
	}

	@Test
	void requiredWidthCountsChromeAndOnlyGapsBetweenRealBands() {
		List<Integer> measured = new ArrayList<>();
		int required = RibbonBandLayoutPolicy.requiredWidth(List.of(70, 40, 90), width -> {
			measured.add(width);
			return width;
		}, 6, 8);

		assertEquals(222, required);
		assertEquals(List.of(70, 40, 90), measured);
		assertEquals(6, RibbonBandLayoutPolicy.requiredWidth(List.<Integer>of(), Integer::intValue, 6, 8));
		assertEquals(76, RibbonBandLayoutPolicy.requiredWidth(List.of(70), Integer::intValue, 6, 8));
	}

	@Test
	void viewportIsOnlyUsedForMeasuredRowsThatOverflow() {
		assertFalse(RibbonBandLayoutPolicy.needsViewport(0, 222));
		assertFalse(RibbonBandLayoutPolicy.needsViewport(222, 222));
		assertFalse(RibbonBandLayoutPolicy.needsViewport(223, 222));
		assertTrue(RibbonBandLayoutPolicy.needsViewport(221, 222));
	}

	@Test
	void collapseOrderKeepsRankAndRightToLeftTiesWithoutDroppingTheFirstBandEarly() {
		assertEquals(List.of(), RibbonBandLayoutPolicy.collapseOrder(List.of()));
		assertEquals(List.of(), RibbonBandLayoutPolicy.collapseOrder(List.of(band("only", 2))));
		assertEquals(List.of(3, 0, 4, 2, 1), RibbonBandLayoutPolicy.collapseOrder(List.of(
			band("first", 0), band("mostKept", 2), band("earlierTie", 1), band("unranked", 0), band("laterTie", 1))));
		assertEquals(List.of(2, 1), RibbonBandLayoutPolicy.collapseOrder(List.of(
			band("first", 1), band("ranked", 3), band("unranked", 0))));
	}

	private static RibbonBand band(String id, int rank) {
		return new RibbonBand(id, id, List.of()).withKeepRank(rank);
	}
}
