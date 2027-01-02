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
package com.microproject.ui.view.spreadsheet.renderer;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Insets;

import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.border.AbstractBorder;
import javax.swing.border.Border;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.view.configuration.CellFormat;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.style.CellStyleRendering;


/**
 *
 */
public class CellUtility {
	public static void setAppearance(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column, JComponent component){
		setAppearance(table, isSelected, hasFocus, row, column, component);
	}

	/** Renderers and editors share this, so the content stays put whichever border a cell gets (#3135). */
	static void setAppearance(JTable table, boolean isSelected, boolean hasFocus,
			int row, int column, JComponent component) {
		CommonSpreadSheetModel model = (CommonSpreadSheetModel) table.getModel();
		GraphicNode node = model.getNode(row);
		CellFormat cellFormat=model.getCellProperties(node);
		boolean editingThisCell = table.isEditing() && table.getEditingRow() == row && table.getEditingColumn() == column;
		boolean activeCell = isActiveCell(table, row, column, hasFocus);
		Color foreground=CellStyleRendering.foreground(cellFormat);
		Color background=CellStyleRendering.background(cellFormat);
		Color resolvedForeground=SpreadsheetAppearanceSupport.resolveForeground(foreground);
		Color resolvedBackground=SpreadsheetAppearanceSupport.resolveBodyBackground(background, row);
		component.setForeground(resolvedForeground);
		component.setBackground(resolvedBackground);
		Border baseBorder;
		if (editingThisCell && table.isCellEditable(row, column)) {
			baseBorder = resolveCellBorder(true, false, false);
			component.setForeground(resolveSelectionForeground(foreground));
			component.setBackground(resolveSelectionBackground(background));
		} else if (activeCell) {
			baseBorder = resolveCellBorder(false, true, false);
			component.setForeground(resolveTableForeground(foreground));
			component.setBackground(resolveSelectionBackground(background));
		} else if (isSelected) {
			baseBorder = resolveCellBorder(false, false, true);
			component.setForeground(resolveSelectionForeground(foreground));
			component.setBackground(resolveSelectionBackground(background));
		} else {
			baseBorder = resolveCellBorder(false, false, false);
			int modelColumn = table.convertColumnIndexToModel(column);
			if (modelColumn >= 0 && !model.isCellEditable(row, modelColumn)){
				component.setForeground(ThemeColor.of(FlatUiSupport::spreadsheetReadOnlyForeground));
			}
		}
		// Issues #349 and #2805: the row and column grid must survive opaque special renderers (icons,
		// name cells), whose own surface hides the table's native grid line.
		// Applying the overlay here — after any renderer-internal border — is the
		// single canonical place; do not re-wrap in individual renderers.
		component.setBorder(stableLayoutBorder(component, withRowGridOverlay(table, baseBorder)));
	}

	/**
	 * Keep paint and measurement on the same selection-independent padding.
	 * The active stroke and row-grid separator still paint their original border.
	 * Reserve the stroke even with a theme that specifies no ordinary padding.
	 */
	static Border stableLayoutBorder(JComponent component, Border visibleBorder) {
		Insets normal = FlatUiSupport.tableCellBorder().getBorderInsets(component);
		Insets outline = FlatUiSupport.spreadsheetActiveCellBorder().getBorderInsets(component);
		Insets layout = new Insets(Math.max(normal.top, outline.top), Math.max(normal.left, outline.left),
			Math.max(normal.bottom, outline.bottom), Math.max(normal.right, outline.right));
		if (layout.equals(visibleBorder.getBorderInsets(component))) return visibleBorder;
		return new StableLayoutBorder(visibleBorder, layout);
	}

	/**
	 * A text field places its text differently from the label that rendered the cell. Adjust the
	 * editor's padding so that its text stays where the renderer drew it (#3135): the field keeps
	 * only the frame's height above and below free for its surface, and puts its text on the line
	 * that the renderer's padding gives the label; right-aligned, it also keeps room for the caret
	 * after the text.
	 */
	public static void alignEditorText(JComponent editor) {
		Insets cell = editor.getBorder().getBorderInsets(editor);
		Insets outline = FlatUiSupport.spreadsheetActiveCellBorder().getBorderInsets(editor);
		Insets layout = new Insets(outline.top, cell.left, outline.bottom, cell.right);
		if (editor instanceof JTextField field) {
			if (field.getHorizontalAlignment() == SwingConstants.RIGHT) {
				int caretRoom = 1 + (UIManager.get("Caret.width") instanceof Number width ? width.intValue() : 1);
				layout.right = Math.max(0, layout.right - caretRoom);
			}
			field.setBorder(new EditorTextBorder(field.getBorder(), layout, cell.top, cell.bottom));
			return;
		}
		editor.setBorder(new StableLayoutBorder(editor.getBorder(), layout));
		// The name cell holds its text field inside the frame, so the rest of the cell's padding is the field's.
		if (editor instanceof NameCellComponent name && name.getTextComponent() instanceof JTextField field) {
			Insets inner = field.getBorder().getBorderInsets(field);
			field.setBorder(new EditorTextBorder(field.getBorder(), inner,
				cell.top - layout.top + inner.top, cell.bottom - layout.bottom + inner.bottom));
		}
	}

	/**
	 * Top of a line of text that a label centres in its padding. The two halves are rounded
	 * separately, as {@link javax.swing.SwingUtilities#layoutCompoundLabel} does; a text field
	 * halves the difference instead, which is one pixel lower when a tall font overfills the row (#4164).
	 */
	private static int centredTextTop(int height, int top, int bottom, int textHeight) {
		return top + (height - top - bottom) / 2 - textHeight / 2;
	}

	/** Leaves a text field exactly the line on which the renderer's label draws, at the current size and font. */
	private static final class EditorTextBorder extends StableLayoutBorder {
		private static final long serialVersionUID = 1L;
		private final int cellTop;
		private final int cellBottom;

		private EditorTextBorder(Border painter, Insets layout, int cellTop, int cellBottom) {
			super(painter, layout);
			this.cellTop = cellTop;
			this.cellBottom = cellBottom;
		}

		@Override
		public Insets getBorderInsets(Component component, Insets reuse) {
			super.getBorderInsets(component, reuse);
			int height = component.getHeight();
			if (height > 0 && component.getFont() != null) {
				int textHeight = component.getFontMetrics(component.getFont()).getHeight();
				reuse.top = centredTextTop(height, cellTop, cellBottom, textHeight);
				reuse.bottom = height - reuse.top - textHeight;
			}
			return reuse;
		}
	}

	private static class StableLayoutBorder extends AbstractBorder {
		private static final long serialVersionUID = 1L;
		private final Border painter;
		private final Insets layout;

		private StableLayoutBorder(Border painter, Insets layout) {
			this.painter = painter;
			this.layout = layout;
		}

		@Override
		public Insets getBorderInsets(Component component, Insets reuse) {
			reuse.set(layout.top, layout.left, layout.bottom, layout.right);
			return reuse;
		}

		@Override
		public void paintBorder(Component component, Graphics graphics, int x, int y, int width, int height) {
			painter.paintBorder(component, graphics, x, y, width, height);
		}

		@Override
		public boolean isBorderOpaque() {
			return painter.isBorderOpaque();
		}
	}

	public static void setAppearance(CellFormat format, JComponent component){
		Color foreground=CellStyleRendering.foreground(format);
		component.setForeground(SpreadsheetAppearanceSupport.resolveForeground(foreground));
		Color background=CellStyleRendering.background(format);
		component.setBackground(SpreadsheetAppearanceSupport.resolveBodyBackground(background, 0));
		component.setBorder(FlatUiSupport.tableCellBorder());

	}

	private static Color resolveTableForeground(Color foreground) {
		return foreground == null ? FlatUiSupport.tableForeground() : foreground;
	}

	private static Color resolveTableBackground(Color background) {
		return SpreadsheetAppearanceSupport.resolveBodyBackground(background, 0);
	}

	static Color resolveTableBackground(Color background, int row, boolean selected) {
		if (selected)
			return SpreadsheetAppearanceSupport.resolveSelectionBackground(background);
		return SpreadsheetAppearanceSupport.resolveBodyBackground(background, row);
	}

	private static Color resolveSelectionForeground(Color foreground) {
		return foreground == null ? FlatUiSupport.tableSelectionForeground() : foreground;
	}

	static Color resolveSelectionBackground(Color background) {
		return SpreadsheetAppearanceSupport.resolveSelectionBackground(background);
	}

	static Border resolveCellBorder(boolean editingThisCell, boolean activeCell, boolean selectedCell) {
		if (editingThisCell)
			return FlatUiSupport.spreadsheetEditingCellBorder();
		if (activeCell)
			return FlatUiSupport.spreadsheetActiveCellBorder();
		if (selectedCell)
			return FlatUiSupport.tableCellBorder();
		return FlatUiSupport.tableCellBorder();
	}

	/**
	 * Applies the resolved cell border wrapped in the row-grid overlay so opaque
	 * special-renderer surfaces (icon/name cells) still show the horizontal row
	 * grid that the native table painting cannot draw beneath them (#349).
	 */
	static void setBorderWithRowGrid(JTable table, JComponent component, Border baseBorder) {
		component.setBorder(withRowGridOverlay(table, baseBorder));
	}

	static Border withRowGridOverlay(JTable table, Border baseBorder) {
		if (table == null)
			return baseBorder;
		return FlatUiSupport.withGridOverlay(baseBorder, table.getGridColor(),
			table.getShowHorizontalLines(), table.getShowVerticalLines());
	}

	static boolean isActiveCell(JTable table, int row, int column, boolean hasFocus) {
		if (table == null)
			return false;
		// A header selection covers all rows in one column.  JTable still keeps
		// a lead row, but that lead coordinate is not a separately selected cell.
		if (table instanceof CommonSpreadSheet spreadSheet
				? spreadSheet.isHeaderColumnSelectionActive()
				: table.getSelectedColumnCount() == 1 && table.getSelectedRowCount() == table.getRowCount())
			return false;
		if (table instanceof CommonSpreadSheet spreadSheet) {
			if (spreadSheet.isRowHeaderSelectionActive())
				return false;
			if (spreadSheet.getSelection() != null)
				return spreadSheet.getSelection().isActiveCell(row, column);
		}
		/*
		 * Renderer coordinates are view coordinates.  The selection models may
		 * retain a lead index from before a row/column was moved or filtered,
		 * which makes the active-cell border appear one cell away from the
		 * actual selection.  JTable resolves the current view selection for us;
		 * use that same coordinate space as the renderer callback.
		 */
		if (table.getRowSelectionAllowed() && table.getColumnSelectionAllowed()
				&& table.getSelectedRow() == row && table.getSelectedColumn() == column)
			return true;
		return hasFocus && table.getSelectedRow() == row && table.getSelectedColumn() == column;
	}


}


