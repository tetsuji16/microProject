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
package com.microproject.model.snapshot;
/**
 * Read-only baseline accessors shared by tasks and projects.
 *
 * <p>{@code numBaseline} is the zero-based baseline index: {@code 0} is the saved
 * baseline and {@code 1} to {@code 10} are Baseline 1 to Baseline 10. The index range
 * matches {@link Snapshottable#BASELINE} to {@link Snapshottable#BASELINE_10} and the
 * {@code indexes="11" zeroBasedIndex="true"} declaration of
 * {@code Field.baseline#Start}, {@code Field.baseline#Finish} and
 * {@code Field.baseline#Duration} in {@code configuration.xml}.
 *
 * <p>Start and finish values are GMT-read milliseconds as defined by
 * {@code docs/architecture/ADR-0003-date-time-api.md}. Duration is the stored raw
 * duration for a task and the calendar working time between the rolled-up start and
 * finish for a project.
 *
 * <p>{@code 0} means "this baseline has no value" and is never a valid date. A task
 * with no snapshot for the requested index reports {@code 0} from all three
 * accessors. A project reports the earliest non-zero task baseline start, the latest
 * task baseline finish, and the working time between them.
 *
 * <p>{@code configuration.xml} marks the three fields {@code readOnly="true"}; keep
 * them read-only and do not add mutators to this interface.
 */
public interface BaselineScheduleFields {
	/**
	 * @param numBaseline zero-based baseline index, {@code 0} to {@code 10}
	 * @return the baseline start in GMT-read milliseconds, or {@code 0} when the
	 *         requested baseline has no snapshot for this task
	 */
	long getBaselineStart(int numBaseline);

	/**
	 * @param numBaseline zero-based baseline index, {@code 0} to {@code 10}
	 * @return the baseline finish in GMT-read milliseconds, or {@code 0} when the
	 *         requested baseline has no snapshot for this task
	 */
	long getBaselineFinish(int numBaseline);

	/**
	 * @param numBaseline zero-based baseline index, {@code 0} to {@code 10}
	 * @return the stored baseline duration in milliseconds, or {@code 0} when the
	 *         requested baseline has no snapshot for this task
	 */
	long getBaselineDuration(int numBaseline);
}
