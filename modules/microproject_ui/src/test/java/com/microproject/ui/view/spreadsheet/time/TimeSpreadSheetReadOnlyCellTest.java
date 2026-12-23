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
package com.microproject.ui.view.spreadsheet.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.util.ArrayList;

import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.tree.AbstractLayoutCache;
import javax.swing.tree.VariableHeightLayoutCache;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.MicroProjectThemeTokens;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;

/** Issue #1125: a time-phased cell that cannot be edited follows the theme. */
class TimeSpreadSheetReadOnlyCellTest {
	private static final double MINIMUM_TEXT_CONTRAST = 4.5;
	/** The fixed fill this fix removed; it must not return. */
	private static final Color LEGACY_FIXED_READ_ONLY_BACKGROUND = new Color(0xD3D3D3);

	private boolean originalDark;

	@BeforeEach
	void captureTheme() {
		originalDark = !MicroProjectTheme.tokens().appBackground()
			.equals(MicroProjectThemeTokens.light().appBackground());
	}

	@AfterEach
	void restoreTheme() {
		if (originalDark)
			MicroProjectTheme.installDark();
		else
			MicroProjectTheme.installLight();
	}

	@Test
	void readOnlyCellStaysReadableInTheLightTheme() {
		MicroProjectTheme.installLight();

		assertReadOnlyCellIsReadable();
		assertFalse(ColorLuminance.isDark(FlatUiSupport.spreadsheetReadOnlyBackground()),
			"the light theme must not paint a dark read-only cell");
	}

	@Test
	void readOnlyCellStaysReadableInTheDarkTheme() {
		MicroProjectTheme.installDark();

		assertReadOnlyCellIsReadable();
		assertTrue(ColorLuminance.isDark(FlatUiSupport.spreadsheetReadOnlyBackground()),
			"the dark theme must not paint a light read-only cell");
	}

	@Test
	void readOnlyBackgroundFollowsTheTheme() {
		MicroProjectTheme.installLight();
		Color light = FlatUiSupport.spreadsheetReadOnlyBackground();
		MicroProjectTheme.installDark();

		assertNotEquals(light, FlatUiSupport.spreadsheetReadOnlyBackground(),
			"a read-only cell must not keep the previous theme's background");
	}

	@Test
	void selectedAndEditableCellsKeepTheRendererColours() {
		MicroProjectTheme.installLight();
		Color rendererBackground = new Color(0x123456);

		JLabel selected = cell(rendererBackground);
		TimeSpreadSheet.applyReadOnlyBackground(selected, false, true);
		assertEquals(rendererBackground, selected.getBackground());

		JLabel editable = cell(rendererBackground);
		TimeSpreadSheet.applyReadOnlyBackground(editable, true, false);
		assertEquals(rendererBackground, editable.getBackground());
	}

	/** The grid must apply the fix itself, not only the extracted helper. */
	@Test
	void theGridPaintsReadOnlyCellsWithTheThemeBackground() throws Exception {
		MicroProjectTheme.installLight();
		SwingUtilities.invokeAndWait(() -> {
			JLabel readOnly = paintedCell(false, false);
			assertEquals(FlatUiSupport.spreadsheetReadOnlyBackground(), readOnly.getBackground());
			assertNotEquals(LEGACY_FIXED_READ_ONLY_BACKGROUND, readOnly.getBackground(),
				"the fixed light grey fill is the bug this test guards");

			Color rendererBackground = new Color(0x123456);
			assertEquals(rendererBackground, paintedCell(false, true).getBackground(),
				"a selected read-only cell keeps the selection colours");
			assertEquals(rendererBackground, paintedCell(true, false).getBackground(),
				"an editable cell keeps the renderer colours");
		});
	}

	@Test
	void usageTimeScalePreservesSubclassEventsWithoutRetainingTheBuiltInDataModel() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new com.microproject.undo.DataFactoryUndoController();
			var pool = com.microproject.model.resource.ResourcePool.createRourcePool("usage-scale-test", undo);
			var project = com.microproject.model.task.Project.createProject(pool, undo);
			long start = java.time.Instant.parse("2025-01-06T08:00:00Z").toEpochMilli();
			project.setStart(start);
			project.setEnd(start + 30L * 24 * 60 * 60 * 1000);
			var coord = new com.microproject.ui.view.timescale.CoordinatesConverter(project);
			var sheet = new TimeSpreadSheet(project);
			var builtIn = new TimeSpreadSheetModel(null, new ArrayList<>(), null, null);
			builtIn.setCoord(coord);
			assertEquals(0, coord.getTimeScaleListeners().length);
			var model = new StubTimeModel(false);
			sheet.setModel(model);
			var columns = new TimeSpreadSheetColumnModel(sheet);
			sheet.setColumnModel(columns);
			sheet.setCoord(coord);
			sheet.setCoord(coord);
			assertEquals(2, coord.getTimeScaleListeners().length);
			assertTrue(coord.canZoomOut());
			coord.zoomOut();
			assertTrue(columns.getColumnCount() > 0, "zoom should materialize the usage date columns");
			assertEquals(1, model.scaleChanges);
			var next = new com.microproject.ui.view.timescale.CoordinatesConverter(project);
			sheet.setCoord(next);
			assertEquals(0, coord.getTimeScaleListeners().length);
			next.zoomOut();
			assertEquals(2, model.scaleChanges);
			// A table model and a column model can be rebound through JTable independently.
			columns.setCoord(coord);
			sheet.setModel(new StubTimeModel(false));
			assertEquals(0, next.getTimeScaleListeners().length, "removed model still receives zooms");
			next.zoomOut();
			assertEquals(2, model.scaleChanges);
			sheet.setColumnModel(new TimeSpreadSheetColumnModel(sheet));
			assertEquals(0, coord.getTimeScaleListeners().length, "removed columns still receive zooms");
			sheet.setModel(model);
			sheet.setColumnModel(columns);
			// A → B → A: reinstalling a previously bound view must resume its own source.
			assertEquals(1, next.getTimeScaleListeners().length);
			assertEquals(1, coord.getTimeScaleListeners().length);
			next.zoomOut();
			assertEquals(3, model.scaleChanges);
			sheet.setCoord(next);
			columns.setCoord(coord);
			assertEquals(1, next.getTimeScaleListeners().length);
			assertEquals(1, coord.getTimeScaleListeners().length);
			sheet.cleanUp();
			sheet.cleanUp();
			assertEquals(0, next.getTimeScaleListeners().length);
			assertEquals(0, coord.getTimeScaleListeners().length);
			assertEquals(next, model.getCoord(), "cleanup must not inject a null coordinate into a subclass");
			next.zoomOut();
			assertEquals(3, model.scaleChanges);

			class ExternalColumns extends javax.swing.table.DefaultTableColumnModel
					implements com.microproject.timescale.TimeScaleListener {
				@Override public void timeScaleChanged(com.microproject.timescale.TimeScaleEvent event) {}
			}
			var external = new ExternalColumns();
			next.addTimeScaleListener(external);
			sheet.setColumnModel(external);
			sheet.setColumnModel(new javax.swing.table.DefaultTableColumnModel());
			assertEquals(0, next.getTimeScaleListeners().length,
				"external columns registered on the data-model source must detach on replacement");
		});
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = { false, true })
	void retiredExternalColumnsLeaveEveryInstalledModelConverter(boolean replaceColumns) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new com.microproject.undo.DataFactoryUndoController();
			var project = com.microproject.model.task.Project.createProject(
				com.microproject.model.resource.ResourcePool.createRourcePool("external-columns", undo), undo);
			var first = new com.microproject.ui.view.timescale.CoordinatesConverter(project);
			var second = new com.microproject.ui.view.timescale.CoordinatesConverter(project);
			var sheet = new TimeSpreadSheet(project);
			var a = new StubTimeModel(false);
			a.setCoord(first);
			sheet.setModel(a);
			class ExternalColumns extends javax.swing.table.DefaultTableColumnModel
					implements com.microproject.timescale.TimeScaleListener {
				int calls;
				@Override public void timeScaleChanged(com.microproject.timescale.TimeScaleEvent event) { calls++; }
			}
			var columns = new ExternalColumns();
			var unrelated = new ExternalColumns();
			first.addTimeScaleListener(columns);
			first.addTimeScaleListener(unrelated);
			sheet.setColumnModel(columns);

			var b = new StubTimeModel(false);
			b.setCoord(second);
			sheet.setModel(b);
			first.zoomOut();
			assertEquals(1, columns.calls, "still-installed columns receive their original scale event");
			second.addTimeScaleListener(columns);
			b.setCoord(first); // extension rebinds its own model before the next JTable call
			sheet.setModel(new StubTimeModel(false));
			if (replaceColumns) sheet.setColumnModel(new javax.swing.table.DefaultTableColumnModel());
			sheet.cleanUp();
			sheet.cleanUp();

			first.zoomOut();
			second.zoomOut();
			assertEquals(2, unrelated.calls, "other listeners stay attached");
			assertEquals(1, columns.calls, "retired columns must not receive another event");
			assertEquals(1, first.getTimeScaleListeners().length);
			assertEquals(0, second.getTimeScaleListeners().length);
		});
	}

	private static void assertReadOnlyCellIsReadable() {
		JLabel cell = cell(FlatUiSupport.spreadsheetBodyBackground());
		// CellUtility paints spreadsheetReadOnlyForeground() on a read-only cell,
		// so this is the text colour a user actually reads on this background.
		cell.setForeground(FlatUiSupport.spreadsheetReadOnlyForeground());

		TimeSpreadSheet.applyReadOnlyBackground(cell, false, false);

		assertEquals(FlatUiSupport.spreadsheetReadOnlyBackground(), cell.getBackground());
		assertNotEquals(LEGACY_FIXED_READ_ONLY_BACKGROUND, cell.getBackground(),
			"the read-only background must come from the theme");
		double contrast = contrast(cell.getForeground(), cell.getBackground());
		assertTrue(contrast >= MINIMUM_TEXT_CONTRAST,
			"text contrast on a read-only cell was " + contrast);
	}

	private static JLabel paintedCell(boolean editable, boolean selected) {
		TimeSpreadSheet sheet = new TimeSpreadSheet(null);
		sheet.setModel(new StubTimeModel(editable));
		sheet.getColumnModel().addColumn(new TableColumn(0));
		sheet.setCellSelectionEnabled(true);
		if (selected)
			sheet.changeSelection(0, 0, false, false);
		Color rendererBackground = new Color(0x123456);
		TableCellRenderer renderer = (table, value, isSelected, hasFocus, row, column) -> cell(rendererBackground);
		return (JLabel) sheet.prepareRenderer(renderer, 0, 0);
	}

	private static final class StubTimeModel extends TimeSpreadSheetModel {
		private static final long serialVersionUID = 1L;

		@Override
		public void setCoord(com.microproject.ui.view.timescale.CoordinatesConverter coord) {
			super.setCoord(java.util.Objects.requireNonNull(coord, "extension expects a real coordinate"));
		}

		private int scaleChanges;
		@Override
		public void timeScaleChanged(com.microproject.timescale.TimeScaleEvent event) {
			scaleChanges++;
		}

		private final boolean editable;
		private final AbstractLayoutCache layout = new VariableHeightLayoutCache();

		StubTimeModel(boolean editable) {
			super(null, new ArrayList<>(), null, null);
			this.editable = editable;
		}

		/** Outline.setModel needs a layout; the stub has no node model cache. */
		@Override
		public AbstractLayoutCache getLayout() {
			return layout;
		}

		@Override
		public int getRowCount() {
			return 1;
		}

		@Override
		public Object getValueAt(int row, int column) {
			return "8h";
		}

		@Override
		public boolean isCellEditable(int row, int column) {
			return editable;
		}
	}

	private static JLabel cell(Color background) {
		JLabel cell = new JLabel("8h");
		cell.setOpaque(true);
		cell.setBackground(background);
		return cell;
	}

	private static double contrast(Color first, Color second) {
		double a = ColorLuminance.relativeLuminance(first);
		double b = ColorLuminance.relativeLuminance(second);
		return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
	}
}
