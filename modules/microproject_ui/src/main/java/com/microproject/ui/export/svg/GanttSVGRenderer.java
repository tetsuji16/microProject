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
package com.microproject.ui.export.svg;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.TreeSet;

import com.microproject.ui.view.gantt.GanttRenderer;
import com.microproject.ui.view.graph.GraphParams;
import com.microproject.ui.view.views.GanttRowHeight;
import com.microproject.ui.view.views.RowHeights;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.spreadsheet.SpreadSheetParamsImpl;
import com.microproject.ui.view.spreadsheet.SpreadSheetRenderer;
import com.microproject.ui.view.spreadsheet.renderer.FontManager;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.timescale.TimeScaleComponent;
import com.microproject.ui.print.FooterRenderer;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.view.configuration.BarFormat;
import com.microproject.model.task.Project;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.schedule.Schedule;
import com.microproject.ui.util.GanttColorPalette;
import com.microproject.ui.util.MicrosoftProjectGanttTheme;
import com.microproject.model.assignment.Assignment;

/*
 *
 */
public class GanttSVGRenderer implements SVGRenderer,Cloneable{
	protected SpreadSheetParamsImpl params;
	protected CoordinatesConverter coord;
	protected GanttRenderer ganttRenderer;
	protected SpreadSheetRenderer spreadSheetRenderer;
	protected FooterRenderer footerRenderer;
	protected Project project;
	public void init(Project project, NodeModelCache cache,SpreadSheetFieldArray fieldArray,List<Integer> colWidth,int scale,boolean printGantt) {
		this.project=project;
		coord = new CoordinatesConverter(project);
		if (scale!=-1) coord.getTimescaleManager().setCurrentScaleIndex(scale);
		params=new SpreadSheetParamsImpl(fieldArray,colWidth,printGantt);
		int rowHeight=GanttRowHeight.calculate(project, new TreeSet<>());
		params.setRowHeight(rowHeight);

		params.setCache(cache);
		params.setCoord(coord);
		ganttRenderer=new GanttRenderer(params);
		params.setGridLineColor(ganttRenderer.getPalette().getGridLine());
		spreadSheetRenderer=new SpreadSheetRenderer(params);
		footerRenderer=new FooterRenderer(params);
		cache.update();
	}

	/** Uses a snapshot of the live Gantt row heights for print and SVG output. */
	public void setRowHeights(RowHeights rowHeights) {
		params.setRowHeights(rowHeights == null ? null : rowHeights.copyWithoutAutomaticHeights());
	}



	public void prepareWrappedGeometry() {
		spreadSheetRenderer.prepareWrappedGeometry();
	}

	/** View-local geometry of a rendered dependency on this export, for coordinate inspection. */
	public java.awt.geom.GeneralPath copyPaintedLinkPath(com.microproject.ui.view.model.cache.GraphicDependency edge) {
		return ganttRenderer.copyPaintedLinkPath(edge);
	}


	public Object clone(){
		try {
			return super.clone();
		} catch (CloneNotSupportedException e) {
			throw new InternalError();
		}
	}
	public SVGRenderer createSafePrintCopy(){
		GanttSVGRenderer c=(GanttSVGRenderer)clone();
		c.params=(SpreadSheetParamsImpl)c.params.createSafePrintCopy();
		c.ganttRenderer=new GanttRenderer(c.params);
		c.ganttRenderer.setPalette(new LightThemeGanttPalette());
		c.params.setGridLineColor(c.ganttRenderer.getPalette().getGridLine());
		c.spreadSheetRenderer=new SpreadSheetRenderer(c.params);
		c.footerRenderer=new FooterRenderer(c.params);

		return c;
	}

	/** Palette that always returns the light theme colors for print/PDF output. */
	private static final class LightThemeGanttPalette implements GanttColorPalette {
		@Override public String getName() { return "Microsoft Project (Light)"; }
		@Override public Color getChartBackground() { return MicrosoftProjectGanttTheme.BACKGROUND; }
		@Override public Color getGridLine() { return MicrosoftProjectGanttTheme.GRID_LINE; }
		@Override public Color getTaskBar(Color statusColor) { return statusColor == null ? MicrosoftProjectGanttTheme.TASK : statusColor; }
		@Override public Color getStatusColor(Schedule schedule, Object context) { return MicrosoftProjectGanttTheme.TASK; }
		@Override public Color getAnnotationColor(BarFormat format) { return MicrosoftProjectGanttTheme.accentColor(format, MicrosoftProjectGanttTheme.TASK); }
		@Override public Color getAccentColor(BarFormat format, Color statusColor, Object context) {
			return context instanceof Assignment ? MicrosoftProjectGanttTheme.ASSIGNMENT
				: MicrosoftProjectGanttTheme.accentColor(format, statusColor);
		}
		@Override public Color getTextColor(Color fillColor) { return MicrosoftProjectGanttTheme.textColorFor(fillColor); }
		@Override public Paint createBarPaint(Color fillColor, Rectangle2D bounds, boolean backgroundLayer, boolean textured) { return fillColor; }
		@Override public Color getProgressTrackColor(Color statusColor) { return MicrosoftProjectGanttTheme.TASK_TRACK; }
		@Override public Color getProgressFillColor(Color statusColor) { return MicrosoftProjectGanttTheme.TASK_PROGRESS; }
		@Override public Color getBaselineBarColor() { return MicrosoftProjectGanttTheme.BASELINE; }
		@Override public Color getCriticalTaskColor() { return MicrosoftProjectGanttTheme.CRITICAL; }
		@Override public Color getExternalLinkColor() { return MicrosoftProjectGanttTheme.DEPENDENCY; }
		@Override public Color getDependencyLinkColor() { return MicrosoftProjectGanttTheme.DEPENDENCY; }
		@Override public Color getProjectLineColor() { return MicrosoftProjectGanttTheme.PROJECT_LINE; }
		@Override public Color getStatusDateLineColor() { return MicrosoftProjectGanttTheme.STATUS_DATE; }
		@Override public Color getSummaryBackgroundColor(Color statusColor) { return MicrosoftProjectGanttTheme.SUMMARY_BACKGROUND; }
		@Override public Color getSummaryProgressColor(Color statusColor) { return MicrosoftProjectGanttTheme.SUMMARY; }
	}


	public void paint(Graphics2D g){
		paint(g,-1,-1);
	}
	public void paint(Graphics2D g,int prow,int pcol){
		Rectangle drawingBounds=params.getDrawingBounds();
		int ganttX=params.getSpreadSheetBounds().width;
		int ganttY=0;
		Rectangle spreadsheetPrintBounds=null;
		Rectangle ganttPrintBounds=null;
		boolean drawSpreadsheet=true;
		boolean drawGantt=true;
		int rowH=params.getConfiguration().getColumnHeaderHeight();




		if (prow==-1){
		}else{
			spreadsheetPrintBounds=params.getSpreadsheetPrintBounds(prow,pcol,false);
			if (spreadsheetPrintBounds==null||!params.isLeftPartVisible()) drawSpreadsheet=false;
			ganttPrintBounds=params.getGanttPrintBounds(prow,pcol);
			if (ganttPrintBounds==null) drawGantt=false;
			else{
				ganttX=params.getGanttDeltaX(prow, pcol);
				ganttY=-ganttPrintBounds.y;

			}
		}


		if (drawSpreadsheet){
			spreadSheetRenderer.paint(g,prow,pcol);
		}
		if (drawGantt){
			g.translate(ganttX,0);
			if (ganttPrintBounds!=null) g.setClip(new Rectangle(ganttPrintBounds.x,0,ganttPrintBounds.width,rowH));
			TimeScaleComponent.paintTimeScale(g,params,FontManager.getOfflineDefaultFont());
			if (ganttPrintBounds!=null) g.setClip(null);
			g.translate(0, ganttY+params.getConfiguration().getColumnHeaderHeight());
			if (ganttPrintBounds==null) ganttRenderer.paint(g,null);
			else ganttRenderer.paint(g,new Rectangle(ganttPrintBounds.x,ganttPrintBounds.y+1,ganttPrintBounds.width,ganttPrintBounds.height-1));//1 pixel offset needed for edge
			g.translate(-ganttX, -ganttY-params.getConfiguration().getColumnHeaderHeight());
		}

		g.setColor(Color.BLACK);
		if (prow==-1){
				g.drawRect(0, 0, drawingBounds.width, drawingBounds.height);
				g.drawLine(drawingBounds.x, drawingBounds.y, drawingBounds.x+drawingBounds.width, drawingBounds.y);
		}else{
			int footerH=params.getConfiguration().getPrintFooterHeight();
			Rectangle printBounds=params.getPrintBounds();
			int footerY=params.getPrintBounds().height-footerH;
			int nbCols=params.getPrintCols();
			if (drawSpreadsheet&&!drawGantt){
				g.drawRect(0, 0, spreadsheetPrintBounds.width, /*spreadsheetPrintBounds.height+rowH*/printBounds.height);
				g.drawLine(0, rowH, spreadsheetPrintBounds.width, rowH);
				g.drawLine(0, spreadsheetPrintBounds.height+rowH, spreadsheetPrintBounds.width, spreadsheetPrintBounds.height+rowH);
				g.drawLine(0, footerY, spreadsheetPrintBounds.width, footerY);
				footerRenderer.paint(g, prow*nbCols+pcol, new Rectangle(0,footerY,spreadsheetPrintBounds.width,footerH),PrivacyDisplayMode.projectName(project));
			}else if (!drawSpreadsheet&&drawGantt){
				g.drawRect(0, 0, ganttPrintBounds.width, printBounds.height);
				g.drawLine(0, rowH, ganttPrintBounds.width, rowH);
				g.drawLine(0, ganttPrintBounds.height+rowH, ganttPrintBounds.width, ganttPrintBounds.height+rowH);
				g.drawLine(0, footerY, ganttPrintBounds.width, footerY);
				footerRenderer.paint(g, prow*nbCols+pcol, new Rectangle(0,footerY,ganttPrintBounds.width,footerH),PrivacyDisplayMode.projectName(project));
			}else if (drawSpreadsheet&&drawGantt){
				g.drawRect(0, 0, spreadsheetPrintBounds.width+ganttPrintBounds.width, printBounds.height);
				g.drawLine(0, rowH, spreadsheetPrintBounds.width+ganttPrintBounds.width, rowH);
				g.drawLine(0, spreadsheetPrintBounds.height+rowH, spreadsheetPrintBounds.width+ganttPrintBounds.width, spreadsheetPrintBounds.height+rowH);
				g.drawLine(0, footerY, spreadsheetPrintBounds.width+ganttPrintBounds.width, footerY);
				footerRenderer.paint(g, prow*nbCols+pcol, new Rectangle(0,footerY,spreadsheetPrintBounds.width+ganttPrintBounds.width,footerH),PrivacyDisplayMode.projectName(project));
			}


		}




	 }



	public Dimension getCanvasSize(){
		return params.getDrawingBounds().getSize();
	}

	public GraphParams getParams() {
		return params;
	}
	public Project getProject() {
		return project;
	}

}

