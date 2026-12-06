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

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Writes a parsed clipboard table into cells. A paste is validated first, through {@link SheetCellAccess#validate}
 * (parse and range checks only, so that pass cannot change anything), and applied second, inside one Undo unit.
 */
public final class PasteValuesCommand {
	private static final Logger logger = Logger.getLogger(PasteValuesCommand.class.getName());

	/** The model-side service a paste needs: the rounding and Undo bracket around the real write. */
	public interface Host {
		/** Runs the pass as the real write, as a single Undo unit. */
		boolean applying(java.util.function.BooleanSupplier pass);
	}

	private PasteValuesCommand() {
	}

	/** Pastes the table with its top-left value at the given view row and column. */
	public static boolean pasteAt(SheetCellAccess access, Host host, String[][] values, int row0, int col0) {
		return validateThenApply(host, validateOnly -> applyAt(access, values, row0, col0, validateOnly));
	}

	/** Pastes into the selected view rows and columns, repeating or mapping the table over them. */
	public static boolean pasteIntoSelection(SheetCellAccess access, Host host, String[][] values, int[] rows, int[] cols) {
		return validateThenApply(host, validateOnly -> applyIntoSelection(access, values, rows, cols, validateOnly));
	}

	private static boolean validateThenApply(Host host, java.util.function.Predicate<Boolean> pass) {
		if (!pass.test(true))
			return false;
		return host.applying(() -> pass.test(false));
	}

	static boolean applyAt(SheetCellAccess access, String[][] values, int row0, int col0, boolean validateOnly) {
		boolean ok = true;
		for (int i = 0; i < values.length; i++)
			for (int j = 0; j < values[i].length; j++)
				ok &= setValueAt(access, values[i][j], row0 + i, col0 + j, validateOnly);
		return ok;
	}

	static boolean applyIntoSelection(SheetCellAccess access, String[][] values, int[] rows, int[] cols, boolean validateOnly) {
		boolean ok = true;
		if (values.length == 1 && values[0].length == 1) {
			for (int i = 0; i < rows.length; i++)
				for (int j = 0; j < cols.length; j++)
					ok &= setValueAt(access, values[0][0], rows[i], cols[j], validateOnly);
			return ok;
		}
		if (values.length == 1 && values[0].length == cols.length) {
			for (int i = 0; i < rows.length; i++)
				for (int j = 0; j < cols.length; j++)
					ok &= setValueAt(access, values[0][j], rows[i], cols[j], validateOnly);
			return ok;
		}
		if (values[0].length == 1 && values.length == rows.length) {
			for (int i = 0; i < rows.length; i++)
				for (int j = 0; j < cols.length; j++)
					ok &= setValueAt(access, values[i][0], rows[i], cols[j], validateOnly);
			return ok;
		}
		if (values.length == rows.length && values[0].length == cols.length) {
			for (int i = 0; i < rows.length; i++)
				for (int j = 0; j < cols.length; j++)
					ok &= setValueAt(access, values[i][j], rows[i], cols[j], validateOnly);
			return ok;
		}
		return false;
	}

	private static boolean setValueAt(SheetCellAccess access, String value, int viewRow, int viewColumn, boolean validateOnly) {
		try {
			SheetCellResolver.Cell cell = access.resolve(viewRow, viewColumn);
			if (cell == null)
				return false;
			// Field.setValue deliberately treats a read-only target as a no-op rather
			// than throwing.  A paste must not translate that no-op into a successful
			// command (or an empty Undo edit), so validate the same editability
			// predicate used by normal cell editing before the validation pass.
			if (!access.isEditable(cell))
				return false;
			if (validateOnly)
				access.validate(cell, value);
			else
				access.setValue(cell, value);
			return true;
		} catch (Exception e) {
			logger.log(Level.FINE, "Failed to paste cell value at row {0}, col {1}", new Object[] { viewRow, viewColumn });
			return false;
		}
	}
}
