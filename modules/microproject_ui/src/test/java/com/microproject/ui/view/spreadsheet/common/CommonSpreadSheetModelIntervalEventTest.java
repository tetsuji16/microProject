/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.model.cache.CacheInterval;
import com.microproject.ui.view.model.event.CacheEvent;

/** A cache event with several intervals reaches table listeners in an order that keeps each interval's rows valid (#2736). */
class CommonSpreadSheetModelIntervalEventTest {

	@Test
	void removalsFireFromTheBottomUpAndMergeAdjacentIntervals() {
		List<String> fired = new ArrayList<>();
		CommonSpreadSheetModel.fireIntervalEvents(CacheEvent.NODES_REMOVED,
			List.of(new CacheInterval(0, 1), new CacheInterval(9, 12), new CacheInterval(2, 3), new CacheInterval(5, 7)),
			(type, start, end) -> fired.add(start + ".." + end));
		assertEquals(List.of("9..12", "5..7", "0..3"), fired);
	}

	@Test
	void insertionsAndUpdatesFireFromTheTopDown() {
		for (int type : new int[] { CacheEvent.NODES_INSERTED, CacheEvent.NODES_CHANGED }) {
			List<String> fired = new ArrayList<>();
			CommonSpreadSheetModel.fireIntervalEvents(type,
				List.of(new CacheInterval(6, 8), new CacheInterval(0, 2), new CacheInterval(3, 3)),
				(eventType, start, end) -> fired.add(start + ".." + end));
			assertEquals(List.of("0..3", "6..8"), fired, "event type " + type);
		}
	}

	/**
	 * The row header is a JTable with a height per row.  Removing two separate blocks must drop
	 * exactly the rows of those blocks, and a block below the first must not point past the end.
	 */
	@Test
	void removingSeparateBlocksKeepsPerRowHeightsOfTheRemainingRows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			int rows = 20;
			RowsModel model = new RowsModel(rows);
			JTable header = new JTable(model);
			for (int row = 0; row < rows; row++) header.setRowHeight(row, 10 + row);
			List<Integer> remaining = new ArrayList<>();
			for (int row = 0; row < rows; row++) if (row != 0 && (row < 2 || row > 3) && (row < 12 || row > 19)) remaining.add(row);
			// The second block ends on the last row: fired top-down it would point past the end.
			model.rows = remaining.size();
			CommonSpreadSheetModel.fireIntervalEvents(CacheEvent.NODES_REMOVED,
				List.of(new CacheInterval(0, 0), new CacheInterval(2, 3), new CacheInterval(12, 19)),
				(type, start, end) -> model.fireTableRowsDeleted(start, end));
			assertEquals(remaining.size(), header.getRowCount());
			for (int row = 0; row < remaining.size(); row++)
				assertEquals(10 + remaining.get(row), header.getRowHeight(row), "height of row " + row);
		});
	}

	private static final class RowsModel extends AbstractTableModel {
		private static final long serialVersionUID = 1L;
		int rows;

		RowsModel(int rows) {
			this.rows = rows;
		}

		@Override public int getRowCount() { return rows; }
		@Override public int getColumnCount() { return 1; }
		@Override public Object getValueAt(int row, int column) { return row; }
	}
}
