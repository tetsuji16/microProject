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

/** Read-only basic earned-value fields exposed by project model objects. */
public interface BasicEarnedValueFields extends EarnedValueValues {
	/** Common visibility rule. Tasks and assignments override BCWP and BCWS separately. */
	boolean hideEarnedValueFields(FieldContext context);

	/** Returns actual cost of work performed for the supplied field context. */
	default double getAcwp(FieldContext context) {
		return acwp(FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns the budget at completion for the supplied field context. */
	default double getBac(FieldContext context) {
		return bac(FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns budgeted cost of work performed for the supplied field context. */
	default double getBcwp(FieldContext context) {
		return bcwp(FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns budgeted cost of work scheduled for the supplied field context. */
	default double getBcws(FieldContext context) {
		return bcws(FieldContext.start(context), FieldContext.end(context));
	}

	/** Returns whether the ACWP field should be hidden in the supplied context. */
	default boolean fieldHideAcwp(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns whether the BAC field should be hidden in the supplied context. */
	default boolean fieldHideBac(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns whether the BCWP field should be hidden in the supplied context. */
	default boolean fieldHideBcwp(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns whether the BCWS field should be hidden in the supplied context. */
	default boolean fieldHideBcws(FieldContext context) {
		return hideEarnedValueFields(context);
	}

	/** Returns the earned-value calculation interval's start offset. */
	long getStartOffset();
	/** Returns the earned-value calculation interval's finish offset. */
	long getFinishOffset();
}
