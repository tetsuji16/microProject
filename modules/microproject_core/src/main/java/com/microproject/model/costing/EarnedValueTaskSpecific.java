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
package com.microproject.model.costing;

/** Earned-value accessors that are specific to tasks. */
public interface EarnedValueTaskSpecific {

	/** Returns CPI over the task's full earned-value interval. */
	public double getCpi();
	/** Returns CPI for the specified interval.
	 * @param start start offset of the interval
	 * @param end end offset of the interval
	 */
	public double getCpi(long start, long end);

	/** Returns the task's physical percent complete, as a fraction from 0 to 1. */
	public double getPhysicalPercentComplete();
	/** Sets the task's physical percent complete, as a fraction from 0 to 1. */
	public void setPhysicalPercentComplete(double physicalPercentComplete);
	/** Returns cost variance percentage over the task's full interval. */
	public double getCvPercent();
	/** Returns cost variance percentage for the specified interval.
	 * @param start start offset of the interval
	 * @param end end offset of the interval
	 */
	public double getCvPercent(long start, long end);

	/** Returns SPI over the task's full earned-value interval. */
	public double getSpi();
	/** Returns SPI for the specified interval.
	 * @param start start offset of the interval
	 * @param end end offset of the interval
	 */
	public double getSpi(long start, long end);

	/** Returns schedule variance percentage over the task's full interval. */
	public double getSvPercent();
	/** Returns schedule variance percentage for the specified interval.
	 * @param start start offset of the interval
	 * @param end end offset of the interval
	 */
	public double getSvPercent(long start, long end);

	/** Returns TCPI over the task's full earned-value interval. */
	public double getTcpi();

	/** Returns EAC over the task's full earned-value interval. */
	public double getEac();
}
