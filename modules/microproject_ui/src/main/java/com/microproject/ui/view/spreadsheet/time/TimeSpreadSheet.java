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

import java.awt.Component;
import java.awt.Dimension;
import java.util.ArrayList;

import javax.swing.JTable;
import javax.swing.table.DefaultTableColumnModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;

import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.event.CompositeCacheEvent;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.ui.view.spreadsheet.selection.SpreadSheetListSelectionModel;
import com.microproject.ui.view.spreadsheet.selection.SpreadSheetSelectionModel;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.timescale.ScaledComponent;
import com.microproject.field.Field;
import com.microproject.view.configuration.ActionList;
import com.microproject.view.configuration.CellStyle;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.model.task.Project;
import com.microproject.timescale.TimeScaleListener;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.datatype.Duration;
import com.microproject.datatype.Work;
import com.microproject.datatype.Money;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.JLabel;
import javax.swing.SwingConstants;

/**
 * 
 */
public class TimeSpreadSheet extends CommonSpreadSheet implements ScaledComponent{
	protected Project project;
	protected ArrayList fieldArray;
	public TimeSpreadSheet(Project project) {
		super();
		setTableHeader(null);
		this.project=project;
	}
	
	public void setCache(NodeModelCache cache, ArrayList fieldArray, CellStyle cellStyle, ActionList actionList){
		var model = new TimeSpreadSheetModel(cache, fieldArray, cellStyle, actionList);
		setModel(model,
				new TimeSpreadSheetColumnModel(this));
	}
	
	public void setFieldArray(ArrayList fieldArray){
		var model = (TimeSpreadSheetModel) getModel();
		model.setFieldArray(fieldArray);
		model.resetSelectedFieldArray();
	
	}
	
	
	
	public void setSelectedFieldArray(ArrayList fieldArray){
		((TimeSpreadSheetModel)getModel()).setSelectedFieldArray(fieldArray);
	}
	public ArrayList getSelectedFieldArray() {
		return ((TimeSpreadSheetModel)getModel()).getSelectedFieldArray();
	}
	public void selectFieldArray(Field field){
		((TimeSpreadSheetModel)getModel()).selectFieldArray(field);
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
		if (getModel() instanceof TimeSpreadSheetModel timeSpreadSheetModel && timeSpreadSheetModel.getCache() != null) {
			timeSpreadSheetModel.getCache().removeNodeModelListener(this);
		}
		var coord = getCoord();
		if (coord != null && getColumnModel() instanceof TimeScaleListener) {
      		coord.removeTimeScaleListener((TimeScaleListener) getColumnModel());
		}
		super.cleanUp();
	}

	protected void initRowHeader(CommonSpreadSheetModel spreadSheetModel){
		rowHeader.setModel(spreadSheetModel,new TimeSpreadSheetRowHeaderColumnModel());
		rowHeader.createDefaultColumnsFromModel();

		GraphicConfiguration config=GraphicConfiguration.getInstance();
		rowHeader.setRowHeight(config.getRowHeight());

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
    
    // Custom renderer for total column that shows blank for zero values
    private static class TotalColumnRenderer extends DefaultTableCellRenderer {
        private final TableCellRenderer delegate;
        
        TotalColumnRenderer(TableCellRenderer delegate) {
            this.delegate = delegate;
        }
        
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                boolean isSelected, boolean hasFocus, int row, int column) {
            Component c = delegate.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (c instanceof JLabel label) {
                // Check if value is zero Work, Duration, or Money
                if (value instanceof Work work && work.longValue() == 0) {
                    label.setText("");
                } else if (value instanceof Duration duration && duration.getEncodedMillis() == 0) {
                    label.setText("");
                } else if (value instanceof Money money && money.doubleValue() == 0.0) {
                    label.setText("");
                } else if (value instanceof Number number && number.doubleValue() == 0.0) {
                    label.setText("");
                }
            }
            return c;
        }
    }
    
     public void createDefaultColumnsFromModel() {
    	var columnModel = getColumnModel();
        if (columnModel instanceof TimeSpreadSheetColumnModel timeSpreadSheetColumnModel){
        	timeSpreadSheetColumnModel.updateColumns();
        }
    }
     
     public Class getRowClass(int row) {
        return ((TimeSpreadSheetModel)getModel()).getRowClass(row);
     }
     
     public TableCellRenderer getCellRenderer(int row, int column) {
     	if (getModel() instanceof TimeSpreadSheetModel model) {
             TableCellRenderer renderer = getDefaultRenderer(getRowClass(row));
             // Use custom renderer for total column to show blank for zero values
             if (column == model.getTotalColumnIndex()) {
                 return new TotalColumnRenderer(renderer);
             }
             return renderer;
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
		applyReadOnlyBackground(component, isCellEditable(row, column), isCellSelected(row, column));
		return component;
	}

	/**
	 * Marks a cell that cannot be edited with the theme's read-only background.
	 * A selected cell keeps the selection colours set by the renderer.
	 */
	static void applyReadOnlyBackground(Component component, boolean editable, boolean selected) {
		if (!editable && !selected)
			component.setBackground(FlatUiSupport.spreadsheetReadOnlyBackground());
	}
          
     
     
     
 }