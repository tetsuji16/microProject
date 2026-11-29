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
package com.microproject.schedule.criticalpath;

import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.calendar.WorkCalendar;

/**
 * Scheduling window of one task: the early/late dates, the slacks derived from them, the
 * constraint and the deadline.
 *
 * <p>The critical-path calculation writes the window early/late values, while the task
 * exposes the same interface so field values and the scheduler read one consistent view.
 * All dates are GMT-read millisecond values, as described in ADR-0003.</p>
 *
 * <p>{@link #INVALID} is retained as a compatibility constant. In the task implementation,
 * unset or uncomputed dates are represented by {@code 0}; accessors do not generally replace
 * that value with {@code INVALID}.</p>
 */
public interface ScheduleWindow {
	/** Legacy sentinel for invalid window data; task date accessors use {@code 0} when unset. */
	int INVALID = -1;

	/** @return the late finish date; the task implementation returns {@code 0} when unset */
	long getLateFinish();

	/** @return the total float, in milliseconds */
	long getTotalSlack();

	/** @return the free float, in milliseconds */
	long getFreeSlack();

	/** @return working time between the early start and the late start, in milliseconds */
	long getStartSlack();

	/** @return working time between the early finish and the late finish, in milliseconds */
	long getFinishSlack();

	/** @return the early start date; the task implementation returns {@code 0} when unset */
	long getEarlyStart();

	/** @return the late start date; the task implementation returns {@code 0} when unset */
	long getLateStart();

	/** @return the early finish date; the task implementation returns {@code 0} when unset */
	long getEarlyFinish();

	/** @param mustStart the date the task must start on */
	void setMustStartOn(long mustStart);

	/** @param mustFinish the date the task must finish on */
	void setMustFinishOn(long mustFinish);

	/** @return the constraint type applied to the window */
	int getConstraintType();

	/**
	 * @param constraintType constraint type to set
	 * @throws FieldParseException when the type is not a supported constraint
	 */
	void setConstraintType(int constraintType) throws FieldParseException;

	/** @param constraintDate the date the constraint refers to */
	void setConstraintDate(long constraintDate);

	/** @return the date the constraint refers to */
	long getConstraintDate();

	/**
	 * @param fieldContext field context that supplies the current field value
	 * @return {@code true} when the constraint date must be presented read-only
	 */
	boolean isReadOnlyConstraintDate(FieldContext fieldContext);

	/**
	 * Sets the window values implied by a constraint type and date.
	 *
	 * @param constraintType constraint type to apply
	 * @param date constraint date
	 */
	void setScheduleConstraint(int constraintType, long date);

	/** @return the split duration of the task, in milliseconds */
	long getSplitDuration();

	/** @return the work calendar that applies to the window */
	WorkCalendar getEffectiveWorkCalendar();

	/**
	 * Calculates a schedule date using a dependency date and the task's duration.
	 *
	 * @param startDate start date of the task the offset is calculated for
	 * @param dependencyDate date the dependency contributes
	 * @param ahead {@code true} when the offset moves forward from the dependency date
	 * @param remainingOnly {@code true} to count only the remaining duration
	 * @param useSooner {@code true} to prefer the sooner of the two candidates
	 * @return the calculated schedule date, in GMT-read milliseconds
	 */
	long calcOffsetFrom(long startDate, long dependencyDate, boolean ahead, boolean remainingOnly, boolean useSooner);

	/** Clears the duration of the window. */
	void clearDuration();

	/** @return the raw duration, in milliseconds */
	long getRawDuration();

	/** @return the elapsed duration, in milliseconds */
	long getElapsedDuration();

	/** @return the actual start date, or {@code 0} when the task has not started */
	long getActualStart();

	/** @return the end date of the task */
	long getEnd();

	/** @return the deadline date, or {@code 0} when no deadline is set */
	long getDeadline();

	/** @param deadline deadline date to set */
	void setDeadline(long deadline);

	/** @return the window early start date */
	long getWindowEarlyStart();

	/** @param windowEarlyStart window early start date to set */
	void setWindowEarlyStart(long windowEarlyStart);

	/** @return the window late start date */
	long getWindowLateStart();

	/** @param windowLateStart window late start date to set */
	void setWindowLateStart(long windowLateStart);

	/** @return the window early finish date */
	long getWindowEarlyFinish();

	/** @param windowEarlyFinish window early finish date to set */
	void setWindowEarlyFinish(long windowEarlyFinish);

	/** @return the window late finish date */
	long getWindowLateFinish();

	/** @param windowLateFinish window late finish date to set */
	void setWindowLateFinish(long windowLateFinish);
}
