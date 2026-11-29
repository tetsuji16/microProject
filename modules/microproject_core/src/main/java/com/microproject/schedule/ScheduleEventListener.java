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

import java.util.EventListener;

/**
 * Listener for schedule changes published by {@link ScheduleEventManager}.
 *
 * <p>{@code ScheduleEventManager} dispatches an immutable snapshot of its registered
 * listeners. A listener may add or remove listeners from inside the callback; those
 * changes affect later dispatches. Events raised while a batch is open are deferred
 * until the outer batch publishes them, so a listener must treat
 * {@code scheduleChanged} as "state in this event's scope changed" and re-read the
 * model instead of assuming the callback runs synchronously with the edit that
 * caused it.
 *
 * <p>{@link ScheduleEvent} carries a type ({@code ACTUAL}, {@code BASELINE}, or
 * {@code SCHEDULE}), the changed object, which may be {@code null} for a project-wide
 * change, and for baseline events the snapshot id plus whether that snapshot still has
 * to be saved. A listener must not assume a non-null object.
 */
public interface ScheduleEventListener extends EventListener {
	void scheduleChanged(ScheduleEvent evt);
}
