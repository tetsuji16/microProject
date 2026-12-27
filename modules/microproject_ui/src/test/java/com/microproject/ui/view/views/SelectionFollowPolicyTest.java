/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.views.SelectedTasksTimescaleZoom.DateRange;
import com.microproject.ui.view.views.SelectionFollowPolicy.Axis;
import com.microproject.ui.view.views.SelectionFollowPolicy.Placement;
import com.microproject.ui.view.views.SelectionFollowPolicy.View;

/** Each coarser scale halves the width of a range; the view shows x 1000 to 2000. */
class SelectionFollowPolicyTest {
	private static final Axis AXIS = (scale, time) -> time / Math.pow(2, scale);
	private static final View VIEW = new View(0, 6, 1000, 1000);

	@Test
	void staysWhereItIsWhileTheWholeTaskIsVisible() {
		assertNull(place(1000, 2000, false), "touching both edges is still visible");
		assertNull(place(1400, 1401, false), "a tiny bar is not zoomed in");
	}

	@Test
	void scrollsTheShortestDistanceWithoutChangingTheScaleWhenTheTaskFits() {
		assertEquals(new Placement(0, 476), place(500, 700, false), "before the view");
		assertEquals(new Placement(0, 2224), place(3000, 3200, false), "after the view");
		assertEquals(new Placement(0, 1124), place(1900, 2100, false), "cut off at the right edge");
		assertEquals(new Placement(0, 2495), place(2500, 3490, false), "the margin shrinks for a nearly full width");
	}

	@Test
	void zoomsOutToTheFinestScaleThatLeavesAMarginWhenTheTaskDoesNotFit() {
		assertEquals(new Placement(2, 1000 - 150), place(4000, 6800, false), "2800 fits 700 pixels at scale 2");
		assertEquals(new Placement(3, 500 - 150), place(4000, 6804, false), "one step further without room for the margin");
	}

	@Test
	void showsTheStartAtTheCoarsestScaleWhenNoScaleFits() {
		assertEquals(new Placement(5, 2000 - 24), place(64_000, 640_000, false));
		assertNull(SelectionFollowPolicy.place(AXIS, new View(5, 6, 1976, 1000),
				new DateRange(64_000, 640_000), new DateRange(64_000, 640_000), false), "settled");
	}

	@Test
	void summaryTasksOnlyScrollToTheirStart() {
		assertNull(place(1500, 9000, true), "the start is already visible");
		assertEquals(new Placement(0, 3976), place(4000, 9000, true));
		assertEquals(new Placement(0, 476), place(500, 9000, true));
	}

	@Test
	void severalTasksCountAsOneRangeOnlyWhileTheyFitTogether() {
		var last = new DateRange(3000, 3100);
		assertEquals(new Placement(0, 2488), SelectionFollowPolicy.place(AXIS, VIEW,
				new DateRange(2500, 3476), last, false), "together");
		assertEquals(new Placement(0, 2124), SelectionFollowPolicy.place(AXIS, VIEW,
				new DateRange(0, 3100), last, false), "the last task alone");
	}

	private static Placement place(long start, long end, boolean summary) {
		var range = new DateRange(start, end);
		return SelectionFollowPolicy.place(AXIS, VIEW, range, range, summary);
	}
}
