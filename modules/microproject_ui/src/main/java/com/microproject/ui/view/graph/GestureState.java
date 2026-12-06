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
package com.microproject.ui.view.graph;

/**
 * Gesture state of a {@link GraphInteractor}. The classifications that several
 * handlers need (which states are bar drags, which update the task constraint,
 * which may switch to link creation) are defined once here so that no handler
 * keeps its own hand-written list of states.
 */
public enum GestureState {
	NOTHING_SELECTED,
	LINK_CREATION,
	LINK_SELECTION,
	/** Whole-bar move. */
	BAR_MOVE,
	/** Resize from the start edge. */
	BAR_MOVE_START,
	/** Resize from the end edge. */
	BAR_MOVE_END,
	PROGRESS_BAR_MOVE,
	SPLIT,
	/** Network diagram: press on a box edge, ready to start a link. */
	BAR_SELECTION;

	/** Move or resize of a bar: the states that change a task interval and may resume after link creation. */
	public boolean isBarEdit() {
		return this == BAR_MOVE || this == BAR_MOVE_START || this == BAR_MOVE_END;
	}

	/** Any drag that is committed through the schedule edit path (bar edit, progress, split). */
	public boolean isScheduleEdit() {
		return isBarEdit() || this == PROGRESS_BAR_MOVE || this == SPLIT;
	}

	/** A bar drag that moves the start, so the task constraint follows it. */
	public boolean updatesTaskConstraint() {
		return this == BAR_MOVE || this == BAR_MOVE_START;
	}

	/** A drag in this state may be switched to dependency creation. */
	public boolean canSwitchToLinkCreation() {
		return this != PROGRESS_BAR_MOVE && this != SPLIT;
	}

	/** The graph needs a repaint when the gesture is released. */
	public boolean repaintsOnRelease() {
		return isBarEdit() || this == PROGRESS_BAR_MOVE || this == LINK_CREATION;
	}

	/**
	 * Permission policy (node kind x gesture). Summary tasks are scheduled from
	 * their children, so no schedule edit is allowed on them; every other
	 * gesture is allowed on any node.
	 */
	public boolean isPermittedOn(boolean summaryNode) {
		return !summaryNode || !isScheduleEdit();
	}
}
