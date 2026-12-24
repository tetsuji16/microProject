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
package com.microproject.ui.view.network;

import com.microproject.view.network.PertManualPositions;

import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.microproject.ui.view.graph.GraphParams;
import com.microproject.ui.view.graph.LinkRouting;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.network.layout.NetworkLayout;
import com.microproject.ui.view.network.layout.NetworkLayoutEvent;
import com.microproject.ui.view.link_routing.DefaultNetworkLinkRouting;
import com.microproject.view.configuration.BarStyles;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.model.task.Project;

public class NetworkParamsImpl implements NetworkParams,Cloneable {
	protected AffineTransform transform;
	protected int zoom;
	protected BarStyles barStyles;
	protected GraphicConfiguration configuration;
	protected NodeModelCache cache;
	protected LinkRouting routing;
	protected NetworkLayout networkLayout;
	protected Rectangle printBounds;
	/** Room for the outline, which is drawn on the edge of a box. */
	private static final int NODE_EDGE=1;
	private Supplier<List<Rectangle>> nodeBounds=List::of;
	protected Project project;

	public NetworkParamsImpl(){
		configuration=GraphicConfiguration.getInstance();
		routing=new DefaultNetworkLinkRouting();
		transform=new AffineTransform();
	}

	public void setProject(Project project) {
		this.project = project;
	}

	@Override
	public Map<Long, PertManualPositions.Position> getManualPositions() {
		if (project == null) return Collections.emptyMap();
		PertManualPositions state = project.findTransientDocumentState(PertManualPositions.class);
		return state == null ? Collections.emptyMap() : state.getPositions();
	}

	public AffineTransform getTransform() {
		return transform;
	}

	public int getZoom() {
		return zoom;
	}

	public void setZoom(int zoom) {
		if (zoom==this.zoom) return;
		boolean in=(zoom-this.zoom)>0;
		while (this.zoom!=zoom){
			transform.concatenate(AffineTransform.getScaleInstance(barStyles.getRatioX(this.zoom,in),barStyles.getRatioY(this.zoom,in)));
			if (in) this.zoom++;
			else this.zoom--;
		}
	}

	public BarStyles getBarStyles() {
		return barStyles;
	}

	public NodeModelCache getCache() {
		return cache;
	}

	public GraphicConfiguration getConfiguration() {
		return configuration;
	}

	public LinkRouting getRouting() {
		return routing;
	}

	public void setBarStyles(BarStyles barStyles) {
		this.barStyles=barStyles;
		networkLayout.setBarStyles(barStyles);
	}

	public void setCache(NodeModelCache cache) {
		this.cache=cache;
		networkLayout.setCache(cache);
	}

	public void setConfiguration(GraphicConfiguration configuration) {
		this.configuration=configuration;
	}

	public void setRouting(LinkRouting routing) {
		this.routing=routing;
	}

	public boolean useTextures() {
		return false;
	}








	public Rectangle getDrawingBounds() {
		Rectangle bounds=networkLayout.getBounds();
		GraphicConfiguration config=GraphicConfiguration.getInstance();
		return new Rectangle(bounds.x+bounds.width+config.getPertXOffset(),bounds.y+bounds.height+config.getPertYOffset());
	}

	@Override
	public void layoutChanged(NetworkLayoutEvent e) {
	}

	public NetworkLayout getNetworkLayout() {
		return networkLayout;
	}

	public void setNetworkLayout(NetworkLayout networkLayout) {
		this.networkLayout = networkLayout;
	}

	public void updateLayout(){
		networkLayout.updateBounds();
	}

	public Rectangle getPrintBounds() {
		return printBounds;
	}

	public void setPrintBounds(Rectangle printBounds) {
		this.printBounds = printBounds;
	}

	/** Tells where the boxes are, so that a page does not end inside one. */
	public void setNodeBounds(Supplier<List<Rectangle>> nodeBounds) {
		this.nodeBounds = nodeBounds;
	}

	public List<Rectangle> getNodeBounds() {
		return nodeBounds.get();
	}

	public int getPrintCols(){
		return columns(getPrintBounds().width,nodeBounds.get()).size();
	}
	public int getPrintRows(){
		return rows(nodeBounds.get()).size();
	}

	/** The part of the drawing on one page, without the footer. */
	public Rectangle getNetworkPrintBounds(int row,int col){
		List<Rectangle> nodes=nodeBounds.get();
		PageSpan x=columns(getPrintBounds().width,nodes).get(col);
		PageSpan y=rows(nodes).get(row);
		return new Rectangle(x.start(),y.start(),x.length(),y.length());
	}

	/** Whether a page shows the box: another page shows the whole box when this one would cut it. */
	public boolean isNodeOnPage(Rectangle node,Rectangle page){
		return (node.width+2*NODE_EDGE>getPrintBounds().width||horizontal(page,0).contains(horizontal(node,NODE_EDGE)))
			&&(node.height+2*NODE_EDGE>getPrintBodyHeight()||vertical(page,0).contains(vertical(node,NODE_EDGE)));
	}

	/** The narrowest page that shows the drawing in the given number of columns. */
	public int getPageWidthForColumns(int columnCount){
		List<Rectangle> nodes=nodeBounds.get();
		int widest=getDrawingBounds().width;
		int narrowest=Math.max(1,widest/Math.max(1,columnCount));
		while (narrowest<widest){
			int width=(narrowest+widest)/2;
			if (columns(width,nodes).size()<=columnCount) widest=width;
			else narrowest=width+1;
		}
		return widest;
	}

	private int getPrintBodyHeight(){
		return Math.max(1,getPrintBounds().height-configuration.getPrintFooterHeight());
	}
	private List<PageSpan> columns(int pageWidth,List<Rectangle> nodes){
		return PageSpan.split(getDrawingBounds().width,pageWidth,nodes.stream().map(node->horizontal(node,NODE_EDGE)).toList());
	}
	private List<PageSpan> rows(List<Rectangle> nodes){
		return PageSpan.split(getDrawingBounds().height,getPrintBodyHeight(),nodes.stream().map(node->vertical(node,NODE_EDGE)).toList());
	}
	private static PageSpan horizontal(Rectangle bounds,int edge){
		return new PageSpan(bounds.x-edge,bounds.x+bounds.width+edge);
	}
	private static PageSpan vertical(Rectangle bounds,int edge){
		return new PageSpan(bounds.y-edge,bounds.y+bounds.height+edge);
	}
	public boolean isLeftPartVisible() {
		return true;
	}
	public boolean isRightPartVisible() {
		return true;
	}
	public void setLeftPartVisible(boolean visible){}
	public void setRightPartVisible(boolean visible){}
	public boolean isSupportLeftAndRightParts(){return false;}
	public void setSupportLeftAndRightParts(boolean supports){}


	public Object clone(){
		try {
			return super.clone();
		} catch (CloneNotSupportedException e) {
			throw new InternalError();
		}
	}
	public GraphParams createSafePrintCopy(){
		NetworkParamsImpl c=(NetworkParamsImpl)clone();
		if (c.printBounds!=null) c.printBounds=(Rectangle)c.printBounds.clone();
		return c;
	}



}

