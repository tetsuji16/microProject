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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.microproject.field.Field;

/**
 * Replace mode of the find dialog: replaces the search text in the text cells of one field. Cells that are
 * read-only or not text are left alone. The replacements are one Undo step, and a cell the model refuses
 * takes back the whole run (#3389).
 */
public final class ReplaceCellsCommand {
	/** What the command asks of the search context and the sheet beyond cell access. */
	public interface Host {
		/** True when the cell's task matches the current search and the sheet lets the cell be edited. */
		boolean accepts(SheetCellResolver.Cell cell);
	}

	private ReplaceCellsCommand() {
	}

	/** One cell chosen for replacement, with the text it will be given. */
	private record Replacement(SheetCellResolver.Cell cell, String updated) { }

	/**
	 * Replaces in view rows {@code firstRow..lastRow}; returns the number of cells changed. Every cell to
	 * change is resolved to its task, and its new text computed, before the first write: a replaced value
	 * can move or hide its row, so scanning row indexes while writing would skip some tasks and replace
	 * others twice (#2059).
	 */
	public static int execute(SheetCellAccess access, Host host, Field field, int firstRow, int lastRow, int rowCount,
			String search, String replacement, boolean caseSensitive) {
		List<Replacement> targets = new ArrayList<>();
		for (int row = Math.max(firstRow, 0); row <= lastRow && row < rowCount; row++) {
			SheetCellResolver.Cell cell = access.resolve(row, field);
			if (cell == null || !host.accepts(cell))
				continue;
			if (!(access.getValue(cell) instanceof String current))
				continue;
			String updated = replaceText(current, search, replacement, caseSensitive);
			if (!updated.equals(current))
				targets.add(new Replacement(cell, updated));
		}
		if (targets.isEmpty())
			return 0;
		int[] replaced = { 0 };
		boolean applied = access.applyAllOrNothing(() -> {
			for (Replacement target : targets) {
				if (!access.setValueReportingErrors(target.cell(), target.updated()))
					return false;
				replaced[0]++;
			}
			return true;
		});
		return applied ? replaced[0] : 0;
	}

	public static String replaceText(String text, String search, String replacement, boolean caseSensitive) {
		Pattern pattern = Pattern.compile(Pattern.quote(search),
			caseSensitive ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
		return pattern.matcher(text).replaceAll(Matcher.quoteReplacement(replacement));
	}
}
