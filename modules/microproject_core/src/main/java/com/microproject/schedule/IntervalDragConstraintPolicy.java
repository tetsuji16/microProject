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

import java.util.Optional;

/**
 * The scheduling constraint a Gantt bar drag leaves on the dragged task. The drop point is pinned
 * with a start-no-earlier-than constraint when the drag moves the task start, so that a later
 * recalculation does not pull the task back; dragging only the finish, or an interval that is not the
 * first one, does not touch the constraint.
 */
public final class IntervalDragConstraintPolicy {

	private IntervalDragConstraintPolicy() {
	}

	/**
	 * The constraint kind the drag pins on the task, or empty when the drag leaves the constraint alone.
	 */
	public static Optional<ConstraintType.Kind> constraintFor(IntervalDragRequest request) {
		if (request == null || !request.interval().isFirst())
			return Optional.empty();
		return switch (request.operation()) {
		case MOVE, RESIZE_START -> Optional.of(ConstraintType.Kind.SNET);
		case RESIZE_END -> Optional.empty();
		};
	}

	/** True when the drag pins a constraint on the task. */
	public static boolean updatesConstraint(IntervalDragRequest request) {
		return constraintFor(request).isPresent();
	}
}
