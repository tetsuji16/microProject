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

import java.util.Optional;

import org.junit.jupiter.api.Test;

class IntervalDragConstraintPolicyTest {
	private static final IntervalIdentity FIRST_OF_TWO = IntervalIdentity.of(0, 2);
	private static final IntervalIdentity LAST_OF_TWO = IntervalIdentity.of(1, 2);
	private static final IntervalIdentity ONLY = IntervalIdentity.of(0, 1);

	@Test
	void moveAndStartResizeOnFirstIntervalPinStartNoEarlierThan() {
		for (IntervalIdentity identity : new IntervalIdentity[] { FIRST_OF_TWO, ONLY }) {
			assertEquals(Optional.of(ConstraintType.Kind.SNET),
				IntervalDragConstraintPolicy.constraintFor(IntervalDragRequest.move(identity)));
			assertEquals(Optional.of(ConstraintType.Kind.SNET), IntervalDragConstraintPolicy.constraintFor(
				IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_START, identity)));
		}
	}

	@Test
	void finishResizeNeverPinsAConstraint() {
		for (IntervalIdentity identity : new IntervalIdentity[] { FIRST_OF_TWO, LAST_OF_TWO, ONLY })
			assertFalse(IntervalDragConstraintPolicy.updatesConstraint(
				IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END, identity)));
	}

	@Test
	void laterIntervalsNeverPinAConstraint() {
		assertFalse(IntervalDragConstraintPolicy.updatesConstraint(IntervalDragRequest.move(LAST_OF_TWO)));
		assertFalse(IntervalDragConstraintPolicy.updatesConstraint(
			IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_START, LAST_OF_TWO)));
	}

	@Test
	void missingRequestLeavesTheConstraintAlone() {
		assertTrue(IntervalDragConstraintPolicy.constraintFor(null).isEmpty());
	}
}
