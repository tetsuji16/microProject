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

import java.util.ArrayList;
import java.util.List;

/**
 * Canonical cell-value clear used by Ctrl+Delete and cell Cut. It never creates a row, skips read-only and
 * already empty cells, skips cells whose field cannot be empty and clears the remaining cells, and records
 * the range as one Undo unit. A cell the model refuses takes back the whole range (#3389).
 */
public final class ClearCellsCommand {
	/** The model-side services a clear needs beyond cell access. */
	public interface Host {
		/** True when the cell is a real row (not the blank row at the end of the sheet). */
		boolean isRealRow(SheetCellResolver.Cell cell);

		/** True when the cell holds a non-empty value. */
		boolean hasValue(SheetCellResolver.Cell cell);

		/** Drops cells whose field rejects an empty value, without changing anything. */
		List<SheetCellResolver.Cell> filterClearable(List<SheetCellResolver.Cell> cells);

		/** Locks the rows of the cells for collaboration; false when the lock is refused. */
		boolean lock(List<SheetCellResolver.Cell> cells);

		/** Clears one cell; returns false when the model refuses it, after recording the reason for the user. */
		boolean clear(SheetCellResolver.Cell cell);
	}

	private ClearCellsCommand() {
	}

	/** Returns true when at least one cell was cleared. */
	public static boolean execute(SheetCellAccess access, Host host, int[] rows, int[] columns) {
		if (access == null || rows == null || columns == null || rows.length == 0 || columns.length == 0)
			return false;
		List<SheetCellResolver.Cell> targets = new ArrayList<>();
		// Resolve every target to its node and field before the first write: a cleared value can hide or
		// re-sort rows, so a display row read later may name a different task (#1898).
		for (int row : rows) {
			for (int column : columns) {
				SheetCellResolver.Cell cell = access.resolve(row, column);
				if (cell == null || !host.isRealRow(cell) || !access.isEditable(cell) || !host.hasValue(cell))
					continue;
				targets.add(cell);
			}
		}
		if (!targets.isEmpty())
			targets = host.filterClearable(targets);
		if (targets.isEmpty() || !host.lock(targets))
			return false;
		List<SheetCellResolver.Cell> toClear = targets;
		return access.applyAllOrNothing(() -> {
			for (SheetCellResolver.Cell target : toClear)
				if (!host.clear(target))
					return false;
			return true;
		});
	}
}
