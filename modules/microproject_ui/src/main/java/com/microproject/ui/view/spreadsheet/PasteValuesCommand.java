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
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Writes a parsed clipboard table into cells. Every target cell is resolved to its task and field once, before
 * any write (so an earlier write that hides or re-sorts rows cannot redirect a later one, #2057). The paste is
 * validated first, through {@link SheetCellAccess#validate} (parse and range checks only, so that pass cannot
 * change anything), and applied second, inside one Undo unit, to the same resolved targets.
 */
public final class PasteValuesCommand {
	private static final Logger logger = Logger.getLogger(PasteValuesCommand.class.getName());

	/** The model-side service a paste needs: the rounding and Undo bracket around the real write. */
	public interface Host {
		/** Runs the pass as the real write, as a single Undo unit. */
		boolean applying(java.util.function.BooleanSupplier pass);
	}

	/** One value aimed at one view cell, before it is resolved. */
	private record Aim(String value, int viewRow, int viewColumn) { }

	/** One value aimed at one resolved cell. */
	private record Target(SheetCellResolver.Cell cell, String value) { }

	private PasteValuesCommand() {
	}

	/** Pastes the table with its top-left value at the given view row and column. */
	public static boolean pasteAt(SheetCellAccess access, Host host, String[][] values, int row0, int col0) {
		if (!isRectangle(values)) return false;
		List<Aim> aims = new ArrayList<>();
		for (int i = 0; i < values.length; i++)
			for (int j = 0; j < values[i].length; j++)
				aims.add(new Aim(values[i][j], row0 + i, col0 + j));
		return pasteAims(access, host, aims);
	}

	/** Pastes into the selected view rows and columns, repeating or mapping the table over them. */
	public static boolean pasteIntoSelection(SheetCellAccess access, Host host, String[][] values, int[] rows, int[] cols) {
		if (!isRectangle(values)) return false;
		List<Aim> aims = selectionAims(values, rows, cols);
		return aims != null && pasteAims(access, host, aims);
	}

	/** Missing cells are not blank cells: retain an explicit trailing empty value, but reject a ragged row. */
	private static boolean isRectangle(String[][] values) {
		if (values == null || values.length == 0 || values[0] == null || values[0].length == 0)
			return false;
		for (String[] row : values)
			if (row == null || row.length != values[0].length) return false;
		return true;
	}

	/** Maps the table onto the selection, or returns null when the table does not fit it. */
	private static List<Aim> selectionAims(String[][] values, int[] rows, int[] cols) {
		boolean single = values.length == 1 && values[0].length == 1;
		boolean oneRow = values.length == 1 && values[0].length == cols.length;
		boolean oneColumn = values[0].length == 1 && values.length == rows.length;
		boolean whole = values.length == rows.length && values[0].length == cols.length;
		if (!single && !oneRow && !oneColumn && !whole)
			return null;
		List<Aim> aims = new ArrayList<>();
		for (int i = 0; i < rows.length; i++)
			for (int j = 0; j < cols.length; j++) {
				String value = single ? values[0][0] : oneRow ? values[0][j] : oneColumn ? values[i][0] : values[i][j];
				aims.add(new Aim(value, rows[i], cols[j]));
			}
		return aims;
	}

	private static boolean pasteAims(SheetCellAccess access, Host host, List<Aim> aims) {
		List<Target> targets = resolve(access, aims);
		if (targets == null || !pass(access, targets, true))
			return false;
		return host.applying(() -> pass(access, targets, false));
	}

	/** Resolves every aim to its task and field before the first write; null when any cell cannot take a paste. */
	private static List<Target> resolve(SheetCellAccess access, List<Aim> aims) {
		List<Target> targets = new ArrayList<>();
		boolean ok = true;
		for (Aim aim : aims) {
			try {
				SheetCellResolver.Cell cell = access.resolve(aim.viewRow(), aim.viewColumn());
				// Field.setValue deliberately treats a read-only target as a no-op rather
				// than throwing.  A paste must not translate that no-op into a successful
				// command (or an empty Undo edit), so check the same editability
				// predicate used by normal cell editing, here, before any write.
				if (cell == null || !access.isEditable(cell))
					ok = false;
				else
					targets.add(new Target(cell, aim.value()));
			} catch (Exception e) {
				logger.log(Level.FINE, "Failed to resolve paste cell at row {0}, col {1}",
					new Object[] { aim.viewRow(), aim.viewColumn() });
				ok = false;
			}
		}
		return ok ? targets : null;
	}

	/** Validates (never writes) or writes every resolved target; every target is tried, as the failure may be any. */
	private static boolean pass(SheetCellAccess access, List<Target> targets, boolean validateOnly) {
		boolean ok = true;
		for (Target target : targets) {
			try {
				if (validateOnly)
					access.validate(target.cell(), target.value());
				else
					access.setValue(target.cell(), target.value());
			} catch (Exception e) {
				logger.log(Level.FINE, "Failed to paste cell value at row {0}, col {1}",
					new Object[] { target.cell().viewRow(), target.cell().viewColumn() });
				ok = false;
			}
		}
		return ok;
	}
}
