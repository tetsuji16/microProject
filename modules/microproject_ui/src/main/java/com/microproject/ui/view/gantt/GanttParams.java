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
package com.microproject.ui.view.gantt;

import com.microproject.model.task.Project;
import java.awt.Color;
import java.awt.Font;
import java.awt.Rectangle;

import com.microproject.ui.view.graph.GraphParams;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.views.RowHeights;

public interface GanttParams extends GraphParams{
	public int getRowHeight();
	public void setRowHeight(int rowHeight);
	public RowHeights getRowHeights();
	public CoordinatesConverter getCoord();
	public void setCoord(CoordinatesConverter coord);
	public Font getColumnHeaderFont();
	public void setColumnHeaderFont(Font columnHeaderFont);
	public Rectangle getGanttBounds();
	public boolean isGridLinesVisible();
	public void setGridLinesVisible(boolean visible);
	public Color getGridLineColor();
	public void setGridLineColor(Color color);
	/** The formatting of this chart, the one value both the screen and paper are painted from. */
	default GanttViewSettings getViewSettings() { return GanttViewSettings.DEFAULT; }
	/** The part of the chart on screen, or null for a copy that shows all of it. */
	default Rectangle getVisibleChartBounds() { return null; }
	/** False when the view hides the baseline bars. */
	default boolean isBaselineVisible() { return getViewSettings().baselineVisible(); }
	/** The project whose saved baselines decide where baseline bars are stacked; may be null. */
	default Project getBaselineProject() { return null; }
	default boolean isProjectStartLineVisible() { return getViewSettings().projectStartLineVisible(); }
	default void setProjectStartLineVisible(boolean visible) { }
	default boolean isStatusDateLineVisible() { return getViewSettings().statusDateLineVisible(); }
	default void setStatusDateLineVisible(boolean visible) { }
	default boolean isCurrentDateLineVisible() { return getViewSettings().currentDateLineVisible(); }
	default void setCurrentDateLineVisible(boolean visible) { }
	default int getProjectLineStyle() { return getViewSettings().projectLineStyle(); }
	default void setProjectLineStyle(int style) { }
	default int getStatusDateLineStyle() { return getViewSettings().statusDateLineStyle(); }
	default void setStatusDateLineStyle(int style) { }
	default Color getProjectLineColor() { return getViewSettings().projectLineColor(); }
	default void setProjectLineColor(Color color) { }
	default Color getStatusDateLineColor() { return getViewSettings().statusDateLineColor(); }
	default void setStatusDateLineColor(Color color) { }
	default Color getCurrentDateLineColor() { return getViewSettings().currentDateLineColor(); }
	default void setCurrentDateLineColor(Color color) { }
	default int getCurrentDateLineStyle() { return getViewSettings().currentDateLineStyle(); }
	default void setCurrentDateLineStyle(int style) { }
	default boolean isTimescaleMajorLineVisible() { return getViewSettings().timescaleMajorLineVisible(); }
	default void setTimescaleMajorLineVisible(boolean visible) { }
	default boolean isTimescaleMinorLineVisible() { return getViewSettings().timescaleMinorLineVisible(); }
	default void setTimescaleMinorLineVisible(boolean visible) { }
	default boolean isNonWorkingBoundaryVisible() { return getViewSettings().nonWorkingBoundaryVisible(); }
	default void setNonWorkingBoundaryVisible(boolean visible) { }
	default int getTimescaleMajorLineStyle() { return getViewSettings().timescaleMajorLineStyle(); }
	default void setTimescaleMajorLineStyle(int style) { }
	default int getTimescaleMinorLineStyle() { return getViewSettings().timescaleMinorLineStyle(); }
	default void setTimescaleMinorLineStyle(int style) { }
	default int getNonWorkingBoundaryStyle() { return getViewSettings().nonWorkingBoundaryStyle(); }
	default void setNonWorkingBoundaryStyle(int style) { }
	default Color getTimescaleMajorLineColor() { return getViewSettings().timescaleMajorLineColor(); }
	default void setTimescaleMajorLineColor(Color color) { }
	default Color getTimescaleMinorLineColor() { return getViewSettings().timescaleMinorLineColor(); }
	default void setTimescaleMinorLineColor(Color color) { }
	/** Id of the drawing being dragged on screen, or 0. Print and export copies never preview a drag. */
	default long getDrawingPreviewId() { return 0; }
	default java.awt.Point getDrawingPreviewDelta() { return null; }
	default Color getNonWorkingBoundaryColor() { return getViewSettings().nonWorkingBoundaryColor(); }
	default void setNonWorkingBoundaryColor(Color color) { }
}
