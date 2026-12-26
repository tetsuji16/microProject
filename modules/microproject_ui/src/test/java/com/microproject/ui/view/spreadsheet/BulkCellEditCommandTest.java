/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.ui.view.spreadsheet.FillCommand.FillDirection;

/** Runs the bulk cell edit commands against an in-memory sheet: no table, model or GUI. */
class BulkCellEditCommandTest {
	/** Cells are identified by view row and column; modelRow/modelColumn carry the same numbers. */
	private static final class FakeSheet implements SheetCellAccess {
		final Map<String, Object> values = new HashMap<>();
		final Set<String> readOnly = new HashSet<>();
		final Set<String> rejecting = new HashSet<>();
		final List<String> writes = new ArrayList<>();
		final List<String> validated = new ArrayList<>();
		Exception lastError;
		int allOrNothingSteps;
		int rows = 10;
		int columns = 5;

		static String key(int row, int column) {
			return row + "," + column;
		}

		FakeSheet put(int row, int column, Object value) {
			values.put(key(row, column), value);
			return this;
		}

		@Override
		public SheetCellResolver.Cell resolve(int viewRow, int viewColumn) {
			if (viewRow < 0 || viewRow >= rows || viewColumn < 0 || viewColumn >= columns)
				return null;
			return new SheetCellResolver.Cell(null, null, viewRow, viewColumn, viewRow, viewColumn);
		}

		@Override
		public SheetCellResolver.Cell resolve(int viewRow, Field field) {
			return resolve(viewRow, 1);
		}

		@Override
		public boolean isEditable(SheetCellResolver.Cell cell) {
			return !readOnly.contains(key(cell.viewRow(), cell.viewColumn()));
		}

		@Override
		public Object getValue(SheetCellResolver.Cell cell) {
			return values.get(key(cell.viewRow(), cell.viewColumn()));
		}

		@Override
		public boolean setValueReportingErrors(SheetCellResolver.Cell cell, Object value) {
			String key = key(cell.viewRow(), cell.viewColumn());
			if (rejecting.contains(key)) {
				lastError = new IllegalArgumentException("rejected");
				return false;
			}
			values.put(key, value);
			writes.add(key);
			return true;
		}

		@Override
		public Exception takeWriteError() {
			Exception error = lastError;
			lastError = null;
			return error;
		}

		@Override
		public boolean applyAllOrNothing(BooleanSupplier changes) {
			allOrNothingSteps++;
			Map<String, Object> before = new HashMap<>(values);
			if (changes.getAsBoolean())
				return true;
			values.clear();
			values.putAll(before);
			return false;
		}

		@Override
		public boolean setFillValue(SheetCellResolver.Cell cell, Object targetObject, Object value) {
			if (rejecting.contains(key(cell.viewRow(), cell.viewColumn())) || Objects.equals(getValue(cell), value))
				return false;
			setValueReportingErrors(cell, value);
			return true;
		}

		@Override
		public void validate(SheetCellResolver.Cell cell, Object value) {
			validated.add(key(cell.viewRow(), cell.viewColumn()));
			if (rejecting.contains(key(cell.viewRow(), cell.viewColumn())))
				throw new IllegalArgumentException("rejected");
		}

		@Override
		public void setValue(SheetCellResolver.Cell cell, Object value) {
			if (rejecting.contains(key(cell.viewRow(), cell.viewColumn())))
				throw new IllegalArgumentException("rejected");
			setValueReportingErrors(cell, value);
		}
	}

	@Test
	void fillCopiesTheSourceIntoEditableTargetsOnly() {
		FakeSheet sheet = new FakeSheet().put(2, 1, "src");
		sheet.readOnly.add(FakeSheet.key(3, 1));
		int written = FillCommand.execute(sheet, new int[] {2, 3, 4}, new int[] {1}, FillDirection.DOWN);
		assertEquals(1, written);
		assertEquals("src", sheet.values.get("4,1"));
		assertFalse(sheet.values.containsKey("3,1"));
	}

	@Test
	void fillIgnoresCellsOutsideTheSheet() {
		FakeSheet sheet = new FakeSheet().put(8, 0, "x");
		assertEquals(1, FillCommand.execute(sheet, new int[] {8, 9, 10}, new int[] {0}, FillDirection.DOWN));
	}

	@Test
	void fillCountsOnlyActualSuccessfulWrites() {
		FakeSheet sheet = new FakeSheet().put(0, 1, "source").put(1, 1, "source").put(2, 1, "rejected");
		sheet.rejecting.add("2,1");
		assertEquals(1, FillCommand.execute(sheet, new int[] {0, 1, 2, 3}, new int[] {1}, FillDirection.DOWN));
		assertEquals(List.of("3,1"), sheet.writes);
		assertEquals("rejected", sheet.values.get("2,1"));
	}

	private static final class FakeClearHost implements ClearCellsCommand.Host {
		final FakeSheet sheet;
		final Set<String> unclearable = new HashSet<>();
		final Set<String> refusing = new HashSet<>();
		boolean lockGranted = true;
		final List<String> cleared = new ArrayList<>();

		FakeClearHost(FakeSheet sheet) {
			this.sheet = sheet;
		}

		@Override
		public boolean isRealRow(SheetCellResolver.Cell cell) {
			return cell.viewRow() != 9;
		}

		@Override
		public boolean hasValue(SheetCellResolver.Cell cell) {
			Object value = sheet.getValue(cell);
			return value != null && !"".equals(value);
		}

		@Override
		public List<SheetCellResolver.Cell> filterClearable(List<SheetCellResolver.Cell> cells) {
			return cells.stream().filter(c -> !unclearable.contains(FakeSheet.key(c.viewRow(), c.viewColumn()))).toList();
		}

		@Override
		public boolean lock(List<SheetCellResolver.Cell> cells) {
			return lockGranted;
		}

		@Override
		public boolean clear(SheetCellResolver.Cell cell) {
			String key = FakeSheet.key(cell.viewRow(), cell.viewColumn());
			if (refusing.contains(key))
				return false;
			cleared.add(key);
			sheet.values.remove(key);
			return true;
		}
	}

	@Test
	void clearSkipsReadOnlyEmptyBlankRowAndUnclearableCellsInOneUndoUnit() {
		FakeSheet sheet = new FakeSheet().put(0, 1, "a").put(1, 1, "b").put(2, 1, "").put(3, 1, "c").put(4, 1, "d").put(9, 1, "blank");
		sheet.readOnly.add("1,1");
		FakeClearHost host = new FakeClearHost(sheet);
		host.unclearable.add("4,1");
		assertTrue(ClearCellsCommand.execute(sheet, host, new int[] {0, 1, 2, 3, 4, 9}, new int[] {1}));
		assertEquals(List.of("0,1", "3,1"), host.cleared);
		assertEquals(1, sheet.allOrNothingSteps);
	}

	@Test
	void clearTakesBackEveryCellWhenOneIsRefused() {
		FakeSheet sheet = new FakeSheet().put(0, 1, "a").put(1, 1, "b").put(2, 1, "c");
		FakeClearHost host = new FakeClearHost(sheet);
		host.refusing.add("1,1");
		assertFalse(ClearCellsCommand.execute(sheet, host, new int[] {0, 1, 2}, new int[] {1}));
		assertEquals("a", sheet.values.get("0,1"));
		assertEquals("b", sheet.values.get("1,1"));
		assertEquals("c", sheet.values.get("2,1"));
		assertEquals(1, sheet.allOrNothingSteps);
	}

	@Test
	void clearDoesNothingWhenNothingQualifiesOrTheLockIsRefused() {
		FakeSheet sheet = new FakeSheet().put(0, 1, "a");
		FakeClearHost host = new FakeClearHost(sheet);
		assertFalse(ClearCellsCommand.execute(sheet, host, new int[] {5}, new int[] {1}));
		assertFalse(ClearCellsCommand.execute(sheet, host, new int[] {}, new int[] {1}));
		host.lockGranted = false;
		assertFalse(ClearCellsCommand.execute(sheet, host, new int[] {0}, new int[] {1}));
		assertEquals(0, sheet.allOrNothingSteps);
		assertEquals("a", sheet.values.get("0,1"));
	}

	@Test
	void replaceChangesOnlyMatchingEditableTextCellsAndCountsThem() {
		FakeSheet sheet = new FakeSheet().put(0, 1, "a b A").put(1, 1, "none").put(2, 1, 5).put(3, 1, "a");
		sheet.readOnly.add("3,1");
		int replaced = ReplaceCellsCommand.execute(sheet, new ReplaceCellsCommand.Host() {
			@Override
			public boolean accepts(SheetCellResolver.Cell cell) {
				return sheet.isEditable(cell);
			}
		}, null, 0, 3, 4, "a", "X", false);
		assertEquals(1, replaced);
		assertEquals("X b X", sheet.values.get("0,1"));
		assertEquals("a", sheet.values.get("3,1"));
		assertEquals(1, sheet.allOrNothingSteps);
	}

	@Test
	void replaceTakesBackEverythingWhenACellIsRefused() {
		FakeSheet sheet = new FakeSheet().put(0, 1, "a").put(1, 1, "a");
		sheet.rejecting.add("1,1");
		int replaced = ReplaceCellsCommand.execute(sheet, new ReplaceCellsCommand.Host() {
			@Override
			public boolean accepts(SheetCellResolver.Cell cell) {
				return true;
			}
		}, null, 0, 1, 2, "a", "b", true);
		assertEquals(0, replaced);
		assertEquals("a", sheet.values.get("0,1"));
		assertEquals("a", sheet.values.get("1,1"));
		assertEquals(List.of("0,1"), sheet.writes);
		assertEquals(1, sheet.allOrNothingSteps);
	}

	private static final class FakePasteHost implements PasteValuesCommand.Host {
		final List<String> phases = new ArrayList<>();

		@Override
		public boolean applying(BooleanSupplier pass) {
			phases.add("apply");
			return pass.getAsBoolean();
		}
	}

	@Test
	void pasteAtWritesTheTableFromTheTopLeftCell() {
		FakeSheet sheet = new FakeSheet();
		FakePasteHost host = new FakePasteHost();
		assertTrue(PasteValuesCommand.pasteAt(sheet, host, new String[][] {{"a", "b"}, {"c", "d"}}, 1, 1));
		assertEquals("d", sheet.values.get("2,2"));
		assertEquals("a", sheet.values.get("1,1"));
		assertEquals(List.of("apply"), host.phases);
		assertEquals(List.of("1,1", "1,2", "2,1", "2,2"), sheet.validated);
	}

	@Test
	void aRejectedValueStopsThePasteBeforeTheApplyPass() {
		FakeSheet sheet = new FakeSheet();
		sheet.rejecting.add("1,2");
		FakePasteHost host = new FakePasteHost();
		assertFalse(PasteValuesCommand.pasteAt(sheet, host, new String[][] {{"a", "b"}}, 1, 1));
		assertEquals(List.of(), host.phases);
		assertEquals(List.of("1,1", "1,2"), sheet.validated);
		assertEquals(List.of(), sheet.writes, "a rejected validation pass must not write anything");
	}

	@Test
	void aReadOnlyTargetFailsThePasteInsteadOfBeingIgnored() {
		FakeSheet sheet = new FakeSheet();
		sheet.readOnly.add("1,1");
		assertFalse(PasteValuesCommand.pasteAt(sheet, new FakePasteHost(), new String[][] {{"a"}}, 1, 1));
	}

	@Test
	void pasteIntoSelectionRepeatsASingleValueAndMapsMatchingShapes() {
		FakeSheet sheet = new FakeSheet();
		assertTrue(PasteValuesCommand.pasteIntoSelection(sheet, new FakePasteHost(), new String[][] {{"v"}}, new int[] {0, 1}, new int[] {1, 2}));
		assertEquals("v", sheet.values.get("1,2"));
		assertTrue(PasteValuesCommand.pasteIntoSelection(sheet, new FakePasteHost(), new String[][] {{"p"}, {"q"}}, new int[] {0, 1}, new int[] {1, 2}));
		assertEquals("q", sheet.values.get("1,2"));
		assertEquals("p", sheet.values.get("0,1"));
		assertFalse(PasteValuesCommand.pasteIntoSelection(sheet, new FakePasteHost(), new String[][] {{"x", "y", "z"}}, new int[] {0}, new int[] {1, 2}));
	}
}
