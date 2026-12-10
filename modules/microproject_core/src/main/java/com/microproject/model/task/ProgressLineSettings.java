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
package com.microproject.model.task;

import java.io.Serializable;
import java.util.Objects;

/** Persisted display options for Microsoft Project-style Gantt progress lines. */
public record ProgressLineSettings(
		boolean showCurrentLine,
		ReferenceDate referenceDate,
		boolean showRecurringLines,
		int recurringInterval,
		IntervalUnit recurringIntervalUnit,
		ResumeMode resumeMode) implements Serializable {
	private static final long serialVersionUID = 1L;
	public static final int MAX_RECURRING_INTERVAL = 3650;

	public ProgressLineSettings(boolean showCurrentLine, ReferenceDate referenceDate, boolean showRecurringLines,
			int recurringInterval, IntervalUnit recurringIntervalUnit) {
		this(showCurrentLine, referenceDate, showRecurringLines, recurringInterval, recurringIntervalUnit, null);
	}

	public ProgressLineSettings {
		Objects.requireNonNull(referenceDate, "referenceDate");
		Objects.requireNonNull(recurringIntervalUnit, "recurringIntervalUnit");
		if (resumeMode != null && (showCurrentLine || showRecurringLines))
			throw new IllegalArgumentException("resumeMode applies only while all progress lines are hidden");
		if (recurringInterval < 1 || recurringInterval > MAX_RECURRING_INTERVAL)
			throw new IllegalArgumentException("recurringInterval must be between 1 and " + MAX_RECURRING_INTERVAL);
	}

	public static ProgressLineSettings defaults() {
		return new ProgressLineSettings(false, ReferenceDate.STATUS_DATE, false, 1, IntervalUnit.WEEK);
	}

	public boolean isVisible() {
		return showCurrentLine || showRecurringLines;
	}

	/** The popup hides both kinds together and restores the exact combination later. */
	public ProgressLineSettings withVisibility(boolean visible) {
		if (visible == isVisible())
			return this;
		if (!visible)
			return new ProgressLineSettings(false, referenceDate, false, recurringInterval, recurringIntervalUnit, visibleMode());
		boolean reference = resumeMode != ResumeMode.RECURRING;
		boolean recurring = resumeMode == ResumeMode.RECURRING || resumeMode == ResumeMode.BOTH;
		return new ProgressLineSettings(reference, referenceDate, recurring, recurringInterval, recurringIntervalUnit);
	}

	/** The ribbon can hide both kinds while also editing their details. */
	public ProgressLineSettings retainingVisibilityFrom(ProgressLineSettings previous) {
		if (isVisible() || resumeMode != null)
			return this;
		ResumeMode previousMode = previous.isVisible() ? previous.visibleMode() : previous.resumeMode;
		return previousMode == null ? this
			: new ProgressLineSettings(false, referenceDate, false, recurringInterval, recurringIntervalUnit, previousMode);
	}

	private ResumeMode visibleMode() {
		if (!showRecurringLines)
			return ResumeMode.REFERENCE;
		return showCurrentLine ? ResumeMode.BOTH : ResumeMode.RECURRING;
	}

	public enum ResumeMode { REFERENCE, RECURRING, BOTH }
	public enum ReferenceDate { STATUS_DATE, CURRENT_DATE }
	public enum IntervalUnit { DAY, WEEK, MONTH }
}
