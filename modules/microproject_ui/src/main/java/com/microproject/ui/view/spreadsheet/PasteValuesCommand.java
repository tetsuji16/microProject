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
 * Writes a parsed clipboard table into cells. A paste is validated first (the caller switches the field
 * context to parse-only for that pass) and applied second, inside one Undo unit.
 */
public final class PasteValuesCommand {
	private static final Logger logger = Logger.getLogger(PasteValuesCommand.class.getName());

	/** The model-side services a paste needs: the parse-only and Undo bracket around each pass. */
	public interface Host {
		/** Runs the pass with the field context in parse-only mode (nothing is changed). */
		boolean validating(java.util.function.BooleanSupplier pass);

		/** Runs the pass as the real write, as a single Undo unit. */
		boolean applying(java.util.function.BooleanSupplier pass);
	}

	private PasteValuesCommand() {
	}

	/** Pastes the table with its top-left value at the given view row and column. */
	public static boolean pasteAt(SheetCellAccess access, Host host, String[][] values, int row0, int col0) {
		return validateThenApply(host, () -> applyAt(access, values, row0, col0));
	}

	/** Pastes into the selected view rows and columns, repeating or mapping the table over them. */
	public static boolean pasteIntoSelection(SheetCellAccess access, Host host, String[][] values, int[] rows, int[] cols) {
		return validateThenApply(host, () -> applyIntoSelection(access, values, rows, cols));
	}

	private static boolean validateThenApply(Host host, java.util.function.BooleanSupplier pass) {
		if (!host.validating(pass))
			return false;
		return host.applying(pass);
	}

	static boolean applyAt(SheetCellAccess access, String[][] values, int row0, int col0) {
		boolean ok = true;
		for (int i = 0; i < values.length; i++)
			for (int j = 0; j < values[i].length; j++)
				ok &= setValueAt(access, values[i][j], row0 + i, col0 + j);
		return ok;
	}

	static boolean applyIntoSelection(SheetCellAccess access, String[][] values, int[] rows, int[] cols) {
		boolean ok = true;
		if (values.length == 1 && values[0].length == 1) {
			for (int i = 0; i < rows.length; i++)
				for (int j = 0; j < cols.length; j++)
					ok &= setValueAt(access, values[0][0], rows[i], cols[j]);
			return ok;
		}
		if (values.length == 1 && values[0].length == cols.length) {
			for (int i = 0; i < rows.length; i++)
				for (int j = 0; j < cols.length; j++)
					ok &= setValueAt(access, values[0][j], rows[i], cols[j]);
			return ok;
		}
		if (values[0].length == 1 && values.length == rows.length) {
			for (int i = 0; i < rows.length; i++)
				for (int j = 0; j < cols.length; j++)
					ok &= setValueAt(access, values[i][0], rows[i], cols[j]);
			return ok;
		}
		if (values.length == rows.length && values[0].length == cols.length) {
			for (int i = 0; i < rows.length; i++)
				for (int j = 0; j < cols.length; j++)
					ok &= setValueAt(access, values[i][j], rows[i], cols[j]);
			return ok;
		}
		return false;
	}

	private static boolean setValueAt(SheetCellAccess access, String value, int viewRow, int viewColumn) {
		try {
			SheetCellResolver.Cell cell = access.resolve(viewRow, viewColumn);
			if (cell == null)
				return false;
			// Field.setValue deliberately treats a read-only target as a no-op rather
			// than throwing.  A paste must not translate that no-op into a successful
			// command (or an empty Undo edit), so validate the same editability
			// predicate used by normal cell editing before the parse-only pass.
			if (!access.isEditable(cell))
				return false;
			access.setValue(cell, value);
			return true;
		} catch (Exception e) {
			logger.log(Level.FINE, "Failed to paste cell value at row {0}, col {1}", new Object[] { viewRow, viewColumn });
			return false;
		}
	}
}
