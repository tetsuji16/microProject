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
 * Progress half of {@link Schedule}: the values a timesheet entry can update.
 *
 * <p>{@code remainingDuration}, {@code percentComplete}, and {@code complete} are the
 * timesheet-facing view of a task's progress. {@code configuration.xml} maps them to
 * {@code Field.remainingDuration} ({@code duration="true"}),
 * {@code Field.percentComplete} ({@code 0..1}, step {@code 0.05}, summed as
 * {@code This}), and {@code Field.complete}.
 *
 * <p>These accessors record progress inputs; implementations may update related actual
 * values. They do not run the scheduling calculation. The caller that commits the edit
 * owns any recalculation, undo, and notification publication that follows.
 */
public interface TimeSheetSchedule {
	long getRemainingDuration();
	void setRemainingDuration(long remainingDuration);

	double getPercentComplete();
    void setPercentComplete(double percentComplete);

    boolean isComplete();
	void setComplete(boolean complete);

}
