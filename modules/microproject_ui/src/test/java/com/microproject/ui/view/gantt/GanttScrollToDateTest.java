/*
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
 */
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.undo.DataFactoryUndoController;

/** Scroll-to-date positioning for the "Scroll to Today" command (issue #1092). */
class GanttScrollToDateTest {

	@Test
	void centresTheDateInTheVisibleArea() {
		assertEquals(1600, Gantt.centredViewX(2000, 800, 10000));
	}

	@Test
	void clampsToTheStartWhenTheDateIsNearOrBeforeTheFirstInstant() {
		assertEquals(0, Gantt.centredViewX(100, 800, 10000));
		assertEquals(0, Gantt.centredViewX(-5000, 800, 10000));
	}

	@Test
	void clampsToTheEndWhenTheDateIsBeyondTheScrollableRange() {
		assertEquals(9200, Gantt.centredViewX(9900, 800, 10000));
		assertEquals(9200, Gantt.centredViewX(50000, 800, 10000));
	}

	@Test
	void staysAtZeroWhenTheChartIsNarrowerThanTheViewport() {
		assertEquals(0, Gantt.centredViewX(300, 800, 500));
	}

	@Test
	void scrollToTaskPutsTheStartAtTheLeftEdgeWithTheFixedMarginAndClampsToTheScrollableRange() {
		assertEquals(950, Gantt.scrollToTaskViewX(1000, 800, 10000));
		assertEquals(0, Gantt.scrollToTaskViewX(100, 800, 10000), "a task near the beginning sits flush left");
		assertEquals(9200, Gantt.scrollToTaskViewX(9990, 800, 10000), "never scroll past the last scrollable position");
		assertEquals(0, Gantt.scrollToTaskViewX(900, 800, 500), "a chart narrower than the viewport stays at 0");
	}
	@Test
	void growsTheBrowsingRangeSoADateNearOrOutsideTheRangeCanBeCentred() {
		var coord = newCoord();
		int extent = 800;
		long day = 24L * 60 * 60 * 1000;
		long afterEnd = coord.getEnd() + 10 * day;
		Gantt.growRangeToCentre(coord, afterEnd, extent);
		assertCentrable(coord, afterEnd, extent);

		long beforeOrigin = coord.getOrigin() - 10 * day;
		Gantt.growRangeToCentre(coord, beforeOrigin, extent);
		assertCentrable(coord, beforeOrigin, extent);
	}

	@Test
	void leavesTheRangeAloneWhenTheDateCanAlreadyBeCentred() {
		var coord = newCoord();
		coord.extendViewBefore(400);
		coord.extendViewAfter(400);
		long origin = coord.getOrigin();
		long end = coord.getEnd();
		long middle = (long) coord.toTime(coord.getWidth() / 2.0);
		Gantt.growRangeToCentre(coord, middle, 200);
		assertEquals(origin, coord.getOrigin());
		assertEquals(end, coord.getEnd());
	}

	private static CoordinatesConverter newCoord() {
		var undoController = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("gantt-scroll-to-date-test", undoController);
		return new CoordinatesConverter(Project.createProject(pool, undoController));
	}

	private static void assertCentrable(CoordinatesConverter coord, long date, int extent) {
		double dateX = coord.toX(date);
		assertTrue(dateX - extent / 2.0 >= 0, "half a viewport fits before the date");
		assertTrue(dateX + extent / 2.0 <= coord.getWidth(), "half a viewport fits after the date");
		assertEquals(Math.round(dateX - extent / 2.0),
				Gantt.centredViewX(dateX, extent, (int) Math.ceil(coord.getWidth())));
	}
}
