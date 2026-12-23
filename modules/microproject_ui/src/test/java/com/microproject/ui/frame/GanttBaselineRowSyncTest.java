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
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.ReversibleModelChange;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.views.GanttView;

/** The task table and the chart keep the same rows while baselines change (#2984). */
class GanttBaselineRowSyncTest {
	@Test
	void rowsStayAlignedThroughSaveClearUndoRedoAndVisibility() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("A", "B", "C")) {
			GanttView view = fx.frame.getGanttView();
			HeadlessDocumentFixture.onEdt(() -> {
				assertRows(view, 19, "no baseline");
				fx.project.saveCurrentToSnapshot(Snapshottable.BASELINE, true, null);
				assertRows(view, 19, "first baseline");
				ReversibleModelChange save = fx.project.saveCurrentToSnapshot(Snapshottable.BASELINE_10, true, null);
				assertRows(view, 23, "second baseline");
				save.undo();
				assertRows(view, 19, "undo save");
				save.redo();
				assertRows(view, 23, "redo save");

				// Clearing one task's baseline leaves the number saved on the others.
				fx.project.clearSnapshot(Snapshottable.BASELINE_10, false, java.util.List.of(fx.task(0)));
				assertRows(view, 23, "partial clear");
				ReversibleModelChange clear = fx.project.clearSnapshot(Snapshottable.BASELINE_10, true, null);
				assertRows(view, 19, "clear");
				clear.undo();
				assertRows(view, 23, "undo clear");

				SpreadSheet sheet = view.getSpreadSheet();
				sheet.setRowHeight(1, 50);
				view.getGantt().getRowHeights().setRowHeight(1, 50);
				view.setBaselineVisible(false);
				assertHeights(view, 0, 19);
				assertHeights(view, 1, 50);
				fx.project.saveCurrentToSnapshot(Snapshottable.BASELINE_1, true, null);
				assertHeights(view, 0, 19);
				view.setBaselineVisible(true);
				assertHeights(view, 0, 27);
				assertHeights(view, 1, 50);
				assertHeights(view, 2, 27);
			});
		}
	}

	private static void assertRows(GanttView view, int height, String step) {
		for (int row = 0; row < 3; row++) {
			assertEquals(height, view.getSpreadSheet().getRowHeight(row), step);
			assertHeights(view, row, height);
		}
	}

	private static void assertHeights(GanttView view, int row, int height) {
		SpreadSheet sheet = view.getSpreadSheet();
		assertEquals(height, sheet.getRowHeight(row), "table row " + row);
		assertEquals(height, sheet.getRowHeader().getRowHeight(row), "row header " + row);
		assertEquals(height, view.getGantt().getRowHeights().heightOf(row), "chart row " + row);
		assertEquals(sheet.getCellRect(row, 0, true).y, view.getGantt().getRowHeights().yOf(row), "row position " + row);
	}
}
