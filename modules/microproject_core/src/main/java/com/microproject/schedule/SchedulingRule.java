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

import com.microproject.model.assignment.Allocation;

/**
 * Strategy for keeping work, units, and duration consistent when one of them is revised.
 *
 * <p>Each implementation adjusts the allocation through {@link Allocation} and leaves
 * the other two quantities consistent with its task type. The matrix below is the
 * contract every implementation must satisfy:
 *
 * <table><caption>Recalculated quantity</caption>
 * <tr><th>Task type</th><th>Revise units</th><th>Revise duration</th><th>Revise work</th></tr>
 * <tr><td>fixed units</td><td>work</td><td>work</td><td>duration</td></tr>
 * <tr><td>fixed work</td><td>duration</td><td>units</td><td>duration</td></tr>
 * <tr><td>fixed duration</td><td>work</td><td>work</td><td>units</td></tr>
 * </table>
 *
 * <p>{@code doChildren} propagates the adjustment to child allocations, and
 * {@code conserveTotalUnits} keeps the summed units of the children unchanged when
 * units are redistributed. Implementations are stateless singletons; select one
 * through the scheduling type and never store per-task state in it.
 */
public interface SchedulingRule {
	public void adjustRemainingUnits(Allocation allocation, double newRemainingUnits, double oldRemainingUnits, boolean doChildren, boolean conserveTotalUnits);
	public void adjustRemainingDuration(Allocation allocation, long newRemainingDuration, boolean doChildren);
	public void adjustRemainingWork(Allocation allocation, long newRemainingWork, boolean doChildren);
	public void adjustRemainingWork(Allocation allocation, long newRemainingWork, long oldRemainingWork, boolean doChildren);
}
