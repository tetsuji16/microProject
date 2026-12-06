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

/**
 * What a Gantt bar drag asks for, carried unchanged from the gesture down to the task move plan so
 * that the plan never has to guess the intent from comparing dates.
 *
 * @param operation which edge or body of the interval was dragged
 * @param interval  which interval of the schedule was dragged (a split task has several)
 * @param scope     whether the drag edits the whole task or only the dragged interval
 */
public record IntervalDragRequest(Operation operation, IntervalIdentity interval, Scope scope) {

	/** The dragged part of the interval. */
	public enum Operation {
		/** The bar body: start and finish move together. */
		MOVE,
		/** The leading edge: only the start is requested to change. */
		RESIZE_START,
		/** The trailing edge: only the finish is requested to change. */
		RESIZE_END
	}

	/** How far the edit reaches. */
	public enum Scope {
		/** The whole task moves and keeps its duration. */
		WHOLE_TASK,
		/** Only the dragged interval changes. */
		INTERVAL
	}

	public IntervalDragRequest {
		if (operation == null) throw new IllegalArgumentException("operation must not be null");
		if (interval == null) throw new IllegalArgumentException("interval must not be null");
		if (scope == null) throw new IllegalArgumentException("scope must not be null");
	}

	/**
	 * A bar-body drag. When the task has a single interval the whole task moves and keeps its duration;
	 * when it has several (a split task) only the dragged interval moves.
	 */
	public static IntervalDragRequest move(IntervalIdentity interval) {
		return new IntervalDragRequest(Operation.MOVE, interval,
			interval.role() == IntervalRole.SINGLE ? Scope.WHOLE_TASK : Scope.INTERVAL);
	}

	/** An edge drag on one interval. */
	public static IntervalDragRequest resize(Operation edge, IntervalIdentity interval) {
		if (edge == Operation.MOVE) throw new IllegalArgumentException("not a resize operation: " + edge);
		return new IntervalDragRequest(edge, interval, Scope.INTERVAL);
	}

	/** True when this drag keeps the task duration and shifts the whole task. */
	public boolean movesWholeTask() {
		return scope == Scope.WHOLE_TASK;
	}
}
