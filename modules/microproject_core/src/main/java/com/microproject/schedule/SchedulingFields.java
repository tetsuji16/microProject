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

import com.microproject.field.FieldContext;

/**
 * Contract for the per-task effort-driven scheduling flag.
 *
 * <p>{@code effortDriven} is {@code Field.effortDriven} in {@code configuration.xml}.
 * With it set, changing work on an assignment recalculates that assignment's duration
 * instead of its units; the recalculation itself is performed by the task's
 * {@link SchedulingRule}.
 *
 * <p>{@link #isReadOnlyEffortDriven(com.microproject.field.FieldContext)} reports
 * whether the flag may be edited in the given context. It is {@code true} for a
 * fixed-work task, where effort-driven behaviour follows from the scheduling type
 * rather than from a choice, so the field is presented read-only. Callers must ask
 * this accessor instead of repeating the fixed-work check.
 */
public interface SchedulingFields {
	public boolean isEffortDriven();
	public void setEffortDriven(boolean effortDriven);
	public boolean isReadOnlyEffortDriven(FieldContext fieldContext);
}
