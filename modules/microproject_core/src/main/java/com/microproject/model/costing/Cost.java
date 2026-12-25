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

import com.microproject.datatype.Rate;
import com.microproject.field.FieldContext;
import com.microproject.interval.InvalidValueObjectForIntervalException;

/** Provides cost rates and effective-date accessors for a model object. */
public interface Cost {
	/** Returns the fixed cost charged per use. */
	public double getCostPerUse();
	/** Returns the overtime rate effective for this cost record. */
	public Rate getOvertimeRate();
	/** Returns the standard rate effective for this cost record. */
	public Rate getStandardRate();
	/** Returns the date from which these rates and cost-per-use apply. */
	public long getEffectiveDate();
	/** Sets the fixed cost charged per use.
	 * @param costPerUse fixed cost for each use
	 */
	public void setCostPerUse(double costPerUse);
	/** Sets the overtime rate.
	 * @param overtimeRate rate to apply to overtime work
	 */
	public void setOvertimeRate(Rate overtimeRate);
	/** Sets the standard rate.
	 * @param standardRate rate to apply to standard work
	 */
	public void setStandardRate(Rate standardRate);

	/** Sets the date from which these cost values apply.
	 * @param effectiveDate start date, in the model's stored time representation
	 * @throws InvalidValueObjectForIntervalException if the date is not valid for the rate interval
	 */
	public void setEffectiveDate(long effectiveDate) throws InvalidValueObjectForIntervalException;
	/** Returns whether the effective-date field is read-only in this context. */
	public boolean isReadOnlyEffectiveDate(FieldContext fieldContext);
	/** Returns whether the overtime-rate field should be hidden in this context. */
	boolean fieldHideOvertimeRate(FieldContext fieldContext);
	default boolean isReadOnlyOvertimeRate(FieldContext fieldContext) { return false; }
	
}
