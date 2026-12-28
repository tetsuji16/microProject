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
public interface EarnedValueFields extends BasicEarnedValueFields {

	/** Returns cost variance for the supplied field context. */
	default double getCv(FieldContext context) {
		return EarnedValueCalculator.getInstance().cv(this, FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns schedule variance for the supplied field context. */
	default double getSv(FieldContext context) {
		return EarnedValueCalculator.getInstance().sv(this, FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns estimate at completion for the supplied field context. */
	default double getEac(FieldContext context) {
		return EarnedValueCalculator.getInstance().eac(this, FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns variance at completion for the supplied field context. */
	default double getVac(FieldContext context) {
		return EarnedValueCalculator.getInstance().vac(this, FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns cost performance index for the supplied field context. */
	default double getCpi(FieldContext context) {
		return EarnedValueCalculator.getInstance().cpi(this, FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns schedule performance index for the supplied field context. */
	default double getSpi(FieldContext context) {
		return EarnedValueCalculator.getInstance().spi(this, FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns the combined cost/schedule performance index for the supplied context. */
	default double getCsi(FieldContext context) {
		return EarnedValueCalculator.getInstance().csi(this, FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns cost variance as a percentage for the supplied context. */
	default double getCvPercent(FieldContext context) {
		return EarnedValueCalculator.getInstance().cvPercent(this, FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns schedule variance as a percentage for the supplied context. */
	default double getSvPercent(FieldContext context) {
		return EarnedValueCalculator.getInstance().svPercent(this, FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns to-complete performance index for the supplied context. */
	default double getTcpi(FieldContext context) {
		return EarnedValueCalculator.getInstance().tcpi(this, FieldContext.start(context), FieldContext.end(context));
	}

	
	/** Returns whether the CV field should be hidden in the supplied context. */
	default boolean fieldHideCv(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns whether the SV field should be hidden in the supplied context. */
	default boolean fieldHideSv(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns whether the EAC field should be hidden in the supplied context. */
	default boolean fieldHideEac(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns whether the VAC field should be hidden in the supplied context. */
	default boolean fieldHideVac(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns whether the CPI field should be hidden in the supplied context. */
	default boolean fieldHideCpi(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns whether the SPI field should be hidden in the supplied context. */
	default boolean fieldHideSpi(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns whether the CV-percent field should be hidden in the supplied context. */
	default boolean fieldHideCvPercent(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns whether the SV-percent field should be hidden in the supplied context. */
	default boolean fieldHideSvPercent(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns whether the TCPI field should be hidden in the supplied context. */
	default boolean fieldHideTcpi(FieldContext context) {
		return hideEarnedValueFields(context);
	}

}
