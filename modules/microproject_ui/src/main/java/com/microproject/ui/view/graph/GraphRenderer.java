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
package com.microproject.ui.view.graph;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.util.List;
import java.util.ListIterator;

import javax.swing.JComponent;

import com.microproject.ui.view.Renderer;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.view.configuration.BarFormat;
import com.microproject.view.configuration.TexturedShape;
import com.microproject.view.configuration.shape.Colors;
import com.microproject.view.configuration.shape.PredefinedStroke;

public abstract class GraphRenderer extends Renderer{
	public static Stroke DISABLED_LINK_STROKE = PredefinedStroke.SPARSE_DASHED;
	public static Color EXTERNAL_LINK_COLOR = Color.LIGHT_GRAY;
	public static Color NON_WORKING_COLOR = Colors.VERY_LIGHT_GRAY;;
	
	public GraphRenderer(GraphParams graphInfo){
		super(graphInfo);
	}
	public GraphRenderer(){
		super();
	}

	/** Paint the configured endpoint shapes at the completed route's first/last points.
	 * The two diagram views deliberately retain their own geometry, palette and fill rules. */
	@FunctionalInterface
	protected interface LinkArrowPainter {
		void paint(AffineTransform transform, TexturedShape shape, double x, double y);
	}

	protected static void paintLinkEndpoints(BarFormat format, LinkRouting routing, LinkArrowPainter painter) {
		if (format.getStart() != null) {
			double theta = routing.getFirstAngle();
			double x = routing.getFirstX(), y = routing.getFirstY();
			painter.paint(theta == 0 ? null : AffineTransform.getRotateInstance(theta, x, y),
				format.getStart(), x, y);
		}
		if (format.getEnd() != null) {
			double theta = routing.getLastAngle();
			double x = routing.getLastX(), y = routing.getLastY();
			painter.paint(theta == Math.PI || theta == -Math.PI ? null : AffineTransform.getRotateInstance(Math.PI - theta, x, y),
				format.getEnd(), x, y);
		}
	}

	/** Link painting borrows the caller's graphics; drawing must not leak style into later nodes. */
	protected static void withLinkPaintState(Graphics2D graphics, Runnable painting) {
		Color color = graphics.getColor();
		Paint paint = graphics.getPaint();
		Stroke stroke = graphics.getStroke();
		Font font = graphics.getFont();
		try {
			painting.run();
		} finally {
			// setColor also changes Paint: restore in this order for gradient/pattern callers.
			graphics.setColor(color);
			graphics.setPaint(paint);
			graphics.setStroke(stroke);
			graphics.setFont(font);
		}
	}

	protected final JComponent graphInfoContainer(JComponent currentContainer) {
		return graphInfo instanceof JComponent component ? component : currentContainer;
	}
	
	public boolean useTextures(){
		return graphInfo.useTextures();
	}
	
    public void updateShapes(){
    	if (graphInfo.getCache() == null) return;
    	updateShapes(graphInfo.getCache().getIterator());
    }
    public void updateShapes(List<?> nodes){
    	if (nodes==null) updateShapes();
    	else updateShapes(nodes.listIterator());
    }
    public void updateShapes(ListIterator nodeIterator){
    	GraphicNode node;
		for (ListIterator i=nodeIterator;i.hasNext();){
			node=(GraphicNode)i.next();
			if (!node.isVoid()) updateShape(node);
		}
    }

	
    public LinkRouting getRouting() {
		return graphInfo.getRouting();
	}

	public void setRouting(LinkRouting routing) {
		graphInfo.setRouting(routing);
	}

	public void updateShape(GraphicNode node){}

}

