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

import com.microproject.datatype.Duration;
import com.microproject.model.assignment.Allocation;
import com.microproject.model.assignment.Assignment;
import com.microproject.i18n.Messages;

/**
 * Scheduling rule for a fixed-units task, where {@code Work = Units * Duration}.
 *
 * <p>For ordinary adjustments, units are the fixed quantity and the dependent
 * quantity moves:
 *
 * <table><caption>Adjustments</caption>
 * <tr><th>Revised</th><th>Recalculated</th></tr>
 * <tr><td>units</td><td>work</td></tr>
 * <tr><td>duration</td><td>work</td></tr>
 * <tr><td>work</td><td>duration</td></tr>
 * </table>
 *
 * <p>Two degenerate cases are defined. Revising units to {@code 0} makes the
 * allocation a milestone (duration {@code 0}) and stores units {@code 1.0}, because a
 * zero-unit assignment cannot be scheduled. Revising units when the stored units are
 * {@code 0} stores {@code 1.0} without touching work. The rule is stateless and
 * shared through {@link #getInstance()}.
 */

public class FixedUnits implements SchedulingRule {
	public String toString() {
		return Messages.getString("FixedUnits.FixedUnits"); //$NON-NLS-1$
	}

	/* 
	 * If you revise units, Duration is recalculated. They are inversely proportional
	 */
	public void adjustRemainingUnits(Allocation allocation, double newRemainingUnits, double oldRemainingUnits, boolean doChildren, boolean conserveTotalUnits) {
		Assignment result;
		if (newRemainingUnits == 0.0) {// treat degenerate case.  Assigning 0 to units makes the task a milestone, but units becomes 1.0
			allocation.adjustRemainingDuration(0, doChildren);
			allocation.adjustRemainingUnits(1.0, oldRemainingUnits, doChildren, false);
		} else {
			if (oldRemainingUnits == 0.0) {// special case
				allocation.adjustRemainingUnits(1.0, oldRemainingUnits, false, false);
			} else {
				allocation.adjustRemainingWork(oldRemainingUnits / newRemainingUnits, doChildren);
			}
		}
	}
	
	/*
	 * If you revise duration, Work is recalculated
	 */
	public void adjustRemainingDuration(Allocation allocation, long newRemainingDuration, boolean doChildren) {
		allocation.adjustRemainingDuration(newRemainingDuration, doChildren);
	}

	/* 
	 * If you revise work, Duration is recalculated
	 */
	public void adjustRemainingWork(Allocation allocation, long newRemainingWork, boolean doChildren) {
		long oldRemainingWork = allocation.getRemainingWork();
		adjustRemainingWork(allocation,newRemainingWork,oldRemainingWork,doChildren);
	}

	public void adjustRemainingWork(Allocation allocation, long newRemainingWork, long oldRemainingWork, boolean doChildren) {
		long newDuration;
		if (oldRemainingWork == 0) { // degenerate case
			newDuration = (long) (newRemainingWork / allocation.getRemainingUnits());
		} else {
			newRemainingWork = Duration.millis(newRemainingWork);
			newDuration = (long) (allocation.getRemainingDuration() * ((double)newRemainingWork) / oldRemainingWork);
		}
		allocation.adjustRemainingDuration(newDuration, doChildren);
	}	

	
	private FixedUnits() {}
	private static FixedUnits instance = null;
	
	public static FixedUnits getInstance() {
		if (instance == null)
			instance = new FixedUnits();
		return instance;
	}

}
