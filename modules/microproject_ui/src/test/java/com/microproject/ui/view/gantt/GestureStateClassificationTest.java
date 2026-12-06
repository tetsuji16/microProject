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
package com.microproject.ui.view.gantt;

import static com.microproject.ui.view.graph.GestureState.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.graph.GestureState;

class GestureStateClassificationTest {
	private static Set<GestureState> matching(java.util.function.Predicate<GestureState> p) {
		Set<GestureState> out = EnumSet.noneOf(GestureState.class);
		for (GestureState s : GestureState.values()) if (p.test(s)) out.add(s);
		return out;
	}

	@Test
	void classificationsAreDefinedOnceOnTheEnum() {
		assertEquals(EnumSet.of(BAR_MOVE, BAR_MOVE_START, BAR_MOVE_END), matching(GestureState::isBarEdit));
		assertEquals(EnumSet.of(BAR_MOVE, BAR_MOVE_START, BAR_MOVE_END, PROGRESS_BAR_MOVE, SPLIT),
			matching(GestureState::isScheduleEdit));
		assertEquals(EnumSet.of(BAR_MOVE, BAR_MOVE_START), matching(GestureState::updatesTaskConstraint));
		assertEquals(EnumSet.complementOf(EnumSet.of(PROGRESS_BAR_MOVE, SPLIT)),
			matching(GestureState::canSwitchToLinkCreation));
		assertEquals(EnumSet.of(BAR_MOVE, BAR_MOVE_START, BAR_MOVE_END, PROGRESS_BAR_MOVE, LINK_CREATION),
			matching(GestureState::repaintsOnRelease));
	}

	@Test
	void permissionPolicyBlocksEveryScheduleEditOnSummaryNodes() {
		assertEquals(EnumSet.complementOf(EnumSet.of(BAR_MOVE, BAR_MOVE_START, BAR_MOVE_END, PROGRESS_BAR_MOVE, SPLIT)),
			matching(g -> g.isPermittedOn(true)));
		assertEquals(EnumSet.allOf(GestureState.class), matching(g -> g.isPermittedOn(false)));
	}
}
