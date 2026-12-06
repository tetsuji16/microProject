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
package com.microproject.schedule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class IntervalDragRequestTest {
	@Test
	void aBodyDragOfASingleIntervalMovesTheWholeTask() {
		IntervalDragRequest request = IntervalDragRequest.move(IntervalIdentity.of(0, 1));

		assertEquals(IntervalDragRequest.Scope.WHOLE_TASK, request.scope());
		assertTrue(request.movesWholeTask());
	}

	@Test
	void aBodyDragOfOneOfSeveralIntervalsMovesOnlyThatInterval() {
		for (int index = 0; index < 3; index++) {
			IntervalDragRequest request = IntervalDragRequest.move(IntervalIdentity.of(index, 3));

			assertEquals(IntervalDragRequest.Scope.INTERVAL, request.scope());
			assertFalse(request.movesWholeTask());
		}
	}

	@Test
	void anEdgeDragAlwaysEditsOnlyTheDraggedInterval() {
		IntervalDragRequest request = IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END,
			IntervalIdentity.of(0, 1));

		assertEquals(IntervalDragRequest.Scope.INTERVAL, request.scope());
	}
}
