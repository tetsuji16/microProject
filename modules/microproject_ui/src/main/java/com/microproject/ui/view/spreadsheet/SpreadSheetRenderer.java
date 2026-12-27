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

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.Line2D;
import java.util.Iterator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import javax.swing.JComponent;
import javax.swing.table.TableColumn;

import com.microproject.ui.view.Renderer;
import com.microproject.ui.view.graph.GraphParams;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.renderer.OfflineRenderer;
import com.microproject.ui.view.spreadsheet.renderer.WrappedCellLabel;
import com.microproject.field.Field;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.views.RowHeights;

public class SpreadSheetRenderer extends Renderer{

	protected SpreadSheetParams params;
	private final WrappedCellLabel wrappedCell = new WrappedCellLabel();

	/** Measure the complete detached print projection, not the UI viewport. */
	public void prepareWrappedGeometry() {
		var columns = new java.util.LinkedHashMap<Integer, TableColumn>();
		boolean japaneseFallback = com.microproject.ui.view.spreadsheet.renderer.SheetCellFonts.isEnabled();
		var iterator = params.getColumnIterator();
		for (int index = 0; iterator.hasNext(); index++) {
			TableColumn column = iterator.next();
			if (index > 0 && (japaneseFallback || params.getFieldArray().isCellWrap(index))) columns.put(index, column);
		}
		if (columns.isEmpty()) return;
		RowHeights heights = params.getRowHeights();
		if (!heights.hasRowKeys()) return;
		Map<Object, Integer> measured = new HashMap<>();
		var nodes = graphInfo.getCache().getIterator(0);
		for (int row = 0; nodes.hasNext() && row < heights.getRowCount(); row++) {
			GraphicNode node = nodes.next();
			if (node.isVoid()) continue;
			int extra = 0;
			for (var entry : columns.entrySet()) {
				int index = entry.getKey();
				TableColumn column = entry.getValue();
				JComponent component = componentAt(node, index, column);
				if (params.getFieldArray().isCellWrap(index))
					extra = Math.max(extra, WrappedCellLabel.height(component, column.getPreferredWidth(), Locale.getDefault()));
				extra = Math.max(extra, com.microproject.ui.view.spreadsheet.renderer.SheetCellFonts.substitutedHeight(component));
			}
			if (extra > 0) measured.put(heights.rowKeyAt(row), extra);
		}
		heights.setAutomaticHeights(measured);
	}

	private JComponent componentAt(GraphicNode node, int columnIndex, TableColumn column) {
		Object value = SpreadSheetUtils.getValueAt(node.getNode(), columnIndex,
				params.getCache(), params.getColumnModel(), params.getFieldContext());
		Field field = params.getFieldArray().get(columnIndex);
		OfflineRenderer renderer = (OfflineRenderer) column.getCellRenderer();
		return (JComponent) renderer.getComponent(value, node, field, params);
	}
	public SpreadSheetRenderer(GraphParams graphInfo){
		super(graphInfo);
		params=(SpreadSheetParams)graphInfo;
	}
	public SpreadSheetRenderer(){
		super();
	}
	public void paint(Graphics g){
		paint(g,-1,-1);
	}
	public void paint(Graphics g,int prow, int pcol) {
		Graphics2D g2=(Graphics2D)g;
		Rectangle spreadsheetBounds=params.getSpreadSheetBounds();
		RowHeights rowHeights = params.getRowHeights();
		int row0=0;
		int row1=Integer.MAX_VALUE;
		int col0=0;
		int col1=Integer.MAX_VALUE;
		if (prow!=-1){
			SpreadSheetParamsImpl.PageInfo colInfo=params.getColPageInfo(pcol);
			SpreadSheetParamsImpl.PageInfo rowInfo=params.getRowPageInfo(prow);
			col0=colInfo.getStart();
			col1=colInfo.getEnd();
			row0=rowInfo.getStart();
			row1=rowInfo.getEnd();
			Rectangle printSpreadsheetBounds=((SpreadSheetParamsImpl)params).getSpreadsheetPrintBounds(prow, pcol,false);
			spreadsheetBounds=new Rectangle(spreadsheetBounds.x,spreadsheetBounds.y,printSpreadsheetBounds.width,printSpreadsheetBounds.height);
		}
		// A printed page has its own origin just under the repeated column heading.
		int h = spreadsheetBounds.y;
		int row = row0;
		for (Iterator<GraphicNode> i = graphInfo.getCache().getIterator(row0); i.hasNext() && row <= row1; row++){
			GraphicNode gnode = i.next();
			paintRow(g2, row, row0, h,col0,col1,gnode,spreadsheetBounds);
			h += rowHeights.heightOf(row);
		}
		paintColumnHeader(g2,col0,col1,spreadsheetBounds);
	}

	private int idColMargin=2,colMargin=2,idColumnIndex=0;
	protected int getColMargin(int colIndex){
		return (idColumnIndex==colIndex)?idColMargin:colMargin;
	}

	protected void paintColumnHeader(Graphics2D g2,int col0,int col1,Rectangle spreadsheetBounds){
		TableColumn c;
		int w=spreadsheetBounds.x;
		int h=spreadsheetBounds.y-params.getConfiguration().getColumnHeaderHeight();
		fillBackground(g2, spreadsheetBounds.x, h, spreadsheetBounds.width, params.getConfiguration().getColumnHeaderHeight(), FlatUiSupport.headerBackground());
		int col=0;
		for (Iterator<TableColumn> i=params.getColumnIterator();i.hasNext()&&col<=col1;col++){
			c=i.next();
			if (col<col0) continue;

	    	int cwidth=c.getPreferredWidth()+2*getColMargin(col);

			OfflineRenderer renderer=(OfflineRenderer)c.getHeaderRenderer();
			if (renderer!=null){ //rowHeader is null
				Field field = params.getFieldArray().get(col);
				JComponent component=(JComponent)renderer.getComponent(field.getName(), null, field, params);
		    	boolean opaque=component.isOpaque();
		    	component.setOpaque(false);
				component.setSize(cwidth, params.getConfiguration().getColumnHeaderHeight());
		    	g2.translate(w,h);
		    	component.doLayout();
		    	component.print(g2);
		    	g2.translate(-w,-h);
				component.setOpaque(opaque);
			}
			w+=cwidth;
			paintGridLine(g2, new Line2D.Double(w,h,w,spreadsheetBounds.getMaxY()));
		}
	}

	protected void paintRow(Graphics2D g2, int row, int row0, int h,int col0,int col1,GraphicNode node,Rectangle spreadsheetBounds){
		TableColumn c;
		int w=spreadsheetBounds.x;
		fillBackground(g2, spreadsheetBounds.x, h, spreadsheetBounds.width, params.getRowHeights().heightOf(row), FlatUiSupport.dataSurfaceBackground());
		int col=0;
		for (Iterator<TableColumn> i=params.getColumnIterator();i.hasNext()&&col<=col1;col++){
			c=i.next();
			if (col<col0) continue;
			int compWidth=c.getPreferredWidth();
	    	int cwidth=compWidth+2*getColMargin(col);
			JComponent component=componentAt(node, col, c);
			if (col > 0 && params.getFieldArray().isCellWrap(col) && !node.isVoid())
				component = (JComponent) wrappedCell.configure(component, true, compWidth, Locale.getDefault());
	    	boolean opaque=component.isOpaque();
			component.setOpaque(false);
			component.setSize(compWidth, params.getRowHeights().heightOf(row));
	    	g2.translate(w+getColMargin(col),h);
	    	component.doLayout();
	    	component.print(g2);
	    	g2.translate(-w-getColMargin(col),-h);
			component.setOpaque(opaque);
			w+=cwidth;
		}
		if (row!=row0) paintGridLine(g2, new Line2D.Double(0,h,w,h));
	}

	private void fillBackground(Graphics2D g2, int x, int y, int width, int height, Color background) {
		Color oldColor = g2.getColor();
		g2.setColor(background);
		g2.fillRect(x, y, width, height);
		g2.setColor(oldColor);
	}

	private void paintGridLine(Graphics2D g2, Line2D line) {
		Color oldColor = g2.getColor();
		Color gridLineColor = params.getGridLineColor();
		g2.setColor(gridLineColor == null ? FlatUiSupport.tableGridColor() : gridLineColor);
		g2.draw(line);
		g2.setColor(oldColor);
	}




}
