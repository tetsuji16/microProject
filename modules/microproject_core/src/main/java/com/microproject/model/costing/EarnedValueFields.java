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

import com.microproject.field.FieldContext;

/** Earned-value metrics and field visibility contracts for a field context. */
public interface EarnedValueFields extends BasicEarnedValueFields /* , EarnedValueIndicatorFields */ {

	/** Returns cost variance for the supplied field context. */
	double getCv(FieldContext fieldContext);	
	/** Returns schedule variance for the supplied field context. */
	double getSv(FieldContext fieldContext);	
	/** Returns estimate at completion for the supplied field context. */
	double getEac(FieldContext fieldContext);	
	/** Returns variance at completion for the supplied field context. */
	double getVac(FieldContext fieldContext);	
	/** Returns cost performance index for the supplied field context. */
	double getCpi(FieldContext fieldContext);	
	/** Returns schedule performance index for the supplied field context. */
	double getSpi(FieldContext fieldContext);
	/** Returns the combined cost/schedule performance index for the supplied context. */
	double getCsi(FieldContext fieldContext);
	/** Returns cost variance as a percentage for the supplied context. */
	double getCvPercent(FieldContext fieldContext);	
	/** Returns schedule variance as a percentage for the supplied context. */
	double getSvPercent(FieldContext fieldContext);
	/** Returns to-complete performance index for the supplied context. */
	double getTcpi(FieldContext fieldContext);
	
	/** Returns whether the CV field should be hidden in the supplied context. */
	boolean fieldHideCv(FieldContext fieldContext);
	/** Returns whether the SV field should be hidden in the supplied context. */
	boolean fieldHideSv(FieldContext fieldContext);
	/** Returns whether the EAC field should be hidden in the supplied context. */
	boolean fieldHideEac(FieldContext fieldContext);
	/** Returns whether the VAC field should be hidden in the supplied context. */
	boolean fieldHideVac(FieldContext fieldContext);
	/** Returns whether the CPI field should be hidden in the supplied context. */
	boolean fieldHideCpi(FieldContext fieldContext);
	/** Returns whether the SPI field should be hidden in the supplied context. */
	boolean fieldHideSpi(FieldContext fieldContext);
	/** Returns whether the CV-percent field should be hidden in the supplied context. */
	boolean fieldHideCvPercent(FieldContext fieldContext);
	/** Returns whether the SV-percent field should be hidden in the supplied context. */
	boolean fieldHideSvPercent(FieldContext fieldContext);
	/** Returns whether the TCPI field should be hidden in the supplied context. */
	boolean fieldHideTcpi(FieldContext fieldContext);	
}
