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
package com.microproject.ui.view.spreadsheet;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

import com.microproject.field.Field;

/**
 * The cell operations the bulk edit commands ({@link FillCommand}, {@link ClearCellsCommand},
 * {@link ReplaceCellsCommand}, {@link PasteValuesCommand}) need. {@link SheetCellResolver} implements it for
 * a real sheet; unit tests supply an in-memory implementation, so the commands run without a GUI.
 */
public interface SheetCellAccess {
	/** Resolves the cell at a view row and view column, or null when it is outside the sheet. */
	SheetCellResolver.Cell resolve(int viewRow, int viewColumn);

	/** Resolves the cell of a field in a view row, or null when the field is not shown. */
	SheetCellResolver.Cell resolve(int viewRow, Field field);

	boolean isEditable(SheetCellResolver.Cell cell);

	Object getValue(SheetCellResolver.Cell cell);

	/** Writes the value; returns false and keeps the reason in {@link #takeWriteError()} when refused. */
	boolean setValueReportingErrors(SheetCellResolver.Cell cell, Object value);

	/** The reason the last reported write was refused, or null; reading it clears it. */
	default Exception takeWriteError() {
		return null;
	}

	/** Writes a Fill target and reports whether the write succeeded; disappearance from the projection
	 * alone must not invalidate a target with a stable model identity. */
	boolean setFillValue(SheetCellResolver.Cell cell, Object targetObject, Object value);

	/** Applies the prepared writes under the sheet's authorization and undo unit, if available. */
	default int applyFillBatch(List<SheetCellResolver.Cell> targets, IntSupplier write) {
		return write.getAsInt();
	}

	/** Runs the writes as one history step, or takes them all back when refused (#3389). */
	default boolean applyAllOrNothing(BooleanSupplier changes) {
		return changes.getAsBoolean();
	}

	/** Checks that the value would be accepted, without writing it; a rejection is thrown to the caller. */
	void validate(SheetCellResolver.Cell cell, Object value);

	/** Checks an actual finish that is written together with {@code actualStart} in the same row. */
	default void validateWithActualStart(SheetCellResolver.Cell cell, Object value, Object actualStart) {
		validate(cell, value);
	}

	/** Writes the value; a parse or validation failure is thrown to the caller. */
	void setValue(SheetCellResolver.Cell cell, Object value);
}
