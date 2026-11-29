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
package com.microproject.ui.view.timescale;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Point;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;

import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.view.spreadsheet.common.GradientCorner;
import com.microproject.timescale.TimeScaleEvent;
import com.microproject.timescale.TimeScaleEvent.ChangeType;
import com.microproject.timescale.TimeScaleListener;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;

/**
 *
 */
public class ScaledScrollPane extends JScrollPane implements TimeScaleListener, SavableToWorkspace {
	private static final long serialVersionUID = -6608484720122760191L;
	private static final int HORIZONTAL_SCROLL_SPEED_MULTIPLIER = 2;
	protected TimeScaleComponent timeScaleComponent;
	protected CoordinatesConverter coord;
	protected ScaledComponent main;
	protected DocumentFrame documentFrame;
	private Point lastViewportPosition = new Point();
	private Dimension lastViewportExtent = new Dimension();
	private boolean preserveLeftDateOnResize;
	private boolean deferLeftDatePreservationUntilLayoutComplete;
	private boolean restoringViewportLeftDate;
	/**
	 * Date (epoch millis) at the left edge of the viewport as last confirmed by a
	 * viewport change. Stored as a date, not a pixel, so it survives origin or scale
	 * changes of the converter. It is also the anchor kept across viewport width changes.
	 */
	private double lastLeftEdgeDate = Double.NaN;
	private boolean restoringLeftEdge;
	/**
	 * Set while a left-edge restore could not reach its position because the view
	 * was still as narrow as before the range change. The scaled component widens
	 * the view in the same time-scale notification; the restore is repeated then.
	 */
	private boolean pendingLeftEdgeRestore;
	/**
	 * Origin the viewport pixel positions were last confirmed against. While the
	 * converter's origin differs (an origin change not yet processed here) a pixel
	 * position cannot be turned into a trustworthy date.
	 */
	private long lastOrigin;
	private boolean extendingHorizontalRange;
	/** Set while a restored workspace position waits for the chart to grow to the restored range. */
	private boolean pendingWorkspaceLeftEdge;
	private int workspaceViewY;
	private static final int EDGE_TRIGGER_PIXELS = 24;
	private static final int RANGE_EXTENSION_DAYS = 30;

	
	
	/**
	 * @param documentFrame
	 * 
	 */
	public ScaledScrollPane(ScaledComponent main,CoordinatesConverter coord, DocumentFrame documentFrame,int verticalIncrement) {
		super((JComponent)main,ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_ALWAYS);
		this.main=main;
		this.coord=coord;
		this.documentFrame=documentFrame;
		main.setCoord(coord);
		lastOrigin = coord.getOrigin();
		createLayout();
		lastLeftEdgeDate = coord.toTime(0);
		coord.addTimeScaleListener(this);
		this.getVerticalScrollBar().setUnitIncrement(verticalIncrement);
		// Match Microsoft Project's time-axis scrollbar: expose explicit
		// decrease/increase buttons for precise horizontal navigation.  Keep this
		// scoped to the time-scaled scrollbar instead of changing the application
		// wide FlatLaf defaults or unrelated vertical scrollbars.
		this.getHorizontalScrollBar().putClientProperty("JScrollBar.showButtons", Boolean.TRUE);
		updateHorizontalScrollIncrement();
		getHorizontalScrollBar().addAdjustmentListener(event -> extendRangeAtEdge());
		
	}

	/**
	 * MSP-style browsing: reaching either edge grows only the view range. The
	 * project schedule itself remains unchanged; this also avoids requiring a
	 * dummy task merely to inspect an empty period.
	 */
	private void extendRangeAtEdge() {
		// A pending workspace restore sits clamped at the edge of a view that has not
		// grown yet; that is not the user reaching the edge.
		if (extendingHorizontalRange || pendingWorkspaceLeftEdge || coord == null) return;
		JViewport viewport = getViewport();
		int value = getHorizontalScrollBar().getValue();
		int extent = getHorizontalScrollBar().getVisibleAmount();
		int maximum = getHorizontalScrollBar().getMaximum();
		// Adjustment events also fire while Swing is laying out the scrollbar.
		// A zero-sized or non-scrollable model is not a user reaching an edge;
		// treating it as one silently grows the date range during view creation.
		if (extent <= 0 || maximum - extent <= EDGE_TRIGGER_PIXELS * 2) return;
		boolean atStart = value <= EDGE_TRIGGER_PIXELS;
		boolean atEnd = value + extent >= maximum - EDGE_TRIGGER_PIXELS;
		if (!atStart && !atEnd) return;

		extendingHorizontalRange = true;
		try {
			if (atStart) coord.extendViewBefore(RANGE_EXTENSION_DAYS);
			if (atEnd) coord.extendViewAfter(RANGE_EXTENSION_DAYS);
		} finally {
			extendingHorizontalRange = false;
		}
	}

	public void createLayout(){
		setPreferredSize(new Dimension(300, 250));
		FlatUiSupport.applyViewportSurface(getViewport());
		getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
		
	    //JViewport mainVP=new JViewport();
		//mainVP.setView((JComponent)main);
		
		timeScaleComponent=new TimeScaleComponent(coord);
		
		
		//JViewport tsVP=new JViewport();
		//tsVP.setView(timeScaleComponent);
		setColumnHeaderView(/*tsVP*/timeScaleComponent);
		
		
		getViewport().addChangeListener(new ChangeListener(){
			public void stateChanged(ChangeEvent e){
			    updateTimeScaleComponentSize();
			    JViewport viewport = getViewport();
			    Dimension extent = viewport.getExtentSize();
			    if (pendingWorkspaceLeftEdge && !restoringLeftEdge)
					applyWorkspaceLeftEdge();
			    if (pendingLeftEdgeRestore && !restoringLeftEdge)
					restoreViewportLeftDate();
			    Point position = viewport.getViewPosition();
			    if (preserveLeftDateOnResize && !deferLeftDatePreservationUntilLayoutComplete && !restoringViewportLeftDate
						&& !restoringLeftEdge && !pendingLeftEdgeRestore && !pendingWorkspaceLeftEdge && coord.getOrigin() == lastOrigin
						&& lastViewportExtent.width > 0 && extent.width > 0
						&& lastViewportExtent.width != extent.width && !Double.isNaN(lastLeftEdgeDate)) {
					lastViewportExtent = new Dimension(extent);
					double leftX = coord.toX(lastLeftEdgeDate);
					// A wider viewport shows more on the right. When the range ends
					// before that, grow it first instead of moving the left date (#1595).
					growRangeToFit(leftX + extent.width, viewport);
					int maxX = Math.max(0, viewport.getViewSize().width - extent.width);
					int x = Math.max(0, Math.min((int) Math.round(leftX), maxX));
					if (x != position.x) {
						restoringViewportLeftDate = true;
						try {
							viewport.setViewPosition(new Point(x, position.y));
						} finally {
							restoringViewportLeftDate = false;
						}
						position = viewport.getViewPosition();
					}
			    }
			    if (!restoringLeftEdge && !pendingLeftEdgeRestore && !pendingWorkspaceLeftEdge && coord.getOrigin() == lastOrigin)
					lastLeftEdgeDate = coord.toTime(Math.max(0, position.x));
			    if (!position.equals(lastViewportPosition)) {
					lastViewportPosition = new Point(position);
					((JComponent)main).repaint();
			    }
			    lastViewportExtent = new Dimension(extent);
			}
		});
		
//		These buttons don't size correctly with substancde layout. They aren't needed anyway
//		Box zoom=new Box(BoxLayout.Y_AXIS);
//		JButton zoomIn=new JButton(IconManager.getIcon("timescale.zoomIn.icon"));
//		zoomIn.addActionListener(new ActionListener(){
//			public void actionPerformed(ActionEvent e){
//				coord.zoomIn();
//			}
//		});
//		JButton zoomOut=new JButton(IconManager.getIcon("timescale.zoomOut.icon"));
//		zoomOut.addActionListener(new ActionListener(){
//			public void actionPerformed(ActionEvent e){
//				coord.zoomOut();
//			}
//		});
//		zoom.add(zoomIn);
//		zoom.add(zoomOut);
		setCorner(ScrollPaneConstants.UPPER_RIGHT_CORNER,new GradientCorner());
	}
	
	public void timeScaleChanged(TimeScaleEvent e) {
		if (e != null && e.getType() == ChangeType.ORIGIN_AND_END) {
			restoreViewportLeftDate();
		}
		lastOrigin = coord.getOrigin();
		timeScaleComponent.repaint();
		updateHorizontalScrollIncrement();
	}

	/** Extends the range after its end so that the view is at least {@code rightX} wide. */
	private void growRangeToFit(double rightX, JViewport viewport) {
		double missing = rightX - coord.getWidth();
		if (missing <= 0 || coord.getEnd() == 0) return;
		double missingMillis = coord.toTime(coord.getWidth() + missing) - coord.getEnd();
		int days = (int) Math.ceil(missingMillis / (24.0 * 60 * 60 * 1000)) + 1;
		boolean extending = extendingHorizontalRange;
		extendingHorizontalRange = true;
		try {
			coord.extendViewAfter(days);
		} finally {
			extendingHorizontalRange = extending;
		}
		if (main instanceof JComponent component) component.revalidate();
	}

	/**
	 * Scrolls the view so that {@code x} is at the left edge and makes that the
	 * left-edge date to keep. A left-edge restore still pending from a range
	 * change, and a saved workspace position still waiting for the view to grow
	 * after a reopen, are dropped: an explicit scroll replaces the position they
	 * would restore.
	 */
	public void scrollToViewX(int x) {
		JViewport viewport = getViewport();
		pendingLeftEdgeRestore = false;
		pendingWorkspaceLeftEdge = false;
		lastOrigin = coord.getOrigin();
		Point position = viewport.getViewPosition();
		position.x = Math.max(0, x);
		viewport.setViewPosition(position);
		lastLeftEdgeDate = coord.toTime(viewport.getViewPosition().x);
	}

	/** Preserves the date at the viewport's left edge when its width changes; a wider viewport shows more on the right. */
	public void preserveLeftDateOnWidthResize() {
		preserveLeftDateOnResize = true;
		lastViewportExtent = getViewport().getExtentSize();
		rememberViewportLeftDate();
	}

	/** Defers left-date adjustment while an owning view restores its initial layout. */
	public void deferLeftDatePreservationUntilLayoutComplete() {
		deferLeftDatePreservationUntilLayoutComplete = true;
	}

	/** Enables normal resize behavior and records the current viewport without moving it. */
	public void completeInitialLayout() {
		deferLeftDatePreservationUntilLayoutComplete = false;
		lastViewportExtent = getViewport().getExtentSize();
		rememberViewportLeftDate();
	}

	private void rememberViewportLeftDate() {
		if (!preserveLeftDateOnResize || getViewport().getExtentSize().width <= 0)
			return;
		if (restoringLeftEdge || pendingLeftEdgeRestore || pendingWorkspaceLeftEdge || coord.getOrigin() != lastOrigin)
			return;
		lastLeftEdgeDate = coord.toTime(Math.max(0, getViewport().getViewPosition().x));
	}

	/**
	 * Restore the visible time range after the coordinate origin has moved: the
	 * last confirmed left-edge date is mapped through the current converter.
	 */
	private void restoreViewportLeftDate() {
		if (coord == null || Double.isNaN(lastLeftEdgeDate)) return;
		JViewport viewport = getViewport();
		if (viewport == null) return;
		Point position = viewport.getViewPosition();
		int targetX = Math.max(0, (int) Math.round(coord.toX(lastLeftEdgeDate)));
		position.x = targetX;
		restoringLeftEdge = true;
		try {
			viewport.setViewPosition(position);
		} finally {
			restoringLeftEdge = false;
		}
		// The scroll pane clamps the position to the current view width. This
		// listener can run before the scaled component has grown the view for the
		// new range, so a clamped position is not final: keep the date and repeat
		// the restore when the view size changes within this notification.
		boolean clamped = viewport.getViewPosition().x != targetX;
		if (clamped && !pendingLeftEdgeRestore)
			SwingUtilities.invokeLater(() -> pendingLeftEdgeRestore = false);
		pendingLeftEdgeRestore = clamped;
	}

	private void updateHorizontalScrollIncrement() {
		this.getHorizontalScrollBar().setUnitIncrement(coord.getTimescaleManager().getMinWidth() * HORIZONTAL_SCROLL_SPEED_MULTIPLIER);
	}
	
	private Dimension olddmain=null;
	
	public void updateTimeScaleComponentSize(){
		Dimension dmain=getViewport().getViewSize();
		if (dmain.equals(olddmain)) return;
		olddmain=dmain;
		timeScaleComponent.setPreferredSize(new Dimension(dmain.width,timeScaleComponent.getPreferredSize().height));
		getColumnHeader().setViewSize(new Dimension(dmain.width,getColumnHeader().getViewSize().height));
	}
	
	/**
	 * Makes this timescale header follow a sheet's column header height, so the
	 * sheet and the chart beside it keep one header height and aligned rows (#895).
	 *
	 * @return a task that removes the binding again
	 */
	public Runnable followColumnHeaderHeight(com.microproject.ui.view.spreadsheet.SpreadSheet sheet) {
		java.beans.PropertyChangeListener listener = event -> setTimeScaleHeight(sheet.getColumnHeaderHeight());
		sheet.addPropertyChangeListener(com.microproject.ui.view.spreadsheet.SpreadSheet.COLUMN_HEADER_HEIGHT_PROPERTY,
			listener);
		setTimeScaleHeight(sheet.getColumnHeaderHeight());
		return () -> sheet.removePropertyChangeListener(
			com.microproject.ui.view.spreadsheet.SpreadSheet.COLUMN_HEADER_HEIGHT_PROPERTY, listener);
	}

	/** Sets the timescale header height (kept equal to the task-table header height by the owning view). */
	public void setTimeScaleHeight(int height) {
		if (timeScaleComponent.getPreferredSize().height == height)
			return;
		Dimension size = new Dimension(timeScaleComponent.getPreferredSize().width, height);
		timeScaleComponent.setPreferredSize(size);
		if (getColumnHeader() != null)
			getColumnHeader().setViewSize(new Dimension(getColumnHeader().getViewSize().width, height));
		timeScaleComponent.revalidate();
		revalidate();
		repaint();
	}

	public Component getTimeScaleComponent() {
		return timeScaleComponent;
	}
	
	protected JComponent emptyRowHeader=null;
	//protected JComponent emptyCorner=null;
	
	public void activateEmptyRowHeader(boolean activate){
		if (activate) activateEmptyRowHeader();
		else deactivateEmptyRowHeader();
	}
	
	public void activateEmptyRowHeader(/*int width*/){
		if (emptyRowHeader==null){
			int width=40;
			emptyRowHeader=new JPanel();
			FlatUiSupport.applyDataSurface(emptyRowHeader);
			emptyRowHeader.setPreferredSize(new Dimension(width,(int)getViewport().getViewSize().getHeight()));
			JViewport header=new JViewport();
			header.setView(emptyRowHeader);
			header.setPreferredSize(emptyRowHeader.getPreferredSize());
			FlatUiSupport.applyViewportSurface(header);
			setRowHeader(header);
			
			/*emptyCorner=new JPanel();
			emptyRowHeader.setBackground(getColumnHeader().getView().getBackground());
			emptyCorner.setPreferredSize(new Dimension(width,(int)getColumnHeader().getViewSize().getHeight()));
			//JViewport corner=new JViewport();
			//corner.setView(emptyCorner);
			//corner.setPreferredSize(emptyCorner.getPreferredSize());
			setCorner(JScrollPane.UPPER_LEFT_CORNER,emptyCorner);*/
		}
	}
	public void deactivateEmptyRowHeader(){
		if (emptyRowHeader!=null){
	        getRowHeader().remove(emptyRowHeader);
	        remove(getRowHeader());
	        emptyRowHeader=null;
	        
	       // getCorner(JScrollPane.UPPER_LEFT_CORNER).remove(emptyCorner);
	        /*remove(emptyCorner);
	        emptyCorner=null;*/

		}

	}
	
	public void restoreWorkspace(WorkspaceSetting w, int context) {
		Workspace ws = (Workspace) w;
		// Workspace restoration may restore the coordinate converter without
		// emitting a time-scale event, so re-read the left-edge date explicitly.
		lastOrigin = coord.getOrigin();
		if (ws.viewPosition == null) {
			lastLeftEdgeDate = coord.toTime(Math.max(0, getViewport().getViewPosition().x));
			return;
		}
		// The chart may not have grown to the restored range yet, so Swing would clamp
		// the saved position to the narrower view (#1594). Keep the saved date and
		// apply it again once the view is wide enough.
		lastLeftEdgeDate = coord.toTime(Math.max(0, ws.viewPosition.x));
		workspaceViewY = ws.viewPosition.y;
		pendingWorkspaceLeftEdge = true;
		applyWorkspaceLeftEdge();
	}

	/**
	 * Moves the viewport to the restored left-edge date. The restore stays pending
	 * while the view is too narrow for it and ends once the date is reached or the
	 * view already covers the whole converter range.
	 */
	private void applyWorkspaceLeftEdge() {
		JViewport viewport = getViewport();
		int targetX = Math.max(0, (int) Math.round(coord.toX(lastLeftEdgeDate)));
		restoringLeftEdge = true;
		extendingHorizontalRange = true;
		try {
			viewport.setViewPosition(new Point(targetX, workspaceViewY));
		} finally {
			extendingHorizontalRange = false;
			restoringLeftEdge = false;
		}
		if (viewport.getViewPosition().x == targetX
				|| viewport.getViewSize().width >= (int) Math.ceil(coord.getWidth()))
			pendingWorkspaceLeftEdge = false;
	}
	public WorkspaceSetting createWorkspace(int context) {
		Workspace ws = new Workspace();
   		ws.viewPosition = getViewport().getViewPosition();
		return ws;
	}

	public static class Workspace implements WorkspaceSetting { 
		private static final long serialVersionUID = 8372367946057729222L;
		Point viewPosition = null;

		public Point getViewPosition() {
			return viewPosition;
		}

		public void setViewPosition(Point viewPosition) {
			this.viewPosition = viewPosition;
		}

	}
}
