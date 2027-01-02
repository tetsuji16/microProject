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
import java.util.Arrays;
import java.util.List;

/** Edit &gt; Fill of a selected block, as in Microsoft Project's Fill menu. */
public final class FillCommand {
	/** Direction of an Edit &gt; Fill command. */
	public enum FillDirection { DOWN, UP, LEFT, RIGHT }

	/** One cell copy of a fill: the value at {@code sourceRow/sourceColumn} goes to {@code targetRow/targetColumn}. */
	public record FillStep(int sourceRow, int sourceColumn, int targetRow, int targetColumn) { }

	private FillCommand() {
	}

	/**
	 * Plans a fill of the selected block. Down and Right copy the first selected row or column into
	 * the rest; Up and Left copy the last. Fewer than two rows (columns for Left/Right) plan nothing.
	 */
	public static List<FillStep> plan(int[] selectedRows, int[] selectedColumns, FillDirection direction) {
		int[] rows = selectedRows.clone();
		int[] columns = selectedColumns.clone();
		Arrays.sort(rows);
		Arrays.sort(columns);
		List<FillStep> steps = new ArrayList<>();
		boolean vertical = direction == FillDirection.DOWN || direction == FillDirection.UP;
		int[] along = vertical ? rows : columns;
		int[] across = vertical ? columns : rows;
		if (along.length < 2)
			return steps;
		boolean fromFirst = direction == FillDirection.DOWN || direction == FillDirection.RIGHT;
		int source = fromFirst ? along[0] : along[along.length - 1];
		for (int other : across) {
			for (int target : along) {
				if (target == source)
					continue;
				steps.add(vertical ? new FillStep(source, other, target, other) : new FillStep(other, source, other, target));
			}
		}
		return steps;
	}

	/** One resolved copy of a fill: the source value read before any write, and the target to write it to. */
	private record Resolved(SheetCellResolver.Cell target, Object targetObject, Object value) { }

	/** A finish is judged against the actual start, so a finish filled left of its start is written right after it. */
	private static void writeActualStartsFirst(List<Resolved> resolved) {
		for (Resolved finish : List.copyOf(resolved)) {
			if (!isField(finish, "Field.actualFinish")) continue;
			for (int later = resolved.indexOf(finish) + 1; later < resolved.size(); later++) {
				Resolved start = resolved.get(later);
				if (start.target().node() == finish.target().node() && isField(start, "Field.actualStart")) {
					resolved.remove(finish);
					resolved.add(later, finish);
					break;
				}
			}
		}
	}

	private static boolean isField(Resolved step, String id) {
		return step.target().field() != null && id.equals(step.target().field().getId());
	}

	/**
	 * Fills the block in {@code direction}, skipping cells that cannot be resolved or are not editable.
	 * Every source value and target is resolved before the first write: a written value can hide or re-sort
	 * rows, so a row read later may show a different task (#1898). Returns the number of cells written.
	 */
	public static int execute(SheetCellAccess access, int[] selectedRows, int[] selectedColumns, FillDirection direction) {
		List<Resolved> resolved = new ArrayList<>();
		for (FillStep step : plan(selectedRows, selectedColumns, direction)) {
			SheetCellResolver.Cell source = access.resolve(step.sourceRow(), step.sourceColumn());
			SheetCellResolver.Cell target = access.resolve(step.targetRow(), step.targetColumn());
			if (source != null && target != null && access.isEditable(target))
				resolved.add(new Resolved(target, target.node() == null ? null : target.node().getImpl(),
					access.getValue(source)));
		}
		if (resolved.isEmpty())
			return 0;
		writeActualStartsFirst(resolved);
		return access.applyFillBatch(resolved.stream().map(Resolved::target).toList(), () -> {
			int written = 0;
			for (Resolved step : resolved) {
				if (access.setFillValue(step.target(), step.targetObject(), step.value()))
					written++;
			}
			return written;
		});
	}
}
