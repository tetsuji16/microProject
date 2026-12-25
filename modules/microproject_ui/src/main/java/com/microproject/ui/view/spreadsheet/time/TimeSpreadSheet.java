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

import java.util.function.Function;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.lang.ref.WeakReference;
import java.util.ArrayList;

import javax.swing.JViewport;
import javax.swing.table.DefaultTableColumnModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableModel;

import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.event.CompositeCacheEvent;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.ui.view.spreadsheet.selection.SpreadSheetListSelectionModel;
import com.microproject.ui.view.spreadsheet.selection.SpreadSheetSelectionModel;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.timescale.ScaledComponent;
import com.microproject.field.Field;
import com.microproject.view.configuration.CellStyle;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.model.task.Project;
import com.microproject.timescale.TimeScaleListener;
import com.microproject.ui.util.FlatUiSupport;

/**
 *
 */
public class TimeSpreadSheet extends CommonSpreadSheet implements ScaledComponent{
	protected Project project;
	protected ArrayList<Field> fieldArray;
	private SpreadSheet wrappedRowSource;
	// An external column model owns its registrations but exposes no converter accessor.
	private transient ArrayList<WeakReference<CoordinatesConverter>> externalColumnSources;

	public void setWrappedRowSource(SpreadSheet source) {
		wrappedRowSource = source;
	}

	public boolean hasMeasuredRowHeights() {
		return wrappedRowSource != null && wrappedRowSource.hasMeasuredRowHeights()
				&& getModel() instanceof TimeSpreadSheetModel time && time.getRowMultiple() > 0
				&& wrappedRowSource.getRowCount() * time.getRowMultiple() == getRowCount();
	}

	@Override
	public int getRowHeight(int row) {
		if (!hasMeasuredRowHeights() || row < 0 || row >= getRowCount()) return super.getRowHeight(row);
		int n = ((TimeSpreadSheetModel)getModel()).getRowMultiple();
		int base = getRowHeight();
		// Keep the detail rows unchanged; put the positive extra in the last detail row only.
		return row % n == n - 1 ? Math.max(base, wrappedRowSource.getRowHeight(row / n) - (n - 1) * base) : base;
	}

	@Override
	public Rectangle getCellRect(int row, int column, boolean includeSpacing) {
		Rectangle bounds = super.getCellRect(row, column, includeSpacing);
		if (!hasMeasuredRowHeights() || row < 0 || row >= getRowCount()) return bounds;
		int n = ((TimeSpreadSheetModel)getModel()).getRowMultiple();
		bounds.y = wrappedRowSource.getCellRect(row / n, 0, true).y + (row % n) * getRowHeight();
		bounds.height = getRowHeight(row);
		if (!includeSpacing) {
			bounds.y += getRowMargin() / 2;
			bounds.height -= getRowMargin();
		}
		return bounds;
	}

	@Override
	public int rowAtPoint(Point point) {
		if (!hasMeasuredRowHeights()) return super.rowAtPoint(point);
		int group = wrappedRowSource.rowAtPoint(point);
		if (group < 0) return -1;
		int n = ((TimeSpreadSheetModel)getModel()).getRowMultiple();
		int top = wrappedRowSource.getCellRect(group, 0, true).y;
		return group * n + Math.min(n - 1, (point.y - top) / getRowHeight());
	}

	@Override
	public Dimension getPreferredSize() {
		Dimension size = super.getPreferredSize();
		if (hasMeasuredRowHeights()) size.height = wrappedRowSource.getPreferredSize().height;
		return size;
	}

	public TimeSpreadSheet(Project project) {
		super();
		setTableHeader(null);
		// The columns of the time side table are periods; hiding them has no meaning.
		setColumnHidingAllowed(false);
		this.project=project;
	}
	
	public void setCache(NodeModelCache cache, ArrayList<Field> fieldArray, CellStyle cellStyle, Function<Object, String> actionList){
		var model = new TimeSpreadSheetModel(cache, fieldArray, cellStyle, actionList);
		if (project != null) // typed values are read with the project's units, as in the sheet beside this one
			model.getFieldContext().setDurationDefaultsResolver(project::getDurationDefaults);
		setModel(model,
				new TimeSpreadSheetColumnModel(this));
	}
	
	public void setFieldArray(ArrayList<Field> fieldArray){
		var model = (TimeSpreadSheetModel) getModel();
		model.setFieldArray(fieldArray);
		model.resetSelectedFieldArray();

	
	}
	
	
	public void setSelectedFieldArray(ArrayList<Field> fieldArray){
		((TimeSpreadSheetModel)getModel()).setSelectedFieldArray(fieldArray);
	}
	public ArrayList<Field> getSelectedFieldArray() {
		return ((TimeSpreadSheetModel)getModel()).getSelectedFieldArray();
	}
	public void selectFieldArray(Field field){
		((TimeSpreadSheetModel)getModel()).selectFieldArray(field);
	}

	
	
	@Override
	public void setModel(TableModel model) {
		TableModel previous = getModel();
		if (previous != model) rememberExternalColumnSource(previous);
		super.setModel(model);
		if (previous == model) return;
		if (previous instanceof TimeSpreadSheetModel old) old.detachTimeScaleSubscription();
		if (model instanceof TimeSpreadSheetModel added) added.resumeTimeScaleSubscription();
		rememberExternalColumnSource(model);
	}

	@Override
	public void setColumnModel(TableColumnModel columns) {
		TableColumnModel previous = getColumnModel();
		super.setColumnModel(columns);
		if (previous == columns) return;
		detachColumnTimeScaleSubscription(previous);
		if (columns instanceof TimeSpreadSheetColumnModel added) added.resumeTimeScaleSubscription();
		else rememberExternalColumnSource(getModel());
	}

	public void setModel(CommonSpreadSheetModel spreadSheetModel,
			DefaultTableColumnModel spreadSheetColumnModel) {
		var oldModel = getModel();
	    setModel(spreadSheetModel);
	    setColumnModel(spreadSheetColumnModel);
	    
	    selection = new SpreadSheetSelectionModel(this);
		selection.setRowSelection(new SpreadSheetListSelectionModel(selection,
				true));
		selection.setColumnSelection(new SpreadSheetListSelectionModel(
				selection, false));
		setSelectionModel(selection.getRowSelection());
		//createDefaultColumnsFromModel(); done outside
		getColumnModel().setSelectionModel(selection.getColumnSelection());
		
	    registerEditors(true);
	    initRowHeader(spreadSheetModel);
	    initModel();
	    initListeners();
	    if (oldModel instanceof CommonSpreadSheetModel commonModel && oldModel != spreadSheetModel) {
	    	commonModel.getCache().removeNodeModelListener(this);
	    }
	    spreadSheetModel.getCache().addNodeModelListener(this);
	}
	public void cleanUp() {
		wrappedRowSource = null;
		if (getModel() instanceof TimeSpreadSheetModel time) {
			if (time.getCache() != null) time.getCache().removeNodeModelListener(this);
			time.detachTimeScaleSubscription();
		}
		detachColumnTimeScaleSubscription(getColumnModel());
		super.cleanUp();
	}

	private void rememberExternalColumnSource(TableModel model) {
		if (getColumnModel() instanceof TimeSpreadSheetColumnModel
				|| !(getColumnModel() instanceof TimeScaleListener)
				|| !(model instanceof TimeSpreadSheetModel time)) return;
		CoordinatesConverter source = time.getCoord();
		if (source == null) return;
		if (externalColumnSources == null) externalColumnSources = new ArrayList<>();
		externalColumnSources.removeIf(ref -> ref.get() == null || ref.get() == source);
		externalColumnSources.add(new WeakReference<>(source));
	}

	private void detachColumnTimeScaleSubscription(TableColumnModel model) {
		if (model instanceof TimeSpreadSheetColumnModel columns) {
			columns.detachTimeScaleSubscription();
		} else if (model instanceof TimeScaleListener listener) {
			var current = getModel() instanceof TimeSpreadSheetModel time ? time.getCoord() : null;
			if (current != null) current.removeTimeScaleListener(listener);
			if (externalColumnSources != null) {
				for (var ref : externalColumnSources) {
					var source = ref.get();
					if (source != null && source != current) source.removeTimeScaleListener(listener);
				}
			}
		}
		externalColumnSources = null;
	}

	protected void initRowHeader(CommonSpreadSheetModel spreadSheetModel){
		rowHeader.setModel(spreadSheetModel,new TimeSpreadSheetRowHeaderColumnModel());
		rowHeader.createDefaultColumnsFromModel();

		GraphicConfiguration config=GraphicConfiguration.getInstance();
		rowHeader.setRowHeight(config.getRowHeight());
		fitRowHeaderWidth();
		((TimeSpreadSheetModel) spreadSheetModel).addFieldArrayListener(event -> fitRowHeaderWidth());
	}

	/** Gives the row headings the width of the longest shown field, also after another field is chosen. */
	private void fitRowHeaderWidth() {
		int width = ((TimeSpreadSheetRowHeaderColumnModel) rowHeader.getColumnModel()).fitWidth(rowHeader, getSelectedFieldArray());
		if (rowHeader.getParent() instanceof JViewport viewport) {
			viewport.setPreferredSize(new Dimension(width, viewport.getPreferredSize().height));
			viewport.revalidate();
		}
	}
	
	public Project getProject() {
		return project;
	}
	
	public CoordinatesConverter getCoord() {
    	var model = (TimeSpreadSheetModel) getModel();
        return model.getCoord();
    }
	public void setCoord(CoordinatesConverter coord) {
     	var model = (TimeSpreadSheetModel) getModel();
        model.setCoord(coord);
     	var columnModel = (TimeSpreadSheetColumnModel) getColumnModel();
     	columnModel.setCoord(coord);
    }
     
	// Time-phased cells use the canonical SimpleRenderer registered by
	// CommonTable; there is no separate time-only renderer path.
    
     

     public void createDefaultColumnsFromModel() {
     	var columnModel = getColumnModel();
        if (columnModel instanceof TimeSpreadSheetColumnModel timeSpreadSheetColumnModel){
        	timeSpreadSheetColumnModel.updateColumns();
        }
    }
     
     public Class<?> getRowClass(int row) {
        return ((TimeSpreadSheetModel)getModel()).getRowClass(row);
     }
     
     public TableCellRenderer getCellRenderer(int row, int column) {
     	if (getModel() instanceof TimeSpreadSheetModel) {
            return getDefaultRenderer(getRowClass(row));
     	}
     	return super.getCellRenderer(row, column);
     }
     
     public TableCellEditor getCellEditor(int row, int column) {
     	if (getModel() instanceof TimeSpreadSheetModel) {
            return getDefaultEditor(getRowClass(row));
     	}
     	return super.getCellEditor(row, column);
     }
    
    

     public void graphicNodesCompositeEvent(CompositeCacheEvent compositeEvent){
    	 super.graphicNodesCompositeEvent(compositeEvent);
    	 setPreferredSize(new Dimension(getPreferredSize().width,getRowHeight()*getRowCount()));
     }	
     
     
	public Component prepareRenderer(TableCellRenderer renderer, int row,
			int column) {
		Component component =  super.prepareRenderer(renderer, row, column);
		// The table converts the view column to its model column; this grid maps
		// view column 0 to model column 1 because column 0 is the row header.
		// Ask the table rather than repeating that offset here.
		boolean blankRow = getModel() instanceof TimeSpreadSheetModel model && model.isBlankRow(row);
		applyReadOnlyBackground(component, blankRow || isCellEditable(row, column), isCellSelected(row, column));
		return component;
	}

	/**
	 * Marks a cell that cannot be edited with the theme's read-only background.
	 * A selected cell keeps the selection colours set by the renderer.
	 */
	static void applyReadOnlyBackground(Component component, boolean editable, boolean selected) {
		if (!editable && !selected)
			component.setBackground(ThemeColor.of(FlatUiSupport::spreadsheetReadOnlyBackground));
	}
	          
     
    
     
}
