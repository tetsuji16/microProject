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

import java.awt.Component;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;

import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableCellRenderer;

import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.TaskFontStyle;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.time.TimeSpreadSheet;
import com.microproject.ui.view.spreadsheet.time.TimeSpreadSheetModel;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.ui.view.spreadsheet.SpreadSheetColumnModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetParams;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.datatype.Duration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldConverter;
import com.microproject.model.task.ScheduleDiagnosticsService;
import com.microproject.model.format.SheetTextStyles;
import com.microproject.model.task.Task;
import com.microproject.preference.GlobalPreferences;

/**
 *
 */
public class SimpleRenderer extends DefaultTableCellRenderer/*ContextSensitiveCellRenderer*/  implements OfflineRenderer{
	static Font boldFont = null;
	protected boolean compact=false;
	/** Task Inspector diagnostics drawn under the date and duration cells; renderers are shared, so reset per cell. */
	public enum Diagnostic { NONE, WARNING, SUGGESTION }
	private Diagnostic diagnostic = Diagnostic.NONE;
	/** The typed schedule text of a cell drawn without a table. */
	private String offlineScheduleText;
	/**
	 * 
	 */
	public SimpleRenderer() {
		super();
	}
	public SimpleRenderer(boolean compact) {
		super();
		this.compact=true;
	}
	
	/**
	 * @see javax.swing.table.TableCellRenderer#getTableCellRendererComponent(javax.swing.JTable, java.lang.Object, boolean, boolean, int, int)
	 */
	public Component getTableCellRendererComponent(JTable table, Object value,
			boolean isSelected, boolean hasFocus, int row, int column) {
		JLabel component;
		String typed = typedScheduleText(table, row, column);
		if (typed != null) value = typed;
		// The text comes from a file; it must not be laid out as markup.
		putClientProperty("html.disable", typed == null ? null : Boolean.TRUE);
		diagnostic = Diagnostic.NONE;
		SheetCellFonts.restore(this);
		if (table==null){
			setValue(null);
			component=this;
		}
		else{
			component=(JLabel)super.getTableCellRendererComponent(table, value, isSelected,hasFocus, row, column);
			// Plain tables (dialogs) have no cell properties or task rows to style.
			if (table.getModel() instanceof CommonSpreadSheetModel model) {
				FontManager.setComponentFont(model.getCellProperties(model.getNode(row)),component);
				GraphicNode node = model.getNode(row);
				Object impl = node == null || node.getNode() == null ? null : node.getNode().getImpl();
				TaskFontStyle.apply(component, impl, isSelected, SheetTextStyles.resolve(impl));
				diagnostic = diagnosticFor(impl, fieldIdInColumn(table, model, column),
					com.microproject.ui.frame.DocumentFrame.showsIgnoredDiagnostics(table));
			}
		}
				
		
		if (isZeroUsageWork(table, value, row, column)) {
			component.setText("");
		} else if (value!=null){
			String projectText = compact ? null : projectDurationText(table, row, column, value);
			if (projectText != null) component.setText(projectText);
			else if (compact) component.setText(FieldConverter.toString(value, value.getClass(), FieldConverter.COMPACT_CONVERTER_CONTEXT));
			else component.setText(FieldConverter.toString(value));
		}
		if (value instanceof String) component.setHorizontalAlignment(SwingConstants.LEFT);
		else component.setHorizontalAlignment(SwingConstants.RIGHT);
		if (table != null && table.getColumnModel() instanceof SpreadSheetColumnModel columns
				&& table.getModel() instanceof CommonSpreadSheetModel alignmentModel) {
			String alignedField = fieldIdInColumn(table, alignmentModel, column);
			int override = alignedField == null ? SpreadSheetFieldArray.ALIGN_DEFAULT : columns.getAlignment(alignedField);
			if (override == SpreadSheetFieldArray.ALIGN_LEFT) component.setHorizontalAlignment(SwingConstants.LEFT);
			else if (override == SpreadSheetFieldArray.ALIGN_CENTER) component.setHorizontalAlignment(SwingConstants.CENTER);
			else if (override == SpreadSheetFieldArray.ALIGN_RIGHT) component.setHorizontalAlignment(SwingConstants.RIGHT);
		}
		return component;
	}
	

	
	
	/**
	 * What the user typed in Start, Finish or Duration of a manually scheduled task instead of a value (#4211), or
	 * null. The cell shows it in place of the date or duration that the schedule uses meanwhile.
	 */
	final String typedScheduleText(JTable table, int row, int column) {
		if (table == null) return offlineScheduleText;
		return table.getModel() instanceof CommonSpreadSheetModel model
			? typedScheduleText(model.getNode(row), fieldIdInColumn(table, model, column)) : null;
	}

	private static String typedScheduleText(GraphicNode node, String fieldId) {
		if (node == null || node.getNode() == null || !(node.getNode().getImpl() instanceof Task task)) return null;
		String text = task.getManualScheduleText().forField(fieldId);
		return text == null || text.isBlank() ? null : text;
	}

	// Usage shows exact zero Work as empty; leave the numeric model, editors, other sheets and detail fields alone.
	private static boolean isZeroUsageWork(JTable table, Object value, int row, int column) {
		if (!(value instanceof Duration duration) || Duration.millis(duration.getEncodedMillis()) != 0) return false;
		Field field;
		if (table instanceof TimeSpreadSheet && table.getModel() instanceof TimeSpreadSheetModel grid) {
			field = grid.getFieldInRow(table.convertRowIndexToModel(row));
		} else if (table instanceof SpreadSheet sheet && table.getModel() instanceof SpreadSheetModel model
				&& (SpreadSheetCategories.taskAssignmentSpreadsheetCategory.equals(sheet.getSpreadSheetCategory())
				|| SpreadSheetCategories.resourceAssignmentSpreadsheetCategory.equals(sheet.getSpreadSheetCategory()))) {
			field = model.getFieldInViewColumn(column);
		} else {
			return false;
		}
		return field != null && "Field.work".equals(field.getId());
	}

	/** Diagnostic underline currently set for the last rendered cell. */
	public Diagnostic getDiagnostic() {
		return diagnostic;
	}

	/**
	 * Task-sheet duration and work cells use the owning project's day length and units
	 * through the field's text, as the cell editor does, so the drawn text equals the
	 * editor seed (issue #1845). Returns null for other cells and tables.
	 */
	private static String projectDurationText(JTable table, int row, int column, Object value) {
		if (!(value instanceof Duration) || table == null || !(table.getModel() instanceof SpreadSheetModel model))
			return null;
		FieldContext context = model.getFieldContext();
		if (context == null || context.getDurationDefaults() == null || model.getCache() == null)
			return null;
		GraphicNode graphicNode = model.getNode(row);
		if (graphicNode == null || graphicNode.getNode() == null)
			return null;
		Field field;
		try {
			field = model.getFieldInColumn(table.convertColumnIndexToModel(column));
		} catch (RuntimeException outOfRange) {
			return null;
		}
		if (field == null || !(field.isDuration() || field.isWork()))
			return null;
		// The node form reads the value the same way the cell does, so summary rows keep their rolled-up value.
		return field.getText(graphicNode.getNode(), model.getCache().getWalkersModel(), context);
	}

	private static String fieldIdInColumn(JTable table, CommonSpreadSheetModel model, int column) {
		try {
			Field field = model.getFieldInColumn(table.convertColumnIndexToModel(column));
			return field == null ? null : field.getId();
		} catch (RuntimeException outOfRange) {
			return null;
		}
	}

	/** Warnings and suggestions are shown under the Start, Finish and Duration cells of the affected task only. */
	public static Diagnostic diagnosticFor(Object impl, String fieldId) {
		return diagnosticFor(impl, fieldId, false);
	}

	static Diagnostic diagnosticFor(Object impl, String fieldId, boolean showIgnored) {
		if (!(impl instanceof Task task) || fieldId == null || (task.isIgnoreWarnings() && !showIgnored)) return Diagnostic.NONE;
		if (!"Field.start".equals(fieldId) && !"Field.finish".equals(fieldId) && !"Field.duration".equals(fieldId))
			return Diagnostic.NONE;
		if (GlobalPreferences.isTaskWarningsShown() && ScheduleDiagnosticsService.hasWarning(task))
			return Diagnostic.WARNING;
		if (GlobalPreferences.isTaskSuggestionsShown() && ScheduleDiagnosticsService.hasSuggestion(task))
			return Diagnostic.SUGGESTION;
		return Diagnostic.NONE;
	}

	@Override
	protected void paintComponent(Graphics g) {
		super.paintComponent(g);
		if (diagnostic == Diagnostic.NONE || getText() == null || getText().isEmpty()) return;
		Graphics2D g2 = (Graphics2D) g.create();
		try {
			FontMetrics metrics = g2.getFontMetrics(getFont());
			Insets insets = getInsets();
			int textWidth = metrics.stringWidth(getText());
			int available = getWidth() - insets.left - insets.right;
			int x0 = getHorizontalAlignment() == SwingConstants.RIGHT
				? getWidth() - insets.right - Math.min(textWidth, available) : insets.left;
			int x1 = x0 + Math.min(textWidth, available);
			int y = Math.min(getHeight() - 2, (getHeight() + metrics.getAscent() - metrics.getDescent()) / 2 + metrics.getDescent() + 1);
			g2.setColor(diagnosticColor(diagnostic));
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			int[] xs = new int[Math.max(2, (x1 - x0) / 2 + 2)];
			int[] ys = new int[xs.length];
			for (int i = 0; i < xs.length; i++) {
				xs[i] = Math.min(x1, x0 + i * 2);
				ys[i] = y - (i % 2 == 0 ? 0 : 2);
			}
			g2.drawPolyline(xs, ys, xs.length);
		} finally {
			g2.dispose();
		}
	}

	/** Underline color of a diagnostic; the dark values stay visible on dark cell backgrounds. */
	static Color diagnosticColor(Diagnostic diagnostic) {
		boolean dark = FlatUiSupport.isDarkTheme();
		if (diagnostic == Diagnostic.WARNING)
			return dark ? new Color(0xE8, 0x6C, 0x6C) : new Color(0xD1, 0x34, 0x38);
		return dark ? new Color(0x60, 0xB0, 0x60) : new Color(0x10, 0x7C, 0x10);
	}

	public Component getComponent(Object value, GraphicNode node,Field field,SpreadSheetParams params){
		// Start from the current UI font; this renderer instance is reused and outside the component tree.
		SheetCellFonts.restore(this);
		setFont(FlatUiSupport.uiFont());
		offlineScheduleText = field == null ? null : typedScheduleText(node, field.getId());
		Component component;
		try {
			component=getTableCellRendererComponent(null, value, false, false, -1, -1);
		} finally {
			offlineScheduleText = null;
		}
	    //set font here since it's not set in getTableCellRendererComponent
		FontManager.setComponentFont(params.getFieldArray().getCellStyle().getCellFormat(node),component);
		return component;
	}


}
