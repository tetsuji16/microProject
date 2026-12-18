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
package com.microproject.ui.view.link_routing;

import java.awt.geom.GeneralPath;
import java.io.Serializable;

import com.microproject.ui.view.graph.LinkRouting;
import com.microproject.model.dependency.DependencyType;

/**
 *
 */
public abstract class GanttLinkRouting extends LinkRouting implements Serializable, Cloneable {
	private static final long serialVersionUID = -8024273691619217078L;

	public abstract void routePath(GeneralPath path,double x0,double y0,double x1,double y1,double y2,double y1floor,double y1ceil,DependencyType.Kind type);
	public final void routePath(GeneralPath path,double x0,double y0,double x1,double y1,double y2,double y1floor,double y1ceil,int type) {
		routePath(path, x0, y0, x1, y1, y2, y1floor, y1ceil, DependencyType.Kind.fromCode(type));
	}
	
	/** Copy the routing strategy without retaining the last renderer's work buffer. */
	public GanttLinkRouting detachedCopy() {
		try {
			var copy = (GanttLinkRouting) clone();
			copy.path = null;
			return copy;
		} catch (CloneNotSupportedException e) {
			throw new AssertionError(e);
		}
	}


	protected boolean verticalArrow=true;
	public boolean isVerticalArrow() {
		return verticalArrow;
	}
	public void setVerticalArrow(boolean verticalArrow) {
		this.verticalArrow = verticalArrow;
	}
}

